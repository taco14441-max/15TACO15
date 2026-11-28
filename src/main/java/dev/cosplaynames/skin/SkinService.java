package dev.cosplaynames.skin;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Resolves nicknames: memory cache, then fresh disk entries, then the sources in order of preference, then
 * stale disk entries. Concurrent requests for a name share one lookup. Safe to call from the render thread.
 */
public final class SkinService {
	public static final long POSITIVE_TTL_MS = 30 * 60_000;
	public static final long NEGATIVE_TTL_MS = 5 * 60_000;
	/** How long to wait before retrying after a temporary failure. */
	public static final long RETRY_MS = 60_000;

	public enum Status {
		/** {@code skin} is set and its files are on disk. */
		FOUND,
		/** The name has no skin. */
		NOT_FOUND,
		/** Nothing could be determined right now. */
		UNAVAILABLE
	}

	public record Resolution(Status status, ResolvedSkin skin, long expiresAt) {
	}

	private final List<SkinSource> sources;
	private final Supplier<String> preferred;
	private final DiskSkinCache disk;
	private final TextureFiles files;
	private final HttpFetcher http;
	private final Function<String, Optional<URI>> textureUrls;
	private final Executor executor;
	private final LongSupplier clock;
	private final Consumer<String> debug;
	private final Map<String, Resolution> memory = new ConcurrentHashMap<>();
	private final Map<String, CompletableFuture<Resolution>> inFlight = new ConcurrentHashMap<>();
	private volatile long freshAfter = Long.MIN_VALUE;

	public SkinService(List<SkinSource> sources, Supplier<String> preferred, DiskSkinCache disk, TextureFiles files,
			HttpFetcher http, Function<String, Optional<URI>> textureUrls, Executor executor, LongSupplier clock,
			Consumer<String> debug) {
		this.sources = List.copyOf(sources);
		this.preferred = preferred;
		this.disk = disk;
		this.files = files;
		this.http = http;
		this.textureUrls = textureUrls;
		this.executor = executor;
		this.clock = clock;
		this.debug = debug;
	}

	/** The future always completes normally. */
	public CompletableFuture<Resolution> resolve(String name) {
		String key = name.toLowerCase(Locale.ROOT);
		Resolution cached = memory.get(key);

		if (cached != null && cached.expiresAt() > clock.getAsLong()) {
			return CompletableFuture.completedFuture(cached);
		}

		CompletableFuture<Resolution> result = new CompletableFuture<>();
		CompletableFuture<Resolution> running = inFlight.putIfAbsent(key, result);

		if (running != null) {
			return running;
		}

		try {
			executor.execute(() -> start(key, result));
		} catch (RejectedExecutionException e) {
			finish(key, result, unavailable());
		}

		return result;
	}

	/** Stops treating anything cached so far as fresh, for example after the preferred source changed. */
	public void invalidate() {
		freshAfter = clock.getAsLong();
		memory.clear();
	}

	private void start(String key, CompletableFuture<Resolution> result) {
		try {
			DiskSkinCache.Entry entry = disk.get(key);

			if (entry != null && entry.timestamp() > freshAfter) {
				long ttl = entry.skin() == null ? NEGATIVE_TTL_MS : POSITIVE_TTL_MS;
				long expiresAt = entry.timestamp() + ttl;
				long now = clock.getAsLong();

				// The upper bound guards against timestamps from a clock that was ahead.
				if (expiresAt > now && expiresAt <= now + ttl) {
					if (entry.skin() == null) {
						finish(key, result, new Resolution(Status.NOT_FOUND, null, expiresAt));
						return;
					}

					if (filesPresent(entry.skin())) {
						finish(key, result, new Resolution(Status.FOUND, entry.skin(), expiresAt));
						return;
					}
				}
			}

			attempt(key, ordered(), 0, new Failures(), result);
		} catch (RuntimeException e) {
			debug.accept("Resolving " + key + " failed: " + e);
			finish(key, result, unavailable());
		}
	}

	private static final class Failures {
		boolean temporary;
		boolean noSuchAccount;
	}

