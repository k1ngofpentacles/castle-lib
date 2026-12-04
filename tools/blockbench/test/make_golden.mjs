// Builds each fixture's .bbmodel from the template, exports it with the core, checks it against the spec, and writes
//   test/golden/<name>.json         the clip
//   test/golden/<name>.expect.json  ticks and expected values per joint, axis, side (from the SPEC, not from the export)
//   test/golden/<name>.bbmodel      the project (open it in Blockbench to see the fixture animation)
// node test/make_golden.mjs          write
// node test/make_golden.mjs --check  write nothing; exit 1 on drift or on a spec the export does not meet
import fs from 'node:fs';
import path from 'node:path';
import { HERE, core, table, buildModel } from './helpers.mjs';

const FIXTURES = path.join(HERE, 'fixtures');
const GOLDEN = path.join(HERE, 'golden');
const check = process.argv.includes('--check');
const TOL_DEG = 0.01, TOL_PX = 0.001;

// ---- pose probes (lq-343 part P2): the pose Blockbench DRAWS for a keyed bone, from the fixture's own Blockbench angles ----
// Written apart from the converter: no call into core, no decomposition. Blockbench's convention (bb-facts section 1): a bone's
// keyframe rotation is a THREE.Euler in degrees, order ZYX, added to the (zero) rest rotation, about the bone's origin; a
// position keyframe is added in the parent frame. Model space is Blockbench's (y up, the puppet's right at +x); vanilla's is
// (x, y, z) -> (-x, 24 - y, z) for points and (-x, -y, z) for vectors, so a rotation matrix becomes S M S, S = diag(-1, -1, 1).
// The Castle Lib test (CastleLibAnimTests, castlelib_anim_bb_pose_*) compares them with the game's own maths.
const D2R = Math.PI / 180;
const r6 = (v) => { const r = Math.round(v * 1e6) / 1e6; return r === 0 ? 0 : r; };
/** three.js Matrix4.makeRotationFromEuler, order 'ZYX', as a row-major 3x3. */
function threeZYX(xd, yd, zd) {
  const a = Math.cos(xd * D2R), b = Math.sin(xd * D2R), c = Math.cos(yd * D2R), d = Math.sin(yd * D2R), e = Math.cos(zd * D2R), f = Math.sin(zd * D2R);
  const ae = a * e, af = a * f, be = b * e, bf = b * f;
  return [c * e, be * d - af, ae * d + bf, c * f, bf * d + ae, af * d - be, -d, b * c, a * c];
}
const SGN = [-1, -1, 1];
const vanillaRot = (m) => m.map((v, k) => SGN[Math.floor(k / 3)] * SGN[k % 3] * v);
const vanillaPoint = (o) => [-o[0], 24 - o[1], o[2]];
function groupOf(items, name) {
  for (const g of items || []) {
    if (g && typeof g === 'object') { if (g.name === name) return g; const r = groupOf(g.children, name); if (r) return r; }
  }
  return null;
}
const BONE_INFO = { // bone -> the pose check's reading (hinge joints and chain part are the game's names)
  head: { kind: 'pivot', joints: ['neck'], side: 'center' },
  body_upper: { kind: 'hinge', joints: ['waist'], side: 'center', part: 'body', partBone: 'body', hinge: 'waist' },
  root: { kind: 'root', joints: ['root'], side: 'center' },
};
for (const s of ['right', 'left']) {
  Object.assign(BONE_INFO, {
    [s + '_arm']: { kind: 'pivot', joints: ['shoulder'], side: s },
    [s + '_leg']: { kind: 'pivot', joints: ['hip'], side: s },
    [s + '_forearm']: { kind: 'hinge', joints: ['elbow'], side: s, part: s + '_arm', partBone: s + '_arm', hinge: 'elbow' },
    [s + '_hand']: { kind: 'seam', joints: ['wrist', 'forearm'], side: s, part: s + '_arm', partBone: s + '_arm', hinge: 'wrist' },
    [s + '_shin']: { kind: 'hinge', joints: ['knee'], side: s, part: s + '_leg', partBone: s + '_leg', hinge: 'knee' },
    [s + '_foot']: { kind: 'hinge', joints: ['ankle'], side: s, part: s + '_leg', partBone: s + '_leg', hinge: 'ankle', twistDropped: true },
  });
}
const LEG_JOINTS = ['hip', 'knee', 'ankle'];
function clipSide(info, joint, settings) {
  if (info.side === 'center') return 'center';
  if (LEG_JOINTS.includes(joint) && settings.castle_legs === 'lead_trail') return info.side === 'right' ? 'lead' : 'trail';
  if (settings.castle_sides === 'right_left') return info.side;
  return info.side === 'right' ? 'main' : 'off';
}
/** A bone channel at t (seconds): {v, own, ok}. ok is false when the segment is not linear (the clip would ease it). */
function channelAt(list, t) {
  if (!list || !list.length) return { v: [0, 0, 0], own: false, ok: true, axes: 0 };
  const ks = [...list].sort((p, q) => p.t - q.t);
  const val = (k) => [k.x ?? 0, k.y ?? 0, k.z ?? 0];
  const exact = ks.find((k) => k.t === t);
  if (exact) return { v: val(exact), own: true, ok: true, axes: 1 };
  if (t < ks[0].t) return { v: val(ks[0]), own: false, ok: true, axes: 1 };
  if (t > ks[ks.length - 1].t) return { v: val(ks[ks.length - 1]), own: false, ok: true, axes: 1 };
  let i = 0;
  while (ks[i + 1].t < t) i++;
  const a = ks[i], b = ks[i + 1], u = (t - a.t) / (b.t - a.t);
  const va = val(a), vb = val(b);
  const linear = (a.interpolation || 'linear') === 'linear' && (b.interpolation || 'linear') !== 'step' && (a.castle_ease === undefined || a.castle_ease === 'auto');
  let axes = 0;
  for (let c = 0; c < 3; c++) if (va[c] !== 0 || vb[c] !== 0) axes++;
  return { v: va.map((x, c) => x + (vb[c] - x) * u), own: false, ok: linear, axes };
}
const tickOf = (t) => Math.round(t * 20 * 1000) / 1000;
function poseProbes(spec, model) {
  const out = [];
  const settings = spec.settings || {};
  for (const [bone, chans] of Object.entries(spec.bones || {})) {
    const info = BONE_INFO[bone];
    if (!info) continue;
    const rot = chans.rotation, pos = chans.position;
    const times = new Set((rot || []).map((k) => k.t));
    if (info.kind === 'root') for (const k of pos || []) times.add(k.t);
    const group = groupOf(model.outliner, bone);
    const partGroup = info.partBone ? groupOf(model.outliner, info.partBone) : null;
    for (const t of [...times].sort((a, b) => a - b)) {
      const r = channelAt(rot, t), p = channelAt(pos, t);
      if (!r.ok || !p.ok) continue;
      if (!r.own && r.axes > 1) continue; // an interpolated combined angle: euler and anatomical interpolation differ (README, preview differences)
      const probe = {
        t: tickOf(t), bone, kind: info.kind, side: info.side, part: info.part || null, hinge_joint: info.hinge || null,
        joints: info.joints.map((j) => ({ joint: j, clip_side: clipSide(info, j, settings) })),
        rot: vanillaRot(threeZYX(...r.v)).map(r6),
        pivot: vanillaPoint(group.origin).map(r6),
      };
      if (partGroup) probe.part_pivot = vanillaPoint(partGroup.origin).map(r6);
      if (info.twistDropped) probe.twist_dropped = true;
      if (info.kind === 'root') {
        probe.shift = [-p.v[0], -p.v[1], p.v[2]].map(r6); // a vector: (-x, -y, z)
        probe.hip = Math.abs(group.origin[1] - 12) < 0.01;
      }
      out.push(probe);
    }
  }
  out.sort((a, b) => a.t - b.t || a.bone.localeCompare(b.bone));
  return out;
}

