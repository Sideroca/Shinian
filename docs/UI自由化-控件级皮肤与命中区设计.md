# 拾念 · UI 自由化设计（控件级皮肤 / 自由命中区 / 批量 UiPack）

> 状态：设计稿（B59 起题，B60–B117 已实现大部分）；当前代码与进度以 `docs/AI交接.md`（B117）为准。

> 状态：设计稿（B59 之后），先定模型与路线，再分批写实现；不要求重新打包即可完成“换皮/改布局/改判定区/拆控件/加控件”等运行时修改。
> 目标关键词：**Free world、橡皮泥、视觉与判定不等对映射、任意形状、无取景框、批量修改、AI 可写参数、少做必被删除的东西**。

## 1. 目标与边界

### 1.1 要做的
- 任意按钮/控件可以按稳定 `controlId` 单独改：
  - 图片皮肤（任意透明 PNG/WebP/GIF，不裁剪、不强制套框）；
  - 颜色、透明度、缩放、旋转、偏移、层叠顺序；
  - 按下/选中/禁用等状态图；
  - **独立于外观的真实判定区**（可见 8dp，可点 120dp；也可反过来）；
  - 移除/隐藏/重新绑定动作（从动作库重新摆一个控件）；
  - 自由位置与尺寸（与现有 `UiEdit` 能力合并）。
- 100 个按钮可以有 100 种形状、颜色、风格、位置、命中区。
- 批量修改：模板图 / ZIP+manifest / AI 生成主题包，三种入口汇合到同一个 `UiPack`。
- 运行时完成上述修改不重打包 APK；AI 助手可通过本地 UI API/工具写参数。

### 1.2 不做的（或后置）
- 不在运行时执行任意 Kotlin/Java 代码（APK 签名、安全与稳定性不允许）；新增“功能逻辑/新动作”仍需新版本。
- 不做自动抠图/自动识别人手任意画风的按钮（可后续做可选辅助）；主路线靠模板/清单/规则标签。
- 不一次性删掉旧 UI/旧 `UiEdit`；用旁路层增量接入，旧代码按页面逐步迁移；不继续在即将删除的结构上加新功能。
- 不把屏幕像素写进持久化数据：配置用控件相对/本地坐标与稳定 ID。

## 2. 现状盘点（B59）

| 模块 | 现有能力 | 缺口 |
|---|---|---|
| `editor/ui/SkinStore.kt` | 语义色槽覆盖、组件皮肤数据 `ComponentSkin(normalImage/pressedImage/selectedImage/tintColor/pressEffect)`，JSON 存 `shinian_skin_overrides` | 没有命中区/位置/缩放/旋转/fit 模式；`tintColor` 只存不改色；没有全 App 注册表；`shinian_skin_overrides` 只是单文件 JSON，和 "UiPack" 的关系和资源管理还没统一 |
| `ThemeMixActivity` | 只覆盖 `editor.tool.*` 底部 28 个工具按钮；只能传 `normalImage` | 不是所有按钮；未接按下/选中/禁用；图片当 `BitmapDrawable` 背景铺满矩形会拉伸/变形；没有批量导入 |
| `UiEdit.kt` / `UiEditHost.kt` / `ScopeEditSession.kt` | 按视图 id 或 `ui_edit_key` 做 `translationX/Y`、scale、rotation、alpha、文字、文字颜色、隐藏等；有自定义模式悬浮球与 JSON 导出 | 靠路径/局部 key，不稳定；无命中区；无控件注册表；不是所有页面 `applyUiEdits`；没有“移除/重加控件/重绑动作” |
| 新起步 `core/ui/UiControlModel.kt` | 纯 JVM 数据模型：`UiHitRegion`（RECT/OVAL/POLYGON/NONE，支持旋转/局部归一化点）、`UiVisualSpec`、`UiControlDescriptor`、`UiControlOverride`、`UiPack`、`UiControlHitTest` | 还没接 Android View、注册表存储、渲染层、导入器、编辑器 |

结论：基础数据格式够用，但缺统一 `UiControlRegistry` 与旁路命中/渲染层；不需要把现有 Activity/排版/媒体推倒重来。

## 3. 核心数据模型

