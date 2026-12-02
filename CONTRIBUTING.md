# Contributing to BoxKey

感谢你愿意花时间改进密盒。这个项目是一个**离线优先、零追踪**的 Android 加密保险箱，所以贡献门槛里除了"能跑通"，还有一条同样重要的"不破坏安全边界"。

本文档会告诉你：怎么把环境跑起来、代码放在哪、提交前要跑什么、以及哪些约定是没有商量余地的。

> 第一次贡献？建议从带 `good first issue` 标签的问题入手，或在动手前先开一个 Issue 描述你的思路，避免大改后发现方向不一致。

---

## 行为准则

- 讨论对事不对人。评审意见针对代码与设计，不针对贡献者。
- **不要在 Issue / PR / 截图中粘贴真实凭据**（主密码、API Key、2FA 密钥、真实域名、备份文件）。需要举例时请用 `sk-xxxx`、`backup.example.com` 这类占位值。
- 安全漏洞**不要**走公开 Issue，请按 [`SECURITY.md`](SECURITY.md) 的私密渠道报告。

---

## 环境要求

| 依赖 | 版本 | 用途 |
|---|---|---|
| **JDK** | **17** | `compileOptions` / `jvmTarget` 均为 17；CI 使用 Temurin 17 |
| **Android SDK** | **Platform 36**（`compileSdk = 36`） | 需安装 Build-Tools 与 Platform 36 |
| **Node.js** | **20+**（CI 使用 22） | 仅用于局域网前端语法检查与纯 JS 密码学互操作验证 |
| **Gradle** | 仓库自带 Wrapper **8.13** | 无需本机安装，用 `./gradlew` / `gradlew.bat` 即可 |

构建工具链版本：AGP `8.13.0`、Kotlin `2.2.20`、KSP `2.2.20-2.0.2`。所有依赖版本集中在 [`gradle/libs.versions.toml`](gradle/libs.versions.toml)，**不要在 `build.gradle.kts` 里硬编码版本号**。

### 一次性初始化

```properties
# local.properties（已 gitignore，不要提交）
sdk.dir=C\:\\Android\\Sdk
```

```bash
git clone https://github.com/anakin23331/BoxKey.git
cd BoxKey

# 冒烟构建
./gradlew :app:assembleDebug
```

> **Windows 路径提示**：若仓库位于含非 ASCII 字符的路径（例如中文目录名），Gradle 的 `@argfile` 可能因代码页解码导致测试类路径失效，表现为 `ClassNotFoundException`。这不是代码缺陷，请改用 `tools/run-unit-tests.ps1`（它会在纯 ASCII 路径下建立 junction 后再调用 Gradle）。

---

## 项目目录地图

```text
BoxKey/
├── app/
│   ├── build.gradle.kts            # minSdk 29 / targetSdk 36，versionCode 23，ABI 过滤，签名装配
│   ├── proguard-rules.pro          # Release 混淆规则
│   ├── schemas/                    # Room Schema 导出基线（KSP 构建时生成，随表结构变更提交）
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml # 自动填充服务、速填磁贴、接力 receiver、包可见性
│       │   ├── assets/lan/         # ★ 局域网工作台前端（index.html / styles.css / app.js）
│       │   ├── java/com/boxkey/vault/
│       │   │   ├── BoxKeyApp.kt        # Application，持有 AppContainer
│       │   │   ├── MainActivity.kt     # 单 Activity 宿主，FLAG_SECURE 与快捷方式分发
│       │   │   ├── ai/                 # 连通性测试（6 端点）、.env/export/curl 片段生成
│       │   │   ├── autofill/           # 自动填充服务、来源匹配、浏览器签名校验、跨窗口隔离
│       │   │   ├── crypto/             # KDF/Wrap/Keystore、TOTP、密码生成与体检、恢复码编解码
│       │   │   ├── data/               # Repository、SettingsStore、Room 实体 / DAO / 迁移
│       │   │   ├── di/                 # 手动依赖注入：AppContainer（含重锁与剪贴板清理）
│       │   │   ├── lan/                # 局域网 HTTP 服务、ChaCha20/HMAC 内核、前端资源装配
│       │   │   ├── qr/                 # 纯 ZXing 解码与编码（不碰 android.*，可 JVM 直测）
│       │   │   ├── quickfill/          # 速填磁贴、半透明浮层、零明文接力通知与 token 存储
│       │   │   ├── ui/                 # Compose 界面：home / detail / edit / prompt / totp / lan …
│       │   │   ├── util/               # 拼音搜索、PromptTemplate、URL 工具、图片导出
│       │   │   └── vault/              # VaultManager、备份信封/管理/上传、CSV 导入、自动备份策略
│       │   └── res/                    # 主题、字体（Inter / JetBrains Mono）、图标、XML 安全配置
│       ├── debug/res/                  # Debug 专属覆盖：应用名、「密盒 Debug」、shortcuts 目标包名
│       └── test/java/com/boxkey/vault/ # 25 个 JUnit 套件 / 512 用例（纯 JVM，无 Robolectric）
├── docs/
│   ├── adr/                        # ADR-001 ~ ADR-008 + 索引
│   ├── screenshots/                # README 使用的局域网工作台截图
│   ├── PRD.md                      # 立项期需求基线（历史文档）
│   └── glossary.md                 # 术语表
├── server/backup-receiver/          # 自建 HTTPS 备份接收端参考实现（只监听回环）
├── tools/
│   ├── run-unit-tests.ps1          # Windows 非 ASCII 路径下的测试入口
│   └── verify-lan-crypto.mjs       # 纯 JS 密码学 RFC 向量 + AAD 篡改验证
├── .github/workflows/              # CI（测试/Lint/Debug 构建）与 Release（签名 + SHA256SUMS）
├── gradle/libs.versions.toml       # 版本目录（唯一依赖版本来源）
└── keystore.properties.example     # Release 签名模板（复制为 keystore.properties 后使用）
```

