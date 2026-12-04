// node --test tools/blockbench/test/   (Node's standard library only)
import test from 'node:test';
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import path from 'node:path';
import { ROOT, core, table, buildModel, exportSpec, single, rowValue } from './helpers.mjs';

const M = core._math;
const near = (got, want, tol = 1e-4, what = '') => assert.ok(Math.abs(got - want) <= tol, `${what} got ${got}, want ${want}`);
const errors = (res) => res.findings.filter((f) => f.level === 'error');
const warns = (res) => res.findings.filter((f) => f.level === 'warn');
const hasFinding = (res, level, re) => res.findings.some((f) => f.level === level && re.test(f.where + ' ' + f.text));
const D = Math.PI / 180;

// ---- the mapping of single angles, every joint and both sides (expected values worked out by hand from joints.json) ----
// A bb rotation of 10 degrees about one axis on the bone; the anatomical value that must come out. Signs: see the README table.
const SINGLE = [
  // [bone, x, y, z, joint, axis, side, want]
  ['head', 10, 0, 0, 'neck', 'flexion', null, -10],
  ['head', 0, 10, 0, 'neck', 'rotation_right', null, -10],
  ['head', 0, 0, 10, 'neck', 'lateral_flexion_right', null, -10],
  ['right_arm', 10, 0, 0, 'shoulder', 'flexion', 'main', 10],
  ['right_arm', 0, 10, 0, 'shoulder', 'internal_rotation', 'main', 10],
  ['right_arm', 0, 0, 10, 'shoulder', 'abduction', 'main', 10],
  ['left_arm', 10, 0, 0, 'shoulder', 'flexion', 'off', 10],
  ['left_arm', 0, 10, 0, 'shoulder', 'internal_rotation', 'off', -10],
  ['left_arm', 0, 0, 10, 'shoulder', 'abduction', 'off', -10],
  ['right_leg', 10, 0, 0, 'hip', 'flexion', 'main', 10],
  ['right_leg', 0, 10, 0, 'hip', 'internal_rotation', 'main', 10],
  ['right_leg', 0, 0, 10, 'hip', 'abduction', 'main', 10],
  ['left_leg', 10, 0, 0, 'hip', 'flexion', 'off', 10],
  ['left_leg', 0, 10, 0, 'hip', 'internal_rotation', 'off', -10],
  ['left_leg', 0, 0, 10, 'hip', 'abduction', 'off', -10],
  ['body_upper', 10, 0, 0, 'waist', 'flexion', null, -10],
  ['body_upper', 0, 10, 0, 'waist', 'rotation_right', null, -10],
  ['body_upper', 0, 0, 10, 'waist', 'lateral_flexion_right', null, -10],
  ['right_forearm', 10, 0, 0, 'elbow', 'flexion', 'main', 10],
  ['left_forearm', 10, 0, 0, 'elbow', 'flexion', 'off', 10],
  ['right_shin', 10, 0, 0, 'knee', 'flexion', 'main', -10],
  ['left_shin', 10, 0, 0, 'knee', 'flexion', 'off', -10],
  ['right_foot', 10, 0, 0, 'ankle', 'dorsiflexion', 'main', 10],
  ['right_foot', 0, 0, 10, 'ankle', 'inversion', 'main', -10],
  ['left_foot', 10, 0, 0, 'ankle', 'dorsiflexion', 'off', 10],
  ['left_foot', 0, 0, 10, 'ankle', 'inversion', 'off', 10],
  ['right_hand', 10, 0, 0, 'wrist', 'radial_deviation', 'main', 10],
  ['right_hand', 0, 0, 10, 'wrist', 'flexion', 'main', -10],
  ['right_hand', 0, 10, 0, 'forearm', 'pronation', 'main', 10],
  ['left_hand', 10, 0, 0, 'wrist', 'radial_deviation', 'off', 10],
  ['left_hand', 0, 0, 10, 'wrist', 'flexion', 'off', 10],
  ['left_hand', 0, 10, 0, 'forearm', 'pronation', 'off', -10],
  ['root', 10, 0, 0, 'root', 'pitch', null, -10],
  ['root', 0, 10, 0, 'root', 'yaw', null, -10],
  ['root', 0, 0, 10, 'root', 'roll', null, -10],
];
for (const [bone, x, y, z, joint, axis, side, want] of SINGLE) {
  test(`map ${bone} (${x}, ${y}, ${z}) -> ${joint}.${axis}${side ? '.' + side : ''} = ${want}`, () => {
    const res = exportSpec(single(bone, x, y, z));
    assert.ok(res.clip, JSON.stringify(res.findings));
    near(rowValue(res.clip, joint, axis, side), want, 0.0051, 'value');
    // the other rows of the same joint stay at 0 for a single angle
    for (const r of res.clip.keys[1].rows) {
      if (r.joint === joint && r.axis !== axis && (r.side || null) === side) near(r.deg, 0, 0.0051, `${r.axis} stays 0`);
    }
  });
}

