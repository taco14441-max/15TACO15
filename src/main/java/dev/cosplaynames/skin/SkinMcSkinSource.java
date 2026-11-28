package dev.cosplaynames.skin;

import java.net.URI;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/**
 * SkinMC, using the endpoints its documentation and third-party mods show:
 *
 * <ul>
 * <li>{@code GET /api/v1/skins/uuid/<uuid>}: a player's current skin file</li>
 * <li>{@code GET /api/v1/skinmcCape/<uuid>}: a player's SkinMC cape</li>
 * </ul>
 *
 * No documented endpoint maps a name to a skin, so the UUID comes from Mojang. Mojang's profile is also
 * asked, on a best-effort basis, for the arm model and the official cape. The response format has not been
 * checked against the live service; anything other than a skin-sized PNG counts as a failure, and the next
 * source takes over.
 */
public final class SkinMcSkinSource implements SkinSource {
	public static final URI BASE = URI.create("https://skinmc.net/api/v1/");

	private final HttpFetcher http;
	private final MojangApi mojang;
	private final TextureFiles files;
	private final Predicate<byte[]> looksSlim;
	private final URI base;

	/** @param looksSlim judges the arm model from the skin's pixels, for when Mojang cannot say */
	public SkinMcSkinSource(HttpFetcher http, MojangApi mojang, TextureFiles files,
			Predicate<byte[]> looksSlim, URI base) {
		this.http = http;
		this.mojang = mojang;
		this.files = files;
		this.looksSlim = looksSlim;
		this.base = base;
	}

	@Override
	public String id() {
		return "skinmc";
	}

	@Override
	public CompletableFuture<ResolvedSkin> resolve(String name) {
		return mojang.uuidFor(name).thenCompose(this::skinOf);
	}

	private CompletableFuture<ResolvedSkin> skinOf(UUID uuid) {
		URI skinUri = base.resolve("skins/uuid/" + uuid);

		return http.get(skinUri, HttpFetcher.BROWSER_USER_AGENT).thenCompose(response -> {
			if (response.status() == 404 || response.status() == 204) {
				throw new SkinNotFoundException("SkinMC has no skin for " + uuid, false);
			}

			if (response.status() != 200 || !TextureFiles.isSkin(response.body())) {
				throw new SkinUnavailableException(
						"SkinMC did not return a skin file (HTTP " + response.status() + ")");
			}

			byte[] png = response.body();
			String hash = files.store(png);

			return mojang.profile(uuid)
					.handle((profile, error) -> ResolvedSkin.unfetched(
							uuid,
							skinUri.toString(),
							profile != null ? profile.model() : slim(png),
							profile != null ? profile.capeUrl() : null,
							id()).withSkinHash(hash))
					.thenCompose(this::addSkinMcCape);
		});
	}

	private SkinModel slim(byte[] png) {
		return looksSlim.test(png) ? SkinModel.SLIM : SkinModel.WIDE;
	}

	/** An official cape wins; otherwise use the SkinMC cape if there is one. Never fails. */
	private CompletableFuture<ResolvedSkin> addSkinMcCape(ResolvedSkin skin) {
		if (skin.capeUrl() != null) {
			return CompletableFuture.completedFuture(skin);
		}

		URI capeUri = base.resolve("skinmcCape/" + skin.uuid());

		return http.get(capeUri, HttpFetcher.BROWSER_USER_AGENT).handle((response, error) -> {
			if (response == null || response.status() != 200 || !TextureFiles.isCape(response.body())) {
				return skin;
			}

			try {
				return skin.withCape(capeUri.toString(), files.store(response.body()));
			} catch (RuntimeException e) {
				return skin;
			}
		});
	}
}