### 两个容易踩的目录

**`app/src/main/assets/lan/` —— 前端贡献者的主战场**

局域网工作台的前端以**标准文件形式**拆分存放（`index.html` / `styles.css` / `app.js`），便于 IDE 高亮、格式化与评审；运行时由 `lan/LanWebAssets.kt` 一次性读取并内联组装成单个自包含 HTML。三条必须保持的性质：

1. **零外链**：不许出现 CDN、外部字体、外部图标库、`<script src>` 远程地址；
2. **零 `innerHTML`**：全部 DOM 用 `document.createElement` + `textContent` 构建（`tools/verify-lan-crypto.mjs` 会硬性拦截回归）；
3. **保留模板占位符**：`/*{{BOXKEY_STYLES}}*/`、`/*{{BOXKEY_CONFIG}}*/`、`/*{{BOXKEY_SCRIPT}}*/` 由装配器替换，不要删除或改写。

**`app/schemas/` —— 数据库迁移的基线**

Room 通过 KSP 参数 `room.schemaLocation = app/schemas` 导出 Schema 基线。**任何表结构变更都必须同时提交新的 Schema JSON 与 `Migration`**，否则 Room 在升级路径上会因校验失败而拒绝打开数据库，用户数据会直接不可访问。

---

## 运行测试与检查

提交前请至少跑完这一组（与 CI 保持一致）：

```bash
# 1) JVM 单元测试（25 套件 / 512 用例，无需设备）
./gradlew :app:testDebugUnitTest

# 2) 发布级 Lint
./gradlew :app:lintVitalRelease

# 3) Debug 构建
./gradlew :app:assembleDebug
```

修改了 `app/src/main/assets/lan/` 时**额外必须**运行：

```bash
node --check app/src/main/assets/lan/app.js
node tools/verify-lan-crypto.mjs
```

Windows / PowerShell 环境可改用：

```powershell
pwsh -File tools\run-unit-tests.ps1
pwsh -File tools\run-unit-tests.ps1 --tests "*LanCryptoTest*"
```

### 单套件与单用例

```bash
./gradlew :app:testDebugUnitTest --tests "*LanCryptoTest*"
./gradlew :app:testDebugUnitTest --tests "*BackupEnvelopeTest*"
```

### 格式与静态检查

- Kotlin 代码风格：官方 `kotlin.code.style=official`（已写入 `gradle.properties`）。
- **零 Kotlin 编译警告**是可交付标准；新增 `@Suppress` 必须在注释里说明为什么这个警告不能真正消除（版本分支、平台 API 缺席等），而不是"先压下去"。
- 提交前请在 Android Studio 里对改动文件执行格式化（Kotlin 官方风格，4 空格缩进）。

### 什么样的测试值得写

本项目大量安全逻辑刻意做成**纯 JDK、不依赖 `android.*`**，因此可以直接在 JVM 单测里穷举真值表：

- `lan/LanCrypto.kt`、`vault/BackupEnvelope.kt`、`crypto/TotpGenerator.kt`、`qr/QrDecoder.kt`、`util/PinyinSearch.kt`、`vault/CsvImporter.kt`、`vault/AutoBackupPolicy.kt` 都属于这一类；
- 新增这类纯逻辑时，**必须同时提交单测**，覆盖边界值、畸形输入与安全拒绝路径；
- 涉及 `android.*` 的 UI 与系统集成不强求 Robolectric，但请把可判定的规则抽到纯函数里再测（`BrowserSignatureVerifier.evaluateBrowserLegitimacy`、`RelockPolicy`、`AssistStructureParser` 的窗口隔离都是这样做的）。

