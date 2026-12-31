# 拾念 · 参数卡 PageSpec 迁移清单（2026-12-31 B171 后）

> 状态：现行清单｜参数卡 PageSpec 契约与已迁/待迁列表；能力事实以 `docs/00-当前事实.md` 为准。

## 契约（#11 最小统一卡片宿主）

- 卡片 = 与页面/弹窗同一份 `UiPageSpec`：页面 id 约定 `card.<id>`，存放在 `UiPack.pages["card.<id>"]`（AI 可整卡改层级/文案/样式）。
- 卡片内控件用稳定 `controlId`（`card.<id>.*`）与 `actionId`；`UiPack.overrides["card.<id>.*"]` 可改外观（`shapeStyle`/`textStyle`/图片/可见性）、`removed`/`hidden`、命中区 `hit`。
- 动态初值与勾选态由 `UiActionState.value` / `.checked` / `.label` 提供，不写死在 PageSpec JSON；Slider/Switch 渲染时优先用动作状态，没有时回退节点里的 `value`/`checked`。
- 默认规格与契约在纯 JVM `core/ui/UiCardSpecs.kt`；Android 宿主是 `ui/UiCardHost.kt`（居中 PopupWindow + ScrollView + `UiPageSpecRenderer` + `UiControlApplier` + `UiHitOverlay`）。
- 旧卡继续走 `editor/ui/EditorUiKit.showCard(content)` 原生实现，不要求一次迁完；迁移时把业务状态/回调改成 `UiActionRegistry` 动作即可。
- 页面结构编辑器已能切到 `card.paper` / `card.font_size` 预览与保存（`UiPageSpecEditorActivity`）。

## 完整 PageSpec 卡片（14 个）

| pageId | 原实现 | 说明 |
|---|---|---|
| `card.paper` | `EditorPanelController.showPaperCard` | 当前高度/默认高度两个 Slider + 纸底色/设为默认/去纸底/取消/应用；原持久化默认参数与 `Settings.paperColor` 行为不变 |
| `card.font_size` | `EditorPanelController.showFontSizeCard` | 当前/默认字号 Slider + 6 个预设档位 + 取消/恢复初始/设为默认/应用到选中；`Settings.defaultTextFontScale` 持久状态机不变 |
| `card.bold` | `EditorPanelController.showParamDialog` B 分支（原 `showSliderCard`） | `UiCardSpecs.sliderCard`：当前/默认加粗力度（显示 0.xx，存储仍是百分制整数）+ 取消/应用；默认值写 `Settings.setDefaultTextBold` |
| `card.italic` | 同上 I 分支 | 斜体倾斜 5–80（显示 0.05–0.80）+ 当前/默认 + 取消/应用；默认值写 `Settings.setDefaultTextItalic` |
| `card.alpha` | 同上 透明 分支 | 文字透明度 0–255 + 当前/默认；默认值改动仍写 `Settings.setDefaultTextAlpha` 并触发 `onDefaultsChanged` |
| `card.quote` | 同上 引用 分支 | 引用缩进 4–200px + 当前/默认 + 取消/应用；默认值写 `Settings.setDefaultTextQuoteIndent` |
| `card.para_gap` | 同上 段距 分支 | 段距额外像素 -60–120px + 当前/默认 + 取消/应用；默认值写 `Settings.setDefaultTextParaGapPx` |
| `card.strike` | 新增（面板 S 长按） | 删除线粗细（0.5–4.0dp，十分位存储）、上下位置（-30..30% 字号）、颜色盘/跟随文字、新文字默认开关、恢复默认、完成；写 `Settings.strike*` 并触发重绘 |
| `card.shadow` | 新增（面板 阴影 长按） | 模糊半径（0–16dp）、X/Y 偏移（-10..10dp）、浓度（0–100%）、颜色盘、新文字默认开关、恢复默认、完成；写 `Settings.shadow*` 并触发重绘 |
| `card.underline` | 原 `EditorPanelController.showUnderlineCard` | 颜色/离基线间距/粗细（写入选中）+ 新文字默认开关/把当前样式设为默认/跟随字色/关闭下划线/取消/应用 |
| `card.size_down` / `card.size_up` | 原 `showSliderCard` A-/A+ 分支 | 走 `sliderCard`（0.50–0.99 / 1.01–2.00 显示两位小数）；默认值仍写 `Settings.toolDefaultArg` |
| `card.divider` | 原 `insertDivider`（无长按卡） | 5 种线型（细/粗/双/虚线/点线）+ 每次插入占整行宽度比例；长按分割线打开卡片，不再重复插入；渲染器按 payload `style` 绘制 |
| `card.indent` | 原 `handleCustomTool("indent")`（无长按卡） | 每段缩进字数 1–6 + 全角/半角；`Settings.indentCount/indentHalfWidth` 真正传入 `indentParagraphs(indentText)`；长按缩进打开卡片 |
| `card.quote`（扩展） | 原 `card.quote` | 在缩进当前/默认之外新增引用竖条样式：宽度/左边距/文字浓度/颜色盘/跟随强调色/恢复竖条默认；渲染器消费 `Settings.quoteBar*` |

> 颜色 `color` 分支仍走既有 `EditorUiKit.showColorPalette`（`dialog.color_palette` PageSpec 外壳 + 色块 NativeSlot），因为 64 套预设/色块输入/透明度滑条整体不是小卡片结构；后续若要并入卡片体系需专门设计颜色盘 PageSpec 节点。`card.param.*` 为通用文本参数卡（`UiCardSpecs.paramInput`）。

## 旧原生内容卡片（PageSpec 外壳 + NativeSlot，15 个）

