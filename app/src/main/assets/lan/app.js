'use strict';

/* ============================================================
 * 0. 会话状态
 * ============================================================ */
const BOXKEY_CFG = (typeof window !== 'undefined' && window.__BOXKEY_CONFIG__) ? window.__BOXKEY_CONFIG__ : {};
const SALT = b64Dec(String(BOXKEY_CFG.salt || ''));
const ITERS = Number(BOXKEY_CFG.iterations) || 20000;
const INITIAL_ALLOW_PUSH = !!BOXKEY_CFG.allowPush;

const state = {
  keys: null,
  token: null,
  vault: null,
  allowPush: INITIAL_ALLOW_PUSH,
  nav: 'all',
  group: null,
  query: '',
  sort: 'default',
  selectedId: null,
  visible: [],
  detailOpen: false,
  drawerOpen: false,
  revealed: new Set(),
  aiKey: {},
  aiModel: {},
  aiSnippet: {},
  varValues: {},
  notesMode: {},
  totpQuery: '',
  totpBusy: false,
  totpRetryAt: 0,
  pushKind: 'prompt',
  pushHistory: [],
  pairing: false,
  sessionEndsAt: 0,
  toastTimer: 0,
  modal: null,
  totpRings: [],
  lastFocus: null
};

/* ============================================================
 * 1. 纯 JS 密码学（与 Kotlin LanCrypto 逐字节一致，逻辑保持原样）
 * ============================================================ */

function rotr32(x, n) {
  return ((x >>> n) | (x << (32 - n))) >>> 0;
}

function rotl32(x, n) {
  return ((x << n) | (x >>> (32 - n))) >>> 0;
}

const K256 = [
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
  0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
  0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
  0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
  0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
];

function sha256(data) {
  const len = data.length;
  const total = Math.ceil((len + 9) / 64) * 64;
  const buffer = new Uint8Array(total);
  buffer.set(data);
  buffer[len] = 0x80;
  const view = new DataView(buffer.buffer);
  const bitsHi = Math.floor(len / 536870912);
  const bitsLo = (len * 8) >>> 0;
  view.setUint32(total - 8, bitsHi, false);
  view.setUint32(total - 4, bitsLo, false);

  let h0 = 0x6a09e667;
  let h1 = 0xbb67ae85;
  let h2 = 0x3c6ef372;
  let h3 = 0xa54ff53a;
  let h4 = 0x510e527f;
  let h5 = 0x9b05688c;
  let h6 = 0x1f83d9ab;
  let h7 = 0x5be0cd19;

  const w = new Uint32Array(64);
  for (let offset = 0; offset < total; offset += 64) {
    for (let i = 0; i < 16; i++) {
      w[i] = view.getUint32(offset + i * 4, false);
    }
    for (let i = 16; i < 64; i++) {
      const x = w[i - 15];
      const y = w[i - 2];
      const s0 = rotr32(x, 7) ^ rotr32(x, 18) ^ (x >>> 3);
      const s1 = rotr32(y, 17) ^ rotr32(y, 19) ^ (y >>> 10);
      w[i] = (w[i - 16] + s0 + w[i - 7] + s1) >>> 0;
    }

    let a = h0, b = h1, c = h2, d = h3, e = h4, f = h5, g = h6, h = h7;
    for (let i = 0; i < 64; i++) {
      const s1 = rotr32(e, 6) ^ rotr32(e, 11) ^ rotr32(e, 25);
      const ch = (e & f) ^ ((~e) & g);
      const t1 = (h + s1 + ch + K256[i] + w[i]) >>> 0;
      const s0 = rotr32(a, 2) ^ rotr32(a, 13) ^ rotr32(a, 22);
      const maj = (a & b) ^ (a & c) ^ (b & c);
      const t2 = (s0 + maj) >>> 0;
      h = g;
      g = f;
      f = e;
      e = (d + t1) >>> 0;
      d = c;
      c = b;
      b = a;
      a = (t1 + t2) >>> 0;
    }
    h0 = (h0 + a) >>> 0;
    h1 = (h1 + b) >>> 0;
    h2 = (h2 + c) >>> 0;
    h3 = (h3 + d) >>> 0;
    h4 = (h4 + e) >>> 0;
    h5 = (h5 + f) >>> 0;
    h6 = (h6 + g) >>> 0;
    h7 = (h7 + h) >>> 0;
  }

  const out = new Uint8Array(32);
  const outView = new DataView(out.buffer);
  outView.setUint32(0, h0, false);
  outView.setUint32(4, h1, false);
  outView.setUint32(8, h2, false);
  outView.setUint32(12, h3, false);
  outView.setUint32(16, h4, false);
  outView.setUint32(20, h5, false);
  outView.setUint32(24, h6, false);
  outView.setUint32(28, h7, false);
  return out;
}

function concat2(a, b) {
  const out = new Uint8Array(a.length + b.length);
  out.set(a, 0);
  out.set(b, a.length);
  return out;
}

function concat3(a, b, c) {
  const out = new Uint8Array(a.length + b.length + c.length);
  out.set(a, 0);
  out.set(b, a.length);
  out.set(c, a.length + b.length);
  return out;
}

function hmacSha256(key, data) {
  let k = key;
  if (k.length > 64) k = sha256(k);
  const ipad = new Uint8Array(64);
  const opad = new Uint8Array(64);
  ipad.fill(0x36);
  opad.fill(0x5c);
  for (let i = 0; i < k.length; i++) {
    ipad[i] = ipad[i] ^ k[i];
    opad[i] = opad[i] ^ k[i];
  }
  const inner = sha256(concat2(ipad, data));
  return sha256(concat2(opad, inner));
}

function pbkdf2HmacSha256(password, salt, iterations, dkLen) {
  const hLen = 32;
  const blockCount = Math.ceil(dkLen / hLen);
  const out = new Uint8Array(dkLen);
  let offset = 0;
  for (let block = 1; block <= blockCount; block++) {
    const input = new Uint8Array(salt.length + 4);
    input.set(salt, 0);
    input[salt.length] = (block >>> 24) & 255;
    input[salt.length + 1] = (block >>> 16) & 255;
    input[salt.length + 2] = (block >>> 8) & 255;
    input[salt.length + 3] = block & 255;

    let u = hmacSha256(password, input);
    const t = new Uint8Array(u);
    for (let round = 1; round < iterations; round++) {
      u = hmacSha256(password, u);
      for (let i = 0; i < hLen; i++) t[i] = t[i] ^ u[i];
    }
    const take = Math.min(hLen, dkLen - offset);
    out.set(t.subarray(0, take), offset);
    offset += take;
  }
  return out;
}

function le32(bytes, offset) {
  return (bytes[offset] | (bytes[offset + 1] << 8) | (bytes[offset + 2] << 16) | (bytes[offset + 3] << 24)) >>> 0;
}

function quarterRound(x, a, b, c, d) {
  x[a] = (x[a] + x[b]) >>> 0;
  x[d] = rotl32(x[d] ^ x[a], 16);
  x[c] = (x[c] + x[d]) >>> 0;
  x[b] = rotl32(x[b] ^ x[c], 12);
  x[a] = (x[a] + x[b]) >>> 0;
  x[d] = rotl32(x[d] ^ x[a], 8);
  x[c] = (x[c] + x[d]) >>> 0;
  x[b] = rotl32(x[b] ^ x[c], 7);
}

function chacha20Block(key, counter, nonce) {
  const state = new Uint32Array(16);
  state[0] = 0x61707865;
  state[1] = 0x3320646e;
  state[2] = 0x79622d32;
  state[3] = 0x6b206574;
  for (let i = 0; i < 8; i++) state[4 + i] = le32(key, i * 4);
  state[12] = counter >>> 0;
  for (let i = 0; i < 3; i++) state[13 + i] = le32(nonce, i * 4);

  const x = new Uint32Array(16);
  x.set(state);
  for (let i = 0; i < 10; i++) {
    quarterRound(x, 0, 4, 8, 12);
    quarterRound(x, 1, 5, 9, 13);
    quarterRound(x, 2, 6, 10, 14);
    quarterRound(x, 3, 7, 11, 15);
    quarterRound(x, 0, 5, 10, 15);
    quarterRound(x, 1, 6, 11, 12);
    quarterRound(x, 2, 7, 8, 13);
    quarterRound(x, 3, 4, 9, 14);
  }
  for (let i = 0; i < 16; i++) x[i] = (x[i] + state[i]) >>> 0;

  const out = new Uint8Array(64);
  const view = new DataView(out.buffer);
  for (let i = 0; i < 16; i++) view.setUint32(i * 4, x[i], true);
  return out;
}

function chacha20Xor(key, counter, nonce, data) {
  const out = new Uint8Array(data.length);
  let blockCounter = counter >>> 0;
  let offset = 0;
  while (offset < data.length) {
    const block = chacha20Block(key, blockCounter, nonce);
    const take = Math.min(64, data.length - offset);
    for (let i = 0; i < take; i++) out[offset + i] = data[offset + i] ^ block[i];
    offset += take;
    blockCounter = (blockCounter + 1) >>> 0;
  }
  return out;
}

function b64Enc(bytes) {
  let text = '';
  for (let i = 0; i < bytes.length; i += 0x8000) {
    text += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
  }
  return btoa(text);
}

function b64Dec(text) {
  const binary = atob(text);
  const out = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) out[i] = binary.charCodeAt(i);
  return out;
}

function constantTimeEqual(a, b) {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
  return diff === 0;
}

function seal(sessionKeys, obj, aadText) {
  const plaintext = new TextEncoder().encode(JSON.stringify(obj));
  const nonce = new Uint8Array(12);
  crypto.getRandomValues(nonce);
  const ciphertext = chacha20Xor(sessionKeys.encKey, 1, nonce, plaintext);
  const aad = new TextEncoder().encode(aadText || '');
  const mac = hmacSha256(sessionKeys.macKey, concat3(nonce, ciphertext, aad));
  return { n: b64Enc(nonce), c: b64Enc(ciphertext), m: b64Enc(mac) };
}

function openEnvelope(sessionKeys, envelope, aadText) {
  if (!envelope || typeof envelope.n !== 'string' || typeof envelope.c !== 'string' || typeof envelope.m !== 'string') {
    throw new Error('密文信封无效');
  }
  const nonce = b64Dec(envelope.n);
  const ciphertext = b64Dec(envelope.c);
  const providedMac = b64Dec(envelope.m);
  if (nonce.length !== 12 || providedMac.length !== 32) throw new Error('密文信封无效');
  const aad = new TextEncoder().encode(aadText || '');
  const expectedMac = hmacSha256(sessionKeys.macKey, concat3(nonce, ciphertext, aad));
  if (!constantTimeEqual(expectedMac, providedMac)) throw new Error('MAC 校验失败');
  const plaintext = chacha20Xor(sessionKeys.encKey, 1, nonce, ciphertext);
  return JSON.parse(new TextDecoder().decode(plaintext));
}

async function deriveKeys(pin) {
  const password = new TextEncoder().encode(pin);
  const derived = pbkdf2HmacSha256(password, SALT, ITERS, 64);
  const result = {
    encKey: derived.slice(0, 32),
    macKey: derived.slice(32, 64)
  };
  derived.fill(0);
  return result;
}

/* ============================================================
 * 2. SVG 图标（Lucide 风格，全部内联，无外部依赖）
 * ============================================================ */
const SVG_NS = 'http://www.w3.org/2000/svg';

