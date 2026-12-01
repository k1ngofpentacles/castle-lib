# Changelog

## 0.5.0 (2026-12-01, electrum)
- Electrum: an alloy of gold and silver, with an ingot, a nugget and a block (vanilla iron textures with one pale-gold tint). It wakes Forestry's electrum smelter recipes and Magic Bees' electrum bee, and Create can mix it (heated, gold ingot + silver ingot -> 2 electrum ingots). Craft 9 nuggets <-> ingot, 9 ingots <-> block.
- Tags `c:ingots/electrum`, `c:nuggets/electrum`, `c:storage_blocks/electrum`; Thaumaturge aspects for ingot (metallum 10, desiderium 7, ordo 4) and nugget (metallum 1); the block's come from the host (nine times the ingot).

## 0.4.1 (2026-12-01, Magic Bees compat)
- Magic Bees' silver bee is back when a silver mod is present. Magic Bees 1.0.5 drops its ore bees while Forestry loads species, before the item tags are bound; once tags are bound, castlelib re-applies the species and rebuilds the mutations (only when something is missing; switch `compat.magicBeesOreSpecies` in castlelib-common.toml).

## 0.4.0 (2026-12-01, the mob casting API; signatures in the README)
- Refill runs in its own flagless `CastRefillGoal` (while fighting and 600 ticks after), so a refilling mob still moves.
  Idle mobs (no target, window over) read nothing.
- Goal priority 1: at 2, the host cultist cleric's own ranged goal kept the cast goal from ever running.
- Per-mob state is an unsaved attachment (`castlelib:cast_state`), not a map keyed by the mob (that leaked casters).
- A spell's cost is analysed once per spell and tier and cached; a 0.3-vis spell costs 30 centivis, not 31.
- A finished move no longer runs twice when the selector ticks it once more.
- `CastKitGoal` (MOVE and LOOK, held only while a move runs): picks a move by weight and preference among those in range, with `when` true, off cooldown,
  runnable and affordable; telegraphs, runs, fires `castlelib:move_done`, opens a `then` window. `castlelib:hurt` fires on damage.
- `CastKits`: `attach` (kit by entity type, cached; cleared on tags update), `loadout`, `equip`, `fire`, flags, `telegraphPending`.
  Kit mobs are attached on join; `equip` runs on first spawn only.
- Telegraph: `TelegraphPayload` to trackers, placeholder dust particles from the casting hand (`TelegraphRenderer`).
  Damage during a telegraph cancels the move (no run, no cost, cooldown starts).
- Every tuning number is in `MobCastTuning` (the provisional ones marked `PROVISIONAL(L1-n)`).

### Part 1
- New registries: `castlelib:cast_move_type`, `castlelib:cast_condition_type`; datapack registries `castlelib:casting_kit` (synced)
  and `castlelib:mob_spell` (synced, one Thaumaturge spell per file).
- Kit data: moves, conditions (`target_within`, `target_beyond`, `self_health_below`, `ally_hurt_within`, `flag`), loadout, `then`.
  A move with an unknown type is dropped with one warning; the kit still loads.
- Move type `castlelib:cast` (a preset or inline spell, cast through the host).
- Hidden vis buffer `castlelib:cast_budget` (centivis, default full), spell cost from the host's analysis, wand-rate refill.

## 0.3.3 (2026-12-01)
- "Witcher rules" for The Silver Age (data only, every entry optional): `thesilverage:sensitive_to_silver` now holds
  `#thaumaturge:tainted`, `#thaumaturge:eldritch` and every monster-category mob of the pack (about 139 ids) except
  human or human-like beings, which are listed in the new `castlelib:not_silver_sensitive` ("steel for humans"):
  - vanilla: evoker, illusioner, pillager, vindicator, witch (ravager and zombie villager stay sensitive);
  - Thaumaturge: the five cultists, both cultist portals, taint villager, pech;
  - Thaumic Concilium: crimson paladin, archer, ranger, pontifex, lesser crimson portal, samurai, mad thaumaturge,
    sloppy alchemist, burned witch;
  - Witchery: hunter, Baba Yaga; Botania: Guardian of Gaia.
- Balance: silver weapons add 1 damage and silver armour thorns hit almost every hostile mob; silver floors keep monsters
  from spawning on them and monsters route around them.
- Regenerate with `tools/gen_silver_tag.py` after a new census (`tools/data/monster-census.tsv`).

## 0.3.2 (2026-12-01)
- Host canary: once at startup, warns (one line per mod) if a mod built for Thaumaturge uses a Thaumaturge class or member
  that Thaumaturge does not have. Background thread, logs only. Switch `canary.hostCanary` in `castlelib-common.toml`. In this pack it finds one real
  mismatch: Thaumaturge Tinker 1.1.3's data generation calls four old tag-provider constructors (harmless in a game).

## 0.3.1 (2026-12-01)
- Silver Age x Witchery (data only): The Silver Age's silver tools count as Witchery silver weapons, its silver arrow as a
  silver projectile, and Witchery's werewolf and vampire are sensitive to silver for The Silver Age's own bonuses.
  No effect unless both mods are present.
- Thaumaturge aspects for The Silver Age's silver: ingot metallum 10, desiderium 5, ordo 9; nugget metallum 1, ordo 1; ore and raw like the ingot plus terra. The block is left to Thaumaturge, which raises it to nine ingots (metallum 90, desiderium 45, ordo 81).

## 0.3.0 (2026-12-01)
- Frame for Thaumaturge 1.1.1 bug fixes: own optional mixin config `castlelib.fixes.mixins.json`, applied only on
  Thaumaturge 1.1.1; `castlelib-common.toml` with one switch per planned fix.
- Fix: a hungry node on an airship no longer eats blocks of its own ship (switch `hungryNodeSparesItsShip`).
- Fix: the vis amulet no longer drains aura into a wand with under one whole vis of room (switch `amuletWholeVisRecharge`).
- Fix: the golem press takes only the exact items a golem asks for, not tools that share a tag (switch `golemPressExactItems`).
- Fix: a node on an advanced stabilizer no longer decays when drained (switch `stabilizedNodesDoNotDecay`).
- Needs in-game testing (headless GameTests cover the logic): a hungry node on a moving Aeronautics ship; the vis
  amulet worn with a nearly full wand over a few minutes; a golem press build with tools in the inventory; a drained
  node on an advanced stabilizer over a long wait. No QA quests (bug fixes, by the QA book rule).

## 0.2.0 (2026-11-30)
- Research tab backgrounds: a mod lists textures in `assets/<any>/castlelib/research_backgrounds.json`
  (`{"textures": ["ns:textures/back.png"]}`); those tabs show one clamped window of the texture (the Thaumcraft 4 way)
  instead of the host's 256 px tiling. Own optional mixin config; if the host changes, tabs fall back to host tiling
  and one WARN says so. Java: `ResearchBackgrounds.isRegistered/register`, `ResearchBackdrop`.

## 0.1.1 (2026-11-30)
- Creature cells in Thaumaturge research constructs: a cell `entity:<namespace>:<path>` shows that creature standing in
  its cell (research book page, the small construct bookmark, JEI's construct page). Optional settings after `|`:
  `scale=<float>`, `yaw=<degrees>`, `nbt=<SNBT>` (last). A bad cell draws nothing and logs one warning.
- JEI's construct materials list shows the creature's spawn egg when it has one.
- Fix: 0.1.0 (never released) crashed every client at load (a hook on a method returning a value).

Needs in-game testing (with the first add-on that uses it): a creature cell on a real research page, layer buttons
hiding the creature with its layer, the JEI construct page and its materials list.