---

## 代码与安全约定

以下约定**没有例外**。违反其中任何一条的 PR 会被要求修改，即使功能本身可用。

### 1. 前端绝不使用 `innerHTML`

局域网工作台的 `app.js` 处理的是解密后的明文（密码、API Key、恢复码）。任何 `innerHTML` / `outerHTML` / `document.write` 都是 XSS 通道。

```js
// ✅ 正确
const row = document.createElement('div');
row.textContent = value;

// ❌ 拒绝
row.innerHTML = '<div>' + value + '</div>';
```

`node tools/verify-lan-crypto.mjs` 与 `LanWebAssetsTest` 都会检查这一点。

### 2. 不硬编码任何机密、个人域名、个人 IP、真实用户名

- 通用示例仓库占位用 `<your-username>/BoxKey`；
- 服务器示例用 `backup.example.com`；
- 测试里用 `sk-test-...`、`user@example.com`；
- **不要**在代码、注释、测试、文档、截图里出现真实邮箱、真实域名、真实公网 IP、真实服务器路径。

### 3. 不引入 GMS、Firebase、MLKit、分析或广告 SDK

先例与理由：

- 扫码走 **CameraX + ZXing Core**，刻意不引 `camera-mlkit` / `play-services-mlkit-*`（那些会在运行时联网下载模型）；
- 没有崩溃上报（Crashlytics / Sentry）、没有分析（Firebase Analytics / 自研埋点）、没有广告 SDK；
- 新增依赖前请先确认：**开源许可证与 Apache-2.0 / MIT / BSD 兼容**，且**不需要 Google Play Services**。新增依赖请同步更新 [`THIRD_PARTY_LICENSES.md`](THIRD_PARTY_LICENSES.md)。

### 4. 不新增明文泄露通道

提交前请自查：明文是否可能进入 `PendingIntent` extras、通知文案、`Bundle`、`SharedPreferences`、日志、`ClipData` 预览、Intent 重定向目标？

已有的正确做法可以直接复用：

- 跨组件传凭据 → `PendingSaveStore` / `RelayCopyStore` 的一次性 token；
- 进入剪贴板 → 走 `ui/Copy.kt` 的 `copyToClipboard`，它会处理 `EXTRA_IS_SENSITIVE` 与清空调度；
- 敏感状态落盘 → 进 SQLCipher 加密库，不进 SharedPreferences。

### 5. 网络请求必须先过安全检查

任何用户可配置的 URL 在发起请求前都要过 `ConnectivityTester.isSafeEndpointUrl` / `BackupUploader.isSafeUploadUrl`：公网必须 HTTPS，`http://` 只允许本机与 RFC 1918 私网，且**不跟随重定向**（否则 `Authorization` 可能被带到外部主机）。

### 6. 不破坏密钥生命周期

- DEK / KEK / 会话密钥用完必须 `fill(0)`；
- 重锁路径（`AppContainer` 的 `onLocked`）必须继续清除：接力会话、局域网服务、待保存草稿、剪贴板待清摘要、图片缓存；
- 不要把 Keystore 密钥改成 `setUserAuthenticationRequired(false)`——那会让"设备可解"的备份密钥成为可能。

### 7. 表结构变更必须带迁移

- 新增列 / 表 → 写 `Migration(n, n+1)`，并更新 `@Database(version = ...)`；
- 迁移中的列类型、`NOT NULL`、`DEFAULT`、外键、索引名必须与 `Entities.kt` **100% 一致**，否则 Room 校验会拒绝打开数据库；
- 同时提交 `app/schemas/` 下新版本的 Schema JSON；
- 涉及数据重写（如 Schema v3 的模型下沉、Schema v7 的分域分组拆分）时，请在迁移注释里写清"为什么不能 DROP 父表"这类顺序约束。

### 8. 零 Kotlin 编译警告

构建输出中不应出现新的 Kotlin 警告。若确实无法消除（平台 API 在 `minSdk` 下不可用、需要走 `@Suppress("DEPRECATION")` 的版本分支），请在注释里说明原因与作用范围。

### 9. 文档与代码同步

改动用户可见行为时，请同步更新 `README.md` / `CHANGELOG.md`；改动架构取舍时，请新增或修订 `docs/adr/` 下的 ADR，而不是把理由埋在提交信息里。

---

## 提交与 PR 流程

1. **Fork** 仓库并从 `main` 拉出分支：

   ```bash
   git checkout -b feat/lan-keyboard-shortcuts
   ```

