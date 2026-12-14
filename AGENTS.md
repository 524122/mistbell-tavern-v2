# AGENTS.md

高性能的 AI 角色扮演 Android 应用（Kotlin + Compose + Room）。定位以 `README.md`「定位」为准：可以玩的角色扮演，长对话里说过的事不会丢；数值与状态由规则结算或玩家写入，模型只提意图、不直写；玩法界面由宿主内置控件渲染，按游戏 HUD 设计（见 `docs/adr/0005-playability-direction.md`）。M0 骨架与质量门已完成；M1（角色 CRUD、ST 卡导入导出、提供商配置、单轮流式聊天、注入溯源、最小评测夹具）已实现，后续按 `README.md` 的 M2–M5 推进：M3 记忆优先，M4 段内做分支叙事与揭示并发布首个版本，M5 做状态模型、判定、界面控件与扩展宿主。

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
  - `data/local/` — Room：`AppDatabase`、entity、dao、`Migrations`
  - `data/avatar/` — 立绘文件：原子写入、旧 `{id}.png` 认领、中断后清扫
  - `data/repository/` — 数据仓库（角色、聊天、提供商、世界书、设置）
  - `data/interop/` — ST 卡格式：PNG 编解码、卡解析与导出、世界书解析与规范化导出
  - `data/worldbook/` — 世界书触发匹配（关键词、次键门控、概率、扫描深度）与 token 预算
  - `data/secure/` — `SecretStore`：敏感值放 Android Keystore
  - `data/prompt/` — 提示词装配、注入溯源与宏渲染
  - `network/` — 自研 `LlmClient`（SSE 流式）
  - `di/` — `AppContainer` 手工依赖注入
  - `ui/` — Compose 页面（角色列表/编辑、聊天、设置）与 ViewModel；`ui/theme/` 主题
- `app/src/test/java/` — 本地 JVM 单测，夹具在 `app/src/test/resources/fixtures/`；`app/src/androidTest/` — 设备侧测试（Room 迁移测试、导入导出端到端测试）
- `app/schemas/` — Room 导出的 schema（KSP 输出），改版本就要提交
- `config/detekt/detekt.yml` — detekt 配置：在默认配置上只放宽 Composable 函数命名
- `.github/` — `ci.yml`、Android SDK 复合 action、`gradle-step.sh`
- `docs/legacy/` — 旧仓库带来的三份文档，**只读，不要改写**
- `docs/adr/` — 架构决策记录：0001 扩展机制边界（已由 0003 回答）、0002 回合账本架构、0003 扩展边界、0004 增量吸收、0005 可玩性方向；0002–0005 均已选定
- `docs/architecture/` — 架构设计文档：回合账本（`turn-ledger.md`）与架构图（`diagrams.md`）、增量吸收、可玩性评估 / 决策表 / 评测口径

## 代码约定

- Kotlin 官方风格（`kotlin.code.style=official`），4 空格缩进。行宽：detekt 的 MaxLineLength 按 **120** 报，ktlint 按 `.editorconfig` 的 **140** 报——新代码一律不超过 120。
- Compose 组件函数用 PascalCase；`material3.*` 这类通配导入是允许的（对应 ktlint 规则已在 `.editorconfig` 关闭）。
- 依赖注入手工做，不引 Hilt。需要容器的地方从 `(application as MistbellApplication).container` 取，不要加全局单例。
- 网络只有一套 OkHttp 栈；LLM 请求走自研 `LlmClient`，不引第二套 HTTP 客户端。
- Room：`exportSchema = true`，从 schema v1 起步；每个版本都要有迁移与迁移测试；**不用 `fallbackToDestructiveMigration`**，它会在漏迁移时静默清库。
- 注释与 KDoc 用中文，写"为什么"，尤其是从旧仓库带过来的教训。这是本仓库的既有风格。

## 扩展

- 第三方扩展只在沙箱里通过受限扩展点运行；扩展代码只经 `extension/` 的 `GuestRuntime` 进核心，不直接碰 Room、OkHttp、Keystore。
- 新增或改动扩展点要先写 ADR。当前边界见 `docs/adr/0003-extension-boundary.md` 与 `docs/adr/0004-incremental-absorption.md` 的「与 ADR-0003 的边界」。
- `licenseGuard` 只扫 Gradle 依赖，扫不到用户安装的扩展包；清单里的 `license` 字段只是展示，不构成审计。

## 测试

- JUnit 4 + `kotlinx-coroutines-test`（`runTest`）。范例：`SettingsRepositoryTest` 用手写假 DAO 做纯 JVM 回归，不用 Robolectric。
- JVM 单测没有 Android 运行时：未 stub 的框架方法返回默认值（`returnDefaultValues = true`），不要指望它们抛异常。
- 流式客户端用 `mockwebserver`（Apache-2.0）做本地假服务器，不打真实模型端点、不需要密钥。
- 设备侧测试：`:app:connectedDebugAndroidTest` 只在模拟器上跑（本机有多台设备时用 `adb -s emulator-XXXX` 定向）。这个任务结束时会卸载被测包。
- 真机实测不卸载应用，也不执行 `adb uninstall`、`pm clear`、`-wipe-data`。角色、聊天和密钥都在这台机器上。覆盖安装用 `adb install -r -t`，装完用 `am instrument` 跑指定测试类。测试库用单独文件名，不动用户的 `mistbell.db`。
- 新行为都要配单测。

