# 拾念 · 主题配置能力盘点（给设计 AI / 统一主题包）

> 状态：现行说明（B156 口径）｜机械事实以 docs/00-当前事实.md 为准；字段清单以自动区为准。

> 版本口径：**B156 / 2.7.19 / versionCode 321（2026-12-30）**。本文基于当前真实代码；B75 旧快照已过时。3D/∞ 的接口与边界另见 `docs/3D架构决策-JVM核心与原生渲染.md`。
> 设计主题/布局前请先看本文件 + `docs/AI交接.md` + `UiPackGuide` 导出的目录；不要写当前不存在的字段。

## 0. 现在的统一层（先懂这个）
拾念目前**不是一个 CSS 式完整主题系统**，但已经有统一入口 **UiPack / ThemePack**：
- 一个 `pack.json` / `pack.zip` 可同时携带：控件覆盖 `overrides`、页面层级 `pages`、主题 `theme`、壁纸 `wallpapers`、音频 `audio`、批量涂装 `batch`、以及 zip 里的图片/动图/精灵/Lottie/视频/音频资产。
- 导入前会显示预览，可分别勾选/应用：主题、壁纸、音频；模板导入会与现有 UiPack 合并，不再整包覆盖。
- 路线 C 全页面 AI 数据包（B177）：UI 编辑器 → C 一键导出 `ui_all_pages_ai_pack.zip`，一次包含所有页面（`catalog_all.json` + `guide.md` + `palettes.json` + 当前整套 `manifest.json` + 全部引用素材）；导入走整包 ZIP/JSON 预览。逐页 catalog 仅保留作备用。
- Android 内部仍保留旧 `SkinStore`（SharedPreferences）兼容层；`UiThemeAdapter` 会把 64 配色 + SkinStore 覆盖合流成 `UiThemeTokens` 给渲染层。`Settings` 里仍有字体/字号/笔画/壁纸等应用级设置。
- `palettes.json`（64 套夕汀配色）仍是基础配色库：11 个语义色槽 + `shape`（cardRadius/btnRadius）+ `effects`（elev/solidBtn）+ 26 套浅色传统 `derived`（gen/ball/genText）；`derived` 目前保存但渲染层暂未消费。

## 0.1 B137–B156 新增与状态（设计前先看）
- `effectJson` → `core/ui/UiEffectSpec.kt`：alpha/elevationDp/textColor/文字阴影/文字发光；Android `UiControlApplier` 映射 TextView shadow 并恢复基线。
- 2D 转场：`core/ui/UiTransitionPlan.kt`（`UiTransitionPlanner`）+ `ui/UiTransitionPlayer.kt` + `UiPageSpecTransition`，已接 `UiPageSpecRenderer.page.transition`；仅页内覆盖层，无跨 Activity/3D camera。
- 3D/∞ 纯 JVM：`SceneRenderer`/`SceneFrame3D`/`SceneFrameBuilder3D`/`SceneRendererDriver3D`、`Quat`/`InfinityField`/`InfinityMotionSpec`/`InfinityScene`、`InfinitySceneRenderer`（GLES3 后端草稿）、`TextTextureService`/`InkOverlayService`（文字/笔迹纹理即时层）；详见 `docs/3D架构决策-JVM核心与原生渲染.md`。
- PageSpec 编辑器：任意层嵌套 Tabs 深层编辑；控件目录/存储已从 UiControlRuntime 拆到 `UiControlCatalog/UiControlCatalogStore/UiPackStore`。
- 主题能力文档本身管 2D/主题；3D 渲染与盒子写画边界以 3D 决策文档为准。

## 1. UiPack JSON（B136 实际字段）

