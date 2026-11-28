package dev.cosplaynames.skin;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/** The two public Mojang endpoints: name to UUID, and UUID to textures. */
public final class MojangApi {
	public static final URI API = URI.create("https://api.mojang.com/");
	public static final URI SESSION = URI.create("https://sessionserver.mojang.com/");

	private static final long UUID_MEMO_MS = 60_000;
	private static final Pattern RAW_UUID = Pattern.compile("^[0-9a-fA-F]{32}$");

	/** Textures of an account; {@code capeUrl} is null if it has no cape. */
	public record Profile(String skinUrl, SkinModel model, String capeUrl) {
	}

	private record Memo(UUID uuid, long expiresAt) {
	}

	private final HttpFetcher http;
	private final LongSupplier clock;
	private final URI api;
	private final URI session;
	private final Map<String, Memo> uuids = new ConcurrentHashMap<>();

	public MojangApi(HttpFetcher http, LongSupplier clock, URI api, URI session) {
		this.http = http;
		this.clock = clock;
		this.api = api;
		this.session = session;
	}

	public CompletableFuture<UUID> uuidFor(String name) {
		String key = name.toLowerCase(Locale.ROOT);
		Memo memo = uuids.get(key);

		// Remembered briefly so that falling through to the next source does not repeat the lookup.
		if (memo != null && memo.expiresAt() > clock.getAsLong()) {
			return CompletableFuture.completedFuture(memo.uuid());
		}

		return http.get(api.resolve("users/profiles/minecraft/" + name), HttpFetcher.MOD_USER_AGENT)
				.thenApply(response -> {
					if (response.status() == 404 || response.status() == 204 || response.status() == 400) {
						throw new SkinNotFoundException("No account called " + name, true);
					}

					JsonObject json = json(response, "name lookup");
					String id = string(json, "id");

					if (id == null || !RAW_UUID.matcher(id).matches()) {
						throw new SkinUnavailableException("Name lookup returned no usable id");
					}

					UUID uuid = UUID.fromString(id.replaceFirst(
							"(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5"));
					uuids.put(key, new Memo(uuid, clock.getAsLong() + UUID_MEMO_MS));
					return uuid;
				});
	}

	public CompletableFuture<Profile> profile(UUID uuid) {
		String id = uuid.toString().replace("-", "");

		return http.get(session.resolve("session/minecraft/profile/" + id), HttpFetcher.MOD_USER_AGENT)
				.thenApply(response -> {
					if (response.status() == 404 || response.status() == 204) {
						throw new SkinNotFoundException("No profile for " + uuid, false);
					}

					return parseProfile(json(response, "profile lookup"));
				});
	}

	private static Profile parseProfile(JsonObject profile) {
		try {
			String encoded = null;

			for (JsonElement element : profile.getAsJsonArray("properties")) {
				JsonObject property = element.getAsJsonObject();

				if ("textures".equals(string(property, "name"))) {
					encoded = string(property, "value");
				}
			}

			if (encoded == null) {
				throw new SkinNotFoundException("Profile has no textures", false);
			}

			String decoded = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
			JsonObject textures = JsonParser.parseString(decoded).getAsJsonObject().getAsJsonObject("textures");
			JsonObject skin = textures == null ? null : textures.getAsJsonObject("SKIN");

			if (skin == null || string(skin, "url") == null) {
				throw new SkinNotFoundException("Account uses a default skin", false);
			}

			JsonObject metadata = skin.getAsJsonObject("metadata");
			SkinModel model = metadata != null && "slim".equals(string(metadata, "model"))
					? SkinModel.SLIM : SkinModel.WIDE;
			JsonObject cape = textures.getAsJsonObject("CAPE");

			return new Profile(string(skin, "url"), model, cape == null ? null : string(cape, "url"));
		} catch (SkinNotFoundException e) {
			throw e;
		} catch (RuntimeException e) {
			throw new SkinUnavailableException("Malformed profile response", e);
		}
	}

	private static JsonObject json(HttpFetcher.Response response, String what) {
		if (response.status() != 200) {
			throw new SkinUnavailableException("HTTP " + response.status() + " from " + what);
		}

		try {
			return JsonParser.parseString(new String(response.body(), StandardCharsets.UTF_8)).getAsJsonObject();
		} catch (RuntimeException e) {
			throw new SkinUnavailableException("Malformed JSON from " + what, e);
		}
	}

	private static String string(JsonObject object, String member) {
		JsonElement element = object.get(member);
		return element != null && element.isJsonPrimitive() ? element.getAsString() : null;
	}
}
