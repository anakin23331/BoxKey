# Changelog

本项目的所有重要变更都记录在此文件中。

格式遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循 [语义化版本](https://semver.org/lang/zh-CN/)。本项目为 Android 应用，`versionName` 与 `versionCode` 同步递增；`versionCode` 是 Android 判断升级的唯一依据。

> **日期说明**：仅 `v0.20.0` 有明确发布月（2026-12）。更早的里程碑未逐版记录发布日期，故不标注具体日期，只按版本顺序与主题归并；其中标出完整日期的个别条目来自当时的 ADR / PRD 记录。

---

## [Unreleased]

暂无排期变更。功能取舍请先阅读 [`docs/adr/ADR-006-功能范围-刻意不做清单.md`](docs/adr/ADR-006-功能范围-刻意不做清单.md)。

---

## [0.20.0] - 2026-12

`versionCode = 23` · Room Schema **v10** · 以 **MIT License** 开源

本版本没有新增数据域，重点是把已有的局域网能力做成一个真正可用的桌面工作台，并把工程化补齐到可以被外部审阅与分发。

### 新增

- **重新设计的三栏局域网工作台**：左侧主导航（四域 + 分组 + 会话状态），中间条列表，右侧详情。新增 Obsidian Dark 与 Ivory Light 双主题、全局快捷键（`/` 或 `Ctrl+K` 聚焦搜索、`R` 刷新、`H` 隐藏全部明文、`?` 查看快捷键）、移动端窄屏自适应抽屉。
- **首页顶栏常驻「工作台」入口**：跨四个 Tab 常驻，未运行态为品牌色描边胶囊，运行态显示"运行中"；不再需要进设置页才能开启。
- **工作台内的账号联动实时 2FA**：账号详情直接显示该账号关联的实时动态码与倒计时，无需切到 2FA 看板。
- **语法着色式密码揭示 + Large Type 大字号弹窗**：长密码在桌面端可放大逐段核对，避免抄错。
- **恢复码逐行复制**：每条备用恢复码独立复制按钮，已使用的以删除线标记。
- **AI 代码工作室**：多 Key 并列展示，`.env` / `export` / `cURL` 三种片段实时切换，点击模型即可改写片段中的默认模型，双击立即复制模型名。
- **提示词 `{{variable}}` 变量填充器**：自动识别模板变量，填入后实时预览替换结果。
- **独立 2FA 实时看板**：全屏动态码网格、逐条倒计时圆环、按服务商/账号搜索、手动"立即同步"。
- **加密「推送到手机」工作室**：浏览器端加密后直达手机 SQLCipher 库，支持账号 / AI 配置 / 提示词三类，附本次会话推送记录；手机侧可一键关闭推送权限。
- **自建备份接收端参考实现**：`server/backup-receiver/`，只监听本机回环、备份目录 `0700` / 文件 `0600`、`.part` 原子写后 `rename`、JSONL 审计日志、零第三方依赖（仅 Python 标准库）。

### 变更

- **前端资源拆分**：局域网工作台从"单文件内嵌 HTML"改为 `app/src/main/assets/lan/` 下的 `index.html` / `styles.css` / `app.js` 三个标准文件，运行时由 `LanWebAssets` 校验并内联组装为自包含页面。获得 IDE 语法高亮、格式化与可评审的 diff。
- **许可证切换为 MIT**：新增 `LICENSE` 与 `THIRD_PARTY_LICENSES.md`，逐项列出 SQLCipher、AndroidX、Kotlin、ZXing、OkHttp、Inter、JetBrains Mono 与测试库的许可证。
- **Room Schema 导出**：启用 `room.schemaLocation = app/schemas`，把 v10 基线随仓库提交，供外部审阅与后续迁移校验。
- **关闭 `dependenciesInfo`**：不向 APK/AAB 写入 Google Play 专有依赖元数据，利于 F-Droid / IzzyOnDroid 收录与可复现构建比对。
- **Debug / Release 共存**：Debug 构建使用 `.debug` 包名后缀与「密盒 Debug」应用名，可与正式版安装在同一台设备上。
- **CI/CD 补齐**：新增 PR/push 工作流（前端语法与 RFC 向量校验、单测、`lintVitalRelease`、Debug 构建）与标签触发的 Release 工作流（Secrets 签名、产出 `SHA256SUMS.txt`、发布 GitHub Release）。
- **依赖版本集中管理**：全部版本收敛到 `gradle/libs.versions.toml`。
- 2FA 倒计时统一走整数窗口计算（`floorDiv` / `floorMod`），跨周期瞬间不出现"码已换、圆环还停在上一周期"的抖动。
- 工作台内所有明文区默认打码，提供「隐藏所有明文」一键复位；切换条目或断开连接时清空已揭示状态。

### 安全

- 工作台前端保持**零 `innerHTML`**、零 CDN、零外链、严格 CSP（`default-src 'self' 'unsafe-inline'`），所有明文经 `textContent` 写入。
- 工作台模板装配器对注入的盐做 Base64 字符集校验、对迭代次数做正值校验，非法值直接抛错而非拼进脚本。
- `tools/verify-lan-crypto.mjs` 在 CI 中对 FIPS 180-4 SHA-256、RFC 4231 HMAC-SHA256、RFC 8018 PBKDF2、RFC 8439 ChaCha20 逐字节比对，并断言 AAD 篡改必须导致解密失败。
- `LanWebAssetsTest` 把"三个静态文件存在且非空""组装后无残留占位符""脚本中不得出现 `innerHTML`"固化为回归测试。

---

## [0.19.0] - 未记录具体日期

### 新增

- **局域网加密工作台（「局域网工作台」）**：手机内置仅监听私网 IPv4 的 HTTP 服务，电脑浏览器输入 6 位配对码后进入。纯 JS 实现 RFC 8439 ChaCha20 + HMAC-SHA256 + PBKDF2-HMAC-SHA256（20,000 次迭代）的应用层端到端加密，在普通 `http://192.168.x.x` 上无需证书即可保证抓包只见密文；AAD 绑定"路径 + token"防跨接口重放；配对码 5 次错误锁定、默认 10 分钟有效期、停服或刷新即擦除会话密钥。
- **状态栏速填磁贴（「密盒速填」）**：面向屏蔽 Android Autofill 的国产/受限 App，下拉状态栏一点即开半透明浮层，完整遵循锁屏与重锁策略，默认 `FLAG_SECURE`。
- **零明文接力通知**：浮层选好条目后，通知栏出现静音、低优先级、`VISIBILITY_SECRET` 的接力通知。密码、2FA 密钥与动态码全部留在进程内存，`PendingIntent` 里**只有一个 128-bit 随机 token**；会话 3 分钟过期、同一时刻仅一条、重锁无条件清空。
- **全局聚合搜索 + 离线拼音首字母**：一次输入跨四域匹配，支持中文全拼与首字母（`zfb` → 支付宝，`txy` → 腾讯云）与英文驼峰缩写（`ds` → DeepSeek，`gh` → GitHub）。纯 JDK 实现（GB2312 一级字表 + 高频字补丁），无第三方拼音库、无网络请求。
- **密码历史**：账号改密时自动保留上一版，最多 **10** 条修订，可单条删除或全部清空。
- **敏感自定义字段**：账号自定义字段可标记为敏感，列表与详情默认打码。
- **2FA 备用恢复码**：逐条记录并标记已使用，支持换行/逗号/空格分隔的批量粘贴导入，自动剥离序号。

### 变更

- 首页搜索从"按当前 Tab 过滤"升级为跨四域聚合，并保留分组、标签、置顶的组合过滤。
- 2FA 扫码改为 CameraX 逐帧采集 + ZXing Core 纯离线解码，保留相册选图识别路径；刻意不引入 `camera-mlkit` / `play-services-mlkit-*`。

### 安全

- 局域网服务端点再次校验来源 IP 必须是私网，非私网直接 403。
- 工作台所有响应都带 `X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`、`Referrer-Policy: no-referrer`、`Cache-Control: no-store` 与严格 CSP（`default-src 'self' 'unsafe-inline'`）。
- 请求体上限 256 KiB、请求头上限 16 KiB、并发连接上限 8、单连接超时 5 秒；超限分别返回 413 / 400 并直接断开，不做任何业务处理。
- 会话令牌走 `MessageDigest.isEqual` 常量时间比对；配对码同样只有 5 次机会，超限后需在手机上刷新配对码才能解锁。
- 工作台不序列化提示词参考图的 BLOB，图片数据永不出手机。
- 推送入库的备注经过净化，剥离 `androidapp://` 与「关联站点:」等可偷渡自动填充绑定的内容。

---

## [0.18.0] - 未记录具体日期

14 点深度安全加固，重点是自动填充的来源信任与跨窗口隔离。本版本不新增数据域，全部为安全与健壮性改造。

### 安全

- **浏览器运行时核验**：受信任浏览器不再只比对包名。厂商预装浏览器必须是系统应用；第三方浏览器必须真的注册了 `ACTION_VIEW` + `CATEGORY_BROWSABLE` + `https://`；用户手动添加的包名在卸载后立即失效。阻断"注册成未安装的 OEM 浏览器包名 + 声明 `webDomain`"的仿冒路径。
- **分屏 / 多窗口域名隔离**：`AssistStructureParser` 按 window 分别记录域名与协议，只采信**选中字段所属 window**，绝不跨窗口回退，杜绝 Window 0 的 `github.com` 污染 Window 1 原生表单导致的免确认直出。
- **`PendingIntent` 收紧**：认证页一律显式 Component；可变 `PendingIntent` 加 `FLAG_CANCEL_CURRENT` 并用固定请求码槽位，避免 AMS 句柄堆积与过期 `AutofillId` 重放。
- **保存草稿零明文交接**：`MODE_SAVE` 不再把用户名/密码塞进 Intent extras（extras 会滞留 `system_server` 内存），改用 `PendingSaveStore` 的一次性随机 token；拿不到有效 token 时直接判定草稿失效，绝不回退读明文 extras。
- **内联建议脱敏**：2FA 芯片的 `contentDescription` 只写"填充验证码"，绝不包含实时动态码（`AccessibilityService` 可读走该文案）。
- **网络降级拦截**：公网明文 HTTP 一律拒绝，仅本机与 RFC 1918 私网放行；不再放行 `*.local` mDNS 域名（公用 Wi-Fi 下可被抢注）；连通性测试与备份上传均**不跟随 3xx**，防止 `Authorization` 被重定向到外部主机。
- **备份解析前置校验**：算法白名单、迭代次数 1,000–5,000,000、盐 8–64 字节、nonce 固定 12 字节、密文 ≥ 16 字节，全部在派生 KEK 与解密**之前**完成，畸形文件毫秒级拒绝。
- **反点击劫持**：主窗口开启 `filterTouchesWhenObscured`，被其他应用覆盖时拒绝投递触摸。
- **截屏策略**：启动首帧前即加 `FLAG_SECURE`，随后按用户设置精确同步；含明文 2FA 密钥的二维码弹窗无视全局开关强制 `FLAG_SECURE`。
- **`exported` 收敛**：认证页、速填浮层、接力 receiver 全部 `exported=false`，且 `excludeFromRecents` + `taskAffinity=""` + `autoRemoveFromRecents`，不把已解锁界面带回宿主任务栈。
- **锁屏节流抗绕过**：节流截止时间同时记录墙钟与单调时钟（`SystemClock.elapsedRealtime()`），杀进程与调快系统时间均无法绕过。
- **主密码 KDF 调度**：全部 600,000 次 PBKDF2 移出主线程到 `Dispatchers.Default`，避免锁屏与导出时的卡顿，也让解锁路径上的自动备份成为可能。
- **CSV 导入净化**：备注中的 `androidapp://` 与「关联站点:」前缀被中和，防止导入文件凭空创建自动填充绑定。
- **模型 ID 路径校验**：Gemini 端点中的模型名禁止 `/ \ ? # @ %` 与 `..`，防止路径穿越与查询串改写。

### 新增

- **回收站界面**：首页顶栏与设置页均可进入，展示剩余保留天数并支持一键恢复。
- **批量多选**：四域列表支持进入批量选择，批量移至分组、批量删除，删除后提供一键撤销。

---

## [0.17.0] - 未记录具体日期

### 新增

- **Android 11+ 键盘内联建议（Inline Suggestions）**：在输入法候选区直接出现密盒条目；覆盖 API 29–36 的三段版本分支（API 33+ `Presentations`、API 30–32 classic Builder + 4 参 `setValue`、API 29 两参），任何 OEM 输入法异常都静默退化为传统下拉菜单而不崩溃填充服务。
- **密码安全体检**：离线熵值评估，找出弱密码、重复使用组与空密码，给出健康分；只展示统计与 SHA-256 指纹，不暴露明文，全程零网络请求。
- **离线 CSV 导入**：支持 Chrome / Edge、Bitwarden 与通用中文表头，手写 RFC 4180 状态机（BOM、CRLF/CR/LF、引号内逗号与换行、`""` 转义），并按指纹去重。
- **账号与 2FA 联动**：账号详情可直接查看关联条目的实时动态码。
- **AI 片段生成器**：按 `.env` / `export` / `cURL` 三种格式生成配置片段，Shell 单引号转义与 JSON 转义均做注入防护，多行值统一压成单行。
- **Anthropic / Gemini 连通性测试**：新增 `POST /v1/messages`、`GET /v1beta/models` 与 `POST /v1beta/models/{model}:generateContent`，共六种端点；错误归因沿用 HTTP 错误体逐字解析 + 网络层分类（超时 / DNS / 连接被拒 / SSL / 连接断开）。

### 变更

- 索引补齐（Schema v8）：三张标签联接表补 `tagId` 索引，四张条目表补 `groupId` 索引，分组过滤与按标签反查不再全表扫描。

---

## 早期核心金库基础 — v0.1.0 – v0.16.x

以下里程碑奠定了当前的数据模型与安全基线。它们分布在多个小版本中，此处按主题归并；具体到单个补丁版本请查阅 git 历史。

### 基础（2026-09 起）

- Android 原生骨架：单 Activity + Jetpack Compose + Material 3 + Navigation Compose，MVVM + StateFlow，手动依赖注入（`AppContainer`）。
- **加密存储（ADR-001）**：SQLCipher AES-256 加密的 `boxkey.db`；DEK 由 `SecureRandom` 生成并被**双重包裹**——主密码派生 KEK（PBKDF2-HMAC-SHA256 600,000 次）与 Android Keystore 硬件密钥（AES-256-GCM，`setUserAuthenticationRequired(true)`，生物识别录入变更即失效）。
- **解锁流程（ADR-002）**：生物识别优先、主密码兜底；渐进式节流且**无数据销毁**；后台超时重锁（默认 2 分钟）；Keystore 密钥失效后由主密码解锁并自动重建。
- 锁屏、首次建库向导、账号与 AI 配置两类条目 CRUD、列表搜索/标签/置顶。
- 密码生成器（`SecureRandom`，长度 8–64，字符集可配，可排除易混淆字符）。

### 数据模型演进（Schema v1 – v8）

> Schema v9 与 v10 分别对应上文的回收站与 v0.19.0 的密码历史 / 敏感字段 / 恢复码，此处不重复。

- **Schema v2**：账号新增 `email` / `phone`；新增自定义字段子表；AI 配置重构为「一平台多 Key（可命名标注用途）+ 多模型」。
- **Schema v3**：模型 ID 从配置级下沉到 Key 级，每个 API Key 绑定自己的模型列表；连通性测试的模型选项跟随所选 Key。
- **Schema v4（2026-09-18，ADR-007）**：提示词管理——常规（多条命名提示词）/ 生图（正面 + 负面 + 参考图）/ 自定义（任意字段 + 参考图）；参考图最多 4 张，Photo Picker 选取、压缩为 JPEG 后以 BLOB 存入加密库。
- **Schema v5（2026-10-11，ADR-008）**：自动备份与服务器上传——新增 `backup_config` 单行表存放服务器地址与令牌；**不改动 `.boxkey` 信封格式与恢复流程**。
- **Schema v6**：分组表 + 2FA/TOTP 域（`totp_entries`），支持 SHA-1/256/512、6/8 位、自定义周期。
- **Schema v7**：分组升级为**分域独立分组**，唯一索引由 `name` 改为 `(scope, name)`，四域可有互不干扰的同名分组；存量全局分组按引用关系无损拆分。
- **Schema v8**：索引补齐——三张标签联接表补 `tagId` 索引，四张条目表补 `groupId` 索引，分组过滤与按标签反查不再全表扫描。

### 工具与打磨

- 连通性测试（OpenAI 兼容）：`GET /v1/models`、`POST /v1/chat/completions`、`POST /v1/responses` 三端点，结果显示状态码、延迟与摘要，失败给出详细归因。
- 离线备份（ADR-003）：`.boxkey` 单文件 JSON 信封，PBKDF2-HMAC-SHA256 600,000 次 + AES-256-GCM；导出走 SAF，导入为"选文件 → 输入导出时主密码 → 二次确认整库替换"。
- 自动备份与自建端点上传：周期 7 天，基准为"上一次本地备份成功的时间"，到期后**只在下一次主密码解锁成功时**执行（纯生物识别会话拿不到 KEK）；上传失败不自动重试，提供「重试上传」（文件已加密，无需重新加密）。
- 深色主题与动效、最近使用排序、Android 13 主题图标、桌面长按快捷方式（扫码 2FA / 新建账号 / 生成密码）。
- Release 自签名 APK（v0.3.0 起）：keystore 与凭据 gitignore，不上架应用商店。
- Windows 非 ASCII 路径下的测试入口 `tools/run-unit-tests.ps1`（先建 ASCII junction 再调用 Gradle）。

---

## 版本对照

仅 `v0.20.0` 的 `versionCode`（`23`）与 Room Schema（`v10`）为当前仓库中的确定值。更早版本只保证**能从 v1 逐级迁移到 v10**，其具体的 `versionCode` / Schema 快照请查阅对应的 git tag。

| 版本 | 主题 |
|---|---|
| 0.20.0（`versionCode 23` · Schema v10） | 三栏局域网工作台、首页顶栏入口、MIT 开源与工程化 |
| 0.19.0 | 局域网加密工作台、速填磁贴与零明文接力、全局拼音搜索、密码历史 / 敏感字段 / 恢复码 |
| 0.18.0 | 14 点深度安全加固与自动填充隔离、回收站与批量操作 |
| 0.17.0 | 键盘内联建议、密码体检、CSV 导入、联动 2FA、AI 片段、Anthropic / Gemini 测试 |
| 0.1.0 – 0.16.x | 加密金库基础、四域数据模型演进、备份与自动上传、工具与打磨 |

---

## 链接

- [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)
- [语义化版本](https://semver.org/lang/zh-CN/)
- 仓库：`https://github.com/anakin23331/BoxKey`
- 版本对比：`https://github.com/anakin23331/BoxKey/compare/v0.19.0...v0.20.0`
- 安全策略：[`SECURITY.md`](SECURITY.md)
- 贡献指南：[`CONTRIBUTING.md`](CONTRIBUTING.md)
- 架构决策记录：[`docs/adr/README.md`](docs/adr/README.md)

[Unreleased]: https://github.com/anakin23331/BoxKey/compare/v0.20.0...HEAD
[0.20.0]: https://github.com/anakin23331/BoxKey/releases/tag/v0.20.0
[0.19.0]: https://github.com/anakin23331/BoxKey/releases/tag/v0.19.0
[0.18.0]: https://github.com/anakin23331/BoxKey/releases/tag/v0.18.0
[0.17.0]: https://github.com/anakin23331/BoxKey/releases/tag/v0.17.0