```json
{
  "formatVersion": 1,
  "name": "主题名",
  "baseThemeId": "song",
  "overrides": { "<controlId>": { /* UiControlOverride */ } },
  "pages": { "<pageId>": { /* UiPageSpec */ } },
  "theme": { /* UiThemeSpec */ },
  "wallpapers": { "home": { /* UiWallpaperSpec */ } },
  "audio": { "delete": "ui_assets/delete.mp3", "ambient": "...", "click": "..." },
  "batch": [ { /* UiBatchRule */ } ]
}
```
注意：
- `baseThemeId` 仍是元数据/兼容入口；真正切换配色用 `theme.paletteId` + `theme.colors`（`UiThemePackBridge.applyTheme` 会写 SkinStore/字体等）。
- `pages` 当前读取：
  - `look`、`lab`、`custom_home`、`theme_mix`：默认 PageSpec + `UiPack.pages[page]` 覆盖（B131/B133 结构编辑器可改深层节点与 Tabs）；
  - `card.paper`、`card.font_size`、`card.bold`、`card.italic`、`card.alpha`、`card.quote`、`card.para_gap`、`card.strike`、`card.shadow`：参数卡 PageSpec（`UiCardSpecs`/`UiCardHost`），可整卡重排与按 `card.*` 控件写 overrides；
  - `dialog.look.home_ambient`、`dialog.look.audio_link`、`dialog.look.pan_speed`：设置页参数弹窗正文已改为 PageSpec 节点（旧 `NativeSlot body` 覆盖仍走原生兜底）；
  - `home`：首页安全切片（底部 search/fab、页面标签栏、顶栏、搜索层）可覆盖；CanvasView/卡片/视频/拖拽仍原生；
  - `dialog.*`：`UiPageSpecDialog` 会读 `pages[pageId]` 覆盖该 PageSpec 弹窗（51 个弹窗已迁，6 个结构特殊保留原生）；
  - 笔记正文编辑器、无限画布、首页动态卡片画布尚未整页 PageSpec 化。

## 2. 控件覆盖 `overrides`
### UiControlOverride
| 字段 | 作用 |
|---|---|
| `controlId` | 稳定控件 id（catalog 可导出） |
| `removed` | 拆掉：GONE、不命中、不占位 |
| `hidden` | 仅隐藏（INVISIBLE） |
| `actionId` | 改绑已注册动作；未知回退原点击 |
| `zIndex` | 当前仅命中优先级，不改绘制层叠 |
| `visual` | `UiVisualSpec` |
| `hit` | `UiHitRegion` 真实命中区（与视觉分离） |

### UiVisualSpec（当前实际）
- 图片：`normalImage / pressedImage / selectedImage / disabledImage`；任意本地图不裁剪；`fit` = FIT_CENTER / STRETCH / TILE / NINE_PATCH。
- 变换/颜色：`alpha`、`scaleX/scaleY`、`rotationDeg`、`offsetX/offsetY`、`tintColor`、`fillColor`、`visible`。
- 样式：`textStyle`（UiTextStyle）、`shapeStyle`（UiShapeStyle）、`backgroundOnly`（图只做背景，保留原文字/图标）。
- 动画/动图：`spriteSheet`、`lottie`；普通图片路径可自动识别 GIF / 动态 WebP / APNG（`UiImageFormat` + `UiAnimatedAssetDrawable`，保留 fit/tint/四状态）。
- `effectJson`：`UiEffectSpec` 已支持 alpha/elevationDp/textColor/文字阴影（textShadowColor/RadiusDp/Dx/Dy）/文字发光（glowColor/glowRadiusDp），Android 映射 TextView.setShadowLayer；还不是完整滤镜/背景模糊/任意着色器特效系统。
- 已登记控件可改四状态/命中/拆隐藏；旧页面仍有一些硬编码视觉。

### UiHitRegion
`kind`（RECT / OVAL / POLYGON / NONE）、`x/y/width/height`、`rotationDeg`、`enabled`、`points`（归一化 0–1，多边形至少 3 点）。命中覆盖层支持 scale/rotation 逆变换；zIndex 只影响命中优先级。

## 3. 声明式样式
### UiTextStyle（已可用）
`fontFamily`（拾念暂用字体 id：serif/sans/wenkai/xingshu/xiaowei/smiley/mono）、`fontSizeSp`、`fontWeight`（100–900，粗略映射）、`italic`、`skewXDeg`、`textColor`、`letterSpacing`（em）、`lineSpacingMult`、`lineSpacingAddDp`、`gravity`（left/center/right）、`maxLines`、`ellipsize`。

### UiShapeStyle（已可用）
`fillColor`、`imagePath`、`imageFit`（含动图/静态图）、`gradientStartColor/EndColor` + `gradientAngleDeg`、`cornerRadiusDp` 或 `cornerRadiiDp[4]`、`strokeColor/strokeWidthDp`、`elevationDp`、`paddingDp` / `paddingHorizontalDp` / `paddingVerticalDp`、`alpha`、`visible`。

