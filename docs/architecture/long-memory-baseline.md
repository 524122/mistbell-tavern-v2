# 长对话记忆基线（ORACLE 与 RECORDED）

- 状态：132 轮 ORACLE 离线基线与真实模型 RECORDED 基线都已产出；首轮录制暴露的缺陷已在 `fix/memory-recall` 修复并重录
- 日期：2026-12-14（修复后重录 23:51）
- 分支：`test/long-memory-eval`（PR #36）出基线；`fix/memory-recall` 做修复与重录
- 来源：`LongMemoryReplayTest`（ORACLE）、`LongMemoryLiveRecordTest`（录制，`deepseek-chat`）、`LongMemoryRecordedReplayTest`（回放）；报告写入 `app/build/reports/memory-eval/long-memory-report.md` 与 `long-memory-recorded-report.md`（不进 git）
- 相关：`docs/architecture/memory-baseline.md`（12 段短会话基线）、ADR-0006（不做向量索引）、`docs/legacy/MEMORY_EVAL.md`（旧仓库方法论，只读）

## 前置修复：历史窗口

测现状时发现 `PromptBuilder` 会把活跃路径上的全部历史都放进最终请求，`contextTokens` 只约束了世界书和记忆预算。132 轮会话的早期原话因此永远不会离开直接历史，记忆召回也就测不出来（也与 `docs/architecture/turn-ledger.md` 里「剩余额度取最新后缀并在账本记 Truncated」的设计不符）。

`HistoryWindow` 先扣掉其余已决定注入的段落，剩余额度从最新一条历史往前装；装不下的旧消息标记为 `truncated`，只进溯源、不进最终请求。

## 夹具与口径

- 夹具：`LongMemoryFixture`。132 轮 = 264 条消息；1 轮 = 1 条用户消息 + 1 条助手回复。
- 抽取批次：每 3 条用户消息一批（与生产 `ExtractBatch.EVERY = 3` 一致），共 44 批。
- 上下文：2048 token；记忆预算：`MemorySelector.budgetOf(2048)` = 512 token（25%）。
- 埋点：早期偏好「下雪的冬天」、林岚的喜好改口链（春雨→冬雪→秋天→取消）、多值宠物（白猫、黑狗）、锁定冲突（码头→书店）、旧怀表、桂花茶、靠窗的位置；24 条长环境噪声 + 5 次重复「路灯还亮着」+ 早期重复事实。
- 探针：9 个，位于第 82–128 轮；有效探针要求目标原话（及旧行来源）不在最终请求的直接历史里，且答案词不出现在角色设定、世界书或历史里。9/9 有效，无答案泄露。
- 分支：第 60 轮后另开分支 A（捡到铜钥匙）与重生成分支 B'；分支 B 检查 5 个时点：当前活跃路径、从 A 切回、回退到共同祖先、重新生成、重启后。分支 A 的钥匙事实由夹具直接给出，不来自模型抽取。
- 证据级别：ORACLE = 夹具直接给出每批事实；RECORDED = `deepseek-chat` 对同一 264 条消息真实录制 44 批 EXTRACT + 44 次 LINK，回放先比 `promptDigest` / LINK digest，对不上即停。

## 指标（修复后）

