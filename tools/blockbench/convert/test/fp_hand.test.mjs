import { test } from 'node:test';
import assert from 'node:assert/strict';
import { convertFpHand, composeOps, decompose, keyMatrix, mul4, translation, rotation } from '../fp_hand.mjs';

const near = (a, b, tol = 1e-6) => a.forEach((v, i) => assert.ok(Math.abs(v - b[i]) < tol, `entry ${i}: ${v} vs ${b[i]}`));

const OPS = [['translate', 0.1, -0.2, 0.3], ['rotate', 'y', 35], ['rotate', 'x', -20], ['translate', 0, 0.05, 0], ['rotate', 'z', 50]];

test('compose, decompose, recompose within 1e-6', () => {
  const m = composeOps(OPS, 'x', []);
  const d = decompose(m);
  const back = keyMatrix(d.pos.map((v) => v * 16), d.rot);
  near(back, m);
});

test('convertFpHand round trip: the emitted key rebuilds the composed matrix', () => {
  const { hand, findings } = convertFpHand({ samples: [{ t: 3, side: 'main', ops: OPS }], relative_to: 'vanilla_arm' });
  assert.equal(findings.length, 0);
  assert.equal(hand[0].side, 'main');
  near(keyMatrix(hand[0].pos_px, hand[0].rot_deg), composeOps(OPS, 'x', []));
});

test('call order matters: each call post-multiplies', () => {
  const a = composeOps([['translate', 1, 0, 0], ['rotate', 'z', 90]], 'x', []);
  const b = composeOps([['rotate', 'z', 90], ['translate', 1, 0, 0]], 'x', []);
  near(a.slice(0, 12).filter((_, i) => i % 4 === 3), [1, 0, 0]); // moved first: position stays
  near(b.slice(0, 12).filter((_, i) => i % 4 === 3), [0, 1, 0]); // rotated first: the translation swings round
});

test('gimbal-near case: y = 90 degrees is exact and warned', () => {
  for (const y of [90, -90]) {
    const ops = [['translate', 0, 0, 0], ['rotate', 'z', 25], ['rotate', 'y', y], ['rotate', 'x', 40]];
    const { hand, findings } = convertFpHand({ samples: [{ t: 0, side: 'main', ops }] }); // right arm: no mirror
    assert.ok(findings.some((f) => f.level === 'warn' && /gimbal/.test(f.text)));
    near(keyMatrix(hand[0].pos_px, hand[0].rot_deg), composeOps(ops, 'x', []));
    assert.equal(hand[0].rot_deg[2], 0);
  }
});

test('relative_to base removes vanilla arm transform (right and left), checked against a hand-built matrix', () => {
  // old code drew from the base frame with: translate(0.56, -0.52, -0.72) (vanilla's own placement), then rotate x 10
  const ops = [['translate', 0.56, -0.52, -0.72], ['rotate', 'x', 10]];
  const r = convertFpHand({ samples: [{ t: 0, side: 'main', ops }], relative_to: 'base', main_arm: 'right' });
  // R * V == old, V = T(0.56, -0.52, -0.72): R is the rotation about the arm origin, no position
  const V = translation(0.56, -0.52, -0.72);
  near(mul4(keyMatrix(r.hand[0].pos_px, r.hand[0].rot_deg), V), composeOps(ops, 'x', []));
  // the same ops for the left hand (i = -1) leave a position of 2 * 0.56 blocks sideways relative to vanilla's left origin
  const l = convertFpHand({ samples: [{ t: 0, side: 'off', ops }], relative_to: 'base', main_arm: 'right' });
  const VL = translation(-0.56, -0.52, -0.72);
  // the key is written for the right arm (mirrored); the game mirrors it back for the left arm: undo it here
  near(mul4(keyMatrix(unmirror(l.hand[0]).pos_px, unmirror(l.hand[0]).rot_deg), VL), composeOps(ops, 'x', []));
  assert.ok(Math.abs(l.hand[0].pos_px[0] + 1.12 * 16) < 1e-4); // mirrored: -1.12 blocks
  // a left main arm swaps which hand is on which side
  const sw = convertFpHand({ samples: [{ t: 0, side: 'main', ops }], relative_to: 'base', main_arm: 'left' });
  near(sw.hand[0].pos_px, l.hand[0].pos_px);
});

