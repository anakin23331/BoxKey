'use strict';

/* ============================================================
 * BoxKey LAN · crypto.js
 * ------------------------------------------------------------
 * 纯 JS 密码学内核，必须与 Kotlin `LanCrypto.kt` 逐字节一致：
 *   · SHA-256 / HMAC-SHA256 / PBKDF2-HMAC-SHA256（RFC 2104 / RFC 8018）
 *   · ChaCha20（RFC 8439）
 *   · Encrypt-then-MAC 信封（seal / openEnvelope）
 *   · X25519（RFC 7748，BigInt Montgomery ladder）
 *   · HKDF-SHA256（RFC 5869）
 *   · BoxKey LAN v2 ECDH 会话密钥派生（含 4 字节 SAS 安全指纹）
 *
 * 约束：零外部依赖、零 CDN、零 DOM 访问，可直接被 `node --check` 检查。
 * ============================================================ */

/* ============ 1. 基础工具 ============ */

function rotr32(x, n) {
  return ((x >>> n) | (x << (32 - n))) >>> 0;
}

function rotl32(x, n) {
  return ((x << n) | (x >>> (32 - n))) >>> 0;
}

/** UTF-8 编码（TextEncoder 在浏览器与 Node 中均可用）。 */
function utf8(text) {
  return new TextEncoder().encode(String(text === undefined || text === null ? '' : text));
}

