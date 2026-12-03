# AGENTS.md

高性能的 AI 角色聊天 Android 应用（Kotlin + Compose + Room）。当前在 M0：只有骨架与质量门，业务功能按 `README.md` 的 M1–M4 推进。

## 命令

用 Gradle wrapper 执行：Linux / macOS 用 `./gradlew`，Windows 用 `.\gradlew.bat`（PowerShell 5.1 不要用 `&&`，用 `;`）。

- 全量质量门（本地与 CI 同门）：`./gradlew checkAll`
  等于 `:app:assembleDebug` + `:app:testDebugUnitTest` + `:app:detekt` + `:app:ktlintCheck` + `licenseGuard`
- 单项：`./gradlew :app:assembleDebug`、`:app:testDebugUnitTest`、`:app:detekt`、`:app:ktlintCheck`、`licenseGuard`
- 只跑一个测试类：`./gradlew :app:testDebugUnitTest --tests "com.mistbell.tavern.data.repository.SettingsRepositoryTest"`
- 环境：JDK 17、Gradle 9.4.1（wrapper 自动获取）、compileSdk 37 / minSdk 26 / targetSdk 37；不需要 NDK 与 CMake。

提 PR 前 `checkAll` 必须全绿。

## 目录

- `app/src/main/java/com/mistbell/tavern/` — 全部源码（包名 `com.mistbell.tavern`）
  - `data/local/` — Room：`AppDatabase`、entity、dao
  - `data/repository/` — 数据仓库
  - `di/` — `AppContainer` 手工依赖注入
  - `ui/theme/` — Compose 主题
- `app/src/test/java/` — 本地 JVM 单测；`app/src/androidTest/` 目前为空，Room 迁移测试放这里
- `app/schemas/` — Room 导出的 schema（KSP 输出），改版本就要提交
- `config/detekt/detekt.yml` — detekt 配置：在默认配置上只放宽 Composable 函数命名
- `.github/` — `ci.yml`、Android SDK 复合 action、`gradle-step.sh`
- `docs/legacy/` — 旧仓库带来的三份文档，**只读，不要改写**
- `docs/adr/` — 架构决策记录（当前只有 ADR-0001：扩展机制边界，状态待决）

## 代码约定

- Kotlin 官方风格（`kotlin.code.style=official`），4 空格缩进，行宽 140（`.editorconfig`，与 detekt 对齐）。
- Compose 组件函数用 PascalCase；`material3.*` 这类通配导入是允许的（对应 ktlint 规则已在 `.editorconfig` 关闭）。
- 依赖注入手工做，不引 Hilt。需要容器的地方从 `(application as MistbellApplication).container` 取，不要加全局单例。
- 网络只有一套 OkHttp 栈；LLM 请求走自研 `LlmClient`，不引第二套 HTTP 客户端。
- Room：`exportSchema = true`，从 schema v1 起步；每个版本都要有迁移与迁移测试；**不用 `fallbackToDestructiveMigration`**，它会在漏迁移时静默清库。
- 注释与 KDoc 用中文，写"为什么"，尤其是从旧仓库带过来的教训。这是本仓库的既有风格。

## 测试

- JUnit 4 + `kotlinx-coroutines-test`（`runTest`）。范例：`SettingsRepositoryTest` 用手写假 DAO 做纯 JVM 回归，不用 Robolectric。
- JVM 单测没有 Android 运行时：未 stub 的框架方法返回默认值（`returnDefaultValues = true`），不要指望它们抛异常。
- 新行为都要配单测。

## 质量门

- detekt 1.23.8 / ktlint 12.1.1 **没有基线**：存量告警为零，新代码零容忍。
- `licenseGuard` 扫依赖许可证报告，出现 GPL / AGPL / AFFERO / SSPL 即失败（正则用 `[^A-Za-z]GPL` 窄化，避免误伤 LGPL）。它依赖 `:app:generateLicenseReport`，该任务与配置缓存不兼容，含它的构建不会存配置缓存。
- CI 在 push 到 `main` / `master` / `feature` 以及 PR 时运行与 `checkAll` 等价的四步；Android 平台包必须写 `platforms;android-37.0`，不带小版本号的包在稳定通道里不存在。

## 红线

- 许可证：SillyTavern 是 AGPL，只按它的格式与协议做互操作，不引入也不抄它的代码；加依赖前先确认许可证。
- `docs/legacy/` 只读。`FOUNDATION.md` 的互通格式要点当规格用，不要顺手"修正"。
- 密钥只走环境变量，不入库。`local.properties`、`*.db`、`*.keystore`、`.e2e/` 已在 `.gitignore`。
- `AndroidManifest.xml` 里 `allowBackup="false"` 是有意的：数据只留在本机。

## 分支与提交

- 默认分支 `main`，远程 `origin` 是 `524122/mistbell-tavern-v2`（私有）；不要直接推 `main`，走功能分支加 PR。
- 旧仓库用 Conventional Commits（如 `feat(memory): 改口对照并收紧旧说法注入`），沿用。

## 动记忆之前

`docs/legacy/HANDOFF.md` 有"已经试过、不要再做的事"清单和评测命令，`docs/legacy/MEMORY_EVAL.md` 是评测方法论。改了抽取或对照提示词必须重录再回放，否则回放会因提示词摘要不一致直接失败。
