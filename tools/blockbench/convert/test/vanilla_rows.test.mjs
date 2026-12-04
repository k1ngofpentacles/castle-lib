import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { convertVanillaRows } from '../vanilla_rows.mjs';

const require = createRequire(import.meta.url);
const T = require('../../src/joints_table.js');
const { _math } = require('../../src/clip_core.js');
const { vanillaMatrix, mul, rx, ry, rz } = _math;
const D2R = Math.PI / 180;
const FLIP = new Set(T.mirror_flip);

const near = (a, b, tol = 1e-6) => a.forEach((v, i) => assert.ok(Math.abs(v - b[i]) < tol, `entry ${i}: ${v} vs ${b[i]}`));
// the matrix vanilla builds from its own angles (radians): Rz Ry Rx
const direct = (x, y, z) => mul(rz(z), mul(ry(y), rx(x)));

/** Read rows back the way the game does and rebuild the part matrix through the plugin's vanillaMatrix. */
function rebuild(rows, joint, side) {
  const ch = { xRot: 0, yRot: 0, zRot: 0 };
  for (const r of rows.filter((r) => r.joint === joint && (r.side || null) === side)) {
    const ax = T.joints[joint].axes.find((a) => a.id === r.axis);
    let v = r.deg * ax.sign;
    ch[ax.channel] = v; // flip handled by the caller
  }
  return ch;
}
function matrixOf(rows, joint, side, isLeft) {
  const ch = rebuild(rows, joint, side);
  for (const c of Object.keys(ch)) if (isLeft && FLIP.has(c)) ch[c] = -ch[c];
  return vanillaMatrix(-ch.xRot, -ch.yRot, ch.zRot); // Blockbench euler = (-xRot, -yRot, zRot)
}

const ANGLES = { x: [0.4, 0, 0], y: [0, 0.5, 0], z: [0, 0, 0.3] };
const PARTS = [['rightArm', 'shoulder', false], ['leftArm', 'shoulder', true], ['rightLeg', 'hip', false], ['leftLeg', 'hip', true]];

for (const mainArm of ['right', 'left']) {
  for (const [part, joint, isLeft] of PARTS) {
    for (const axis of ['x', 'y', 'z']) {
      test(`${part} ${axis} alone, main arm ${mainArm}: rows rebuild the vanilla matrix`, () => {
        const a = ANGLES[axis];
        const { keys, findings } = convertVanillaRows({ samples: [{ t: 0, parts: { [part]: a } }, { t: 10, parts: { [part]: [0, 0, 0] } }], main_arm: mainArm });
        assert.equal(findings.filter((f) => f.level === 'error').length, 0, JSON.stringify(findings));
        const side = (isLeft ? 'left' : 'right') === mainArm ? 'main' : 'off';
        near(matrixOf(keys[0].rows, joint, side, isLeft), direct(...a));
        assert.ok(keys[0].rows.every((r) => r.side === side));
        near(matrixOf(keys[1].rows, joint, side, isLeft), direct(0, 0, 0));
      });
    }
  }
}

test('right_left sides keep the part side names', () => {
  const { keys } = convertVanillaRows({ samples: [{ t: 0, parts: { leftArm: [0.5, 0, 0] } }], sides: 'right_left', main_arm: 'left' });
  assert.deepEqual([...new Set(keys[0].rows.map((r) => r.side))], ['left']);
});

test('head maps to the unsided neck', () => {
  const { keys } = convertVanillaRows({ samples: [{ t: 0, parts: { head: [0.2, 0.4, 0.1] } }] });
  assert.ok(keys[0].rows.every((r) => r.joint === 'neck' && r.side === undefined));
  near(matrixOf(keys[0].rows, 'neck', null, false), direct(0.2, 0.4, 0.1));
});