const px = (joint, axis) => table.joints[joint].axes.find((a) => a.id === axis).unit === 'px';
const problems = [];
const outputs = [];

for (const file of fs.readdirSync(FIXTURES).filter((f) => f.endsWith('.spec.json')).sort()) {
  const spec = JSON.parse(fs.readFileSync(path.join(FIXTURES, file), 'utf8'));
  const name = spec.name;
  const model = buildModel(spec);
  const res = core.convert(model);
  const bad = (m) => problems.push(`${name}: ${m}`);
  for (const f of res.findings) bad(`finding ${f.level} ${f.where}: ${f.text}`);
  if (!res.clip) { bad('no clip'); continue; }
  const exp = spec.expect;
  if (res.clip.length !== exp.length) bad(`length ${res.clip.length}, spec ${exp.length}`);
  if (res.clip.mask !== exp.mask) bad(`mask ${res.clip.mask}, spec ${exp.mask}`);
  if (JSON.stringify(res.clip.markers) !== JSON.stringify(exp.markers)) bad(`markers ${JSON.stringify(res.clip.markers)}, spec ${JSON.stringify(exp.markers)}`);

  const samples = [];
  const add = (t, id, value) => {
    const [joint, axis, side] = id.split('.');
    samples.push({ t, joint, axis, side, value, px: px(joint, axis) });
  };
  for (const [tick, rows] of Object.entries(exp.keys)) for (const [id, v] of Object.entries(rows)) add(Number(tick), id, v);
  for (const e of exp.extra) add(e.t, e.id, e.value);
  samples.sort((a, b) => a.t - b.t || (a.joint + a.axis + a.side).localeCompare(b.joint + b.axis + b.side));
  for (const s of samples) {
    const got = core.sampleClip(res.clip, s.joint, s.axis, s.side, s.t);
    const tol = s.px ? TOL_PX : TOL_DEG;
    if (got === undefined) bad(`no channel ${s.joint}.${s.axis}.${s.side}`);
    else if (Math.abs(got - s.value) > tol) bad(`${s.joint}.${s.axis}.${s.side} at ${s.t}: export ${got}, spec ${s.value}`);
  }
  outputs.push([path.join(GOLDEN, name + '.pose.json'), JSON.stringify({ name, probes: poseProbes(spec, model) }, null, 2) + '\n']);
  outputs.push([path.join(GOLDEN, name + '.json'), res.text]);
  outputs.push([path.join(GOLDEN, name + '.expect.json'), JSON.stringify({ samples }, null, 2) + '\n']);
  outputs.push([path.join(GOLDEN, name + '.bbmodel'), JSON.stringify(model, null, 2) + '\n']);
}

