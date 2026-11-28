package dev.cosplaynames.skin;

import java.util.function.LongSupplier;

/**
 * Per-host circuit breaker. A 429 opens it for an exponentially growing time; repeated other failures open it
 * briefly. While open, requests fail immediately and no thread ever sleeps.
 */
final class HostBreaker {
	static final long FIRST_BACKOFF_MS = 2_000;
	static final long MAX_BACKOFF_MS = 5 * 60_000;
	static final long FAILURE_OPEN_MS = 30_000;
	static final int FAILURE_THRESHOLD = 3;

	private final LongSupplier clock;
	private long openUntil;
	private int rateLimitStrikes;
	private int failures;

	HostBreaker(LongSupplier clock) {
		this.clock = clock;
	}

	synchronized long remainingMs() {
		return Math.max(0, openUntil - clock.getAsLong());
	}

	synchronized void rateLimited(long retryAfterMs) {
		// Requests already in flight when the first 429 arrived must not escalate the backoff.
		if (remainingMs() == 0) {
			rateLimitStrikes = Math.min(rateLimitStrikes + 1, 20);
		}

		long backoff = Math.min(FIRST_BACKOFF_MS << Math.max(0, rateLimitStrikes - 1), MAX_BACKOFF_MS);
		long wait = Math.max(backoff, Math.min(retryAfterMs, 2 * MAX_BACKOFF_MS));
		openUntil = Math.max(openUntil, clock.getAsLong() + wait);
	}

	synchronized void failed() {
		if (++failures >= FAILURE_THRESHOLD) {
			openUntil = Math.max(openUntil, clock.getAsLong() + FAILURE_OPEN_MS);
		}
	}

	synchronized void succeeded() {
		failures = 0;
		rateLimitStrikes = 0;
	}
}
