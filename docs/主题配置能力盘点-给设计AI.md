# 拾念 · 主题配置能力盘点（给设计 AI / 未来统一主题）

> ⚠️ 本文档是 **B75 时点的能力盘点快照**；B76–B117 又新增了：UiThemeSpec（64 palette/11 色槽/形状/质感/字体/字号/笔画）、统一 ThemePack、ThemePack wallpapers fit/crop、audio(delete/ambient/click)、批量涂装 batch、TextStyle/ShapeStyle/背景图、SpriteSheet、Lottie、PageSpec 视频背景、InputField/ChoiceList、弹窗 PageSpec、UiPageSpec 多页编辑器等。最新状态以 `docs/AI交接.md`（B117）为准；让 GPT 设计主题前需按最新代码重新盘点。

> 依据：B75 当前真实代码；不是推测。设计中如果使用本文没有列出的字段，当前版本无法保证生效。

## 0. 重要前提
目前拾念**没有唯一一份统一主题 JSON**，视觉配置分布在四层：
1. `UiPack`（`ui_pack.json` / `pack.json` / `pack.zip`）：控件覆盖 + 部分 PageSpec 页面；
2. `palettes.json`：夕汀 64 套基础配色（11 语义槽 + 形状/质感 + derived）；
3. 旧 `SkinStore`（SharedPreferences `shinian_skin_overrides`）：11 色槽覆盖 + 旧组件皮肤；
4. `Settings`（SharedPreferences）：壁纸、遮罩、卡片浓度、字体、字号、笔画等应用设置，不属于 UiPack。

---

## 1. UiPack JSON

```json
{
  "formatVersion": 1,
  "name": "主题名",
  "baseThemeId": "song",
  "overrides": { "<controlId>": UiControlOverride },
  "pages": { "<pageId>": UiPageSpec }
}
```
- `baseThemeId` 目前只是元数据，不会自动切换主题。
- `pages` 目前只有 `look` 会被 `UiControlRuntime.loadPageSpec` 读取。

### UiControlOverride
| 字段 | 类型 | 作用 |
|---|---|---|
| `controlId` | string | 稳定控件 id |
| `removed` | bool | 拆掉：GONE、不命中、不占位 |
| `hidden` | bool | 仅隐藏（INVISIBLE） |
| `actionId` | string? | 只可改绑到已注册动作；未知则回退原点击 |
| `zIndex` | int | 当前只是命中优先级，不改变绘制层叠 |
| `visual` | UiVisualSpec | 外观 |
| `hit` | UiHitRegion | 真实命中区 |

### UiVisualSpec
| 字段 | 类型 | 当前行为 |
|---|---|---|
| `normalImage` | string | 图片路径（绝对或相对 filesDir）；不裁剪 |
| `pressedImage` | string | 按下态图 |
| `selectedImage` | string | selected 态图 |
| `disabledImage` | string | disabled 态图 |
| `fit` | enum | `FIT_CENTER` / `STRETCH` / `TILE` / `NINE_PATCH`（NINE_PATCH 目前按拉伸实现） |
| `alpha` | float | 0–1，乘原 alpha |
| `scaleX` / `scaleY` | float | 相对于原 View 缩放 |
| `rotationDeg` | float | 旋转角度 |
| `offsetX` / `offsetY` | float | 位移 px |
| `tintColor` | string? | `#RRGGBB` / `#AARRGGBB` 图片染色 |
| `fillColor` | string? | 纯色背景；图片存在时图片优先 |
| `visible` | bool | false→GONE |
| `effectJson` | string | 只保存，当前没有渲染解释 |

### UiHitRegion
| 字段 | 类型 | 说明 |
|---|---|---|
| `kind` | enum | `RECT` / `OVAL` / `POLYGON` / `NONE` |
| `x`,`y` | float | 相对控件原点的偏移，可负数扩大 |
| `width`,`height` | float | 0 表示沿用原控件尺寸 |
| `rotationDeg` | float | 命中区旋转 |
| `enabled` | bool | false 不命中 |
| `points` | `[[x,y],...]` | POLYGON 用，归一化 0–1；不足 3 点按矩形 |

### UiPageSpec（`pages["look"]`）
字段：`pageId, title, version, root, meta, enterMotion, transition`。

