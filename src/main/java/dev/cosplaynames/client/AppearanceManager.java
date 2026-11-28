package dev.cosplaynames.client;

import dev.cosplaynames.skin.ResolvedSkin;
import dev.cosplaynames.skin.SkinModel;
import dev.cosplaynames.skin.SkinService;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerSkinType;
import net.minecraft.util.AssetInfo;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Turns resolved skins into {@link Look}s and refreshes them when their cache entry expires. */
final class AppearanceManager {
	private static final class Appearance {
		volatile Look look;
		String signature;
		boolean pending;
		long nextCheck;
	}

	private final MinecraftClient client;
	private final SkinService skins;
	private final TextureRegistry textures;
	private final Consumer<String> debug;
	private final Map<String, Appearance> appearances = new ConcurrentHashMap<>();

	AppearanceManager(MinecraftClient client, SkinService skins, TextureRegistry textures, Consumer<String> debug) {
		this.client = client;
		this.skins = skins;
		this.textures = textures;
		this.debug = debug;
	}

	/** @return null while loading, or if the name has no usable skin */
	Look look(String key) {
		Appearance appearance = appearances.get(key);
		return appearance == null ? null : appearance.look;
	}

	/** Starts or refreshes the lookup if one is due. Cheap enough to call every tick; client thread only. */
	void request(String key) {
		Appearance appearance = appearances.computeIfAbsent(key, k -> new Appearance());

		if (appearance.pending || System.currentTimeMillis() < appearance.nextCheck) {
			return;
		}

		appearance.pending = true;
		skins.resolve(key).whenComplete((resolution, error) ->
				client.execute(() -> apply(key, appearance, resolution)));
	}

	/** Makes every name due again. */
	void recheck() {
		appearances.values().forEach(appearance -> appearance.nextCheck = 0);
	}

	private void apply(String key, Appearance appearance, SkinService.Resolution resolution) {
		if (resolution == null) {
			retryLater(appearance);
			return;
		}

		ResolvedSkin skin = resolution.skin();

		if (resolution.status() != SkinService.Status.FOUND) {
			// Keep showing an earlier skin through a temporary failure, but not if the name is gone.
			if (resolution.status() == SkinService.Status.NOT_FOUND) {
				appearance.look = null;
				appearance.signature = null;
			}

			done(appearance, resolution.expiresAt());
			return;
		}

		String signature = skin.skinHash() + "/" + skin.capeHash() + "/" + skin.model();

		if (signature.equals(appearance.signature)) {
			done(appearance, resolution.expiresAt());
			return;
		}

		try {
			CompletableFuture<AssetInfo.TextureAsset> body = textures.skin(skin.skinHash(), skin.skinUrl());
			CompletableFuture<AssetInfo.TextureAsset> cape = skin.capeHash() == null
					? CompletableFuture.completedFuture(null)
					: textures.cape(skin.capeHash(), skin.capeUrl()).exceptionally(error -> null);
			PlayerSkinType model = skin.model() == SkinModel.SLIM ? PlayerSkinType.SLIM : PlayerSkinType.WIDE;

			body.thenCombine(cape, (b, c) -> new Look(b, c, model))
					.whenComplete((look, error) -> client.execute(() -> {
						if (look != null) {
							appearance.look = look;
							appearance.signature = signature;
							done(appearance, resolution.expiresAt());
						} else {
							debug.accept("Could not load the texture for " + key + ": " + error);
							retryLater(appearance);
						}
					}));
		} catch (RuntimeException e) {
			debug.accept("Could not load the texture for " + key + ": " + e);
			retryLater(appearance);
		}
	}

	private static void done(Appearance appearance, long nextCheck) {
		appearance.pending = false;
		appearance.nextCheck = nextCheck;
	}

	private static void retryLater(Appearance appearance) {
		done(appearance, System.currentTimeMillis() + SkinService.RETRY_MS);
	}
}
