# Security Policy

密盒 BoxKey 的全部价值建立在"静态数据保密"这一条上。本文档说明支持范围、实际使用的密码学原语、防护措施、威胁模型的**边界**（保护什么、不保护什么），以及如何负责任地披露漏洞。

> **一句话原则**：BoxKey 假定**设备本身可信**，但不假定**网络可信**、不假定**同机其他应用可信**、不假定**备份存放位置可信**。静态机密只以密文形式落盘，也只以密文形式离开设备（用户主动复制到剪贴板属于显式的明文交接，由用户自行承担）。

- 当前版本：**v0.21.0**（`versionCode = 24`），Room Schema **v10**，`minSdk = 29` / `targetSdk = 36`
- 包名：`com.boxkey.vault`（Debug 构建为 `com.boxkey.vault.debug`）
- 许可证：MIT
- 独立第三方安全审计：**尚未进行**（见下文「审计状态」）

---

## Supported Versions

| 版本 | 支持状态 | 说明 |
|---|---|---|
| **0.21.x**（当前，`versionCode 24`） | ✅ 支持 | 接收安全报告、修复与安全公告 |
| 0.20.x（`versionCode 23`） | ⚠️ 不再维护 | 仅在其报告同时影响 0.21.x 时一并修复；建议升级 |
| ≤ 0.19.x | ❌ 不再支持 | 缺少 v0.21.0 的局域网 X25519/HKDF 会话协商、浏览器签名钉扎与精简备份等改进；建议升级 |
| Debug 构建（`.debug` 后缀） | ❌ 不适用 | 仅用于开发与共存安装，不作为发布产物 |

安全修复只落在**当前最新版本**上；不为旧版本单独回移植补丁。由于本项目无账号体系、无服务端数据，不存在"线上数据需要迁移"的问题，升级成本仅为导出/导入 `.boxkey` 或直接覆盖安装（签名一致时）。

---

## Cryptographic Primitives

下表列出的参数与代码一一对应，可在仓库中直接核对。**没有未列出的加密算法参与保护机密数据。**

| 用途 | 算法 / 参数 | 代码位置 |
|---|---|---|
| 整库加密 | **SQLCipher 4.6.1**，AES-256 整库加密 + 页级完整性校验（HMAC） | `data/db/BoxKeyDatabase.kt`（`System.loadLibrary("sqlcipher")`） |
| 数据库密钥（DEK） | 首次建库由 `SecureRandom` 生成的 **32 字节（256-bit）** 随机密钥，直接作为 SQLCipher 的原始密钥材料（`SupportOpenHelperFactory`） | `vault/VaultManager.kt` |
| 主密码 KDF | **PBKDF2-HMAC-SHA256**，**600,000** 次迭代，**16 字节**随机盐，输出 **256-bit** KEK | `crypto/VaultCrypto.kt`（`Kdf`） |
| DEK 包裹（密码路径） | **AES-256-GCM**，12 字节随机 nonce，128-bit 认证标签；blob 布局 `nonce ‖ ciphertext ‖ tag` | `crypto/VaultCrypto.kt`（`Wrap`） |
| DEK 包裹（硬件路径） | **Android Keystore** 内不可导出的 **AES-256-GCM** 密钥，`setUserAuthenticationRequired(true)`；密钥由设备安全硬件（TEE，部分机型为 StrongBox）承载，具体取决于 OEM 实现 | `crypto/VaultCrypto.kt`（`VaultCrypto`） |
| 生物识别授权 | 每次密码学操作都需强生物识别授权（`CryptoObject`）：API 30+ 用 `setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG)`，API 29 回退 `setUserAuthenticationValidityDurationSeconds(-1)`；`setInvalidatedByBiometricEnrollment(true)` | `crypto/VaultCrypto.kt` |
| 备份文件 | `.boxkey` 单文件 JSON 信封；**PBKDF2-HMAC-SHA256 600,000** 次 + **AES-256-GCM**（12 字节 nonce，128-bit tag） | `vault/BackupEnvelope.kt` |
| 局域网密钥协商（v2） | 每次开机/轮换配对码时 `SecureRandom` 生成**临时 RFC 7748 X25519** 密钥对（手机端）；浏览器每次配对尝试也生成自己的临时 X25519 密钥对。低阶点导致的**全零共享秘密被 `isAllZero` 常量时间拒绝** | `lan/LanCrypto.kt`（`generateX25519KeyPair` / `x25519` / `isAllZero`）、`lan/LanTransferServer.kt`、`assets/lan/crypto.js` |
| 局域网会话密钥派生（v2） | **RFC 5869 HKDF-SHA256**：`pinKey = PBKDF2-HMAC-SHA256(pin, salt, 50,000, 32)`；`ikm = sharedSecret ‖ pinKey`（64 B）；`prk = HKDF-Extract(salt, ikm)`；`info = "boxkey-lan-v2" ‖ clientPub ‖ serverPub`；`okm = HKDF-Expand(prk, info, 68)` → `encKey`(32 B) + `macKey`(32 B) + **4 字节 SAS 会话指纹**（显示为 `XXXX-XXXX`） | `lan/LanCrypto.kt`（`deriveEcdhSessionKeys`）、`assets/lan/crypto.js` |
| 局域网传输加密 | **RFC 8439 ChaCha20**（256-bit key，96-bit nonce）+ **HMAC-SHA256**（Encrypt-then-MAC，MAC 覆盖 `nonce ‖ ciphertext ‖ aad`）；AAD 绑定「API 路径 + 会话 token」 | `lan/LanCrypto.kt`（`seal` / `open`）、`lan/LanTransferServer.kt` |
| 局域网配对码 | `SecureRandom` 生成的 **6 位十进制**（约 19.9 bit），5 次失败锁定；**仅作为 HKDF 的一个输入分量**，不再是会话密钥的唯一来源 | `lan/LanCrypto.kt` / `lan/LanTransferServer.kt` |
| 局域网手机端授权 | 配对握手成功后会话处于 `pending`：`/api/vault`、`/api/totp`、`/api/push` 一律返回 `403 PENDING_APPROVAL`，直到用户在手机上比对 IP + `XXXX-XXXX` SAS 指纹并点「确认授权」 | `lan/LanTransferServer.kt`（`approvePendingClient` / `requireApprovedSession`） |
| 局域网会话令牌 | `SecureRandom` 生成的 **32 字节 = 256-bit** 小写 hex，常量时间比对（`MessageDigest.isEqual`） | `lan/LanCrypto.kt` |
| 浏览器签名钉扎 | **SHA-256 APK 签名证书指纹**：14 个内置主流浏览器对官方证书钉扎；11 个 OEM 预装浏览器要求 `FLAG_SYSTEM`；用户自定义浏览器首次添加时 TOFU 锁定单个签名指纹 | `autofill/BrowserSignatureVerifier.kt` |
| 速填接力 token | `SecureRandom` 生成的 **16 字节 = 128-bit** 小写 hex，常量时间比对，仅存于进程内存 | `quickfill/RelayCopyStore.kt` |
| 剪贴板比对指纹 | **SHA-256**（仅摘要入协程，明文不驻留） | `di/AppContainer.kt` |
| TOTP | **RFC 6238**；HMAC-SHA1 / SHA-256 / SHA-512，6 或 8 位，默认 30 秒周期；Base32 密钥（RFC 4648） | `crypto/TotpGenerator.kt` |
| 随机数 | 全平台统一使用 `java.security.SecureRandom`；前端使用 `crypto.getRandomValues` | 各处 |

