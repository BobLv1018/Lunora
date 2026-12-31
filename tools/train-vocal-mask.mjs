// node tools/train-vocal-mask.mjs (Node 24, no dependencies or network).
// Synthetic STFT mixtures only. This is a small statistical estimator of the
// vocal share in mid, not a source model fitted to recordings. A centered
// instrument and a singer can have indistinguishable features, especially in mono.
import { mkdirSync, writeFileSync } from 'node:fs';

const BINS = 512, INPUT = 8, HIDDEN = 16, EPS = 1e-12;
let seed;
function random() {
  seed ^= seed << 13;
  seed ^= seed >>> 17;
  seed ^= seed << 5;
  return (seed >>> 0) / 4294967296;
}
const between = (a, b) => a + (b - a) * random();
const bell = (f, center, width) => Math.exp(-0.5 * ((f - center) / width) ** 2);

// Each scene has one fixed sample rate, stereo field and set of sources.
// Add complex coefficients before taking powers, allowing phase cancellation.
// v = vocal mid, a = other mid, s = combined side.
function scene(mono, rate, emit) {
  const hz = rate / 1024;
  const [vr, vi, ar, ai, sr, si, power, history, stability] =
    Array.from({ length: 9 }, () => new Float64Array(BINS));
  const singer = random() < 0.12 ? 0 : between(0.62, 2.4);
  const pitch = between(96, 354), width = random() ** 2 * 0.24;
  const vowel1 = between(260, 890), vowel2 = between(930, 2450);
  const bass = between(40, 112), low = between(0.06, 1.4);
  const click = between(0, 34), kick = between(0, 34);
  const shape = between(0, 0.48), phase = random() * 6.28;
  const instruments = Array.from({ length: 1 + Math.floor(random() * 5) }, () => ({
    hz: between(80, 820), level: between(0.08, 0.92),
    pan: random() < 0.12 ? between(-0.08, 0.08) : between(-1, 1),
    rolloff: between(0.52, 1.7), phase: between(0, 6.28),
  }));
  function add(k, amp, pan, vocal) {
    const angle = random() * 2 * Math.PI;
    const r = amp * Math.cos(angle), i = amp * Math.sin(angle);
    if (vocal) { vr[k] += r; vi[k] += i; }
    else { ar[k] += r; ai[k] += i; }
    sr[k] += pan * r;
    si[k] += pan * i;
  }
  // Narrow spectral peaks with leakage into adjacent Hann-window bins.
  function peak(f, level, pan, vocal = false) {
    const center = f / hz;
    for (let k = Math.max(0, Math.ceil(center - 2)); k <= Math.min(BINS - 1, center + 2); k++)
      add(k, level * bell(k, center, 0.6), pan, vocal);
  }
  for (let t = 0; t < 36; t++) {
    for (const plane of [vr, vi, ar, ai, sr, si]) plane.fill(0);
    const f0 = pitch * (1 + 0.024 * Math.sin(t * 0.26) + between(-0.004, 0.004));
    const voice = singer * (1 - shape + shape * Math.cos(phase + t * 0.22));
    for (let h = 1; h * f0 < 10000; h++) {
      const f = f0 * h;
      const formant = 0.18 + bell(f, vowel1, 160) + 0.68 * bell(f, vowel2, 270)
        + 0.45 * bell(f, 2950, 340) + 0.16 * bell(f, 4100, 500);
      peak(f, voice * formant / Math.sqrt(h), between(-width, width), true);
    }
    for (const src of instruments) {
      const level = src.level * (0.7 + 0.3 * Math.sin(src.phase + t * 0.12));
      for (let h = 1; h * src.hz < 15000; h++)
        peak(h * src.hz, level / h ** src.rolloff, src.pan);
    }
    for (let h = 1; h <= 6; h++) peak(h * bass, low / h ** 1.9, 0.015);
    const thump = t < kick ? 0 : Math.exp((kick - t) / 3);
    peak(57 + 60 * thump, 2 * thump, 0);
    const transient = t < click ? 0 : Math.exp((click - t) / 2.8);
    const hiss = random() < 0.1 ? 0.021 * singer : 0.001 * voice;
    let max = EPS;
    for (let k = 0; k < BINS; k++) {
      const f = k * hz;
      add(k, hiss * bell(f, 6200, 1800) * random(), width, true);
      add(k, (0.02 + 0.14 * transient) * random() / (1 + f / 5000), between(-1, 1));
      add(k, (0.60 * transient + 0.13 * thump) * random() / (1 + f / 1900), 0.03);
      power[k] = (vr[k] + ar[k]) ** 2 + (vi[k] + ai[k]) ** 2;
      max = Math.max(max, power[k]);
    }
    for (let k = 0; k < BINS; k++) {
      const p = power[k], side = mono ? 0 : sr[k] ** 2 + si[k] ** 2;
      const center = p / (p + side + EPS);
      const onset = p / (p + history[k] + EPS);
      history[k] += 0.12 * (p - history[k]);
      stability[k] += 0.12 * (center - stability[k]);
      // Retain more audible bins while still training on the whole band.
      const amplitude = Math.sqrt(p / max);
      if (random() > 0.008 + 0.92 * amplitude) continue;
      let sum = 0, count = 0;
      for (let d = 2; d <= 6; d++) {
        if (k >= d) { sum += power[k - d]; count++; }
        if (k + d < BINS) { sum += power[k + d]; count++; }
      }
      const v = vr[k] ** 2 + vi[k] ** 2, a = ar[k] ** 2 + ai[k] ** 2;
      const f = k * hz;
      emit([Math.min(f / 1000, 1), Math.min(f / 10000, 1), center, amplitude,
        onset, p / (p + sum / count + EPS), stability[k], Number(mono)], v / (v + a + EPS));
    }
  }
}

