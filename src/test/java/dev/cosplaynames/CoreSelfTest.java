package dev.cosplaynames;

import com.sun.net.httpserver.HttpServer;

import dev.cosplaynames.config.ConfigManager;
import dev.cosplaynames.skin.DiskSkinCache;
import dev.cosplaynames.skin.HttpFetcher;
import dev.cosplaynames.skin.MojangApi;
import dev.cosplaynames.skin.MojangSkinSource;
import dev.cosplaynames.skin.SkinMcSkinSource;
import dev.cosplaynames.skin.SkinModel;
import dev.cosplaynames.skin.SkinService;
import dev.cosplaynames.skin.SkinService.Resolution;
import dev.cosplaynames.skin.SkinService.Status;
import dev.cosplaynames.skin.TextureFiles;
import dev.cosplaynames.skin.TextureUrls;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Plain-Java tests against a fake Mojang/SkinMC server. Run with {@code ./gradlew coreTest}. */
public final class CoreSelfTest {
	private static final String ID = "069a79f444e94726a5befca90e38aaf5";
	private static final String UUID_TEXT = "069a79f4-44e9-4726-a5be-fca90e38aaf5";

	private static int checks;

	/** Path to canned reply; anything unknown is a 404. */
	private static final Map<String, Reply> REPLIES = new ConcurrentHashMap<>();
	private static final Map<String, AtomicInteger> HITS = new ConcurrentHashMap<>();
	private static String origin;

	private record Reply(int status, byte[] body, long delayMs) {
		static Reply ok(byte[] body) {
			return new Reply(200, body, 0);
		}

		static Reply status(int status) {
			return new Reply(status, new byte[0], 0);
		}
	}

	public static void main(String[] args) throws Exception {
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		ExecutorService serverThreads = Executors.newCachedThreadPool();
		server.setExecutor(serverThreads);
		server.createContext("/", exchange -> {
			String path = exchange.getRequestURI().getPath();
			HITS.computeIfAbsent(path, p -> new AtomicInteger()).incrementAndGet();
			Reply reply = REPLIES.getOrDefault(path, Reply.status(404));

			try {
				Thread.sleep(reply.delayMs());
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}

			exchange.sendResponseHeaders(reply.status(), reply.body().length == 0 ? -1 : reply.body().length);
			exchange.getResponseBody().write(reply.body());
			exchange.close();
		});
		server.start();
		origin = "http://127.0.0.1:" + server.getAddress().getPort();

		try {
			names();
			config();
			textureRules();
			skinMcFirst();
			fallsBackToMojang();
			preferenceOrder();
			notFound();
			offlineUsesStaleCache();
			offlineWithoutCache();
			rateLimit();
			circuitBreaker();
			timeout();
			deduplicates();
			System.out.println("All " + checks + " checks passed.");
		} finally {
			server.stop(0);
			serverThreads.shutdownNow();
		}
	}

	private static void names() {
		equal(NameParser.parse("Notch"), Optional.of("Notch"), "bare name");
		equal(NameParser.parse("  skin:Notch "), Optional.of("Notch"), "skin prefix");
		equal(NameParser.parse("NICK: jeb_"), Optional.of("jeb_"), "nick prefix, any case");
		equal(NameParser.parse("§a§lNo§rtch§"), Optional.of("Notch"), "formatting codes");
		equal(NameParser.parse("abc"), Optional.of("abc"), "3 characters");
		equal(NameParser.parse("abcdefghijklmnop"), Optional.of("abcdefghijklmnop"), "16 characters");

		for (String bad : new String[] {null, "", "ab", "abcdefghijklmnopq", "My Helmet", "skin:", "skin:ab",
				"cape:Notch", "Nötch", "Notch!", "../x"}) {
			equal(NameParser.parse(bad), Optional.empty(), "invalid: " + bad);
		}
	}

