'use strict';
// Castle Lib clip export: the Blockbench glue. MIT, original code (no Blockbench code, no other plugin's code).
// Loaded through Blockbench's "Load Plugin from File" (dist/castle_clip_export.js). All conversion is in clip_core.js.
// UNVERIFIED in Blockbench itself (never started by the builder): see the README "what is not tested".
const core = require('./clip_core.js');

const PLUGIN_ID = 'castle_clip_export';
const ACTION_EXPORT = 'castle_export_clip';
const ACTION_SETTINGS = 'castle_clip_settings';
const MENU = 'animation';       // the Animation menu; falls back to Tools when the menu id is not there
const FALLBACK_MENU = 'tools';
let added = null; // what onload added, removed by onunload

BBPlugin.register(PLUGIN_ID, {
  title: 'Castle Lib clip export',
  author: 'Moving Castle',
  description: 'Exports the selected animation of the Castle Lib puppet as a Castle Lib clip (assets/<namespace>/rig/clips/*.json), with the joint limits checked at export.',
  about: 'Use the Castle Lib puppet template (castle_puppet.bbmodel). Set the clip settings in Animation > Castle Lib clip settings, then Animation > Export Castle Lib clip.',
  icon: 'accessibility',
  version: '0.1.0',
  variant: 'both',
  tags: ['Minecraft: Java Edition'],
  onload() {
    added = { properties: [], actions: [] };

    const prop = (target, type, name, options) => {
      const p = new Property(target, type, name, options);
      added.properties.push(p);
      return p;
    };
    prop(Animation, 'enum', 'castle_layer', { default: core.DEFAULTS.castle_layer, values: core.LAYERS, label: 'Castle layer' });
    prop(Animation, 'enum', 'castle_mask', { default: 'auto', values: ['auto', ...Object.keys(core.MASKS)], label: 'Castle mask' });
    prop(Animation, 'enum', 'castle_mode', { default: 'set', values: ['set', 'add'], label: 'Castle mode' });
    prop(Animation, 'enum', 'castle_phase', { default: 'time', values: ['time', 'distance', 'state', 'use'], label: 'Castle phase' });
    prop(Animation, 'number', 'castle_stride_px', { default: 0, label: 'Castle stride (px)' });
    prop(Animation, 'string', 'castle_state_id', { default: '', label: 'Castle state id' });
    prop(Animation, 'number', 'castle_blend_in', { default: core.DEFAULTS.castle_blend_in, label: 'Castle blend in (ticks)' });
    prop(Animation, 'number', 'castle_blend_out', { default: core.DEFAULTS.castle_blend_out, label: 'Castle blend out (ticks)' });
    prop(Animation, 'enum', 'castle_view', { default: 'both', values: ['both', 'third', 'first'], label: 'Castle view' });
    prop(Animation, 'string', 'castle_group', { default: '', label: 'Castle group' });
    prop(Animation, 'enum', 'castle_body_yaw', { default: 'none', values: ['none', 'look'], label: 'Castle body yaw' });
    prop(Animation, 'enum', 'castle_sides', { default: 'main_off', values: ['main_off', 'right_left'], label: 'Castle sides' });
    prop(Animation, 'enum', 'castle_legs', { default: 'same', values: ['same', 'lead_trail'], label: 'Castle legs' });
    prop(Keyframe, 'enum', 'castle_ease', { default: 'auto', values: ['auto', 'in', 'out', 'in_out'], label: 'Castle ease' });

    const options = (list) => Object.fromEntries(list.map((v) => [v, v]));

    const settingsAction = new Action(ACTION_SETTINGS, {
      name: 'Castle Lib clip settings',
      description: 'The Castle Lib settings of the selected animation (layer, mask, phase, blends, sides).',
      icon: 'tune',
      click() {
        const anim = Animation.selected;
        if (!anim) { Blockbench.showQuickMessage('Select an animation first'); return; }
        const cur = (k) => (anim[k] === undefined || anim[k] === '' ? core.DEFAULTS[k] : anim[k]);
        const dlg = new Dialog('castle_clip_settings', {
          title: 'Castle Lib clip settings',
          form: {
            castle_layer: { label: 'Layer', type: 'select', options: options(core.LAYERS), value: cur('castle_layer') },
            castle_mask: { label: 'Mask (auto = the smallest that holds every row)', type: 'select', options: options(['auto', ...Object.keys(core.MASKS)]), value: cur('castle_mask') },
            castle_mode: { label: 'Mode', type: 'select', options: options(['set', 'add']), value: cur('castle_mode') },
            castle_phase: { label: 'Phase', type: 'select', options: options(['time', 'distance', 'state', 'use']), value: cur('castle_phase') },
            castle_stride_px: { label: 'Stride (px, distance phase)', type: 'number', value: Number(cur('castle_stride_px')) },
            castle_state_id: { label: 'State id (state phase, mod:name)', type: 'text', value: String(cur('castle_state_id')) },
            castle_blend_in: { label: 'Blend in (ticks)', type: 'number', value: Number(cur('castle_blend_in')) },
            castle_blend_out: { label: 'Blend out (ticks)', type: 'number', value: Number(cur('castle_blend_out')) },
            castle_view: { label: 'View', type: 'select', options: options(['both', 'third', 'first']), value: cur('castle_view') },
            castle_group: { label: 'Group (empty = the layer)', type: 'text', value: String(cur('castle_group')) },
            castle_body_yaw: { label: 'Body yaw', type: 'select', options: options(['none', 'look']), value: cur('castle_body_yaw') },
            castle_sides: { label: 'Sides', type: 'select', options: options(['main_off', 'right_left']), value: cur('castle_sides') },
            castle_legs: { label: 'Legs', type: 'select', options: options(['same', 'lead_trail']), value: cur('castle_legs') },
          },
          onConfirm(form) {
            for (const k of Object.keys(form)) anim[k] = form[k];
            if (typeof Project !== 'undefined' && Project) Project.saved = false;
          },
        });
        dlg.show();
      },
    });
    added.actions.push(settingsAction);

    const exportAction = new Action(ACTION_EXPORT, {
      name: 'Export Castle Lib clip',
      description: 'Writes the selected animation as a Castle Lib clip, checking the joint limits first.',
      icon: 'file_download',
      click() {
        const anim = Animation.selected;
        if (!anim) { Blockbench.showQuickMessage('Select an animation first'); return; }
        const model = Codecs.project.compile({ raw: true });
        const result = core.convert(model, anim.uuid);
        const write = () => {
          if (!result.text) return;
          Blockbench.export({
            resource_id: 'castle_clip', type: 'Castle Lib clip', extensions: ['json'],
            name: String(anim.name || 'clip').replace(/[^a-z0-9_.-]/gi, '_').toLowerCase(), content: result.text,
          });
        };
        const lines = result.findings.map((f) => `${f.level === 'error' ? 'ERROR' : 'warning'} ${f.where}: ${f.text}`);
        if (!lines.length) { write(); return; }
        const hasErrors = result.errors > 0;
        const dlg = new Dialog('castle_export_findings', {
          title: hasErrors ? `Castle Lib export: ${result.errors} error(s)` : `Castle Lib export: ${result.warnings} warning(s)`,
          lines: [`<pre style="white-space: pre-wrap; max-height: 360px; overflow: auto">${lines.map(escapeHtml).join('\n')}</pre>`,
            hasErrors ? 'Castle Lib still loads a clip with errors: it clamps the values and warns. Cancel to fix them.' : ''],
          buttons: hasErrors ? ['Cancel', 'Export anyway'] : ['Export', 'Cancel'],
          confirmIndex: 0,
          cancelIndex: hasErrors ? 0 : 1,
          onButton(index) {
            const exportIndex = hasErrors ? 1 : 0;
            if (index === exportIndex && result.clip) write();
            dlg.hide();
          },
        });
        dlg.show();
      },
    });
    added.actions.push(exportAction);

    for (const a of [settingsAction, exportAction]) {
      try { MenuBar.addAction(a, MENU); } catch (e) { MenuBar.addAction(a, FALLBACK_MENU); }
    }
  },
  onunload() {
    if (!added) return;
    for (const a of added.actions) { if (a && typeof a.delete === 'function') a.delete(); }
    for (const p of added.properties) { if (p && typeof p.delete === 'function') p.delete(); }
    added = null;
  },
});

function escapeHtml(s) {
  return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
}
