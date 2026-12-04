// Test helpers: build a .bbmodel from the template plus a spec (what the fixtures and the unit tests share).
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

export const HERE = path.dirname(fileURLToPath(import.meta.url));
export const ROOT = path.resolve(HERE, '..');
const require = createRequire(import.meta.url);
export const core = require('../src/clip_core.js');
export const table = require('../src/joints_table.js');
export const template = JSON.parse(fs.readFileSync(path.join(ROOT, 'template', 'castle_puppet.bbmodel'), 'utf8'));

const uuid = (s) => {
  const h = crypto.createHash('md5').update('fixture:' + s).digest('hex');
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20, 32)}`;
};

function findGroup(items, name) {
  for (const g of items) {
    if (g && typeof g === 'object') {
      if (g.name === name) return g;
      const r = findGroup(g.children, name);
      if (r) return r;
    }
  }
  return null;
}

/**
 * spec: {name, animation: {loop, length_s}, settings: {castle_*}, bones: {bone: {rotation: [kf], position: [kf]}},
 *        markers: [{t (seconds), name}], origins: {bone: [x, y, z]}, rest: {bone: [x, y, z]}, effects: n}
 * kf: {t (seconds), x, y, z, interpolation, castle_ease}
 */
export function buildModel(spec) {
  const m = JSON.parse(JSON.stringify(template));
  for (const [bone, o] of Object.entries(spec.origins || {})) findGroup(m.outliner, bone).origin = o;
  for (const [bone, r] of Object.entries(spec.rest || {})) findGroup(m.outliner, bone).rotation = r;
  const animators = {};
  for (const [bone, chans] of Object.entries(spec.bones || {})) {
    const g = findGroup(m.outliner, bone) || { uuid: uuid('missing:' + bone), name: bone };
    const keyframes = [];
    for (const [channel, list] of Object.entries(chans)) {
      for (const k of list) {
        const kf = {
          channel, data_points: [{ x: k.x ?? 0, y: k.y ?? 0, z: k.z ?? 0 }], uuid: uuid(`${bone}:${channel}:${k.t}`),
          time: k.t, color: -1, interpolation: k.interpolation || 'linear',
        };
        if (k.castle_ease !== undefined) kf.castle_ease = k.castle_ease;
        keyframes.push(kf);
      }
    }
    animators[g.uuid] = { name: bone, type: 'bone', keyframes };
  }
  if (spec.effects) animators.effects = { name: 'Effects', type: 'effect', keyframes: Array.from({ length: spec.effects }, (_, i) => ({ channel: 'sound', time: i, data_points: [{ effect: 'x' }] })) };
  const a = spec.animation || {};
  const anim = {
    uuid: uuid('anim:' + (spec.name || 'a')), name: spec.name || 'anim', loop: a.loop || 'once', override: false,
    length: a.length_s ?? 0, snapping: 20, selected: true, ...(spec.settings || {}), animators,
  };
  if (spec.markers) anim.markers = spec.markers.map((mk) => ({ color: 0, time: mk.t, name: mk.name }));
  m.animations = [anim];
  return m;
}

export const exportSpec = (spec, opts) => core.convert(buildModel(spec), undefined, opts);

/** a one-bone, one-keyframe-pair spec */
export function single(bone, x, y, z, extra) {
  return {
    name: 't', animation: { length_s: 0.5 },
    bones: { [bone]: { rotation: [{ t: 0, x: 0, y: 0, z: 0 }, { t: 0.5, x, y, z }] } },
    ...(extra || {}),
  };
}

/** the value of one row in the clip's last key, or undefined */
export function rowValue(clip, joint, axis, side, keyIndex) {
  const key = clip.keys[keyIndex ?? clip.keys.length - 1];
  const r = key.rows.find((row) => row.joint === joint && row.axis === axis && (row.side || 'center') === (side || 'center'));
  if (!r) return undefined;
  return r.deg !== undefined ? r.deg : r.px;
}
