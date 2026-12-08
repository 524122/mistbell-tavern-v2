# 回合账本架构

- 状态：设计提案（决策见 `docs/adr/0002-turn-ledger-architecture.md` 与 `docs/adr/0003-extension-boundary.md`）
- 日期：2026-12-07
- 范围：M2 之后的架构演进。已提交的 M1/M2 行为不变，按第 11 节分步迁移。

## 1. 为什么换

产品主张只有一句：长对话里，早期说过的事在上下文被截断之后，还能不能送进提示词。要让这句话成立并且可信，用户得能看见「这一轮到底喂了什么、为什么喂它」。现在的代码离这个要求还差三步：

1. **装配是单体。** `data/prompt/PromptBuilder.kt` 把段序写死在一个函数里，世界书只在「角色定义前 / 角色定义后」两个位置分流。M3 的记忆、之后的预设、作者注释、多本书，每一样都要往同一个函数里塞，每塞一次都要重排一次顺序。
2. **回合没有引擎。** `ui/chat/ChatViewModel.kt` 直接编排「取提供商 → 装配 → 流式 → 落库」。这段逻辑依赖 Android 运行时，单测不到；回合之后要做的事（记忆抽取、新旧对照）没有地方挂。
3. **溯源是副产物。** `InjectionTrace` 是 `PromptBuilder` 顺手产出的，还把每条历史消息的正文整段复制进 `messages.trace_json`。会话越长，库里重复的正文越多。

约束照旧：单模块、手工 DI、Room 每版迁移加迁移测试、只有一套 OkHttp、SillyTavern 只按格式互操作、新依赖过 `licenseGuard`。

## 2. 新形式是什么

SillyTavern 与 DSH 酒馆插件都是「管线 + 插件」：前者往生成管线里插钩子，后者往宿主里装同进程模块。本设计换了个支点——回合账本：

- 扩展不是插件，是**贡献者**：只能往账本里添带出处的条目。
- 提示词不是拼出来的，是账本**渲染**出来的。
- 宿主不是被扩展的容器，是唯一被允许产生**副作用**的地方。

三条原则：

1. **一切皆贡献。** 提示词里的每一段都必须来自一个贡献者，带着出处、理由和成本。没有「顺手拼进去」的文本。
2. **账本是第一等公民。** 账本不是日志，是装配的产物和真相。溯源面板、评测、审计读的是同一份账本。
3. **副作用归宿主。** 纯核心不做 I/O。读写库、发请求、落库、调度任务都发生在外壳里，由回合产出的效果驱动。

不引入：事件溯源、CQRS、多模块、DI 框架、第二套 HTTP 栈。

## 3. 结构

```
ui/          Compose 页面：只读状态、只发意图
  │ 意图
host/        外壳：TurnRunner、效果解释器、Room 存取、LlmClient、回合后任务
  │ 纯函数调用
core/        纯核心：回合机、席位、贡献者接口、裁决、预算、账本（不依赖 Android）
  ▲ 注册                 ▲ 注册
capability/  内置贡献者：角色卡、世界书、宏、历史窗口、记忆、人设、预设
extension/   扩展宿主：包管理、权限、GuestRuntime、API 版本
interop/     ST 适配器：卡、世界书、预设的解析与导出（只做格式）
di/          AppContainer（手工注入）
```

依赖规则靠第 12 节的守护测试守住：

| 包 | 能依赖 | 不能依赖 |
|---|---|---|
| `core` | 无 | 其他所有包，连 `android.*`、`androidx.*`、`okhttp3.*` 也不行 |
| `capability` | `core` | `host`、`ui`、Android |
| `interop` | `core` 里的资源模型（`CharacterCard`、`WorldBook` 等） | `host`、`ui`、Android |
| `extension` | `core` | Room、OkHttp、Keystore |
| `host` | `core`、`capability`、`interop`、`extension` | `ui` |
| `ui` | `host`（经 ViewModel） | 直接碰 Room 与网络 |

