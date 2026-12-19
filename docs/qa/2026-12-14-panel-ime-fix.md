# 修复 · 聊天面板的键盘遮挡

- 日期：2026-12-14 首修；2026-12-17 基于 `main` `cdaebaa` 复验；2026-12-20 合入 #48 后按新面板模型复验
- 分支：`fix/chat-panel-ime`（2026-12-14 从 `main` `40cbaac` 拉出，2026-12-17 变基到 `main` `cdaebaa`，2026-12-20 合入 `feat/story-branches`）
- 变化：打开任意一块聊天面板（故事记录、幕后详情、分支）前，先清除输入焦点并收起键盘；面板开着时点输入框会先收起面板，避免重新弹出的浮动键盘再次盖住面板。
- 代码：`ui/chat/ChatScreen.kt`、`ui/chat/ChatBack.kt`、`ui/chat/ChatBarCopy.kt`、`ui/chat/ChatPanels.kt`、`ui/chat/ChatPanelsState.kt`；单测 `ChatBackTest.openingAPanelDismissesTheKeyboard`。

## 2026-12-20 合入 #48 后按新面板模型复验（模拟器 Pixel_10 AVD，Android 17，1080×2424）

- 面板改名：#44 把「记得」「注入溯源」收进「故事记录」「幕后详情」两块面板，#48 又加了第三块「分支」。本分支跟着改成三块：顶栏「更多」里的故事记录与幕后详情，以及消息区下方的分支入口。旧面板不再复活。
- 代码变化：`OpenPanels` 多一个 `branch`；`ChatBack.hidesKeyboardForPanels` 改成「三块里有一块开着就收起键盘」；`ChatPanelsState.closeAll()` 负责输入框拿到焦点时把面板收起来；分支面板的开关在 `ui/chat/ChatPanels.kt` 里自己收起键盘。
- **Gboard 停靠键盘**：输入草稿 `nar`、`mInputShown=true` 时点「更多」→「故事记录」，打开后 `mInputShown=false`，面板完整可见（经历 / 已知线索 / 判定历史），面板内上滑能看到「钟声线索 没有 → 有」；点输入框后面板关闭、键盘重新弹出（`mInputShown=true`），草稿仍是 `nar`。「幕后详情」同样：打开后 `mInputShown=false`，预算、角色设定、对话示例可见；点输入框后面板关闭、键盘重开、草稿保留。
- **Gboard 浮动键盘**（Gboard 工具面板切到 Floating，输入框仍停在原位、键盘浮在内容上）：输入草稿 `nar` 后打开「故事记录」，`mInputShown=false`，浮动键盘收起、面板不被遮挡，面板内可上滑；点输入框后面板关闭、浮动键盘重新浮出、草稿仍是 `nar`。点「分支 · 6」入口同样：`mInputShown=false`，分支面板（从这里重选 / 收起分支）可见。
- 清理：Gboard 切回停靠键盘；草稿 `nar` 已清空；库里 `messages` 仍是 13 条，没有新写入。
- 质量门：`./gradlew.bat checkAll` 全绿（assembleDebug、testDebugUnitTest、detekt、ktlintCheck、licenseGuard），530 个单测 0 失败。`OpenPanels.any` 是为绕开 detekt 120 与 ktlint 140 两个行宽上限才拆出来的属性。


## 2026-12-17 基于 `main` `cdaebaa` 复验（模拟器 Pixel_10 AVD，Android 17，1080×2424）

- 安装本分支调试包；测试库含 8 条记忆与 11 段注入溯源；假端点走 `adb reverse`，不连真实模型。
- **浮动键盘（Gboard Floating）**：聚焦输入框输入草稿 `nar`、`mInputShown=true` 时，点「更多」→「记得 8」，打开后 `mInputShown=false`，面板与输入栏完整可见，草稿仍是 `nar`。面板内上滑 4 次到最后一条「林岚喜欢茶」，点「已锁定」变「锁定」，再点恢复「已锁定」。点输入框后面板关闭（「林岚喜欢茶」不再显示）、浮动键盘重新弹出（`mInputShown=true`），草稿仍是 `nar`。同样流程打开「注入溯源」：`mInputShown=false`，上滑能访问末尾分段，从菜单「收起注入溯源」关闭后草稿 `nar` 保留。
- **停靠键盘（Gboard 默认）**：输入草稿 `p0draft`、`mInputShown=true` 时打开「记得 8」，打开后 `mInputShown=false`；上滑到最后一条并切换锁定/解锁正常；点输入框后面板关闭、键盘重新弹出、草稿仍为 `p0draft`，继续输入得到 `p0draft2`。打开「注入溯源 · 11 段 · 约 406 token」后 `mInputShown=false`，上滑可访问「当前状态 · 只给玩家看（玩法状态）· 4 token」；收起后草稿 `p0draft2` 仍在。
- **窄屏（`wm size 720x1280`，`wm density 320`）**：输入草稿 `nar` 后打开「记得 8」，`mInputShown=false`；上滑 3 次露出最后一条并锁定/解锁正常；输入栏与发送按钮都在屏幕内；点输入框后面板关闭、草稿 `nar` 保留、键盘重新弹出。
- **流式与停止**：假端点每 0.55 秒逐段推送，发送 `go` 后按钮变「停止」；点「停止」后按钮回到「发送」，已收到的半截回复保留，无错误提示。
- **返回键**：聚焦输入框且停靠键盘打开时，按一次返回收起键盘并留在聊天，草稿保留；第二次返回仍留在聊天，第三次返回才回到角色列表。该行为在修复前 `main` 上已复测一致（见下），不是本次引入。
- 清理：停止假端点，移除 `adb reverse`，卸载模拟器中的调试包并关闭模拟器。

