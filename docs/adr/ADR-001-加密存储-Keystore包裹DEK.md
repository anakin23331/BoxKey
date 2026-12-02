# ADR-001: 加密存储 — Keystore 包裹数据加密密钥（DEK），SQLCipher 加密数据库

- 状态：已接受（Accepted）
- 日期：2026-09-11
- 关联：ADR-002（解锁流程）、ADR-003（备份）

## 背景

密盒 BoxKey 的全部价值在于静态数据（账号密码、API Key）的保密性。自用单机 App，无服务器，威胁模型主要是：手机丢失/被借用、 adb 提取私有目录、其他 App 滥用（本 App 不暴露任何 Provider/接口）。

## 决定

采用「**硬件主密钥 + 数据库密钥（DEK）双层包裹**」方案：

1. **DEK**：首次建库时用 `SecureRandom` 生成 256 位随机密钥，作为 SQLCipher 的数据库 passphrase，加密整个 Room 数据库。
2. **Keystore 包裹**：在 Android Keystore 中生成 AES-256-GCM 硬件密钥（不可导出），并设置：
   - `setUserAuthenticationRequired(true)`（授权有效期模式，见 ADR-002）；
   - `setInvalidatedByBiometricEnrollment(true)`（生物识别录入变更即失效，防止新增陌生指纹）。
   用它加密（wrap）DEK，密文存于 `VaultMeta`。
3. **主密码包裹**：用 PBKDF2-HMAC-SHA256（600,000 次迭代、16 字节盐）从主密码派生 KEK，同样包裹一份 DEK，作为生物识别不可用时的兜底解密路径。

三份东西持久化在 `VaultMeta` 表：KDF 参数、盐、keystore 包裹版 DEK 密文、主密码包裹版 DEK 密文。

## 后果

- **改主密码零成本**：只需用新密码重新包裹 DEK，数据库本身不动，无需重加密全部数据。
- **换主密码后旧密码仍能解开旧备份**：备份文件自成体系（ADR-003），与库内 KDF 参数无关。
- **生物识别录入变更不会锁死**：Keystore 密钥失效后，主密码路径仍可解出 DEK，解锁后自动重建 Keystore 密钥并重新包裹。
- **数据库密文不依赖主密码强度以外的东西**：即使私有目录被整体拷走，攻击者面对 SQLCipher 密文 + 两层包裹的 DEK。
- 代价：引入 SQLCipher 原生依赖；Keystore 行为碎片化需真机验证（各 OEM 的 StrongBox/TEE 实现差异）。

## 被否决的备选

- **纯主密码派生加密**：换密码需重加密整库；但换机/多设备恢复更简单（备份与库用同一套机制）。被否，因选择 Keystore 方案换密码体验更好，且备份已独立解决跨机问题。
- **Jetpack Security (EncryptedSharedPreferences/EncryptedFile)**：官方已弃用该库；且只适合小文件，不适合数据库整库加密。
- **明文 Room + 应用层字段加密**：实现分散、容易漏字段，审计性差。
