# Mistbell Tavern

高性能的 AI 角色扮演 Android 应用。全新的仓库，从零开始。

## 定位

产品主张：**可以玩的角色扮演，长对话里说过的事不会丢。**

设计原则：**让机制存在，让机制背后的技术消失。** 玩家直接进入故事，在需要时看见可选行动、相关状态和行动后果，不必先「开启玩法」。见[故事内交互设计原则](docs/architecture/story-experience.md)。

会话长期记忆是底座；在此之上做可玩性：分支叙事与揭示、数值与状态、判定、宿主内置的界面控件。
数值与状态由规则结算或玩家写入，模型只提意图、不直写（见 `docs/adr/0005-playability-direction.md`）。
顺序上记忆优先：M3 先把记忆评测做稳，玩法主体排在 M4 之后。

面向的是没用过 SillyTavern 的用户：默认层优先，界面与概念不按酒馆组织；玩法界面按游戏 HUD 设计，不按酒馆状态栏。
SillyTavern 互通保留，但它是**导入导出适配器**，不是架构核心。

第三方扩展是沙箱里的贡献者，只能往回合账本里添带出处的条目；默认层不感知扩展的存在。

## 明确不做

- 简洁 / 高级双模式与能力闸门（本仓库只有一种形态）
- 任意第三方代码、反射与字节码改写、扩展自带网络与界面（第三方扩展只在沙箱里通过受限扩展点运行，见 `docs/adr/0003-extension-boundary.md`）
- 模型直写的变量树与状态内核（数值与状态由规则结算或玩家写入，模型只提意图，见 `docs/adr/0005-playability-direction.md`）
- 自绘渲染引擎、litehtml、WebView HTML 界面与桥（正文只留一条 Markdown 渲染路径；玩法界面由宿主内置控件渲染，见 `docs/adr/0005-playability-direction.md`）
- 群聊（可后置）、Agent 运行时、发现页、跨会话记忆
- 从旧仓库迁移用户数据（旧仓库的 `feature` 分支已打 tag `checkpoint/20261204-pre-rewrite`）

## 里程碑

| 段 | 内容 | 验收 |
|---|---|---|
| M0 | 仓库骨架、质量门、CI、Room v1、手工 DI | `checkAll` 绿，空壳能装进模拟器 |
| M1 | 角色 CRUD、ST 卡导入导出、提供商配置、单轮流式聊天、注入溯源设计、最小评测夹具 | 一张酒馆卡导入后能流式对话 |
| M2 | 世界书（独立系统）、宏引擎、提示词装配、token 预算 | 导入的卡带世界书按关键词触发；导出能被酒馆读回 |
| M3 | 会话记忆（抽取 / 生命周期 / 注入 / 可见）、评测扩到 12 会话、真实模型录制 | 带数字的基线报告 |
| M4 | 分支叙事与揭示（消息树、活跃路径、选项内嵌）、导入导出中心、备份、皮肤级主题、设置收尾、发布 | 首个可发布版本；选项解析成功率与采纳后矛盾率有基线 |
| M5 | 玩法：状态模型（规则结算与玩家写入）、内置判定、宿主内置界面控件；扩展宿主与扩展点 v1 | 状态写错率与旧值回潮率有基线；判定结果被叙事遵守率有基线；扩展沙箱 spike 有结论 |

## 质量门

本地与 CI 同门，一条命令跑全部检查：

```bash
./gradlew checkAll
# = assembleDebug + testDebugUnitTest + detekt + ktlintCheck + licenseGuard
```

- **detekt / ktlint**：新仓库没有基线，存量告警为零，新代码零容忍。
- **licenseGuard**：依赖许可证出现 GPL/AGPL/AFFERO/SSPL 即失败（正则用 `[^A-Za-z]GPL` 窄化，避免误伤 LGPL）。
- **Room**：`exportSchema = true`，每个版本都要有迁移与迁移测试；不使用 `fallbackToDestructiveMigration`。

## 环境要求

- JDK 17+
- Gradle 9.4.1（`gradlew` 自动获取）
- compileSdk 37 / minSdk 26 / targetSdk 37（Android 17）
- 不需要 NDK 与 CMake

## 目录

```
app/src/main/java/com/mistbell/tavern/
├── data/local/          # Room：AppDatabase / entity / dao / Migrations
├── data/avatar/         # 立绘文件：原子写入、旧图认领、中断后清扫
├── data/repository/     # 数据仓库（角色、聊天、提供商、世界书、设置）
├── data/interop/        # ST 卡格式：PNG 编解码、卡解析与导出、世界书解析与规范化导出
├── data/worldbook/      # 世界书触发匹配与 token 预算
├── data/secure/         # SecretStore（Android Keystore）
├── data/prompt/         # 提示词装配、注入溯源与宏渲染
├── network/             # 自研 LlmClient（SSE 流式）
├── di/                  # AppContainer 手工依赖注入
└── ui/                  # Compose 页面（character / chat / settings）、ViewModel、theme
docs/adr/                # 架构决策记录（0001–0005）
docs/architecture/       # 架构设计文档（回合账本、架构图、增量吸收、可玩性）
docs/legacy/             # 从旧仓库带过来的决策依据，只读
```

## legacy 文档

`docs/legacy/` 里是从旧仓库原样带过来的三份文件，**只读、不要改写**：

- `FOUNDATION.md`：SillyTavern 互通格式要点（世界书 `position` 枚举、`probability` 0–100、
  entries 数组 vs uid map、`ccv3`+`chara` 双 chunk 等），重写互通层时直接当规格用。
- `HANDOFF.md`：旧仓库的交接说明，含"已经试过、不要再做的事"清单与录制 / 回放命令。
- `MEMORY_EVAL.md`：会话记忆评测方法论（三种证据分开、探针与事实零词面重合、改提示词必须重录）。

## 许可证

MIT。许可证红线：SillyTavern（AGPL）的代码不可引入，只能按其格式与协议做互操作。
