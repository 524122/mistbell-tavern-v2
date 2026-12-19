# 阶段 10 · 备份与恢复验收记录

- 日期：2026-12-19（模拟器时钟 2026-12-18 19:47，导出文件名 `mistbell-backup-20261218-1947.zip`）
- 分支：`feat/backup-restore`（从 `main` `68e0889` 拉出）
- 目标：按 [备份与恢复设计](../architecture/backup-restore.md) 实现整库备份的导出与恢复（合并 / 覆盖），
  并修掉首轮核实暴露的还原保真度缺口：重名角色的改名规则、内置故事标记里的角色 id、`turn_id` 与判定确认行的引用。

## 数据与行为变化

- **新表结构**：仍为 Room v9，没有 v10 迁移。备份不新建表，只在既有表上补读与清空能力：
  `WorldBookDao.listAll/deleteAll`、`BindingDao.listAll`、`LedgerDao.listAll`、`SettingsDao.listAll/deleteAll`、
  `MessageDao.updateParent`（7 个查询，其余靠外键级联）。
- **备份容器**：ZIP（`application/zip`），含 `manifest.json`、`data.json`、`avatars/<标识>.png`。
  `manifest.formatVersion = 1`；`data.json` 与每张立绘各记一份 SHA-256，摘要对不上即判定损坏。
  体积上限：备份 64 MB、单条目 32 MB、条目数 4096。
- **不备份**：提供商的 API key（在 Android Keystore，本来就不在 Room）、接口地址与模型名（设备相关）、
  还没认领的旧立绘（`{角色 id}.png`）。`AndroidManifest.xml` 的 `allowBackup="false"` 保持不变。
- **两种恢复**：合并（本机不动，重名加后缀，本机已有设置不覆盖）与覆盖（先清空本机故事再写，需二次确认）。
  两者都是「先校验（版本 / 摘要 / 内容自洽）、后写入、一次事务」，立绘先写 `stage-` 暂存、事务提交后才改名。
- **恢复一律新行 + id 重映射**。本轮补齐的重映射：
  - 消息树 `parent_id`、会话活跃叶、事实来源消息、玩法锚点、`ledgers.turn_id`；
  - **指向角色的设置**：`BackupSetting.ref = CHARACTER` 标出值的语义，备份里 `builtin_story.*` 的值
    恢复时换成新角色 id；指向的角色不在备份里就不写这条设置；
  - **判定确认行**：`kind = ack` 的 `path` 存的是判定行 id，判定换了新 id 它跟着换；
  - **`play_entries.turn_id`**：只在它确实是消息 id 时才重映射（规则结算写消息 id，玩家写入与场景转换写时间戳，
    判定写随机种子），否则原样保留。
- **命名规则**：只有跟本机已有角色重名才加「（备份 N）」后缀。备份内部本来就重名的角色保持原名——
  `characters.name` 没有唯一约束，源库允许重名，那是这份故事本来的样子。
- **界面**：设置页标题由「模型提供商」改为「设置」，顶栏加「备份」入口；备份页（`Routes.BACKUP`）有导出、
  选择文件、合并恢复、覆盖恢复（二次确认里说清会删几个角色几个会话）与放弃。

## 自动化验证

| 项 | 命令 | 结果 |
|---|---|---|
| 全量质量门 | `.\gradlew.bat checkAll` | BUILD SUCCESSFUL（`assembleDebug` + `testDebugUnitTest` + `detekt` + `ktlintCheck` + `licenseGuard` 全过；`generateLicenseReport` 与配置缓存不兼容，配置缓存条目按预期丢弃） |
| 备份相关单测 | `.\gradlew.bat :app:testDebugUnitTest --tests "com.mistbell.tavern.data.backup.*"` | 22 例全过：`BackupArchiveTest` 8、`BackupRepositoryTest` 6、`BackupRestoreFidelityTest` 8 |
| 静态检查 | `.\gradlew.bat :app:detekt :app:ktlintCheck` | 零告警（本轮修掉 4 处 detekt 与 2 处 ktlint：`ReturnCount` ×2、`LoopWithTooManyJumpStatements`、`LongMethod`、未使用导入 ×2） |

