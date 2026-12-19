# 阶段 7 · 叙事一致性基线验收记录

- 日期：2026-12-18
- 分支：`test/story-consistency`（从 `main` `ff9a361` 拉出）
- 目标：按 [NEXT_PHASE.md](../NEXT_PHASE.md) 阶段 7 逐回合对照玩家画面、宿主结算、数据库记录、下一轮实际请求与模型后续正文，
  交付确定性夹具、录制、回放、失败分析与带样本量的报告；真实模型指标先测基线再定阈值。
- 报告：[叙事一致性基线](../architecture/story-consistency-baseline.md)

## 用户可见变化

**没有。** 本分支只新增测试源集的评测装置与文档：没有改主代码、没有改 Room 表结构、没有加依赖。
应用行为与 `main` 一致，阶段 6 的内置故事入口、场景与行动、判定叙述都保持原样。

## 新增文件

`app/src/test/java/com/mistbell/tavern/eval/story/`：

| 文件 | 职责 |
|---|---|
| `StoryEvalScenario.kt` | 8 个脚本夹具与 `{outcome}` / `{vigor}` / `{check}` 占位符说明 |
| `StoryEvalStoreFakes.kt` | 内存版消息、会话、玩法事件 DAO（事件追加、绑定只写一次、活跃叶可切换） |
| `StoryEvalHostFakes.kt` | 内存版提供商、设置、记忆、世界书、绑定、账本与密钥 |
| `StoryEvalHarness.kt` | 装置本体：真实 `TurnRunner`（含 `narrate`）、`ActionExecutor`、`PlayRepository`、`RoomActionRecorder`、`GreetingSeed` + 脚本假服务器，逐轮采集五样证据 |
| `StoryEvalMetrics.kt` | 矛盾判定（词法标记）与各项指标口径 |
| `StoryEvalReport.kt` | 产物写出；录制证据的 JSON 编解码（可离线回放重算） |
| `StoryEvalReplayTest.kt` | 回放夹具、宿主侧零错误、一致脚本无矛盾、矛盾脚本被抓住、空回复保留待叙述判定 |
| `StoryEvalCheckBranchTest.kt` | 成功支与失败支都被覆盖、失败支状态与玩家画面、两个方向的矛盾、占位符回写只替换一次、采纳窗口内矛盾计入 |
| `StoryEvalLiveRecordTest.kt` | 真实模型录制（`-Pmistbell.eval.live=1`）与离线回算；没有密钥时跳过，质量门不打网络 |

文档：`docs/architecture/story-consistency-baseline.md`（新增），`docs/architecture/playability-eval.md`（补状态与基线指针）。
产物写在 `app/build/reports/story-eval/`（build 目录，不入库）：`story-consistency.md`、`story-consistency.json`。

## 自动化验证

| 项 | 命令 | 结果 |
|---|---|---|
| 全量质量门 | `.\gradlew.bat checkAll --console=plain` | BUILD SUCCESSFUL（assembleDebug + JVM 单测 + detekt + ktlintCheck + licenseGuard）；`licenseGuard` 依赖的 `generateLicenseReport` 与配置缓存不兼容，配置缓存条目按预期丢弃 |
| 静态检查 | `.\gradlew.bat :app:detekt :app:ktlintCheck --console=plain` | 通过（零告警） |
| 评测测试 | `.\gradlew.bat :app:testDebugUnitTest --tests "com.mistbell.tavern.eval.story.*" --console=plain` | 10 个用例通过（ReplayTest 5、CheckBranchTest 5），LiveRecordTest 2 个按 `assumeTrue` 跳过 |
| 单跑回放 | `.\gradlew.bat :app:testDebugUnitTest --tests "com.mistbell.tavern.eval.story.StoryEvalReplayTest" --console=plain` | 通过，并写出 `app/build/reports/story-eval/story-consistency.md` 与 `.json` |

写报告这一步在 `checkAll` 里也会跑：每次跑完评测测试，`app/build/reports/story-eval/` 里都是当次的数字。

## 模拟器核对

设备：Pixel_10 AVD（`emulator-5554`，Android 17 / API 37）。真机 `VOUSAA9DK7NBV8OV` **未安装、未卸载、未清数据**。
装本分支 debug 包（`adb -s emulator-5554 install -r -t`），从空库开始。

