package dev.cosplaynames;

import dev.cosplaynames.client.ArmorVisibilityButtons;
import dev.cosplaynames.client.CosplayTracker;
import dev.cosplaynames.client.SkinPixels;
import dev.cosplaynames.config.ConfigManager;
import dev.cosplaynames.config.ModConfig;
import dev.cosplaynames.skin.DiskSkinCache;
import dev.cosplaynames.skin.HttpFetcher;
import dev.cosplaynames.skin.MojangApi;
import dev.cosplaynames.skin.MojangSkinSource;
import dev.cosplaynames.skin.SkinMcSkinSource;
import dev.cosplaynames.skin.SkinService;
import dev.cosplaynames.skin.TextureFiles;
import dev.cosplaynames.skin.TextureUrls;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

public final class CosplayNamesClient implements ClientModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger("cosplaynames");
	private static final int TIMEOUT_MS = 8_000;
	private static final int CONFIG_CHECK_TICKS = 40;

	private static volatile ConfigManager configManager;

	/** @return the current settings, or null before the mod has started */
	public static ModConfig config() {
		ConfigManager manager = configManager;
		return manager == null ? null : manager.get();
	}

	@Override
	public void onInitializeClient() {
		Path configDir = FabricLoader.getInstance().getConfigDir();
		ConfigManager config = new ConfigManager(configDir.resolve("cosplaynames.json"), LOGGER::warn);
		config.load();
		configManager = config;
		ArmorVisibilityButtons.register(config);

		// With debugLogging on, messages are raised to INFO so they show up in the normal game log.
		Consumer<String> debug = message -> {
			if (config.get().debugLogging) {
				LOGGER.info("[debug] {}", message);
			} else {
				LOGGER.debug(message);
			}
		};

		ThreadPoolExecutor executor = createExecutor();
		LongSupplier clock = System::currentTimeMillis;
		TextureFiles files = new TextureFiles(configDir.resolve("cosplaynames-textures"));
		DiskSkinCache disk = new DiskSkinCache(configDir.resolve("cosplaynames-cache.json"), executor, debug);
		disk.load();

		HttpFetcher http = new HttpFetcher(executor, clock, debug, TIMEOUT_MS);
		MojangApi mojang = new MojangApi(http, clock, MojangApi.API, MojangApi.SESSION);
		SkinService skins = new SkinService(
				List.of(new SkinMcSkinSource(http, mojang, files, SkinPixels::looksSlim, SkinMcSkinSource.BASE),
						new MojangSkinSource(mojang)),
				() -> config.get().preferredSource,
				disk, files, http, TextureUrls.TRUSTED, executor, clock, debug);

		AtomicBoolean checkingConfig = new AtomicBoolean();
		AtomicInteger ticks = new AtomicInteger();

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (ticks.incrementAndGet() % CONFIG_CHECK_TICKS == 0 && checkingConfig.compareAndSet(false, true)) {
				try {
					executor.execute(() -> {
						try {
							config.reloadIfChanged();
						} finally {
							checkingConfig.set(false);
						}
					});
				} catch (RejectedExecutionException e) {
					checkingConfig.set(false);
				}
			}

			CosplayTracker tracker = CosplayTracker.instance();

			if (tracker == null) {
				tracker = CosplayTracker.create(client, config::get, skins, files, debug);
			}

			tracker.tick(client);
		});

		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> disk.save());
	}

	private static ThreadPoolExecutor createExecutor() {
		AtomicInteger number = new AtomicInteger();
		ThreadPoolExecutor executor = new ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS,
				new LinkedBlockingQueue<>(256), task -> {
					Thread thread = new Thread(task, "CosplayNames-" + number.incrementAndGet());
					thread.setDaemon(true);
					return thread;
				});
		executor.allowCoreThreadTimeOut(true);
		return executor;
	}
}
