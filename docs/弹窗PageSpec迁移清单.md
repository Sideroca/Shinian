# 弹窗 PageSpec 迁移清单（2026-12-30 / B113 后）

> 状态：现行清单｜以清单头部日期为准；弹窗支持以 docs/00-当前事实.md 为准。

> 范围：全 App `AlertDialog.Builder` / `Dialog(...)` / `PopupWindow` 的非 Toast `show()` 站点。已接入 `UiDialogControls.attach/attachPopup` 的站点不再重复 `attach`；已迁移 `UiPageSpecDialog` 的 `UiResetDialog`（`dialog.reset`）不在条目内。
> 盘点方法：`grep -rn "AlertDialog.Builder\|PopupWindow(\|Dialog(" app/src/main --include='*.kt'` + `.show()` 落点逐条对照 `UiDialogControls.attach/attachPopup`；脚本核对每个文件的 Builder 数与 attach 数。
> 本轮新增 attach：`AiProviderSettingsDialog`（2 个 AlertDialog + 2 个自建 Dialog）、`EditorPanelController.showParamDialog` 兜底 AlertDialog（仅 Activity 上下文）、`AiChatDialog`。只加一行 `UiDialogControls.attach`，未改任何 UI 布局。

## 统计

- 本轮盘点非 Toast 弹窗/浮层站点：**57 条**（含聚合的 `EditorUiKit.showCard` 1 条；不含 `PopupMenu`）。
- 本轮补齐 attach：**6 条**（第 4–9 条）。
- 仍不适合直接 attach：**3 条**（第 1–3 条）。
- 此前已接入、本轮不重复 attach、留待后续 PageSpec 迁移：**48 条**（第 10–57 条）。
- 已 PageSpec 化：`UiResetDialog` → `dialog.reset`（`DialogPageSpecs.reset()`，不在表内）。

## A. 仍不适合直接 attach（保留原样，后续单独设计）

| # | 文件 · 方法 | 弹窗标题 | 用途 | 控件类型 | 可安全直接 attach | 适合 UiPageSpecDialog | 建议 PageSpec 节点 | 特殊注意 |
|---|---|---|---|---|---|---|---|---|
| 1 | editor/MediaFullscreenDialog.kt · `show()` | 无（全屏黑底媒体查看） | 图片/GIF/视频全屏查看：单击关闭、双击 2.5×、双指缩放、单指平移、视频循环 | ImageView / VideoView / 手势容器，无按钮 | 否：全屏媒体查看器不是弹窗控件；⛔保留原生（全屏媒体手势/沉浸式，不属弹窗控件） |
| 2 | ScopeEditSession.kt · `showPropSlider()` | 动态标题（透明度/缩放/旋转/字号：当前值） | 自定义模式（狙击镜）浮卡滑条，实时改选中控件 | PopupWindow + TextView + SeekBar（无按钮） | 否：PopupWindow contentView 是 `LinearLayout`，`attachPopup` 会把 `MATCH_PARENT` 的 `UiHitOverlay` 当 LinearLayout 子项插入，破坏布局 | 部分适合（外壳 Column + Slider） | `dialog.scope.slider`：Column[Text 动态标题, Slider] | 非模态、`showAsDropDown` 锚在按钮上方；⛔保留原生（非模态 Scope 浮窗，内容根非 FrameLayout，attach 会破坏布局） |
| 3 | ScopeEditSession.kt · `showTextColorPopup()` | 无（文字颜色色块条） | 自定义模式文字颜色快选 | PopupWindow + HorizontalScrollView + 可点圆形色块 +「默认」芯片 | 否：contentView 是 `HorizontalScrollView`，同理会破坏布局 | 部分适合（Grid + ActionRef） | `dialog.scope.textcolor`：Column[Grid[ActionRef 色块…], ActionRef 默认] | 色块是 `View` + `contentDescription`（自动发现不会扫 View，只扫 TextView/ImageView/SeekBar/CompoundButton）；⛔保留原生（非模态 Scope 浮窗，内容根为 HorizontalScrollView） |

> 附：`MainActivity.kt` 的 `PopupMenu`（新建文件夹/新建笔记标题栏下拉）是系统 Menu，不是 `PopupWindow` 弹窗内容，不能 `attachPopup`，不在条目内。

## B. 本轮新接入（原未接，已补 `UiDialogControls.attach`）

| # | 文件 · 方法 | 弹窗标题 | 用途 | 控件类型 | 可安全直接 attach | 适合 UiPageSpecDialog | 建议 PageSpec 节点 | 特殊注意 |
|---|---|---|---|---|---|---|---|---|
| 4 | editor/ai/AiProviderSettingsDialog.kt · `show()` | 选择 AI 厂商 | 多厂商气泡式选择 + 配置档案芯片 + 搜索 + 厂商列表 | EditText 搜索；✅已迁 PageSpec：`dialog.ai_provider` |
| 5 | editor/ai/AiProviderSettingsDialog.kt · `show()` 档案长按 | 删除配置档案？ | 删除当前/非当前配置档案确认 | Message + 按钮（删除/取消） | 已补（是） | 适合（文案含档案名，需动态参数） | `dialog.ai_profile_delete`：Column[Text 标题, Text 动态消息, Row[ActionRef 取消, ActionRef 删除]] | 文案随档案名变化；删除后 `dlg.dismiss()` 并重开选择器，注意动作执行顺序；✅已迁 PageSpec：`dialog.ai_profile_delete` |
| 6 | editor/ai/AiProviderSettingsDialog.kt · `show()` ＋新建 | 新建 AI 配置档案 | 输入档案名创建配置档案 | EditText 单行 + 按钮（创建/取消） | 已补（是） | 暂不适合（缺 TextField 节点） | 若迁：`dialog.ai_profile_new`：Column[Text, NativeSlot 输入框, Row[ActionRef 取消, ActionRef 创建]] | IME 弹起输入；空名回落默认名；创建后重开选择器；`setView(input)` 直接贴边，迁移要补边距；✅已迁 PageSpec：`dialog.ai_profile_new` |
| 7 | editor/ai/AiProviderSettingsDialog.kt · `showForm()` | AI 厂商参数 | 接口地址/Key/模型/思考档位/温度/max token/系统提示词 + 测试连接/保存/取消 | 7 个 EditText（含密码、多行、数字）、模型/档位候选芯片（横向滚动）、结果 TextView、3 按钮 | 已补（是） | 暂不适合（无 TextField/密码/多行节点，IME 重） | 若迁：`dialog.ai_provider_form`：Column[Text, NativeSlot 表单, ActionRef 测试, ActionRef 取消, ActionRef 保存] | `SOFT_INPUT_ADJUST_RESIZE`；✅已迁 PageSpec：`dialog.ai_provider_form` |
| 8 | editor/panel/EditorPanelController.kt · `showParamDialog()` 非 Activity 兜底 | spec.label（动态，如「字色」「段距」等参数名） | 无 Activity 上下文时的参数输入兜底 | EditText 单行 + 确定/取消 | 已补（是，仅当 `ctx as? Activity`；⛔保留原生（仅非 Activity Context 兜底；Activity 路径已是 showCard+attachPopup） |
| 9 | editor/ai/AiChatDialog.kt · `show()` | 拾念 AI | 笔记内 AI 聊天：标题/模型/设置、消息气泡、截图开关、输入框、发送 | EditText 多行输入；✅已迁 PageSpec：`dialog.ai_chat` |