test('out-of-plane components are errors with a hint (elbow, knee, ankle twist)', () => {
  assert.ok(hasFinding(exportSpec(single('right_forearm', 0, 0, 20)), 'error', /elbow bends in one plane.*twist the hand bone for pronation/));
  assert.ok(hasFinding(exportSpec(single('right_forearm', 0, 20, 0)), 'error', /elbow bends in one plane/));
  assert.ok(hasFinding(exportSpec(single('right_shin', 0, 20, 0)), 'error', /knee bends in one plane/));
  // under 0.5 degrees is noise (the ankle's twist is a warning, not an error: see the ankle test below)
  assert.equal(errors(exportSpec(single('right_forearm', 20, 0, 0.3))).length, 0);
});

test('position keys: root shifts, shoulder elevation and glide, the rest are errors', () => {
  const root = exportSpec({ name: 'p', animation: { length_s: 0.5 }, bones: { root: { position: [{ t: 0 }, { t: 0.5, x: 1, y: -2, z: 3 }] } } });
  near(rowValue(root.clip, 'root', 'shift_x'), 1, 1e-9);
  near(rowValue(root.clip, 'root', 'shift_y'), -2, 1e-9);
  near(rowValue(root.clip, 'root', 'shift_z'), -3, 1e-9);
  for (const [bone, side] of [['right_arm', 'main'], ['left_arm', 'off']]) {
    const arm = exportSpec({ name: 'p', animation: { length_s: 0.5 }, bones: { [bone]: { position: [{ t: 0 }, { t: 0.5, y: 1, z: 1 }] } } });
    near(rowValue(arm.clip, 'shoulder', 'elevation', side), 1, 1e-9);
    near(rowValue(arm.clip, 'shoulder', 'glide', side), -1, 1e-9);
  }
  assert.ok(hasFinding(exportSpec({ name: 'p', animation: { length_s: 0.5 }, bones: { right_arm: { position: [{ t: 0 }, { t: 0.5, x: 2 }] } } }), 'error', /sideways/));
  assert.ok(hasFinding(exportSpec({ name: 'p', animation: { length_s: 0.5 }, bones: { head: { position: [{ t: 0 }, { t: 0.5, y: 1 }] } } }), 'error', /position keys are for the root/));
});

// ---- the maths ----
test('vanillaMatrix is Rz(z) Ry(-y) Rx(-x) (S Mb S)', () => {
  for (const [x, y, z] of [[10, 20, 30], [-40, 15, 70], [90, -30, 5]]) {
    const want = M.mul(M.rz(z * D), M.mul(M.ry(-y * D), M.rx(-x * D)));
    const got = M.vanillaMatrix(x, y, z);
    for (let i = 0; i < 9; i++) near(got[i], want[i], 1e-12, `entry ${i}`);
  }
});

