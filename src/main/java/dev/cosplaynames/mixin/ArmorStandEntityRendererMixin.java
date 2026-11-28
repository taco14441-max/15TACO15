package dev.cosplaynames.mixin;

import dev.cosplaynames.client.CosplayTracker;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.entity.ArmorStandEntityRenderer;
import net.minecraft.client.render.entity.state.ArmorStandEntityRenderState;
import net.minecraft.entity.EntityAttachmentType;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.text.Text;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Armor stands have no skin, so with the option on they only get the nametag. */
@Mixin(ArmorStandEntityRenderer.class)
public abstract class ArmorStandEntityRendererMixin {
	@Inject(method = "updateRenderState(Lnet/minecraft/entity/decoration/ArmorStandEntity;"
			+ "Lnet/minecraft/client/render/entity/state/ArmorStandEntityRenderState;F)V", at = @At("TAIL"))
	private void cosplaynames$addNametag(ArmorStandEntity stand, ArmorStandEntityRenderState state,
			float tickProgress, CallbackInfo ci) {
		CosplayTracker tracker = CosplayTracker.instance();

		if (tracker == null || !tracker.affectsArmorStands()) {
			return;
		}

		// Same 64 block range as other labels; invisible stands and a hidden HUD (F1) show nothing.
		if (stand.isInvisible() || state.squaredDistanceToCamera >= 4096 || !MinecraftClient.isHudEnabled()) {
			return;
		}

		Text nametag = tracker.nametag(stand.getUuid());

		if (nametag != null) {
			state.displayName = nametag;

			if (state.nameLabelPos == null) {
				state.nameLabelPos = stand.getAttachments().getPointNullable(
						EntityAttachmentType.NAME_TAG, 0, stand.getLerpedYaw(tickProgress));
			}
		}
	}
}