const ICONS = {
  all: ['M12 2.6 3 7.2l9 4.6 9-4.6-9-4.6Z', 'm3 12.2 9 4.6 9-4.6', 'm3 17 9 4.6 9-4.6'],
  accounts: ['M19.5 20.5v-1.3a5.2 5.2 0 0 0-5.2-5.2H9.7a5.2 5.2 0 0 0-5.2 5.2v1.3', 'M12 3.3a4.2 4.2 0 1 0 0 8.4 4.2 4.2 0 0 0 0-8.4Z'],
  ai: ['M12 3.2 13.9 8l4.8 1.9-4.8 1.9L12 16.6l-1.9-4.8L5.3 9.9 10.1 8 12 3.2Z', 'M18.6 15.4l.9 2.3 2.3.9-2.3.9-.9 2.3-.9-2.3-2.3-.9 2.3-.9.9-2.3Z', 'M4.4 3.5l.6 1.5 1.5.6-1.5.6-.6 1.5L3.8 6.2 2.3 5.6l1.5-.6.6-1.5Z'],
  prompts: ['M21 11.6a8.4 8.4 0 0 1-9 8.4 9.3 9.3 0 0 1-3.6-.7L3 21l1.5-4.4A8.4 8.4 0 0 1 12 3.2a8.4 8.4 0 0 1 9 8.4Z', 'M8.5 11.5h7', 'M8.5 8h4.5'],
  totp: ['M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18Z', 'M12 7.4V12l3.1 1.9'],
  pinned: ['m12 3.2 2.7 5.6 6.1.9-4.4 4.3 1 6.1-5.4-2.9-5.4 2.9 1-6.1L3.2 9.7l6.1-.9L12 3.2Z'],
  push: ['m21.4 3.6-8.8 17.6-3-7.2-7.2-3L21.4 3.6Z', 'M21.4 3.6 12 12.4'],
  search: ['M11 4.2a6.8 6.8 0 1 0 0 13.6 6.8 6.8 0 0 0 0-13.6Z', 'm20.2 20.2-3.7-3.7'],
  x: ['M6 6l12 12', 'M18 6 6 18'],
  refresh: ['M20.2 11.2a8.2 8.2 0 1 0-2.4 5.8', 'M20.4 4.8v6.4h-6.4'],
  eye: ['M2.2 12S5.8 5.6 12 5.6 21.8 12 21.8 12 18.2 18.4 12 18.4 2.2 12 2.2 12Z', 'M12 9.2a2.8 2.8 0 1 0 0 5.6 2.8 2.8 0 0 0 0-5.6Z'],
  'eye-off': ['M3 3l18 18', 'M10.6 6.1a9.7 9.7 0 0 1 1.4-.1c6.2 0 9.8 6.4 9.8 6.4a17.7 17.7 0 0 1-2.9 3.8', 'M6.5 6.7A16.9 16.9 0 0 0 2.2 12S5.8 18.4 12 18.4a9.9 9.9 0 0 0 4.2-.9', 'M9.9 9.9a2.8 2.8 0 0 0 3.9 3.9'],
  keyboard: ['M3 6.2h18a1.2 1.2 0 0 1 1.2 1.2v9.2a1.2 1.2 0 0 1-1.2 1.2H3a1.2 1.2 0 0 1-1.2-1.2V7.4A1.2 1.2 0 0 1 3 6.2Z', 'M6.2 10h.01', 'M9.8 10h.01', 'M13.4 10h.01', 'M17 10h.01', 'M7.4 14h9.2'],
  logout: ['M9.4 21H5.2A1.2 1.2 0 0 1 4 19.8V4.2A1.2 1.2 0 0 1 5.2 3h4.2', 'm16 17 4.8-5L16 7', 'M9.6 12h11'],
  menu: ['M4 6h16', 'M4 12h16', 'M4 18h16'],
  copy: ['M9.2 8.8h9.6a1.2 1.2 0 0 1 1.2 1.2v9.6a1.2 1.2 0 0 1-1.2 1.2H9.2a1.2 1.2 0 0 1-1.2-1.2V10a1.2 1.2 0 0 1 1.2-1.2Z', 'M5.2 15.2H4a1.2 1.2 0 0 1-1.2-1.2V4.4A1.2 1.2 0 0 1 4 3.2h9.6A1.2 1.2 0 0 1 14.8 4.4v1.2'],
  check: ['m4.4 12.6 4.8 4.8L19.8 6.8'],
  external: ['M14 3.6h6.4V10', 'M20.4 3.6 11 13', 'M18 13.6v5.2a1.2 1.2 0 0 1-1.2 1.2H4.8a1.2 1.2 0 0 1-1.2-1.2V6.4a1.2 1.2 0 0 1 1.2-1.2h5.2'],
  folder: ['M3 6.8A1.2 1.2 0 0 1 4.2 5.6h4.4l2 2.8h9.2A1.2 1.2 0 0 1 21 9.6v8.4a1.2 1.2 0 0 1-1.2 1.2H4.2A1.2 1.2 0 0 1 3 18V6.8Z'],
  back: ['M19.2 12H4.8', 'm11 18.2-6.2-6.2L11 5.8'],
  chevron: ['m6 9.2 6 6 6-6'],
  sun: ['M12 7.6a4.4 4.4 0 1 0 0 8.8 4.4 4.4 0 0 0 0-8.8Z', 'M12 2v2.2', 'M12 19.8V22', 'M4.6 4.6 6.2 6.2', 'M17.8 17.8l1.6 1.6', 'M2 12h2.2', 'M19.8 12H22', 'M4.6 19.4 6.2 17.8', 'M17.8 6.2l1.6-1.6'],
  moon: ['M20.4 15.1A8.6 8.6 0 0 1 8.9 3.6 8.6 8.6 0 1 0 20.4 15.1Z'],
  lock: ['M5.8 10.8h12.4A1.2 1.2 0 0 1 19.4 12v8.4a1.2 1.2 0 0 1-1.2 1.2H5.8a1.2 1.2 0 0 1-1.2-1.2V12a1.2 1.2 0 0 1 1.2-1.2Z', 'M8.2 10.8V7.6a3.8 3.8 0 1 1 7.6 0v3.2'],
  key: ['M15.4 3.2a5.4 5.4 0 0 0-5.1 7.2L3.2 17.5V21h3.5l.9-1v-2h2v-2h2l1.3-1.3a5.4 5.4 0 1 0 2.5-12.5Z', 'M16.4 7.4h.01'],
  terminal: ['m5 8.2 4 3.9-4 3.9', 'M12.4 16h6.4'],
  alert: ['M12 3.2 2.8 20h18.4L12 3.2Z', 'M12 9.2v4.4', 'M12 17h.01'],
  info: ['M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18Z', 'M12 11v5.2', 'M12 7.8h.01'],
  hash: ['M5 9.2h14', 'M5 14.8h14', 'M10.2 3.6 8.2 20.4', 'M15.8 3.6l-2 16.8'],
  code: ['m8 7-5 5 5 5', 'm16 7 5 5-5 5'],
  mail: ['M3.2 7a1.2 1.2 0 0 1 1.2-1.2h15.2A1.2 1.2 0 0 1 20.8 7v10a1.2 1.2 0 0 1-1.2 1.2H4.4A1.2 1.2 0 0 1 3.2 17V7Z', 'm3.4 7.4 8.6 5.6 8.6-5.6'],
  phone: ['M8.4 3.2H6.2a2 2 0 0 0-2 2.1c.1 8.6 7.3 15.8 15.9 15.9a2 2 0 0 0 2.1-2v-2.2l-4.9-1.9-2 2a12.4 12.4 0 0 1-6.9-6.9l2-2L8.4 3.2Z'],
  globe: ['M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18Z', 'M3.2 12h17.6', 'M12 3c2.9 3.6 2.9 14.4 0 18', 'M12 3c-2.9 3.6-2.9 14.4 0 18'],
  type: ['M4 7.2V5.4h16v1.8', 'M12 5.4v13.2', 'M9 18.6h6'],
  list: ['M8.2 6h12.4', 'M8.2 12h12.4', 'M8.2 18h12.4', 'M3.8 6h.01', 'M3.8 12h.01', 'M3.8 18h.01'],
  dice: ['M5 3.4h14a1.2 1.2 0 0 1 1.2 1.2v14.8a1.2 1.2 0 0 1-1.2 1.2H5a1.2 1.2 0 0 1-1.2-1.2V4.6A1.2 1.2 0 0 1 5 3.4Z', 'M8.4 8h.01', 'M15.6 8h.01', 'M12 12h.01', 'M8.4 16h.01', 'M15.6 16h.01'],
  server: ['M4.2 4h15.6v5.2H4.2z', 'M4.2 14.8h15.6V20H4.2z', 'M7.4 6.6h.01', 'M7.4 17.4h.01'],
  shield: ['M12 3.2l7 3v5c0 4.5-3 8-7 9.8-4-1.8-7-5.3-7-9.8v-5l7-3Z', 'm9.2 12 2 2 3.8-3.9'],
  clock: ['M12 3.2a8.8 8.8 0 1 0 0 17.6 8.8 8.8 0 0 0 0-17.6Z', 'M12 7.4V12l3.2 1.9'],
  plus: ['M12 5v14', 'M5 12h14'],
  inbox: ['M3.2 13.2h5l1 2.2h5.6l1-2.2h5', 'M5.6 4.8h12.8l2.4 8.4v5.2a1.2 1.2 0 0 1-1.2 1.2H4.4a1.2 1.2 0 0 1-1.2-1.2v-5.2l2.4-8.4Z'],
  spark: ['M12 3.2 13.7 8l4.8 1.7-4.8 1.7L12 16.2l-1.7-4.8L5.5 9.7 10.3 8 12 3.2Z'],
  dot: ['M12 12h.01']
};

function svgNode(tag, attrs) {
  const node = document.createElementNS(SVG_NS, tag);
  if (attrs) {
    for (const key in attrs) {
      if (Object.prototype.hasOwnProperty.call(attrs, key)) node.setAttribute(key, attrs[key]);
    }
  }
  return node;
}

function svgIcon(name, size) {
  const px = size || 16;
  const svg = svgNode('svg', {
    width: px, height: px, viewBox: '0 0 24 24',
    fill: 'none', stroke: 'currentColor', 'stroke-width': '1.8',
    'stroke-linecap': 'round', 'stroke-linejoin': 'round',
    'aria-hidden': 'true', focusable: 'false'
  });
  const paths = ICONS[name] || ICONS.dot;
  for (let i = 0; i < paths.length; i++) svg.appendChild(svgNode('path', { d: paths[i] }));
  return svg;
}

function brandMark(size) {
  const px = size || 24;
  const svg = svgNode('svg', { width: px, height: px, viewBox: '0 0 40 40', fill: 'none', 'aria-hidden': 'true', focusable: 'false' });
  svg.appendChild(svgNode('rect', {
    x: '1.6', y: '1.6', width: '36.8', height: '36.8', rx: '11.6',
    fill: 'var(--accent-soft)', stroke: 'var(--border-accent)', 'stroke-width': '1.4'
  }));
  svg.appendChild(svgNode('path', { d: 'M12 12.4h16', stroke: 'var(--accent)', 'stroke-width': '2.2', 'stroke-linecap': 'round' }));
  svg.appendChild(svgNode('path', { d: 'M12 27.6h16', stroke: 'var(--accent)', 'stroke-width': '2.2', 'stroke-linecap': 'round' }));
  svg.appendChild(svgNode('circle', { cx: '20', cy: '17.2', r: '3.4', fill: 'var(--accent)' }));
  svg.appendChild(svgNode('path', { d: 'M18.5 20.2l-.9 5h4.8l-.9-5z', fill: 'var(--accent)' }));
  return svg;
}

/* ============================================================
 * 3. DOM / 文本 / 剪贴板 / 提示
 * ============================================================ */
function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = String(text);
  return node;
}

function clearNode(node) {
  while (node && node.firstChild) node.removeChild(node.firstChild);
}

function setIcon(slot, name, size) {
  if (!slot) return;
  clearNode(slot);
  slot.appendChild(svgIcon(name, size || 14));
}

function iconSlot(name, size, className) {
  const slot = el('span', className || 'ico');
  slot.appendChild(svgIcon(name, size || 14));
  return slot;
}

function iconButton(name, title, handler, extraClass, size) {
  const b = el('button', 'icon-btn' + (extraClass ? ' ' + extraClass : ''));
  b.type = 'button';
  b.title = title;
  b.setAttribute('aria-label', title);
  b.appendChild(svgIcon(name, size || 15));
  if (handler) b.addEventListener('click', handler);
  return b;
}

function button(label, className, handler) {
  const node = el('button', className, label);
  node.type = 'button';
  if (handler) node.addEventListener('click', handler);
  return node;
}

function str(value) {
  if (value === undefined || value === null) return '';
  return String(value);
}

function matches(query, parts) {
  if (!query) return true;
  const q = query.toLowerCase();
  for (let i = 0; i < parts.length; i++) {
    if (str(parts[i]).toLowerCase().indexOf(q) >= 0) return true;
  }
  return false;
}

function isHttpUrl(value) {
  return /^https?:\/\//i.test(str(value).trim());
}