2. **小步提交**，提交信息用祈使句、说明"为什么"而不只是"改了什么"：

   ```text
   fix(autofill): 拒绝跨窗口回退域名，阻断分屏钓鱼

   分屏下 Window 0 的 github.com 会污染 Window 1 的原生表单，
   导致免确认直出明文。改为只采信选中字段所属 window 的域名。
   ```

   建议前缀：`feat` / `fix` / `security` / `refactor` / `test` / `docs` / `build` / `chore`。

3. **推送并发起 PR**，填写 `.github/PULL_REQUEST_TEMPLATE.md`（变更说明、变更类型、自查清单）。

4. **CI 必须全绿**：`LAN Workbench JS & Crypto Interop` 与 `Unit Tests, Lint & Debug Build` 两个作业都要通过。

5. **评审关注点**（也是自查重点）：
   - 是否新增了明文泄露面？
   - 是否新增了可被外部触发的导出组件？
   - 是否改变了密钥的生命周期或重锁行为？
   - 是否引入了闭源 / 需要 GMS 的依赖？
   - 是否有对应的测试，且测试覆盖了**拒绝路径**而不只是成功路径？

---

## PR 自查清单

复制到你的 PR 描述里逐条勾选：

```markdown
- [ ] `./gradlew :app:testDebugUnitTest` 全量通过（新增逻辑已补单测，含边界与拒绝路径）
- [ ] `./gradlew :app:lintVitalRelease` 零错误
- [ ] `./gradlew :app:assembleDebug` 构建成功，且无新增 Kotlin 编译警告
- [ ] 若改动 `app/src/main/assets/lan/`：已运行
      `node --check app/src/main/assets/lan/app.js` 与 `node tools/verify-lan-crypto.mjs`
- [ ] 前端无 `innerHTML` / `outerHTML` / `document.write`；所有明文用 `textContent` 写入
- [ ] 无硬编码密钥、真实域名、个人 IP、真实邮箱或用户名（占位符用 `example.com` / `<your-username>`）
- [ ] 未引入 GMS / Firebase / MLKit / 分析 / 广告 / 闭源 SDK；新增依赖已核对许可证并更新 `THIRD_PARTY_LICENSES.md`
- [ ] 无新增明文进入 `PendingIntent` extras、通知、`Bundle`、`SharedPreferences` 或日志
- [ ] 新的网络请求已过 `isSafeEndpointUrl` / `isSafeUploadUrl`，且未开启重定向跟随
- [ ] 密钥材料仍在用完后 `fill(0)`；重锁路径仍清理接力会话 / 局域网服务 / 草稿 / 剪贴板 / 图片缓存
- [ ] 若修改 Room 表结构：已新增 `Migration`、更新 `@Database(version)`、提交 `app/schemas/` 新基线
- [ ] 若改变用户可见行为：已同步 `README.md` / `CHANGELOG.md`（架构取舍已记入 `docs/adr/`）
- [ ] 变更范围聚焦，未夹带无关重构或格式化噪音
```

---

## 常见问题

**Q：可以直接用 Android Studio 的 "Run" 装到手机上吗？**
可以。Debug 构建的包名带 `.debug` 后缀，不会覆盖你已装的正式版，两者数据互相独立。

**Q：跑测试时 Gradle 报 `ClassNotFoundException`？**
多半是仓库路径含非 ASCII 字符（Windows 代码页问题）。用 `pwsh -File tools\run-unit-tests.ps1`。

**Q：想加一个新依赖怎么办？**
先在 Issue 里说明用途与替代方案，确认：开源许可证兼容、不需要 GMS、离线可用、体积可接受。通过后在 `gradle/libs.versions.toml` 添加并更新 `THIRD_PARTY_LICENSES.md`。

**Q：想改加密参数（迭代次数、算法）？**
请先开 Issue 并准备一份新 ADR。这些参数直接决定存量用户的备份兼容性与威胁模型，不能作为普通 PR 直接改。

**Q：可以提交截图或 UI 改版吗？**
欢迎，但请注意截图里**不能出现真实凭据**。UI 改动请附上改动前后的对比图。

---

## 相关文档

- [`README.md`](README.md) — 功能介绍、安全架构、构建与签名
- [`SECURITY.md`](SECURITY.md) — 威胁模型与漏洞披露流程
- [`CHANGELOG.md`](CHANGELOG.md) — 版本变更记录
- [`docs/adr/README.md`](docs/adr/README.md) — 架构决策记录索引
- [`THIRD_PARTY_LICENSES.md`](THIRD_PARTY_LICENSES.md) — 第三方组件许可证
- [`docs/glossary.md`](docs/glossary.md) — 术语表