## C. 此前已接入、待后续 PageSpec 迁移（本轮不重复 attach）

### C1. 设置页 LookActivity（14 条）

| # | 文件 · 方法 | 弹窗标题 | 用途 | 控件类型 | 可安全直接 attach | 适合 UiPageSpecDialog | 建议 PageSpec 节点 | 特殊注意 |
|---|---|---|---|---|---|---|---|---|
| 10 | LookActivity.kt · `layoutProfilesDialog()` | 布局方案 · 独立于 64 配色 | 选择/管理布局方案（列表项） | 单选列表（setItems，含管理项） | 已接 | 适合 | `dialog.look.layout_profiles`：Column[Text, Repeat(ActionRef)] | 列表项含当前方案与"管理"入口，动态项 → 需 Repeat/动态数据；选中后可能再弹确认；✅已迁 PageSpec：`dialog.look.layout_profiles` |
| 11 | LookActivity.kt · `newLayoutProfileDialog()` | 新建布局方案 | 输入方案名创建 | EditText + 创建/取消 | 已接 | 暂不适合（EditText） | 若迁：`dialog.look.layout_new`：Column[Text, NativeSlot 输入框, Row[ActionRef 创建/取消]] | IME；名称重复校验 Toast；输入长度限制；✅已迁 PageSpec：`dialog.look.layout_new` |
| 12 | LookActivity.kt · `confirmDeleteLayoutProfile()` | 删除布局「$name」？ | 删除布局方案确认 | Message + 删除/取消 | 已接 | 适合（动态文案） | `dialog.look.layout_delete`：Column[Text, Text message, Row[ActionRef 删除/取消]] | 名称动态；删除会清该方案 UI 自定义；✅已迁 PageSpec：`dialog.look.layout_delete` |
| 13 | LookActivity.kt · `importUiEditDialog()` | 导入界面自定义 JSON | 粘贴/输入 JSON 导入 | EditText 多行 + 导入/取消 | 已接 | 暂不适合（多行 EditText） | 若迁：`dialog.look.uiedit_import`：Column[Text, NativeSlot 多行输入, Row[ActionRef 导入/取消]] | 大段 JSON 粘贴；解析失败保留输入；软键盘遮挡，需滚动；✅已迁 PageSpec：`dialog.look.uiedit_import` |
| 14 | LookActivity.kt · `confirmClearUiEdit()` | 清空全部界面自定义？ | 清空旧 UiEdit 数据确认 | Message + 清空/取消 | 已接 | 适合 | `dialog.look.uiedit_clear`：Column[Text, Text message, Row[ActionRef 清空/取消]] | 不影响笔记与 64 配色；与 UiPack 的恢复初始不同入口；✅已迁 PageSpec：`dialog.look.uiedit_clear` |
| 15 | LookActivity.kt · `showHomeAmbientDialog()` | 首页氛围音乐（当前页） | 首页氛围音乐开关/音量/声音等设置 | ScrollView 内多个 SeekBar + 状态文字 + 按钮 | 已接 | 部分适合（Slider 可迁，动态状态需绑定） | `dialog.look.home_ambient`：Column[Text, Slider×N, ActionRef 完成] | 多处 SeekBar 实时改 Settings；✅已迁 PageSpec：`dialog.look.home_ambient` |
| 16 | LookActivity.kt · `showAudioLinkDialog()` | 首页声音按钮连线 | 声音按钮连线宽度/透明度/发光等 | ScrollView 内多个 SeekBar + 状态 + 按钮 | 已接 | 部分适合（Slider） | `dialog.look.audio_link`：Column[Text, Slider×N, ActionRef 完成] | 与第 15 条同构；✅已迁 PageSpec：`dialog.look.audio_link` |
| 17 | LookActivity.kt · `panSpeedDialog()` | 壁纸边缘平移 · 手感 | 调整壁纸边缘平移速度 | SeekBar + 预览文字 + 完成/取消 | 已接 | 适合（Slider） | `dialog.look.pan_speed`：Column[Text, Slider, Text 当前值, Row[ActionRef 完成/取消]] | 数值实时写 Settings；✅已迁 PageSpec：`dialog.look.pan_speed` |
| 18 | LookActivity.kt · `fontDialog()` | 正文字体（得意黑偏展示，正文短句更合适） | 选择正文字体 | 单选列表（setSingleChoiceItems，选中即关闭） | 已接 | 适合 | `dialog.look.font`：Column[Text, Repeat(ActionRef 字体项，selected 状态)] | 单选点选后立即 `dismiss`；选项来自字体表，需动态生成；影响正文全局设置；✅已迁 PageSpec：`dialog.look.font` |
| 19 | LookActivity.kt · `sizeDialog()` | 笔记默认字号 | 调默认字号 | SeekBar + 预览 + 完成/取消 | 已接 | 适合（Slider） | `dialog.look.font_size`：Column[Text, Slider, Text 预览, Row[ActionRef 完成/取消]] | 实时更新字号标签；滑条步进；默认值持久化；✅已迁 PageSpec：`dialog.look.font_size` |
| 20 | LookActivity.kt · `strokeDialog()` | 正文笔画粗细 | 调正文笔画粗细 | SeekBar + 预览 + 完成/取消 | 已接 | 适合（Slider） | `dialog.look.font_stroke`：Column[Text, Slider, Text 预览, Row[ActionRef 完成/取消]] | 同上；正文绘制缓存可能需失效；✅已迁 PageSpec：`dialog.look.font_stroke` |
| 21 | LookActivity.kt · `backupDialog()` | 备份与恢复 | 导出全部/导入备份/其他备份入口 | 列表（setItems） | 已接 | 适合 | `dialog.look.backup`：Column[Text, Repeat(ActionRef 备份项)] | 列表项动作含 SAF 启动；导出在后台线程，完成 Toast；✅已迁 PageSpec：`dialog.look.backup` |
| 22 | LookActivity.kt · `autoBackupList()` | 自动备份 | 选择自动备份文件 | 列表（setItems） | 已接 | 适合（动态文件列表） | `dialog.look.autobackup`：Column[Text, Repeat(ActionRef 文件项)] | 文件列表动态、可能很多；长列表需滚动；选中后再确认；✅已迁 PageSpec：`dialog.look.autobackup` |
| 23 | LookActivity.kt · `autoBackupList()` 内层 | 恢复这份备份？ | 覆盖当前数据恢复确认 | Message + 恢复/取消 | 已接 | 适合（动态文案） | `dialog.look.autobackup_restore`：Column[Text, Text message, Row[ActionRef 恢复/取消]] | 恢复会覆盖同 ID 笔记；完成后可能要重建页面；✅已迁 PageSpec：`dialog.look.autobackup_restore` |