| 项 | ORACLE | RECORDED（deepseek-chat） |
|---|---|---|
| 轮数 / 消息数 | 132 / 264 | 132 / 264 |
| 抽取批次 | 44；44 条计划事实全部可解析，重复跳过 7 条 | 44 批 EXTRACT/LINK digest 通过；回放后入库 111 条 |
| 探针 / 有效探针 | 9 / 9 | 9 / 9 |
| 有效事实召回率 | 10/10（100.0%） | 10/10（100.0%） |
| 间接提问召回（按目标） | 7/7（100.0%） | 7/7（100.0%） |
| 间接提问召回（整题全中） | 6/6 | 6/6 |
| 旧事实回潮 · 探针级 | 0/3（0.0%） | 0/3（0.0%） |
| 旧事实回潮 · 库内 | 码头 0 / 林岚旧条 0 | 码头 0 / 林岚旧条 0 |
| 无关注入率 · 行级 | 221/234（94.4%） | 220/234（94.0%） |
| 锁定误写次数 | 0（冲突期间锁定保持：true） | 0（冲突期间锁定保持：true） |
| 分支泄漏率 | 0/5（分支 A 对照命中） | 0/5（分支 A 对照命中） |
| 预算占用 · 记忆块 | 平均 455.6 / 最大 475 / 512 token（89.0%） | 平均 313.3 / 最大 333 / 512 token（61.2%） |
| 预算占用 · 总提示词 | 平均 2041.9 / 最大 2048 / 2048 | 平均 2043.0 / 最大 2048 / 2048 |
| 历史窗口 | 保留 127–136 条，截断 35–123 条 | 保留 140–149 条，截断 19–111 条 |
| 入库事实 | 计划 44，主会话入库 37，结束 37（含被作废行） | 入库 111，结束 111（含被作废行） |
| 处理耗时（单次运行，仅参考） | 总约 50 ms；探针装配中位约 3 ms | 总约 163 ms；探针装配中位约 7 ms |

耗时随 JVM 预热和机器负载波动，只用于大致衡量，不参与断言。两种模式下 9 个探针都有效且没有任何失败样例；无关注入率仍高（>93%），因为真实抽取把大量环境/场景/动作类噪声也存成了事实（111 条入库），预算里大部分行与当前探针无关，但 9 个目标事实仍能靠归并后的类型轮转进入记忆块。

## 修复内容（首轮录制暴露的缺陷）

首轮 RECORDED 基线为：有效召回 5/10、间接 4/7、旧事实回潮 3/3、林岚旧条 3、码头旧条 1，失败定位如下；以下修复全部落地并重录验证：

1. **问句被抽成事实 → `ExtractParser` 过滤问句形态**（raw/object 以 `？`/`?` 结尾或含「吗？」）。首轮第 102 批把「林岚现在还喜欢春雨吗？」抽成 `林岚 likes 春雨`，第 108 批把「我现在是在码头做事吗？」抽成 `用户 works_at 码头`。
2. **模型 type 过碎 → `ExtractParser` 归并稳定桶**：首轮录制出现 22 种 type，选择器按类型轮转时每类每轮只拿到一条，24 条候选上限被耗光，预算只用了 57.8%。归并为 `preference / belonging / work / place / other` 五个桶后，目标事实都能在候选上限内轮到。
3. **重述提前返回漏作废 → `FactLifecycle.integrate`**：`duplicate` 命中时不再直接返回，仍对同键的旧单值走作废（修掉解锁后「码头」旧条回潮）。
4. **否定与取消偏好不联动 → `FactLifecycle` + `PreferenceFacts`**：`dislikes` 与旧 `likes` 同对象时作废旧喜欢；取消偏好（`has_preference` 等关系带「取消/不喜欢任何/没有喜欢的」等标记）清掉同主体同一偏好类别（季节/饮品/食物/动物/颜色/音乐）、且在同一活跃路径上的偏好类旧事实。首轮真实抽取用 `dislikes` 表示「不再喜欢」、另起 `has_preference` 表示取消，旧的 `likes 春雨/冬雪/秋天` 因此全部回潮。
5. **审查补强**：取消偏好不再碰喝茶/吃花生等其他类别，也不碰另一活跃路径上的事实（`PhaseExtractor` 把当前活跃路径 id 传给 `FactLifecycle.integrate`）；类别匹配改用带上下文的模式（季节命中「春天/春雨/秋天/季节」等，不会把「春卷」「秋葵」「冬瓜茶」当成季节）；多值关系的重述不再借「这」清理其他仍成立的值；同一条取消声明重复抽取时保留原来那条有效声明；锁定的旧偏好解锁后若再抽取到相反偏好，重复的相反事实仍会清掉旧喜欢；`PhaseExtractor` 在 EXTRACT/LINK 返回后都核对批次消息仍在活跃路径上，切分支或回退后的过期结果不写入记忆。回归测试覆盖上述反例。
6. 首轮锁定目标解析失败是评测驱动器问题（模型把主体归一成「用户」）；已改为优先精确匹配、退回到关系 + 取值匹配，重录后锁定冲突 0 次误写。