### 3.1 ControlDescriptor（全局登记，随版本发布）
```text
controlId     稳定唯一，如 home.search / editor.tool.bold / note.top.undo
displayName   中文名，给用户与 AI 看，如 “搜索”“加粗”“撤销”
shortCode     批量图短码，如 A01 / B12（推荐 字母+两位数字；纯 1–0 只有 10 个不够 100 个按钮）
page          所属页面/容器，如 home / note / panel
actionId      默认绑定的动作，如 home.enterSearch
defaultVisual 默认外观
defaultHit    默认命中区
removable     是否允许用户移除/隐藏
```
- 控件创建时用统一工厂/`tag` 写入 `controlId`；旧页面逐步补 tag。
- 动作（action）与控件解耦：可换外观、换位置、换动作、拆掉再放回来。

### 3.2 ControlOverride（用户覆盖，存 UiPack/用户配置）
```text
controlId
removed       拆掉：不绘制、不命中、不占布局（可在编辑模式显示幽灵轮廓）
hidden        仅隐藏
actionId?     改绑动作
zIndex        层叠顺序
visual        图片/状态/alpha/scale/rotate/offset/tint/fit/effectJson/visible
hit           enabled / kind / x,y,width,height / rotationDeg / points
```
- **拆除**不是删除代码，而是覆盖里的 `removed=true` + 命中禁用；恢复即删除覆盖。
- 极端需求（视觉 1px）也能由 `scale/visual` 支持，但建议 `removed` 作为语义，不会误触。

### 3.3 Visual 与 Hit 分离（不等对映射）
- `UiVisualSpec`：任意原图 + `FIT_CENTER/STRETCH/TILE/NINE_PATCH`，不裁剪；
- `UiHitRegion`：中心/宽高/旋转/形状（矩形/椭圆/多边形/无）；以后可扩透明遮罩 alpha 阈值；
- 例：小星星图标 + 120×120 命中区；大背景图只有小圈能点；
- 命中算法在 `UiControlHitTest.pick`：过滤 removed/hidden/disabled，按 `zIndex` 高到低+登记顺序，返回第一个 `contains(x,y)` 的控件。

### 3.4 UiPack（运行时批量包）
```json
{
  "formatVersion": 1,
  "name": "梵高主题",
  "baseThemeId": "van-gogh",
  "overrides": {
    "A01": {
      "controlId": "home.search",
      "visual": { "normalImage": "images/A01.png", "fit": "FIT_CENTER", "effectJson": "{\"glow\":2}" },
      "hit": { "kind": "RECT", "x": 0, "y": 0, "width": 120, "height": 60, "rotationDeg": 0, "enabled": true }
    }
  }
}
```
- 图片资产建议放同一目录/ZIP；路径相对包根；原图保存不裁剪；
- 可导出/导入/备份/多套并存选择；`effectJson` 是**声明式特效参数**（描边/发光/阴影/动画参数等由渲染层解释），不是任意代码。

## 4. 渲染与命中架构：旁路层，不做全面重构

### 4.1 为什么不用全量重写
- 现有 Activity 大量 Kotlin 手写控件；全改成声明式工厂工程量大、易伤现有功能。
- 采用**旁路叠加**：
  1. `UiControlRegistry`（core/ui 数据 + SharedPreferences/SQLite）；
  2. `UiHitRouter`：Activity 根布局/装饰视图 `dispatchTouchEvent` 先看 `UiControlHitTest`（只对存在 override 的控件启用；默认没有 override 时完全走原路径）；
  3. 命中到自定义区 → 直接把触摸转成对应 `controlId` 的动作（调用与人类按钮相同的动作层，不模拟点击屏幕坐标）；
  4. 未命中 → 交给原 Android View 树；为了不让原按钮抢触摸，被 `removed`/有自定义命中覆盖的原 View 设置 `visibility`/transparent overlay 或命中转交；
  5. 页面里被 `removed` 的 View 在 addView 时跳过（工厂 apply 时直接 GONE/不添加）；如果能统一到控件工厂，更干净。
- 只为有 override 的控件增加少量包一层 `ControlBox`/tag；旧页面不重写。