## 4. 回合与阶段

一次用户输入到一次模型回复是一个回合。回合里的每一次模型调用是一个阶段，每个阶段一份账本：

| 阶段 | 什么时候跑 | 产物 |
|---|---|---|
| `MAIN` | 用户发送 | 用户看到的回复 |
| `EXTRACT` | 回合后异步，旧仓库是每 3 轮一次 | 抽取出的事实 |
| `LINK` | `EXTRACT` 之后 | 新旧事实的对照关系 |

阶段化把旧仓库的一条纪律变成了机制：改了抽取或对照提示词必须重录再回放（`docs/legacy/HANDOFF.md`）。抽取提示词现在进 `EXTRACT` 账本，回放先比 digest，不一致直接失败，不再靠人记。

回合状态机是纯函数：`TurnState + TurnEvent → (TurnState, List<Effect>)`。

```
Idle ──Start(snapshot)──▶ Assembled(ledger, request)
                              │ CallModel
                              ▼
                          Streaming(partial) ──Chunk──▶ Streaming(partial)
                              │ Done / Failed / Cancelled
                              ▼
                          Settled(outcome) ──Persist*──▶ Idle
```

效果只有宿主能执行：`PersistUserMessage`、`CallModel`、`PersistAssistant`、`PersistLedger`、`EnqueuePhase`。取消时已收到的部分回复照旧落库，不做失败回滚。

## 5. 装配：席位、贡献者、裁决

### 5.1 席位

席位是提示词布局的词汇，是数据，不是代码里的分支。序号留出间隔，加位置只加一行。

| 序 | 席位 | 现状对应 |
|---|---|---|
| 10 | `before_char` | 世界书 position 0 |
| 20 | `character` | 卡的 description / personality / scenario |
| 30 | `after_char` | 世界书 position 1 |
| 40 | `system` | 卡的 system_prompt |
| 50 | `example_top` | 世界书 position 5 |
| 60 | `example` | 卡的 example_message |
| 70 | `example_bottom` | 世界书 position 6 |
| 80 | `history` | 历史消息，带深度锚点 |
| 90 | `post_history` | 卡的 post_history_instructions |
| 100 | `author_note` | 世界书 position 2 / 3 |
| 110 | `input` | 本轮输入 |
| — | `outlet(name)` | 世界书 position 7 |

现在只有 10、20、30、40、60、80、90、110 有内容。其余席位按策略回落到 `after_char`，并在账本里标 `Fallback`——这正是 M2 现在的做法，只是从硬编码变成策略项。

右列的 position 数字是 SillyTavern 的字段，映射发生在世界书能力里，不在核心。

### 5.2 贡献者

```kotlin
interface Contributor {
    val id: ContributorId
    val slots: Set<Slot>          // 能落在哪些席位
    val reads: Set<SourceKind>    // 要读哪些来源；扩展的权限就是从这里来的
    val budget: BudgetClass       // 消耗哪类预算
    fun contribute(view: TurnView, ctx: TurnContext): List<Contribution>
}
```

`TurnView` 是只读视图，只暴露 `reads` 里声明的来源，没声明的就是看不到。`TurnContext` 给的是纯工具：按作用域渲染（先宏，再是声明过 `transform` 的扩展）、token 估算、由回合种子派生的随机数。

```kotlin
data class Contribution(
    val slot: Slot,
    val source: SourceRef,     // 引用：CardField / Message(id) / BookEntry(book, uid) / Fact(id) / Extension(pkg, name)
    val label: String,
    val text: String,
    val tokens: Int,
    val order: Int,           // 席位内注入序
    val rank: Int,            // 预算类内消费序：谁先占预算
    val budget: BudgetClass,
    val reason: Reason,        // KeywordHit(keys) / Constant / Recalled(score) / Window / ...
)
```

