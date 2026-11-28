package dev.cosplaynames.skin;

import java.util.concurrent.CompletableFuture;

/** Official skins, straight from Mojang. */
public final class MojangSkinSource implements SkinSource {
	private final MojangApi mojang;

	public MojangSkinSource(MojangApi mojang) {
		this.mojang = mojang;
	}

	@Override
	public String id() {
		return "mojang";
	}

	@Override
	public CompletableFuture<ResolvedSkin> resolve(String name) {
		return mojang.uuidFor(name).thenCompose(uuid -> mojang.profile(uuid).thenApply(profile ->
				ResolvedSkin.unfetched(uuid, profile.skinUrl(), profile.model(), profile.capeUrl(), id())));
	}
}
