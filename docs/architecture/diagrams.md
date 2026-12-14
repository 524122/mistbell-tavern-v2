# 回合账本架构图

- 状态：与设计文档同步（2026-12-07）
- 相关：`docs/architecture/turn-ledger.md`（设计）、`docs/adr/0002-turn-ledger-architecture.md`、`docs/adr/0003-extension-boundary.md`、`docs/adr/0004-incremental-absorption.md`
- 范围：M2 之后的架构演进。现状是单模块、Room v3、六张数据表。
- 约定：图与设计文档冲突时以设计文档为准；图里标「待实测」的地方还没验证。

四张图：分层与依赖、回合时序、账本与数据模型、扩展沙箱。

## 1. 分层与依赖

```mermaid
flowchart TB
  subgraph UI["ui — Compose 页面：只读状态、只发意图"]
    Screen["ChatScreen / CharacterListScreen / ProviderSettingsScreen"]
    VM["ViewModel：状态与意图"]
    Screen --> VM
  end

  subgraph HOST["host — 外壳：唯一有副作用的地方"]
    Runner["TurnRunner：编排回合"]
    Eff["效果解释器<br/>PersistUserMessage / CallModel / PersistAssistant<br/>PersistLedger / EnqueuePhase"]
    Room["Room 存取（AppDatabase）"]
    Llm["LlmClient（唯一一套 OkHttp）"]
    Sec["SecretStore（Android Keystore）"]
    Runner --> Eff
    Eff --> Room
    Eff --> Llm
    Eff --> Sec
  end

  subgraph CORE["core — 纯核心：不依赖 Android、androidx、okhttp3"]
    Machine["回合状态机<br/>TurnState + TurnEvent → (TurnState, 效果列表)"]
    Slot["席位 Slot：数据，不是分支"]
    Iface["贡献者接口 Contributor"]
    Judge["裁决器：席位排序 / 预算 / 历史窗口 / Fallback"]
    Ledger["账本 Ledger + digest"]
    Model["资源模型 CharacterCard / WorldBook"]
    Machine --> Judge
    Iface --> Judge
    Slot --> Judge
    Judge --> Ledger
  end

  subgraph CAP["capability — 内置贡献者"]
    CCard["角色卡"]
    CBook["世界书：WorldBookMatcher / WorldBookBudget"]
    CMacro["宏：MacroEngine"]
    CHist["历史窗口"]
    CMem["记忆（M3）"]
  end

  subgraph EXT["extension — 扩展宿主"]
    EPkg["包管理与权限"]
    EGuest["GuestRuntime：建议 Chicory，minSdk 26 待实测"]
    EAdapt["ExtensionContributor 适配"]
    EPkg --> EGuest
    EGuest --> EAdapt
  end

  subgraph INTEROP["interop — ST 适配器：只做格式"]
    ICodec["PngCodec / StCardCodec"]
    IParse["CardParser / WorldBookParser / WorldBookJson / JsonReaders"]
  end

  DI["di — AppContainer（手工注入）"]

  VM -->|"意图"| Runner
  Runner -->|"纯函数调用"| Machine
  CCard -->|"注册"| Iface
  CBook -->|"注册"| Iface
  CMacro -->|"注册"| Iface
  CHist -->|"注册"| Iface
  CMem -->|"注册"| Iface
  EAdapt -->|"注册"| Iface
  ICodec -->|"只依赖资源模型"| Model
  IParse -->|"只依赖资源模型"| Model
  DI -.->|"组装"| Runner
  DI -.->|"组装"| CCard
  DI -.->|"组装"| EPkg
  DI -.->|"组装"| ICodec
```

依赖规则（设计文档第 3 节）：

| 包 | 能依赖 | 不能依赖 |
|---|---|---|
| `core` | 无 | 其他所有包，连 `android.*`、`androidx.*`、`okhttp3.*` 也不行 |
| `capability` | `core` | `host`、`ui`、Android |
| `interop` | `core` 里的资源模型 | `host`、`ui`、Android |
| `extension` | `core` | Room、OkHttp、Keystore |
| `host` | `core`、`capability`、`interop`、`extension` | `ui` |
| `ui` | `host`（经 ViewModel） | 直接碰 Room 与网络 |

守护方式：一个 JVM 单测扫描源码，断言 `core` 与 `capability` 不 import `android.*`、`androidx.*`、`okhttp3.*`。

现状对应：

