package dev.cosplaynames.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.cosplaynames.client.CosplayTracker;

import net.minecraft.client.gui.hud.PlayerListHud;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.player.SkinTextures;
import net.minecraft.text.Text;
import net.minecraft.world.GameMode;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The tab list is drawn from {@link PlayerListEntry}: names via {@code getPlayerName}, heads via its skin. */
@Mixin(PlayerListHud.class)
public abstract class PlayerListHudMixin {
	@Inject(method = "getPlayerName", at = @At("RETURN"), cancellable = true)
	private void cosplaynames$replaceName(PlayerListEntry entry, CallbackInfoReturnable<Text> cir) {
		CosplayTracker tracker = CosplayTracker.instance();

		if (tracker != null) {
			Text name = tracker.tabName(entry.getProfile().id(), entry.getGameMode() == GameMode.SPECTATOR);

			if (name != null) {
				cir.setReturnValue(name);
			}
		}
	}

	// Only the head icon: if another mod has changed this call, skip it rather than crash.
	@WrapOperation(method = "render", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/network/PlayerListEntry;getSkinTextures()"
					+ "Lnet/minecraft/entity/player/SkinTextures;"))
	private SkinTextures cosplaynames$replaceHead(PlayerListEntry entry, Operation<SkinTextures> original) {
		SkinTextures textures = original.call(entry);
		CosplayTracker tracker = CosplayTracker.instance();
		return tracker == null ? textures : tracker.tabSkin(entry.getProfile().id(), textures);
	}
}