节点类型：
- `Column`: `id, children[], spacingDp, paddingDp`
- `Row`: `id, children[], spacingDp`
- `Grid`: `id, columns, children[], spacingDp`
- `Card`: `id, title, collapsible, paddingDp, children[]`
- `Section`: `id, title, collapsible, defaultOpen, children[]`
- `Tabs`: `id, defaultTab, tabs[{id,label,children[]}]`
- `Text`: `id, text, style`（title/subtitle/hint/body）
- `ActionRef`: `id, label, desc, actionId, controlId, style`（entry/button/primary/card/danger），`enabled`
- `ControlRef`: `id, controlId, label`
- `NativeSlot`: `id, slotId, kind`（原生复杂控件插槽）
- `Repeat`: `id, templateId, count, children[]`（Android 后端有 repeatCountProvider 入口）
- `Slider`: `id,label,desc,actionId,controlId,min,max,value,unit`
- `Switch`: `id,label,desc,actionId,controlId,checked`
- `SearchField`: `id,hint,actionId,controlId`
- `Condition`: `id,actionId,whenSelected,children[]`（仅构建时判断）
- `Stack` / `Free`: `id,children[]`
- `Spacer`: `heightDp`
- `Divider`: `id`
- `Unknown`: 未知类型占位并报校验问题

### 动效/转场
`UiMotionSpec`：`type`（fade/slideUp/slideDown/scale/fadeScale/rotate/spring/none）、`durationMs`、`delayMs`、`easing`（linear/easeInCubic/easeOutCubic/easeInOutCubic/easeOutBack/spring）、`fromAlpha/toAlpha`、`fromScale/toScale`、`fromX/toX`、`fromY/toY`、`fromRotation/toRotation`、`damping`、`stiffness`。
- 当前只播放 PageSpec 的 `enterMotion`（及首页启动淡入）；`damping/stiffness` 还没有真实弹簧物理。

`UiTransitionSpec`：`type`（none/fade/zoom/sharedElement/camera）、`durationMs`、`easing`、`sourceControlId`、`targetControlId`、`motion`。
- 已能解析/校验，**还没有路由转场编排器**。

---

## 2. palettes.json（64 套基础配色）
字段：`id,name,section,sectionLabel,isDark,group,colors,shape,effects,derived,alphaClean`。

示例（真实数值）：
```json
{
  "id": "song",
  "name": "宋代美学 · 天水碧",
  "group": "chinese",
  "isDark": false,
  "section": "chineseLight",
  "sectionLabel": "中国传统色 · 早期两套",
  "colors": {
    "bg": "#D6ECF0", "card": "#FFFFFF", "accent": "#5AA4AE",
    "text": "#33454F", "subText": "#758A99",
    "panelBg": "#FFFFFF", "panelText": "#33454F", "panelSub": "#758A99",
    "barBg": "#F0C239", "barText": "#33454F", "cardStroke": "#9FBFBF"
  },
  "shape": { "cardRadius": 8, "btnRadius": 8 },
  "effects": { "elev": 0, "solidBtn": true },
  "alphaClean": true,
  "derived": { "gen": "#86CBD5", "ball": "#B4DFE4", "genText": "#FFFFFF" }
}
```
- 11 色槽/形状/质感/derived 均已解析。
- `shape/effects` 当前只有新 PageSpec 渲染器（Card 圆角/阴影、按钮圆角、主按钮实心/描边）实际消费；旧页面仍有大量硬编码。
- `derived` 已保存，渲染层暂未消费。

---

## 3. 旧 SkinStore JSON
```json
{
  "colors": { "accent": "#RRGGBB" },
  "shapes": { "key": 0.0 },
  "effects": { "key": "true" },
  "components": {
    "editor.tool.bold": {
      "normalImage": "", "pressedImage": "", "selectedImage": "",
      "tintColor": "#AARRGGBB", "pressEffect": ""
    }
  }
}
```
- ThemeMix 的 11 色槽覆盖仍写这里；旧 EditorUiKit 等会读 colors；
- 新 PageSpec 的 `UiThemeTokens` 目前直接读所选 palette，**还没合并 SkinStore 颜色覆盖**；
- `shapes/effects` 没有完整 UI 编辑链路；
- 旧 components 有一次性迁移到 UiPack。

---

## 4. 当前能控制的 UI
- 首页：`home.search / home.appearance / home.tidy / home.new_folder / home.new_search_folder`；Surface：`home.surface.base / home.surface.page / home.card.surface`
- 笔记：`note.appearance / note.canvas / note.undo / note.redo / note.surface.paper / editor.tool.*`（28 个）
- 设置页：`look.entry.*`、`look.*` 自动发现控件；`pages.look` 可改设置页主体结构（顶部标题/搜索是宿主固定 chrome）
- 实验室：`lab.entry.0..5`
- 自定义主题页：`custom.entry.*`
- 访问过的页面自动发现 clickable TextView/ImageView/SeekBar/CompoundButton → `page.auto.*`
- 每个已登记控件可改：图片/四状态/颜色底/染色、alpha/scale/rotation/offset、拆掉/隐藏、命中区、改绑已注册动作、命中优先级

