# Credits

- **Thaumaturge** by Leclowndu93150 and contributors: the host mod this library hooks (compile-only, All Rights Reserved,
  never shipped here). Its classes are mixed into at runtime; none of its code is copied. One Thaumaturge asset is used, by
  reference and unaltered: the ward flash sprite sheet (`thaumaturge:textures/particle/ward_flash.png`) drawn by the perfect block's
  shield flash (`client/combat/WardFlashParticle`), with the author's permission (see `PERMISSIONS.md`;
  the author: "if your project depends on thaumaturge you can use all its assets"). The host's shield spark particle
  type is called for the contact flash. Nothing of Thaumaturge's is copied into this jar.
- **Thaumcraft 4** by Azanor: the research tab background behaviour (one picture panning with the map) follows how
  Thaumcraft 4 drew its tabs. Idea only; no code or art from it.
- **Bendable Cuboids** by KosmX and contributors (MIT, Copyright (c) 2022 KosmX, `licenses/bendable-cuboids.txt`, in the jar
  as `META-INF/licenses/castlelib/bendable-cuboids.txt`; see `NOTICE`): the rig's
  hinge maths and split cube (`rig/math/RigMath`, `RigMesh`) are adapted from its `BendUtil`, `BendableCuboid` and `Quad`;
  changed by k1ngofpentacles (hinge chains, bend direction, twist; each file's header says what). The hinged cube's draw
  (`client/rig/RigCube`, `RigQuadNormals`) is adapted from `BendableCuboid.compile` and `Quad.render`/`getDirection`.
- **AeroPortals** by breakinblocks (MIT, Copyright (c) 2026 breakinblocks, commit 11d05a3, licence text in `NOTICE`): the ship
  portal crossing (`portal/` package) is adapted from it. Changes by k1ngofpentacles: repackaged, renamed ids
  (`castlelib:portal/<path>`) and commands (`/castlelib portals`), compat for absent mods removed, subscribers registered
  from a guard.
- **Gadomancy** port (LGPL-3.0-or-later; original Gadomancy by Makeo and the Gadomancy team; never monetised): `shared/claw/ClawTarget`,
  `ClawTargets` (one change: the claw owner comes from a registered lookup) and `shared/aspect/AddonAspectPacks` (adapted: caller's mod id, any-of check).
  Those files stay LGPL-3.0-or-later; their headers say so. The LGPL-3.0 and GPL-3.0 texts are in `licenses/` (in the jar:
  `META-INF/licenses/castlelib/`); see `NOTICE`.
- **Forbidden Magic: Reforged port** (MIT port code by Tanjiro and k1ngofpentacles; original Forbidden Magic by SpitefulFox, WTFPL):
  `shared/neovitae/NvLp` (unchanged) and the Forbidden Magic half of `shared/botania/BotaniaMana`.
- **Thaumic Concilium port** (MIT port code by k1ngofpentacles; original by ilya3point999k, WTFPL/CC0): the Concilium half of `shared/botania/BotaniaMana`.
- Code: k1ngofpentacles (MIT). The background maths was first written by the same author for the Gadomancy port and is
  relicensed here under MIT.
- Homeostatic (MIT, Wendall Cada): drink, fluid, biome-category and cave-tag data in Homeostatic's formats; the optional climate bridge calls our fork of Homeostatic (branch castle).
- Structure palette swap, patchable data tables and the listener guard: ideas from Oculifelis's Fundamentum; Castle Lib's own design and code (no Fundamentum code or data used).
- `assets/castlelib/textures/gui/inventory_tabs.png` (menu index tabs): original work for Castle Lib (MIT with the mod); no host or third-party pixels.
- `assets/castlelib/textures/gui/hud/*.png` and `hud_instruments.json` (HUD instruments): original work for Castle Lib, generated from our own sketches (MIT with the mod); no host or third-party pixels.
- `assets/castlelib/textures/gui/menu_radial/astrolabe/*.png` and `assets/castlelib/gui/menu_wheel_layout.json` (menu wheel dial): original work for Castle Lib (MIT with the mod); no host or third-party pixels.
- Motion reference: motions derived from motion capture ship only as our retargeted keyframes; no raw capture data is in the jar or the repo.
  - CMU Graphics Lab Motion Capture Database (http://mocap.cs.cmu.edu/). "The data used in this project was obtained from mocap.cs.cmu.edu. The database was created with funding from NSF EIA-0196217." Its notice allows use in commercially sold products and forbids reselling the data, even converted; the data may be copied, modified, or redistributed without permission. Only derived joint rows ship (retargeted to the Castle Lib rig); no AMC/ASF files. Subjects and trials used:
    - subject 9, trials 09_01, 09_02, 09_05, 09_06 and 09_11: the sprint cycle's shape (`rig/clips/locomotion/sprint_*.json`);
    - subject 17, trials 17_03 and 17_04: the sneak walk (17_03 strides) and its base crouch (17_04) (`rig/canon/sneak_walk.json`, `sneak_base.json`);
    - subject 118, trial 118_01: the backstep, a quick jump backwards, and its landing, and the backward dodge travel (`rig/clips/combat/dodge/backstep.json`, `rig/travel/dodge_roll.json`);
    - subject 115, trials 115_01 to 115_05 and 115_10: the look-down lean, the joint shares of the lean (pelvis, lumbar, thoracic, thigh and shin tilt, knee) (`rig/canon/lean_standing.json`);
    - subject 127, trial 127_24: the dodge rolls (bare and armed body rows) and the roll travel (`rig/clips/combat/dodge/roll_front*.json`, `roll_left*.json`, `roll_right*.json`, `rig/travel/dodge_roll.json`).
  - Fukuchi, Fukuchi & Duarte (2017), PeerJ (https://pmc.ncbi.nlm.nih.gov/articles/PMC5426356): the sprint clips' leg peak values (published summary values of its running dataset, carried on to the game's sprint speed).
  - 100STYLE dataset (Mason, Starke, Komura; https://www.ianxmason.com/100style/, Zenodo record 8127870, https://zenodo.org/records/8127870), raw BVH: Creative Commons Attribution 4.0 (https://creativecommons.org/licenses/by/4.0/) per the project page and the Zenodo record; the Zenodo page also shows an MIT label. Clips derived from it are adapted (retargeted to the Castle Lib rig, keys reduced, joint limits applied).
  - The 100STYLE Dataset - Ian Mason: used for the standing idle (`rig/clips/locomotion/stand_idle.json`; altered: ramped to close the loop, retargeted to the Castle Lib rig).
- All other code, models, textures and sounds in this mod are original work, MIT.
