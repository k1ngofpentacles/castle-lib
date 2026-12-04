// Old first-person pose-stack calls to Castle Lib first_person.hand keys (lq-214 P5). MIT, original code.
// Keys are authored for the RIGHT arm (Castle Lib lq-214 P2c): a sample on the left arm is written mirrored (x position and y and z
// rotation negated); the game mirrors a key back for the left arm (a left-hander's main hand, a right-hander's off hand).
// Module: import { convertFpHand } from './fp_hand.mjs'.  CLI: node fp_hand.mjs in.json > out.json
// (hand keys array on stdout; findings on stderr; exit 1 on an error).
//
// Vanilla's own arm transform for an item hand (decompiled 1.21.1, ItemInHandRenderer.applyItemArmTransform, :320-323):
//   int i = arm == RIGHT ? 1 : -1;  poseStack.translate(i * 0.56F, -0.52F + equip * -0.6F, -0.72F);
// With no equip animation (equip = 0) that is the pure translation (i * 0.56, -0.52, -0.72). There is no swing term in it
// (the swing is applyItemArmAttackTransform, :310, a separate call this tool does not remove).
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const D2R = Math.PI / 180, R2D = 180 / Math.PI;
export const VANILLA_ARM = { x: 0.56, y: -0.52, z: -0.72 }; // times i (+1 right, -1 left) on x only

const r6 = (v) => { const r = Math.round(v * 1e6) / 1e6; return r === 0 ? 0 : r; };
const ident = () => [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1]; // row-major 4x4
export const mul4 = (a, b) => {
  const o = new Array(16).fill(0);
  for (let i = 0; i < 4; i++) for (let j = 0; j < 4; j++) for (let k = 0; k < 4; k++) o[i * 4 + j] += a[i * 4 + k] * b[k * 4 + j];
  return o;
};
export const translation = (x, y, z) => { const m = ident(); m[3] = x; m[7] = y; m[11] = z; return m; };
export function rotation(axis, deg) {
  const c = Math.cos(deg * D2R), s = Math.sin(deg * D2R), m = ident();
  if (axis === 'x') { m[5] = c; m[6] = -s; m[9] = s; m[10] = c; }
  else if (axis === 'y') { m[0] = c; m[2] = s; m[8] = -s; m[10] = c; }
  else { m[0] = c; m[1] = -s; m[4] = s; m[5] = c; }
  return m;
}

/** M = T(pos) * Rz(z) * Ry(y) * Rx(x) -> {pos (blocks), rot (degrees)}; the y = +-90 gimbal case sets z to 0. */
export function decompose(m) {
  const pos = [m[3], m[7], m[11]];
  const sy = Math.max(-1, Math.min(1, -m[8]));
  const y = Math.asin(sy);
  let x, z;
  if (Math.abs(sy) > 1 - 1e-9) { z = 0; x = Math.atan2(-m[6], m[5]); }
  else { x = Math.atan2(m[9], m[10]); z = Math.atan2(m[4], m[0]); }
  return { pos, rot: [x * R2D, y * R2D, z * R2D] };
}
/** The left-arm mirror rule (Castle Lib, lq-214 P2c), in place on a decomposed key: x position and y and z rotation negated. */
export function mirrorLeft(d) {
  d.pos[0] = -d.pos[0];
  d.rot[1] = -d.rot[1];
  d.rot[2] = -d.rot[2];
  return d;
}
/** The matrix a key means: T(pos_px / 16) * Rz(z) * Ry(y) * Rx(x). */
export const keyMatrix = (posPx, rotDeg) => mul4(translation(posPx[0] / 16, posPx[1] / 16, posPx[2] / 16),
  mul4(rotation('z', rotDeg[2]), mul4(rotation('y', rotDeg[1]), rotation('x', rotDeg[0]))));

/** Compose a sample's ops in call order (each call post-multiplies the pose stack). Scale ops are skipped and reported. */
export function composeOps(ops, where, findings) {
  let m = ident();
  for (const op of ops || []) {
    if (op[0] === 'translate') m = mul4(m, translation(op[1], op[2], op[3]));
    else if (op[0] === 'rotate') {
      if (!['x', 'y', 'z'].includes(op[1])) { findings.push({ level: 'error', where, text: `rotate axis "${op[1]}": use x, y or z` }); continue; }
      m = mul4(m, rotation(op[1], op[2]));
    } else if (op[0] === 'scale') {
      findings.push({ level: 'error', where, text: `SCALE ${JSON.stringify(op.slice(1))} cannot be expressed by first_person.hand (position and rotation only): left out of the key; the module needs a look decision` });
    } else findings.push({ level: 'error', where, text: `unknown op "${op[0]}"` });
  }
  return m;
}

/**
 * @param {object} input {samples:[{t, side:"main"|"off", ops:[...]}], relative_to:"base"|"vanilla_arm", main_arm:"right"|"left", ease}
 * @returns {{hand: object[], findings: object[]}}
 */
export function convertFpHand(input) {
  const findings = [];
  const rel = input.relative_to || 'vanilla_arm';
  const mainArm = input.main_arm || 'right';
  const ease = input.ease || 'smooth';
  if (!['base', 'vanilla_arm'].includes(rel)) return { hand: [], findings: [{ level: 'error', where: 'input', text: `relative_to is "${rel}": use base or vanilla_arm` }] };
  const hand = [];
  for (const s of [...(input.samples || [])].sort((a, b) => a.t - b.t)) {
    const where = `t ${s.t} ${s.side}`;
    if (!['main', 'off'].includes(s.side)) { findings.push({ level: 'error', where, text: 'side must be main or off' }); continue; }
    let m = composeOps(s.ops, where, findings);
    if (rel === 'base') {
      const arm = (s.side === 'main') === (mainArm === 'right') ? 1 : -1; // vanilla's i for this hand
      // old = R * V  with V = T(i*0.56, -0.52, -0.72): R = old * V^-1
      m = mul4(m, translation(-arm * VANILLA_ARM.x, -VANILLA_ARM.y, -VANILLA_ARM.z));
    }
    const d = decompose(m);
    // lq-214 P2c: keys are authored for the RIGHT arm; a sample on the left arm is mirrored (x position, y and z rotation negated),
    // the game mirrors it back for the left arm
    if ((s.side === 'main') !== (mainArm === 'right')) mirrorLeft(d);
    if (Math.abs(Math.abs(d.rot[1]) - 90) < 1e-4) findings.push({ level: 'warn', where, text: 'rotation y is 90 degrees (gimbal): x and z are not unique, z is written as 0; the matrix is exact' });
    hand.push({ t: s.t, ease, side: s.side, pos_px: d.pos.map((v) => r6(v * 16)), rot_deg: d.rot.map(r6) });
  }
  return { hand, findings };
}

const formatFinding = (f) => `${f.level.toUpperCase()} ${f.where}: ${f.text}`;

function main(argv) {
  if (!argv[2]) { process.stderr.write('usage: node fp_hand.mjs in.json > out.json\n'); return 2; }
  const { hand, findings } = convertFpHand(JSON.parse(readFileSync(argv[2], 'utf8')));
  process.stdout.write(JSON.stringify(hand, null, 2) + '\n');
  for (const f of findings) process.stderr.write(formatFinding(f) + '\n');
  return findings.some((f) => f.level === 'error') ? 1 : 0;
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) process.exitCode = main(process.argv);
