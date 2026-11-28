package dev.cosplaynames.skin;

/** A temporary failure: offline, rate limited, server error or an unusable response. */
public final class SkinUnavailableException extends RuntimeException {
	public SkinUnavailableException(String message) {
		super(message);
	}

	public SkinUnavailableException(String message, Throwable cause) {
		super(message, cause);
	}
}