function hostOf(url) {
  const s = str(url).trim();
  if (!s) return '';
  const m = s.match(/^https?:\/\/([^/?#]+)/i);
  return m ? m[1].replace(/^www\./i, '') : '';
}

function normText(value) {
  return str(value).toLowerCase()
    .replace(/^https?:\/\//, '')
    .replace(/^www\./, '')
    .replace(/[^a-z0-9\u4e00-\u9fa5]/g, '');
}

function firstLine(text, max) {
  const s = str(text).replace(/\s+/g, ' ').trim();
  const limit = max || 58;
  return s.length > limit ? s.slice(0, limit) + '…' : s;
}

function charCount(text) {
  return str(text).length;
}

function hashHue(text) {
  const s = str(text) || 'boxkey';
  let h = 0;
  for (let i = 0; i < s.length; i++) {
    h = (h * 31 + s.charCodeAt(i)) >>> 0;
  }
  return h % 8;
}

function monogram(text, typeName, size, withDot) {
  const title = str(text).trim();
  const first = title ? title.charAt(0) : '#';
  const node = el('span', 'mono' + (withDot ? ' type-dot-wrap' : ''), first.toUpperCase());
  const idx = hashHue(title + '|' + (typeName || ''));
  node.style.background = 'var(--mono-' + idx + '-bg)';
  node.style.color = 'var(--mono-' + idx + '-fg)';
  if (size) {
    node.style.width = size + 'px';
    node.style.height = size + 'px';
  }
  if (withDot) {
    const badge = el('span', 'type-indicator');
    badge.appendChild(svgIcon(typeIconName(typeName), 9));
    node.appendChild(badge);
  }
  return node;
}

function typeIconName(typeName) {
  if (typeName === 'account') return 'accounts';
  if (typeName === 'ai') return 'ai';
  if (typeName === 'prompt') return 'prompts';
  if (typeName === 'totp') return 'totp';
  return 'dot';
}

function typeLabel(typeName) {
  if (typeName === 'account') return '账号';
  if (typeName === 'ai') return 'AI 配置';
  if (typeName === 'prompt') return '提示词';
  if (typeName === 'totp') return '2FA';
  return '条目';
}

let toastSeq = 0;

function toast(message, kind) {
  const node = document.getElementById('toast');
  if (!node) return;
  const tone = kind || 'ok';
  clearNode(node);
  node.className = 'toast ' + tone;
  const iconName = tone === 'error' ? 'alert' : (tone === 'warn' ? 'alert' : 'check');
  node.appendChild(iconSlot(iconName, 15));
  node.appendChild(el('span', '', str(message)));
  toastSeq += 1;
  const seq = toastSeq;
  void node.offsetWidth;
  node.classList.add('show');
  if (state.toastTimer) clearTimeout(state.toastTimer);
  state.toastTimer = setTimeout(function () {
    if (seq === toastSeq) node.classList.remove('show');
  }, 2100);
}

async function copyText(value, silent) {
  const text = str(value);
  if (!text) {
    if (!silent) toast('没有可复制的内容', 'warn');
    return false;
  }
  let copied = false;
  try {
    if (navigator.clipboard && navigator.clipboard.writeText) {
      await navigator.clipboard.writeText(text);
      copied = true;
    }
  } catch (e) {
    copied = false;
  }
  if (!copied) {
    try {
      const area = document.createElement('textarea');
      area.value = text;
      area.setAttribute('readonly', '');
      area.style.position = 'fixed';
      area.style.top = '0';
      area.style.left = '-9999px';
      area.style.opacity = '0';
      document.body.appendChild(area);
      area.focus();
      area.select();
      area.setSelectionRange(0, area.value.length);
      copied = document.execCommand('copy');
      document.body.removeChild(area);
    } catch (e) {
      copied = false;
    }
  }
  if (!silent) toast(copied ? '已复制' : '复制失败，请长按选择', copied ? 'ok' : 'warn');
  return copied;
}

function copyBtn(value, opts) {
  const options = opts || {};
  const node = el('button', 'copy-btn' + (options.square ? ' square' : '') + (options.plain ? ' plain' : ''));
  node.type = 'button';
  const title = options.title || '复制';
  node.title = title;
  node.setAttribute('aria-label', title);
  const slot = el('span', 'ico');
  slot.appendChild(svgIcon('copy', options.size || 12));
  node.appendChild(slot);
  let labelEl = null;
  if (options.label) {
    labelEl = el('span', '', options.label);
    node.appendChild(labelEl);
  }
  let copyTimer = 0;
  node.addEventListener('click', async function (event) {
    event.stopPropagation();
    const payload = typeof value === 'function' ? value() : value;
    const ok = await copyText(payload, true);
    if (!ok) {
      toast('复制失败，请长按选择', 'warn');
      return;
    }
    if (options.toast) toast(options.toast, 'ok');
    node.classList.add('is-copied');
    setIcon(slot, 'check', options.size || 12);
    if (labelEl) labelEl.textContent = '已复制';
    if (copyTimer) clearTimeout(copyTimer);
    copyTimer = setTimeout(function () {
      node.classList.remove('is-copied');
      setIcon(slot, 'copy', options.size || 12);
      if (labelEl) labelEl.textContent = options.label;
    }, 1400);
  });
  return node;
}

/* ============================================================
 * 4. 会话 / API
 * ============================================================ */
function makeSessionError(message) {
  const err = new Error(message);
  err.sessionEnded = true;
  return err;
}

function wipeKeys() {
  if (!state.keys) return;
  if (state.keys.encKey) state.keys.encKey.fill(0);
  if (state.keys.macKey) state.keys.macKey.fill(0);
}

function endSession(message) {
  wipeKeys();
  state.keys = null;
  state.token = null;
  state.vault = null;
  state.revealed.clear();
  state.selectedId = null;
  state.visible = [];
  state.detailOpen = false;
  state.group = null;
  state.query = '';
  state.totpRings = [];
  state.sessionEndsAt = 0;
  state.aiKey = {};
  state.aiModel = {};
  state.aiSnippet = {};
  state.varValues = {};
  state.notesMode = {};
  closeModal();
  closeDrawer();
  showPairView(message || '手机端会话已结束或配对码已刷新，请重新输入配对码');
}

async function api(path, payload) {
  if (!state.keys || !state.token) throw makeSessionError('尚未与手机配对');
  const aad = path + ':' + state.token;
  const envelope = seal(state.keys, payload || {}, aad);
  let response;
  try {
    response = await fetch(path, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-BoxKey-Token': state.token
      },
      body: JSON.stringify(envelope)
    });
  } catch (e) {
    throw new Error('网络连接中断，请确认手机端局域网服务仍在运行');
  }
  if (response.status === 401 || response.status === 503) {
    endSession('手机端会话已结束或配对码已刷新，请重新输入配对码');
    throw makeSessionError('手机端会话已结束或配对码已刷新，请重新输入配对码');
  }
  const text = await response.text();
  if (!response.ok) throw new Error('请求失败（HTTP ' + response.status + '）');
  let envelopeResponse;
  try {
    envelopeResponse = JSON.parse(text);
  } catch (e) {
    throw new Error('服务器响应格式错误');
  }
  try {
    return openEnvelope(state.keys, envelopeResponse, aad);
  } catch (e) {
    throw new Error('密文校验失败，请重新配对当前会话');
  }
}

function applySessionMeta(meta) {
  if (!meta) return;
  const expires = Number(meta.expiresInSec);
  if (isFinite(expires) && expires > 0) {
    const serverNow = Number(meta.serverTimeMs);
    const base = isFinite(serverNow) && serverNow > 0 ? serverNow : Date.now();
    state.sessionEndsAt = base + expires * 1000;
  }
}

async function loadVault(silent) {
  if (!state.token) return;
  const refreshBtn = document.getElementById('refresh-btn');
  if (refreshBtn) refreshBtn.classList.add('spinning');
  try {
    const data = await api('/api/vault', {});
    const v = data || {};
    state.vault = {
      accounts: Array.isArray(v.accounts) ? v.accounts : [],
      aiConfigs: Array.isArray(v.aiConfigs) ? v.aiConfigs : [],
      prompts: Array.isArray(v.prompts) ? v.prompts : [],
      totps: Array.isArray(v.totps) ? v.totps : []
    };
    if (typeof v.allowPush === 'boolean') state.allowPush = v.allowPush;
    applySessionMeta(v);
    renderAll();
    if (!silent) toast('密盒已刷新', 'ok');
  } catch (e) {
    if (e && e.sessionEnded) return;
    toast(e && e.message ? e.message : '加载失败', 'error');
  } finally {
    if (refreshBtn) refreshBtn.classList.remove('spinning');
  }
}

async function refreshTotp() {
  if (!state.keys || !state.token || !state.vault) return;
  if (state.totpBusy || Date.now() < state.totpRetryAt) return;
  state.totpBusy = true;
  try {
    const data = await api('/api/totp', {});
    state.vault.totps = data && Array.isArray(data.totps) ? data.totps : [];
    renderTotpBoard();
    renderDetail();
  } catch (e) {
    if (e && e.sessionEnded) return;
    state.totpRetryAt = Date.now() + 5000;
  } finally {
    state.totpBusy = false;
  }
}

async function doLogout() {
  try {
    if (state.keys && state.token) await api('/api/logout', {});
  } catch (e) {
    // 本地状态无论如何都要清掉；服务端 token 会随 stop()/到期自动失效。
  }
  endSession('');
  setPairStatus('已安全断开，请重新输入配对码', false);
}

/* ============================================================
 * 5. 主题
 * ============================================================ */
const THEME_KEY = 'boxkey_lan_theme';

function readTheme() {
  try {
    const saved = localStorage.getItem(THEME_KEY);
    if (saved === 'light' || saved === 'dark') return saved;
  } catch (e) {
    // localStorage 不可用时回落到深色。
  }
  return 'dark';
}

function currentTheme() {
  return document.documentElement.getAttribute('data-theme') === 'light' ? 'light' : 'dark';
}

function applyTheme(name) {
  const theme = name === 'light' ? 'light' : 'dark';
  document.documentElement.setAttribute('data-theme', theme);
  const iconName = theme === 'light' ? 'moon' : 'sun';
  const ids = ['theme-btn', 'pair-theme-btn'];
  for (let i = 0; i < ids.length; i++) {
    const node = document.getElementById(ids[i]);
    if (node) setIcon(node, iconName, 15);
  }
}

function toggleTheme() {
  const next = currentTheme() === 'light' ? 'dark' : 'light';
  applyTheme(next);
  try {
    localStorage.setItem(THEME_KEY, next);
  } catch (e) {
    // 忽略持久化失败。
  }
  toast(next === 'light' ? '已切换到浅色主题' : '已切换到深色主题', 'ok');
}

/* ============================================================
 * 6. 配对
 * ============================================================ */
function otpInputs() {
  return Array.prototype.slice.call(document.querySelectorAll('[data-otp]'));
}

function otpValue() {
  return otpInputs().map(function (input) { return input.value; }).join('');
}

function syncOtpState() {
  const inputs = otpInputs();
  const value = otpValue();
  for (let i = 0; i < inputs.length; i++) {
    inputs[i].classList.toggle('filled', !!inputs[i].value);
  }
  const btn = document.getElementById('pair-btn');
  if (btn) btn.disabled = state.pairing || value.length !== 6;
}

function fillOtp(digits) {
  const inputs = otpInputs();
  const clean = str(digits).replace(/[^0-9]/g, '').slice(0, 6);
  for (let i = 0; i < inputs.length; i++) {
    inputs[i].value = i < clean.length ? clean.charAt(i) : '';
  }
  syncOtpState();
  const next = clean.length < 6 ? clean.length : 5;
  if (inputs[next]) inputs[next].focus();
  if (clean.length === 6) connect(clean);
}

function setPairStatus(text, isError) {
  const node = document.getElementById('pair-status');
  if (!node) return;
  node.textContent = text || '';
  node.className = isError ? 'pair-status error' : 'pair-status';
}

function showPairView(message) {
  const app = document.getElementById('app-view');
  const pair = document.getElementById('pair-view');
  if (app) app.classList.add('hidden');
  if (pair) pair.classList.remove('hidden');
  fillOtp('');
  setPairStatus(message || '', !!message);
  const btn = document.getElementById('pair-btn');
  if (btn) {
    btn.disabled = true;
    clearNode(btn);
    btn.textContent = '建立加密连接';
  }
  state.pairing = false;
  syncOtpState();
  window.setTimeout(function () {
    const first = document.querySelector('[data-otp="0"]');
    if (first && appHidden()) first.focus();
  }, 60);
}

function appHidden() {
  const app = document.getElementById('app-view');
  return !app || app.classList.contains('hidden');
}

function showAppView() {
  const app = document.getElementById('app-view');
  const pair = document.getElementById('pair-view');
  if (pair) pair.classList.add('hidden');
  if (app) app.classList.remove('hidden');
  state.nav = 'all';
  state.group = null;
  state.query = '';
  state.selectedId = null;
  state.detailOpen = false;
  const search = document.getElementById('search-input');
  if (search) search.value = '';
  renderAll();
}

function shakePairCard() {
  const card = document.querySelector('.pair-card');
  if (!card) return;
  card.classList.remove('shake');
  void card.offsetWidth;
  card.classList.add('shake');
  setTimeout(function () { card.classList.remove('shake'); }, 600);
}

function setPairingBusy(busy, label) {
  const btn = document.getElementById('pair-btn');
  if (!btn) return;
  clearNode(btn);
  if (busy) {
    btn.appendChild(el('span', 'spinner'));
    btn.appendChild(el('span', '', label || '正在建立加密通道…'));
  } else {
    btn.textContent = label || '建立加密连接';
  }
  syncOtpState();
}

async function connect(pin) {
  if (state.pairing) return;
  const raw = str(pin);
  const clean = raw.replace(/[^0-9]/g, '');
  if (clean.length !== 6 || clean !== raw) {
    setPairStatus('请输入手机屏幕上的 6 位数字配对码', true);
    shakePairCard();
    return;
  }
  state.pairing = true;
  setPairingBusy(true, '正在派生会话密钥…');
  setPairStatus('正在派生会话密钥并建立加密通道…', false);
  try {
    await new Promise(function (resolve) { setTimeout(resolve, 30); });
    const derived = await deriveKeys(clean);
    state.keys = derived;
    const envelope = seal(derived, { hello: 'boxkey' }, 'pair');
    let response;
    try {
      response = await fetch('/api/pair', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(envelope)
      });
    } catch (e) {
      throw new Error('无法连接手机端，请确认两台设备在同一局域网');
    }
    if (!response.ok) {
      if (response.status === 429) throw new Error('配对失败次数过多，已锁定。请在手机上重新生成配对码。');
      if (response.status === 401) throw new Error('配对码不正确，请核对手机屏幕上的 6 位数字');
      if (response.status === 503) throw new Error('手机端会话已结束，请重新打开局域网工作台');
      throw new Error('连接失败（HTTP ' + response.status + '）');
    }
    let payload;
    try {
      payload = await response.json();
    } catch (e) {
      throw new Error('配对响应格式错误');
    }
    const result = openEnvelope(state.keys, payload, 'pair');
    if (!result || typeof result.token !== 'string' || result.token.length < 32) {
      throw new Error('配对响应无效');
    }
    state.token = result.token;
    if (typeof result.allowPush === 'boolean') state.allowPush = result.allowPush;
    applySessionMeta(result);
    state.vault = null;
    fillOtpSilently('');
    setPairStatus('', false);
    showAppView();
    await loadVault(true);
  } catch (e) {
    wipeKeys();
    state.keys = null;
    state.token = null;
    const message = e && e.message ? e.message : '连接失败，请重试';
    setPairStatus(message, true);
    shakePairCard();
  } finally {
    state.pairing = false;
    setPairingBusy(false, '建立加密连接');
    syncOtpState();
  }
}

function fillOtpSilently(digits) {
  const inputs = otpInputs();
  for (let i = 0; i < inputs.length; i++) {
    inputs[i].value = digits && digits.length > i ? digits.charAt(i) : '';
  }
  syncOtpState();
}

/* ============================================================
 * 7. 数据模型
 * ============================================================ */
const NAV_DEFS = [
  { id: 'all', label: '全部条目', icon: 'all' },
  { id: 'accounts', label: '账号密码', icon: 'accounts' },
  { id: 'ai', label: 'AI 配置', icon: 'ai' },
  { id: 'prompts', label: '提示词', icon: 'prompts' },
  { id: 'totp', label: '2FA 动态码', icon: 'totp', live: true },
  { sep: true },
  { id: 'pinned', label: '置顶收藏', icon: 'pinned' },
  { id: 'push', label: '推送到手机', icon: 'push', pushOnly: true }
];

function allEntries() {
  const v = state.vault;
  if (!v) return [];
  const out = [];
  const groups = [
    { type: 'account', list: v.accounts },
    { type: 'ai', list: v.aiConfigs },
    { type: 'prompt', list: v.prompts },
    { type: 'totp', list: v.totps }
  ];
  for (let g = 0; g < groups.length; g++) {
    const list = Array.isArray(groups[g].list) ? groups[g].list : [];
    for (let i = 0; i < list.length; i++) {
      const item = list[i] || {};
      out.push({
        type: groups[g].type,
        item: item,
        id: groups[g].type + ':' + str(item.id || ('i' + i)),
        order: i
      });
    }
  }
  return out;
}

function entriesForNav(nav) {
  const all = allEntries();
  if (nav === 'accounts') return all.filter(function (e) { return e.type === 'account'; });
  if (nav === 'ai') return all.filter(function (e) { return e.type === 'ai'; });
  if (nav === 'prompts') return all.filter(function (e) { return e.type === 'prompt'; });
  if (nav === 'pinned') return all.filter(function (e) { return e.item.pinned === true; });
  if (nav === 'totp') return all.filter(function (e) { return e.type === 'totp'; });
  return all;
}

function hasPinned() {
  return allEntries().some(function (e) { return e.item.pinned === true; });
}

function totalCount() {
  return allEntries().length;
}

function countFor(nav) {
  if (nav === 'pinned') return entriesForNav('pinned').length;
  if (nav === 'push') return 0;
  return entriesForNav(nav).length;
}

function titleOf(e) {
  const item = e.item || {};
  if (e.type === 'totp') return str(item.issuer) || str(item.account) || '未命名 2FA';
  return str(item.title) || typeLabel(e.type);
}

function subtitleOf(e) {
  const item = e.item || {};
  if (e.type === 'account') {
    return str(item.username) || str(item.email) || hostOf(item.websiteUrl) || '账号';
  }
  if (e.type === 'ai') {
    const keys = Array.isArray(item.keys) ? item.keys : [];
    return (str(item.platform) || 'AI') + ' · ' + keys.length + ' 个 Key';
  }
  if (e.type === 'prompt') {
    const items = Array.isArray(item.items) ? item.items : [];
    const preview = items.length ? firstLine(items[0].content, 34) : '';
    return items.length + ' 段正文' + (preview ? ' · ' + preview : '');
  }
  return str(item.account) || '2FA 动态码';
}

function primarySecret(e) {
  const item = e.item || {};
  if (e.type === 'account') return str(item.password) || str(item.username);
  if (e.type === 'ai') {
    const keys = Array.isArray(item.keys) ? item.keys : [];
    return keys.length ? str(keys[0].apiKey) : '';
  }
  if (e.type === 'prompt') {
    const items = Array.isArray(item.items) ? item.items : [];
    return items.length ? str(items[0].content) : '';
  }
  return str(item.code);
}

function searchPartsOf(e) {
  const item = e.item || {};
  const parts = [item.title, item.groupName, item.notes];
  if (Array.isArray(item.tags)) {
    for (let i = 0; i < item.tags.length; i++) parts.push(item.tags[i]);
  }
  if (e.type === 'account') {
    parts.push(item.username, item.email, item.phone, item.websiteUrl, item.password);
    const fields = Array.isArray(item.customFields) ? item.customFields : [];
    for (let i = 0; i < fields.length; i++) parts.push(fields[i].name, fields[i].value);
  } else if (e.type === 'ai') {
    parts.push(item.baseUrl, item.platform);
    const keys = Array.isArray(item.keys) ? item.keys : [];
    for (let i = 0; i < keys.length; i++) {
      parts.push(keys[i].name, keys[i].apiKey);
      if (Array.isArray(keys[i].models)) {
        for (let m = 0; m < keys[i].models.length; m++) parts.push(keys[i].models[m]);
      }
    }
  } else if (e.type === 'prompt') {
    parts.push(item.type);
    const items = Array.isArray(item.items) ? item.items : [];
    for (let i = 0; i < items.length; i++) parts.push(items[i].name, items[i].content);
    const fields = Array.isArray(item.fields) ? item.fields : [];
    for (let i = 0; i < fields.length; i++) parts.push(fields[i].name, fields[i].value);
  } else {
    parts.push(item.issuer, item.account);
  }
  return parts;
}

function pinnedFirst(a, b) {
  const pa = a.item.pinned === true ? 0 : 1;
  const pb = b.item.pinned === true ? 0 : 1;
  if (pa !== pb) return pa - pb;
  return a.order - b.order;
}

function timeOf(value) {
  const n = Number(value);
  if (isFinite(n) && n > 0) return n;
  const parsed = Date.parse(str(value));
  return isFinite(parsed) ? parsed : 0;
}

function sortEntries(list, mode) {
  const out = list.slice();
  if (mode === 'name') {
    out.sort(function (a, b) {
      return titleOf(a).localeCompare(titleOf(b), 'zh-Hans-CN') || (a.order - b.order);
    });
    return out;
  }
  if (mode === 'recent') {
    out.sort(function (a, b) {
      const la = timeOf(a.item.lastUsedAt) || timeOf(a.item.updatedAt);
      const lb = timeOf(b.item.lastUsedAt) || timeOf(b.item.updatedAt);
      if (la !== lb) return lb - la;
      return pinnedFirst(a, b);
    });
    return out;
  }
  out.sort(pinnedFirst);
  return out;
}

function visibleEntries() {
  const scope = entriesForNav(state.nav);
  const query = state.query.trim();
  let list = scope.filter(function (e) {
    if (!matches(query, searchPartsOf(e))) return false;
    if (state.group) {
      const g = str(e.item.groupName) || '未分组';
      if (g !== state.group) return false;
    }
    return true;
  });
  list = sortEntries(list, state.sort);
  return list;
}

function groupsOfScope() {
  const scope = entriesForNav(state.nav);
  const query = state.query.trim();
  const seen = [];
  scope.forEach(function (e) {
    if (!matches(query, searchPartsOf(e))) return;
    const g = str(e.item.groupName);
    if (g && seen.indexOf(g) < 0) seen.push(g);
  });
  seen.sort(function (a, b) { return a.localeCompare(b, 'zh-Hans-CN'); });
  return seen;
}

function findEntry(id) {
  const list = allEntries();
  for (let i = 0; i < list.length; i++) {
    if (list[i].id === id) return list[i];
  }
  return null;
}

/* ============================================================
 * 8. 侧栏
 * ============================================================ */
function navLabel(nav) {
  for (let i = 0; i < NAV_DEFS.length; i++) {
    if (NAV_DEFS[i].id === nav) return NAV_DEFS[i].label;
  }
  return '全部条目';
}

function renderSidebar() {
  const nav = document.getElementById('nav');
  if (!nav) return;
  clearNode(nav);
  const pinnedAvailable = hasPinned();
  const available = [];
  for (let i = 0; i < NAV_DEFS.length; i++) {
    const def = NAV_DEFS[i];
    if (!def.sep && def.id === 'pinned' && !pinnedAvailable) continue;
    if (!def.sep && def.id === 'push' && !state.allowPush) continue;
    available.push(def);
  }
  if (available.length && available[available.length - 1].sep) available.pop();
  for (let i = 0; i < available.length; i++) {
    const def = available[i];
    if (def.sep) {
      const sep = el('div', 'side-sep');
      nav.appendChild(sep);
      continue;
    }
    const item = el('button', 'nav-item' + (state.nav === def.id ? ' active' : ''));
    item.type = 'button';
    item.setAttribute('data-nav', def.id);
    item.appendChild(iconSlot(def.icon, 15, 'nav-ico'));
    item.appendChild(el('span', 'nav-label', def.label));
    if (def.live) item.appendChild(el('span', 'dot-live'));
    if (def.id !== 'push') item.appendChild(el('span', 'nav-count', String(countFor(def.id))));
    item.addEventListener('click', function () { setNav(def.id); });
    nav.appendChild(item);
  }

  const groupsRoot = document.getElementById('side-groups');
  if (groupsRoot) {
    clearNode(groupsRoot);
    const hideGroups = state.nav === 'totp' || state.nav === 'push';
    const groups = hideGroups ? [] : groupsOfScope();
    if (groups.length) {
      groupsRoot.appendChild(el('div', 'side-label', '分组'));
      const allRow = el('button', 'group-item' + (state.group === null ? ' active' : ''));
      allRow.type = 'button';
      allRow.appendChild(iconSlot('all', 13, 'nav-ico'));
      allRow.appendChild(el('span', 'nav-label', '全部分组'));
      const scopeCount = entriesForNav(state.nav).filter(function (e) {
        return matches(state.query.trim(), searchPartsOf(e));
      }).length;
      allRow.appendChild(el('span', 'nav-count', String(scopeCount)));
      allRow.addEventListener('click', function () { setGroup(null); });
      groupsRoot.appendChild(allRow);
      groups.forEach(function (group) {
        const row = el('button', 'group-item' + (state.group === group ? ' active' : ''));
        row.type = 'button';
        row.appendChild(iconSlot('folder', 13, 'nav-ico'));
        row.appendChild(el('span', 'nav-label', group));
        const count = entriesForNav(state.nav).filter(function (e) {
          return (str(e.item.groupName) || '未分组') === group && matches(state.query.trim(), searchPartsOf(e));
        }).length;
        row.appendChild(el('span', 'nav-count', String(count)));
        row.addEventListener('click', function () { setGroup(group); });
        groupsRoot.appendChild(row);
      });
    } else if (!hideGroups) {
      groupsRoot.appendChild(el('div', 'side-label', '分组'));
      const hint = el('div', 'group-empty', '暂无分组');
      groupsRoot.appendChild(hint);
    }
  }

  const title = document.getElementById('mobile-title');
  if (title) {
    title.textContent = state.group ? navLabel(state.nav) + ' · ' + state.group : navLabel(state.nav);
  }
}

function setNav(id) {
  if (id === 'push' && !state.allowPush) return;
  state.nav = id;
  state.group = null;
  state.query = '';
  state.detailOpen = false;
  state.selectedId = null;
  const search = document.getElementById('search-input');
  if (search) {
    search.value = '';
    search.classList.remove('hidden');
  }
  const totpSearch = document.getElementById('totp-search');
  if (totpSearch) totpSearch.value = '';
  state.totpQuery = '';
  closeDrawer();
  renderAll();
  if (id === 'totp') {
    const input = document.getElementById('totp-search');
    if (input && window.innerWidth >= 1024) input.focus();
  }
}

function setGroup(group) {
  state.group = group;
  state.selectedId = null;
  renderAll();
}

function renderAll() {
  renderSidebar();
  const totpView = document.getElementById('totp-view');
  const pushView = document.getElementById('push-view');
  const masterView = document.getElementById('master-view');
  const isTotp = state.nav === 'totp';
  const isPush = state.nav === 'push';
  if (totpView) totpView.classList.toggle('hidden', !isTotp);
  if (pushView) pushView.classList.toggle('hidden', !isPush);
  if (masterView) masterView.classList.toggle('hidden', isTotp || isPush);
  if (isTotp) {
    renderTotpBoard();
    return;
  }
  if (isPush) {
    renderPushStudio();
    return;
  }
  renderList();
  renderDetail();
}

/* ============================================================
 * 9. 主列表
 * ============================================================ */
function renderList() {
  const listRoot = document.getElementById('item-list');
  const countNode = document.getElementById('list-count');
  if (!listRoot) return;
  const list = visibleEntries();
  state.visible = list;
  clearNode(listRoot);

  if (countNode) countNode.textContent = '共 ' + list.length + ' 项';

  const clearBtn = document.getElementById('search-clear');
  if (clearBtn) clearBtn.classList.toggle('hidden', !state.query);

  const search = document.getElementById('search-input');
  if (search) {
    const placeholder = state.nav === 'prompts'
      ? '搜索标题、提示词正文、类型或备注…'
      : (state.nav === 'ai' ? '搜索标题、BaseURL、模型或备注…' : '搜索标题、账号、网址、模型或备注…');
    if (search.placeholder !== placeholder) search.placeholder = placeholder;
  }

  if (!list.length) {
    state.selectedId = null;
    const empty = el('div', 'empty-state');
    empty.appendChild(svgIcon(state.query || state.group ? 'search' : 'inbox', 26));
    empty.appendChild(el('div', 'empty-title', state.query || state.group ? '没有匹配的条目' : '密盒里还没有内容'));
    empty.appendChild(el('div', 'empty-sub', state.query
      ? '试试更短的关键词，或切换分类与分组。'
      : '在手机端添加条目后点击刷新，或使用「推送到手机」直接写入。'));
    listRoot.appendChild(empty);
    return;
  }

  const selectedVisible = list.some(function (e) { return e.id === state.selectedId; });
  if (!selectedVisible) {
    if (window.innerWidth >= 768 || state.detailOpen) {
      state.selectedId = list[0].id;
    } else {
      state.selectedId = null;
    }
  }

  list.forEach(function (entry) {
    listRoot.appendChild(buildRow(entry));
  });
}

function buildRow(entry) {
  const row = el('div', 'item-row' + (entry.id === state.selectedId ? ' selected' : ''));
  row.setAttribute('role', 'button');
  row.setAttribute('tabindex', '0');
  row.setAttribute('data-id', entry.id);
  const showType = state.nav === 'all' || state.nav === 'pinned';
  row.appendChild(monogram(titleOf(entry), entry.type, 38, showType));

  const main = el('div', 'row-main');
  const line = el('div', 'row-line');
  line.appendChild(el('span', 'row-title', titleOf(entry)));
  if (entry.item.pinned === true) line.appendChild(iconSlot('pinned', 11, 'row-star'));
  main.appendChild(line);
  main.appendChild(el('div', 'row-sub', subtitleOf(entry)));
  row.appendChild(main);

  const quick = iconButton('copy', '复制' + (entry.type === 'totp' ? '验证码' : '主密钥'), function (event) {
    event.stopPropagation();
    copyText(primarySecret(entry));
  }, 'row-copy', 14);
  row.appendChild(quick);

  row.addEventListener('click', function () { selectEntry(entry.id, true); });
  return row;
}

function selectEntry(id, openDetail) {
  if (state.selectedId !== id) {
    state.selectedId = id;
    state.varValues = {};
    state.notesMode = {};
  }
  if (openDetail) state.detailOpen = true;
  const pane = document.getElementById('master-view');
  if (pane) pane.classList.toggle('detail-open', !!state.detailOpen);
  const listRoot = document.getElementById('item-list');
  if (listRoot) renderList();
  renderDetail();
  scrollSelectedIntoView();
  renderSidebar();
}

function renderListSelection() {
  const listRoot = document.getElementById('item-list');
  if (!listRoot) return;
  const rows = listRoot.querySelectorAll('.item-row');
  for (let i = 0; i < rows.length; i++) {
    rows[i].classList.toggle('selected', rows[i].getAttribute('data-id') === state.selectedId);
  }
}

function scrollSelectedIntoView() {
  const listRoot = document.getElementById('item-list');
  if (!listRoot) return;
  const node = listRoot.querySelector('.item-row.selected');
  if (!node) return;
  const top = node.offsetTop;
  const bottom = top + node.offsetHeight;
  if (top < listRoot.scrollTop) listRoot.scrollTop = top - 6;
  else if (bottom > listRoot.scrollTop + listRoot.clientHeight) {
    listRoot.scrollTop = bottom - listRoot.clientHeight + 6;
  }
}

function moveSelection(delta) {
  if (state.nav === 'totp' || state.nav === 'push') return;
  const list = state.visible;
  if (!list.length) return;
  let index = -1;
  for (let i = 0; i < list.length; i++) {
    if (list[i].id === state.selectedId) { index = i; break; }
  }
  let next = index + delta;
  if (index < 0) next = 0;
  if (next < 0) next = 0;
  if (next > list.length - 1) next = list.length - 1;
  selectEntry(list[next].id, state.detailOpen || window.innerWidth >= 768);
}

/* ============================================================
 * 10. 详情 —— 账号
 * ============================================================ */
function detailCanvas() {
  return document.getElementById('detail-root');
}

function emptyDetail() {
  const wrap = el('div', 'detail-inner');
  const empty = el('div', 'empty-state');
  empty.style.paddingTop = '90px';
  empty.appendChild(svgIcon('key', 30));
  empty.appendChild(el('div', 'empty-title', '从左侧选择一个条目'));
  empty.appendChild(el('div', 'empty-sub', '选中后即可查看并复制完整字段。使用 ↑ ↓ 快速切换条目。'));
  wrap.appendChild(empty);
  return wrap;
}

function backBar() {
  const bar = el('button', 'detail-back');
  bar.type = 'button';
  bar.appendChild(svgIcon('back', 14));
  bar.appendChild(el('span', '', '返回列表'));
  bar.addEventListener('click', function () {
    state.detailOpen = false;
    const pane = document.getElementById('master-view');
    if (pane) pane.classList.remove('detail-open');
  });
  return bar;
}

function heroHeader(opts) {
  const hero = el('div', 'hero');
  hero.appendChild(monogram(opts.title, opts.type, 52, true));
  const main = el('div', 'hero-main');
  const h1 = el('h1', 'hero-title', opts.title);
  main.appendChild(h1);
  const badges = el('div', 'hero-badges');
  if (opts.pinned) {
    const pin = el('span', 'pill warn');
    pin.appendChild(svgIcon('pinned', 10));
    pin.appendChild(el('span', '', '已置顶'));
    badges.appendChild(pin);
  }
  (opts.badges || []).forEach(function (b) {
    badges.appendChild(b);
  });
  main.appendChild(badges);
  if (opts.tags && opts.tags.length) {
    const tags = el('div', 'tags-row');
    opts.tags.forEach(function (tag) {
      tags.appendChild(el('span', 'pill tag', '#' + str(tag)));
    });
    main.appendChild(tags);
  }
  hero.appendChild(main);
  const aside = el('div', 'hero-aside');
  (opts.actions || []).forEach(function (a) { aside.appendChild(a); });
  if (aside.childNodes.length) hero.appendChild(aside);
  return hero;
}

function passwordStrength(pw) {
  const s = str(pw);
  if (!s) return null;
  let classes = 0;
  if (/[a-z]/.test(s)) classes += 1;
  if (/[A-Z]/.test(s)) classes += 1;
  if (/[0-9]/.test(s)) classes += 1;
  if (/[^A-Za-z0-9]/.test(s)) classes += 1;
  const unique = new Set(s.split('')).size;
  let score = 0;
  if (s.length >= 8) score += 1;
  if (s.length >= 12) score += 1;
  if (s.length >= 16) score += 1;
  if (s.length >= 20) score += 1;
  if (classes >= 2) score += 1;
  if (classes >= 3) score += 1;
  if (classes >= 4) score += 1;
  if (unique >= Math.min(s.length, 10)) score += 1;
  let level = 0;
  if (score >= 7) level = 3;
  else if (score >= 5) level = 2;
  else if (score >= 3) level = 1;
  if (s.length < 8) level = Math.min(level, 1);
  if (s.length < 6) level = 0;
  return { level: level, label: ['弱', '中', '强', '极强'][level] };
}

function charKind(ch) {
  if (/[0-9]/.test(ch)) return 'pw-digit';
  if (/[A-Za-z]/.test(ch)) return 'pw-letter';
  return 'pw-symbol';
}

function paintPassword(target, password) {
  const text = str(password);
  let buffer = '';
  let kind = '';
  for (let i = 0; i <= text.length; i++) {
    const current = i < text.length ? charKind(text.charAt(i)) : '';
    if (i === text.length || (kind && current !== kind)) {
      target.appendChild(el('span', kind, buffer));
      buffer = '';
    }
    if (i < text.length) {
      kind = current;
      buffer += text.charAt(i);
    }
  }
}

function secretRow(opts) {
  const row = el('div', 'crow');
  const label = el('div', 'crow-label');
  if (opts.icon) label.appendChild(svgIcon(opts.icon, 12));
  label.appendChild(el('span', '', opts.label));
  row.appendChild(label);

  const value = el('div', 'crow-value' + (opts.dim ? ' dim' : ''));
  const actions = el('div', 'crow-actions');
  const key = opts.revealKey;
  const sensitive = !!opts.sensitive;

  function paint() {
    clearNode(value);
    const isOpen = !sensitive || state.revealed.has(key);
    if (!isOpen) {
      value.appendChild(el('span', 'pw-mask', '••••••••••••'));
      if (opts.strength) value.appendChild(makeStrengthPill(opts.strength));
      return;
    }
    if (opts.password) {
      const holder = el('span', 'secret-value');
      paintPassword(holder, opts.value);
      value.appendChild(holder);
    } else {
      value.textContent = str(opts.value) || '—';
    }
    if (opts.strength) value.appendChild(makeStrengthPill(opts.strength));
  }

  paint();

  if (sensitive) {
    const eye = iconButton('eye', '显示 / 隐藏', function () {
      if (state.revealed.has(key)) state.revealed.delete(key);
      else state.revealed.add(key);
      paint();
      setIcon(eye, state.revealed.has(key) ? 'eye-off' : 'eye', 14);
      eye.title = state.revealed.has(key) ? '隐藏' : '显示';
    }, '', 14);
    setIcon(eye, state.revealed.has(key) ? 'eye-off' : 'eye', 14);
    actions.appendChild(eye);
  }
  if (opts.largeType) {
    actions.appendChild(iconButton('type', '大字查看', function () {
      openLargeType(opts.title || '密码', opts.value);
    }, '', 14));
  }
  if (opts.url) {
    const link = el('a', 'icon-btn');
    link.href = str(opts.value);
    link.target = '_blank';
    link.rel = 'noopener noreferrer';
    link.title = '在浏览器打开';
    link.setAttribute('aria-label', '在浏览器打开');
    link.appendChild(svgIcon('external', 14));
    actions.appendChild(link);
  }
  actions.appendChild(copyBtn(opts.value, { size: 13, square: true, title: '复制' + opts.label }));
  row.appendChild(value);
  row.appendChild(actions);
  return row;
}

function makeStrengthPill(strength) {
  const pill = el('span', 'pill strength-' + strength.level);
  pill.style.marginLeft = '8px';
  pill.appendChild(el('span', '', strength.label));
  return pill;
}

function accountTotpMatch(item) {
  const list = (state.vault && state.vault.totps) || [];
  if (!list.length) return null;
  const targets = [];
  const host = normText(hostOf(item.websiteUrl));
  targets.push(normText(item.title));
  if (host) targets.push(host);
  const ids = [str(item.username), str(item.email)].filter(Boolean).map(normText).filter(Boolean);
  let best = null;
  for (let i = 0; i < list.length; i++) {
    const t = list[i] || {};
    const issuer = normText(t.issuer);
    const account = normText(t.account);
    let score = 0;
    for (let j = 0; j < targets.length; j++) {
      const target = targets[j];
      if (!target || target.length < 2) continue;
      if (issuer && (issuer === target || issuer.indexOf(target) >= 0 || target.indexOf(issuer) >= 0)) score += 2;
      if (host && issuer && host.indexOf(issuer) >= 0) score += 1;
    }
    for (let k = 0; k < ids.length; k++) {
      if (account && account === ids[k]) score += 3;
      else if (account && ids[k] && (account.indexOf(ids[k]) >= 0 || ids[k].indexOf(account) >= 0)) score += 1;
    }
    if (score > 0 && (!best || score > best.score)) best = { item: t, score: score };
  }
  return best ? best.item : null;
}

function matchedTotpBanner(item) {
  const match = accountTotpMatch(item);
  if (!match) return null;
  const banner = el('div', 'tfa-banner');
  const main = el('div', 'tfa-banner-main');
  const label = el('div', 'tfa-banner-label');
  label.appendChild(el('span', 'dot-live'));
  label.appendChild(el('span', '', '已匹配 2FA'));
  main.appendChild(label);
  main.appendChild(el('div', 'tfa-banner-issuer', str(match.issuer) + (match.account ? ' · ' + str(match.account) : '')));
  banner.appendChild(main);

  const code = el('div', 'tfa-code', str(match.formatted) || formatCode(str(match.code)));
  banner.appendChild(code);
  banner.appendChild(totpRing(match, true));

  const actions = el('div', 'tfa-actions');
  actions.appendChild(copyBtn(function () { return str(match.code); }, { label: '复制 2FA', size: 12 }));
  banner.appendChild(actions);

  state.liveBanner = { item: match, code: code };
  return banner;
}

function formatCode(code) {
  const s = str(code).replace(/\s+/g, '');
  if (s.length === 6) return s.slice(0, 3) + ' ' + s.slice(3);
  if (s.length === 8) return s.slice(0, 4) + ' ' + s.slice(4);
  return s;
}

const RING_RADIUS = 20;
const RING_CIRC = 2 * Math.PI * RING_RADIUS;

function totpRing(item, small) {
  const wrap = el('div', 'ring-wrap' + (small ? ' small' : ''));
  const svg = svgNode('svg', {
    width: small ? '38' : '48', height: small ? '38' : '48',
    viewBox: '0 0 48 48', 'aria-hidden': 'true', focusable: 'false'
  });
  const track = svgNode('circle', {
    cx: '24', cy: '24', r: String(RING_RADIUS),
    fill: 'none', stroke: 'var(--border-strong)', 'stroke-width': '3'
  });
  const path = svgNode('circle', {
    cx: '24', cy: '24', r: String(RING_RADIUS),
    fill: 'none', stroke: 'var(--ok)', 'stroke-width': '3',
    'stroke-linecap': 'round',
    'stroke-dasharray': RING_CIRC.toFixed(2),
    'stroke-dashoffset': '0'
  });
  svg.appendChild(track);
  svg.appendChild(path);
  wrap.appendChild(svg);
  const sec = el('div', 'ring-sec', '0');
  wrap.appendChild(sec);
  const view = { item: item, path: path, sec: sec, wrap: wrap };
  state.totpRings.push(view);
  updateRing(view);
  return wrap;
}

function updateRing(view) {
  const period = Number(view.item.period) > 0 ? Number(view.item.period) : 30;
  const remain = Math.max(0, Math.min(period, Number(view.item.remainingSeconds) || 0));
  const ratio = period > 0 ? remain / period : 0;
  view.path.setAttribute('stroke-dashoffset', (RING_CIRC * (1 - ratio)).toFixed(2));
  const color = remain <= 5 ? 'var(--danger)' : (remain <= 10 ? 'var(--warn)' : 'var(--ok)');
  view.path.setAttribute('stroke', color);
  view.sec.textContent = String(remain);
  view.wrap.classList.toggle('is-danger', remain <= 5);
}

function renderAccountDetail(entry) {
  const item = entry.item;
  const wrap = el('div', 'detail-inner');
  wrap.appendChild(backBar());

  const actions = [];
  const password = str(item.password);
  const username = str(item.username);
  const email = str(item.email);

  const host = hostOf(item.websiteUrl);
  const badges = [];
  if (host) {
    if (isHttpUrl(item.websiteUrl)) {
      const link = el('a', 'host-link');
      link.href = str(item.websiteUrl);
      link.target = '_blank';
      link.rel = 'noopener noreferrer';
      link.appendChild(svgIcon('globe', 11));
      link.appendChild(el('span', 'host-text', host));
      badges.push(link);
    } else {
      const badge = el('span', 'pill');
      badge.appendChild(svgIcon('globe', 11));
      badge.appendChild(el('span', 'host-text', host));
      badges.push(badge);
    }
  }
  if (str(item.groupName)) {
    const g = el('span', 'pill group');
    g.appendChild(svgIcon('folder', 11));
    g.appendChild(el('span', '', str(item.groupName)));
    badges.push(g);
  }

  wrap.appendChild(heroHeader({
    title: str(item.title) || '未命名账号',
    type: 'account',
    pinned: item.pinned === true,
    badges: badges,
    tags: Array.isArray(item.tags) ? item.tags : []
  }));

  const strip = el('div', 'action-strip');
  if (password) {
    const primary = button('', 'btn btn-primary');
    primary.appendChild(svgIcon('key', 13));
    primary.appendChild(el('span', '', '复制密码'));
    primary.appendChild(el('span', 'keycap', 'C'));
    primary.addEventListener('click', function () { copyText(password); });
    strip.appendChild(primary);
    actions.push(primary);
  }
  if (username) {
    const b = button('', 'btn btn-ghost');
    b.appendChild(svgIcon('accounts', 13));
    b.appendChild(el('span', '', '复制用户名'));
    b.addEventListener('click', function () { copyText(username); });
    strip.appendChild(b);
  }
  if (email && email !== username) {
    const b = button('', 'btn btn-ghost');
    b.appendChild(svgIcon('mail', 13));
    b.appendChild(el('span', '', '复制邮箱'));
    b.addEventListener('click', function () { copyText(email); });
    strip.appendChild(b);
  }
  if (password) {
    const b = button('', 'btn btn-ghost');
    b.appendChild(svgIcon('type', 13));
    b.appendChild(el('span', '', '大字查看密码'));
    b.addEventListener('click', function () { openLargeType(str(item.title) || '密码', password); });
    strip.appendChild(b);
  }
  if (strip.childNodes.length) wrap.appendChild(strip);

  const banner = matchedTotpBanner(item);
  if (banner) wrap.appendChild(banner);

  const card = el('div', 'card');
  const hd = el('div', 'card-hd');
  hd.appendChild(svgIcon('lock', 13));
  hd.appendChild(el('span', '', '凭证'));
  card.appendChild(hd);

  if (username) {
    card.appendChild(secretRow({ label: '用户名', icon: 'accounts', value: username, title: '用户名' }));
  }
  if (password) {
    card.appendChild(secretRow({
      label: '密码', icon: 'key', value: password, sensitive: true, password: true,
      revealKey: 'pw:' + entry.id, strength: passwordStrength(password), title: '密码', largeType: true
    }));
  }
  if (email) {
    card.appendChild(secretRow({ label: '邮箱', icon: 'mail', value: email, title: '邮箱' }));
  }
  if (str(item.phone)) {
    card.appendChild(secretRow({ label: '手机号', icon: 'phone', value: str(item.phone), title: '手机号' }));
  }
  if (str(item.websiteUrl)) {
    card.appendChild(secretRow({
      label: '网址', icon: 'globe', value: str(item.websiteUrl), dim: true,
      url: isHttpUrl(item.websiteUrl), title: '网址'
    }));
  }
  if (card.querySelector('.crow')) wrap.appendChild(card);

  const fields = Array.isArray(item.customFields) ? item.customFields : [];
  if (fields.length) {
    const fc = el('div', 'card');
    const fhd = el('div', 'card-hd');
    fhd.appendChild(svgIcon('list', 13));
    fhd.appendChild(el('span', '', '自定义字段'));
    fhd.appendChild(el('span', 'spacer'));
    fhd.appendChild(el('span', 'count', String(fields.length)));
    fc.appendChild(fhd);
    fields.forEach(function (field, index) {
      const name = str(field.name) || '字段';
      const value = str(field.value);
      fc.appendChild(secretRow({
        label: name,
        icon: 'hash',
        value: value,
        sensitive: !!field.sensitive,
        revealKey: 'field:' + entry.id + ':' + index,
        url: isHttpUrl(value),
        dim: !field.sensitive,
        title: name
      }));
    });
    wrap.appendChild(fc);
  }

  const notesCard = notesSection(entry, str(item.notes));
  if (notesCard) wrap.appendChild(notesCard);

  return wrap;
}

/* ============================================================
 * 11. 备注 / 逐行复制
 * ============================================================ */
function notesSection(entry, notes) {
  const text = str(notes);
  if (!text.trim()) return null;
  const card = el('div', 'card');
  const hd = el('div', 'card-hd');
  hd.appendChild(svgIcon('list', 13));
  hd.appendChild(el('span', '', '备注'));

  const lines = text.split('\n').map(function (line) { return line.trim(); }).filter(Boolean);
  const autoLine = lines.length >= 3 && lines.every(function (line) { return line.length <= 60; });
  const modeKey = 'notes:' + entry.id;
  const enabled = state.notesMode[modeKey] === undefined ? autoLine : !!state.notesMode[modeKey];

  hd.appendChild(el('span', 'spacer'));
  const toggle = el('button', 'pill-toggle' + (enabled ? ' on' : ''));
  toggle.type = 'button';
  toggle.appendChild(svgIcon('list', 10));
  toggle.appendChild(el('span', '', '逐行复制'));
  hd.appendChild(toggle);
  hd.appendChild(copyBtn(text, { label: '复制全部', size: 11 }));
  card.appendChild(hd);

  const body = el('div');
  let lineMode = enabled;

  function paint() {
    clearNode(body);
    if (lineMode && lines.length) {
      lines.forEach(function (line, index) {
        const row = el('button', 'note-line');
        row.type = 'button';
        row.title = '复制这一行';
        row.appendChild(el('span', 'nl-idx', String(index + 1)));
        row.appendChild(el('span', 'nl-text', line));
        const icon = el('span', 'nl-copy');
        icon.appendChild(svgIcon('copy', 12));
        row.appendChild(icon);
        row.addEventListener('click', function () { copyText(line); });
        body.appendChild(row);
      });
    } else {
      body.appendChild(el('pre', 'notes-pre', text));
    }
    toggle.classList.toggle('on', lineMode);
  }

  toggle.addEventListener('click', function () {
    lineMode = !lineMode;
    state.notesMode[modeKey] = lineMode;
    paint();
  });

  paint();
  card.appendChild(body);
  return card;
}

/* ============================================================
 * 12. 详情 —— AI 配置
 * ============================================================ */
function aiState(entry) {
  const item = entry.item;
  const keys = Array.isArray(item.keys) ? item.keys : [];
  let keyIndex = state.aiKey[entry.id];
  if (!isFinite(keyIndex) || keyIndex < 0 || keyIndex >= keys.length) keyIndex = 0;
  state.aiKey[entry.id] = keyIndex;
  const activeKey = keys[keyIndex] || {};
  const models = Array.isArray(activeKey.models) ? activeKey.models.map(str).filter(Boolean) : [];
  let model = state.aiModel[entry.id];
  if (model === undefined) model = models.length ? models[0] : '';
  let tab = state.aiSnippet[entry.id] || 'env';
  if (tab !== 'env' && tab !== 'export' && tab !== 'curl') tab = 'env';
  return { keys: keys, keyIndex: keyIndex, key: activeKey, models: models, model: model, tab: tab };
}

function snippetFor(key, tab, models, model) {
  const source = tab === 'export' ? key.exportSnippet : (tab === 'curl' ? key.curlSnippet : key.envSnippet);
  let text = str(source);
  if (!text) text = '# 该 Key 暂无 ' + (tab === 'env' ? '.env' : tab) + ' 片段';
  if (model) {
    models.forEach(function (m) {
      if (m && m !== model) text = text.split(m).join(model);
    });
  }
  return text;
}

function renderAiDetail(entry) {
  const item = entry.item;
  const wrap = el('div', 'detail-inner');
  wrap.appendChild(backBar());
  const info = aiState(entry);
  const key = info.key;

  const badges = [];
  const platform = str(item.platform) || 'OpenAI';
  const platformPill = el('span', 'pill accent');
  platformPill.appendChild(svgIcon('ai', 11));
  platformPill.appendChild(el('span', '', platform));
  badges.push(platformPill);
  if (str(item.groupName)) {
    const g = el('span', 'pill group');
    g.appendChild(svgIcon('folder', 11));
    g.appendChild(el('span', '', str(item.groupName)));
    badges.push(g);
  }
  wrap.appendChild(heroHeader({
    title: str(item.title) || '未命名配置',
    type: 'ai',
    pinned: item.pinned === true,
    badges: badges,
    tags: Array.isArray(item.tags) ? item.tags : []
  }));

  const strip = el('div', 'action-strip');
  if (str(item.baseUrl)) {
    const b = button('', 'btn btn-ghost');
    b.appendChild(svgIcon('server', 13));
    b.appendChild(el('span', '', '复制 BaseURL'));
    b.addEventListener('click', function () { copyText(str(item.baseUrl)); });
    strip.appendChild(b);
  }
  if (str(key.apiKey)) {
    const b = button('', 'btn btn-primary');
    b.appendChild(svgIcon('key', 13));
    b.appendChild(el('span', '', '复制 API Key'));
    b.addEventListener('click', function () { copyText(str(key.apiKey)); });
    strip.appendChild(b);
  }
  if (strip.childNodes.length) wrap.appendChild(strip);

  if (str(item.baseUrl)) {
    const card = el('div', 'card');
    const hd = el('div', 'card-hd');
    hd.appendChild(svgIcon('server', 13));
    hd.appendChild(el('span', '', '接口地址'));
    card.appendChild(hd);
    card.appendChild(secretRow({
      label: 'BaseURL', icon: 'globe', value: str(item.baseUrl), dim: true,
      url: isHttpUrl(item.baseUrl), title: 'BaseURL'
    }));
    wrap.appendChild(card);
  }

  const keyCard = el('div', 'card');
  const khd = el('div', 'card-hd');
  khd.appendChild(svgIcon('key', 13));
  khd.appendChild(el('span', '', info.keys.length > 1 ? '密钥 · ' + info.keys.length + ' 个' : '密钥'));
  keyCard.appendChild(khd);

  if (info.keys.length > 1) {
    const tabs = el('div', 'key-tabs');
    info.keys.forEach(function (k, index) {
      const tab = el('button', 'key-tab' + (index === info.keyIndex ? ' active' : ''));
      tab.type = 'button';
      tab.appendChild(svgIcon('key', 11));
      tab.appendChild(el('span', 'key-tab-name', str(k.name) || ('Key ' + (index + 1))));
      tab.addEventListener('click', function () {
        state.aiKey[entry.id] = index;
        state.aiModel[entry.id] = undefined;
        renderDetail();
      });
      tabs.appendChild(tab);
    });
    keyCard.appendChild(tabs);
  }

  const apiKey = str(key.apiKey);
  keyCard.appendChild(secretRow({
    label: str(key.name) || 'API Key',
    icon: 'key',
    value: apiKey,
    sensitive: true,
    revealKey: 'ai:' + entry.id + ':' + info.keyIndex,
    title: 'API Key'
  }));

  if (info.models.length) {
    const pills = el('div', 'model-pills');
    info.models.forEach(function (model) {
      const pill = el('button', 'model-pill' + (model === info.model ? ' active' : ''));
      pill.type = 'button';
      pill.textContent = model;
      pill.title = '点击切换预览模型，双击复制模型名';
      pill.addEventListener('click', function () {
        state.aiModel[entry.id] = model;
        renderDetail();
      });
      pill.addEventListener('dblclick', function () { copyText(model); });
      pills.appendChild(pill);
    });
    keyCard.appendChild(pills);
    keyCard.appendChild(el('div', 'model-hint', '点击模型可切换下方代码片段中的默认模型，双击立即复制模型名。'));
  }

  const studioTabs = [
    { id: 'env', label: '.env' },
    { id: 'export', label: 'export' },
    { id: 'curl', label: 'cURL' }
  ];
  const hasSnippets = str(key.envSnippet) || str(key.exportSnippet) || str(key.curlSnippet);
  if (hasSnippets) {
    const studio = el('div', 'studio');
    const bar = el('div', 'studio-bar');
    const seg = el('div', 'seg');
    studioTabs.forEach(function (t) {
      const b = el('button', 'seg-item' + (info.tab === t.id ? ' active' : ''), t.label);
      b.type = 'button';
      b.addEventListener('click', function () {
        state.aiSnippet[entry.id] = t.id;
        renderDetail();
      });
      seg.appendChild(b);
    });
    bar.appendChild(seg);
    bar.appendChild(el('span', 'spacer'));
    bar.appendChild(copyBtn(function () {
      const current = aiState(entry);
      return snippetFor(current.key, current.tab, current.models, current.model);
    }, { label: '复制片段', size: 11 }));
    studio.appendChild(bar);
    studio.appendChild(el('pre', 'term', snippetFor(key, info.tab, info.models, info.model)));
    keyCard.appendChild(studio);
  }

  wrap.appendChild(keyCard);

  const notesCard = notesSection(entry, str(item.notes));
  if (notesCard) wrap.appendChild(notesCard);
  return wrap;
}

/* ============================================================
 * 13. 详情 —— 提示词
 * ============================================================ */
const VAR_PATTERN = /\{\{\s*([^{}]+?)\s*\}\}/g;

function collectVars(item) {
  const items = Array.isArray(item.items) ? item.items : [];
  const found = [];
  items.forEach(function (entry) {
    const content = str(entry.content);
    let match;
    VAR_PATTERN.lastIndex = 0;
    while ((match = VAR_PATTERN.exec(content)) !== null) {
      const name = varKey(match[1]);
      if (name && found.indexOf(name) < 0) found.push(name);
    }
  });
  return found;
}

function varKey(raw) {
  return str(raw).trim();
}

function substituteVars(content, values) {
  return str(content).replace(VAR_PATTERN, function (whole, name) {
    const key = varKey(name);
    const value = values[key];
    return value ? value : whole;
  });
}

function renderPromptDetail(entry) {
  const item = entry.item;
  const wrap = el('div', 'detail-inner');
  wrap.appendChild(backBar());
  const items = Array.isArray(item.items) ? item.items : [];
  const fields = Array.isArray(item.fields) ? item.fields : [];
  let total = 0;
  items.forEach(function (it) { total += charCount(it.content); });

  const badges = [];
  if (str(item.type)) badges.push(el('span', 'pill accent', str(item.type)));
  if (str(item.groupName)) {
    const g = el('span', 'pill group');
    g.appendChild(svgIcon('folder', 11));
    g.appendChild(el('span', '', str(item.groupName)));
    badges.push(g);
  }
  badges.push(el('span', 'pill', total + ' 字符'));

  wrap.appendChild(heroHeader({
    title: str(item.title) || '未命名提示词',
    type: 'prompt',
    pinned: item.pinned === true,
    badges: badges,
    tags: Array.isArray(item.tags) ? item.tags : []
  }));

  const strip = el('div', 'action-strip');
  if (items.length) {
    const b = button('', 'btn btn-primary');
    b.appendChild(svgIcon('copy', 13));
    b.appendChild(el('span', '', '复制正文'));
    b.addEventListener('click', function () {
      copyText(substituteVars(items[0].content, state.varValues[entry.id] || {}));
    });
    strip.appendChild(b);
  }
  if (strip.childNodes.length) wrap.appendChild(strip);

  const vars = collectVars(item);
  if (vars.length) {
    const card = el('div', 'card');
    const hd = el('div', 'card-hd');
    hd.appendChild(svgIcon('code', 13));
    hd.appendChild(el('span', '', '检测到模板变量'));
    hd.appendChild(el('span', 'spacer'));
    hd.appendChild(el('span', 'count', vars.length + ' 个'));
    card.appendChild(hd);

    const values = state.varValues[entry.id] || {};
    const grid = el('div', 'var-grid');
    vars.forEach(function (name) {
      const field = el('div', 'var-field');
      const label = el('div', 'var-label', '{{' + name + '}}');
      field.appendChild(label);
      const input = el('input', 'input');
      input.type = 'text';
      input.placeholder = '填写 ' + name;
      input.value = values[name] || '';
      input.addEventListener('input', function () {
        const bag = state.varValues[entry.id] || {};
        bag[name] = input.value;
        state.varValues[entry.id] = bag;
        preview.textContent = substituteVars(items.length ? items[0].content : '', bag);
      });
      field.appendChild(input);
      grid.appendChild(field);
    });
    card.appendChild(grid);

    const previewWrap = el('div', 'var-preview');
    const ph = el('div', 'var-preview-hd');
    ph.appendChild(svgIcon('eye', 11));
    ph.appendChild(el('span', '', '实时预览'));
    ph.appendChild(el('span', 'spacer'));
    ph.appendChild(button('复制填充后正文', 'copy-btn', function () {
      copyText(substituteVars(items.length ? items[0].content : '', state.varValues[entry.id] || {}));
    }));
    previewWrap.appendChild(ph);
    const preview = el('pre', '', substituteVars(items.length ? items[0].content : '', values));
    previewWrap.appendChild(preview);
    card.appendChild(previewWrap);
    wrap.appendChild(card);
  }

  if (items.length) {
    const card = el('div', 'card');
    const hd = el('div', 'card-hd');
    hd.appendChild(svgIcon('prompts', 13));
    hd.appendChild(el('span', '', '正文'));
    hd.appendChild(el('span', 'spacer'));
    hd.appendChild(el('span', 'count', items.length + ' 段'));
    card.appendChild(hd);

    items.forEach(function (promptItem) {
      const row = el('div', 'prompt-item');
      const head = el('div', 'prompt-item-hd');
      head.appendChild(el('span', 'prompt-item-name', str(promptItem.name) || '提示词'));
      head.appendChild(el('span', 'prompt-item-count', charCount(promptItem.content) + ' 字符'));
      head.appendChild(copyBtn(function () {
        return substituteVars(promptItem.content, state.varValues[entry.id] || {});
      }, { label: '复制正文', size: 11 }));
      row.appendChild(head);
      row.appendChild(el('pre', 'prompt-body', str(promptItem.content)));
      card.appendChild(row);
    });
    wrap.appendChild(card);
  }

  if (fields.length) {
    const card = el('div', 'card');
    const hd = el('div', 'card-hd');
    hd.appendChild(svgIcon('list', 13));
    hd.appendChild(el('span', '', '附加字段'));
    card.appendChild(hd);
    fields.forEach(function (field, index) {
      const value = str(field.value);
      card.appendChild(secretRow({
        label: str(field.name) || '字段',
        icon: 'hash',
        value: value,
        sensitive: !!field.sensitive,
        revealKey: 'pfield:' + entry.id + ':' + index,
        url: isHttpUrl(value),
        dim: true,
        title: str(field.name) || '字段'
      }));
    });
    wrap.appendChild(card);
  }

  const notesCard = notesSection(entry, str(item.notes));
  if (notesCard) wrap.appendChild(notesCard);
  return wrap;
}

function renderDetail() {
  const root = detailCanvas();
  if (!root) return;
  if (state.nav === 'totp' || state.nav === 'push') return;
  state.totpRings = [];
  state.liveBanner = null;
  clearNode(root);

  if (!state.detailOpen && window.innerWidth < 768) {
    return;
  }
  const entry = state.selectedId ? findEntry(state.selectedId) : null;
  if (!entry) {
    root.appendChild(emptyDetail());
    return;
  }
  let node;
  if (entry.type === 'account') node = renderAccountDetail(entry);
  else if (entry.type === 'ai') node = renderAiDetail(entry);
  else if (entry.type === 'prompt') node = renderPromptDetail(entry);
  else node = emptyDetail();
  root.appendChild(node);
}

/* ============================================================
 * 14. 2FA 看板
 * ============================================================ */
function renderTotpBoard() {
  const root = document.getElementById('totp-grid');
  if (!root) return;
  clearNode(root);
  state.totpRings = [];
  const list = (state.vault && state.vault.totps) || [];
  const query = state.totpQuery.trim();
  const filtered = list.filter(function (item) {
    return matches(query, [item.issuer, item.account, item.groupName]);
  });

  if (!filtered.length) {
    const empty = el('div', 'empty-state');
    empty.style.gridColumn = '1 / -1';
    empty.style.padding = '64px 24px';
    empty.appendChild(svgIcon(query ? 'search' : 'totp', 28));
    empty.appendChild(el('div', 'empty-title', query ? '没有匹配的 2FA 条目' : '还没有 2FA 条目'));
    empty.appendChild(el('div', 'empty-sub', query
      ? '试试服务商名称或账号的一部分。'
      : '在手机端添加动态码后，这里会实时显示本地倒计时。'));
    root.appendChild(empty);
    return;
  }

  filtered.forEach(function (item) {
    root.appendChild(buildTotpCard(item));
  });
}

function buildTotpCard(item) {
  const card = el('div', 'totp-card');
  const hd = el('div', 'totp-hd');
  hd.appendChild(monogram(str(item.issuer) || str(item.account), '', 34, false));
  const hdMain = el('div', 'totp-hd-main');
  hdMain.appendChild(el('div', 'totp-issuer', str(item.issuer) || '2FA'));
  hdMain.appendChild(el('div', 'totp-account', str(item.account) || '未填写账号'));
  hd.appendChild(hdMain);
  if (item.pinned === true) hd.appendChild(iconSlot('pinned', 12, 'row-star'));
  card.appendChild(hd);

  const codeRow = el('button', 'totp-code-row');
  codeRow.type = 'button';
  codeRow.title = '点击复制验证码';
  codeRow.appendChild(el('div', 'totp-code', str(item.formatted) || formatCode(str(item.code)) || '------'));
  codeRow.appendChild(totpRing(item, false));
  let flashTimer = 0;
  codeRow.addEventListener('click', async function () {
    const ok = await copyText(str(item.code), true);
    if (ok) {
      toast('验证码已复制', 'ok');
      card.classList.add('flash');
      if (flashTimer) clearTimeout(flashTimer);
      flashTimer = setTimeout(function () { card.classList.remove('flash'); }, 900);
    } else {
      toast('复制失败，请长按选择', 'warn');
    }
  });
  card.appendChild(codeRow);

  const ft = el('div', 'totp-ft');
  ft.appendChild(el('span', 'totp-hint', '点击验证码即可复制'));
  const codes = Array.isArray(item.recoveryCodes) ? item.recoveryCodes : [];
  if (codes.length) {
    const remaining = codes.filter(function (c) { return !c.used; }).length;
    const b = button('恢复码 (剩余 ' + remaining + ')', 'copy-btn recovery-btn', function () {
      openRecoveryModal(item);
    });
    ft.appendChild(b);
  }
  card.appendChild(ft);
  return card;
}

function tickTotp() {
  if (!state.token || !state.vault) return;
  const list = state.vault.totps || [];
  let needRefresh = false;
  list.forEach(function (item) {
    const current = Number(item.remainingSeconds);
    if (isFinite(current) && current > 0) item.remainingSeconds = current - 1;
    if (Number(item.remainingSeconds) <= 0) needRefresh = true;
  });
  for (let i = 0; i < state.totpRings.length; i++) updateRing(state.totpRings[i]);
  if (state.liveBanner && state.liveBanner.code) {
    const item = state.liveBanner.item;
    state.liveBanner.code.textContent = str(item.formatted) || formatCode(str(item.code));
  }
  if (needRefresh && list.length) refreshTotp();
}

/* ============================================================
 * 15. 推送工作室
 * ============================================================ */
const PUSH_SCHEMA = {
  prompt: {
    label: '提示词',
    icon: 'prompts',
    fields: [
      { key: 'title', label: '标题', required: true, placeholder: '例如：代码审查模板' },
      { key: 'itemName', label: '提示词名称', placeholder: '主提示词' },
      { key: 'content', label: '正文', required: true, multiline: true, placeholder: '粘贴可直接使用的提示词内容' },
      { key: 'notes', label: '备注', multiline: true, placeholder: '可选' }
    ]
  },
  ai: {
    label: 'AI 配置',
    icon: 'ai',
    fields: [
      { key: 'title', label: '标题', required: true, placeholder: '例如：OpenAI 主力账号' },
      { key: 'baseUrl', label: 'BaseURL', required: true, placeholder: 'https://api.example.com/v1' },
      { key: 'keyName', label: 'Key 名称', placeholder: '默认' },
      { key: 'apiKey', label: 'API Key', required: true, password: true, placeholder: 'sk-…' },
      { key: 'models', label: '模型列表', placeholder: '用逗号分隔，如 gpt-4o-mini, gpt-4.1' },
      { key: 'notes', label: '备注', multiline: true, placeholder: '可选' }
    ]
  },
  account: {
    label: '账号',
    icon: 'accounts',
    fields: [
      { key: 'title', label: '标题', required: true, placeholder: '例如：GitHub' },
      { key: 'username', label: '用户名', placeholder: '可选' },
      { key: 'password', label: '密码', password: true, generator: true, placeholder: '可选，可一键生成强密码' },
      { key: 'email', label: '邮箱', placeholder: '可选' },
      { key: 'phone', label: '手机号', placeholder: '可选' },
      { key: 'websiteUrl', label: '网址', placeholder: 'https://example.com' },
      { key: 'notes', label: '备注', multiline: true, placeholder: '可选' }
    ]
  }
};

function renderPushSeg() {
  const seg = document.getElementById('push-seg');
  if (!seg) return;
  clearNode(seg);
  ['prompt', 'ai', 'account'].forEach(function (kind) {
    const def = PUSH_SCHEMA[kind];
    const b = el('button', 'seg-item' + (state.pushKind === kind ? ' active' : ''));
    b.type = 'button';
    b.setAttribute('role', 'tab');
    b.appendChild(svgIcon(def.icon, 12));
    b.appendChild(el('span', '', def.label));
    b.addEventListener('click', function () {
      if (state.pushKind === kind) return;
      state.pushKind = kind;
      renderPushStudio();
    });
    seg.appendChild(b);
  });
}

function renderPushStudio() {
  renderPushSeg();
  const root = document.getElementById('push-fields');
  if (!root) return;
  buildPushFields(root);
  renderPushLog();
  const submit = document.getElementById('push-submit');
  if (submit && !submit.childNodes.length) {
    submit.appendChild(svgIcon('push', 13));
    submit.appendChild(el('span', '', '加密推送到手机'));
  }
}

function buildPushFields(root) {
  clearNode(root);
  root.setAttribute('data-kind', state.pushKind);
  const schema = PUSH_SCHEMA[state.pushKind] || PUSH_SCHEMA.prompt;
  schema.fields.forEach(function (field) {
    const row = el('div', 'field-row');
    const label = el('label', 'field-label', field.label);
    if (field.required) {
      label.appendChild(el('span', 'req', '*'));
    }
    row.appendChild(label);

    let input;
    if (field.multiline) {
      input = el('textarea', 'input');
      input.rows = field.key === 'content' ? 8 : 3;
    } else {
      input = el('input', 'input');
      input.type = field.password ? 'password' : 'text';
      if (field.password) input.autocomplete = 'new-password';
    }
    input.setAttribute('data-key', field.key);
    if (field.placeholder) input.placeholder = field.placeholder;
    input.id = 'push-field-' + field.key;

    if (field.password) {
      const wrap = el('div', field.generator ? 'input-wrap has-gen' : 'input-wrap');
      wrap.appendChild(input);
      const eye = iconButton('eye', '显示 / 隐藏', function () {
        input.type = input.type === 'password' ? 'text' : 'password';
        setIcon(eye, input.type === 'password' ? 'eye' : 'eye-off', 14);
      }, 'input-inline-btn', 14);
      wrap.appendChild(eye);
      if (field.generator) {
        const dice = iconButton('dice', '生成强随机密码', function () {
          input.value = generatePassword(20);
          input.type = 'text';
          setIcon(eye, 'eye-off', 14);
          toast('已生成 20 位强随机密码', 'ok');
        }, 'input-inline-btn', 14);
        dice.style.right = '34px';
        wrap.appendChild(dice);
      }
      row.appendChild(wrap);
    } else {
      row.appendChild(input);
    }
    root.appendChild(row);

    input.addEventListener('keydown', function (event) {
      if ((event.ctrlKey || event.metaKey) && event.key === 'Enter') {
        event.preventDefault();
        submitPush();
      }
    });
  });
}

function generatePassword(length) {
  const lower = 'abcdefghijkmnopqrstuvwxyz';
  const upper = 'ABCDEFGHJKLMNPQRSTUVWXYZ';
  const digits = '23456789';
  const symbols = '!@#*_-+=?';
  const all = lower + upper + digits + symbols;
  const bytes = new Uint32Array(length + 8);
  crypto.getRandomValues(bytes);
  let out = '';
  const pools = [lower, upper, digits, symbols];
  for (let i = 0; i < pools.length; i++) {
    out += pools[i].charAt(bytes[i] % pools[i].length);
  }
  for (let i = pools.length; i < length; i++) {
    out += all.charAt(bytes[i] % all.length);
  }
  const chars = out.split('');
  for (let i = chars.length - 1; i > 0; i--) {
    const j = bytes[length + (i % 8)] % (i + 1);
    const tmp = chars[i];
    chars[i] = chars[j];
    chars[j] = tmp;
  }
  return chars.join('');
}

function renderPushLog() {
  const root = document.getElementById('push-log-list');
  const count = document.getElementById('push-log-count');
  if (count) count.textContent = String(state.pushHistory.length);
  if (!root) return;
  clearNode(root);
  if (!state.pushHistory.length) {
    const empty = el('div', 'empty-state');
    empty.appendChild(svgIcon('inbox', 22));
    empty.appendChild(el('div', 'empty-title', '本次会话还没有推送'));
    empty.appendChild(el('div', 'empty-sub', '左侧填写内容后加密发送，记录只保留在当前浏览器会话中。'));
    root.appendChild(empty);
    return;
  }
  state.pushHistory.forEach(function (entry) {
    const row = el('div', 'push-log-row');
    const pill = el('span', 'pill accent');
    pill.appendChild(svgIcon(PUSH_SCHEMA[entry.kind] ? PUSH_SCHEMA[entry.kind].icon : 'inbox', 10));
    pill.appendChild(el('span', '', PUSH_SCHEMA[entry.kind] ? PUSH_SCHEMA[entry.kind].label : '条目'));
    row.appendChild(pill);
    const main = el('div', 'push-log-main');
    main.appendChild(el('div', 'push-log-title', entry.title));
    main.appendChild(el('div', 'push-log-time', entry.time));
    row.appendChild(main);
    row.appendChild(iconSlot('check', 14, 'push-log-check'));
    root.appendChild(row);
  });
}

function setPushStatus(text, kind) {
  const node = document.getElementById('push-status');
  if (!node) return;
  node.textContent = text || '';
  node.className = 'push-status' + (kind ? ' ' + kind : '');
}

function collectPushPayload() {
  const root = document.getElementById('push-fields');
  const payload = { kind: state.pushKind };
  if (!root) return payload;
  const inputs = root.querySelectorAll('[data-key]');
  for (let i = 0; i < inputs.length; i++) {
    payload[inputs[i].getAttribute('data-key')] = inputs[i].value;
  }
  return payload;
}

function resetPushForm() {
  const root = document.getElementById('push-fields');
  if (!root) return;
  const inputs = root.querySelectorAll('[data-key]');
  for (let i = 0; i < inputs.length; i++) inputs[i].value = '';
  const first = root.querySelector('[data-key="title"]');
  if (first) first.focus();
  setPushStatus('', '');
}

async function submitPush() {
  const payload = collectPushPayload();
  const title = str(payload.title).trim();
  if (!title) {
    setPushStatus('请填写标题', 'error');
    return;
  }
  if (state.pushKind === 'prompt' && !str(payload.content).trim()) {
    setPushStatus('请填写提示词正文', 'error');
    return;
  }
  if (state.pushKind === 'ai' && (!str(payload.baseUrl).trim() || !str(payload.apiKey).trim())) {
    setPushStatus('BaseURL 与 API Key 都不能为空', 'error');
    return;
  }
  if (state.pushKind === 'account' && !str(payload.username).trim() && !str(payload.password) && !str(payload.websiteUrl).trim()) {
    setPushStatus('用户名、密码、网址至少填一项', 'error');
    return;
  }
  if (!state.allowPush) {
    setPushStatus('手机端已关闭推送权限', 'error');
    return;
  }
  const submit = document.getElementById('push-submit');
  if (submit) submit.disabled = true;
  setPushStatus('正在加密并推送到手机…', '');

  const body = { kind: state.pushKind };
  const schema = PUSH_SCHEMA[state.pushKind];
  schema.fields.forEach(function (field) {
    const value = str(payload[field.key]).trim();
    if (value) body[field.key] = field.key === 'models' ? value : payload[field.key];
  });
  body.title = title;

  try {
    const result = await api('/api/push', body);
    if (result && result.ok) {
      const now = new Date();
      const time = [now.getHours(), now.getMinutes(), now.getSeconds()].map(function (n) {
        return n < 10 ? '0' + n : String(n);
      }).join(':');
      state.pushHistory.unshift({ kind: state.pushKind, title: title, time: time });
      setPushStatus(result.message || '已加密推送到手机密盒', 'ok');
      toast('已推送到手机', 'ok');
      resetPushForm();
      renderPushLog();
      await loadVault(true);
    } else {
      setPushStatus(result && result.message ? result.message : '推送失败', 'error');
    }
  } catch (e) {
    if (e && e.sessionEnded) return;
    setPushStatus(e && e.message ? e.message : '推送失败', 'error');
  } finally {
    if (submit) submit.disabled = false;
  }
}

/* ============================================================
 * 16. 弹层
 * ============================================================ */
const MODAL_TITLES = {
  largeType: '大字查看',
  recovery: '恢复码',
  shortcuts: '键盘快捷键'
};

function openModal(opts) {
  const root = document.getElementById('modal-root');
  if (!root) return null;
  closeModal();
  state.modal = opts.name || 'modal';
  state.lastFocus = document.activeElement;
  clearNode(root);

  const layer = el('div', 'modal-layer');
  layer.setAttribute('role', 'dialog');
  layer.setAttribute('aria-modal', 'true');
  const modal = el('div', 'modal' + (opts.wide ? ' wide' : '') + (opts.narrow ? ' narrow' : ''));
  const hd = el('div', 'modal-hd');
  hd.appendChild(svgIcon(opts.icon || 'info', 15));
  hd.appendChild(el('div', 'modal-title', opts.title || ''));
  hd.appendChild(iconButton('x', '关闭 (Esc)', function () { closeModal(); }, '', 15));
  modal.appendChild(hd);

  const body = el('div', 'modal-bd');
  if (opts.body) body.appendChild(opts.body);
  modal.appendChild(body);

  const ft = el('div', 'modal-ft');
  ft.appendChild(el('span', 'spacer'));
  (opts.footer || []).forEach(function (node) { ft.appendChild(node); });
  const closeBtn = button('关闭 (Esc)', 'btn btn-ghost', function () { closeModal(); });
  ft.appendChild(closeBtn);
  modal.appendChild(ft);
  layer.appendChild(modal);

  layer.addEventListener('mousedown', function (event) {
    if (event.target === layer) closeModal();
  });
  root.appendChild(layer);
  setTimeout(function () {
    const focusable = modal.querySelector('button');
    if (focusable) focusable.focus();
  }, 30);
  return modal;
}

function closeModal() {
  const root = document.getElementById('modal-root');
  if (!root) return;
  const had = state.modal;
  clearNode(root);
  state.modal = null;
  if (had && state.lastFocus && typeof state.lastFocus.focus === 'function') {
    try { state.lastFocus.focus(); } catch (e) { /* 焦点元素可能已被移除 */ }
  }
  state.lastFocus = null;
}

function openLargeType(title, password) {
  const text = str(password);
  const body = el('div');
  const grid = el('div', 'lt-grid');
  for (let i = 0; i < text.length; i++) {
    const ch = text.charAt(i);
    if (ch === ' ') {
      const space = el('div', 'lt-space');
      grid.appendChild(space);
      continue;
    }
    const tile = el('div', 'lt-tile');
    tile.appendChild(el('span', charKind(ch), ch));
    tile.appendChild(el('span', 'lt-idx', String(i + 1)));
    grid.appendChild(tile);
  }
  body.appendChild(grid);
  body.appendChild(el('div', 'lt-note', '数字以蓝色、符号以粉色标记，便于在另一台设备上逐字输入。'));

  openModal({
    name: 'largeType',
    title: title + ' · 大字查看',
    icon: 'type',
    wide: true,
    body: body,
    footer: [copyBtn(function () { return text; }, { label: '复制密码', size: 12 })]
  });
}

function openRecoveryModal(item) {
  const codes = Array.isArray(item.recoveryCodes) ? item.recoveryCodes : [];
  const body = el('div');
  const list = el('div', 'rec-list');
  let revealed = false;
  const render = function () {
    clearNode(list);
    if (!codes.length) {
      list.appendChild(el('div', 'rec-row', '该条目没有恢复码'));
      return;
    }
    codes.forEach(function (code, index) {
      const row = el('div', 'rec-row' + (code.used ? ' used' : ''));
      row.appendChild(el('span', 'rec-idx', String(index + 1)));
      const value = el('span', 'rec-code');
      value.textContent = revealed ? str(code.code) : '••••••••';
      if (!revealed) value.classList.add('rec-mask');
      row.appendChild(value);
      row.appendChild(copyBtn(str(code.code), { square: true, size: 12, title: '复制恢复码 ' + (index + 1) }));
      list.appendChild(row);
    });
  };
  render();
  body.appendChild(list);
  const toggle = button('显示恢复码', 'btn btn-ghost btn-sm', function () {
    revealed = !revealed;
    toggle.textContent = revealed ? '隐藏恢复码' : '显示恢复码';
    render();
  });
  const used = codes.filter(function (c) { return c.used; }).length;
  body.appendChild(el('div', 'lt-note', '共 ' + codes.length + ' 个恢复码，已使用 ' + used + ' 个。已使用的会以删除线标记。'));

  openModal({
    name: 'recovery',
    title: (str(item.issuer) || '2FA') + ' · 恢复码',
    icon: 'shield',
    wide: true,
    body: body,
    footer: [toggle]
  });
}

function openShortcutsModal() {
  const body = el('div');
  const table = el('table', 'sc-table');
  const rows = [
    { keys: ['/'], alt: ['Ctrl', 'K'], desc: '聚焦搜索' },
    { keys: ['↑', '↓'], desc: '切换条目' },
    { keys: ['C'], desc: '复制当前条目的主密钥' },
    { keys: ['H'], desc: '隐藏所有敏感明文' },
    { keys: ['R'], desc: '刷新密盒' },
    { keys: ['?'], desc: '打开 / 关闭快捷键说明' },
    { keys: ['Esc'], desc: '关闭弹窗，或清空搜索' }
  ];
  rows.forEach(function (row) {
    const tr = el('tr');
    const keyCell = el('td');
    const keys = el('div', 'sc-keys');
    const list = row.alt || row.keys;
    list.forEach(function (key, index) {
      if (index > 0) keys.appendChild(el('span', '', row.alt && index === 1 ? '或' : ''));
      const kbd = el('span', 'kbd', key);
      keys.appendChild(kbd);
    });
    keyCell.appendChild(keys);
    tr.appendChild(keyCell);
    const descCell = el('td');
    descCell.appendChild(el('span', '', row.desc));
    const right = el('td');
    right.appendChild(el('span', '', ''));
    tr.appendChild(descCell);
    tr.appendChild(right);
    table.appendChild(tr);
  });
  body.appendChild(table);
  openModal({
    name: 'shortcuts',
    title: '键盘快捷键',
    icon: 'keyboard',
    narrow: true,
    body: body,
    footer: []
  });
}

/* ============================================================
 * 17. 抽屉 / 键盘 / 事件
 * ============================================================ */
function openDrawer() {
  state.drawerOpen = true;
  const sidebar = document.getElementById('sidebar');
  const backdrop = document.getElementById('drawer-backdrop');
  if (sidebar) sidebar.classList.add('open');
  if (backdrop) backdrop.classList.remove('hidden');
}

function closeDrawer() {
  state.drawerOpen = false;
  const sidebar = document.getElementById('sidebar');
  const backdrop = document.getElementById('drawer-backdrop');
  if (sidebar) sidebar.classList.remove('open');
  if (backdrop) backdrop.classList.add('hidden');
}

function isTypingTarget(target) {
  if (!target) return false;
  const tag = str(target.tagName).toUpperCase();
  if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') return true;
  return target.isContentEditable === true;
}

function searchInput() {
  if (state.nav === 'totp') return document.getElementById('totp-search');
  return document.getElementById('search-input');
}

function focusSearch() {
  if (appHidden()) return;
  const input = searchInput();
  if (input) {
    input.focus();
    if (input.select) input.select();
  }
}

function hideAllSecrets() {
  state.revealed.clear();
  renderDetail();
  toast('已隐藏所有敏感明文', 'ok');
}

function copyCurrentPrimary() {
  if (state.nav === 'totp' || state.nav === 'push') return;
  const entry = state.selectedId ? findEntry(state.selectedId) : null;
  if (!entry) return;
  const secret = primarySecret(entry);
  if (!secret) {
    toast('当前条目没有可复制的主密钥', 'warn');
    return;
  }
  copyText(secret);
}

function onKeydown(event) {
  const typing = isTypingTarget(event.target);
  if (event.key === 'Escape') {
    if (state.modal) {
      closeModal();
      event.preventDefault();
      return;
    }
    if (state.drawerOpen) {
      closeDrawer();
      return;
    }
    const input = searchInput();
    if (input && input.value) {
      input.value = '';
      if (state.nav === 'totp') {
        state.totpQuery = '';
        renderTotpBoard();
      } else {
        state.query = '';
        renderList();
        renderDetail();
      }
      event.preventDefault();
    }
    return;
  }
  if ((event.ctrlKey || event.metaKey) && !event.altKey && str(event.key).toLowerCase() === 'k') {
    event.preventDefault();
    focusSearch();
    return;
  }
  if (typing || event.ctrlKey || event.metaKey || event.altKey) {
    if (typing && state.nav !== 'push' && (event.key === 'ArrowDown' || event.key === 'ArrowUp')) {
      // 文本域中保留原生光标移动。
      return;
    }
    if (typing) return;
  }
  if (appHidden() || state.modal) return;

  if (event.key === '/') {
    event.preventDefault();
    focusSearch();
    return;
  }
  if (event.key === '?') {
    event.preventDefault();
    if (state.modal === 'shortcuts') closeModal();
    else openShortcutsModal();
    return;
  }
  const hasSelection = str(window.getSelection && window.getSelection().toString()).length > 0;
  if (hasSelection) return;

  const key = str(event.key).toLowerCase();
  if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
    if (state.nav === 'totp' || state.nav === 'push') return;
    event.preventDefault();
    moveSelection(event.key === 'ArrowDown' ? 1 : -1);
    return;
  }
  if (key === 'c') {
    event.preventDefault();
    copyCurrentPrimary();
    return;
  }
  if (key === 'h') {
    event.preventDefault();
    hideAllSecrets();
    return;
  }
  if (key === 'r') {
    event.preventDefault();
    loadVault(false);
  }
}

