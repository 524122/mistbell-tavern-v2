# 长对话记忆基线（ORACLE 离线）

- 状态：ORACLE 离线基线与录制回放链路已完成；真实模型 RECORDED 尚未产出（本机未设置 `MISTBELL_EVAL_API_KEY`）
- 日期：2026-12-14
- 分支：`test/long-memory-eval`
- 来源：`LongMemoryReplayTest`、`LongMemoryRecordedReplayTest`；报告写入 `app/build/reports/memory-eval/long-memory-report.md`（不进 git）
- 相关：`docs/architecture/memory-baseline.md`（12 段短会话基线）、ADR-0006（不做向量索引）、`docs/legacy/MEMORY_EVAL.md`（旧仓库方法论，只读）

## 先修的前置缺口：历史窗口

测现状时发现 `PromptBuilder` 会把活跃路径上的全部历史都放进最终请求，`contextTokens` 只约束了世界书和记忆预算。132 轮会话的早期原话因此永远不会离开直接历史，记忆召回也就测不出来（也与 `docs/architecture/turn-ledger.md` 里「剩余额度取最新后缀并在账本记 Truncated」的设计不符）。

本分支补了 `HistoryWindow`：先扣掉其余已决定注入的段落，剩余额度从最新一条历史往前装，装不下的旧消息标记为 `truncated`，只进溯源、不进最终请求。`PromptBuilderTest`、`LongMemoryPromptTest` 等既有测试仍全绿。

## 夹具与口径

- 夹具：`long-memory-eval` 新增的 `LongMemoryFixture`。132 轮 = 264 条消息；1 轮 = 1 条用户消息 + 1 条助手回复。
- 抽取批次：每 3 条用户消息一批（与生产 `ExtractBatch.EVERY = 3` 一致），共 44 批。
- 上下文：2048 token；记忆预算：`MemorySelector.budgetOf(2048)` = 512 token（25%）。
- 埋点：早期偏好「下雪的冬天」、林岚的喜好改口链（春雨→冬雪→秋天→取消）、多值宠物（白猫、黑狗）、锁定冲突（码头→书店）、旧怀表、桂花茶、靠窗的位置；24 条长环境噪声 + 5 次重复「路灯还亮着」+ 早期重复事实。
- 探针：9 个，位于第 82–128 轮；有效探针要求目标原话（及旧行来源）不在最终请求的直接历史里，且答案词不出现在角色设定、世界书或历史里。9/9 有效，无答案泄露。
- 分支：第 60 轮后另开分支 A（捡到铜钥匙）与重生成分支 B'；分支 B 检查 5 个时点：当前活跃路径、从 A 切回、回退到共同祖先、重新生成、重启后。
- 证据级别：ORACLE（夹具直接给出事实，不调用模型）；不是 RECORDED，也不包含真实模型回答。

## 指标（ORACLE，2026-12-14 本次运行）

| 项 | 结果 | 说明 |
|---|---|---|
| 轮数 / 消息数 | 132 / 264 | 100 轮以上 |
| 抽取成功 · ORACLE 合成 | 44/44 批；44 条计划事实全部可解析，重复跳过 7 条 | 夹具构造值，不代表模型 |
| 探针 / 有效探针 | 9 / 9 | 无答案泄露 |
| 有效事实召回率 | 10/10（100.0%） | 目标取值进入记忆块 |
| 间接提问召回率 | 7/7 目标（100.0%）；整题全中 6/6 | 探针与原话无连续两字重合 |
| 旧事实回潮 · 探针级 | 1/3（33.3%） | 第 108 轮仍注入「旅人在码头做事」 |
| 旧事实回潮 · 库内 | 1 条（码头）；林岚旧条 0 条 | 解锁后再抽取，旧单值仍 active |
| 无关注入率 · 行级 | 223/235（94.9%） | 9 个探针的记忆行里只有 12 行是目标事实 |
| 锁定误写次数 | 0 | 冲突抽取期间锁定事实保持 LOCKED |
| 分支泄漏率 | 0/5 | 分支 A 对照命中铜钥匙 = true |
| 预算占用 · 记忆块 | 平均 444.0 / 最大 456 / 512 token（平均 86.7%） | 候选上限和预算都在用 |
| 预算占用 · 总提示词 | 平均 2042.0 / 最大 2048 / 2048 token | 256 条历史里保留 129–136 条，截断 33–122 条 |
| 合成事实 | 计划 44，主会话入库 37，结束时 37（含早期被作废行） | 重复 7 条被去重 |
| 处理耗时（本次运行，仅参考） | 总约 230 ms；探针装配中位约 17 ms | 本机 JVM 一次运行，不可用于回归比较 |

