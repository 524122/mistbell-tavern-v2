# 阶段 6 · 原创示范故事《雨夜书店》验收记录

- 日期：2026-12-18
- 分支：`feat/story-demo`（从 `main` `bf91827` 拉出）
- 目标：按 [NEXT_PHASE.md](../NEXT_PHASE.md) 阶段 6 与 [场景与行动规则设计](../architecture/scene-actions.md) 把故事内容/规则与通用代码分开，补齐内置故事入口，用无体力与检定的《代班看店》做对照，并走完八步端到端验收。

## 用户可见变化

- 角色列表欢迎区下新增「内置故事」区域，列出《雨夜书店》与《代班看店》两张卡片（标题、简介、「开始」）。
- 只有点「开始」才创建内置角色与会话；《雨夜书店》写入故事绑定并显示场景与行动，《代班看店》是只有对话和记忆的纯聊天卡。
- 重复点「开始」或重启后再点会回到同一角色、同一会话与原有进度，不再造重复角色、不重置状态，也不重复写绑定（绑定本身按 `INSERT IGNORE` 只写一次）。
- 内置故事入口不提供「玩法开关」；无规则卡不出现场景、状态栏、行动行或默认属性。

## 代码与数据变化

- 内容包 `app/src/main/java/com/mistbell/tavern/story/`：
  - `BuiltInStory`：一个内置故事条目（`key`、标题、简介、人物卡、可选 `StoryDefinition`；`hasRules`）。
  - `RainyBookstoreStory`：收纳《雨夜书店》的全部文案、人物卡（林岚，首句「要买书，还是躲雨？」）与 v1 规则定义；故事摘要保持 `3e1c4b7e0fee87907506a670cd445434c847d17148cf7da32866ea0daab97363`。
  - `ShiftCoverStory`：`definition = null` 的纯聊天对照卡（林岚，首句「这周店里要进一批旧书，我一个人搬不完。你这几天哪天有空，来替我看半天店？」）。
  - `BuiltInStories`：只实现 `StoryCatalog`（$`entries`、按 `id + version + digest` 的 `find`），列出与查找逻辑不再散落具体故事内容。
  - 原 `capability/scene/BuiltInStories.kt` 与旧测试已移走；所有测试引用改到 `com.mistbell.tavern.story`。
- 数据层：`PlayRepository` 构造改为必须注入 `StoryCatalog`，生产由 `AppContainer` 传 `BuiltInStories`；数据层不再默认引用某一部具体故事。**未改 Room 表结构**（仍为 v9，无迁移）。
- 宿主入口：新增 `data/repository/StoryLauncher.kt`（`StoryOpener` / `StoryLauncher`）。按 settings 键 `builtin_story.<key>` 找回已有角色（缺失时重建并改写标记），找回或创建会话（标题为故事标题、记忆按用户默认设置），条目有规则定义时调用 `play.bindStory` 写入绑定；未知 key 抛错且不写入。`AppContainer` 新增 `storyLauncher`。
- 界面：新增 `ui/character/BuiltInStorySection.kt`；`CharacterListViewModel` 增加 `storyGateway: StoryOpener?` 与 `startBuiltInStory(key, onOpened)`、`storyError`、`builtInStories`；`CharacterListScreen`/`CharacterListParts` 接入并显示错误。`awaitImportReady` 仍是最后一个参数；AndroidTest 的 `ImportKillTest` 改用具名参数 `awaitImportReady = container::awaitImportRecovery`。

## 自动化验证

| 项 | 命令 | 结果 |
|---|---|---|
| 全量质量门 | `.\gradlew.bat checkAll --console=plain` | BUILD SUCCESSFUL（assembleDebug + JVM 单测 + detekt + ktlintCheck + licenseGuard）；`licenseGuard` 依赖的 `generateLicenseReport` 与配置缓存不兼容，配置缓存条目按预期丢弃 |
| 静态检查 | `.\gradlew.bat :app:detekt :app:ktlintCheck --console=plain` | 通过（零告警） |
| JVM 单测（全量） | `.\gradlew.bat :app:testDebugUnitTest --console=plain`（随 checkAll） | 通过 |
| 新增/调整 JVM 测试 | `:app:testDebugUnitTest --tests "com.mistbell.tavern.story.BuiltInStoriesTest"`、`--tests "com.mistbell.tavern.data.repository.StoryLauncherTest"` | 两个测试类均通过（各 4 个用例） |
| 模拟器设备侧回归 | `adb -s emulator-5554 shell am instrument -w -e class com.mistbell.tavern.DemoStoryFlowTest,com.mistbell.tavern.ActionSettlementTest,com.mistbell.tavern.PlaySettlementTest,com.mistbell.tavern.SceneRecoveryTest com.mistbell.tavern.test/androidx.test.runner.AndroidJUnitRunner` | `OK (8 tests)`（DemoStoryFlowTest 3、ActionSettlementTest 2、PlaySettlementTest 2、SceneRecoveryTest 1） |

