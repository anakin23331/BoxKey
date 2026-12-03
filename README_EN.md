<div align="center">

# BoxKey (密盒)

**A pure-offline, zero-tracker encrypted vault for Android — accounts, AI configs, prompts and 2FA in one SQLCipher database, with an X25519 end-to-end encrypted LAN desktop workbench.**

[简体中文](README.md) · [English](README_EN.md)

[![Download APK](https://img.shields.io/github/v/release/anakin23331/BoxKey?label=Download%20APK&color=238636)](https://github.com/anakin23331/BoxKey/releases/latest)
[![Version](https://img.shields.io/badge/version-v0.21.1-8957E5.svg)](CHANGELOG.md)
[![Android 10+](https://img.shields.io/badge/Android-10%2B%20%C2%B7%20targetSdk%2036-3DDC84.svg)](https://developer.android.com/about/versions)
[![Kotlin 2.2.20](https://img.shields.io/badge/Kotlin-2.2.20-7F52FF.svg)](https://kotlinlang.org/)
[![License: MIT](https://img.shields.io/badge/License-MIT-3DA639.svg)](LICENSE)

[Mobile Screenshots](#mobile-app-screenshots) · [Autofill & Quick Fill](#system-autofill--quick-fill) · [LAN Workbench](#lan-desktop-workbench) · [Features](#key-features) · [Security](#security-architecture) · [Build & Verify](#install--build-from-source) · [Limitations](#known-limitations--trade-offs)

</div>

---

> **No cloud. No accounts. No telemetry. No Google Play Services.**
> Every password, API key, prompt and TOTP secret stays encrypted at rest in a local **SQLCipher AES-256** database on your phone. BoxKey makes zero background network calls — network access happens only when you explicitly run an **AI endpoint check** or upload an **encrypted `.boxkey` backup** to your own server.

---

## Mobile App Screenshots

All screenshots below are captured directly from **BoxKey `v0.21.0` running on Android 14** using 100% synthetic demo data (with the screenshot-blocking toggle temporarily relaxed for capture; by default `FLAG_SECURE` blocks screenshots and recents previews).

### Bilingual UI, Four-Domain Vault & On-Device Security

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-home-en.png" alt="BoxKey English Home screen" width="210" />
      <br /><sub><b>Home · English UI</b><br />One-tap LAN entry · Groups & tags</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-settings-en.png" alt="BoxKey English Settings screen" width="210" />
      <br /><sub><b>Settings · English UI</b><br />Theme · ZH/EN switcher · Security</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-home-dark.png" alt="BoxKey Dark Mode Vault" width="210" />
      <br /><sub><b>Vault · Obsidian Dark</b><br />Low-glare dark mode · Pinned items</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-home-totp.png" alt="BoxKey 2FA TOTP list" width="210" />
      <br /><sub><b>2FA / TOTP Authenticator</b><br />RFC 6238 · Live rings · Offline QR</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-account-detail.png" alt="Account detail with linked live 2FA" width="210" />
      <br /><sub><b>Account & Linked 2FA</b><br />Password history · Live TOTP match</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-ai-detail.png" alt="AI Config multi-key detail" width="210" />
      <br /><sub><b>AI Multi-Key Vault</b><br />Model tags · .env / export / cURL</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-lan-approval.png" alt="LAN v2 X25519 SAS manual approval screen" width="210" />
      <br /><sub><b>LAN v2 SAS Approval</b><br />X25519 · 8-char fingerprint gate</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-audit.png" alt="Offline password health check" width="210" />
      <br /><sub><b>Offline Password Audit</b><br />Entropy score · Weak & reused scan</sub>
    </td>
  </tr>
</table>

<details>
<summary><b>More mobile screenshots (Browser APK Cert Pinning Diagnostics · Prompt Variables · Light/Dark Chinese)</b></summary>
<br />
<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-browser-pinning.png" alt="Trusted browser APK SHA-256 cert pinning diagnostics" width="210" />
      <br /><sub><b>Browser Cert Pinning</b><br />14 official SHA-256 pins + TOFU</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-prompt-detail.png" alt="Prompt detail with variable filler" width="210" />
      <br /><sub><b>Prompt Library</b><br />{{variable}} instant fill & copy</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-home-accounts.png" alt="Accounts home light Chinese" width="210" />
      <br /><sub><b>Chinese UI · Light</b><br />Full Pinyin initials search</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-settings-dark.png" alt="Dark settings screen" width="210" />
      <br /><sub><b>Dark Settings</b><br />Auto-relock · Clipboard clear</sub>
    </td>
  </tr>
</table>
</details>

---

## System Autofill & Quick Fill

Real-world Android login screens split into two worlds: standard apps & trusted browsers work seamlessly with **Android System Autofill** (keyboard inline chips + one-tap fill), whereas apps that intentionally disable Autofill, use custom security keyboards, or embed opaque WebViews break standard password managers. BoxKey pairs hardened **System Autofill** with a **Quick Settings "Quick Fill" overlay + zero-plaintext relay notification** so you never have to bounce back and forth between apps.

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-autofill-inline.png" alt="Android 11+ keyboard inline autofill suggestions" width="210" />
      <br /><sub><b>1. Keyboard Inline Chips</b><br />Matched credentials above Gboard</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-autofill-filled.png" alt="One-tap autofill into Chrome login form" width="210" />
      <br /><sub><b>2. Verified One-Tap Fill</b><br />Fills after APK cert verification</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-quickfill-sheet.png" alt="Translucent Quick Fill floating sheet over login page" width="210" />
      <br /><sub><b>3. Quick Fill Overlay</b><br />Quick Settings tile over any app</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-quickfill-relay.png" alt="Quick Fill tile and zero-plaintext relay notification" width="210" />
      <br /><sub><b>4. Zero-Plaintext Relay</b><br />Silent tile + Password & 2FA copy</sub>
    </td>
  </tr>
</table>

### 1. System Autofill (Android Autofill Framework)

- **Keyboard Inline Suggestions (Android 11+)**: Focusing a login or OTP field surfaces matching accounts and linked live TOTP codes right in your keyboard suggestion strip. One tap fills both username and password; if locked, tapping the chip prompts biometric/master unlock and finishes the fill seamlessly.
- **4-Tier Browser APK Signing Verification (`BrowserSignatureVerifier`)**: Inspects real installed signing certificates via `GET_SIGNING_CERTIFICATES` — **14 major browsers pinned by official SHA-256 fingerprints** (Chrome, Firefox, Brave, Edge, Opera, Vivaldi, DuckDuckGo, Tor, etc.), **11 OEM system browsers verified with `FLAG_SYSTEM`**, plus **TOFU certificate pinning** for user-added browsers. Unverified origins, untrusted WebViews, or non-local plaintext `http://` pages never silent-fill and require explicit user confirmation.
- **Per-Window Isolation & Zero-Plaintext Save Drafts**: Strictly isolates multi-window view hierarchies by window so fields from different domains are never merged. Captured credentials for "Save to BoxKey" live only in short-lived in-process memory (`PendingSaveStore`) — never serialized into `Intent` extras.

### 2. Quick Settings "Quick Fill" + Zero-Plaintext Relay

- **Built for Apps That Block Autofill**: Add the **BoxKey Quick Fill** tile to Android Quick Settings. On any stubborn login screen, swipe down and tap the tile to pop up a translucent `FLAG_SECURE` overlay right over the target app — complete with Pinyin/keyword search, domain filters (`All / Accounts / 2FA / AI Key`), and instant copy.
- **Zero-Plaintext Notification Relay (`RelayCopyStore`)**: Tapping **User** copies the username, dismisses the overlay back to the login form, and posts a **silent, lock-screen-hidden (`VISIBILITY_SECRET`)** relay notification with **`Copy Password`**, **`Copy 2FA`**, and **`Done`** actions — never rendering any secret text in the notification shade.
- **In-Memory One-Time Tokens & Instant Relock Wipe**: Relay `PendingIntent` actions carry only a 128-bit random in-memory token; credentials never leave app memory, expire automatically after 3 minutes, and are **wiped immediately on vault relock**. Copied secrets carry Android 13+ `EXTRA_IS_SENSITIVE` flags with automatic clipboard clearing.

---

## LAN Desktop Workbench

Tap **LAN** in the top bar on trusted private Wi-Fi to open a full three-pane desktop workbench in any browser — **zero install, zero CDN, strict CSP, zero `innerHTML`**, with instant `中 / EN` switching and Obsidian Dark / Ivory Light themes.

### Accounts · Linked Live 2FA · Syntax-Colored Password (Obsidian Dark)

![LAN Workbench - Accounts with linked 2FA, syntax-colored password reveal, and verified SAS badge](docs/screenshots/workbench-accounts-dark.png)

### v2 Pairing Gate (X25519 + HKDF-SHA256 + 8-Char SAS Approval)

![LAN Workbench - X25519 handshake waiting screen displaying 8-char SAS fingerprint](docs/screenshots/workbench-sas-pairing.png)

### AI Multi-Key Code Studio (`.env` / `export` / `cURL`)

![LAN Workbench - AI multi-key manager and code snippet studio](docs/screenshots/workbench-ai-studio.png)

<details>
<summary><b>More desktop screenshots (2FA Live Board & Ivory Light Theme)</b></summary>

#### Live 2FA Board
![LAN Workbench - Live 2FA code board](docs/screenshots/workbench-totp-board.png)

#### Ivory Light Theme
![LAN Workbench - Ivory Light theme](docs/screenshots/workbench-light.png)

</details>

---

## Key Features

| Area | Capabilities |
|---|---|
| **Four-Domain Vault** | **Accounts** (sensitive custom fields, 10-entry password history), **AI Configs** (multi-key, model tags, `.env`/`export`/`cURL` snippets, 6-endpoint connectivity checks), **Prompts** (regular/image-gen/custom, `{{var}}` filler, up to 4 encrypted reference images), **2FA / TOTP** (RFC 6238, offline CameraX + ZXing QR scan, standard `otpauth://` QR export, recovery codes) |
| **Autofill + Cert Pinning** | Android 11+ keyboard inline suggestions, per-window domain isolation, zero-plaintext save drafts; `BrowserSignatureVerifier` checks live APK signing certs via `GET_SIGNING_CERTIFICATES` — **14 official browser SHA-256 pins** + **11 OEM `FLAG_SYSTEM` checks** + **TOFU cert pinning** for custom browsers |
| **Quick Fill Tile + Zero-Plaintext Relay** | Built for apps that block Android Autofill: pull down Quick Settings → **BoxKey Quick Fill** (`FLAG_SECURE` overlay) → silent `VISIBILITY_SECRET` relay notification carrying only a 128-bit in-memory token |
| **LAN Workbench v2** | Pure-JS **RFC 7748 X25519 + RFC 5869 HKDF-SHA256 + PBKDF2 (50,000 iters) + ChaCha20 + HMAC-SHA256**; phone-side manual approval comparing an 8-char SAS fingerprint; encrypted browser-to-phone push |
| **Global Search & Health Check** | Instant cross-domain search with pure-JDK offline Chinese Pinyin initials (`zfb`) and camelCase initials (`gh`); local entropy checkup flags empty, weak and reused passwords |
| **Encrypted & Lean Backups** | Self-contained `.boxkey` backups (PBKDF2 600,000 iters + AES-256-GCM), merge/overwrite import, offline Chrome/Edge/Bitwarden CSV import, optional 7-day auto-backup to a self-hosted receiver, plus **Lean Backup mode** omitting prompt image BLOBs to stay well below the 32 MiB limit |
| **Bilingual EN / ZH** | In-app `Follow System / 简体中文 / English` switcher (`LocaleHelper` + 595 parity-tested string pairs across primary Android flows) plus instant `中 / EN` toggle in the LAN Workbench |

---

## Security Architecture

```mermaid
flowchart LR
    MP["Master Password ≥ 8 chars"] -->|"PBKDF2-HMAC-SHA256<br/>600,000 iters + 16B salt"| KEK["KEK · 256-bit"]
    MP -->|"PBKDF2 600,000 iters"| BK[".boxkey Backup<br/>AES-256-GCM"]
    KS["Android Keystore<br/>Strong Biometric Gate"] --> KWK["Hardware Wrapping Key"]
    KEK -->|"AES-256-GCM"| C1["Wrapped DEK A"]
    KWK -->|"AES-256-GCM"| C2["Wrapped DEK B"]
    C1 --> DEK["32B Random DEK"]
    C2 --> DEK
    DEK --> DB[("boxkey.db<br/>SQLCipher AES-256")]
    DB --> APP["Compose Vault UI<br/>Autofill · Quick Fill"]
    DB --> LAN["LAN Workbench v2<br/>X25519 + HKDF-SHA256<br/>ChaCha20 + SAS Gate"]
```

| Layer | Specification |
|---|---|
| **Vault Storage** | SQLCipher `4.6.1` (AES-256 + per-page HMAC); 32-byte random DEK double-wrapped by password KEK and non-exportable Keystore AES-256-GCM key, zeroed via `fill(0)` |
| **Unlock & Throttling** | Biometric unlock requires per-operation `CryptoObject` strong auth and invalidates on new enrollment; progressive password throttling uses monotonic `elapsedRealtime()` (no data wipe) |
| **Screen & Clipboard** | `FLAG_SECURE` enabled before first frame + `filterTouchesWhenObscured`; Android 13+ `EXTRA_IS_SENSITIVE` flag; optional 30/60s digest-checked clipboard clear |
| **LAN v2 Handshake** | Ephemeral X25519 closes passive sniffing & offline 6-digit PIN brute force; AAD binds endpoint + token; 8-char SAS requires explicit phone-side approval |
| **Isolation & Supply Chain** | `allowBackup="false"` excluding cloud & device transfer; HTTPS-only on public hosts ignoring user CAs; zero GMS/Firebase/analytics; `dependenciesInfo = false` for reproducible builds |

Full cryptographic tables, the 4-tier browser verification matrix, threat model and vulnerability disclosure policy live in **[`SECURITY.md`](SECURITY.md)**; architecture decisions in [`docs/adr/README.md`](docs/adr/README.md).

---

## Install & Build from Source

### 1. Download Signed APK

Grab `BoxKey-v0.21.1.apk` and `SHA256SUMS.txt` from [**GitHub Releases**](https://github.com/anakin23331/BoxKey/releases/latest) and verify before installing:

```bash
sha256sum -c SHA256SUMS.txt
```

> Requires **Android 10 (API 29)+**, targets **Android 16 (API 36)**, ABIs `arm64-v8a` and `armeabi-v7a`.

### 2. Build & Verify Locally

Requirements: **JDK 17** and **Android SDK Platform 36** (Gradle 8.13 Wrapper included).

```bash
git clone https://github.com/anakin23331/BoxKey.git
cd BoxKey

# Run all 26 JVM unit test suites (555 tests, no device required)
./gradlew :app:testDebugUnitTest

# Verify all 6 LAN JS modules, zero innerHTML, and X25519/HKDF/ChaCha20 RFC vectors
for f in app/src/main/assets/lan/*.js; do node --check "$f"; done
node tools/verify-lan-crypto.mjs

# Release vital lint + APK builds (Debug uses .debug suffix to coexist with Release)
./gradlew :app:lintVitalRelease :app:assembleDebug :app:assembleRelease
```

Provide release signing via `keystore.properties` (see `keystore.properties.example`) or `BOXKEY_KEYSTORE_PATH` / `BOXKEY_STORE_PASSWORD` / `BOXKEY_KEY_ALIAS` / `BOXKEY_KEY_PASSWORD` env vars; omitted credentials produce an unsigned release APK without failing.

### 3. Optional: Self-Hosted Backup Receiver

[`server/backup-receiver/`](server/backup-receiver/README.md) ships a zero-dependency Python stdlib receiver (loopback-only bind, `0700` dir / `0600` files, atomic `.part` rename, JSONL audit log). Put it behind Caddy or Nginx for HTTPS — the server stores only opaque encrypted `.boxkey` envelopes.

---

## Known Limitations & Trade-offs

> [!IMPORTANT]
> BoxKey documents its boundaries explicitly instead of hiding them behind security marketing. Review these five trade-offs before storing critical credentials:

| Area | Reality & Guidance |
|---|---|
| **Audit Status** | Solo-maintained young open-source project; **not yet audited by an independent third party**. Review [`SECURITY.md`](SECURITY.md) and verify builds yourself. |
| **LAN Active-MITM Boundary** | X25519 + SAS eliminates passive capture and offline PIN brute-forcing, but the web UI (`GET /`) is served over plain LAN HTTP without a CA-signed cert — an **active** on-path attacker could tamper with JS in flight. **Use LAN Workbench on trusted home/private Wi-Fi only; never on public Wi-Fi.** |
| **Auto-Backup vs. Biometrics** | 7-day auto-backup intentionally runs only on **master-password unlock** because biometric sessions never hold the master KEK. Biometric-only users can tap **Backup & Upload Now** in Settings when the overdue banner appears. |
| **Prompt Image Footprint** | Reference images live as compressed BLOBs inside SQLCipher; toggle **Lean Backup (exclude prompt images)** in Settings to keep backups comfortably under the 32 MiB ceiling. |
| **Scope & English Coverage** | Deliberately single-device Android-first (no cloud sync or native iOS/desktop apps). All primary Android flows (Setup, Lock, Home, Settings & dialogs, LAN Workbench, Audit, Trash, Autofill, Quick Fill — 595 string pairs) plus the LAN Workbench are bilingual; secondary entry detail/editor pages and a few ViewModel toasts still contain inline Chinese and will be migrated next. |

---

## License & Documentation

Licensed under the **[MIT License](LICENSE)**. Third-party notices are listed in [`THIRD_PARTY_LICENSES.md`](THIRD_PARTY_LICENSES.md).

- [`SECURITY.md`](SECURITY.md) — Cryptographic specification, 4-tier browser verification, threat model & disclosure policy
- [`CHANGELOG.md`](CHANGELOG.md) — Full release history
- [`CONTRIBUTING.md`](CONTRIBUTING.md) — Contribution guidelines
- [`docs/adr/README.md`](docs/adr/README.md) — Architecture Decision Records (ADR-001 to ADR-008)