const hingeCases = [[25, -15, 30], [0, 40, -20], [60, 0, 10], [-30, 20, 80], [0, 0, 50], [10, -10, 0]];
test('swing-twist: compose R(bend) Ry(twist), decompose, compare', () => {
  for (const [bx, bz, tw] of hingeCases) {
    const len = Math.hypot(bx, bz);
    const r = len < 1e-9 ? [1, 0, 0, 0, 1, 0, 0, 0, 1] : M.axisAngle(bx / len, 0, bz / len, len * D);
    const d = M.decomposeHinge(M.mul(r, M.ry(tw * D)), false);
    near(d.bx, bx, 1e-4, 'bend_x'); near(d.bz, bz, 1e-4, 'bend_z'); near(d.twist, tw, 1e-4, 'twist');
  }
});
test('seam hinge: compose Ry(twist) R(bend), decompose, compare', () => {
  for (const [bx, bz, tw] of hingeCases) {
    const len = Math.hypot(bx, bz);
    const r = len < 1e-9 ? [1, 0, 0, 0, 1, 0, 0, 0, 1] : M.axisAngle(bx / len, 0, bz / len, len * D);
    const d = M.decomposeHinge(M.mul(M.ry(tw * D), r), true);
    near(d.bx, bx, 1e-4, 'bend_x'); near(d.bz, bz, 1e-4, 'bend_z'); near(d.twist, tw, 1e-4, 'twist');
  }
});
test('a swing of 180 degrees has no hinge form', () => {
  assert.equal(M.swingTwist(M.rx(Math.PI)), null);
  assert.ok(hasFinding(exportSpec(single('body_upper', 180, 0, 0)), 'error', /180 degrees/));
});
test('root: Ry(yaw) Rx(pitch) Rz(-roll) decomposes back, including near the pole', () => {
  for (const [yaw, pitch, roll] of [[30, 20, -40], [-100, -60, 25], [170, 5, 5], [0, 0, 0], [45, 89.99, 0]]) {
    const m = M.mul(M.ry(yaw * D), M.mul(M.rx(pitch * D), M.rz(-roll * D)));
    const d = M.decomposeRoot(m);
    near(d.yaw, yaw, 1e-3, 'yaw'); near(d.pitch, pitch, 1e-3, 'pitch');
    if (Math.abs(pitch) < 89) near(d.roll, roll, 1e-3, 'roll');
  }
});
test('a combined bb rotation on the hand and the root round-trips through the clip', () => {
  // hand: bb (x 20, y 35, z -15): the wrist twist is the seam's, so check the recomposed matrix, not the euler values
  const res = exportSpec(single('right_hand', 8, 35, -15));
  assert.equal(errors(res).length, 0, JSON.stringify(res.findings));
  const flex = rowValue(res.clip, 'wrist', 'flexion', 'main'), rad = rowValue(res.clip, 'wrist', 'radial_deviation', 'main'), pro = rowValue(res.clip, 'forearm', 'pronation', 'main');
  const bz = -flex, bx = -rad, tw = -pro;
  const len = Math.hypot(bx, bz);
  const back = M.mul(M.ry(tw * D), M.axisAngle(bx / len, 0, bz / len, len * D));
  const want = M.vanillaMatrix(8, 35, -15);
  for (let i = 0; i < 9; i++) near(back[i], want[i], 2e-3, `entry ${i}`);
  const r = exportSpec(single('root', 20, 35, -15));
  const yaw = rowValue(r.clip, 'root', 'yaw'), pitch = rowValue(r.clip, 'root', 'pitch'), roll = rowValue(r.clip, 'root', 'roll');
  const back2 = M.mul(M.ry(yaw * D), M.mul(M.rx(pitch * D), M.rz(-roll * D)));
  const want2 = M.vanillaMatrix(20, 35, -15);
  for (let i = 0; i < 9; i++) near(back2[i], want2[i], 2e-3, `root entry ${i}`);
});

// ---- time, loop, length ----
test('time: seconds x 20 = ticks; length, loop and hold', () => {
  const s = single('right_arm', 10, 0, 0);
  s.animation = { length_s: 0.55, loop: 'once' };
  let res = exportSpec(s);
  assert.equal(res.clip.length, 11); assert.equal(res.clip.loop, 'none');
  assert.deepEqual(res.clip.keys.map((k) => k.t), [0, 10]);
  s.animation = { length_s: 0.55, loop: 'hold' }; assert.equal(exportSpec(s).clip.loop, 'hold');
  s.animation = { length_s: 0.55, loop: 'loop' }; assert.equal(exportSpec(s).clip.loop, 'loop');
  s.animation = { length_s: 0, loop: 'once' };
  res = exportSpec(s);
  assert.equal(res.clip.length, 10, 'a length of 0 takes the last keyframe');
  s.animation = { length_s: 0.3, loop: 'once' };
  assert.ok(hasFinding(exportSpec(s), 'error', /past the animation length/));
  const frac = { name: 'f', animation: { length_s: 1 }, bones: { head: { rotation: [{ t: 0.0333 }, { t: 0.5, x: 5 }] } } };
  assert.equal(exportSpec(frac).clip.keys[0].t, 0.666);
});

