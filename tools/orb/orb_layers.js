'use strict';
// Castle Lib temperature orb: texture layers. MIT, ours.
// The drawing functions are our own original drawings, copied from the look rounds in the workspace:
//   docs/consults/castle-lib-menu-radial-tabs/round4/gen/orb4.js  (h1, collar4, claws4, frost4 rim, glass, murk, inner light, shine, well, open shadow)
//   docs/consults/castle-lib-menu-radial-tabs/round3b/gen/orb.js   (ORB, hex2, mix)
//   docs/consults/castle-lib-menu-radial-tabs/gen/lib.js           (halo, TAU)
// Run in headless Chrome by tools/gen_temperature_orb.py, which reads window.LAYERS (name -> PNG data URL) from the DOM.
const TAU = Math.PI * 2;
const ORB = { r: 7.5, collar: 9, well: 13 };
const K = 2, SZ = 44;       // 2 texels per GUI px, 44 x 44 GUI px canvas, centre at texel (44, 44)

function hex2(c) { const v = parseInt(c.slice(1), 16); return [(v >> 16) & 255, (v >> 8) & 255, v & 255]; }
function mix(a, b, f) { const x = hex2(a), y = hex2(b); return '#' + x.map((v, i) => Math.round(v + (y[i] - v) * f).toString(16).padStart(2, '0')).join(''); }
function h1(i, j) { const s = Math.sin(i * 127.1 + j * 311.7) * 43758.5453; return s - Math.floor(s); }
function halo(ctx, cx, cy, r, rgba0) {
  const g = ctx.createRadialGradient(cx, cy, r * .35, cx, cy, r);
  g.addColorStop(0, rgba0); g.addColorStop(1, rgba0.replace(/[\d.]+\)$/, '0)'));
  ctx.beginPath(); ctx.arc(cx, cy, r, 0, TAU); ctx.fillStyle = g; ctx.fill();
}
function collar4(x) {      // make 'tarnish'
  const r = ORB.r, R = ORB.collar;
  x.beginPath(); x.arc(0, 0, R + .5, 0, TAU); x.arc(0, 0, r - .1, 0, TAU, true); x.fillStyle = '#0a0807'; x.fill('evenodd');
  const g = x.createLinearGradient(-7, -7, 7, 7); g.addColorStop(0, '#a0855a'); g.addColorStop(.3, '#5e4932'); g.addColorStop(.65, '#2b221a'); g.addColorStop(1, '#15100c');
  x.beginPath(); x.arc(0, 0, R, 0, TAU); x.arc(0, 0, r + .25, 0, TAU, true); x.fillStyle = g; x.fill('evenodd');
  for (let i = 0; i < 10; i++) {
    const a = h1(i, 3) * TAU, rr = r + .55 + h1(i, 5) * .9; x.fillStyle = i % 3 ? 'rgba(8,6,5,.85)' : 'rgba(86,146,124,.9)';
    x.fillRect(Math.round((Math.cos(a) * rr) * 2) / 2 - .25, Math.round((Math.sin(a) * rr) * 2) / 2 - .25, .5, .5);
  }
}
function claws4(x) {
  const R = ORB.collar, r = ORB.r, k = 1;
  [-90, 30, 150].forEach(d => {
    const a = d * Math.PI / 180, P = (rad, ang) => [Math.cos(ang) * rad, Math.sin(ang) * rad];
    const b1 = P(R + 1.4, a - .15 * k), b2 = P(R + 1.4, a + .09 * k), tip = P(r - 3.4, a + .34 * k), mid = P(r + .5, a - .1 * k);
    x.beginPath(); x.moveTo(b1[0], b1[1]); x.lineTo(b2[0], b2[1]); x.lineTo(tip[0], tip[1]); x.lineTo(mid[0], mid[1]); x.closePath();
    x.fillStyle = '#3a2d20'; x.fill(); x.lineWidth = .55; x.strokeStyle = '#0a0807'; x.stroke();
    x.beginPath(); x.moveTo(b1[0] * .97, b1[1] * .97); x.lineTo(mid[0], mid[1]); x.lineTo(tip[0], tip[1]); x.lineWidth = .4; x.strokeStyle = 'rgba(170,142,96,.85)'; x.stroke();
  });
}
function circleClip(x, rad) { x.beginPath(); x.arc(0, 0, rad, 0, TAU); x.clip(); }

// a w x h texel canvas whose GUI origin (0,0) is at texel (44,44); fn draws in GUI px
function layer(fn, w, h) {
  const c = document.createElement('canvas'); c.width = w || SZ * K; c.height = h || SZ * K;
  const x = c.getContext('2d', { willReadFrequently: true }); x.imageSmoothingEnabled = false; x.scale(K, K); x.translate(SZ / 2, SZ / 2); fn(x); return c;
}
function glassFill(col) {
  const r = ORB.r;
  return layer(x => {
    const g = x.createRadialGradient(-r * .35, -r * .4, r * .05, 0, 0, r);
    g.addColorStop(0, mix(col, '#ffffff', .4)); g.addColorStop(.4, col); g.addColorStop(1, mix(col, '#000000', .8));
    x.beginPath(); x.arc(0, 0, r, 0, TAU); x.fillStyle = g; x.fill();
  });
}
function pix(c) { return c.getContext('2d').getImageData(0, 0, c.width, c.height); }

