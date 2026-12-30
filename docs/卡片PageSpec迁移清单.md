# 拾念 · 参数卡 PageSpec 迁移清单（2026-12-30）

> 状态：现行清单｜参数卡 PageSpec 契约与已迁/待迁列表；能力事实以 `docs/00-当前事实.md` 为准。

## 契约（#11 最小统一卡片宿主）

- 卡片 = 与页面/弹窗同一份 `UiPageSpec`：页面 id 约定 `card.<id>`，存放在 `UiPack.pages["card.<id>"]`（AI 可整卡改层级/文案/样式）。
- 卡片内控件用稳定 `controlId`（`card.<id>.*`）与 `actionId`；`UiPack.overrides["card.<id>.*"]` 可改外观（`shapeStyle`/`textStyle`/图片/可见性）、`removed`/`hidden`、命中区 `hit`。
- 动态初值与勾选态由 `UiActionState.value` / `.checked` / `.label` 提供，不写死在 PageSpec JSON；Slider/Switch 渲染时优先用动作状态，没有时回退节点里的 `value`/`checked`。
- 默认规格与契约在纯 JVM `core/ui/UiCardSpecs.kt`；Android 宿主是 `ui/UiCardHost.kt`（居中 PopupWindow + ScrollView + `UiPageSpecRenderer` + `UiControlApplier` + `UiHitOverlay`）。
- 旧卡继续走 `editor/ui/EditorUiKit.showCard(content)` 原生实现，不要求一次迁完；迁移时把业务状态/回调改成 `UiActionRegistry` 动作即可。
- 页面结构编辑器已能切到 `card.paper` / `card.font_size` 预览与保存（`UiPageSpecEditorActivity`）。

## 已迁移样板（2 个）

| pageId | 原实现 | 说明 |
|---|---|---|
| `card.paper` | `EditorPanelController.showPaperCard` | 当前高度/默认高度两个 Slider + 纸底色/设为默认/去纸底/取消/应用；原持久化默认参数与 `Settings.paperColor` 行为不变 |
| `card.font_size` | `EditorPanelController.showFontSizeCard` | 当前/默认字号 Slider + 6 个预设档位 + 取消/恢复初始/设为默认/应用到选中；`Settings.defaultTextFontScale` 持久状态机不变 |

## 其余卡片迁移清单（按建议顺序）

| # | 位置 · 方法 | 卡片 | 建议 pageId | 备注 |
|---|---|---|---|---|
| 1 | `EditorPanelController.showSliderCard` | 通用滑条参数卡（B/I/透明/引用/段距/A-/A+） | `card.slider.<toolId>` | 结构同纸底/字号，可直接复用 `UiCardHost`；默认值持久化回调保留 |
| 2 | `EditorPanelController.showUnderlineCard` | 下划线参数卡 | `card.underline` | 颜色走 `dialog.color_palette`，滑条用 Slider |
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
