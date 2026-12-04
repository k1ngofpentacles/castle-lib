// Castle Lib Blockbench tools: the generator. MIT, original code (no Blockbench code).
//
//   node build.mjs           writes src/joints_table.js, dist/castle_clip_export.js, template/castle_puppet.bbmodel
//   node build.mjs --check   writes nothing; exits 1 when one of them is stale against joints.json or the sources
//
// Everything numeric comes from joints.json (hinge heights, ranges, signs, rules). The vanilla pivots and box widths are
// the constants VANILLA below, each with its source line in vanilla HumanoidModel.createMesh (mc:HumanoidModel.createMesh).
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const JOINTS = path.resolve(HERE, '../../src/main/resources/assets/castlelib/rig/joints.json');
const OUT_TABLE = path.join(HERE, 'src', 'joints_table.js');
const OUT_DIST = path.join(HERE, 'dist', 'castle_clip_export.js');
const OUT_TEMPLATE = path.join(HERE, 'template', 'castle_puppet.bbmodel');
const SRC_FILES = ['joints_table.js', 'clip_core.js', 'plugin.js'];

// vanilla model space (y down, origin at the neck, feet at y 24), from HumanoidModel.createMesh (HumanoidModel.java:62-101)
const VANILLA = {
  feetY: 24,                         // the model's feet (RigRootMath FEET_Y_PX 24)
  head: { box: [-4, -8, -4, 8, 8, 8] },                     // :67
  body: { box: [-4, 0, -2, 8, 12, 4] },                     // :77
  arm: { pivotX: 5, pivotY: 2, rightBoxX: -3, leftBoxX: -1, z: -2, w: 4, d: 4 },  // pivots :83, :88; boxes :82, :87
  leg: { pivotX: 1.9, pivotY: 12, boxX: -2, z: -2, w: 4, d: 4 },                  // pivots :93, :98; boxes :92, :97
};
const COLOR = { center: 0, right: 3, left: 6 }; // Blockbench cube palette index: the right side apart from the left

