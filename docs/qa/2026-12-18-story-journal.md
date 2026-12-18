# 阶段 8 · 故事记录与界面验收记录

- 日期：2026-12-18
- 分支：`feat/story-journal`（从 `main` `45d51cc` 拉出）
- 目标：按 [NEXT_PHASE.md](../NEXT_PHASE.md) 阶段 8，把「故事现场 / 故事记录 / 创作与设置 / 幕后详情」四个入口落到界面上，
  核对属性单位与上限、隐藏未揭示内容，并保证窄屏与键盘弹起时正文、输入、滚动与返回照常可用。
- 设计说明：[阶段 8 设计说明](../architecture/story-journal.md)

## 用户可见变化

- 聊天页顶栏「更多」里原来的「记得 N」与「注入溯源」换成**故事记录**与**幕后详情**两块面板。
- **故事记录**：经历（做过什么、按发生顺序）、已知线索、状态变化（写清旧值 → 新值与取值范围）、判定历史，以及记得的事（可查看、可锁定）。
- **幕后详情**：这次装配的预算占用、注入溯源（每段的出处、原文与 token）、判定明细（讲过没有）、原始记忆；
  只给玩家看、没进提示词的状态照写「命中但没注入」。
- 故事现场多一行「最近后果」：上一次规则行动的结果句。
- 两块面板互斥，同时开会把消息区挤没；面板限高、在面板内滚动，不盖住输入栏。

## 代码与数据变化

| 位置 | 变化 |
|---|---|
| `capability/PlayRecord.kt`（新） | 路径事实：状态写入、判定、场景转换、行动四类 |
| `capability/StoryJournal.kt`（新） | 把路径事实整理成四段：经历、已知线索、状态变化、判定历史。纯函数，不依赖 Android |
| `capability/scene/PlayFold.kt` | `PlaySnapshot` 增加 `records`：当前路径上的事实，按发生顺序 |
| `data/repository/PlayHistory.kt`（新） | `orderedByPath`（按活跃路径排序、别的分支不出现）与 `toPlayRecord`（行 → 路径事实） |
| `data/repository/PlayRepository.kt` | 读快照时用同一批行、同一条路径算出路径事实，不额外查库 |
| `ui/chat/BehindDetails.kt`（新） | 幕后详情的纯逻辑：预算、溯源段落、判定明细、原始记忆 |
| `ui/chat/StoryJournalPanel.kt`、`BehindPanel.kt`（新） | 两块面板：限高、在面板内滚动 |
| `ui/chat/ChatBarCopy.kt`、`ChatTopBar.kt` | 菜单项换成故事记录与幕后详情 |
| `ui/chat/ChatScreen.kt` | 接上两块面板；故事现场显示最近后果；移除旧的记忆面板与溯源面板 |
| `ui/chat/ChatViewModel.kt` | 状态增加 `journal`、`checks`、`contextTokens`、`recentOutcome` |

**未改 Room 表结构**（仍为 v9，无迁移），未加依赖，未改玩法规则与结算逻辑。

## 自动化验证

| 项 | 命令 | 结果 |
|---|---|---|
| 全量质量门 | `.\gradlew.bat checkAll --console=plain` | BUILD SUCCESSFUL（assembleDebug + JVM 单测 + detekt + ktlintCheck + licenseGuard） |
| 静态检查 | `.\gradlew.bat :app:detekt :app:ktlintCheck --console=plain` | 通过（零告警） |
| 新增单测 | `.\gradlew.bat :app:testDebugUnitTest --tests "com.mistbell.tavern.capability.StoryJournalTest" --tests "com.mistbell.tavern.data.repository.PlayRepositoryRecordsTest" --tests "com.mistbell.tavern.ui.chat.BehindDetailsTest" --tests "com.mistbell.tavern.ui.chat.ChatBarCopyTest" --console=plain` | 19 个用例通过 |

新增测试覆盖：

- `StoryJournalTest`：经历按顺序且用定义里的行动名；状态变化写「旧值 → 新值（0–100）」；已知线索只列已揭示的键；
  判定历史照抄宿主那句；结果句本身以行动名开头时不重复前缀；空段落不出现；普通卡没有线索段。
- `PlayRepositoryRecordsTest`：路径事实只含当前分支；根锚定的事实各分支共享；按路径位置再按行 id 排序。
- `BehindDetailsTest`：预算给出已用与上限；段落给出出处、原文与 token；命中却没注入的段落写明；判定标出讲过没有；
  原始记忆给出原话与状态；没有发过消息时不编内容。
- `ChatBarCopyTest`：菜单文案与收起态。

## 模拟器核对

设备：Pixel_10 AVD（`emulator-5554`，Android 17 / API 37）。真机 `VOUSAA9DK7NBV8OV` **未安装、未卸载、未清数据**。
装本分支 debug 包（`adb -s emulator-5554 install -r -t`），配置假提供商 `fake` / `http://127.0.0.1:18080/v1` / `fake-model`，
`adb reverse tcp:18080 tcp:18080` 接本地假 SSE 端点（不连真实模型）。库内记录用 `run-as` 拉 `databases/mistbell.db` 后用 Python `sqlite3` 核对。

