# Burrow

A mining, travel and building bot for Minecraft **26.3** (Fabric). It works like Baritone, but you run it from a menu instead of typing commands.

- **Mine**: tick the ores you want. It works out which one is quickest to reach, digs there, takes the whole vein, picks up the drops and moves on. With nothing in range it digs a branch mine at the best height.
- **Go to**: type coordinates or pick a waypoint. It walks, jumps, swims, digs, bridges and pillars.
- **Build**: walls, rooms, towers, domes, stairs and more from blocks in your inventory, or schematics (`.schem`, `.litematic`, `.nbt`).
- **Stay alive**: keeps away from lava, long drops and mobs, fights what gets too close, uses a shield, walls itself in when too many mobs come at once, eats, heals, and as a last resort leaves the world before you die.
- **PvP help**: swaps between anchors and glowstone, picks the next totem, your sword or food, equips totems with a right-click, and hides explosion and totem particles. This was the separate mod *Respawn Anchor Help*.
- **Map**: every chunk you have loaded, seen from above, for each world and dimension. It is still there the next time you play. Click a spot to save it as a waypoint or to walk there.
- **Waypoints**: save where you stand, click on the map or type in X, Y and Z. Each one has a name and a colour, and you choose whether it shows on the map, in the world, both or neither.
- **FPS counter**: pick one of eight spots at the edge of the screen on the *Display* page. It makes room for boss bars, effect icons and the status panel.
- **See the plan**: the route, the blocks it will dig (red) or place (blue), the ores and the mobs it is avoiding are drawn in the world.

![The Mine page](docs/menu.png)

![The map with waypoints](docs/map.png)

| Safety settings | Building a room |
|---|---|
| ![Safety page](docs/safety.png) | ![Ghost blocks while building](docs/building.png) |

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/installer/) 0.20.1 or newer for Minecraft 26.3.
2. Put the jar from the [dist folder](dist) and [Fabric API](https://modrinth.com/mod/fabric-api) for 26.3 in your `mods` folder.

Only you need the mod. The server and your friends don't.

If you still have the *Respawn Anchor Help* jar, delete it. Burrow keeps its own version switched off while that one is installed, and takes over its settings and keys.

## Updates

When the game starts, Burrow looks for a newer version in the [dist folder](dist) here on GitHub and downloads it into your `mods` folder. It loads the next time you start the game, and the old jar is removed then. Turn it off or check by hand on the *Updates* page.

It only gets versions for the Minecraft version you play. After moving to a new Minecraft version, download the jar once by hand.

## Keys

| Key | Does |
|---|---|
| **B** | Open the menu |
| **U** | Open the map |
| **N** | Start mining, pause, continue. While placing a build: confirm |
| **J** | Stop. While placing a build: cancel |

Change them under Options, Controls. Pressing a movement key also pauses the bot, so you can always take over.

## Good to know

- Bring a pickaxe, food, a sword, a stack of cobblestone, torches and a shield. It works without them, but slower and less safely.
- Save a waypoint named `Home` and set *When inventory is full* to *Go home* to have it walk back by itself.
- It won't dig through planks, glass, bricks and other blocks people build with. Turn that off under *Movement*.
- Left-click changes a setting, right-click puts it back to normal.
- With [Mod Menu](https://modrinth.com/mod/modmenu), the settings also open from the mod list, even on the title screen.
- Schematics go in the `schematics` folder inside your Minecraft folder, the same one Litematica uses. The Build page has a button that opens it.
- Settings and waypoints are saved in `config/burrow.json`, the maps in the `burrow-map` folder inside your Minecraft folder. If a server starts over with a new world, delete its folder in there to start a new map.
- It lowers the risk of dying a lot, but it can't remove it. Lag, a creeper from behind or another player can still get you.
- Only use it where everyone is fine with it. Most public servers ban this kind of mod.

## Build it yourself

Needs Java 25.

```
./gradlew build                 # makes build/libs/burrow-<version>.jar and runs the path finding tests
./gradlew runClient             # starts the game with the mod
./gradlew runClientGameTest     # plays test scenes in a real game: mining, lava, mobs, building, the menu
```

`BURROW_TESTS=mine,lava` runs only those scenes. `BURROW_WILD=<seed>` leaves it mining alone in a normal world on hard.

To publish a version, raise `mod_version` in `gradle.properties`, run `./gradlew publishJar` and commit. Once that is on the default branch, everyone's game picks it up.

The code is in layers: `core` finds paths and knows nothing about Minecraft, `bot` plays the game, `map` remembers what the world looks like, `ui` is the menu and everything drawn on screen. `pvp` is the hotbar help and works without the bot.
