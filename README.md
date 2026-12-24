# Beyond Death

**A client-side Fabric mod for Minecraft 26.2 that makes dying less painful.**

When you die, Beyond Death lets you fly around the spot where it happened, shows exactly what you lost, and can give you a temporary extra life to fight your killer again or fetch your things back.

> **Version:** 1.13.253 · **Minecraft:** 26.2 · **Loader:** Fabric 0.19.5+ · **Fabric API:** 0.160.0+26.2 · **Java:** 25 · **License:** MIT

Beyond Death is **client-side only**. Nothing is installed on the server, other players cannot see anything it does, and it gives you no advantage: everything happens on your own screen.

To download, you can go to https://authors.curseforge.com/#/projects/1827162/files, or the modrinth page which is still under review.
## Contents
[Installation](#installation) · [Quick start](#quick-start) · [Modes](#modes) · [Controls](#controls) · [Freecam](#freecam) · [Rematch](#rematch) · [Second Chance](#second-chance) · [Settings menu](#settings-menu) · [Compatibility](#compatibility) · [Limitations](#limitations) · [FAQ](#faq) · [Building](#building-from-source) · [Changelog](#changelog)

---

## Installation
1. Install [Fabric Loader](https://fabricmc.net/use/) 0.19.5 or newer for Minecraft 26.2 (Java 25).
2. Download [Fabric API](https://modrinth.com/mod/fabric-api) for 26.2.
3. Put `deathcam-<version>.jar` and the Fabric API jar into your `.minecraft/mods` folder and start the game with the Fabric profile.

## Quick start
1. Die in any world. On the death screen click **Freecam** and fly around with `W` `A` `S` `D`.
2. Press `F10` to open the Beyond Death menu.
3. Press `R` at any time to return to the death screen and respawn normally.

Tip: turn on **Death marker** in the menu for a red beam that points to your body from anywhere.

## Modes
You stay dead on the server the whole time; each mode builds on the one before.

| Mode | What it is |
| --- | --- |
| **Freecam** | A free-flying camera at your death spot. Look around, find your items, check whether it is safe to go back. |
| **Walk as a ghost** | A ghost body that walks, swims and crouches with normal Minecraft movement. |
| **Rematch / Second Chance** | A temporary local extra life with your gear copied back. Rematch also adds a copy of whatever killed you to fight. |

## Controls
| Key | Action |
| --- | --- |
| `W` `A` `S` `D`, mouse | Move and look |
| `Space` / `Shift` | Up / down in freecam; jump / crouch as a ghost |
| `Ctrl` | Faster in freecam; sprint as a ghost |
| Left / right click | Swing, mine, hit / place, use, throw (ghost and Second Chance) |
| `Q` / `Ctrl+Q` | Drop one item / the whole stack |
| `F10` | Beyond Death menu |
| `F12` | Lost items screen |
| `R` | Return to the death screen (rebindable) |
| `[` / `]` | Previous / next player while spectating |
| `F5` | Third person, to see your ghost body |

The menu, lost-items, return, copy-coordinates and orbit keys can be set in the menu's **Keybinds** tab or under *Options → Controls*. Copy-coordinates and orbit have no key by default.

---

## Freecam
- Fly through walls and caves. Speed 0 to 5 (slider or typed value), optional smooth acceleration, optional info panel (coordinates, distance from your death, speed).
- **Orbit:** the camera circles the place you died. Start it from the Camera tab or with the Orbit key; `W`/`S` change distance, `Space`/`Shift` height, `A`/`D` speed and direction.
- **Spectate:** pick a nearby player in the Players tab to see through their eyes, with their hand, items and hearts. `[` and `]` switch players. Only players your client has loaded can be spectated, and their hotbar is a best guess from what you saw them hold.
- You can only see chunks the server has already sent.

## Death tools
- **Lost items:** while alive the mod remembers your inventory and XP. After dying, open the Lost items screen (death screen, `F12` or the menu) to see what you carried. The record lasts until your next death or until you leave the world.
- **Death coordinates:** the death screen has a Copy coords button; the optional key does the same.
- **Death marker and items timer:** a beam to your body, and the 5 minute countdown until your drops despawn.

## Rematch
Starts Second Chance together with a fight: a copy of whatever hurt you in the last 10 seconds (up to three) appears with its skin, gear and fighting style. Everything stays on your screen.

- **Difficulty:** Off, Low, Medium, High or Extreme. Harder levels react faster, aim better and miss less. Damage always follows vanilla rules.
- **Kits:** the copy uses the killer's own gear (Default), a Netherite, Sword, Elytra mace, Crystal or Axe kit, or one of up to 6 kits you build yourself. Left click chooses a kit, right click previews its items.
- **Your kit:** the kit list (Players tab, Kits button) has a switch at the bottom, "Building: killer's kit / your kit". Set it to your kit, pick a kit (or build your own in the same kit builder) and Second Chance gives you that gear instead of what you lost: the main item in your first hotbar slot, the offhand item and the armor. "what you lost" keeps the old behaviour. Crystals are not given to you.
- **Practice:** fight a copy of any player who was near you recently, using their gear and style.
- **Record play styles** (off by default): keeps simple counts of nearby players' habits (crits, sprinting, strafing, swing speed) in `config/deathcam-styles.properties` on your computer, so their copy fights more like them. Nothing leaves your machine; a button forgets it all.
- **How the copy fights:** it strafes, W-taps, lands crits and sprint hits, blocks with a shield, eats golden apples, uses bows, pearls, splash potions and end crystals, goes around water (swimming only when it has to), and swings a mace after a fall. If it gets stuck in a hole or behind a wall it mines the block in its way or pillars up with blocks (local only).

## Second Chance
A local extra life with ten hearts and your lost gear and XP in your hotbar. Your real inventory comes back when it ends. A totem of undying saves you once; when the hearts run out you get a vanilla death message (only you see it) and return to the death screen.

You take vanilla damage from falls, drowning, hunger, fire, lava, the void, melee, arrows, explosions (with distance falloff and shielding), cactus, magma, campfires, berry bushes, lightning and more. Armor and enchantments reduce it; difficulty scales it. Hunger, sprinting limits and regeneration follow vanilla.

| Item | What it does |
| --- | --- |
| Blocks | Place and mine with vanilla break times |
| Buckets | Pour and scoop water and lava |
| Food | Eat to refill hunger. Foods with effects (golden apples, stews) give them |
| Potions, milk | Drink; real effects are read from the item. Milk clears effects |
| Bows, crossbows, tridents, snowballs, eggs, XP bottles, wind charges | Thrown or shot with visible flight and impact |
| Splash and lingering potions | Affect you by distance; lingering clouds dose you over time |
| Ender pearl | Teleports you for 5 damage (1 second cooldown, shown on the hotbar) |
| Mace | Smash attack after a fall: extra damage, smash sound and dust pillars |
| Shield | Blocks melee and arrows from the front; axes disable it for 5 seconds. You cannot attack while blocking |
| Armor, tools, weapons | Worn, used and damaged like vanilla; Sharpness, Fire Aspect, Knockback, Looting and Sweeping Edge count |
| Crafting table | Right click one to craft with your Second Chance items: shaped, shapeless and dye/transmute recipes from the game's own recipe files, plus combining two worn tools. Left/right click, shift click (shift click the result to craft repeatedly). The 2x2 grid in the inventory (`E`) works too. Also: tipped arrows, firework rockets (no stars) and dyed leather armor. Not included: map, banner, shield and book-copy recipes |
| Anvil | Right click one: rename, repair with the material, join two tools, merge enchantments (books too). Levels are shown but free for a ghost; the anvil never wears down |
| Dispenser, dropper, hopper | Right click one to open it. It starts with what you saw inside last time, and keeps what you put in for this session. They do not dispense or move items by themselves |
| Elytra, fishing rod, boats, doors, signs, books, maps, item frames, note blocks | Work locally on your screen |
| End crystals | Placed on obsidian or bedrock; punch to detonate |
| Anything else | `Shift` + right click places a local ghost copy; punch it to pick it up |

**Terrain** uses vanilla numbers: ladders, vines, cobwebs, honey, soul sand, slime and bed bounces, ice friction, bubble columns and boats on land. Potion effects (Speed, Strength, Regeneration, Resistance, Absorption and others) show in the top right with their time left. Effects that need a server (Luck, Night Vision, omens...) are listed but do nothing.

An item report is written to `config/deathcam-items.txt` the first time you enter freecam, listing every item and what it can do.

---

## Settings menu
Press `F10` in freecam. Settings are saved to `config/deathcam.properties`.

| Tab | Contents |
| --- | --- |
| **Camera** | Speed, Walk as a ghost, Second Chance, Orbit, smooth movement, HUD, hand (off by default) |
| **Death screen** | Death marker, items timer, lost items, and switches to hide the Lost items and Copy coords buttons on the death screen |
| **Players** | Spectate, Rematch, difficulty, Kits (killer's kit or your kit, and the kit builder), Practice, Record play styles |
| **Keybinds** | Menu, lost-items, return, copy-coordinates and orbit keys, and Reset keybinds |

## Compatibility
- **Servers:** client-side only. While you are a ghost, attack and use clicks are cancelled before they are sent.
- **Camera mods:** works with Freecam and Freelook style mods; Beyond Death yields the camera to them.

## Limitations
- Second Chance is purely local: the server never sees your hits, the damage you take or your ghost, and you cannot hurt real mobs or players. Blocks you break or place can come back if the server redraws the area.
- Not supported: minecarts, horses, spyglasses, brushes, shears, bone meal, and tipped arrow effects. Only the enchantments listed above are modelled.
- The client cannot see unloaded chunks or chests it has not opened.

## FAQ
**Is this a cheat? Can I get banned?** It only changes what your own screen shows and sends nothing extra to the server. If a server bans free cameras or client mods, follow its rules.

**Do my items really come back?** No. Second Chance works on a copy shown on your screen. Your real items are where the game dropped them: use Lost items and the death marker.

**A feature does nothing after a Minecraft update.** The mod switches a broken feature off instead of crashing. Details go to `latest.log` with a `[deathcam]` prefix; please include it when reporting a problem.

**The config is broken.** Delete `config/deathcam.properties`; it is recreated with defaults.

## Building from source
Requires JDK 25.
```
gradle wrapper --gradle-version 9.5.1
./gradlew build          # Windows: .\gradlew.bat build
```
The jar is in `build/libs`.

**Source layout** (`src/main/java/dev/deathcam`): `DeathCam` is the core (freecam, ghost body, Second Chance). Self-contained parts live in their own classes: `Orbit` (freecam orbit), `Potions` (potion and food effects), `Loot` (drops, leaf decay, thrown items), `BlockPhysics` (falling blocks, local edits), `FluidFlow` (poured water and lava), `BlockUse` (note blocks, item frames), `KillerDuel` (rematch AI), `Kits` and the `*Screen` classes (menus), and `mixin/` (game hooks).

---

## Changelog
Recent versions are listed below; older changes are summarised underneath.

- 1.13.253: Removed the Death map. The mod no longer writes deathcam-deaths.txt; you can delete that file from your config folder.
- 1.13.252: Important fix: opening your inventory while alive no longer keeps inventory clicks on your computer. Before, the server never heard about items you moved, so on servers your tool could vanish back into the hotbar and blocks would not break. The mod now does nothing to the inventory unless you are dead.
- 1.13.251: The jar is now named beyond-death-<version>.jar. The internal mod id stays deathcam, so settings and saved data carry over. Delete the old deathcam-*.jar from your mods folder when you update.
- 1.13.250: One Kits button instead of two; inside the kit list a switch next to Kit builder chooses whether you are picking and building the killer's kit or your own.
- 1.13.249: Fixed the F10 Players tab collapsing into one button on a window too small for all its rows: it now splits into two columns (or squeezes) instead.
- 1.13.248: F10 Camera tab: Second Chance is back directly under Walk as a ghost, with Orbit below it.
- 1.13.247: New "Your kit" button (Players tab): choose or build a kit for yourself, and Second Chance gives you it instead of what you lost. The Rematch kit button is now called Killer's kit.
- 1.13.246: F10 menu: the two switches that hide the Lost items and Copy coords buttons on the death screen are back on the Death screen tab (they had moved to Keybinds).
- 1.13.245: Build fix: leaf decay, block drops, item-frame loot and the Invisibility potion pointed at code that had moved in 1.13.238; they now use the right classes.
- 1.13.244: Death map: a map and list of your last deaths in this world or server (coordinates, distance, cause, how long ago). Click a row to copy its coordinates. Open it from the Lost items screen or with its own key (none by default).
- 1.13.243: Renamed to Beyond Death (display name, menus, README). Internal mod id, package and jar name are unchanged, so settings and saved data carry over.
- 1.13.242: Second Chance: anvils, dispensers, droppers and hoppers open and work on your own screen.
- 1.13.241: Second Chance: the 2x2 crafting grid in the inventory (`E`) works. Added tipped arrows, firework rockets and dyed leather armor recipes.
- 1.13.240: Second Chance: crafting tables open and work. Recipes are read from the game's own recipe files, so every vanilla shaped, shapeless and dye recipe is there (plus combining worn tools).
- 1.13.239: Second Chance: breaking grass or ferns drops wheat seeds 1 time in 8 (shears and Silk Touch keep the plant), and gravel drops flint 1 time in 10 also by hand.
- 1.13.238: Code reorganised, no behaviour change: orbit, potion and food effects, loot and drops, block physics, poured fluids and note blocks / item frames moved out of DeathCam into their own classes.
- 1.13.237: Rematch copies now take fire damage: lava (4 every half second, sets them alight), fire blocks and burning (1 a second until it runs out, water or a totem puts it out). The alive-time inventory record is taken every other tick instead of every tick (less work while you play).
- 1.13.236: Rematch copy: swims only when it has to. It goes around water (and always around lava) first, and swims, with the real swimming pose, once going around has not worked for 2 seconds or when you are in the water; it dives after you when you are well below it.
- 1.13.235: F10 menu tidied: every button is the same width and lines up, and related buttons are grouped with a small gap between groups.
- 1.13.234: Rematch copy can now get out of holes: when stuck it mines the block in its way or jumps and places blocks to climb (local only). Mace: the hand now dips on each swing and comes back up, staying in view during the long recharge. README rewritten shorter.
- 1.13.233: Golden apples (and other foods with effects) now give their Regeneration/Absorption/etc. in Second Chance; attack clicks do nothing while you block, eat, drink or draw a bow; mace smash attacks (extra fall damage, smash sound and dust-pillar particles) for you and for rematch copies.
- 1.13.232: New freecam orbit: the camera circles the place you died (F10 Camera tab button or an unbound Orbit key). W/S distance, Space/Shift height, A/D speed and direction.
- 1.13.231: The Hand switch in the F10 menu is now off by default (players who already saved a choice keep it).
- 1.13.230: Potion flicker: while you eat or drink in Second Chance the first-person hand is now held fully raised and shows the item really in hand, so the game's own equip animation can no longer dip or re-draw it.
- 1.13.229: Keybinds tab: new "Copy death coordinates" button to set that key right in the menu (no key by default). Reset keybinds clears it too.
- 1.13.228: Death screen: when one of the Lost items or Copy coords buttons is switched off, the other moves up right under Freecam instead of hanging in empty space.
- 1.13.227: F10 menu: the Extras button is gone (Rematch, Practice, kits and Second Chance are always available), and the two death screen button switches (Lost items, Copy coords) moved to the Keybinds tab.
- 1.13.226: Removed the video recording feature, its settings and everything that went with it. The second F10 tab is now called "Death screen".

**Earlier (1.13.1 - 1.13.225), in short**
- Rematch AI: skins and gear, difficulty levels, shields, bows, pearls, potions, crystals, mob killers, swimming, humanlike aim and rhythm tuned from recorded fights, kits and Practice.
- Second Chance: inventory (`E`), item frames, note blocks, signs, books, maps, fishing, ender chests, spear and elytra handling, vanilla water and lava physics, ghost body animations.
- Spectating: first-person hand, hotbar guess, armor and health read-out, player switching, external freecam mod support.
- F10 menu: reorganised into tabs; Done always visible.
