// Old vanilla part angles to Castle Lib clip rows, by numbers (lq-214 P5). MIT, original code.
// Module: import { convertVanillaRows } from './vanilla_rows.mjs'.  CLI: node vanilla_rows.mjs in.json > out.json
// (keys array on stdout; findings, one per line, on stderr; exit 1 when a finding is an error).
import { createRequire } from 'node:module';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const require = createRequire(import.meta.url);
const T = require('../src/joints_table.js');
const core = require('../src/clip_core.js');

const R2D = 180 / Math.PI;
const FLIP = new Set(T.mirror_flip);
const PIVOT_CHANNELS = ['xRot', 'yRot', 'zRot'];
const r6 = (v) => { const r = Math.round(v * 1e6) / 1e6; return r === 0 ? 0 : r; };

// vanilla part -> {joint, side (right|left|null), kind}
export const PARTS = {
  rightArm: { joint: 'shoulder', side: 'right', kind: 'pivot' },
  leftArm: { joint: 'shoulder', side: 'left', kind: 'pivot' },
  rightLeg: { joint: 'hip', side: 'right', kind: 'pivot' },
  leftLeg: { joint: 'hip', side: 'left', kind: 'pivot' },
  head: { joint: 'neck', side: null, kind: 'pivot' },
  body: { joint: 'waist', side: null, kind: 'body' },
};
const PART_ORDER = ['head', 'body', 'rightArm', 'leftArm', 'rightLeg', 'leftLeg'];
// the waist's three channels take body xRot, zRot, yRot as they stand (approximation, see README)
const BODY_CHANNELS = { xRot: 'bend_x', zRot: 'bend_z', yRot: 'twist' };

const axisOf = (joint, channel) => T.joints[joint].axes.find((a) => a.channel === channel);

function sideLabel(side, mainArm, sides) {
  if (!side) return null;
  if (sides === 'right_left') return side;
  return side === mainArm ? 'main' : 'off';
}

/** One part's three vanilla angles (degrees) to its rows' [{joint, axis, side, deg}] with the unrounded deg values. */
function rowsForPart(part, angles, mainArm, sides) {
  const info = PARTS[part];
  const out = [];
  const chans = info.kind === 'body'
    ? [['xRot', angles[0]], ['zRot', angles[2]], ['yRot', angles[1]]].map(([c, v]) => [BODY_CHANNELS[c], v])
    : PIVOT_CHANNELS.map((c, i) => [c, angles[i]]);
  for (const [channel, vanilla] of chans) {
    const ax = axisOf(info.joint, channel);
    if (!ax) continue;
    const v = info.side === 'left' && FLIP.has(channel) ? -vanilla : vanilla; // exactly as the game reads it back
    const row = { joint: info.joint, axis: ax.id };
    const side = sideLabel(info.side, mainArm, sides);
    if (side) row.side = side;
    row.deg = v / ax.sign;
    out.push(row);
  }
  return out;
}

/**
 * @param {object} input {samples:[{t, parts:{rightArm:[x,y,z],...}}], units, main_arm, sides, ease}
 * @returns {{keys: object[], findings: {level, where, text}[]}}
 */
export function convertVanillaRows(input) {
  const findings = [];
  const units = input.units || 'rad';
  const mainArm = input.main_arm || 'right';
  const sides = input.sides || 'main_off';
  const ease = input.ease || 'smooth';
  if (!['rad', 'deg'].includes(units)) findings.push({ level: 'error', where: 'input', text: `units is "${units}": use rad or deg` });
  if (!['right', 'left'].includes(mainArm)) findings.push({ level: 'error', where: 'input', text: `main_arm is "${mainArm}": use right or left` });
  if (!['main_off', 'right_left'].includes(sides)) findings.push({ level: 'error', where: 'input', text: `sides is "${sides}": use main_off or right_left` });
  if (findings.length) return { keys: [], findings };
  const k = units === 'rad' ? R2D : 1;
  const samples = [...(input.samples || [])].sort((a, b) => a.t - b.t);

  // a channel that is zero at every sample writes no row; one that moves keeps its zeros (a missing key would blend through)
  const perKey = samples.map((s) => {
    const rows = [];
    for (const part of PART_ORDER) {
      const a = s.parts && s.parts[part];
      if (!a) continue;
      if (!Array.isArray(a) || a.length !== 3 || a.some((n) => typeof n !== 'number' || Number.isNaN(n))) {
        findings.push({ level: 'error', where: part, text: `at t ${s.t} the part needs [x, y, z] numbers` });
        continue;
      }
      rows.push(...rowsForPart(part, a.map((n) => n * k), mainArm, sides));
    }
    return rows;
  });
  const id = (r) => `${r.joint}|${r.axis}|${r.side || ''}`;
  const live = new Set();
  perKey.forEach((rows) => rows.forEach((r) => { if (Math.abs(r.deg) > 1e-9) live.add(id(r)); }));
  const keys = samples.map((s, i) => ({
    t: s.t, ease,
    rows: perKey[i].filter((r) => live.has(id(r))).map((r) => ({ ...r, deg: r6(r.deg) })),
  }));

  if (samples.some((s) => s.parts && s.parts.body)) {
    findings.push({
      level: 'approximate', where: 'body',
      text: 'APPROXIMATE: vanilla turns the whole torso about the neck; Castle Lib bends at the waist and the arms follow the trunk. '
        + 'body yRot is written as waist rotation, xRot as flexion, zRot as lateral bend. Drop any code that moved the arms x/z to follow the old body turn.',
    });
  }
  if (keys.length) {
    const length = keys[keys.length - 1].t;
    const clip = { loop: 'once', length, layer: 'action', mask: 'all', markers: [], keys };
    for (const f of core.checkClip(clip)) findings.push(f);
  }
  return { keys, findings };
}

const formatFinding = (f) => (f.level === 'approximate' ? f.text : `${f.level.toUpperCase()} ${f.where}: ${f.text}`);

function main(argv) {
  if (!argv[2]) { process.stderr.write('usage: node vanilla_rows.mjs in.json > out.json\n'); return 2; }
  const { keys, findings } = convertVanillaRows(JSON.parse(readFileSync(argv[2], 'utf8')));
  process.stdout.write(JSON.stringify(keys, null, 2) + '\n');
  for (const f of findings) process.stderr.write(formatFinding(f) + '\n');
  return findings.some((f) => f.level === 'error') ? 1 : 0;
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) process.exitCode = main(process.argv);
