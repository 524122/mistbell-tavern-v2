# 阶段 5 · 场景行动与执行验收记录

- 日期：2026-12-18
- 分支：`feat/contextual-actions`（从 `main` `e459cda` 拉出，PR #40 已合并）
- 目标：按 [场景与行动规则设计](../architecture/scene-actions.md) 实现规则行动的展示、过期复核、事务结算、行动叙述、隐藏信息保护与测试。

## 数据与行为变化

- **未改表结构**：仍为 Room v9，没有 v10 迁移。行动记录写进既有 `play_entries`（`kind = "action"`），不参与路径折叠。
- 定义与解析：`StoryDefinition` 的 `SceneDefinition.actions` 进入摘要；《雨夜书店》v1 加入 `bookstore.look_ledger`、`bookstore.enter_forest`、`forest.read_tracks`、`forest.follow_tracks`、`forest.follow_stream`、`forest.return_bookstore`。`ActionResolver.offers` 只返回当前场景且前提成立的行动；`OfferToken` 记录故事 id/版本、场景、活跃叶与路径修订号，`decide` 在结算时复核，过期返回 `STALE`、前提或定义不符返回 `UNAVAILABLE`，拒绝原因不指出隐藏条件。
- 结算：`ActionExecutor.execute` 在 `play.transact` 内重读路径、复核令牌、追加 `USER` 行动消息（即 `settlementId`）、按 `ActionSeed.of(conversationId, settlementId, actionId)` 掷骰、写状态/场景转换/判定与行动记录，任一步失败整笔回滚。检定沿用 `roll + modifier >= difficulty`（属性值/10 向下取整为调整值）。
- 隐藏信息：`clue_bell` 为 `MODEL` + `hiddenUntilRevealed`，写入偏离默认值前不进提示词，注入溯源记 `PLAYER_ONLY`「尚未揭示」；`tracks_visible` 为 `PLAYER` 默认 `true`，只给玩家看，失败写 `false` 后 `follow_tracks` 不再可用；界面揭示提示只收作者明确写进 `reveals` 的键名。
- 叙述：`TurnRunner.narrate` 校验行动消息仍在活跃叶末尾（否则 `ACTION_MOVED`），剔除重复行动消息后把行动文案作为本轮输入装配 MAIN，跳过 `PERSIST_USER`；有判定时注入待叙述结果句与占位符，模型漏写占位符时宿主补在正文末尾并记 `ack`；失败/取消保留待叙述判定可重试，不新增行动消息、不重掷、不重复扣费；半截回复已落库成新叶时续讲走下一轮普通 `send`。
- 界面：输入框上方新增行动行（动作 + 公开风险两行，可横向滚动，无行动不占高度）；结算/叙述期间禁用行动按钮并保留草稿与正文；`ChatViewModel.act` 防重入；`ChatActionFlow` 负责结算后刷新、提示与叙述；`CharacterBackfill` 拆出世界书回填以保持 ViewModel 函数数阈值。
- 文案：`ActionCopy.STALE`「现在做不了这个行动，已刷新。」、`ActionCopy.RESULT_KEPT`「结果已保留，可继续故事。」、`ActionCopy.revealed`「已发现：…」。

## 自动化验证

| 项 | 命令 | 结果 |
|---|---|---|
| JVM 单测（新增 `SceneResolverTest`、`ActionExecutorTest`、`ActionNarrationTest`，扩展 `BuiltInStoriesTest`、`PlayActionsTest`、`PlayCopyTest`、`StatePromptTest`、`ChatViewModelPlayTest`、`TurnRunnerMemoryTest`） | `.\gradlew.bat :app:testDebugUnitTest` | 通过 |
| 静态检查 | `.\gradlew.bat :app:detekt :app:ktlintCheck` | 通过（零告警） |
| 全量质量门 | `.\gradlew.bat checkAll` | BUILD SUCCESSFUL；`licenseGuard` 通过（该任务与配置缓存不兼容，配置缓存条目按预期丢弃） |
| 模拟器设备侧：行动结算、场景恢复、旧结算回归 | `am instrument -w -e class com.mistbell.tavern.ActionSettlementTest,com.mistbell.tavern.PlaySettlementTest,com.mistbell.tavern.SceneRecoveryTest com.mistbell.tavern.test/androidx.test.runner.AndroidJUnitRunner` | OK（5 tests） |

`ActionSettlementTest` 使用真实 Room 覆盖：失败整笔回滚（行动消息、活跃叶、事件、状态、判定均不落库，令牌仍可重试成功）、同令牌二次提交被拒且零副作用、分支切换后状态与场景按路径隐藏/恢复、`翻看旧账本 → 进入森林 → 返回书店` 保留线索并移除森林行动。

模拟器：Pixel_10 AVD，Android 17（API 37），1080×2424，density 420。测试库文件独立，未动真机或用户数据。

## 设备界面与真实请求核对（模拟器）

按仓库“推送前在模拟器核实”的规则，在 `emulator-5554` 安装本分支 debug 包与测试包，按阶段 4 验收同样的方式用 v9 schema 生成测试库（角色林岚、会话「雨夜书店」、开场白「要买书，还是躲雨？」、`story_bindings` 绑定 `builtin.rainy-bookstore@1` 摘要 `3e1c4b7e0fee87907506a670cd445434c847d17148cf7da32866ea0daab97363`），写出到模拟器应用自己的 `mistbell.db`。在界面里配置假提供商 `local` / `http://127.0.0.1:18080/v1` / `test-model`（API key 输入占位串，落 Android Keystore），`adb reverse tcp:18080` 连本地假 SSE 服务器（不连真实模型），记录每个请求体。

