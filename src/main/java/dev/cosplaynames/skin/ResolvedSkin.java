package dev.cosplaynames.skin;

import java.util.UUID;

/**
 * A skin found for a nickname. The hashes name the downloaded files in {@link TextureFiles} and are null
 * until the corresponding texture has been fetched. {@code capeUrl} is null if there is no cape; the elytra
 * uses the cape texture.
 */
public record ResolvedSkin(UUID uuid, String skinUrl, SkinModel model, String capeUrl,
		String skinHash, String capeHash, String source) {

	public static ResolvedSkin unfetched(UUID uuid, String skinUrl, SkinModel model, String capeUrl, String source) {
		return new ResolvedSkin(uuid, skinUrl, model, capeUrl, null, null, source);
	}

	public ResolvedSkin withSkinHash(String hash) {
		return new ResolvedSkin(uuid, skinUrl, model, capeUrl, hash, capeHash, source);
	}

	public ResolvedSkin withCape(String url, String hash) {
		return new ResolvedSkin(uuid, skinUrl, model, url, skinHash, hash, source);
	}
}