---

## LAN Workbench v2 威胁模型：被动嗅探已被消除，主动 HTTP MITM 是明确边界

这一节是本项目**最重要的诚实声明**。局域网工作台的安全性来自两层完全不同的机制，二者必须分开理解；上游还有一个常被误解的 KDF 迭代次数问题，先一并说清。

### 前置说明：为什么局域网用 50,000 次，而静态数据用 600,000 次

静态机密（整库与 `.boxkey` 备份）始终使用 **600,000** 次 PBKDF2-HMAC-SHA256，这一点没有变，静态机密的强度由那条路径决定。局域网侧的 `pinKey` 用 **50,000** 次，是因为这条路径的派生必须在**浏览器纯 JS** 中执行（零依赖、零 CDN、零第三方库），迭代次数直接决定配对时的等待时间。关键在于：**v2 的会话密钥安全不再主要依赖这个迭代次数**。

- 6 位 PIN 只是 HKDF 的**一个输入分量**，与 X25519 共享秘密一起进入 `ikm`。被动抓包者即使把 `10^6` 个 PIN 全部离线枚举一遍，依然拿不到 `sharedSecret`（需要破解 Curve25519 CDH）。
- 该密钥只保护**单次局域网会话**，不保护任何静态数据；会话结束、停服、轮换配对码或重锁时，密钥材料会被 `fill(0)` 擦除。
- 其余预算由 5 次失败锁定、10 分钟有效期（可续期，单次上限 30 分钟）、256-bit 会话令牌、SAS 指纹人工比对与 AAD 绑定共同承担。

### 第 1 层：v2 已经消除了什么（被动嗅探 + 离线爆破 PIN）

v0.19 / v0.20 的会话密钥只由「6 位 PIN + 盐」经 PBKDF2 派生。同网段攻击者只要抓到一个配对请求，就能离线枚举 `10^6` 个 PIN，在 GPU 上几秒到几分钟即可命中——这是一个真实、可复现的弱点。

v0.21.0 的 v2 握手把 **X25519 临时共享秘密**放进 `ikm`：

```
pinKey = PBKDF2-HMAC-SHA256(pin, salt, 50_000, 32)
ikm    = sharedSecret ‖ pinKey            // 64 B
prk    = HKDF-Extract(salt, ikm)
info   = "boxkey-lan-v2" ‖ clientPub ‖ serverPub
okm    = HKDF-Expand(prk, info, 68)       // encKey(32) ‖ macKey(32) ‖ sas(4)
```