### 4.2 触摸优先级与边界
- 编辑模式中显示命中区半透明轮廓；正常使用不显示。
- 自定义命中区优先于普通 View 命中；但滚动/翻页/系统手势（返回/边栏）在路由最外层先处理；文本框/输入法区域不拦截，除非用户显式覆盖该控件。
- 多控件重叠：`zIndex` 高优先；再按登记顺序；可命中区大于视觉区。
- 页面切换/横竖屏/滚动后：命中坐标要随控件父容器变换实时更新（用 `getLocationOnScreen`/matrix 逆变换）。
- 无障碍/可点击性：默认不小于建议触控尺寸；用户极端缩到 1px 时允许但不保证好点；提示可恢复。

### 4.3 渲染层
- `ControlSkinRenderer`：
  - 原图解码缓存、状态切换 normal/pressed/selected/disabled；
  - `FIT_CENTER`（默认，保留原始形状/透明）、`STRETCH`、`TILE`、`NINE_PATCH`；
  - drawable 绘制到控件 bounds 时考虑 scale/rotation/offset/alpha/tint；
  - `effectJson` 由统一特效层（阴影/发光/描边/按压动画参数）解释；
  - 不裁剪图片、不强制圆角，任意不规则形由透明 PNG 自己决定。
- 目前 `ThemeMixActivity` 的 `BitmapDrawable` 拉伸背景会被替换成这个渲染器；`SkinStore` 扩展或包装为 `ControlSkinStore`，保留旧数据读取兼容。

## 5. 三种批量入口 → 同一个 UiPack

### 路线 A：App 导出模板图（用户友好，推荐）
1. `GET /ui/controls` / 编辑器导出模板：按页面生成网格图（每格 `A01`+名称+占位），或按单页导出；
2. 用户/ChatGPT 在外部画图软件往格子里贴任意透明图；
3. 导回：App 按自己生成的格子坐标切片（不需要 OCR），生成 `UiPack(overrides)`；
4. 适合 100+ 按钮，100 种风格；每格图片原样保留，不用取景框。

### 路线 B：ZIP / manifest / 文件名（最精确）
- 用户/AI 直接交 `ui_pack.zip`：`manifest.json` + `images/`；
- 或文件命名 `home.search.png`、`editor.tool.bold.png`；
- App 按 `controlId` 精确匹配；无识别错误；可同时包含 layout/hit/action/zIndex。

### 路线 C：AI / 智能识别（可选+确认）
- 把 `UiControlDescriptor` 清单（id、名字、shortCode `A01..`）给 AI；AI 生成：
  - 每个控件的透明 PNG；或
  - 一张带 `A01` 标签的总图 + 同结构 `manifest.json`；
- App 优先读 `manifest.json` 直接应用，不需要“看图猜”；图只是预览/人看；
- 若只有一张带标签的大图：识别规则**公开**（高对比印刷体短码/网格/QR）；识别后必须预览确认，不直接生效；
- 纯数字 `1–0` 单张只够 10 个，需要多张/多页；推荐用 `字母+两位数字`（A01–Z99）或稳定名字；
- 以后可选 OCR/现有视觉 AI 兜底，但不是唯一协议。

> ChatGPT 手写参数：直接让它输出 `UiPack` JSON + 图片（或颜色/布局/effectJson）；App 的导入器执行。它适合写“数据”，不需要写 APK 代码。

## 6. 自由 UI 编辑器交互（用户看到的）

进入方式：沿用自定义模式悬浮球/设置入口；进入编辑模式后：
- 点击控件 → 选中框（外观） + 命中框（虚线/不同颜色）；
- 面板选项：
  - 外观：换图（选文件，不裁剪）、选择 fit 模式、颜色/透明、缩放/旋转/位置（精确数值+拖动）、状态图、特效参数 JSON；
  - 命中：形状（矩形/椭圆/多边形/无）、独立尺寸/中心/旋转、显示/隐藏、从外观复制；
  - 动作：保持/改绑/清空；
  - 拆掉：`removed=true`（编辑模式可显示幽灵轮廓）；从动作库重新添加；
  - 层级：zIndex；锁定；重置；
- 导入/导出：模板图、UiPack ZIP/manifest、备份 JSON；
- 撤销/重做、预览、退出；不重打包。

## 7. 运行时 / AI 接口与“是否需要重新打包”