### C2. 首页 MainActivity（13 条）

| # | 文件 · 方法 | 弹窗标题 | 用途 | 控件类型 | 可安全直接 attach | 适合 UiPageSpecDialog | 建议 PageSpec 节点 | 特殊注意 |
|---|---|---|---|---|---|---|---|---|
| 24 | MainActivity.kt · `onCreate()` 工具菜单 | 拾念 · 工具 | 开发者/诊断入口（物理试验页、运行监测、运行日志） | 列表（setItems） | 已接 | 适合（隐藏入口，可低优先） | `dialog.home.tools`：Column[Text, Repeat(ActionRef)] | 内部调试入口；改文案/id 影响小；✅已迁 PageSpec：`dialog.home.tools` |
| 25 | MainActivity.kt · `initRepoWithRecovery()` | 数据库打不开 | 数据库损坏且快照恢复失败时的致命提示 | Message + 退出（`setCancelable(false)`） | 已接（AppCompat AlertDialog） | 适合（静态长文） | `dialog.home.db_failed`：Column[Text 标题, Text 长文, ActionRef 退出] | **不可取消**；⛔保留原生（启动期数据库致命、不可取消、Activity 未就绪，不能因渲染/attach 失败阻断） |
| 26 | MainActivity.kt · `askNewPage()` | 新建页面 | 输入页面名新建 | EditText（自定义标题/输入区）+ 创建/取消 | 已接 | 暂不适合（EditText） | 若迁：`dialog.home.page_new`：Column[Text, NativeSlot 输入框, Row[ActionRef 创建/取消]] | IME；页面名最多 8 字且不能重复（校验 Toast）；创建后可能切换页面；✅已迁 PageSpec：`dialog.home.page_new` |
| 27 | MainActivity.kt · `pageMenu()` | 页面「$name」 | 页面操作菜单（重命名/删除） | 列表（setItems） | 已接 | 适合（动态标题） | `dialog.home.page_menu`：Column[Text, ActionRef 重命名, ActionRef 删除] | 标题动态；删除项会再弹确认；✅已迁 PageSpec：`dialog.home.page_menu` |
| 28 | MainActivity.kt · `pageMenu()` 重命名 | 重命名页面 | 输入新页面名 | EditText + 确定/取消 | 已接 | 暂不适合（EditText） | `dialog.home.page_rename` | 同第 26 条校验；重名失败保留弹窗？当前是确定后校验 Toast；✅已迁 PageSpec：`dialog.home.page_rename` |
| 29 | MainActivity.kt · `pageMenu()` 删除 | 删除页面「$name」？ | 删除页面确认（笔记移到其他页面） | Message + 删除/取消 | 已接 | 适合（动态文案） | `dialog.home.page_delete` | 删除后若当前页不存在要切页并刷新首页；✅已迁 PageSpec：`dialog.home.page_delete` |
| 30 | MainActivity.kt · `openBackNotePrototype()` | 背面笔记（原型） | 背面笔记原型说明 | Message + 按钮 | 已接 | 适合（静态） | `dialog.home.back_note_proto` | 原型占位；标题含笔记名动态；低优先；✅已迁 PageSpec：`dialog.home.back_note_proto` |
| 31 | MainActivity.kt · `renameFolderDialog()` | 重命名文件夹 | 输入新文件夹名 | EditText + 确定/取消 | 已接 | 暂不适合（EditText） | `dialog.home.folder_rename` | IME；长度/重名校验；文件夹名与首页卡片/页面关联；✅已迁 PageSpec：`dialog.home.folder_rename` |
| 32 | MainActivity.kt · `confirmDeleteNote()` | 删除「$label」？ | 删除笔记（移入回收站）确认 | Message + 删除/取消 | 已接 | 适合（动态文案） | `dialog.home.note_delete` | 移入回收站可恢复；删除后刷新首页卡片和预览；✅已迁 PageSpec：`dialog.home.note_delete` |
| 33 | MainActivity.kt · `showTidyModeDialog()` | 选择整理方式 | 选整理算法（经典/时间线/Flow 实验） | 列表（setItems） | 已接 | 适合 | `dialog.home.tidy_mode`：Column[Text, Repeat(ActionRef)] | 选项含实验项；选择后播整理动画（延迟落位 380ms+）；✅已迁 PageSpec：`dialog.home.tidy_mode` |
| 34 | MainActivity.kt · `askNewFolder()` | 新建文件夹 / 新建子文件夹 / 新建笔记（动态标题） | 新建文件夹或笔记，自定义标题栏带下拉切换 | EditText + 自定义标题 TextView + 下拉 PopupMenu + 创建/取消 | 已接 | 部分适合（外壳可迁，标题下拉用 NativeSlot） | `dialog.home.new_item`：Column[Row[Text 类型, ActionRef 切换], NativeSlot 输入框, Row[ActionRef 创建/取消]] | 标题栏是自定义 View + PopupMenu；✅已迁 PageSpec：`dialog.home.new_item` |
| 35 | MainActivity.kt · `confirmDeleteFolder()` | 删除文件夹「$name」？ | 删除文件夹确认（含子项处理说明） | Message + 删除/取消 | 已接 | 适合（动态文案） | `dialog.home.folder_delete` | 文案含文件夹内笔记数；删除后刷新卡片；✅已迁 PageSpec：`dialog.home.folder_delete` |
| 36 | MainActivity.kt · `showCrashDialog()` | 上次崩溃日志（请截图发我） | 展示崩溃日志并复制 | ScrollView + 长文本 TextView + 复制/关闭 | 已接 | 部分适合（Static Text + NativeSlot 长文） | `dialog.home.crash`：Column[Text, NativeSlot 日志文本, Row[ActionRef 复制/关闭]] | 长文本可滚动/可选中复制；日志可能很长，别塞进 PageSpec JSON；✅已迁 PageSpec：`dialog.home.crash` |

