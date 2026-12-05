# Changelog

## 0.9.3.2 (2026-12-05, demo only)

- The look-down lean now comes from data (canon T4 part A, PROVISIONAL(anatomical-lean), USER decisions.md:1011-1013): the neck stops at 60 down, and from 60 to 90 down the body leans 0 to 30 degrees
  with the legs, hips, spine split, knee (1 degree), thigh tilt and root shift of the canon clip lean_standing.json (derived from CMU subject 115). The head is not forced over the feet.
  The camera, reach and projectiles read the same rows (RigLean). The lean uses its own spine split (0.516 / 0.336 / 0.148, from the clip); the table stays 5:4:3 for every other pose.
  While sneaking the camera, aim and projectiles sit at the eye the posed sneak body draws (eased by the sneak blend), not at vanilla's crouch eye. Crouched lean amount: constant 0, PROVISIONAL(crouched-lean-amount).
- Sneaking now uses the anatomical crouch (canon T4 part B, PROVISIONAL(sneak-walk)): standing still, the body holds the
  measured crouch (hip 33.9, knee 82.3, ankle 30, trunk about 45) instead of vanilla's straight-legged sneak; sneaking
  and moving plays the Blender sneak walk (14 tick loop, measured bob, 0.4 px contact slide), phased by the walk
  animation and faded with the walk speed. Data: `assets/castlelib/rig/canon/sneak_walk.json` and `sneak_base.json`.
  Entering and leaving blends; EMF still takes over the model. The camera keeps vanilla's crouch eye height.
  Fix round: the clip's values now reach the body exactly (they went through an eased add, so the ankle stood at 27 instead
  of 30 degrees and the back shift at 2.15 instead of 2.41 px), and the figure is no longer lowered a second time by the
  leg ground contact (1.87 px at the crouch), which had sunk the feet into the floor.

- The head nods about the skull joint (Oc-C1) instead of a point 3 px behind the eye (USER :1000): the pivot of the
  upper pitch hinge moves 2.99 px forward and 0.09 px up. A level look is unchanged. Looking down 60 degrees, the eye
  sits about 1 px higher and 1 px further forward than before; looking up 45, about 0.9 px lower and 0.7 px further
  forward. At straight down the eye now travels about 0.15 block forward (was 0.03) with the head box moving with it.

## 0.9.3.1 (2026-12-05, motion smoothing on; DEMO pack only, tested headless)

- Motion smoothing (inertia) is now on by default (USER :959; the look judge passed it). When an animation is stopped
  part-way, the arm carries on a little and settles, never further than it had already moved; no second swing after
  it comes to rest. `/castlelib anim inertia off` turns it off for the session.
- Joints now ease into their limits over the last 12 degrees instead of stopping dead (PROVISIONAL(clamp-knee)). A
  layered animation aimed exactly at a limit now stops up to about 3 degrees short of it.
- Fix: an error while drawing your own arm in first person no longer leaves the carry pose stuck on later frames.

## 0.9.3 (2026-12-05, player body and look; DEMO pack only, tested headless)

- Includes 0.9.2.1 (Sable chunk guard) and 0.9.2.2 (herds per chunk, zombie groups off by default) from master.
- Looking down past about 65 degrees, your head stops and the body leans forward from the hips, up to 25 degrees at
  straight down, with the head kept over the feet; everyone nearby sees it (PROVISIONAL(look-down-lean), USER :950;
  a smoother spine and the lean while crouching come later).
- Your own body is drawn in first person: look down and you see your torso, legs and what you hold, from an eye set
  at the head's centre, 4 px behind the face (RigEye); in first person the body is drawn 2 px further back so the eye is over the front of the chest (USER :912). Arrows, thrown items, fishing hooks, fireworks and spell targets
  leave from that same eye.
- The trident is carried on the anatomy-based arm: upper arm near the side, elbow at 70, thumb up (USER :896, :935).
- Animations can hand over without a velocity snap (inertialization), but it is OFF by default until judged
  (`/castlelib anim inertia on` to try it for the session; USER :958).
- A ground probe for carried poles is in the code but has no visible effect yet (USER :956 parked it).
- Tests: rig, animation, combat, world brain and the Sable guard, headless without Sable: 604 of 605; the one failure
  is a known world brain test bug, not this build.

## 0.9.2.2 (2026-12-05, world brain: herds per chunk, zombie groups off by default; demo pack not yet, tested headless)