	private void attempt(String key, List<SkinSource> order, int index, Failures failures,
			CompletableFuture<Resolution> result) {
		if (index >= order.size()) {
			fallBack(key, failures, result);
			return;
		}

		SkinSource source = order.get(index);
		CompletableFuture<ResolvedSkin> lookup;

		try {
			lookup = source.resolve(key).thenCompose(this::fetchTextures);
		} catch (RuntimeException e) {
			lookup = CompletableFuture.failedFuture(e);
		}

		lookup.whenComplete((skin, error) -> {
			try {
				if (skin != null) {
					long now = clock.getAsLong();
					disk.put(key, new DiskSkinCache.Entry(skin, now));
					finish(key, result, new Resolution(Status.FOUND, skin, now + POSITIVE_TTL_MS));
					return;
				}

				Throwable cause = error instanceof CompletionException && error.getCause() != null
						? error.getCause() : error;
				debug.accept(source.id() + " could not resolve " + key + ": " + cause);

				if (cause instanceof SkinNotFoundException notFound) {
					failures.noSuchAccount |= notFound.authoritative();
				} else {
					failures.temporary = true;
				}

				attempt(key, order, index + 1, failures, result);
			} catch (RuntimeException e) {
				debug.accept("Resolving " + key + " failed: " + e);
				finish(key, result, unavailable());
			}
		});
	}

	private void fallBack(String key, Failures failures, CompletableFuture<Resolution> result) {
		long now = clock.getAsLong();

		if (failures.noSuchAccount || !failures.temporary) {
			disk.put(key, new DiskSkinCache.Entry(null, now));
			finish(key, result, new Resolution(Status.NOT_FOUND, null, now + NEGATIVE_TTL_MS));
			return;
		}

		DiskSkinCache.Entry stale = disk.get(key);

		if (stale != null && stale.skin() != null && filesPresent(stale.skin())) {
			finish(key, result, new Resolution(Status.FOUND, stale.skin(), now + RETRY_MS));
		} else {
			finish(key, result, unavailable());
		}
	}

	private CompletableFuture<ResolvedSkin> fetchTextures(ResolvedSkin skin) {
		CompletableFuture<ResolvedSkin> withSkin = files.exists(skin.skinHash())
				? CompletableFuture.completedFuture(skin)
				: download(skin.skinUrl(), false).thenApply(skin::withSkinHash);

		return withSkin.thenCompose(current -> {
			if (current.capeUrl() == null || files.exists(current.capeHash())) {
				return CompletableFuture.completedFuture(current);
			}

			// A broken cape is not a reason to lose the skin.
			return download(current.capeUrl(), true).handle((hash, error) ->
					hash != null ? current.withCape(current.capeUrl(), hash) : current.withCape(null, null));
		});
	}

	private CompletableFuture<String> download(String url, boolean cape) {
		Optional<URI> uri = textureUrls.apply(url);

		if (uri.isEmpty()) {
			return CompletableFuture.failedFuture(new SkinUnavailableException("Untrusted texture URL: " + url));
		}

		return http.get(uri.get(), HttpFetcher.BROWSER_USER_AGENT).thenApply(response -> {
			boolean valid = response.status() == 200
					&& (cape ? TextureFiles.isCape(response.body()) : TextureFiles.isSkin(response.body()));

			if (!valid) {
				throw new SkinUnavailableException("Bad texture at " + url + " (HTTP " + response.status() + ")");
			}

			return files.store(response.body());
		});
	}

	private boolean filesPresent(ResolvedSkin skin) {
		return files.exists(skin.skinHash()) && (skin.capeHash() == null || files.exists(skin.capeHash()));
	}

	private List<SkinSource> ordered() {
		String first = preferred.get();
		List<SkinSource> order = new ArrayList<>(sources);
		// Stable sort: the preferred source moves to the front, the rest keep their order.
		order.sort((a, b) -> Boolean.compare(!a.id().equals(first), !b.id().equals(first)));
		return order;
	}

	private Resolution unavailable() {
		return new Resolution(Status.UNAVAILABLE, null, clock.getAsLong() + RETRY_MS);
	}

	private void finish(String key, CompletableFuture<Resolution> result, Resolution resolution) {
		memory.put(key, resolution);
		inFlight.remove(key, result);
		result.complete(resolution);
	}
}
