package dev.cosplaynames.client;

import dev.cosplaynames.NameParser;
import dev.cosplaynames.config.ModConfig;
import dev.cosplaynames.skin.SkinService;
import dev.cosplaynames.skin.TextureFiles;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.SkinTextures;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Knows who is wearing which name. Names are re-read once per tick and parsed only when an armor piece's
 * custom name changes; the render hooks do map lookups and nothing else.
 */
public final class CosplayTracker {
	private static final EquipmentSlot[] SLOTS =
			{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

	/** The nickname an entity is wearing. */
	private record Disguise(String key, Text nametag, Text spectatorNametag) {
	}

	private static final class Wearer {
		final Text[] customNames = new Text[SLOTS.length];
		volatile Disguise disguise;
		long lastSeen;
	}

	private static volatile CosplayTracker instance;

	private final Supplier<ModConfig> config;
	private final SkinService skins;
	private final AppearanceManager appearances;
	private final Map<UUID, Wearer> wearers = new ConcurrentHashMap<>();
	/** The last disguise seen on each player, so the tab list keeps it after they go out of range. */
	private final Map<UUID, Disguise> tabDisguises = new ConcurrentHashMap<>();
	private ClientPlayNetworkHandler connection;
	private ModConfig appliedConfig;
	private long ticks;

	private CosplayTracker(Supplier<ModConfig> config, SkinService skins, AppearanceManager appearances) {
		this.config = config;
		this.skins = skins;
		this.appearances = appearances;
	}

	/** Call on the client thread once the game's texture manager exists. */
	public static CosplayTracker create(MinecraftClient client, Supplier<ModConfig> config, SkinService skins,
			TextureFiles files, Consumer<String> debug) {
		AppearanceManager appearances =
				new AppearanceManager(client, skins, new TextureRegistry(client, files), debug);
		instance = new CosplayTracker(config, skins, appearances);
		return instance;
	}

	/** @return null until the first client tick */
	public static CosplayTracker instance() {
		return instance;
	}

	public void tick(MinecraftClient client) {
		ModConfig current = config.get();

		if (current != appliedConfig) {
			if (appliedConfig != null && !appliedConfig.preferredSource.equals(current.preferredSource)) {
				skins.invalidate();
			}

			if (appliedConfig == null || appliedConfig.applyToSelf != current.applyToSelf
					|| !appliedConfig.slotPriority.equals(current.slotPriority)) {
				tabDisguises.clear();
			}

			appliedConfig = current;
			wearers.clear();
			appearances.recheck();
		}

		ClientPlayNetworkHandler handler = client.getNetworkHandler();

		if (handler != connection) {
			connection = handler;
			tabDisguises.clear();
		}

		if (!current.enabled || client.world == null || handler == null) {
			wearers.clear();

			if (!current.enabled) {
				tabDisguises.clear();
			}

			return;
		}

		ticks++;

		for (PlayerEntity player : client.world.getPlayers()) {
			if (current.applyToSelf || player != client.player) {
				Disguise disguise = update(player, current.slotPriority);

				if (disguise == null) {
					tabDisguises.remove(player.getUuid());
				} else {
					tabDisguises.put(player.getUuid(), disguise);
				}
			}
		}

		if (current.affectArmorStands) {
			for (Entity entity : client.world.getEntities()) {
				if (entity instanceof ArmorStandEntity stand) {
					update(stand, current.slotPriority);
				}
			}
		}

		// Forget entities that left.
		wearers.values().removeIf(wearer -> wearer.lastSeen != ticks);
		// Players who left the server drop off the list; the others keep their skins up to date.
		tabDisguises.keySet().removeIf(uuid -> handler.getPlayerListEntry(uuid) == null);
		tabDisguises.values().forEach(disguise -> appearances.request(disguise.key()));
	}

	private Disguise update(LivingEntity entity, List<String> priority) {
		UUID uuid = entity.getUuid();
		Wearer wearer = wearers.get(uuid);
		boolean changed = wearer == null;

		if (wearer == null) {
			wearer = new Wearer();
		}

		wearer.lastSeen = ticks;

		for (int i = 0; i < SLOTS.length; i++) {
			Text name = entity.getEquippedStack(SLOTS[i]).getCustomName();

			if (!Objects.equals(name, wearer.customNames[i])) {
				wearer.customNames[i] = name;
				changed = true;
			}
		}

		if (changed) {
			wearer.disguise = choose(wearer.customNames, priority);
		}

		wearers.put(uuid, wearer);

		if (wearer.disguise != null) {
			appearances.request(wearer.disguise.key());
		}

		return wearer.disguise;
	}

	private static Disguise choose(Text[] customNames, List<String> priority) {
		for (String slot : priority) {
			int index = ModConfig.DEFAULT_PRIORITY.indexOf(slot);
			Text customName = index < 0 ? null : customNames[index];

			if (customName == null) {
				continue;
			}

			String raw = customName.getString();
			Optional<String> parsed = NameParser.parse(raw);

			if (parsed.isPresent()) {
				String name = parsed.get();
				// Keep the item name's own styling when it is exactly the nickname; otherwise show the bare
				// nickname, without the prefix or legacy formatting codes.
				Text nametag = raw.equals(name) ? customName.copy() : Text.literal(name);
				return new Disguise(name.toLowerCase(Locale.ROOT), nametag,
						nametag.copy().formatted(Formatting.ITALIC));
			}
		}

		return null;
	}

	private Disguise activeDisguise(UUID uuid) {
		Wearer wearer = wearers.get(uuid);
		return ready(wearer == null ? null : wearer.disguise);
	}

	/** @return the disguise if the mod is on and its textures are loaded, otherwise null */
	private Disguise ready(Disguise disguise) {
		return config.get().enabled && disguise != null && appearances.look(disguise.key()) != null
				? disguise : null;
	}

	/** @return the replacement textures, or {@code original} */
	public SkinTextures skin(UUID uuid, SkinTextures original) {
		return textures(activeDisguise(uuid), original);
	}

	private SkinTextures textures(Disguise disguise, SkinTextures original) {
		if (disguise == null) {
			return original;
		}

		Look look = appearances.look(disguise.key());
		return look == null ? original : look.replacing(original);
	}

	/** @return the replacement name, or null to leave the vanilla one */
	public Text nametag(UUID uuid) {
		Disguise disguise = activeDisguise(uuid);
		return disguise == null ? null : disguise.nametag();
	}

	/** @return the replacement tab list name, or null to leave the vanilla one */
	public Text tabName(UUID uuid, boolean spectator) {
		if (!config.get().affectTabList) {
			return null;
		}

		Disguise disguise = ready(tabDisguises.get(uuid));

		if (disguise == null) {
			return null;
		}

		return spectator ? disguise.spectatorNametag() : disguise.nametag();
	}

	public SkinTextures tabSkin(UUID uuid, SkinTextures original) {
		return config.get().affectTabList ? textures(ready(tabDisguises.get(uuid)), original) : original;
	}

	public boolean affectsArmorStands() {
		return config.get().affectArmorStands;
	}
}
