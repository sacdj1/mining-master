# Mining Master

A client-side addon for **[Asteroid](https://modrinth.com/mod/asteroid)**, made for the **Mining Masters** plot on DiamondFire (`mmnw.diamondfire.games`).

> [!IMPORTANT]
> **You need Asteroid installed.** Mining Master is an Asteroid addon and won't load without it.
> Get Asteroid here: **https://modrinth.com/mod/asteroid**

## Install

1. Install [Fabric](https://fabricmc.net/use/) for **Minecraft 26.3**.
2. Put these in your `mods` folder:
   - [Asteroid](https://modrinth.com/mod/asteroid) (0.4.3)
   - [Fabric API](https://modrinth.com/mod/fabric-api)
   - `mining-master-1.0.0.jar` from the [Releases](https://github.com/sacdj1/mining-master/releases) page
3. Start the game. Everything is in Asteroid's GUI under the **Mining Master** category.

## What's in it

**Modules** (category *Mining Master*)

| Module | What it does |
|---|---|
| Item Info | Rarity, value, processing time, enchant, modifier and museum marks on items; rarity tints; processor progress bars. |
| Layer Guard | Stops you breaking the floor under you (and optionally the ceiling) so you don't dig yourself into a hole. |
| Line Guard | Only lets you break blocks in a straight tunnel ahead of you. |
| Mine Area | Named boxes for your mining areas, with a HUD. |
| Fall Preventer | Won't let you break a block that would drop you into a fall that kills you. |
| Block Highlight | Highlights chosen blocks around you (`.block <block>`). |
| Fancy Selection | A nicer block selection outline. |
| Clear Slots | Press X to empty your marked slots (hover a slot, press Z to mark it). |
| Extract Key | Press R in a loot chest to take everything, one stack at a time. Mining Masters plot only. |
| Snowball | While you hold a snowball, shows where it lands and the 3x3 of snow it makes. Plot only. |
| Grass Boots | Shows the 3x3 area your Grass Boots affect. |
| Mention Ping | Sound, mark and desktop notification when someone says your name. |
| Auto Join | Joins Mining Masters when the game opens. |
| Discord RPC | Discord status: what you're doing, inventory worth, museum progress. |
| Extras | Small helpers (e.g. getting out of a block you're stuck in). |

It also adds options to Asteroid's own modules: Break Indicators follow DiamondFire's break bar, Freecam has collision and only works on the plot, Auto Clicker only repeats right click while you hold it, at a human pace (up to 10 a second) and only on the plot, Inventory Tweaks loses its automatic extract/insert/drop, and chat lines can be copied.

**HUD elements:** item value, processor jobs, progression, museum, plus status lines for the guards.

**Commands:** `.goal <item>` (the Progression HUD guides you to it), `.museum`, `.block`, `.keyconflicts`, `.snapshot`.

## Building

Asteroid isn't published to a Maven repository, so the build reads it from your local Maven repo. Install your `asteroid-0.4.3.jar` there first:

```sh
mvn install:install-file -Dfile=asteroid-0.4.3.jar -DgroupId=meteordevelopment \
  -DartifactId=meteor-client -Dversion=asteroid-0.4.3-local -Dpackaging=jar
```

Then build with JDK 25:

```sh
./gradlew build
```

The jar ends up in `build/libs/`.

## Rules

Mining Master is made to be used **within DiamondFire's rules and the rules of the Mining Masters plot** (owned by **Synfall** and **StardustGemini**). If the plot owners or DiamondFire ask for something to be changed or removed, it will be. You're responsible for how you use it.

Mining Master isn't made by, or affiliated with, DiamondFire or the Mining Masters plot owners.

## Contributing

Contributions are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) first: every change must follow DiamondFire's rules and the plot's rules, and every module must say where it works (⛏ / 🔥 / anywhere).