### 7.1 不需打包
- 换皮、改颜色/形状/图片、改视觉与命中区几何、拆/隐藏/重放控件、改位置层级、换动作绑定（已存在动作）、导入 UiPack/主题包/参数 JSON；
- AI 助手通过本地 API/工具写这些配置。

### 7.2 需要打包
- 新增一个不存在的功能动作、改排版/媒体核心/输入法/解码器等程序逻辑；
- 需要任意可执行脚本时，要另设沙箱解释器（Lua/JS/WebView 或自研声明式引擎），这属于后续可选分支，不在第一版承诺。

### 7.3 建议 AI 工具/API 草案
- `GET /ui/controls`：返回控件清单（id/name/shortCode/page/default geometry）
- `POST /ui/preview`：传 UiPack JSON，试排/返回预览信息
- `POST /ui/apply`：应用并进撤销
- `POST /ui/undo` / `GET /ui/state`
- `POST /ui/export-template` / `POST /ui/import-pack`
- 这些和 App 内 AI 聊天工具共用同一动作层，避免 AI 直接改 View。

## 8. 工作量和阶段规划

| 阶段 | 内容 | 工作量/风险 | 是否删旧代码 |
|---|---|---|---|
| P0 | `core/ui` 数据模型（已写骨架）+ 单元测试 | 小/低 | 不删 |
| P1 | `UiControlRegistry` 存储 + 控件 `controlId` 登记约定 + `UiHitRouter` 旁路命中 + 一个页面试点（建议首页按钮/搜索/底栏） | 中/中 | 不删 |
| P2 | `ControlSkinRenderer` 任意图按 fit 绘制、状态图、无裁剪；替换 ThemeMix 图片拉伸背景 | 中/中 | 暂不删旧，双读兼容 |
| P3 | 自由编辑模式：视觉/命中分离调、拆控件/重加、层级、撤销、预览；纳入 UiEdit 能力 | 中/中 | 不删 |
| P4 | UiPack 导入导出：模板图（A）+ ZIP/manifest（B）+ AI 输出包（C）；模板导出 | 中/低 | 不删 |
| P5 | 全页面覆盖：首页/笔记/面板/设置/弹窗逐个登记；合并/替代旧 `ThemeMix`/`UiEdit` | 大但可逐页，低风险 | 完成后删旧重复层 |
| P6 | AI UI API/工具、声明式 effectJson 扩展、可选遮罩命中/OCR/脚本沙箱 | 中大/可选 | 不删核心 |

### 对现状的影响判断
- **不需要整体重构核心**：`core/model`、`core/layout`、`core/edit`、媒体/书页/编辑器主链不动；我们只加 UI 层旁路。
- **不需要删除很多东西**：旧 `ThemeMix`/`UiEdit`/`SkinStore` 先兼容共用，最后合流后再清理；现有手写 Activity 页面上有覆盖时才走新路由，否则保持原样。
- 最大工作量在“逐页面登记控件 id + 处理每页特殊触摸/滚动/输入法边界”，而不是重写现有功能。
- **避免做注定被删除的东西**：以后新增 UI 按钮都先登记 `controlId`，走统一工厂/Override 可读；不再往 `ThemeMixActivity` 的静态 28 项列表和 `UiEdit` 局部 key 路径里堆新功能。

## 9. 关键风险与对策
- 触摸冲突（滚动/输入法/手势返回/翻页）：旁路层只对“有 override”的控件生效，外层先让系统返回/滚动；逐个页面验收。
- 图片任意形状/点击：视觉与命中分开解决；命中默认矩形，用户可改椭圆/多边形；透明像素命中作为后续。
- 批量识别错位：首选模板/坐标清单/AI manifest，不靠 OCR 猜；任何识别结果先预览确认。
- 100 控件性能：只渲染当前页、图片按需解码缓存、命中用简单几何/空间索引。
- 数据安全：UiPack JSON 版本化、导入校验、备份、应用前预览、可撤销；不执行未知代码。
- 兼容：旧 `SkinStore`/`shinian_skin_overrides` 读入后升级为 UiPack；旧 `UiEdit` 覆盖保留/迁移开关。