- Herds notice you sooner and evenly. The brain now checks herds chunk by chunk, nearest chunks to a player first, and in
  each chunk the animal nearest that player. Headless, a still player in range of a herd set off its flight in a median
  of 10 to 13 ticks (was 29 to 94) with 100 to 1,600 animals around, and never went unnoticed (was 8 misses in 20 at
  1,600).
- One flight at a time per herd, not per kind: two different herds near each other (cows beside chickens) can both run.
- PROVISIONAL, off by default (`castlelib-server.toml`, `[groupAwareness] enabled = false`): zombie groups. A blast makes
  the zombies within hearing react in small groups: in each group the one nearest the blast reacts at once and the rest
  follow a moment later, each stepping away from the blast. If the leader can see who lit it, the group turns on that
  player; an invisible player is shared only as far as the leader could notice them, the vanilla rule. Server side only;
  the zombies' own AI takes over again after a few seconds.
- Measured headless without Sable, but both herd bench runs shared the machine with another lane's test server (marked
  CONTENDED), so neither is a clean reading. First run: every brain time limit held, level tick on/off 1.006. Second
  run: on/off 1.056 (limit 1.05) and one 400-animal window at 229 µs CPU p99 against a 200 µs limit; the other windows
  and sizes held.

## 0.9.2.1 (2026-12-05, Sable chunk guard; demo pack not yet, tested headless)

- With Sable 2.0.6 installed, a block change at the edge of the loaded area no longer makes Sable load the chunk next to
  it on the spot, a load that could freeze the server. A neighbour in a chunk that is not loaded yet counts as air when
  Sable works out a ship's or the ground's collision faces (air only adds faces, so nothing can slip through). That
  neighbour's own collision is filled in whole when its chunk loads. Sable's own jar is untouched. With any other Sable
  version, or without Sable, nothing changes (the log says which).

## 0.9.2 (2026-12-05, world brain step G: group disturbance; demo pack not yet, tested headless)

- Animals react only to what they can see. A herd animal notices a player or a predator only with a clear line of
  sight, using the same sight test as every vanilla mob: walls, glass and leaves hide you.
- A wary stare before the flight. Just outside an animal's alarm range, the first sighting makes it lift its head and
  stare in silence. If the threat stays there or comes closer, it calls and bolts and the herd runs. If the threat
  leaves, it goes back to grazing. Inside the range, it bolts at once, as before. After a flight the herd rests about
  30 seconds as before, then is jumpy for a few seconds: one more sighting sends it straight off. How far out the stare
  starts and how long it lasts are marked placeholders.
- The animal that calls is the one the threat is nearest to, measured against each animal's own alarm range, across
  herds. It is no longer whichever one the sampler happened to look at first.
- Cheaper: predators are found from the brain's own index instead of an entity search around each sampled animal. The
  sampler's list of animals is built in small slices and reused for two seconds.
- An animal that walks out of view (its chunk hidden but still loaded) stays known to the brain, so a herd keeps its
  members when one of them strays to the edge of the loaded area. Animals whose chunk has unloaded are cleared out in
  small slices, so the brain's lists do not grow as players travel.
- Fixes from the step's code review: a wary stare in one dimension can no longer be ended by the clock of another, the
  sampler keeps no list from a level that has closed, and a pending slice is dropped when its level leaves.
- Measured headless with 100, 400 and 1,600 animals (this run without Sable): every brain work item stays under its
  time limit, and the level tick with the brain on was no slower than with it off.

## 0.9.1 (2026-12-04, world brain step 2: the tells; demo pack not yet, tested headless)

The world brain runs while its server switch is on (`castlelib-server.toml`, `worldBrain.enabled`, on by default).
- A herd's alarm can be seen and heard. The first animal to notice a threat freezes for half a second, stares at it,
  gives its own alarm call and bolts with a puff of dust from the ground it kicks off; the rest of the herd follow it
  by sight. The calls are vanilla sounds played by reference: a chicken's triple cluck, a pig's bark, a horse's blow,
  a cow's high low and a rabbit's thump. Sheep startle silently, as the cited studies describe. A hurt animal runs at
  once, with its call and its dust.
- Scavengers at a kill: a wolf may howl and a fox may screech as they set out (one time in three). They growl now and
  then while they stay at the carcass, and their eyes catch the light in the dark (wolves and foxes).
