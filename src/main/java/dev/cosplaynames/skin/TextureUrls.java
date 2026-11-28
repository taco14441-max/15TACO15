package dev.cosplaynames.skin;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

/** Only lets textures be downloaded from the services this mod talks to. */
public final class TextureUrls {
	/** Accepts Mojang and SkinMC hosts, upgrading Mojang's plain-HTTP texture links to HTTPS. */
	public static final Function<String, Optional<URI>> TRUSTED = TextureUrls::trusted;

	private TextureUrls() {
	}

	private static Optional<URI> trusted(String url) {
		if (url == null) {
			return Optional.empty();
		}

		try {
			URI uri = new URI(url);
			String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
			boolean mojang = host.equals("textures.minecraft.net");
			boolean skinmc = host.equals("skinmc.net") || host.endsWith(".skinmc.net");

			if (uri.getUserInfo() != null || uri.getPort() != -1 || !(mojang || skinmc)) {
				return Optional.empty();
			}

			if ("https".equalsIgnoreCase(uri.getScheme())) {
				return Optional.of(uri);
			}

			if (mojang && "http".equalsIgnoreCase(uri.getScheme())) {
				return Optional.of(new URI("https", host, uri.getPath(), uri.getQuery(), null));
			}

			return Optional.empty();
		} catch (URISyntaxException e) {
			return Optional.empty();
		}
	}
}
