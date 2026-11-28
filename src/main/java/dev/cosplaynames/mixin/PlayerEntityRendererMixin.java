package dev.cosplaynames.mixin;

import dev.cosplaynames.CosplayNamesClient;
import dev.cosplaynames.client.CosplayTracker;
import dev.cosplaynames.config.ModConfig;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.entity.PlayerLikeEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerEntityRenderer.class)
public abstract class PlayerEntityRendererMixin {
	@Inject(method = "updateRenderState(Lnet/minecraft/entity/PlayerLikeEntity;"
			+ "Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;F)V", at = @At("TAIL"))
	private void cosplaynames$replaceNametag(PlayerLikeEntity entity, PlayerEntityRenderState state,
			float tickProgress, CallbackInfo ci) {
		// A null name means vanilla decided not to show a label (distance, sneaking, team rules, self).
		if (state.displayName == null || !(entity instanceof AbstractClientPlayerEntity)) {
			return;
		}

		CosplayTracker tracker = CosplayTracker.instance();

		if (tracker != null) {
			Text nametag = tracker.nametag(entity.getUuid());

			if (nametag != null) {
				state.displayName = nametag;
			}
		}
	}

	/**
	 * Leaves chosen armor pieces out of what is drawn for your own player. Only the render state changes: the
	 * items stay equipped, still decide your name and skin, and other players see them as usual.
	 */
	@Inject(method = "updateRenderState(Lnet/minecraft/entity/PlayerLikeEntity;"
			+ "Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;F)V", at = @At("TAIL"))
	private void cosplaynames$hideArmor(PlayerLikeEntity entity, PlayerEntityRenderState state,
			float tickProgress, CallbackInfo ci) {
		if (entity != MinecraftClient.getInstance().player) {
			return;
		}

		ModConfig config = CosplayNamesClient.config();

		if (config == null || !config.enabled || config.hiddenArmor.isEmpty()) {
			return;
		}

		if (config.hiddenArmor.contains("head")) {
			state.equippedHeadStack = ItemStack.EMPTY;
			// Skulls, pumpkins and other blocks worn on the head are drawn from these instead.
			state.headItemRenderState.clear();
			state.wearingSkullType = null;
		}

		// This also hides an elytra.
		if (config.hiddenArmor.contains("chest")) {
			state.equippedChestStack = ItemStack.EMPTY;
		}

		if (config.hiddenArmor.contains("legs")) {
			state.equippedLegsStack = ItemStack.EMPTY;
		}

		if (config.hiddenArmor.contains("feet")) {
			state.equippedFeetStack = ItemStack.EMPTY;
		}
	}
}
