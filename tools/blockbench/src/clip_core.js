'use strict';
// Castle Lib clip converter: a Blockbench model (.bbmodel JSON) plus one animation in, a Castle Lib clip and findings out.
// Pure: no Blockbench API, no file access. MIT, original code (no Blockbench code). See ../README.md for the mapping.
const T = require('./joints_table.js');

const D2R = Math.PI / 180;
const R2D = 180 / Math.PI;
const fr = Math.fround;
const TICKS_PER_SECOND = 20;
const COMPONENT_TOL_DEG = 0.5;     // an out-of-plane component under this is noise
const ANKLE_TWIST_WARN_DEG = 2;    // a leftover twist on the ankle above this is a warning (the game drops it)
const SWING_MAX_DEG = 179.9;      // a hinge swing past this has no twist (error)
const COUPLED_TOL = 0.01;          // RigPoseLimits TOL (degrees)
const ELLIPSE_EPS = 1e-6;          // RigPoseLimits EPS
const SEGMENT_DEG = 90;            // AnimLint.SEGMENT_DEG
const MIN_TELL_TICKS = 2;          // AnimLint.MIN_TELL_TICKS
const MAX_CHANNELS = 64, MAX_KEYS = 256, MAX_LENGTH_TICKS = 1200; // AnimClipDef caps
const REST_TOL = 1e-3;

const LAYERS = ['offset', 'tell', 'action', 'gesture', 'locomotion'];
const MASKS = { // AnimMask groups: head 1, trunk 2, main_arm 4, off_arm 8, legs 16, root 32
  head: 1, trunk: 2, main_arm: 4, off_arm: 8, arms: 12, legs: 16, root: 32, upper: 14, lower: 48, all: 63,
};
const BARE_MARKERS = ['contact', 'footfall', 'release', 'tell_peak', 'recover'];
const NAMESPACED = /^[a-z0-9_.-]+:[a-z0-9_./-]+$/;
const EASES = ['auto', 'in', 'out', 'in_out'];

const DEFAULTS = {
  castle_layer: 'action', castle_mask: 'auto', castle_mode: 'set', castle_phase: 'time', castle_stride_px: 0,
  castle_state_id: '', castle_blend_in: 2, castle_blend_out: 4, castle_view: 'both', castle_group: '',
  castle_body_yaw: 'none', castle_sides: 'main_off', castle_legs: 'same',
};

// ---- small maths ----
const r2 = (v) => { const r = Math.sign(v) * Math.round(Math.abs(v) * 100) / 100; return r === 0 ? 0 : r; };
const r3 = (v) => { const r = Math.sign(v) * Math.round(Math.abs(v) * 1000) / 1000; return r === 0 ? 0 : r; };
const mul = (a, b) => {
  const o = new Array(9);
  for (let i = 0; i < 3; i++) for (let j = 0; j < 3; j++) o[i * 3 + j] = a[i * 3] * b[j] + a[i * 3 + 1] * b[3 + j] + a[i * 3 + 2] * b[6 + j];
  return o;
};
const rx = (a) => { const c = Math.cos(a), s = Math.sin(a); return [1, 0, 0, 0, c, -s, 0, s, c]; };
const ry = (a) => { const c = Math.cos(a), s = Math.sin(a); return [c, 0, s, 0, 1, 0, -s, 0, c]; };
const rz = (a) => { const c = Math.cos(a), s = Math.sin(a); return [c, -s, 0, s, c, 0, 0, 0, 1]; };
const S = [-1, 0, 0, 0, -1, 0, 0, 0, 1];
function axisAngle(x, y, z, a) { // Rodrigues, (x, y, z) a unit vector
  const c = Math.cos(a), s = Math.sin(a), t = 1 - c;
  return [t * x * x + c, t * x * y - s * z, t * x * z + s * y,
    t * x * y + s * z, t * y * y + c, t * y * z - s * x,
    t * x * z - s * y, t * y * z + s * x, t * z * z + c];
}
const transpose = (m) => [m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8]];

/** Blockbench euler (degrees, order ZYX) to a rotation matrix in vanilla model space: Mv = S Mb S, Mb = Rz Ry Rx. */
function vanillaMatrix(xd, yd, zd) {
  const mb = mul(rz(zd * D2R), mul(ry(yd * D2R), rx(xd * D2R)));
  return mul(S, mul(mb, S));
}