## 失败样例与定位

1. **第 108 轮探针「我现在是在码头做事吗？」仍注入旧行「旅人在码头做事」**。库内核对显示这条旧 `works_at` 事实在解锁并重新抽取后仍是 `active`。定位在**生命周期/合并**：第 42 批时旧条因锁定未被作废、新条「书店」入库；第 48 轮解锁后，第 30 轮/第 51 批的同键同值重述触发 `FactLifecycle.integrate` 的 `duplicate` 提前返回，没有顺带作废同键的旧单值「码头」。之后选择器按关键词命中把旧行排到前面。
   - 复现：见 `LongMemoryFixture` 第 12、22、30 轮事件与 `LongMemoryRunner`；修掉后要同步更新 `LongMemoryReplayTest` 冻结的数字和本文。
2. 锁定期间冲突抽取没有改写锁定事实（0 次误写）；林岚的改口链 0 条旧条残留；分支 B 5 个检查点均未出现 A 独有的铜钥匙。
3. 无关注入偏高（223/235 = 94.9%）：记忆预算 86.7% 用满，24 条长环境噪声和重复路灯占据了大部分记忆行；目标事实仍能靠类型轮转进入，但每个探针只有 1–2 行真正相关。

## 未验证与阻塞

- **真实模型抽取（RECORDED）未产出**：本机没有设置 `MISTBELL_EVAL_API_KEY`，因此没有真实模型抽取成功率、真实噪声率与最终回答正确率。
- 录制入口已实现：`LongMemoryLiveRecordTest` 通过 `-Pmistbell.eval.live=1` 与 `MISTBELL_EVAL_*` 环境变量调用真实模型，记录每批 EXTRACT 与 LINK 输出及 `promptDigest`，写入 `app/src/test/resources/fixtures/long-memory-log.json`；录制完成后 `LongMemoryRecordedReplayTest` 会在离线回放中先比 digest，再重算同一套指标。
- 已用合成录制验证同一条链路：`LongMemoryRecordedReplayTest.syntheticRecordingReplaysThroughTheSamePipeline` 不联网，得到的指标与 ORACLE 逐项一致；改坏 digest 会被 `ReplayStopped` 拦下。
- 只有一段会话、9 个探针，样本量小；结论只覆盖这套夹具与当前管线。停靠键盘/真机页面不属于本项。

## 怎么跑

```powershell
cd D:\mistbell-tavern
# ORACLE 离线基线（质量门内也会跑，不联网）
.\gradlew.bat :app:testDebugUnitTest --tests "com.mistbell.tavern.data.memory.LongMemoryReplayTest" --console=plain
# 报告：app/build/reports/memory-eval/long-memory-report.md

# 录制回放（没有 fixtures/long-memory-log.json 时跳过真实录制那一支）
.\gradlew.bat :app:testDebugUnitTest --tests "com.mistbell.tavern.data.memory.LongMemoryRecordedReplayTest" --console=plain

# 真实模型录制（需要环境变量；密钥只放环境变量，不要写进仓库或对话）
$env:MISTBELL_EVAL_API_KEY = '<你的密钥>'
$env:MISTBELL_EVAL_BASE_URL = 'https://api.deepseek.com'
$env:MISTBELL_EVAL_MODEL = 'deepseek-chat'
.\gradlew.bat :app:testDebugUnitTest --tests "*LongMemoryLiveRecordTest*" -Pmistbell.eval.live=1 --console=plain
# 录制后会自动回放并把长会话录制写入 app/src/test/resources/fixtures/long-memory-log.json
```

## 下一步建议

1. 先用真实模型跑 `LongMemoryLiveRecordTest`，得到 RECORDED 基线并补最终回答正确率。
2. 决定是否修 `FactLifecycle.integrate` 的「重复即提前返回」：至少对单值关系，重述时仍要清掉同键的其他 active 旧条。
3. 若关注无关注入，再按失败样例讨论选择器是否该优先关键词与「已改为/不再」，或扩大夹具样本。
