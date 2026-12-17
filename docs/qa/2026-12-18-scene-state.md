# 阶段 4 · 场景状态与恢复验收记录

- 日期：2026-12-18
- 分支：`feat/scene-state`（从 `main` `df3230d` 拉出）
- 目标：按 [场景与行动规则设计](../architecture/scene-actions.md) 实现场景初始化、转换、持久化与分支恢复；先处理玩法表路径锚定与待叙述判定单条限制。

## 数据与行为变化

- Room v9：`play_entries` 增加 `anchor_message_id`（空 = 会话根）；新增 `story_bindings` 表；`MIGRATION_8_9` 只加列与建表，旧行的锚点为空、`play_enabled` 不改写、不自动绑定故事。
- 玩法读取改为沿活跃路径折叠事件：状态、锁定、作废、判定、叙述确认、场景转换都按锚点挂在消息树上；共同祖先继承，分支互不污染，切换、回退、重启只需重算。
- 场景：内置故事《雨夜书店》`builtin.rainy-bookstore@1`（初始场景 `bookstore`，另有 `forest`）。会话可显式绑定故事；绑定带版本与摘要，对不上就是条件冲突，不提供场景名、不补默认属性。普通卡没有绑定，也不获得冒险属性。
- 待叙述判定：由路径推导，可同时存在多条；确认 `ack` 挂在助手消息上，只对该片回复叶生效。`CheckNarration` 改为按判定列表清洗结果句，每条恰好出现一次。
- 下一轮提示词：`playPromptOf` 由折叠快照决定带入场景名、故事键表、可见状态与全部待叙述判定；隐藏键不进消息；旧会话 `play_enabled` 语义保留。
- 界面：绑定且场景可判定时，聊天页显示场景名（如「雨夜书店」）；没有规则行动行（行动展示与执行留阶段 5）。

## 自动化验证

| 项 | 命令 | 结果 |
|---|---|---|
| JVM 单测（含新增 `PlayFoldTest`、`BuiltInStoriesTest`、`PlayPromptOfTest`、`PlayRepositoryTest`，以及更新后的叙述/注入/界面测试） | ` .\gradlew.bat :app:testDebugUnitTest ` | 通过 |
| 静态检查 | ` .\gradlew.bat :app:detekt :app:ktlintCheck ` | 通过 |
| 全量质量门 | ` .\gradlew.bat checkAll ` | BUILD SUCCESSFUL；licenseGuard OK |
| 模拟器设备侧：迁移、场景恢复、结算 | `am instrument -e class PlayMigrationTest,SceneRecoveryTest,PlaySettlementTest` | OK（7 tests） |
| 模拟器设备侧：完整迁移 | `am instrument -e class MigrationTest` | OK（5 tests） |

模拟器：Pixel_10 AVD，Android 17（API 37），1080×2424，density 420。测试库文件由测试自建并按名删除，未动用户的 `mistbell.db`。

## 设备界面与真实请求核对（模拟器）

为在没有阶段 5/6 行动入口的情况下核对界面与恢复，用本地脚本按 v9 schema 生成含角色/会话/消息/绑定的独立测试库，在关闭应用后写入模拟器应用自己的 `mistbell.db`（不是真机）：

| 库状态 | 界面实际看到 | 结论 |
|---|---|---|
| 绑定故事、无玩法事件、叶 = 消息 2 | 顶部「雨夜书店」；只有原对话与输入框 | 新故事进入初始场景；无默认体力/开关/探针 |
| 同库 + 转换 `bookstore→forest`（锚 2）+ `vigor=70`（锚 2）+ 判定「体力 80 改为 70。」（锚 2，待叙述） | 「森林岔路」「体力 70」「探路：掷出 4，调整 +8，难度 12，失败。体力 80 改为 70。还没讲，下一次回复会补上这次结果。」 | 场景与状态按路径恢复；判定保留 |
| 同库把活跃叶切到消息 1（根） | 只有「雨夜书店」与原对话；没有「体力 70」、没有判定提示 | 回退到共同祖先：分支独有转换、状态、判定一起消失 |
| 普通卡（无绑定，`play_enabled=0`） | 只有原对话与输入框 | 普通卡不获得场景或默认属性 |
| 旧会话（`play_enabled=1`，根锚点 `vigor=75`，无绑定） | 「体力 75」+ 原对话；无场景名 | 旧状态原样可读，旧开关未改写，不提供规则行动 |

下一轮真实请求：模拟器配置假提供商 `http://127.0.0.1:18080/v1`（`adb reverse` + 本地假 SSE 服务器，不连真实模型），在「森林岔路」库发送 `hello`。

- 假端点收到的请求体中有：
  - `system: 当前场景：森林岔路\n体力 70`
  - `system: 探路：掷出 4，调整 +8，难度 12，失败。体力 80 改为 70。把这次结果讲进回复：在合适的位置原样写上 [[check:3]]，宿主会把它换成上面这句结果。不要自己改写掷骰、调整和难度，也不要复述数值。`
  - 请求体不含「钟声线索」「足迹」等只给玩家看的隐藏键。
- 假回复只含正文「雨水顺着屋檐落下。你听见远处钟声。」（无占位符）：应用把结果句补在正文末尾且只出现一次；界面后果栏的待叙述提示消失，仍显示「森林岔路」「体力 70」。
- 回复落库后的库内记录：消息 1–4（id 4 助手正文含结果句一次）；`play_entries` 为 id1 `scene`（锚 2）、id2 `cell`（锚 2）、id3 `check`（锚 2）、id4 `ack`（path '3'，锚 4）；`active_leaf_message_id=4`；`play_enabled=0`；`story_bindings` 记录 `builtin.rainy-bookstore` v1 与摘要 `90348d4cd9e64079805f37e555479a5fadfc467598fc2cbcca82d6045c518bb7`。

清理：模拟器移除 `adb reverse`，卸载 `com.mistbell.tavern` 与 `com.mistbell.tavern.test`，停止本地假端点，关闭模拟器。真机 `VOUSAA9DK7NBV8OV` 未覆盖安装、未执行卸载或清数据；本次没有在真机上验证。

## 未验证项与边界

- **行动定义与执行未实现**：`SceneAction`、`ActionResolver`、`ActionExecutor`、`ActionResult`、`ActionOffer` 与行动行 UI 属于阶段 5。本次的设备核对里，场景转换与状态/判定事件由测试库直接写入，不是通过点击行动按钮产生的；「点行动 → 结算 → 叙述 → 中止/重试」整链路未在设备上验证。
- **新故事的用户入口**：内置故事的进入/绑定入口留到阶段 5/6 示范故事；本次绑定由仓储 API 与测试库完成。普通卡不会被自动绑定。
- **多待叙述判定**：`CheckNarration`、路径确认与提示词多判定的 JVM 测试已覆盖；设备端本次只验证了单条待叙述判定的叙述与确认，未在设备上造多判定场景。
- **真机**：未验证（保留用户设备数据，未安装）。
