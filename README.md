# Mistbell Tavern

高性能的 AI 角色聊天 Android 应用。全新的仓库，从零开始。

## 定位

产品主张：**长对话里，早期说过的事在上下文被截断之后，还能不能送进提示词。**
现在做的是会话长期记忆，不是状态内核。

面向的是没用过 SillyTavern 的用户：默认层优先，界面与概念不按酒馆组织。
SillyTavern 互通保留，但它是**导入导出适配器**，不是架构核心。

## 明确不做

- 简洁 / 高级双模式与能力闸门（本仓库只有一种形态）
- 扩展平台、规则包、脚本沙箱、MVU 变量树
- 自绘渲染引擎、litehtml、WebView HTML 界面与桥（只留一条 Markdown 渲染路径）
- 群聊（可后置）、状态内核、Agent 运行时、发现页、跨会话记忆
- 从旧仓库迁移用户数据（旧仓库的 `feature` 分支已打 tag `checkpoint/20261204-pre-rewrite`）

## 里程碑

| 段 | 内容 | 验收 |
|---|---|---|
| M0 | 仓库骨架、质量门、CI、Room v1、手工 DI | `checkAll` 绿，空壳能装进模拟器 |
| M1 | 角色 CRUD、ST 卡导入导出、提供商配置、单轮流式聊天、注入溯源设计、最小评测夹具 | 一张酒馆卡导入后能流式对话 |
| M2 | 世界书（独立系统）、宏引擎、提示词装配、token 预算 | 导入的卡带世界书按关键词触发；导出能被酒馆读回 |
| M3 | 会话记忆（抽取 / 生命周期 / 注入 / 可见）、评测扩到 12 会话、真实模型录制 | 带数字的基线报告 |
| M4 | 导入导出中心、备份、皮肤级主题、设置收尾、发布 | 首个可发布版本 |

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
├── data/local/          # Room（AppDatabase / entity / dao）
├── data/repository/     # 数据仓库
├── di/                  # AppContainer 手工依赖注入
└── ui/theme/            # Compose 主题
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
