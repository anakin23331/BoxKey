# BoxKey (密盒)

**A pure-offline, zero-tracker encrypted vault for Android — accounts, AI configs, prompts and TOTP in one SQLCipher box, plus a LAN-only encrypted desktop workbench.**

[简体中文](README.md) · [English](README_EN.md)

[![GitHub Release](https://img.shields.io/github/v/release/anakin23331/BoxKey?label=Download%20APK&color=238636)](https://github.com/anakin23331/BoxKey/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-3DA639.svg)](LICENSE)
[![Platform: Android 10+](https://img.shields.io/badge/Android-10%2B%20%C2%B7%20targetSdk%2036-3DDC84.svg)](https://developer.android.com/about/versions)
[![Kotlin 2.2.20](https://img.shields.io/badge/Kotlin-2.2.20-7F52FF.svg)](https://kotlinlang.org/)
[![Compose Material 3](https://img.shields.io/badge/UI-Jetpack%20Compose%20M3-4285F4.svg)](https://developer.android.com/jetpack/compose)
[![Pure Offline](https://img.shields.io/badge/Network-Pure%20Offline-1F6FEB.svg)](#security-architecture)
[![Version](https://img.shields.io/badge/version-0.21.0-8957E5.svg)](CHANGELOG.md)

> No cloud. No account. No telemetry. Your passwords belong to the device in your hand.
>
> BoxKey is an **offline-first** encrypted vault for Android: account credentials, AI platform configs, prompts and TOTP codes all live in a single SQLCipher database. There is no account system, no cloud sync, no Google Play Services, and no analytics or ad SDK of any kind.
>
> Out of the box it makes no outbound request. Exactly two things ever touch the network, and both are user-initiated: an **AI endpoint connectivity test**, and an optional **encrypted** backup upload to your own server.

> [!IMPORTANT]
> **This project is maintained by a single developer and has not undergone an independent third-party security audit.** The LAN Workbench is served over plain HTTP (no CA-signed certificate), so it is **strictly for trusted home / private Wi-Fi and must never be used on public or shared Wi-Fi**. See [Known Limitations & Trade-offs](#known-limitations--trade-offs) and [`SECURITY.md`](SECURITY.md).

**[⬇ Download the latest signed APK](https://github.com/anakin23331/BoxKey/releases/latest)** · every release ships its APK together with a `SHA256SUMS.txt`.

---

## What it is

BoxKey is a single-device, offline-first native Android app that collects credentials currently scattered across notes apps, chat threads and browser profiles into one **local vault with a clear, reviewable encryption boundary**.

It is not "yet another password manager". It solves a handful of concrete, mundane problems:

- **Four data domains, one encrypted database.** Accounts, AI API configs, prompts and 2FA/TOTP stop living in four different apps.
- **Autofill that survives hostile forms.** System Autofill + keyboard inline suggestions + **APK signing-certificate pinning** for browser verification reduce "switch app, copy, paste" to a single tap.
- **A fallback for apps that block Autofill.** Tap the **Quick Fill** tile in the notification shade, pick an entry in the translucent sheet, and the credential reaches the clipboard through a relay notification that **carries no plaintext**.
- **Typing long passwords on a phone is miserable.** Open the **LAN Workbench** in a desktop browser on the same Wi-Fi and view, copy or push from a physical keyboard — with **X25519 + HKDF + ChaCha20** application-layer encryption and a mandatory on-phone approval step.
- **Search should work in Chinese too.** Global aggregated search supports full pinyin and initials (`zfb` → 支付宝, `txy` → 腾讯云) as well as English camel-case abbreviations (`ds` → DeepSeek, `gh` → GitHub).
- **Bilingual Chinese & English.** The LAN Workbench switches `中 / EN` instantly and the repository docs ship in both languages. On Android, `LocaleHelper` plus English-default resources (`res/values/strings*.xml`) and a Simplified Chinese overlay (`res/values-zh/strings*.xml`, **595** string pairs) back the in-app `Follow system / 简体中文 / English` switcher, covering **Setup, Lock, Home (tabs, search, filters, batch actions), Settings & all dialogs, phone-side LAN Workbench, Password Checkup, Trash, System Autofill, and Status-Bar Quick Fill**; secondary entry detail/editor pages and a few ViewModel toasts remain to be migrated (see [Known Limitations](#6-android-english-coverage-scope)).

Current version: **v0.21.0** (`versionCode = 24`), Room schema **v10**, minimum **Android 10 (API 29)**, targeting **Android 16 (API 36)**.

| Item | Value |
|---|---|
| App name | BoxKey (密盒) |
| Version | `v0.21.0` / `versionCode = 24` |
| Database | Room schema `v10`, SQLCipher AES-256 encrypted `boxkey.db` |
| Platform | Native Android, `minSdk = 29` / `targetSdk = 36` |
| ABI | `arm64-v8a`, `armeabi-v7a` |
| License | MIT (see [`LICENSE`](LICENSE) and [`THIRD_PARTY_LICENSES.md`](THIRD_PARTY_LICENSES.md)) |
| Download | [GitHub Releases](https://github.com/anakin23331/BoxKey/releases/latest) (signed APK + `SHA256SUMS.txt`) |

### Tech stack

| Layer | Choice |
|---|---|
| Language / UI | Kotlin `2.2.20`, Jetpack Compose BOM `2024.12.01` (Material 3), single Activity + Navigation Compose |
| Storage | Room `2.7.1` running on SQLCipher for Android `4.6.1` |
| System capabilities | AndroidX Biometric `1.1.0`, AndroidX Autofill `1.1.0`, CameraX `1.4.2` |
| Network / codecs | OkHttp `4.12.0` (connectivity test and backup upload only), ZXing Core `3.5.3` (fully offline QR) |
| Architecture | MVVM + StateFlow, repository pattern, **manual dependency injection** (`AppContainer`, no Hilt) |
| Build | Gradle `8.13` (Wrapper), AGP `8.13.0`, KSP `2.2.20-2.0.2`, version catalog at `gradle/libs.versions.toml` |

---

## Screenshots

The LAN Workbench in v0.21.0 is split into six focused frontend modules. Start the server on the phone, open the address on a desktop browser over the same Wi-Fi, enter the 6-digit pairing code shown on the phone, **then compare the 8-character safety fingerprint and tap "Confirm authorization" on the phone** before the three-pane workbench unlocks. Every asset is served from the phone itself: **zero CDN, zero external links, strict CSP, zero `innerHTML`**.

### Accounts · linked live 2FA · recovery codes (Obsidian Dark)

![LAN Workbench — accounts, linked live 2FA and recovery codes, dark theme](docs/screenshots/workbench-accounts-dark.png)

### AI configs · multiple keys · snippet studio

![LAN Workbench — AI configs with multiple keys and the snippet studio](docs/screenshots/workbench-ai-studio.png)

### Live 2FA code board

![LAN Workbench — live 2FA code board](docs/screenshots/workbench-totp-board.png)

### Ivory Light theme

![LAN Workbench — Ivory Light theme](docs/screenshots/workbench-light.png)

---

## Core features

### 1. Four-domain encrypted vault

| Domain | Capabilities |
|---|---|
| **Accounts** | Title, username, password, email, phone, website, notes, group, tags, pin; custom fields can be flagged sensitive and are masked by default in list and detail views; password history keeps the last **10** revisions |
| **AI configs** | Multiple keys per platform (each can be named for its purpose), each key bound to several model IDs; one-tap `.env` / `export` / `cURL` snippets; connectivity tests for six OpenAI / Anthropic / Gemini endpoints (list endpoints verify the key without spending quota, generation endpoints spend a tiny amount) |
| **Prompts** | Regular (multiple named prompts), image-generation (positive/negative + reference images), custom (arbitrary fields + reference images); up to 4 reference images, compressed and stored as BLOBs inside the encrypted database |
| **2FA / TOTP** | RFC 6238 (SHA-1/256/512, 6 or 8 digits, 30-second period by default); CameraX + ZXing **fully offline** scanning and gallery import; manual entry; export standard `otpauth://` QR codes for migration (compatible with Google Authenticator / 1Password / Aegis / iOS Passwords); recovery codes can be marked used individually and bulk-pasted |

All four domains share groups, pinning, a recycle bin (soft delete, 30-day retention) and global aggregated search; accounts, AI configs and prompts additionally support multiple tags.

### 2. System Autofill + keyboard inline suggestions (Android 11+)

At runtime BoxKey reads the real APK signing certificate via `PackageManager.GET_SIGNING_CERTIFICATES` and reports one of four verification tiers (`VerificationTier`):

| Tier | Scope | Meaning |
|---|---|---|
| `CERT_PINNED` | **14 built-in major third-party browsers** | Every active signer must match the official APK signing-certificate SHA-256; a sideloaded APK reusing the package name but signed with a different key is rejected |
| `SYSTEM_APP` | **11 OEM preinstalled browsers** | Must be installed and carry `FLAG_SYSTEM` / `FLAG_UPDATED_SYSTEM_APP` |
| `TOFU_PINNED` | **User-added browsers** | Must be installed at add-time; its single signing fingerprint is locked, so a malicious re-install after uninstall still fails |
| `INTENT_ONLY` | Unpinned regional / multi-channel built-in browsers | A **disclosed weak tier**: proves "installed + signed + can really handle https", not "this is the official build". Prefer `CERT_PINNED` browsers if you need more |

- **Split-screen / multi-window isolation.** Only the domain of the **window that owns the selected field** is trusted; there is never a cross-window fallback, so `github.com` in Window 0 cannot contaminate a native form in Window 1.
- **Keyboard inline suggestions.** On Android 11+ BoxKey entries appear directly in the IME candidate strip; the 2FA chip's `contentDescription` says only "fill verification code" and **never contains the live code**; any OEM IME exception silently degrades to the classic dropdown.
- **Bind on selection.** After filling, the current site/package can be linked to the entry; unknown login forms can optionally trigger a save prompt.
- Passwords never appear in dropdown subtitles; save drafts are handed over via a one-time token so plaintext never enters `PendingIntent` extras.

### 3. Quick Settings tile + zero-plaintext relay notification

Aimed at Chinese and other restricted apps that block Android Autofill:

- Tap **Quick Fill** in the notification shade to open a translucent bottom sheet that fully honours the lock and auto-relock policy and defaults to `FLAG_SECURE`.
- After picking an entry, a **silent, low-priority, `VISIBILITY_SECRET`** relay notification appears; the title holds only a truncated entry name and the body only an action state.
- The notification button's `PendingIntent` carries **only a 128-bit random token**. Usernames, passwords, 2FA secrets and live codes all stay in the process-memory `RelayCopyStore`; the receiver redeems the token on demand.
- Sessions expire after **3 minutes**, only one may exist at a time, and a vault relock wipes it unconditionally.

### 4. LAN-encrypted desktop workbench ("LAN Workbench" v2)

The phone hosts an HTTP service that **binds only to a private IPv4 address**; a desktop browser gets the full desktop experience:

- **v2 hybrid key agreement.** On every server start / PIN rotation the phone generates an ephemeral **RFC 7748 X25519** key pair, and each browser pairing attempt generates its own ephemeral pair. `pinKey = PBKDF2-HMAC-SHA256(PIN, salt, 50,000, 32)` is concatenated with the X25519 shared secret into `ikm`, then **RFC 5869 HKDF-SHA256** derives `encKey` + `macKey` + an **8-character safety fingerprint (`XXXX-XXXX`)**. All-zero shared secrets from low-order points are rejected by `isAllZero`.
- **Mandatory on-phone approval gate.** After `/api/pair` succeeds the session is `pending`; the browser polls `/api/status` to display the fingerprint while the phone shows the client IP + fingerprint with `Reject` / `Confirm authorization`. Until the user approves, `/api/vault`, `/api/totp` and `/api/push` return `403 PENDING_APPROVAL`.
- **What v2 eliminates.** Passive sniffing plus offline GPU brute force of the 6-digit PIN (a `10^6` space). Because the shared secret enters `ikm`, a passive packet capture cannot derive session keys without breaking Curve25519 CDH.
- **Explicitly disclosed residual boundary.** The page is served over plain `http://192.168.x.x` with **no CA certificate**, so an **active** on-path attacker on the same network could tamper with the JavaScript before X25519 runs, or forge the fingerprint displayed in a tampered tab. **Therefore the LAN Workbench is strictly for trusted home / private Wi-Fi and must never be used on public or shared Wi-Fi.** See [`SECURITY.md`](SECURITY.md).
- **Pairing and invalidation.** 6-digit PIN, **locked after 5 failures**; the service expires after **10 minutes** by default (renewable, capped at 30 minutes); rotating the PIN or stopping the server wipes the X25519 private key and session keys and immediately invalidates paired browsers.
- **Modular frontend.** `assets/lan/` is split into six focused modules (`crypto.js`, `i18n.js`, `ui-core.js`, `render-detail.js`, `render-boards.js`, `app.js` — cryptography, strings, DOM primitives, detail pane, sidebar/boards, pairing and bootstrap), with Obsidian Dark / Ivory Light themes, zero CDN, strict CSP, **zero `innerHTML`**, every DOM node built with `textContent`, and a built-in **`中 / EN`** toggle persisted to `localStorage`.
- **Account detail with linked live 2FA**, syntax-tinted password reveal and a Large Type modal, per-line recovery-code copy, an AI snippet studio, prompt `{{variable}}` filling, a standalone live 2FA board, and an encrypted "push to phone" studio.
- A persistent **Workbench** entry lives in the home top bar and shows "Running" while the service is up.

### 5. Global aggregated search + offline pinyin initials

One query matches across accounts, AI configs, prompts and 2FA simultaneously:

- Full pinyin and initials: `zfb` → 支付宝, `txy` → 腾讯云;
- English camel-case abbreviations: `ds` → DeepSeek, `gh` → GitHub;
- Implemented in pure JDK (GB2312 level-1 table plus a high-frequency patch table) — no third-party pinyin library, no network request, millisecond scoring.

### 6. Local security checkup + offline import/export

- **Password checkup.** Offline entropy assessment surfaces weak, reused and empty passwords with a health score; nothing is uploaded.
- **CSV import.** Chrome / Edge, Bitwarden and generic headers via a hand-written RFC 4180 parser (BOM, CRLF, newlines inside quotes, `""` escapes).
- **Encrypted backup.** A single `.boxkey` file, PBKDF2-HMAC-SHA256 **600,000** iterations + AES-256-GCM; the file is self-contained, so migrating devices only needs the master password.
- **Lean Backup.** A `backupExcludeImages` toggle in Settings that also shows the estimated reference-image size from `BackupManager.estimatePromptImageBytes()`. When enabled, **both manual exports and the 7-day automatic backup skip the prompt reference-image BLOBs**, writing `"imagesOmitted": true` into the payload so the archive stays comfortably under the **32 MiB** upload / import ceiling.
- **Optional automatic backup.** Every **7 days**, executed on the **next successful master-password unlock**, and uploadable to a self-hosted HTTPS receiver (see [Self-hosted backup receiver](#self-hosted-backup-receiver)). Biometric-only unlocks never see the KEK, so they do not run it — Settings then shows "overdue" and you can tap **Backup & Upload Now** to catch up.

### 7. Bilingual UX (honestly scoped) + a modular codebase

- **LAN Workbench: fully bilingual.** The `中 / EN` toggle switches instantly without a reload and persists to `localStorage`; `i18n.js` holds the entire dictionary and `tools/verify-lan-crypto.mjs` asserts key entries exist.
- **Repository docs: bilingual.** [`README.md`](README.md) and [`README_EN.md`](README_EN.md) mirror each other with the switcher under the title.
- **Android app UI.** `LocaleHelper` is wired into every Activity/Service `attachBaseContext`; the `Follow system / 简体中文 / English` selector persists and recreates the UI; resources are English-default (`res/values/strings*.xml`) with `res/values-zh/strings*.xml` for Simplified Chinese (**595** string pairs), and `LocaleHelperTest` enforces file parity, zero duplicate keys, and matching format specifiers. **All primary user flows (Setup, Lock, Home, Settings & all dialogs, phone-side LAN Workbench, Password Checkup, Trash, System Autofill, and Quick Fill) are bilingual**; secondary entry detail/editor screens and a few ViewModel toast strings remain inline Chinese (see [Known Limitations](#6-android-english-coverage-scope)).
- **Modularisation.** v0.21.0 split six oversized files (`assets/lan/app.js`, `HomeScreen.kt`, `SettingsScreen.kt`, `AutofillAuthActivity.kt`, `TotpEditScreen.kt`, `QuickFillActivity.kt`) into cohesive sub-modules (~12–48 KB each) to reduce maintenance and community review friction.

---

## Security architecture

```mermaid
flowchart LR
    MP["Master password<br/>≥ 8 chars"] -->|"PBKDF2-HMAC-SHA256<br/>600,000 iters + 16 B salt"| KEK["KEK · 256-bit"]
    MP -->|"PBKDF2 600,000 iters<br/>fresh salt for manual export"| BK[".boxkey backup<br/>AES-256-GCM"]
    KS["Android Keystore<br/>AES-256-GCM"] --> KWK["Hardware KEK<br/>strong auth per operation"]
    KEK -->|"wrap"| C1["DEK ciphertext A"]
    KWK -->|"wrap"| C2["DEK ciphertext B"]
    C1 --> DEK["DEK · 32 B random"]
    C2 --> DEK
    DEK --> DB[("boxkey.db<br/>SQLCipher AES-256")]
    DB --> APP["Compose four-domain UI<br/>Autofill · Quick Fill tile"]
    DB --> LAN["LAN Workbench v2<br/>X25519 + HKDF-SHA256<br/>ChaCha20 + HMAC-SHA256"]
```

Key design points:

| Layer | Implementation |
|---|---|
| Database | SQLCipher AES-256 encrypted SQLite (`boxkey.db`) with Room on top |
| DEK | A 32-byte `SecureRandom` key generated on first setup, **double-wrapped** |
| Password path | PBKDF2-HMAC-SHA256 (600,000 iterations + 16-byte salt) derives the KEK, which wraps the DEK with AES-256-GCM |
| Hardware path | A non-exportable AES-256-GCM key inside Android Keystore (backed by the device secure hardware; the exact implementation depends on the OEM), `setUserAuthenticationRequired(true)`, invalidated when biometrics are re-enrolled |
| Memory hygiene | DEK/KEK are `fill(0)`-ed after use; X25519 private keys and `pinKey`/`ikm`/`prk`/`okm` plus SAS bytes are wiped immediately; the clipboard keeps only a SHA-256 digest for comparison; relock clears session keys, relay tokens and plaintext drafts |
| Screen & clipboard | `FLAG_SECURE` by default; Android 13+ marks copies with `EXTRA_IS_SENSITIVE`; optional 30/60-second auto-clear that only wipes what it wrote |
| Brute force | Progressive throttling backed by the monotonic clock `SystemClock.elapsedRealtime()`, so killing the process cannot bypass it; **there is no data-destruction mechanism** |
| System backup | `allowBackup="false"`; `backup_rules.xml` / `data_extraction_rules.xml` fully exclude cloud backup and device transfer |
| Network | `network_security_config.xml` trusts only system CAs (user-installed proxy CAs have no effect); the manifest never declares `android:usesCleartextTraffic`, and the cleartext socket path exists only for self-hosted LAN services — the real boundary is enforced in code before any request: public hosts must be HTTPS, only loopback and RFC 1918 private addresses may use `http://`, and 3xx redirects are never followed |
| LAN key agreement | Ephemeral X25519 on both phone and browser → shared secret (all-zero rejected) → concatenated with `PBKDF2(PIN, salt, 50,000)` into `ikm` → HKDF-SHA256 expands 68 bytes → `encKey`/`macKey`/SAS fingerprint; business endpoints stay closed until the phone approves |
| Autofill origin trust | APK signing-certificate SHA-256 pinning (`CERT_PINNED` / `SYSTEM_APP` / `TOFU_PINNED`); unpinned browsers degrade to `INTENT_ONLY` |
| Supply chain | Zero Google Play Services, zero Firebase, zero MLKit, zero analytics/ads; `dependenciesInfo` disabled to ease F-Droid and reproducible-build auditing |

The full threat model, cryptographic parameter table and disclosure process live in **[`SECURITY.md`](SECURITY.md)**; architectural trade-offs are in [`docs/adr/README.md`](docs/adr/README.md).

---

## Build and sign from source

### Requirements

| Dependency | Version |
|---|---|
| JDK | **17** (`sourceCompatibility` / `targetCompatibility` / `jvmTarget` are all 17) |
| Android SDK | **Platform 36** (`compileSdk = 36`, `targetSdk = 36`) |
| Gradle | Bundled Wrapper **8.13**, no local install needed |
| AGP / Kotlin / KSP | `8.13.0` / `2.2.20` / `2.2.20-2.0.2` |

Open the repository root in Android Studio, or use the command line only. Before the first build, point `local.properties` (already gitignored) at your SDK:

```properties
sdk.dir=C\:\\Android\\Sdk
```

### Clone and build

```bash
git clone https://github.com/anakin23331/BoxKey.git
cd BoxKey

# Debug
./gradlew :app:assembleDebug
# Windows: gradlew.bat :app:assembleDebug

# Release (produces an unsigned APK when no signing config is present)
./gradlew :app:assembleRelease
```

Artifacts:

- Debug: `app/build/outputs/apk/debug/app-debug.apk`
- Release: `app/build/outputs/apk/release/app-release.apk` (or `app-release-unsigned.apk` when unsigned)

> The Debug build's `applicationId` carries a **`.debug`** suffix (`com.boxkey.vault.debug`) and shows as "密盒 Debug"; the Autofill service and Quick Fill tile names carry the same marker. **Debug and Release can therefore coexist on one phone** without overwriting each other or sharing data.

### Release signing

Two equivalent options, pick one:

**Option A: `keystore.properties` (recommended locally)**

```bash
cp keystore.properties.example keystore.properties
```

```properties
storeFile=boxkey-release.jks
storePassword=CHANGE_ME_STORE_PASSWORD
keyAlias=boxkey
keyPassword=CHANGE_ME_KEY_PASSWORD
```

**Option B: environment variables (recommended in CI)**

| Variable | Meaning |
|---|---|
| `BOXKEY_KEYSTORE_PATH` | keystore path (relative to the repo root, or absolute) |
| `BOXKEY_STORE_PASSWORD` | keystore password |
| `BOXKEY_KEY_ALIAS` | key alias |
| `BOXKEY_KEY_PASSWORD` | key password |

When all four are present Gradle wires up the `release` signing config automatically; if any is missing it simply **skips signing** and produces an unsigned APK — the build never fails for that reason. `keystore.properties`, `*.jks` and `*.keystore` are gitignored; never commit them.

Release builds enable `isMinifyEnabled = true` and `isShrinkResources = true` (R8 + resource shrinking). Run `./gradlew :app:lintVitalRelease` before publishing; both CI and the Release workflow do so.

### Dependencies and reproducibility

- Versions are centralised in [`gradle/libs.versions.toml`](gradle/libs.versions.toml); build scripts never hardcode them.
- Only `arm64-v8a` and `armeabi-v7a` are packaged, avoiding extra SQLCipher native libraries for desktop emulators.
- `dependenciesInfo { includeInApk = false; includeInBundle = false }` keeps Google Play proprietary dependency metadata out of the APK/AAB, which helps F-Droid / IzzyOnDroid inclusion and reproducible-build comparison.

---

## Self-hosted backup receiver

Automatic backups are structurally identical to manual exports (the `.boxkey` v1 envelope), so the server only needs to "accept a file" — it does not and cannot decrypt the contents.

Interface contract (see [`docs/adr/ADR-008-自动备份与服务器上传.md`](docs/adr/ADR-008-自动备份与服务器上传.md)):

```http
POST https://backup.example.com/boxkey/upload
Authorization: Bearer <token>
X-BoxKey-Filename: boxkey-2026-12-01.boxkey
Content-Type: application/octet-stream

<AES-256-GCM ciphertext>
```

- Terminate TLS on **443** with Nginx / Caddy and reverse-proxy to a lightweight receiver that listens only on `127.0.0.1:8799`;
- The receiver accepts only a `{"format":"boxkey-backup"}` envelope, caps the request body (reference value 40 MiB; the client's own local limit is 32 MiB), and validates the filename against a whitelist regex to reject path traversal;
- Backup directory `0700`, backup files `0600`, atomic `.part` write followed by `rename`, JSONL audit log;
- The server URL and Bearer token are stored **inside the encrypted database** (`backup_config` table), never in plaintext SharedPreferences;
- Enforced on the app side: public hosts must use HTTPS, only loopback / private IPs may use `http://`, and **3xx redirects are never followed**, so the token cannot be carried to a third-party host.

A reference implementation and deployment notes live in [`server/backup-receiver/README.md`](server/backup-receiver/README.md). If your fork omits that directory you can implement the contract yourself — the body is already ciphertext, so the server only needs authentication, rate limiting and atomic persistence.

> **Trigger semantics.** The period is 7 days, measured from "the last successful local backup". Once due, it **only runs on the next successful master-password unlock**, because the backup must be openable with the master password on another device, and a biometric-only session never holds the PBKDF2-derived KEK. Failures are not retried automatically; Settings offers "Retry upload" and the file is already encrypted, so nothing needs re-encrypting.

> **Size note.** Prompt reference images are stored as compressed JPEG BLOBs inside SQLCipher and get Base64-encoded into the `.boxkey`, so they are the most likely reason a backup crosses 32 MiB. If you keep many reference images, enable **Lean Backup** in Settings; it applies to both manual exports and automatic backups and writes `"imagesOmitted": true` into the payload. Settings shows the current total from `BackupManager.estimatePromptImageBytes()` so you can decide up front.

---

## Testing and verification

### JVM unit tests

**26 JUnit suites with 555 test cases**, none of which need a device (no Robolectric). The exact case count moves with each version; run the command below for the authoritative number:

```bash
./gradlew :app:testDebugUnitTest
```

Coverage includes backup envelope round-trips and malformed input, 7-day backup period boundaries, LAN **X25519 / HKDF-SHA256 / SAS fingerprint** / ChaCha20 / HMAC / PBKDF2 with RFC vectors, Autofill field classification and origin trust, the browser signature truth table (all four `VerificationTier` levels), PendingIntent draft storage, all TOTP algorithms, recovery-code codec, pinyin search, CSV parsing, password checkup, AI snippet generation, connectivity error attribution, trash policy, clipboard relay sessions, and key-set plus format-specifier parity between the English and Chinese `strings.xml` files (`LocaleHelperTest`).

On Windows, if the repository path contains non-ASCII characters (for example a Chinese directory name), Gradle's `@argfile` may fail to decode the classpath. Use the bundled script, which creates an ASCII-path junction before invoking Gradle:

```powershell
pwsh -File tools/run-unit-tests.ps1
# Run a single suite
pwsh -File tools/run-unit-tests.ps1 --tests "*LanCryptoTest*"
```

### LAN frontend and crypto interop verification

```bash
# Syntax-check all six modules (a missing file fails the run)
for f in app/src/main/assets/lan/*.js; do node --check "$f"; done

# Byte-for-byte RFC vector comparison in pure JS: X25519 / HKDF / SAS / ChaCha20 / HMAC / PBKDF2
node tools/verify-lan-crypto.mjs
```

`tools/verify-lan-crypto.mjs` covers:

- All six modules parse, and **any occurrence of `innerHTML` fails the run**;
- FIPS 180-4 SHA-256, RFC 4231 HMAC-SHA256, RFC 8018 PBKDF2 (including the 64-byte dual-block case);
- RFC 8439 ChaCha20 block and XOR, plus mandatory rejection on AAD tampering or a wrong session key;
- **RFC 7748 §6.1 X25519 official vectors** and the §5.2 iteration vector, with low-order all-zero shared secrets caught by `isAllZero`;
- **RFC 5869 HKDF-SHA256 test cases 1–3**;
- Alice/Bob agreement through `deriveEcdhSessionKeys` on `encKey` / `macKey` / SAS, with the SAS matching `XXXX-XXXX` and byte-identical to the hand-written pipeline; a wrong PIN must yield different keys and a different SAS;
- The presence of key strings in `i18n.js`.

### Lint and CI

```bash
./gradlew :app:lintVitalRelease
```

GitHub Actions runs two jobs on every push / PR to `main`:

1. **LAN Workbench JS & Crypto Interop** — loops `node --check` over every `app/src/main/assets/lan/*.js`, then runs the RFC vector verification in `tools/verify-lan-crypto.mjs`;
2. **Unit Tests, Lint & Debug Build** — `:app:testDebugUnitTest`, `:app:lintVitalRelease`, `:app:assembleDebug`, uploading test reports on failure.

Pushing a `v*` tag triggers the Release workflow: tests and crypto verification first, then signing with the keystore from Secrets, then `BoxKey-<tag>.apk` and `SHA256SUMS.txt` published to GitHub Releases. Without keystore Secrets the workflow only uploads the unsigned APK as a workflow artifact and publishes no release.

---

## Known limitations & trade-offs

This section is not a disclaimer; it lays out the boundaries that genuinely exist so you can decide whether BoxKey fits your threat model. If you need a password manager that "protects against everything", this is not it. If you need one that is **offline, auditable and honest about its edges**, it might be.

### 1. No independent third-party security audit

This is a **young, solo-maintained open-source project** and it has **not** been through an independent third-party security audit. The current security argument rests on reviewable source, 26 JVM suites with 555 cases, an RFC-vector interop script for the LAN frontend, and the boundaries this documentation states up front. None of that substitutes for a professional audit.

- **Before entrusting it with critical production credentials**, read [`SECURITY.md`](SECURITY.md), check the cryptographic parameters yourself, and prefer building from source.
- The Releases page publishes a **signed APK plus `SHA256SUMS.txt`** (<https://github.com/anakin23331/BoxKey/releases/latest>); verify the digest after downloading, or build and compare yourself for a stronger guarantee.

### 2. Automatic backup only runs on master-password unlock (the biometric trade-off)

The 7-day automatic backup **intentionally runs only at the moment of a successful master-password unlock**. The reason is simple: the backup must be openable with the master password on **another device**, so the KEK derived by PBKDF2 has to be in hand at encryption time — and the biometric-only unlock path **by design never touches the master password or the KEK** (the Keystore-wrapped DEK is a separate wrapping path).

- The upside: if the phone is stolen, the server-side backup never degrades into "whoever holds this phone can open it".
- The cost: **a user who only ever unlocks with biometrics will see automatic backups stay "overdue" and never fire.** Settings states this explicitly and offers **Backup & Upload Now** (which asks for the master password); after a failed upload, **Retry upload** re-sends the already-encrypted file without re-encrypting.
- This is a trade-off, not a bug. "Plug in the charger and back up automatically" would require persisting a device-decryptable backup key, which this project **refuses** to do.

### 3. Prompt reference images can bloat backups (Lean Backup is the answer)

Image-generation and custom prompts can carry up to **4** reference images, compressed to JPEG and stored as **BLOBs inside SQLCipher**. On export those BLOBs are Base64-encoded into the `.boxkey`, inflating them by roughly a third — the most likely reason a backup crosses the **32 MiB** upload / import ceiling.

- The **Lean Backup** toggle in Settings makes **both manual exports and automatic backups skip image BLOBs**, writing `"imagesOmitted": true` into the payload (older importers ignore the unknown key; newer ones can tell you the archive has no images).
- Next to the toggle, `BackupManager.estimatePromptImageBytes()` reports the current reference-image total, using exactly the same query as the real export (soft-deleted entries excluded).
- Lean Backup **only skips images**: accounts, AI configs, prompt text, 2FA secrets and recovery codes are all still backed up.

### 4. Deliberately single-device, Android-first

BoxKey is **intentionally a single-device app**: no cloud sync, no multi-device realtime merge, no iOS or desktop native client, and no cross-device sync protocol. The reasoning is in the [deliberately-out-of-scope list](#deliberately-out-of-scope): without an account system there is no "account takeover" attack surface and no "sync conflict lost my data" failure mode.

- The migration path is a **master-password-encrypted `.boxkey`** (overwrite or merge import), not cloud roaming.
- Want to work on a desktop? Use the **LAN Workbench**: the phone serves the page itself, it is not a second client, and it works **only over trusted private Wi-Fi**.
- If you need automatic sync across phone + tablet + desktop, BoxKey is not for you.

### 5. LAN Workbench: trusted private Wi-Fi only

The v2 handshake (X25519 + HKDF + SAS + on-phone approval) **does eliminate** the real "passive sniffing plus offline GPU brute force of the 6-digit PIN" weakness. But the page and JavaScript are still served over plain **`http://192.168.x.x`** with **no CA-signed TLS certificate**:

- An **active** on-path attacker on the same network (ARP spoofing, a malicious hotspot or captive portal, a compromised router) could tamper with the page/JS before X25519 runs, or forge the SAS shown in a tampered tab.
- **Therefore the LAN Workbench is strictly for trusted home / private Wi-Fi. Never enable it on public Wi-Fi, hotel or airport networks, shared office networks, or behind a router you do not understand.**
- The real fix would be issuing a certificate the browser trusts (local CA / `mkcert` / a trusted domain), which would sacrifice the "zero configuration" positioning. This project chooses to **disclose the trade-off** instead of covering it with "end-to-end encrypted" marketing.
- The phone app itself does not depend on this channel; leaving the LAN Workbench off affects no local feature.

### 6. Android English coverage scope

`LocaleHelper` is in place: `MainActivity`, `AutofillAuthActivity`, `QuickFillActivity`, `QuickFillTileService` and the Autofill service all wrap the target locale in `attachBaseContext`, and the `Follow system / 简体中文 / English` selector persists the choice and recreates the UI immediately. Resources use **English as the default** (`res/values/strings*.xml`) with a Simplified Chinese overlay (`res/values-zh/strings*.xml`, **595** string pairs), and `LocaleHelperTest` enforces matching files, zero duplicate keys, and matching positional format specifiers on both sides.

All primary flows — Setup, Lock, Home (top/bottom bars, search, filters, cards, batch sheets), Settings & all dialogs/diagnostics, phone-side LAN Workbench, Password Checkup, Trash, System Autofill, and Status-Bar Quick Fill — are fully bilingual. Secondary entry detail/editor screens (`AccountDetail` / `AccountEdit` / `AiConfig*` / `Prompt*` / `TotpEdit`) and a handful of ViewModel snackbar messages still contain inline Chinese and will be migrated in a follow-up release. The LAN Workbench `中 / EN` toggle and bilingual repository docs are complete.

### 7. Other boundaries worth knowing

- **The master password is the only recovery path.** Forget it with biometrics unavailable and the data is cryptographically unrecoverable — there is no backdoor, no recovery code and no support desk.
- **There is no data destruction.** Wrong master passwords trigger progressive throttling only (monotonic-clock based, so killing the process does not help); the vault is never wiped after N failures.
- **Rooted devices, malicious ROMs, injection frameworks and accessibility keyloggers** are out of scope — they can read decrypted plaintext directly inside the app process.
- **Quantum threat.** Static data relies on symmetric encryption + KDF, but the LAN v2 handshake uses X25519 (not post-quantum), and the TLS layer uses conventional public-key cryptography.

---

## Deliberately out of scope

BoxKey's restraint is part of its design. The following are **explicitly out of scope**; revisiting any of them requires a new ADR that assesses the impact on the cryptographic architecture (see [`docs/adr/ADR-006-功能范围-刻意不做清单.md`](docs/adr/ADR-006-功能范围-刻意不做清单.md)):

| Not doing | Why |
|---|---|
| **Cloud accounts / hosted sync** | No third-party services or account system; backup bodies are always master-password ciphertext, uploaded at most to your own server |
| **Passkey / FIDO2 / WebAuthn credential management** | A different model from a "static credential vault" — an intentional scope boundary |
| **Telemetry, crash reporting, analytics, ads** | Zero tracking is a product premise, not a setting |
| **Online breach lookups (HIBP etc.)** | Any network lookup breaks the offline mental model; the checkup runs entirely locally |
| **Standalone web / desktop / iOS clients** | The LAN Workbench is a browser UI served by the phone, not a second client; no cross-device sync protocol is maintained |
| **Icon disguise / stealth mode** | No real security benefit |
| **Wipe data after N wrong passwords** | An accidental kill is unacceptable for personal use; progressive throttling only |

---

## Documentation

| Document | Contents |
|---|---|
| [`README.md`](README.md) | 简体中文 README (Chinese) |
| [`docs/adr/README.md`](docs/adr/README.md) | Architecture decision record index (ADR-001 … ADR-008) |
| [`SECURITY.md`](SECURITY.md) | Security policy, cryptographic primitives, threat model, disclosure process |
| [`CONTRIBUTING.md`](CONTRIBUTING.md) | Environment setup, directory map, test and code/security conventions, PR checklist |
| [`CHANGELOG.md`](CHANGELOG.md) | Version history (Keep a Changelog) |
| [`THIRD_PARTY_LICENSES.md`](THIRD_PARTY_LICENSES.md) | Third-party components and font licenses |
| [`docs/PRD.md`](docs/PRD.md) | Founding product requirements (historical baseline) |
| [`docs/glossary.md`](docs/glossary.md) | Glossary (vault, DEK, KEK, wrapping, relock, …) |
| [`server/backup-receiver/README.md`](server/backup-receiver/README.md) | Self-hosted backup receiver reference implementation |

---

## License

Released under the **MIT License**, copyright BoxKey Contributors. You may use, modify, distribute and commercialise it freely; the only requirement is to keep the copyright and license notices. The full text is in [`LICENSE`](LICENSE).

Licenses for third-party dependencies, fonts and test libraries are listed in [`THIRD_PARTY_LICENSES.md`](THIRD_PARTY_LICENSES.md).

> **Security note.** BoxKey cannot recover a forgotten master password. Keep it somewhere you control long-term and export `.boxkey` backups regularly. If the master password is forgotten and biometrics are unavailable, the data is cryptographically unrecoverable — by design, not by defect.