/** 常量时间擦除：把缓冲区内容全部写 0。 */
function zeroFill(bytes) {
  if (bytes && typeof bytes.fill === 'function') bytes.fill(0);
  return bytes;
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

/* ============ 2. SHA-256（FIPS 180-4） ============ */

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

/* ============ 3. HMAC-SHA256 / PBKDF2（RFC 2104 / RFC 8018） ============ */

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

/* ============ 4. ChaCha20（RFC 8439） ============ */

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

/* ============ 5. Base64 / 常量时间比较 ============ */

function b64Enc(bytes) {
  let text = '';
  for (let i = 0; i < bytes.length; i += 0x8000) {
    text += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
  }
  return btoa(text);
}

function b64Dec(text) {
  const binary = atob(String(text === undefined || text === null ? '' : text));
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

/** 常量时间判断缓冲区是否全为 0x00（X25519 低阶点检测）。 */
function isAllZero(bytes) {
  if (!bytes) return true;
  let acc = 0;
  for (let i = 0; i < bytes.length; i++) acc |= bytes[i] & 0xff;
  return acc === 0;
}

/* ============ 6. Encrypt-then-MAC 信封 ============ */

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

/* ============ 7. RFC 7748 X25519（BigInt Montgomery ladder） ============ */

const X25519_P = (1n << 255n) - 19n;
const X25519_A24 = 121665n;
const X25519_BASE_U = new Uint8Array(32);
X25519_BASE_U[0] = 9;

/** 模幂：Fermat 求逆的最后一步。 */
function modPow(base, exponent, modulus) {
  let result = 1n;
  let b = base % modulus;
  let e = exponent;
  if (b < 0n) b += modulus;
  while (e > 0n) {
    if ((e & 1n) === 1n) result = (result * b) % modulus;
    b = (b * b) % modulus;
    e >>= 1n;
  }
  return result;
}

/** 小端字节 → BigInt。 */
function leToBigInt(bytes) {
  let value = 0n;
  for (let i = bytes.length - 1; i >= 0; i--) {
    value = (value << 8n) | BigInt(bytes[i] & 0xff);
  }
  return value;
}

/** BigInt → 固定长度小端字节。 */
function bigIntToLe(value, length) {
  const out = new Uint8Array(length);
  let v = value;
  for (let i = 0; i < length; i++) {
    out[i] = Number(v & 0xffn);
    v >>= 8n;
  }
  return out;
}

/**
 * RFC 7748 X25519：`scalar * u`，返回 32 字节小端 u 坐标。
 *
 * 严格按 RFC 7748 §5 实现：scalar 夹紧（clamp）、u 最高位屏蔽、
 * 254→0 位的恒定点交换 Montgomery ladder、`z2^(p-2)` 求逆。
 */
function x25519(scalarBytes, uCoordBytes) {
  if (!scalarBytes || scalarBytes.length !== 32) throw new Error('X25519 私钥必须为 32 字节');
  if (!uCoordBytes || uCoordBytes.length !== 32) throw new Error('X25519 公钥必须为 32 字节');

  const k = new Uint8Array(scalarBytes);
  k[0] &= 248;
  k[31] &= 127;
  k[31] |= 64;

  const u = new Uint8Array(uCoordBytes);
  u[31] &= 127;

  const kBig = leToBigInt(k);
  const x1 = leToBigInt(u) % X25519_P;

  let x2 = 1n;
  let z2 = 0n;
  let x3 = x1;
  let z3 = 1n;
  let swap = 0;

  for (let t = 254; t >= 0; t--) {
    const bit = Number((kBig >> BigInt(t)) & 1n);
    swap ^= bit;
    if (swap) {
      let tmp = x2; x2 = x3; x3 = tmp;
      tmp = z2; z2 = z3; z3 = tmp;
    }
    swap = bit;

    const a = (x2 + z2) % X25519_P;
    const aa = (a * a) % X25519_P;
    const b = (x2 - z2 + X25519_P) % X25519_P;
    const bb = (b * b) % X25519_P;
    const e = (aa - bb + X25519_P) % X25519_P;
    const c = (x3 + z3) % X25519_P;
    const d = (x3 - z3 + X25519_P) % X25519_P;
    const da = (d * a) % X25519_P;
    const cb = (c * b) % X25519_P;
    const daPlusCb = (da + cb) % X25519_P;
    const daMinusCb = (da - cb + X25519_P) % X25519_P;

    x3 = (daPlusCb * daPlusCb) % X25519_P;
    z3 = (x1 * ((daMinusCb * daMinusCb) % X25519_P)) % X25519_P;
    x2 = (aa * bb) % X25519_P;
    z2 = (e * ((aa + X25519_A24 * e) % X25519_P)) % X25519_P;
  }

  if (swap) {
    let tmp = x2; x2 = x3; x3 = tmp;
    tmp = z2; z2 = z3; z3 = tmp;
  }

  const result = (x2 * modPow(z2, X25519_P - 2n, X25519_P)) % X25519_P;
  zeroFill(k);
  zeroFill(u);
  return bigIntToLe(result, 32);
}

/** RFC 7748 X25519 基点标量乘（u = 9）。 */
function x25519Base(scalarBytes) {
  return x25519(scalarBytes, X25519_BASE_U);
}

/** 生成随机 X25519 密钥对（32 字节私钥 + 32 字节公钥）。 */
function generateX25519KeyPair() {
  const privateKey = new Uint8Array(32);
  crypto.getRandomValues(privateKey);
  const publicKey = x25519Base(privateKey);
  return { privateKey: privateKey, publicKey: publicKey };
}

/* ============ 8. RFC 5869 HKDF-SHA256 ============ */

function hkdfExtract(salt, ikm) {
  const effectiveSalt = (salt && salt.length) ? salt : new Uint8Array(32);
  return hmacSha256(effectiveSalt, ikm);
}

function hkdfExpand(prk, info, length) {
  const context = info || new Uint8Array(0);
  const out = new Uint8Array(length);
  let previous = new Uint8Array(0);
  let offset = 0;
  let counter = 1;

  while (offset < length) {
    const input = new Uint8Array(previous.length + context.length + 1);
    input.set(previous, 0);
    input.set(context, previous.length);
    input[input.length - 1] = counter & 0xff;
    const block = hmacSha256(prk, input);
    const take = Math.min(block.length, length - offset);
    out.set(block.subarray(0, take), offset);
    offset += take;
    previous = block;
    counter += 1;
  }
  return out;
}

/* ============ 9. BoxKey LAN v2 ECDH 会话密钥 ============ */

/** 4 字节 → "A7F2-9C4E" 形式的大写十六进制安全指纹（SAS）。 */
function formatFingerprint(bytes) {
  const digits = '0123456789ABCDEF';
  const text = ['', '', '', '', '', '', '', ''];
  const take = Math.min(4, bytes.length);
  let cursor = 0;
  for (let i = 0; i < take; i++) {
    const value = bytes[i] & 0xff;
    text[cursor++] = digits[value >>> 4];
    text[cursor++] = digits[value & 0x0f];
  }
  while (cursor < 8) text[cursor++] = '0';
  return text.slice(0, 4).join('') + '-' + text.slice(4, 8).join('');
}

/**
 * BoxKey LAN v2 会话密钥派生（与 `LanCrypto.deriveEcdhSessionKeys` 逐字节一致）：
 *
 *   pinKey = PBKDF2-HMAC-SHA256(utf8(pin), salt, iterations, 32)
 *   ikm    = sharedSecret || pinKey           (64 bytes)
 *   prk    = HKDF-Extract(salt, ikm)
 *   info   = "boxkey-lan-v2" || clientPub || serverPub
 *   okm    = HKDF-Expand(prk, info, 68)
 *   encKey = okm[0..32)   macKey = okm[32..64)   fingerprint = okm[64..68)
 *
 * 所有中间密钥材料（pinKey / ikm / prk / okm）在返回前全部擦除。
 */
function deriveEcdhSessionKeys(sharedSecret, pin, salt, clientPub, serverPub, iterations) {
  const shared = sharedSecret instanceof Uint8Array ? sharedSecret : new Uint8Array(sharedSecret || 0);
  const clientPublic = clientPub instanceof Uint8Array ? clientPub : new Uint8Array(clientPub || 0);
  const serverPublic = serverPub instanceof Uint8Array ? serverPub : new Uint8Array(serverPub || 0);
  const saltBytes = salt instanceof Uint8Array ? salt : new Uint8Array(salt || 0);
  const rounds = Math.max(1, Math.floor(Number(iterations) || 50000));

  const pinBytes = utf8(pin);
  const pinKey = pbkdf2HmacSha256(pinBytes, saltBytes, rounds, 32);
  const ikm = concat2(shared, pinKey);
  const prk = hkdfExtract(saltBytes, ikm);
  const info = concat3(utf8('boxkey-lan-v2'), clientPublic, serverPublic);
  const okm = hkdfExpand(prk, info, 68);

  const encKey = okm.slice(0, 32);
  const macKey = okm.slice(32, 64);
  const fingerprint = formatFingerprint(okm.slice(64, 68));

  zeroFill(pinKey);
  zeroFill(ikm);
  zeroFill(prk);
  zeroFill(okm);
  zeroFill(pinBytes);

  return { encKey: encKey, macKey: macKey, fingerprint: fingerprint };
}