function uuid(name) {
  const h = crypto.createHash('md5').update('castle_puppet:' + name).digest('hex');
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20, 32)}`;
}
const r4 = (v) => Math.round(v * 10000) / 10000;
// vanilla (x, y) to the Blockbench frame (y up, the puppet's right at +x): bb = (-x, 24 - y, z)
const bbPoint = (vx, vy, vz) => [r4(-vx), r4(VANILLA.feetY - vy), r4(vz)];

export function loadJoints() {
  return JSON.parse(fs.readFileSync(JOINTS, 'utf8'));
}

// ---- the skeleton: bones, parents, pivots in the Blockbench frame ----
export function skeleton(j) {
  const hinge = (id) => j.joints[id].hinge_px;
  const waist = hinge('waist'), elbow = hinge('elbow'), wrist = hinge('wrist'), knee = hinge('knee'), ankle = hinge('ankle');
  const bones = [];
  const add = (name, parent, vx, vy, side) => bones.push({ name, parent, origin: bbPoint(vx, vy, 0), side });
  add('root', null, 0, VANILLA.feetY, 'center');
  add('body', 'root', 0, 0, 'center');
  add('body_upper', 'body', 0, waist, 'center');
  add('head', 'body_upper', 0, 0, 'center');
  for (const side of ['right', 'left']) {
    const ax = side === 'right' ? -VANILLA.arm.pivotX : VANILLA.arm.pivotX; // vanilla: the right arm sits at -x
    const ay = VANILLA.arm.pivotY;
    add(`${side}_arm`, 'body_upper', ax, ay, side);
    // the elbow and wrist turn about the arm cube's centre line (RigChain centreX), 1 px outward of the shoulder pivot
    // (found by the pose check, lq-343 P2: the first template had them at the shoulder's x)
    const cx = ax + (side === 'right' ? VANILLA.arm.rightBoxX : VANILLA.arm.leftBoxX) + VANILLA.arm.w / 2;
    add(`${side}_forearm`, `${side}_arm`, cx, ay + elbow, side);
    add(`${side}_hand`, `${side}_forearm`, cx, ay + wrist, side);
  }
  for (const side of ['right', 'left']) {
    const lx = side === 'right' ? -VANILLA.leg.pivotX : VANILLA.leg.pivotX;
    const ly = VANILLA.leg.pivotY;
    add(`${side}_leg`, 'root', lx, ly, side);
    add(`${side}_shin`, `${side}_leg`, lx, ly + knee, side);
    add(`${side}_foot`, `${side}_shin`, lx, ly + ankle, side);
  }
  return bones;
}

// ---- the table the converter reads ----
export function tableSource(j) {
  const joints = {};
  for (const [id, jt] of Object.entries(j.joints)) {
    joints[id] = {
      kind: jt.kind,
      sided: !!(jt.parts && jt.parts.right),
      hinge_px: jt.hinge_px ?? null,
      seam: !!jt.seam,
      twist_hinge: jt.twist_hinge ?? null,
      axes: jt.axes.map((a) => ({
        id: a.id, channel: a.channel, sign: a.sign, min: a.min, max: a.max, unit: a.unit ?? 'deg',
      })),
    };
  }
  const rules = j.rules.map((r) => {
    const o = { id: r.id, type: r.type };
    if (r.type === 'coupled_limit') {
      o.when = r.when; o.then = r.then; o.else = r.else; o.same_side = !!r.same_side;
    } else {
      o.joint = r.joint; o.axes = r.axes; o.limit_by_sign = !!r.limit_by_sign;
    }
    return o;
  });
  const table = {
    source: 'joints.json version ' + j.version,
    mirror_flip: j.conventions.mirror_flip,
    joints, rules,
    skeleton: skeleton(j).map((b) => ({ name: b.name, parent: b.parent, origin: b.origin, side: b.side })),
  };
  return '// GENERATED by build.mjs from assets/castlelib/rig/joints.json. Never edit by hand: change joints.json or build.mjs.\n'
    + "'use strict';\nmodule.exports = " + JSON.stringify(table, null, 2) + ';\n';
}

// ---- the template ----
function box(vx, vy, vz, w, h, d) { // a vanilla box (absolute corner and size) as bb from/to
  const a = bbPoint(vx + w, vy + h, vz), b = bbPoint(vx, vy, vz + d);
  return { from: [a[0], a[1], a[2]], to: [b[0], b[1], b[2]] };
}
function cube(name, bone, color, b) {
  const face = () => ({ uv: [0, 0, 0, 0], texture: null });
  return {
    name, box_uv: false, rescale: false, locked: false, light_emission: 0, render_order: 'default',
    allow_mirror_modeling: true, from: b.from, to: b.to, autouv: 0, color,
    origin: bone.origin, uv_offset: [0, 0],
    faces: { north: face(), east: face(), south: face(), west: face(), up: face(), down: face() },
    type: 'cube', uuid: uuid('cube:' + name),
  };
}

export function templateSource(j) {
  const bones = skeleton(j);
  const byName = Object.fromEntries(bones.map((b) => [b.name, b]));
  const elements = [];
  const owned = {}; // bone name -> element uuids
  const put = (boneName, cubeName, color, b) => {
    const e = cube(cubeName, byName[boneName], color, b);
    elements.push(e);
    (owned[boneName] ??= []).push(e.uuid);
  };
  const cy = (limb) => j.cubes[limb].y; // [top, bottom] relative to the part pivot (joints.json cubes)
  const waist = j.joints.waist.hinge_px, elbow = j.joints.elbow.hinge_px, wrist = j.joints.wrist.hinge_px;
  const knee = j.joints.knee.hinge_px, ankle = j.joints.ankle.hinge_px;

  put('head', 'head', COLOR.center, box(...VANILLA.head.box));
  const [bx, by, bz, bw, bh, bd] = VANILLA.body.box;
  put('body', 'body_lower', COLOR.center, box(bx, by + waist, bz, bw, bh - waist, bd));
  put('body_upper', 'body_upper', COLOR.center, box(bx, by, bz, bw, waist, bd));
  for (const side of ['right', 'left']) {
    const A = VANILLA.arm, sgn = side === 'right' ? -1 : 1;
    const x0 = sgn * A.pivotX + (side === 'right' ? A.rightBoxX : A.leftBoxX);
    const top = A.pivotY + cy('right_arm')[0], bottom = A.pivotY + cy('right_arm')[1];
    const elbowY = A.pivotY + elbow, wristY = A.pivotY + wrist;
    put(`${side}_arm`, `${side}_upper_arm`, COLOR[side], box(x0, top, A.z, A.w, elbowY - top, A.d));
    put(`${side}_forearm`, `${side}_forearm`, COLOR[side], box(x0, elbowY, A.z, A.w, wristY - elbowY, A.d));
    put(`${side}_hand`, `${side}_hand`, COLOR[side], box(x0, wristY, A.z, A.w, bottom - wristY, A.d));
    const L = VANILLA.leg, lx = sgn * L.pivotX + L.boxX;
    const ltop = L.pivotY + cy('right_leg')[0], lbottom = L.pivotY + cy('right_leg')[1];
    const kneeY = L.pivotY + knee, ankleY = L.pivotY + ankle;
    put(`${side}_leg`, `${side}_thigh`, COLOR[side], box(lx, ltop, L.z, L.w, kneeY - ltop, L.d));
    put(`${side}_shin`, `${side}_shin`, COLOR[side], box(lx, kneeY, L.z, L.w, ankleY - kneeY, L.d));
    put(`${side}_foot`, `${side}_foot`, COLOR[side], box(lx, ankleY, L.z, L.w, lbottom - ankleY, L.d));
  }
  const group = (b) => ({
    name: b.name, origin: b.origin, rotation: [0, 0, 0], color: 0, uuid: uuid('group:' + b.name),
    export: true, isOpen: true, locked: false, visibility: true, autouv: 0,
    children: [
      ...(owned[b.name] || []),
      ...bones.filter((c) => c.parent === b.name).map(group),
    ],
  });
  const model = {
    meta: { format_version: '5.0', model_format: 'free', box_uv: false },
    name: 'castle_puppet',
    model_identifier: '',
    visible_box: [1, 1, 0],
    variable_placeholders: '',
    variable_placeholder_buttons: [],
    timeline_setups: [],
    unhandled_root_fields: {},
    resolution: { width: 16, height: 16 },
    elements,
    outliner: [group(bones[0])],
    textures: [],
    animations: [],
  };
  return JSON.stringify(model, null, 2) + '\n';
}

// ---- the dist file: table + core + glue in one script, each source wrapped as a CommonJS module ----
export function distSource() {
  const parts = ['// GENERATED by build.mjs from tools/blockbench/src. Never edit by hand. MIT, Castle Lib (original code).',
    '(function () {', "'use strict';", 'var __mods = {};',
    'function __mod(name) { var m = { exports: {} }; __mods[name] = m; return m; }',
    'function __req(n) { var k = String(n).replace(/^.*\\//, \'\'); if (!(k in __mods)) throw new Error(\'missing module \' + n); return __mods[k].exports; }'];
  for (const f of SRC_FILES) {
    const body = fs.readFileSync(path.join(HERE, 'src', f), 'utf8').replace(/^'use strict';\n/m, '');
    parts.push(`(function (module, exports, require) {\n${body}\n})(__mod(${JSON.stringify(f)}), {}, __req);`);
  }
  parts.push('})();');
  return parts.join('\n') + '\n';
}

function main() {
  const check = process.argv.includes('--check');
  const j = loadJoints();
  const jobs = [];
  // order matters: the table first, because the dist embeds it
  const table = tableSource(j);
  jobs.push([OUT_TABLE, table]);
  const stale = [];
  for (const [file, text] of jobs) write(file, text, check, stale);
  const dist = distSource();
  const template = templateSource(j);
  write(OUT_DIST, dist, check, stale);
  write(OUT_TEMPLATE, template, check, stale);
  if (check) {
    if (stale.length) {
      console.error('build.mjs --check: stale: ' + stale.join(', '));
      process.exit(1);
    }
    console.log('build.mjs --check: table, dist and template are current');
  }
}

function write(file, text, check, stale) {
  const rel = path.relative(HERE, file).replace(/\\/g, '/');
  let cur = null;
  try { cur = fs.readFileSync(file, 'utf8'); } catch { /* missing */ }
  if (check) {
    if (cur !== text) stale.push(rel);
    return;
  }
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, text);
  console.log('wrote ' + rel);
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) main();
