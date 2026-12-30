# 弹窗 PageSpec 迁移清单（现行摘要）

> 状态：现行摘要｜逐条旧盘点（B113–B120）已归档到 `docs/archive/2026-12-31-弹窗PageSpec迁移清单-旧.md`；能力事实以 `docs/00-当前事实.md` 为准。

## 当前状态

- 全 App 非 Toast 弹窗/浮层站点已接入统一 `UiDialogControls.attach/attachPopup`（只加接入，不改业务布局）；统计与逐条清单见归档旧稿。
- 已迁移为 PageSpec 弹窗：`dialog.reset`、`dialog.ai_provider`、`dialog.ai_profile_delete`、`dialog.ai_profile_new`、`dialog.ai_provider_form`、`dialog.ai_chat`、`dialog.look.*`、`dialog.home.*`、`dialog.folder.*`、`dialog.log.*`、`dialog.theme_mix.color`、`dialog.custom_style.bh_color`、`dialog.color_palette`、`dialog.ui_import_preview`、`dialog.ui_visual`、`dialog.ui_hit`、`dialog.ui_guide`、`dialog.ui_pagespec_json` 等（共 51 个；`UiPageSpecDialog` 会读 `UiPack.pages[pageId]` 覆盖；旧 `NativeSlot("body")` 时保留原生兜底）。
- 仍保留原生（6 类，原因固定）：全屏媒体手势（`MediaFullscreenDialog`）、非模态 Scope 浮层（`ScopeEditSession` 两个 PopupWindow）、非 Activity 兜底（`EditorPanelController.showParamDialog` 兜底 AlertDialog）、启动期数据库致命弹窗（`dialog.home.db_failed`，不可取消）、`EditorUiKit.showCard` 基础设施、`showCard` 聚合。
- 颜色面板：`dialog.color_palette` 是 PageSpec 外壳 + NativeSlot 色板，暂未拆成纯 PageSpec 节点。
- 通用弹窗组件：`PageSpecDialogs.shellDialog/nativeDialog/confirmWithExtra`；`DialogPageSpecs.confirm/choice/input`。设置页三个参数弹窗正文（`dialog.look.home_ambient/audio_link/pan_speed`）已改为 PageSpec 节点，旧 `NativeSlot("body")` 覆盖走原生兜底。
