# DeathCam

**A client-side Fabric mod for Minecraft 26.2 that makes dying less painful.**

When you die, DeathCam lets you fly around the spot where it happened, shows exactly what you lost, and can even give you a temporary extra life to go and get your things back.

> **Version:** 1.13.207 · **Minecraft:** 26.2 · **Loader:** Fabric 0.19.5+ · **Fabric API:** 0.160.0+26.2 · **Java:** 25 · **License:** MIT

**It is client-side only.** Nothing is installed on the server, other players cannot see it, and it gives you no real advantage: everything described below happens on your own screen.

---

## Contents
1. [What it does](#what-it-does)
2. [Installation](#installation)
3. [Quick start](#quick-start)
4. [Controls](#controls)
5. [Features](#features)
6. [Settings menu](#settings-menu)
7. [Compatibility](#compatibility)
8. [Known limitations](#known-limitations)
9. [FAQ and troubleshooting](#faq-and-troubleshooting)
10. [Building from source](#building-from-source)
11. [Version history](#version-history)

---

## What it does

DeathCam has three modes, each building on the one before. You never have to use more than you want.

| Mode | What it is | When to use it |
| --- | --- | --- |
| **Freecam** | A free-flying camera at your death spot. | Look around, find your items, check whether it is safe to go back. |
| **Walk as a ghost** (Reanimate) | A ghost body that walks on the ground, with normal Minecraft movement. | Look closely at a trap or the place you died, from the inside. |
| **Rematch** (Second Chance) | Fight a copy of whatever killed you, on your screen only, with your gear copied back and ten hearts. | A rematch against the player or mob that got you. |

You stay dead on the server the whole time. When you press the return key you land on the normal death screen and respawn as usual.

---

## Installation

1. Install [Fabric Loader](https://fabricmc.net/use/) 0.19.5 or newer for Minecraft 26.2.
2. Download [Fabric API](https://modrinth.com/mod/fabric-api) for 26.2 (0.160.0+26.2 or newer).
3. Put `deathcam-<version>.jar` and the Fabric API jar into your `.minecraft/mods` folder.
4. Start the game with the Fabric profile. Java 25 is required.

## Quick start

1. Die in any world (singleplayer or multiplayer).
2. On the death screen click "Freecam", then fly around with `W` `A` `S` `D`.
3. Press `F10` to open the DeathCam menu.
   - Click "Walk as a ghost" to walk around on foot.
   - Click "Rematch: fight your killer" to fight a copy of whoever (or whatever) hurt you in your last 10 seconds. It is greyed out when nothing hurt you (a fall, lava, the void...).
4. Press `E` at any time to go back to the death screen and respawn normally.

Tip: switch on "Death marker" in the menu to get a red beam that points to your body from anywhere.

## Controls

| Key | Action |
| --- | --- |
| `W` `A` `S` `D` | Move (fly in freecam, walk when reanimated) |
| `Space` / `Shift` | Up / down in freecam. Jump / crouch when reanimated |
| `Ctrl` | Faster in freecam, sprint when reanimated |
| Mouse | Look around |
| Left click | Swing (and mine or hit things in Second Chance) |
| Right click | Place, use or throw the item in your hand (Second Chance) |
| `Q` / `Ctrl+Q` | Drop one item / the whole stack (Second Chance) |
| `F10` | Open or close the DeathCam menu (while in freecam) |
| `F12` | Open or close the "Lost items" screen |
| `E` | Return to the death screen (default; rebindable) |
| `F5` | Third person, to see your ghost body |

The menu, lost-items and return keys can be changed in the menu. All DeathCam keys can also be changed under *Options → Controls*.

---

## Features

### Freecam
- Fly freely around the place you died, through walls and into caves.
- Adjustable speed (0 to 5) with a slider or by typing a value; optional smooth acceleration.
- An optional information panel shows your coordinates, distance from where you died and current speed.
- Vanilla smart cave-culling is switched off while in freecam to prevent terrain flicker underground.
- You can only see chunks the server has already sent. The mod cannot load more.

### Spectating other players
In freecam, open the F10 menu, pick a player from the "Spectate" dropdown list (everyone loaded near you) and press the button. You then see the world through that player's eyes and follow them wherever they go. Press the button again (it reads "Stop spectating") to return to freecam.

- **Switching players:** arrows on either side of the hotbar show the keys (`[` previous, `]` next, rebindable) that jump to the previous or next nearby player.
- **Their hand:** the first-person arm uses their skin, holds their item and plays their animations: swings, placing blocks and end crystals (the hand dips like in vanilla), throwing XP bottles, switching items, eating, drinking and drawing a bow. Only the main hand animates.
- **Their hotbar:** the vanilla hotbar shows a guess. The server only tells your client what is in their hands, so the mod remembers every item it sees any nearby player hold, all the time while you play (alive or dead), and places it in a slot. By the time you spectate someone, their bar is already filled in from what you watched them use. Treat it as a hint, not as fact.
- Their hearts are drawn above the hotbar like vanilla's (including extra rows and golden absorption hearts) and are real. Hunger and XP are not known to your client, so those show defaults.
- Freelook-style camera mods work while spectating, so you can look around them.
- Stopping and starting again is safe: the hidden freecam body follows them and leaving continues from their position and view.
- Only players your client has loaded (inside your render distance) can be spectated. Spectating does not work while reanimated.

### Dropping and pickups
- **Drop key:** `Q` throws one item of the slot you hold, `Ctrl+Q` the whole stack, with vanilla's throw velocity. Thrown items cannot be picked up again for two seconds. An item that does not fit in your inventory is thrown too.
- **Item physics:** drops fall, bounce and slide with the game's own item physics, merge with other stacks within half a block, burn in lava (netherite items and nether stars survive), vanish in the void and despawn after five minutes.
- **Block drops:** the tool matters. Silk Touch drops the block itself (and shears do for leaves), Fortune multiplies ore drops, leaves drop saplings, sticks and apples, gravel drops flint, and Efficiency and Aqua Affinity change how fast you mine.

### Death coordinates
The death screen has a "Copy coords" button (puts `X Y Z (dimension)` on the clipboard). There is also an unbound "Copy Death Coordinates" key in Controls that works any time after a death.

### Clips
Clips are experimental and off by default. Switch "Clipping" on in the F10 menu (the first time, a red warning says there is a high chance of crashing).

- With Clipping on, DeathCam records the game picture while you play, in a normal game and in Second Chance, and keeps the last N seconds ("Clip length" in the menu, 15 to 300 seconds, default 60).
- Clips are always full window size at 60 fps ("smooth"). If the game or capture gets slow, recording automatically captures less often (or a little smaller) so it does not add lag; playback stays at real speed.
- Every death saves the clip automatically ("Clip saved" top right). It ends just after the death screen appears. There is no key to press.
- Clips go to `deathcam-clips/` as MJPEG `.avi` files (VLC and most players open them). No sound.
- "Clips" in the F10 menu lists them, newest first. Click one to watch it in the game: Space pauses, arrow keys jump 5 seconds, and you can click or drag the white bar to jump anywhere. The in-game picture is a preview; open the file from `deathcam-clips/` in your video player for full quality.
- "Select" (top right of the Clips list) switches to selecting: click clips to tick them, use "Select all" / "Select none", then "Delete (N)" removes all the ticked clips after one "are you sure" question. "Done" leaves selecting.
- The toolbar has "Delete" (asks "are you sure"), "Rename", "Share" and "Trim".
  - **Share**: "Save to files" and "Copy path" (copies the clip's file path). The mod makes no network connections and runs no external programs.
  - **Trim**: move to a frame and press "Set start" / "Set end" (the kept part shows in yellow on the bar), then "Save trimmed copy". The original is kept, and the copy is cut without re-encoding, so no quality is lost.
- If a death does not produce a clip, "Clip failed: ..." shows in red and the reason is in `deathcam-clips/clip-log.txt`.
- Recording uses some CPU and up to about 450 MB of memory while Clipping is on. If a game update breaks screen capture, clipping turns itself off.

### Signs, books and maps
- **Signs:** place one and the vanilla sign editor opens; right click an existing sign to edit it. Edits stay on your screen.
- **Books:** right click a book and quill to write in it (Sign and close turns it into a written book); right click a written book to read it.
- **Maps:** right click a filled map to view it full screen. The server only sends a map's pixels while you hold it or see it in a frame while alive, so a map you never saw may show up empty.

### Lost items
- While you are alive the mod keeps a record of your inventory and XP.
- After you die (the items still drop as normal) open "Lost items" from the death screen, with `F12`, or from the menu to see exactly what you were carrying.
- The record lasts until your next death or until you leave the world.

### Reanimate
Click "Reanimate" in the menu and your camera becomes a ghost body that walks on the ground. You stay dead on the server.

- Vanilla-style movement: walking, sprinting, jumping, step-up on slabs and stairs, swimming (sprint forward to swim where you look), and hopping out of water.
- Crouching with `Shift`: lowered pose and camera, slower speed, no ledge falls, and a 1.5-block hitbox so you can squeeze through low gaps.
- Press `F5` to see your ghost: a red-outlined copy of your real skin with walking, swimming, crouching and swinging animations.
- Air is simulated, so the bubble bar drains and refills while you swim. This costs nothing unless Second Chance is on.

### Rematch (Second Chance)
Inside "Extras" there are two buttons for it: "Second Chance" starts just the extra life described below (no copy fights you, so it works even when nothing killed you), and "Rematch" starts it together with a fight.

Click "Rematch" and you get a client-side extra life with ten hearts, and a copy of whatever hurt you in your last 10 seconds (up to three of them) appears and fights you. Everything below is the extra life that makes the fight possible.

**Your gear comes back, locally.** A copy of your lost items appears in your hotbar and hands, and your lost XP fills the XP bar. Your real inventory is restored when Second Chance ends. Hotbar, bubbles and XP bar are vanilla's own.

You can be hurt by almost everything and the damage follows vanilla rules, including difficulty scaling and a short invulnerability window after each hit:
- Falls, drowning, starvation, burning (fire and lava keep burning you after you leave them), and the void.
- Melee hits (damage is rebuilt from the attacker's weapon, so a diamond sword hurts far more than a fist), arrows and other projectiles.
- Explosions (end crystals, TNT, creepers, fireballs, beds) with vanilla's distance falloff and body-wide shielding: a crystal sitting on a platform above you hurts much less.
- Cactus, magma blocks, lit campfires, sweet berry bushes, wither roses, lightning and evoker fangs.
- Hits knock you back. Armor you wear reduces melee, arrow, explosion and contact damage.

**Hunger follows vanilla's rules:** sprinting, swimming, jumping and taking damage cost exhaustion; saturation drains before food; you cannot sprint at 6 food or less; you regenerate when well fed and starve at zero (limited by difficulty).

When the hearts run out you get a vanilla death message in your own chat (for example "<you> was blown up by <player>", "<you> was slain by Zombie" or "<you> hit the ground too hard"), visible only to you, and you are returned to the death screen, now titled "You died, again." A totem of undying in your hand saves you once.

#### Using items in Second Chance
All of this happens only on your screen:

| Item | What it does |
| --- | --- |
| Blocks | Place with right click, mine by holding left click (vanilla break times). Placing on top of the highest block shows vanilla's "Height limit for building" message. Changes stay if the server redraws the area |
| Water / lava buckets | Pour (liquid flows, makes stone and obsidian where they meet) and scoop sources back up |
| Food | Hold right click to eat and refill hunger |
| Potions / milk | Hold to drink. Every potion works: its real effects, levels and durations are read from the item (vanilla and modded). Milk clears all effects. See *Potion effects* below |
| Bows / crossbows | Hold to draw, release to shoot an arrow from your inventory |
| Snowballs, eggs, XP bottles, wind charges, tridents | Thrown projectiles with a visible flight and impact |
| Splash / lingering potions | Thrown; splash potions affect you by distance (closer = stronger and longer), lingering potions leave a cloud that shrinks over 30 seconds and doses you once a second |
| Ender pearl | Teleports you where you look, for 5 damage |
| Flint and steel / fire charge | Light fires and TNT (primed TNT explodes after four seconds) |
| Armor | Right click to wear it; visible on your ghost |
| Hoes, shovels, axes | Till soil, make paths, strip logs |
| End crystals | Can be placed only on obsidian, crying obsidian or bedrock (nothing happens on other blocks). Punch one to detonate it |
| Fishing rod | Right click to cast. When the bobber dips with a splash, right click again to reel in a catch (fish, junk or rarely treasure). Right click at any other time reels the line in. Lure and Luck of the Sea count and the rod wears down. Fish are not pulled out of real water and mobs cannot be hooked |
| Doors, trapdoors, fence gates | Click to open and close (iron ones need redstone, so they stay shut). Doors place and break as a whole |
| Boats | Place on water, then right click to sail (`W/S` move, `A/D` steer, `Shift` to leave) |
| Containers | Chests, barrels and the like you opened earlier can be viewed as you last saw them |
| Anything else | `Shift` + right click places a client-side "ghost" copy. Punch it to pick it back up |

### Potion effects
Effects are read from the potion itself and shown in a list at the top right with their level and time left. Modelled like vanilla:

| Effect | What it does |
| --- | --- |
| Speed / Slowness | +20% / -15% walking speed per level (Slowness VII freezes you) |
| Haste / Mining Fatigue | Faster / much slower block breaking |
| Strength / Weakness | +3 / -4 damage per level on your hits |
| Instant Health / Instant Harming | Heal 4 / hurt 6 hit points, doubling each level |
| Regeneration / Poison / Wither | Heal, hurt (poison never kills) or hurt (wither can kill) on vanilla's timing, faster at higher levels |
| Resistance | 20% less damage per level (not against the void or starvation) |
| Fire Resistance | No burning, no fire or lava damage |
| Water Breathing / Conduit Power | Air never runs out underwater (Conduit Power also mines like Haste II) |
| Jump Boost | Higher jumps and safer falls |
| Slow Falling / Levitation | Floaty fall with no fall damage / drift upwards |
| Dolphin's Grace | Faster swimming |
| Absorption / Health Boost | Golden bonus hearts / extra hearts (a second row appears above ten) |
| Hunger / Saturation | Faster hunger drain / refills food |
| Invisibility | Your ghost body disappears |
| Blindness | The screen goes dark |
| Others (Luck, Nausea, Night Vision, Glowing, Darkness, omens, Weaving, Oozing, Infested, Wind Charged...) | Tracked and listed, but have no effect without a server |

A totem of undying now clears your effects and gives Regeneration II, Absorption II and Fire Resistance like vanilla.

### Terrain, elytra and combat
Second Chance uses vanilla's numbers for the world around you:

| Thing | What happens |
| --- | --- |
| Ladders, vines, scaffolding | Climb with forward or `Space`, hold `Shift` to stay put |
| Cobwebs, sweet berry bushes | Slow you down a lot; falling into a cobweb cancels fall damage |
| Honey block | Slows you, halves your jumps and lets you slide down its sides slowly |
| Soul sand | Slows you |
| Slime block, beds | Bounce you (slime cancels fall damage unless you crouch) |
| Ice, packed ice, blue ice, slime | Real block friction: slippery on ice, sticky on slime |
| Bubble columns | Magma lifts you, soul sand drags you down |
| Elytra | Jump in mid-air while falling to glide. Look up to climb, down to dive. Firework rockets boost you. Wall crashes hurt, and the elytra wears down |
| Boats on land | Slow on normal ground, very fast on ice |
| Armor | Reduces damage and wears down. Protection, Fire/Blast/Projectile Protection, Feather Falling and Thorns count |
| Shield | Hold right click to block melee hits and arrows from the front. Axes disable it for 5 seconds |
| Weapons | Sharpness, Fire Aspect, Knockback, Looting, sword sweep attacks (Sweeping Edge) and extra knockback when sprinting. Tools, weapons and bows lose durability (Unbreaking counts) |

### Item report
The first time you enter freecam the mod writes `config/deathcam-items.txt`, listing every registered item (including modded ones) and what it can do in Second Chance.

---

## Settings menu

Open it with `F10` while in freecam.

| Control | Effect |
| --- | --- |
| Speed slider and box | Freecam speed from 0 to 5 |
| Walk as a ghost | Walk on the ground instead of flying |
| Rematch | Fight a copy of your killer (turns on the ghost body and the extra life for you) |
| Smooth movement | Gradual acceleration in freecam |
| HUD | Show or hide the information panel |
| Hand | Show or hide your first-person hand in freecam (always shown when reanimated) |
| Death marker | Show or hide the red beam and distance that point to where you died |
| Items timer | Show the 5 minute countdown until your dropped items despawn, and whether their chunk is loaded (off by default) |
| Spectate, name box and List | Type a player's name (the start is enough) or pick from the List button, then follow them (freecam only) |
| View lost items | Open the lost-items screen |
| Key buttons | Rebind the menu key, lost-items key and return-to-death-screen key (click, then press a key; `Esc` cancels) |
| Reset keybinds | Restore the default keys |

The menu fits any window size: on a short window it splits into two columns (or squeezes together on a very small one).

Settings are saved to `config/deathcam.properties`. Key bindings are stored by Minecraft itself and also appear under *Controls*.

---

## Compatibility
- **Servers:** client-side only. While you are a ghost, vanilla attack and use clicks are cancelled before they are sent, so the server never receives odd packets from your dead player.
- **Camera mods:** works alongside Freecam and Freelook style mods; DeathCam yields the camera to them.
- **Crystal-speed mods:** a ghost end crystal removed early by such a mod still detonates.

## Known limitations
- Everything in Second Chance is local: the server never sees your hits, the damage you take, or your ghost, and mobs keep targeting your real (dead) body. That cannot change without a server-side mod.
- Second Chance is purely visual to everyone else: you cannot hurt real mobs or players, open real containers or change the server world.
- Not supported: riding minecarts or horses, spyglasses, brushes, shears and bone meal. Tipped arrows do not carry their potion effect, and golden apples and stews do not give their effects.
- The client cannot see unloaded chunks, and cannot read chests it has not opened.
- Only the enchantments listed above are modelled (others, such as Smite, Bane of Arthropods, Respiration or Depth Strider, do nothing).
- Shields do not block explosions, and thorns only works against mobs.

## FAQ and troubleshooting

**Is this a cheat? Can I get banned?**
It is built so that it should not give you an advantage: it only changes what your own screen shows, and it cancels attack and use clicks before they are sent while you are a ghost. It still does not change what any server's rules say, so if a server bans client mods or free cameras, follow its rules.

**Do my items really come back?**
No. Second Chance works on a *copy* of your items, shown on your screen only. Your real items are wherever the game dropped them. Use the Lost items screen and the death marker to find them.

**Why can I not see part of the world?**
Your client can only show chunks the server has already sent. DeathCam cannot load more.

**Where are the settings saved?**
In `config/deathcam.properties`. If the game complains about this file, delete it and it is recreated with defaults.

**Something does nothing after a Minecraft update.**
The mod switches a broken feature off instead of crashing. Useful diagnostics are written to the game log (`latest.log`) with a `[deathcam]` prefix. Please include that file when reporting a problem.

---

## Building from source
Requires JDK 25.

```
gradle wrapper --gradle-version 9.5.1
./gradlew build          # Windows: .\gradlew.bat build
```
The finished jar is in `build/libs`.

---

## Version history

**1.13.x**
- 1.13.115: the written PvP analysis screen is removed; the death replay is the only feature (its on-screen PvP read-out stays). F10 now has a single Death replay button.
- 1.13.207: Second Chance inventory: the vanilla container screen's own self-close (it closes when it thinks the player is dead) is now blocked directly while DeathCam's inventory is open, instead of relying on the alive check alone.
- 1.13.206: Inventory diagnostics: the close message skips the probe's own frames and names the real caller.
- 1.13.205: Fixed: opening the inventory in Rematch made the killer copy vanish (the game was told the player was no longer dying, so the mod ended the fight and Second Chance). That override is removed; the inventory still counts the player as alive.
- 1.13.204: Second Chance: a spear no longer drops out of sight in first person after a jab; the hand keeps a spear fully raised instead of the long attack-recharge dip (which lowered it below the screen for the whole recharge).
- 1.13.203: Second Chance ghost body: the body now turns like vanilla's player model. It swings toward the direction you are moving (so strafing and walking backwards show the angled body), the head can turn up to 75 degrees from it, and it follows your look when you attack, instead of being locked to the camera yaw.
- 1.13.202: Second Chance inventory: when the game closes the inventory screen, the on-screen message now also names the code that closed it (and the full trace goes to the log), to find the cause.
- 1.13.201: Second Chance: the Invisibility potion now really hides the ghost body (the per-tick refresh that forced it visible no longer overrides it, and its glow outline is off while invisible).
- 1.13.200: Second Chance: dropped items are now destroyed when they touch lava even while floating on its surface (the old check only looked at the block the item's centre was in, and items bob just above the lava).
- 1.13.199: Second Chance inventory: the vanilla inventory screen is no longer closed by the game when the dead player is checked. isAlive is now covered on both Entity and LivingEntity, isDeadOrDying is covered while it is open, and the screen is recognised by any class name containing Inventory.
- 1.13.198: Maps: switching between two different maps (same item, different map) now lowers and swaps the hand like vanilla, so the right map image shows without going through an empty slot; the shown stack also stays up to date while the item stays the same.
- 1.13.197: Second Chance: ender pearls have vanilla's 1 second cooldown between throws (the mod's own timer; the hotbar sweep is not shown).
- 1.13.196: Rematch copy: it no longer blows itself up with its own crystals. In the latest recordings two of three copy deaths were its own crystal going off 1-2 blocks from it (43 damage to itself after its totem popped). It now estimates the blast damage at its own position, only places a crystal when it would stay at least 4.5 blocks from it, and only detonates when it would survive the blast (otherwise it picks the crystal back up and waits longer).
- 1.13.195: Second Chance: holding right click on a door, trapdoor or fence gate keeps toggling it every 4 ticks, like vanilla, and a block in your hand is no longer placed against it meanwhile.
- 1.13.194: Item frames work locally in Second Chance / Rematch: right click puts the item you hold into an empty frame (uses one up) or rotates the item in a full one, left click takes the item out (it drops), and left click on an empty frame breaks it and drops the frame.
- 1.13.193: Breaking a flower pot with a plant in it drops the pot and the plant.
- 1.13.192: Note blocks work like vanilla in Second Chance / Rematch: right click raises the note by one (wraps after 24) and plays it with the block under it as the instrument, left click plays it without changing it, with the note particle; the block needs air above it. The sign editor is now vanilla's own screen (the game's real sign and hanging sign editors, front or back by where you stand), falling back to the old simple one only if it cannot open.
- 1.13.191: Beds break as one: breaking either half removes both and gives exactly one bed, like vanilla.
- 1.13.190: Ender chests: the contents you last saw are remembered (one per server, kept until you close the game, even after you leave the server) and shown in Second Chance and Rematch when you right click ANY ender chest, since they all share one inventory.
- 1.13.189: Second Chance: holding right click with a spear now plays the spear's own charge / joust animation (first person and third person), like vanilla.
- 1.13.188: Second Chance / Rematch: pressing the inventory key now always says what happened on screen when the inventory does not open (not in Second Chance yet, gear not given yet, key also set as the return key, opened but closed by the game, or the exact error), so the cause can be found.
- 1.13.187: Spectating: the experience bar is drawn with the game's own bar sprite (the same bar as vanilla) instead of a hand-drawn grey one.
- 1.13.186: Spectating: the first-person hand now plays the spectated player's own sword swing (the mod's own swing was overriding it).
- 1.13.185: Spectating: the 'n/total' player counter is gone.
- 1.13.184: Freecam: the hand no longer keeps the item you were holding (or your off hand item) when you died; plain freecam shows an empty hand. Reanimate, Second Chance and spectating are unchanged.
- 1.13.183: Second Chance: picking up water or lava no longer clears everything at once; the flow now recedes from its far ends back toward the source at vanilla speed (water every 5 ticks, lava every 30). Breaking one half of tall grass, flowers or other two-block plants now always removes the whole plant.
- 1.13.182: Second Chance / ghost: water and lava physics are now vanilla. Water sinking is 4x slower (0.005 gravity, not 0.02), the +-0.3 vertical speed clamp is gone, sprint-swimming uses vanilla's look-pitch steering and drag (0.9, Dolphin's Grace 0.96, vertical 0.8) instead of a custom blend, and shallow lava (below the knees) uses vanilla's lighter drag instead of full deep-lava drag.
- 1.13.181: Second Chance: after drinking, the empty bottle (or bucket) now takes the drunk potion's own hotbar slot on the player and the ghost body at once, so no empty or half-removed stack is left to flicker.
- 1.13.180: Second Chance: spear jab (and other item-specific swings) now animate in first person while walking; the hand uses the ghost body's own swing, which has the item's real swing length, and the player's swing state is mirrored for that frame.
- 1.13.179: Second Chance on its own (no killer to fight) no longer shows the Rematch score at the top of the screen.
- 1.13.178: Second Chance: right click (or Shift+right click) no longer drops a decoration copy of ordinary items on the ground; only things that really place as an entity (end crystals, boats, armor stands...) still do. Drinking a potion or milk now refreshes the hotbar snapshot at once, to stop the hotbar glitch after the bottle is handed back.
- 1.13.177: Fix: pressing E in Second Chance / Rematch did nothing. Vanilla closes an inventory screen on the same tick when its player is dead, so DeathCam now makes the dead player count as alive while that inventory is open. If the screen cannot be created you now get a message instead of silence.
- 1.13.176: Rematch Extreme and High: swings are no longer held back while the copy is up to 2.3 blocks above you (a jump or a block under it; it used to need under 1.6), and Extreme waits less for a falling crit. Recorded Extreme fights showed it standing in reach with a full swing ready about half the time.
- 1.13.175: Rematch: the Rematch score (wins - losses) now resets when you leave Second Chance or the death screen comes back, instead of carrying into the next rematch.
- 1.13.174: Second Chance / Rematch: the full vanilla inventory (E) is back, local only (clicks never reach the server). The return-to-death-screen key is now R by default (moved once for existing installs; unbind it for the old E behaviour). Placed crystals are hit like vanilla: crosshair pick, 3 block reach, exact hitbox, no hits through walls, quick taps always count.
- 1.13.173: spectate upgrades – if the player you follow dies or leaves range you switch to the nearest other player instead of dropping to freecam; the HUD shows their armor with durability, health, the nearest other player and its distance, and your place in the list (2/5); the player list is sorted nearest first with distance and health.
- 1.13.172: Rematch AI practice-bot techniques – W-tap/S-tap after hits (levels 1-3) and aim awareness: from High up it dodges (flips its strafe) after a reaction delay when your crosshair sits on it.
- 1.13.171: Rematch copies (and mob killers) now swim: in water they float, swim up toward you, move at water speed and climb out over the edge, instead of walking on land physics.
- 1.13.170: Extreme is now much harder: near-perfect aim (about 2 degrees of drift, one tick of reaction lag, fast turning), almost no misses, every swing timed to the full charge, crits whenever it jumps for them, no backing off, and it starts fighting after 1 second instead of 2. High and below are unchanged.
- 1.13.169: fixed the "0 health" bug: a health bar (yours or a copy's) with less than half a heart left showed empty although you were alive; it now rounds up like vanilla. Rematch copies crit less (60% of their hits were crits in the recordings, real players about 25%).
- 1.13.168: Rematch copies that fight with crystals now mostly work their crystals instead of swinging between them (recorded crystal fights have almost no melee). The data recorder logs the copy's own swings, hits, misses and crystals (ai_* events).
- 1.13.167: Rematch aim humanised from your rematch recording: the copy tracked you within 1-8 degrees (real players: 15-50) and landed every swing on Extreme. Its aim now drifts a few degrees, so some swings miss on their own; the extra miss chance was lowered to compensate.
- 1.13.166: Rematch AI tuned from 5 recorded player fights: it now misses like a real player (about half of swings land; a miss is a visible swing that does nothing), crits on about a quarter of hits instead of nearly every swing, jump-resets rarely, blocks for shorter bursts, and sometimes gives ground to 3.5-5.5 blocks before rushing back in. Harder levels miss less.
- 1.13.165: fixed "Stream closed" when making a Discord GIF or trimming a clip after opening Get link (or any other screen) from the player: leaving the player closed the clip file that Trim and GIF were still reading. They now open their own copy of the file, and the player reopens its file when you come back.
- 1.13.164: removed "Clip ends on your killer" (the camera that followed your killer after your death) and its setting.
- 1.13.163: the Extras button is now just called "Extras" (with its arrow), and every Rematch button (difficulty and Rematch) plus Practice sit under it, indented, only while it is open.
- 1.13.162: the F10 menu's player buttons are together at the bottom: Spectate, the player picker, then Extras (Rematch, Practice), which now has a little arrow (right when closed, down when open) and opens Rematch difficulty, Rematch and Practice right under it.
- 1.13.161: mass delete: a Select button in the Clips list lets you tick several clips (or Select all) and delete them together after one confirmation. Single delete now also removes the clip's .mp4 when its name was changed by the list's date format.
- 1.13.160: fixed two build errors: a lambda in the clip recorder used a variable that was not final, and the rematch arrow was created through an EntityType constant that does not exist in this game version (it is now looked up by its id).
- 1.13.159: Clipping no longer freezes the game: capture capped at 30 fps, buffers reused (far less garbage), encoder drops frames when behind, smaller clip memory (160 MB), JPEG quality 0.75.
- 1.13.158: "Clip ends on your killer" now also works for mobs (the camera hovers behind the mob that killed you). The camera only leaves the death screen once the killer is found, so there is no flicker when it is not. The pearl cooldown clean-up looks its fields up once instead of every tick.
- 1.13.157: Clips: new setting "Clip ends on your killer" (off by default). After you die the camera follows the player who killed you for about 5 seconds, so the clip ends on them instead of on your death screen, then returns to the death screen. Needs the killer to be loaded near you; otherwise you get the normal clip.
- 1.13.156: Clips: slow motion. A speed button in the clip player cycles 1x, 0.5x and 0.25x.
- 1.13.155: New "Extras (Rematch, Practice)" switch in the menu, OFF by default. With it off the mod is only the death camera: no Rematch, no Practice, no difficulty button, and no scouting of other players. Switch it on to get them back.
- 1.13.154: The "Fight killer" button is now called "Rematch difficulty" (Off / Low / Medium / High / Extreme).
- 1.13.153: Clips: Share has a new "Discord GIF" button. It makes a small looping GIF next to the clip (it plays right in Discord chat), shrinking the picture and frame rate until it fits under 10 MB. It uses your Trim range if you set one.
- 1.13.152: Practice: the menu has a new "Practice: fight a player" button. It lists players who were near you lately (with their scouted skill %), and picking one starts a Rematch against a copy of them, using their gear and fighting style. Everything stays on your screen, in memory only.
- 1.13.151: Second Chance potion effects (including the ones a Totem of Undying gives) now show with the game's own effect icons and backgrounds, top right, instead of the mod's coloured squares (with the time left under each; the old list is only a fallback). The totem pop animation also looks for the game's call in more places.
- 1.13.150: Rematch fighter behaviours (Medium and up, only for gear the killer was seen holding): shield (raised when you swing, front hits blocked, an axe disables it for 5 seconds), bow / crossbow (shoots with lead and arrow drop from a distance while strafing), splash potion (heals when hurt), and ender pearl (closes a big gap for 5 damage, like vanilla).
- 1.13.149: The Rematch scoreboard shows 0 - 0 from the moment Rematch starts.
- 1.13.148: Spectate safety check: the items shown in a spectated player's hands are clamped to what the item allows (a sword or spear is always one), so a bad stack count from a server can no longer show 5 swords or 3 spears.
- 1.13.147: Rematch AI: at Medium and up, a copy low on health backs away from you (to make you chase, or to eat) and eats a golden apple it was seen holding (regeneration, vanilla amounts), and it does not attack while doing so. A Rematch scoreboard (wins - losses, e.g. 0 - 1) shows at the top of the screen and resets when you leave the world.
- 1.13.146: Second Chance / Rematch: your hits now use the attack charge from BEFORE the swing restarts it (they were always landing at about 20% damage, which hid the attack cooldown), and weapon damage comes from the item's own attack-damage modifiers (exact for every weapon). The remembered-container screen (ender chest and others) now has the vanilla grey chest look.
- 1.13.145: Rematch scouting: while you are near other players, their fighting style (jump-crits, strafing, sprinting, swing speed) is measured, in memory only, and the Rematch copy fights like them (the start message shows a skill %). Also fixes the white box on the hotbar after throwing an ender pearl in Second Chance (the game's own item cooldown never ran down).
- 1.13.144: Rematch: copies (including a dead one frozen in the air) are removed the moment Rematch ends or you go back to freecam, and any leftover is swept away.
- 1.13.143: Second Chance: a thrown ender pearl (and snowball, egg, XP bottle) is now drawn from its item instead of an empty white box. Chorus fruit works like vanilla (a random hop up to 8 blocks) and the body stops eating before the fruit is used up, so the hotbar no longer flickers.
- 1.13.142: Rematch fixes: copies start with full health (the hearts showed 0 and they died in one hit), their real skin is no longer wiped every tick, and the endless white death puffs after a kill are gone (this also affected mobs you killed in Second Chance).
- 1.13.141: Rematch difficulty: the Fight killer button now cycles Off / Low / Medium / High / Extreme (default High, the old behaviour). It scales how long you get to get ready, hit chance, reach, attack speed, crits and crystal reaction time. Damage stays vanilla.
- 1.13.140: Rematch: a copy holding a Totem of Undying now survives one fatal hit (the totem is used up, with the game's own pop). Copies take vanilla explosion damage from crystals (yours or theirs), reduced by their armor.
- 1.13.139: Rematch: the armor you were wearing now comes back (it protects you and shows on your body). A copy that used crystals now holds one while it places and hits it, and tries more often.
- 1.13.138: Rematch: the killer copy's hearts above its name now use the same vanilla-style hearts as the rest of the mod (2 health each, 10 per row).
- 1.13.137: Rematch: player copies now use the killer's real skin (taken from the live player), and their weapon hits do vanilla damage (for example a diamond sword 7, plus Sharpness).
- 1.13.136: Rematch / Second Chance: the item pull-out (lower, swap, raise) when you switch hotbar slots now always plays, using the mod's own animation whenever it is in progress.
- 1.13.135: build fix (the rematch no longer refers to EntityType.PLAYER, which 26.2 does not have).
- 1.13.134: the menu button is just "Walk as a ghost".
- 1.13.133: Second Chance is now called Rematch in the menu. One button does it all: it turns on the ghost body and the extra life and starts the fight. It is greyed out with "no killer to fight" when nothing hurt you in your last 10 seconds, and "Reanimate" is now "Walk as a ghost". The rules underneath are unchanged.
- 1.13.132: if two or three different things hurt you in your last 10 seconds (players or mobs), a copy of each one is there and you fight them all at once. They start on different sides, spread out instead of standing on each other and each has its own name tag and hearts.
- 1.13.131: if a mob killed you, the rematch copy is that mob (same kind, held item and armor), with a name tag and hearts like the player copy. It walks straight at you and swings every second with the mob's own attack damage; creepers stop, hiss for 1.5 seconds and blow up (power 3) unless you get away. Ranged mobs (skeletons, blazes) come at you in melee. Bosses (Wither, Dragon, Warden, Elder Guardian) are skipped. Killing it can drop its normal loot.
- 1.13.130: the rematch copy uses end crystals if the player who killed you was seen holding them: it places one next to you, then hits it a moment later (power 6 blast with normal Second Chance damage and armor). You can punch the crystal first, like your own crystals. Death messages blame the copy.
- 1.13.129: the rematch copy has a name tag with its hearts above it (drawn by the mod), and a smarter fighter: it leads its aim, closes in sprinting, steps out of your reach between swings and circles, jumps to land critical hits (1.5x), changes its strafe when you hit it and bunny hops from far away. Still misses about 8% of swings.
- 1.13.128: the rematch copy is drawn with the killer's real skin (all skin layers), a red outline and normal walking arm and leg animations.
- 1.13.127: Second Chance rematch. While you are alive the mod remembers the last player who hurt you (name, skin, held item and armor). If you die and switch Second Chance on, a copy of that player appears a few blocks away with their skin and gear and fights you after a 3 second countdown. It is a simple fighter (walks up, strafes, swings on its weapon cooldown, misses sometimes) that exists only on your screen: the real player is not touched and nothing is sent to the server. You hit it with your Second Chance gear (it wears its armor); it hurts you with the normal Second Chance damage. New F10 switch "Fight killer" (on by default).
- 1.13.126: compatibility with external freecam mods (Easy Freecam): while you are dead in plain DeathCam freecam (not Second Chance), the other mod is switched off every tick so it cannot freeze the view, and if anything moves the camera away from the freecam body it is put back.
- 1.13.125: the stuck-screen safety net no longer runs while another mod (an external Freecam mod) is controlling the camera.
- 1.13.124: freecam can no longer leave you stuck on a dead, empty screen (just the hearts bar): if freecam ends by itself while you are dead, or you are dead with no screen for half a second, the death screen comes back. The reason freecam ended is written to latest.log ("[deathcam] freecam ended by itself").
- 1.13.123: spectate hand fixes: off-hand placing (crystals from the off hand) now dips the off hand, swing starts are detected more reliably, and the spectated hand always shows even if the Hand switch is off.
- 1.13.122: spectating now shows an empty experience bar (level 0) above the hotbar like vanilla; the spectated player's real XP is not shown because the server does not send it.
- 1.13.121: the first-death tips are shorter (three lines); failed clip uploads show a short plain message; if the ghost relay cannot be reached you get one on-screen note instead of silence.
- 1.13.120: clips that still have their automatic name show in the Clips list as the date and time (for example "Death - Dec 11, 11:31 PM"). Renamed clips keep the name you gave them.
- 1.13.119: the "Other ghosts" toggle is removed from the menu; seeing other DeathCam users' ghosts is always on (it still needs a relay address).
- 1.13.118: the Lost items menu now shows where you died (the same X Y Z and dimension as Copy coords).
- 1.13.117: the death replay is removed completely (recorder, replay bar, F10 button, key, extra mixin), and the death screen's "Coords to chat" button is gone. Only Copy coords is left.
- 1.13.116: death replay upgrade, Flashback style. Players wear their real recorded skins, armor, offhand item and sneak pose; the real players are hidden so everyone shows once; new Cinema view (slow orbit); HUD button hides the read-out; small timeline stays on screen while you fly.
- 1.13.114: death replay polish: it starts near the fight, the bar marks hits landed and healing, a gold hit marker and a direction arrow to your killer, a V key for views, a "finished" note, end crystals keep their identity instead of swapping places, and the replay can no longer be left behind (copies are removed whenever freecam ends or you change world).
- 1.13.113: the death replay is now "spectate yourself before you died": a first-person Eyes view (plus Behind / Fight / Killer) with the PvP reasons live on screen (health, killer distance and direction, CPS, damage trade, hit flashes, event feed, death summary). The top-down map and wireframe views are removed, and F10 Death replay turns freecam on for you when you are dead.
- 1.13.112: the death replay is now a real 3D replay inside the world (player copies with skins, held items and swings, end crystals, orbit camera, control bar). It is opened from the F10 menu and the death screen button is gone.
- 1.13.111: death replay is now a 3D wireframe replay (orbit camera, focus on you / killer / the fight, paths, look direction, swings) with a map view option, plus a full PvP analysis report (damage trade, hit rate, CPS, spacing, crystal hits, healing, verdict, timeline) reachable from the F10 menu. The death screen buttons are back to the previous layout.
- 1.13.110: the death screen's extra buttons are now three compact rows (Freecam | Lost items, Copy coords | Coords to chat, Death replay) and move up on short windows, so they no longer run off the bottom of the screen.
- 1.13.109: polish: the first-death tips now reliably show only once (the old way depended on a screen hook that may not exist), cleaned up unused code in the replay screen, and checked the new screens for mismatched code blocks.
- 1.13.108: Lost items menu: also shows what killed you (the server's death message, e.g. "was slain by X using [Sword]") and what the killer was holding.
- 1.13.107: death replay: a top-down replay of the last 20 seconds before you died (positions, facing, health, held items, swings, end crystals, damage moments), with play / pause, speed, scrubbing, zoom and panning. Death screen button and an unbound key.
- 1.13.106: first-death tips: the first time you ever die, the death screen shows a short note on Freecam, F10, the player-switch keys and Lost items. It is shown once.
- 1.13.105: death coordinates: Copy coords and Coords to chat buttons on the death screen, plus an unbound "Copy Death Coordinates" key (Controls). "Coords to chat" opens chat with "I died at X Y Z (dimension)" typed in once you respawn.
- 1.13.104: spectating: the spectated player's health is shown as hearts above the hotbar, like vanilla.
- 1.13.103: spectating: previous / next player keys (`[` and `]`) with arrows shown on either side of the hotbar.
- 1.13.102: spectating: the Spectate name box is now a player list (pick from everyone loaded nearby).
- 1.13.101: spectating: the hand now dips when they place blocks, end crystals or throw things, and lowers and rises when they switch items. Their hotbar guess is learned from every nearby player all the time, not only while you spectate.
- 1.13.100: clips: new Trim (Set start / Set end / Save trimmed copy, lossless), Get link (opt-in upload with a confirmation), the share buttons moved to a second row so the status text no longer overlaps them, and recording backs off further when the game is slow. README clips section rewritten.
- 1.13.99: clips: click or drag on the progress bar in the clip player to jump to any point in the clip (it pauses while you drag and carries on afterwards).
- 1.13.98: fixed the death marker drifting off the body in third person (F5): it is now drawn from the camera's real position and angles, including the F5 offset and the front view.
- 1.13.97: cleanup: removed unused code (an old hand-drawn hunger, air and hotbar HUD that vanilla's own HUD replaced, the old low/medium clip modes and the old Sure? delete button). Clips fall back to capturing once per game tick if the per-frame hook is ever refused by the game.
- 1.13.96: clips: smoother. Recording now measures how much time each capture costs and backs off so it never uses more than about a third of the game's time (a big window records fewer frames a second instead of stuttering), limits how many screenshot requests can wait at once, and no longer saves a stray clip if you leave the world right after dying.
- 1.13.95: clips: new Rename button in the clip player, next to Delete and Share. It renames the .avi (and its .mp4, if there is one).
- 1.13.94: clips: a clip now ends just after the death screen appears and stays on it, and clips play at real speed (gaps from lag are filled by repeating the last frame) instead of in slow motion.
- 1.13.93: clips: the Clip quality button is gone; clips are always full window size at 60 fps, captured every rendered frame. The recording buffer holds up to 450 MB, so very long clips keep the most recent part.
- 1.13.92: clips: the clip now includes the death itself. Recording continues for 1.5 seconds after you die before the clip is saved.
- 1.13.91: clips: the in-game player now shows the picture as a real texture (up to 960 px wide, full colour) instead of blocks. If the game does not allow it, it falls back to the block picture automatically.
- 1.13.90: clips: the in-game player picture is much sharper (480 blocks wide instead of 256, finer colours) and has an Open in player button that plays the clip in your normal video player at full quality. The saved .avi files were always full quality; only the in-game preview was blocky.
- 1.13.89: clips: deleting a clip, from the list or the player, now asks "Are you sure you want to delete this clip?" with Delete and Cancel buttons.
- 1.13.88: clips: new Smooth clip quality (1280 px at 60 fps, captured every rendered frame instead of every game tick). The recording buffer is capped by memory, so very long Smooth clips keep the most recent part.
- 1.13.87: clips: new Clip quality button in the F10 menu (Low 854 px / 10 fps, Medium 1280 px / 20 fps, High full window size / 20 fps). Old saved clip size settings no longer force low resolution. The picture is never shrunk below the chosen width.
- 1.13.86: clips: fixed recording switching itself off ("image size is not divisible by downscale factor"); the picture is now shrunk only by a factor that divides the window size exactly.
- 1.13.85: clips: fixed clips playing back far too short and fast; they now play at the speed the frames were really captured at, so a clip lasts as long as the time it covers.
- 1.13.84: clips: much less lag (the game now shrinks the picture on the GPU before it is read back, the encoder runs at low priority) and better quality (smoother 20 fps and 960 px wide by default, higher JPEG quality).
- 1.13.83: clips: fixed clip recording not working on 26.2 (the game's main render target moved to the GameRenderer, so the recorder now finds it wherever it lives).
- 1.13.82: clips: fixed a memory leak in screen capture (the captured images were never freed, a likely cause of crashes), a wider search for the game's screenshot method with a pixel-by-pixel fallback, and failures are now shown ("Clip failed: ...", clip-log.txt, status line in the Clips screen) instead of being silent.
- 1.13.81: fixed the two-column menu splitting the Spectate button from its name box (the box landed in the other column).
- 1.13.80: the clip player has a toolbar: Delete (with confirmation) and Share (Save to files, Copy to clipboard).
- 1.13.79: the death message for a Second Chance death is now added to your own chat with the client's own chat call (it is never sent to the server or other players).
- 1.13.78: clips are automatic: with Clipping on, every death (normal game and Second Chance) is saved to the Clips list and "Clip saved" shows in the top right. No clip key.
- 1.13.77: clipping off by default behind a red crash warning, a Clips screen in the F10 menu lists clips and plays them in the game.
- 1.13.75: Mod Menu support (the DeathCam settings open from the Mod Menu config button). Leaves now drop like vanilla: saplings, sticks and apples roll independently, Fortune improves them, Silk Touch and shears give the leaf block, and leaves with no log nearby decay on their own after you cut a tree.
- 1.13.74: new Items timer toggle in the F10 menu (off by default): the 5 minute countdown until your dropped items despawn, paused while their chunk is not loaded. Fishing rod: cast with right click, the bobber flies, lands and floats, fish bite (the bobber dips with a splash), right click in time to reel in fish, junk or treasure (Luck of the Sea and Lure count; the rod wears down; XP is awarded). Doors, tall plants and beds now place both halves, break as one and drop once, and doors, trapdoors and fence gates open and close when clicked.
- 1.13.73: dying in Second Chance now prints the vanilla death message in your own chat, only on your screen: slain by a mob or player, shot, blown up (by the nearest player within 20 blocks, if any), fell, drowned, starved, burned, lava, cactus, berry bush, magma, lightning, magic, wither and more.
- 1.13.72: safety clean-up while spectating (the real player can never be left holding the spectated player's item after a failed frame or when leaving freecam); README updated for the spectating features.
- 1.13.71: fixed spectating getting buggy when you stop and start again: the hidden freecam body no longer flies off while you follow someone, and leaving or re-entering starts cleanly from their position and view.
- 1.13.70: while spectating, the first-person arm plays the spectated player's animations: swings, throwing XP bottles and other items, eating, drinking and drawing a bow.
- 1.13.69: while spectating, the first-person arm uses the spectated player's skin instead of yours.
- 1.13.68: fixed the build error in the sign editor (the text box has no filter setting in 26.2; long lines are now cut to 90 pixels instead).
- 1.13.67: README rewritten to be friendlier for new players: an overview of the three modes, a short glossary, an FAQ and an up-to-date settings table.
- 1.13.66: camera mods such as Freelook now work while spectating, so you can look around the spectated player.
- 1.13.65: spectating now shows vanilla's own hotbar for the spectated player. The server never sends their hotbar, so it is a guess built from the items seen in their hand (a known item returns to its slot, a new one takes the first free slot). The first-person hand shows what they hold.
- 1.13.64: removed the Spectate `R` key; spectating is started from the F10 menu's name box only.
- 1.13.63: while spectating, the first-person hand now shows the spectated player's main hand and off hand items instead of yours.
- 1.13.62: Spectate button with a player name box in the F10 menu (freecam only): type a name (the start of it is enough) and press the button to look through that player's eyes; press it again to stop. The R key still cycles through nearby players.
- 1.13.61: fixed drinking and eating glitching like a hologram, especially while sprinting: the ghost body no longer finishes using the item by itself (it fought the hotbar and could consume the item twice), and using an item now ends sprinting and slows you to a fifth, like vanilla.
- 1.13.60: signs now use our own editor (vanilla's sent its text to a sign the server does not have, so edits never stuck): four lines, front/back, waxed signs are locked. Dropping: Q / Ctrl+Q drop key, items thrown with vanilla velocity and a two-second pickup delay, stack merging, lava and void destroy items, full inventories drop the overflow, tool-dependent block drops (Silk Touch, Fortune, shears, saplings, flint), Efficiency and Aqua Affinity.
- 1.13.59: fixed the build error in the sign code.
- 1.13.58: signs (placing opens the editor, click to edit), writable and written books, and a full-screen map view, all local to your screen. "Other ghosts" is on by default (it still needs a relay address).
- 1.13.57: other DeathCam users' ghosts are visible through a self-hosted relay (`tools/relay/Relay.java`, set `relay=host:port` in the config); new "Other ghosts" toggle in the menu.
- 1.13.56: boats: your seated body now faces along the boat (head turns up to 105 degrees), no walking legs or sprint dust while sailing, no fall damage after leaving a boat.
- 1.13.55: tridents have no cooldown: click as fast as you like, or hold right click to throw one every tick.
- 1.13.54: new Spectate key (`R`): look through other players' eyes from freecam, with the item they hold shown on screen. Removed the FOV slider (and the freecam FOV override) from the menu.
- 1.13.53: the settings menu now fits any window size (two columns on short windows). Fixed: webs no longer let you step up blocks at full speed, elytra wall crashes use the speed going into the wall, boat and ghost friction edge cases. README rewritten for terrain, elytra, shields, enchantments and potions.
- 1.13.52: terrain: ladders, vines and scaffolding climb; cobwebs and berry bushes slow you; honey and soul sand slow you (honey also halves jumps and slides you down walls); slime blocks and beds bounce you (slime cancels fall damage unless you crouch); ice and other blocks use their real friction; bubble columns lift or drag you. Elytra (jump in mid-air while falling, firework rockets boost, wall crashes hurt, wears down). Boats on land use the ground's friction (slow on land, fast on ice). Combat: Protection, Fire/Blast/Projectile Protection, Feather Falling and Thorns; armor, tools, bows, shields and elytra lose durability (Unbreaking aware); shields block frontal melee and arrows (axes disable them); Sharpness, Fire Aspect, Knockback, Looting, sword sweep attacks (Sweeping Edge) and sprint-knockback hits.
- 1.13.51: removed the "End crystals can only go on top of..." message (an invalid spot now just does nothing). Death marker redrawn: smooth anti-aliased beam with a glow, bright core, sky fade and gentle pulse, a diamond where your body lies, and a label that glides. Full potion support: effects are read from the potion item (all vanilla and modded potions), 30+ effects tracked, effect list on the HUD, splash falloff, lingering clouds, absorption and health boost hearts.
- 1.13.50: working offhand in Second Chance: the swap-hands key (F by default) swaps your held item with the offhand, the offhand shows in first person, a lost offhand item comes back, and an offhand totem saves you.
- 1.13.49: removed the older simple falling-sand/sugar-cane code that duplicated the new block physics.
- 1.13.48: block physics in Second Chance: sand, gravel, concrete powder and anvils fall when what is under them is removed, and unsupported plants, sugar cane, cactus, torches, rails and so on break (cascading up a column) and drop their item.
- 1.13.47: Second Chance uses the game's own hunger bar (textures, saturation shake) fed by the ghost body.
- 1.13.46: FOV slider in the menu (30-110, starts at your normal FOV; only applied while freecam / Second Chance is active and put back afterwards).
- 1.13.45: new "Death marker" switch in the menu (off by default): a red beam shooting up from your dead body with the distance in white. The "Hand" switch now only affects plain freecam; Reanimate and Second Chance always show the hand.
- 1.13.44: eating/drinking/bow animation reworked: the real player is only put in the "using item" pose while its hand is drawn (the game swallowed clicks and sent a release-item packet while it was truly using an item); the ghost body plays the sounds and crumbs.
- 1.13.43: ender pearls are really thrown (visible flight, any direction, no block needed below); you teleport where they land.
- 1.13.42: boats glide instead of stepping, fall when driven off the shore, and a popped totem shows the game's own floating totem with no message.
- 1.13.41: you can hit mobs in Second Chance: they take vanilla weapon damage (crits, cooldown, knockback), play the game's own hurt and death animation, and drop their usual items and experience orbs (only you see them). Mobs are put back the way the server has them when Second Chance ends.
- 1.13.40: vanilla sounds for everything you do in Second Chance (footsteps, swimming, splash, landing, hurt/fire/drown/fall, placing and hitting blocks, buckets, fire, tools, throwing, bows, pearls, armor, totems, burp), the eat/drink/bow-pull animation for potions, milk and bows, and the XP bar is only hidden while the mod is active, so the mod leaves your normal living game alone.
- 1.13.39: sprinting kicks up the crumbs of the block under you (vanilla's sprint dust) instead of white puffs.
- 1.13.38: a camera mod (Freecam...) now starts at your ghost body instead of the dead body.
- 1.13.37: crystal blast damage: exposure rays start a hair inside your body (a ray along the floor no longer counts as blocked) and a failure in the damage code is logged instead of silently skipping the hit.
- 1.13.36: the hotbar no longer keeps bobbing after you pick up an item (the pop animation is now counted down while Second Chance is on).
- 1.13.35: eating plays the game's own animation, sound and food particles for every food, and takes the food's real eating time.
- 1.13.34: back to the original heart textures, with vanilla's damage animation (white blinking outlines, pale lost hearts, low-health jitter).
- 1.13.33: Second Chance hearts are vanilla's own (hit blink, low-health shake), fed by the ghost body's health.
- 1.13.32: vanilla knockback values: blasts add (1 - distance) x exposure away from the centre, projectiles push 0.4, sprinting melee hits push 0.9 instead of 0.4.
- 1.13.31: blocks you mine or blow up in Second Chance drop an item only you can see, with the game's own item physics. Walk into it to pick it up (ores, stone and dirt drop what they do in survival; explosions drop about 1 in power blocks).
- 1.13.30: the first-person hand no longer stays off screen in Second Chance (falls back to the mod's own equip animation when the game's is stuck lowered).
- 1.13.29: sprint jumping no longer jitters the camera (the body is no longer flagged as sprinting on the ground; sprint puffs are spawned directly).
- 1.13.28: fixed the build (ParticleEngine.destroy/crack don't exist in 26.2). Explosion debris now uses puffs, mining shows the vanilla crack overlay.
- 1.13.27: particles in Second Chance (sprint and landing dust, mining chips, explosion clouds and debris, ender pearl and totem effects, torches, lava and campfires around you) and the game's own reload indicator and hand animation.
- 1.13.25: Second Chance hotbar and drowning bubbles are vanilla's own again.
- 1.13.19 to 1.13.24: end crystal placement rules and vanilla explosion exposure, mod-compatibility fixes, performance work, remembered containers, inventory guard.
- 1.13.0 to 1.13.18: items usable client-side (throwables, bows, potions, armor, tools, boats), "Hand" switch, return-to-death-screen key, knockback, fire, flowing liquids.

**1.12.x**: ghost items for every item, scooping buckets, explosion and item use (end crystals, TNT, ender pearls, totems), "You died, again." screen.

**1.8.x to 1.11.x**: Second Chance (originally "Super Death"), local tools and gear, vanilla hunger and bubbles, vanilla damage, real crouching.

**1.0 to 1.7**: freecam, lost items, Reanimate ghost body, settings menu.