// the negative fixture: strike_main with the main shoulder pushed past its range (flexion 200 at t 0, max 180). The Java
// test lints the same clip with AnimLint and compares it with the finding the core reports here.
{
  const clip = JSON.parse(outputs.find(([f]) => f.endsWith('strike_main.json'))[1]);
  clip.keys[0].rows.find((r) => r.joint === 'shoulder' && r.axis === 'flexion' && r.side === 'main').deg = 200;
  const findings = core.checkClip(clip);
  if (findings.length !== 1 || findings[0].level !== 'error') problems.push('neg_range: expected exactly one error, got ' + JSON.stringify(findings));
  outputs.push([path.join(GOLDEN, 'neg_range.json'), JSON.stringify(clip, null, 2) + '\n']);
  outputs.push([path.join(GOLDEN, 'neg_range.findings.json'), JSON.stringify({ findings }, null, 2) + '\n']);
}

if (problems.length) {
  console.error('make_golden: the fixtures do not meet their specs:\n  ' + problems.join('\n  '));
  process.exit(1);
}
const stale = [];
for (const [file, text] of outputs) {
  let cur = null;
  try { cur = fs.readFileSync(file, 'utf8'); } catch { /* missing */ }
  if (check) { if (cur !== text) stale.push(path.basename(file)); continue; }
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, text);
  console.log('wrote golden/' + path.basename(file));
}
if (check) {
  if (stale.length) { console.error('make_golden --check: stale: ' + stale.join(', ')); process.exit(1); }
  console.log(`make_golden --check: ${outputs.length} golden files are current`);
}