/** Swing-twist: m = R(bend) Ry(twist). Returns {bx, bz, twist} in degrees, or null for a swing of 180 degrees. */
function swingTwist(m) {
  const dx = m[1], dy = m[4], dz = m[7]; // m (0,1,0)
  const angle = Math.acos(Math.max(-1, Math.min(1, dy)));
  if (angle * R2D > SWING_MAX_DEG) return null;
  const n = Math.hypot(dz, dx);
  let r = [1, 0, 0, 0, 1, 0, 0, 0, 1], bx = 0, bz = 0;
  if (n > 1e-12) {
    const ax = dz / n, az = -dx / n;
    r = axisAngle(ax, 0, az, angle);
    bx = ax * angle; bz = az * angle;
  }
  const p = mul(transpose(r), m); // a pure Ry
  return { bx: bx * R2D, bz: bz * R2D, twist: Math.atan2(p[2], p[0]) * R2D };
}

/** A normal hinge is R(bend) Ry(twist); the seam hinge (the wrist) is Ry(twist) R(bend): b = Ry(-t) b'. */
function decomposeHinge(m, seam) {
  const st = swingTwist(m);
  if (!st || !seam) return st;
  const t = -st.twist * D2R, c = Math.cos(t), s = Math.sin(t);
  return { bx: c * st.bx + s * st.bz, bz: -s * st.bx + c * st.bz, twist: st.twist };
}

/** M = Ry(yaw) Rx(pitch) Rz(-roll) (RigRootMath order). Returns {yaw, pitch, roll} in degrees. */
function decomposeRoot(m) {
  const sb = Math.max(-1, Math.min(1, -m[5]));
  const pitch = Math.asin(sb);
  let yaw, rzv;
  if (Math.abs(sb) > 0.999999) { rzv = 0; yaw = Math.atan2(-m[6], m[0]); }
  else { yaw = Math.atan2(m[2], m[8]); rzv = Math.atan2(m[3], m[4]); }
  return { yaw: yaw * R2D, pitch: pitch * R2D, roll: -rzv * R2D };
}

// ---- the table, as lookups ----
const JOINT_ORDER = Object.keys(T.joints);
const FLIP = new Set(T.mirror_flip);
const SKEL = Object.fromEntries(T.skeleton.map((b) => [b.name, b]));

/** bone name -> {kind: pivot|hinge|seam|root|fixed, joint, side, twistJoint} */
const BONES = (() => {
  const b = { root: { kind: 'root', joint: 'root', side: null }, body: { kind: 'fixed' }, head: { kind: 'pivot', joint: 'neck', side: null },
    body_upper: { kind: 'hinge', joint: 'waist', side: null } };
  for (const side of ['right', 'left']) {
    b[side + '_arm'] = { kind: 'pivot', joint: 'shoulder', side };
    b[side + '_forearm'] = { kind: 'hinge', joint: 'elbow', side };
    b[side + '_hand'] = { kind: 'seam', joint: 'wrist', side, twistJoint: JOINT_ORDER.find((id) => T.joints[id].kind === 'twist' && T.joints[id].twist_hinge === 'wrist') || null };
    b[side + '_leg'] = { kind: 'pivot', joint: 'hip', side };
    b[side + '_shin'] = { kind: 'hinge', joint: 'knee', side };
    b[side + '_foot'] = { kind: 'hinge', joint: 'ankle', side };
  }
  return b;
})();

const axisOf = (joint, id) => T.joints[joint].axes.find((a) => a.id === id);
const axesWith = (joint, channels) => T.joints[joint].axes.filter((a) => channels.includes(a.channel));
const finding = (level, where, text) => ({ level, where, text });

// ---- reading the project ----
function indexGroups(model) {
  const byUuid = {}, byName = {};
  const walk = (items) => {
    for (const it of items || []) {
      if (it && typeof it === 'object') {
        byUuid[it.uuid] = it;
        if (it.name !== undefined) byName[it.name] = it;
        walk(it.children);
      }
    }
  };
  walk(model.outliner);
  return { byUuid, byName };
}

function pickAnimation(model, which) {
  const list = model.animations || [];
  if (typeof which === 'number') return list[which];
  if (typeof which === 'string') return list.find((a) => a.uuid === which || a.name === which);
  return list.find((a) => a.selected) || list[0];
}

function num(v) {
  if (typeof v === 'number') return v;
  if (typeof v === 'string' && v.trim() !== '' && /^[-+]?(\d+\.?\d*|\.\d+)(e[-+]?\d+)?$/i.test(v.trim())) return Number(v);
  return NaN;
}

