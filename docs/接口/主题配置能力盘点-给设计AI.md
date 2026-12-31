# 拾念 · 给设计 AI 的主题/UI 配置入口

> 状态：现行入口说明（B177，2026-12-31）｜字段与能力的唯一事实以 `docs/00-当前事实.md` 自动区、`UiPackGuide` 和 App 导出的目录为准；本文只说明该看什么、怎么交包，不再手抄一份会过期的字段清单。

## 1. 先拿真实目录（不要照旧文档猜字段）
- 进入 App：自定义主题 → C → 点「一键导出全部页面 AI 数据包（.zip）」。
- zip 内容：`catalog_all.json`（所有页面的控件目录、默认/当前 PageSpec、actionId、顶层 `packSchema`）、`guide.md`（字段说明 + 每页控件清单）、`palettes.json`（64 套配色）、`manifest.json`（当前整套 UiPack 数据 + 素材引用）及 `images/anim/assets/wallpapers/audio` 素材。
- 设计 AI 只应基于 `catalog_all.json` / `guide.md` 里真实出现的 `controlId`、`pageId`、`actionId` 和字段写包；不要写 `boxShadow`、`blur`、`filter`、`zIndex drawing` 等不存在的字段。

## 2. 交包格式
- 包本体是 `UiPack`：`formatVersion`、`name`、`baseThemeId`、`overrides`（controlId → `removed/hidden/actionId/zIndex/visual/hit/clickSound`）、`pages`（pageId → `UiPageSpec`）、`theme`（`paletteId/colors/shapes/effects/fontFamily/noteFontSizeSp/bodyStrokePct/audioBar`）、`wallpapers`（`home/settings/panel`）、`audio`（`click/click.tap/click.cursor/click.page.<page>/click.action.<id>/click.control.<id>/delete/ambient`）、`batch`。
- 图片/动图/精灵/Lottie/视频/壁纸/音频放 zip 的 `images/`、`anim/`、`assets/`、`wallpapers/`、`audio/`（点击音效在 `audio/clicks/`）；`manifest.json` 里的路径写包内相对路径。
- 导回：C 或 B 的「导入 AI 生成的 pack.json / ZIP」→ 预览统计 → 应用前自动备份，可撤销上一步。B/C 导入是**整包替换**；A 模板导入是与现有 UiPack 合并。

## 3. 当前边界（设计前必看）
- 只对已 PageSpec 化的页面输出 `pages`：`look`、`lab`、`custom_home`、`theme_mix`、首页 chrome 切片 `home`、`card.*` 参数卡、已迁 `dialog.*`；笔记正文编辑器、首页动态卡片画布、无限画布仍是原生，不能靠 `pages` 改。
- `UiPack.pages.look` 旧 `NativeSlot` 加载时会迁移（`SettingsPageSpec.migrateLegacy`）；旧 dialog `NativeSlot("body")` 走原生兜底。
- 视觉与命中分离：`visual` 管外观，`hit` 管真实判定区（`width/height=0` 沿用原控件尺寸；`NONE` 不命中）；`removed` 不画不命不占位，`hidden` 仅不可见。
- `zIndex` 目前只影响命中优先级，不改绘制层叠；`effectJson` 支持 alpha/elevation/textColor/文字阴影/文字发光，没有完整模糊/滤镜/着色器。
- `theme.audioBar` 5 槽支持 `accent/paper/text/#RRGGBB/#AARRGGBB`；点击音默认关；`derived` 色保存但渲染未消费。
- 首页壁纸不实时读 `UiPack.wallpapers`（只在主题包导入时应用一次）；改壁纸/主题后需在 App 里核对实际效果。
- 3D/∞ 方向见 `docs/设计规范/3D架构决策-JVM核心与原生渲染.md`；终局数据模型/镜头见 `docs/设计规范/终局数据与排版模型.md`、`docs/设计规范/终局与镜头系统.md`。

## 4. 示例与验证
- 小样：`docs/examples/ui-pack-settings-bg.json`（`look.settings_bg.*` 覆盖示例）。
- 验证：App「主题与 UI / 编辑器」B 路线导出 `pack.json` → 手工改 `overrides`/`pages` → 导入预览 → 返回对应页面查看；纯 JVM 回归在 `core/ui/UiUiFreedomTest`。