### 字体/排版扩展（B126–B136）
- 字符级 `GlyphAdjust`：左右字间距（视觉位置，不参与换行）、左右/上下偏移（不改行高）、`pitchDeg`（立体俯仰 ±60°）、`rotationDeg`（平面内旋转 ±180°）、`hangToPrevLine`。
- 默认间距按 8 类字符独立：大写/小写/汉字/数字/中文标点/英文标点/空白/其他；优先级 单字 span > 类别默认 > 旧全局默认。
- 标点回行：`PunctuationRules`，全局默认开，闭合标点行首可回挂上一行（仅内容区右缘；紧邻媒体/对象不挂）；行首标点退格手动回挂并进撤销。
- 编辑器底部工具包含「字距」「回行」等；这些是笔记正文排版能力，不是 PageSpec 节点样式。

## 4. UiPageSpec 节点（当前实际）
页面字段：`pageId,title,version,root,meta,enterMotion,transition`。

节点：
- 布局/容器：`Column(id,children,spacingDp,paddingDp)`、`Row`、`Grid(columns)`、`Card(title,collapsible,paddingDp)`、`Section(title,collapsible,defaultOpen)`、`Tabs(defaultTab,tabs[{id,label,children}])`、`Stack`、`Free`、`Styled(id,shapeStyle,weight,widthDp,heightDp,xDp,yDp,anchorX,anchorY,videoPath,videoLoop,videoMuted,spriteSheet,lottie,children)`。
- 内容/交互：`Text(style,textStyle,controlId?)`、`Slider(min,max,value,unit,actionId,controlId,valueScale?,valueDecimals?)`、`Switch(checked)`、`SearchField`、`InputField(label,value,hint,singleLine,actionId,controlId)`、`ChoiceList(items,selectedIndex,actionId)`、`ActionRef(label,style,enabled,textStyle,actionId,controlId)`（style 新增 `pill` 气泡胶囊 / `dangerEntry` 红色文字入口）、`ControlRef`、`Condition`、`NativeSlot(slotId,kind)`、`Repeat(templateId,count)`、`Spacer`、`Divider`。`Styled` 也可带 `controlId`；`Text`/`Styled` 有 `controlId` 时可被 `UiPack.overrides` 改样式/隐藏/命中。`Slider` 的 `valueScale`/`valueDecimals` 只影响显示（存储/动作仍是整数，例如加粗 28 显示 0.28）。

已实现渲染能力：
- `UiPageSpecRenderer` Android 2D 后端：全部节点、NativeSlot 注入、视频背景（TextureView+MediaPlayer）、SpriteSheet、Lottie、锚点、ActionRef selected 同步；
- 弹窗 PageSpec：`DialogPageSpecs` + `PageSpecDialogs` + `UiPageSpecDialog`，支持确认/单选/输入/滑条/三按钮/外壳 + NativeSlot；
- PageSpec 结构编辑器：顶层/Column 深层节点递归展开、重排、删除；Tabs 标签页展开、标签页内节点深层编辑、标签页改名/新增/移动/删除（至少保留 1 个）；JSON/校验/预览/恢复。

## 5. 主题、壁纸、音频、批量
### UiThemeSpec（theme）
`paletteId`、`colors`（11 槽覆盖）、`shapes`（cardRadius/btnRadius 等）、`effects`（elev/solidBtn 等）、`fontFamily`、`noteFontSizeSp`、`bodyStrokePct`、`audioBar`（音频条配色：`{bg,border,play,text,progress}`，每项可写 `accent`/`paper`/`text` 或 `#RRGGBB`/`#AARRGGBB`；缺省与旧视觉一致）。
- 支持 64 套夕汀 palette + 色槽覆盖；导出 ThemePack 会自动携带当前主题/壁纸/音频。音频条配色也随 theme.audioBar 导出/导入；在「外观→主题混搭→配色」的「音频条配色」可逐槽调（强调色/纸张/文字/显式色）。
- 当前消费边界：新 PageSpec 渲染器消费部分 shape/effects；旧页面仍有硬编码；`derived` 未消费；旧 SkinStore 色槽/新 UiThemeSpec 通过 `UiThemeAdapter` 合流 token。

### UiWallpaperSpec（wallpapers）
`path`、`fit`（COVER / CONTAIN / STRETCH / TILE）、`crop[4]` 归一化裁剪、`focalX/focalY`；key 支持 `home/settings/panel`。`UiThemeWallpapers` 按屏幕比例预处理并应用。

### audio
`delete`（删除燃烧音效）、`ambient`（当前首页氛围音乐）、`click`（通用点击音效）。`UiClickSound` 只用于命中层/PageSpec ActionRef 等有限路径，旧按钮未全挂。