function readSettings(anim, over, findings) {
  const s = {};
  for (const k of Object.keys(DEFAULTS)) {
    const v = over && over[k] !== undefined ? over[k] : anim[k];
    s[k] = v === undefined || v === null || v === '' ? DEFAULTS[k] : v;
  }
  const bad = (k, list) => { findings.push(finding('error', 'settings', `${k} is "${s[k]}": use one of ${list.join(', ')}`)); };
  if (!LAYERS.includes(s.castle_layer)) bad('castle_layer', LAYERS);
  if (s.castle_mask !== 'auto' && !(s.castle_mask in MASKS)) bad('castle_mask', ['auto', ...Object.keys(MASKS)]);
  if (!['set', 'add'].includes(s.castle_mode)) bad('castle_mode', ['set', 'add']);
  if (!['time', 'distance', 'state', 'use'].includes(s.castle_phase)) bad('castle_phase', ['time', 'distance', 'state', 'use']);
  if (!['both', 'third', 'first'].includes(s.castle_view)) bad('castle_view', ['both', 'third', 'first']);
  if (!['none', 'look'].includes(s.castle_body_yaw)) bad('castle_body_yaw', ['none', 'look']);
  if (!['main_off', 'right_left'].includes(s.castle_sides)) bad('castle_sides', ['main_off', 'right_left']);
  if (!['same', 'lead_trail'].includes(s.castle_legs)) bad('castle_legs', ['same', 'lead_trail']);
  s.castle_stride_px = Number(s.castle_stride_px);
  s.castle_blend_in = Number(s.castle_blend_in);
  s.castle_blend_out = Number(s.castle_blend_out);
  if (s.castle_phase === 'distance' && !(s.castle_stride_px > 0)) findings.push(finding('error', 'settings', 'a distance phase needs castle_stride_px above 0'));
  if (s.castle_phase === 'state' && !NAMESPACED.test(String(s.castle_state_id))) findings.push(finding('error', 'settings', `a state phase needs a namespaced castle_state_id (got "${s.castle_state_id}")`));
  if (!(s.castle_blend_in >= 0) || !(s.castle_blend_out >= 0)) findings.push(finding('error', 'settings', 'blend in and out must not be negative'));
  return s;
}

function sideName(bone, jointId, s) {
  const j = T.joints[jointId];
  if (!j.sided) return null;
  const side = bone.side;
  if (['hip', 'knee', 'ankle'].includes(jointId) && s.castle_legs === 'lead_trail') return side === 'right' ? 'lead' : 'trail';
  if (s.castle_sides === 'right_left') return side;
  return side === 'right' ? 'main' : 'off';
}

// ---- one keyframe to rows ----
function rowsForRotation(boneName, bone, x, y, z, s, findings) {
  const where = boneName;
  const out = [];
  const push = (joint, axis, value, px) => {
    const row = { joint, axis };
    const side = sideName(bone, joint, s);
    if (side) row.side = side;
    row[px ? 'px' : 'deg'] = px ? r3(value) : r2(value);
    out.push(row);
  };
  const flipped = (channel, v) => (bone.side === 'left' && FLIP.has(channel) ? -v : v);
  if (bone.kind === 'pivot') {
    const ang = { xRot: -x, yRot: -y, zRot: z };
    for (const a of axesWith(bone.joint, Object.keys(ang))) push(bone.joint, a.id, flipped(a.channel, ang[a.channel]) / a.sign);
    return out;
  }
  if (bone.kind === 'hinge' || bone.kind === 'seam') {
    const seam = bone.kind === 'seam';
    const d = decomposeHinge(vanillaMatrix(x, y, z), seam);
    if (!d) { findings.push(finding('error', where, 'a swing of 180 degrees has no hinge form: split the move into two keys')); return null; }
    const comp = { bend_x: d.bx, bend_z: d.bz, twist: d.twist };
    const carried = [...axesWith(bone.joint, Object.keys(comp)).map((a) => ({ joint: bone.joint, a }))];
    if (bone.twistJoint) for (const a of axesWith(bone.twistJoint, ['twist'])) carried.push({ joint: bone.twistJoint, a });
    const allowed = new Set(carried.map((c) => c.a.channel));
    let ok = true;
    for (const ch of Object.keys(comp)) {
      if (bone.joint === 'ankle' && ch === 'twist') {
        // lane call (part P question 7): the foot's direction (the swing) is exact; a leftover twist is dropped with a warning
        if (Math.abs(comp[ch]) > ANKLE_TWIST_WARN_DEG) {
          findings.push(finding('warn', where, `the foot turns about its own length by ${r2(comp[ch])} degrees: Castle Lib's ankle has no twist; the game draws the foot's direction without it`));
        }
        continue;
      }
      if (!allowed.has(ch) && Math.abs(comp[ch]) > COMPONENT_TOL_DEG) {
        ok = false;
        findings.push(finding('error', where, hingeHint(bone, ch, comp[ch])));
      }
    }
    if (!ok) return null;
    for (const c of carried) push(c.joint, c.a.id, flipped(c.a.channel, comp[c.a.channel]) / c.a.sign);
    return out;
  }
  if (bone.kind === 'root') {
    const r = decomposeRoot(vanillaMatrix(x, y, z));
    const v = { yaw: r.yaw, pitch: r.pitch, roll: r.roll };
    for (const id of ['yaw', 'pitch', 'roll']) push('root', id, v[id] / axisOf('root', id).sign);
    return out;
  }
  findings.push(finding('error', where, 'is not a joint: key the bone above or below it'));
  return null;
}

