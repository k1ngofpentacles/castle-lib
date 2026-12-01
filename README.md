# Castle Lib

Shared hooks for add-ons of Thaumaturge (NeoForge 1.21.1). MIT licence.

**Required dependency:** Thaumaturge 1.1.x, and every add-on that uses this library declares Castle Lib as required
(without it, a creature cell would be read as an item id and break the research book).

## Creature cells in research constructs

A research construct (`construct.cells` in a research stage) holds one string per cell: an item id, a `#tag`, or empty.
Castle Lib adds a fourth form that draws a creature standing in its cell, turning with the construct, in the research
book and in the JEI construct page:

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

### Using it from an add-on

Creature cells are data only: no compile-time dependency. Declare Castle Lib as required in your
`META-INF/neoforge.mods.toml` (replace `yourmodid`):

```toml
[[dependencies.yourmodid]]
modId = "castlelib"
type = "required"
versionRange = "[0.1.1,)"
ordering = "AFTER"
side = "BOTH"
```

Java (common code, optional): `dev.movingcastle.castlelib.construct.EntityCellSpec.isEntityCell(String)` and
`EntityCellSpec.parse(String)` (an `Optional` of `id`, `scale`, `yaw`, `nbt`).

Known limit: a construct whose only non-empty cells are creatures draws nothing (Thaumaturge returns early on an empty
block map), and the preview's bounds ignore a creature's height.

## Status

Version 0.1.1: the creature-cell hook (0.1.0 was never released). Client mixins into Thaumaturge's research book and JEI category; nothing is
registered on the server. Publishing: GitHub first, CurseForge with the first add-on that requires it.

## Research tab backgrounds

The host draws every tab background as a wrapping 256 px tile, which shows art that is not seamless as a quilt. A mod can
opt a texture in with a client resource file, read from every namespace and every resource pack on each resource reload:

```
assets/<anything>/castlelib/research_backgrounds.json
{ "textures": ["mymod:textures/researchback.png"] }
```

Entries are full texture paths, exactly as the category's `background` field. Files from all packs are merged. A bad file
or bad id is skipped with one warning. Registered tabs show one window of the texture that pans across it as the map
moves (the Thaumcraft 4 way); overlays and host tabs are untouched. A resource pack can opt in any tab. It composes with a
per-mod copy of the same hook: whichever runs first draws, the pixels are identical, nothing is drawn twice.
If the host changes the hooked methods, tabs fall back to host tiling and one warning is logged.
