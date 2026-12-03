#!/usr/bin/env node
/**
 * CI & local verification script for BoxKey LAN Workbench pure-JS cryptography.
 *
 * Validates the 6 modular frontend files under `app/src/main/assets/lan/`:
 *   crypto.js · i18n.js · ui-core.js · render-detail.js · render-boards.js · app.js
 *
 * Checks:
 *   1. syntax (`new vm.Script`) + zero `innerHTML` in every module;
 *   2. FIPS 180-4 SHA-256, RFC 4231 HMAC-SHA256, RFC 8018 PBKDF2-HMAC-SHA256;
 *   3. RFC 8439 ChaCha20 block + XOR;
 *   4. RFC 7748 §6.1 X25519 official vectors + Diffie-Hellman symmetry;
 *   5. RFC 5869 HKDF-SHA256 test cases 1-3;
 *   6. Alice/Bob `deriveEcdhSessionKeys` agreement + SAS fingerprint format;
 *   7. Encrypt-then-MAC roundtrip + AAD tamper rejection.
 */
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const lanDir = path.resolve(__dirname, '../app/src/main/assets/lan');

/** 装配顺序即加载依赖顺序，必须与 LanWebAssets.SCRIPT_BUNDLE 完全一致。 */
const SCRIPT_FILES = [
  'crypto.js',
  'i18n.js',
  'ui-core.js',
  'render-detail.js',
  'render-boards.js',
  'app.js'
];

/* ============ 1. 语法检查 + innerHTML 禁令 ============ */

for (const file of SCRIPT_FILES) {
  const full = path.join(lanDir, file);
  if (!fs.existsSync(full)) throw new Error(`Missing LAN module: ${file}`);
  const source = fs.readFileSync(full, 'utf8');
  if (!source.trim()) throw new Error(`Empty LAN module: ${file}`);
  if (source.includes('innerHTML')) {
    throw new Error(`Security check failed: ${file} must never use innerHTML`);
  }
  new vm.Script(source, { filename: file });
  console.log(`[PASS] syntax + no innerHTML · ${file}`);
}

/* ============ 2. 装配（crypto + i18n 无 DOM 依赖，可直接执行） ============ */

const cryptoJs = fs.readFileSync(path.join(lanDir, 'crypto.js'), 'utf8');
const i18nJs = fs.readFileSync(path.join(lanDir, 'i18n.js'), 'utf8');

const saltB64 = Buffer.from([1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16]).toString('base64');
const sandbox = {
  crypto: {
    getRandomValues(arr) {
      arr.set(crypto.randomBytes(arr.length));
      return arr;
    }
  },
  atob: (s) => Buffer.from(s, 'base64').toString('binary'),
  btoa: (s) => Buffer.from(s, 'binary').toString('base64'),
  TextEncoder, TextDecoder, Uint8Array, Uint32Array, Int32Array, DataView, BigInt,
  Set, Map, Array, Object, JSON, Error, Date, Math, RegExp, Promise, console,
  document: {
    documentElement: { setAttribute() {} },
    querySelectorAll() { return []; }
  },
  window: { __BOXKEY_CONFIG__: { salt: saltB64, iterations: 1000, allowPush: true } },
  location: { hash: '' },
  history: { replaceState() {} },
  navigator: { language: 'zh-CN' },
  localStorage: { getItem() { return null; }, setItem() {} },
  setInterval() { return 0; },
  setTimeout() { return 0; },
  clearTimeout() {}
};
vm.createContext(sandbox);
vm.runInContext(cryptoJs + '\n' + i18nJs, sandbox);

const hex = (bytes) => Buffer.from(bytes).toString('hex');
const fromHex = (h) => new Uint8Array(Buffer.from(h.replace(/\s+/g, ''), 'hex'));
const assertEq = (actual, expected, label) => {
  if (actual !== expected) {
    throw new Error(`FAIL ${label}\n  actual:   ${actual}\n  expected: ${expected}`);
  }
  console.log(`[PASS] ${label}`);
};

/* ============ 3. SHA-256 / HMAC / PBKDF2 ============ */