新增测试覆盖：

- `BuiltInStoriesTest`（`app/src/test/java/com/mistbell/tavern/story/BuiltInStoriesTest`）：绑定摘要闸门（id/版本/摘要不符即找不到）、初始场景与隐藏键定义、两个条目的规则/纯聊天区分、两张人物卡首句与标签。
- `StoryLauncherTest`：首次进入雨夜书店创建林岚角色与会话、写绑定且关闭时钟可预期；重复进入返回同一角色、会话数仍为 1、绑定写入次数仍为 1；代班看店创建会话与记忆开关但不写绑定、无状态/玩法记录；标记指向已删角色时重建；未知 key 失败且不留下角色、会话或绑定。
- `DemoStoryFlowTest`（真实 Room，库文件独立、结束删除）：从宿主入口进店、开场白只写一次、翻账本得线索、进森林、失败与成功两支（固定种子）、回到书店保留线索与体力/移除森林行动、切分支隔离、关库重开复用同一角色与会话并保留消息/事件/场景/状态/待叙述判定；代班看店无绑定、无场景、无玩法记录。

模拟器：Pixel_10 AVD，Android 17（API 37），1080×2424，density 420。测试库文件独立，未动真机或用户数据。

## 模拟器界面与真实请求核对

在 `emulator-5554` 安装本分支 debug 包与测试包，`pm clear` 后从空库开始；界面配置假提供商 `fake` / `http://127.0.0.1:18080/v1` / `fake-model`（API key 输入占位串，落 Android Keystore），`adb reverse tcp:18080` 连本地假 SSE 服务器（不连真实模型），并记录请求体。库内记录通过 `run-as com.mistbell.tavern` 拉取 `databases/mistbell.db` 后用 Python `sqlite3` 核对。

### 八步流程