| 步骤 | 操作 | 界面实际看到 | 库内记录 |
|---|---|---|---|
| 1 进店 | 角色列表点《雨夜书店 · 开始》 | 场景「雨夜书店」、角色林岚、开场白只出现一次；行动行只有「翻看旧账本」「进入森林」 | `story_bindings` 1 条（`builtin.rainy-bookstore` v1，摘要 `3e1c4b7e…7363`）；`messages` 1 条助手开场白 |
| 2 翻账本 | 点「翻看旧账本」 | 状态行「钟声线索 有」、提示「已发现：钟声线索」；模型回复「雨水顺着屋檐落下。」并带两个叙事选项；行动行缩到只剩「进入森林」 | `play_entries`：`cell clue_bell=true` @2、`action bookstore.look_ledger` @2；请求体 1 条 |
| 3 进森林 | 点「进入森林」 | 场景变「森林岔路」；行动行出现「辨认足迹 · 感知检定，失败消耗 5 点体力」「循着足迹走去」「沿溪流走」 | `scene bookstore→forest` @4、`action bookstore.enter_forest` @4 |
| 4 辨认足迹 | 点「辨认足迹」 | 结果句「辨认足迹：掷出 9，调整 +8，难度 12，成功。」只出现一次；提示「已发现：足迹」；故事现场多一行「最近后果：辨认足迹：掷出 9，调整 +8，难度 12，成功。」 | `check` @6（roll 9、难度 12、调整 8、success=1）、`action forest.read_tracks` @6（结果句）、`ack` @7 |
| 5 故事记录 | 更多 → 故事记录 | 经历：翻看旧账本、雨夜书店 → 森林岔路、进入森林、辨认足迹：掷出 9…；已知线索：钟声线索 有；状态变化：钟声线索 没有 → 有；判定历史：辨认足迹：掷出 9…；记忆：还没有记住的事 | 与 `play_entries` 的 7 行一一对应（cell/action/scene/action/check/action/ack） |
| 6 幕后详情 | 更多 → 幕后详情 | 预算「约 383 / 8192 token」；角色设定（角色卡：林岚）120 token；对话示例 30 token；当前状态（玩法状态）17 token；判定（玩法状态）；本轮输入（用户）辨认足迹 4 token；「当前状态 · 只给玩家看：足迹 true · 4 token · 命中但没注入」；历史消息逐条带 token；判定明细「辨认足迹：掷出 9…（已讲过）」 | 溯源与库里的消息、玩法记录对得上 |

说明：`uiautomator dump` 只报屏幕内可见的节点，面板下方的内容是**在面板内上滑后**核对的（判定历史与记忆段在面板底部）。

## 设备上发现并修掉的问题

**行动名重复。** 故事记录的「经历」里出现「辨认足迹：辨认足迹：掷出 9，调整 +8，难度 12，成功。」：
结果句本身以行动名开头，又拼了一次行动名。改成「结果句已经以行动名开头时就不再加前缀」，
并补了单测（`anActionSentenceThatNamesTheActionIsNotRepeated`）。修完重新装机复验，界面显示正常。

## 复验：PR #44 分支单独构建

阶段 8 的提交一度落在并行会话的 `fix/scene-fail-closed` 分支上，后来把改动迁回 `feat/story-journal` 并重建 PR（#44）。
迁完之后，用**只含本分支改动**的干净树单独构建、单独装机，在模拟器上把同一条路重走一遍：

| 步骤 | 界面实际看到 | 库内记录 |
|---|---|---|
| 进店 → 翻看旧账本 → 进入森林 → 辨认足迹 | 结果句「辨认足迹：掷出 9，调整 +8，难度 12，成功。」只出现一次；「最近后果」一行同文案 | `play_entries` 7 行（cell/action/scene/action/check/action/ack，锚点 2/2/4/4/6/6/7），与 `messages` 7 条对得上 |
| 故事记录 | 经历、已知线索「钟声线索 有」、状态变化「钟声线索 没有 → 有」、判定历史「辨认足迹：掷出 9…」四段齐全；记忆段显示「还没有记住的事」 | 逐行对得上 `play_entries` |
| 幕后详情 | 预算「约 371 / 8192 token」、角色设定 120 token、对话示例 30 token、当前状态 17 token、「足迹 true · 4 token · 命中但没注入」、历史消息逐条 token、判定明细「（已讲过）」 | 溯源与库里的消息、玩法记录对得上 |
| 键盘弹起 | Gboard 实占底部（非浮动）：输入栏与发送按钮仍在键盘上方，面板内容可读、在面板内可滚 | —— |

`checkAll` 也在只含本分支改动的干净树上重跑过一次，BUILD SUCCESSFUL；CI 的「Build & Verify（质量门）」为 pass。

## 清理

卸载模拟器上的 `com.mistbell.tavern`，删除 `adb reverse` 映射，关闭本地假端点与 `emulator-5554`。真机未动。

## 未验证项与边界

- **创作与设置没有重排**：角色、开场白、世界书、提供商、导入导出与外观沿用既有入口，本阶段只算「已存在」，不算「已改造」。
- **经历只记玩法事实**：自由对话与叙事选项不写玩法表，因此不出现在经历里；完整故事时间线属阶段 9。
- **世界书触发原因**目前只能看到命中的段落与原文，没有单独的关键词视图。
- **窄屏与键盘**：本轮在 Pixel_10 AVD（1080×2424）上核对过面板滚动与输入栏不被盖住（复验时键盘是实占底部的）；更窄的机型与浮动键盘下的表现沿用阶段 1、2 的既有结论，本轮未另外测。
- **真实模型**：本阶段不涉及模型行为，没有新的真实模型证据；阶段 7 的基线未变（装置与规则没动）。