function hingeHint(bone, channel, value) {
  const v = r2(value);
  if (bone.joint === 'elbow') return `the elbow bends in one plane (${channel} is ${v} degrees): twist the hand bone for pronation`;
  if (bone.joint === 'knee') return `the knee bends in one plane (${channel} is ${v} degrees): turn the hip for the leg's twist`;
  if (bone.joint === 'ankle') return `the ankle has no twist (${channel} is ${v} degrees): turn the hip for the foot's turn`;
  return `${bone.joint} has no ${channel} axis (${v} degrees)`;
}

function rowsForPosition(boneName, bone, x, y, z, s, findings) {
  const out = [];
  const push = (joint, axis, value) => {
    const row = { joint, axis };
    const side = sideName(bone, joint, s);
    if (side) row.side = side;
    row.px = r3(value);
    out.push(row);
  };
  if (bone.kind === 'root') {
    push('root', 'shift_x', x); push('root', 'shift_y', y); push('root', 'shift_z', -z);
    return out;
  }
  if (bone.joint === 'shoulder') {
    if (Math.abs(x) > 1e-3) { findings.push(finding('error', boneName, `a position key moves the shoulder sideways (x ${x}): the shoulder girdle has elevation (y) and glide (z) only`)); return null; }
    const vy = -y, vz = z; // vanilla offsets (y down)
    for (const a of T.joints.shoulder.axes) {
      if (a.channel === 'shift_y') push('shoulder', a.id, vy / a.sign);
      if (a.channel === 'shift_z') push('shoulder', a.id, vz / a.sign);
    }
    return out;
  }
  findings.push(finding('error', boneName, 'position keys are for the root and the arms (shoulder elevation and glide) only'));
  return null;
}

// ---- eases ----
function segmentEase(o, r, boneName, findings) {
  if (o.castle_ease && o.castle_ease !== 'auto') return o.castle_ease;
  if (!r) return null; // the last key has no segment leaving it
  const io = o.interpolation || 'linear', ir = r.interpolation || 'linear';
  if (io === 'step') return 'step';
  if (io === 'catmullrom' || ir === 'catmullrom') return 'smooth';
  if (io === 'bezier' || ir === 'bezier') {
    findings.push(finding('error', boneName, `a bezier segment at ${o._tick} ticks has no Castle Lib form: set Castle ease, or use linear, catmullrom or step`));
    return 'linear';
  }
  return 'linear';
}

// ---- sampling the built clip (the same evaluation as AnimClipDef.sampleChannel) ----
function easeFn(e, u) {
  switch (e) {
    case 'in': return u * u;
    case 'out': return 1 - (1 - u) * (1 - u);
    case 'in_out': return u * u * (3 - 2 * u);
    default: return u;
  }
}
function evalChannel(ch, t, loop, length) {
  const k = ch.keys, e = k.length - 1;
  if (t <= k[0].t) return k[0].v;
  if (t >= k[e].t) return k[e].v;
  let lo = 0, hi = e;
  while (hi - lo > 1) { const mid = (lo + hi) >>> 1; if (k[mid].t <= t) lo = mid; else hi = mid; }
  hi = lo + 1;
  const u = (t - k[lo].t) / (k[hi].t - k[lo].t), a = k[lo].v, b = k[hi].v;
  if (k[lo].ease === 'step') return a;
  if (k[lo].ease === 'smooth') {
    let p0, p3;
    if (loop === 'loop') {
      p0 = lo > 0 ? k[lo - 1].v : k[e].t >= length ? k[e - 1].v : k[e].v;
      p3 = hi < e ? k[hi + 1].v : k[1].v;
    } else { p0 = lo > 0 ? k[lo - 1].v : a; p3 = hi < e ? k[hi + 1].v : b; }
    return fr(0.5 * (((-p0 + 3 * a - 3 * b + p3) * u + (2 * p0 - 5 * a + 4 * b - p3)) * u + (-p0 + b)) * u + a);
  }
  return fr(a + (b - a) * easeFn(k[lo].ease, u));
}

