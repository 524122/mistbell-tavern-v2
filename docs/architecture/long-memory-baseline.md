# 长对话记忆基线（ORACLE 与 RECORDED）

- 状态：132 轮 ORACLE 离线基线与真实模型 RECORDED 基线都已产出
- 日期：2026-12-14
- 分支：`test/long-memory-eval`（PR #36）
- 来源：`LongMemoryReplayTest`（ORACLE）、`LongMemoryLiveRecordTest`（录制，`deepseek-chat`）、`LongMemoryRecordedReplayTest`（回放）；报告写入 `app/build/reports/memory-eval/long-memory-report.md` 与 `long-memory-recorded-report.md`（不进 git）
- 相关：`docs/architecture/memory-baseline.md`（12 段短会话基线）、ADR-0006（不做向量索引）、`docs/legacy/MEMORY_EVAL.md`（旧仓库方法论，只读）

## 先修的前置缺口：历史窗口

测现状时发现 `PromptBuilder` 会把活跃路径上的全部历史都放进最终请求，`contextTokens` 只约束了世界书和记忆预算。132 轮会话的早期原话因此永远不会离开直接历史，记忆召回也就测不出来（也与 `docs/architecture/turn-ledger.md` 里「剩余额度取最新后缀并在账本记 Truncated」的设计不符）。

本分支补了 `HistoryWindow`：先扣掉其余已决定注入的段落，剩余额度从最新一条历史往前装，装不下的旧消息标记为 `truncated`，只进溯源、不进最终请求。`PromptBuilderTest`、`LongMemoryPromptTest` 等既有测试仍全绿。

## 夹具与口径

- 夹具：`LongMemoryFixture`。132 轮 = 264 条消息；1 轮 = 1 条用户消息 + 1 条助手回复。
- 抽取批次：每 3 条用户消息一批（与生产 `ExtractBatch.EVERY = 3` 一致），共 44 批。
- 上下文：2048 token；记忆预算：`MemorySelector.budgetOf(2048)` = 512 token（25%）。
- 埋点：早期偏好「下雪的冬天」、林岚的喜好改口链（春雨→冬雪→秋天→取消）、多值宠物（白猫、黑狗）、锁定冲突（码头→书店）、旧怀表、桂花茶、靠窗的位置；24 条长环境噪声 + 5 次重复「路灯还亮着」+ 早期重复事实。
- 探针：9 个，位于第 82–128 轮；有效探针要求目标原话（及旧行来源）不在最终请求的直接历史里，且答案词不出现在角色设定、世界书或历史里。9/9 有效，无答案泄露。
- 分支：第 60 轮后另开分支 A（捡到铜钥匙）与重生成分支 B'；分支 B 检查 5 个时点：当前活跃路径、从 A 切回、回退到共同祖先、重新生成、重启后。分支 A 的钥匙事实由夹具直接给出，不来自模型抽取。
- 证据级别：ORACLE = 夹具直接给出每批事实；RECORDED = `deepseek-chat` 对同一 264 条消息真实录制 44 批 EXTRACT + 44 次 LINK，回放先比 `promptDigest`，对不上即停。

## 指标

| 项 | ORACLE | RECORDED（deepseek-chat） |
|---|---|---|
| 轮数 / 消息数 | 132 / 264 | 132 / 264 |
| 抽取批次 | 44；44 条计划事实全部可解析，重复跳过 7 条 | 44 批 EXTRACT/LINK digest 通过；回放后入库 113 条 |
| 探针 / 有效探针 | 9 / 9 | 9 / 9 |
| 有效事实召回率 | 10/10（100.0%） | 5/10（50.0%） |
| 间接提问召回（按目标） | 7/7（100.0%） | 4/7（57.1%） |
| 间接提问召回（整题全中） | 6/6 | 3/6 |
| 旧事实回潮 · 探针级 | 1/3（33.3%） | 3/3（100.0%） |
| 旧事实回潮 · 库内 | 码头 1 条 / 林岚旧条 0 条 | 码头 1 条 / 林岚旧条 3 条 |
| 无关注入率 · 行级 | 223/235（94.9%） | 227/234（97.0%） |
| 锁定误写次数 | 0（冲突期间锁定保持：true） | 0（冲突期间锁定保持：true） |
| 分支泄漏率 | 0/5（分支 A 对照命中） | 0/5（分支 A 对照命中） |
| 预算占用 · 记忆块 | 平均 444.0 / 最大 456 / 512 token（86.7%） | 平均 296.0 / 最大 322 / 512 token（57.8%） |
| 预算占用 · 总提示词 | 平均 2042.0 / 最大 2048 / 2048 | 平均 2042.3 / 最大 2048 / 2048 |
| 历史窗口 | 保留 129–136 条，截断 33–122 条 | 保留 141–151 条，截断 18–109 条 |
| 入库事实 | 计划 44，主会话入库 37，结束 37（含被作废行） | 入库 113，结束 113（含被作废行） |
| 处理耗时（单次运行，仅参考） | 总约 48–230 ms；探针装配中位约 3–17 ms | 总约 198 ms；探针装配中位约 7 ms |