推论（可以逐条在 `LanCrypto.kt` 与 `assets/lan/crypto.js` 中核对）：

| 攻击者能力 | 结果 |
|---|---|
| 被动抓包（同网段嗅探 / 交换机镜像 / 家庭路由器日志） | 只能看到 `salt`、双方 X25519 **公钥**、以及信封密文。要得到 `encKey` 必须同时（a）解出 Curve25519 CDH 得到 `sharedSecret`，且（b）知道 6 位 PIN。**离线枚举 10^6 个 PIN 的路径被彻底关闭。** |
| 用低阶点做「密钥固定」攻击（例如把客户端公钥换成全零点） | 手机的 `x25519()` 会得到全零共享秘密，`isAllZero` 以常量时间拒绝，握手直接失败（`LanTransferServer.kt` 中 `shared.isAllZero()` 分支）。浏览器端同样拒绝。 |
| 重放某个接口的信封到另一个接口 / 另一次会话 | AAD 为 `"<路径>:<token>"`（配对信封为 `"pair:<clientPubB64>"`），MAC 覆盖 `nonce ‖ ciphertext ‖ aad`，跨接口/跨 token 重放必然 MAC 校验失败。 |
| 猜中 PIN 后直接读库 | 不能。握手成功只进入 `pending`，业务接口返回 `403 PENDING_APPROVAL`；必须由**持机用户**肉眼核对手机与浏览器上一致的 `XXXX-XXXX` 指纹并点「确认授权」。 |

### 第 2 层：v2 **没有**消除什么（主动 MITM 篡改明文 HTTP 页面）

这是必须明确披露的残余边界，而不是可以含糊过去的实现细节：

- 页面与 JS（`GET /`）是通过 **`http://192.168.x.x:<port>` 明文 HTTP** 下发的，**没有 CA 签名的 TLS 证书**。X25519 握手代码本身就是这份明文 JS 的一部分。
- 因此，一个处于**主动**位置的同网段攻击者（ARP 欺骗 / 恶意 AP / 被入侵的路由器 / 强制门户）可以在 X25519 运行**之前**篡改下发中的 HTML/JS（例如把页面里内联的服务端公钥换成攻击者自己的公钥、或干脆跳过 SAS 校验），也可以在**被篡改的浏览器标签页**里伪造任意 SAS 显示。
- 在这种情形下，SAS 指纹的「肉眼比对」失去意义：攻击者控制了两端之一的显示内容。

结论（与产品文案、UI 提示、README 完全一致）：

> **局域网工作台严格限定在受信任的家庭 / 私有 Wi-Fi 使用。绝不要在公共 Wi-Fi、酒店/机场网络、共享办公网络或被你不了解的路由器后面开启它。**

真正的修复方式是给设备签发并让浏览器信任一张证书（本地 CA / `mkcert` / 公网可信证书 + 域名），这需要用户在电脑上安装根证书或配置域名，与「零配置、零证书」的产品定位冲突。本项目选择**明确披露这一取舍**，而不是用「端到端加密」的话术掩盖它。若你的威胁模型要求抵御主动同网段攻击者，请不要使用局域网工作台——手机端 App 本身不依赖这条通道。

### 对应的工程约束

- 服务只绑定探测到的**私网 IPv4**（`10/8`、`172.16/12`、`192.168/16`、`127/8`），每个连接再次校验来源 IP，非私网直接 `403`。
- 请求体上限 256 KiB、请求头上限 16 KiB、并发连接 8、单连接超时 5 秒。
- 所有响应带 `X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`、`Referrer-Policy: no-referrer`、`Cache-Control: no-store` 与严格 CSP（`default-src 'self' 'unsafe-inline'`）。
- 前端零 `innerHTML`、零 CDN、零外链，全部 DOM 由 `textContent` 构建；`tools/verify-lan-crypto.mjs` 把「任何模块出现 `innerHTML`」硬性判为失败。
- 停服 / 轮换配对码 / 重锁会擦除 X25519 私钥、`pendingKeys` 与 `activeKeys`。

---

## What BoxKey Protects Against

