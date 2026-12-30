# 拾念 · 参数卡 PageSpec 迁移清单（2026-12-31）

> 状态：现行清单｜参数卡 PageSpec 契约与已迁/待迁列表；能力事实以 `docs/00-当前事实.md` 为准。

## 契约（#11 最小统一卡片宿主）

- 卡片 = 与页面/弹窗同一份 `UiPageSpec`：页面 id 约定 `card.<id>`，存放在 `UiPack.pages["card.<id>"]`（AI 可整卡改层级/文案/样式）。
- 卡片内控件用稳定 `controlId`（`card.<id>.*`）与 `actionId`；`UiPack.overrides["card.<id>.*"]` 可改外观（`shapeStyle`/`textStyle`/图片/可见性）、`removed`/`hidden`、命中区 `hit`。
- 动态初值与勾选态由 `UiActionState.value` / `.checked` / `.label` 提供，不写死在 PageSpec JSON；Slider/Switch 渲染时优先用动作状态，没有时回退节点里的 `value`/`checked`。
- 默认规格与契约在纯 JVM `core/ui/UiCardSpecs.kt`；Android 宿主是 `ui/UiCardHost.kt`（居中 PopupWindow + ScrollView + `UiPageSpecRenderer` + `UiControlApplier` + `UiHitOverlay`）。
- 旧卡继续走 `editor/ui/EditorUiKit.showCard(content)` 原生实现，不要求一次迁完；迁移时把业务状态/回调改成 `UiActionRegistry` 动作即可。
- 页面结构编辑器已能切到 `card.paper` / `card.font_size` 预览与保存（`UiPageSpecEditorActivity`）。

## 已迁移样板（9 个）

| pageId | 原实现 | 说明 |
|---|---|---|
| `card.paper` | `EditorPanelController.showPaperCard` | 当前高度/默认高度两个 Slider + 纸底色/设为默认/去纸底/取消/应用；原持久化默认参数与 `Settings.paperColor` 行为不变 |
| `card.font_size` | `EditorPanelController.showFontSizeCard` | 当前/默认字号 Slider + 6 个预设档位 + 取消/恢复初始/设为默认/应用到选中；`Settings.defaultTextFontScale` 持久状态机不变 |
| `card.bold` | `EditorPanelController.showParamDialog` B 分支（原 `showSliderCard`） | `UiCardSpecs.sliderCard`：当前/默认加粗力度（显示 0.xx，存储仍是百分制整数）+ 取消/应用 |
| `card.italic` | 同上 I 分支 | 斜体倾斜 5–80（显示 0.05–0.80）+ 当前/默认 + 取消/应用 |
| `card.alpha` | 同上 透明 分支 | 文字透明度 0–255 + 当前/默认；默认值改动仍写 `Settings.setDefaultTextAlpha` 并触发 `onDefaultsChanged` |
| `card.quote` | 同上 引用 分支 | 引用缩进 4–200px + 当前/默认 + 取消/应用 |
| `card.para_gap` | 同上 段距 分支 | 段距额外像素 -60–120px + 当前/默认 + 取消/应用 |
| `card.strike` | 新增（面板 S 长按） | 删除线粗细（0.5–4.0dp，十分位存储）、上下位置（-30..30% 字号）、颜色盘/跟随文字、恢复默认、完成；写 `Settings.strike*` 并触发重绘 |
| `card.shadow` | 新增（面板 阴影 长按） | 模糊半径（0–16dp）、X/Y 偏移（-10..10dp）、浓度（0–100%）、颜色盘、恢复默认、完成；写 `Settings.shadow*` 并触发重绘 |

> 颜色 `color` 分支仍走既有 `EditorUiKit.showColorPalette`（`dialog.color_palette` PageSpec 外壳 + 色块 NativeSlot），因为 64 套预设/色块输入/透明度滑条整体不是小卡片结构；后续若要并入卡片体系需专门设计颜色盘 PageSpec 节点。A-/A+ 的 `showSliderCard` 旧实现保留（面板默认已用字号卡）。

## 其余卡片迁移清单（按建议顺序）

