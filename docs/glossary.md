# 密盒 BoxKey — 术语表（Glossary）

文档与代码中统一使用的术语。代码命名遵循对应的英文名。

## 项目域术语

| 术语 | 英文/代码名 | 定义 |
|---|---|---|
| 密盒 | BoxKey | 本 App 的名称。桌面显示「密盒 BoxKey」 |
| 金库 | Vault | App 内全部加密数据的整体；「锁定/解锁」都是对金库而言 |
| 账号条目 | AccountEntry | 一条平台账号记录：名称、用户名、密码、可选网址与备注 |
| AI 配置 | AiConfigEntry | 一条 AI 服务配置：API Key、BaseURL、模型 ID（各一个） |
| 标签 | Tag | 用户自由命名的分类标记，一个条目可挂多个 |
| 置顶 | Pinned | 条目布尔标记，置顶条目在列表最前 |
| 最近使用 | lastUsedAt | 查看详情或复制字段时更新的时间戳，用于排序 |
| 连通性测试 | Connectivity Test | 对 AI 配置发 `GET {BaseURL}/v1/models`（Bearer 认证），显示 HTTP 状态码与耗时 |
| 备份文件 | Backup / `.boxkey` | 导出的单文件加密备份，JSON 信封 + AES-256-GCM 密文，用导出时的主密码加密 |
| 重锁 | Re-lock / Auto-lock | 清除内存中的密钥回到锁屏；由后台超时触发 |

## 密码学/系统术语

| 术语 | 英文/代码名 | 定义 |
|---|---|---|
| 主密码 | Master Password | 用户设置的根口令（≥8 位，必设）。派生 KEK，也是备份文件的口令 |
| 数据加密密钥 | DEK (Data Encryption Key) | 256 位随机密钥，作为 SQLCipher 的数据库口令，加密全部数据 |
| 密钥加密密钥 | KEK (Key Encryption Key) | 用于包裹 DEK 的密钥；本项目有两个来源：Keystore 硬件密钥、主密码派生密钥 |
| 包裹/解包裹 | Wrap / Unwrap | 用 KEK 加密 DEK（存密文）/ 解密还原 DEK（进内存）。换主密码 = 重新包裹，不动数据库 |
| Android Keystore | AndroidKeyStore | 系统硬件级密钥库，密钥不可导出。本项目在其内生成 AES-256-GCM 硬件 KEK |
| 生物识别 | BiometricPrompt | 指纹/面容解锁；通过 `CryptoObject` 与 Keystore 密钥绑定，成功才授权 unwrap |
| PBKDF2 | PBKDF2-HMAC-SHA256 | 从主密码派生 KEK 的 KDF，本项目参数：600,000 次迭代 + 16 字节随机盐 |
| AES-GCM | AES-256-GCM | 认证加密算法，用于数据库层（SQLCipher）、DEK 包裹、备份文件 |
| SQLCipher | SQLCipher | 加密的 SQLite 实现，Room 数据库整体落于其下 |
| 盐 | Salt | KDF 的随机输入，防彩虹表；每个金库、每份备份各自独立生成 |
| 节流 | Throttling | 主密码连续输错后递增等待时间；无销毁机制 |
| SAF | Storage Access Framework | 系统文件选择器；导出/导入 `.boxkey` 走此通道 |

## 技术栈速查

| 缩写 | 全称 | 用途 |
|---|---|---|
| Compose | Jetpack Compose | 声明式 UI |
| Room | androidx Room | SQLite ORM，运行于 SQLCipher 之上 |
| MVVM | Model-View-ViewModel | 架构模式 |
| StateFlow | Kotlin Coroutines StateFlow | UI 状态流 |
| OpenAI 兼容 | OpenAI-compatible | 提供 `GET /v1/models` 等 OpenAI 风格端点的服务（含中转站） |
