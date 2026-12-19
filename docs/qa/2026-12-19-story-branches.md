# 阶段 9 · 分支与重新选择验收记录

- 日期：2026-12-19
- 分支：`feat/story-branches`（从 `main` `68e0889` 拉出）
- 目标：按 [NEXT_PHASE.md](../NEXT_PHASE.md) 阶段 9，支持回看选择点、从过去消息创建分支、
  重新选择、重新生成、切换和重启恢复，并保留原路径。
- 设计说明：[阶段 9 实现说明](../architecture/story-branches.md)

## 用户可见变化

- **消息区只显示当前分支**：别的分支不在正文里，玩家读到的就是自己在走的那条路。
- **输入栏上方多一个「分支」入口**：有别的路或能重新生成时才出现，入口上带分叉点数量。
- **分支面板**里能做三件事：
  - **切过去**：换到兄弟分支，状态、场景、判定随之切换，原来那条路还在；
  - **从这里重选**：回到玩家某句话之前，说一句别的就是另一条路；
  - **重新生成**：角色回复再来一次，旧回复留在库里，随时能切回去。
- **「记得 N」与记忆面板只算当前分支上还记得的事**。
- 切分支、切回、重启后都停在玩家最后选的那条路上。

## 代码与数据变化

| 位置 | 变化 |
|---|---|
| `data/chat/BranchTree.kt`（新） | 路径、可回看的点、分支末端。纯函数，不碰 Room |
| `data/repository/ChatBranches.kt`（新） | `ChatRepository.setActiveLeaf`：切叶，不删消息 |
| `host/TurnRunner.kt` | `SendRequest.regenerateFromMessageId`：沿用已落库的用户消息重发，新回复成为旧回复的兄弟；这一轮不重新抽取记忆 |
| `ui/chat/ChatBranchFlow.kt`（新） | 切分支、回选择点之前、重新生成三个动作 |
| `ui/chat/BranchPanel.kt`、`BranchCopy.kt`（新） | 分支面板与文案 |
| `ui/chat/ChatPanels.kt`、`ChatPanelsState.kt`（新） | 三块面板的开合：一次只开一块 |
| `ui/chat/ChatViewModel.kt` | 状态加 `branchPoints`、`canRegenerate`、`branchNotice`；消息区改成当前路径；`branchMemories()` 按路径筛记忆 |
| `ui/chat/ChatScreen.kt` | 接上面两块；消息区只渲染当前分支 |

**未改 Room 表结构**（仍为 v9，无迁移），未加依赖，未改玩法规则与结算逻辑。

## 自动化验证

| 项 | 命令 | 结果 |
|---|---|---|
| 全量质量门 | `.\gradlew.bat checkAll --console=plain` | BUILD SUCCESSFUL |
| 静态检查 | `.\gradlew.bat :app:detekt :app:ktlintCheck --console=plain` | 通过（零告警） |
| 新增单测 | `.\gradlew.bat :app:testDebugUnitTest --tests "com.mistbell.tavern.data.chat.BranchTreeTest" --tests "com.mistbell.tavern.data.repository.ChatBranchTest" --tests "com.mistbell.tavern.host.RegenerateTurnTest" --console=plain` | 13 个用例通过 |
| 全量单测 | `.\gradlew.bat :app:testDebugUnitTest --console=plain` | 479 个用例通过 |

新增测试覆盖：

- `BranchTreeTest`：路径按父链走；叶不在库里或链断在中途时没有路径；
  玩家说过的每句话都是可回看的点；角色回复只有有兄弟时才列；兄弟分支里当前那条被标出来；
  分支末端一路走到底；选项块不进摘要。
- `ChatBranchTest`：切叶后活跃路径跟着换；另一条分支的消息不在路径上；
  消息一条都没少；别的会话的消息不能被拿来当前叶。
- `RegenerateTurnTest`：重新生成后同一句玩家话下面挂着两条回复，旧回复还在；
  玩家消息没有重复写；旧回复不再进下一次请求。

## 模拟器核对