以下卡片的复杂原生内容继续保留，但已全部包进 `UiCardSpecs.nativeShell(pageId)`：页面 id 为 `card.*`，外层有稳定 controlId `<pageId>.content`（`UiStyled` + `NativeSlot(content)`），可通过 `UiPack.pages[pageId]` 整卡重排/换壳、按 `<pageId>.content` 写 overrides；内部逻辑/焦点/IME/即时预览/撤销原样保留（`UiCardHost.showNativeCard`）。

| pageId | 原实现 |
|---|---|
| `card.note.font` | `FinalEditActivity.showFontCard` |
| `card.char_spacing` | `FinalEditActivity.showCharSpacingCard` |
| `card.glyph_defaults` | `FinalEditActivity.showGlyphDefaultsCard` |
| `card.media.resize` | `FinalEditActivity.showResizeMediaDialog` |
| `card.fold_style` | `FinalEditActivity.showFoldStyleCard`（新增折叠底色浓度滑条，写 `Settings.foldChipAlphaPct`） |
| `card.cleanup` | `FinalEditActivity.showCleanupDialog` |
| `card.note.appearance` | `FinalEditActivity.showWallpaperMenu` |
| `card.note.cover_video` | `FinalEditActivity.showCoverVideoDialog` |
| `card.note.ambient` | `FinalEditActivity.showAmbientAudioMenu` |
| `card.region_hint` | `FinalEditActivity.showRegionHintCard` |
| `card.note.form` | `FinalEditActivity.showOldFormCard`（公式/折叠/跳转/改公式共用，focusable 输入） |
| `card.home.cover` | `MainActivity.showHomeCoverDialog` |
| `card.home.card_menu` | `MainActivity.showHomeCardMenu` |
| `card.custom_mode.ball` | `UiEditHost.showBallCard` |
| `card.note.audio` | `FinalEditActivity.showAudioCard`（录音/计时） |

**例外（结构特殊，已稳定 controlId）**：
- `card.media`：两页切换 + 实时形状预览依赖 `EditorUiKit.showTwoPageCard` 的独立分页基础设施（另一子代理实现的媒体形状 CUSTOM 编辑器也在其中）；未强行塞进 `UiCardHost`，但页签/页容器已打 `card.media.tab.0/1`、`card.media.page.0/1` 并登记目录，`UiCardSpecs.defaultSpec("card.media")` 也提供原生槽外壳契约。

> 说明：`EditorUiKit.showColorPalette` 已走 `dialog.color_palette` 弹窗外壳（PageSpec + NativeSlot），不列为卡片；`EditorUiKit.showCard` 只剩 `EditorPanelController.showSliderCard` 旧函数未调用（保留源码兼容）与 `showTwoPageCard` 媒体特例。

## 操作按钮样式设置 / 卡片审计（2026-12-31）

> 范围：底部操作面板 + 笔记内联对象的样式按钮；目标=“Settings 有字段就应被渲染器读取，并能通过长按卡片调整”。本次修 S 删除线 / 阴影，其余列清单供后续单系统处理。

| 按钮 | Settings 字段 | 渲染器是否消费 | 长按卡片 | 状态 / 说明 |
|---|---|---|---|---|
| S 删除线 | `strikeWidthDp/strikePosPct/strikeColor` | ✅ `EditorRenderTheme` + `TextDecorationMath` | ✅ `card.strike` | 已修（含新文字默认开关） |
| 阴影 | `shadowRadiusDp/shadowDxDp/shadowDyDp/shadowColor/shadowAlpha` | ✅ `EditorRenderTheme` + `TextDecorationMath` | ✅ `card.shadow` | 已修（含新文字默认开关） |
| U 下划线 | 旧的 `underlineWidthDp/underlineGapDp/underlineStyle/underlineColor` 已删 | ✅ 现读取 `TextStyle` 每段 `underlineWidthEm/OffsetEm/Color`（卡片写入） | ✅ `card.underline`（PageSpec） | 旧全局 dead 字段已清理；卡片支持新文字默认开关/保存当前样式为默认 |
| 引用 | `quoteBarWidthDp/quoteGapDp/quoteBarColor/quoteTextAlphaPct` | ✅ `EditorRenderTheme` + `drawQuoteBars`/引用文字浓度（默认 3dp/8dp/强调色/100% 与旧视觉一致） | ✅ `card.quote` 增加竖条样式控件 | 已修 |
| 分割线 | `dividerStyle/dividerStepPct/dividerChar` | ✅ 渲染器按 payload style 画 5 种线型；`insertDivider` 用 stepPct 决定宽度（默认 78 保持旧行为） | ✅ `card.divider`；长按不再重复插入 | 已修 |
| 缩进 | `indentCount/indentHalfWidth` | ✅ `indentParagraphs(indentText)` 按设置生成全角/半角空格 | ✅ `card.indent` | 已修（未改 core 排版/选区） |
| 清理 | `cleanupConfirm/cleanupDefaultAction` | — | ✅ 原生清理卡（外壳 `card.cleanup`） | 确认废弃并从 Settings 删除，不再留死字段 |
| 折叠 | `foldChipAlphaPct` | ✅ 渲染器折叠底色按百分比调整 | ✅ `showFoldStyleCard` 增加浓度滑条（外壳 `card.fold_style`） | `foldLabelStyle/foldAskTitle` 确认废弃并删除 |
| 插图 | `insertImageInlineDefault/insertImageMaxDim` | ❌ 当前插入路径未读 | ❌ 无 | 属媒体系统，按约定未在本 UI 系统处理；仍为待清理/待接项 |

