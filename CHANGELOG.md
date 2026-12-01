# Changelog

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