| 操作 | 界面实际看到 | 假端点请求体 | 库内记录 |
|---|---|---|---|
| 进入会话 | 顶部「雨夜书店」；原对话「要买书，还是躲雨？」；输入框上方行动行只有「翻看旧账本」「进入森林」；无玩法开关、无固定探路 | — | `messages` 1 条；`conversations.active_leaf_message_id=1`；`story_bindings` 记录 `builtin.rainy-bookstore@1` 与摘要 `3e1c4b7e…7363`（行动行出现说明绑定摘要命中） |
| 点「翻看旧账本」 | 状态行「钟声线索 有」；提示「已发现：钟声线索」；我「翻看旧账本」；角色回复「雨水顺着屋檐落下。」；行动行只剩「进入森林」 | 第 1 次请求：`system: 当前场景：雨夜书店\n体力 80\n钟声线索 true`；`assistant: 「要买书，还是躲雨？」`；宿主选项提示；`user: 翻看旧账本`（只出现一次） | `play_entries` id1 `cell clue_bell=true`（reason `bookstore.look_ledger`，anchor 2）；id2 `action bookstore.look_ledger`（anchor 2）；`active_leaf_message_id=3` |
| 点「进入森林」 | 顶部场景变「森林岔路」；行动行显示「辨认足迹 · 感知检定，失败消耗 5 点体力」「循着足迹走去」「沿溪流走」；「钟声线索 有」保留。第 4 个行动「返回书店」在横向滚动区域外，本次未在屏幕上看到 | 第 2 次请求：`system: 当前场景：森林岔路\n体力 80\n钟声线索 true`；历史含「翻看旧账本」；`user: 进入森林` | id3 `scene bookstore→forest`（reason `bookstore.enter_forest`，anchor 4）；id4 `action bookstore.enter_forest`（anchor 4）；`active_leaf_message_id=5` |
| 点「辨认足迹」 | 角色回复正文后追加一次「辨认足迹：掷出 9，调整 +8，难度 12，成功。」；提示「已发现：足迹」；行动行仍是森林行动 | 第 3 次请求：`system: 当前场景：森林岔路\n体力 80\n钟声线索 true`；`system: 辨认足迹：掷出 9，调整 +8，难度 12，成功。把这次结果讲进回复：在合适的位置原样写上 [[check:5]]，宿主会把它换成上面这句结果。不要自己改写掷骰、调整和难度，也不要复述数值。`；历史含此前全部消息；`user: 辨认足迹` | id5 `check`（roll 9，difficulty 12，modifier 8，success 1，初始 pending_prompt 1，anchor 6）；id6 `action forest.read_tracks`（value_text 为结果句，anchor 6）；id7 `ack`（path `"5"`，anchor 7）；消息 7 正文含结果句一次；`active_leaf_message_id=7` |
| 返回角色列表再重新进入（退出重进） | 仍是「森林岔路」「钟声线索 有」、7 条消息与结果句；行动行仍是森林行动 | — | 同库状态不变，场景、已揭示线索与判定确认按路径重算 |

补充观察：

- 判定待叙述时，注入溯源把「足迹」记为 `PLAYER_ONLY`「只给玩家看」`injected=false`，没有进入模型请求（请求 3 的 system 段没有「足迹」）。
- 行动消息在请求历史里只出现一次，结算消息没有重复入库；模型漏写 `[[check:5]]` 时由宿主补句并记确认。
- 重新进入会话后揭示提示不再重复出现，但已揭示的「钟声线索 有」与结果句仍在，说明揭示与确认都是持久化状态/路径推导，不依赖瞬时提示。
- `play_entries` 的 `scene` 行 `turn_id` 沿用阶段 4 的写入时间戳（不是行动消息 id）；`PlayFold` 只按 `anchor_message_id` 与事件 id 折叠，`ActionSeed` 只用 `(conversationId, settlementId, actionId)`，都不依赖该列。

清理：停止本地假端点，移除 `adb reverse`，卸载模拟器的 `com.mistbell.tavern` 与 `com.mistbell.tavern.test`，关闭模拟器。真机 `VOUSAA9DK7NBV8OV` 未覆盖安装、未执行卸载或清数据；本次没有在真机上验证。

## 未验证项与边界

- **失败分支的界面实点未走**：固定种子下本次模拟器的「辨认足迹」落在成功支（掷出 9，成功），界面没有实际展示失败时的体力 80→75 与「循着足迹走去」消失。失败结算、扣血、写 `tracks_visible=false` 与整笔回滚已由 JVM `ActionExecutorTest` 与设备侧 `ActionSettlementTest`（真实 Room）覆盖；失败后的行动行仅测过 JVM 层。
- **「返回书店」行动的界面点击未演练**：模拟器行动行横向滚动尝试触发了系统返回手势，未看到「返回书店」按钮；该行动的切换与保留线索由设备侧 `ActionSettlementTest`（真实 Room）覆盖，界面未实点。
- **流式中断/停止生成续讲未在设备上演练**：写出结果句前/后停止、失败重试与下一轮普通 `send` 续讲由 JVM `ActionNarrationTest` 覆盖；设备侧只验证了数据库事务回滚与重试路径。
- **连点与过期令牌的界面路径**：防重入与过期提示由 JVM `ChatViewModelPlayTest` 覆盖；模拟器未专门制造过期令牌（例如跨分支或在结算瞬间点击）。
- **真实模型叙事一致性**：本次只连本地假 SSE 端点，没有验证真实模型是否遵守结果句与状态；按计划属阶段 7 的叙事一致性基线。
- **内置故事的用户入口**：玩家直接进入内置故事并写入绑定的界面入口留到阶段 6 示范故事；本次模拟器绑定由测试库按 v9 schema 写入（与阶段 4 验收一致）。
- **真机**：未验证（保留用户设备数据，未安装）。