### C3. 主题混搭 ThemeMix（1 条）

| # | 文件 · 方法 | 弹窗标题 | 用途 | 控件类型 | 可安全直接 attach | 适合 UiPageSpecDialog | 建议 PageSpec 节点 | 特殊注意 |
|---|---|---|---|---|---|---|---|---|
| 37 | ThemeMixActivity.kt · `editColor()` | 覆盖色槽 · $name（$token） | 改单个色槽：预览、64 套预设色块、手动输入、跟随基础主题 | 颜色预览 View、色块网格（8 列，可滚动，点选只更新预览）、EditText（#RRGGBB/#AARRGGBB/0x/整数/R,G,B）、保存/跟随基础主题/取消 | 已接 | 部分适合（外壳 Grid/Text + 色块 NativeSlot，因 64 套色块动态） | `dialog.theme_mix.color`：Column[Text 标题, NativeSlot 预览, Grid[color swatch 见 NativeSlot], SearchField/输入, Row[ActionRef 跟随/取消/保存]] | 有"未保存预览色"状态：点色块只改预览，保存才写 SkinStore；✅已迁 PageSpec：`dialog.theme_mix.color` |

### C4. 回收站 TrashActivity（3 条）

| # | 文件 · 方法 | 弹窗标题 | 用途 | 控件类型 | 可安全直接 attach | 适合 UiPageSpecDialog | 建议 PageSpec 节点 | 特殊注意 |
|---|---|---|---|---|---|---|---|---|
| 38 | TrashActivity.kt · `itemDialog()` | 笔记标题（或"无标题"） | 单条回收站笔记操作（还原/彻底删除） | 列表（setItems） | 已接 | 适合（动态标题） | `dialog.trash.item`：Column[Text, ActionRef 还原, ActionRef 彻底删除] | 标题动态；彻底删除可能二次确认；✅已迁 PageSpec：`dialog.trash.item` |
| 39 | TrashActivity.kt · `confirmPurge()` | 彻底删除 N 项？不可恢复。 | 批量彻底删除确认 | Message + 删除/取消 | 已接 | 适合（动态数字） | `dialog.trash.purge` | 数量动态；删除后要清媒体文件并刷新；✅已迁 PageSpec：`dialog.trash.purge` |
| 40 | TrashActivity.kt · `confirmEmpty()` | 清空回收站？不可恢复。 | 清空回收站确认 | Message + 清空/取消 | 已接 | 适合（静态） | `dialog.trash.empty` | 不可恢复提示；清空后刷新列表与空态；✅已迁 PageSpec：`dialog.trash.empty` |

### C5. 自定义外观 CustomStyleActivity（2 条）

| # | 文件 · 方法 | 弹窗标题 | 用途 | 控件类型 | 可安全直接 attach | 适合 UiPageSpecDialog | 建议 PageSpec 节点 | 特殊注意 |
|---|---|---|---|---|---|---|---|---|
| 41 | CustomStyleActivity.kt · `chooseCustomBhImage()` | 自定义黑洞图片 | 选图方式（圆形截取/原图不裁切） | 列表（setItems） | 已接 | 适合 | `dialog.custom_style.bh_image`：Column[Text, ActionRef×2] | 选择后启动系统图片选择器（SAF/PhotoPicker），返回后再处理；✅已迁 PageSpec：`dialog.custom_style.bh_image` |
| 42 | CustomStyleActivity.kt · `pickBhColor()` | $label · 选色 | 黑洞配色单槽选色：5 列色块网格 + 恢复整套默认 | 自定义 View 网格（可点 LinearLayout 色块+文字）、Message、Neutral 恢复默认 + 取消 | 已接 | 部分适合（色块网格用 NativeSlot，其余 ActionRef） | `dialog.custom_style.bh_color`：Column[Text, Text hint, NativeSlot 色块网格, Row[ActionRef 恢复默认/取消]] | 网格项用名字/颜色动态生成；✅已迁 PageSpec：`dialog.custom_style.bh_color` |

### C6. 文件夹 FolderActivity（2 条）与日志 LogActivity（2 条）

