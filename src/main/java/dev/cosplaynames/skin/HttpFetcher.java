package dev.cosplaynames.skin;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** Asynchronous GET requests with timeouts, a size limit and per-host back-off. */
public final class HttpFetcher {
	public static final String MOD_USER_AGENT = "CosplayNames/1.0 (Minecraft client mod)";
	public static final String BROWSER_USER_AGENT =
			"Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0";

	private static final int MAX_BYTES = 2 * 1024 * 1024;
	private static final long MAX_TRANSFER_MS = 20_000;

	public record Response(int status, byte[] body) {
	}

	private final Executor executor;
	private final LongSupplier clock;
	private final Consumer<String> debug;
	private final int timeoutMs;
	private final Map<String, HostBreaker> breakers = new ConcurrentHashMap<>();

	public HttpFetcher(Executor executor, LongSupplier clock, Consumer<String> debug, int timeoutMs) {
		this.executor = executor;
		this.clock = clock;
		this.debug = debug;
		this.timeoutMs = timeoutMs;
	}

	/** Succeeds for any status except 429 and 5xx, which fail with {@link SkinUnavailableException}. */
	public CompletableFuture<Response> get(URI uri, String userAgent) {
		try {
			return CompletableFuture.supplyAsync(() -> getBlocking(uri, userAgent), executor);
		} catch (RejectedExecutionException e) {
			return CompletableFuture.failedFuture(new SkinUnavailableException("Request queue is full", e));
		}
	}

	private Response getBlocking(URI uri, String userAgent) {
		String host = uri.getAuthority();
		HostBreaker breaker = breakers.computeIfAbsent(host, key -> new HostBreaker(clock));
		long wait = breaker.remainingMs();

		if (wait > 0) {
			throw new SkinUnavailableException("Backing off from " + host + " for another " + wait + " ms");
		}

		HttpURLConnection connection = null;

		try {
			connection = (HttpURLConnection) uri.toURL().openConnection();
			connection.setConnectTimeout(timeoutMs);
			connection.setReadTimeout(timeoutMs);
			connection.setRequestProperty("User-Agent", userAgent);
			connection.setRequestProperty("Accept", "application/json, image/png, */*");

			int status = connection.getResponseCode();
			debug.accept("GET " + uri + " -> " + status);

			if (status == 429) {
				breaker.rateLimited(retryAfterMs(connection.getHeaderField("Retry-After")));
				throw new SkinUnavailableException("Rate limited by " + host);
			}

			if (status >= 500) {
				breaker.failed();
				throw new SkinUnavailableException("HTTP " + status + " from " + host);
			}

			byte[] body = new byte[0];

			if (status >= 200 && status < 300) {
				try (InputStream in = connection.getInputStream()) {
					body = readLimited(in);
				}
			}

			// 401 and 403 usually mean bot protection or a block: stop hammering the host.
			if (status == 401 || status == 403) {
				breaker.failed();
			} else {
				breaker.succeeded();
			}

			return new Response(status, body);
		} catch (IOException e) {
			breaker.failed();
			debug.accept("GET " + uri + " failed: " + e);
			throw new SkinUnavailableException("Request to " + host + " failed", e);
		} finally {
			if (connection != null) {
				connection.disconnect();
			}
		}
	}

	private byte[] readLimited(InputStream in) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buffer = new byte[8192];
		long deadline = System.nanoTime() + MAX_TRANSFER_MS * 1_000_000;
		int read;

		while ((read = in.read(buffer)) != -1) {
			out.write(buffer, 0, read);

			if (out.size() > MAX_BYTES || System.nanoTime() > deadline) {
				throw new IOException("Response too large or too slow");
			}
		}

		return out.toByteArray();
	}

	private static long retryAfterMs(String header) {
		if (header == null) {
			return 0;
		}

		try {
			return Math.max(0, Math.min(Long.parseLong(header.trim()), 3600)) * 1000;
		} catch (NumberFormatException e) {
			return 0;
		}
	}
}