function bindEvents() {
  const otp = otpInputs();
  otp.forEach(function (input, index) {
    input.addEventListener('input', function () {
      const raw = input.value;
      const digits = raw.replace(/[^0-9]/g, '');
      if (!digits) {
        input.value = '';
        syncOtpState();
        return;
      }
      if (digits.length > 1) {
        fillOtp(otpValue().split('').slice(0, index).join('') + digits);
        return;
      }
      input.value = digits.charAt(0);
      syncOtpState();
      if (digitCount() === 6) {
        connect(otpValue());
        return;
      }
      if (index < otp.length - 1) otp[index + 1].focus();
    });
    input.addEventListener('keydown', function (event) {
      if (event.key === 'Backspace') {
        if (input.value) {
          input.value = '';
          syncOtpState();
          event.preventDefault();
          return;
        }
        if (index > 0) {
          event.preventDefault();
          otp[index - 1].focus();
          otp[index - 1].value = '';
          syncOtpState();
        }
        return;
      }
      if (event.key === 'ArrowLeft' && index > 0) {
        event.preventDefault();
        otp[index - 1].focus();
        return;
      }
      if (event.key === 'ArrowRight' && index < otp.length - 1) {
        event.preventDefault();
        otp[index + 1].focus();
        return;
      }
      if (event.key === 'Enter') {
        event.preventDefault();
        connect(otpValue());
      }
    });
    input.addEventListener('paste', function (event) {
      event.preventDefault();
      let text = '';
      try {
        text = (event.clipboardData || window.clipboardData).getData('text') || '';
      } catch (e) {
        text = '';
      }
      fillOtp(text);
    });
    input.addEventListener('focus', function () {
      input.select();
    });
  });

  const pairBtn = document.getElementById('pair-btn');
  if (pairBtn) pairBtn.addEventListener('click', function () { connect(otpValue()); });

  const pairTheme = document.getElementById('pair-theme-btn');
  if (pairTheme) pairTheme.addEventListener('click', toggleTheme);
  const themeBtn = document.getElementById('theme-btn');
  if (themeBtn) themeBtn.addEventListener('click', toggleTheme);

  const search = document.getElementById('search-input');
  if (search) {
    search.addEventListener('input', function () {
      state.query = search.value;
      renderList();
      renderSidebar();
      renderDetail();
    });
  }
  const clearBtn = document.getElementById('search-clear');
  if (clearBtn) {
    clearBtn.addEventListener('click', function () {
      if (search) search.value = '';
      state.query = '';
      renderList();
      renderSidebar();
      renderDetail();
      if (search) search.focus();
    });
  }
  const sort = document.getElementById('sort-select');
  if (sort) {
    sort.value = state.sort;
    sort.addEventListener('change', function () {
      state.sort = sort.value;
      renderList();
      renderDetail();
    });
  }
  const sideSearch = document.getElementById('side-search');
  if (sideSearch) {
    sideSearch.addEventListener('click', function () {
      if (window.innerWidth < 1024) closeDrawer();
      focusSearch();
    });
  }
  const totpSearch = document.getElementById('totp-search');
  if (totpSearch) {
    totpSearch.addEventListener('input', function () {
      state.totpQuery = totpSearch.value;
      renderTotpBoard();
    });
  }
  const syncBtn = document.getElementById('totp-sync');
  if (syncBtn) {
    syncBtn.addEventListener('click', function () {
      state.totpRetryAt = 0;
      refreshTotp();
      toast('正在同步动态码…', 'ok');
    });
  }
  const refreshBtn = document.getElementById('refresh-btn');
  if (refreshBtn) refreshBtn.addEventListener('click', function () { loadVault(false); });
  const mRefresh = document.getElementById('m-refresh-btn');
  if (mRefresh) mRefresh.addEventListener('click', function () { loadVault(false); });
  const hideBtn = document.getElementById('hide-all-btn');
  if (hideBtn) hideBtn.addEventListener('click', hideAllSecrets);
  const shortcutBtn = document.getElementById('shortcut-btn');
  if (shortcutBtn) shortcutBtn.addEventListener('click', openShortcutsModal);
  const logoutBtn = document.getElementById('logout-btn');
  if (logoutBtn) logoutBtn.addEventListener('click', function () {
    if (window.confirm('确定要安全断开当前局域网会话吗？')) doLogout();
  });
  const mLogout = document.getElementById('m-logout-btn');
  if (mLogout) mLogout.addEventListener('click', function () {
    if (window.confirm('确定要安全断开当前局域网会话吗？')) doLogout();
  });

  const drawerToggle = document.getElementById('drawer-toggle');
  if (drawerToggle) drawerToggle.addEventListener('click', openDrawer);
  const drawerClose = document.getElementById('drawer-close');
  if (drawerClose) drawerClose.addEventListener('click', closeDrawer);
  const backdrop = document.getElementById('drawer-backdrop');
  if (backdrop) backdrop.addEventListener('click', closeDrawer);
  const mSearch = document.getElementById('m-search-btn');
  if (mSearch) mSearch.addEventListener('click', focusSearch);

  const pushClear = document.getElementById('push-clear');
  if (pushClear) pushClear.addEventListener('click', resetPushForm);
  const pushSubmit = document.getElementById('push-submit');
  if (pushSubmit) pushSubmit.addEventListener('click', submitPush);

  document.addEventListener('keydown', onKeydown);

  window.addEventListener('resize', function () {
    const pane = document.getElementById('master-view');
    if (pane) pane.classList.toggle('detail-open', !!state.detailOpen);
    if (window.innerWidth >= 1024) closeDrawer();
  });
}