| # | 文件 · 方法 | 弹窗标题 | 用途 | 控件类型 | 可安全直接 attach | 适合 UiPageSpecDialog | 建议 PageSpec 节点 | 特殊注意 |
|---|---|---|---|---|---|---|---|---|
| 43 | FolderActivity.kt · `actMove()` | 移动到： | 把选中笔记移动到其它页面/文件夹 | 列表（setItems） | 已接 | 适合（动态列表） | `dialog.folder.move`：Column[Text, Repeat(ActionRef 目标)] | 目标列表动态；多选数量；移动后刷新当前页；✅已迁 PageSpec：`dialog.folder.move` |
| 44 | FolderActivity.kt · `actDel()` | 把 N 项移入回收站？ | 多选删除确认（移入/彻底删除） | Message + 移入/删除/取消 | 已接 | 适合（动态数字） | `dialog.folder.delete`：Column[Text, Text message, Row[ActionRef 移入/删除/取消]] | 三个按钮；直接删除不可恢复，注意确认文案；✅已迁 PageSpec：`dialog.folder.delete` |
| 45 | LogActivity.kt · `confirmClear()` | 清空日志？ | 清空运行日志确认 | Message + 清空/取消 | 已接 | 适合 | `dialog.log.clear` | 同时清 crash SharedPreferences；清完刷新；✅已迁 PageSpec：`dialog.log.clear` |
| 46 | LogActivity.kt · `showCrash()` | 上次崩溃现场 | 展示上次崩溃栈并复制 | ScrollView 长文本 + 复制/关闭 | 已接 | 部分适合（NativeSlot 长文） | `dialog.log.crash`：Column[Text, NativeSlot 日志文本, Row[ActionRef 复制/关闭]] | 长文本滚动；复制走剪贴板 Toast；✅已迁 PageSpec：`dialog.log.crash` |

### C7. 笔记编辑器 FinalEditActivity（3 条）

| # | 文件 · 方法 | 弹窗标题 | 用途 | 控件类型 | 可安全直接 attach | 适合 UiPageSpecDialog | 建议 PageSpec 节点 | 特殊注意 |
|---|---|---|---|---|---|---|---|---|
| 47 | editor/FinalEditActivity.kt · `handleInlineObjectTap()` 折叠 | 折叠：$title（无标题则为「折叠」） | 点折叠胶囊：展开内容 / 修改标题 | 列表（setItems） | 已接 | 适合（动态标题） | `dialog.note.fold_menu`：Column[Text, ActionRef 展开, ActionRef 改标题] | 标题动态；展开需回到正文排版并刷新；改标题会再弹输入框；✅已迁 PageSpec：`dialog.note.fold_menu` |
| 48 | editor/FinalEditActivity.kt · `handleInlineObjectTap()` 改标题 | 修改折叠标题 | 改折叠胶囊标题与宽度 | EditText + 确定/取消 | 已接 | 暂不适合（EditText） | `dialog.note.fold_title` | IME；改完按文字长度重算 width 并 `notifyDocumentMutated`；撤销栈；✅已迁 PageSpec：`dialog.note.fold_title` |
| 49 | editor/FinalEditActivity.kt · `handleCustomLongTool()` | 第 X 页 / 共 Y 页 | 长按新页：删除当前整个书页（仅 1 项） | 列表（setItems 1 项）+ 取消 | 已接 | 适合（动态页码） | `dialog.note.page_menu`：Column[Text, ActionRef 删除书页, ActionRef 取消] | 仅 1 页时删除会 Toast"至少要保留一页"；页码动态；✅已迁 PageSpec：`dialog.note.page_menu` |

### C8. 通用弹窗组件 EditorUiKit（2 条，含聚合）

| # | 文件 · 方法 | 弹窗标题 | 用途 | 控件类型 | 可安全直接 attach | 适合 UiPageSpecDialog | 建议 PageSpec 节点 | 特殊注意 |
|---|---|---|---|---|---|---|---|---|
| 50 | editor/ui/EditorUiKit.kt · `showColorPalette()` | 动态（"字色"/"纸底颜色"等） | 统一颜色选择面板：色块网格 + hex 输入 + 透明度滑条 + 应用/默认颜色/取消 | 自定义 View 色块网格、EditText、SeekBar（透明度）、3 按钮 | 已接 | 部分适合（统一面板可迁外壳，色块/状态用 NativeSlot） | `dialog.color_palette`：Column[Text, NativeSlot 预览/色块, SearchField/输入, Slider 透明度, Row[ActionRef 默认/取消/应用]] | 输入框手改值优先于滑条；✅已迁 PageSpec：`dialog.color_palette` |
| 51 | editor/ui/EditorUiKit.kt · `showCard()`（聚合） | 调用方各自标题 | 全 App 统一浮卡 PopupWindow（居中、可 focusable 输入、含按钮/滑条/表单） | PopupWindow + FrameLayout 根 + ScrollView 卡片；⛔保留原生基础设施（统一浮卡 PopupWindow，已接 attachPopup） |

### C9. UiEditor 逐控件编辑器（4 条）

| # | 文件 · 方法 | 弹窗标题 | 用途 | 控件类型 | 可安全直接 attach | 适合 UiPageSpecDialog | 建议 PageSpec 节点 | 特殊注意 |
|---|---|---|---|---|---|---|---|---|
| 52 | ui/UiEditorActivity.kt · `confirmPackImport()` | 导入预览 · $title | 包导入前预览统计 + 勾选壁纸/主题/音频 | ScrollView 内统计文字、CheckBox×N、应用/取消 | 已接 | 部分适合（外壳可迁，统计/勾选动态用 NativeSlot） | `dialog.ui_import_preview`：Column[Text 标题, NativeSlot 统计/勾选, Row[ActionRef 取消/应用]] | 勾选框默认全选；✅已迁 PageSpec：`dialog.ui_import_preview` |
| 53 | ui/UiEditorActivity.kt · `showGuideDialog()` | UI 数据包说明 · $currentPage | 查看内置数据包说明，可导出 .md | ScrollView 长文本 + 关闭/导出 .md | 已接 | 部分适合（NativeSlot 长文） | `dialog.ui_guide`：Column[Text 标题, NativeSlot 长文, Row[ActionRef 关闭/导出]] | 长文可滚动/选择；导出走 SAF；按页面显示不同内容；✅已迁 PageSpec：`dialog.ui_guide` |
| 54 | ui/UiEditorActivity.kt · `editVisual()` | $shortCode $displayName · 外观 | 编辑单控件外观：offsetX/Y、scale、rotation、fillColor 等 | ScrollView 内多个 EditText + 应用/取消 | 已接 | 暂不适合（多 EditText） | 若迁：`dialog.ui_visual`：Column[Text, NativeSlot 表单, Row[ActionRef 应用/取消]] | 非法输入保留旧值；✅已迁 PageSpec：`dialog.ui_visual` |
| 55 | ui/UiEditorActivity.kt · `editHit()` | $shortCode $displayName · 真实判定区 | 编辑命中区：kind/x/y/w/h/rotation | EditText×多 + 应用/取消 | 已接 | 暂不适合（多 EditText） | 若迁：`dialog.ui_hit`：Column[Text, NativeSlot 表单, Row[ActionRef 应用/取消]] | 负数/非法值容错；✅已迁 PageSpec：`dialog.ui_hit` |