耗时随 JVM 预热和机器负载波动，只用于大致衡量，不参与断言。记忆块预算占用 RECORDED 只有 57.8%，但有效事实召回仍只有 50%：缺的目标不是预算不够，而是候选上限 24 条与类型轮转没有把目标排进来。

## 失败样例与定位

### ORACLE

1. **第 108 轮探针仍注入旧行**。库内旧 `works_at`「码头」在解锁并重新抽取后仍是 `active`。定位在**生命周期/合并**：锁定期间第 24 批的「书店」插入但未作废旧条；第 27 轮解锁后，第 30 批同键同值的重述触发 `FactLifecycle.integrate` 的 `duplicate` 提前返回，没有顺带作废同键旧单值。之后选择器按关键词把旧行排前，同时「早先原句」召回把第 12 轮的「我在码头做事。」也捞了回来（现在 stale 判定把它一并计入）。
2. 锁定期间冲突抽取没有改写锁定事实（0 次误写）；林岚改口链 0 条旧条残留；分支 B 5 个检查点均未出现 A 独有的铜钥匙。
3. 无关注入偏高（223/235 = 94.9%）：记忆预算 86.7% 用满，24 条长噪声与重复路灯占据大部分记忆行。

### RECORDED（deepseek-chat）

1. **抽取把探针问题与闲聊都当成了事实**：44 批真实抽取回放后入库 113 条（计划语句只有 44 条埋点）；例如第 102 批把「林岚现在还喜欢春雨吗？」抽成 `林岚 likes 春雨`，第 108 批把「我现在是在码头做事吗？」抽成 `用户 works_at 码头`，第 90/96 批把探针问句抽成 `asks_about` / `has_preferred_season` 事实。定位在**抽取**。
2. **林岚旧喜好 3 条仍有效，旧事实回潮 3/3 探针**：真实抽取用 `dislikes` 表示「不再喜欢」，`likes 冬雪` / `likes 秋天` 的正文（「已改为冬雪」「改喜欢秋天」）没有点名旧取值；`FactLifecycle` 只按同关系与点名作废，`LINK` 在这几批返回 `{"links":[]}`，于是 `林岚 likes 春雨/冬雪/秋天` 都留在库里。第 96、102 轮探针的记忆块仍注入「林岚说她喜欢春雨。」定位在**抽取 + 对照 + 生命周期**。
3. **码头旧条回潮与 ORACLE 同因**：修正录制驱动的锁定目标解析后，第 12 批 `用户 works_at 码头` 被真正锁定；第 24 批插入 `works_at 书店`；解锁后第 30 批重述「书店」因 `duplicate` 提前返回，码头旧条仍 active，第 108 轮探针又注入了「我在码头做事。」。
4. **有效事实召回 5/10、间接 4/7 与 3/6**：缺少的目标是「冬天」「什么季节都不喜欢」×2、「旧怀表」「靠窗的位置」。这些目标事实都在库里（`storedTargets` 为真），失败在**选择/候选上限**：113 条事实下候选上限 24 条，预算只用 57.8%，关键字没命中的目标被挤在 24 条之外。
5. 锁定本身 0 次误写；分支 B 5 个检查点 0 泄漏（但分支 A 的钥匙事实由夹具给出，不是录制产物）。

## 未验证

- **最终回答正确率**：录制包含 44 批 EXTRACT/LINK，没有让主模型回答探针；要补需要在评测里增加 MAIN 调用并判定正确答案。
- 分支 A 的铜钥匙事实不来自真实抽取；录制只覆盖线性主会话的抽取与对照，分支隔离验证的是过滤与活跃路径。
- 只有一段会话、9 个探针，样本量小；结论只覆盖这套夹具与当前管线。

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

## 下一步建议（按失败定位）

1. **版本控制注意**：录制夹具 `long-memory-log.json` 与两份基线数字已冻结在测试与 git 里；改抽取或对照提示词必须重录再回放，只改选择器/生命周期则直接回放。
2. **生命周期**：至少对单值关系，`FactLifecycle.integrate` 在重述时应继续作废同键旧单值；对 `dislikes` 这类否定事实，需要决定是否把第一版「不再/已改为」语义与改口链联动。
3. **选择器**：113 条事实下候选上限 24 把相关事实挤出；可评估按关键词/类型分层配额或提高候选上限，但不能只靠它刷分。
4. **抽取提示词**：探针问句与环境闲聊被当成事实，是 RECORDED 低命中与高噪声的主要来源；改提示词后必须重录。