assertEq(
  hex(sandbox.sha256(new TextEncoder().encode('abc'))),
  'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad',
  'FIPS 180-4 SHA-256'
);
assertEq(
  hex(sandbox.sha256(new TextEncoder().encode(''))),
  'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855',
  'FIPS 180-4 SHA-256 (empty)'
);
assertEq(
  hex(sandbox.hmacSha256(new TextEncoder().encode('Jefe'), new TextEncoder().encode('what do ya want for nothing?'))),
  '5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843',
  'RFC 4231 HMAC-SHA256'
);
assertEq(
  hex(sandbox.pbkdf2HmacSha256(new TextEncoder().encode('password'), new TextEncoder().encode('salt'), 1, 32)),
  '120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b',
  'RFC 8018 PBKDF2-HMAC-SHA256 (1 iter)'
);
assertEq(
  hex(sandbox.pbkdf2HmacSha256(new TextEncoder().encode('password'), new TextEncoder().encode('salt'), 2, 32)),
  'ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43',
  'RFC 8018 PBKDF2-HMAC-SHA256 (2 iters)'
);
assertEq(
  hex(sandbox.pbkdf2HmacSha256(new TextEncoder().encode('passwd'), new TextEncoder().encode('salt'), 1, 64)),
  '55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc49ca9cccf179b645991664b39d77ef317c71b845b1e30bd509112041d3a19783',
  'RFC 8018 PBKDF2-HMAC-SHA256 (64-byte dual block)'
);

/* ============ 4. ChaCha20（RFC 8439） ============ */

const ccKey = fromHex('000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f');
assertEq(
  hex(sandbox.chacha20Block(ccKey, 1, fromHex('000000090000004a00000000'))),
  '10f1e7e4d13b5915500fdd1fa32071c4c7d1f4c733c068030422aa9ac3d46c4ed2826446079faa0914c2d705d98b02a2b5129cd1de164eb9cbd083e8a2503c4e',
  'RFC 8439 2.3.2 ChaCha20 block'
);
assertEq(
  hex(sandbox.chacha20Xor(
    ccKey, 1, fromHex('000000000000004a00000000'),
    new TextEncoder().encode("Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it.")
  )),
  '6e2e359a2568f98041ba0728dd0d6981e97e7aec1d4360c20a27afccfd9fae0bf91b65c5524733ab8f593dabcd62b3571639d624e65152ab8f530c359f0861d807ca0dbf500d6a6156a38e088a22b65e52bc514d16ccf806818ce91ab77937365af90bbf74a35be6b40b8eedf2785e42874d',
  'RFC 8439 2.4.2 ChaCha20 XOR'
);

/* ============ 5. X25519（RFC 7748 §6.1 官方向量） ============ */

const xAlicePriv = fromHex('77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a');
const xAlicePub = fromHex('8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a');
const xBobPriv = fromHex('5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb');
const xBobPub = fromHex('de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f');
const xShared = '4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742';

assertEq(hex(sandbox.x25519Base(xAlicePriv)), hex(xAlicePub), 'RFC 7748 §6.1 Alice public key');
assertEq(hex(sandbox.x25519Base(xBobPriv)), hex(xBobPub), 'RFC 7748 §6.1 Bob public key');
assertEq(hex(sandbox.x25519(xAlicePriv, xBobPub)), xShared, 'RFC 7748 §6.1 Bob shared secret');
assertEq(hex(sandbox.x25519(xBobPriv, xAlicePub)), xShared, 'RFC 7748 §6.1 Alice shared secret');

// RFC 7748 §5.2 迭代向量（第 1 次），验证 ladder 的位级正确性。
{
  const k = fromHex('0900000000000000000000000000000000000000000000000000000000000000');
  const u = new Uint8Array(k);
  assertEq(
    hex(sandbox.x25519(k, u)),
    '422c8e7a6227d7bca1350b3e2bb7279f7897b87bb6854b783c60e80311ae3079',
    'RFC 7748 §5.2 (1 iteration)'
  );
}