function digitCount() {
  return otpValue().replace(/[^0-9]/g, '').length;
}

function tickSession() {
  const node = document.getElementById('session-remain');
  if (!node) return;
  if (!state.token || !state.sessionEndsAt) {
    node.textContent = '剩余 --:--';
    node.className = 'enc-remain';
    return;
  }
  const left = Math.max(0, Math.round((state.sessionEndsAt - Date.now()) / 1000));
  const mm = Math.floor(left / 60);
  const ss = left % 60;
  const text = (mm < 10 ? '0' + mm : String(mm)) + ':' + (ss < 10 ? '0' + ss : String(ss));
  node.textContent = '剩余 ' + text;
  node.className = 'enc-remain' + (left < 60 ? ' danger' : (left < 120 ? ' warn' : ''));
}

function paintStaticIcons() {
  const map = {
    'pair-logo': ['brand', 36],
    'side-logo': ['brand', 22],
    'pair-shield': ['shield', 14],
    'drawer-close': ['x', 16],
    'drawer-toggle': ['menu', 17],
    'refresh-btn': ['refresh', 15],
    'hide-all-btn': ['eye-off', 15],
    'shortcut-btn': ['keyboard', 15],
    'logout-btn': ['logout', 15],
    'm-search-btn': ['search', 16],
    'm-refresh-btn': ['refresh', 16],
    'm-logout-btn': ['logout', 16],
    'search-ico': ['search', 14],
    'search-clear': ['x', 12],
    'totp-search-ico': ['search', 14],
    'side-search-ico': ['search', 13],
    'push-log-ico': ['inbox', 13],
    'push-note-ico': ['shield', 14]
  };
  for (const id in map) {
    if (!Object.prototype.hasOwnProperty.call(map, id)) continue;
    const node = document.getElementById(id);
    if (!node) continue;
    const spec = map[id];
    if (spec[0] === 'brand') {
      node.appendChild(brandMark(spec[1]));
    } else {
      node.appendChild(svgIcon(spec[0], spec[1]));
    }
  }
  applyTheme(currentTheme());
}

function init() {
  applyTheme(readTheme());
  paintStaticIcons();
  bindEvents();
  setInterval(function () {
    tickTotp();
    tickSession();
  }, 1000);
  tickSession();
  syncOtpState();

  const hash = location.hash || '';
  const match = hash.match(/#p=([0-9]{6})/);
  if (match) {
    const pin = match[1];
    // 立刻从地址栏抹掉 PIN：避免被历史记录、截图或后续请求的 Referer 带出。
    history.replaceState(null, '', '/');
    fillOtp(pin);
    return;
  }
  const first = document.querySelector('[data-otp="0"]');
  if (first) first.focus();
}

init();