	private static void config() throws IOException {
		Path file = Files.createTempDirectory("cfg").resolve("cosplaynames.json");
		List<String> warnings = new ArrayList<>();
		ConfigManager manager = new ConfigManager(file, warnings::add);
		manager.load();
		check(Files.exists(file), "default file written");
		equal(manager.get().slotPriority, List.of("head", "chest", "legs", "feet"), "default priority");
		check(manager.get().enabled && manager.get().affectTabList && manager.get().applyToSelf
				&& !manager.get().affectArmorStands && !manager.get().debugLogging, "default flags");
		check(!manager.reloadIfChanged(), "unchanged file");

		Files.writeString(file, "{\"slotPriority\":[\"FEET\",\"bogus\",null,\"head\",\"feet\"],"
				+ "\"preferredSource\":\"Mojang\",\"applyToSelf\":false}");
		check(manager.reloadIfChanged(), "edit picked up");
		equal(manager.get().slotPriority, List.of("feet", "head"), "sanitized priority");
		equal(manager.get().preferredSource, "mojang", "source");
		check(!manager.get().applyToSelf && manager.get().affectTabList, "missing keys keep defaults");

		Files.writeString(file, "{ not json");
		check(!manager.reloadIfChanged(), "invalid file rejected");
		equal(manager.get().preferredSource, "mojang", "previous settings kept");
		equal(warnings.size(), 1, "one warning");

		Files.writeString(file, "{\"applyToSelf\":false}");
		manager.update(settings -> settings.hiddenArmor.add("head"));
		equal(manager.get().hiddenArmor, List.of("head"), "update applied");
		check(!manager.get().applyToSelf, "update keeps a pending hand edit");
		check(!manager.reloadIfChanged(), "own save is not seen as an edit");
		ConfigManager reopened = new ConfigManager(file, warnings::add);
		reopened.load();
		equal(reopened.get().hiddenArmor, List.of("head"), "update saved");
		manager.update(settings -> settings.hiddenArmor.remove("head"));
		equal(manager.get().hiddenArmor, List.of(), "shown again");
		Files.writeString(file, "{\"hiddenArmor\":[\"HEAD\",\"hat\",null,\"head\"]}");
		manager.reloadIfChanged();
		equal(manager.get().hiddenArmor, List.of("head"), "sanitized hidden armor");

		Files.writeString(file, "{\"slotPriority\":null,\"preferredSource\":null}");
		manager.reloadIfChanged();
		equal(manager.get().slotPriority.size(), 4, "null priority");
		equal(manager.get().preferredSource, "skinmc", "null source");
	}

	private static void textureRules() {
		check(TextureFiles.isSkin(png(64, 64, 1)) && TextureFiles.isSkin(png(64, 32, 1)), "skin sizes");
		check(!TextureFiles.isSkin(png(128, 128, 1)) && !TextureFiles.isSkin("<html>".getBytes()), "not skins");
		check(TextureFiles.isCape(png(64, 32, 1)) && !TextureFiles.isCape(png(64, 64, 1)), "cape sizes");
		equal(TextureUrls.TRUSTED.apply("http://textures.minecraft.net/texture/ab"),
				Optional.of(URI.create("https://textures.minecraft.net/texture/ab")), "https upgrade");
		check(TextureUrls.TRUSTED.apply("https://skinmc.net/api/v1/x").isPresent(), "skinmc allowed");

		for (String bad : new String[] {"http://skinmc.net/x", "https://evil.example/x", "file:///etc/passwd",
				"https://skinmc.net.evil.example/x", "https://a@textures.minecraft.net/x", "not a url", null}) {
			check(TextureUrls.TRUSTED.apply(bad).isEmpty(), "untrusted: " + bad);
		}
	}