| 威胁 | 防护手段 |
|---|---|
| **设备丢失 / 被他人短暂拿到** | 整库 SQLCipher 加密；锁屏与重锁后 DEK、会话密钥、接力 token、明文草稿全部清除；默认 `FLAG_SECURE` 屏蔽截屏与多任务预览 |
| **`adb` / 提权工具拷贝应用私有目录** | `boxkey.db` 是 SQLCipher 密文；DEK 被双重包裹，其中一份的包裹密钥位于 Keystore，不可导出 |
| **同机其他应用读取凭据** | 无导出的数据 Provider（`FileProvider` 仅暴露应用私有图片缓存且 `exported=false`）；自动填充服务受 `BIND_AUTOFILL_SERVICE` 保护；认证页 `exported=false` 且 `excludeFromRecents`；接力 receiver `exported=false`；`PendingIntent` 全部使用**显式 Component**，不可变场景一律 `FLAG_IMMUTABLE`，唯一可变的是供系统回填 `AutofillId` 的认证 Intent（`FLAG_MUTABLE` + `FLAG_CANCEL_CURRENT` + 固定请求码槽位），且其 extras 中**不含任何明文凭据** |
| **剪贴板 / 通知栏 / 截屏泄露** | 详见下一节：`EXTRA_IS_SENSITIVE`、比对后清空、`VISIBILITY_SECRET` 零明文通知、默认 `FLAG_SECURE`、`filterTouchesWhenObscured` |
| **网络嗅探（局域网，被动）** | v2 握手把临时 X25519 共享秘密并入 HKDF 的 `ikm`：应用层 ChaCha20 + HMAC-SHA256 之外，被动抓包者连会话密钥都无法派生（需先破 Curve25519 CDH），因此「离线爆破 10^6 个 PIN」的路径被关闭；AAD 绑定「路径 + token」，密文无法跨接口重放 |
| **局域网主动 MITM（残余边界，非目标）** | 页面经明文 HTTP 下发且无 CA 证书，主动同网段攻击者可篡改 HTML/JS 或伪造 SAS 显示。**因此局域网工作台只允许在受信任私有 Wi-Fi 使用**；详见下文威胁模型第 2 层 |
| **公网明文降级 / 令牌泄露** | Manifest 不声明 `android:usesCleartextTraffic`；`network_security_config.xml` 明确 `cleartextTrafficPermitted="true"` 仅为兼容自建局域网服务保留**套接字层**通道，真正的边界由代码在发起请求前硬拦截：公网地址必须 HTTPS，仅 `localhost` / `::1` / `127.0.0.0/8` / `10/8` / `192.168/16` / `172.16-31` 允许 `http://`；**不跟随 3xx**（防止 `Authorization` 被重定向到外部主机）；拒绝 `*.local` mDNS 名 |
| **MITM 抓包（HTTPS）** | `network_security_config.xml` 只信任系统预置根证书，拒绝用户安装的 CA（无法用 mitmproxy 直接解密） |
| **系统备份 / 换机直传窃取** | `allowBackup="false"`；`backup_rules.xml` 与 `data_extraction_rules.xml` 对 cloud-backup 与 device-transfer **全量排除**；换机只能走主密码加密的 `.boxkey` |
| **钓鱼页面骗取自动填充** | 内置 + 自定义受信任浏览器校验包含**运行时证据**（是否真的安装、OEM 浏览器是否系统应用、APK 签名证书 SHA-256 是否匹配、是否真的能处理 `https://`）；分屏/多窗口下只采信**选中字段所属 window** 的域名，杜绝跨窗口域名串染 |
| **恶意 `.boxkey` / CSV 文件** | 备份解析按不可信输入处理：算法白名单、迭代次数 1,000–5,000,000、盐 8–64 字节、nonce 固定 12 字节、密文 ≥ 16 字节，全部在派生与解密**之前**校验；CSV 走手写 RFC 4180 状态机并净化 `androidapp://` 等可偷渡自动填充绑定的内容 |
| **暴力猜主密码** | 渐进式节流，截止时间同时记录墙钟与单调时钟（`SystemClock.elapsedRealtime()`），杀进程、改系统时间都无法绕过；**不做数据销毁** |
| **弱密码 / 复用密码** | 纯本地熵值体检，标注弱密码、复用组与空密码，给出健康分 |
| **供应链投毒** | 零 GMS / Firebase / MLKit / 分析 SDK；依赖版本集中在 `gradle/libs.versions.toml`；`dependenciesInfo` 关闭以便审计与可复现构建 |

---

## Autofill & Clipboard / Screen Defenses

这三个面是移动端密码管理器最常出事的三个面，因此单独展开说明。

### Autofill

| 面 | 措施 |
|---|---|
| **服务暴露** | 自动填充服务声明 `android:permission="android.permission.BIND_AUTOFILL_SERVICE"`，仅系统可绑定；认证页 `exported=false` + `excludeFromRecents` + `taskAffinity=""` + `autoRemoveFromRecents` |
| **来源信任（不是只看包名）** | 见下方「Autofill 浏览器核验等级」。包名命中只是第一道过滤，真正决定信任等级的是**运行时证据**：是否真的安装、OEM 浏览器是否系统应用、APK 签名证书 SHA-256 是否与官方 / TOFU 指纹一致、是否真的注册了 `ACTION_VIEW` + `BROWSABLE` + `https://`。阻断「抢注未安装 OEM 包名 + 声明 `webDomain`」与「包名相同、签名不同」两类仿冒路径 |
| **跨窗口隔离** | 分屏 / 多窗口中按 `windowId` 分别收集域名与协议，**只采信选中字段所属 window**；该 window 没有域名就返回 `null`，绝不回退到其他 window（否则 Window 0 的 `github.com` 会让 Window 1 的原生表单拿到"可信 HTTPS"评级而免确认直出） |
| **草稿零明文交接** | 捕获到新表单时，用户名/密码只经 `PendingSaveStore` 的一次性 token 交接；`MODE_SAVE` 拿不到有效 token 即判定草稿失效，**绝不**回退读 Intent extras（extras 会滞留在 `system_server` 内存里） |
| **内联建议脱敏** | 2FA 芯片的 `contentDescription` 固定写作"填充验证码"，**不含** 6 位实时动态码——`AccessibilityService` 可以读走该文案 |
| **文案脱敏** | 下拉项副标题只放用户名，密码永不出现在候选文案里 |
| **`PendingIntent` 显式性** | 认证 Intent 用显式 Component（`targetSdk 34+` 的强制要求）；供系统回填 `AutofillId` 的那个必须可变，因此配 `FLAG_MUTABLE` + `FLAG_CANCEL_CURRENT` + 固定请求码槽位（≤ 4 个），既防过期句柄重放也防 AMS 句柄堆积 |
| **失败降级** | OEM 输入法在内联建议上的任何异常都被 `runCatching` 吞掉并回退到传统下拉菜单，绝不让填充服务因为第三方输入法而崩溃 |

