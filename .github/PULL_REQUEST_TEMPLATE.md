## 变更说明

<!-- 简述本次 PR 解决的问题或新增的能力 -->

## 变更类型

- [ ] Bug 修复
- [ ] 新功能 / 体验优化
- [ ] 安全加固
- [ ] 文档 / 工程化改进

## 自查清单

- [ ] `./gradlew :app:testDebugUnitTest` 全量单测通过
- [ ] `./gradlew :app:lintVitalRelease` 零错误且无新增 Kotlin 编译警告
- [ ] 如修改了 `app/src/main/assets/lan/`，已运行 `node --check app/src/main/assets/lan/app.js` 与 `node tools/verify-lan-crypto.mjs`
- [ ] 无 `innerHTML` 拼接用户数据、无硬编码密钥/个人域名/闭源追踪依赖
- [ ] 如修改了 Room 数据库表结构，已补充 `Migration` 并更新 `app/schemas/`