	private static void skinMcFirst() throws Exception {
		serveMojang(true);
		REPLIES.put("/skinmc/skins/uuid/" + UUID_TEXT, Reply.ok(png(64, 64, 2)));

		try (Rig rig = new Rig()) {
			Resolution result = rig.resolve("Notch");
			equal(result.status(), Status.FOUND, "found");
			equal(result.skin().source(), "skinmc", "source");
			equal(result.skin().model(), SkinModel.SLIM, "model from Mojang metadata");
			check(rig.files.exists(result.skin().skinHash()), "skin on disk");
			check(rig.files.exists(result.skin().capeHash()), "official cape on disk");
			equal(hits("/skinmc/skins/uuid/" + UUID_TEXT), 1, "downloaded once");
			rig.resolve("nOtCh");
			equal(hits("/skinmc/skins/uuid/" + UUID_TEXT), 1, "memory cache ignores case");

			rig.disk.save();

			try (Rig restarted = new Rig(rig.dir, rig.clock)) {
				HITS.clear();
				Resolution again = restarted.resolve("Notch");
				equal(again.skin(), result.skin(), "disk cache round trip");
				check(HITS.isEmpty(), "fresh disk entry needs no request");

				restarted.service.invalidate();
				rig.clock.addAndGet(1);
				restarted.resolve("Notch");
				check(!HITS.isEmpty(), "invalidate forces a new lookup");
			}
		}

		// No session server: the SkinMC skin still works, with a SkinMC cape and the pixel-based model.
		REPLIES.remove("/session/session/minecraft/profile/" + ID);
		REPLIES.put("/skinmc/skinmcCape/" + UUID_TEXT, Reply.ok(png(64, 32, 7)));

		try (Rig rig = new Rig()) {
			Resolution result = rig.resolve("Notch");
			equal(result.status(), Status.FOUND, "found without profile");
			equal(result.skin().model(), SkinModel.WIDE, "model from detector");
			check(rig.files.exists(result.skin().capeHash()), "SkinMC cape");
		}
	}

	private static void fallsBackToMojang() throws Exception {
		for (Reply bad : new Reply[] {Reply.status(403), Reply.status(404), Reply.status(500),
				Reply.ok("<html>challenge</html>".getBytes())}) {
			serveMojang(false);
			REPLIES.put("/skinmc/skins/uuid/" + UUID_TEXT, bad);

			try (Rig rig = new Rig()) {
				Resolution result = rig.resolve("Notch");
				equal(result.status(), Status.FOUND, "fallback after " + bad.status());
				equal(result.skin().source(), "mojang", "mojang used");
				equal(result.skin().capeHash(), null, "no cape");
				equal(hits("/api/users/profiles/minecraft/notch"), 1, "name looked up once");
			}
		}

		// A missing cape file must not cost the skin.
		serveMojang(true);
		REPLIES.remove("/textures/cape");

		try (Rig rig = new Rig()) {
			rig.preferred = "mojang";
			Resolution result = rig.resolve("Notch");
			equal(result.status(), Status.FOUND, "skin survives broken cape");
			equal(result.skin().capeUrl(), null, "cape dropped");
		}
	}

	private static void preferenceOrder() throws Exception {
		serveMojang(false);
		REPLIES.put("/skinmc/skins/uuid/" + UUID_TEXT, Reply.ok(png(64, 64, 2)));

		try (Rig rig = new Rig()) {
			rig.preferred = "mojang";
			equal(rig.resolve("Notch").skin().source(), "mojang", "preferred source");
			equal(hits("/skinmc/skins/uuid/" + UUID_TEXT), 0, "SkinMC not contacted");
		}
	}

	private static void notFound() throws Exception {
		reset();

		try (Rig rig = new Rig()) {
			equal(rig.resolve("Nobody").status(), Status.NOT_FOUND, "unknown name");
			rig.resolve("Nobody");
			rig.clock.addAndGet(SkinService.NEGATIVE_TTL_MS - 1);
			rig.resolve("Nobody");
			// Once per source on the first attempt (failures are not memoised), then cached.
			equal(hits("/api/users/profiles/minecraft/nobody"), 2, "negative entry cached");
			rig.clock.addAndGet(2);
			rig.resolve("Nobody");
			equal(hits("/api/users/profiles/minecraft/nobody"), 4, "negative entry expires");
		}
	}