---

## 5. 当前不能靠主题 JSON 做到的
1. 字体族、字号、字重、行高、字距、对齐（PageSpec 文本只有固定样式；笔记字体/字号是 Settings 全局设置）
2. 每控件文字颜色（UiVisualSpec 无 textColor）
3. 每控件边框/描边/圆角/阴影（只有 palette 全局 cardRadius/btnRadius/elev/solidBtn 在 PageSpec 少量使用）
4. 每控件内边距/外边距/宽高/锚点/约束/自由定位（只有 offset/scale 和有限布局节点）
5. 视觉绘制层叠顺序（zIndex 仅命中优先级）
6. 渐变、模糊、玻璃、背景滤镜、图标字体/图标包
7. effectJson 实际渲染
8. UiPack.pages 全页面生效（目前只读取 look；实验室/自定义主题页 spec 仍写死在代码）
9. 弹窗内部控件登记/主题化
10. 新功能动作/脚本（只能改绑已有 actionId；`baseThemeId` 只存不用）
11. 完整转场/镜头/共享元素编排
12. Condition 实时刷新、Tabs/Section 状态持久化、SearchField/Switch/Slider theme token 定制、Repeat 实际动态列表接入
13. 64 palette/新 token 与旧 SkinStore 的完全合流
14. 壁纸/遮罩/卡片浓度/字体等 Settings 项进入 UiPack

---

## 6. 可用完整示例
```json
{
  "formatVersion": 1,
  "name": "拾念示例主题包",
  "baseThemeId": "song",
  "overrides": {
    "home.search": {
      "controlId": "home.search",
      "removed": false,
      "hidden": false,
      "actionId": "home.search",
      "zIndex": 0,
      "visual": {
        "normalImage": "ui_assets/home_search.png",
        "pressedImage": "", "selectedImage": "", "disabledImage": "",
        "fit": "FIT_CENTER", "alpha": 1.0,
        "scaleX": 1.0, "scaleY": 1.0, "rotationDeg": 0.0,
        "offsetX": 0.0, "offsetY": 0.0,
        "tintColor": "", "fillColor": "",
        "visible": true, "effectJson": ""
      },
      "hit": {
        "kind": "RECT", "x": 0, "y": 0, "width": 0, "height": 0,
        "rotationDeg": 0.0, "enabled": true, "points": []
      }
    },
    "note.surface.paper": {
      "controlId": "note.surface.paper",
      "removed": false, "hidden": false,
      "visual": {
        "normalImage": "", "fit": "FIT_CENTER", "alpha": 1.0,
        "scaleX": 1.0, "scaleY": 1.0, "rotationDeg": 0.0,
        "offsetX": 0.0, "offsetY": 0.0, "fillColor": "#F7F3E8",
        "visible": true, "effectJson": ""
      },
      "hit": { "kind": "NONE", "x": 0, "y": 0, "width": 0, "height": 0, "rotationDeg": 0.0, "enabled": false, "points": [] }
    }
  },
  "pages": {
    "look": {
      "pageId": "look", "title": "外观", "version": 1,
      "meta": { "hostChrome": "look.topbar,look.search" },
      "enterMotion": { "type": "fadeScale", "durationMs": 200, "delayMs": 0, "easing": "easeOutCubic" },
      "root": {
        "type": "Column", "spacingDp": 8.0, "paddingDp": 0.0,
        "children": [
          { "type": "Text", "text": "外观", "style": "title" },
          {
            "type": "Section", "title": "主题与样式", "collapsible": true, "defaultOpen": true,
            "children": [
              { "type": "ActionRef", "label": "主题与 UI", "desc": "", "actionId": "look.theme_mix", "controlId": "look.entry.theme", "style": "entry", "enabled": true },
              { "type": "Slider", "label": "笔记默认字号", "actionId": "look.note_font_size", "controlId": "look.entry.fontsize", "min": 12, "max": 24, "value": 15, "unit": "sp", "desc": "只影响正文默认大小" }
            ]
          }
        ]
      }
    }
  }
}
```

## 7. 给设计 AI 的建议
- 当前不是 CSS 式完整主题系统；不要设计不存在的 fontFamily/fontSize/fontWeight/border/shadow/per-control radius/自由宽高坐标字段。
- 如果只设计配色：输出 64 palette id 选择或 11 色槽覆盖（注意新旧主题层尚未合流）。
- 如果设计控件主题：输出 `UiPack.overrides`（基于真实 controlId，最好先看 C 入口导出的 catalog）+ 需要时输出 `pages.look`。
- 先做一个可验证的 pack.json/页面树，不要一次假定全能。