| 现状包 | 去向 |
|---|---|
| `data/prompt`（PromptBuilder、PromptCollector、PromptSegment、PromptMessage、MacroEngine、InjectionTrace、TokenEstimator） | 拆进 `core`（席位、裁决、账本）与 `capability`（卡、宏、历史） |
| `data/worldbook`（WorldBookMatcher、WorldBookBudget） | `capability`；预算口径进 `core` 的裁决 |
| `data/interop`（PngCodec、StCardCodec、CardParser、WorldBookParser、WorldBookJson、JsonReaders） | `interop` |
| `data/local`、`data/repository`、`network`、`data/secure` | `host` |
| `ui`、`di` | 不变 |

## 2. 回合时序

```mermaid
sequenceDiagram
  autonumber
  actor U as 用户
  participant UI as ui（ViewModel）
  participant H as host（TurnRunner）
  participant C as core（回合机与裁决）
  participant DB as Room
  participant M as LlmClient

  U->>UI: 发送消息
  UI->>H: 意图 Send
  H->>DB: 读会话快照（活跃路径、绑定、设置）
  H->>C: Start(snapshot)
  C->>C: 贡献者 contribute(view, ctx)
  C->>C: 裁决：席位排序 / 预算 / 历史窗口
  C-->>H: Assembled(账本, 请求) + 效果列表
  H->>DB: 落用户消息与 MAIN 账本
  H->>M: 流式请求
  M-->>H: Chunk
  M-->>H: Done / Failed / Cancelled
  H->>C: Done / Failed / Cancelled
  C-->>H: Settled(outcome) + 效果列表
  H->>DB: 落助手消息（取消时已收到的部分照落）

  Note over H,C: 回合后阶段异步入队，各留一份账本
  H->>C: Start(EXTRACT)
  C-->>H: Assembled + CallModel
  H->>M: 抽取提示词
  M-->>H: 事实候选
  H->>DB: 落 EXTRACT 账本与事实
  H->>C: Start(LINK)
  C-->>H: Assembled + CallModel
  H->>M: 对照提示词
  M-->>H: 新旧对照
  H->>DB: 落 LINK 账本与对照关系

  Note over H,C: A2 的 PLAN 在 MAIN 之前、CHECK 在 MAIN 之后异步；默认关，先量基线（ADR-0004）
```

回合状态机是纯函数，`TurnState + TurnEvent → (TurnState, List<Effect>)`：

```text
Idle ──Start(snapshot)──▶ Assembled(ledger, request)
                              │ CallModel
                              ▼
                          Streaming(partial) ──Chunk──▶ Streaming(partial)
                              │ Done / Failed / Cancelled
                              ▼
                          Settled(outcome) ──Persist*──▶ Idle
```

要点：

- 效果只有 `host` 能执行，`core` 不做 I/O。
- 取消时已收到的部分回复照旧落库，不做失败回滚。
- 每个阶段一份账本。改了抽取或对照提示词，`EXTRACT` / `LINK` 账本的 digest 对不上，回放直接失败。

## 3. 账本与数据模型

```mermaid
flowchart LR
  subgraph SRC["来源（SourceRef 是引用，不是正文）"]
    SCard["CardField 卡字段"]
    SBook["BookEntry(book, uid) 世界书条目"]
    SMsg["Message(id) 历史消息"]
    SFact["Fact(id) 事实（M3）"]
    SExt["Extension(pkg, name) 扩展"]
  end

  CONTRIB["贡献者 Contributor.contribute(view, ctx)<br/>内置能力与第三方扩展是同一种东西"]
  CON["贡献 Contribution<br/>slot 席位 · source 引用 · reason 理由<br/>tokens · order · rank · budget 预算类"]
  JUDGE["裁决器（纯函数，预算只有一处实现）<br/>席位内排序：order → 注册序 → 来源稳定键<br/>预算：按 BudgetClass 分配，按 rank 扣<br/>历史窗口：剩余额度取最新后缀，被截记 Truncated<br/>不支持的席位：回落并标 Fallback"]
  LDG["账本 Ledger（每阶段一份）<br/>entries：slot / source / label / reason / decision / tokens / textHash<br/>totals：各类预算额度与实用量、窗口大小、截断条数<br/>request：模型、参数、端点（脱敏）<br/>digest：规范化 JSON 的 SHA-256，回放闸门"]
  RENDER["提示词 = 账本渲染"]
  READ["溯源面板 / 评测 / 审计读同一份账本"]

  subgraph STORE["存储（Room）"]
    V3["v3 现状：characters / conversations / messages<br/>world_books / providers / settings"]
    V4["v4 新增：ledgers<br/>conversation_id / turn_id / phase / variant_message_id<br/>schema_version / ledger_json / digest / created_at"]
    V5["v5 新增：bindings(conversation_id, kind, ref_id, enabled, position)<br/>messages.parent_id；conversations.active_leaf_message_id"]
    V3 --> V4
    V4 --> V5
  end

  SCard --> CONTRIB
  SBook --> CONTRIB
  SMsg --> CONTRIB
  SFact --> CONTRIB
  SExt --> CONTRIB
  CONTRIB --> CON
  CON --> JUDGE
  JUDGE --> LDG
  LDG --> RENDER
  LDG --> READ
  LDG --> V4
  V3 -.->|"读不到账本时退回 v1 InjectionTrace"| READ
```