function dataset(start, count) {
  seed = start;
  const rows = [];
  for (let i = 0; i < count; i++)
    scene(i % 4 === 0 || i % 4 === 3, i % 2 ? 44100 : 48000,
      (x, y) => rows.push({ x, y }));
  return rows;
}
const train = dataset(0x351a735c, 400);
const test = dataset(0xe6813d2, 80); // disjoint scenes, including their EMA warm-up
const B1 = INPUT * HIDDEN, W2 = B1 + HIDDEN, B2 = W2 + HIDDEN;
const weights = new Float64Array(B2 + 1), hidden = new Float64Array(HIDDEN);
seed = 0x5592c351;
for (let j = 0; j < B1; j++) weights[j] = between(-0.55, 0.55);
for (let j = W2; j < B2; j++) weights[j] = between(-0.45, 0.45);
function predict(x) {
  let z = weights[B2];
  for (let j = 0; j < HIDDEN; j++) {
    let a = weights[B1 + j];
    for (let i = 0; i < INPUT; i++) a += weights[j * INPUT + i] * x[i];
    hidden[j] = Math.max(0, a);
    z += hidden[j] * weights[W2 + j];
  }
  return 1 / (1 + Math.exp(-z));
}

// Adam on cross entropy with soft labels. Shuffle independently every epoch.
const grad = new Float64Array(weights.length), m = grad.slice(), s = grad.slice();
const batch = 192;
let step = 0;
for (let epoch = 0; epoch < 16; epoch++) {
  for (let i = train.length - 1; i > 0; i--) {
    const j = Math.floor(random() * (i + 1));
    [train[i], train[j]] = [train[j], train[i]];
  }
  for (let start = 0; start < train.length; start += batch) {
    grad.fill(0);
    const end = Math.min(start + batch, train.length);
    for (let row = start; row < end; row++) {
      const { x, y } = train[row];
      const error = predict(x) - y;
      grad[B2] += error;
      for (let j = 0; j < HIDDEN; j++) {
        if (!hidden[j]) continue;
        grad[W2 + j] += hidden[j] * error;
        const delta = error * weights[W2 + j];
        grad[B1 + j] += delta;
        for (let i = 0; i < INPUT; i++) grad[j * INPUT + i] += delta * x[i];
      }
    }
    step++;
    const alpha = 0.009 * (1 - epoch / 17) * Math.sqrt(1 - 0.999 ** step) / (1 - 0.9 ** step);
    for (let i = 0; i < weights.length; i++) {
      const g = grad[i] / (end - start);
      m[i] = 0.9 * m[i] + 0.1 * g;
      s[i] = 0.999 * s[i] + 0.001 * g * g;
      weights[i] -= alpha * m[i] / (Math.sqrt(s[i]) + 1e-8);
    }
  }
}
for (let j = 0; j < weights.length; j++) weights[j] = Math.fround(weights[j]);
console.log('Synthetic bins:', train.length, 'training,', test.length, 'held out');
for (const mono of [0, 1]) {
  const include = row => row.x[7] === mono;
  const group = train.filter(include);
  const constant = group.reduce((total, row) => total + row.y, 0) / group.length;
  let loss = 0, baseline = 0, count = 0;
  for (const row of test) {
    if (!include(row)) continue;
    count++;
    baseline += (constant - row.y) ** 2;
    loss += (predict(row.x) - row.y) ** 2;
  }
  console.log(mono ? 'mono' : 'stereo', 'mask RMSE', Math.sqrt(loss / count).toFixed(5),
    'constant baseline', Math.sqrt(baseline / count).toFixed(5), 'bins', count);
  if (!(loss < baseline)) throw Error('Model failed synthetic validation');
}

// Keep one shared parameter vector. The native NNAPI and Kotlin CPU paths
// both consume [16x8 row-major weights, 16 biases, 1x16 weights, 1 bias].
const lines = [
  '// Generated by node tools/train-vocal-mask.mjs from synthetic spectra only.',
  'package com.lladlam.melox.playback.karaoke',
  '',
  'internal val vocalWeights = floatArrayOf(',
];
for (let i = 0; i < weights.length; i += INPUT) {
  const chunk = Array.from(weights.slice(i, i + INPUT), x => x.toPrecision(9) + 'f');
  lines.push('    ' + chunk.join(', ') + ',');
}
lines.push(')', '');
const folder = new URL('../app/src/main/kotlin/com/lladlam/melox/playback/karaoke/', import.meta.url);
mkdirSync(folder, { recursive: true });
writeFileSync(new URL('VocalWeights.kt', folder), lines.join('\n'));
