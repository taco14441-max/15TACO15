package dev.cosplaynames.client;

import net.minecraft.entity.player.PlayerSkinType;
import net.minecraft.entity.player.SkinTextures;
import net.minecraft.util.AssetInfo;

/** Registered textures for one nickname. The {@link SkinTextures} are built once, not per frame. */
final class Look {
	private final SkinTextures secure;
	private final SkinTextures insecure;

	Look(AssetInfo.TextureAsset body, AssetInfo.TextureAsset cape, PlayerSkinType model) {
		// The elytra uses the cape texture, as it does for vanilla capes.
		this.secure = new SkinTextures(body, cape, cape, model, true);
		this.insecure = new SkinTextures(body, cape, cape, model, false);
	}

	/** Keeps the original's {@code secure} flag, so nothing but the appearance changes. */
	SkinTextures replacing(SkinTextures original) {
		return original.secure() ? secure : insecure;
	}
}
