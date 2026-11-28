package dev.cosplaynames.skin;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** The persistent cache, a JSON object keyed by lower-case nickname. */
public final class DiskSkinCache {
	static final int MAX_ENTRIES = 1000;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** {@code skin} is null for a negative entry. */
	public record Entry(ResolvedSkin skin, long timestamp) {
	}

	/** The JSON shape of one entry. */
	private static final class Stored {
		String uuid;
		String textureUrl;
		String model;
		String capeUrl;
		String skinHash;
		String capeHash;
		String source;
		boolean negative;
		long timestamp;
	}

	private final Path file;
	private final Executor executor;
	private final Consumer<String> debug;
	private final Map<String, Entry> entries = new ConcurrentHashMap<>();
	private final AtomicBoolean savePending = new AtomicBoolean();

	public DiskSkinCache(Path file, Executor executor, Consumer<String> debug) {
		this.file = file;
		this.executor = executor;
		this.debug = debug;
	}

	public void load() {
		if (!Files.isRegularFile(file)) {
			return;
		}

		try {
			Map<String, Stored> stored = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
					new TypeToken<Map<String, Stored>>() { }.getType());

			if (stored == null) {
				return;
			}

			stored.forEach((name, value) -> {
				Entry entry = decode(value);

				if (entry != null) {
					entries.put(name, entry);
				}
			});
		} catch (IOException | RuntimeException e) {
			debug.accept("Ignoring unreadable skin cache: " + e);
		}
	}

	public Entry get(String key) {
		return entries.get(key);
	}

	public void put(String key, Entry entry) {
		entries.put(key, entry);

		if (savePending.compareAndSet(false, true)) {
			try {
				executor.execute(this::save);
			} catch (RejectedExecutionException e) {
				savePending.set(false);
			}
		}
	}

	public synchronized void save() {
		savePending.set(false);
		Map<String, Stored> stored = new TreeMap<>();

		prune();
		entries.forEach((name, entry) -> stored.put(name, encode(entry)));

		try {
			Path parent = file.toAbsolutePath().getParent();
			Files.createDirectories(parent);
			Path temp = Files.createTempFile(parent, "cosplaynames", ".tmp");

			try {
				Files.writeString(temp, GSON.toJson(stored), StandardCharsets.UTF_8);

				try {
					Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
				} catch (AtomicMoveNotSupportedException e) {
					Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
				}
			} finally {
				Files.deleteIfExists(temp);
			}
		} catch (IOException e) {
			debug.accept("Could not save the skin cache: " + e);
		}
	}

	private void prune() {
		int excess = entries.size() - MAX_ENTRIES;

		if (excess > 0) {
			new HashMap<>(entries).entrySet().stream()
					.sorted(Comparator.comparingLong(e -> e.getValue().timestamp()))
					.limit(excess)
					.forEach(e -> entries.remove(e.getKey(), e.getValue()));
		}
	}

	private static Stored encode(Entry entry) {
		Stored stored = new Stored();
		stored.timestamp = entry.timestamp();
		ResolvedSkin skin = entry.skin();

		if (skin == null) {
			stored.negative = true;
		} else {
			stored.uuid = skin.uuid().toString();
			stored.textureUrl = skin.skinUrl();
			stored.model = skin.model().name();
			stored.capeUrl = skin.capeUrl();
			stored.skinHash = skin.skinHash();
			stored.capeHash = skin.capeHash();
			stored.source = skin.source();
		}

		return stored;
	}

	private static Entry decode(Stored stored) {
		if (stored == null) {
			return null;
		}

		if (stored.negative) {
			return new Entry(null, stored.timestamp);
		}

		try {
			if (stored.textureUrl == null || stored.skinHash == null) {
				return null;
			}

			return new Entry(new ResolvedSkin(UUID.fromString(stored.uuid), stored.textureUrl,
					SkinModel.valueOf(stored.model), stored.capeUrl, stored.skinHash, stored.capeHash,
					stored.source), stored.timestamp);
		} catch (RuntimeException e) {
			return null;
		}
	}
}