#### Autofill 浏览器核验等级（`VerificationTier`，v0.21.0）

`BrowserSignatureVerifier` 用 `PackageManager.GET_SIGNING_CERTIFICATES` 读取**运行时 APK 签名证书**（优先 `signingInfo.apkContentsSigners`，为空时回退 `signingCertificateHistory`），并输出下面四个等级之一。任何证据缺失（未安装、无证书、指纹不符、查询异常）一律落到 `UNVERIFIED`，**fail-closed**。

| 等级 | 覆盖对象 | 放行条件 |
|---|---|---|
| `CERT_PINNED` | **14 个内置主流第三方浏览器**（Chrome、Chrome Beta、Firefox、Firefox Beta、Firefox Nightly / Fenix、Firefox Focus、Brave、Microsoft Edge［**2 份**官方密钥］、DuckDuckGo、Opera、Opera Mini、Vivaldi、Tor Browser、Kiwi Browser） | 已安装 + 能处理 `https://` + **全部活跃签名者**都命中内置的官方 APK 签名证书 SHA-256 指纹集合。即使官方浏览器**未安装**，也不会因包名相同而被侧载 APK 顶替 |
| `SYSTEM_APP` | **11 个 OEM 预装浏览器**（`OEM_SYSTEM_BROWSERS`：华为、荣耀、OPPO / 一加 / realme、vivo、小米、AOSP、三星） | 已安装 + 携带 `FLAG_SYSTEM` 或 `FLAG_UPDATED_SYSTEM_APP`。侧载的 `com.vivo.browser` 即便能响应 `https://` 也拒绝 |
| `TOFU_PINNED` | **用户自行添加的自定义浏览器** | 添加时该应用**必须已安装**（否则直接拒绝添加），并把其**单个**签名证书 SHA-256 锁定；之后每次核验要求**全部**活跃签名者都等于该指纹。卸载后包名被恶意应用抢注 → 签名不符 → 拒绝。多签名应用无法唯一钉扎，只记包名并降级为 `INTENT_ONLY` |
| `INTENT_ONLY`（**明确披露的弱等级**） | 未钉扎的区域 / 多通道内置浏览器（如 Quark、UC、QQ、Via、Cromite、Yandex）；以及 v0.21.0 之前添加、尚无 TOFU 指纹的旧自定义条目 | 已安装 + 签名证书非空 + 能响应 `ACTION_VIEW` + `CATEGORY_BROWSABLE` + `https://`。**这只证明「它确实是一个已签名的浏览器」，不证明它是官方那份**。对安全要求更高的用户，应优先使用 `CERT_PINNED` 浏览器 |

### Clipboard

| 面 | 措施 |
|---|---|
| **系统预览** | Android 13+ 对敏感内容设置 `ClipDescription.EXTRA_IS_SENSITIVE`，剪贴板悬浮预览只显示"敏感内容" |
| **自动清空** | 默认关闭，用户可选 30 / 60 秒；到点**先比对再清**——只有当前剪贴板仍是本次写入的那条才清空，用户中途复制了别的内容绝不会被误删 |
| **只留摘要** | 明文在入口处立刻折成 **SHA-256** 摘要，定时协程只持有摘要，不持有明文 |
| **后台限制兜底** | Android 10+ 后台读剪贴板会返回 `null`。此时不再"读不到就放弃"，而是直接 `clearPrimaryClip()`；个别严格 OEM 若暗中拦截，摘要保留到下次回到前台复核 |
| **重锁即清** | 金库重锁时立即尝试清空待清的敏感剪贴板，不再等定时器（此后可能已无机会） |
| **不误清** | 复制非敏感内容（说明文字等）不调度清空；取消或修改设置会取消未到期的任务 |

### Screen

