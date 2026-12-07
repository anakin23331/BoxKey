# Changelog

本项目的所有重要变更都记录在此文件中。

格式遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循 [语义化版本](https://semver.org/lang/zh-CN/)。本项目为 Android 应用，`versionName` 与 `versionCode` 同步递增；`versionCode` 是 Android 判断升级的唯一依据。

> **日期说明**：`v0.20.0`、`v0.21.0` 与 `v0.21.1` 均有明确发布月（均为 2026-12）。更早的里程碑未逐版记录发布日期，故不标注具体日期，只按版本顺序与主题归并；其中标出完整日期的个别条目来自当时的 ADR / PRD 记录。

---

## [Unreleased]

暂无排期变更。功能取舍请先阅读 [`docs/adr/ADR-006-功能范围-刻意不做清单.md`](docs/adr/ADR-006-功能范围-刻意不做清单.md)。

---

## [0.21.6] - 2026-12

`versionCode = 30` · Room Schema **v10**（未变更）· `minSdk = 29` / `targetSdk = 36` · MIT License

### 新增

- **全新「失落星船 Marathon UESC-UI v2.0」界面主题与点阵引擎动效**：
  - 设置页「外观」新增 **界面风格** 切换，支持在「经典密盒」与「失落星船 Marathon UESC-UI」之间自由切换，并内置 **5 套官方色板**（`VOLT / ETHER / STANDBY / ALARM / SPEC`）；经典模式 100% 保持原貌。
  - 将 CRT 磷光点阵动画有机融入真实界面（顶栏 `28×28dp` 实时徽标不遮挡列表视野、2FA 卡片实时 30 秒倒计时点阵环、锁屏/初始化/密码体检/密码生成器/空态与加载态），采用纯绘制阶段点击动效杜绝点击撑大布局，并全量适配所有弹窗与底部面板（含 CSV 导出、详情/编辑、设置、分组/标签管理、回收站与 2FA 二维码）。

### 修复

- **修复 Via 等基于系统 WebView 的浏览器自动填充保存错位与打字打断问题**：
  - 将 `mark.via` / `mark.via.gp` 移出 `autofill_service.xml` 的 `<compatibility-package>`，恢复使用系统 WebView 原生 Autofill 虚拟视图结构，消除无障碍兼容桥导致的会话销毁、输入截断与字段信息丢失。
  - 升级字段分类器与保存解析链路：修复邮箱框被 `VISIBLE_PASSWORD` 或合并标签误判为密码、保存时仅看最后一个 `FillContext` 且未锁定字段 ID 导致「邮箱落入密码栏且密码丢失」的问题；新增 `FillResponse#clientState`（仅含 `AutofillId`/站点/强信号标记，绝无明文）、多上下文合并、纯掩码串拦截与密码首尾空格原样保留。
  - 补全对 Chromium WebView `HtmlInfo` 的 `id` / `label` 属性提取，新增 `setIgnoredIds` 屏蔽地址栏/搜索框干扰、打字期重复请求抑制（零新弹窗抢焦点）及浏览器签名核验短时缓存。
- **修复复制或查看单账号 / AI / 提示词 / 2FA 后自动跳到列表顶部**：移除首页、搜索、详情页、密盒速填浮层及通知栏接力复制中刷新 `lastUsedAt` 的逻辑，复制后严格保持条目原有顺序不变。

---

## [0.21.5] - 2026-12

`versionCode = 29` · Room Schema **v10**（未变更）· `minSdk = 29` / `targetSdk = 36` · MIT License

### 新增

- **账号详情页受控明文 CSV 导出**：单账号详情页点击顶栏「导出 CSV」直接进入确认与鉴权；同平台多账号点击「导出 CSV ▾」展开下拉菜单，支持「只导出当前账号」或「批量导出同平台账号」（内置实时搜索、全选、取消全选）。导出前强制进行硬件生物识别或主密码二次验证；设置页严格不提供全库明文 CSV 导出，守住高安全边界。
- **自定义导出目录与双文件夹文件识别**：加密备份（`.boxkey`）与 CSV 导出（`.csv`）均可独立选择持久化导出文件夹；设置页新增「打开备份导出文件夹」与「打开 CSV 导出文件夹」，自动扫描识别目录内对应 `.boxkey` / `.csv` 文件，支持一键导入、分享、删除与系统文件管理器直达，并支持从外部文件管理器直接识别打开 `.boxkey` 与 `.csv` 文件。

### 修复

- **修复密码生成器底部按钮被裁切**：密码生成器弹窗跳过半展开态、优化选项区间距并将「填入此密码」按钮常驻固定在底部，打开即完整可见，不再需要二次上拉。
- **修复同平台多账号快抄跳行与「已复制」标记错位**：折叠卡内快捷复制用户名/密码不再刷新 `lastUsedAt` 导致该账号跳到第一行，同时按账号主键绑定每一行及复制胶囊状态，彻底解决连续按顺序复制多号时顺序跳动与「已复制」标志停留在原位置的问题。

---

## [0.21.4] - 2026-12

`versionCode = 28` · Room Schema **v10**（未变更）· `minSdk = 29` / `targetSdk = 36` · MIT License

### 改进

- **设置页新增「同平台账号合并显示」开关**：在设置页「外观」分组内提供独立开关（与首页筛选菜单实时联动、可随时开启或关闭）。
- **详情页同平台切号支持弹窗搜索与下拉滚动选择**：同平台账号快切栏新增「搜索 / 全部」按钮，点击打开底部选择面板，支持按用户名、邮箱、标题、备注及离线拼音实时筛选并纵向滚动点选，选中后自动对齐横向胶囊条，解决同平台账号较多时横向滑动难选的问题。

---

## [0.21.3] - 2026-12

`versionCode = 27` · Room Schema **v10**（未变更）· `minSdk = 29` / `targetSdk = 36` · MIT License

本版本回应社区关于「网易邮箱等同平台多账号逐条进出查看不便」的反馈，在不改动数据库结构、不破坏自动填充与 2FA 隔离的前提下，新增 **同平台多账号折叠聚合卡片** 与 **详情页原地一键切号**。

### 新增

- **账号列表「同平台合并显示」（默认开启，可在排序菜单一键切换）**：
  - 新增纯 JVM 聚合引擎 `AccountPlatformGrouper`，按 `androidapp://` 包名、注册主域（内置网易 `163/126/yeah/188`、Google、Microsoft、Apple、QQ 邮箱等品牌同源聚合）或规范化标题自动将同平台 ≥2 条账号折叠为一张主卡片，支持无网址与有网址同名精确桥接，且严禁按邮箱域名误合并不同网站。
  - 点击折叠卡片原地弹簧展开全部子账号，每行自带「账号 / 密码」双一键快抄胶囊、点整行直达详情、长按保留置顶/移组/多选/删除完整菜单；批量多选与全局搜索态自动展平，互不干扰。
- **账号详情页「同平台账号快切条」**：
  - 查看任一多号平台账号时，英雄区下方自动浮现同平台全部兄弟账号胶囊，点击即可原地切换密码、关联 2FA、自定义字段与历史密码（切号时自动重新遮蔽密码），彻底告别反复返回列表。

### 修复

- 修正首页 AI 配置卡片状态徽标对 v2 连通性测试摘要（`OK HTTP ...`）的兼容识别。

---

## [0.21.2] - 2026-12

`versionCode = 26` · Room Schema **v10**（未变更）· `minSdk = 29` / `targetSdk = 36` · MIT License

本版本聚焦 **关联 2FA 多账号严格隔离**、**AI API Key 连通性测试全面重构** 与 **首页顶栏窄屏防截断优化**，可与 `v0.21.1` 签名一致直接覆盖升级，无数据迁移。

### 修复

- **修复同平台多账号关联 2FA 串号问题（账号详情页 + 密盒速填）**：
  - 新增纯 JVM 匹配引擎 `AccountTotpMatcher`，在同站点/平台候选基础上强制执行账号身份精确隔离（用户名 / 邮箱 / 合法邮箱前缀互配），同平台但属于其它账号的 2FA 一律硬性丢弃，杜绝查看某个 Google 账号时混入其它 Google 账号验证码。
  - 账号详情页内嵌 2FA 行新增命中来源微标（`账号匹配` / `平台兜底`），状态栏「密盒速填」复用同一套隔离引擎。
- **优化首页顶栏排版，防止分区标题在窄屏或大字号下被挤压为省略号**：
  - 顶栏右侧「局域网工作台 / 回收站 / 锁定 / 设置」统一收敛为 `34dp` 视觉栅格，左上角标题支持 `20sp → 15sp` 自适应字号收敛。

### 改进

- **AI API Key 连通性测试规则与 UI 全面重构**：
  - 推出 v2 探测引擎：以「智能探测（默认零额度优先、不支持 `/models` 时自动回退推理测通）/ 仅验 Key / 真实测通」三模式取代 6 条生僻路径；自动剥除误粘贴的完整接口后缀、自动去空白、推理模型 `max_tokens` ↔ `max_completion_tokens` 400 自动兼容重试、彻底关闭 3xx 跳转防 Key 泄露、支持协程非阻塞即时取消。
  - 废弃旧版窄 `AlertDialog` 与嵌套面板，重构为统一底部工作台 `ConnectivityTestSheet`：实时预览目标请求方法与完整 URL、支持手动输入任意未捆绑模型 ID、结果/耗时/分步诊断追踪/排查建议/发现的模型列表全部直出在测试窗口内部，支持一键复制脱敏诊断报告（绝不含 API Key 明文）；每把 API Key 卡片底部新增独立「测通」快捷入口。
  - 编辑页「从 `/models` 获取」同步支持按 BaseURL 自动识别 OpenAI / Anthropic / Gemini 三协议。

---

## [0.21.1] - 2026-12

`versionCode = 25` · Room Schema **v10**（未变更）· `minSdk = 29` / `targetSdk = 36` · MIT License

本版本为聚焦 **Android 11+ 系统自动填充键盘内联建议** 的热修复版本，可与 `v0.21.0` 签名一致直接覆盖升级，无数据迁移。

### 修复

- **修复 Android 11+ 键盘内联自动填充建议未启用与单芯片被隐藏的问题**：
  - 在 `app/src/main/res/xml/autofill_service.xml` 补齐 `android:supportsInlineSuggestions="true"`，使系统 `AutofillManagerService` 正常向密盒下发 `InlineSuggestionsRequest`。
  - 修正 `BoxKeyAutofillService` 中孤立兜底内联芯片（锁库态「解锁密盒」、无直接匹配时的「在密盒中选择 / 选择 2FA」）错误设置 `pinned = true` 导致 AOSP 判定 `hasSuggestionToShow=false` 而被输入法隐藏的问题，现仅在存在直接匹配芯片时将尾部选择器芯片设为 `pinned = true`。已在 Android 14 + Gboard 真机/模拟器验证恢复键盘候选栏直出与一键回填。

### 文档

- 在 [`README.md`](README.md) 与 [`README_EN.md`](README_EN.md) 新增 **「系统自动填充与密盒速填」** 专题章节，并附上 4 张 Android 14 实拍截图（键盘内联建议、一键回填表单、状态栏密盒速填浮层、通知栏零明文接力）。

---

## [0.21.0] - 2026-12

`versionCode = 24` · Room Schema **v10**（未变更）· `minSdk = 29` / `targetSdk = 36` · MIT License

本版本不新增数据域、不改动 Room Schema，重点是把局域网工作台的密钥协商升级为真正的 ECDH 混合派生、把自动填充的浏览器校验从「包名」推进到「APK 签名证书」，并推进界面语言切换与工程可维护性。同时明确披露了局域网明文 HTTP 的主动 MITM 残余边界。

### 安全

- **局域网工作台 v2 密钥协商（X25519 + HKDF）**：手机端每次开服 / 轮换配对码生成临时 **RFC 7748 X25519** 密钥对，浏览器每次配对也生成自己的临时密钥对。`pinKey = PBKDF2-HMAC-SHA256(pin, salt, 50,000, 32)`，`ikm = sharedSecret ‖ pinKey`（64 B），`prk = HKDF-Extract(salt, ikm)`，`info = "boxkey-lan-v2" ‖ clientPub ‖ serverPub`，`okm = HKDF-Expand(prk, info, 68)` → `encKey`(32 B) + `macKey`(32 B) + 4 字节 SAS。
- **彻底关闭「离线爆破 6 位 PIN」路径**：X25519 共享秘密进入 `ikm` 后，被动抓包者必须同时破解 Curve25519 CDH 与 PIN 才能得到会话密钥；v0.19 / v0.20 中「抓一个配对包即可 GPU 离线枚举 `10^6` 个 PIN」的弱点不再成立。
- **低阶点拒绝**：`isAllZero` 以常量时间判断共享秘密是否全零，RFC 7748 §6.1 的低阶公钥攻击在手机端与浏览器端都会被拒绝。
- **手机端人工授权门**：`/api/pair` 成功后会话处于 `pending`，`/api/vault`、`/api/totp`、`/api/push` 一律返回 `403 PENDING_APPROVAL`；手机同时显示客户端 IP 与 `XXXX-XXXX` 指纹，用户在核对一致后点「确认授权」才把 `pendingKeys` 转正为 `activeKeys`。猜中 PIN 也不再等于能读库。
- **SAS 会话指纹**：双方各自独立派生同一份 4 字节指纹并显示为 `XXXX-XXXX`，作为带外校验通道；`info` 绑定双方公钥，中间人替换公钥必然导致指纹不同。
- **明确披露主动 MITM 残余边界**：页面与 JS 经明文 `http://192.168.x.x` 下发且无 CA 签名证书，主动同网段攻击者可在 X25519 之前篡改 HTML/JS 或伪造 SAS 显示。已在 `SECURITY.md`、`README.md`、手机端安全提示条与 Out of Scope 条目中统一声明：**局域网工作台严格限定受信任家庭 / 私有 Wi-Fi，不可用于公共 / 共享 Wi-Fi**。
- **浏览器 APK 签名证书钉扎（`VerificationTier`）**：新增 `BrowserSignatureVerifier` 的 4 级核验。`CERT_PINNED` 覆盖 14 个内置主流第三方浏览器（Chrome、Chrome Beta、Firefox、Firefox Beta、Firefox Nightly/Fenix、Firefox Focus、Brave、Microsoft Edge［2 份官方密钥］、DuckDuckGo、Opera、Opera Mini、Vivaldi、Tor Browser、Kiwi Browser），要求**全部活跃签名者**命中官方指纹；`SYSTEM_APP` 覆盖 11 个 OEM 预装浏览器并要求 `FLAG_SYSTEM` / `FLAG_UPDATED_SYSTEM_APP`；`TOFU_PINNED` 让用户自定义浏览器在添加时锁定单个签名指纹；无法唯一钉扎者降级为明确标注的 `INTENT_ONLY`。
- **证书读取走运行时真实数据**：`PackageManager.GET_SIGNING_CERTIFICATES` 读取 `signingInfo.apkContentsSigners`，为空时回退 `signingCertificateHistory`；任何查询异常一律 fail-closed 到 `UNVERIFIED`，绝不「猜它是真的」。阻断「包名相同、签名不同」与「抢注未安装 OEM 包名」两类仿冒。
- **前端模块化后仍保持零 `innerHTML`**：`tools/verify-lan-crypto.mjs` 现在逐个校验 6 个模块的语法并硬性拦截任何 `innerHTML` 回归；新增 RFC 7748 §6.1 X25519 官方向量、§5.2 迭代向量、RFC 5869 HKDF 用例 1–3、Alice/Bob `deriveEcdhSessionKeys` 一致性与 SAS 格式校验。
- **`LanWebAssets` 占位公钥安全失败**：未传入真实 X25519 公钥时使用全零 u 坐标占位，浏览器端会得到全零共享秘密并被 `isAllZero` 拒绝握手，绝不会退化成弱加密。

### 新增

- **Lean Backup（精简备份）**：设置页新增 `backupExcludeImages` 开关，并显示 `BackupManager.estimatePromptImageBytes()` 估算的参考图总体积。开启后**手动导出与 7 天自动备份同时跳过提示词参考图 BLOB**，载荷写入 `"imagesOmitted": true`，让备份稳稳落在 32 MiB 上传 / 导入上限之内。
- **Android 界面语言切换（`LocaleHelper`）**：新增 `LocaleHelper`，在 `MainActivity`、`AutofillAuthActivity`、`QuickFillActivity`、`QuickFillTileService` 与自动填充服务的 `attachBaseContext` 中包裹目标 Locale；设置页 `跟随系统 / 简体中文 / English` 持久化后即时重建界面。资源侧改为**英文默认**（`res/values/strings*.xml`）+ 简体中文覆盖（`res/values-zh/strings*.xml`，共 **595** 对词条），新增 `LocaleHelperTest` 跨全部资源文件对键集合、去重与格式化占位符做强一致校验。
- **英文资源覆盖范围**：本次迁移完整覆盖全部核心主流程——建库向导（`SetupScreen`）、锁屏（`LockScreen`）、主界面（`ui/home/*`）、设置与全部弹窗/诊断面板（`ui/settings/*`）、局域网工作台手机端（`LanTransferScreen`）、密码体检（`PasswordAuditScreen`）、回收站（`TrashScreen`）、系统自动填充（`AutofillPick/SaveScreens`）与状态栏速填浮层（`QuickFillSheetContent/RowCards`）；二级条目详情/编辑页与少数 ViewModel 动态提示仍保留内联中文，已在 `README.md` / `README_EN.md` 如实说明。
- **独立第三方审计状态声明**：`README.md` 新增「已知局限与使用权衡」章节，`SECURITY.md` 新增「审计状态」小节，明确写明「单人维护、尚未经过独立第三方安全审计」，并指引用户自行核对源码、验证构建产物哈希。

### 变更

- **前端拆分 6 个模块**：`assets/lan/` 从 `index.html` / `styles.css` / `app.js` 三个文件细分为 `crypto.js`、`i18n.js`、`ui-core.js`、`render-detail.js`、`render-boards.js`、`app.js`（各约 16–33 KB），由 `LanWebAssets.SCRIPT_BUNDLE` 按固定依赖顺序拼装。
- **Kotlin 侧拆分 5 个超大文件**：`HomeScreen.kt`、`SettingsScreen.kt`、`AutofillAuthActivity.kt`、`TotpEditScreen.kt`、`QuickFillActivity.kt` 各自拆为内聚子模块（每个约 12–48 KB），降低维护与社区评审成本；拆分不改变任何运行时行为。
- **局域网 KDF 迭代次数 20,000 → 50,000**：`LanCrypto.KDF_ITERATIONS` 同步到手机端与浏览器纯 JS 端，仍保持在浏览器中可接受的配对等待时间内；`SECURITY.md` 用新的「LAN Workbench v2 威胁模型」小节解释了为何安全预算不再主要依赖迭代次数。
- **版本号**：`versionName = 0.21.0` / `versionCode = 24`；Room Schema 保持 `v10`，无迁移。
- **文档体系双语化**：新增 [`README_EN.md`](README_EN.md) 作为英文对应版，`README.md` 标题下新增 `[简体中文](README.md) · [English](README_EN.md)` 切换器与 GitHub Releases 下载徽章；`SECURITY.md` 版本表、密码学原语表、Autofill 核验表与构建验证命令同步到 v0.21.0。
- **诚实的语言支持说明**：明确区分「局域网工作台与全部 Android 主流程均已完整双语（595 对词条）」与「二级详情/编辑页与少数 ViewModel 提示仍待后续迁移」，见 `README.md` 与 `README_EN.md`。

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

`v0.20.0`（`versionCode 23`）、`v0.21.0`（`versionCode 24`）与 `v0.21.1`（`versionCode 25`）的 `versionCode` 与 Room Schema（`v10`）为当前仓库中的确定值。更早版本只保证**能从 v1 逐级迁移到 v10**，其具体的 `versionCode` / Schema 快照请查阅对应的 git tag。

| 版本 | 主题 |
|---|---|
| 0.21.1（`versionCode 25` · Schema v10） | 修复 Android 11+ 自动填充键盘内联建议配置与单芯片 `pinned` 隐藏问题，双语 README 新增自动填充与密盒速填实拍专题 |
| 0.21.0（`versionCode 24` · Schema v10） | 局域网 v2（X25519 + HKDF + SAS + 手机端授权）、浏览器 APK 签名钉扎、Lean Backup、`LocaleHelper` 部分英文化、双语文档与前端 / 屏幕模块化 |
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
- 版本对比：`https://github.com/anakin23331/BoxKey/compare/v0.21.0...v0.21.1`
- 安全策略：[`SECURITY.md`](SECURITY.md)
- 贡献指南：[`CONTRIBUTING.md`](CONTRIBUTING.md)
- 架构决策记录：[`docs/adr/README.md`](docs/adr/README.md)

[Unreleased]: https://github.com/anakin23331/BoxKey/compare/v0.21.1...HEAD
[0.21.1]: https://github.com/anakin23331/BoxKey/releases/tag/v0.21.1
[0.21.0]: https://github.com/anakin23331/BoxKey/releases/tag/v0.21.0
[0.20.0]: https://github.com/anakin23331/BoxKey/releases/tag/v0.20.0
[0.19.0]: https://github.com/anakin23331/BoxKey/releases/tag/v0.19.0
[0.18.0]: https://github.com/anakin23331/BoxKey/releases/tag/v0.18.0
[0.17.0]: https://github.com/anakin23331/BoxKey/releases/tag/v0.17.0
