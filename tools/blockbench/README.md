# Castle Lib Blockbench tools

A Blockbench model of the Castle Lib skeleton puppet and an export plugin that writes Castle Lib animation clips
(`assets/<namespace>/rig/clips/<name>.json`), so a clip is authored by posing the puppet, not by writing JSON. The joint
limits and the coupled rules are checked at export, not only when Castle Lib loads the file.

Licence: MIT, original code. No Blockbench code is copied; Blockbench is a separate GPL-3.0 program the plugin runs inside.
The plugin uses no other plugin's code.

## Install

1. Blockbench 5.x: File > Plugins > Load Plugin from File, choose `dist/castle_clip_export.js`.
2. File > Open Model, choose `template/castle_puppet.bbmodel` (a Generic Model, euler order ZYX, no texture).
3. Animation > Castle Lib clip settings sets a clip's layer, mask and the rest (below). Animation > Export Castle Lib clip
   checks and writes the selected animation.

The in-app behaviour has not been run by the builder (Blockbench was never started); the QA quest at the step end covers it.

## The template

The puppet faces north (-z), y up, its **right side at +x**. Bones (pivots in Blockbench pixels): `root` (0,0,0) >
`body` (0,24,0) > `body_upper` (0,18,0, the waist) > `head` (0,24,0), `right_arm` (5,22,0) > `right_forearm` (6,17.8,0) >
`right_hand` (6,14.5,0), `left_*` at x -5 (forearm and hand: -6, the arm cube's centre line); under `root`: `right_leg` (1.9,12,0) > `right_shin` (1.9,6,0) > `right_foot`
(1.9,2,0), `left_*` at x -1.9. Hinge heights come from `joints.json` (elbow 4.2, wrist 7.5, knee 6, ankle 10, waist 6).
The cubes are vanilla's player boxes (classic arms), the right side coloured apart from the left.

Every bone's rest rotation must stay **0**: Blockbench keyframes add to the rest, and the exporter refuses a template
bone with a rest rotation. Rotate with keyframes. Do not move pivots (a moved pivot is a warning: the preview then differs
from the game). Right is the main side: Castle Lib swaps main and off for a left-handed player, so **never author a left
copy** and never mirror.

`build.mjs` generates the template, the table (`src/joints_table.js`) and `dist/castle_clip_export.js` from `joints.json`;
`node build.mjs --check` exits 1 when one is stale. `node test/make_golden.mjs` writes `test/golden/` (the four fixture
clips, their expected values from the spec, and the four fixture projects, which can be opened in Blockbench).

## Per-animation settings (Animation > Castle Lib clip settings)

| Setting | Values | Default | Becomes |
|---|---|---|---|
| Castle layer | offset, tell, action, gesture, locomotion | action | `layer` |
| Castle mask | auto, or a frozen mask | auto | `mask`; auto is the smallest frozen mask holding every exported row |
| Castle mode | set, add | set | `mode` |
| Castle phase | time, distance, state, use | time | `phase`; distance needs Castle stride (px) -> `stride_px`; state needs Castle state id (`mod:name`) -> `state:<id>`; use runs on the item use ticks |
| Castle blend in / out | ticks | 2 / 4 | `blend_in`, `blend_out` |
| Castle view | both, third, first | both | `view` |
| Castle group | text, empty = omitted | empty | `group` |
| Castle body yaw | none, look | none | `body_yaw` |
| Castle sides | main_off, right_left | main_off | right bones -> main (or right), left bones -> off (or left) |
| Castle legs | same, lead_trail | same | `lead_trail`: right leg -> lead, left leg -> trail |

A keyframe property **Castle ease** (auto, in, out, in_out) gives the three eases Blockbench has no interpolation for.

## The mapping

Time: Blockbench seconds x 20 = ticks (rounded to 0.001), for keys and markers. The animation's length is the clip length
(0 takes the last keyframe). Loop: once -> `none`, hold -> `hold`, loop -> `loop`.

A Blockbench rotation `Mb = Rz(z) Ry(y) Rx(x)` goes to vanilla model space as `Mv = S Mb S`, `S = diag(-1, -1, 1)`.

| Bone | Castle joint | Rule (right side; the left negates the channels `yRot`, `zRot`, `bend_z`, `twist`) |
|---|---|---|
| `head` | neck | pivot: `xRot = -x`, `yRot = -y`, `zRot = z`, then `channel / sign` |
| `right_arm`, `left_arm` | shoulder | pivot, as the neck (`roll` is never written) |
| `right_leg`, `left_leg` | hip | pivot |
| `body_upper` | waist | hinge: `Mv = R(bend) Ry(twist)`, bend about `(bend_x, 0, bend_z)` |
| `*_forearm` | elbow | hinge, `bend_x` only |
| `*_shin` | knee | hinge, `bend_x` only |
| `*_foot` | ankle | hinge, `bend_x` and `bend_z` (the swing), no twist (a leftover twist over 2 degrees is a warning) |
| `*_hand` | wrist, and forearm pronation | seam hinge: `Mv = Ry(twist) R(bend)` |
| `root` | root | `Mv = Ry(yaw) Rx(pitch) Rz(-roll)` |
| `body` | none | a rotation key is an error |

An out-of-plane component over 0.5 degrees on the elbow or knee is an error ("the elbow bends in one plane: twist the hand
bone for pronation"). The ankle's bends come from the swing of the foot (its direction is exact); because Blockbench
composes Z, Y, X, two angles on the foot carry a small twist (about x z / 2 radians) that Castle Lib's ankle cannot draw.
A leftover twist over 2 degrees is a **warning** ("the foot turns about its own length by N degrees: Castle Lib's ankle has
no twist; the game draws the foot's direction without it"), never an error; the exported clip leaves it out.

Position keys: `root` gives `shift_x = x`, `shift_y = y`, `shift_z = -z` (px); an arm gives the shoulder's elevation (y) and
glide (z). Any other bone, and scale keys, are errors. The root bone's origin must be 0 (feet pivot, the default) or y 12
(`root_pivot: hip`).

Eases (the segment that leaves a key): `step` when that key is step, `smooth` when either key is catmullrom, `linear` when
both are linear; a key's Castle ease other than auto wins; a bezier segment without a Castle ease is an error. Every
Castle Lib key has one ease, so bones keyed at the same time must end in the same ease (a bone's last key has no segment and
adopts the others).

Markers: the timeline markers; a bare name among `contact, footfall, release, tell_peak, recover` gets `castlelib:`, any other
name needs a namespace. Effect keyframes (sound, particle, timeline) are not exported (warning).

## Checks at export

Every check of Castle Lib's `AnimLint` (range, a shoulder or hip moving over 90 degrees on two axes in one segment, a tell's
contact under 2 ticks, rows outside the mask) and the `joints.json` rules (hip flexion against knee bend, the waist, wrist
and ankle ellipses, on every key). Range and rule breaches are errors; the others are warnings. With an error the dialog's
default is Cancel; "Export anyway" writes the file (Castle Lib then clamps and warns).

## Preview differences (documented, not fixed)

- Castle Lib interpolates anatomical channels, Blockbench interpolates euler angles: identical for pivot joints and
  one-plane hinges, slightly different mid-segment for the waist, wrist, ankle and root.
- In game the back bends over three hinges and the forearm shares the hand's roll up to its cap; the template bends each at
  one joint.
- Blockbench's catmullrom drops missing neighbours at the ends; Castle Lib repeats the end key.
- The in, out and in_out eases are not shown by Blockbench's preview.

## Tests

`node --test tools/blockbench/test/` (Node's standard library only; `golden/<name>.pose.json` holds the pose Blockbench draws per keyed bone, checked against Castle Lib's own maths by `castlelib_anim_bb_pose_*`): the mapping of every joint and both sides, the swing-twist
and seam decompositions, the root, eases, markers, sides, masks, every error case, the limits and the four rules, the glue in
a `vm` with Blockbench stubs, and the `--check` runs. The Castle Lib side of the round trip is `CastleLibAnimTests`
(`castlelib_anim_bb_*`): each golden clip is parsed strictly, linted clean and sampled against the spec's values.
