package dev.cosplaynames.mixin;

import net.minecraft.client.gui.screen.ingame.HandledScreen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Where an inventory window currently is; it moves when the recipe book opens. */
@Mixin(HandledScreen.class)
public interface HandledScreenAccessor {
	@Accessor("x")
	int cosplaynames$getX();

	@Accessor("y")
	int cosplaynames$getY();

	@Accessor("backgroundWidth")
	int cosplaynames$getBackgroundWidth();

	@Accessor("backgroundHeight")
	int cosplaynames$getBackgroundHeight();
}
