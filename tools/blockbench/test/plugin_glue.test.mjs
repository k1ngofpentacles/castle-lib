// The glue, headless: dist/castle_clip_export.js runs in a Node vm context with stubs for the Blockbench globals it uses.
// Blockbench itself is never started. node --test runs this file (the name ends in .test.mjs so that a directory run finds it).
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { ROOT, buildModel } from './helpers.mjs';

const DIST = fs.readFileSync(path.join(ROOT, 'dist', 'castle_clip_export.js'), 'utf8');
const read = (f) => fs.readFileSync(path.join(ROOT, 'test', 'golden', f), 'utf8');

/** the stubbed Blockbench: records what the plugin adds, removes and writes */
function makeEnv(model, selected) {
  const log = { properties: [], actions: [], menus: [], dialogs: [], exports: [], quick: [], deleted: [] };
  const env = {
    plugin: null,
    BBPlugin: { register(id, obj) { env.plugin = { id, ...obj }; } },
    Property: class { constructor(target, type, name, options) { this.target = target; this.type = type; this.name = name; this.options = options; log.properties.push(this); } delete() { log.deleted.push('property:' + this.name); } },
    Action: class { constructor(id, opts) { this.id = id; this.opts = opts; log.actions.push(this); } delete() { log.deleted.push('action:' + this.id); } },
    MenuBar: { addAction(action, menu) { log.menus.push([action.id, menu]); } },
    Dialog: class { constructor(id, opts) { this.id = id; this.opts = opts; } show() { log.dialogs.push(this); } hide() { this.hidden = true; } },
    Animation: class { static get selected() { return selected; } },
    Keyframe: class {},
    Codecs: { project: { compile(o) { assert.equal(o.raw, true); return model; } } },
    Blockbench: { export(o) { log.exports.push(o); }, showQuickMessage(m) { log.quick.push(m); } },
    Project: { saved: true },
  };
  return { env, log };
}
const load = (env) => { vm.runInNewContext(DIST, env, { filename: 'castle_clip_export.js' }); };
const fixtureEnv = (name) => {
  const model = JSON.parse(read(name + '.bbmodel'));
  const anim = model.animations[0];
  return makeEnv(model, anim);
};

test('the dist registers the plugin; onload adds the properties, actions and menu entries', () => {
  const { env, log } = fixtureEnv('strike_main');
  load(env);
  assert.equal(env.plugin.id, 'castle_clip_export');
  assert.equal(typeof env.plugin.onload, 'function'); assert.equal(typeof env.plugin.onunload, 'function');
  env.plugin.onload();
  const names = log.properties.map((p) => p.name);
  for (const n of ['castle_layer', 'castle_mask', 'castle_mode', 'castle_phase', 'castle_stride_px', 'castle_state_id', 'castle_blend_in', 'castle_blend_out', 'castle_view', 'castle_group', 'castle_body_yaw', 'castle_sides', 'castle_legs', 'castle_ease']) {
    assert.ok(names.includes(n), n);
  }
  assert.equal(log.properties.find((p) => p.name === 'castle_ease').target, env.Keyframe);
  assert.equal(log.properties.find((p) => p.name === 'castle_layer').target, env.Animation);
  assert.deepEqual(log.actions.map((a) => a.id), ['castle_clip_settings', 'castle_export_clip']);
  assert.deepEqual(log.menus.map((m) => m[1]), ['animation', 'animation']);
});

for (const name of ['strike_main', 'walk_loop', 'off_hand', 'root_turn']) {
  test(`export action on ${name}: the written content equals the golden clip`, () => {
    const { env, log } = fixtureEnv(name);
    load(env); env.plugin.onload();
    log.actions.find((a) => a.id === 'castle_export_clip').opts.click();
    assert.equal(log.dialogs.length, 0, 'a clean clip writes without a dialog');
    assert.equal(log.exports.length, 1);
    assert.equal(log.exports[0].content, read(name + '.json'));
    assert.equal(JSON.stringify(log.exports[0].extensions), '["json"]');
    assert.equal(log.exports[0].name, name);
  });
}

test('an error opens the findings dialog: Cancel is the default, Export anyway writes', () => {
  const model = buildModel({ name: 'bad', animation: { length_s: 0.5 }, bones: { right_arm: { rotation: [{ t: 0 }, { t: 0.5, x: 200 }] } } });
  const { env, log } = makeEnv(model, model.animations[0]);
  load(env); env.plugin.onload();
  log.actions.find((a) => a.id === 'castle_export_clip').opts.click();
  assert.equal(log.exports.length, 0);
  assert.equal(log.dialogs.length, 1);
  const d = log.dialogs[0];
  assert.equal(JSON.stringify(d.opts.buttons), JSON.stringify(['Cancel', 'Export anyway']));
  assert.equal(d.opts.confirmIndex, 0);
  assert.match(d.opts.lines.join('\n'), /ERROR shoulder flexion main: value 200/);
  d.opts.onButton(0);
  assert.equal(log.exports.length, 0, 'Cancel writes nothing');
  d.opts.onButton(1);
  assert.equal(log.exports.length, 1, 'Export anyway writes');
  assert.match(log.exports[0].content, /"deg": 200/);
});

test('a warning-only export offers Export / Cancel; the settings dialog writes the animation properties', () => {
  const model = buildModel({ name: 'warn', animation: { length_s: 0.5 }, bones: { right_arm: { rotation: [{ t: 0 }, { t: 0.5, x: 100, z: 100 }] } } });
  const anim = model.animations[0];
  const { env, log } = makeEnv(model, anim);
  load(env); env.plugin.onload();
  log.actions.find((a) => a.id === 'castle_export_clip').opts.click();
  assert.equal(JSON.stringify(log.dialogs[0].opts.buttons), JSON.stringify(['Export', 'Cancel']));
  log.dialogs[0].opts.onButton(0);
  assert.equal(log.exports.length, 1);
  log.actions.find((a) => a.id === 'castle_clip_settings').opts.click();
  const s = log.dialogs[1];
  assert.equal(s.opts.form.castle_layer.value, 'action');
  s.opts.onConfirm({ castle_layer: 'gesture', castle_sides: 'right_left' });
  assert.equal(anim.castle_layer, 'gesture'); assert.equal(anim.castle_sides, 'right_left');
  assert.equal(env.Project.saved, false);
});

test('no selected animation: a quick message, nothing written', () => {
  const { env, log } = makeEnv(buildModel({}), undefined);
  load(env); env.plugin.onload();
  log.actions.find((a) => a.id === 'castle_export_clip').opts.click();
  assert.equal(log.exports.length, 0); assert.equal(log.quick.length, 1);
});

test('onunload removes every action and property onload added', () => {
  const { env, log } = fixtureEnv('strike_main');
  load(env); env.plugin.onload();
  env.plugin.onunload();
  assert.equal(log.deleted.filter((d) => d.startsWith('action:')).length, log.actions.length);
  assert.equal(log.deleted.filter((d) => d.startsWith('property:')).length, log.properties.length);
  env.plugin.onunload(); // a second call is harmless
  assert.equal(log.deleted.length, log.actions.length + log.properties.length);
});
