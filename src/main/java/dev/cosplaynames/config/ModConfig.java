package dev.cosplaynames.config;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Contents of {@code config/cosplaynames.json}. Treat instances as read-only once loaded. */
public final class ModConfig {
	public static final List<String> DEFAULT_PRIORITY = List.of("head", "chest", "legs", "feet");

	public boolean enabled = true;
	public List<String> slotPriority = new ArrayList<>(DEFAULT_PRIORITY);
	public boolean affectTabList = true;
	public boolean affectArmorStands = false;
	public boolean applyToSelf = true;
	public String preferredSource = "skinmc";
	public boolean debugLogging = false;
	/** Armor slots of your own player that are not drawn on your screen. */
	public List<String> hiddenArmor = new ArrayList<>();

	/** Replaces missing or nonsensical values with usable ones. */
	ModConfig sanitize() {
		List<String> slots = knownSlots(slotPriority);
		slotPriority = slots.isEmpty() ? new ArrayList<>(DEFAULT_PRIORITY) : slots;
		hiddenArmor = knownSlots(hiddenArmor);
		preferredSource = "mojang".equalsIgnoreCase(preferredSource == null ? "" : preferredSource.trim())
				? "mojang" : "skinmc";
		return this;
	}

	/** Lower-cases slot names, dropping unknown and repeated ones. */
	private static List<String> knownSlots(List<String> input) {
		Set<String> slots = new LinkedHashSet<>();

		if (input != null) {
			for (String slot : input) {
				if (slot == null) {
					continue;
				}

				String normalized = slot.trim().toLowerCase(Locale.ROOT);

				if (DEFAULT_PRIORITY.contains(normalized)) {
					slots.add(normalized);
				}
			}
		}

		return new ArrayList<>(slots);
	}
}