| 面 | 措施 |
|---|---|
| **默认禁截屏** | `FLAG_SECURE` 在**首帧之前**就加上，避免冷启动瞬间被多任务预览截到；随后按用户设置精确同步 |
| **明文密钥强制** | 展示含明文 2FA 密钥的二维码弹窗**无视**全局"允许截图"开关，强制 `FLAG_SECURE` |
| **点击劫持** | `filterTouchesWhenObscured = true`：窗口被其他应用覆盖时拒绝投递触摸，防止覆盖层诱导误点 |
| **快速浮层** | 「密盒速填」浮层同样默认 `FLAG_SECURE`，并遵循同一套锁屏 / 重锁判定 |
| **通知栏** | 接力通知 `VISIBILITY_SECRET`（锁屏不展示）+ 静音 + 低优先级 + 3 分钟超时 |

---

## Threat Model: Out of Scope

以下情形**不在** BoxKey 的防护范围内。请不要基于这些假设使用本应用；若你的威胁模型包含它们，BoxKey 不是合适的工具。

### 明确的非目标

1. **已 root / 已越狱的设备**，或安装了 Xposed / LSPosed 等可注入进程的框架。攻击者可在应用进程内直接读取解密后的明文与内存中的 DEK。
2. **内核、Hypervisor、TEE 或固件级 compromise**。Keystore 的硬件保护强度取决于设备厂商实现。
3. **被篡改的 ROM / 定制系统 / 恶意系统签名应用**。系统可绕过 `FLAG_SECURE`、读取剪贴板、注入触摸事件或截获生物识别回调。
4. **持有已解锁设备并具备物理访问能力的攻击者**。解锁会话内不重复认证（这是有意设计），此时设备等同于金库已开。
5. **主密码本身过弱**。PBKDF2 600,000 次能显著提高离线爆破成本，但无法拯救 `12345678` 这类口令。密码强度是用户责任；应用只强制 ≥ 8 位。
6. **主密码遗忘 + 生物识别不可用**。数据在密码学上不可恢复。`.boxkey` 备份同样依赖主密码记忆。**没有后门、没有恢复码、没有客服**。
7. **键盘记录器 / 无障碍（Accessibility）恶意应用 / 屏幕录制外设**。系统输入法与无障碍服务在 BoxKey 之外。
8. **肩窥（shoulder surfing）、对屏幕拍照、旁路侧信道（功耗/电磁/缓存计时）**。
9. **备份接收服务器的可用性与完整性**。上传的是密文，服务器被入侵不会泄露明文；但攻击者可以删除或回滚备份文件（造成可用性损失）。BoxKey 不提供服务端签名、版本单调性或防回滚机制。
10. **局域网主动 MITM（明文 HTTP 下的 JS 篡改）**。局域网工作台的页面与脚本经 `http://192.168.x.x` 明文下发，**没有 CA 签名的 TLS 证书**。因此主动同网段攻击者（ARP 欺骗、恶意 AP / 强制门户、被入侵的路由器）可以在 X25519 握手之前篡改 HTML/JS，或伪造被篡改标签页里的 SAS 指纹显示——此时「肉眼核对指纹」不再成立。**局域网工作台因此严格限定在受信任的家庭 / 私有 Wi-Fi 使用，绝不可用于公共 / 共享 Wi-Fi。** 本项是**已披露的架构取舍**，不是待修复缺陷；详见上文「LAN Workbench v2 威胁模型」。附带说明：v2 已关闭「被动抓包 + 离线爆破 6 位 PIN」这条路径，且 5 次失败锁定 + 10 分钟窗口 + 私网绑定 + 手机端人工授权仍然生效。
11. **自定义受信任浏览器的 TOFU 边界与 `INTENT_ONLY` 弱等级**。用户自行添加的浏览器由用户担保；BoxKey 在添加时要求应用**已安装**并 TOFU 锁定其签名证书 SHA-256（`TOFU_PINNED`），卸载后抢注同一包名会因签名不符被拒绝。但两点无法覆盖：① 多签名应用无法唯一钉扎，只记包名并降级为 `INTENT_ONLY`；② v0.21.0 之前添加、尚无指纹的旧条目同样只在有签名证书时降级为 `INTENT_ONLY`。`INTENT_ONLY` 只证明「已安装 + 有签名 + 真能浏览 https」，**不证明是官方那份**。需要更强保证请使用 `CERT_PINNED` 浏览器。
12. **拒绝服务与资源耗尽**。超大文件、超长字段、恶意输入导致的卡顿或崩溃不属于安全边界。
13. **量子计算对当前公钥体系的威胁**。BoxKey 不依赖公钥密码保护静态数据（对称加密 + KDF）；局域网 v2 使用 X25519（同样非抗量子），TLS 传输层仍使用常规公钥体系。

### 设计上有意不做

- **不做 Passkey / FIDO2 / WebAuthn 凭据管理**：属于有意的范围边界，不是遗漏。
- **不做云端账号与托管同步**：没有"找回账号"这条路径，也就没有"账号被接管"这条攻击面。
- **不做遥测、崩溃上报、分析**：任何上报通道都是潜在的泄露面，因此一个都不开。
- **不做在线泄露查询（HIBP 等）**：避免把任何指纹或前缀发送到第三方。

