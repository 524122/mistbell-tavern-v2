# 备份与恢复（阶段 10）

## 这一份解决什么

玩家攒下来的故事不能只活在一个应用安装里：换机、重装、系统清理数据都会带走它。
这一份给「完整故事备份」定格式与恢复语义，让用户能把本机的故事导出成一个文件，
也能把一份文件读回本机——读回时要么并进来，要么整体覆盖。

角色卡互通是另一件事，已经有：ST 的 PNG 卡与 JSON 卡走 [卡导入导出](card-and-mod.md) 那条路，
一条卡只带卡本体与立绘，不带会话。备份比它大得多，也不一样，两者不要混用。

## 备份里有什么

| 内容 | 来源 | 说明 |
|---|---|---|
| 角色与立绘 | `characters` + 立绘文件 | 卡本体整份带走，字段随酒馆版本增长也不丢 |
| 会话与消息树 | `conversations`、`messages` | `parent_id` 保留，兄弟分支原样还原 |
| 活跃分支 | `conversations.active_leaf_message_id` | 会话当前走到哪一句 |
| 世界书 | `world_books` | 整本带走，不拆条目 |
| 记忆与锁定 | `memories` | `status = locked` 原样保留 |
| 场景、行动、判定 | `play_entries`、`story_bindings` | 状态单元格、判定、待叙述标记都在 |
| 资料绑定与账本 | `bindings`、`ledgers` | 回合账本的历史也带走 |
| 公开设置 | `settings` | 例如昵称 |

**不在备份里**：

- **提供商的 API key**。它在 Android Keystore 里，本来就不在 Room 里（见 `data/secure/SecretStore`）。
- **提供商配置本身**（接口地址、模型名）。那是这台设备上的设置：局域网地址在另一台机器上不存在，
  恢复后要用户自己再填。`AndroidManifest.xml` 里的 `allowBackup="false"` 保持不变。
- **本机还没认领的旧立绘**（`{角色 id}.png`）。启动认领完成后才会写进备份。

## 格式

备份是一个 ZIP 容器（`application/zip`），里面三样东西：

```
manifest.json          格式版本、导出时间、应用版本、数据段摘要、每张立绘的摘要
data.json              全部结构化数据
avatars/<标识>.png     立绘原图
```

- **格式版本**写在 manifest 的 `formatVersion`，当前是 1。读到的版本不是 1 就整份拒绝，
  并说清是哪个版本；不猜、不做兼容猜测。
- **摘要**：`data.json` 与每张立绘各记一份 SHA-256。读回来对不上就是损坏，
  不往库里写任何东西。
- **条目名只当键用**，不拼成文件路径：备份里的路径不能写到本机磁盘上。
- **体积上限**：备份文件与解压后的总量各 64 MB，单条目 32 MB，条目数 4096。
  压缩包可以很小、解开后很大，所以解压后的量也要看。

`data.json` 的形状是 `BackupPayload`（见 `data/backup/BackupPayload.kt`），
每一行都带**来源 id**。来源 id 只在原设备上有意义，恢复时按新插入的行重新映射。

## 恢复的两种方式

| 方式 | 做什么 | 什么时候用 |
|---|---|---|
| **合并**（默认） | 备份内容作为新故事插进来，本机已有的内容不动 | 想把别的设备的故事并进来 |
| **覆盖** | 先清空本机故事，再写入备份内容 | 本机内容不要了，要恢复成备份的样子 |

合并时的几条约定：

- **行都是新行**。来源 id 可能跟本机撞号，插进去会覆盖别人的东西。
- **只有跟本机已有角色重名才改名**，加「（备份 1）」这样的后缀；本机已有的角色一个字都不改。
  备份内部本来就重名的角色保持原名：`characters.name` 没有唯一约束，源库允许重名，
  那是这份故事本来的样子，恢复时替它加后缀反而把作者摆好的两份角色混成一份。
- **本机已有的设置不改**。备份是另一台设备的快照，不该覆盖这台设备上改过的昵称，
  也不该把本机内置故事入口指向恢复出来的另一份角色。
- **一条消息都不删**。原路径原样留着。

覆盖恢复要用户明确确认：对话框里说清会删掉本机几个角色、几个会话，以及这一步不能撤销。


## 引用怎么重连

来源 id 只在原设备上有意义，恢复出来的一律是新 id。所有指向旧 id 的引用都要重连，
漏一处，恢复出来的故事就会跟本机脱节：

| 引用 | 在哪 | 怎么重连 |
|---|---|---|
| 消息树的上一句 | `messages.parent_id` | 换成新插入的那句的 id |
| 会话当前走到哪一句 | `conversations.active_leaf_message_id` | 换成新 id；不设它界面会退回显示整棵树 |
| 事实来自哪条消息 | `memories.source_message_id` | 换成新 id |
| 玩法记录锚在哪条消息 | `play_entries.anchor_message_id` | 换成新 id |
| 指向角色的设置 | `settings` 里 `builtin_story.*` | 见下 |
| 判定的确认行 | `play_entries` 里 `kind = ack` 的 `path` | 换成判定那一行的新 id |
| 回合账本的触发消息 | `ledgers.turn_id` | 换成新 id |

