# 密盒 BoxKey

**A pure-offline, zero-tracker encrypted vault for Android — accounts, AI configs, prompts and TOTP in one SQLCipher box, plus a LAN-only encrypted desktop workbench.**

[简体中文](README.md) · [English](README_EN.md)

[![GitHub Release](https://img.shields.io/github/v/release/anakin23331/BoxKey?label=Download%20APK&color=238636)](https://github.com/anakin23331/BoxKey/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-3DA639.svg)](LICENSE)
[![Platform: Android 10+](https://img.shields.io/badge/Android-10%2B%20%C2%B7%20targetSdk%2036-3DDC84.svg)](https://developer.android.com/about/versions)
[![Kotlin 2.2.20](https://img.shields.io/badge/Kotlin-2.2.20-7F52FF.svg)](https://kotlinlang.org/)
[![Compose Material 3](https://img.shields.io/badge/UI-Jetpack%20Compose%20M3-4285F4.svg)](https://developer.android.com/jetpack/compose)
[![Pure Offline](https://img.shields.io/badge/Network-Pure%20Offline-1F6FEB.svg)](#安全架构)
[![Version](https://img.shields.io/badge/version-0.21.0-8957E5.svg)](CHANGELOG.md)

> 没有云端、没有账号、没有遥测。你的密码只属于你手里那台设备。
>
> 密盒是一个**离线优先**的 Android 加密保险箱：账号密码、AI 平台配置、提示词与 2FA 动态码全部落在同一个 SQLCipher 加密库中。没有账号体系、没有云同步、没有 Google Play Services，也没有任何埋点或广告 SDK。
>
> 默认状态下它不发起任何外部请求。只有两处需要联网，且都由你主动触发：**AI 端点连通性测试**，以及可选的**加密**备份上传到你自己的服务器。

> [!IMPORTANT]
> **本项目由一个维护者开发，尚未经过独立的第三方安全审计。** 局域网工作台使用明文 HTTP 下发页面（无 CA 证书），**只允许在受信任的家庭 / 私有 Wi-Fi 使用，绝不可用于公共或共享 Wi-Fi**。细节见 [已知局限与使用权衡](#已知局限与使用权衡) 与 [`SECURITY.md`](SECURITY.md)。

---

## 简介与亮点

密盒（BoxKey）是一个单机、离线优先的 Android 原生应用，把日常散落在备忘录、聊天记录和浏览器里的凭据收进一个**加密边界清晰、可审计**的本地金库。

它解决的不是"再多一个密码管理器"，而是几个具体而琐碎的痛点：

- **四类数据、一个加密库**：账号、AI API 配置、提示词、2FA/TOTP 不再分散在四个 App 里。
- **自动填充拦住不友好的表单**：系统 Autofill + 键盘内联建议 + **APK 签名证书钉扎**的浏览器校验，把"切 App 复制粘贴"压缩成一次点选。
- **国产 App 屏蔽自动填充时的兜底**：下拉状态栏点一下「密盒速填」，半透明浮层里选条目，凭据经**不含任何明文**的通知接力写入剪贴板。
- **手机上打长密码很痛苦**：同一 Wi-Fi 下用电脑浏览器打开「局域网工作台」，在物理键盘上查看、复制、推送，全程 **X25519 + HKDF + ChaCha20** 应用层端到端加密，并需在手机上核对指纹后手动授权。
- **中文检索要顺手**：全局聚合搜索支持中文全拼/首字母（`zfb` → 支付宝，`txy` → 腾讯云）与英文驼峰缩写（`ds` → DeepSeek，`gh` → GitHub）。
- **中英双语**：局域网工作台支持 `中 / EN` 即时切换，仓库文档双语。Android 侧已落地 `LocaleHelper` + 英文默认资源（`res/values/strings*.xml`）与简体中文覆盖（`res/values-zh/strings*.xml`，共 **595** 对词条），设置页提供 `跟随系统 / 简体中文 / English` 并即时重建界面，已完整覆盖**建库向导、锁屏、主界面（顶栏/底栏/搜索/筛选/批量操作）、设置与全部弹窗、局域网工作台（手机端）、密码体检、回收站、系统自动填充与状态栏速填浮层**；仅部分二级详情/编辑页与 ViewModel 动态提示尚待后续补齐，见[已知局限](#6-android-界面英文覆盖范围)。

当前版本 **v0.21.0**（`versionCode = 24`），Room 数据库 Schema **v10**，最低支持 **Android 10（API 29）**，目标 **Android 16（API 36）**。

| 项目 | 取值 |
|---|---|
| 应用名 | 密盒 BoxKey |
| 版本 | `v0.21.0` / `versionCode = 24` |
| 数据库 | Room Schema `v10`，SQLCipher AES-256 加密的 `boxkey.db` |
| 平台 | Android 原生，`minSdk = 29` / `targetSdk = 36` |
| ABI | `arm64-v8a`、`armeabi-v7a` |
| 许可证 | MIT（见 [`LICENSE`](LICENSE) 与 [`THIRD_PARTY_LICENSES.md`](THIRD_PARTY_LICENSES.md)） |
| 下载 | [GitHub Releases](https://github.com/anakin23331/BoxKey/releases/latest)（签名 APK + `SHA256SUMS.txt`） |

### 技术栈

| 层 | 选型 |
|---|---|
| 语言 / UI | Kotlin `2.2.20`，Jetpack Compose BOM `2024.12.01`（Material 3），单 Activity + Navigation Compose |
| 存储 | Room `2.7.1`，运行在 SQLCipher for Android `4.6.1` 加密的 SQLite 之上 |
| 系统能力 | AndroidX Biometric `1.1.0`、AndroidX Autofill `1.1.0`、CameraX `1.4.2` |
| 网络 / 编解码 | OkHttp `4.12.0`（仅连通性测试与备份上传）、ZXing Core `3.5.3`（纯离线二维码） |
| 架构 | MVVM + StateFlow，Repository 模式，**手动依赖注入**（`AppContainer`，不引 Hilt） |
| 构建 | Gradle `8.13`（Wrapper）、AGP `8.13.0`、KSP `2.2.20-2.0.2`、版本目录 `gradle/libs.versions.toml` |

---

## 界面预览

「局域网工作台」在 v0.21.0 进一步拆分为 6 个聚焦的前端模块：手机开启服务后，电脑浏览器访问同一 Wi-Fi 下的地址并输入手机屏幕上的 6 位配对码，**再在手机上核对 8 位安全指纹并点「确认授权」**，才能进入三栏工作台。界面资源全部由手机本地提供，**零 CDN、零外链、严格 CSP、零 `innerHTML`**。

### 账号 · 联动实时 2FA · 恢复码（Obsidian Dark）

![局域网工作台 - 账号、联动实时 2FA 与恢复码，深色主题](docs/screenshots/workbench-accounts-dark.png)

### AI 配置 · 多 Key · 代码工作室

![局域网工作台 - AI 配置多 Key 与代码片段工作室](docs/screenshots/workbench-ai-studio.png)

### 2FA 实时动态码看板

![局域网工作台 - 2FA 实时动态码看板](docs/screenshots/workbench-totp-board.png)

### Ivory Light 浅色主题

![局域网工作台 - Ivory Light 浅色主题](docs/screenshots/workbench-light.png)

---

## 核心特性一览

### 1. 四域加密金库

| 域 | 能力 |
|---|---|
| **账号** | 名称、用户名、密码、邮箱、手机号、网址、备注、分组、标签、置顶；自定义字段可标记敏感并在列表/详情默认打码；密码历史保留最近 **10** 次修订 |
| **AI 配置** | 一个平台多条 Key（可命名标注用途），每条 Key 绑定多个模型 ID；一键生成 `.env` / `export` / `cURL` 片段；OpenAI、Anthropic、Gemini 共六种端点的连通性测试（列表类端点只验 Key 不耗额度，生成类端点消耗极少额度） |
| **提示词** | 常规（多条命名提示词）、生图（正面/负面 + 参考图）、自定义（任意字段 + 参考图）；参考图最多 4 张，压缩后以 BLOB 存入加密库 |
| **2FA / TOTP** | RFC 6238（SHA-1/256/512，6/8 位，默认 30 秒）；CameraX + ZXing **纯离线**扫码与相册识图；手动录入；导出标准 `otpauth://` 二维码供迁移（与 Google Authenticator / 1Password / Aegis / iOS 密码兼容）；备用恢复码支持逐条标记已用与批量粘贴导入 |

四域共用分组、置顶、回收站（软删除保留 30 天）与全局聚合搜索；账号 / AI 配置 / 提示词三类还支持多标签。

### 2. 系统自动填充 + 键盘内联建议（Android 11+）

运行时用 `PackageManager.GET_SIGNING_CERTIFICATES` 读取真实 APK 签名证书，输出四个核验等级（`VerificationTier`）：

| 等级 | 覆盖对象 | 说明 |
|---|---|---|
| `CERT_PINNED` | **14 个内置主流第三方浏览器** | 全部活跃签名者必须命中官方 APK 签名证书 SHA-256；包名相同但签名不同的侧载 APK 一律拒绝 |
| `SYSTEM_APP` | **11 个 OEM 预装浏览器** | 必须已安装且携带 `FLAG_SYSTEM` / `FLAG_UPDATED_SYSTEM_APP` |
| `TOFU_PINNED` | **用户自行添加的浏览器** | 添加时要求已安装，并锁定其单个签名指纹；卸载后恶意重装同样被拒 |
| `INTENT_ONLY` | 未钉扎的区域 / 多通道内置浏览器 | **明确披露的弱等级**：只证明「已安装 + 有签名 + 真能浏览 https」，不证明是官方那份。要求更高请用 `CERT_PINNED` 浏览器 |

- **分屏 / 多窗口隔离**：只认**选中的字段所属 window** 的域名，绝不跨窗口回退，避免 Window 0 的 `github.com` 污染 Window 1 的原生表单。
- **键盘内联建议**：Android 11+ 在输入法候选区直接出现密盒条目；2FA 芯片的 `contentDescription` 只写"填充验证码"，**绝不包含实时动态码**；OEM 输入法异常时静默回退到传统下拉菜单。
- **选中即智能绑定**：填充后可把当前站点/包名与条目关联；未知登录表单可选弹出保存提示。
- 密码永不进入下拉项副标题，避免旁人一眼看到；保存草稿经一次性 token 交接，明文不进 `PendingIntent` extras。

### 3. 状态栏速填磁贴 + 零明文接力通知

面向屏蔽 Android Autofill 的国产/受限 App：

- 下拉状态栏点击「**密盒速填**」，弹出半透明底部浮层，完整遵循锁屏与重锁策略，默认 `FLAG_SECURE`。
- 选好条目后，通知栏出现一条**静音、低优先级、`VISIBILITY_SECRET`** 的接力通知；标题只放截断的条目名，正文只放动作状态。
- 通知按钮的 `PendingIntent` 里**只有一个 128-bit 随机 token**。用户名、密码、2FA 密钥、动态码全部留在进程内存的 `RelayCopyStore` 中，接收器凭 token 现取现用。
- 会话默认 **3 分钟**过期，同一时刻只允许一条；金库重锁时无条件清空。

### 4. 局域网加密桌面工作台（「局域网工作台」v2）

手机内置一个**仅监听私网 IPv4** 的 HTTP 服务，电脑浏览器打开即可获得完整的桌面体验：

- **v2 混合密钥协商**：手机端每次开服 / 轮换配对码都生成临时 **RFC 7748 X25519** 密钥对，浏览器每次配对也生成自己的临时密钥对；`pinKey = PBKDF2-HMAC-SHA256(PIN, salt, 50,000, 32)` 与 X25519 共享秘密拼成 `ikm`，经 **RFC 5869 HKDF-SHA256** 派生 `encKey` + `macKey` + **8 字符安全指纹（`XXXX-XXXX`）**；低阶点的全零共享秘密被 `isAllZero` 拒绝。
- **手机端人工授权门**：`/api/pair` 成功后会话处于 `pending`，浏览器轮询 `/api/status` 显示指纹，手机同时显示客户端 IP + 指纹（`拒绝` / `确认授权`）；在用户点确认之前，`/api/vault`、`/api/totp`、`/api/push` 一律返回 `403 PENDING_APPROVAL`。
- **v2 消除了什么**：被动抓包 + 离线 GPU 爆破 6 位 PIN（`10^6` 空间）这条路径被彻底关闭——共享秘密进入 `ikm` 后，不破 Curve25519 CDH 就拿不到会话密钥。
- **明确披露的残余边界**：页面经明文 `http://192.168.x.x` 下发且**无 CA 证书**，主动同网段 MITM 可以在 X25519 之前篡改 JS 或伪造指纹显示。**因此局域网工作台严格限定在受信任的家庭 / 私有 Wi-Fi 使用，绝不可用于公共 / 共享 Wi-Fi。** 详见 [`SECURITY.md`](SECURITY.md) 的「LAN Workbench v2 威胁模型」一节。
- **配对与失效**：6 位配对码，**5 次错误即锁定**；服务默认 **10 分钟**自动过期（可续期，单次上限 30 分钟）；刷新配对码或停服会擦除 X25519 私钥与会话密钥，并让已配对浏览器立即失效。
- **模块化前端**：`assets/lan/` 拆成 6 个聚焦模块（`crypto.js`、`i18n.js`、`ui-core.js`、`render-detail.js`、`render-boards.js`、`app.js`，分别负责密码学 / 文案 / DOM 基元 / 详情 / 侧栏与看板 / 配对与启动，各约 16–33 KB），Obsidian Dark / Ivory Light 双主题，零 CDN、严格 CSP、**零 `innerHTML`**、`textContent` 构建全部 DOM，内置 **`中 / EN`** 即时切换（持久化到 `localStorage`）。
- **账号详情联动实时 2FA**、语法着色式密码揭示与 Large Type 大字号弹窗、恢复码逐行复制、AI 代码工作室、提示词 `{{variable}}` 变量填充、独立 2FA 实时看板、加密「推送到手机」工作室。
- 首页顶栏常驻一键「**工作台**」入口，运行态显示"运行中"。

### 5. 全局聚合搜索 + 离线拼音首字母

一次输入，跨账号 / AI 配置 / 提示词 / 2FA 四域即时匹配：

- 中文全拼与首字母：`zfb` → 支付宝，`txy` → 腾讯云；
- 英文驼峰缩写：`ds` → DeepSeek，`gh` → GitHub；
- 纯 JDK 实现（GB2312 一级字表 + 高频字补丁表），无第三方拼音库、无网络请求、毫秒级打分。

### 6. 本地安全体检 + 离线导入导出

- **密码体检**：离线熵值评估，找出弱密码、重复使用与空密码，给出健康分；不上传任何指纹或明文。
- **CSV 导入**：Chrome / Edge、Bitwarden 与通用表头，手写 RFC 4180 解析器（BOM、CRLF、引号内换行、`""` 转义）。
- **加密备份**：单文件 `.boxkey`，PBKDF2-HMAC-SHA256 **600,000** 次迭代 + AES-256-GCM，文件自成体系，换机只依赖主密码。
- **Lean Backup 精简备份**：设置页开关 `backupExcludeImages`，并显示 `BackupManager.estimatePromptImageBytes()` 估算的参考图体积。开启后**手动导出与 7 天自动备份同时跳过提示词参考图 BLOB**，载荷写入 `"imagesOmitted": true`，让备份稳稳落在 **32 MiB** 上传 / 导入上限之内。
- **可选自动备份**：每 **7 天**一次，在**下一次主密码解锁成功时**执行，并可上传到自建 HTTPS 接收端点（见[自建自动备份服务端](#自建自动备份服务端)）。纯生物识别解锁拿不到 KEK，不会执行——此时设置页会提示到期，点「立即备份并上传」即可补一次。

### 7. 双语界面（如实说明覆盖范围）+ 模块化代码库

- **局域网工作台：已完整双语**。右上角 `中 / EN` 即时切换，无需刷新，选择持久化在 `localStorage`；`i18n.js` 内含全部文案字典，`tools/verify-lan-crypto.mjs` 会断言关键 key 存在。
- **仓库文档：已双语**。[`README.md`](README.md) 与 [`README_EN.md`](README_EN.md) 互为对照，语言切换器置于标题下方。
- **Android App 界面**：`LocaleHelper` 已接入各 Activity / Service 的 `attachBaseContext`，设置页 `跟随系统 / 简体中文 / English` 会持久化并重建界面；资源侧英文为默认（`res/values/strings*.xml`）、简体中文在 `res/values-zh/strings*.xml`（共 **595** 对词条），键集合、去重与占位符由 `LocaleHelperTest` 强一致校验。**全部主流程页面（建库 / 锁屏 / 首页 / 设置与全部弹窗 / 局域网工作台 / 密码体检 / 回收站 / 系统自动填充 / 状态栏速填）均已双语化**，仅二级条目详情/编辑页与少数 ViewModel 动态提示仍为内联中文，见[已知局限](#6-android-界面英文覆盖范围)。
- **模块化重构**：v0.21.0 把 6 个超大文件（`assets/lan/app.js`、`HomeScreen.kt`、`SettingsScreen.kt`、`AutofillAuthActivity.kt`、`TotpEditScreen.kt`、`QuickFillActivity.kt`）拆成内聚的子模块（每个约 12–48 KB），降低维护与社区评审成本。

---

## 安全架构

```mermaid
flowchart LR
    MP["主密码<br/>≥ 8 位"] -->|"PBKDF2-HMAC-SHA256<br/>600,000 次 + 16 B 盐"| KEK["KEK · 256-bit"]
    MP -->|"PBKDF2 600,000 次<br/>手动导出用新鲜盐"| BK[".boxkey 备份<br/>AES-256-GCM"]
    KS["Android Keystore<br/>AES-256-GCM"] --> KWK["硬件 KEK<br/>每次操作强认证"]
    KEK -->|"包裹"| C1["DEK 密文 A"]
    KWK -->|"包裹"| C2["DEK 密文 B"]
    C1 --> DEK["DEK · 32 B 随机"]
    C2 --> DEK
    DEK --> DB[("boxkey.db<br/>SQLCipher AES-256")]
    DB --> APP["Compose 四域界面<br/>自动填充 · 速填磁贴"]
    DB --> LAN["局域网工作台 v2<br/>X25519 + HKDF-SHA256<br/>ChaCha20 + HMAC-SHA256"]
```

关键设计：

| 层 | 实现 |
|---|---|
| 数据库 | SQLCipher AES-256 加密的 SQLite（`boxkey.db`），Room 运行其上 |
| DEK | 首次建库由 `SecureRandom` 生成的 32 字节随机密钥，**双重包裹** |
| 主密码路径 | PBKDF2-HMAC-SHA256（600,000 次 + 16 字节盐）派生 KEK，AES-256-GCM 包裹 DEK |
| 硬件路径 | Android Keystore 内不可导出的 AES-256-GCM 密钥（由设备安全硬件承载，具体实现取决于 OEM），`setUserAuthenticationRequired(true)`，生物识别录入变更即失效 |
| 内存卫生 | DEK/KEK 用完 `fill(0)`；X25519 私钥、`pinKey`/`ikm`/`prk`/`okm` 与 SAS 字节用完即擦；剪贴板只保留 SHA-256 摘要做比对；重锁即清除会话密钥、接力 token 与明文草稿 |
| 屏幕与剪贴板 | 默认 `FLAG_SECURE`；Android 13+ 复制标记 `EXTRA_IS_SENSITIVE`；可选 30/60 秒自动清空，且只在内容仍是本次写入时才清 |
| 暴力破解 | 主密码连续错误采用渐进式节流，基于单调时钟 `SystemClock.elapsedRealtime()`，杀进程无法绕过；**无数据销毁机制** |
| 系统备份 | `allowBackup="false"`，`backup_rules.xml` / `data_extraction_rules.xml` 全量排除，禁止云备份与换机直传 |
| 网络 | `network_security_config.xml` 只信任系统预置 CA（用户安装的抓包 CA 不生效）；Manifest 不声明 `android:usesCleartextTraffic`，明文套接字通道仅为兼容自建局域网服务而保留，真正的边界由代码在请求前硬拦截——公网必须 HTTPS，仅本机与 RFC 1918 私网允许 `http://`，且不跟随 3xx 重定向 |
| 局域网密钥协商 | 手机与浏览器各自的**临时 X25519** 密钥对 → 共享秘密（全零则拒绝）→ 与 `PBKDF2(PIN, salt, 50,000)` 拼接为 `ikm` → HKDF-SHA256 派生 68 字节 → `encKey`/`macKey`/SAS 指纹；配对后**必须手机端人工授权**才放行业务接口 |
| 自动填充来源信任 | APK 签名证书 SHA-256 钉扎（`CERT_PINNED` / `SYSTEM_APP` / `TOFU_PINNED`），未钉扎者降级为 `INTENT_ONLY` |
| 供应链 | 零 Google Play Services、零 Firebase、零 MLKit、零分析/广告 SDK；`dependenciesInfo` 关闭，利于 F-Droid 与可复现构建审计 |

完整威胁模型、密码学参数表与披露流程见 **[`SECURITY.md`](SECURITY.md)**；架构取舍见 [`docs/adr/README.md`](docs/adr/README.md)。

---

## 从源码构建与签名

### 环境要求

| 依赖 | 版本 |
|---|---|
| JDK | **17**（`sourceCompatibility` / `targetCompatibility` / `jvmTarget` 均为 17） |
| Android SDK | **Platform 36**（`compileSdk = 36`、`targetSdk = 36`） |
| Gradle | 仓库自带 Wrapper **8.13**，无需本机安装 |
| AGP / Kotlin / KSP | `8.13.0` / `2.2.20` / `2.2.20-2.0.2` |

Android Studio 打开仓库根目录即可；也可只用命令行。首次构建前在 `local.properties`（已 gitignore）写入 SDK 路径：

```properties
sdk.dir=C\:\\Android\\Sdk
```

### 克隆与构建

```bash
git clone https://github.com/anakin23331/BoxKey.git
cd BoxKey

# Debug
./gradlew :app:assembleDebug
# Windows: gradlew.bat :app:assembleDebug

# Release（未配置签名时产出 unsigned APK）
./gradlew :app:assembleRelease
```

产物位置：

- Debug：`app/build/outputs/apk/debug/app-debug.apk`
- Release：`app/build/outputs/apk/release/app-release.apk`（未签名时为 `app-release-unsigned.apk`）

> Debug 构建的 `applicationId` 带 **`.debug`** 后缀（`com.boxkey.vault.debug`），应用名显示为「密盒 Debug」，自动填充服务与速填磁贴的展示名同样带 Debug 标识。因此 **Debug 与正式 Release 可以在同一台手机上共存**，互不覆盖、互不共享数据。

### Release 签名

两种等价方式，二选一：

**方式 A：`keystore.properties`（本地推荐）**

```bash
cp keystore.properties.example keystore.properties
```

```properties
storeFile=boxkey-release.jks
storePassword=CHANGE_ME_STORE_PASSWORD
keyAlias=boxkey
keyPassword=CHANGE_ME_KEY_PASSWORD
```

**方式 B：环境变量（CI 推荐）**

| 变量 | 含义 |
|---|---|
| `BOXKEY_KEYSTORE_PATH` | keystore 文件路径（相对仓库根目录或绝对路径） |
| `BOXKEY_STORE_PASSWORD` | keystore 密码 |
| `BOXKEY_KEY_ALIAS` | 密钥别名 |
| `BOXKEY_KEY_PASSWORD` | 密钥密码 |

四项齐备时 Gradle 自动装配 `release` 签名配置；任一缺失则**跳过签名**，仅产出 unsigned APK，构建不会失败。`keystore.properties`、`*.jks`、`*.keystore` 均已在 `.gitignore` 中，切勿提交。

Release 构建默认开启 `isMinifyEnabled = true` 与 `isShrinkResources = true`（R8 混淆 + 资源压缩）。发布前建议额外跑一次 `./gradlew :app:lintVitalRelease`；CI 与 Release 工作流都会执行该检查。

### 依赖与可复现性

- 依赖版本集中在 [`gradle/libs.versions.toml`](gradle/libs.versions.toml)，构建脚本不写死版本号。
- 仅打包 `arm64-v8a` 与 `armeabi-v7a`，避免为桌面模拟器带入多余的 SQLCipher 原生库。
- `dependenciesInfo { includeInApk = false; includeInBundle = false }`：不写入 Google Play 专有依赖元数据，便于 F-Droid / IzzyOnDroid 收录与可复现构建比对。

---

## 自建自动备份服务端

自动备份的加密产物与手动导出**完全同构**（`.boxkey` v1 信封），因此服务端只需要"收文件"，不需要、也无法解密内容。

接口约定（详见 [`docs/adr/ADR-008-自动备份与服务器上传.md`](docs/adr/ADR-008-自动备份与服务器上传.md)）：

```http
POST https://backup.example.com/boxkey/upload
Authorization: Bearer <token>
X-BoxKey-Filename: boxkey-2026-12-01.boxkey
Content-Type: application/octet-stream

<AES-256-GCM 密文>
```

- 建议由 Nginx / Caddy 在 **443** 上终止 TLS，反代到仅监听 `127.0.0.1:8799` 的轻量接收服务；
- 接收端只接受 `{"format":"boxkey-backup"}` 信封，限制请求体大小（参考值 40 MiB，客户端本地兜底上限 32 MiB），文件名走白名单正则以拒绝路径穿越；
- 备份目录 `0700`、备份文件 `0600`，采用 `.part` 原子写后 `rename`，审计写 JSONL 日志；
- 服务端地址与 Bearer 令牌保存在**加密库内**（`backup_config` 表），不落明文 SharedPreferences；
- App 侧强制校验：公网地址必须 HTTPS，仅本机 / 私网 IP 允许 `http://`，且**不跟随 3xx 重定向**，避免令牌被带到外部主机。

服务端参考实现与部署说明见 [`server/backup-receiver/README.md`](server/backup-receiver/README.md)。若你的 fork 未包含该目录，可按上述接口约定自行实现——备份正文本身就是密文，服务端只要能鉴权、限流、原子落盘即可。

> 触发时机说明：周期为 7 天，基准是"上一次本地备份成功的时间"。到期后**只会在下一次主密码解锁成功时**执行，因为备份必须能用主密码在别的设备上解开，而在纯生物识别解锁的会话里拿不到 PBKDF2 派生的 KEK。失败不自动重试，设置页提供「重试上传」，文件已加密、无需重新加密。

> 体积说明：提示词参考图以压缩后的 JPEG BLOB 存进 SQLCipher，导出时会被 Base64 编进 `.boxkey`，因此是最容易把备份推过 32 MiB 的部分。若你的参考图较多，打开设置里的 **Lean Backup（精简备份）**；它会同时作用于手动导出与自动备份，并在载荷中写入 `"imagesOmitted": true`。设置页会用 `BackupManager.estimatePromptImageBytes()` 显示当前参考图总体积，便于你先做判断。

---

## 测试与验证

### JVM 单元测试

**26 个 JUnit 测试套件、555 个测试用例**，全部无需设备（无 Robolectric）。具体用例数随版本演进，请以 `./gradlew :app:testDebugUnitTest` 的实际输出为准：

```bash
./gradlew :app:testDebugUnitTest
```

覆盖范围包括：备份信封往返与畸形输入、7 天备份周期边界、局域网 **X25519 / HKDF-SHA256 / SAS 指纹** / ChaCha20 / HMAC / PBKDF2 与 RFC 向量、自动填充字段分类与来源信任、浏览器签名真值表（4 个 `VerificationTier` 等级）、PendingIntent 草稿存储、TOTP 全算法、恢复码编解码、拼音搜索、CSV 解析、密码体检、AI 片段生成、连通性错误归因、回收站策略、剪贴板接力会话，以及中英 `strings.xml` 的键集合与格式化占位符一致性（`LocaleHelperTest`）。

Windows 下若仓库路径含非 ASCII 字符（例如中文目录名），Gradle 的 `@argfile` 可能因代码页解码导致类路径失效，可用仓库自带脚本在纯 ASCII 路径建立 junction 后运行：

```powershell
pwsh -File tools/run-unit-tests.ps1
# 只跑某个套件
pwsh -File tools/run-unit-tests.ps1 --tests "*LanCryptoTest*"
```

### 局域网前端与密码学互操作验证

```bash
# 逐个语法检查全部 6 个模块（缺一个都会失败）
for f in app/src/main/assets/lan/*.js; do node --check "$f"; done

# 纯 JS 端 RFC 向量逐字节比对：X25519 / HKDF / SAS / ChaCha20 / HMAC / PBKDF2
node tools/verify-lan-crypto.mjs
```

`tools/verify-lan-crypto.mjs` 覆盖：

- 6 个模块均可解析，且**任何模块出现 `innerHTML` 即判失败**；
- FIPS 180-4 SHA-256、RFC 4231 HMAC-SHA256、RFC 8018 PBKDF2（含 64 字节双 block）；
- RFC 8439 ChaCha20 block 与 XOR、AAD 篡改 / 错误密钥必须被拒绝；
- **RFC 7748 §6.1 X25519 官方向量**与 §5.2 迭代向量、低阶点全零共享秘密被 `isAllZero` 捕获；
- **RFC 5869 HKDF-SHA256 用例 1–3**；
- Alice / Bob 双方 `deriveEcdhSessionKeys` 派生出一致的 `encKey` / `macKey` / SAS，SAS 匹配 `XXXX-XXXX` 且与手写流水线逐字节一致；错误 PIN 得到不同密钥与不同 SAS；
- `i18n.js` 的关键文案 key 存在。

### Lint 与 CI

```bash
./gradlew :app:lintVitalRelease
```

GitHub Actions 在每次 push / PR 到 `main` 时运行两个作业：

1. **LAN Workbench JS & Crypto Interop** —— 循环 `node --check` 全部 `app/src/main/assets/lan/*.js`，再跑 `tools/verify-lan-crypto.mjs` 的 RFC 向量校验；
2. **Unit Tests, Lint & Debug Build** —— `:app:testDebugUnitTest`、`:app:lintVitalRelease`、`:app:assembleDebug`，失败时上传测试报告。

打 `v*` 标签会触发 Release 工作流：先跑测试与 crypto 校验，再用 Secrets 中的 keystore 签名，输出 `BoxKey-<tag>.apk` 与 `SHA256SUMS.txt` 并发布到 GitHub Release。若未配置 keystore Secrets，则只上传 unsigned APK 作为 workflow artifact，不会发布 Release。

---

## 已知局限与使用权衡

这一节不是免责声明，而是把**设计上真实存在的边界**摆出来，方便你判断它是否适合你的威胁模型。如果你需要一份「什么都能防」的密码管理器，密盒不是；如果你需要一份**离线、可审计、边界说得清**的，它可能是。

### 1. 未经独立第三方安全审计

这是**单人维护的年轻开源项目**，到目前为止**没有经过任何独立第三方安全审计**。现有的安全论证由这几部分组成：可逐行核对的源码、26 个 JVM 测试套件 / 555 个用例、面向局域网前端的 RFC 向量互操作脚本，以及本仓库文档里主动写明的边界。这些都不能替代专业审计。

- **在把关键生产凭据放进来之前**，请自行阅读 [`SECURITY.md`](SECURITY.md)、核对密码学参数，并优先从源码自行构建。
- Release 页面提供**签名 APK + `SHA256SUMS.txt`**（<https://github.com/anakin23331/BoxKey/releases/latest>），下载后请校验摘要；需要更强保证就自己构建并比对。

### 2. 自动备份只在主密码解锁时运行（生物识别的取舍）

7 天周期的自动备份**有意只在「主密码解锁成功」的那一刻执行**。原因很直接：备份文件必须能用主密码在**另一台设备**上解开，所以加密那一刻必须持有 PBKDF2 派生的 KEK；而纯生物识别解锁路径**在设计中从不接触主密码或 KEK**（Keystore 包裹的 DEK 是另一条独立的包裹路径）。

- 这样做的好处是：手机被盗后，服务器上的备份不会退化成「拿到这台手机就能解开」。
- 代价是：**长期只用生物识别解锁的用户，自动备份会一直处于「已到期」而不会自动发生**。设置页会显式提示到期，点「**立即备份并上传**」即可补一次（需要输入主密码）；上传失败后可用「重试上传」，因为文件已加密，无需重新加密。
- 这是取舍，不是 bug。如果你希望「插上电就自动备份」，那需要把备份密钥以设备可解的形式落盘——本项目**拒绝**这么做。

### 3. 提示词参考图会显著撑大备份（Lean Backup 是解药）

提示词的生图 / 自定义类型最多可挂 **4 张**参考图，压缩为 JPEG 后以 **BLOB 存进 SQLCipher**。导出时这些 BLOB 会被 Base64 编码进 `.boxkey`，体积约膨胀 1/3，是最容易把备份推过 **32 MiB** 上传 / 导入上限的部分。

- 设置页的 **Lean Backup（精简备份）** 开关会让**手动导出与自动备份同时跳过图片 BLOB**，并在载荷中写入 `"imagesOmitted": true`（旧导入器会忽略这个未知键，新导入器可据此提示）。
- 开关旁会显示 `BackupManager.estimatePromptImageBytes()` 统计的当前参考图总体积，统计口径与真正会写进备份的图片一致（不含软删除条目）。
- 精简备份**只跳过图片**，账号、AI 配置、提示词文本、2FA 密钥与恢复码全部照常备份。

### 4. 刻意单设备、Android 优先

密盒是**有意设计的单设备应用**：没有云端同步、没有多设备实时合并、没有 iOS / 桌面原生客户端，也没有跨端同步协议。原因见 [刻意不做清单](#刻意不做清单)——没有账号体系，也就没有「账号被接管」和「同步冲突丢数据」这两类攻击面与故障面。

- 换机路径是**主密码加密的 `.boxkey`**（覆盖导入或合并导入），不是云端漫游。
- 想在电脑上操作？用**局域网工作台**：它由手机自己提供页面，不是独立的第二客户端，且**只能在受信任的私有 Wi-Fi 上使用**。
- 如果你需要「手机 + 平板 + 电脑自动同步」，密盒不适合你。

### 5. 局域网工作台：只限受信任私有 Wi-Fi

v0.21.0 的 v2 握手（X25519 + HKDF + SAS + 手机端人工授权）**确实消除了**「被动抓包 + 离线 GPU 爆破 6 位 PIN」这条真实弱点。但页面与 JS 仍经**明文 `http://192.168.x.x`** 下发，**没有 CA 签名的 TLS 证书**：

- 一个**主动**的同网段攻击者（ARP 欺骗、恶意热点 / 强制门户、被入侵的路由器）可以在 X25519 运行之前篡改页面 / JS，或伪造被篡改标签页里的 SAS 显示。
- 因此 **局域网工作台严格限定在受信任的家庭 / 私有 Wi-Fi 使用，绝不要在公共 Wi-Fi、酒店 / 机场网络、共享办公网络或不熟悉的路由器后面开启。**
- 真正的修复需要给设备签发一张浏览器信任的证书（本地 CA / `mkcert` / 可信域名），那会牺牲「零配置」的定位。本项目选择**明确披露**这个取舍，而不用「端到端加密」的话术把它盖过去。
- 手机端 App 本身不依赖这条通道，关掉局域网工作台不影响任何本地功能。

### 6. Android 界面英文覆盖范围

`LocaleHelper` 已经落地：`MainActivity`、`AutofillAuthActivity`、`QuickFillActivity`、`QuickFillTileService` 与自动填充服务都在 `attachBaseContext` 里包了目标 Locale，设置页的 `跟随系统 / 简体中文 / English` 会持久化并即时重建界面。资源侧以**英文为默认**（`res/values/strings*.xml`），简体中文覆盖在 `res/values-zh/strings*.xml`（共 **595** 对词条），两侧文件集合、去重、键集合与格式化占位符由 `LocaleHelperTest` 做强一致校验。

目前全部核心主流程（建库向导、锁屏、主界面、设置页及全部弹窗/诊断面板、局域网工作台手机端、密码体检、回收站、系统自动填充与状态栏速填浮层）均已完整支持中英切换；部分二级条目详情/编辑页（`AccountDetail` / `AccountEdit` / `AiConfig*` / `Prompt*` / `TotpEdit`）与少数 ViewModel 动态提示文案仍保留内联中文，将在后续版本继续收口。局域网工作台的 `中 / EN` 切换与仓库双语文档已完整覆盖。

### 7. 其他需要知道的边界

- **主密码是唯一恢复路径**。忘记主密码且生物识别不可用时，数据在密码学上不可恢复；没有后门、没有恢复码、没有客服。
- **不做数据销毁**。主密码连续错误只做渐进式节流（基于单调时钟，杀进程无效），不会在 N 次后抹库。
- **已 root / 恶意 ROM / 注入框架 / 无障碍键盘记录器**不在防护范围内——它们能在应用进程内直接读到解密后的明文。
- **量子威胁**：静态数据靠对称加密 + KDF，但局域网 v2 使用 X25519（非抗量子），TLS 层同样使用常规公钥体系。

---

## 刻意不做清单

密盒的克制是设计的一部分。以下能力**明确不在范围内**，如需重启须先写新的 ADR 评估对加密架构的影响（见 [`docs/adr/ADR-006-功能范围-刻意不做清单.md`](docs/adr/ADR-006-功能范围-刻意不做清单.md)）：

| 不做 | 原因 |
|---|---|
| **云端账号 / 托管同步** | 不引入第三方服务与账号体系；备份正文始终是主密码加密的密文，最多上传到你自己的服务器 |
| **Passkey / FIDO2 / WebAuthn 凭据管理** | 与当前"静态凭据保险箱"的模型不同，属于有意的范围边界 |
| **遥测、崩溃上报、分析、广告** | 零追踪是产品前提，不是可配置项 |
| **在线泄露查询（HIBP 等）** | 任何联网查询都会打破离线心智；体检完全在本地做 |
| **独立的 Web / 桌面 / iOS 客户端** | 局域网工作台是手机自己提供的浏览器界面，不是独立的第二客户端；不维护跨端同步协议 |
| **图标伪装 / 隐身模式** | 无实际安全收益 |
| **主密码错误 N 次销毁数据** | 自用场景下误杀代价不可接受，只做渐进式节流 |

---

## 文档导航

| 文档 | 内容 |
|---|---|
| [`README_EN.md`](README_EN.md) | English README（英文版） |
| [`docs/adr/README.md`](docs/adr/README.md) | 架构决策记录索引（ADR-001 ~ ADR-008） |
| [`SECURITY.md`](SECURITY.md) | 安全策略、密码学原语表、威胁模型、漏洞披露流程 |
| [`CONTRIBUTING.md`](CONTRIBUTING.md) | 环境搭建、目录地图、测试与代码/安全约定、PR 清单 |
| [`CHANGELOG.md`](CHANGELOG.md) | 版本变更记录（Keep a Changelog） |
| [`THIRD_PARTY_LICENSES.md`](THIRD_PARTY_LICENSES.md) | 第三方开源组件与字体许可证 |
| [`docs/PRD.md`](docs/PRD.md) | 立项期产品需求文档（历史基线） |
| [`docs/glossary.md`](docs/glossary.md) | 术语表（金库、DEK、KEK、包裹、重锁等） |
| [`server/backup-receiver/README.md`](server/backup-receiver/README.md) | 自建自动备份接收端参考实现与部署 |

---

## License

本项目以 **MIT License** 发布，版权归 BoxKey Contributors 所有。你可以自由使用、修改、分发与商用，唯一要求是保留版权声明与许可声明。完整文本见 [`LICENSE`](LICENSE)。

第三方依赖、字体与测试库的许可证清单见 [`THIRD_PARTY_LICENSES.md`](THIRD_PARTY_LICENSES.md)。

> **安全提示**：密盒无法恢复被遗忘的主密码。请把主密码保存在你能长期掌控的地方，并定期导出 `.boxkey` 备份。主密码遗忘且生物识别不可用时，数据在密码学上不可恢复——这是设计使然，不是缺陷。