## 2026-12-14 首修验证（原记录）

### 真机：百度浮动键盘

- 设备：24129RT7CC，Android 16，1220×2712；`adb install -r -t` 覆盖安装本分支调试包；默认输入法为百度输入法的浮动键盘。
- 打开记忆面板：在 Mistbell 输入草稿 `p0draft`，保持浮动键盘打开，点「更多」→「记得 4」。打开后 `mInputShown=false`，面板完整露出；上滑后第一条事实的 bounds 从 `[91,1700][914,1908]` 变为 `[91,1661][914,1807]`。点最后一条「锁定」：未锁定 3→2、已锁定 1→2；再点一次恢复为 3/1。
- 草稿保留：点输入框后记忆面板关闭（`weathered stone` 等事实不再显示），输入框仍是 `p0draft`，继续输入得到 `p0draft2`；浮动键盘重新弹出。
- 注入溯源：键盘打开且有草稿时点「更多」→「注入溯源」，打开后 `mInputShown=false`，显示「注入溯源 · 11 段 · 约 406 token」；在面板内上滑后能看到原先在底部的「当前状态 · 只给玩家看（玩法状态）· 4 token」，说明最后一段可访问。从「更多」→「收起注入溯源」关闭后草稿 `p0draft2` 仍在。
- 返回键：输入框聚焦、浮动键盘打开时按一次返回，键盘收起并留在 Mistbell 聊天，草稿仍在；再按一次回到角色列表。
- 流式与停止：把提供商临时指向本机假流式端点（`adb reverse`，不改密钥、不打印密钥）后发送 `go`，正文流式出现、按钮为「停止」；点「停止」后按钮回到「发送」、半截回复保留，没有崩溃。
- 清理：停止假端点、移除 `adb reverse`，并用测试前备份恢复真机数据库（待叙述标记、临时改的 `base_url`、测试消息全部还原）；恢复后列表仍是 3 位，Mistbell 无待叙述提示。

### 模拟器：Gboard 停靠键盘

- 设备：Pixel_10 AVD，`emulator-5554`，Android 17，1080×2424；Gboard 停靠键盘；`adb install -r -t` 覆盖安装本分支调试包。
- 打开记忆面板：在 Tester 的会话聚焦输入框，输入框占位从无键盘时的 y=2214 移到 y=1394（停靠键盘顶起布局），确认 `mInputShown=true`；输入草稿 `emudraft` 后点「更多」→「记得 7」，打开面板后 `mInputShown=false`，草稿仍在。
- 滚动与锁定：在面板内上滑后可见 5 个「锁定」按钮、0 个「已锁定」；点最后一条可见「锁定」变为 4 个未锁 / 1 个已锁；再点该「已锁定」恢复 5/0。
- 草稿与继续输入：点输入框后记忆面板关闭，停靠键盘重新出现，草稿仍是 `emudraft`；继续输入得到 `emudraft2`。
- 注入溯源：键盘与草稿都在时打开「注入溯源」，`mInputShown=false`，显示「注入溯源 · 10 段 · 226 token」，草稿 `emudraft2` 保留；从菜单收起后草稿仍在。
- 返回键：输入框聚焦、停靠键盘打开时按一次返回，键盘收起并留在聊天；之后再按两次返回才回到列表。用基线 `main` 代码在同一模拟器复测结果相同（按一次收起键盘、第二次被吞、第三次离开），不是本次改动引入。

## 自动化与质量门

- `ChatBackTest` 新增 `openingAPanelDismissesTheKeyboard`：打开记得/溯源时要求收起键盘，两个面板都关闭时不触发。
- `./gradlew.bat checkAll` 通过（assembleDebug、testDebugUnitTest、detekt、ktlintCheck、licenseGuard）。

## 未验与说明

- 其他输入法或其他机型的浮动键盘触摸区域行为未验；本次修复不依赖输入法上报浮动键盘位置，打开面板时一律先收起键盘。
- 真机百度输入法的停靠模式未验；停靠键盘只在模拟器 Gboard 上验过。
- 截图留在本机 `.e2e/pr33/p0-*.png`，未放入仓库。