内置能力（角色卡、世界书、宏、历史窗口、记忆）和第三方扩展是同一种东西：都是贡献者。扩展经 `ExtensionContributor` 适配成普通贡献者，裁决器眼里没有内外之分；区别只在宿主给它们的视图有多大。

### 5.3 裁决

裁决器是纯函数：输入全部贡献、预算策略和上下文长度，输出账本和最终消息。

- **席位内排序**：`order` → 贡献者注册序 → 来源稳定键。同一份输入永远得到同一个顺序。
- **预算**：按 `BudgetClass` 分配额度，每类带一个裁剪策略，按 `rank` 扣。消费口径沿用 `data/worldbook/WorldBookBudget.kt` 现有的那套（constant 先装、insertion_order 降序、溢出即停、ignoreBudget 豁免），它已经有单测。
- **历史窗口**：在剩余额度里取最新的后缀。被截掉的消息在账本里记 `Truncated`——「截断」这件事第一次变得可见。
- **不支持的席位**：按策略回落并标注，不静默丢掉。

贡献者负责「哪些内容相关」，裁决器负责「装不装得下」。预算只有一处实现。

### 5.4 确定性

时间不进入核心；随机只走 `TurnContext` 里由回合种子派生的随机数；宏只认确定性宏（`MacroEngine` 现在的口径）。所以：同一份快照、同一组贡献者版本，得到同一份账本。这是评测回放能成立的前提。

## 6. 账本

```kotlin
data class Ledger(
    val schema: Int,
    val turnId: Long,
    val phase: Phase,
    val entries: List<LedgerEntry>,
    val totals: Totals,          // 各类预算的额度与实用量、窗口大小、被截断条数
    val request: RequestRecord,  // 模型、参数、端点（脱敏）
    val digest: String,
)

data class LedgerEntry(
    val slot: Slot,
    val source: SourceRef,       // 引用，不是正文
    val label: String,
    val reason: Reason,
    val decision: Decision,      // Included / Dropped(why) / Truncated / Fallback(from)
    val tokens: Int,
    val textHash: String?,       // 正文摘要：按需回查时校验原文没变
)
```

三条规矩：

1. **正文按引用存。** 历史段只存消息 id，不复制正文。溯源面板要显示正文时按 id 回查，并用 `textHash` 校验；原文被改过就显示「原文已变更」。这同时解决了 `trace_json` 重复正文的问题。
2. **digest 是闸门。** digest = 规范化 JSON（快照摘要 + 贡献者版本 + entries + 消息列表）的 SHA-256。回放先比 digest。
3. **旧数据兼容。** M1/M2 的 `messages.trace_json` 里的 v1 `InjectionTrace` 用兼容器读；溯源面板先读账本，读不到再退回 v1。不做一次性全量迁移。

存储（Room v4）：

```sql
CREATE TABLE ledgers (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  conversation_id INTEGER NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
  turn_id INTEGER NOT NULL,             -- 开回合的那条用户消息 id
  phase TEXT NOT NULL,
  variant_message_id INTEGER,           -- MAIN 阶段对应的 assistant 消息；回合后阶段可空
  schema_version INTEGER NOT NULL,
  ledger_json TEXT NOT NULL,
  digest TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE INDEX index_ledgers_turn ON ledgers(turn_id, phase);
```

`turn_id` 直接用用户消息 id，不另建 `turns` 表：现有会话里每条用户消息天然开一个回合，回合后阶段挂在同一个 id 上。

## 7. 资源、绑定与消息树

**资源库。** 角色卡、世界书、人设、预设、扩展各自成库。

**绑定。** 新增 `bindings(conversation_id, kind, ref_id, enabled, position)`。会话创建时把角色的默认绑定复制进来（卡内嵌世界书、默认人设），之后逐会话勾选。复制的是「绑哪几本」，不是内容：书的内容被编辑或重新导入，绑定照常指向同一行。

现状是 `conversations.character_id` 一条外键加 `world_books.character_id` 一次查询，只能绑一本。改成绑定表之后，「换世界」就是换勾选，不改内容。扩展也是绑定的一种，会话里逐个开关。