### batch
`UiBatchRule`：按规则把图片/底色批量涂到匹配控件（生成临时 override，显式 override 优先）；支持 fit/tint/fill/alpha/backgroundOnly；有 entry 在编辑器中管理。

## 6. 动效/转场（当前真实边界）
- `UiMotionSpec`：fade/slideUp/slideDown/scale/fadeScale/rotate/spring/none，duration/delay/easing/from-to 等；`UiMotionPlayer` 会播放 PageSpec `enterMotion` 和首页启动淡入；`spring` 不是真实弹簧物理。
- `UiTransitionSpec`：`type(none/fade/zoom/sharedElement/camera)`、时长、缓动、source/target、motion；B140 已有 2D `UiTransitionPlanner/UiTransitionPlayer`（fade/zoom/sharedElement，duration 0..3000、未知 easing 回退 easeOutCubic、camera/未知回退 fade、sharedElement 缺矩形回退；页面内覆盖层播放；无跨 Activity；3D camera 不碰）；3D/跨 Activity 转场仍未接。

## 7. 当前明确做不到 / 边界
1. `effectJson` 已有 alpha/elevation/textColor/文字阴影/文字发光；仍无完整背景模糊/玻璃/滤镜/任意着色器。
2. `transition` 已有 2D fade/zoom/sharedElement 页内覆盖层；无跨 Activity、无 3D camera 转场。
3. `zIndex` 仅命中优先级，不改绘制层叠。
4. `derived` 色（gen/ball/genText）保存但未用于渲染。
5. 笔记正文编辑器、首页动态卡片 CanvasView、无限画布仍有大量原生代码；笔记主体未整页 PageSpec 化，首页只接了 chrome 切片。
6. 51 个弹窗已 PageSpec 化；6 个保留原生（全屏媒体手势、Scope 弹窗浮层、非 Activity 兜底、数据库致命弹窗、showCard 基础设施、showCard 聚合）。
7. 颜色面板/AI 表单/聊天多使用 PageSpec 外壳 + NativeSlot；内部仍是原生控件。
8. 旧按钮点击音效未全挂；视频按钮皮肤未覆盖所有旧控件；表格按用户安排暂不做。
9. `UiPack.pages` 只对已列出的页面/弹窗生效；不存在“任意页面全字段都能靠 JSON 改”的现状。

## 7.1 设置页背景控件与示例包（2026-12-30）

- `look.settings_bg` 已拆为 PageSpec 节点：`look.settings_bg.title` / `.follow`（Switch）/ `.custom`（Switch）/ `.choose`（ActionRef pill）/ `.status` / `.clear`（dangerEntry）/ `.panel_title` / `.panel_choose` / `.panel_clear` / `.surface`（外层 Styled 分组）。
- 可用 `UiPack.overrides` 改这些 controlId 的 `visual.shapeStyle`、`visual.textStyle`、`visible`/`hidden`/`removed` 和 `hit`；`Text`/`Styled` 节点写 `controlId` 后同样可覆盖。示例：`docs/examples/ui-pack-settings-bg.json`。
- 验证路径：在“主题与 UI / 编辑器 → B 包导入导出”导出 `pack.json` → 用文本改 `overrides` → 用“导入 pack.json”导回 → 返回外观页即生效；纯 JVM 回归在 `core/ui/UiUiFreedomTest`。

## 8. 给设计 AI 的输出建议
- 配色：输出 `theme.paletteId` 或 `theme.colors` 11 槽覆盖；需要新系统色时先确认 token 是否消费。
- 控件主题：基于真实 `controlId` 输出 `overrides`；要批量换图/底色可给 `batch`。
- 页面布局：只对已 PageSpec 化的页面（look/lab/custom_home/theme_mix/home chrome/已迁弹窗）输出 `pages`；不要假设能改笔记正文或无限画布内部。
- 壁纸/音频：用 `wallpapers`（fit/crop/focal）与 `audio` 字段；文件放 zip 的 `wallpapers/`、`audio/`。
- 样式：文字可写 `textStyle`，外形可写 `shapeStyle`，动图/精灵/Lottie 走对应字段；不要写不存在的 `boxShadow`、`blur`、`filter`、`zIndex drawing` 等。
- 先做可导入的 `pack.json`/`pack.zip` 小样，在拾念“主题与 UI / 编辑器”里预览，再扩展；确保 `controlId`/`pageId` 来自真实 catalog。
