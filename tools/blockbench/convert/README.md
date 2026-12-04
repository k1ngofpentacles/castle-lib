# Old-pose converters (lq-214 P5)

Two Node tools (no dependencies) that turn numbers sampled from old code into Castle Lib clip data. They import the
plugin's `src/joints_table.js` (axes, signs, ranges, `mirror_flip`) and `src/clip_core.js` (`checkClip`), and change
nothing there. Run the tests with `node --test tools/blockbench/convert/test/`.

Keys array on stdout, findings (one per line) on stderr, exit code 1 when a finding is an error.

## vanilla_rows.mjs: vanilla part angles to clip rows

`node tools/blockbench/convert/vanilla_rows.mjs in.json > keys.json`, or `import { convertVanillaRows } from './vanilla_rows.mjs'`
(returns `{keys, findings}`).

Input: `{ units: "rad"|"deg" (default rad), main_arm: "right"|"left" (default right), sides: "main_off"|"right_left"
(default main_off), ease (default "smooth"), samples: [{ t (ticks), parts: { rightArm|leftArm|rightLeg|leftLeg|head|body: [x, y, z] } }] }`.
The angles are the vanilla part's `xRot, yRot, zRot` as the old code set them.

Output: `[{ t, ease, rows: [{ joint, axis, side?, deg }] }]`, the clip `keys` the plugin writes. Arms go to `shoulder`, legs to
`hip`, head to `neck`. Each row is `channel / sign`; a left part negates the `mirror_flip` channels (yRot, zRot) first, as the
game reads them back. `main_off` turns right/left into main/off through `main_arm`. A channel that is zero at every sample
writes no row; one that moves keeps its zero keys (a missing key would make the clip blend through the gap).
Every value outside the joint's range, and every coupled-limit rule hit, is reported by the plugin's own `checkClip` (same
text as its lint) and written as it stands, never clamped.

**Approximation 1: `body`.** Vanilla turns the whole torso about the neck; Castle Lib bends at the waist and the arms
follow the trunk. `body` yRot becomes waist rotation, xRot flexion, zRot lateral bend (angle used as the channel value, like
the neck). One `APPROXIMATE` line is printed per run that uses it. The module must delete any code that moved the arms' x/z
to follow the old body turn.

Example (`examples/vanilla_rows.in.json`): right arm raised from -0.6 to -1.6 rad with a body turn of 0.2 rad.
At t 0 the main shoulder flexion row is `34.377468` (-0.6 rad = -34.38 deg, sign -1) and the waist
`rotation_right` row is `11.459156`.

## fp_hand.mjs: pose-stack calls to `first_person.hand` keys

`node tools/blockbench/convert/fp_hand.mjs in.json > hand.json`, or `import { convertFpHand } from './fp_hand.mjs'`
(returns `{hand, findings}`).

Input: `{ relative_to: "base"|"vanilla_arm" (default vanilla_arm), main_arm (default right), ease (default smooth),
samples: [{ t, side: "main"|"off", ops: [["translate", x, y, z], ["rotate", "x"|"y"|"z", deg], ["scale", ...]] }] }`.
Ops are the old code's pose-stack calls for that hand in call order (blocks, degrees); each call post-multiplies, as
`PoseStack` does.

Output: `[{ t, ease, side, pos_px: [x, y, z], rot_deg: [x, y, z] }]`, decomposed as `T(pos_px / 16) * Rz(z) * Ry(y) * Rx(x)`,
which the game applies before vanilla's arm transform for that hand.

**Keys are authored for the right arm** (lq-214 P2c). The game mirrors a key for the left arm (a left-handed player's main
hand, a right-handed player's off hand): the key's x position and its y and z rotations are negated, as vanilla does for its
left-hand item transforms (`ItemTransform.apply` with `leftHand`). So a sample that is on the left arm in the input
(`side: "off"` with `main_arm: "right"`, or `side: "main"` with `main_arm: "left"`) is written mirrored: x position and y and z
rotation negated. The `held` keys follow the same rule.

- `vanilla_arm`: the ops are already relative to vanilla's arm placement; the matrix is used as composed.
- `base`: the old code drew from the base view frame (cancelling vanilla). The result is `old * V^-1`, where V is vanilla's
  `applyItemArmTransform` with no equip: `translate(i * 0.56, -0.52, -0.72)`, `i` = +1 for the right hand, -1 for the left
  (decompiled 1.21.1 `ItemInHandRenderer.java:320-323`). The attack swing (`applyItemArmAttackTransform`) is not part of it.
- At y = +-90 degrees x and z are not unique: z is written 0, the matrix is exact, a `warn` says so.

**Approximation 2: `scale`.** The grammar has no scale. A scale op is left out of the key and reported as an `error`
line naming the sample; the module has a look question to settle (a bigger or smaller held item is not the hand's).

Example (`examples/fp_hand.in.json`): the main hand tilting the item up 15 then 60 degrees, `relative_to: "base"`. The
first key is `pos_px [0, 2.698098, -2.545909]`, `rot_deg [-15, 0, 0]`: the tilt about vanilla's arm origin, with the
0.56 / -0.52 / -0.72 offset removed.