	private static void offlineUsesStaleCache() throws Exception {
		serveMojang(false);

		try (Rig rig = new Rig()) {
			Resolution first = rig.resolve("Notch");
			rig.disk.save();
			reset();
			REPLIES.put("/api/users/profiles/minecraft/notch", Reply.status(500));
			rig.clock.addAndGet(SkinService.POSITIVE_TTL_MS + 1);
			Resolution stale = rig.resolve("Notch");
			equal(stale.status(), Status.FOUND, "stale entry used");
			equal(stale.skin(), first.skin(), "same skin");
			equal(stale.expiresAt(), rig.clock.get() + SkinService.RETRY_MS, "retried soon");

			// An account that no longer exists must not keep its old skin.
			reset();
			rig.clock.addAndGet(5 * 60_000);
			equal(rig.resolve("Notch").status(), Status.NOT_FOUND, "renamed account");
		}
	}

	private static void offlineWithoutCache() throws Exception {
		reset();
		REPLIES.put("/api/users/profiles/minecraft/notch", Reply.status(500));

		try (Rig rig = new Rig()) {
			equal(rig.resolve("Notch").status(), Status.UNAVAILABLE, "unavailable");
			rig.disk.save();
			equal(rig.disk.get("notch"), null, "temporary failures are not persisted");
		}
	}

	private static void rateLimit() throws Exception {
		reset();
		String path = "/api/users/profiles/minecraft/notch";
		REPLIES.put(path, Reply.status(429));

		try (Rig rig = new Rig()) {
			equal(rig.resolve("Notch").status(), Status.UNAVAILABLE, "rate limited");
			equal(hits(path), 1, "second source is held back");
			rig.service.invalidate();
			rig.clock.addAndGet(2_001);
			rig.resolve("Notch");
			equal(hits(path), 2, "retried after first back-off");
			rig.service.invalidate();
			rig.clock.addAndGet(2_001);
			rig.resolve("Notch");
			equal(hits(path), 2, "back-off doubled");
			rig.service.invalidate();
			rig.clock.addAndGet(2_001);
			rig.resolve("Notch");
			equal(hits(path), 3, "retried after second back-off");
		}
	}

	private static void circuitBreaker() throws Exception {
		reset();
		REPLIES.put("/x", Reply.status(500));

		try (Rig rig = new Rig()) {
			URI uri = URI.create(origin + "/x");

			for (int i = 0; i < 5; i++) {
				rig.http.get(uri, "test").handle((r, e) -> null).get(5, TimeUnit.SECONDS);
			}

			equal(hits("/x"), 3, "opens after three failures");
			rig.clock.addAndGet(30_001);
			REPLIES.put("/x", Reply.ok(new byte[] {1}));
			equal(rig.http.get(uri, "test").get(5, TimeUnit.SECONDS).status(), 200, "closes again");
		}
	}

	private static void timeout() throws Exception {
		reset();
		REPLIES.put("/slow", new Reply(200, new byte[] {1}, 1_500));

		try (Rig rig = new Rig()) {
			HttpFetcher quick = new HttpFetcher(rig.executor, rig.clock::get, message -> { }, 200);
			CompletableFuture<?> request = quick.get(URI.create(origin + "/slow"), "test");
			check(request.handle((r, e) -> e != null).get(5, TimeUnit.SECONDS), "read timeout");
		}
	}

	private static void deduplicates() throws Exception {
		serveMojang(false);
		REPLIES.put("/api/users/profiles/minecraft/notch", new Reply(200, nameReply(), 300));

		try (Rig rig = new Rig()) {
			rig.preferred = "mojang";
			CompletableFuture<Resolution> a = rig.service.resolve("Notch");
			CompletableFuture<Resolution> b = rig.service.resolve("NOTCH");
			check(a == b, "one in-flight lookup");
			check(!a.isDone(), "does not block the caller");
			a.get(5, TimeUnit.SECONDS);
			equal(hits("/api/users/profiles/minecraft/notch"), 1, "one request");
		}
	}