| # | 位置 · 方法 | 卡片 | 建议 pageId | 备注 |
|---|---|---|---|---|
| 1 | `EditorPanelController.showUnderlineCard` | 下划线参数卡 | `card.underline` | 颜色走 `dialog.color_palette`，滑条用 Slider；可直接复用 `sliderCard` 思路 |
| 2 | `EditorPanelController.showSliderCard`（A-/A+ 旧分支） | 缩小/放大比例卡 | `card.size_down` / `card.size_up` | 面板默认已合并为字号卡；保留旧入口兜底 |
| 3 | `EditorPanelController.showParamDialog`（通用分支） | 其它文本参数卡 | `card.param.<actionId>` | 文本输入卡，可先用 `InputField` + NativeSlot 兜底；非 Activity 兜底保留原生 AlertDialog |
| 4 | `FinalEditActivity.showFontCard` | 字体卡片 | `card.note.font` | 选项列表可复用 `ChoiceList` |
| 5 | `FinalEditActivity.showCharSpacingCard` | 字符间距卡片 | `card.char_spacing` | 多分类/多滑条，可 `Tabs`/`Section` |
| 6 | `FinalEditActivity.showGlyphDefaultsCard` | 字符默认参数卡 | `card.glyph_defaults` | 分类多，需 `Tabs` + Slider |
| 7 | `FinalEditActivity.showResizeMediaDialog` | 媒体面积卡片 | `card.media.resize` | 需 Slider + 数字输入；实时预览回调保留 |
| 8 | `FinalEditActivity.showMediaCard` | 媒体操作卡 | `card.media` | 选项多、含旋转/形状/删除等；先外壳后 NativeSlot |
| 9 | `FinalEditActivity.showFoldStyleCard` | 折叠样式卡 | `card.fold_style` | 含图片填充/形状参数 |
| 10 | `FinalEditActivity.showCleanupDialog` | 清理规则卡 | `card.cleanup` | 多项开关，可 Switch 列表 |
| 11 | `FinalEditActivity.showWallpaperMenu` | 笔记外观/壁纸菜单 | `card.note.appearance` | 复杂取景/媒体选择，先 NativeSlot 外壳 |
| 12 | `FinalEditActivity.showCoverVideoDialog` | 封面视频卡片 | `card.note.cover_video` | 同上 |
| 13 | `FinalEditActivity.showAmbientAudioMenu` | 笔记氛围音乐菜单 | `card.note.ambient` | 选音频/滑条 |
| 14 | `FinalEditActivity.showRegionHintCard` | 区域框样式卡 | `card.region_hint` | 低优先 |
| 15 | `FinalEditActivity.showOldFormCard` / `showFormulaDialog` / `showFoldDialog` / `showLinkDialog` | 旧表单/公式/折叠/跳转卡 | `card.note.form_*` | 输入型，含 IME/校验，后置 |
| 16 | `MainActivity.showHomeCoverDialog` | 首页封面/卡片菜单 | `card.home.cover` | 与首页挂件/取景相关，后置 |
| 17 | `MainActivity.showHomeCardMenu` | 首页卡片快捷面板 | `card.home.card_menu` | 同上 |
| 18 | `UiEditHost.showBallCard` | 自定义模式悬浮球卡 | `card.custom_mode.ball` | 非 Activity 页面浮层，先 NativeSlot 外壳 |

> 说明：`EditorUiKit.showColorPalette` 已走 `dialog.color_palette` 弹窗外壳（PageSpec + NativeSlot），不列为卡片；`EditorUiKit.showCard` 仍是未迁移卡片的原生基础设施。

## 操作按钮样式设置 / 卡片审计（2026-12-31）

> 范围：底部操作面板 + 笔记内联对象的样式按钮；目标=“Settings 有字段就应被渲染器读取，并能通过长按卡片调整”。本次修 S 删除线 / 阴影，其余列清单供后续单系统处理。

| 按钮 | Settings 字段 | 渲染器是否消费 | 长按卡片 | 状态 / 说明 |
|---|---|---|---|---|
| S 删除线 | `strikeWidthDp/strikePosPct/strikeColor` | ✅ 已接 `EditorRenderTheme` + `TextDecorationMath`（原硬编码） | ✅ `card.strike` | 已修（本轮） |
| 阴影 | `shadowRadiusDp/shadowDxDp/shadowDyDp/shadowColor/shadowAlpha` | ✅ 已接（原硬编码 4/2/2/0x66000000） | ✅ `card.shadow` | 已修（本轮） |
| U 下划线 | `underlineWidthDp/underlineGapDp/underlineStyle/underlineColor` | ❌ 未读 Settings；当前读取 `TextStyle` 内每段 `underlineWidthEm/OffsetEm/Color`（卡片写入） | ✅ `showUnderlineCard`（原生） | 显示/卡片可用；上述 4 个全局 Settings 是遗留死字段，待统一/清理 |
| 引用 | `quoteBarWidthDp/quoteGapDp/quoteBarColor/quoteTextAlphaPct` | ❌ `drawQuoteBars` 硬编码 3dp/8dp/accent@150；仅旧 `QuoteTextSpan` 读 `quoteTextAlphaPct` | ⚠️ `card.quote` 只调缩进，无竖条样式卡 | 待迁：先确认默认视觉再接线，避免改变现有引用条外观 |
| 分割线 | `dividerStyle/dividerStepPct/dividerChar` | ❌ 渲染器固定 1dp/accent@110；`insertDivider` 固定 78% 宽，未读 style/step | ❌ 无；长按走 fallback 还会再插入一条 | 待修：样式卡 + 长按不进插入 |
| 缩进 | `indentCount/indentHalfWidth` | ❌ `indentParagraphs()` 未读这两个 Settings | ❌ 无 | 待修（先确认是否影响输入/排版核心，勿碰选区/流） |
| 清理 | `cleanupConfirm/cleanupDefaultAction` | ❌ `showCleanupDialog` 未读 | ✅ 原生清理卡 | 低优先：Settings 是遗留默认值 |
| 折叠 | `foldLabelStyle/foldChipAlphaPct/foldAskTitle` | ❌ 渲染器固定 accent@34；折叠样式卡只改形状/填充 | ✅ 原生 `showFoldStyleCard` | 待接：折叠标签样式/底色透明度/是否弹标题 |
| 插图 | `insertImageInlineDefault/insertImageMaxDim` | ❌ 当前插入路径未读这两个 Settings | ❌ 无 | 待确认新插入流程是否还需；属媒体系统，勿与本系统混做 |

