'use strict';
// Prints the Java arrays CastleLibOrbTests compares OrbMath against: the drawing functions below are copied unchanged from
// docs/consults/castle-lib-menu-radial-tabs/round4/gen/orb4.js (h1, BT, tab, cycle4, breath4, shake4, airColour) and round3b/gen/orb.js (mix).
// Run: node tools/orb/expected.js
const TAU = Math.PI * 2;
function hex2(c) { const v = parseInt(c.slice(1), 16); return [(v >> 16) & 255, (v >> 8) & 255, v & 255]; }
function mix(a, b, f) { const x = hex2(a), y = hex2(b); return '#' + x.map((v, i) => Math.round(v + (y[i] - v) * f).toString(16).padStart(2, '0')).join(''); }
function h1(i, j) { const s = Math.sin(i * 127.1 + j * 311.7) * 43758.5453; return s - Math.floor(s); }
const BT = { k: [8, 6.6, 5.25, 3.9, 2.5], floor: [0, 0, 0, .08, .3], jd: [0, .03, .1, .25, .4] };
function tab(v, a) { const p = Math.min(3.999, Math.max(0, a * 4)), i = Math.floor(p); return v[i] + (v[i + 1] - v[i]) * (p - i); }
function cycle4(a) { return 8 * Math.pow(.15, a); }
function breath4(a, t) {
  const T = cycle4(a), n = Math.floor(t / T), p = t / T - n;
  const hf = .25 * Math.pow(1 - a, 2.5), he = .25 * Math.pow(1 - a, 1.5), r = 1 - 1.35 * a + 1.5 * a * a, rest = 1 - hf - he, tin = rest * r / (1 + r), tout = rest - tin;
  const ss = v => v * v * (3 - 2 * v);
  let lvl; if (p < tin) lvl = ss(p / tin); else if (p < tin + hf) lvl = 1; else if (p < tin + hf + tout) lvl = 1 - ss((p - tin - hf) / tout); else lvl = 0;
  const depth = 1 + tab(BT.jd, a) * (h1(n, 17) * 2 - 1), k = tab(BT.k, a), fl = tab(BT.floor, a);
  const hold = p >= tin && p < tin + hf;
  const u = (p >= tin + hf ? p - tin - hf : p + 1 - tin - hf) / (1 - hf);
  const build = hold ? fl : fl + (1 - fl) * (Math.exp(k * u) - 1) / (Math.exp(k) - 1);
  const since = ((p - tin + 1) % 1) * T, s = since / Math.max(hf * T, .5), decay = s < 1 ? fl + (1 - fl) * (1 - s) * (1 - s) : fl;
  return { lvl: lvl * depth, E: Math.min(1, Math.max(build, decay) * depth) };
}
function shake4(a, t) { return .6 * Math.sin(TAU * 8.3 * t) + .4 * Math.sin(TAU * 7.1 * t + 1.3); }
function airColour(t, way) {
  const f = Math.min(1, Math.abs(t) / 8), end = t < 0 ? '#2f7fe8' : '#e8362a';
  if (way === 'violet') return { col: mix('#6a3fb4', end, Math.pow(f, .9)), glow: .3 + .6 * Math.pow(f, 1.2) };
  return { col: mix('#5d5868', end, Math.pow(f, .8)), glow: Math.pow(f, 1.3) };
}
// the ruled maps (brief): Homeostatic's constants
const PARITY = 1.108, HEAT = 2.557, COLD = -0.3403614458, LOW = 1.554216868, WHIGH = 1.765963856;
const clamp = v => Math.min(1, Math.max(0, v));
const airOf = L => L >= PARITY ? 8 * clamp((L - PARITY) / (HEAT - PARITY)) : -8 * clamp((PARITY - L) / (PARITY - COLD));
const F = c => 25.27027027 + 44.86486486 * c;
const out = [];
out.push('// airColour: t, violet(0/1), r, g, b, glow');
[-8, -5, 0, 2, 8].forEach(t => ['quiet', 'violet'].forEach(w => { const c = airColour(t, w), v = hex2(c.col); out.push(`{${t}, ${w === 'violet' ? 1 : 0}, ${v[0]}, ${v[1]}, ${v[2]}, ${c.glow}},`); }));
out.push('// breath: a, phase, lvl, E');
[.25, .6, 1].forEach(a => [.1, 3.37, 11.8].forEach(ph => { const b = breath4(a, ph * cycle4(a)); out.push(`{${a}, ${ph}, ${b.lvl}, ${b.E}},`); }));
out.push('// cycle: a, seconds');
[0, .25, 1].forEach(a => out.push(`{${a}, ${cycle4(a)}},`));
out.push('// shake: a, t, v');
[[.5, 0.3], [1, 2.71]].forEach(q => out.push(`{${q[0]}, ${q[1]}, ${shake4(q[0], q[1])}},`));
out.push('// h1: i, j, v');
[[0, 1], [3, 17], [5, 9]].forEach(q => out.push(`{${q[0]}, ${q[1]}, ${h1(q[0], q[1])}},`));
out.push('// air from local L: L, t');
[PARITY, HEAT, COLD, (PARITY + HEAT) / 2, (PARITY + COLD) / 2, 3.5, -1].forEach(L => out.push(`{${L}, ${airOf(L)}},`));
out.push('// body: F, coldA(warn 96.6), hotA(warn 101.5); harm F low/high');
const harmC = F(LOW), harmH = F(WHIGH);
out.push(`// harmCold ${harmC} harmHot ${harmH}`);
[95, 96.6, 99, 101.5, 103, 104.5].forEach(f => out.push(`{${f}, ${clamp((96.6 - f) / (96.6 - harmC))}, ${clamp((f - 101.5) / (harmH - 101.5))}},`));
console.log(out.join('\n'));