`BackupRestoreFidelityTest` 是本轮新增的保真度回归：备份内部重名不改名、本机重名才加后缀、
覆盖恢复保留原名、内置故事标记跟着角色重映射、指向不存在角色的标记不写、
`turn_id` 保时间戳而重映射消息 id、确认行指向恢复后的判定行、指向空判定的备份按不自洽拒绝。
`BackupRepositoryTest.ackStillPointsToItsCheckWhenTheAckComesFirst` 额外把确认行挪到判定之前，
确认行仍要指向恢复后的判定行：恢复不能靠「确认行写在判定之后」这个行序假设。

## 设备界面与真实请求核对（模拟器）

模拟器 `emulator-5554`（Pixel_10 AVD，Android 17 / API 37，1080×2424，density 420）。
装本分支 debug 包后 `pm clear` 重建场景，配置假提供商 `local` / `http://127.0.0.1:18080/v1` / `test-model`
（API key 填占位串，落 Android Keystore），`adb reverse tcp:18080` 接本地假 SSE 端点，**不连真实模型端点**。

### 场景准备

从内置故事入口分别开始「雨夜书店」与「代班看店」，两个故事各建一个角色——**两个角色都叫「林岚」**：

```
characters : (1, 林岚), (2, 林岚)
settings   : builtin_story.rainy_bookstore = 1
            builtin_story.shift_cover      = 2
conversations: (1, 1, 雨夜书店), (2, 2, 代班看店)
```

在「雨夜书店」里依次做「翻看旧账本」→「进入森林」→「辨认足迹」（界面显示「辨认足迹：掷出 5，调整 +8，难度 12，成功。」），
产出七行玩法记录，正好覆盖 `turn_id` 的三种含义：

```
play_entries:
  (1, cell,   clue_bell, turn_id=3)                 ← 消息 id
  (2, action, bookstore.look_ledger, turn_id=3)     ← 消息 id
  (3, scene,  bookstore→forest, turn_id=1797623154716) ← 时间戳
  (4, action, bookstore.enter_forest, turn_id=5)    ← 消息 id
  (5, check,  辨认足迹, turn_id=7, pending_prompt=1)
  (6, action, forest.read_tracks, turn_id=7)
  (7, ack,    path="5", turn_id=8)                  ← path 存的是判定行 id
```

### 导出

设置 → 备份 → 导出备份文件 → SAF（CreateDocument）保存，界面提示「已导出 2 个角色的备份」，
文件 `mistbell-backup-20261218-1947.zip` 5085 字节。拉回本地解析：

```
manifest : formatVersion=1, dataSha256 64 位十六进制, avatars=[]（两个角色都没有立绘）
characters: [(2, 林岚), (1, 林岚)]
settings : [{"key":"builtin_story.rainy_bookstore","value":"1","ref":"CHARACTER"},
            {"key":"builtin_story.shift_cover","value":"2","ref":"CHARACTER"}]
playEntries: scene 行 turnId=1797623154716、ack 行 path="5"
```

### 覆盖恢复

选择同一份文件 → 覆盖恢复 → 二次确认框「覆盖恢复会先清空本机现有的 2 个角色、2 个会话和它们的记忆……」
→「清空并恢复」，界面提示「已覆盖恢复：2 个角色、2 个会话、8 条消息、0 条记忆」。库内记录：

