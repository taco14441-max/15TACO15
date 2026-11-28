# Cosplay Names

Client-only Fabric mod for Minecraft 1.21.11. Rename a piece of armor to a Minecraft nickname and whoever wears it shows that nickname and that player's skin, cape, elytra and arm model, **on your screen only**. Nothing is sent to the server.

## Status: not yet built against Minecraft

The environment this was written in could not reach the Fabric Maven repository or Mojang, so the project has **never been compiled against the real game or run in it**.

| Part | How it was checked |
|---|---|
| Name parsing, config, cache, fallback, rate limiting, timeouts | Compiled and run: 101 checks against a fake local server |
| Minecraft-facing code | Type-checked against hand-written stand-ins; class and member names compared with the Yarn 1.21.11 mappings; key signatures read from the Yarn javadoc (builds 3 and 4) |
| Live Mojang and SkinMC responses | Not tested |
| Mixins applying, textures appearing in game | Not tested |

Two behaviours rest on knowledge of vanilla internals that mappings and javadoc cannot confirm:

- `PlayerListHud.render` calls `PlayerListEntry#getSkinTextures` for the head icon. If it does not, tab list heads stay vanilla (the injector is optional).
- `PlayerSkinTextureDownloader#downloadAndRegisterTexture` reads the file at the given path if it exists. If it does not, it downloads the URL again, without this mod's timeouts.

## Build

You need **JDK 25 to run Gradle** (Loom 1.19 requires it). The mod itself is compiled for Java 21.

```sh
./gradlew build          # also runs the core tests
./gradlew runClient      # development client
```

The jar to install is `build/libs/cosplaynames-1.1.0.jar` (not the `-sources` one). It needs Fabric Loader and Fabric API.

With only JDK 21, set `loom_version=1.17-SNAPSHOT` in `gradle.properties` and change the version in `gradle/wrapper/gradle-wrapper.properties` to `9.5.0`. That combination has not been tried with this project either.

No local JDK? Push the folder to a GitHub repository; `.github/workflows/build.yml` builds it and attaches the jar to the run.

## Use

Rename a helmet, chestplate, leggings or boots in an anvil to `Notch`, `skin:Notch` or `nick:Notch`. Names must match `[A-Za-z0-9_]{3,16}` once formatting codes and surrounding spaces are removed. With several renamed pieces, the first valid one in `slotPriority` wins.

## Hiding armor

In the inventory, **Armor** (beside the bottom right corner) opens a Shown/Hidden button for each slot. It changes only what you see on your own player. Hidden pieces stay equipped, protect you, and still set your name and skin. Hiding the chest slot also hides an elytra.

## Config: `config/cosplaynames.json`

Created on first start. Edits apply within a few seconds; an invalid file is ignored and the previous settings stay.

| Key | Default | Meaning |
|---|---|---|
| `enabled` | `true` | Master switch |
| `slotPriority` | `["head","chest","legs","feet"]` | Order of preference; slots you leave out are ignored |
| `affectTabList` | `true` | Names and head icons in the tab list |
| `affectArmorStands` | `false` | Nametag over armor stands (they have no skin to replace) |
| `applyToSelf` | `true` | Include your own player |
| `preferredSource` | `"skinmc"` | `"skinmc"` or `"mojang"`; the other is the fallback |
| `debugLogging` | `false` | Write request and failure details to the game log |
| `hiddenArmor` | `[]` | Armor slots not drawn on your own player; set with the **Armor** button |

## What to expect in game

- Your own nametag is never shown by vanilla, so for yourself you see the skin and the tab list entry.
- Nametags follow vanilla visibility (distance, sneaking, teams, F1). The replacement drops team prefixes and suffixes.
- The tab list changes once a player has been loaded near you, and keeps that name after they move away, until you see them without it or they leave the server. Their armor changes cannot be seen from far away. Set `affectTabList` to `false` to keep real names.
- Others who run the mod see your disguise without any extra networking, because the server sends them your armor and its name. A server that strips item names from equipment prevents this.
- Capes and elytra obey each wearer's cape visibility setting. A nickname without a cape removes the wearer's cape.
- Chat, scoreboard text below names, UUIDs, hitboxes and gameplay are untouched.
- A server may have rules about appearance-changing mods.

## Skin lookup

1. Memory cache, then a fresh disk entry (30 minutes for a skin, 5 minutes for "no such skin").
2. The preferred source, then the other one.
3. An expired disk entry, if the services cannot be reached.

If nothing works, the wearer keeps the vanilla look, and the lookup is retried after about a minute. A 429 pauses requests to that host, starting at 2 seconds and doubling up to 5 minutes. Three failures in a row pause it for 30 seconds.

Files: `config/cosplaynames-cache.json` and `config/cosplaynames-textures/`.

### SkinMC caveat

The live API could not be probed. The mod uses:

- `GET https://skinmc.net/api/v1/skins/uuid/<uuid>`, listed in [SkinMC's help article](https://skinmc.freshdesk.com/support/solutions/articles/103000093997-skin-file)
- `GET https://skinmc.net/api/v1/skinmcCape/<uuid>`, shown in [Cape Provider's README](https://github.com/litetex-oss/mcm-cape-provider), used only when there is no official cape

Neither source states the response format; the mod assumes a PNG. I found **no documented endpoint that turns a name into a skin**, so the UUID always comes from Mojang, and if `api.mojang.com` is down only cached skins work. Mojang's session server is also asked for the arm model and official cape; without it the model is guessed from the pixels.

To see what the services really answer:

```sh
tools/probe-skinmc.sh Notch
```

If the first SkinMC request is not a 64x64 or 64x32 PNG, every lookup falls back to Mojang. Adjust `SkinMcSkinSource`; nothing else depends on it.

## Differences from the original spec (1.21.11 Yarn)

| Spec | Actual |
|---|---|
| `PlayerSkin` wrapping `SkinTextures`, `PlayerSkin.Model` | Those are Mojang-mapping names. Yarn has the record `SkinTextures(body, cape, elytra, model, secure)` and the enum `PlayerSkinType` |
| `AbstractClientPlayerEntity#getSkin()` | Exists, returns `SkinTextures` |
| `HttpTexture` | Does not exist; `PlayerSkinTextureDownloader` plus `AssetInfo.TextureAsset` are used |
| Tab list render state | `PlayerListHud#getPlayerName(PlayerListEntry)` |
| "Register each texture once per URL" | Once per content hash, because SkinMC's URL stays the same when a skin changes |

## Layout

- `skin/`: lookup pipeline and HTTP, no Minecraft classes
- `config/`, `NameParser`: no Minecraft classes
- `client/`: tracks wearers, registers textures
- `mixin/`: four small hooks and one accessor