- Numbers no source gives (the freeze length, how far a call carries, the eye-shine colour) are marked provisional.
- Faster on a cold server: the brain's code is warmed at server start, so the first event no longer costs about a
  millisecond per new class. Nothing runs per tick while no event runs.

## 0.8.9.1 (2026-12-03, rig review fixes; demo pack only)

- Feet on the ground: when a Castle Lib pose bends the legs, the figure comes down (or up) until the lowest grounded
  foot touches the ground, so crouches, lunges and strides no longer float. The figure moves as a whole, so armour and
  held items move with it. Vanilla animation is untouched, vanilla's crouch keeps its own height, and riding, sleeping,
  gliding and swimming are left alone.
- A pose file may name a `free_foot` (`main` or `off`): that foot is left in the air (a stride or a run).
- The chain demo's `stance`, `windup` and `windup_pivot` are rebuilt to stand: both soles on one ground, the weight over
  the feet, and a pivot pose's feet centred under the body so it turns in place.
- New review poses `castlelib:review/*`: sixteen poses (stand, walk, run, squat, lunge, kneel, three reaches, wind-up,
  strike, hand roll, two looks, sit, lean), each value from measured human data or marked as assumed.
- The rig debug override counts as a leg write, so a debug-posed leg is grounded too.

## 0.8.9 (2026-12-03, twist chain step 1; demo pack only)

- Twists spread over several joints instead of one (groundwork for combat animations):
  - shoulder and hip `roll` axes;
  - the back turns over three bends (low, mid, upper: 5 / 10 / 15 of a 30 turn);
  - the shoulder slides forward, back and up with the arm (about 1 px; a pose's own slide or shrug wins);
  - the look is solved against the world look and wins over the trunk; the trunk turn is gated while swimming,
    gliding, sleeping, crawling, riding or blocking.
- Ankle inversion is capped only when the feet are side by side; lunges and wide stances keep the full range, and the
  cap fades out smoothly as the feet part.
- Pose tools: motions (`hand_roll`, `trunk_turn`, `arm_raise`, `reach`, `trunk_bend`, `foot_turn_out`) expand into
  joint rows in `tools/rig` (`gen_motion_poses.py`), with a Java twin checked on a shared fixture (not used at run
  time yet). A pose's `feet` is `planted` (default: the legs absorb the hip turn) or `pivot` (the feet swivel).
- Proof poses `chain_demo/windup` and `chain_demo/handroll`.

## 0.8.5 (2026-12-03, port split leftovers; demo pack only)

- Mob casting trimmed to what the ports use: the `when` move conditions (registry `castlelib:cast_condition_type`) are
  gone. No shipped kit used them; a `when` key left in a kit file is now ignored (the move always qualifies).
- The split bridge is gone: combat windows switch on only when a mod asks (Concilium 0.43.0 and Interstice do; Horizons 0.13.1 no longer needs them).
- `ClawTargets.ownerLookup()` returns the lookup in force, so callers can restore it.

## 0.7.9.8 (2026-12-03, rig P4: pose states, modifiers, body bands, runtime limits; not installed live)

- Pose states and modifiers (P4b): `PoseStates` (named 0..1 values per entity) and `PoseModifiers` (a priority chain
  that adds to whatever pose is set, after the pose event; a modifier that throws three times is dropped). Nothing runs
  while the chain is empty.
- Body bands on the pose (P4c): a worn, spent, surging or crashing player (and cold or hot) now shows it: arms and held
  item droop, breathing, a forearm tremor, blended over half a second on a change; first person shows it on a held item
  (not on a Thaumaturge wand, which the host draws). Values in `assets/castlelib/pose_bands/` (F3+T), all provisional.
  Debug: `/castlelib band <band> [cold] [hot]`. A fresh player costs one lookup.
- Runtime limits (P4d): the two-axis joint rules of `rig/joints.json` (wrist and waist ellipses) and the hip limit
  that needs a bent knee now act in game, on channels Castle Lib wrote only; vanilla and other mods' poses are never
  limited. The lint and the game read the same rules.
- Needs in-game testing: the band look in third and first person (signs and pivot are guesses), a full cast in a band.

## 0.7.9.7 (2026-12-03, structure palette processor; not installed live)

- Structure palettes (lq-195, feature `structure_palettes`, opt-in): processor `castlelib:palette`
  (`{"palettes": [{"palette", "weight"}], "cell": 4}`) swaps placeholder blocks for a faction palette's blocks, the
  same palette over each cell of the structure, picked deterministically. Palettes live in the patchable table
  `castlelib/palettes` (roles to block families, explicit `blocks` overrides); roles in `castlelib/palette_roles`
  (default hull, frame, metal, accent). Code entry `PaletteSwap.swap`. Costs nothing unless a structure uses it.

## 0.7.9.6 (2026-12-03, shared cast layer step 1: the Cooling hold; listener guard; patchable data tables; not installed)

- Cast layer (lq-197): a player channelling a Thaumaturge wand spell now poses. Wind-up, hold and let-go poses
  of the kind "point" are drawn from the approved Cooling sketch; the body turns side-on, the head keeps facing the
  aim, and the wand turns onto the aim line in third person. Left-handed casters mirror. Spells pick a kind through
  `assets/<ns>/rig/casts/*.json` (Cooling: `thaumicconcilium:flurry`); other channelled spells get "point" behind the
  client switch `castPoses.thaumaturgeDefault` (on). `CastPoseDriver.state(entity)` exposes the phase and timing for a
  later first-person view. `CastTip.tip(entity, hand, partialTick)` gives the drawn wand's tip for effects (third and
  first person); the host's channelled beams now start there. Idle cost: one isUsingItem check per player per tick.
  The built look still needs the user's word; the Cooling effects at the tip are Concilium's.
