package dev.cosplaynames.client;

import dev.cosplaynames.skin.TextureFiles;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.PlayerSkinTextureDownloader;
import net.minecraft.util.AssetInfo;
import net.minecraft.util.Identifier;

import java.net.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Registers each downloaded texture with the game once. Client thread only. */
final class TextureRegistry {
	private final MinecraftClient client;
	private final TextureFiles files;
	private final PlayerSkinTextureDownloader loader;
	private final Map<Identifier, CompletableFuture<AssetInfo.TextureAsset>> registered = new HashMap<>();

	TextureRegistry(MinecraftClient client, TextureFiles files) {
		this.client = client;
		this.files = files;
		// The client is the executor the finished texture is registered on.
		this.loader = new PlayerSkinTextureDownloader(Proxy.NO_PROXY, client.getTextureManager(), client);
	}

	CompletableFuture<AssetInfo.TextureAsset> skin(String hash, String url) {
		// "true" asks vanilla to convert old 64x32 skins to the modern layout.
		return register("skins/" + hash, hash, url, true);
	}

	CompletableFuture<AssetInfo.TextureAsset> cape(String hash, String url) {
		return register("capes/" + hash, hash, url, false);
	}

	private CompletableFuture<AssetInfo.TextureAsset> register(String path, String hash, String url, boolean remap) {
		Identifier id = Identifier.of("cosplaynames", path);
		CompletableFuture<AssetInfo.TextureAsset> existing = registered.get(id);

		if (existing != null) {
			return existing;
		}

		// The file is already on disk, so vanilla's loader reads it from there instead of using the network.
		CompletableFuture<AssetInfo.TextureAsset> future =
				loader.downloadAndRegisterTexture(id, files.path(hash), url, remap);
		registered.put(id, future);
		future.whenComplete((asset, error) -> {
			if (error != null) {
				client.execute(() -> registered.remove(id, future));
			}
		});
		return future;
	}
}