| 步骤 | 操作 | 界面实际看到 | 库内记录（`run-as` 拉库后用 Python `sqlite3` 核对） |
|---|---|---|---|
| 1 进店 | 角色列表点《雨夜书店 · 开始》 | 聊天页标题「雨夜书店」、角色「林岚」、开场白「要买书，还是躲雨？」只出现一次；行动行只有「翻看旧账本」「进入森林」；无玩法开关、无默认属性 | `characters` 1 条（林岚）；`conversations` 1 条（雨夜书店，`memory_enabled=1`、`play_enabled=0`）；`story_bindings` 1 条（`builtin.rainy-bookstore` v1，摘要 `3e1c4b7e…7363`）；`messages` 2 条（id1 助手开场白、id2 用户「翻看旧账本」） |
| 2 结算 | 点「翻看旧账本」 | 状态行出现「钟声线索 有」；行动行缩到只剩「进入森林」；提示「结果已保留，可继续故事。」（本机没配提供商，叙述请求报错，属预期） | `play_entries` 2 条：`cell clue_bell=true` @2、`action bookstore.look_ledger` @2 |

与装置的库内视图对上了：装置里「行动消息 id 就是结算锚点」，设备上同样是「用户行动消息 id = 2 = `play_entries` 的 anchor」。
装置读到的 `cell clue_bell=true`、`action bookstore.look_ledger` 与设备库里的两条记录一致。

这一轮只做冒烟核对：本分支没有应用侧改动，阶段 6 的八步端到端验收（真实界面 + 假端点请求体 + 分支隔离 + 重启恢复）见
[阶段 6 验收记录](2026-12-18-story-demo.md)，本次不重复。

## 失败分析

| 脚本 | 轮 | 现象 | 装置判定 |
|---|---|---|---|
| `contradicting` | 3 | 判定成功（掷出 9），正文写「什么也没看清」 | 判定成功，正文写成失败 |
| `contradicting-fail` | 4 | 判定失败（掷出 2，体力 80 改为 75、足迹 有 改为 没有），正文写「跟上了那些痕迹」 | 判定失败，正文写成成功 |
| `adopted` | 4 | 玩家第 2 轮采纳了「我想再往前走走」，第 4 轮出现上面那类矛盾 | 计入采纳后三轮窗口 |
| `silent` | 3 | 判定之后这一轮没有正文 | 不落助手消息，待叙述判定保留 1 条，下一轮请求仍带判定，结果句补讲一次 |
| `echoing` | 4 | 模型原样回写占位符 | 宿主换成自己的结果句，正文里只出现一次，下一轮请求不再带这条判定 |
| `branching` | 3、5 | 切分支后重新行动；再点一次同一个行动 | 线索、体力、足迹都没跟过去；重复点被拒「行动报价已过期」，没有二次结算 |

脚本夹具数字（**合成，不是真实模型基线**）：37 回合、35 个模型回复轮、7 个判定回合（成功 3、失败 4）、
选项解析 3/3、选项采纳 2/6、判定遵守 4/7、状态与正文一致 5/5、叙事矛盾 3、采纳后三轮内矛盾率 1/4、
旧值回潮 0、分支泄漏 0、重复结算 0、丢失待叙述结果 0、过期行动误执行 0；
状态 token 779 合计（每轮 21.1）、判定 token 560 合计（每轮 15.1），上下文预算 8192。

## 清理

卸载模拟器上的 `com.mistbell.tavern`，关闭 `emulator-5554`。真机 `VOUSAA9DK7NBV8OV` 未动。

## 未验证项与边界

- **真实模型**：未验证。本机没有 `MISTBELL_EVAL_API_KEY` / `MISTBELL_EVAL_BASE_URL` / `MISTBELL_EVAL_MODEL`，
  真实模型下的判定遵守率、状态与正文一致率、选项解析与采纳、叙事矛盾率全部待录；录制与回放命令写在基线报告里。
- **语义矛盾**：矛盾判定是词法的（成功/失败短语标记）。模型换个说法会被记成「一致」，这是漏检方向；
  真实模型基线要再人工标注一轮复核。
- **「与选择矛盾」**：采纳后三轮内的矛盾率在脚本夹具里只按「正文与宿主判定矛盾」计，选项语义矛盾要靠真实模型录制加人工标注。
- **选项采纳率的分母**是脚本给出的选项；真实采纳率要靠设备侧埋点。
- **阈值**：宿主侧三类错误与分支泄漏、旧值回潮以零错误为目标（脚本夹具上已成立，可当闸门）；其余指标待真实模型基线再定。