test('combined three-axis shoulder, both sides', () => {
  const a = [0.7, -0.4, 0.5];
  const { keys, findings } = convertVanillaRows({ samples: [{ t: 0, parts: { rightArm: a, leftArm: a } }] });
  assert.equal(findings.filter((f) => f.level === 'error').length, 0, JSON.stringify(findings));
  near(matrixOf(keys[0].rows, 'shoulder', 'main', false), direct(...a));
  // the left part reads its flip channels negated: the game sees the same vanilla numbers when it negates them back
  near(matrixOf(keys[0].rows, 'shoulder', 'off', true), direct(...a));
  const left = keys[0].rows.filter((r) => r.side === 'off'), right = keys[0].rows.filter((r) => r.side === 'main');
  const val = (rows, id) => rows.find((r) => r.axis === id).deg;
  assert.ok(Math.abs(val(left, 'abduction') + val(right, 'abduction')) < 1e-9, 'zRot flips on the left');
  assert.ok(Math.abs(val(left, 'internal_rotation') + val(right, 'internal_rotation')) < 1e-9, 'yRot flips on the left');
  assert.ok(Math.abs(val(left, 'flexion') - val(right, 'flexion')) < 1e-9, 'xRot does not flip');
});

test('degrees input equals radians input', () => {
  const rad = convertVanillaRows({ samples: [{ t: 0, parts: { rightArm: [0.5, 0.2, 0.1] } }] });
  const deg = convertVanillaRows({ units: 'deg', samples: [{ t: 0, parts: { rightArm: [0.5 / D2R, 0.2 / D2R, 0.1 / D2R] } }] });
  assert.deepEqual(rad.keys, deg.keys);
});

test('a value outside the joint range is reported and never clamped', () => {
  const ok = convertVanillaRows({ samples: [{ t: 0, parts: { rightArm: [-3.0, 0, 0] } }] }); // xRot -171.9 deg: flexion +171.9, in range
  assert.equal(ok.findings.filter((x) => /outside/.test(x.text)).length, 0);
  const over = convertVanillaRows({ samples: [{ t: 0, parts: { rightArm: [3.5, 0, 0] } }] }); // xRot +200.5: flexion -200.5, under min -45
  assert.ok(Math.abs(over.keys[0].rows.find((r) => r.axis === 'flexion').deg + 3.5 / D2R) < 1e-4, 'written as is, not clamped');
  const f = over.findings.filter((x) => x.level === 'error' && /outside the table's range/.test(x.text));
  assert.equal(f.length, 1, JSON.stringify(over.findings));
  assert.ok(/shoulder flexion main/.test(f[0].where));
});

test('body is flagged APPROXIMATE once and maps to the waist', () => {
  const { keys, findings } = convertVanillaRows({ samples: [{ t: 0, parts: { body: [0.1, 0.3, 0.05] } }, { t: 5, parts: { body: [0, 0, 0] } }] });
  const flagged = findings.filter((f) => /^APPROXIMATE/.test(f.text));
  assert.equal(flagged.length, 1);
  assert.deepEqual(keys[0].rows.map((r) => r.axis).sort(), ['flexion', 'lateral_flexion_right', 'rotation_right']);
  assert.ok(keys[0].rows.every((r) => r.joint === 'waist'));
  const twist = keys[0].rows.find((r) => r.axis === 'rotation_right').deg;
  assert.ok(Math.abs(twist - 0.3 / D2R) < 1e-4);
});

test('a channel zero at every sample writes no row; a moving one keeps its zero key', () => {
  const { keys } = convertVanillaRows({ samples: [{ t: 0, parts: { rightArm: [0.5, 0, 0] } }, { t: 4, parts: { rightArm: [0, 0, 0] } }] });
  assert.deepEqual(keys[0].rows.map((r) => r.axis), ['flexion']);
  assert.deepEqual(keys[1].rows.map((r) => [r.axis, r.deg]), [['flexion', 0]]);
});

test('a bad part value is an error', () => {
  const { findings } = convertVanillaRows({ samples: [{ t: 0, parts: { rightArm: [1, 2] } }] });
  assert.ok(findings.some((f) => f.level === 'error'));
});
