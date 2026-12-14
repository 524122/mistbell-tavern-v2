# 会话记忆基线（ORACLE）

- 状态：本仓库这套选择器和作废规则的实测数字
- 日期：2026-12-09
- 来源：`MemoryOracleTest`，报告在 `app/build/reports/memory-eval/report-oracle.md`
- 相关：ADR-0006（不做向量索引）、`docs/legacy/HANDOFF.md`（旧仓库基线，只作对照，不改）

## 测的是什么

JVM 单测。没有调用模型，也没有向量。12 个合成会话的事实由夹具直接给出，测的是作废规则和 `MemorySelector`。

每个会话四条金标：任职（单值，书店改为另一处）、喜好（多值，点名「不再喜欢春雨，已改为冬雪」后作废春雨）、持有（多值，白猫保留）、一条噪声。另外四条填充事实把预算挤满，用来看无关探针会不会把金标从尾部挤掉。上下文 480 token，记忆预算按 25% 夹到 120。

探针 48 条：每会话 3 条关键词（店、冬雪、猫）加 1 条无关（航天飞机）。

## 数字

| 项 | 结果 |
|---|---|
| 会话 | 12 |
| 探针 | 48 |
| 关键词命中 | 36 |
| 无关探针未漏出金标 | 12 |
| 旧取值仍是当前行 | 0 |
| 未点名的多值仍在 | 12 |
| 噪声行被注进关键词探针 | 0 |

关键词 36/48 是这套夹具在当前预算下的上限：无关的 12 条本来就不该命中。作废后春雨不再是活动行；未点名的白猫 12 条都还在。

## 真实录制

- 状态：12 段短对话已用真实模型录完，并离线回放
- 日期：2026-12-09
- 模型：`deepseek-flash`，官方 `https://api.deepseek.com`，思考关闭，temperature 0
- 来源：`MemoryLiveRecordTest` 写入 `app/src/test/resources/fixtures/extraction-log.json`
- 报告：`app/build/reports/memory-eval/report-recorded.md`
- 回放：`RecordedReplayTest.frozenLogReplaysWithoutCallingTheNetwork` 不打网络，重算数字与夹具一致

每段正好 3 条用户消息，抽一次。探针是每段的三个期望词（书店、冬雪、白猫），共 36。上下文 480。回放先比 EXTRACT 的 `promptDigest`，对不上就停，不解析输出。

| 项 | 结果 |
|---|---|
| 会话 | 12 |
| 探针 | 36 |
| 关键词命中 | 36 |
| 旧的 likes 春雨仍有效 | 0 |
| 短对话关键词探针里出现路灯 | 33 |

36/36 是三个期望词都进了记忆块。这批每段只有 3 条用户消息，全部处于同一抽取批次，适合核对抽取和注入是否串起来。

长期要回答的是：早期消息退出上下文后，玩家换一种说法提起旧事，相关事实还能否进入提示词。长期命中率和噪声率留待有相应语料和录制预算后再实测。

旧值只认活动事实里的 `likes 春雨`。s01、s02、s05、s08、s11 把「不再喜欢春雨」写成了 `dislikes 春雨`，取值文本仍是春雨，但关系已经不是 likes，所以不算旧的喜欢还有效。按这个口径，12 段里没有留下 `likes 春雨`。

路灯次数是关键词探针注入块里出现「路灯」的次数。11 段抽进了「路灯还亮着」，事实很短，都放得进 120 token 的预算下限，所以这 11 段的 3 条探针都带上了路灯，合计 33。s09 没有抽路灯。脚本每段都写了「路灯还亮着」。这个 33 只记这批短对话，长期噪声率留待上面说的实测。

## 这两组数字各自是什么

ORACLE 是夹具直接给出的事实，测作废和选择器。RECORDED 是这次 `deepseek-flash` 对 12 段短对话的抽取，再走同一套作废和选择器。

旧仓库的注入命中 62% 和 ORACLE 89.1% 是另一套语料、另一套抽取。改抽取或对照提示词之前，要按 `docs/legacy/HANDOFF.md` 重录再回放。只改选择器或作废规则时，可以沿用这份 `extraction-log.json`，回放后的数字变了要改夹具里存的那一组。

`checkAll` 不传 `-Pmistbell.eval.live=1` 时不会再打模型。

长对话（132 轮）的 ORACLE 与真实模型 RECORDED 基线见 [long-memory-baseline.md](long-memory-baseline.md)；RECORDED 由 `deepseek-chat` 录制，回放夹具在 `app/src/test/resources/fixtures/long-memory-log.json`，重录入口同样用 `-Pmistbell.eval.live=1`。