// ---- eases ----
const easeSpec = (kfs) => ({ name: 'e', animation: { length_s: 1 }, bones: { right_arm: { rotation: kfs } } });
test('eases: Blockbench interpolation per segment, castle_ease wins, bezier needs a castle_ease', () => {
  const eases = (kfs) => exportSpec(easeSpec(kfs)).clip.keys.map((k) => k.ease);
  assert.deepEqual(eases([{ t: 0 }, { t: 0.5, x: 5 }, { t: 1, x: 9 }]), ['linear', 'linear', 'linear']);
  assert.deepEqual(eases([{ t: 0, interpolation: 'step' }, { t: 0.5, x: 5 }, { t: 1, x: 9 }]), ['step', 'linear', 'linear']);
  assert.deepEqual(eases([{ t: 0 }, { t: 0.5, x: 5, interpolation: 'catmullrom' }, { t: 1, x: 9 }]), ['smooth', 'smooth', 'linear'],
    'either key catmullrom: smooth, and the last key has no segment');
  assert.deepEqual(eases([{ t: 0, interpolation: 'step' }, { t: 0.5, x: 5, interpolation: 'catmullrom' }, { t: 1, x: 9 }]), ['step', 'smooth', 'linear'], 'step on the earlier key wins');
  assert.deepEqual(eases([{ t: 0, castle_ease: 'in' }, { t: 0.5, x: 5, castle_ease: 'out' }, { t: 1, x: 9, castle_ease: 'in_out' }]), ['in', 'out', 'in_out']);
  assert.deepEqual(eases([{ t: 0, interpolation: 'step', castle_ease: 'in_out' }, { t: 1, x: 9 }]), ['in_out', 'linear'], 'castle_ease beats step');
  assert.ok(hasFinding(exportSpec(easeSpec([{ t: 0, interpolation: 'bezier' }, { t: 1, x: 9 }])), 'error', /no Castle Lib form: set Castle ease/));
  assert.ok(hasFinding(exportSpec(easeSpec([{ t: 0 }, { t: 1, x: 9, interpolation: 'bezier' }])), 'error', /no Castle Lib form/), 'bezier on the later key');
  assert.deepEqual(eases([{ t: 0, interpolation: 'bezier', castle_ease: 'out' }, { t: 1, x: 9 }]), ['out', 'linear']);
  assert.ok(hasFinding(exportSpec(easeSpec([{ t: 0, castle_ease: 'bounce' }, { t: 1, x: 9 }])), 'error', /castle_ease "bounce"/));
});
test('eases: bones keyed at one time with different eases are an error naming them; a last key adopts the others', () => {
  const two = (a, b) => ({ name: 'e', animation: { length_s: 1 }, bones: {
    head: { rotation: [{ t: 0, ...a }, { t: 1, x: 5 }] }, right_arm: { rotation: [{ t: 0, ...b }, { t: 1, x: 5 }] } } });
  const bad = exportSpec(two({ interpolation: 'step' }, {}));
  assert.ok(hasFinding(bad, 'error', /different eases.*head: step.*right_arm: linear/));
  assert.equal(errors(exportSpec(two({ interpolation: 'step' }, { interpolation: 'step' }))).length, 0);
  assert.equal(errors(exportSpec(two({ castle_ease: 'out' }, { castle_ease: 'out' }))).length, 0);
  const lastKey = { name: 'e', animation: { length_s: 1 }, bones: {
    head: { rotation: [{ t: 0 }, { t: 0.5, x: 5 }, { t: 1, x: 5 }] }, right_arm: { rotation: [{ t: 0, castle_ease: 'out' }, { t: 0.5, x: 5 }] } } };
  const r = exportSpec(lastKey);
  assert.equal(errors(r).filter((f) => /eases/.test(f.where)).length, 1, 'tick 0 differs; at tick 10 the arm key is last, has no segment and adopts the head ease');
});

// ---- markers, effects ----
test('markers: bare names get castlelib:, others need a namespace, unnamed is an error, effects warn', () => {
  const s = single('right_arm', 10, 0, 0);
  s.markers = [{ t: 0.05, name: 'contact' }, { t: 0.1, name: 'mymod:swing_start' }, { t: 0.2, name: 'release' }];
  s.effects = 2;
  const res = exportSpec(s);
  assert.deepEqual(res.clip.markers, [{ t: 1, id: 'castlelib:contact' }, { t: 2, id: 'mymod:swing_start' }, { t: 4, id: 'castlelib:release' }]);
  assert.ok(hasFinding(res, 'warn', /2 effect keyframe/));
  for (const name of ['castlelib_contact', 'Swing', 'foo']) {
    s.markers = [{ t: 0.1, name }];
    assert.ok(hasFinding(exportSpec(s), 'error', /needs a namespace/), name);
  }
  s.markers = [{ t: 0.1, name: '' }];
  assert.ok(hasFinding(exportSpec(s), 'error', /has no name/));
  s.markers = [{ t: 0.9, name: 'contact' }];
  assert.ok(hasFinding(exportSpec(s), 'error', /past the animation length/));
});

