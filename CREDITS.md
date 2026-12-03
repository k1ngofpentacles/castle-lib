# Credits

- **Thaumaturge** by Leclowndu93150 and contributors: the host mod this library hooks (compile-only, All Rights Reserved,
  never shipped here). Its classes are mixed into at runtime; none of its code is copied. No Thaumaturge assets are used.
- **Thaumcraft 4** by Azanor: the research tab background behaviour (one picture panning with the map) follows how
  Thaumcraft 4 drew its tabs. Idea only; no code or art from it.
- **Bendable Cuboids** by KosmX and contributors (MIT, Copyright (c) 2022 KosmX, `licenses/bendable-cuboids.txt`): the rig's
  hinge maths and split cube (`rig/math/RigMath`, `RigMesh`) are adapted from its `BendUtil`, `BendableCuboid` and `Quad`;
  changed by k1ngofpentacles (hinge chains, bend direction, twist; each file's header says what). The hinged cube's draw
  (`client/rig/RigCube`, `RigQuadNormals`) is adapted from `BendableCuboid.compile` and `Quad.render`/`getDirection`.
- **AeroPortals** by breakinblocks (MIT, Copyright (c) 2026 breakinblocks, commit 11d05a3, licence text in `NOTICE`): the ship
  portal crossing (`portal/` package) is adapted from it. Changes by k1ngofpentacles: repackaged, renamed ids
  (`castlelib:portal/<path>`) and commands (`/castlelib portals`), compat for absent mods removed, subscribers registered
  from a guard.
- **Gadomancy** port (LGPL-3.0-or-later; original Gadomancy by Makeo and the Gadomancy team; never monetised): `shared/claw/ClawTarget`,
  `ClawTargets` (one change: the claw owner comes from a registered lookup) and `shared/aspect/AddonAspectPacks` (adapted: caller's mod id, any-of check).
  Those files stay LGPL-3.0-or-later; their headers say so.
- **Forbidden Magic: Reforged port** (MIT port code by Tanjiro and k1ngofpentacles; original Forbidden Magic by SpitefulFox, WTFPL):
  `shared/neovitae/NvLp` (unchanged) and the Forbidden Magic half of `shared/botania/BotaniaMana`.
- **Thaumic Concilium port** (MIT port code by k1ngofpentacles; original by ilya3point999k, WTFPL/CC0): the Concilium half of `shared/botania/BotaniaMana`.
- Code: k1ngofpentacles (MIT). The background maths was first written by the same author for the Gadomancy port and is
  relicensed here under MIT.
- Homeostatic (MIT, Wendall Cada): drink, fluid, biome-category and cave-tag data in Homeostatic's formats; the optional climate bridge calls our fork (forks/homeostatic, branch castle).
- Structure palette swap, patchable data tables and the listener guard: ideas from Oculifelis's Fundamentum; Castle Lib's own design and code (no Fundamentum code or data used).
- `assets/castlelib/textures/gui/inventory_tabs.png` (menu index tabs): original work by the project's look worker for Castle Lib, consult round 2 (MIT with the mod); no host or third-party pixels.
- `assets/castlelib/textures/gui/menu_radial/astrolabe/*.png` and `assets/castlelib/gui/menu_wheel_layout.json` (menu wheel dial): original work by the project's look worker for Castle Lib, consult rounds 2 and 3 (MIT with the mod); no host or third-party pixels. `keystone_cancel.png` is round 3's red stone, marked PROVISIONAL(wheel-stop-stone-dark): the user ruled a dark stone with a white cross, to be replaced.