- `GuardedListeners` (lq-195): a callback another mod adds to a Castle Lib hook that throws three times is dropped and
  logged with its mod.
- `CastleTables` (lq-195): data tables other packs can patch (`castlelib:patch`, `null` removes, `castlelib:append`)
  and gate by mod (`neoforge:conditions`). Nothing is hooked until a mod registers a table.

Needs in-game testing: the Cooling hold seen from another player in multiplayer; feel of the turn and the aim.

## 0.7.9.5 (2026-12-03, rig fix: self-collision clamp collapsed with the idle arm sway; not installed)

- A pose the clamp pulls back (an arm raised near the head) could drop to almost vanilla on frames where vanilla's idle
  arm sway peaked: the stage search bisected the scale, but the forearm grazes the body part-way up and clears again,
  so a probe in the graze collapsed the arm. The largest clear scale on the 1/64 grid is now searched from the top,
  starting just above last frame's result for the arm (the sway misses the cache every frame): about 3 checks per frame
  while a pose is held, a full scan (at most 63) only on a pose's first frame. Test `castlelib_rig_clamp_sway_is_continuous`.

## 0.7.9.4 (2026-12-03, rig P4a: named poses; not installed)
- Other mods can now name a player pose and play it. A pose is a list of joint angles (shoulder, elbow bend, forearm
  turn, wrist, waist, neck, hip, knee; sides right, left, both, or main and off, which follow the player's main arm),
  registered from code (`RigPoses.register`) or shipped as data (`assets/<ns>/rig/poses/<name>.json`, reloadable; data
  replaces a code pose of the same id). `RigPoses.play` blends a pose in, holds it and blends it out; `hold` and `stop`
  keep it until the mod ends it. Client side only, nothing is sent over the network. While no pose plays, nothing runs.

## 0.7.9.3 (2026-12-03, portals part 4: portal index; not installed)
- Airship portal detection no longer searches every block under every ship every few ticks. A per-chunk index of portal
  blocks is kept (filled when a chunk is first looked at, updated on every block change through one optional
  mixin on LevelChunk.setBlockState, only with Sable). A ship that has not moved, with nothing changed in the level and
  no portal found last time, is skipped; otherwise only indexed positions under it are checked. If the hook does not
  apply, the upstream block search is used unchanged (a WARN at setup says so). Measured on 32 still hulls: 6.7 us
  per scan against 20.4 us before.

## 0.7.9.2 (2026-12-03, portals part 3 fix: recovery near a chunk edge; not installed)
- Recovering an airship no longer gives up too early when its chunks are slow to come back. Sable stores a ship under
  the first chunk it meets that unloaded (often a neighbour of the centre chunk) and loads it only once every chunk under
  it is loaded and active again, which can wait on generating the terrain around them (about 25 seconds in a fresh
  nether area). Recovery used to start its 10-second wait as soon as the centre chunk loaded; it now waits for all of
  those chunks first, and keeps them loaded.
- The one-minute limit for the chunks to load is now also measured in real time, so a server that runs ticks faster
  than normal still waits for the disk.

## 0.7.9.1 (2026-12-03, portals part 3: ship recovery; not installed)
- `/castlelib portals ships` and `recover` now find an airship whose chunk unloaded since the last save. Before this
  fix, such a ship was missing from the list until the next autosave.
- Recovery waits for the ship's chunk to load before its 10-second wait starts, so a slow disk or a busy server no
  longer makes it give up early (it still gives up after a minute).

## 0.7.9.0 (2026-12-02, dynamic keybinds part 1: API, gated keys, Controls filter; not installed)
- Keys from Castle Lib's mods can now be gated by a rule (equipment, a Curios slot, research, a server flag). A key is
  available only when it would do something. Unavailable keys are hidden from the Controls screen and take no part in
  conflicts, so they never mark another key red; their saved bindings are kept.
- Controls screen: a "Show unavailable keys" button shows the hidden keys again until the game restarts.
- Client config `castlelib-keys-client.toml`: `keybinds.showLegacyMenuKeys` (off) shows the old per-menu keys.
- At start-up Castle Lib warns about any key from our mods that is not gated (the ports switch theirs in their own steps).

## 0.7.8.1 (2026-12-02, split S1: shared helpers in, opt-in features; demo pack)
- Shared helpers moved in from the ports (`castlelib.shared`): the claw target API (Gadomancy, LGPL), the add-on aspect
  pack helper (Gadomancy, LGPL), the Botania mana helper (Forbidden Magic and Concilium ports, MIT) and the Neo Vitae LP
  helper (Forbidden Magic port, MIT). The ports switch to them in their own steps.
- Combat windows, electrum and silver ores now load only when a mod asks for them
  (`CastleLibFeatures.require(...)` from its constructor; data files use the `castlelib:feature` condition). Electrum and
  silver ores are for Interstice. Until Concilium and Horizons ask for combat windows themselves, Castle Lib turns them
  on when either is loaded.
- Without Interstice, electrum and the silver ores are gone (no save migration before launch).

## 0.7.7.2 (2026-12-02, portals part 2: AeroPortals GameTests; demo pack)
- Portal and `/castlelib portals` command messages now read "Castle Lib portals" instead of "AeroPortals"; the arrival chunk ticket is named through
  the `castlelib:portal/` ids. The 66 upstream portal GameTests run in the pack-test (batches `castlelib_portal_`).

## 0.7.7.0 (2026-12-02, portals: AeroPortals fork, part 1; demo pack)
- Castle Lib now carries a fork of AeroPortals (MIT, commit 11d05a3) so airships (Sable sub-levels) can pass through
  portals. It loads only when Sable is present. Command `/castlelib portals`, config `castlelib-portals-server.toml`.
  Behaviour is unchanged from upstream in this part; compat for mods not in the pack is removed.

## 0.7.6.3 (2026-12-02, rig: bone chain part 3; demo pack)
- For mod authors: `RigBonePoseEvent` lets other code pose a skeleton mob's bones (hit reactions, spells); it fires only
  while a listener or source is active. Skeleton mobs get a 32-entry mesh cache per part (16 thrashed with 24+ bending
  mobs on screen).
- Fix: an arm whose elbow straightens all the way to clear the body is now still drawn clamped.

## 0.7.6.2 (2026-12-02, rig: self-collision keeps the waist bend; demo pack)
- When a held item would pass through the head or body, the arm now gives way (elbow first, then shoulder) and the waist
  bend stays. Before, the whole pose straightened.

## 0.7.6.1 (2026-12-02, rig: bone chain part 2; demo pack)
- For mod authors: `RigLayers.register(layer, skeleton)` bends a mob's model along the bones of a skeleton file, and
  `RigBones.set(part, hinge, bendX, bendZ, twist)` poses them (degrees, clamped to the file's ranges). Nothing uses it yet;
  players see no change.

## 0.7.6.0 (2026-12-02, rig: bone chain part 1; demo pack)
- For mod authors: the bending rig reads skeleton files (`assets/<ns>/rig/skeletons/*.json`, mob forge's format in
  ModelPart space) and a chain may hold up to six hinges (was two). Nothing uses it yet; players see no change.

## 0.7.5.6 (2026-12-02, Thaumaturge fix; demo pack)
- Fix (Thaumaturge #750): a flux rift no longer erases warded blocks; it still eats unwarded ones. Config switch
  `fixes.riftRespectsWards` (default on). Applies to Thaumaturge 1.1.1 only, like the other fixes.

## 0.7.5.5 (2026-12-02, physiology: version cut; demo pack)
Nothing below has been checked in game yet. Every number is provisional.

- Fix: the Wine and Fortified Wine buckets showed as empty buckets; they now show the wine (NeoForge's fluid-container
  tint handler was not registered).
- The physiology features have checks in the Castle Lib QA chapter: the body's reserve and strain, adrenaline, sleep,
  restoratives, alcohol, blood and the gut sickness, magic brews, and making wine.

## 0.7.5.4 (2026-12-02, physiology: wine; demo pack)
Nothing below has been checked in game yet. Every number is provisional.

- Wine and fortified wine: new fluids with buckets, and a Bottle of Wine and a Bottle of Fortified Wine, each four
  glasses. Wine ferments in Forestry's Fermenter from fruit juice with sugar, sweet berries, cherries, plums, Forestry
  Additions berries or (with Witchery) rowan berries; fortified wine is wine with Forestry ethanol in a Create mixer; a
  Create spout fills the bottles. A glass of wine is one standard drink, a glass of fortified wine nearly two.

## 0.7.5.3 (2026-12-02, physiology: magic brews; demo pack)
Nothing below has been checked in game yet. Every number is provisional.

- Stimulant drinks (any drink that gives Speed, Haste, Strength or Jump Boost, and Witchery's Last Stand) hide your
  tiredness while the effect lasts; it all comes back when it wears off, and a night's sleep clears less of it meanwhile.
- Every Witchery brew you drink is a small rite and leaves you a little more tired; Botania's brews cost the body nothing.
- Each swig of Mana in a Bottle may also jolt the body: a burst of energy, a sapped reserve, an adrenaline rush that
  crashes later, or nothing.
- For other mods: `castlelib/magic_costs` rows for every magic kind; consumable rows gain `mana_jolt` and a
  `stimulant_effects` list.

## 0.7.5.2 (2026-12-02, physiology: drink and blood; demo pack)
Nothing below has been checked in game yet. Every number is provisional.

- Alcohol: drinks with alcohol (Forestry short mead from a can or capsule) raise a hidden blood alcohol that rises over
  half an hour and clears slowly. A little dulls pain and lets the cold bite; more shortens block and dodge windows and
  softens swings; drinking fast makes you retch; past a dangerous level the stomach refuses another. Alcohol makes you
  thirsty (with Homeostatic), a heavy night leaves a hangover into the next day, and sleeping drunk rests you less.
- Blood (Witchery's glass and bottle of blood): a little food; too much at once turns the stomach. Raw blood can carry a
  gut sickness that starts a day or more later: steady water loss, tiredness and cramps for several days. Sleep shortens
  it, Rosehip Syrup calms it for a day, and the new **Purge Draught** (brewed in Witchery's cauldron from mandrake root
  and wormwood) ends it and keeps it away for three days. Vampires drink freely.
- Fix: optional-mod rows (Forestry, Farmer's Delight, Witchery) load only when their mod is present, so the datapack
  check stays clean without them.
- For other mods: `castlelib/consumables` data (alcohol, blood, infection chance, stimulant, magic kind per item or tag)
  and `castlelib/magic_costs`.

## 0.7.5.1 (2026-12-02, physiology: the body-modifier API)
For other mods (no player-facing change): `BodyModifiers` sources (body or soul, timed) on a datapack registry of body
stats (`castlelib:body_stat`), linear rows by degree, gains and costs on separate stats, one ceiling per stat;
`Body.bodyBorn`. Restoratives' timed effects now share the same ceilings.

## 0.7.5 (2026-12-02, physiology: the body)
Nothing below has been checked in game yet. Every number is provisional. Switch: `physiology.enabled` in
`castlelib-common.toml` (default on; off leaves combat exactly as before).

- A hidden body for every player: a fighting reserve that swings, dodges and blocks spend and calm refills; strain when
  it runs dry (paid later as hunger, thirst and fatigue); glycogen and fatigue on the game clock. A drained body attacks
  and recovers slower, hits softer, draws bows slower, and its dodge and block windows narrow. Damage taken is never changed.
- Adrenaline surges when a dangerous foe engages you, stronger with more foes, low health, or an ambush or hit from out of
  sight; repeated surges shrink; it masks the drained reserve until it falls away and the debt lands as a crash.
- Sleep clears fatigue by the hours actually slept; with Sleep Quality installed, a well-built bedroom recovers faster.
- Restoratives: honey and cake slices refill sugar stores, Rosehip Syrup calms a crash's tremor; brews add the Lees
  (each brew works less while they are high; a brew that would not fit is refused) and, past a point, Spent Nerve.
- With Homeostatic: body heat, cold and thirst feed the body (core temperature, water).
- For other mods: `SurgeEvent`, `CrashEvent`, `Respike.bossPhase`, `Body.applyTimed`, `useRestorative`, `BodyEnvironment`,
  and the body band sent to clients (`BodyBandEvent`) for poses and sounds later.

## 0.7.4 (2026-12-02, Homeostatic data per mod)
Nothing below has been checked in game yet. (0.7.3.1 was a demo-only rebuild of the same change.)

- Homeostatic data: armour insulation is split into one file per group and mod (`<group>_<modid>.json`), each loaded only
  when that mod is present, so a pack without the mod loads nothing from it and the datapack check stays clean.
- Homeostatic data: the Thaumaturge effect Sun-Scorned makes the player feel hotter (+5 F per level, provisional), also
  loaded only with Thaumaturge.

## 0.7.3 (2026-12-01, spawn ring)
Nothing below has been checked in game yet.

- Spawn-ring helper for other mods (`SpawnRing.find`): picks a spawn spot 24 to 40 blocks from a point, on the surface or
  at the nearest floor to the point's height (caves), never in an unloaded chunk, never inside a Create contraption
  (tag `castlelib:spawn_ring_blockers`) or a Sable ship.
- Homeostatic data: armour insulation for the Crimson Pontifex set, Madman's Dreams dreamer and wayfarer boots, and the
  renegade armour.

## 0.7.2 (2026-12-01, Homeostatic armour)
Nothing below has been checked in game yet.

- Homeostatic data: per-material armour insulation for the pack's sets (fur, robe, leather, metal) with a provisional evaporation field, and #homeostatic:waterproof_armor gains the Create diving helmets and boots.

## 0.7.1 (2026-12-01, Homeostatic on ships)
Nothing below has been checked in game yet.

- Homeostatic compat: with Homeostatic (castle fork, castle.3 or later) and Sable loaded, a ship cabin shelters the player, ship heaters warm them, and the ship's speed adds wind to the wind chill.

## 0.7.0 (2026-12-01, Otherside silver, Homeostatic data, rig hooks)
Nothing below has been checked in game yet.

- Silver ore in the Otherside: sculk stone silver ore and gloomslate silver ore generate in Deeper Darker's four
  Otherside biomes (as The Silver Age's ordinary silver ore: veins of up to 10, 5 per chunk). They drop The Silver Age's
  raw silver (fortune and silk touch as its deepslate silver ore) and carry its aspects. Only with Deeper Darker; the
  drop needs The Silver Age.
- Homeostatic data (drinks, fluids, biome categories, caves) and an optional climate bridge.
- Held items, arms and armour never pass through the body, head or other arm: a Castle Lib pose is scaled back just far
  enough to keep them clear (items keep 1 px from the face). Vanilla poses are never changed.
- Rig hooks for other mods: `RigPose.forearmFrame`; a first-person shoulder hook (a pose source's shoulder channels
  survive vanilla's first-person reset); a hand field-of-view policy (`assets/castlelib/rig/first_person.json`, default
  vanilla: no change).
- Silver rule: the Crimson Bulwark and Crimson Bard count as humans (steel, not silver).

## 0.6.0 (2026-12-01, combat core and joint rig)
Nothing below has been checked in game yet; all numbers are starting values, tuned after testing, and live in data
(`data/castlelib/castlelib/poise/rules.json`, `poise/vanilla.json`, `movesets/*.json`).

### Combat
- Perfect block: every shield gets a short perfect-block window (6 ticks from vanilla's first blocking tick, the 5th of
  a raise). A hit blocked inside it costs no shield durability and no poise, and an axe hit inside it does not disable
  the shield. It never opens or weakens the attacker. A blocked arrow counts too.
- Poise and stagger: melee and projectile hits (projectiles at half) wear down a hidden poise bar (players 30; ravager,
  iron golem, warden, wither, ender dragon 200; others by size); it regains after 40 ticks without a hit. At 0 the
  entity staggers for 20 ticks (knock-back, slowed). Poise follows the damage actually dealt; a fully blocked hit costs
  none. A staggered entity takes no further poise damage.
- What a staggered entity may do: no melee; a bow or other draw in progress is dropped and no new draw starts; a wand's
  charge is reset and holding a channel costs a vis burst (15 % of the spell's vis) or ends it; a spell has a 25 %
  chance to fizzle (vis paid, nothing cast); eating and drinking take 20 ticks longer; thrown items and a loaded
  crossbow's shot fly off by up to 10 degrees; ender pearls are allowed (with that spread). Perfect block does not open
  while staggered. Bosses resist (`stagger_resist`).
- Hit tiers and regressive hitstun: every hit is light, medium, heavy, break or tick (8 / 12 / 16 / 20 / 0 ticks of
  flinch); repeated hits flinch less (x 0.6 per hit in a chain; under 3 ticks the victim is braced). The chain resets
  30 ticks after the last stun-capable hit, on a negating dodge and on a stagger; heavy after heavy counts double.
  During a flinch no new item use starts (a shield may still be raised). Swords and tridents hit medium, axes and the
  mace heavy, a mace smash is a break hit; projectiles, mobs and unlisted weapons by damage. Bosses flinch half as long.
- Stagger immunity: for 40 ticks after a stagger an entity only flinches.
- Weapon movesets: per weapon (by item or tag) damage multiplier, poise damage, hit tier and sweep arc; shipped for
  swords, axes, the trident, the mace and modded melee weapons. A moveset sweep replaces vanilla's only when vanilla
  would sweep, after the main hit.
- Dodge: Left Alt (rebindable, "Castle Lib" in Controls), or double-tap a direction (`castlelib-client.toml`,
  `dodge.doubleTap`). A short burst in the input direction (backwards with none) with 6 ticks of i-frames against
  attacks; 20-tick cooldown. Not while riding, blocking, staggered or mid-air.
- Panic roll: a dodge pressed during a flinch is buffered and fires on the tick the flinch ends, with the normal
  i-frames; the attacker can time a follow-up to punish it.
- Perfect dodge: a hit negated in the first 3 i-frame ticks cuts the dodge cooldown to 8 ticks and clears the hit chain.

### For add-on authors
- `CombatHooks`: setters for window, i-frame and cooldown scale, poise max, regain, poise damage, poise hit and the
  staggered ranged spread (`setStaggeredRangedSpread`, floor 0).
- Events: `PerfectBlockEvent`, `StaggerEvent`, `FizzleEvent` (server) and `FizzleClientEvent` (client, for a cue),
  `HitstunEvent`, `DodgeEvent`, `PerfectDodgeEvent`. Queries: `Poise.isStaggered`, `StaggerGates.isStaggered`,
  `isStunned`, `isLocked`, `strayLook` (for beam spells that aim once), `CombatWindows` (generic timed windows).
- Data: `castlelib/poise` (mob poise, `stagger_resist`, `stun_resist`, the `stagger` and `hitstun` rule blocks),
  `castlelib/movesets`, item tags `castlelib:tier/*` and `castlelib:stagger/{drop_use,blocked_items,costly_items}`
  (shipped empty).
- Payloads: `castlelib:dodge`, `castlelib:stagger`, `castlelib:fizzle`, `castlelib:hitstun`. One optional common mixin
  (`castlelib.combat.mixins.json`) keeps the shield up against an axe in the perfect-block window.

### Joint rig (client)
- Player arms, legs and body get hinged cubes: elbow, wrist, knee and waist bends and a forearm twist, drawn on skin,
  overlays and armour (vanilla chestplate arms end at the elbow in their texture). Off when Bendable Cuboids is present.
  Joint limits come from `castlelib:rig/joints.json` (reloads with F3+T).
- `RigPoseEvent` (`RigPose.listen` or `activate`/`deactivate`): set or add joint angles in anatomical terms per entity,
  after vanilla's animation, in third and first person. Nothing listens: nothing fires.
- The held item follows a bent elbow and wrist (`RigPose.handFrame` for mods drawing their own first-person item).
- First person: a pose source can bend the drawn arm (elbow, forearm, wrist).
- Waist follow: a bent or twisted waist carries the head, hat and arms (and helmet, chestplate arms, held item) with the
  upper body.
- Debug: pose override, joint dump and a render-harness action (`castlelib_rig_pose`).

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
