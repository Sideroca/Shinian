# 拾念 · AI 交接（当前状态 / 2026-12-28）

> 仓库 `/workspace/Shinian`｜当前代码版本 **B30**，HEAD `650bcf7`（未提交的只有 `docs/` 文档）。
> 未用户明确要求不 push GitHub。
> 构建环境：Gradle 8.9 `/workspace/.tools/gradle-8.9/bin/gradle`、SDK `/workspace/.tools/android`、JDK21；验证 worktree `/workspace/Shinian-build-check`；`gradle.properties` 已开 daemon/并行/缓存/Kapt 增量（构建 2–3 分钟级；别再随手 `--no-daemon` 冷编译）。最近 APK：`/workspace/拾念-B30.apk`；分发临时服务 `python3 /workspace/serve_dl_once.py 8787 1800 180`。

## 先读这些文档（其余旧文档已清理）
1. `docs/架构讨论纪要-终局.md` —— **终局架构与多轮讨论结论**。接手前必读，不要按传统“单文字流记事本”设计。
2. `docs/交互规则/拾念-交互规则总表.md` —— 用户口述的全部现行交互/区域/媒体/底部面板/光标/标点/镜头规则。
3. `docs/待办需求清单-2026-12-28.md` —— 用户 43 条补充需求及当前完成状态。
4. `docs/终局与镜头系统.md` —— 镜头脚本草案（亦收录在架构纪要中）。
5. `docs/AI助手接口约定.md` —— 本机 8791 的 AI 接口约定（部分动作已实现，部分设计中）。

## 当前版本 B30 已落地（概览）
- 本地 AI 控制台 `127.0.0.1:8791`（仅本机，Manifest INTERNET 本地用）：capabilities / notes?q= / state / snapshot / palettes / assets(+upload/file) / action / media upload；动作含 invoke_tool、文字/选区改色、set_theme、measure_text、insert_image/video/audio/formula/fold/link、newspaper_row、create_note、set_media_rect/shape 等。**未做**：鉴权开关、完整渲染图/试排接口、镜头接口、多数 UI 对话框参数化。
- 新区域几何：`FlowRegions.kt` + `FlowRegionLayout.kt`（左/中/右区域、软越界行、媒体下方留白、引用缩进）；但实际调度仍是单条连续文字流顺序经过区域，**尚未实现真正的“一区域一条独立文字流/空区域写作位置”**；`FlowLayout` 仍有旧行表/新区域双路径并静默回退旧排版（终局删除）。
- 光标/选区：FlowEditorView 仍以 text offset 为主，`caretSlots/caretAt/pickCaretSlot/hitAt` 各自处理，缺统一完整光标位置（文字流/区域/行/视觉坐标/倾向）。
- 底部面板：旧式单行格式栏 + 4×5 抽屉；长按工具默认 350ms；长按拖拽交换按钮并保存顺序（无挤压动画）；默认底边距 50dp 可调 0–160；卡片浓度/行距可调；选区固定大号按钮条（复制/剪切/分享/全选/删除/改尺寸）；长按选词约 300ms；返回先取消选区。
- 媒体/显示：显式媒体 x/y/宽高/形状；视频实时层仍是独立 GL 层（靠滚动同步）；媒体上下留白、满宽媒体 x=0 禁左缝；改面积位置不动、拖面积卡片透明；删除音视频停声/清理；视频方向问题仍未最终真机确认（B21–B23 有原始帧考官/缓存/快速路径）。
- 其它：笔记页 edge-to-edge 铺满状态栏/导航栏、键盘弹出壁纸不动；笔记静态壁纸走取景页（拖动/双指/100–400% 滑条/框外压暗/重置适配）；跳转选择器紧凑+搜索标题/正文；撤销/重做顶栏 A3 箭头图标；长按黑洞参数卡；音频条跟主题；清理支持 Cf 零宽+整理半角空格；非选区字色=后续输入字色。
- 测试：FlowRegionLayoutTest / MediaLayoutTest / FlowEditorViewTest / FlowLayoutTest / EditorBehaviorTest / FlowFormatPanelTest / VideoMatrixTest / VideoOrientationOracleTest 等通过；全量单测 `SmokeTest` 因构建环境 aarch64 SQLite 问题失败（非应用逻辑）。

## 用户偏好与纪律
- 中文；称 AI「小鲸鱼」；用户提效果/需求，技术路线 AI 判断；不用「铁律」。
- 用户强调：**不要丢原笔记内容**；**不维护新旧两套编辑器**（旧编辑器删除，旧笔记只作数据迁移）；不要反复构建；集中批次构建；少空谈、要按终局判断优先级，不在会被删除的过渡工程上堆功能。
- 子代理最多同时 2 个、优先复用旧会话；文档只放仓库 docs（不要复制到 `/workspace/工作区信息`）。
- 最新用户方向：终局是“文章内容块 + 每条文字区域独立文字流 + 多媒体固定空间 + 统一坐标/镜头 + AI 观察/动作台”；光标可删除媒体保留；点空白区域光标落该行最左（保留点击高度，不回第 1 行）；标点用视觉呈现层与原文解耦（原位置仍可写）。