| 步骤 | 操作 | 界面实际看到 | 请求体与库内记录 |
|---|---|---|---|
| 1 进店 | 角色列表点「内置故事 · 雨夜书店 · 开始」 | 聊天页场景「雨夜书店」，首句「要买书，还是躲雨？」只出现一次；行动行只有「翻看旧账本」「进入森林」；无玩法开关、无固定探路、无默认属性 | 库内 `characters` 1 条（林岚，卡 JSON 含人物卡全部字段）、`conversations` 1 条（标题「雨夜书店」，`memory_enabled=1`、`play_enabled=0`）、`story_bindings` 1 条（`builtin.rainy-bookstore@1`，摘要 `3e1c4b7e…7363`） |
| 2 发现线索 | 点「翻看旧账本」 | 出现「钟声线索 有」与「已发现：钟声线索」；行动行只剩「进入森林」；角色回复「雨水顺着屋檐落下。」 | 请求含 `system: 当前场景：雨夜书店 / 体力 80 / 钟声线索 true`、历史首句、宿主选项提示、`user: 翻看旧账本`（只一次）；`play_entries` 写入 `cell clue_bell=true`（reason `bookstore.look_ledger`，anchor 2）与 `action bookstore.look_ledger`（anchor 2） |
| 3 进入森林 | 点「进入森林」 | 场景变「森林岔路」；行动行显示「辨认足迹 · 感知检定，失败消耗 5 点体力」「循着足迹走去」「沿溪流走」，第 4 个「返回书店」在横向滚动区外；状态行保留「钟声线索 有」 | 请求状态段变 `当前场景：森林岔路 / 体力 80 / 钟声线索 true`；库内新增 `scene bookstore→forest` 与 `action bookstore.enter_forest`（anchor 4） |
| 4 成功 | 点「辨认足迹」 | 宿主结果句「辨认足迹：掷出 9，调整 +8，难度 12，成功。」只出现一次；提示「已发现：足迹」；行动行仍含「循着足迹走去」 | 请求注入 `CHECK` 段与 `[[check:5]]` 占位符；库内 `check` id5（roll 9、difficulty 12、modifier 8、success=1，anchor 6）、`action forest.read_tracks`（anchor 6）、`ack` id7（anchor 7） |
| 4 失败 | 在模拟器把活跃叶切到消息 5（进入森林后的回复，未辨认足迹），重新进入会话再点「辨认足迹」；此时下一条行动消息 id 为 8，种子掷出 2 | 状态行「体力 75 · 钟声线索 有 · 足迹 没有」；结果句「辨认足迹：掷出 2，调整 +8，难度 12，失败。体力 80 改为 75。足迹 有 改为 没有。」；「循着足迹走去」消失，行动行剩「辨认足迹」「沿溪流走」「返回书店」 | 库内新增 `cell vigor=75`、`cell tracks_visible=false`、`check`（success=0，anchor 8）、`action forest.read_tracks`（anchor 8）；未写入 `clue_bell` 之外的额外线索 |
| 5 中断并继续 | 先写入长回复，点「辨认足迹」后 0.4 秒点「停止」；随后输入 `continue` 并发送 | 中断后状态行已变「体力 75 · 钟声线索 有 · 足迹 没有」，结果句提示「还没讲，下一次回复会补上这次结果。」，半截回复「雨水敲着窗棂。雨水敲着窗」保留；发送 `continue` 后新回复正文末尾补上同一结果句一次，待叙述提示消失 | 库内该行动仍只有 1 条 `check`（id10，success=0）、1 条 `vigor=75`、1 条 `action forest.read_tracks`（id11）；`continue` 的回复落库后新增 1 条 `ack`（path `"10"`，anchor 11），没有新增判定或扣费 |
| 6 回到书店 | 点「返回书店」 | 场景变回「雨夜书店」；行动行只剩「进入森林」，森林行动消失；状态行保留「体力 75 · 钟声线索 有」 | 请求状态段恢复书店场景与已保留状态；库内新增 `scene forest→bookstore` 与 `action forest.return_bookstore` |
| 7 重启 | 再次点「辨认足迹」制造成功判定后停止流式（长回复），`am force-stop` 后重新打开应用并进入角色 | 场景仍「森林岔路」；状态行「体力 75 · 钟声线索 有 · 足迹 没有」；待叙述结果句与提示仍在；历史消息、行动行与停止前半截回复保留 | 从主界面再次点「雨夜书店 · 开始」仍回到同一会话，`characters`/`conversations`/`story_bindings` 计数不变（分别为 2/2/1，含代班看店），消息数 20 不变 |
| 8 重新选择 | 将活跃叶切到消息 1（未翻账本的分支），重新打开会话；再切回原叶（消息 17） | 未翻账本分支：场景「雨夜书店」、无状态行/无「已发现」、无待叙述提示，行动行为「翻看旧账本」「进入森林」；切回原叶后恢复「森林岔路」「体力 75」「钟声线索 有」与待叙述结果句 | 库内事件未删改，仅 `active_leaf_message_id` 在 1 与 17 之间切换；两分支的线索、体力、足迹、判定与场景互不可见 |

说明：阶段 6 尚无分支切换界面（按计划属阶段 9），第 4 步失败与第 8 步手动核对通过模拟器 `run-as` 改库内 `active_leaf_message_id` 完成；状态隔离与路径折叠由真实 Room 的 `DemoStoryFlowTest` 与 `ActionSettlementTest` 覆盖。另观察到：本轮之前分支的失败把 `tracks_visible` 写成 `false`，之后再次「辨认足迹」成功只触发揭示、不会把它改回 `true`，因此出现「已发现：足迹」而状态行仍「足迹 没有」；这是阶段 5 已合入的 v1 规则语义，阶段 6 保留原版本摘要未改，记录为后续升版本时再定。

### 代班看店对照

