# Castle Lib

A shared library for [Thaumaturge](https://www.curseforge.com/minecraft/mc-mods/thaumaturge) add-ons on NeoForge 1.21.1:
host bug fixes, research-book hooks, helpers and APIs for mod authors. It is a library, not a port of an older mod.
Version 0.8.6, Minecraft 1.21.1, NeoForge. MIT licence.

Castle Lib mixes into Thaumaturge at runtime. It contains none of Thaumaturge's code or assets. Players normally install
it only because another mod asks for it.

## Requirements

- Minecraft 1.21.1, NeoForge 21.1.265 or newer
- Thaumaturge 1.1.x (declared range 1.1.0 up to, not including, 1.2)
- Optional: JEI (creature cells on JEI's construct page), Homeostatic 2.12.1 or newer (body-environment compat),
  Botania and Neo Vitae (the shared helpers for them load only when those mods are present), Sable (the portal fork
  runs only with Sable)

## What it provides

**Fixes and checks for Thaumaturge**
- Fixes for Thaumaturge 1.1.1, each with a switch in `config/castlelib-common.toml`, section `fixes`, active only on
  exactly 1.1.1: the golem press takes only the exact items asked for; a hungry node on an airship spares its own
  ship; the vis amulet no longer drains aura into a wand with under one whole vis of room; a node on an advanced
  stabilizer no longer decays; a rift sweep no longer erases warded blocks.
- Host canary: at startup it checks each mod that depends on Thaumaturge against Thaumaturge's own class files and logs
  one warning naming any mod that uses a class or method that is gone. It only logs. Switch: `canary.hostCanary`.
- Magic Bees compat: brings back the silver ore bee species Magic Bees 1.0.5 drops. Switch:
  `compat.magicBeesOreSpecies`.

**Research book**
- Creature cells in research constructs: `entity:<namespace>:<path>[|scale=..][|yaw=..][|nbt=..]` draws a creature in a
  construct cell, in the book and in JEI. Example: `entity:minecraft:zombie|scale=0.5|yaw=90|nbt={Baby:1b}`. A bad
  string draws nothing and logs one warning. Limit: a construct whose only non-empty cells are creatures draws nothing.
- Research tab backgrounds: list textures in `assets/<anything>/castlelib/research_backgrounds.json`
  (`{ "textures": ["mymod:textures/researchback.png"] }`) and the tab shows one large picture that pans with the map,
  not Thaumaturge's repeating 256 px tile. A resource pack can opt in any tab.

**Helpers for mod authors**
- Construct cells and backgrounds are data only. Optional Java: `EntityCellSpec.isEntityCell` / `parse`,
  `ResearchBackgrounds.isRegistered` / `register`.
- Rig: bendable limbs for player and skeleton models (opt-in layers; off with Bendable Cuboids), a pose event, a bone
  API, held-item and hand frames, a first-person hand FOV policy, and off-by-default debug hooks.
- Spawn ring: `SpawnRing.find(level, centre, type, random[, Options])` finds a legal spawn spot in a ring around a point.
  It never loads chunks and avoids Create contraptions and Sable sub-levels.
- CombatHooks: scale hooks other mods can set (attack window, i-frames, cooldown scale, poise numbers).
- Shared helpers moved in at 0.7.8 (used by the ports; Castle Lib itself never calls the Botania and Neo Vitae ones):
  claw target API (`ClawTarget`, `ClawTargets`, from Gadomancy), add-on aspect packs (`AddonAspectPacks`: a
  resource pack that loads only when an add-on mod is present), Botania mana helper (`BotaniaMana`), Neo Vitae blood
  points helper (`NvLp`).
- CastleLibFeatures: opt-in gating (see Optional features).
- Portals: a fork of the AeroPortals portal system (MIT, credited in `NOTICE` and `CREDITS.md`) for ships and portals,
  active only with Sable. Command `/castlelib portals teleport|methods|ships|recover` (op level 2); config
  `castlelib-portals-server.toml`.

**Silver (The Silver Age and Witchery)**: data only, every foreign entry optional. Silver tools and the silver arrow
count as silver for Witchery; Witchery's werewolf and vampire, Thaumaturge's tainted and eldritch creatures and about
139 monster ids from the pack's mods are sensitive to silver. Human-like beings (illagers, witch, cultists, samurai,
pech and others) are in `#castlelib:not_silver_sensitive` and left out. Thaumaturge aspects for The Silver Age's silver:
ingot metallum 10, desiderium 5, ordo 9; nugget metallum 1, ordo 1; ores and raw silver as the ingot plus terra.

## HUD instruments (off by default)

Castle Lib can draw health, armour, hunger and air (and water, with Homeostatic) as bronze-capped glass instruments.
**With the instruments switched on, Castle Lib replaces the vanilla health, armour, hunger and air rows** with them;
hearts, armour icons, drumsticks and bubbles are no longer drawn. They are off by default since 0.8.6 (0.8.5 had them
on). Switch: `hud_instruments` in `config/castlelib-hud-client.toml` (client only; `true` = instruments, `false` = the
vanilla rows). The same file holds `hud_warn_at` and `hud_worst_at`, the levels at which an instrument starts to warn.

## Optional features

Off unless a mod that needs them says so. A dependent calls `CastleLibFeatures.require(Feature...)` from its
constructor (the set freezes at Castle Lib's first registry event); a data condition `castlelib:feature` keeps the
matching recipes and tags out otherwise. Nothing idle is registered or ticked.

- **Combat windows:** a perfect block (a shield raised just before a hit; it keeps the shield up even against an axe).
  Switched on today by Thaumic Concilium and Thaumic Horizons through a temporary bridge.
- **Electrum:** `castlelib:electrum_ingot`, `electrum_nugget`, `electrum_block` in the `c:` electrum tags, so mods that
  wait for electrum (Forestry smelter recipes, Magic Bees' electrum bee) wake up. Nugget and block recipes; with Create,
  a heated gold and silver ingot make 2 electrum ingots. Aspects: ingot metallum 10, desiderium 7, ordo 4.
- **Silver ores:** sculk stone and gloomslate silver ores in the Otherside biomes. Needs Deeper and Darker and The Silver
  Age.

## Experimental (moving to Interstice)

These systems are still inside this jar but are being moved to [Interstice](https://github.com/k1ngofpentacles/interstice),
a separate content mod (public as a pre-release since 0.6.0). They are unfinished: their tuning numbers are provisional,
and they will leave Castle Lib in a later version. Do not build new mods on them.

- Poise, stagger and hitstun (with moveset data)
- Dodge (Left Alt or double tap)
- Mob casting kits and the telegraph
- Physiology (stamina, fatigue, surges, crashes, alcohol, blood, infection, stimulants, restoratives) and wine
- Homeostatic compat (`BodyEnvironment` implemented by the Homeostatic lane)

## Using it from an add-on

Declare Castle Lib as a required dependency in your `META-INF/neoforge.mods.toml` (replace `yourmodid`):

```toml
[[dependencies.yourmodid]]
modId = "castlelib"
type = "required"
versionRange = "[0.7.8,)"
ordering = "AFTER"
side = "BOTH"
```

`[0.2.0,)` is enough for creature cells and backgrounds alone; the shared helpers need 0.7.8.

## Used by

[Thaumic Concilium](https://github.com/k1ngofpentacles/thaumic-concilium),
[Forbidden Magic](https://github.com/k1ngofpentacles/forbidden-magic-thaumaturge),
[Gadomancy](https://github.com/k1ngofpentacles/gadomancy),
[Thaumic Horizons](https://github.com/k1ngofpentacles/thaumic-horizons),
[Thaumic Bases](https://github.com/k1ngofpentacles/thaumic-bases) and
[Interstice](https://github.com/k1ngofpentacles/interstice). Install Castle Lib next to them.

## Looks still owed

The mechanics work; these visual pieces are still being made:

- Every existing casting and held-item animation (third and first person) is being rebuilt on the new smooth joints.
- Casting poses for Thaumaturge's own spells, with a matching first-person view.
- Combat cues: a clear sign when a spell fizzles, and the stagger, dodge roll, flinch and perfect-block cues.
- Casting mobs do not move their bodies yet when they cast.
- The frozen, golden and withered heart looks on the new health instrument.

## Download

The current pre-release is [0.8.6](https://github.com/k1ngofpentacles/castle-lib/releases/tag/v0.8.6).
Get the newest build from the [Releases page](https://github.com/k1ngofpentacles/castle-lib/releases). Builds marked
**pre-release** have passed the automated tests but not yet the in-game test sweep. The `main` branch is development
and may be ahead of the newest release.

## Tests

The automated tests (headless GameTests) and the render harness that screenshots these hooks in a real client live in
[moving-castle-kit](https://github.com/k1ngofpentacles/moving-castle-kit).

## Building

`./gradlew build` with JDK 21. Thaumaturge is a compile-only dependency and is not in this repository: see
`libs/README.md` for where to put its jar. JEI is not needed to build.

## Credits and licence

MIT (`LICENSE`). Credits in `CREDITS.md` (Bendable Cuboids, AeroPortals, and the helpers moved in from the ports);
Thaumaturge's asset permission in `PERMISSIONS.md`.