## 10. 下一步建议
1. 先定稿本设计文档字段；
2. 实现 P1 的 `UiControlRegistry`（文件存储 + 控件登记）和 `UiHitRouter`（先在首页/笔记顶栏试点：搜索、外观、画布、撤销重做可拆/改命中/改外观）；
3. 再上 `UiPack` 三入口和自由编辑器。

> 已落地的初始骨架：`app/src/main/java/com/sideroca/shinian/core/ui/UiControlModel.kt` 与 `app/src/test/java/com/sideroca/shinian/core/ui/UiControlModelTest.kt`（只写代码，未构建）。

## 11. 需求叠加总清单（跨轮合并，全部累计生效，不是互相替代）

1. **所有 UI 按钮都可改**：外观/颜色/任意形状/透明图/位置/大小/状态/层叠；100 个按钮可以有 100 种风格。
2. **按钮可拆可重构**：任意控件可移除/隐藏；动作与控件解耦，可从动作库重新放新控件/改绑已有动作；不要求删除 Kotlin 功能；1px 视觉等极端也可支持。
3. **无取景框**：导入图片原样保留、不裁切、不强制圆角/矩形/预设线框；用户想拿整张长图/方图当按钮也可以；fit 模式可选。
4. **视觉与判定不等对**：每个按钮独立设置真实命中区大小/形状/位置/旋转；外观小可点得大，外观大可点得小；编辑模式显示命中轮廓；正常模式不显示。
5. **自由布局**：可自由调整按钮位置/尺寸/层级，保留默认布局与重置；要有锚点/响应式，不能只存绝对像素。
6. **ABC 三条批量路线都要**：
   - A：App 导出模板图（格子只是打包容器，不是按钮形状框）+ 模板元数据；用户填任意图片导回，按格子坐标/指纹映射，不靠 OCR；支持只改一部分格子；
   - B：按 `controlId` 文件名 / ZIP / `manifest.json` 批量导入，AI/工具最精确入口；
   - C：可选智能识别（AI 输出映射/manifest 优先；纯带标签大图/OCR/视觉 AI 为便利兜底，必须预览确认；短码用字母+数字如 `A01`，规则公开）。
7. **AI 可写参数/可代办**：AI/ChatGPT 可生成 UiPack JSON、图片资产、布局/命中/声明式特效参数（`effectJson`），不执行任意代码；App 内 AI 助手通过受控动作/API 应用并支持撤销、备份、预览。
8. **运行时修改不重新打包**：上述换皮/布局/命中/拆控件/换已有动作/导入 UiPack 都是运行时数据；只有新增功能动作、改核心程序逻辑（排版/媒体/输入法/解码等）才需要新版本。
9. **Free world / 橡皮泥**：甲方喜欢毕加索、乙方喜欢梵高，各自能构建自己的软件风格，不需要互相打架；软件不被品牌统一审美绑死。
10. **少做注定被删除的东西**：允许迭代式更新，但新 UI 功能优先走未来保留的注册表/运行时/数据层；不继续往旧 `ThemeMix` 静态列表、旧 `UiEdit` 路径、旧编辑器等将被替换结构里堆功能；旧层合流后再清理，不做一次性大拆大建。
11. **工程边界**：不要求重写核心排版/编辑器/媒体；增量旁路层 + 逐页适配；最大工作量是逐页登记控制、抽动作/状态适配器、处理触摸/滚动/输入法边界与真机验证；每一步都应是将来保留的资产。

## 13. 第一阶段（2D UI 系统）100% 完成定义

> 用户决定：先把“现在这个阶段”的 UI 系统做到 100%，再做其他系统（3D 等）。3D 阶段只是同一份 UI 数据的另一种显示/相机后端，不重写本阶段数据。

