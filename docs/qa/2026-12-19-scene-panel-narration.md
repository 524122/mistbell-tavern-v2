# 缺陷修复 · 场景面板与结果句验收记录

- 日期：2026-12-19
- 分支：`fix/scene-panel-narration`（从 `main` `68e0889` 拉出）
- 目标：修两个缺陷——① 场景冲突后玩家栏丢失已结算状态；② 结果句互为前缀时长句被截断、判定却仍算讲过。

## 缺陷与修法

### 缺陷 1：玩家栏跟着提示词一起丢状态

- 根因：`PlayRecords.sceneOf` 在「场景冲突」「故事版本不可用」两种情形下，把 `confirmablePublicKeys(...)` 过滤后的键表写进 `SceneState.keys`。对提示词来说这样过滤是对的，但玩家栏读的是同一份列表（`ChatViewModel` → `PlaySheet.rows(snapshot.cells, snapshot.scene.keys)`），于是只给玩家看的键连同已经写下的格子一起从栏上消失，格子却还在折叠结果里。
- 范围：只影响呈现，库里的格子没有被改掉。`PlaySheet` 按键表画行、不按格子画，所以过滤掉的键整行从摘要里消失；当时只有这类格子的话，整条状态摘要会空掉。给模型看、且已经保存的格子（例如体力）仍会留下，没写过的默认体力本来也不进摘要。规则行动在冲突时本来就被拒绝，不受这份键表影响。
- 修法：`SceneState.keys` 一律是**完整目录**（故事定义键表；定义读不出来时退到内置表），过滤挪到组装提示词那一层（`playPromptOf` 的冲突分支 → `confirmablePublicKeys(snapshot.cells, scene.keys)`）。提示词内容逐字不变，玩家栏恢复按完整目录显示。

### 缺陷 2：结果句互为前缀

- 根因：`NarrationText` 用 `indexOf` 找结果句。变更说明为空的那句，正好是「同样掷骰句 + 变更说明」的前缀，两处都命中同一个位置；较短的判定已经被占位符认领时，它在长句里的那次出现被当成复述删掉，长句的开头跟着一起被吃掉，只剩一句残话，而长句的 id 仍留在「已讲过」集合里：状态就按着一句没写全的话结算了，下一轮也不会再补。
- 范围：只有一句是另一句前缀时才发生。两句完全相同的判定不会走进这条路径（认领按判定 id 走）；较短的判定排在后面时，长句会先被留下，问题不出现。
- 修法：
  - 同一位置先写最长的那句，长句不再被削掉尾巴；
  - 确认只认真正写进正文的句子。被长句整句盖住的短句算讲过——它的字还在正文里；没留在正文里的不算讲过，正文末尾照旧补上；
  - 选项清洗同样先删长的：短句是长句前缀时，先删短的会把长句挖成半句。

## 自动化验证

| 项 | 命令 | 结果 |
|---|---|---|
| JVM 单测（`CheckNarrationTest` 31 例、`PlayPromptOfTest` 7 例、`PlayRepositoryTest` 10 例） | ` .\gradlew.bat :app:testDebugUnitTest ` | 通过 |
| 静态检查 | ` .\gradlew.bat :app:detekt :app:ktlintCheck ` | 通过（无基线，零告警） |
| 全量质量门 | ` .\gradlew.bat checkAll ` | BUILD SUCCESSFUL；licenseGuard OK |
| 回归有效性：把新实现换回旧实现重跑 | 同上 | 缺陷 2 的 3 条新测试在旧实现上失败（`aRepeatedShortResultDoesNotTruncateTheLongerOne`、`everyNarratedCheckHasItsSentenceInTheProse`、`aLongerResultInAnOptionIsRemovedWhole`）；缺陷 1 的 2 条新测试在旧实现上失败（`aConflictedSceneKeepsTheFullKeyCatalogForThePlayerPanel`、`anUnavailableStoryFallsBackToTheBuiltInCatalog`） |

既有测试 `PlayRepositoryTest.mismatchedStoryVersionIsAConflictAndBindingIsNotOverwritten` 的断言从「过滤后的键表」改成「完整目录」：故事版本读不出来时键表退到内置表，提示词要哪几个键由组装层自己过滤。

## 设备核实（模拟器 emulator-5554）

Pixel_10 AVD，Android 17（API 37），1080×2424，density 420。假提供商 `local` / `http://127.0.0.1:18080/v1` / `test-model`（`adb reverse` + 本地假 SSE 端点，不连真实模型）。

库状态准备：把会话「雨夜书店」的场景转换指向不存在的场景（`value_text='nowhere'`）制造场景冲突，并补一格只给玩家看的 `tracks_visible=false`。

| 场景 | 界面实际看到 | 结论 |
|---|---|---|
| 旧版（`origin/main` 的包）+ 冲突库 | 顶部玩法栏只有「钟声线索 有」（截图 `assets/2026-12-19/panel-conflict-before.png`） | 复现缺陷：已写下的「足迹」整行从栏上消失 |
| 修复版 + 同一个冲突库 | 顶部玩法栏「钟声线索 有 · 足迹 没有」，没有场景名（截图 `assets/2026-12-19/panel-conflict-fixed.png`） | 已结算的足迹回到栏上；场景名仍不出现（冲突不猜场景） |
| 修复版 + 冲突库，发一条消息 | 假端点收到的请求体里状态段只有 `钟声线索 true` | 提示词不交只给玩家看的键、不补默认体力、不给场景名 |
| 修复版 + 健康场景，点「辨认足迹」 | 界面只留一句完整结果句「辨认足迹：掷出 18，调整 +8，难度 12，成功。」 | 模型回抄整句时不重复、不截断 |

库内记录（修复版，回抄那次）：

- `messages` id 36 = `辨认足迹：掷出 18，调整 +8，难度 12，成功。 `（模型回抄的整句被合并成一句，占位符换成规则生成的那句）；
- `play_entries` id 33 = `check`（掷出 18、难度 12、成功），id 34 = `action`（`forest.read_tracks`，值即那句结果句），id 35 = `ack`（path `33`）：确认指向这条判定，判定句在正文里完整存在。

## 未验证项与边界

- **缺陷 2 的原始触发没在设备上复现**：它需要同一轮里出现「结果句互为前缀」的两条判定（同名、同掷骰、同结果，只差变更说明）。一轮只结算一个行动，两条判定要掷出同一个点数才会互为前缀，本次没有在模拟器上造出这个局面。设备上核实的是同一条判定被回抄、被占位符替换的链路，以及「确认只认正文里留下的句子」这条不变量；前缀关系本身由 JVM 单测覆盖（旧实现上失败、新实现上通过）。
- **故事版本不可用时的玩家栏**：定义读不出来就没有故事键表可照，键表退到内置表，故事自己的键（钟声线索、足迹）不在内置表里，那一格仍显示不出来。本次没有为它造假键。
- **真机** `VOUSAA9DK7NBV8OV` 未触碰：未覆盖安装、未卸载、未清数据，本次没有在真机上验证。

清理：停止本地假 SSE 端点、移除 `adb reverse tcp:18080`、把模拟器上的冲突场景与补写的格子还原；模拟器保留应用与数据。