function channelsOf(clip) {
  const map = new Map();
  for (const key of clip.keys) {
    for (const row of key.rows) {
      const id = `${row.joint}|${row.axis}|${row.side || 'center'}`;
      let ch = map.get(id);
      if (!ch) { ch = { id, joint: row.joint, axis: row.axis, side: row.side || 'center', px: row.px !== undefined, keys: [] }; map.set(id, ch); }
      ch.keys.push({ t: key.t, v: fr(row.px !== undefined ? row.px : row.deg), ease: key.ease });
    }
  }
  return [...map.values()];
}

function groupOf(joint, side) {
  switch (joint) {
    case 'neck': return 1;
    case 'waist': return 2;
    case 'shoulder': case 'elbow': case 'forearm': case 'wrist':
      return side === 'main' ? 4 : side === 'off' ? 8 : 12;
    case 'hip': case 'knee': case 'ankle': return 16;
    case 'root': return 32;
    default: return 0;
  }
}

// ---- the checks: AnimLint.check, then the joints.json rules ----
function lint(clip, channels, findings) {
  const loop = clip.loop, length = clip.length;
  // 1 and 4: a value outside its axis range
  for (const ch of channels) {
    const ax = axisOf(ch.joint, ch.axis);
    for (const k of ch.keys) {
      if (k.v < ax.min || k.v > ax.max) {
        const root = ch.joint === 'root' && ch.px;
        findings.push(finding('error', `${ch.joint} ${ch.axis} ${ch.side}`,
          `${root ? 'root shift ' : 'value '}${k.v} at t ${k.t} is outside the table's range ${ax.min}..${ax.max}` + (root ? ' (the hitbox rule keeps the body inside its box)' : '')));
      }
    }
  }
  // 2: a shoulder or hip pair moving more than 90 degrees on two axes inside one segment
  const big = (j) => j === 'shoulder' || j === 'hip';
  const times = [...new Set(channels.filter((c) => big(c.joint)).flatMap((c) => c.keys.map((k) => k.t)))].sort((a, b) => a - b);
  for (let i = 1; i < times.length; i++) {
    const prev = times[i - 1], t = times[i];
    const d = channels.map((c) => fr(evalChannel(c, t, loop, length) - evalChannel(c, prev, loop, length)));
    for (let c = 0; c < channels.length; c++) {
      if (!big(channels[c].joint) || channels[c].px || Math.abs(d[c]) <= SEGMENT_DEG) continue;
      for (let e = c + 1; e < channels.length; e++) {
        if (channels[e].joint === channels[c].joint && channels[e].side === channels[c].side && !channels[e].px && Math.abs(d[e]) > SEGMENT_DEG) {
          findings.push(finding('warn', `${channels[c].joint} ${channels[c].side}`,
            `${channels[c].axis} and ${channels[e].axis} both move more than ${SEGMENT_DEG} degrees between t ${prev} and t ${t} (add a middle key: a straight blend passes through shapes no joint takes)`));
        }
      }
    }
  }
  // 3: a tell clip whose first contact or tell_peak marker is under 2 ticks from t 0
  if (clip.layer === 'tell') {
    const m = clip.markers.find((mk) => mk.id === 'castlelib:contact' || mk.id === 'castlelib:tell_peak');
    if (m && m.t < MIN_TELL_TICKS) findings.push(finding('warn', 'markers', `tell clip: first ${m.id} marker at t ${m.t} leaves under ${MIN_TELL_TICKS} ticks to read the tell`));
  }
  // 5: a row outside the groups of the clip's mask
  const mg = MASKS[clip.mask];
  for (const ch of channels) {
    const g = groupOf(ch.joint, ch.side);
    if (g !== 0 && (g & mg) === 0) findings.push(finding('warn', `${ch.joint} ${ch.axis} ${ch.side}`, `the row is outside the clip's mask '${clip.mask}' and will not be applied`));
  }
  // the joints.json rules (RigPoseLimits.apply: what Castle Lib would clamp), on every key time
  const allTimes = [...new Set(channels.flatMap((c) => c.keys.map((k) => k.t)))].sort((a, b) => a - b);
  const find = (joint, axis, side) => channels.find((c) => c.joint === joint && c.axis === axis && c.side === side);
  const valueAt = (ch, t) => (ch ? evalChannel(ch, t, loop, length) : 0);
  for (const rule of T.rules) {
    if (rule.type === 'coupled_limit') {
      const targets = channels.filter((c) => c.joint === rule.then.joint && c.axis === rule.then.axis);
      for (const tc of targets) {
        const wc = find(rule.when.joint, rule.when.axis, rule.same_side ? tc.side : 'center');
        for (const t of allTimes) {
          const v = valueAt(tc, t), w = valueAt(wc, t);
          const hit = rule.when.op === '>=' ? w >= rule.when.value - COUPLED_TOL : rule.when.op === '>' ? w > rule.when.value + COUPLED_TOL
            : rule.when.op === '<=' ? w <= rule.when.value + COUPLED_TOL : w < rule.when.value - COUPLED_TOL;
          const max = hit ? rule.then.max : rule.else.max;
          if (v > max + COUPLED_TOL) {
            findings.push(finding('error', `${tc.joint} ${tc.axis} ${tc.side}`,
              `rule ${rule.id}: ${tc.axis} ${r2(v)} at t ${t} is over ${max} while ${rule.when.joint} ${rule.when.axis} is ${r2(w)} (the limit is ${rule.then.max} with it at ${rule.when.op} ${rule.when.value}, else ${rule.else.max})`));
          }
        }
      }
    } else if (rule.type === 'ellipse') {
      const [an, bn] = rule.axes;
      const sides = [...new Set(channels.filter((c) => c.joint === rule.joint && (c.axis === an || c.axis === bn)).map((c) => c.side))];
      const axa = axisOf(rule.joint, an), axb = axisOf(rule.joint, bn);
      for (const side of sides) {
        const ca = find(rule.joint, an, side), cb = find(rule.joint, bn, side);
        for (const t of allTimes) {
          const va = valueAt(ca, t), vb = valueAt(cb, t);
          const la = va >= 0 ? axa.max : -axa.min, lb = vb >= 0 ? axb.max : -axb.min;
          if (la <= 0 || lb <= 0) continue;
          const n2 = (va / la) ** 2 + (vb / lb) ** 2;
          if (n2 > 1 + ELLIPSE_EPS) {
            findings.push(finding('error', `${rule.joint} ${side}`, `rule ${rule.id}: ${an} ${r2(va)} and ${bn} ${r2(vb)} at t ${t} lie outside the ellipse (limits ${la} and ${lb}; the game would scale both by ${r2(1 / Math.sqrt(n2) * 100) / 100})`));
          }
        }
      }
    }
  }
}