整类偏好取消需要明确的类别和取消语句。「茶和咖啡都不喜欢」保留对果汁的偏好。旧偏好按取值归类，「冬天我喜欢喝热茶」里的时间不影响热茶的类别。EXTRACT 和 LINK 各自在写入事务内复核活跃路径，账本与事实更新一起提交。

修复后首轮失败样例全部消失：旧事实回潮 0/3、库内旧条 0/0、9/9 有效探针全部命中，`failures` 为空。

## 未验证与仍待观察

- **最终回答正确率**：录制包含 44 批 EXTRACT/LINK，没有让主模型回答探针；要补需要在评测里增加 MAIN 调用并判定正确答案。
- 回放质量门已补齐：`fixtures/long-memory-log.json` 缺少时测试直接失败而不是跳过；回放同时断言 9/9 有效探针、分支 0/5 泄漏、分支 A 对照命中、锁定误写 0 与冲突期间锁定保持。
- 分支 A 的铜钥匙事实不来自真实抽取；录制只覆盖线性主会话的抽取与对照，分支隔离验证的是过滤与活跃路径。
- 抽取噪声仍高（真实录制入库 111 条，其中大量环境/场景/动作事实，行级无关注入 94.0%）；命中靠的是归并后的类型轮转与预算内塞入，不代表抽取精准。
- 只有一段会话、9 个探针，样本量小；结论只覆盖这套夹具与当前管线。
- 改抽取或对照提示词仍需重录（本次没有改提示词，只改了输出解析与生命周期规则；因 LINK 列表随事实集合变化，仍重录了一次）。

## 怎么跑

```powershell
cd D:\mistbell-tavern
# ORACLE 离线基线（质量门内也会跑，不联网）
.\gradlew.bat :app:testDebugUnitTest --tests "com.mistbell.tavern.data.memory.LongMemoryReplayTest" --console=plain
# 报告：app/build/reports/memory-eval/long-memory-report.md

# 录制回放（仓库里有 fixtures/long-memory-log.json，不联网）
.\gradlew.bat :app:testDebugUnitTest --tests "com.mistbell.tavern.data.memory.LongMemoryRecordedReplayTest" --console=plain

# 重录（需要环境变量；密钥只放环境变量，不要写进仓库或对话）
$env:MISTBELL_EVAL_API_KEY = '<你的密钥>'
$env:MISTBELL_EVAL_BASE_URL = 'https://api.deepseek.com'
$env:MISTBELL_EVAL_MODEL = 'deepseek-chat'
.\gradlew.bat '-Pmistbell.eval.live=1' :app:testDebugUnitTest --tests "*LongMemoryLiveRecordTest*" --console=plain
# 成功后写入 app/src/test/resources/fixtures/long-memory-log.json 与 app/build/reports/memory-eval/long-memory-recorded-report.md
```

## 下一步建议

1. 补最终回答正确率：在评测里对 9 个探针按最终请求调用主模型并核对参考答案（需要真实模型密钥，不进质量门）。
2. 抽取精准度：真实模型把环境、场景、动作都记成事实（111 条），是行级无关注入 94% 的主因；若继续压低噪声，需要改抽取提示词并重录短线与长线两份夹具。
3. 保持冻结数字：`LongMemoryReplayTest` 与 `long-memory-log.json` 的指标字段已冻结；改生命周期/选择器/解析后要同步更新测试与本文档。
