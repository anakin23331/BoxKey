<div align="center">

# 密盒 BoxKey

**纯离线、零追踪的 Android 本地加密金库 — 账号密码、AI 配置、提示词与 2FA 装进同一个 SQLCipher 保险箱，自带 X25519 端到端加密局域网桌面工作台。**

[简体中文](README.md) · [English](README_EN.md)

[![Download APK](https://img.shields.io/github/v/release/anakin23331/BoxKey?label=Download%20APK&color=238636)](https://github.com/anakin23331/BoxKey/releases/latest)
[![Version](https://img.shields.io/badge/version-v0.21.1-8957E5.svg)](CHANGELOG.md)
[![Android 10+](https://img.shields.io/badge/Android-10%2B%20%C2%B7%20targetSdk%2036-3DDC84.svg)](https://developer.android.com/about/versions)
[![Kotlin 2.2.20](https://img.shields.io/badge/Kotlin-2.2.20-7F52FF.svg)](https://kotlinlang.org/)
[![License: MIT](https://img.shields.io/badge/License-MIT-3DA639.svg)](LICENSE)

[手机端截图](#手机端界面实拍) · [自动填充 & 密盒速填](#系统自动填充与密盒速填) · [桌面工作台](#局域网桌面工作台) · [核心特性](#核心特性) · [安全架构](#安全架构) · [安装与构建](#安装与从源码构建) · [已知局限](#已知局限与使用权衡)

</div>

---

> **没有云端、没有账号、没有遥测，也没有 Google Play Services。**
> 你的密码、API Key、提示词与 2FA 密钥只以 **SQLCipher AES-256** 密文落在你手里的设备中。默认不发起任何外网请求，仅在主动触发「AI 连通性测试」或「上传加密备份到自建服务器」时才联网。

---

## 手机端界面实拍

以下均为 **Android 14 真机/模拟器运行 `v0.21.0` 实拍截图**（使用全合成演示数据，演示状态下临时放开防截屏开关；应用默认强制 `FLAG_SECURE` 禁止截屏与多任务预览）。

### 四域金库与深浅双色

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-home-accounts.png" alt="账号金库浅色首页" width="210" />
      <br /><sub><b>账号金库（浅色）</b><br />顶栏直达工作台 · 分组/标签/拼音搜</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-home-dark.png" alt="账号金库深曜石主题" width="210" />
      <br /><sub><b>账号金库（深曜石）</b><br />低眩光暗色模式 · 置顶一目了然</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-account-detail.png" alt="账号详情与联动实时 2FA" width="210" />
      <br /><sub><b>账号详情 & 联动 2FA</b><br />历史密码 · 自动关联实时动态码</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-home-totp.png" alt="2FA 实时动态码列表" width="210" />
      <br /><sub><b>2FA / TOTP 动态码</b><br />RFC 6238 · 倒计时圆环 · 离线扫码</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-ai-detail.png" alt="AI 配置多 Key 与代码片段" width="210" />
      <br /><sub><b>AI 多 Key 配置</b><br />模型绑定 · .env / export / cURL</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-prompt-detail.png" alt="提示词详情与变量填空" width="210" />
      <br /><sub><b>提示词管理</b><br />多段内容 · {{变量}} 一键填空复制</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-lan-approval.png" alt="手机端局域网 X25519 SAS 指纹审批" width="210" />
      <br /><sub><b>局域网 v2 SAS 审批</b><br />X25519 握手 · 8 位指纹人工确认</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-audit.png" alt="离线密码安全体检" width="210" />
      <br /><sub><b>离线密码体检</b><br />纯端侧熵值评分 · 弱密码/复用扫描</sub>
    </td>
  </tr>
</table>

<details>
<summary><b>展开查看更多实拍（浏览器证书指纹钉扎诊断 · 深色设置 · 英文双语界面）</b></summary>
<br />
<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-browser-pinning.png" alt="受信任浏览器 APK 签名指纹钉扎诊断" width="210" />
      <br /><sub><b>浏览器证书指纹钉扎</b><br />14 款官方 SHA-256 + TOFU 锁定</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-settings-dark.png" alt="深色模式设置与中英语言切换" width="210" />
      <br /><sub><b>深色设置页</b><br />外观 · 中英语言 · 重锁与剪贴板</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-home-en.png" alt="英文界面主界面" width="210" />
      <br /><sub><b>English UI · Home</b><br />设置内一键热切英文</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-settings-en.png" alt="英文界面设置页" width="210" />
      <br /><sub><b>English UI · Settings</b><br />595 对中英双语词条校验对齐</sub>
    </td>
  </tr>
</table>
</details>

---

## 系统自动填充与密盒速填

Android 生态下的登录体验天然分化：标准 App 与受信任浏览器适合走 **系统自动填充（Android Autofill Framework）** 在键盘候选栏一键直填；而面对主动屏蔽 Autofill、采用自绘安全键盘或深层 WebView 嵌套的国产 App，**状态栏「密盒速填」+ 通知栏零明文接力** 可以在不来回切换 App 的前提下完成整套登录与 2FA 输入。

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-autofill-inline.png" alt="Android 11+ 键盘内联自动填充建议" width="210" />
      <br /><sub><b>① 键盘内联直出建议</b><br />Gboard 候选栏直出匹配账号芯片</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-autofill-filled.png" alt="自动填充一键回填登录表单" width="210" />
      <br /><sub><b>② 验证签名后一键回填</b><br />校验官方浏览器证书后秒填凭据</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-quickfill-sheet.png" alt="状态栏密盒速填半透明浮层" width="210" />
      <br /><sub><b>③ 状态栏「密盒速填」浮层</b><br />专治屏蔽 Autofill 的 App，原位浮起</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/app-quickfill-relay.png" alt="密盒速填快捷磁贴与通知栏零明文接力" width="210" />
      <br /><sub><b>④ 通知栏「零明文接力」</b><br />快捷磁贴 + 接力复制密码与 2FA</sub>
    </td>
  </tr>
</table>

### 1. 系统自动填充（Android Autofill）

- **键盘内联直出（Android 11+）**：聚焦任意登录框或验证码框时，匹配账号与关联 2FA 动态码直接出现在输入法候选栏上方，点一下即可同时回填用户名与密码；锁库状态下点击芯片自动拉起生物识别/主密码解锁并无缝续填。
- **四级浏览器 APK 签名证书核验（`BrowserSignatureVerifier`）**：通过 `GET_SIGNING_CERTIFICATES` 校验目标浏览器真实安装证书——内置 **14 款主流浏览器官方 SHA-256 指纹钉扎**（Chrome / Firefox / Brave / Edge / Opera / Vivaldi / DuckDuckGo / Tor 等）、**11 款 OEM 预装浏览器 `FLAG_SYSTEM` 核验**，以及自定义浏览器的 **TOFU 首次签名锁定**；未校验来源、第三方 WebView 或公网明文 `http://` 绝不静默直填，必须经人工确认。
- **跨窗口隔离 & 无明文保存草稿**：严格按窗口节点拆分多窗/分屏结构，拒绝跨域名拼接表单；触发「保存到密盒」时，明文仅暂存在进程内短期内存 `PendingSaveStore`，绝不经由 `Intent` extras 跨进程传递。

### 2. 状态栏「密盒速填」+ 零明文通知接力（Quick Fill）

- **专治屏蔽 Autofill 的国产 / 金融 / 自绘输入框 App**：将 **「密盒速填」** 快捷磁贴添加到系统下拉控制中心后，在任何登录界面下滑点一下即可在原界面上方浮起受 `FLAG_SECURE` 保护的半透明速填面板——支持全库拼音检索、一键筛选「账号 / 2FA / AI Key」并直接复制。
- **单手「零明文接力」闭环（`RelayCopyStore`）**：在浮层中点「用户」复制用户名后，浮层自动收起把焦点交还登录页，同时在通知栏弹出**静音且锁屏隐藏（`VISIBILITY_SECRET`）**的接力通知，提供 **`复制密码`** / **`复制 2FA`** / **`结束`** 按钮——通知文案全程**不暴露任何密码明文**。
- **纯内存一次性令牌 & 锁库即焚**：接力通知的 `PendingIntent` 仅携带 128-bit 一次性随机 token，凭证始终留在进程内存；单次接力会话 3 分钟自动超时销毁，**应用重新锁库时立即清空**，复制至剪贴板同时附加 Android 13+ `EXTRA_IS_SENSITIVE` 标记并支持定时自动清空。

---

## 局域网桌面工作台

同一私有 Wi-Fi 下点击首页顶栏「**工作台**」，电脑浏览器即可零安装打开三栏桌面控制台。前端资源全部由手机本地内联下发（**零 CDN、零外链、严格 CSP、零 `innerHTML`**），支持 `中 / EN` 实时切换与 Obsidian Dark / Ivory Light 双主题。

### 账号 · 联动实时 2FA · 语法着色密码（Obsidian Dark）

![局域网工作台 - 账号详情、联动实时 2FA、语法着色密码与 SAS 指纹已验证状态](docs/screenshots/workbench-accounts-dark.png)

### v2 配对安全指纹（X25519 + HKDF-SHA256 + 手机人工审批）

![局域网工作台 - X25519 握手与 8 位 SAS 安全指纹人工确认等待屏](docs/screenshots/workbench-sas-pairing.png)

### AI 多 Key 代码工作室（`.env` / `export` / `cURL`）

![局域网工作台 - AI 多 Key 配置与代码片段工作室](docs/screenshots/workbench-ai-studio.png)

<details>
<summary><b>展开查看 2FA 实时看板与 Ivory Light 浅色主题</b></summary>

#### 2FA 实时动态码看板
![局域网工作台 - 2FA 实时动态码看板](docs/screenshots/workbench-totp-board.png)

#### Ivory Light 浅色主题
![局域网工作台 - Ivory Light 浅色主题](docs/screenshots/workbench-light.png)

</details>

---

## 核心特性

| 模块 | 核心能力 |
|---|---|
| **四域加密金库** | **账号**（自定义敏感字段、最近 10 次密码历史）、**AI 配置**（多 Key、模型绑定、`.env`/`export`/`cURL` 生成、六类端点连通性测试）、**提示词**（常规/生图/自定义、`{{var}}` 填空、最多 4 张加密参考图）、**2FA / TOTP**（RFC 6238、CameraX + ZXing 纯离线扫码、导出标准 `otpauth://` 二维码、恢复码逐条核销） |
| **系统自动填充 + 证书钉扎** | 支持 Android 11+ 键盘内联建议、跨窗口域名隔离与无明文草稿交接；`BrowserSignatureVerifier` 实检 APK 签名证书 SHA-256——**14 款主流浏览器官方指纹钉扎** + **11 款 OEM 系统签名校验** + **自定义浏览器 TOFU 首次锁定** |
| **状态栏速填 + 零明文接力** | 专治屏蔽 Autofill 的国产 App：下拉状态栏点「密盒速填」弹出 `FLAG_SECURE` 浮层，选中后通知栏接力复制——`PendingIntent` 仅带 128-bit 一次性随机 token，密码永不离开进程内存 |
| **局域网工作台 v2** | 纯 JS 实现 **RFC 7748 X25519 + RFC 5869 HKDF-SHA256 + PBKDF2（50,000 次）+ ChaCha20 + HMAC-SHA256**；8 位 SAS 安全指纹手机端人工确认后放行；支持账号/AI/提示词加密「推送到手机」 |
| **全局拼音搜索 & 密码体检** | 跨四域聚合检索，内置纯 JDK 离线拼音首字母（`zfb` → 支付宝）与英文驼峰缩写（`gh` → GitHub）；本地熵值体检标出弱密码、空密码与复用组 |
| **加密备份 & 精简模式** | `.boxkey` 单文件备份（PBKDF2 600,000 次 + AES-256-GCM），支持手动导入/合并、Chrome/Edge/Bitwarden CSV 离线导入、可选 7 天自动备份至自建服务器；新增**精简备份开关**跳过提示词参考图以控制体积在 32 MiB 上限内 |
| **中英双语** | Android 端内置 `跟随系统 / 简体中文 / English` 热切换（`LocaleHelper` + 595 对中英词条，单元测试强一致校验）；局域网工作台支持顶部 `中 / EN` 一键切换 |

---

## 安全架构

```mermaid
flowchart LR
    MP["主密码 ≥ 8 位"] -->|"PBKDF2-HMAC-SHA256<br/>600,000 次 + 16B 盐"| KEK["KEK · 256-bit"]
    MP -->|"PBKDF2 600,000 次"| BK[".boxkey 加密备份<br/>AES-256-GCM"]
    KS["Android Keystore<br/>强生物识别门控"] --> KWK["硬件包裹密钥"]
    KEK -->|"AES-256-GCM"| C1["DEK 密文 A"]
    KWK -->|"AES-256-GCM"| C2["DEK 密文 B"]
    C1 --> DEK["32B 随机 DEK"]
    C2 --> DEK
    DEK --> DB[("boxkey.db<br/>SQLCipher AES-256")]
    DB --> APP["Compose 四域界面<br/>自动填充 · 速填磁贴"]
    DB --> LAN["局域网工作台 v2<br/>X25519 + HKDF-SHA256<br/>ChaCha20 + SAS 审批"]
```

| 防护层 | 实现参数与机制 |
|---|---|
| **整库加密** | SQLCipher `4.6.1`（AES-256 + 页级 HMAC），32 字节随机 DEK 双重包裹（主密码 KEK + Android Keystore 硬件密钥），用完 `fill(0)` 擦除 |
| **锁屏与防爆破** | 生物识别强制每次 `CryptoObject` 强认证且指纹变更即失效；主密码连续错误采用单调时钟渐进式节流，杀进程无效、不做删库 |
| **屏幕与剪贴板** | 默认首帧前启用 `FLAG_SECURE` + `filterTouchesWhenObscured` 防点击劫持；Android 13+ 复制标记 `EXTRA_IS_SENSITIVE`，可选 30/60 秒比对摘要后清空 |
| **局域网 v2 协议** | X25519 临时密钥交换消除被动抓包离线爆破 6 位 PIN；AAD 绑定路径+令牌防重放；8 位 SAS 指纹需手机端人工点选「确认授权」 |
| **系统隔离与供应链** | `allowBackup="false"` 全量排除云备份与换机直传；公网强制 HTTPS 且拒信用户自装 CA；零 GMS/Firebase/分析 SDK，`dependenciesInfo` 关闭便于 F-Droid 审计 |

完整密码学参数表、浏览器 4 级核验真值表、威胁模型与漏洞披露流程见 **[`SECURITY.md`](SECURITY.md)**；架构决策记录见 [`docs/adr/README.md`](docs/adr/README.md)。

---

## 安装与从源码构建

### 1. 直接安装签名 APK

前往 [**GitHub Releases**](https://github.com/anakin23331/BoxKey/releases/latest) 下载 `BoxKey-v0.21.1.apk` 与同目录的 `SHA256SUMS.txt`，安装前校验哈希：

```bash
sha256sum -c SHA256SUMS.txt
```

> 最低要求 **Android 10（API 29）**，目标 **Android 16（API 36）**，支持 `arm64-v8a` / `armeabi-v7a`。

### 2. 从源码构建与验证

环境要求：**JDK 17**、**Android SDK Platform 36**（仓库自带 Gradle 8.13 Wrapper，无需本机安装）。

```bash
git clone https://github.com/anakin23331/BoxKey.git
cd BoxKey

# 运行全部 26 个 JVM 测试套件（555 个单测，无需设备）
./gradlew :app:testDebugUnitTest

# 校验 6 个局域网纯 JS 模块语法、零 innerHTML 与 X25519/HKDF/ChaCha20 RFC 向量
for f in app/src/main/assets/lan/*.js; do node --check "$f"; done
node tools/verify-lan-crypto.mjs

# 发布级 Lint 与构建（Debug 带 .debug 后缀，可与正式版同机共存）
./gradlew :app:lintVitalRelease :app:assembleDebug :app:assembleRelease
```

Release 签名可通过根目录 `keystore.properties`（参考 `keystore.properties.example`）或环境变量 `BOXKEY_KEYSTORE_PATH` / `BOXKEY_STORE_PASSWORD` / `BOXKEY_KEY_ALIAS` / `BOXKEY_KEY_PASSWORD` 注入；未配置时自动产出 unsigned APK。

### 3. 可选：自建自动备份接收端

仓库内置零第三方依赖的 Python 参考实现 [`server/backup-receiver/`](server/backup-receiver/README.md)：仅监听 `127.0.0.1`、目录 `0700` / 文件 `0600`、`.part` 原子落盘、JSONL 审计日志。建议前置 Caddy / Nginx 提供公网 HTTPS 反代，手机端仅上传已加密的 `.boxkey` 密文。

---

## 已知局限与使用权衡

> [!IMPORTANT]
> 本项目坚持**公开真实边界**，不以营销话术掩盖架构取舍。托付核心生产凭据前请先确认以下五点：

| 项 | 现状与使用建议 |
|---|---|
| **第三方审计状态** | 单人维护的年轻开源项目，**尚未经过独立第三方安全审计**。请审阅 [`SECURITY.md`](SECURITY.md) 或自行核对源码并构建验证。 |
| **局域网主动 MITM 边界** | v2 的 X25519 + SAS 彻底关闭了「被动抓包离线爆破 PIN」，但页面 HTML/JS 仍经明文 HTTP 下发（无 CA 证书），**不防公共 Wi-Fi 上的主动中间人篡改 JS**。**严禁在公共/共享 Wi-Fi 开启局域网工作台**。 |
| **自动备份与生物识别取舍** | 7 天自动备份需用主密码派生的 KEK 加密（不把主密码或备份密钥落盘），因此仅在**主密码解锁**时静默触发；日常纯指纹解锁的用户在首页看到逾期提示时，点设置内「立即备份并上传」补一次即可。 |
| **提示词参考图体积** | 参考图经压缩后作为 BLOB 存入 SQLCipher 库，图片较多时备份体积会增长；可在设置页开启「**精简备份（不含提示词图片）**」确保备份落在 32 MiB 上限内。 |
| **单机路线与英文覆盖** | 刻意不做云同步、iOS 或原生桌面端（电脑临时使用请走局域网工作台）；Android 端全部核心主流程（建库、锁屏、首页、设置与弹窗、局域网工作台、体检、回收站、自动填充、速填）已完整支持中英双语（595 对词条），二级条目详情/编辑页与少数 ViewModel 提示仍保留中文，将在后续版本继续收口。 |

---

## 许可证与相关文档

本项目基于 **[MIT License](LICENSE)** 开源，第三方依赖许可证清单见 [`THIRD_PARTY_LICENSES.md`](THIRD_PARTY_LICENSES.md)。

- [`SECURITY.md`](SECURITY.md) — 完整密码学参数、浏览器 4 级核验、威胁模型与漏洞披露流程
- [`CHANGELOG.md`](CHANGELOG.md) — 完整版本变更日志
- [`CONTRIBUTING.md`](CONTRIBUTING.md) — 贡献指南与提交流程
- [`docs/adr/README.md`](docs/adr/README.md) — 架构决策记录（ADR-001 ~ ADR-008）
