# ADR-004: 技术栈 — Kotlin + Jetpack Compose 原生，手动依赖注入

- 状态：已接受（Accepted）
- 日期：2026-09-11

## 背景

自用单平台（Android）App，涉及 Keystore / BiometricPrompt / SQLCipher 等深度系统集成，无跨平台诉求，无团队协作诉求。核心诉求：工具链成熟、安全 API 集成完整、维护心智负担小。

## 决定

| 层 | 选型 | 说明 |
|---|---|---|
| 语言 | Kotlin 2.x | 单语言 |
| UI | Jetpack Compose + Material 3 + Navigation Compose | 单 Activity |
| 架构 | MVVM（ViewModel + StateFlow），Repository 模式 | 标准官方指南 |
| 存储 | Room + SQLCipher（`net.zetetic:sqlcipher-android`） | 密钥方案见 ADR-001 |
| 加密 | `javax.crypto`（AES-GCM/PBKDF2 内置）+ AndroidKeyStore + `androidx.biometric` | 不引入 Tink 等重型库 |
| 网络 | OkHttp（仅连通性测试用） | 单一用途，Ktor 过重 |
| DI | **手动依赖注入**（Application 级 AppContainer） | 项目规模小（约 6 个屏幕、2 类实体），Hilt 的注解处理器/构建复杂度不划算 |
| 异步 | Kotlin Coroutines + Flow | |
| minSdk / targetSdk | 29 / 35 | Android 10+，BiometricPrompt 与现代 API 全覆盖 |

构建：Gradle (Kotlin DSL)，版本目录（`libs.versions.toml`）集中管理依赖。

## 后果

- 全部安全能力走官方/成熟库，踩坑面最小。
- 手动 DI：无代码生成、构建快；代价是依赖图靠约定维护——规模变大（>10 屏）时再评估迁移 Hilt。
- SQLCipher 引入原生 so（体积 +~7MB），自用可接受。

## 被否决的备选

- **Flutter / React Native**：跨平台能力用不上；Keystore/生物识别/SQLCipher 都要绕插件，安全关键路径反而更脆。
- **Hilt**：对当前规模是过度工程（用户未提多端/多人诉求）。
- **Flutter 之后补 iOS**：不在范围内（PRD §6 明确不做 Web/桌面/iOS）。