- [ ] P0 `core/ui` 数据模型：控件/表面、外观、命中、UiPack、模板槽、注册表合并（已起骨架）
- [ ] 控件登记表：全 App 页面/背景/按钮的 `controlId`、中文名、短码、默认动作/外观/命中/位置
- [ ] 动作表：现有按钮 lambda 全部包成 `actionId`，支持状态查询、执行、禁用、重绑；拆掉的按钮不再有任何入口
- [ ] 2D UI 运行时：`UiPageHost` + `UiChrome`（旁路，只接管有覆盖的控件）+ `UiHitRouter`
- [ ] 渲染：任意图片不裁剪、fit 模式、normal/pressed/selected/disabled、透明度/缩放/旋转/偏移/层叠、effectJson
- [ ] 判定区：外观独立、矩形/椭圆/多边形/无、位置尺寸旋转可改；编辑模式显示轮廓
- [ ] 自由布局：锚点/归一化坐标/适配屏幕、层级、重置默认；不与滚动/翻页/输入法冲突
- [ ] 自由 UI 编辑器：选控件、拆掉/隐藏、从动作库重加、改绑动作、改外观/命中/位置、预览/撤销/备份
- [ ] 表面系统：首页壁纸/页面底色/笔记纸张/卡片底/面板底等全部纳入同一目录和 UiPack
- [ ] 批量 A：模板图导出（带 template.json 格子/短码/占位指纹）→ 填图导回 → 未改跳过 → 按坐标切片
- [ ] 批量 B：ZIP/manifest/按 controlId 文件名导出导入
- [ ] 批量 C：AI manifest/带标签图识别 -> 预览确认 -> UiPack（可选 OCR/视觉兜底）
- [ ] 兼容旧 `ThemeMix`/`UiEdit`/`SkinStore` 数据并迁移；旧层合流后再清理
- [ ] 纯 JVM 测试 + 真机验证全通过；运行时修改不重新打包

> 以上全部完成后，才进入第二阶段：3D 场景/相机/传送门/无限画布升级；届时 UI 数据原样挂载到 3D 场景。

## 12. 白话施工顺序：先做会保留下来的 UI 系统，再做 3D 舞台

> 原则：**不是等 100 个按钮全部自由度做完才做 3D**；也不是先做 3D 再回头补 UI。先做一份以后 2D/3D 都能用的 UI 数据与命中/动作层，然后在首页试点过关后，尽早开一个 3D 小样验证。

### 现在先做什么（第一步）
**只做首页 5 个控件的试点**（搜索 / 外观 / 画布 / 撤销 / 重做）：
- 给它们登记名字、固定编号、动作、默认外观/判定/位置；
- 2D 界面能：换任意图（不裁剪）、改外观大小、改判定区大小位置、拆掉、从动作库放回；
- 导出模板图 → 填一张图导回 → 应用；
- 导出/导入一份简单 `UiPack`；
- 全部能预览、撤销、恢复默认。

这一步就是**新的 UI 系统**，不是 2D 专用皮肤：按钮的数据从一开始就按“页面本地坐标 + 图片 + 命中区 + 动作”存，不写死屏幕像素。以后 3D 只是换一种显示/相机方式，同一份按钮数据可以贴到 3D 墙面/面板上，不需要重写 UI 系统。
（“脚本沙箱/任意代码”这件事先不做，以后再说。）

### 什么时候做 3D？（门槛与顺序）
1. **首页 5 控件试点能用**（换图/改命中/拆掉/模板导回跑通）→ **马上可以开始“首页 3D 卡片房间”小样**：
   - 卡片是房间里的 2D 纹理平面，镜头能走/转/缩放；
   - 先只验证观感、帧率、相机、命中，不急着做传送门；
   - 2D 编辑器与现有功能不动。
2. **房间小样流畅** → 做“穿过卡片变成门”的转场，进入这篇笔记的 3D 展示空间；
   - 笔记正文仍然是清晰的 2D 排版纹理，编辑正文时回到 2D 编辑器；
   - 3D 空间只是展示/空间化，不改文章数据和排版核心。
3. **首页房间 + 卡片进门原型验证后** → 把无限画布升级为同一个 Scene/Camera 的 3D 空间；
   - 不另造一套 3D 数据/渲染器，复用同一份场景对象、相机、命中变换；
   - 1 楼/2 楼、层高、∞ 盒子都挂在这一套上。
4. **UI 系统升级到 3D**：等 3D 场景能画东西时，把同一份控件数据挂到 3D 面板/场景物体上即可；因为第一步的数据没写死屏幕坐标，不需要重做 UI。
5. 之后才逐步做：全页面控件覆盖、壁纸/底色 Surface 全覆盖、形状/标点/书页等，以及 AI 生成包/相机脚本；脚本沙箱放到最后。