```
characters : (3, 林岚), (4, 林岚)          ← 保留原名，没有「（备份 N）」后缀
conversations: (3, 3, 代班看店, leaf=9), (4, 4, 雨夜书店, leaf=16)
messages  : 9–16，父子链完整（11→10、12→11、13→12、14→13、15→14、16→15）
play_entries:
  (8,  cell,   clue_bell, turn_id=11)              ← 消息 id 重映射
  (9,  action, bookstore.look_ledger, turn_id=11)
  (10, scene,  bookstore→forest, turn_id=1797623154716) ← 时间戳原样保留（修前会被抹成 0）
  (11, action, bookstore.enter_forest, turn_id=13)
  (12, check,  辨认足迹, turn_id=15, pending_prompt=1)
  (13, action, forest.read_tracks, turn_id=15)
  (14, ack,    path="12", turn_id=16)              ← 指向恢复后的判定行 id（源为 "5"）
story_bindings: conversation 4 → builtin.rainy-bookstore
settings : builtin_story.rainy_bookstore = 4, builtin_story.shift_cover = 3  ← 跟着新角色 id 走
```

### 内置故事入口是否还指得到恢复出来的故事

回到角色列表点内置故事「雨夜书店」的「开始」：界面直接进入**恢复出来的**会话——场景是「森林岔路」，
状态行是「钟声线索 有」，历史里有翻看旧账本、进入森林、辨认足迹与那句判定结果。
库里 `characters` 仍是 2 行：入口复用了恢复出来的角色，没有另建一个。
（修前标记里存的是旧角色 id，这里会另建一个角色与空会话，入口跟恢复出来的故事脱节。）

### 合并恢复

再恢复同一份文件（合并）：界面提示「已合并恢复：2 个角色、2 个会话、8 条消息、0 条记忆」。库内记录：

```
characters : (3, 林岚), (4, 林岚),                    ← 本机两个角色一个字没改
              (5, 林岚（备份 1）), (6, 林岚（备份 2）)  ← 恢复出来的两个与本机重名，加后缀
conversations: (5, 5, 代班看店, leaf=17), (6, 6, 雨夜书店, leaf=24)
play_entries: 15–21 同样重映射，ack 行 path="19" 指向恢复后的判定行 id 19
settings : builtin_story.rainy_bookstore = 4, builtin_story.shift_cover = 3  ← 本机已有的不覆盖
```

### 两趟写入改动后的复验

把玩法记录改成「先写判定与状态、再写确认行」之后，用新包在同一个模拟器上重跑了一遍覆盖恢复
（同一份 `verify-1947.zip`）：角色仍是无后缀的「林岚」，标记仍指向新角色 id，
`scene` 行 `turn_id` 仍是 `1797623154716`，`ack` 行 `path="26"` 指向恢复后的判定行 id `26`，
七行玩法记录的先后顺序与源库一致。

## 未验证项与边界

- **立绘没有在设备上验**：本次两个内置故事角色都没有立绘（`portrait_key` 为空），导出的 ZIP 里没有 `avatars/` 条目。
  立绘的暂存、发布、回滚与旧图认领由 JVM 单测与 `AvatarStore` 的既有测试覆盖，设备上没有带图角色可点。
- **记忆没有在设备上验**：本次故事没有产生 `memories` 行（导出与恢复都显示 0 条记忆），
  记忆的锁定状态往返由 `BackupRepositoryTest` 覆盖。
- **世界书为空**：本次两个内置故事都没有世界书，`world_books` 的整本往返没有设备证据。
- **损坏文件、旧版本、大文件只在 JVM 层验**：设备上只导入过正常文件；摘要不符、版本不符、缺条目、
  超大文件由 `BackupArchiveTest`（8 例）覆盖。
- **真实模型**：只连本地假 SSE 端点，没有验证真实模型的叙事与恢复后的上下文一致性。
- **真机**：未验证（`VOUSAA9DK7NBV8OV` 未安装、未卸载、未清数据）。
- **合并恢复后内置故事入口指向本机角色**：这是「本机已有的设置不覆盖」这条约定的结果，
  不是缺陷；要让入口指向恢复出来的那份角色，需要先清掉本机的标记或用覆盖恢复。

## 清理

停止本地假 SSE 端点并移除 `adb reverse tcp:18080`；模拟器上的应用与数据保留（测试设备，可继续查看）。
真机全程未触碰。