	private static void reset() {
		REPLIES.clear();
		HITS.clear();
	}

	private static byte[] nameReply() {
		return ("{\"id\":\"" + ID + "\",\"name\":\"Notch\"}").getBytes(StandardCharsets.UTF_8);
	}

	private static void serveMojang(boolean slimWithCape) {
		reset();
		String textures = "{\"textures\":{\"SKIN\":{\"url\":\"" + origin + "/textures/skin\""
				+ (slimWithCape ? ",\"metadata\":{\"model\":\"slim\"}}" : "}")
				+ (slimWithCape ? ",\"CAPE\":{\"url\":\"" + origin + "/textures/cape\"}" : "") + "}}";
		String profile = "{\"id\":\"" + ID + "\",\"properties\":[{\"name\":\"textures\",\"value\":\""
				+ Base64.getEncoder().encodeToString(textures.getBytes(StandardCharsets.UTF_8)) + "\"}]}";
		REPLIES.put("/api/users/profiles/minecraft/notch", Reply.ok(nameReply()));
		REPLIES.put("/session/session/minecraft/profile/" + ID,
				Reply.ok(profile.getBytes(StandardCharsets.UTF_8)));
		REPLIES.put("/textures/skin", Reply.ok(png(64, 64, 3)));
		REPLIES.put("/textures/cape", Reply.ok(png(64, 32, 4)));
	}

	/** Just enough of a PNG for the header check; {@code salt} makes the contents differ. */
	private static byte[] png(int width, int height, int salt) {
		return ByteBuffer.allocate(28)
				.put(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'})
				.putInt(13).put("IHDR".getBytes()).putInt(width).putInt(height).putInt(salt)
				.array();
	}

	private static int hits(String path) {
		AtomicInteger count = HITS.get(path);
		return count == null ? 0 : count.get();
	}

	/** A complete pipeline pointed at the fake server, with a manual clock. */
	private static final class Rig implements AutoCloseable {
		final Path dir;
		final AtomicLong clock;
		final ExecutorService executor = Executors.newFixedThreadPool(4);
		final TextureFiles files;
		final DiskSkinCache disk;
		final HttpFetcher http;
		final SkinService service;
		volatile String preferred = "skinmc";

		Rig() throws IOException {
			this(Files.createTempDirectory("skins"), new AtomicLong(1_000_000_000L));
		}

		Rig(Path dir, AtomicLong clock) {
			this.dir = dir;
			this.clock = clock;
			files = new TextureFiles(dir.resolve("textures"));
			disk = new DiskSkinCache(dir.resolve("cache.json"), executor, message -> { });
			disk.load();
			http = new HttpFetcher(executor, clock::get, message -> { }, 5_000);
			MojangApi mojang = new MojangApi(http, clock::get,
					URI.create(origin + "/api/"), URI.create(origin + "/session/"));
			service = new SkinService(
					List.of(new SkinMcSkinSource(http, mojang, files, png -> false, URI.create(origin + "/skinmc/")),
							new MojangSkinSource(mojang)),
					() -> preferred, disk, files, http, url -> Optional.of(URI.create(url)), executor, clock::get,
					message -> { });
		}

		Resolution resolve(String name) throws Exception {
			return service.resolve(name).get(10, TimeUnit.SECONDS);
		}

		@Override
		public void close() {
			// Waits for queued work, such as a cache save, to finish.
			executor.close();
		}
	}

	private static void check(boolean condition, String what) {
		checks++;

		if (!condition) {
			throw new AssertionError(what);
		}
	}

	private static void equal(Object actual, Object expected, String what) {
		check(java.util.Objects.equals(actual, expected), what + ": expected " + expected + ", got " + actual);
	}
}