### C10. 页面结构编辑器 UiPageSpecEditorActivity（2 条）

| # | 文件 · 方法 | 弹窗标题 | 用途 | 控件类型 | 可安全直接 attach | 适合 UiPageSpecDialog | 建议 PageSpec 节点 | 特殊注意 |
|---|---|---|---|---|---|---|---|---|
| 56 | ui/UiPageSpecEditorActivity.kt · `showValidation()` | 结构校验（N 条） | 显示 PageSpec 校验 error/warning 列表 | Message + 知道了 | 已接 | 适合（动态长文） | `dialog.ui_pagespec_validation`：Column[Text, NativeSlot 消息, ActionRef 知道了] | 条数动态；长列表要滚动；只提示不改 spec；✅已迁 PageSpec：`dialog.ui_pagespec_validation` |
| 57 | ui/UiPageSpecEditorActivity.kt · `editJson()` | PageSpec JSON（pages.look） | 直接编辑页面结构 JSON | ScrollView + 多行 EditText + 应用/取消 | 已接 | 暂不适合（多行 JSON 输入） | 若迁：`dialog.ui_pagespec_json`：Column[Text, NativeSlot 多行输入, Row[ActionRef 应用/取消]] | 大段 JSON + IME；非法 JSON 提示且不应用；有校验 error 拦截；应用前备份；✅已迁 PageSpec：`dialog.ui_pagespec_json` |

## 结论 / 后续建议

1. 本轮后，仍"看见但没接"的只剩 `MediaFullscreenDialog` 与 `ScopeEditSession` 两个浮层；两者都不是普通弹窗，需要各自处理（媒体查看器保持原样；自定义模式浮层要外包 FrameLayout 才能安全 `attachPopup`）。
2. 后续 PageSpec 迁移优先级建议：`EditorUiKit.showColorPalette`（复用面最大）→ `EditorUiKit.showCard` 静态卡 → `LookActivity` 的 Slider/单选列表类 → `ThemeMixActivity.editColor`（结合统一颜色面板）→ 各确认型 Message 对话框。
3. 所有弹窗迁移都需保留自动发现 id 的兼容性（历史用户可能已给 `dialog.auto.txt.应用` 等换过图）；同名按钮共用 id 的边界仍存在。

## D. 弹窗 PageSpec 迁移记录（2026-12-30 B117 前 / sub/dialogs-1230）

> 本轮把以下 14 个低风险确认/列表/单选/输入弹窗改为 `DialogPageSpecs` + `UiPageSpecDialog` + `UiActionRegistry`（`PageSpecDialogs` 薄封装），回调/关闭/结果行为保持不变；页面 id 可被 `UiPack.pages` 覆盖。新弹窗默认传 `tagControls=true`，控件使用稳定 `controlId`（`<pageId>.confirm` / `.cancel` / `.pick` / `.list` / `.input`），不再依赖文字自动发现 id。

| pageId | 文件 · 方法 | 类型 | 备注 |
|---|---|---|---|
| `dialog.log.clear` | LogActivity · `confirmClear()` | 确认 | 清日志 + 清 crash 偏好 + refresh |
| `dialog.trash.item` | TrashActivity · `itemDialog()` | 列表 | 还原 / 彻底删除（再弹 purge） |
| `dialog.trash.purge` | TrashActivity · `confirmPurge()` | 确认 | 数量动态；彻底删除 + sweep + render |
| `dialog.trash.empty` | TrashActivity · `confirmEmpty()` | 确认 | 清空回收站 |
| `dialog.look.layout_new` | LookActivity · `newLayoutProfileDialog()` | 输入 | InputField；确认时按 controlId 取输入；校验/失败 toast 不变 |
| `dialog.look.layout_delete` | LookActivity · `confirmDeleteLayoutProfile()` | 确认 | 名称动态；删除后 recreate |
| `dialog.look.uiedit_clear` | LookActivity · `confirmClearUiEdit()` | 确认 | 清 UiEdit 后 recreate |
| `dialog.look.font` | LookActivity · `fontDialog()` | 单选 | ChoiceList 选中项；切换后 toast + recreate |
| `dialog.home.tools` | MainActivity · `onCreate()` tvInfo 长按 | 列表 | 无取消按钮（cancelLabel=null） |
| `dialog.home.note_delete` | MainActivity · `confirmDeleteNote()` | 确认 | 取消/返回/点外恢复卡片 `restore` 可见 |
| `dialog.home.folder_delete` | MainActivity · `confirmDeleteFolder()` | 确认 | 动态消息；取消恢复 `restore`；删除后 Toast |
| `dialog.custom_style.bh_image` | CustomStyleActivity · `chooseCustomBhImage()` | 列表 | 启动系统选图（圆形/原图） |
| `dialog.note.page_menu` | FinalEditActivity · `handleCustomLongTool()` | 列表 | 第 X 页 / 共 Y 页；删除当前书页 |
| `dialog.ui_pagespec_validation` | UiPageSpecEditorActivity · `showValidation()` | 消息 | 无取消按钮，知道了关闭 |

未迁移注意事项：
- 需滚动长文本/可选择文本（崩溃日志、数据包说明、校验长文以外的示例）、多行 JSON、颜色面板、AI 设置/聊天、导入预览、复选/滑条等继续保留原生 AlertDialog/Dialog；后续按清单逐条迁。
- 旧版依赖自动发现 `dialog.auto.txt.*` 的控件覆盖不会命中本轮迁移后的新 `pageId` 按钮（新控件改用稳定 `controlId`）；UiResetDialog 维持原 `tagControls=false` 不变以免影响既有覆盖。


### 第二批迁移（2026-12-30 B117 后 / sub/dialogs-1230）

