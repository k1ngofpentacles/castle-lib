# Castle Lib

A small client-side library of hooks for add-ons to [Thaumaturge](https://www.curseforge.com/minecraft/mc-mods/thaumaturge)
on NeoForge 1.21.1. MIT licence.

It does two things, each switched on by the add-on's own data, so add-ons need no compile-time dependency on it:

- **Creature cells in research constructs:** a construct cell can show a creature (`entity:minecraft:zombie`) next to
  the blocks, in the research book and in JEI.
- **Research tab backgrounds:** a tab can show its background as one large picture that pans with the map, instead of
  Thaumaturge's repeating 256 px tile (which makes art that is not seamless look like a quilt).

Castle Lib mixes into Thaumaturge's client classes at runtime. It contains none of Thaumaturge's code or assets.

## Requirements

- Minecraft 1.21.1, NeoForge 21.1.265 or newer
- Thaumaturge 1.1.x
- JEI is optional (it is needed only to show creature cells on JEI's construct page)

## Download

Get the newest build from the [Releases page](https://github.com/k1ngofpentacles/castle-lib/releases). Builds marked
**pre-release** have passed the automated tests but not yet the in-game test sweep. The `main` branch is development
and may be ahead of the newest release.

## Used by

[Thaumic Concilium](https://github.com/k1ngofpentacles/thaumic-concilium),
[Forbidden Magic](https://github.com/k1ngofpentacles/forbidden-magic-thaumaturge),
[Gadomancy](https://github.com/k1ngofpentacles/gadomancy),
[Thaumic Horizons](https://github.com/k1ngofpentacles/thaumic-horizons) and
[Thaumic Bases](https://github.com/k1ngofpentacles/thaumic-bases) (ports to Thaumaturge). Install Castle Lib next to them.

## Creature cells in research constructs

A research construct (`construct.cells` in a research stage) holds one string per cell: an item id, a `#tag`, or empty.
Castle Lib adds a fourth form that draws a creature standing in its cell, turning with the construct:

```
entity:<namespace>:<path>[|key=value]...
```

| Key | Meaning |
|---|---|
| `scale` | float, default 1 (true size) |
| `yaw` | degrees added to the construct's rotation, default 0 (facing the viewer at rotation 0) |
| `nbt` | SNBT compound applied to the creature before drawing; must be the last key (SNBT may contain `\|`) |

Example: `entity:minecraft:zombie|scale=0.5|yaw=90|nbt={Baby:1b}`

An unknown key, a bad id, a bad number or bad SNBT draws nothing and logs one warning per distinct string. In the JEI
materials list the cell shows the creature's spawn egg when one exists.

Placement: the creature stands on the floor of its cell at true size (it may rise into the cells above), still (no
animation), full-bright, no shadow. On the book page it hides with its layer when the layer buttons hide that layer.

Known limit: a construct whose only non-empty cells are creatures draws nothing (Thaumaturge returns early on an empty
block map), and the preview's bounds ignore a creature's height.

## Research tab backgrounds

List the background textures in a client resource file. The file is read from every namespace and every resource pack
on each resource reload:

```
assets/<anything>/castlelib/research_backgrounds.json
{ "textures": ["mymod:textures/researchback.png"] }
```

Entries are full texture paths, exactly as in the category's `background` field. Lists from all files are merged; a bad
file or bad id is skipped with one warning. A listed tab shows one window of the texture that pans across it as the map
moves and zooms (the way Thaumcraft 4 drew its tabs). Overlays and unlisted tabs are untouched, so a resource pack can
also opt in any tab.

If an add-on still carries its own copy of the same fix, the two compose: whichever runs first draws, the pixels are the
same, and nothing is drawn twice. If a Thaumaturge update changes the methods this hooks, listed tabs fall back to
Thaumaturge's tiling and the log says so once; the game keeps running.

## Silver (The Silver Age and Witchery)

Three additive tag files, data only, every foreign entry optional: `witchery:silver_weapons` gets
`#thesilverage:silver_smite_tools` (silver sword, axe, pickaxe, shovel, hoe, knife, spear); `witchery:silver_damage_entities`
gets the silver arrow entity; `thesilverage:sensitive_to_silver` gets `witchery:werewolf` and `witchery:vampire`. They have
no effect unless both mods are present.

"Witcher rules" (0.3.3): silver hurts monsters, steel is for humans. `thesilverage:sensitive_to_silver` also gets
`#thaumaturge:tainted`, `#thaumaturge:eldritch` and about 139 monster ids from the pack's mods, all optional. Human and
human-like beings (illagers, witch, cultists, crimson order, samurai, pech, witch hunter, Baba Yaga, Guardian of Gaia)
are listed in `#castlelib:not_silver_sensitive` and left out. Balance note: silver floors keep tagged monsters from
spawning on them and monsters route around them, so with the whole pack tagged a silver floor is a cheap mob-proof floor.
The tags are generated: `python -I tools/gen_silver_tag.py` after a new monster census.

Thaumaturge aspects for The Silver Age's silver (a data map, values only, by the `c:` tags):

| Tag | Aspects |
|---|---|
| `#c:ingots/silver` | metallum 10, desiderium 5, ordo 9 |
| `#c:nuggets/silver` | metallum 1, ordo 1 |
| `#c:ores/silver` (both ores) | terra 5, metallum 10, desiderium 5, ordo 9 |
| `#c:raw_materials/silver` | metallum 10, desiderium 5, ordo 9, terra 2 |

In game: Thaumaturge caps a nugget at a ninth of its ingot per aspect (rounded down), which is why the ingot has ordo 9:
with less the nugget would lose its ordo. The silver block has no entry: Thaumaturge raises a storage block to nine
times its ingot, so it shows metallum 90, desiderium 45, ordo 81 (its own gold block works the same way).

## Electrum (0.5.0)

`castlelib:electrum_ingot`, `electrum_nugget`, `electrum_block` (iron-tier pickaxe, beacon base), in the `c:` electrum tags, so
mods that wait for electrum (Forestry's smelter recipes, Magic Bees' electrum bee) wake up. Looks are vanilla iron textures with
one pale-gold tint (0xFFE9A0). Recipes: 9 nuggets <-> ingot, 9 ingots <-> block, and with Create a heated mix of a gold and a silver ingot into
2 electrum ingots. Aspects (average of gold and silver, rounded down): ingot metallum 10, desiderium 7, ordo 4; nugget metallum 1;
the block is raised by Thaumaturge to nine times the ingot. Generated by `tools/gen_electrum.py`.

## Magic Bees compat (0.4.1)

With Magic Bees and Forestry present, Castle Lib brings back Magic Bees' ore bee species (silver) that Magic Bees 1.0.5 drops because item tags are not bound yet when Forestry loads species. Switch: `compat.magicBeesOreSpecies` in `castlelib-common.toml`.

## Thaumaturge 1.1.1 fixes

Castle Lib can carry small fixes for bugs in Thaumaturge 1.1.1. They are active only on exactly Thaumaturge 1.1.1 (a newer
version is assumed fixed upstream), never stop the game if the target changed, and each has one switch in
`config/castlelib-common.toml`, section `fixes`. Fixes so far: the golem press takes only the exact items asked for (`golemPressExactItems`); a hungry node on an airship spares its own ship (`hungryNodeSparesItsShip`); the vis amulet no longer drains aura into a wand with under one whole vis of room (`amuletWholeVisRecharge`); a node on an advanced stabilizer no longer decays (`stabilizedNodesDoNotDecay`).

## Host canary

At startup Castle Lib checks every loaded mod that depends on Thaumaturge: it reads that mod's class files (without loading
them) and looks up each Thaumaturge class, method and field they use in Thaumaturge's own class files. If something is gone
(a renamed or removed class or method after a Thaumaturge update), one warning names the mod, so you know before it crashes:

`[castlelib] Host canary: <mod> <version> uses <n> Thaumaturge class(es)/member(s) that Thaumaturge <version> does not have, so parts of it may crash: <first 8>, and <k> more`

It runs once on a background thread, only logs, and never stops the game. Switch: `canary.hostCanary` in
`config/castlelib-common.toml` (default true).

## Using it from an add-on

Both features are data only. Declare Castle Lib as a required dependency in your `META-INF/neoforge.mods.toml`
(replace `yourmodid`), because without it a creature cell is read as an item id and breaks the research book:

```toml
[[dependencies.yourmodid]]
modId = "castlelib"
type = "required"
versionRange = "[0.2.0,)"
ordering = "AFTER"
side = "BOTH"
```

(`[0.1.1,)` is enough if you use only creature cells.)

Optional Java API (common code): `dev.movingcastle.castlelib.construct.EntityCellSpec.isEntityCell(String)` and
`parse(String)`; `dev.movingcastle.castlelib.background.ResearchBackgrounds.isRegistered(ResourceLocation)` and
`register(ResourceLocation)`; `ResearchBackdrop` for the background maths.

## Mob casting API

Gives a mob a casting kit: a hidden vis budget and a list of moves (one host spell each, or your own move type) that a
goal picks from while the mob has a target. Kits are a synced datapack registry, `data/<ns>/castlelib/casting_kit/<id>.json`:

```json
{
  "entities": ["thaumaturge:cultist_mage"],
  "tier": "thaumaturge:focus_1",
  "capacity": 50,
  "loadout": { "main": { "id": "minecraft:stick" } },
  "preference": { "offense": 2.0 },
  "moves": [
    { "id": "bolt", "type": "castlelib:cast", "preset": "mymod:bolt", "weight": 3, "hand": "main",
      "min_range": 3, "max_range": 16, "cooldown": 40, "preference": "offense",
      "when": [ { "type": "castlelib:target_within", "distance": 12 } ],
      "then": { "move": "bolt", "trigger": "castlelib:hurt", "window": 40 } }
  ]
}
```

A preset is one Thaumaturge `Spell` in `data/<ns>/castlelib/mob_spell/<id>.json`; a move may carry `"spell": {...}` inline instead.
Moves with an unknown `type` are dropped with one warning.

**Register a move type:** implement `CastMoveType<S>` (codec, `telegraphTicks`, `costCentivis`, `run`, optional `canRun` and `colour`)
with a `MoveSpec` record, and register it in the registry `castlelib:cast_move_type` (`CastRegistries.MOVE_TYPE_KEY`, or a
`DeferredRegister` on that key). Conditions work the same way (`castlelib:cast_condition_type`).

**Attach:** kit mobs from any mod are attached automatically when they join a server level, and equipped on first spawn if both
hands are empty. Your own mobs should call `CastKits.attach(this)` at the end of `registerGoals` and `CastKits.equip(this)` in
`finalizeSpawn` (a second `attach` adds no second goal). `CastKits.fire(mob, trigger)` fires your own triggers; built in are
`castlelib:hurt` and `castlelib:move_done`. All tuning numbers are in `MobCastTuning`.

## Tests

The automated tests (headless GameTests) and the render harness that screenshots these hooks in a real client live in
[moving-castle-kit](https://github.com/k1ngofpentacles/moving-castle-kit).

## Building

`./gradlew build` with JDK 21. Thaumaturge is a compile-only dependency and is not in this repository: see
`libs/README.md` for where to put its jar. JEI is not needed to build (its class is targeted by name).

## Licence

MIT (`LICENSE`). Credits in `CREDITS.md`; Thaumaturge's asset permission in `PERMISSIONS.md`.