## 质量门

- detekt 1.23.8 / ktlint 12.1.1 **没有基线**：存量告警为零，新代码零容忍。
- `licenseGuard` 扫依赖许可证报告，出现 GPL / AGPL / AFFERO / SSPL 即失败（正则用 `[^A-Za-z]GPL` 窄化，避免误伤 LGPL）。它依赖 `:app:generateLicenseReport`，该任务与配置缓存不兼容，含它的构建不会存配置缓存。
- CI 在 push 到 `main` / `master` / `feature` 以及 PR 时运行与 `checkAll` 等价的四步；Android 平台包必须写 `platforms;android-37.0`，不带小版本号的包在稳定通道里不存在。
- `kotlinx-serialization-json` 必须 ≥ 1.9.0：Room 2.8 的迁移 bundle 用到 1.8 才有的序列化 API，版本低了会在设备上抛 `AbstractMethodError`（JVM 单测发现不了）。

## 红线

- 许可证：SillyTavern 是 AGPL，只按它的格式与协议做互操作，不引入也不抄它的代码；加依赖前先确认许可证。
- `docs/legacy/` 只读。`FOUNDATION.md` 的互通格式要点当规格用，不要顺手"修正"。
- 密钥分两处，都不入库：评测与录制走环境变量（`MISTBELL_EVAL_*`）；应用内的提供商 key 走 `data/secure/SecretStore`（Android Keystore），不落 Room。`local.properties`、`*.db`、`*.keystore`、`.e2e/` 已在 `.gitignore`。
- `AndroidManifest.xml` 里 `allowBackup="false"` 是有意的：数据只留在本机。
- `usesCleartextTraffic="true"` 也是有意的：用户常把模型服务放在本机或局域网的 `http://` 地址上，targetSdk ≥ 28 默认禁止明文会直接连不上。代价是明文流量不加密，别为了"更安全"把它去掉。

## 分支与提交

- 默认分支 `main`，远程 `origin` 是 `524122/mistbell-tavern-v2`（私有）；不要直接推 `main`，走功能分支加 PR。
- 每实现一个功能就新建分支：从它依赖的基线拉出，不把下一个功能继续提交到上一个功能分支。
- 该功能提交完成后，只推送这一个分支，并按这个分支开 PR。不把多个功能并成一次上传。
- **推送和开 PR 之前，先在模拟器上核实功能真的正常**：装那个分支的包，走一遍受影响的操作，
  看真实界面与真实请求（假端点的请求体、库里的记录），不是只看单测绿。
  核实不了就写清楚「这一项没法在设备上验」，别把没验过的说成验过。
- 旧仓库用 Conventional Commits（如 `feat(memory): 改口对照并收紧旧说法注入`），沿用。

## 动记忆之前

`docs/legacy/HANDOFF.md` 有"已经试过、不要再做的事"清单和评测命令，`docs/legacy/MEMORY_EVAL.md` 是评测方法论。改了抽取或对照提示词必须重录再回放，否则回放会因提示词摘要不一致直接失败。

## 本机工具可用性（2026-12-12 实测）

只记这台机器上实际验过的事实。工具、版本或 MCP 状态变了就改这里，别让旧结论一直留在文件里。

- Codex：`codex-local` MCP 在 2026-12-12 的会话里没有暴露任何工具（`tool_search` 查不到），用之前先确认。CLI（v0.177.1，`codex.cmd`）在 Windows 上沙箱 exec 起不来（`orchestrator_helper_exit_nonzero`），要让 Codex 读代码就把源码内联进提示词、走 stdin，并且要带 `-c 'approval_policy="never"'`，否则非交互 exec 会被审批拒绝。
- 自定义 agent 的系统提示不能用 `agent_update` 改（运行时报 `Custom Agent systemPrompt must be edited in canonical agent.md`）。要直接改 `C:\Users\20109\.minimax\agents\<name>\agent.md` 的正文，保留 frontmatter 和 `x-mavis` 块——整文件重写会丢掉显示名和头像。
- `adb` 驱动界面：`uiautomator dump` 的 bounds 在 PowerShell 里算点击坐标必须先 `[int]` 转换，否则会变成字符串拼接；截图走 `adb shell screencap -p` + `adb pull`，不要用 `>` 重定向二进制。
- 模拟器（Pixel_10 AVD）：后台任务有运行时限（这次 1800 秒后被关），长时间测试要留意。Gboard 处于浮动键盘状态时不占底部，会把「键盘遮挡输入栏」这类问题掩盖掉，`adb shell pm clear com.google.android.inputmethod.latin` 可复位——只对模拟器用，真机规则见「测试」。