## 终局核心开工进度（C1/C2 初版，尚未替换旧编辑器）
- 新增纯 Kotlin 终局核心（不依赖 Android，已单测）：
  - `core/model/Article.kt`：文章/内容块稳定编号/逻辑顺序/文字流引用/媒体空间数据/结构自检；
  - `core/layout/TextRegions.kt`：媒体切左/中/右/下方区域；
  - `core/layout/LayoutModels.kt`、`StreamLayoutEngine.kt`、`ArticleLayout.kt`：多文字流独立排版、软边界、越界后片段回退下方流、完整 CaretPosition 与统一点击命中（空白点击保留点击行、横坐标归区域左边界）；
  - `core/edit/EditorSession.kt`：编辑会话（输入/退格/向前删/换行/空区点击物化块与空行/撤销重做）。
- 新增终局编辑器视图与模块：`editor/ShinianEditorView.kt`（只做状态/触摸/焦点）、`EditorPageRenderer.kt`（绘制/富样式/选区/媒体占位）、`EditorInputConnection.kt`（原生输入法桥）、`EditorRenderTheme.kt`、`AndroidTextMeasurer.kt`；已不在 View 内堆全部绘制。
- 富样式与动作层：`core/model/Article.kt` 的 `TextStyle` 已扩到粗体/斜体/下划线/删除线/阴影/字色/透明/字号/引用/段距/纸底/段字号提示；`core/edit/SelectionMath.kt`、`TextStyleOps.kt`、`EditorSession` 支持跨流/跨媒体选区、格式化、删除、输入覆盖选区、撤销；`core/action/EditorAction.kt` 是面板/AI 共用动作注册表（bold/italic/underline/strike/shadow/color/alpha/size/quote/para_gap/paper/clear_format/undo/redo 等）。
- 保存与迁移：`core/data/ArticleCodec.kt` 新格式 v2（内容/布局分开、版本号、富样式/对象/媒体保留）；`core/data/LegacyRichTextMigration.kt` 旧 RichText JSON 无损读入新 Article（样式/媒体/折叠/公式/链接/音频，坏 JSON 保底原文）。
- 测试：core/layout、core/edit、core/action、core/data、editor 下测试均通过；旧编辑器/旧 FlowLayout 冻结未动，主入口仍为 FlowEditActivity；真实图片/视频渲染、选区手柄 UI、面板 UI、最终页面替换与删除旧编辑器尚未做。
- 下一步：新编辑页面（加载旧笔记迁移/保存 v2 到数据库）→ 接真实媒体渲染与选词/手柄/面板 UI → 功能对齐后替换 FlowEditActivity 并删除旧编辑器。

## 下一步优先级
1. 终局文档模型/文字流结构（每条区域独立流 + 空行写作位置 + 逻辑顺序表），先设计再替换；不再双路径静默回退。
2. 统一完整光标位置对象：布局/命中/绘制/选区/输入/滚动共用；解决右区/最左/最右/跳转胶囊边缘。
3. 统一坐标变换链（文章本地坐标→块→画布→镜头→屏幕），实时视频层接入；随后删旧行表/旧编辑器。
4. 数据格式版本化与无损迁移、全操作撤销；标点呈现层/媒体生命周期/性能（2000字删除）。
5. 未完成需求见 `待办需求清单-2026-12-28.md`（标点规则、背面笔记、AI 按钮/多厂商、卡片方案/主题、动画/燃烧、面板壁纸、间距整体调整等）。

## 终局编辑页当前已具备（2026-12-28 续）
- 真实编辑页 `editor/FinalEditActivity`：打开真实笔记（v2 或旧 JSON 迁移）、旧内容备份、自动保存 v2、标题、撤销/重做、边到边 insets。
- 编辑核心：多文字流独立排版、完整光标、空区点击落行首、输入法桥、长按选词、可拖选区手柄、跨流/跨媒体选区、复制/剪切/粘贴/删除/分享操作条、选区样式动作。
- 已接工具：B/I/U/删除线/阴影/字色/透明/字号±/引用/段距/纸底/清格式/撤销重做；图片插入 + 真实图片/视频代表帧渲染（形状裁切/旋转/缩放/删除卡片）；视频选取插入（暂静态帧）；公式插入 + 离线 KaTeX 真实渲染；折叠选中文字；跳转对象；分割线；缩进；文本清理。
- 模块：core/model、core/layout、core/edit、core/action、core/data、editor/（view、renderer、input、theme、media cache、formula cache）、editor/panel（spec、view、controller）。
- 主入口仍是旧 `FlowEditActivity`，尚未切换；旧编辑器/旧 FlowLayout 冻结。

## 终局编辑页仍缺（下一步）
- 实时视频播放层/音频录制与播放/媒体拖动移动/折叠展开收合/公式点击编辑/跳转点击跳转/新页与分页。
- 笔记壁纸/主题/64 配色/卡片浓度接入；黑洞、燃烧特效；面板壁纸/自定义外观。
- 复制选区含媒体的处理；完整撤销覆盖所有新工具；旧编辑器替换与删除。