> 再迁 10 个低风险确认/列表弹窗，沿用 `DialogPageSpecs.confirm/choice` + `PageSpecDialogs.confirm/choice` + `UiPageSpecDialog`（`tagControls=true`），动态标题/列表项/取消/关闭/回调保持原样。未迁 `#44 folder.delete`（三按钮确认，需扩展 helper，暂留原生）及复杂颜色面板/AI 表单/聊天/导入预览/长文本。

| pageId | 清单编号 | 文件 · 方法 | 类型 | 备注 |
|---|---|---|---|---|
| `dialog.ai_profile_delete` | #5 | editor/ai/AiProviderSettingsDialog.kt · `show()` 档案长按 | 确认 | 动态消息含档案名/当前标记；成功后关闭厂商选择器并重开 |
| `dialog.look.layout_profiles` | #10 | LookActivity.kt · `layoutProfilesDialog()` | 列表 | 动态项：布局列表（当前带✓）+ 新建 + 删除当前；取消按钮“关闭” |
| `dialog.look.backup` | #21 | LookActivity.kt · `backupDialog()` | 列表 | 5 项（导出/导入/自动备份数/立即备份/运行日志），取消“取消” |
| `dialog.look.autobackup` | #22 | LookActivity.kt · `autoBackupList()` | 列表 | 动态时间+大小标签；取消“关闭”；空列表仍 toast 不弹 |
| `dialog.look.autobackup_restore` | #23 | LookActivity.kt · `autoBackupList()` 内层 | 确认 | 动态文件名消息；恢复线程与 toast 不变 |
| `dialog.home.page_menu` | #27 | MainActivity.kt · `pageMenu()` | 列表 | 重命名/删除；无取消按钮；重命名仍走原输入弹窗 |
| `dialog.home.page_delete` | #29 | MainActivity.kt · `pageMenu()` 删除 | 确认 | 删除后校正当前页并 `fillRows()` |
| `dialog.home.tidy_mode` | #33 | MainActivity.kt · `showTidyModeDialog()` | 列表 | 3 种整理方式；Flow 实验项跳最新笔记 |
| `dialog.folder.move` | #43 | FolderActivity.kt · `actMove()` | 列表 | 动态文件夹名；点击时读取当前选中 ids |
| `dialog.note.fold_menu` | #47 | editor/FinalEditActivity.kt · `handleInlineObjectTap()` 折叠 | 列表 | 动态标题；展开/改标题；改标题仍走原输入弹窗 |

第二批未迁移注意：`#44 FolderActivity.actDel` 是 正/中/负 三按钮（移入/直接删除/取消），`PageSpecDialogs.confirm` 仅两按钮，后续需加三按钮 helper 或单独 spec；其余复杂弹窗仍按清单保留原生。


### 第三批迁移（2026-12-30 B118 后 / sub/dialogs-1230）

> 再迁 6 个低风险输入/提示弹窗，沿用 `DialogPageSpecs.input/confirm` + `PageSpecDialogs.input/confirm` + `UiPageSpecDialog`（`tagControls=true`）；`PageSpecDialogs.input` 新增可选 `maxLength`（弹窗显示后给 InputField 设 `LengthFilter`），保持原校验 Toast 与刷新/回调行为。

| pageId | 清单编号 | 文件 · 方法 | 类型 | 备注 |
|---|---|---|---|---|
| `dialog.ai_profile_new` | #6 | editor/ai/AiProviderSettingsDialog.kt · `show()` ＋新建 | 输入 | 空名回落“配置 N”；创建后选择并在关闭选择器后重开 |
| `dialog.home.page_new` | #26 | MainActivity.kt · `askNewPage()` | 输入 | 校验失败 Toast“名字不行…”不变；成功后切页 + fillRows |
| `dialog.home.page_rename` | #28 | MainActivity.kt · `pageMenu()` 重命名 | 输入 | 预填旧名；失败 Toast 后仍 buildPageBar（与原逻辑一致） |
| `dialog.home.folder_rename` | #31 | MainActivity.kt · `renameFolderDialog()` | 输入 | 预填旧名；maxLength=16 保留 InputFilter；成功回调 onRenamed + fillRows |
| `dialog.note.fold_title` | #48 | editor/FinalEditActivity.kt · `handleInlineObjectTap()` 改标题 | 输入 | 预填旧标题；按文字长度重算 width 并通知文档变更 |
| `dialog.home.back_note_proto` | #30 | MainActivity.kt · `openBackNotePrototype()` | 提示 | 单按钮“知道了”，无取消；标题/正文动态含笔记名 |

第三批未迁移注意：`#44 FolderActivity.actDel` 三按钮仍未迁；`#25 MainActivity.initRepoWithRecovery()`（数据库启动致命弹窗）按要求保持原生；其余复杂颜色面板/AI 表单/聊天/导入预览/多行 JSON/长文本/Scope/全屏媒体仍留原生。


### 第四批 / 全部可迁收尾（2026-12-30 B118 后 / sub/dialogs-1230）

> 按用户要求一次做完剩余可安全迁移项。本轮新增：多行 InputField（`dialog.look.uiedit_import`、`dialog.ui_pagespec_json`，带 `singleLine=false`/`minLines`/等宽配置）、Slider 薄 helper（`DialogPageSpecs.slider` + `PageSpecDialogs.slider`，`dialog.look.font_size`、`dialog.look.font_stroke`）、三按钮 helper（`DialogPageSpecs.confirmWithExtra` + `PageSpecDialogs.confirmWithExtra`，`dialog.folder.delete`、`dialog.home.crash`、`dialog.ui_guide`）、长文本提示（`dialog.log.crash`）。仍不可安全迁的已在对应清单行标注“⏸暂留”。