**消息树。** `messages` 加 `parent_id`，`conversations` 加 `active_leaf_message_id`。活跃路径 = 从活跃叶沿 `parent_id` 走回根。swipe 是同父多子选其一，分支是从某条消息另开叶，回退是换活跃叶，都不删数据。账本里的 `Message(id)` 指向具体消息，所以分支之后旧回合的溯源仍然成立。

两项都在 M3/M4 落地（迁移路径第 4 步），M2 不动。

## 8. 记忆怎么接进来（M3）

记忆是能力，不是核心：

- `MemorySource` 提供事实（active / superseded / locked，带来源消息）和原句召回。
- `MemoryContributor` 按 `docs/legacy/HANDOFF.md` 现在的选择器口径选：关键词命中最多 3 条、按类型轮转、候选上限 24、正文含「已改为」或「不再」的同类型优先。预算走 `MEMORY` 类：上下文的 25%，夹在 120 到 1200。
- 注入标题「## 已知事实」「## 早先原句」由贡献者决定；账本记 `Recalled(factId, version, score)`。
- 回合后的 `EXTRACT` 与 `LINK` 两个阶段作为效果入队，各自留账本。
- 作废规则（单值关系、多值关系、锁定）留在记忆能力内部，不进核心。
- 向量索引是投影不是权威（沿用旧仓库结论）；选型留给 M3 自己的 ADR。

评测口径跟着变：`docs/legacy/MEMORY_EVAL.md` 里的注入命中率、过期注入率、噪声率、成本，都可以直接从账本算，不用再解析提示词文本。

## 9. 扩展

### 9.1 形态

扩展包是一个 ZIP：`manifest.json` + `module.wasm` + 可选的 `assets/`，解包到应用私有目录 `files/extensions/<id>/`，不进 Room。安装只走本地文件（系统文件选择器），v1 不做在线分发、不做自动更新。

```json
{
  "id": "com.example.rainy-mood",
  "name": "雨天氛围",
  "version": "1.2.0",
  "api": "1.0",
  "license": "MIT",
  "entry": "module.wasm",
  "permissions": {
    "reads": ["character", "input", "history"],
    "slots": ["after_char"],
    "transforms": ["card.description"],
    "proposesFacts": false,
    "modelCallsPerTurn": 0
  },
  "limits": { "maxTokensPerTurn": 300, "maxMillisPerCall": 50, "maxMemoryPages": 16 },
  "settings": [{ "key": "intensity", "type": "int", "default": 2, "min": 0, "max": 5, "label": "强度" }],
  "sha256": "..."
}
```

### 9.2 运行时

`GuestRuntime` 是宿主和扩展之间唯一的门：

```kotlin
interface GuestRuntime {
    fun load(pkg: ExtensionPackage): Guest

    interface Guest {
        fun invoke(entry: String, request: JsonObject, limits: Limits): JsonObject
        fun close()
    }
}
```

