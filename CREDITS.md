# Credits

- **Thaumaturge** by Leclowndu93150 and contributors: the host mod this library hooks (compile-only, All Rights Reserved,
  never shipped here). Its classes are mixed into at runtime; none of its code is copied. No Thaumaturge assets are used.
- **Thaumcraft 4** by Azanor: the research tab background behaviour (one picture panning with the map) follows how
  Thaumcraft 4 drew its tabs. Idea only; no code or art from it.
- **Bendable Cuboids** by KosmX and contributors (MIT, Copyright (c) 2022 KosmX, `licenses/bendable-cuboids.txt`): the rig's
  hinge maths and split cube (`rig/math/RigMath`, `RigMesh`) are adapted from its `BendUtil`, `BendableCuboid` and `Quad`;
  changed by k1ngofpentacles (hinge chains, bend direction, twist; each file's header says what). The hinged cube's draw
  (`client/rig/RigCube`, `RigQuadNormals`) is adapted from `BendableCuboid.compile` and `Quad.render`/`getDirection`.
- Code: k1ngofpentacles (MIT). The background maths was first written by the same author for the Gadomancy port and is
  relicensed here under MIT.
- Homeostatic (MIT, Wendall Cada): drink, fluid, biome-category and cave-tag data in Homeostatic's formats; the optional climate bridge calls our fork (forks/homeostatic, branch castle).
