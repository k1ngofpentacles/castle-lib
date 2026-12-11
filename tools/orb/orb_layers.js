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
    // orbA's glass (iris-blockout/gen/iris5.js, USER 2026-12-11): firmer gradient, no murk
    const g = x.createRadialGradient(-r * .38, -r * .42, r * .08, 0, 0, r);
    g.addColorStop(0, mix(col, '#ffffff', .28)); g.addColorStop(.5, col); g.addColorStop(1, mix(col, '#000000', .58));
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
// orbA (iris5.js): one hard highlight with a white pin; a bounce crescent on the side away from the light; the talons' shadows on the glass
L['shine.png'] = layer(x => {
  x.beginPath(); x.ellipse(-r * .38, -r * .44, r * .2, r * .11, -0.62, 0, TAU); x.fillStyle = 'rgba(255,255,255,.55)'; x.fill();
  x.fillStyle = '#ffffff'; x.fillRect(-r * .44 - .25, -r * .48 - .25, .5, .5);
});
L['bounce.png'] = layer(x => { circleClip(x, r); x.beginPath(); x.arc(0, 0, r - .55, .15, 1.45); x.lineWidth = .7; x.strokeStyle = 'rgba(220,214,236,.22)'; x.stroke(); });
function silhouette(c) {   // a black copy of a canvas (keeps its alpha)
  const s = document.createElement('canvas'); s.width = c.width; s.height = c.height; const y = s.getContext('2d'); y.drawImage(c, 0, 0);
  y.globalCompositeOperation = 'source-in'; y.fillStyle = '#000'; y.fillRect(0, 0, s.width, s.height); return s;
}
L['claw_shadow.png'] = layer(x => {
  const cl = silhouette(layer(y => claws4(y)));
  circleClip(x, r);
  x.globalAlpha = .22; x.drawImage(cl, -SZ / 2 + 1.3, -SZ / 2 + 1.6, SZ, SZ);
  x.globalAlpha = .45; x.drawImage(cl, -SZ / 2 + .6, -SZ / 2 + .8, SZ, SZ);
  x.globalAlpha = 1;
  [-90, 30, 150].forEach(d => {   // contact shadow at each tip (claws4's tip: radius r - 3.4, angle d + .34)
    const a = d * Math.PI / 180 + .34, tx = Math.cos(a) * (r - 3.4), ty = Math.sin(a) * (r - 3.4);
    const h = x.createRadialGradient(tx + .3, ty + .4, 0, tx + .3, ty + .4, 1.6); h.addColorStop(0, 'rgba(0,0,0,.45)'); h.addColorStop(1, 'rgba(0,0,0,0)');
    x.fillStyle = h; x.fillRect(tx - 2, ty - 2, 4.5, 4.5);
  });
});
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

