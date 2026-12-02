#!/usr/bin/env node
/**
 * CI & local verification script for BoxKey LAN Workbench pure-JS cryptography.
 * Validates `app/src/main/assets/lan/app.js` against FIPS 180-4 / RFC 4231 /
 * RFC 8018 / RFC 8439 known-answer vectors + Encrypt-then-MAC AAD tamper checks.
 */
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const appJsPath = path.resolve(__dirname, '../app/src/main/assets/lan/app.js');
const js = fs.readFileSync(appJsPath, 'utf8');

if (js.includes('innerHTML')) {
  throw new Error('Security check failed: app.js must never use innerHTML');
}

// Syntax validation
new vm.Script(js, { filename: 'app.js' });

const jsNoInit = js.replace(/\binit\(\);\s*$/, '');
const saltB64 = Buffer.from([1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16]).toString('base64');
const sandbox = {
  crypto: {
    getRandomValues(arr) {
      arr.set(crypto.randomBytes(arr.length));
      return arr;
    }
  },
  atob: (s) => Buffer.from(s, 'base64').toString('binary'),
  btoa: (s) => Buffer.from(s, 'binary').toString('base64'),
  TextEncoder, TextDecoder, Uint8Array, Uint32Array, DataView,
  Set, Map, Array, Object, JSON, Error, Date, Math, RegExp, Promise, console,
  document: {},
  window: { __BOXKEY_CONFIG__: { salt: saltB64, iterations: 1000, allowPush: true } },
  location: { hash: '' },
  history: { replaceState() {} },
  navigator: {},
  localStorage: { getItem() { return null; }, setItem() {} },
  setInterval() { return 0; },
  setTimeout() { return 0; },
  clearTimeout() {}
};
vm.createContext(sandbox);
vm.runInContext(jsNoInit, sandbox);

const hex = (bytes) => Buffer.from(bytes).toString('hex');
const fromHex = (h) => new Uint8Array(Buffer.from(h.replace(/\s+/g, ''), 'hex'));
const assertEq = (actual, expected, label) => {
  if (actual !== expected) {
    throw new Error(`FAIL ${label}\n  actual:   ${actual}\n  expected: ${expected}`);
  }
  console.log(`[PASS] ${label}`);
};

assertEq(
  hex(sandbox.sha256(new TextEncoder().encode('abc'))),
  'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad',
  'FIPS 180-4 SHA-256'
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

const keys = await sandbox.deriveKeys('123456');
const payload = { title: '密盒中文测试🔐', secret: 'Tr0ub4dor&3!' };
const env = sandbox.seal(keys, payload, '/api/vault:tok123');
assertEq(JSON.stringify(sandbox.openEnvelope(keys, env, '/api/vault:tok123')), JSON.stringify(payload), 'Encrypt-then-MAC UTF-8 roundtrip');

let rejected = false;
try {
  sandbox.openEnvelope(keys, env, '/api/vault:tampered');
} catch {
  rejected = true;
}
assertEq(String(rejected), 'true', 'AAD tamper rejection');
console.log('All BoxKey LAN pure-JS crypto checks passed.');