建议实现是 WebAssembly：[Chicory](https://github.com/dylibso/chicory)，纯 Java、零原生依赖，仓库 LICENSE 是 Apache-2.0（已核对）。选它的理由：

- 真正隔离。扩展拿不到没给它的东西——不是「不该拿」，是「拿不到」。这回答了 ADR-0001 里「进程内无法真正隔离」那条待验证问题。
- 不需要 NDK，一个原生库都不带。
- 确定性。没有时钟和随机数导入，同一请求同一响应。

风险也在这里：Chicory 官方 `android-tests` 的 README 要求模拟器 API 不低于 33，本项目 minSdk 26，能不能跑、跑多快要实测。备选是 JS 解释器（QuickJS 系绑定，许可证与维护状态要逐个核实）。扩展点契约与运行时无关，这是 9.3 把请求响应定成 JSON 的原因：换运行时不改契约。

配套两个薄 SDK（Rust 与 AssemblyScript）封装 ABI，扩展作者不直接碰线性内存。

### 9.3 扩展点 v1

| 扩展点 | 请求 | 响应 | 宿主校验 |
|---|---|---|---|
| `contribute` | 回合元数据、按权限裁剪的视图、预算 | 贡献列表 | 席位在白名单、总 token 不超上限、文本长度、无控制字符 |
| `transform` | 作用域、文本 | 变换后的文本 | 作用域在白名单；输出不超过输入的倍数上限；不作用于历史消息 |
| `proposeFacts` | 消息窗口、已有事实 | 事实与对照关系 | 引用的消息 id 存在；过一遍生命周期规则；来源标 `Extension(pkg)` |
| `requestModelCall`（响应里的字段） | 用途、消息、maxTokens | 宿主代调用的结果，续跑时给回扩展 | 每回合次数上限、token 上限；用会话自己的提供商，扩展看不到密钥和端点 |

第四项是「沙箱里没有 I/O，只有请求」：扩展不能自己发请求，只能在响应里提出请求，宿主决定执不执行。执行时作为一个独立阶段留账本，回放时喂录制结果。

历史消息不做 `transform`，与 `MacroEngine` 现在的口径一致：库里存的是当时已经渲染过的文本，再替换一次会改写用户说过的话。

落地顺序：`contribute` 与 `transform` 先做；`proposeFacts` 与 `requestModelCall` 等 M3 记忆稳定后再开。

扩展点的边界（哪些能力不开放给扩展、视图怎么过滤）见 `docs/adr/0004-incremental-absorption.md` 的「与 ADR-0003 的边界」。

### 9.4 权限、版本、卸载

- **权限**在清单里声明，安装时由用户逐项确认，运行时由 `TurnView` 强制。历史只给窗口内的最近 N 条，不给整段会话。
- **版本**：`api` 用主.次；破坏性变更升主版本，旧主版本至少保留一个里程碑的兼容层。账本记 `pkg@version`，评测夹具固定版本，版本对不上回放失败并报出是哪个扩展。
- **卸载**：删包和它的设置。扩展不能写库，所以它没有「自己的数据」；它提议的事实和历史账本保留，标成「来自已卸载的扩展」。
- **设置**：清单里声明 schema，宿主用内置控件渲染，值存 `extension_settings` 表，每次调用随请求传给扩展。扩展不自带界面。

### 9.5 明确不做

任意代码、反射、字节码改写、扩展自带网络、扩展自带界面、扩展建表、扩展之间互相调用。

## 10. 与 SillyTavern、DSH 酒馆插件的关系

两者都不是原型。借鉴的是它们验证过的做法，形式是新的。

| 借鉴 | 出处 | 本设计的做法 |
|---|---|---|
| 宿主掌会话、历史与最终请求 | DSH 插件的共识 | 外壳是唯一有副作用的地方 |
| 资源按库管理、会话勾选 | 2380557712/dsh-tavern | `bindings` 表，会话继承角色默认 |
| 请求溯源 | pmp-dsh-tavern 的 Tavern Trace | 账本升为一等公民，正文按引用回查 |
| 卸载不伤宿主数据 | pmp-dsh-tavern | 扩展不写库，卸载只删包和设置 |
| 一次模型调用做一件事 | flizzywine/dsh-tavern、NextTavern 的分步 | 只借「阶段」：每次调用一份账本 |

| 不采用 | 原因 |
|---|---|
| 同进程插件 | DSH 的 `inject` 只能管「能不能拿到服务」，管不了「拿到之后能做什么」（其文档原话）；pmp-dsh-tavern 的安全警示写明，安装等同于允许其代码在 Host 与浏览器页面中运行。做不到「受限」 |
| 钩子加共享会话状态 | SillyTavern 的扩展是浏览器与 Node 里的 JavaScript，没有隔离；共享可变状态让「同一输入同一提示词」不成立 |
| 工具调用循环 | README 明确不做 Agent 运行时 |
| 卡内 HTML/JS 前端 | README 明确只留一条 Markdown 渲染路径 |

## 11. 迁移路径

每一步一个 PR，`checkAll` 全绿，对外行为不变（除非注明）。

| 步 | 内容 | 守住什么 |
|---|---|---|
| 1 | 立 `core`：席位、贡献、账本、裁决、预算，纯 Kotlin 加单测。把 `PromptBuilder` 拆成四个内置贡献者（卡、宏、世界书、历史），裁决器拼出与现在逐字节相同的提示词 | 新增「新旧输出逐字节相等」测试；现有 `PromptBuilderTest` 全绿 |
| 2 | 账本落库：Room v4 加 `ledgers` 表，兼容器读 v1 `trace_json`，溯源面板改读账本 | 迁移测试；旧会话的溯源仍能打开 |
| 3 | `TurnRunner` 落地：把 `ChatViewModel` 的编排搬进外壳，ViewModel 只剩状态 | 取消时部分回复仍落库 |
| 4 | 绑定与消息树：Room v5 加 `bindings`、`messages.parent_id`、`conversations.active_leaf_message_id` | 迁移测试；现有会话的活跃路径等于现有消息顺序 |
| 5 | M3 记忆按贡献者加阶段接入 | `EXTRACT` 账本的 digest 闸门 |
| 6 | 扩展宿主：先做 `GuestRuntime` 验证性 spike，再做包管理与扩展点 v1 | spike 不过就换运行时，契约不变 |

第 1 步不引入历史窗口和任何新预算，行为与 M2 完全一致；第 5 步才启用 `MEMORY` 预算和窗口。

## 12. 测试与质量门

- **核心单测**（纯 JVM）：席位排序、预算消费、裁决、账本序列化与 digest、回合状态机。
- **黄金测试**：固定快照得到固定账本 JSON；提示词逐字节回归。
- **回放**：评测夹具改读账本，digest 不一致即失败。
- **架构守护**（新增）：一个 JVM 单测扫描源码，断言 `core` 与 `capability` 不 import `android.*`、`androidx.*`、`okhttp3.*`。
- **扩展**：扩展只能经 `GuestRuntime` 进核心；沙箱上限、权限裁剪、输出校验各有单测。
- 现有五项质量门不变。新依赖（例如 Chicory）照常过 `licenseGuard`。

## 13. 风险与待验证

| 风险 | 处理 |
|---|---|
| Chicory 在 minSdk 26 上不可用或太慢 | 第 6 步先做 spike；不过就换 JS 解释器，契约不变 |
| 扩展往提示词里注入引导性文本 | 与 ST、DSH 同源，无法消除；账本标来源，让它可见 |
| 账本引用回查时原文已被改或已删 | `textHash` 校验，界面显示「原文已变更」 |
| 类型和间接层变多 | 靠架构守护、黄金测试和「新行为必配单测」压住；第 1 步的逐字节等价测试是安全网 |
| 应用商店对运行时加载第三方代码的政策 | 待核实（ADR-0003 列为待验证） |

## 参考

只读了下列项目的公开说明文档，没有读实现代码；AGPL / GPL 仓库（flizzywine/dsh-tavern、NextTavern）只借鉴结构思路，不引入也不改写代码。

- [Player-MINEPIG/dsh-tavern](https://github.com/Player-MINEPIG/dsh-tavern)
- [2380557712/dsh-tavern](https://github.com/2380557712/dsh-tavern)
- [flizzywine/dsh-tavern](https://github.com/flizzywine/dsh-tavern)
- [a86582751/dsh-nexttavern](https://github.com/a86582751/dsh-nexttavern)
- [DeepSeek Harness 文档：Plugin Anatomy](https://deepseekdocs.com/en/docs/learn/core/plugin-anatomy)
- [dylibso/chicory](https://github.com/dylibso/chicory)