### 指向角色的设置

内置故事入口靠 `settings` 里 `builtin_story.<故事 key>` 记住对应角色的 id。
恢复时角色换了新 id，这个值必须跟着换，否则入口会指向别的角色，
恢复出来的故事跟入口就脱节了。

- 备份格式自己说清值的语义：`BackupSetting.ref` 为 `CHARACTER` 就表示这个值是角色 id，
  恢复层不用靠键名去猜（`StoryLauncher.isCharacterMarker` 是写这个值的那一方的约定）。
- 指向的角色不在备份里就不写这条设置。留一个旧 id 在那儿，它可能正好指向本机另一个角色，比没有更糟。
- 合并恢复时本机已有的同名设置不覆盖：本机内置故事入口继续指向本机那个角色。

### `turn_id` 的三种含义

`play_entries.turn_id` 在不同写入路径上记的不是一回事：

| 写入路径 | `turn_id` 是什么 |
|---|---|
| 规则结算、行动记录（`ActionExecutor`） | 触发这次结算的消息 id |
| 玩家写入的状态单元格（`PlayActions`） | 写入时刻的时间戳 |
| 场景转换（`PlayRecords.transitionEntry`） | 转换时刻的时间戳 |
| 判定（`PlayActions.probe`） | 掷骰用的随机种子 |

所以恢复时**只在它确实是消息 id 时才重映射**：拿备份里全部消息的 id 做判定，
命中就换成新 id，没命中就原样保留。一律当消息 id 处理，时间戳与种子会被抹成 0，
那一列记的「这次是第几回合」就丢了。

判定确认行（`kind = ack`）的 `path` 存的是判定的行 id。判定换了新 id，这条路径要跟着换，
不然确认落空，那个判定会被再叙述一次。恢复时分两趟写玩法记录：先写判定与状态，拿到判定的新 id，
再写确认行——这样确认行排在判定之前还是之后，都能找到该指向的判定，不靠行序假设。
备份里如果出现指向不存在判定的确认行，整份备份按内容不自洽拒绝。

## 事务与失败

- **一次恢复是一个事务**（`RoomTransactionRunner`）。写到一半失败就整体回滚，
  本机的故事不会停在半截状态。
- **立绘是文件，不进事务**。先写到本次独占的暂存文件（`stage-<随机值>.png`），
  事务提交成功后才改名成 `<标识>.png`。事务回滚时把这次自己的文件删掉，
  不留下没主人的图；进程死在中间时，`AppContainer.recoverInterruptedImports` 的启动清扫会收掉。
- **先校验，后写入**。版本、摘要、内容自洽三关都过了才开始写：
  会话指向的角色要在、消息的上一句要在同一个会话里、活跃分支的末端要在、
  记忆与玩法记录要挂在存在的会话上、世界书引用要对得上。任何一条不满足就整份拒绝。
- **读不出来就说读不出来**。文件损坏、版本不对、条目缺失各有各的话，不假装是空备份。

## 代码在哪

| 文件 | 职责 |
|---|---|
| `data/backup/BackupPayload.kt` | 备份的形状（来源 id 都在这里） |
| `data/backup/BackupArchive.kt` | ZIP 容器的读写、版本与摘要校验 |
| `data/backup/BackupContainer.kt` | ZIP 本身的动作：magic、条目、体积上限 |
| `data/backup/BackupValidator.kt` | 内容自洽检查 |
| `data/backup/BackupStore.kt` / `BackupWriter.kt` / `BackupExtraWriter.kt` | 读写端口 |
| `data/backup/RoomBackup*.kt` | 真的读写 Room 的实现 |
| `data/backup/BackupExporter.kt` / `BackupRestorer.kt` | 导出与恢复的流程 |
| `data/backup/BackupRows.kt` / `BackupRecords.kt` | 逐张表写回去，含 id 重映射 |
| `ui/settings/BackupScreen.kt` | 备份与恢复页 |
| `data/repository/StoryLauncher.kt` | 内置故事标记的约定（`MARKER_PREFIX`、`isCharacterMarker`） |

回归测试在 `app/src/test/java/com/mistbell/tavern/data/backup/`：
`BackupArchiveTest` 管文件层（损坏、版本、体积），`BackupRepositoryTest` 管流程层（往返、合并、覆盖、回滚），
`BackupRestoreFidelityTest` 管保真度（重名规则、指向角色的设置、`turn_id` 与确认行的重映射）。

端口为什么要自己定：备份只关心「把本机的故事整份读出来」和「把这些行写回去」，
不关心 Room 怎么查。定一个窄端口，单测就能用手写假实现接进来，
不必为九个 DAO 各写一份假。

## 已知边界

- 独立世界书（`world_books.character_id` 为空）今天还没有创建路径，备份里按整本读取，
  将来有独立书时这条路径自动覆盖。
- 备份不记录「用户当时在哪个分支」以外的操作历史：回合账本带的是摘要与溯源，不是逐键操作。
- 不做备份文件的增量合并：一份备份就是一个完整快照。