// lq-214 P2c: keys are authored for the right arm; a left-arm sample is mirrored (x position, y and z rotation negated)
function unmirror(k) { return { pos_px: [-k.pos_px[0], k.pos_px[1], k.pos_px[2]], rot_deg: [k.rot_deg[0], -k.rot_deg[1], -k.rot_deg[2]] }; }

test('mirror: a left-arm sample is the mirrored right-arm key (x position, y and z rotation negated); a right-arm one is not', () => {
  const ops = [['translate', 0.1, -0.2, 0.3], ['rotate', 'y', 35], ['rotate', 'x', -20], ['rotate', 'z', 50]];
  const right = convertFpHand({ samples: [{ t: 0, side: 'main', ops }], main_arm: 'right' }).hand[0];
  const left = convertFpHand({ samples: [{ t: 0, side: 'off', ops }], main_arm: 'right' }).hand[0];
  near(left.pos_px, [-right.pos_px[0], right.pos_px[1], right.pos_px[2]]);
  near(left.rot_deg, [right.rot_deg[0], -right.rot_deg[1], -right.rot_deg[2]]);
  assert.ok(Math.abs(right.pos_px[0] - 1.6) < 1e-4, 'the right arm is not mirrored');
  // a left-handed player: the main hand is the left arm, the off hand the right
  const lm = convertFpHand({ samples: [{ t: 0, side: 'main', ops }, { t: 1, side: 'off', ops }], main_arm: 'left' }).hand;
  near(lm[0].pos_px, left.pos_px);
  near(lm[1].pos_px, right.pos_px);
  // the mirror of a mirror is the key: unmirror gives back the unmirrored matrix
  near(keyMatrix(unmirror(left).pos_px, unmirror(left).rot_deg), keyMatrix(right.pos_px, right.rot_deg));
});

test('mirror: gimbal case on the left arm stays exact (the key is the mirror image, z written 0)', () => {
  const ops = [['rotate', 'z', 25], ['rotate', 'y', 90], ['rotate', 'x', 40]];
  const r = convertFpHand({ samples: [{ t: 0, side: 'main', ops }] }).hand[0];
  const l = convertFpHand({ samples: [{ t: 0, side: 'off', ops }] }).hand[0];
  near(l.rot_deg, [r.rot_deg[0], -r.rot_deg[1], 0]);
});

test('vanilla_arm leaves the composed matrix alone', () => {
  const { hand } = convertFpHand({ samples: [{ t: 0, side: 'main', ops: [['translate', 0.5, 0, 0]] }], relative_to: 'vanilla_arm' });
  near(hand[0].pos_px, [8, 0, 0]);
  near(hand[0].rot_deg, [0, 0, 0]);
});

test('a scale op is reported, never dropped silently', () => {
  const { hand, findings } = convertFpHand({ samples: [{ t: 2, side: 'main', ops: [['scale', 1.2, 1.2, 1.2], ['translate', 0, 0.1, 0]] }] });
  const f = findings.filter((x) => /SCALE/.test(x.text));
  assert.equal(f.length, 1);
  assert.equal(f[0].level, 'error');
  assert.equal(hand.length, 1);
  near(hand[0].pos_px, [0, 1.6, 0]);
});

test('bad input is reported', () => {
  assert.ok(convertFpHand({ samples: [{ t: 0, side: 'left', ops: [] }] }).findings.some((f) => f.level === 'error'));
  assert.ok(convertFpHand({ relative_to: 'nope', samples: [] }).findings.some((f) => f.level === 'error'));
  assert.ok(rotation('x', 0).length === 16);
});