### 现在明确不做（避免以后扔掉）
- 不做只活在当前 Activity 屏幕坐标里的临时自定义系统；
- 不继续往旧 `ThemeMix` 的 28 个工具列表和旧 `UiEdit` 路径里加新功能；
- 不一开始就做完整 3D 房间/传送门/∞ 盒子；先拿 5 个控件和一间“卡片房间”小样验证；
- 不在 UI 数据层写死屏幕像素、不把图片取景框当按钮形状；
- 不做任意代码执行沙箱（先靠 UiPack 数据/参数）。

## 14. 阶段 A → 阶段 B 抗返工原则（2026-12-30）

> 担心的是“阶段 A 为了设置页临时做一套，阶段 B 发现表达不了首页/笔记/3D，只能推翻重来”。为防止这个：阶段 A 必须是终局运行时的**缩小纵向切片**，不是临时专用系统。

1. **PageSpec 不是设置页专用结构**
   - 同一套 `UiPageSpec / UiNode` 必须同时能表达：
     - 设置页（列表 + 分组 + 折叠 + 滑条 + 搜索）
     - 笔记底部操作面板（固定 5 列工具网格 + 抽屉）
     - 首页卡片区（动态列表/重复模板 `Repeat`）
     - 弹窗卡片（内容 + 按钮）
   - 验收：在写设置页渲染器前，先写这四种形态的纯 JVM PageSpec JSON/测试；任何只能用“设置项专用字段”表达的情况，先改通用节点。
2. **节点只描述语义，不绑定 Android View**
   - 节点用 `Row/Column/Grid/Stack/Free/Tabs/Accordion/Card/Repeat/ContentSlot/ControlRef/ActionRef/SurfaceRef` 等；
   - 不出现 `EditText/TextView/AlertDialog` 这种 Android 类名，也不把 `LayoutParams` 存进持久化数据；
   - Android 2D 渲染器是 `UiRenderBackend` 的一个实现；以后 3D 后端/桌面复用同一份 PageSpec 与命中/动作数据。
3. **必须一开始就有的通用能力**
   - `Repeat` + 数据绑定：首页卡片/文件夹/搜索结果/列表项不能写死；
   - `Condition` + 状态：撤销按钮可用态、当前选中 tab、隐藏/显示；
   - `ContentSlot`：首页画布、笔记编辑器、视频层等复杂原生内容作为“插槽”嵌入，不需要 PageSpec 重写编辑器；
   - `ActionRef/ActionState`：控件只引用 actionId，拆掉/重排/换页面仍能执行；
   - `Visual/HitRegion` 分离、Surface（壁纸/底色）、层级 zIndex、锚点/相对坐标；
   - 版本号、未知节点安全忽略、导入前预览/校验、撤销、按页/全部恢复默认。
4. **坐标与渲染预留在同一模型里**
   - PageSpec/控件位置用页面本地坐标与相对约束保存，不存屏幕像素；2D 渲染时走 viewport 变换，未来 3D 走相机投影，触摸走同一逆变换；
   - 现在不实现 3D，但字段和接口不能被 2D 写死（例如不要把“按钮只能贴在 Activity 根布局”写进模型）。
5. **迁移路线：先设置页，但复用面必须向未来**
   - `LookActivity` 是第一个 PageSpec 页面；
   - 设置页里出现的组件（Section/Accordion/Tabs/Button/Switch/Slider/Search/ColorRow）做成通用 `UiComponent`，后面首页/笔记面板/弹窗直接复用；
   - 旧页面继续原样运行，PageSpec 页面作为宿主内的一个容器接入，不做“全 App 一次性换掉”。
6. **判定是否“白做”的关卡**
   - 关卡 1：同一 PageSpec 模型能描述设置页、笔记面板、首页卡片、弹窗四类形态（纯 JVM 测试）；
   - 关卡 2：`UiRenderBackend` 有 2D 实现 + 一个 3D 场景节点映射桩测试，证明同一份 PageSpec 可交给不同后端；
   - 关卡 3：设置页迁移后，新增一个首页卡片/笔记面板的 PageSpec 仅新增数据，不新增专用节点类型；
   - 任一关卡过不了，就先改 PageSpec/组件接口，再继续迁移页面。这样阶段 A 的投入会成为阶段 B 的底座，而不是阶段 B 要删掉的临时代码。
