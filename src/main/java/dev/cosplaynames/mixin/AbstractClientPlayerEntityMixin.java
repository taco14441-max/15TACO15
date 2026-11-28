package dev.cosplaynames.mixin;

import dev.cosplaynames.client.CosplayTracker;

import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.SkinTextures;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Body, cape, elytra and arm model all come from {@code getSkin()}; the game also picks the slim or wide
 * player renderer from it. The GameProfile is left alone.
 */
@Mixin(AbstractClientPlayerEntity.class)
public abstract class AbstractClientPlayerEntityMixin {
	@Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
	private void cosplaynames$replaceSkin(CallbackInfoReturnable<SkinTextures> cir) {
		CosplayTracker tracker = CosplayTracker.instance();

		if (tracker != null) {
			SkinTextures original = cir.getReturnValue();
			SkinTextures replacement = tracker.skin(((Entity) (Object) this).getUuid(), original);

			if (replacement != original) {
				cir.setReturnValue(replacement);
			}
		}
	}
}