const L = {}, r = ORB.r;
L['well.png'] = layer(x => {
  x.beginPath(); x.arc(0, 0, ORB.well, 0, TAU); x.fillStyle = '#0a090d'; x.fill();
  const g = x.createLinearGradient(-9, -9, 9, 9); g.addColorStop(0, '#050408'); g.addColorStop(.55, '#1e1711'); g.addColorStop(1, '#5c4a30');
  x.beginPath(); x.arc(0, 0, ORB.well - .4, 0, TAU); x.arc(0, 0, ORB.collar, 0, TAU, true); x.fillStyle = g; x.fill('evenodd');
});
L['halo.png'] = layer(x => halo(x, 0, 0, r + 7, 'rgba(255,255,255,1)'));
L['halo_well.png'] = layer(x => { circleClip(x, ORB.well); halo(x, 0, 0, r + 7, 'rgba(255,255,255,1)'); });
L['shadow.png'] = layer(x => { x.beginPath(); x.arc(1, 1.6, ORB.collar, 0, TAU); x.fillStyle = '#000'; x.fill(); });
L['collar.png'] = layer(x => collar4(x));
{   // glass split: B = glass with col black, A+B = glass with col white
  const b = pix(glassFill('#000000')), w = pix(glassFill('#ffffff')), n = b.width * b.height;
  const mul = new ImageData(b.width, b.height), add = new ImageData(b.width, b.height);
  for (let i = 0; i < n; i++) {
    const cov = b.data[i * 4 + 3], B = b.data[i * 4], A = Math.max(0, Math.min(255, w.data[i * 4] - B));
    mul.data[i * 4] = mul.data[i * 4 + 1] = mul.data[i * 4 + 2] = A; mul.data[i * 4 + 3] = cov;
    add.data[i * 4] = add.data[i * 4 + 1] = add.data[i * 4 + 2] = 255; add.data[i * 4 + 3] = Math.round(B * cov / 255);
  }
  const put = d => { const c = document.createElement('canvas'); c.width = b.width; c.height = b.height; c.getContext('2d').putImageData(d, 0, 0); return c; };
  L['glass_mul.png'] = put(mul); L['glass_add.png'] = put(add);
}
L['murk.png'] = layer(x => { circleClip(x, r); x.beginPath(); x.ellipse(2.3, 2.9, 4.4, 2.3, .6, 0, TAU); x.fillStyle = 'rgba(0,0,0,.24)'; x.fill(); });
L['inner.png'] = layer(x => {
  circleClip(x, r);
  const h = x.createRadialGradient(0, 1, 0, 0, 1, r * .8); h.addColorStop(0, 'rgba(255,255,255,1)'); h.addColorStop(1, 'rgba(255,255,255,0)');
  x.fillStyle = h; x.fillRect(-r, -r, 2 * r, 2 * r);
});
L['shine.png'] = layer(x => { x.beginPath(); x.ellipse(-r * .4, -r * .46, r * .22, r * .1, -0.6, 0, TAU); x.fillStyle = 'rgba(255,255,255,.34)'; x.fill(); });
L['claws.png'] = layer(x => claws4(x));
L['open_shadow.png'] = layer(x => {
  circleClip(x, ORB.collar + .6);
  x.beginPath(); x.arc(0, 0, ORB.collar + 1, 0, TAU); x.arc(2.6, 3.0, ORB.collar + .2, 0, TAU, true); x.fillStyle = 'rgba(0,0,0,1)'; x.fill('evenodd');
});
L['rime.png'] = (() => {
  const c = document.createElement('canvas'); c.width = SZ * K; c.height = SZ * K * 8; const x = c.getContext('2d'); x.imageSmoothingEnabled = false;
  for (let k = 0; k < 8; k++) {
    const a = (k + 1) / 8; x.save(); x.translate(SZ, SZ * K * k + SZ); x.scale(K, K); circleClip(x, r);
    x.beginPath(); x.arc(0, 0, r - .4, 0, TAU); x.lineWidth = .8 + 1.8 * a; x.strokeStyle = 'rgba(226,246,255,1)'; x.stroke(); x.restore();
  }
  return c;
})();
L['collar_rime.png'] = layer(x => { x.beginPath(); x.arc(0, 0, (r + ORB.collar) / 2 + .2, 3.4, 5.1); x.lineWidth = .6; x.strokeStyle = 'rgba(226,246,255,1)'; x.stroke(); });
L['disc.png'] = layer(x => { x.beginPath(); x.arc(0, 0, r, 0, TAU); x.fillStyle = '#fff'; x.fill(); });
L['dot.png'] = (() => { const c = document.createElement('canvas'); c.width = c.height = 32; const x = c.getContext('2d'); x.beginPath(); x.arc(16, 16, 16, 0, TAU); x.fillStyle = '#fff'; x.fill(); return c; })();
// the stop stone, dark with a white cross (USER round 3b ruling; round3b/gen/orb.js stone(..., 'dark') with lib.js cross), 12 GUI px at K = 2
L['stone_dark.png'] = (() => { const c = document.createElement('canvas'); c.width = c.height = 24; const x = c.getContext('2d'); x.scale(2, 2); x.translate(6, 6);
  x.beginPath(); x.arc(0, 0, 3.6, 0, TAU); x.fillStyle = '#160c05'; x.fill();
  const g = x.createRadialGradient(-1, -1, 0, 0, 0, 3); g.addColorStop(0, '#5a5466'); g.addColorStop(1, '#1a1720');
  x.beginPath(); x.arc(0, 0, 2.9, 0, TAU); x.fillStyle = g; x.fill();
  x.lineCap = 'butt'; x.lineWidth = 1.2; x.strokeStyle = '#ffffff'; x.beginPath(); x.moveTo(-1.5, -1.5); x.lineTo(1.5, 1.5); x.moveTo(1.5, -1.5); x.lineTo(-1.5, 1.5); x.stroke();
  return c; })();

window.LAYERS = {}; for (const k in L) window.LAYERS[k] = L[k].toDataURL('image/png');
document.getElementById('out').textContent = JSON.stringify(window.LAYERS);