---

## Security-Relevant Defaults

修改以下默认值前请先读 [`docs/adr/`](docs/adr/README.md)：

| 项 | 默认值 | 位置 |
|---|---|---|
| 截屏 / 录屏 | **禁止**（`FLAG_SECURE`），用户可在设置中放开 | `data/SettingsStore.kt` / `MainActivity.kt` |
| 剪贴板自动清空 | **关闭**（0 秒）；可选 30 / 60 秒 | `data/SettingsStore.kt` |
| 后台重锁 | **2 分钟**；可选 30 秒 / 1 / 2 / 5 分钟 / 永不 | `data/SettingsStore.kt` |
| 自动备份周期 | **7 天**，仅在主密码解锁成功时执行 | `vault/AutoBackupPolicy.kt` |
| 精简备份（不含提示词图片） | **关闭**（默认包含参考图）；开启后手动导出与自动备份均写 `"imagesOmitted": true` | `data/SettingsStore.kt` / `vault/BackupManager.kt` |
| 局域网工作台有效期 | **10 分钟**，可续期（单次上限 30 分钟） | `lan/LanTransferServer.kt` |
| 局域网配对失败锁定 | **5 次** | `lan/LanTransferServer.kt` |
| 局域网手机端人工授权 | **强制**：`pending` 会话访问业务接口一律 `403 PENDING_APPROVAL` | `lan/LanTransferServer.kt` |
| 局域网允许电脑推送 | **开启**（可在手机端一键关闭） | `lan/LanTransferServer.kt` |
| 接力复制会话 | **3 分钟**，仅一条，重锁即清 | `quickfill/RelayCopyStore.kt` |
| 回收站保留 | **30 天** | `data/Repo.kt`（`TrashPolicy`） |
| 密码历史 | **最近 10 次** | `data/Repo.kt` |
| 自动填充保存提示 | **开启** | `data/SettingsStore.kt` |

---

## Verifying a Build

```bash
# 1) 单元测试（26 个套件 / 555 个用例，纯 JVM，无需设备）
./gradlew :app:testDebugUnitTest

# 2) 局域网前端全部 6 个 JS 模块逐个语法检查（缺一个都会失败）
for f in app/src/main/assets/lan/*.js; do node --check "$f"; done

# 3) 纯 JS 密码学互操作校验：X25519 + HKDF + SAS + ChaCha20 + HMAC + PBKDF2
node tools/verify-lan-crypto.mjs

# 4) 发布级 Lint
./gradlew :app:lintVitalRelease
```

`tools/verify-lan-crypto.mjs` 逐项验证：

- 6 个模块（`crypto.js`、`i18n.js`、`ui-core.js`、`render-detail.js`、`render-boards.js`、`app.js`）均可通过 `new vm.Script()` 解析，且**任何模块出现 `innerHTML` 即判定失败**；
- FIPS 180-4 SHA-256、RFC 4231 HMAC-SHA256、RFC 8018 PBKDF2（1 / 2 次迭代与 64 字节双 block）、RFC 8439 ChaCha20 block 与 XOR 的已知答案向量；
- **RFC 7748 §6.1 X25519 官方向量**（Alice / Bob 公私钥与共享秘密逐字节比对）、§5.2 迭代向量、低阶点全零共享秘密被 `isAllZero` 捕获；
- **RFC 5869 HKDF-SHA256 测试用例 1–3**（Extract 与 Expand 分别比对）；
- **Alice / Bob `deriveEcdhSessionKeys` 一致性**：双方独立派生出相同的 `encKey` / `macKey` / SAS，且 SAS 严格匹配 `^[0-9A-F]{4}-[0-9A-F]{4}$`，并与手写 `PBKDF2 → HKDF-Extract → HKDF-Expand(68)` 流水线逐字节对照；错误 PIN 必须得到不同密钥与不同 SAS；
- Encrypt-then-MAC 往返，以及 **AAD 篡改 / 错误会话密钥必须被拒绝**。

从 GitHub Releases 下载 APK 时，请比对同目录下的 `SHA256SUMS.txt`：

```bash
sha256sum -c SHA256SUMS.txt
```

Release 页：<https://github.com/anakin23331/BoxKey/releases/latest>（签名 APK 与 `SHA256SUMS.txt` 同目录发布）。

---

## Reporting a Vulnerability

**请勿通过公开 Issue、Discussion、PR 或社交媒体披露安全问题。**

请使用 GitHub 的 **Private Vulnerability Reporting**：

> `https://github.com/anakin23331/BoxKey/security/advisories/new`

（若你的 fork 未启用该功能，请在仓库 `Settings → Code security → Private vulnerability reporting` 中开启，或通过仓库维护者在 GitHub 个人资料页公布的安全联系方式私下联系。）

### 报告里请尽量包含