// ---- settings: sides, mask, phase and the rest ----
const bothArmsLegs = () => ({ name: 's', animation: { length_s: 0.5 }, bones: {
  right_arm: { rotation: [{ t: 0 }, { t: 0.5, x: 10 }] }, left_arm: { rotation: [{ t: 0 }, { t: 0.5, x: 10 }] },
  right_leg: { rotation: [{ t: 0 }, { t: 0.5, x: 10 }] }, left_leg: { rotation: [{ t: 0 }, { t: 0.5, x: 10 }] },
  head: { rotation: [{ t: 0 }, { t: 0.5, x: 10 }] } } });
const sidesOf = (res, joint) => [...new Set(res.clip.keys.flatMap((k) => k.rows).filter((r) => r.joint === joint).map((r) => r.side || 'center'))];
test('sides: main_off, right_left, lead_trail; head, waist and root have none; nothing is mirrored', () => {
  let res = exportSpec(bothArmsLegs());
  assert.deepEqual(sidesOf(res, 'shoulder'), ['main', 'off']); assert.deepEqual(sidesOf(res, 'hip'), ['main', 'off']); assert.deepEqual(sidesOf(res, 'neck'), ['center']);
  res = exportSpec({ ...bothArmsLegs(), settings: { castle_sides: 'right_left' } });
  assert.deepEqual(sidesOf(res, 'shoulder'), ['right', 'left']); assert.deepEqual(sidesOf(res, 'hip'), ['right', 'left']);
  res = exportSpec({ ...bothArmsLegs(), settings: { castle_legs: 'lead_trail' } });
  assert.deepEqual(sidesOf(res, 'hip'), ['lead', 'trail']); assert.deepEqual(sidesOf(res, 'shoulder'), ['main', 'off']);
  res = exportSpec({ ...bothArmsLegs(), settings: { castle_sides: 'right_left', castle_legs: 'lead_trail' } });
  assert.deepEqual(sidesOf(res, 'hip'), ['lead', 'trail']); assert.deepEqual(sidesOf(res, 'shoulder'), ['right', 'left']);
  // no left copy is written: the right arm alone gives main rows only
  const right = exportSpec(single('right_arm', 10, 0, 0));
  assert.deepEqual(sidesOf(right, 'shoulder'), ['main']);
});
test('auto mask is the smallest frozen mask holding every row', () => {
  const m = (bones, settings) => {
    const s = { name: 'm', animation: { length_s: 0.5 }, settings, bones: {} };
    for (const b of bones) s.bones[b] = { rotation: [{ t: 0 }, { t: 0.5, x: 5 }] };
    return exportSpec(s);
  };
  assert.equal(m(['head']).clip.mask, 'head');
  assert.equal(m(['body_upper']).clip.mask, 'trunk');
  assert.equal(m(['right_arm']).clip.mask, 'main_arm');
  assert.equal(m(['left_hand']).clip.mask, 'off_arm');
  assert.equal(m(['right_arm', 'left_forearm']).clip.mask, 'arms');
  assert.equal(m(['right_arm'], { castle_sides: 'right_left' }).clip.mask, 'arms', 'right/left count as both arms');
  assert.equal(m(['right_leg', 'left_shin']).clip.mask, 'legs');
  assert.equal(m(['root']).clip.mask, 'root');
  assert.equal(m(['body_upper', 'right_arm', 'left_arm']).clip.mask, 'upper');
  assert.equal(m(['right_leg', 'root']).clip.mask, 'lower');
  assert.equal(m(['head', 'right_arm']).clip.mask, 'all');
  assert.equal(m(['body_upper', 'right_leg']).clip.mask, 'all');
  assert.equal(m(['head', 'right_arm'], { castle_mask: 'upper' }).clip.mask, 'upper');
  assert.ok(hasFinding(m(['head', 'right_arm'], { castle_mask: 'upper' }), 'warn', /outside the clip's mask 'upper'/));
});
test('clip fields: layer, mode, phase, blends, view, group, body yaw, root pivot', () => {
  const s = single('right_arm', 10, 0, 0, { settings: { castle_layer: 'tell', castle_mode: 'add', castle_phase: 'state', castle_state_id: 'castlelib:bow_draw', castle_blend_in: 1, castle_blend_out: 7, castle_view: 'third', castle_group: 'bow', castle_body_yaw: 'look' } });
  const c = exportSpec(s).clip;
  assert.deepEqual([c.format, c.layer, c.mode, c.phase, c.blend_in, c.blend_out, c.view, c.group, c.body_yaw], [1, 'tell', 'add', 'state:castlelib:bow_draw', 1, 7, 'third', 'bow', 'look']);
  assert.equal('stride_px' in c, false); assert.equal('root_pivot' in c, false);
  const d = exportSpec(single('right_arm', 10, 0, 0, { settings: { castle_phase: 'distance', castle_stride_px: 18 } })).clip;
  assert.equal(d.phase, 'distance'); assert.equal(d.stride_px, 18);
  const u = exportSpec(single('right_arm', 10, 0, 0, { settings: { castle_phase: 'use' } }));
  assert.equal(u.clip.phase, 'use'); assert.equal(hasFinding(u, 'error', /castle_phase/), false); // lq-214 P1: the use phase is a choice
  assert.ok(hasFinding(exportSpec(single('right_arm', 10, 0, 0, { settings: { castle_phase: 'wind' } })), 'error', /castle_phase/));
  const plain = exportSpec(single('right_arm', 10, 0, 0)).clip;
  assert.equal('group' in plain, false); assert.equal('body_yaw' in plain, false); assert.equal('first_person' in plain, false);
  assert.ok(hasFinding(exportSpec(single('right_arm', 10, 0, 0, { settings: { castle_phase: 'distance' } })), 'error', /stride/));
  assert.ok(hasFinding(exportSpec(single('right_arm', 10, 0, 0, { settings: { castle_phase: 'state', castle_state_id: 'bow' } })), 'error', /namespaced castle_state_id/));
  assert.ok(hasFinding(exportSpec(single('right_arm', 10, 0, 0, { settings: { castle_layer: 'base' } })), 'error', /castle_layer/));
  const hip = exportSpec({ name: 'r', animation: { length_s: 0.5 }, origins: { root: [0, 12, 0] }, bones: { root: { rotation: [{ t: 0 }, { t: 0.5, y: 10 }] } } }).clip;
  assert.equal(hip.root_pivot, 'hip');
  assert.equal(Object.keys(plain).join(), 'format,layer,mask,mode,length,loop,phase,blend_in,blend_out,view,keys,markers');
});

// ---- every error case named in the brief ----
test('errors: unknown bone, body, scale, rest rotation, root origin, Molang, duplicate keys, no keys, no animation', () => {
  assert.ok(hasFinding(exportSpec(single('tail', 10, 0, 0)), 'error', /not a bone of the Castle Lib template/));
  assert.ok(hasFinding(exportSpec(single('body', 10, 0, 0)), 'error', /not a joint/));
  assert.ok(hasFinding(exportSpec({ name: 'x', animation: { length_s: 1 }, bones: { head: { scale: [{ t: 0, x: 1, y: 1, z: 1 }], rotation: [{ t: 0 }, { t: 1, x: 3 }] } } }), 'error', /scale keyframes/));
  assert.ok(hasFinding(exportSpec(single('head', 10, 0, 0, { rest: { right_arm: [0, 0, 5] } })), 'error', /rest rotation.*not zero/));
  assert.ok(hasFinding(exportSpec({ name: 'r', animation: { length_s: 0.5 }, origins: { root: [0, 5, 0] }, bones: { root: { rotation: [{ t: 0 }, { t: 0.5, y: 10 }] } } }), 'error', /neither the feet.*nor the hip/));
  const m = buildModel(single('right_arm', 10, 0, 0));
  const kf = Object.values(m.animations[0].animators)[0].keyframes[1];
  kf.data_points[0].x = 'Math.sin(q.anim_time)';
  assert.ok(hasFinding(core.convert(m), 'error', /not a number \(Molang/));
  kf.data_points[0].x = '12.5'; // numeric strings are fine
  near(rowValue(core.convert(m).clip, 'shoulder', 'flexion', 'main'), 12.5, 1e-9);
  const dup = single('head', 5, 0, 0); dup.bones.head.rotation.push({ t: 0.5, x: 9 });
  assert.ok(hasFinding(exportSpec(dup), 'error', /two rotation keyframes/));
  assert.ok(hasFinding(exportSpec({ name: 'n', animation: { length_s: 1 }, bones: {} }), 'error', /no rotation or position keyframes/));
  assert.ok(hasFinding(core.convert({ ...buildModel({}), animations: [] }), 'error', /no animation/));
  assert.equal(exportSpec(single('right_arm', 10, 0, 0)).clip.keys.length, 2);
  // a moved pivot is only a warning (the preview differs)
  assert.ok(hasFinding(exportSpec(single('head', 5, 0, 0, { origins: { head: [0, 25, 0] } })), 'warn', /differs from the template/));
});

// ---- the checks: AnimLint's and the four rules ----
test('range: a value past its axis range is an error naming it', () => {
  const r = exportSpec(single('right_arm', 200, 0, 0));
  assert.ok(hasFinding(r, 'error', /shoulder flexion main.*200.*-45\.\.180/));
  assert.equal(errors(exportSpec(single('right_arm', 180, 0, 0))).length, 0, 'the limit itself is legal');
  assert.ok(hasFinding(exportSpec(single('right_shin', 10, 0, 0)), 'error', /knee flexion main.*-10/), 'knee extension past 0');
  const shift = exportSpec({ name: 'p', animation: { length_s: 0.5 }, bones: { root: { position: [{ t: 0 }, { t: 0.5, y: 5 }] } } });
  assert.ok(hasFinding(shift, 'error', /root shift 5.*hitbox/));
});
test('rule hip_flexion_knee: 100 with a straight knee, 130 with the knee bent 30 or more', () => {
  const hipKnee = (hipX, shinX) => exportSpec({ name: 'h', animation: { length_s: 0.5 }, bones: {
    right_leg: { rotation: [{ t: 0 }, { t: 0.5, x: hipX }] }, right_shin: { rotation: [{ t: 0 }, { t: 0.5, x: shinX }] } } });
  assert.ok(hasFinding(hipKnee(110, 0), 'error', /hip_flexion_knee.*110.*100/));
  assert.equal(errors(hipKnee(100, 0)).length, 0);
  assert.equal(errors(hipKnee(120, -40)).length, 0, 'knee 40 allows 130');
  assert.ok(hasFinding(hipKnee(135, -40), 'error', /hip_flexion_knee/));
  assert.ok(hasFinding(hipKnee(120, -20), 'error', /hip_flexion_knee/), 'knee 20 is under 30');
  assert.equal(errors(hipKnee(120, -30)).length, 0, 'exactly 30 counts as bent');
});
test('ellipse rules: waist, wrist, ankle', () => {
  const two = (bone, a, b) => exportSpec({ name: 'e', animation: { length_s: 0.5 }, bones: { [bone]: { rotation: [{ t: 0 }, { t: 0.5, ...a, ...b }] } } });
  assert.ok(hasFinding(two('body_upper', { x: -40 }, { z: -20 }), 'error', /waist_ellipse/), 'flexion 40 and lateral 20: 0.64 + 0.64');
  assert.equal(errors(two('body_upper', { x: -30 }, { z: -10 })).length, 0);
  assert.ok(hasFinding(two('right_hand', { x: -25 }, { z: -55 }), 'error', /wrist_ellipse/));
  // the ankle has no twist, so two euler angles on the foot bone carry a small twist (about x z / 2 radians), dropped with
  // a warning above 2 degrees: test its ellipse on a clip object through checkClip
  const ankle = (dors, inv) => core.checkClip({ format: 1, layer: 'action', mask: 'all', mode: 'set', length: 4, loop: 'none', phase: 'time', keys: [{ t: 0, ease: 'linear', rows: [
    { joint: 'ankle', axis: 'dorsiflexion', side: 'main', deg: dors }, { joint: 'ankle', axis: 'inversion', side: 'main', deg: inv }] }], markers: [] });
  assert.ok(ankle(25, 25).some((f) => f.level === 'error' && /ankle_ellipse/.test(f.text)), '(25/30)^2 + (25/30)^2 = 1.39');
  assert.equal(ankle(20, 15).length, 0);
  assert.ok(ankle(-40, 20).some((f) => /ankle_ellipse/.test(f.text)), 'plantarflexion 40 of 50, eversion 20 of 20 on the other side: (40/50)^2 + (20/30)^2 = 1.08');
  assert.equal(errors(two('right_foot', { x: 6 }, { z: -6 })).length, 0, 'small combined angles pass: the twist is under 0.5 degrees');
  assert.equal(warns(two('right_foot', { x: 6 }, { z: -6 })).length, 0);
  assert.equal(errors(two('right_hand', { x: 10 }, { z: -20 })).length, 0);
});
test('the ankle: a leftover twist is a warning above 2 degrees, never an error; the bends are the swing', () => {
  const pure = exportSpec(single('left_foot', 0, 20, 0)); // a pure turn about the foot's own length
  assert.equal(errors(pure).length, 0);
  assert.ok(hasFinding(pure, 'warn', /foot turns about its own length by -?20 degrees.*ankle has no twist/));
  near(rowValue(pure.clip, 'ankle', 'dorsiflexion', 'off'), 0, 0.0051);
  near(rowValue(pure.clip, 'ankle', 'inversion', 'off'), 0, 0.0051);
  const both = exportSpec(single('right_foot', 25, 0, -10)); // twist about x z / 2 rad = 2.2 degrees
  assert.equal(errors(both).length, 0);
  assert.ok(hasFinding(both, 'warn', /foot turns about its own length by 2\.\d+ degrees/), JSON.stringify(both.findings));
  assert.equal(warns(exportSpec(single('right_foot', 15, 0, -10))).length, 0, 'about 1.3 degrees: under the 2 degree line');
  // the elbow and the knee keep the error
  assert.ok(hasFinding(exportSpec(single('right_shin', 0, 20, 0)), 'error', /knee bends in one plane/));
});
test('AnimLint checks: shoulder pair over 90 in a segment, tell contact, mask', () => {
  const pair = (z, mid) => ({ name: 'p', animation: { length_s: 1 }, bones: { right_arm: { rotation: [{ t: 0 }, ...(mid ? [{ t: 0.25, x: 60, z: 50 }] : []), { t: 1, x: 100, z }] } } });
  assert.ok(hasFinding(exportSpec(pair(100)), 'warn', /flexion and abduction both move more than 90/));
  assert.equal(warns(exportSpec(pair(50))).length, 0);
  assert.equal(warns(exportSpec(pair(100, true))).length, 0, 'a middle key splits the move');
  const tell = (t, name, layer) => single('head', 5, 0, 0, { markers: [{ t, name }], settings: { castle_layer: layer } });
  assert.ok(hasFinding(exportSpec(tell(0.05, 'contact', 'tell')), 'warn', /tell clip: first castlelib:contact marker at t 1/));
  assert.ok(hasFinding(exportSpec(tell(0.075, 'tell_peak', 'tell')), 'warn', /tell_peak/));
  assert.equal(warns(exportSpec(tell(0.1, 'contact', 'tell'))).length, 0);
  assert.equal(warns(exportSpec(tell(0.05, 'contact', 'action'))).length, 0);
  assert.equal(warns(exportSpec(tell(0.05, 'footfall', 'tell'))).length, 0);
});

// ---- the generated files ----
test('build.mjs --check and make_golden.mjs --check pass (table, dist, template and golden are current)', () => {
  const run = (f) => execFileSync(process.execPath, [path.join(ROOT, f), '--check'], { encoding: 'utf8' });
  assert.match(run('build.mjs'), /current/);
  assert.match(run('test/make_golden.mjs'), /current/);
});
test('the table carries the frozen names and every limit from joints.json', () => {
  assert.deepEqual(Object.keys(table.joints), ['neck', 'waist', 'shoulder', 'elbow', 'forearm', 'wrist', 'hip', 'knee', 'ankle', 'root']);
  assert.deepEqual(table.rules.map((r) => r.id), ['hip_flexion_knee', 'waist_ellipse', 'wrist_ellipse', 'ankle_ellipse']);
  assert.equal(table.joints.shoulder.axes.find((a) => a.id === 'flexion').max, 180);
  assert.equal(table.skeleton.find((b) => b.name === 'right_forearm').origin[1], 17.8);
  assert.equal(table.skeleton.find((b) => b.name === 'right_hand').origin[1], 14.5);
  assert.equal(table.skeleton.find((b) => b.name === 'right_shin').origin[1], 6);
  assert.equal(table.skeleton.find((b) => b.name === 'right_foot').origin[1], 2);
  assert.equal(table.skeleton.find((b) => b.name === 'body_upper').origin[1], 18);
});
test('the template: every bone at rest 0, right side at +x, no texture', () => {
  const walk = (g, out) => { out.push(g); for (const c of g.children) if (typeof c === 'object') walk(c, out); return out; };
  const groups = walk(buildModel({}).outliner[0], []);
  assert.equal(groups.length, 16);
  for (const g of groups) assert.deepEqual(g.rotation, [0, 0, 0], g.name);
  assert.ok(groups.find((g) => g.name === 'right_arm').origin[0] > 0);
  assert.ok(groups.find((g) => g.name === 'left_arm').origin[0] < 0);
  assert.equal(buildModel({}).textures.length, 0);
  assert.equal(buildModel({}).meta.model_format, 'free');
});