// RFC 7748 §5.2 的 1,000 次迭代向量较慢（BigInt ladder），仅在 --slow 时执行。
if (process.argv.includes('--slow')) {
  let k = fromHex('0900000000000000000000000000000000000000000000000000000000000000');
  let u = new Uint8Array(k);
  for (let i = 0; i < 1_000; i++) {
    const next = sandbox.x25519(k, u);
    u = new Uint8Array(k);
    k = new Uint8Array(next);
  }
  assertEq(hex(k), '684cf59ba83309552800ef566f2f4d3c1c3887c49360e3875f2eb94d99532c51', 'RFC 7748 §5.2 (1,000 iterations)');
}

// 低阶点（u = 0）应产生全零共享密钥并被 isAllZero 捕获。
assertEq(hex(sandbox.x25519(xAlicePriv, new Uint8Array(32))), '00'.repeat(32), 'X25519 low-order point yields zero');
assertEq(String(sandbox.isAllZero(new Uint8Array(32))), 'true', 'isAllZero detects zero buffer');
assertEq(String(sandbox.isAllZero(fromHex(xShared))), 'false', 'isAllZero rejects non-zero buffer');

/* ============ 6. HKDF-SHA256（RFC 5869 测试用例 1-3） ============ */

const hkdfCase1Prk = sandbox.hkdfExtract(fromHex('000102030405060708090a0b0c'), fromHex('0b'.repeat(22)));
assertEq(hex(hkdfCase1Prk), '077709362c2e32df0ddc3f0dc47bba6390b6c73bb50f9c3122ec844ad7c2b3e5', 'RFC 5869 A.1 HKDF-Extract');
assertEq(
  hex(sandbox.hkdfExpand(hkdfCase1Prk, fromHex('f0f1f2f3f4f5f6f7f8f9'), 42)),
  '3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865',
  'RFC 5869 A.1 HKDF-Expand'
);

const hkdfCase2Ikm = new Uint8Array(80);
for (let i = 0; i < 80; i++) hkdfCase2Ikm[i] = i;
const hkdfCase2Salt = new Uint8Array(80);
for (let i = 0; i < 80; i++) hkdfCase2Salt[i] = 0x60 + i;
const hkdfCase2Info = new Uint8Array(80);
for (let i = 0; i < 80; i++) hkdfCase2Info[i] = 0xb0 + i;
const hkdfCase2Prk = sandbox.hkdfExtract(hkdfCase2Salt, hkdfCase2Ikm);
assertEq(hex(hkdfCase2Prk), '06a6b88c5853361a06104c9ceb35b45cef760014904671014a193f40c15fc244', 'RFC 5869 A.2 HKDF-Extract');
assertEq(
  hex(sandbox.hkdfExpand(hkdfCase2Prk, hkdfCase2Info, 82)),
  'b11e398dc80327a1c8e7f78c596a49344f012eda2d4efad8a050cc4c19afa97c59045a99cac7827271cb41c65e590e09da3275600c2f09b8367793a9aca3db71cc30c58179ec3e87c14c01d5c1f3434f1d87',
  'RFC 5869 A.2 HKDF-Expand'
);

const hkdfCase3Prk = sandbox.hkdfExtract(new Uint8Array(0), fromHex('0b'.repeat(22)));
assertEq(hex(hkdfCase3Prk), '19ef24a32c717b167f33a91d6f648bdf96596776afdb6377ac434c1c293ccb04', 'RFC 5869 A.3 HKDF-Extract (empty salt)');
assertEq(
  hex(sandbox.hkdfExpand(hkdfCase3Prk, new Uint8Array(0), 42)),
  '8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8',
  'RFC 5869 A.3 HKDF-Expand (empty info)'
);

/* ============ 7. Alice/Bob deriveEcdhSessionKeys + SAS 指纹 ============ */

const aliceKeys = sandbox.generateX25519KeyPair();
const bobKeys = sandbox.generateX25519KeyPair();
assertEq(String(aliceKeys.privateKey.length) + '/' + String(aliceKeys.publicKey.length), '32/32', 'generateX25519KeyPair sizes');

const aliceShared = sandbox.x25519(aliceKeys.privateKey, bobKeys.publicKey);
const bobShared = sandbox.x25519(bobKeys.privateKey, aliceKeys.publicKey);
assertEq(hex(aliceShared), hex(bobShared), 'X25519 Diffie-Hellman agreement');

