package dev.cosplaynames.skin;

import java.util.concurrent.CompletableFuture;

/** One backend that can turn a nickname into a skin. */
public interface SkinSource {
	/** Matches the {@code preferredSource} config value. */
	String id();

	/**
	 * Never blocks. The future fails with {@link SkinNotFoundException} if this backend has no skin for the
	 * name, and with any other exception if it could not tell.
	 */
	CompletableFuture<ResolvedSkin> resolve(String name);
}
