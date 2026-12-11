# Temperature orb textures

Our own drawings, MIT (the module's licence).

Run from the module root (needs Chrome at `C:\Program Files\Google\Chrome\Application\chrome.exe`):

    python -I tools/gen_temperature_orb.py > logs/castle-lib-orb-textures.log

It renders `tools/orb/orb_layers.js` in headless Chrome. The page puts each canvas `toDataURL()` string into the DOM,
the script reads them with `--dump-dom` (not a screenshot, so alpha survives) and writes 16 PNGs to
`src/main/resources/assets/castlelib/textures/gui/temperature_orb/`: 88 x 88 texels (2 per GUI px, centre at 44,44),
except `rime.png` (88 x 704, 8 frames) and `dot.png` (32 x 32). Reruns are byte-identical. Edit the JS, not the PNGs.

Source drawings (workspace `docs/consults/castle-lib-menu-radial-tabs/`): `round4/gen/orb4.js` (the look),
`round3b/gen/orb.js` (ORB sizes, mix), `gen/lib.js` (halo). Make is 'claw' (tarnish collar plus three talons); there is
no danger ring and no numbers.

Glass is split for tinting: `glass_mul` = (glass with white) - (glass with black), per pixel, alpha = coverage;
`glass_add` = white, alpha = the black-glass value times coverage. Renderer: tint `glass_mul` with the colour, then add `glass_add`.