设备：Pixel_10 AVD（`emulator-5554`，Android 17 / API 37）。真机 `VOUSAA9DK7NBV8OV` **未安装、未卸载、未清数据**。
装本分支 debug 包，配置假提供商 `fake` / `http://127.0.0.1:18080/v1` / `fake-model`，
`adb reverse tcp:18080 tcp:18080` 接本地假 SSE 端点（不连真实模型）。库内记录用 `run-as` 拉 `databases/mistbell.db` 后用 Python `sqlite3` 核对。

| 步骤 | 操作 | 界面实际看到 | 库内记录 |
|---|---|---|---|
| 1 进店 | 点《雨夜书店 · 开始》 | 场景「雨夜书店」、开场白只出现一次 | `messages` 1 条助手开场白 |
| 2 翻账本 | 点「翻看旧账本」 | 状态行「钟声线索 有」「已发现：钟声线索」；角色回「雨水顺着屋檐落下。」并带两个叙事选项 | `play_entries`：`cell clue_bell=true` @2、`action bookstore.look_ledger` @2 |
| 3 重新生成 | 分支 → 重新生成最后一条回复 | 正文换成「后门外的岔路通向林子…」，旧回复不在正文里；面板出现分叉点，两条回复都在，下面写着「这里还有别的路：」 | `messages` 3（id3 父2、id4 父2，id4 是新回复） |
| 4 切回去 | 面板 → 切过去（旧回复） | 正文换回「雨水顺着屋檐落下。」；提示「已经换到另一条路。原来那条还在，随时能切回去。」；状态行「钟声线索 有」仍在 | 活跃叶 `active_leaf_message_id=3` |
| 5 重新选择 | 面板 → 从这里重选 | 正文退回只剩开场白；「钟声线索 有」消失（状态随路径回退）；行动行回到「翻看旧账本 / 进入森林」 | 活跃叶退回 `messages.id=1` |
| 6 另说一句 | 输入 `look the shelf` 发送 | 正文变成「我：look the shelf」+ 角色回「泥地上很软…」；面板出现玩家话的分叉点，「我：翻看旧账本」可切过去 | `messages` 5（id5 父1，与 id2 兄弟）、id6 父5 |
| 7 切回旧路 | 面板 → 切过去（翻看旧账本） | 正文回到「翻看旧账本」那条路，「钟声线索 有」又出现；另一条路的线索没有串过来 | 活跃叶回到 `messages.id=4` |
| 8 重启 | 杀进程后重新打开 | 仍停在这条分支上，正文、状态、分叉点都对得上 | 活跃叶与界面一致 |

说明：面板在消息区下面，`uiautomator dump` 只报屏幕内可见的节点，
面板下方的内容是**在面板内上滑后**核对的。

## 设备上发现并修掉的问题

**第一处玩家分叉造不出来。** 最初只在「已经有兄弟」的地方给「从这里重选」，
于是玩家自己的话永远造不出第一处分叉——没有分叉就没有按钮，没有按钮就造不出分叉。
改成：**路径上玩家说过的每句话都是一个可回看的点**，回到它之前就能改口；
角色回复仍然只在有兄弟时才列（那是重新生成留下的岔口）。补了单测
（`everyPlayerLineIsAReviewPoint`、`aRegeneratedReplyIsAPointOfItsOwn`）。

## 清理

卸载模拟器上的 `com.mistbell.tavern`，删除 `adb reverse` 映射，关闭本地假端点。真机未动。

## 未验证项与边界

- **没有分支列表页**：只能在当前路径上回看，不能在别的分支之间漫游；切分支要从面板里选。
- **没有删除分支**：删一条路会让引用它的事实与判定失去锚点，留给阶段 10 的备份与恢复一起处理。
- **重新生成只换回复，不换判定**：判定照旧掷一次；换分支后没有那条确认时会重新讲一次结果句。
- **自由对话不产生玩法记录**：分支切换影响提示词历史、玩法折叠与记忆，
  自由对话本身不进玩法表（阶段 8 已记录这条边界）。
- **真实模型**：本阶段不涉及模型行为，重新生成走的是同一条提示词管线；
  阶段 7 的基线不变，本阶段没有新的真实模型证据。