// ---- iris menu layers (round 2, USER 2026-12-11): copied from docs/consults/castle-lib-menu-radial-tabs/iris-blockout/gen/iris2.js and iris.js (pits, bronzeRing)
const R2 = { lipIn: 9.0, chanIn: 9.4, chanOut: 11.6, houseOut: 13.2, glassIn: 13.8, glassOut: 24.2, rimOut: 25.6, itemR: 19.0, icon: 9 };
function pits(x, rIn, rOut, n, seed) {
  for (let i = 0; i < n; i++) {
    const a = h1(i, seed) * TAU, rr = rIn + (rOut - rIn) * h1(i, seed + 2);
    x.fillStyle = i % 3 ? 'rgba(8,6,5,.85)' : 'rgba(86,146,124,.9)';
    x.fillRect(Math.round(Math.cos(a) * rr * 2) / 2 - .25, Math.round(Math.sin(a) * rr * 2) / 2 - .25, .5, .5);
  }
}
function bronzeRing(x, rIn, rOut) {
  x.beginPath(); x.arc(0, 0, rOut + .5, 0, TAU); x.arc(0, 0, rIn - .5, 0, TAU, true); x.fillStyle = '#0a0807'; x.fill('evenodd');
  const g = x.createLinearGradient(-rOut, -rOut, rOut, rOut); g.addColorStop(0, '#a0855a'); g.addColorStop(.3, '#5e4932'); g.addColorStop(.65, '#2b221a'); g.addColorStop(1, '#15100c');
  x.beginPath(); x.arc(0, 0, rOut, 0, TAU); x.arc(0, 0, rIn, 0, TAU, true); x.fillStyle = g; x.fill('evenodd');
}
// a square canvas of `gui` GUI px (2 texels each) with the pivot (GUI origin) at the canvas centre
function centred(gui, fn) {
  const c = document.createElement('canvas'); c.width = c.height = gui * K;
  const x = c.getContext('2d', { willReadFrequently: true }); x.imageSmoothingEnabled = false; x.scale(K, K); x.translate(gui / 2, gui / 2); fn(x); return c;
}
const MOAT_GUI = 34, IRIS_GUI = 58, SOCK_GUI = 24;   // 68, 116, 48 texels
L['moat.png'] = centred(MOAT_GUI, x => {
  x.beginPath(); x.arc(0, 0, R2.chanOut, 0, TAU); x.arc(0, 0, R2.chanIn, 0, TAU, true); x.fillStyle = '#060508'; x.fill('evenodd');
  for (let i = 0; i < 18; i++) {
    const a = i / 18 * TAU, c = Math.cos(a), s = Math.sin(a);
    x.beginPath(); x.moveTo(c * R2.chanIn, s * R2.chanIn); x.lineTo(c * R2.chanOut, s * R2.chanOut);
    x.lineWidth = .5; x.strokeStyle = s < 0 ? 'rgba(20,15,10,.9)' : 'rgba(96,76,50,.75)'; x.stroke();
  }
  bronzeRing(x, R2.chanOut, R2.houseOut); pits(x, R2.chanOut, R2.houseOut, 14, 9);
  bronzeRing(x, R2.lipIn, R2.chanIn);
  // depth (iris4.js moatDepth, USER 2026-12-11): housing bevel lit upper left and shaded lower right; the channel's upper-left
  // outer wall in the lip's shadow, its lower-right outer wall catching light
  x.save(); x.beginPath(); x.arc(0, 0, R2.houseOut, 0, TAU); x.arc(0, 0, R2.chanOut, 0, TAU, true); x.clip('evenodd');
  const b = x.createLinearGradient(-R2.houseOut, -R2.houseOut, R2.houseOut, R2.houseOut);
  b.addColorStop(0, 'rgba(255,236,200,.22)'); b.addColorStop(.5, 'rgba(0,0,0,0)'); b.addColorStop(1, 'rgba(0,0,0,.38)');
  x.fillStyle = b; x.fillRect(-MOAT_GUI, -MOAT_GUI, 2 * MOAT_GUI, 2 * MOAT_GUI); x.restore();
  x.save(); x.beginPath(); x.arc(0, 0, R2.chanOut, 0, TAU); x.arc(0, 0, R2.chanIn, 0, TAU, true); x.clip('evenodd');
  x.beginPath(); x.arc(0, 0, R2.chanOut - .4, 3.3, 5.0); x.lineWidth = 1.2; x.strokeStyle = 'rgba(0,0,0,.55)'; x.stroke();
  x.beginPath(); x.arc(0, 0, R2.chanOut - .35, .2, 1.4); x.lineWidth = .6; x.strokeStyle = 'rgba(170,140,96,.45)'; x.stroke();
  x.restore();
});
L['ember.png'] = centred(MOAT_GUI, x => {   // white; the code tints (255,110,40) and sets alpha .18 + .10 sin(1.7 t)
  x.beginPath(); x.arc(0, 0, (R2.chanIn + R2.chanOut) / 2, 0, TAU); x.lineWidth = .7; x.strokeStyle = '#ffffff'; x.stroke();
});
L['light.png'] = (() => {   // one glow light, 12 x 12 texels = 6 GUI px; halo and core white (code tints, scales by the pulse p), socket dark
  const c = document.createElement('canvas'); c.width = c.height = 12; const x = c.getContext('2d'); x.scale(K, K); x.translate(3, 3); x.imageSmoothingEnabled = false;
  halo(x, 0, 0, 2.2, 'rgba(255,255,255,.55)');
  x.fillStyle = '#2a1c10'; x.fillRect(-.5, -.5, 1, 1);
  x.fillStyle = '#ffffff'; x.fillRect(-.25, -.25, .5, .5);
  return c;
})();
L['iris_glass.png'] = centred(IRIS_GUI, x => {   // the open glass at u = 1 (alpha factor 1)
  const gg = x.createRadialGradient(0, 0, R2.glassIn, 0, 0, R2.glassOut);
  gg.addColorStop(0, 'rgba(170,190,205,.42)'); gg.addColorStop(.35, 'rgba(110,128,150,.30)'); gg.addColorStop(1, 'rgba(46,52,70,.62)');
  x.beginPath(); x.arc(0, 0, R2.glassOut, 0, TAU); x.arc(0, 0, R2.glassIn, 0, TAU, true); x.fillStyle = gg; x.fill('evenodd');
});
L['iris_fibres.png'] = centred(IRIS_GUI, x => {   // fibres, collarette and the glass light at fa = 1
  const gOut = R2.glassOut;
  x.save(); x.beginPath(); x.arc(0, 0, gOut, 0, TAU); x.arc(0, 0, R2.glassIn, 0, TAU, true); x.clip('evenodd');
  for (let i = 0; i < 60; i++) {
    const a = i / 60 * TAU + h1(i, 4) * .03, wob = (h1(i, 6) - .5) * .12;
    x.beginPath(); x.moveTo(Math.cos(a) * R2.glassIn, Math.sin(a) * R2.glassIn);
    x.quadraticCurveTo(Math.cos(a + wob) * (R2.glassIn + 4.5), Math.sin(a + wob) * (R2.glassIn + 4.5), Math.cos(a - wob) * gOut, Math.sin(a - wob) * gOut);
    x.lineWidth = .5; x.strokeStyle = i % 2 ? 'rgba(220,232,240,.13)' : 'rgba(10,12,20,.18)'; x.stroke();
  }
  x.beginPath(); x.arc(0, 0, R2.glassIn + 2.4, 0, TAU); x.lineWidth = .7; x.strokeStyle = 'rgba(214,226,236,.22)'; x.stroke();
  x.beginPath(); x.arc(0, 0, gOut - 1.8, 3.6, 5.2); x.lineWidth = 1.2; x.strokeStyle = 'rgba(255,255,255,.30)'; x.stroke();
  x.restore();
});
// the iris's silhouette for the depth pass (iris4.js silhouette(ir, .38)): the glass annulus at the glass's own alpha, the rim opaque,
// black; the code scales it with the unfold and tints its alpha. Inner edge tucks under the housing.
L['iris_shadow.png'] = centred(IRIS_GUI, x => {
  const gg = x.createRadialGradient(0, 0, R2.glassIn, 0, 0, R2.glassOut);
  gg.addColorStop(0, 'rgba(0,0,0,.42)'); gg.addColorStop(.35, 'rgba(0,0,0,.30)'); gg.addColorStop(1, 'rgba(0,0,0,.62)');
  x.beginPath(); x.arc(0, 0, R2.glassOut, 0, TAU); x.arc(0, 0, R2.houseOut - .7, 0, TAU, true); x.fillStyle = gg; x.fill('evenodd');
  x.beginPath(); x.arc(0, 0, R2.rimOut + .35, 0, TAU); x.arc(0, 0, R2.glassOut - .05, 0, TAU, true); x.fillStyle = '#000'; x.fill('evenodd');
});
// the brass tick at the top of the dial (replaces the socket, USER 2026-12-11): a short wedge, 3 px long, 2.4 px wide at its base,
// pointing up (outward); base at canvas y = +1.5, tip at -1.5; bronze gradient, dark outline, lit edge upper left. 8 GUI px canvas.
L['tick.png'] = centred(8, x => {
  x.beginPath(); x.moveTo(-1.2, 1.5); x.lineTo(1.2, 1.5); x.lineTo(0, -1.5); x.closePath();
  const g = x.createLinearGradient(-1.2, -1.5, 1.2, 1.5); g.addColorStop(0, '#c0a06a'); g.addColorStop(.5, '#6a5236'); g.addColorStop(1, '#2b221a');
  x.fillStyle = g; x.fill(); x.lineJoin = 'miter'; x.lineWidth = .4; x.strokeStyle = '#0a0807'; x.stroke();
  x.beginPath(); x.moveTo(-1.0, 1.2); x.lineTo(-.05, -1.15); x.lineWidth = .3; x.strokeStyle = 'rgba(255,236,190,.55)'; x.stroke();
});
L['blade.png'] =centred(IRIS_GUI, x => {   // one blade at u = 1: 22 degrees of the rim, centred straight up (pivot = canvas centre)
  const rOut = R2.rimOut, bIn = R2.glassOut, a = -Math.PI / 2, span = 22 * Math.PI / 180, a0 = a - span / 2, a1 = a + span / 2;
  x.beginPath(); x.arc(0, 0, rOut + .5, a0, a1); x.arc(0, 0, Math.max(R2.houseOut - .4, bIn - .5), a1, a0, true); x.closePath(); x.fillStyle = '#0a0807'; x.fill();
  const g = x.createLinearGradient(-rOut, -rOut, rOut, rOut); g.addColorStop(0, '#a0855a'); g.addColorStop(.3, '#5e4932'); g.addColorStop(.65, '#2b221a'); g.addColorStop(1, '#15100c');
  x.beginPath(); x.arc(0, 0, rOut, a0 + .02, a1 - .02); x.arc(0, 0, Math.max(R2.houseOut, bIn), a1 - .02, a0 + .02, true); x.closePath(); x.fillStyle = g; x.fill();
});
L['rim_pits.png'] = centred(IRIS_GUI, x => pits(x, R2.glassOut, R2.rimOut, 20, 3));
// the rim when the blades have closed (u = 1): the eight 45-degree blades exactly as iris2.js draws them, the light fixed to
// the screen as on the approved sheet, with the pits; drawn instead of the turning blades once u > .98
L['rim_open.png'] = centred(IRIS_GUI, x => {
  const rOut = R2.rimOut, bIn = R2.glassOut, span = 45 * Math.PI / 180;
  for (let i = 0; i < 8; i++) {
    const a = i / 8 * TAU - Math.PI / 2, a0 = a - span / 2, a1 = a + span / 2;
    x.beginPath(); x.arc(0, 0, rOut + .5, a0, a1); x.arc(0, 0, Math.max(R2.houseOut - .4, bIn - .5), a1, a0, true); x.closePath(); x.fillStyle = '#0a0807'; x.fill();
    const g = x.createLinearGradient(-rOut, -rOut, rOut, rOut); g.addColorStop(0, '#a0855a'); g.addColorStop(.3, '#5e4932'); g.addColorStop(.65, '#2b221a'); g.addColorStop(1, '#15100c');
    x.beginPath(); x.arc(0, 0, rOut, a0 + .02, a1 - .02); x.arc(0, 0, Math.max(R2.houseOut, bIn), a1 - .02, a0 + .02, true); x.closePath(); x.fillStyle = g; x.fill();
  }
  pits(x, R2.glassOut, R2.rimOut, 20, 3);
});
L['socket.png'] = centred(SOCK_GUI, x => {   // socket2 at the pivot: cup, talons (no halo: USER 2026-12-11, the glow over the picked icon is unneeded)
  const r = R2.icon / 2 + 1.8;
  x.beginPath(); x.arc(0, 0, r + .8, 0, TAU); x.arc(0, 0, r - .5, 0, TAU, true); x.fillStyle = '#0a0807'; x.fill('evenodd');
  const g = x.createLinearGradient(-r, -r, r, r); g.addColorStop(0, '#c0a06a'); g.addColorStop(.5, '#6a5236'); g.addColorStop(1, '#2b221a');
  x.beginPath(); x.arc(0, 0, r + .45, 0, TAU); x.arc(0, 0, r - .25, 0, TAU, true); x.fillStyle = g; x.fill('evenodd');
  [-1, 1].forEach(s => {
    const bx = s * r * .62, by = -r - .3;
    x.beginPath(); x.moveTo(bx - s * 1.3, by - 1.4); x.lineTo(bx + s * 1.0, by - .8); x.lineTo(bx + s * .1, by + 2.2); x.closePath();
    x.fillStyle = '#3a2d20'; x.fill(); x.lineWidth = .4; x.strokeStyle = '#0a0807'; x.stroke();
  });
});