席位顺序（设计文档第 5.1 节）：`before_char(10)` → `character(20)` → `after_char(30)` → `system(40)` → `example_top(50)` → `example(60)` → `example_bottom(70)` → `history(80)` → `post_history(90)` → `author_note(100)` → `input(110)`，另有 `outlet(name)`。现在只有 10、20、30、40、60、80、90、110 有内容，其余按策略回落到 `after_char` 并在账本里标 `Fallback`。席位右列对应的 SillyTavern position 数字映射在世界书能力里，不在核心。

三条规矩：正文按引用存，回查时用 `textHash` 校验，原文改过就显示「原文已变更」；digest 是回放闸门；M1/M2 的 `messages.trace_json` 用兼容器读，不做一次性全量迁移。

## 4. 扩展沙箱

```mermaid
flowchart TB
  ZIP["扩展包 ZIP<br/>manifest.json + module.wasm + assets/"]
  INST["安装：系统文件选择器选本地文件<br/>解包到应用私有目录 files/extensions/包 id/，不进 Room"]
  MAN["清单：id / version / api / license / entry<br/>permissions / limits / settings / sha256"]
  CONSENT["用户逐项确认权限"]
  GUEST["GuestRuntime（唯一入口）<br/>建议 Chicory（WASM，Apache-2.0）；minSdk 26 待实测<br/>备选 JS 解释器，契约不变"]
  VIEW["TurnView：只暴露 reads 里声明的来源<br/>历史只给窗口内最近 N 条"]

  subgraph POINTS["扩展点 v1（请求与响应都是 JSON）"]
    P1["contribute：贡献列表"]
    P2["transform：只改显示文本，不作用于历史"]
    P3["proposeFacts：事实与对照关系"]
    P4["requestModelCall：在响应里提请求，宿主决定执不执行"]
  end

  CHECK["宿主校验<br/>席位白名单 / 总 token 上限 / 文本长度 / 无控制字符<br/>作用域白名单 / 输出倍数上限 / 每回合次数与 token 上限"]
  ADAPT["ExtensionContributor：适配成普通贡献者"]
  JUDGE2["裁决器眼里没有内外之分"]
  LDG2["账本记 pkg@version，来源标 Extension(pkg)"]
  CALL["宿主代调用：用会话自己的提供商<br/>扩展看不到密钥与端点；作为独立阶段留账本"]

  ZIP --> INST
  INST --> MAN
  MAN --> CONSENT
  CONSENT --> GUEST
  VIEW --> GUEST
  GUEST --> P1
  GUEST --> P2
  GUEST --> P3
  GUEST --> P4
  P1 --> CHECK
  P2 --> CHECK
  P3 --> CHECK
  P4 --> CHECK
  CHECK --> ADAPT
  ADAPT --> JUDGE2
  JUDGE2 --> LDG2
  P4 --> CALL
  CALL --> LDG2

  subgraph RED["红线（明确不做）"]
    R1["不写库、不建表"]
    R2["不联网、不读密钥"]
    R3["不自带界面"]
    R4["不反射、不改字节码"]
    R5["扩展之间不互相调用"]
  end
```

要点：

- 落地顺序：`contribute` 与 `transform` 先做；`proposeFacts` 与 `requestModelCall` 等 M3 记忆稳定后再开。
- 卸载只删包和设置。扩展不能写库，所以没有「自己的数据」；它提议的事实和历史账本保留，标成「来自已卸载的扩展」。
- 版本：`api` 用主.次，破坏性变更升主版本；评测夹具固定版本，对不上回放失败并报出是哪个扩展。
- 扩展往提示词里注入引导性文本这件事与 ST、DSH 同源，无法消除；账本标来源，让它可见。

## 待验证与已知缺口

- Chicory 在 minSdk 26 上未实测；官方 `android-tests` 的 README 要求模拟器 API 不低于 33。
- 备选 JS 解释器的许可证与维护状态未核实。
- 应用商店对运行时加载第三方代码的政策未核实。
- `extensions.mistbell` 导出到酒馆后的行为未核实（ADR-0004 的 A1）。
- A2 的 `PLAN` / `CHECK` 闸门要真实模型录制才能定；席位表还没有 `plan` 席位，本图按设计文档画，未补。