// ---- the converter ----
/**
 * @param model  a .bbmodel object (Codecs.project.compile({raw: true}) or a parsed file)
 * @param which  the animation: a name, a uuid, an index; default the selected one, else the first
 * @param opts   {settings: {castle_*: value}} overrides the animation's own castle_ properties
 * @returns {{clip: object|null, findings: Array<{level, where, text}>, errors: number, warnings: number, text: string|null}}
 */
function convert(model, which, opts) {
  const findings = [];
  const done = (clip) => {
    const errors = findings.filter((f) => f.level === 'error').length;
    return { clip, findings, errors, warnings: findings.length - errors, text: clip ? JSON.stringify(clip, null, 2) + '\n' : null };
  };
  const anim = pickAnimation(model, which);
  if (!anim) { findings.push(finding('error', 'project', 'there is no animation to export')); return done(null); }
  const s = readSettings(anim, opts && opts.settings, findings);
  const groups = indexGroups(model);

  // the template: every bone's rest rotation must be zero
  for (const [name, g] of Object.entries(groups.byName)) {
    if (SKEL[name] && g.rotation && g.rotation.some((v) => Math.abs(v) > REST_TOL)) {
      findings.push(finding('error', name, `rest rotation ${JSON.stringify(g.rotation)} is not zero: keyframes add to the rest, the exporter needs every template bone at 0 (rotate with keyframes)`));
    }
  }

  // collect the keyframes per bone and channel
  const perTime = new Map(); // tick -> {rows: [], eases: [{ease, bone}]}
  const slot = (tick) => { let e = perTime.get(tick); if (!e) { e = { t: tick, rows: [], eases: [] }; perTime.set(tick, e); } return e; };
  let lastTick = 0;
  const lengthTicks = r3((Number(anim.length) || 0) * TICKS_PER_SECOND);
  let rootPivot = 'feet';
  const animators = anim.animators || {};
  for (const [animatorId, animator] of Object.entries(animators)) {
    const kfs = animator.keyframes || [];
    if (animatorId === 'effects' || animator.type === 'effect') {
      if (kfs.length) findings.push(finding('warn', 'effects', `${kfs.length} effect keyframe(s) (sound, particle, timeline) are not exported`));
      continue;
    }
    const grp = groups.byUuid[animatorId];
    const boneName = (grp && grp.name) || animator.name;
    if (!kfs.length) continue;
    const bone = BONES[boneName];
    if (!bone || !SKEL[boneName]) { findings.push(finding('error', String(boneName), 'is not a bone of the Castle Lib template (keyed bones: ' + Object.keys(BONES).filter((n) => BONES[n].kind !== 'fixed').join(', ') + ')')); continue; }
    if (bone.kind === 'fixed') { findings.push(finding('error', boneName, 'is not a joint: the body is the trunk below the waist; key body_upper for the waist, root to move the whole body')); continue; }
    if (bone.kind === 'root' && grp) {
      const o = grp.origin || [0, 0, 0];
      if (Math.abs(o[0]) > 0.01 || Math.abs(o[2]) > 0.01 || (Math.abs(o[1]) > 0.01 && Math.abs(o[1] - 12) > 0.01)) {
        findings.push(finding('error', boneName, `the root's origin ${JSON.stringify(o)} is neither the feet (0, 0, 0) nor the hip (0, 12, 0): the preview would turn about another point than the game`));
      } else if (Math.abs(o[1] - 12) <= 0.01) rootPivot = 'hip';
    } else if (grp && grp.origin && SKEL[boneName]) {
      const want = SKEL[boneName].origin;
      if (grp.origin.some((v, i) => Math.abs(v - want[i]) > 0.01)) findings.push(finding('warn', boneName, `origin ${JSON.stringify(grp.origin)} differs from the template's ${JSON.stringify(want)}: the preview will not match the game`));
    }
    for (const channel of ['rotation', 'position', 'scale']) {
      const list = kfs.filter((k) => (k.channel || 'rotation') === channel);
      if (!list.length) continue;
      if (channel === 'scale') { findings.push(finding('error', boneName, 'scale keyframes have no Castle Lib form')); continue; }
      const sorted = list.map((k) => ({ ...k, _tick: r3(num(k.time) * TICKS_PER_SECOND) })).sort((a, b) => a._tick - b._tick);
      for (let i = 0; i < sorted.length; i++) {
        const k = sorted[i];
        if (!(k._tick >= 0)) { findings.push(finding('error', boneName, `a keyframe has no usable time (${k.time})`)); continue; }
        if (i > 0 && sorted[i - 1]._tick === k._tick) { findings.push(finding('error', boneName, `two ${channel} keyframes at ${k._tick} ticks`)); continue; }
        const dp = (k.data_points || [])[0] || {};
        const v = [num(dp.x), num(dp.y), num(dp.z)];
        if (v.some((n) => Number.isNaN(n))) { findings.push(finding('error', boneName, `a ${channel} keyframe at ${k._tick} ticks holds a value that is not a number (Molang is not exported): ${JSON.stringify([dp.x, dp.y, dp.z])}`)); continue; }
        if (k.castle_ease !== undefined && !EASES.includes(k.castle_ease)) { findings.push(finding('error', boneName, `castle_ease "${k.castle_ease}" at ${k._tick} ticks: use ${EASES.join(', ')}`)); continue; }
        const rows = channel === 'rotation' ? rowsForRotation(boneName, bone, v[0], v[1], v[2], s, findings) : rowsForPosition(boneName, bone, v[0], v[1], v[2], s, findings);
        if (!rows) continue;
        const ease = segmentEase(k, sorted[i + 1], boneName, findings);
        const e = slot(k._tick);
        e.rows.push(...rows);
        e.eases.push({ ease, bone: boneName });
        lastTick = Math.max(lastTick, k._tick);
      }
    }
  }
  if (!perTime.size && !findings.some((f) => f.level === 'error')) findings.push(finding('error', 'project', 'the animation has no rotation or position keyframes on a template bone'));

  // markers
  const markers = [];
  for (const m of anim.markers || []) {
    const tick = r3(num(m.time) * TICKS_PER_SECOND);
    const name = typeof m.name === 'string' ? m.name.trim() : '';
    if (!name) { findings.push(finding('error', 'markers', `a marker at ${tick} ticks has no name: name it contact, footfall, release, tell_peak, recover or a namespaced id`)); continue; }
    const id = BARE_MARKERS.includes(name) ? 'castlelib:' + name : name;
    if (!NAMESPACED.test(id)) { findings.push(finding('error', 'markers', `marker "${name}" at ${tick} ticks needs a namespace (mod:name) or one of ${BARE_MARKERS.join(', ')}`)); continue; }
    if (!(tick >= 0)) { findings.push(finding('error', 'markers', `marker "${name}" has no usable time`)); continue; }
    markers.push({ t: tick, id });
    lastTick = Math.max(lastTick, tick);
  }
  markers.sort((a, b) => a.t - b.t);

  // length
  let length = lengthTicks > 0 ? lengthTicks : lastTick;
  if (!(length > 0)) { if (!findings.some((f) => f.level === 'error')) findings.push(finding('error', 'project', 'the animation is 0 ticks long')); length = 0; }
  if (length > MAX_LENGTH_TICKS) findings.push(finding('error', 'project', `length ${length} ticks is over the cap of ${MAX_LENGTH_TICKS}`));
  for (const e of perTime.values()) if (e.t > length + 1e-6) findings.push(finding('error', 'project', `a keyframe at ${e.t} ticks is past the animation length of ${length} ticks`));
  for (const m of markers) if (m.t > length + 1e-6) findings.push(finding('error', 'markers', `marker ${m.id} at ${m.t} ticks is past the animation length of ${length} ticks`));

  // keys: one ease per key time
  const keys = [];
  for (const e of [...perTime.values()].sort((a, b) => a.t - b.t)) {
    const set = [...new Set(e.eases.map((x) => x.ease).filter((x) => x !== null))];
    if (set.length > 1) {
      findings.push(finding('error', 'eases', `bones keyed at ${e.t} ticks end in different eases (${e.eases.filter((x) => x.ease).map((x) => `${x.bone}: ${x.ease}`).join(', ')}): Castle Lib stores one ease per key time; set the same Castle ease on them or key them at different times`));
    }
    keys.push({ t: e.t, ease: set.length ? set[0] : 'linear', rows: e.rows });
  }
  if (keys.length > MAX_KEYS) findings.push(finding('error', 'project', `${keys.length} keys is over the cap of ${MAX_KEYS}`));

  // mask
  let mask = s.castle_mask;
  const rowGroups = keys.reduce((g, k) => k.rows.reduce((gg, r) => gg | groupOf(r.joint, r.side || 'center'), g), 0);
  if (mask === 'auto') {
    mask = 'all';
    let best = 99;
    for (const [id, bits] of Object.entries(MASKS)) {
      if ((bits & rowGroups) !== rowGroups) continue;
      const n = bits.toString(2).split('1').length - 1;
      if (n < best) { best = n; mask = id; }
    }
  }

  // the clip, in the order of the design's sketch
  const clip = { format: 1, layer: s.castle_layer, mask, mode: s.castle_mode, length, loop: { once: 'none', hold: 'hold', loop: 'loop' }[anim.loop || 'once'] || 'none' };
  clip.phase = s.castle_phase === 'state' ? 'state:' + s.castle_state_id : s.castle_phase;
  if (s.castle_phase === 'distance') clip.stride_px = s.castle_stride_px;
  clip.blend_in = s.castle_blend_in;
  clip.blend_out = s.castle_blend_out;
  clip.view = s.castle_view;
  if (s.castle_group) clip.group = s.castle_group;
  if (rootPivot === 'hip' && keys.some((k) => k.rows.some((r) => r.joint === 'root'))) clip.root_pivot = 'hip';
  if (s.castle_body_yaw === 'look') clip.body_yaw = 'look';
  clip.keys = keys;
  clip.markers = markers;

  const channels = channelsOf(clip);
  if (channels.length > MAX_CHANNELS) findings.push(finding('error', 'project', `${channels.length} channels is over the cap of ${MAX_CHANNELS}`));
  if (keys.length && length > 0) lint(clip, channels, findings);
  return done(clip);
}

/** One channel of a built clip at clip time t (ticks), as Castle Lib's AnimClipDef.sampleChannel would give it; undefined if the clip has no such channel. */
function sampleClip(clip, joint, axis, side, t) {
  const ch = channelsOf(clip).find((c) => c.joint === joint && c.axis === axis && c.side === (side || 'center'));
  return ch ? evalChannel(ch, t, clip.loop, clip.length) : undefined;
}

/** The checks alone (AnimLint's and the joints.json rules) on a clip object: what convert runs on the clip it built. */
function checkClip(clip) {
  const findings = [];
  lint(clip, channelsOf(clip), findings);
  return findings;
}

module.exports = {
  convert, checkClip, sampleClip, DEFAULTS, LAYERS, MASKS, BARE_MARKERS, BONES, TICKS_PER_SECOND,
  // exported for the tests
  _math: { vanillaMatrix, swingTwist, decomposeHinge, decomposeRoot, axisAngle, mul, rx, ry, rz },
};