// ---- the woven rim (USER 2026-12-11, iris round 3: "like the Chinese finger traps but as a brass rim") --------------------
// Copied from docs/consults/castle-lib-menu-radial-tabs/iris-blockout/gen/iris3.js (braid, braidWidth). One woven band that
// slides out from under the housing and stretches; its strands keep their length (36 cells), so width follows from size.
// braid_strip.png: BRAID_FRAMES frames of IRIS_GUI x IRIS_GUI GUI px stacked downward; frame k is the band at u = (k + 1) / BRAID_FRAMES
// (u = eased unfold), its fade-in (alpha min(1, 6u)) baked in. The renderer picks the frame nearest its u.
const CELLS = 36, BRAID_FRAMES = 32;
const BRAID_OPEN_MID = (R2.glassOut + R2.rimOut) / 2, BRAID_OPEN_W = R2.rimOut - R2.glassOut;
const BRAID_L = Math.hypot(TAU * BRAID_OPEN_MID / CELLS, BRAID_OPEN_W);
function braidWidth(rMid) { const c = TAU * rMid / CELLS; return Math.sqrt(Math.max(0, BRAID_L * BRAID_L - c * c)); }
function braid(x, rMid, phase, alpha) {
  const W = Math.min(braidWidth(rMid), 4.6), rIn = rMid - W / 2, rOut = rMid + W / 2, d = TAU / CELLS / 2;
  const sw = Math.max(.55, Math.min(1.0, W * .32));
  const pt = (j, out) => { const a = phase + j * d - Math.PI / 2, r = out ? rOut : rIn; return [Math.cos(a) * r, Math.sin(a) * r]; };
  const g = x.createLinearGradient(-rOut, -rOut, rOut, rOut); g.addColorStop(0, '#d8b878'); g.addColorStop(.35, '#9a7a48'); g.addColorStop(.7, '#5a4428'); g.addColorStop(1, '#2a1e12');
  x.save(); x.globalAlpha = alpha;
  x.beginPath(); x.arc(0, 0, rOut + .35, 0, TAU); x.arc(0, 0, Math.max(0, rIn - .35), 0, TAU, true); x.fillStyle = 'rgba(10,8,7,.55)'; x.fill('evenodd');
  const seg = (fam, j) => {
    const a = pt(j, (j + fam) % 2 === 0), b = pt(j + 1, (j + 1 + fam) % 2 === 0);
    x.beginPath(); x.moveTo(a[0], a[1]); x.lineTo(b[0], b[1]);
    x.lineWidth = sw + .5; x.strokeStyle = '#0a0807'; x.stroke();
    x.lineWidth = sw; x.strokeStyle = g; x.stroke();
    x.lineWidth = Math.max(.25, sw * .3); x.strokeStyle = 'rgba(255,236,190,.35)'; x.stroke();
  };
  x.lineCap = 'round';
  const N = CELLS * 2;
  for (let j = 0; j < N; j += 2) seg(0, j);
  for (let j = 0; j < N; j++) seg(1, j);
  for (let j = 1; j < N; j += 2) seg(0, j);
  x.restore();
}
L['braid_strip.png'] = (() => {
  const c = document.createElement('canvas'); c.width = IRIS_GUI * K; c.height = IRIS_GUI * K * BRAID_FRAMES;
  const x = c.getContext('2d', { willReadFrequently: true }); x.imageSmoothingEnabled = false; x.scale(K, K);
  const hidden = R2.houseOut - 1.2;
  for (let k = 0; k < BRAID_FRAMES; k++) {
    const u = (k + 1) / BRAID_FRAMES, rMid = hidden + (BRAID_OPEN_MID - hidden) * u;
    x.save(); x.translate(IRIS_GUI / 2, IRIS_GUI / 2 + k * IRIS_GUI);
    x.beginPath(); x.rect(-IRIS_GUI / 2, -IRIS_GUI / 2, IRIS_GUI, IRIS_GUI); x.clip();
    braid(x, rMid, (1 - u) * TAU / CELLS * .5, Math.min(1, u * 6));
    x.restore();
  }
  return c;
})();

window.LAYERS = {}; for (const k in L) window.LAYERS[k] = L[k].toDataURL('image/png');
document.getElementById('out').textContent = JSON.stringify(window.LAYERS);
