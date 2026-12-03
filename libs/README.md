Put the jars this mod compiles against here. They are compile-only and gitignored; never commit them.

Required:
- `thaumaturge-1.21.1-NeoForge-1.1.1.jar` (All Rights Reserved). Already in the moving castle pack's `mods` folder.

For the ship portal crossing (`portal/`), from the demo pack's `mods` folder:
- `create-1.21.1-6.0.10.jar` (Create; `CreateContraptionCompat`, carriers).
- `ponder-neoforge-1.0.82+mc1.21.1.jar` (extracted from the Create jar's `META-INF/jarjar/`; javac needs it for a Create
  bearing's supertype).
- `kubejs-neoforge-2101.7.2-build.381.jar` (KubeJS; `portal/compat/kubejs`).
- `rhino-2101.2.8-build.91.jar` (Rhino, KubeJS's script engine; on the compile path beside KubeJS).
- Sable (`sable-neoforge-1.21.1-2.0.6.jar`, `sable-companion-common-1.21.1-1.6.0.jar`) is already listed by use elsewhere.

No other jar is needed: the JEI category is targeted by class name, so JEI is not on the compile path.

For the dynamic key rules (`keys/CuriosRules`, loaded only when `curios` is loaded), from `mods/thaumic-bases/libs/`:
- `curios-neoforge-9.6.1-1.21.1.jar` (Curios, compile-only).

## Axe of the Stream (`compat/stream`)
From the demo pack's `mods` folder (compile-only, never committed; Castle Lib loads without either):
- `dynamictrees-neoforge-1.21.1-1.7.2.jar` (Dynamic Trees; types only in `compat/stream/dt/**`).
- `sabletrees-neoforge-1.21.1-0.7.0.jar` (Sable Trees, MIT; types only in `compat/stream/SableTreesLink`).

For the shared helpers (`shared/botania`, `shared/neovitae`), from `mods/thaumic-concilium/libs/`:
- `Botania-Revived-1.21.1-2.0.4-NeoForge.jar` (Botania License, compile-only).
- `neovitae-1.21.1-1.1.54.jar` (Neo Vitae, MIT, compile-only).