const pin = '123456';
const salt = fromHex('000102030405060708090a0b0c0d0e0f');
const aliceSession = sandbox.deriveEcdhSessionKeys(aliceShared, pin, salt, aliceKeys.publicKey, bobKeys.publicKey, 2000);
const bobSession = sandbox.deriveEcdhSessionKeys(bobShared, pin, salt, aliceKeys.publicKey, bobKeys.publicKey, 2000);

assertEq(hex(aliceSession.encKey), hex(bobSession.encKey), 'deriveEcdhSessionKeys encKey agreement');
assertEq(hex(aliceSession.macKey), hex(bobSession.macKey), 'deriveEcdhSessionKeys macKey agreement');
assertEq(aliceSession.fingerprint, bobSession.fingerprint, 'deriveEcdhSessionKeys SAS fingerprint agreement');
assertEq(String(/^[0-9A-F]{4}-[0-9A-F]{4}$/.test(aliceSession.fingerprint)), 'true', 'SAS fingerprint format XXXX-XXXX');
assertEq(String(aliceSession.encKey.length) + '/' + String(aliceSession.macKey.length), '32/32', 'derived key sizes');

// 与手写 HKDF 流水线逐字节对照，确保 okm 切片与指纹格式化口径一致。
{
  const pinKey = sandbox.pbkdf2HmacSha256(new TextEncoder().encode(pin), salt, 2000, 32);
  const ikm = sandbox.concat2(aliceShared, pinKey);
  const prk = sandbox.hkdfExtract(salt, ikm);
  const infoText = new TextEncoder().encode('boxkey-lan-v2');
  const info = sandbox.concat3(infoText, aliceKeys.publicKey, bobKeys.publicKey);
  const okm = sandbox.hkdfExpand(prk, info, 68);
  assertEq(hex(aliceSession.encKey), hex(okm.slice(0, 32)), 'encKey slice matches HKDF okm[0..32)');
  assertEq(hex(aliceSession.macKey), hex(okm.slice(32, 64)), 'macKey slice matches HKDF okm[32..64)');
  assertEq(
    aliceSession.fingerprint,
    Buffer.from(okm.slice(64, 68)).toString('hex').toUpperCase().replace(/^(....)(....)$/, '$1-$2'),
    'fingerprint matches okm[64..68) uppercase hex'
  );
}

// 错误 PIN 必须得到不同密钥与不同指纹。
const wrongSession = sandbox.deriveEcdhSessionKeys(aliceShared, '654321', salt, aliceKeys.publicKey, bobKeys.publicKey, 2000);
assertEq(String(hex(wrongSession.encKey) !== hex(aliceSession.encKey)), 'true', 'wrong PIN yields different encKey');
assertEq(String(wrongSession.fingerprint !== aliceSession.fingerprint), 'true', 'wrong PIN yields different SAS');

/* ============ 8. Encrypt-then-MAC ============ */

const payload = { title: '密盒中文测试🔐', secret: 'Tr0ub4dor&3!' };
const aad = '/api/vault:tok123';
const env = sandbox.seal(aliceSession, payload, aad);
assertEq(JSON.stringify(sandbox.openEnvelope(bobSession, env, aad)), JSON.stringify(payload), 'Encrypt-then-MAC UTF-8 roundtrip (Alice → Bob)');

let rejected = false;
try {
  sandbox.openEnvelope(bobSession, env, '/api/vault:tampered');
} catch {
  rejected = true;
}
assertEq(String(rejected), 'true', 'AAD tamper rejection');

let wrongKeyRejected = false;
try {
  sandbox.openEnvelope(wrongSession, env, aad);
} catch {
  wrongKeyRejected = true;
}
assertEq(String(wrongKeyRejected), 'true', 'wrong session key rejection');

/* ============ 9. i18n 字典自检 ============ */

assertEq(typeof sandbox.t, 'function', 'i18n.t() is exported');
assertEq(String(sandbox.t('pair.sasTitle').length > 0), 'true', 'i18n.t() returns a string');
for (const key of ['pair.title', 'pair.sasPrompt', 'pair.notice', 'nav.all', 'sort.name', 'push.submit']) {
  assertEq(String(sandbox.t(key) !== key), 'true', `i18n key present: ${key}`);
}

console.log('All BoxKey LAN pure-JS crypto checks passed.');
