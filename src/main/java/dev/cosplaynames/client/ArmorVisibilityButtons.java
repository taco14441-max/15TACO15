package dev.cosplaynames.client;

import dev.cosplaynames.config.ConfigManager;
import dev.cosplaynames.config.ModConfig;
import dev.cosplaynames.mixin.HandledScreenAccessor;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.CreativeInventoryScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/**
 * An "Armor" button beside the bottom right corner of the inventory. It opens one on/off button for each
 * armor slot.
 */
public final class ArmorVisibilityButtons {
	private static final int WIDTH = 74;
	private static final int HEIGHT = 20;
	private static final int GAP = 2;
	private static final String[] LABELS = {"Helmet", "Chest", "Legs", "Boots"};

	private ArmorVisibilityButtons() {
	}

	public static void register(ConfigManager config) {
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (screen instanceof InventoryScreen || screen instanceof CreativeInventoryScreen) {
				addTo(screen, config);
			}
		});
	}

	private static void addTo(Screen screen, ConfigManager config) {
		List<ButtonWidget> toggles = new ArrayList<>();
		boolean[] open = {false};

		for (int i = 0; i < LABELS.length; i++) {
			String slot = ModConfig.DEFAULT_PRIORITY.get(i);
			String label = LABELS[i];

			toggles.add(ButtonWidget.builder(toggleText(config, slot, label), button -> {
				config.update(settings -> {
					if (!settings.hiddenArmor.remove(slot)) {
						settings.hiddenArmor.add(slot);
					}
				});
				button.setMessage(toggleText(config, slot, label));
			}).dimensions(0, 0, WIDTH, HEIGHT).build());
		}

		ButtonWidget main = ButtonWidget.builder(Text.literal("Armor"), button -> open[0] = !open[0])
				.dimensions(0, 0, WIDTH, HEIGHT).build();

		place(screen, main, toggles, open[0]);
		Screens.getButtons(screen).add(main);
		Screens.getButtons(screen).addAll(toggles);
		ScreenEvents.beforeRender(screen).register((current, context, mouseX, mouseY, tickDelta) ->
				place(current, main, toggles, open[0]));
	}

	private static void place(Screen screen, ButtonWidget main, List<ButtonWidget> toggles, boolean open) {
		HandledScreenAccessor window = (HandledScreenAccessor) screen;
		int x = Math.min(window.cosplaynames$getX() + window.cosplaynames$getBackgroundWidth() + GAP,
				screen.width - WIDTH);
		int bottom = window.cosplaynames$getY() + window.cosplaynames$getBackgroundHeight() - HEIGHT;
		// Hidden while an item is on the cursor, so that releasing it over a button cannot throw it away.
		boolean free = ((HandledScreen<?>) screen).getScreenHandler().getCursorStack().isEmpty();

		main.setPosition(x, bottom);
		main.visible = free;

		for (int i = 0; i < toggles.size(); i++) {
			ButtonWidget toggle = toggles.get(i);
			toggle.setPosition(x, bottom - (toggles.size() - i) * (HEIGHT + GAP));
			toggle.visible = free && open;
		}
	}

	private static Text toggleText(ConfigManager config, String slot, String label) {
		return Text.literal(label + (config.get().hiddenArmor.contains(slot) ? ": Hidden" : ": Shown"));
	}
}