| pageId | 清单编号 | 文件 · 方法 | 类型 | 备注 |
|---|---|---|---|---|
| `dialog.look.uiedit_import` | #13 | LookActivity.kt · `importUiEditDialog()` | 多行输入 | 剪贴板 `{` 自动预填；导入失败/成功 toast/recreate 保持 |
| `dialog.look.font_size` | #19 | LookActivity.kt · `sizeDialog()` | Slider | 12–24sp；拖动实时写 Settings + 更新入口标签；完成刷新 |
| `dialog.look.font_stroke` | #20 | LookActivity.kt · `strokeDialog()` | Slider | 0–8%；拖动实时写入；完成刷新 |
| `dialog.folder.delete` | #44 | FolderActivity.kt · `actDel()` | 三按钮确认 | 直接删除（红）/取消/移入；成功 toast + reloadKeepStep |
| `dialog.ui_pagespec_json` | #57 | UiPageSpecEditorActivity.kt · `editJson()` | 多行输入 | 等宽；解析/校验/错误提示与 rebuild 保持 |
| `dialog.log.crash` | #46 | LogActivity.kt · `showCrash()` | 长文本提示 | 复制/关闭；复制走原剪贴板 Toast |
| `dialog.home.crash` | #36 | MainActivity.kt · `showCrashDialog()` | 长文本三按钮 | 复制/看全部日志/清除；不可取消（cancelable=false）保持 |
| `dialog.ui_guide` | #53 | UiEditorActivity.kt · `showGuideDialog()` | 长文本提示 | 关闭/导出 .md；导出走原 SAF；无取消按钮 |

暂留清单（19 条，详见各行标注）：#1 全屏媒体、#2/#3 Scope 浮层、#4/#7 AI 设置/表单、#8 非 Activity 兜底、#9 AI 聊天、#15/#16/#17 Look 复合滑条/选图、#25 数据库启动致命、#34 新建文件夹/笔记自定义标题、#37/#42/#50 颜色面板、#51 浮卡聚合、#52 导入预览、#54/#55 UiEditor 多字段表单。这些保留原生 AlertDialog/Dialog，待后续专门 PageSpec/helper 设计。


### 第五批 / 19 条暂留清零（2026-12-31 B120 后 / sub/dialogs-1230）

> 逐条处理原 19 条暂留：13 条用 PageSpec 外壳 + NativeSlot 注入（保留原自定义控件/手势/回调/窗口尺寸），6 条结构上不适合或属基础设施，最终标注“保留原生（原因）”。`UiPageSpecDialog.show` 增 `slotProvider/windowWidth/windowHeight/scrollable/cancelable`；`DialogPageSpecs` 增 `shell/nativeRoot/panSpeed`；`PageSpecDialogs` 增 `ShellAction/shellDialog/nativeDialog`。

| pageId | 清单编号 | 文件 · 方法 | 类型 | 备注 |
|---|---|---|---|---|
| `dialog.ai_provider` | #4 | editor/ai/AiProviderSettingsDialog.kt · `show()` | NativeSlot 根 | 原整页 root 注入；窗口 0.94×0.80 保持；搜索/档案/列表逻辑不变 |
| `dialog.ai_provider_form` | #7 | editor/ai/AiProviderSettingsDialog.kt · `showForm()` | NativeSlot 根 | 原表单 root；窗口 0.94×0.82 + IME resize 保持 |
| `dialog.ai_chat` | #9 | editor/ai/AiChatDialog.kt · `show()` | NativeSlot 根 | 原聊天 root；窗口 0.94×0.78；dismiss 取消请求保持 |
| `dialog.look.home_ambient` | #15 | LookActivity.kt · `showHomeAmbientDialog()` | 外壳+NativeSlot | 原氛围音频 box（滑条/选音频/开关）注入；完成/关闭刷新保持 |
| `dialog.look.audio_link` | #16 | LookActivity.kt · `showAudioLinkDialog()` | 外壳+NativeSlot | 原连线参数 box（3 滑条/选图/JSON）注入；完成/关闭刷新保持 |
| `dialog.look.pan_speed` | #17 | LookActivity.kt · `panSpeedDialog()` | Slider+NativeSlot | 3 个 Slider（速度/边缘/长按）+预览槽+停留时间输入槽；实时写 Settings |
| `dialog.home.new_item` | #34 | MainActivity.kt · `askNewFolder()` | 外壳+NativeSlot | 标题行/PopupMenu 切换与输入框保留；失败不关闭、dim 0.15 保持 |
| `dialog.theme_mix.color` | #37 | ThemeMixActivity.kt · `editColor()` | 外壳+NativeSlot | 颜色面板 box 注入；保存/跟随/取消与原校验 Toast 保持 |
| `dialog.custom_style.bh_color` | #42 | CustomStyleActivity.kt · `pickBhColor()` | 外壳+NativeSlot | 黑洞色块网格注入；恢复整套默认/取消；点色即存并关闭保持 |
| `dialog.color_palette` | #50 | editor/ui/EditorUiKit.kt · `showColorPalette()` | 外壳+NativeSlot | 统一颜色面板 box 注入；应用/默认颜色/取消与输入解析保持 |
| `dialog.ui_import_preview` | #52 | ui/UiEditorActivity.kt · `confirmPackImport()` | 外壳+NativeSlot | 统计与 3 个 CheckBox 注入；应用回调保持 |
| `dialog.ui_visual` | #54 | ui/UiEditorActivity.kt · `editVisual()` | 外壳+NativeSlot | 多字段输入 box 注入；应用/取消与容错解析保持 |
| `dialog.ui_hit` | #55 | ui/UiEditorActivity.kt · `editHit()` | 外壳+NativeSlot | 命中区多字段 box 注入；应用/取消与容错解析保持 |

最终保留原生（6 条，均在对应清单行标注理由）：#1 全屏媒体；#2/#3 非模态 Scope Popup；#8 非 Activity 兜底；#25 启动期数据库致命弹窗；#51 EditorUiKit.showCard 基础设施（已接 attachPopup）。

### 2026-12-30 增补：设置页三个参数弹窗正文 PageSpec 化

`dialog.look.home_ambient`、`dialog.look.audio_link`、`dialog.look.pan_speed` 的正文已从 `NativeSlot body/ms_row` 改为 PageSpec 节点（`DialogPageSpecs.lookHomeAmbient/lookAudioLink/panSpeed`；仍保留 `dialog.look.pan_speed.preview` 自定义预览 View 原生槽）。旧 `UiPack.pages` 里仍含 `NativeSlot("body")` 时，`LookActivity` 会自动走旧原生逻辑兜底，不破坏旧覆盖。