| 项 | 实际结果 |
|---|---|
| 入口与界面 | 点「代班看店 · 开始」后进入聊天页：只有首句「这周店里要进一批旧书，我一个人搬不完。你这几天哪天有空，来替我看半天店？」、输入框与发送；没有场景名、状态行、行动行或玩法开关 |
| 库内记录 | `conversations` 新增「代班看店」（`memory_enabled=1`、`play_enabled=0`）；`story_bindings` 无该会话记录；`play_entries` 该会话 0 条；`characters` 共 2 个林岚（两故事各自独立角色） |
| 提示词请求 | 发送 `see you Friday afternoon` 后，请求段为角色设定、对话示例、助手首句、宿主选项提示、本轮输入；注入溯源 `segments` 只有 `CHARACTER`、`EXAMPLE`、`HISTORY`、`POST_HISTORY`、`USER`，没有 `STATE` 或 `CHECK`，没有场景/体力/检定文本 |
| 约定日期的记忆与履约 | **未验证**：环境没有可用的真实模型密钥（未设置 `MISTBELL_EVAL_*`），本地假端点无法给出真实记忆抽取与长对话回想；约定日期是否被记住、履约与失约是否带来不同叙事反馈，留待阶段 7 的真实模型基线与录制回放。机制层只能确认：会话记忆默认开启，提示词会按既有记忆通道注入已抽取事实；代班看店没有宿主规则状态、时间触发器或判定，无法确定性记录/检查约定或结算履约与失约后果。 |

## 创作工具结论（内容 vs 宿主能力）

| 差异 | 只调整作品内容即可 | 仍需改宿主代码 / 新能力 |
|---|---|---|
| 人设、语气、称呼、开场白、示例对话、日常话题 | 是：换个角色卡与开场白即可 | 否 |
| 自由约定日期、自然语言记住约定 | 靠角色卡与示例只能引导模型，记忆是否记住并准确回提不可控 | 要做确定性的约定记录、跨回合回提与提醒，需要宿主状态模型支持日期/计划键、按回合或事件读取注入；现有 `StateKey` 只有数值/布尔文本与 `RULE` 写者，没有日期/时间类型与无对话触发 |
| 履约与失约的不同反馈 | 文字上可以让模型自由演绎 | 要「到约定日期检查是否履约并给不同后果」，需要时间推进/条件事件触发与不产生聊天气泡的结算锚点（[scene-actions.md](../architecture/scene-actions.md) `10、`12 已列为宿主新增）或新的检定/效果类型 |
| 约定被看见、可操作 | 无法只靠卡文案 | 需要在故事现场显示可执行行动或确认控件，并沿用宿主行动行/状态摘要；代班看店没有这些控件，保持纯聊天形态 |
| 规则确定性、分支隔离、恢复 | 无规则卡天然没有 | 现有 `StoryDefinition` + `StoryLauncher` 已提供场景、状态、检定、行动与分支路径折叠；但每部新故事仍要写自己的内容包条目与宿主内置定义，尚无数据化创作与导入流程（属后续阶段） |

结论：只换作品内容可以得到「像角色聊天、愿意记住约定」的体验；要让约定日期、履约/失约成为可核对、可回放、分支隔离的玩法，需要宿主补齐时间/计划类状态与事件触发（或把约定做成带状态的规则行动），单纯换卡不够。这条差异作为后续创作工具与规则能力的依据。

## 清理

已停止本地假端点、移除 `adb reverse`，卸载模拟器上的 `com.mistbell.tavern` 与 `com.mistbell.tavern.test` 并关闭 `emulator-5554`。真机 `VOUSAA9DK7NBV8OV` 未覆盖安装、未执行卸载或清数据；本次没有在真机上验证。

## 未验证项与边界

- **真实模型**：无真实模型密钥，未验证真实模型下的记忆抽取、长对话后的间接提问、履约与失约的叙事反馈、叙事一致性；阶段 7 按评测口径做基线与录制回放。
- **分支界面**：「重新选择」的界面入口属阶段 9；本次手动换叶通过模拟器本地改库完成，应用当前消息列表仍显示全量历史（分支视图未做），按活跃叶计算的场景/状态/判定/行动已验证隔离。
- **代班看店对照的真实记忆效果**：只验证了纯聊天形态、提示词段与库内无规则记录；模型是否记得约定、能否区分履约与失约未验证。
- **规则语义观察**：失败后再成功不会把 `tracks_visible` 写回 `true`（见上文说明），保留 v1 摘要未改。
- **真机**：未验证（保留用户设备数据，未安装）。