1. 受影响版本（`versionName` / `versionCode`）与构建类型（Debug / Release）；
2. 设备型号、Android 版本与 ROM（含是否 root、是否安装了注入框架）；
3. 漏洞类型与**影响面**（能否读取明文、能否绕过锁屏、能否在未解锁时泄露、是否需要物理接触）；
4. 最小复现步骤或 PoC；若涉及密码学，请给出具体参数与预期/实际输出；
5. 你希望的披露署名方式（真名 / 昵称 / 匿名）。

**请务必脱敏**：不要在报告里粘贴真实的主密码、API Key、2FA 密钥、真实域名或备份文件明文。

### 处理流程与时限

| 阶段 | 目标时限 |
|---|---|
| 确认收到 | **3 个工作日**内 |
| 初步评估（是否成立、严重级别、影响版本） | **7 个工作日**内 |
| 修复与验证 | 视复杂度，通常 **30 天**内；复杂问题会同步进展 |
| 协调披露 | 修复发布后 **90 天**，或与报告者另行约定 |

我们遵循**协调披露**：在修复版本发布前不公开细节；若 90 天内未能修复，会与报告者协商是否先行披露缓解措施。

### 范围说明

- **在范围内**：加密实现与参数、密钥生命周期、备份信封解析、自动填充来源信任（含签名钉扎与 TOFU）与跨窗口隔离、局域网 v2 握手（X25519 / HKDF / SAS / 手机端授权）、`PendingIntent` / Intent 重定向、剪贴板与通知泄露、备份上传地址校验、数据库迁移导致的数据错乱、依赖引入的已知 CVE。
- **通常不在范围内**（但仍欢迎告知）：需要 root / 已解锁设备 / 恶意 ROM 才能触发的路径；用户主动关闭安全默认值（如允许截图、把重锁设为"永不"、关闭 Lean Backup）后的后果；**局域网明文 HTTP 下的主动 MITM / JS 篡改**（已在 Out of Scope 第 10 条披露，属于有意取舍）；`INTENT_ONLY` 等级的未钉扎浏览器本身的恶意行为（第 11 条）；仅影响 Debug 构建的问题；社会工程与物理接触。

本项目由个人维护，**没有漏洞赏金**。我们会在 `CHANGELOG.md` 与 GitHub Security Advisory 中致谢（除非你要求匿名）。

### 审计状态

**本项目尚未经过独立的第三方安全审计。** 它由一个个人维护者以开源方式开发，安全论证依赖于：可逐行核对的源码、26 个 JVM 测试套件 / 555 个用例、`tools/verify-lan-crypto.mjs` 的 RFC 向量互操作校验，以及本文档中主动披露的边界。这些都不能替代专业审计。若你要把关键生产凭据托付给它，请先自行审阅源码与 `SECURITY.md`，或自行构建并验证。

---

## Hardening Checklist for Users

- 设置一个**长且唯一**的主密码；不要复用你在别处用过的口令。
- 保持生物识别解锁开启，但确保你**记得主密码**——它是唯一的恢复路径。
- 定期导出 `.boxkey` 并离线保存；若启用自动备份，请确认接收端点只监听回环、经 HTTPS 反代，且备份目录 `0700`、备份文件 `0600`。
- **不要在公共 Wi-Fi 或不可信网络开启局域网工作台**——明文 HTTP 无法抵御主动 MITM；用完后点「安全断开」而非直接关浏览器。
- 若提示词参考图体积接近 32 MiB 上传 / 导入上限，打开 **Lean Backup（精简备份）**；它会让手动导出与自动备份同时跳过图片 BLOB，并在载荷中写入 `"imagesOmitted": true`。
- 除非确实要录屏演示，否则保持"允许截图"关闭。
- 若启用剪贴板自动清空，注意它**只在内容仍是本次写入时才清**——中途复制别的内容不会被误删，也不会被清。

---

## 相关文档

- [`README.md`](README.md) — 功能与安全架构总览
- [`README_EN.md`](README_EN.md) — English overview
- [`CHANGELOG.md`](CHANGELOG.md) — 版本变更记录
- [`CONTRIBUTING.md`](CONTRIBUTING.md) — 贡献指南与安全约定
- [`docs/adr/ADR-001-加密存储-Keystore包裹DEK.md`](docs/adr/ADR-001-加密存储-Keystore包裹DEK.md) — DEK 双包裹
- [`docs/adr/ADR-002-解锁-生物识别优先主密码兜底.md`](docs/adr/ADR-002-解锁-生物识别优先主密码兜底.md) — 解锁与重锁
- [`docs/adr/ADR-003-备份-主密码加密单文件.md`](docs/adr/ADR-003-备份-主密码加密单文件.md) — 备份信封
- [`docs/adr/ADR-006-功能范围-刻意不做清单.md`](docs/adr/ADR-006-功能范围-刻意不做清单.md) — 刻意不做清单
- [`docs/adr/ADR-008-自动备份与服务器上传.md`](docs/adr/ADR-008-自动备份与服务器上传.md) — 自动备份与上传端点
- [`THIRD_PARTY_LICENSES.md`](THIRD_PARTY_LICENSES.md) — 第三方组件许可证
