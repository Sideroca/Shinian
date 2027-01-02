# 拾念 · 代码索引总览（自动生成）

> 状态：自动生成｜来源是 `docs/code-index/*.yaml` 各模块登记表；由 `python3 tools/code_index.py index` 生成，请勿手改。
>
> 修改说明：改源码后请改对应模块 YAML；然后重新运行 `python3 tools/code_index.py index`。

## 模块一览

| module | 标题 | 状态 | 核对版本 | 文件 | 测试组 | 摘要 |
|---|---|---|---|---:|---:|---|
| `appui-host` | 拾念 → 通用 UI 引擎宿主适配（appui/UiAppHostAdapter） | verified | B237 / 2027-01-02 | 1 | 1 | 把拾念专属数据/设置注入通用 UI 引擎：编辑器工具目录、Activity→页面映射、文本输入 View 判定、点击音设置、完整 UI 重置扩展；Settings.init 时幂等安装。 |
| `core-3d-space` | 核心 3D / 空间 / 相机 / ∞ 场 / 画布场景纯 JVM 模型 | partial | B237 | 24 | 1 | 3D 与无限空间纯 JVM 数学/模型：Mat4/Vec3/Quat、Camera3D/CameraController3D/投影/Portal 穿越、Scene3D/交互/渲染帧契约、文字贴图规格、∞ 142 槽/运动规律/文字区、相机关键帧轨道、无限画布文章块与双指旋转门限。只核对文件头/接口/测试映射，未逐行读实现。 |
| `core-action` | 底部工具动作层（EditorAction/BuiltInActions） | verified | B237 | 1 | 1 | 统一 EditorAction 接口/注册表/动作 id 与内置样式动作（B/I/U/中划线/阴影/字色/清色/透明/字号减增/字号/引用/段距/纸底/去纸底/清格式/撤销/重做）；面板按钮、AI、快捷键共用同一执行入口。 |
| `core-ai` | AI 请求/流式解析/厂商预设纯 JVM 客户端层 | partial | B237 | 5 | 1 | AI 聊天纯 JVM 网络/协议层：OpenAI 兼容 HTTP 客户端、多厂商配置与请求体构建、SSE/流式解析、厂商预设与思考档位；不依赖 Android。仅核对文件头/声明/测试映射。 |
| `core-data` | 存档/迁移/恢复/纯文本/备份保留策略 | verified | B237 | 5 | 1 | Article v2 JSON 编解码（含 footprint/anchor/flowRegions/flowBreaks/flowBlockRegions）；旧 RichText JSON 一次性无损迁移；损坏文章纯文本恢复；摘要/搜索/分享纯文本导出；自动备份只留最新策略。 |
| `core-edit` | 编辑会话与选区/样式/搜索/性能计数 | verified | B237 | 14 | 1 | 编辑器核心状态机 EditorSession（Article 修改、撤销/重做、光标/选区、样式应用、插入/删除/媒体/flow 区域/页面/清理/缩进/折叠/搜索定位/窄列恢复）；选区数学/高亮/手柄；智能选词；自动配对；文本清理；样式区间操作；标题/长按/搜索辅助纯 JVM 逻辑与性能计数。 |
| `core-flow` | 手画文字区域内核（FlowRegion/FlowLayoutEngine/FlowPageAdapter/AI 命令） | verified | B237 | 15 | 1 | 手画文字区域核心架构：FlowRegion rings/洞/order/mode/anchors/markers/flowFrame 数据与几何；FlowGraph 顺序/链接/环检测；FlowLayoutEngine 多 run/跨块/FlowBreak/锚点/固定容量 pending/任意流向排版；FlowPageAdapter 真实页面混合适配/命中/光标 hints；SketchCorrection/SketchRegularizer 手绘纠正；FlowRegionCodec 持久化；FlowCommandHandler AI 同源命令。纯 JVM（Codec/Command 用 org.json）。 |
| `core-layout` | 排版内核（legacy/simpleFlow/轮廓几何/光标命中） | verified | B237 | 14 | 1 | 文章文字排版几何：媒体切出的文字区域、行/字形、光标槽与点击命中；旧 LEGACY_RECT 与 POLYGON_V2/simpleFlow 固定横向列、保留列让位、pending 恢复流；媒体轮廓障碍扫描。纯 JVM。 |
| `core-media` | 媒体面积/插入/碰撞/删除规则与 media 命令 | verified | B237 | 8 | 1 | 媒体位置/面积纯几何规则：simpleFlow 唯一求解器 SimpleMediaAreaSolver（右区优先/自然尺寸上限/只向下/不读行高）；flow 页 FlowMediaInsertFit（整页内容宽/避让已有媒体）；媒体↔媒体轮廓碰撞 MediaCollisionSolver；插入选区禁令 MediaInsertionRule；退格/Delete 紧邻媒体判定；legacy 求解器 MediaPlacementSolver/MediaFit；media.set/draw/get_clip_shape 命令层。 |
| `core-model` | 核心数据模型（文章/样式/媒体几何/装饰数学） | verified | B237 | 11 | 1 | 文章与样式的不可变数据模型（Article/TextBlock/InlineObject/TextStyle/TextDefaults/GlyphDefaults）；媒体占位框/显示框统一几何与 MediaFootprint 轮廓；媒体形状手绘写入 MediaClipShapeBinder、多边形点工具 MediaPolygonGeometry；删除线/阴影纯数学 TextDecorationMath。纯 JVM、不依赖 Android。 |
| `core-paper` | 自动可读性纸底纯 JVM 算法（亮度采样/判定/缓存） | verified | B237 | 2 | 1 | 自动可读性纸底的纯 JVM 算法：下采样亮度图采样与 WCAG 相对亮度/对比度、按自然段决定是否垫纸底及颜色/高度/透明度、按壁纸源 key 的采样缓存。 |
| `core-proto` | v3 排版原型内核（实验室试玩，不接主线） | unverified | B237 | 1 | 0 | 实验室 v3 排版原型纯 JVM 试验代码：独立 BlockId/Point 与排版/媒体/重叠模型，不接旧编辑器数据/存储/主线。仅核对文件头。 |
| `core-ui-data` | 通用 UI 引擎 · 纯 JVM 数据层（core/ui） | verified | B237 / 2027-01-02 | 32 | 3 | UI 自由化/PageSpec/主题/UiPack 的纯 JVM 数据与规则（无 Android 依赖）：增量补丁与默认基线、merge/diff/方案、页面树与校验、渲染后端接口。 |
| `editor-ai` | 笔记内 AI 对话与厂商设置 UI（editor/ai） | partial | B237 | 3 | 1 | 编辑器内 AI 功能 UI：气泡式聊天卡片（流式回复/复制/插入到笔记）、多厂商配置弹窗（厂商选择/分组表单/模型候选/连接测试）、AI 配置档案存储。 |
| `editor-audio` | 氛围音频服务与录音器（editor/audio） | partial | B237 | 2 | 0 | 笔记/首页氛围音乐配置存储与播放控制器（独立于正文内容块）；轻量 m4a 录音器（插入内联音频条）。 |
| `editor-main` | 笔记编辑页 Android 主链（FinalEditActivity/ShinianEditorView/Renderer/IME/媒体层） | partial | B237 | 21 | 1 | Android 笔记编辑页：FinalEditActivity 页面宿主（加载/保存/界面接线/媒体与音频/flow 面板/AI 宿主）；ShinianEditorView 手势/触摸/选区/IME 桥/画区编辑/Picture 缓存/requestLayout 控制；EditorPageRenderer 绘制正文/辅助层/纸底/搜索高亮/折叠/媒体/表单公式；EditorInputConnection IME 桥；视频/GIF 覆盖层与媒体缓存/形状裁切/全屏/多边形编辑器；笔记加载入口。 |
| `editor-panel` | 底部操作面板（工具定义/控制器/抽屉/面板壁纸） | verified | B237 | 4 | 1 | 编辑器底部操作面板：工具规格与默认顺序（EditorPanelSpecs）、点击/长按参数卡/拖拽交换/频次记录/自定义工具路由（EditorPanelController）、4×5 抽屉+单行格式栏 UI（EditorToolPanel）、面板壁纸 drawable。 |
| `editor-scene` | 无限画布页面/视图/存储 MVP（editor/scene） | partial | B237 | 3 | 1 | 终局无限画布 MVP：FinalSceneActivity 页面、SceneCanvasView 多文章块+相机变换绘制/缩放策略/命中、SceneStore 分画布保存摆放/相机/z序/成员与旧格式迁移。 |
| `editor-ui` | 编辑器旧版 UI 积木/色板/皮肤色槽（EditorUiKit/ColorSwatchGridView/SkinStore） | verified | B237 | 3 | 1 | 编辑器页使用的旧版 UI 套件：卡片/按钮/滑条/色板/Popup 居中卡/颜色盘/两页卡（EditorUiKit）；单 View Canvas 色块网格（ColorSwatchGridView）避免数百 View 卡顿；主题混搭语义色槽解析 SkinStore。 |
| `frontend-root` | 拾念前端 / 主题 / 首页 / 设置 / 卡片与根目录 Activity 群（com.sideroca.shinian 根包） | partial | B237 / 2027-01-02 | 89 | 1 | 首页/外观页/自定义外观/主题混搭/卡片与文件夹形状/旧 UiEdit 狙击镜/壁纸与视频取景/设置搜索等前端界面与根目录入口；根目录其余非 UI 文件以 unverified 占位登记，待逐系统补全或移交。 |
| `fx` | 删除燃烧特效（文字/媒体/折叠/公式 + 音效/自定义贴图） | partial | B237 | 4 | 1 | 删除燃烧特效：文字字身燃烧/媒体折叠公式从下往上 bitmap 燃烧、粒子/火焰线、自定义贴图管理与音效播放（节流）；画质/特效不因性能降级。 |
| `infinity` | ∞ 盒子阵列 Android GL 渲染与内容纹理提供（infinity/） | partial | B237 | 7 | 1 | ∞ 盒子阵列 Android 侧：GLSurfaceView 宿主 InfinityRenderer/GLES3 后端 InfinitySceneRenderer（按材质分批 instancedMesh/内容纹理）、槽位存储 InfinitySlots、隔离原型页 InfinityProtoActivity、Note→文字贴图内容提供者。 |
| `labs` | 实验室原型试玩页（ProtoV3LabActivity） | partial | B237 | 1 | 0 | 实验室 v3 排版原型的 Android 试玩壳（不碰旧编辑器数据/存储）。 |
| `magic` | 魔法报纸/拟真翻页 GL 渲染（PageCurl/PageMesh/LiveMedia/PageTurnRenderer/MagicPaperView） | partial | B237 | 5 | 1 | 翻页动画数学与 GL 渲染：PageCurl 卷页模型、PageMesh 三角网格/顶点缓冲、LiveMedia 视频/GIF 实时帧随页弯曲、PageTurnRenderer GL 渲染器、MagicPaperView GLSurfaceView 宿主（REST/TURN/HOLD 状态机）。 |
| `paper-android` | 纸底 Android 适配（采样/绘制/标题/翻页烘焙/可读性实验室） | partial | B237 | 5 | 1 | paper/ Android 实现：壁纸亮度采样（AutoPaperSampler）、局部纸底羽化绘制（PaperBackdropPainter）、标题自动纸底（PaperTitleEditText）、翻页纸页烘焙（PagePaperBaker）、可读性实验室预览（ReadabilityLabView）。 |
| `ui-runtime` | 通用 UI 引擎 · Android 运行时 / 渲染 / 宿主 / 数据包（ui/） | verified | B237 / 2027-01-02 | 61 | 3 | PageSpec 的 Android 2D 渲染后端、控件覆盖应用器、命中旁路与点击音、弹窗/卡片/编辑器宿主、UiPack 打包/主题/壁纸/音频桥、命名方案桥。 |

## `appui-host` · 拾念 → 通用 UI 引擎宿主适配（appui/UiAppHostAdapter）

- 状态：`verified`（核对：B237 / 2027-01-02）
- 职责：把拾念专属数据/设置注入通用 UI 引擎：编辑器工具目录、Activity→页面映射、文本输入 View 判定、点击音设置、完整 UI 重置扩展；Settings.init 时幂等安装。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/appui/**`
- 允许依赖 / 依赖方向：`ui/UiAppHost（注入接口）`, `Settings/Themes/SkinStore/UiEdit/EditorPanelSpecs/editor.ui`
- 禁止依赖 / 约束：ui/core 不得反向 import app；拾念耦合只集中在 appui
- 先读入口：`app/src/main/java/com/sideroca/shinian/appui/UiAppHostAdapter.kt`
- 测试契约：
  - **宿主解耦契约（在 ui 测试目录）**：`app/src/test/java/com/sideroca/shinian/ui/UiAppHostDecouplingTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/UiFullResetTest.kt` — 验证未安装宿主时 UI 引擎中性默认；安装后编辑器工具目录/重置扩展生效

### 文件

- `app/src/main/java/com/sideroca/shinian/appui/UiAppHostAdapter.kt` [verified] — 安装 UiAppHost 的全部注入点（extraDescriptors/pageForActivity/isTextInputView/clickSoundSettings/appReset），并实现 resetAppUi 清 SkinStore/Themes/Settings/壁纸/旧 UiEdit。 入口：UiAppHostAdapter；install；resetAppUi 不变量：幂等安装；失败静默不阻塞 UI；恢复默认不碰笔记内容；reset 同时恢复 #2 光标/燃烧策略为 on 测试：UiAppHostDecouplingTest；UiFullResetTest

## `core-3d-space` · 核心 3D / 空间 / 相机 / ∞ 场 / 画布场景纯 JVM 模型

- 状态：`partial`（核对：B237）
- 职责：3D 与无限空间纯 JVM 数学/模型：Mat4/Vec3/Quat、Camera3D/CameraController3D/投影/Portal 穿越、Scene3D/交互/渲染帧契约、文字贴图规格、∞ 142 槽/运动规律/文字区、相机关键帧轨道、无限画布文章块与双指旋转门限。只核对文件头/接口/测试映射，未逐行读实现。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/core/scene/*.kt`, `app/src/main/java/com/sideroca/shinian/core/space/*.kt`, `app/src/main/java/com/sideroca/shinian/core/scene3d/*.kt`
- 测试归属（scope.owns_tests）：`app/src/test/java/com/sideroca/shinian/core/scene/*.kt`, `app/src/test/java/com/sideroca/shinian/core/space/*.kt`, `app/src/test/java/com/sideroca/shinian/core/scene3d/*.kt`
- 允许依赖 / 依赖方向：`仅 Kotlin stdlib（scene3d 的 SceneUiPanel3D 引用 core/ui PageSpec/校验）`, `被 editor/scene、infinity、magic 等 Android 层消费`
- 禁止依赖 / 约束：除 SceneUiPanel3D 数据结构外不 import android.*；渲染后端只消费 SceneFrame3D，不反向决定命中/层级
- 先读入口：`app/src/main/java/com/sideroca/shinian/core/scene3d/Scene3D.kt`, `app/src/main/java/com/sideroca/shinian/core/scene3d/Scene3DProjector.kt`, `app/src/main/java/com/sideroca/shinian/core/scene3d/InfinityScene.kt`, `app/src/main/java/com/sideroca/shinian/core/scene/Scene.kt`
- 测试契约：
  - **3D/空间/相机/∞ 纯 JVM 测试**：`app/src/test/java/com/sideroca/shinian/core/scene/*.kt`, `app/src/test/java/com/sideroca/shinian/core/space/*.kt`, `app/src/test/java/com/sideroca/shinian/core/scene3d/*.kt` — 矩阵/四元数/相机轨道/portal/投影/∞ 运动与文字区/场景交互状态；不依赖 GL。

### 文件

- `app/src/main/java/com/sideroca/shinian/core/scene/Scene.kt` [partial] — 无限画布文章块 SceneArticleBlock（外层摆放变换/尺寸/缩放）与 ZoomEditPolicy 低缩放禁编辑策略。 入口：SceneArticleBlock；ZoomEditPolicy TODO：未逐行细读；仅核对文件头与测试映射。
- `app/src/main/java/com/sideroca/shinian/core/scene/PinchGestureMath.kt` [partial] — 双指旋转防误触门限 PinchRotationGate（累计超阈值才激活旋转）。 入口：PinchRotationGate TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/core/space/SpaceMath.kt` [unverified] — 空间数学：Vec2/Affine2D 等本地/世界/屏幕坐标变换。 入口：Vec2；Affine2D TODO：仅核对声明，未逐行读。
- `app/src/main/java/com/sideroca/shinian/core/space/CameraTimeline.kt` [unverified] — 相机时间线关键帧/缓动 CameraEase/CameraKeyframe。 入口：CameraKeyframe；CameraEase TODO：仅核对声明。
- `app/src/main/java/com/sideroca/shinian/core/space/CameraTracks.kt` [unverified] — 相机多通道（X/Y/zoom/rotation/pitch/yaw）并行关键帧轨道与求值。 入口：CameraChannel；ChannelKeyframe TODO：仅核对声明。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/Vec3.kt` [partial] — 2D/3D 向量基础类型 Vec2/Vec3 运算。 入口：Vec2；Vec3 TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/Mat4.kt` [partial] — 4×4 行主序矩阵（A*B 先 B 后 A、齐次除法）。 入口：Mat4 TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/Quat.kt` [partial] — 单位四元数（右手系，Euler 约定与 Transform3D 一致，旋转矩阵互换）。 入口：Quat TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/Camera3D.kt` [partial] — 3D 相机正交基/投影模式/Viewport/视图与投影矩阵。 入口：Camera3D；ProjectionMode；Viewport3D TODO：仅核对声明。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/CameraController3D.kt` [partial] — 纯 JVM 相机控制器：lookAt/orbit/pan/dolly 与平滑插值，返回新 Camera3D。 入口：CameraController3D TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/Scene3D.kt` [partial] — 3D 场景数据模型：Size3D/Transform3D/SceneObject3D/Scene3D，对象姿态与三轴尺寸。 入口：Scene3D；SceneObject3D；Transform3D；Size3D TODO：仅核对声明。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/Scene3DProjector.kt` [partial] — 把 Scene3D 对象投影为屏幕中心/8 角屏幕点/相机深度。 入口：Scene3DProjector；ProjectedSceneObject TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/Scene3DInteraction.kt` [partial] — 3D 交互纯状态不可变：选中/最近命中/拖拽 ORBIT/PAN/portal 穿透状态。 入口：Scene3DInteractionState；DragMode TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/SceneRenderer3D.kt` [partial] — 3D 渲染后端契约：SceneDrawItem3D/SceneFrame3D/SceneRenderer（帧数据由核心生成，GL 后端只消费）。 入口：SceneRenderer；SceneFrame3D；SceneDrawItem3D TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/SceneRendererDriver3D.kt` [partial] — 纯 JVM 帧驱动：Scene3D+相机+视口→SceneFrameBuilder→SceneRenderer.draw。 入口：SceneRendererDriver3D TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/SceneTextTextureSpec.kt` [partial] — 3D 文字贴图声明式样式（对齐/字号/颜色/描边/阴影/行距等）与栅格化规格。 入口：SceneTextTextureSpec；SceneTextAlign TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/SceneUiPanel3D.kt` [partial] — 3D UI 面板显示状态（VISIBLE/HIDDEN/EXTRACTED）/命中区/PageSpec 面板校验与缓存 key。 入口：SceneUiPanel3D；SceneUiPanelDisplayState；SceneUiPanelHitRegion TODO：仅核对声明；依赖 core/ui PageSpec。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/Portal3D.kt` [partial] — 传送门矩形框局部/世界坐标、局部→世界变换（portal 接口草稿）。 入口：PortalFrame TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/PortalTraversal.kt` [partial] — portal 穿透状态/步骤/防环（穿过层数与历史）。 入口：PortalTraversalState；PortalTraversalStep TODO：仅核对声明。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/ArticlePlacement3D.kt` [partial] — 文章在 3D 画布的姿态类别（VERTICAL/FLOOR/FREE）与摆放变换数据。 入口：ArticlePlacement3D；ArticlePlacementMode TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/InfinityField.kt` [partial] — ∞ 盒子阵列 142 槽纯数据（film gate 坐标/四元数/unitScale）。 入口：InfinityField；InfinitySlot3D TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/InfinityMotionSpec.kt` [partial] — ∞ 阵列运动规律参数（自转/lean/crane 窗口，对齐 RhineLabFilm），可 JSON 化。 入口：InfinityMotionSpec TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/InfinityScene.kt` [partial] — ∞ 阵列纯 JVM 组装：槽位+运动+时间→Scene3D→SceneFrame3D；filmCamera。 入口：InfinityScene TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/core/scene3d/InfinityTextZone.kt` [partial] — ∞ 原版 archive-cassette 盒面文字区定义（本地坐标范围）。 入口：InfinityTextZone；InfinityTextZones TODO：仅核对文件头。

## `core-action` · 底部工具动作层（EditorAction/BuiltInActions）

- 状态：`verified`（核对：B237）
- 职责：统一 EditorAction 接口/注册表/动作 id 与内置样式动作（B/I/U/中划线/阴影/字色/清色/透明/字号减增/字号/引用/段距/纸底/去纸底/清格式/撤销/重做）；面板按钮、AI、快捷键共用同一执行入口。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/core/action/*.kt`
- 测试归属（scope.owns_tests）：`app/src/test/java/com/sideroca/shinian/core/action/*.kt`
- 允许依赖 / 依赖方向：`core/edit（EditorSession 应用/待用样式）`, `core/model TextStyle`
- 禁止依赖 / 约束：不 import android.*；动作层不直接读写 UI/Settings
- 先读入口：`app/src/main/java/com/sideroca/shinian/core/action/EditorAction.kt`
- 测试契约：
  - **动作层 id/状态/执行**：`app/src/test/java/com/sideroca/shinian/core/action/*.kt` — 每个内置动作的选中/启用状态与执行结果（有选区改选区，无选区存 pendingStyle）。

### 文件

- `app/src/main/java/com/sideroca/shinian/core/action/EditorAction.kt` [verified] — EditorAction 接口、EditorActionRegistry、EditorActionIds、BuiltInActions 内置样式/撤销动作；arg 传递参数卡/脚本数值。 入口：EditorAction；EditorActionRegistry；EditorActionIds；BuiltInActions.registry 不变量：无选区走 applyOrStoreStyle 待用样式；有选区改范围样式；所有 id 唯一；不支持的动作 arg 返回 false 不改状态 测试：EditorActionTest

## `core-ai` · AI 请求/流式解析/厂商预设纯 JVM 客户端层

- 状态：`partial`（核对：B237）
- 职责：AI 聊天纯 JVM 网络/协议层：OpenAI 兼容 HTTP 客户端、多厂商配置与请求体构建、SSE/流式解析、厂商预设与思考档位；不依赖 Android。仅核对文件头/声明/测试映射。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/core/ai/*.kt`
- 测试归属（scope.owns_tests）：`app/src/test/java/com/sideroca/shinian/core/ai/*.kt`
- 允许依赖 / 依赖方向：`仅 Kotlin stdlib / java.net（自带轻量 JSON 解析，不依赖 org.json）`
- 禁止依赖 / 约束：不 import android.*；不直接读写笔记数据
- 先读入口：`app/src/main/java/com/sideroca/shinian/core/ai/AiHttpClient.kt`, `app/src/main/java/com/sideroca/shinian/core/ai/AiRequestBuilder.kt`, `app/src/main/java/com/sideroca/shinian/core/ai/AiStreamParser.kt`
- 测试契约：
  - **AI HTTP/请求适配/流解析**：`app/src/test/java/com/sideroca/shinian/core/ai/*.kt` — 请求 URL/头部/工具调用/流式 chunk 解析与错误。

### 文件

- `app/src/main/java/com/sideroca/shinian/core/ai/AiHttpClient.kt` [unverified] — AI HTTP 客户端与连接测试（流式回调/取消/错误结果）。 入口：AiHttpClient；ConnectionTestResult TODO：仅核对文件头/声明，未逐行读。
- `app/src/main/java/com/sideroca/shinian/core/ai/AiProviderConfig.kt` [unverified] — AI 运行时配置（baseUrl/chatCompletionsUrl 规范化、thinking/temperature 等）。 入口：AiProviderConfig TODO：仅核对声明。
- `app/src/main/java/com/sideroca/shinian/core/ai/AiRequestBuilder.kt` [unverified] — OpenAI 兼容消息/tool_calls 请求体构建与厂商参数映射。 入口：AiRequestBuilder；AiMessage；AiToolCall TODO：仅核对声明。
- `app/src/main/java/com/sideroca/shinian/core/ai/AiStreamParser.kt` [unverified] — 流式响应解析（token 增量/tool_calls/usage/错误）。 入口：AiStreamParser；AiUsage TODO：仅核对声明。
- `app/src/main/java/com/sideroca/shinian/core/ai/ProviderPresets.kt` [unverified] — 厂商预设列表/思考档位选项。 入口：ProviderPreset；ThinkingLevelOption TODO：仅核对声明。

## `core-data` · 存档/迁移/恢复/纯文本/备份保留策略

- 状态：`verified`（核对：B237）
- 职责：Article v2 JSON 编解码（含 footprint/anchor/flowRegions/flowBreaks/flowBlockRegions）；旧 RichText JSON 一次性无损迁移；损坏文章纯文本恢复；摘要/搜索/分享纯文本导出；自动备份只留最新策略。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/core/data/*.kt`
- 测试归属（scope.owns_tests）：`app/src/test/java/com/sideroca/shinian/core/data/*.kt`
- 允许依赖 / 依赖方向：`core/model`, `core/flow（Codec 解析）`, `org.json（Android 自带 JSON）`
- 禁止依赖 / 约束：不 import android.*（仅 org.json）；迁移/恢复不得丢失可读文字；损坏不把整段 JSON 当正文
- 先读入口：`app/src/main/java/com/sideroca/shinian/core/data/ArticleCodec.kt`, `app/src/main/java/com/sideroca/shinian/core/data/LegacyRichTextMigration.kt`, `app/src/main/java/com/sideroca/shinian/core/data/ArticleRecovery.kt`
- 测试契约：
  - **编解码/迁移/恢复/纯文本/兼容**：`app/src/test/java/com/sideroca/shinian/core/data/*.kt` — v2 roundtrip、旧 v2 兼容、旧 RichText 迁移不丢字、纯文本含折叠/公式/媒体占位、非法/损坏回退。

### 文件

- `app/src/main/java/com/sideroca/shinian/core/data/ArticleCodec.kt` [verified] — 终局保存格式 v2 唯一编解码：Article/blocks(text+spans+objects/media/pageBreak)/streams(home)/mediaPlacement(含 footprint/anchor)/flowRegions/flowBlockRegions/flowBreaks；decode 时 sanitize 断点与归属。 入口：ArticleCodec.encode；ArticleCodec.decode 不变量：formatVersion=2；旧字段缺失给默认值；坏 JSON 返回 null 不崩；decode 清理不存在/非法引用；不丢可解析文字；encode 根字段：formatVersion=2,id,title,order,blocks(按 order 再补未在 order 的 blocks),streams(anchor/home/blockIds),media(placement 全字段; footprint 非空才写; anchorBlock/offset 非空才写)，非空才写 flowRegions(FlowRegionCodec)、flowBlockRegions、flowBreaks；encodeStyle 写 fontScale/quoteIndent/bold/italicSkew/underline/strike/shadow/color(null写成JSONObject.NULL)/alpha/paragraphSizeHint/paperColor/paperHeightPct/paperAutoExclude/paragraphGapPx/fontFamily/underlineColor/underlineOffsetEm/underlineWidthEm/glyphAdjust 非默认字段；decode 时 blocks 以 id 建 LinkedHashMap；stream 缺 homeX0/X1 则 home=null；media 缺省值同旧版；flowBlockRegions 用 FlowBlockRegionMaintenance.sanitize；flowBreaks 用 FlowBreakMaintenance.sanitize；flowRegions 由 FlowRegionCodec.decode 过滤非法；parseFootprint 读 fillRule/crop[4]/rings[[[x,y]...]]，sanitized 失败返回 null 测试：ArticleCodecTest；LegacyV2JsonBackCompatTest；FlowBlockRegionCodecTest；ContourCodecTest
- `app/src/main/java/com/sideroca/shinian/core/data/LegacyRichTextMigration.kt` [verified] — 旧 RichText JSON → Article 一次性只读迁移：文字/样式/媒体/折叠/公式/链接/音频/多页迁移；坏 span 跳过不吞全文。 入口：LegacyRichTextMigration.migrate；Options；MediaSizeProvider 不变量：正文绝不丢；旧媒体缺空间信息给默认位置；单条 span 损坏不影响其余；支持多页 \f 拆页与页内对象迁移；空 legacyJson 返回 emptyArticle（单流空块）；多页文本用 \f(换页符)拆页并偏移/裁剪 span 到页内；单条坏 span 只跳过该条，不能吞整篇；能识别：文本+样式区段、媒体（旧 width/lines/源路径）、折叠/公式/链接/音频 object、分页；旧媒体缺尺寸用 MediaSizeProvider 补像素高度，否则给默认占位 测试：LegacyRichTextMigrationTest；MigrationGapsTest；LegacyV2JsonBackCompatTest 拆分建议：477 行迁移规则集中；后续可拆多页/行内对象/媒体子函数，但属一次性兼容保持稳定。
- `app/src/main/java/com/sideroca/shinian/core/data/ArticlePlainText.kt` [verified] — 从 Article 生成摘要/搜索/分享纯文本：按 logicalOrder 输出文字块（展开折叠隐藏内容、公式 $tex$、跳转标签、音频标题）+ 媒体/分页占位；不用于保存。 入口：ArticlePlainText.plain 不变量：不修改文档；折叠/公式内容可搜索/导出；媒体有可识别占位；按 logicalOrder 输出：TextBlock 逐 object 替换——fold 输出 hidden（若像 JSON 取 optString(t)）；math 行内 $tex$/块级 $$ tex $$；link 输出 label；audio 输出 title；media_fold 按 kind 输出媒体占位；其它 title/label/text/▢；MediaBlock 输出 ［图片］/［动态图］/［视频］/［音频］；PageBreakBlock 输出换行；不用于保存/不修改 Article 测试：ArticlePlainTextTest；BugfixRegressionTest
- `app/src/main/java/com/sideroca/shinian/core/data/ArticleRecovery.kt` [verified] — v2 JSON 损坏/版本不支持时纯数据恢复：解析 blocks 中 text 块拼纯文本，失败用正则捞 text 字段；兜底提示而非显示 JSON。 入口：ArticleRecovery.recoverPlainText 不变量：尽量保住文字；恢复结果为单流文章；不抛异常 测试：LegacyV2JsonBackCompatTest
- `app/src/main/java/com/sideroca/shinian/core/data/AutoBackupRetention.kt` [verified] — 自动备份保留策略：按最新优先只保留第 1 份，删除其余索引。 入口：AutoBackupRetention.keepIndexes 不变量：最新 1 份永远保留；空列表安全；纯函数 TODO：自动备份保留策略由根目录 Backup 流程调用；当前无独立单测，后续可补。

### 备注

- v2 是唯一保存格式（含格式版本 formatVersion=2）；ArticleCodec.decode 坏 JSON/版本不符返回 null，绝不当旧格式乱迁移；NoteArticleLoader 负责 v2 失败→ArticleRecovery 纯文本恢复并保留原 raw 备份。
- 文字守恒优先于样式：迁移/恢复/解码不能因坏 span/坏对象/未知字段丢整段文字；测试用 LegacyV2JsonBackCompatTest/ArticleCodecTest/ArticlePlainTextTest 守住。

## `core-edit` · 编辑会话与选区/样式/搜索/性能计数

- 状态：`verified`（核对：B237）
- 职责：编辑器核心状态机 EditorSession（Article 修改、撤销/重做、光标/选区、样式应用、插入/删除/媒体/flow 区域/页面/清理/缩进/折叠/搜索定位/窄列恢复）；选区数学/高亮/手柄；智能选词；自动配对；文本清理；样式区间操作；标题/长按/搜索辅助纯 JVM 逻辑与性能计数。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/core/edit/*.kt`
- 测试归属（scope.owns_tests）：`app/src/test/java/com/sideroca/shinian/core/edit/*.kt`
- 允许依赖 / 依赖方向：`core/model`, `core/layout`, `core/flow`, `core/media`, `core/data（折叠快照编解码）`
- 禁止依赖 / 约束：不 import android.*；不直接依赖 editor/UI/Settings
- 先读入口：`app/src/main/java/com/sideroca/shinian/core/edit/EditorSession.kt`, `app/src/main/java/com/sideroca/shinian/core/edit/SelectionMath.kt`, `app/src/main/java/com/sideroca/shinian/core/edit/TextStyleOps.kt`, `app/src/main/java/com/sideroca/shinian/core/edit/SmartSelection.kt`
- 生命周期 / 关键流程：EditorSession 是文档唯一可变状态：所有编辑先 pushUndo 快照（最多 100）→ 改 Article 不可变副本 → revision 自增；layout() 调 ArticleLayout/FlowPageAdapter（Flow 页）并缓存 PageLayoutResult；undo/redo 恢复 Snapshot 并失效布局缓存。
- 测试契约：
  - **会话/选区/样式/输入/回归核心测试**：`app/src/test/java/com/sideroca/shinian/core/edit/*.kt` — 插入/删除/IME/样式/选区/媒体/flow 切换/折叠/页面事务与恶性 bug 回归；纯 JVM（部分用 org.json 时 Robolectric）。

### 文件

- `app/src/main/java/com/sideroca/shinian/core/edit/EditorSession.kt` [verified] — 编辑器核心会话（约 3700 行）：持有 Article/caret/selection/pendingStyle/textDefaults/undo-redo/revision；实现文本/换行/IME 输入、虚拟光标物化、选区删除、样式默认、flow 区域/锚点/排序/归属、媒体插入/删除/移动缩放碰撞、删页/拆页、清理/缩进/折叠展开、搜索选区/旧窄列恢复/FlowBreak 维护/布局缓存。 入口：EditorSession.insertText；insertNewline；insertAutoPairedText；deleteBackward/deleteForward/deleteSelection；insertMedia；deleteMediaBlock；updateMediaPlacement；applyOrStoreStyle；expandFold；addFlowRegion/replaceFlowRegion/removeFlowRegion；layout；undo/redo 不变量：所有实际文档变更入撤销栈一次；无变化不塞空 undo；undo/redo 继续增加 revision；文字不丢：删除/合并/拆分同步 spans/objects/anchors/flowBreaks/flowBlockRegions；simpleFlow 删媒体不合并流/清 home；删媒体按 anchor 还原光标；flow 页媒体不挤压文字、段中两字间拒插媒体；折叠占位符直接删除还原隐藏内容（一次 undo）；old multi-narrow-column 默认不自动合并，需显式 recoverNarrowColumns 测试：EditorSessionTest；BugfixRegressionTest；CoreMalignantBugTest；EditorFuzzTest；ContourEditorFuzzTest；EditorSessionReliabilityTest；FlowCapacityAndUndoTest；PageTransactionConsistencyTest 拆分建议：3695 行超大职责混杂：建议拆为 SessionCore(状态/事务/undo)、TextEditOps、StyleOps、MediaOps、FlowRegionOps、PageOps、折叠/搜索工具；方法多且互相共享私有状态，拆分需谨慎分批并保持测试。
- `app/src/main/java/com/sideroca/shinian/core/edit/SelectionMath.kt` [verified] — 选区范围/顺序计算：逻辑顺序/同一流优先、跨块范围 textRanges、mediaIds、跨媒体光标吸附 caretBefore/AfterBlock、选中文字颜色统计 textColorStats（多色/默认色/去重顺序）。 入口：SelectionMath.textRanges；ordered；mediaIds；textColorStats；selectedTextColors 不变量：同一文字流内按流内 blockIds 顺序，不把别的流块带入；颜色统计跳过换行、按首次出现去重、默认色 null 单列 测试：SelectionSafetyTest；SelectionColorStatsTest；SelectionHighlightTest
- `app/src/main/java/com/sideroca/shinian/core/edit/SelectionHighlight.kt` [verified] — 选区高亮纯几何：按 glyph 生成连续横条、跨行合并、整行选中延伸到行右缘。 入口：SelectionHighlight.rects 不变量：相邻选中行纵向无缝；字距空隙合并；行内对象不拆坏 测试：SelectionHighlightTest
- `app/src/main/java/com/sideroca/shinian/core/edit/SelectionHandles.kt` [verified] — 选区两端手柄几何（起点/终点），绘制与触摸命中同一份坐标；跨页只返回当前页可解析手柄。 入口：SelectionHandles.resolve；SelectionHandle.hit 不变量：手柄位置由 CaretGeometry 解析，不另算一套 测试：SelectionHandleStyleTest
- `app/src/main/java/com/sideroca/shinian/core/edit/SmartSelection.kt` [verified] — 长按智能选区：URL/邮箱/手机号/中文人名启发式 > ICU 分词 > 旧单字回退；行内裁剪/扩选到段/块/句子段落范围/链接识别与 URL 规范化。 入口：SmartSelection.rangeAt；clampToLine；expand；linkKind；normalizeUrl 不变量：长按默认上限 40 字/不跨视觉行；实体识别优先；不修改文本 测试：SmartSelectionTest
- `app/src/main/java/com/sideroca/shinian/core/edit/WordSelection.kt` [verified] — 旧选词回退：英文/数字连续词，CJK/标点单字。 入口：WordSelection.rangeAt 不变量：空块返回 0..0；offset 夹紧 测试：WordSelectionTest
- `app/src/main/java/com/sideroca/shinian/core/edit/TextStyleOps.kt` [verified] — 区间样式操作：styleAt 合并、applyStyleRange 规范切段变换、clipPrefix/clipSuffix、deleteRanges、concatWithShift；样式与行内对象随编辑平移。 入口：TextStyleOps.styleAt；applyStyleRange；deleteRanges；concatWithShift 不变量：输出不重叠规范区间、默认样式不落盘；对象/span 区间不越界 测试：BugfixRegressionTest；InlineObjectEditTest；TextDefaultsTest
- `app/src/main/java/com/sideroca/shinian/core/edit/TextCleanup.kt` [verified] — 文本清理规则（整理空格/删零宽控制字符/删全部半角空格）纯计算待删区间。 入口：TextCleanupMode；TextCleanup.rangesToDelete 不变量：只返回字符删除区间，不直接改块 测试：TextCleanupIndentTest
- `app/src/main/java/com/sideroca/shinian/core/edit/EditInvariants.kt` [verified] — 编辑不变量检查（fuzz/debug）：Article.validate + 页面非换行字符覆盖 + 媒体尺寸有限 + 光标可解析。 入口：EditInvariants.check 不变量：返回空列表=通过；不修改状态 测试：EditorFuzzTest；ContourEditorFuzzTest
- `app/src/main/java/com/sideroca/shinian/core/edit/AutoPairRules.kt` [verified] — 中英文括号/引号自动配对表与反查（开→闭、是否闭合、是否成对）。 入口：AutoPairRules.closingFor；isClosing；isPair 不变量：纯数据，跨输入法一致 测试：AutoPairTest；ImeAutoPairViewTest
- `app/src/main/java/com/sideroca/shinian/core/edit/ArticleSearch.kt` [verified] — 正文搜索纯 JVM：按 logicalOrder 扫描 TextBlock、大小写选项、摘要片段与关键词偏移、显式字色标记、跳过行内对象占位、选区跳转端点和摘要高亮范围。 入口：ArticleSearch.findAll；snippetFor；selectionFor；snippetHighlight 不变量：结果按 logicalOrder 顺序；跳过占位对象内部；摘要换行压空格 测试：ArticleSearchTest
- `app/src/main/java/com/sideroca/shinian/core/edit/EditorPerfCounters.kt` [verified] — 编辑器轻量性能计数（默认关闭）：layout/draw 次数与耗时、styleLookups、measure 命中/未命中、requestLayout 次数/跳过、Picture 命中、chrome-only 刷新。 入口：EditorPerfCounters 不变量：enabled=false 时近零开销；单线程/主线程使用；仅供诊断测试 测试：EditorPerformanceTest
- `app/src/main/java/com/sideroca/shinian/core/edit/NarrowColumnRecovery.kt` [verified] — 旧版误点产生的窄列显式恢复工具：只诊断候选、按最宽流合并计划、纯函数应用；默认不自动合并。 入口：NarrowColumnRecovery.candidates；planMerge；apply 不变量：目标必须是最宽流；合并保 logicalOrder；不改文字块内容；无 merged 返回 null 测试：NarrowColumnRecoveryTest
- `app/src/main/java/com/sideroca/shinian/core/edit/SelectionQuickTools.kt` [verified] — 长按选区第一面板常用三按钮解析/编码：偏好优先、使用频次补齐、默认字距/字体/清理；只允许选区有意义候选。 入口：SelectionQuickTools.resolve；parseUsage；parsePreferred 不变量：最多 3 个；过滤不可用/非候选；编码可往返 测试：SelectionQuickToolsTest；EditorPolishSettingsTest

## `core-flow` · 手画文字区域内核（FlowRegion/FlowLayoutEngine/FlowPageAdapter/AI 命令）

- 状态：`verified`（核对：B237）
- 职责：手画文字区域核心架构：FlowRegion rings/洞/order/mode/anchors/markers/flowFrame 数据与几何；FlowGraph 顺序/链接/环检测；FlowLayoutEngine 多 run/跨块/FlowBreak/锚点/固定容量 pending/任意流向排版；FlowPageAdapter 真实页面混合适配/命中/光标 hints；SketchCorrection/SketchRegularizer 手绘纠正；FlowRegionCodec 持久化；FlowCommandHandler AI 同源命令。纯 JVM（Codec/Command 用 org.json）。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/core/flow/*.kt`
- 测试归属（scope.owns_tests）：`app/src/test/java/com/sideroca/shinian/core/flow/*.kt`
- 允许依赖 / 依赖方向：`core/model`, `core/layout（复用 StreamLineShaper/BlockTextIndex/TextRegion 等）`, `core/edit（EditorSession 仅命令/会话层）`, `org.json（Codec/Command）`
- 禁止依赖 / 约束：不 import android.*；媒体不参与 FlowLayoutEngine 重排；媒体冲突只报告（FlowMediaConflict）；不修改 SimpleMediaAreaSolver
- 先读入口：`app/src/main/java/com/sideroca/shinian/core/flow/FlowRegion.kt`, `app/src/main/java/com/sideroca/shinian/core/flow/FlowLayoutEngine.kt`, `app/src/main/java/com/sideroca/shinian/core/flow/FlowPageAdapter.kt`, `app/src/main/java/com/sideroca/shinian/core/flow/FlowCommandHandler.kt`
- 生命周期 / 关键流程：FlowRegion/rings+flowFrame → FlowGraph.resolve 生成 sequences（story）→ FlowPageAdapter.layout：只有显式 flowBlockRegions/__flow_ 流进入 flow story，其余旧文字媒体走 legacy ArticleLayout；每 story 用 FlowLayoutEngine.layoutSequence 排版（FlowFrameSpace 转换流向/ribbon 坐标）→ 适配为 PageLayoutResult 给旧渲染/IME；命中 FlowPageAdapter.hit 顺序：媒体 footprint→flow 真字形→legacy 真文字→flow ghost/区域空白→legacy 兜底。
- 测试契约：
  - **Flow 区域/图/锚点/断点/纠错/布局/适配/命令/容量**：`app/src/test/java/com/sideroca/shinian/core/flow/*.kt` — 区域合法性与几何、顺序图、锚点行网格、FlowBreak 维护、SketchCorrection 三档、FlowLayoutEngine 文字守恒/固定容量/撤销、FlowPageAdapter 混合归属/命中、任意流向/ribbon、命令 revision/expectedRevision。

### 文件

- `app/src/main/java/com/sideroca/shinian/core/flow/FlowRegion.kt` [verified] — FlowPoint/Ring/Marker/Anchor/FlowBreak/FlowRegionMode/FlowFramePreset/FlowFrameSpec/FlowRegion 数据模型与 FlowRegionGeometry（去重/面积/自交拒绝/洞在内/even-odd spans/contains）。 入口：FlowRegion；FlowRegionGeometry.sanitize；spansAt；contains；FlowFrameSpec 不变量：rings 外环+洞 even-odd；自交/退化拒绝；洞必须在外环内；顶点不产生 glyph/span/caret；flowFrame 默认 null=横排左上→右下；referenceWidth 用于换宽缩放 x 测试：FlowRegionModelTest；FlowRegionCorrectionCodecTest；FlowFrameIntegrationTest
- `app/src/main/java/com/sideroca/shinian/core/flow/FlowGraph.kt` [verified] — 手画区域排序/连接图：按 order 与显式 nextIds 解析 sequences，检测重复 id/未知目标/环；独立区域各自一条序列。 入口：FlowGraph.resolve 不变量：显式 nextIds 优先于 order 串联；非法/环返回 errors；序列按首区域 order 排序 测试：FlowRegionModelTest；FlowPageAdapterTest
- `app/src/main/java/com/sideroca/shinian/core/flow/FlowFrame.kt` [verified] — 任意流向数学：FlowVec/FlowFrame(page↔flow 仿射/剪切/极值角)与 FlowRibbonPath(s,t 弧长投影/采样/带状轮廓)。 入口：FlowFrame；FlowFrame.toFlow/toPage；FlowRibbonPath.sample/project 不变量：默认 HORIZONTAL_LTR identity；退化行列式安全回退 测试：FlowFrameTest；FlowFrameIntegrationTest
- `app/src/main/java/com/sideroca/shinian/core/flow/FlowFrameSpace.kt` [verified] — FlowRegion 与流向坐标适配：把 rings/anchors 映射到 flow 空间排版，再把 FlowLine/FlowGlyphBox/FlowCaret 映射回页面坐标；竖排交换轴 measurer；默认横排 identity 零变化。 入口：FlowFrameSpace.of；pageToFlow/flowToPage；mapLine/mapCaret；measurerFor 不变量：默认横排零变化；非法/空 ribbon 安全退回横排；非 identity 时页面坐标字段同步 测试：FlowFrameIntegrationTest；FlowFrameEditingEdgeTest；FlowPageAdapterTest
- `app/src/main/java/com/sideroca/shinian/core/flow/FlowLayoutEngine.kt` [verified] — 手画区域排版内核：复用 StreamLineShaper；多 span/run、跨块、FlowBreak、FlowAnchorPlan chunks、固定容量 pending/overflow、AUTO_GROW（默认关）、ghost line/caret、行网格/流向 frames；FlowEditRules 光标解析/run 归属。 入口：FlowLayoutEngine.layoutSequence；layoutFromPending；estimateRegionGrid；FlowEditRules.resolveCaret；FlowLayoutResult.hitCaretAt 不变量：固定容量：区域外/超容量文字进 pending 不硬裁、不跳过字符；FlowBreak 不回流前段；锚点非法不静默回退（ghost/errors）；行高按整行实际字形；媒体不参与重排 测试：FlowLayoutAndRuleTest；FlowCapacityAndUndoTest；FlowAnchorPlanTest；FlowFrameTest；FlowRegionCorrectionTest 拆分建议：977 行核心排版+数据类+FlowEditRules 混在一文件，建议后续把数据类/Frame 适配/FlowEditRules 拆出，核心 layoutInternal 保留。
- `app/src/main/java/com/sideroca/shinian/core/flow/FlowPageAdapter.kt` [verified] — 真实页面 adapter：按 FlowGraph sequences 分 story；显式 flowBlockRegions/__flow_ 流归属；未归属旧文字/媒体走 legacy ArticleLayout 原地；FlowLine/run 适配 LineBox/PageLayoutResult；命中/光标 hints/媒体冲突/regionFrames。 入口：FlowPageAdapter.layout；FlowPageAdapter.hit；withCaretHints；FlowAdapterGeometry 不变量：不追溯吞并旧文字：仅显式归属/__flow_ 流进 flow；命中顺序：媒体真实轮廓→flow 真字形→legacy 真文字行→flow ghost/空白→legacy 兜底；固定区域容量 pending；媒体冲突只报告 测试：FlowPageAdapterTest；FlowMediaNoSqueezeTest；FlowFrameIntegrationTest；FlowCapacityAndUndoTest
- `app/src/main/java/com/sideroca/shinian/core/flow/FlowAnchorPlan.kt` [verified] — 流动锚点行网格与计划：FlowRegionLineGrid（前端/AI/plan 统一网格）、按 order 认领同行不重叠区间+未认领自然尾、结构/整行带/行网格校验、吸附与任意流向映射。 入口：FlowRegionLineGrid；FlowAnchorPlan.plan；validate；validateStructure；snapAnchorPoint 不变量：有锚点非法必须报错不静默回退；同行锚点 x 不重复；行带不纵向重叠；锚点须对齐区域顶+整数倍行高 测试：FlowAnchorPlanTest；FlowAnchorGridTest；FlowCommandHandlerTest
- `app/src/main/java/com/sideroca/shinian/core/flow/FlowBreakMaintenance.kt` [verified] — FlowBreak（段内跳段结构断点）与文本编辑同步：afterEdit/afterDeletedRanges/remapOnMerge/remapOnSplit/sanitize/addBreak。 入口：FlowBreakMaintenance.afterEdit；sanitize；remapOnSplit；addBreak 不变量：断点只保留 1..len-1、不贴换行、不在对象内部；去重；跨块删除/拆分同步映射 测试：FlowBreakMaintenanceTest
- `app/src/main/java/com/sideroca/shinian/core/flow/FlowBlockRegionMaintenance.kt` [verified] — flowBlockRegions（文字块→FlowRegion 归属）生命周期维护：merge/split/cross-block delete/copy/sanitize。 入口：FlowBlockRegionMaintenance.onMerge；onCrossBlockDeleteMerge；onSplit；onCopy；sanitize 不变量：只保留存在且为文字块的归属、regionId 必须存在；拆分跨页不继承旧页 region 测试：FlowBlockRegionMaintenanceTest；PageTransactionConsistencyTest
- `app/src/main/java/com/sideroca/shinian/core/flow/FlowMediaConflict.kt` [verified] — 媒体与手画区域重叠检测：只报告 Hit(regionId,blockId,pageIndex)，绝不挪媒体/改文字。 入口：FlowMediaConflict.find 不变量：只读纯几何；媒体与文字区域互不控制 测试：FlowMediaNoSqueezeTest；FlowPageAdapterTest
- `app/src/main/java/com/sideroca/shinian/core/flow/FlowRegionCodec.kt` [verified] — FlowRegion JSON 编解码：rings/order/mode/start/end/nextIds/markers/hiddenVertices/referenceWidth/anchors/sourceStroke/correctionMode/flowFrame。 入口：FlowRegionCodec.encode/decode 不变量：解码后 FlowRegionGeometry.sanitize 过滤非法；坏字段安全回退 测试：FlowRegionCorrectionCodecTest；FlowBlockRegionCodecTest；ArticleCodecTest
- `app/src/main/java/com/sideroca/shinian/core/flow/FlowRegionCorrection.kt` [verified] — 三档纠正与 FlowRegion 单一真相接入：sourceStroke 永不改，按 correctionMode 派生 effectiveRings/rings，面积派生计算；提供 correct/createFromStroke/area/contains。 入口：FlowRegionCorrection.correct；createFromStroke；area 不变量：sourceStroke 不丢；切换档只重建 effective rings；失败返回 null 保持旧状态；面积不存死值 测试：FlowRegionCorrectionTest；FlowRegionCorrectionCodecTest；FlowCorrectionCommandTest
- `app/src/main/java/com/sideroca/shinian/core/flow/SketchCorrection.kt` [partial] — 三档手绘纠正算法：FILL 网格填满并集矩形组件、POLYGONIZE 去重/闭合/轻度 RDP、RAW 原样直线边；输出 components/area/cell 统计。 入口：SketchCorrectionMode；SketchCorrectionOptions；SketchCorrection.correct 不变量：原始 sourceStroke 永不改；自交标记；FILL 多连通组件取主组件+洞 测试：SketchCorrectionTest；FlowRegionCorrectionTest TODO：本轮未逐行复核 FILL/POLYGONIZE 算法细节，仅核对接口与测试契约；后续细化边界。
- `app/src/main/java/com/sideroca/shinian/core/flow/SketchRegularizer.kt` [partial] — 手绘形状规整：歪矩形→矩形、歪三角→三角形、圆/椭圆→Ellipse、凹形/多边形保留；自交拒绝；marker 顶点编号跟随。 入口：SketchPrimitive；SketchRegularizer 不变量：失败不破坏原图；凹形不被硬纠正为矩形；编号随顶点 测试：SketchCorrectionTest；FlowRegionModelTest TODO：仅核对 KDoc/入口；未逐行复核吸附阈值。
- `app/src/main/java/com/sideroca/shinian/core/flow/FlowCommandHandler.kt` [verified] — AI/脚本与用户共用 Flow 语义层：flow.state/list/layout 只读；create_region/update_region/delete_region/set_order/set_anchors/create_anchor/assign_block/set_caret/set_correction/set_markers/hidden_vertices/clear_breaks/sanitize 写命令；expectedRevision/stale_revision。 入口：FlowCommandHandler.execute；state；layoutJson 不变量：写命令先校验 expectedRevision；非法输入不改 Article/不入 undo；批量 order 原子一次 undo；响应带 revision 测试：FlowCommandHandlerTest；FlowCorrectionCommandTest；FlowCommandExtraTest

## `core-layout` · 排版内核（legacy/simpleFlow/轮廓几何/光标命中）

- 状态：`verified`（核对：B237）
- 职责：文章文字排版几何：媒体切出的文字区域、行/字形、光标槽与点击命中；旧 LEGACY_RECT 与 POLYGON_V2/simpleFlow 固定横向列、保留列让位、pending 恢复流；媒体轮廓障碍扫描。纯 JVM。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/core/layout/*.kt`
- 测试归属（scope.owns_tests）：`app/src/test/java/com/sideroca/shinian/core/layout/*.kt`
- 允许依赖 / 依赖方向：`core/model`, `core/edit 仅部分工具/计数（TextStyleOps/EditorPerfCounters）`, `被 core/edit/flow/editor 使用`
- 禁止依赖 / 约束：不 import android.*；不反向依赖 editor/core.flow？FlowLayoutEngine 复用 StreamLineShaper 属允许方向
- 先读入口：`app/src/main/java/com/sideroca/shinian/core/layout/ArticleLayout.kt`, `app/src/main/java/com/sideroca/shinian/core/layout/LayoutModels.kt`, `app/src/main/java/com/sideroca/shinian/core/layout/StreamLayoutEngine.kt`, `app/src/main/java/com/sideroca/shinian/core/layout/StreamLineShaper.kt`
- 生命周期 / 关键流程：排版入口：ArticleLayout.layout（LEGACY_RECT 或转 ContourArticleLayout）→ TextRegions/ContourRegions 生成区域 → StreamLayoutEngine 逐流排版（StreamLineShaper 行 shaping，TextBlockIndex 查样式/对象，MemoizingTextMeasurer 测量）→ PageLayoutResult（hitTest/caretSlots/resolveCaret）。
- 关键流程：ArticleLayout.layout 或 ContourArticleLayout.layout（layoutMode!=LEGACY_RECT）→ TextRegions/ContourRegions 由媒体轮廓生成可写区域；每条 TextStream 用 home/column 在 fixedBase 里定 x 区间，simpleFlow 计算 reserved 保留列让位后用 extendSimpleRegion(RegionGeometry) 向下延伸；StreamLayoutEngine 用 StreamLineShaper 逐行消费 fragments（TextBlockIndex 查 style/object，MemoizingTextMeasurer 测宽），剩余片段进 pending/回退；最后生成 PageLayoutResult（含 hitTest/caretSlots/resolveCaret 与 synthetic 空流）。
- 测试契约：
  - **布局/轮廓/simpleFlow/保守兼容**：`app/src/test/java/com/sideroca/shinian/core/layout/*.kt` — 排版几何、文字守恒、光标解析/命中、字幕轮廓/旋转不涨行高、虚拟光标与真实光标同高；不依赖 Android。

### 文件

- `app/src/main/java/com/sideroca/shinian/core/layout/ArticleLayout.kt` [verified] — 文章多流排版入口：媒体切区域/文字流归属/home 识别/回退拓扑/续排链；simpleFlow 固定列、reserved 保留列让位、pending __recover 恢复流；LEGACY 兜底 __overflow 流。 入口：ArticleLayout.layout；ArticleBuilder.singleStream 不变量：文字不丢：非 simpleFlow 兜底 overflow；simpleFlow pending 有全宽恢复流；simpleFlow 同 x 列栈式向下不重叠、reserved 列仅非空白内容才挤压；旧 LEGACY_RECT 坐标逐值兼容；simpleFlow 固定列：home 有 x0/x1 时以 home x 范围为 base；没有 home 用 region；reserved 列只统计有非空白文字/对象的流，且 0.5<width<contentWidth-0.5；列优先级按 home.y0/起始 y 与文档顺序，后列/更晚起始列优先占位，旧整行流给右侧列让 x 空间；simpleFlow 同 x0/x1 多流用 stackKey 栈式向下，不能叠同 y；非 simpleFlow 才有 continuationRegions 顶部整行→侧列→下方整行链与 __overflow 兜底；simpleFlow 不生成 __overflow；若仍有 pending 用满宽 __recover_<page>_<block> 流排到全页底部；simpleFlow 会为未被 Claim 的区域生成 __empty_<page>_... 合成空流（点击空白有虚拟光标）；满宽媒体仅在 !simpleFlow 时强制 x=0；simpleFlow 改面积保持媒体 x/y 不动；blockMediaBreaks 只在 ContourArticleLayout 传：媒体 anchorBlockId 指向块且 anchorOffset 恰在空段落(前后都是换行/块边界)时独占该空段，后续段落从 bottomY+video gap 开始 测试：ArticleLayoutTest；SimpleFlowTest；LayoutGoldenCompatibilityTest；CoreMalignantBugTest；TextFlowConservationTest 拆分建议：与 ContourArticleLayout 有大段公共逻辑（区域分配/回退/拓扑/兜底/合成流），建议抽共享 ArticleLayoutCore；569 行尚可但重复维护风险高。
- `app/src/main/java/com/sideroca/shinian/core/layout/ContourArticleLayout.kt` [verified] — POLYGON_V1/V2 排版入口：ContourRegions + MediaOutline 障碍，复用 simpleFlow 固定列/保留列/恢复流与 blockMediaBreaks 块级媒体断点。 入口：ContourArticleLayout.layout 不变量：与 ArticleLayout simpleFlow 语义一致；不默认生成旧 overflow 流（simpleFlow）；轮廓模式(layoutMode!=LEGACY_RECT)入口；媒体障碍来自 MediaOutlines.fromPlacement（若 OCCUPANCY_SHAPE 或 useDisplayShapeContour）否则 rotatedOccupancyBounds 矩形；ContourRegions 按 y 切带；simpleFlow 固定列/reserved/stack/__recover/__empty 语义与 ArticleLayout 对齐（两文件有大量共享逻辑，改一处必须同步另一处或抽公共）；synthetic 空流 id 是 __empty_<page>_c<idx> 测试：IrregularLayoutTest；IrregularLayoutFuzzTest；ContourCodecAndInsertionTest；PolygonEdgeCasesTest 拆分建议：与 ArticleLayout 大量重复，建议合并共享同列/保留列/兜底逻辑。
- `app/src/main/java/com/sideroca/shinian/core/layout/ContourRegions.kt` [verified] — 轮廓区域几何与区域生成：ContourRegionGeometry 按 MediaObstacles 查询 spans/nextStartY；ContourRegions 按轮廓临界 y 切带、bandEnvelopes、合并走廊，右缘窄缝保留 caretOnly。 入口：ContourRegionGeometry；ContourRegions.compute 不变量：行带可用 span 已包含 gap；斜边带取多采样包络；太窄缝仅右缘保留 caretOnly；ContourRegions.compute 按轮廓 critical y 切带；每带 freeSpansAt(midY) 与 bandEnvelopes 多采样(y0+eps/mid/y1-eps)取 x 包络；>=minW 正常区，右缘不足 minW 为 caretOnly；贴右非满宽零宽槽；mergeCells 上下 y 相接(<=0.05)且 x 重叠>=maxWidth*75% 合并；ContourRegionGeometry: spansForBand/At 先 intersect obstacles 与 bounds；非 caretOnly 过滤 width>=minTextWidth；nextStartY 只在 criticalYs 找下一个可起行 y 测试：IrregularLayoutTest；ContourEditorFuzzTest；PolygonEdgeCasesTest
- `app/src/main/java/com/sideroca/shinian/core/layout/LayoutModels.kt` [verified] — 排版核心类型与命中：StreamLayoutConfig、TextMetrics/TextMeasurer、GlyphBox/LineBox、CaretPosition/Affinity/CaretGeometry、PageHit、PageLayoutResult(hitTest/caretSlots/resolveCaret/hasShiftedGlyphs)。 入口：StreamLayoutConfig；PageLayoutResult.hitTest；PageLayoutResult.resolveCaret；PageLayoutResult.caretSlots 不变量：simpleFlow 命中优先级：真字形>目标区域>非空行>更窄列>更近行；同行右侧远处空白转行尾（不建新列）；虚拟光标高度=最近行字形自然高（不含行距额外量/段距），与真实光标同口径；hasShiftedGlyphs 懒判断后才扫偏移字形；StreamLayoutConfig: baseLineHeight=((descent-ascent)*multiplier+extra).coerceAtLeast(1)；simpleFlow 固定横向列、不自动回退；layoutMode 默认 LEGACY_RECT；CaretPosition: blockId=null+virtualY 才是虚拟光标；flowLineIndex/flowRunIndex/flowRunStartOffset 是派生 hints 不落盘；caretSlots: 按 blockId 在全页所有流查含 offset 的行（含 startOffset/endOffset 两端）；simpleFlow 下同一行光标高度取该行 glyph 最小 ascent/最大 descent；hang 标点槽 x 收在 line.x0..x1；多槽按 rowHint→flowRunIndex→affinity(UPSTREAM=first/DOWNSTREAM=last) 选；resolveCaret 虚拟分支：top=max(virtualY,region.y0)，x=virtualX 夹 0..contentWidth（LEGACY 用 region.x0，否则 geometry.spansAt(top).x0）；虚拟高度=B237 后取最近行字形自然高(descent-ascent)，无字形用 baseMetrics 自然高（绝不再用含 lineSpacingExtra 的 LineBox.height）；hitTest 顺序：媒体 footprint 逆序遍历优先（空角/洞落文字）→ hasShiftedGlyphs 为 true 才走 PageVisualMap.hitShiftedGlyph → 选 targetRegion（simpleFlow 按 distance→-y0→width）→ simpleFlow directLine 排序：该 x 有字形优先 >属于目标region >非空行 >更窄列 >y中心近 >rowIndex；同一行右侧远处空白(lastRight+baseFontPx 之外)不落行尾而走空白横向区域逻辑；非 simpleFlow 走首条命中行；空白落点：allRegionLines 为空用 baseLineHeight 按 rowFromClick 生成虚拟行(LEGACY baseY)；有行则在 firstLine 上方落第一行行首；否则取 bottom<=y 的最近上方行 + extraRows=(y-bottom)/above.height 生成虚拟行，并用 blankClickVirtualX(span 内留 minColW=max(minTextWidth,baseFontPx))；simpleFlow 若点击 x 不在该 y 可用 span，会沿 nextStartY 向下找 32 次避免硬夹回窄列；窄到无可用 span 退回 aboveLine 行尾 测试：CaretSlotsModelTest；VirtualCaretSizeTest；SimpleFlowTest；UnifiedFootprintLayoutTest；CoreMalignantBugTest 风险/边界：simpleFlow 命中/光标规则是所有编辑器点击、选区、IME、删除的基础；任何改动要用 SimpleFlowTest/UnifiedFootprintLayoutTest/CoreMalignantBugTest/VirtualCaretSizeTest 回归，并检查同高 blank 落点/ghost/right blank 不建窄列。 拆分建议：727 行 / 96 顶层声明：混合配置、排版数据类型、CaretPosition/CaretGeometry 与 PageLayoutResult 的 hitTest/caretSlots/resolveCaret；建议把类型与命中解析拆到 PageLayoutTypes.kt / PageHitTester.kt（本轮不改代码）。
- `app/src/main/java/com/sideroca/shinian/core/layout/MediaOutline.kt` [verified] — 媒体布局轮廓与障碍：MediaOutline 扫描线点内/临界 y；MediaOutlines.fromRect/fromPlacement（用 MediaGeometry.pageFootprint 统一轮廓）；MediaObstacles freeSpans 扣除 gap 与额外保留列。 入口：MediaOutline；MediaOutlines.fromPlacement；MediaObstacles.freeSpans 不变量：行带采样只算开区间内部，贴边不误伤上下行；障碍外扩 gap 单份；MediaOutline.scanlineSpans 用 even-odd 多边形扫描线；MediaOutlines.fromPlacement 按 MediaGeometry.pageFootprint 生成轮廓，非法返回 null 由调用方回退矩形；bounds 为轮廓包围盒；MediaObstacles.freeSpans(yTop,yBottom) 行带采样避开上下边界 eps=0.001，criticalYs 包含外环+extraRects 边界，采样临界 y+中点；obstacles 用 gap 外扩，extraRects(其他流保留列)也按 gap 外扩；freeSpans 返回补集 测试：MediaInsertionContourEdgeTest；IrregularLayoutTest；MediaFootprintTest
- `app/src/main/java/com/sideroca/shinian/core/layout/MemoizingTextMeasurer.kt` [verified] — TextMeasurer 有界 LRU 缓存包装（key 码点+字号 bits+TextStyle；base 独立缓存），跨 layout 复用减少 Android Paint 测量；带命中/未命中计数。 入口：MemoizingTextMeasurer 不变量：缓存上限默认 16384；不改变任何测量结果/画质；MeasureKey=(codePoint,fontSizePx.toRawBits(),TextStyle 全字段 data class equality)；BaseKey=fontSize bits；LRU accessOrder=true 上限默认16384；base 单独缓存；缓存不改变测量结果；命中/未命中计入 EditorPerfCounters（enabled 才计数） 测试：CoreMalignantBugTest；EditorPerformanceTest
- `app/src/main/java/com/sideroca/shinian/core/layout/PageVisualMap.kt` [verified] — 纸面视觉位置↔原文位置查询：带 baselineShiftY/俯仰/旋转字形的保守视觉包围盒与偏移字形命中。 入口：PageVisualMap.hitShiftedGlyph；glyphVisualBounds 不变量：偏移字形越出行 y 带仍可命中；仅命中字形盒内；只处理有 baselineShiftY/pitchDeg/rotationDeg 的字形；glyphVisualBounds 对旋转取 AABB，pitch 保守 1.6 倍半高*1.08 半宽；hitShiftedGlyph 按 x 在字形中心左右决定 from/to 与 UPSTREAM/DOWNSTREAM 测试：GlyphAdjustTest；TextStyleLookupPerfTest
- `app/src/main/java/com/sideroca/shinian/core/layout/PunctuationRules.kt` [verified] — 闭合标点集合与可回挂规则（纯数据）：句号/逗号/问号/括号/引号/英文标点等。 入口：PunctuationRules.isClosingPunctuation；isHangable 不变量：关闭标点行首可挂上一行；不依赖 ICU/Android；CLOSING 集合：。，、；：？！…—· ）】》」』〕〗”’ )]}\"' . , ; : ! ? 等；isHangable 当前=isClosing 测试：PunctuationHangLayoutTest
- `app/src/main/java/com/sideroca/shinian/core/layout/RegionGeometry.kt` [verified] — 区域几何接口与退化矩形实现：XSpan/RegionBounds/RegionGeometry/RectRegionGeometry/XSpans 交并补/最近 span。 入口：RegionGeometry；RectRegionGeometry；XSpan；XSpans 不变量：span 闭区间；矩形退化与旧 TextRegion 逐值等价；XSpan 左闭右闭、width=x1-x0、valid>x0+0.01；XSpans.intersect 双指针；complement 合并占用区间后返回补集；RectRegionGeometry.spansForBand 在 canStartLine 时固定返回整 region（x 不随 y 收缩）；canStartLine: y1>=MAX/4 或 yTop<y1-0.5 测试：SimpleFlowTest；IrregularLayoutTest；PolygonEdgeCasesTest
- `app/src/main/java/com/sideroca/shinian/core/layout/RegionGrowHint.kt` [verified] — 新横向区域生长框装饰参数（RegionGrowStyle）与纯几何（HintRect/HintPath/frameRect/paths）；不参与命中/布局。 入口：RegionGrowStyle；RegionGrowHint 不变量：只识别铺满内容宽的横向区域；无限高区域画框截到 maxHeightDp；isHorizontalRegion 只认 !caretOnly && x0<=tolerance && x1>=contentWidth-tolerance；frameRect 高度 clamp 到 maxHeightDp*density（默认160dp）；paths 两条左上→右边缘→右下折线；仅装饰不参与布局 测试：RegionGrowHintTest
- `app/src/main/java/com/sideroca/shinian/core/layout/StreamLayoutEngine.kt` [verified] — 单条文字流排版：LEGACY_RECT 旧路径与几何路径（每行查 spans、按实际字形行高、段距、FlowBreak/块级媒体断点、软边界 pending）；与 StreamLineShaper 共用 TextBlockIndexCache。 入口：StreamLayoutEngine.layout 不变量：fragments 字符守恒（glyphs 或 pending 恰好一次）；行高按实际字形/字号；软越界进 pending；simpleFlow 使用 RegionGeometry spans/跳过障碍；LEGACY_RECT 且 !simpleFlow 才走 layoutLegacy；否则 layoutGeometry（even simpleFlow+LEGACY_RECT 也走几何）；空段落(含回车空行)占一个视觉行；empty line 高度按 styleAt(offset-1) 的字体 metrics + lineSpacingExtra + paragraphGap?；softOverflow 在 region.y1 有限且 bottom>y1 时把后续片段进 pending 并停止；layoutGeometry 每行先 shapeLine，再最多 2 次用实际行高重查 spanFor(y,h) 重新 shape（防止行高变化改变可用 span）；chooseSpan 优先延续上一行 lastSpan.x0 所在 span，否则最左 span；行宽过滤 span.width>=minTextWidth-0.01 除非 caretOnly；blockMediaBreaks 命中时跳过空段并 y=max(y, bottomY+gap)，不会给该空段生成 ghost line；行循环 guard 100000；输入 fragments 必须按段落拆分；pending 保留原片段范围；每个非换行字出现且仅出现一次（glyphs 或 pending） 测试：ArticleLayoutTest；ParagraphGapTest；FractionalLayoutTest；TextFlowConservationTest 拆分建议：layoutLegacy 与 layoutGeometry 大段重复（约 500 行），可抽公共行循环/片段消费；不建议本轮重构。
- `app/src/main/java/com/sideroca/shinian/core/layout/StreamLineShaper.kt` [verified] — 单行 shaping：按跨度宽度换行（wrapX 只累计原始字形宽，字距只视觉）、上下偏移/旋转/俯仰、行尾闭标点回挂、行内对象盒子夹宽。 入口：StreamLineShaper.shapeLine 不变量：换行判定不受 glyphAdjust/字距影响；回挂标点不计行宽/行高/光标槽；连续回挂总宽≤首标点推进宽；行内对象宽夹到剩余行宽不超屏；wrapX 只累计原始字形宽度；spaceBefore/After、offsetX/Y、pitch/rotation 只影响视觉 x/命中，不影响换行判定；行内对象宽度按 right-x 剩余宽度夹住（对象原 width 数据不变，GlyphBox/命中盒按实际宽度）；对象放不下时整 object 换行（glyphs 非空时）；闭合标点回挂条件：contentRightEdge && 行尾 glyph 不是对象 && PunctuationRules.isHangable && (st.glyphAdjust?.hangToPrevLine==true || cfg.punctuationHangEnabled)；hang 不推进 wrapX/x，连续 hang 总宽≤首标点推进宽（B180），超出的标点正常换行；空行/病态：off==lineStart 一个 glyph 都放不下时强制消费一个 codepoint（防止死循环），但 FlowLayoutEngine 会检测超宽方字不吞 测试：PunctuationHangLayoutTest；InlineAudioFitTest；ParagraphGapTest；GlyphAdjustTest
- `app/src/main/java/com/sideroca/shinian/core/layout/TextBlockIndex.kt` [verified] — 只读文字块索引：BlockTextIndex 规范有序 spans/objects 二分、非规范回退线性合并；hasManualPaper 快判；TextBlockIndexCache 按 block 引用缓存。 入口：BlockTextIndex；TextBlockIndexCache 不变量：结果必须与 TextStyleOps.styleAt 线性合并完全一致（含重叠 spans）；block 引用变化才重建索引；canonicalSpans 判定：spans 非空、sp.start<sp.end、且按列表顺序 sp.start>=prevEnd；满足时用 starts 二分找覆盖 offset 的唯一 span，否则回退线性 merged（与 TextStyleOps.styleAt 完全同结果）；objects 同样按 start 二分（canonicalObjects）；缓存按 block 引用 === 校验，同 BlockId 不同实例会重建；hasManualPaper=spans.any{style.paperColor!=null} 测试：TextStyleLookupPerfTest；EditorPerformanceTest
- `app/src/main/java/com/sideroca/shinian/core/layout/TextRegions.kt` [verified] — 旧矩形区域规则：MediaRect/TextRegion；TextRegions.compute 按媒体 y 切 slab 生成左/中/右/下方区域，太窄右缘保留 caretOnly；pickRegion 按锚点认领。 入口：TextRegions.compute；TextRegion；TextRegions.pickRegion 不变量：满宽媒体整行无区域；右缘窄缝保留 caretOnly；上下同界区域合并；compute 以媒体 y 边界切 slab；slab 内按媒体盘占 x 区间合并(含 pad)，左右间隙>=minW 成区；右侧 tailW>0.01 即使<minW 也生成 caretOnly；媒体贴右缘且非满宽生成零宽 caretOnly；媒体下方 maxBottom+verticalPad 生成整行无限区；上下同 x0/x1/caretOnly 相邻区域合并（y1 有限）；pickRegion 先 coversY 内横向最近，否则纵向距离*1000+横向距离 测试：ArticleLayoutTest；AutoFallbackTest

### 备注

- simpleFlow 生产路径固定：config.simpleFlow=true 且 layoutMode=POLYGON_V2（ShinianEditorView.configFor），但默认 StreamLayoutConfig 仍是 LEGACY_RECT 保持旧测试/旧笔记。
- 改排版/命中后必须同时跑：core/layout 23 个测试 + core/edit 34 个 + CoreMalignantBugTest/UnifiedFootprintLayoutTest；重点验证文字守恒（glyphs 或 pending 一次覆盖非换行字符）、同高位置不漂。

## `core-media` · 媒体面积/插入/碰撞/删除规则与 media 命令

- 状态：`verified`（核对：B237）
- 职责：媒体位置/面积纯几何规则：simpleFlow 唯一求解器 SimpleMediaAreaSolver（右区优先/自然尺寸上限/只向下/不读行高）；flow 页 FlowMediaInsertFit（整页内容宽/避让已有媒体）；媒体↔媒体轮廓碰撞 MediaCollisionSolver；插入选区禁令 MediaInsertionRule；退格/Delete 紧邻媒体判定；legacy 求解器 MediaPlacementSolver/MediaFit；media.set/draw/get_clip_shape 命令层。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/core/media/*.kt`
- 测试归属（scope.owns_tests）：`app/src/test/java/com/sideroca/shinian/core/media/*.kt`
- 允许依赖 / 依赖方向：`core/model`, `core/layout`, `core/edit（MediaCommandHandler 调用 EditorSession）`, `org.json（MediaCommandHandler）`
- 禁止依赖 / 约束：不 import android.*；SimpleMediaAreaSolver 不因 FlowRegion/媒体形状修改；越界/布局不反向写回
- 先读入口：`app/src/main/java/com/sideroca/shinian/core/media/SimpleMediaAreaSolver.kt`, `app/src/main/java/com/sideroca/shinian/core/media/FlowMediaInsertFit.kt`, `app/src/main/java/com/sideroca/shinian/core/media/MediaCollisionSolver.kt`, `app/src/main/java/com/sideroca/shinian/core/media/MediaCommandHandler.kt`
- 测试契约：
  - **媒体求解/插入/避让/命令纯核心**：`app/src/test/java/com/sideroca/shinian/core/media/*.kt` — simpleFlow 求解契约（不放大/只向下/右区优先/退化保护/tail 光标）、flow 媒体自然尺寸避让、真实 footprint 碰撞、删除判定、clip shape 命令。

### 文件

- `app/src/main/java/com/sideroca/shinian/core/media/SimpleMediaAreaSolver.kt` [verified] — simpleFlow 专用媒体面积/位置唯一求解器：anchorFor 解析行/虚拟插入锚点，solveOnSpan 以 mediaX 固定、单一 s∈(0,1] 等比缩放、右侧 gap 单份、避开已有媒体；失败仅向同列下一个 span 重试；caretAfterMedia 计算右侧光标槽。 入口：SimpleMediaAreaSolver.solve；anchorFor；caretAfterMedia 不变量：自然尺寸上限不放大；x 由 mediaX 固定不横向跳列；不读 hasTextBelow/行高/ghost 高度；当前 span 能出正尺寸就采用（不因下方更宽下移）；仅无正尺寸/完全冲突向下重试；无解返回 null；极窄/零宽 caretOnly 槽只落光标，直接输入回退不建永久窄列；anchorFor(page,caret,gap)：caret 必须在 pageIndex 内且 resolveCaret 非空；findLine 同 stream/rowIndex 优先；atStart=ghost||caret<=line.startOffset||geo.x<=spanLeft+0.5；caretX=ghost?spanLeft:clamp(geo.x); mediaX=atStart?spanLeft:max(spanLeft,caretX+gap)；虚拟光标 top=max(geo.top,region.y0)，h=max(geo.bottom-geo.top,baseLineHeight)；solveOnSpan：x=mediaX 固定；rightEdge=min(spanRight,cw)，仅 rightEdge>=cw-0.5 时再扣 gap，否则 spanRight 已含 gap；availW=rightLimit-x；sMax=min(1,availW/nw)；对每个已有媒体：b.bottom<=y 或 b.right<=x 忽略；横向分离 sHoriz=(b.left-x)/nw 与纵向分离 sVert=(b.top-y)/nh 取可行较大；无可行解当前 span 返回 null；尺度保护：s<=0或w/h<=EPS(0.01)返回 null；minShortSidePx/minLongSidePx 只作极小退化保护（View 传 2dp/4dp），不是最小面积拒绝；返回 Result(x=mediaX,y=lineTop,w,h,s,spanLeft,spanRight)；向下重试：仅当前 span null 时从 anchor.line.bottom 或虚拟行下一个 y 开始，spansForLine(region,y,lineHeight)（过滤 >EPS）、chooseSpan 优先包含 prevLeft 否则最近，最多 MAX_DOWN_TRIES=64；nextStartY 不前进则停；绝不向上/横向跳列；caretAfterMedia(page,mediaId)：寻找 x0>=mediaRight-0.5 且 coversY(probeY)（probeY=min(y+occH*0.5, y+baseLine*0.5)）的流；优先该流 probeY 行行首，否则空流虚拟槽（spansAt probeY/slotY 过滤 x0>=mediaRight-0.5 取最左，virtualX=span.x0?:max(region.x0,mediaRight)）；无右区返回 null。caretOnly 槽仅光标，输入由 EditorSession.narrowSlotFallbackCaret 回退 测试：SimpleMediaAreaSolverTest；SimpleFlowTest；UnifiedFootprintLayoutTest；MediaInsertionSelectionGuardTest
- `app/src/main/java/com/sideroca/shinian/core/media/FlowMediaInsertFit.kt` [verified] — flow 页（手画区域）媒体插入尺寸：自然尺寸上限，仅超整页内容宽等比缩小，与已有媒体框冲突向下让位；不挤压文字。 入口：FlowMediaInsertFit.fit 不变量：不因小画区/小 span 缩小；不修改文字/区域；maxDownTries 保护；只受整页内容宽约束：avail=(cw-gap).coerceAtLeast(1)，scale=min(1,avail/nw)，w/h=natural*scale；x=clamp(startX,0,cw-w)；y=max(0,startY)；避让已有媒体：overlapX=x+w+g>b.left && x<b.right+g，overlapY=y+h+g>b.top && y<b.bottom+g，冲突则 y=max(b.bottom+g)；最多64次，失败返回 null 测试：FlowMediaInsertFitTest；FlowMediaNoSqueezeTest
- `app/src/main/java/com/sideroca/shinian/core/media/MediaCollisionSolver.kt` [verified] — 媒体移动/缩放碰撞：用 MediaGeometry.pageFootprint 真实轮廓（含洞/凹形）判断多边形重叠或边距 < gap。 入口：MediaCollisionSolver.collides 不变量：只用真实轮廓不按整占位矩形；gap 外扩；不负责挪位（由调用方拒绝/二分）；先用 MediaPageFootprint.bounds+gap 做 AABB 快速分离；再 polygonsOverlap（边相交/任一顶点在对方 even-odd 轮廓内）；gap>0 再 edgesWithinGap（边-边距离<=gap+0.01 判冲突）；只用真实轮廓，不允许退回完整占位矩形近似；调用方负责移动拒绝停原位置、缩放二分 测试：MediaCollisionAndMinAreaTest；MediaGestureTest
- `app/src/main/java/com/sideroca/shinian/core/media/MediaInsertionRule.kt` [verified] — 插入媒体纯规则：有文字选区禁止插入媒体并保留选区；折叠不是媒体放行；flow 页段中两字之间禁止插媒体。 入口：MediaInsertionRule.allowsMediaInsert；allowsMediaInsertInFlow；allowsInlineInsert 不变量：拒插必须在任何状态变更前发生；音频算媒体，折叠不算 测试：MediaInsertionSelectionGuardTest；FlowMediaNoSqueezeTest
- `app/src/main/java/com/sideroca/shinian/core/media/MediaCaretDeletionRule.kt` [verified] — 退格/向前删除紧邻媒体的纯判定：光标所在行带内、媒体边与光标之间无文字 glyph/别的媒体才允许删。 入口：MediaCaretDeletionRule.adjacentMedia；MediaDeleteDirection 不变量：不要求媒体独占一行；夹文字/对象不删；Backspace/Delete 同规则反向 测试：MediaCaretDeletionRuleTest；MediaDeleteFlowTest
- `app/src/main/java/com/sideroca/shinian/core/media/MediaPlacementSolver.kt` [verified] — 旧（simpleFlow=false）媒体插入求解器：有效插入锚点、宽度优先/等比/只向下、旧空行下方文字限高与推挤特例；仅兼容旧模式/旧测试。 入口：MediaInsertionAnchorResolver.resolve；MediaPlacementSolver.solve 不变量：simpleFlow 生产路径不得调用（统一走 SimpleMediaAreaSolver） 测试：MediaPlacementSolverTest；MediaPlaceholderShapeTest；LayoutGoldenCompatibilityTest
- `app/src/main/java/com/sideroca/shinian/core/media/MediaFit.kt` [verified] — 旧媒体摆放辅助：同高度带找空隙缩进/下移，以及 squeezeRightNeighbors 右侧邻居让位（媒体面积变大时）。 入口：MediaFit.fit；MediaFit.squeezeRightNeighbors 不变量：不参与 simpleFlow 插入（规范禁止）；挤右邻仅媒体↔媒体几何；旧测试 MediaFitTest 保兼容 测试：MediaFitTest；MediaCollisionAndMinAreaTest
- `app/src/main/java/com/sideroca/shinian/core/media/MediaCommandHandler.kt` [verified] — 媒体表现形状 AI/脚本命令层：media.set_clip_shape（预设/归一化/页面手绘/clear）、media.draw_clip_shape（页面环裁回归一化）、media.get_clip_shape（只读概要）；支持 expectedRevision。 入口：MediaCommandHandler.execute 不变量：只经 MediaClipShapeBinder 写唯一 footprint；不改位置/面积/旋转；非法输入/过期 revision 不改文章；写操作一次 undo；media.set_clip_shape args: mediaId/id/blockId；preset RECT/TRIANGLE/CIRCLE/ELLIPSE 或 clear/none/restore 或 outer/points/polygon + space normalized(默认)/page + holes/crop；POLYGON 要手绘点走 points; 非法返回 invalid_shape；media.draw_clip_shape 默认 space=page，outer 必填；media.get_clip_shape 只读返回 hasExplicitFootprint/ringCount/area/shape/rings/crop；写前校验 expectedRevision（stale_revision 返回当前 revision）；通过 EditorSession.updateMediaPlacement 写（一次 undo），不改框/面积/旋转；next==old 返回 changed=false 不推撤销 测试：MediaCommandHandlerTest；FlowCorrectionCommandTest

### 备注

- simpleFlow 媒体插入唯一规则源 = SimpleMediaAreaSolver（规范 docs/设计规范/媒体面积与插入位置计算规范.md）；MediaPlacementSolver/MediaFit 仅 simpleFlow=false 旧兼容，禁止让 simpleFlow 调用。
- flow 页媒体由 FlowMediaInsertFit 管（不挤压文字、不受小画区限制）；两类求解都不改文字区域，媒体↔媒体碰撞统一用 MediaCollisionSolver 的 pageFootprint 真实轮廓+gap。

## `core-model` · 核心数据模型（文章/样式/媒体几何/装饰数学）

- 状态：`verified`（核对：B237）
- 职责：文章与样式的不可变数据模型（Article/TextBlock/InlineObject/TextStyle/TextDefaults/GlyphDefaults）；媒体占位框/显示框统一几何与 MediaFootprint 轮廓；媒体形状手绘写入 MediaClipShapeBinder、多边形点工具 MediaPolygonGeometry；删除线/阴影纯数学 TextDecorationMath。纯 JVM、不依赖 Android。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/core/model/*.kt`
- 测试归属（scope.owns_tests）：`app/src/test/java/com/sideroca/shinian/core/model/*.kt`
- 允许依赖 / 依赖方向：`仅 Kotlin stdlib；被 core/layout、core/edit、core/flow、core/media、core/data、editor 依赖`
- 禁止依赖 / 约束：不 import android.*；不反向依赖 core/layout、core/edit、core/flow、editor
- 先读入口：`app/src/main/java/com/sideroca/shinian/core/model/Article.kt`, `app/src/main/java/com/sideroca/shinian/core/model/MediaGeometry.kt`, `app/src/main/java/com/sideroca/shinian/core/model/MediaFootprint.kt`, `app/src/main/java/com/sideroca/shinian/core/model/MediaClipShapeBinder.kt`
- 测试契约：
  - **媒体轮廓/形状/多边形/装饰数学纯 JVM 测试**：`app/src/test/java/com/sideroca/shinian/core/model/*.kt` — MediaFootprint/MediaClipShapeOps/MediaClipShapeBinder/MediaPolygonGeometry/TextDecorationMath 的几何、容错与往返一致；不依赖 Android。

### 文件

- `app/src/main/java/com/sideroca/shinian/core/model/Article.kt` [verified] — 文章/文字流/文字块/行内对象/TextStyle/MediaPlacement/MediaBlock/PageBreak/StreamHome 数据模型与 Article.validate 结构自检，是 v2 文档唯一数据真相。 入口：Article；TextBlock；InlineObject；TextStyle；MediaPlacement；Article.validate 不变量：逻辑顺序 logicalOrder 唯一且覆盖 blocks；文字块样式/对象区间不越界；TextStyle 为纯区间字段，不改写原文；MediaPlacement.x/y/width/height 为占位框；旧 show/placeholder 字段兼容但 unifiedArea 后合一；flowRegions/flowBreaks/flowBlockRegions 默认空，旧笔记零变化；Article.logicalOrder 必须无重复并覆盖 blocks；blocks 里所有 text/media 必须进入 logicalOrder；streams 中只能放 TextBlock 且 block 不可被多流引用；MediaPlacement 必须对应 MediaBlock 且宽高/占位/缩放为正；TextStyle 字段：fontScale/quoteIndent/bold/italicSkew/underline/strike/shadow/color/alpha/paragraphSizeHint/paperColor/paperHeightPct/paperAutoExclude/paragraphGapPx/glyphAdjust/fontFamily/underlineColor/underlineOffsetEm/underlineWidthEm；isDefault 判断全部默认；MediaPlacement: x/y 为占位框左上；shape 只裁切；rotationDeg 视觉旋转；anchorBlockId/anchorOffset 用于 simpleFlow 删媒体后光标还原；footprint 是唯一显式轮廓源；InlineObject 占原文 1 个占位字符（折叠/公式/跳转/音频/分割线）；payload 携带隐藏内容/LaTeX/目标 id/音频路径等；排版按对象宽高盒消费 测试：ArticleModelTest；ArticleCodecTest；ArticleLayoutTest
- `app/src/main/java/com/sideroca/shinian/core/model/ArticleGeometryNormalizer.kt` [verified] — 所有加载入口的统一媒体几何规范化（幂等）：unifiedArea 合一显示/占位框，非法显式 footprint 丢弃回退。 入口：ArticleGeometryNormalizer.normalize 不变量：不改文字/流；只收敛 MediaPlacement 几何；重复调用结果不变 测试：MediaFootprintTest；LegacyV2JsonBackCompatTest；UnifiedFootprintLayoutTest
- `app/src/main/java/com/sideroca/shinian/core/model/GlyphAdjust.kt` [verified] — 单字视觉微调数据（em 间距/XY 偏移/上下俯仰/平面旋转/回挂开关）；只影响视觉与命中，不参与换行判定。 入口：GlyphAdjust；GlyphAdjust.normalized 不变量：单位 em、随字号缩放；isDefault 归一为 null；不改变行宽/行高；spaceBeforeEm/spaceAfterEm 只视觉、不参与换行；offsetXEm/offsetYEm 只改绘制/命中盒；pitchDeg 立体俯仰、rotationDeg 平面旋转；hangToPrevLine 强制行首闭标点回挂开关；normalized(): 全部默认返回 null；isDefault 判断包含全部字段 测试：GlyphAdjustTest；GlyphAdjustCodecTest；PunctuationHangLayoutTest
- `app/src/main/java/com/sideroca/shinian/core/model/GlyphDefaults.kt` [verified] — 按字符类别（8 类）保存默认视觉间距，并内置中英文冒号 0.15em 默认左右间距；用户显式按码点/类别配置优先。 入口：GlyphCategory；GlyphDefaults；GlyphDefaults.forCodePoint 不变量：优先级 byCodePoint > byCategory > 内置冒号默认 > 无；只改视觉位置，不改换行；字符类别由 GlyphCategory.of(cp) 分：空白/大写/小写/数字/汉字(含扩展/UnicodeScript HAN)/中文标点(3000-303F FF00-FF65 FE30-FE4F)/英文标点/其他；forCodePoint 顺序：byCodePoint 非默认 → byCategory 非默认 → 内置冒号(：/:) 0.15em 左右 → null；用户配置永远覆盖内置默认 测试：CoreMalignantBugTest；GlyphAdjustTest
- `app/src/main/java/com/sideroca/shinian/core/model/MediaClipShapeBinder.kt` [verified] — 媒体手绘/预设形状写入 MediaPlacement.footprint 的唯一入口：先裁占位框、逆旋转/缩放、裁显示框并归一化；只改 footprint 不改框/位置。 入口：MediaClipShapeBinder.applyPreset；applyNormalizedShape；applyPolygonPoints；applyPageStroke；clearFootprint 不变量：唯一轮廓真相是 footprint；非法/自交/孔越界返回 null 且不改 placement；不修改 x/y/width/height/占位覆盖/旋转；crop=null 保留原 crop；写入前先裁进占位框(occ) → 逆旋转/逆 visualRotationScale 回到显示框本地 → 再裁显示框并归一化 0..1；只 copy(footprint=...)；applyPreset: RECT/TRIANGLE/CIRCLE/ELLIPSE；POLYGON 返回 null；applyPolygonPoints≥3 点；applyPageStroke 自动裁框；clearFootprint 仅置 null；非法/自交/洞越界/退化统一由 MediaFootprint.sanitized 拒绝且原 placement 不变；crop=null 保留原 footprint.crop 测试：MediaClipShapeBinderTest；MediaFootprintTest
- `app/src/main/java/com/sideroca/shinian/core/model/MediaClipShapeOps.kt` [verified] — 媒体形状纯几何操作：页面环裁进占位框、归一化、预设轮廓（矩形/三角/圆/椭圆）、面积与 even-odd 包含。 入口：MediaClipPreset；MediaClipShapeOps 不变量：归一化 rings 0..1；洞在外环内；非法/退化返回 null 测试：MediaClipShapeOpsTest；MediaFootprintTest；MediaPolygonGeometryTest
- `app/src/main/java/com/sideroca/shinian/core/model/MediaFootprint.kt` [verified] — 归一化媒体轮廓模型（rings+洞、crop、fillRule），sanitized 去非法/自交/洞校验，MediaPageFootprint 页内 even-odd 命中。 入口：MediaFootprint；MediaFootprint.sanitized；MediaPageFootprint.contains 不变量：外环+洞 even-odd；最多 4096 点；crop 归一化 0..1 且宽高>0.001；rings[0] 外环，rings[1..] 洞；even-odd；最多 4096 点/环；自交/无面积/洞越界返回 null；point (0..1) 坐标夹紧；MediaCropRect.sanitized：宽高>0.001 否则回退 0..1 全图；MediaPageFootprint.contains 边界 eps=0.01 也算命中 测试：MediaFootprintTest；MediaClipShapeOpsTest
- `app/src/main/java/com/sideroca/shinian/core/model/MediaGeometry.kt` [verified] — 媒体几何统一规则：unifiedArea、occupancyBox/displayBox、rotatedOccupancyBounds（旋转不涨行高）、visualRotationScale、footprintOf/pageFootprint 统一轮廓、圆角半径。 入口：MediaGeometry.unifiedArea；occupancyBox；displayBox；pageFootprint；footprintContains；visualRotationScale 不变量：unifiedArea 后显示框==占位框，形状只裁切不缩框；旋转只视觉：在占位框内等比缩放裁切，不向上/外扩布局框；渲染/命中/碰撞/绕排共用 pageFootprint 同一份轮廓；unifiedArea：仅给单边 placeholder 时按原显示宽高比补齐另一边；清 placeholder*/placeholderFixed/shapeAspectRatio，保留 shape/rotation/位置；rotatedOccupancyBounds(pl) 直接返回 occupancyBox（不再按旋转 AABB 扩高）；visualRotationScale 只缩不放（<=1）保证旋转视觉留在占位框内；displayBox：无占位覆盖/宽高比时等于原 width/height 框；有 shapeAspectRatio>0 时在占位框内按比例居中缩放；footprintOf 旧 shape 派生：CIRCLE 在非方框里是居中正圆（短边半径），OVAL 才是铺满框椭圆；pageFootprint 变换顺序：显示框归一化 → 绕占位框中心旋转 → visualRotationScale → clip 进占位框；footprintContains 按 even-odd 真轮廓（空角/凹口/洞不算媒体） 测试：MediaFootprintTest；UnifiedFootprintLayoutTest；MediaPlaceholderShapeTest
- `app/src/main/java/com/sideroca/shinian/core/model/MediaPolygonGeometry.kt` [verified] — 媒体卡片多边形点编辑器纯几何：默认四角、点拖动/吸附合并、边上插点、删点、最长边、clamp 与合法性校验。 入口：MediaPolygonPoint；MediaPolygonGeometry 不变量：归一化 0..1；至少 3 点；拖点吸附阈值内合并到相邻点；默认矩形四角；movePoint 拖到另一顶点吸附半径内合并(4→3等)；insertPointOnEdge 至少3点；deletePoint 不能少于3点；clamp 0..1；isValid 面积/自交校验；只负责显示形状归一化点，不写 MediaPlacement（写入走 MediaClipShapeBinder） 测试：MediaPolygonGeometryTest；MediaClipShapeOpsTest
- `app/src/main/java/com/sideroca/shinian/core/model/TextDecorationMath.kt` [verified] — 删除线（粗细/基线偏移/颜色）与文字阴影（模糊/偏移/浓度 ARGB）纯 JVM 计算，供 EditorPageRenderer 映射 Settings。 入口：TextDecorationMath 不变量：删除线 0.5–4dp 至少 1px；颜色 0=跟随文字；阴影 alpha%=0..100 映射 ARGB；strikeWidthPx: widthDp 夹 0.5..4 * density 至少 1px；strikeY = glyphBase - textSize*0.30 + textSize*(posPct/100)（posPct -30..30 正下移）；strikeColor override=0 跟随文字；shadowLayerColor alphaPct 0..100 -> ARGB alpha；shadowPx = dp*density 测试：TextDecorationMathTest
- `app/src/main/java/com/sideroca/shinian/core/model/TextDefaults.kt` [verified] — 新输入文字持久化默认样式状态机（字号/透明/B/I/U/中划线/阴影/引用缩进/段距/字色）；null 字段不覆盖继承。 入口：TextDefaults；TextDefaults.applyTo 不变量：只覆盖非 null 字段；underlineColor null不覆盖/-1跟随文字/其他具体色；数值范围夹紧（fontScale 0.5..3 等）；applyTo 只覆盖非 null 字段并夹紧范围：fontScale 0.5..3、alpha 0..255、bold 0..1.8、italicSkew 0..0.8、quoteIndent 0..200、paragraphGapPx -60..120；underline=false 清下划线颜色/偏移/粗细；underlineColor: null 不覆盖 / -1 强制跟随文字色(null) / 其它具体色；TextDefaults 是持久默认状态机，不等于 TextStyle 最终值 测试：TextDefaultsTest；CoreMalignantBugTest；BugfixRegressionTest

### 备注

- 不可变数据原则：Article/TextBlock/TextStyle/MediaPlacement 全部 data class；EditorSession 每次编辑 copy 生成新 Article，不就地改。BlockId/StreamId 是稳定字符串编号，不要用列表下标。
- 样式叠加语义：TextStyle.merged(overlay) 只覆盖 overlay 的非默认字段；粗体/斜体/字号/颜色/纸底/字距都可以被 span 叠层；glyphAdjust 只视觉不改换行。
- 媒体双框旧数据兼容：MediaPlacement.occupancyWidth=placeholderWidth ?: width*placeholderScale；unifiedArea 后 displayBox==occupancyBox；渲染/命中/排版/碰撞不要直接读 width/height 当排版框，必须用 occupancy/footprint。

## `core-paper` · 自动可读性纸底纯 JVM 算法（亮度采样/判定/缓存）

- 状态：`verified`（核对：B237）
- 职责：自动可读性纸底的纯 JVM 算法：下采样亮度图采样与 WCAG 相对亮度/对比度、按自然段决定是否垫纸底及颜色/高度/透明度、按壁纸源 key 的采样缓存。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/core/paper/*.kt`
- 测试归属（scope.owns_tests）：`app/src/test/java/com/sideroca/shinian/core/paper/*.kt`
- 允许依赖 / 依赖方向：`仅 Kotlin stdlib；被 paper/Android 与 editor 渲染读取`
- 禁止依赖 / 约束：不 import android.*；不直接读写文档/设置状态
- 先读入口：`app/src/main/java/com/sideroca/shinian/core/paper/PaperReadability.kt`, `app/src/main/java/com/sideroca/shinian/core/paper/AutoPaperCache.kt`
- 测试契约：
  - **纸底可读性算法与缓存**：`app/src/test/java/com/sideroca/shinian/core/paper/*.kt` — 对比度/采样/决策阈值与颜色校正、缓存 key 失效与失败清空。

### 文件

- `app/src/main/java/com/sideroca/shinian/core/paper/PaperReadability.kt` [verified] — PaperLumaImage 亮度图、PaperAutoProfile/Decision、相对亮度/对比度采样、decideRegion 决定自动纸底色/alpha/高度、viewportRectToNormalized。 入口：PaperReadability.analyze；sampleNormalizedRect；decideRegion；viewportRectToNormalized 不变量：只给难辨认段落垫底（阈值/强度/高度可调）；深/浅主题颜色对比度校正；手动纸底优先由调用方跳过 测试：PaperReadabilityTest；PaperAutoEditorTest
- `app/src/main/java/com/sideroca/shinian/core/paper/AutoPaperCache.kt` [verified] — 自动纸底亮度图缓存：按来源 key（壁纸路径+尺寸/mtime 或 bitmap/solid 标识）只采样一次；来源变化失效。 入口：AutoPaperCache 不变量：失败清缓存避免旧图误用；key 变化必重采 测试：AutoPaperCacheTest

## `core-proto` · v3 排版原型内核（实验室试玩，不接主线）

- 状态：`unverified`（核对：B237）
- 职责：实验室 v3 排版原型纯 JVM 试验代码：独立 BlockId/Point 与排版/媒体/重叠模型，不接旧编辑器数据/存储/主线。仅核对文件头。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/core/proto/*.kt`
- 允许依赖 / 依赖方向：`仅 Kotlin stdlib`
- 禁止依赖 / 约束：不得被主线 editor/core 引用；不 import android.*
- 先读入口：`app/src/main/java/com/sideroca/shinian/core/proto/ProtoV3.kt`

### 文件

- `app/src/main/java/com/sideroca/shinian/core/proto/ProtoV3.kt` [unverified] — v3 原型数据模型与排版试验（左右独立段/段中插媒体/重叠/形状占位等）。 入口：ProtoV3 拆分建议：972 行 / 62 顶层声明 / 27 顶层类：原型把数据模型、排版、媒体/重叠、命中/渲染试验放在一个文件；当前不接主线，若未来 v3 转正建议按 model/layout/media/hit 拆分（本轮不改代码）。 TODO：未逐行读；仅核对文件头与使用入口 labs/ProtoV3LabActivity。

### 备注

- 实验室原型，不纳入主线；如需后续重做 v3 排版再补详细登记。

## `core-ui-data` · 通用 UI 引擎 · 纯 JVM 数据层（core/ui）

- 状态：`verified`（核对：B237 / 2027-01-02）
- 职责：UI 自由化/PageSpec/主题/UiPack 的纯 JVM 数据与规则（无 Android 依赖）：增量补丁与默认基线、merge/diff/方案、页面树与校验、渲染后端接口。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/core/ui/**`
- 测试归属（scope.owns_tests）：`app/src/test/java/com/sideroca/shinian/core/ui/**`
- 允许依赖 / 依赖方向：`仅 org.json / kotlin 标准库（不依赖 android、app、editor、Settings）`
- 禁止依赖 / 约束：core/ui 不得 import android.* / androidx.* / com.sideroca.shinian.*；不执行任意代码；不持有 Activity/View；不直接读写磁盘（存储经 UiPackStorage 注入）
- 先读入口：`app/src/main/java/com/sideroca/shinian/core/ui/UiControlModel.kt`, `app/src/main/java/com/sideroca/shinian/core/ui/UiPageSpec.kt`, `app/src/main/java/com/sideroca/shinian/core/ui/UiPackStore.kt`, `app/src/main/java/com/sideroca/shinian/core/ui/UiPackPatch.kt`, `docs/code-index/INDEX.md`
- 测试契约：
  - **数据模型 / PageSpec / 自由度契约**：`app/src/test/java/com/sideroca/shinian/core/ui/UiControlModelTest.kt`, `app/src/test/java/com/sideroca/shinian/core/ui/UiControlRegistryBuilderTest.kt`, `app/src/test/java/com/sideroca/shinian/core/ui/UiPageSpecTreeTest.kt`, `app/src/test/java/com/sideroca/shinian/core/ui/UiFreedomContractTest.kt`, `app/src/test/java/com/sideroca/shinian/core/ui/UiUiFreedomTest.kt` — 覆盖数据模型/命中/Pack 往返/PageSpec 树/卡片契约/look 迁移；Robolectric 也可跑
  - **补丁 / 存储 / 方案 / Surface**：`app/src/test/java/com/sideroca/shinian/core/ui/UiEngineFoundationTest.kt`, `app/src/test/java/com/sideroca/shinian/core/ui/UiPackStoreTest.kt`, `app/src/test/java/com/sideroca/shinian/core/ui/UiPackSchemeAndSurfaceTest.kt` — 覆盖增量补丁/旧包迁移/merge-diff 回滚/历史/方案 CRUD/Surface 优先级
  - **主题 / 音频条 / 点击音 / 动效 / 图像格式**：`app/src/test/java/com/sideroca/shinian/core/ui/UiAudioBarStyleTest.kt`, `app/src/test/java/com/sideroca/shinian/core/ui/UiClickSoundSpecTest.kt`, `app/src/test/java/com/sideroca/shinian/core/ui/UiEffectSpecTest.kt`, `app/src/test/java/com/sideroca/shinian/core/ui/UiImageFormatTest.kt`, `app/src/test/java/com/sideroca/shinian/core/ui/UiTransitionPlannerTest.kt` — 覆盖纯规则解析/默认值/回退

### 文件

- `app/src/main/java/com/sideroca/shinian/core/ui/UiActionRegistry.kt` [verified] — 页面级动作登记/执行/状态（enabled/selected/label/checked/value），不全局；异常吞掉返回 false。 入口：UiActionRegistry；UiActionState 不变量：actionId 空忽略；state 异常回退默认；disabled 不执行 测试：UiControlModelTest；UiFreedomContractTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiAudioBarSpec.kt` [verified] — 音频条 5 槽配色规格与解析（accent/paper/text/#RRGGBB/#AARRGGBB），默认值保持旧视觉逐值一致。 入口：UiAudioBarSpec；AudioBarColors；AudioBarColorResolver 不变量：缺省 audioBar 旧数据零变化；显式颜色 alpha 会乘既定透明度；对比度选播放图标色 测试：UiAudioBarStyleTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiBatchRule.kt` [verified] — 批量涂装规则（targets/exclude 前缀/精确匹配、image/fit/tint/fill/alpha/backgroundOnly）。 入口：UiBatchRule 不变量：显式 override 永远优先；只填充没有显式覆盖的已登记控件 测试：UiFreedomContractTest；UiControlRegistryBuilderTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiCardSpecs.kt` [verified] — 参数卡统一 PageSpec 契约：14 张完整卡、15 张 nativeShell 外壳卡、card.media 契约、paramInput 与 actionIds。 入口：UiCardSpecs 不变量：卡片控件 controlId 稳定；动态值由 UiActionState 提供；旧 nativeShell 卡内部走 NativeSlot 测试：UiFreedomContractTest；UiUiFreedomTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiClickSoundSpec.kt` [verified] — 点击音效纯 JVM 解析优先级（控件/空白/光标；override>control>action>page>settings>global>默认）与点击手势判定。 入口：UiClickSoundSpec；ClickGestureRules 不变量：文件不存在自动降级；总开关关闭返回 disabled；单指 slop/300ms 内才算点击 测试：UiClickSoundSpecTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiControlModel.kt` [verified] — UI 引擎核心数据模型：外观/命中增量补丁、Descriptor/Override/Pack、Registry 默认+补丁合并、统一命中（本地坐标）、模板表。 入口：UiControlOverride；UiVisualSpec；UiHitRegion；UiControlRegistry；UiControlHitTest；UiPack 不变量：空字段跟随默认基线；旧整份快照迁移丢旧默认；未登记覆盖不被丢弃；命中坐标=控件本地坐标；宽高 0 沿用控件尺寸 测试：UiControlModelTest；UiEngineFoundationTest；UiFreedomContractTest；UiPackStoreTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiControlRegistryBuilder.kt` [verified] — 合并静态/发现目录 + 显式覆盖 + batch；保留未登记控件覆盖。 入口：UiControlRegistryBuilder 不变量：未知 controlId 覆盖不丢弃；batch 只填已有 descriptor 且无显式覆盖的控件 测试：UiControlRegistryBuilderTest；UiEngineFoundationTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiEffectSpec.kt` [verified] — 声明式 effectJson 解析：alpha/elevationDp/textColor/textShadow*/glow*；不执行代码。 入口：UiEffectSpec 不变量：非法 JSON/颜色回退 null 或默认；alpha 夹 0..1 测试：UiEffectSpecTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiImageFormat.kt` [verified] — 图片格式纯 JVM 判定：按文件头识别 gif/webp/apng/png（APNG 查 acTL/IDAT、WebP 查 ANIM）、保存扩展名推断。 入口：UiImageFormat 不变量：不依赖扩展名/Android；静态 WebP 不误判动态 测试：UiImageFormatTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiJsonNumbers.kt` [verified] — JSON 导出前清理 NaN/Infinity，避免 org.json 抛 JSONException。 入口：UiJsonNumbers 不变量：正常有限值零变化
- `app/src/main/java/com/sideroca/shinian/core/ui/UiLottieSpec.kt` [verified] — 本地 Lottie 动画皮肤声明（path/loop/autoPlay/speed），禁止远程 URL/脚本。 入口：UiLottieSpec 不变量：path 空返回 null；speed 夹 0.1..4
- `app/src/main/java/com/sideroca/shinian/core/ui/UiMotion.kt` [verified] — 声明式动效/转场规格与缓动函数（UiMotionSpec/UiTransitionSpec/UiEasing）；参数仅注册集合。 入口：UiMotionSpec；UiTransitionSpec；UiEasing 不变量：未知 easing 回退；damping/stiffness 当前仅数据（Android 播放器未消费，见边界） 测试：UiTransitionPlannerTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiPackMutations.kt` [verified] — UiPack 纯数据变更：按页清理、字段级 mergeOverrides/mergePack、A 模板外观合并。 入口：UiPackMutations 不变量：patch 字段叠加不覆盖未写字段；未知控件写入保留；页面/壁纸/音频/主题按 key 合并 测试：UiEngineFoundationTest；UiFreedomContractTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiPackPatch.kt` [verified] — 差分补丁 UiPackPatch + UiPackDiff（diff/rollback/applyTo/JSON）：整条替换/删除和 theme/wallpaper/audio/batch 差异。 入口：UiPackPatch；UiPackDiff 不变量：apply(diff(from,to))==to；rollback=diff(to,from)；JSON 往返稳定 测试：UiEngineFoundationTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiPackSchemeStore.kt` [verified] — 命名界面方案存储（ui_schemes.json，最多 40 套）：save 覆盖/列表/查找/重命名/删除/JSON 容错。 入口：UiPackScheme；UiPackSchemeStore 不变量：同名覆盖保留 id；新方案排最前；空名/重名拒绝；最多 LIMIT 条 测试：UiPackSchemeAndSurfaceTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiPackStore.kt` [verified] — UiPack 纯数据存储：编解码、20 步历史备份/回滚、mergePackJson/applyPatchJson、PageSpec 存取与单页重置。 入口：UiPackStore；UiPackStorage；FileUiPackStore(ui/) 不变量：坏 JSON 读为空包；历史相同文本去重、最多 20；无变化不写历史；补丁应用前备份 测试：UiPackStoreTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiPageSpec.kt` [verified] — PageSpec 通用页面树（23 种 UiNode：容器/Section/Tabs/Slider/Switch/Input/Choice/Condition/Styled/Free/Repeat/ActionRef/ControlRef/NativeSlot 等）+ JSON codec；容器支持 controlId/hidden。 入口：UiPageSpec；UiNode；UiPageCodec；UiTabSpec 不变量：旧 JSON 不凭空写 controlId/hidden；未知节点降级 Unknown；不存屏幕像素；节点只描述语义 测试：UiControlModelTest；UiPageSpecTreeTest；UiEngineFoundationTest；UiFreedomContractTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiPageSpecCatalog.kt` [verified] — 从 PageSpec 树提取可登记控件目录（Action/Slider/Switch/Search/Input/Choice/Text/Section/Styled/容器 controlId）。 入口：UiPageSpecCatalog 不变量：controlId 空忽略并去重；surface 命名控件 kind=SURFACE 测试：UiControlModelTest；UiFreedomContractTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiPageSpecMigrations.kt` [verified] — 旧 UiPack.pages 的 NativeSlot 黑盒加载时原地替换成新 PageSpec 节点，其余节点/顺序/Tabs 保留（纯函数不改磁盘原文）。 入口：UiPageSpecMigrations 不变量：迁移幂等；不修改原对象；未知节点保留 测试：UiUiFreedomTest；UiFreedomContractTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiPageSpecTree.kt` [verified] — PageSpec 树纯函数操作：定位/替换/增删/移动子节点、Tabs 标签页与任意层嵌套路径（负段=tab）。 入口：UiPageSpecTree 不变量：非法路径返回 null；Tabs 至少保留 1 个标签页；操作不原地修改 测试：UiPageSpecTreeTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiPageValidation.kt` [verified] — PageSpec 导入前校验：未知节点/空 pageId/版本/重复 id/缺 actionId 等错误与警告。 入口：UiPageValidator；UiPageIssue 不变量：error/warning 分级；不校验 action 是否在 registry 注册（见边界） 测试：UiUiFreedomTest；UiFreedomContractTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiPalette.kt` [verified] — 64 套配色纯 JVM 模型与 codec（11 色槽/shape/effects/derived/alphaClean）。 入口：UiPalette；UiPaletteCodec 不变量：数值唯一来源 assets/palettes.json；derived 保存但渲染未消费 测试：UiControlModelTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiRenderBackend.kt` [verified] — 多渲染后端接口：UiRenderEnvironment/UiRenderBackend<T>/UiSceneNode/UiSceneBackend 桩（同 PageSpec 可给非 Android 后端）。 入口：UiRenderBackend；UiRenderEnvironment；UiSceneNode；UiSceneBackend 不变量：核心不依赖 Android View；会映射 controlId/hidden 等属性 测试：UiControlModelTest；UiEngineFoundationTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiShapeStyle.kt` [verified] — 声明式外形样式（填充/图片/渐变/圆角/四角/描边/高度/padding/alpha/visible）+ mergePatchOnto。 入口：UiShapeStyle 不变量：子字段可空=继承基线；旧 JSON 省略空字段 测试：UiControlModelTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiSpriteSheetSpec.kt` [verified] — Sprite Sheet 逐帧动画规格（image/cols/rows/frameCount/fps/loop/start/end）。 入口：UiSpriteSheetSpec 不变量：columns/rows>=1；fps 夹 1..60；endFrame<0 表示末帧
- `app/src/main/java/com/sideroca/shinian/core/ui/UiSurfaceResolver.kt` [verified] — 统一 Surface 解析：override → descriptor 默认 → UiPack.wallpapers 实时 → settingsWall → themeFill → none；含 cover/crop/focal/alpha/visible。 入口：UiSurfaceSpec；UiSurfaceResolver 不变量：显式 override 优先；removed/hidden 不可见；壁纸 COVER 带 cover=true 交渲染层裁切 测试：UiPackSchemeAndSurfaceTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiTemplateBuilder.kt` [verified] — 路线 A 模板图的纯几何格子生成（短码/占位 hash/内容区避开编号条）。 入口：UiTemplateBuilder 不变量：格子只是打包容器不裁剪最终图；按 page 过滤 descriptor 测试：UiControlModelTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiTextStyle.kt` [verified] — 声明式文字样式（字体/字号/字重/斜体/倾斜/颜色/字距/行距/对齐/maxLines/ellipsize）+ mergePatchOnto。 入口：UiTextStyle 不变量：空字段继承；Android 文案映射由 ui 层 applier 负责 测试：UiControlModelTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiThemeSpec.kt` [verified] — 统一主题包规格：paletteId、11 色槽、shapes/effects、字体/正文字号/笔画、audioBar；旧数据缺省字段省略。 入口：UiThemeSpec 不变量：color/shape/effect 均按 key 覆盖；audioBar 默认不写 JSON 保持旧形状 测试：UiControlModelTest；UiUiFreedomTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiThemeTokens.kt` [verified] — 渲染后端语义 token（ink/sub/accent/line/danger/surface/card/panel*/bar*/cardStroke/radius/elev/solidBtn）与从 UiPalette 映射。 入口：UiThemeTokens 不变量：渲染器只认 token 不依赖 Themes/R.attr；完整 11 槽+形状质感来自 64 套配色 测试：UiControlModelTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiTransitionPlan.kt` [verified] — 2D 转场规划器：fade/zoom/sharedElement/none、时长夹 0..3000、缓动/矩形非法回退、关键帧采样。 入口：UiTransitionPlan；UiTransitionPlanner；UiTransitionRect；UiTransitionFrame；UiTransitionType 不变量：未知类型回退 fade；非法矩形/时长回退并标 fallback；不执行代码 测试：UiTransitionPlannerTest
- `app/src/main/java/com/sideroca/shinian/core/ui/UiWallpaperSpec.kt` [verified] — 主题包壁纸声明（path/fit COVER|CONTAIN|STRETCH|TILE/crop 归一化/focalX/Y）。 入口：UiWallpaperSpec 不变量：crop 四值必须递增且在 0..1，否则丢弃；focal 夹 0..1 测试：UiPackSchemeAndSurfaceTest

## `editor-ai` · 笔记内 AI 对话与厂商设置 UI（editor/ai）

- 状态：`partial`（核对：B237）
- 职责：编辑器内 AI 功能 UI：气泡式聊天卡片（流式回复/复制/插入到笔记）、多厂商配置弹窗（厂商选择/分组表单/模型候选/连接测试）、AI 配置档案存储。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/editor/ai/*.kt`
- 允许依赖 / 依赖方向：`core/ai（HTTP/请求/流解析/预设）`, `根目录 AiSettings/Settings/主题 UI`, `Android UI`
- 禁止依赖 / 约束：不直接改 Article 文本（插入回复经 Activity/EditorSession 回调）
- 先读入口：`app/src/main/java/com/sideroca/shinian/editor/ai/AiChatDialog.kt`, `app/src/main/java/com/sideroca/shinian/editor/ai/AiProviderSettingsDialog.kt`, `app/src/main/java/com/sideroca/shinian/editor/ai/AiSettingsStore.kt`
- 测试契约：
  - **AI 纯核心测试（core/ai）**：`app/src/test/java/com/sideroca/shinian/core/ai/*.kt` — HTTP/请求/流解析；UI 层无独立单测。

### 文件

- `app/src/main/java/com/sideroca/shinian/editor/ai/AiChatDialog.kt` [partial] — 笔记内 AI 聊天卡片：上下文（标题/正文/选区/截图）提供者、气泡对话、流式回复、复制、整条回复插入笔记。 入口：AiChatDialog.show/构造函数 不变量：网络后台线程/UI 回主线程；插入回复经回调不直接改文档；API key 普通输入+密码遮罩可切换显示、保留长按选区 TODO：未逐行读流式/滚动/键盘避让实现。
- `app/src/main/java/com/sideroca/shinian/editor/ai/AiProviderSettingsDialog.kt` [partial] — 多厂商 AI 配置卡片：厂商气泡选择、分组表单、模型候选芯片、连接测试、系统提示词输入。 入口：AiProviderSettingsDialog.show 不变量：配置保存到 AiSettingsStore；测试连接不覆盖已存配置；表单滚动避让键盘 TODO：未逐行读表单校验/样式细节。
- `app/src/main/java/com/sideroca/shinian/editor/ai/AiSettingsStore.kt` [partial] — AI 配置档案（多厂商/多 Key/多模型 profile）读写存储。 入口：AiProfile；AiSettingsStore 不变量：JSON 容错读取；不泄露/输出 key 到日志 测试：AiProviderAdapterTest TODO：仅核对文件头/接口。

## `editor-audio` · 氛围音频服务与录音器（editor/audio）

- 状态：`partial`（核对：B237）
- 职责：笔记/首页氛围音乐配置存储与播放控制器（独立于正文内容块）；轻量 m4a 录音器（插入内联音频条）。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/editor/audio/*.kt`
- 允许依赖 / 依赖方向：`Android MediaPlayer/MediaRecorder`, `根目录 AudioNotePlayer/Settings`
- 禁止依赖 / 约束：氛围音乐不作为正文媒体块显示；不改正文排版
- 先读入口：`app/src/main/java/com/sideroca/shinian/editor/audio/AmbientAudio.kt`, `app/src/main/java/com/sideroca/shinian/editor/audio/AudioRecorder.kt`

### 文件

- `app/src/main/java/com/sideroca/shinian/editor/audio/AmbientAudio.kt` [partial] — AmbientConfig/AmbientAudioStore 配置持久化与 AmbientAudioController 播放（前台持续/离开页面切曲/后台暂停保进度/关闭停止）。 入口：AmbientConfig；AmbientAudioStore；AmbientAudioController TODO：仅核对文件头/主要入口，未逐行读播放状态机。
- `app/src/main/java/com/sideroca/shinian/editor/audio/AudioRecorder.kt` [partial] — 轻量录音器：开始/停止输出 m4a(AAC) 与时长/标题。 入口：AudioRecorder.start/stop TODO：仅核对文件头。

## `editor-main` · 笔记编辑页 Android 主链（FinalEditActivity/ShinianEditorView/Renderer/IME/媒体层）

- 状态：`partial`（核对：B237）
- 职责：Android 笔记编辑页：FinalEditActivity 页面宿主（加载/保存/界面接线/媒体与音频/flow 面板/AI 宿主）；ShinianEditorView 手势/触摸/选区/IME 桥/画区编辑/Picture 缓存/requestLayout 控制；EditorPageRenderer 绘制正文/辅助层/纸底/搜索高亮/折叠/媒体/表单公式；EditorInputConnection IME 桥；视频/GIF 覆盖层与媒体缓存/形状裁切/全屏/多边形编辑器；笔记加载入口。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/editor/*.kt`
- 测试归属（scope.owns_tests）：`app/src/test/java/com/sideroca/shinian/editor/*.kt`
- 允许依赖 / 依赖方向：`core/model/layout/edit/flow/media/data/action/paper/ui`, `Android SDK / AndroidX`, `editor/panel/ui/ai/audio`, `根目录 Settings/Repo/Themes/Fonts/AudioNotePlayer/VideoNormalizer 等`
- 禁止依赖 / 约束：业务规则不下沉到 Activity/View（应回 core）；不直接改 core/ui、ui/、appui 引擎代码
- 先读入口：`app/src/main/java/com/sideroca/shinian/editor/FinalEditActivity.kt`, `app/src/main/java/com/sideroca/shinian/editor/ShinianEditorView.kt`, `app/src/main/java/com/sideroca/shinian/editor/EditorPageRenderer.kt`, `app/src/main/java/com/sideroca/shinian/editor/NoteArticleLoader.kt`
- 生命周期 / 关键流程：FinalEditActivity.onCreate → NoteArticleLoader.load（v2 decode 或旧 RichText migrate → VideoMediaNormalizer → ArticleGeometryNormalizer）→ ShinianEditorView.setArticle 建 EditorSession → configFor(simpleFlow=true, POLYGON_V2) layout → EditorPageRenderer.draw 绘制（Picture 静态层缓存 + EditorChromeView 辅助层）→ 触摸/IME 经 ShinianEditorView 改 EditorSession → afterDocumentChanged（同高度不 requestLayout/刷新 chrome/通知 Activity 保存）→ scheduleSave/flushSave ArticleCodec.encode 写 Repo。
- 测试契约：
  - **编辑器 View/Renderer/IME/选区/画区/性能 UI 测试**：`app/src/test/java/com/sideroca/shinian/editor/*.kt` — View 触摸/长按/选区手柄、IME 配对/边界、页渲染样式/纸底/折叠/搜索高亮、性能计数/Picture 缓存、画区 UI 交互、无崩溃/行为回归（Robolectric）。

### 文件

- `app/src/main/java/com/sideroca/shinian/editor/FinalEditActivity.kt` [verified] — 笔记编辑页 Activity 宿主（约 5700 行）：加载/保存/自动保存/撤销重做按钮、顶部栏与标题、页面背景/壁纸/纸底/自动纸底、底部面板接线、媒体图片/视频/GIF/音频选择与插入、媒体卡片/全屏/多边形编辑/折叠样式卡/手画区域列表与编辑面板、搜索卡/选区颜色+常用三按钮、AI 对话宿主/AiEditorHost/AI flow 命令入口、燃烧删除/黑洞删除、页面切换/翻页/书页模式。 入口：FinalEditActivity.onCreate；loadArticle；flushSave；showMediaCard；showFlowRegionListPanel；aiAction/aiState；showSearchCard 不变量：进入/切后台/退出前 flushSave 不丢正文；保存前文字骤减留底 pre_shrink_backup；媒体插入先走 blockMediaInsertIfTextSelected/MediaInsertionRule；flow 区域面板操作走 EditorSession 事务/撤销；页面背景/纸底/主题读 Settings/主题语义色 测试：SmokeTest；EditorSelectionFoldSearchUiTest；EditorPolishSettingsTest；FrontendPolishUiTest 拆分建议：5735 行超大职责混杂：建议按 1) Activity基础设施/生命周期与标题 2) 背景/壁纸/纸底 3) 媒体/音频插入与卡片 4) 手画区域面板 5) 搜索/选区/常用面板 6) AI 宿主 拆分；先抽纯/半纯 UI 构建器与回调，避免 Activity 持有全部状态。
- `app/src/main/java/com/sideroca/shinian/editor/ShinianEditorView.kt` [verified] — 编辑器视图控制器（约 3860 行）：持有 EditorSession/PageLayoutResult/Picture 静态层缓存；configFor 传 simpleFlow=true+POLYGON_V2；触摸点击/长按选词/选区手柄/媒体拖动/音频条 seek/翻页手势；IME 桥与 onCheckIsTextEditor；画区矩形/多边形/锚点/纠正预览/编辑模式/顶点与区域变换；文本删除燃烧回调；requestLayout 同高跳过与 invalidateAssistOnly。 入口：ShinianEditorView.setArticle；configFor；onTouchEvent；mediaInsertionPlacement；insertMediaAtCaret；insertPlainText；imeCommit/imeDelete/imeNewline；startFlowRegionDrawMode/confirmPendingFlowRegion；onDraw 不变量：所有编辑只经 EditorSession；view 不复制文档真相；configFor: simpleFlow=true、POLYGON_V2、useDisplayShapeContour；布局模式可被测试覆盖；光标闪烁只 invalidateAssistOnly；Picture 静态层按 page/article/theme/selection/search/宽高校验，出现动画/媒体拖动预览直绘；输入法 composing 先提交不丢字；同行空白点击转行尾不建窄列 测试：ShinianEditorViewTest；ShinianEditorViewLayoutModeTest；FlowRegionUiInteractionTest；LongPressSelectionViewTest；ImeAutoPairViewTest；ImeBoundaryViewTest；EditorPerformanceTest 拆分建议：3867 行超大：建议按触摸状态机(点击/长按/拖媒体/拖手柄/翻页)、IME 输入桥、画区绘制与编辑、布局/缓存/主题 四块拆出辅助类；保留 ShinianEditorView 作为协调者。
- `app/src/main/java/com/sideroca/shinian/editor/EditorPageRenderer.kt` [verified] — 纯绘制器：纸底/自动纸底/选区/搜索高亮/引用条/行内对象（公式/音频/折叠/分割线/跳转）/文字样式(粗斜/阴影/下划线/中划线/字距/旋转俯仰)/静态媒体按 footprint 裁切；drawAssistLayer 光标/组字/选区手柄/媒体选择框；跨绘制 TextBlockIndexCache 样式索引与免逐字 substring。 入口：EditorPageRenderer.draw；drawAssistLayer；drawFramedComposing 不变量：不处理触摸/输入法/撤销；绘制不改文档；所有媒体裁切用 MediaShapeRender/pageFootprint 同一轮廓；文字在媒体下、辅助层在视频/GIF 上；非默认字色文字跳过搜索高亮覆盖；虚拟/真实光标统一高度 测试：EditorPageRendererStyleTest；PaperAutoEditorTest；EditorPerformanceTest 拆分建议：1160 行：可拆 drawLine/字形、媒体绘制、行内对象（音频/折叠/公式/分割线）、纸底/自动纸底；保持现状也可，注意已临近 1200 行警告。
- `app/src/main/java/com/sideroca/shinian/editor/EditorInputConnection.kt` [verified] — IME BaseInputConnection 桥：commitText/setComposingText/finishComposingText/deleteSurroundingText(UTF-16/codePoint)/sendKeyEvent(DEL/FORWARD_DEL/ENTER)/前后文/选区读写，全部转 ShinianEditorView/EditorSession。 入口：EditorInputConnection 不变量：不把 Editable 当文档真相；deleteSurroundingText 按 UTF-16 码元交 view 换算码点；按键只处理编辑键 测试：ImeAutoPairViewTest；ImeBoundaryViewTest
- `app/src/main/java/com/sideroca/shinian/editor/EditorChromeView.kt` [verified] — 顶层编辑辅助层 View：在视频/GIF 浮层之上调用 editor.drawChromeOverlay 绘制光标/组字/选区手柄/媒体框；不消费触摸。 入口：EditorChromeView 不变量：onTouchEvent=false 不挡正文触摸；只绘制辅助层 测试：EditorPerformanceTest；SelectionHandleStyleTest
- `app/src/main/java/com/sideroca/shinian/editor/EditorRenderTheme.kt` [verified] — 渲染主题数据类：字号/行距/颜色/透明度/光标 drawable/中划线/阴影/音频条配色/自动纸底/引用条/折叠浓度等。 入口：EditorRenderTheme 不变量：只外观参数，不含文档/排版状态；data class 作为 Picture 缓存 key 之一 测试：EditorPageRendererStyleTest
- `app/src/main/java/com/sideroca/shinian/editor/NoteArticleLoader.kt` [verified] — 真实笔记唯一加载入口：v2 JSON decode（损坏走 ArticleRecovery）或旧 RichText migrate → VideoMediaNormalizer 方向归一化 → ArticleGeometryNormalizer 统一几何。 入口：NoteArticleLoader.load 不变量：新 v2 损坏绝不回落旧迁移成空文章，先恢复纯文本；所有加载入口统一面积/轮廓规范化；不丢文字 测试：LegacyRichTextMigrationTest；MigrationGapsTest；SmokeTest
- `app/src/main/java/com/sideroca/shinian/editor/AndroidTextMeasurer.kt` [verified] — TextMeasurer 的 Android TextPaint 实现：base/measure 按 fontSize/typeface（fontFamily）返回宽度/ascent/descent。 入口：AndroidTextMeasurer 不变量：测量与绘制使用同一字体/字号；不改变 Paint 全局状态外部 测试：EditorPerformanceTest
- `app/src/main/java/com/sideroca/shinian/editor/AndroidWordSegmenter.kt` [verified] — Android ICU 词典分词 WordSegmenter 实现，供 SmartSelection 长按选词。 入口：AndroidWordSegmenter 不变量：异常安全回退 null（由 SmartSelection 回退单字） 测试：SmartSelectionTest；LongPressSelectionViewTest
- `app/src/main/java/com/sideroca/shinian/editor/AndroidLegacyMediaSize.kt` [verified] — 旧 RichText 迁移时的媒体像素高度提供器（图片 bounds/视频 MMR+旋转交换）。 入口：AndroidLegacyMediaSizeProvider 不变量：只服务旧迁移；缺文件/失败返回 null 测试：LegacyRichTextMigrationTest
- `app/src/main/java/com/sideroca/shinian/editor/EditorMediaCache.kt` [verified] — 编辑器媒体位图缓存：图片/GIF 首帧（最长边 1280 降采样）、视频代表帧按显式旋转，LRU 字节预算 64MB/最多14张，失败集合。 入口：EditorMediaCache.bitmapFor 不变量：按源 key 缓存不每帧解码；不把降采样当保存数据（用于页内显示）；失败键上限 256 清理 测试：PaperAutoEditorTest TODO：解码缓存内部细节仅读主要路径；无独立单测。
- `app/src/main/java/com/sideroca/shinian/editor/EditorFormulaCache.kt` [partial] — 离线 KaTeX 公式位图缓存/异步渲染回调（复用 MathRenderer/assets/katex），渲染后通知编辑视图重绘；LaTeX 原文仍在对象 payload。 入口：EditorFormulaCache.bitmapFor/peek/destroy 不变量：公式图片不入文档数据；缓存随 Activity destroy 释放 测试：InlineObjectInsertTest TODO：未逐行读缓存键/异步回调实现。
- `app/src/main/java/com/sideroca/shinian/editor/EditorVideoLayer.kt` [partial] — 页内实时视频覆盖层：TextureView+MediaPlayer，多个视频同一坐标链（取 mediaOverlaySpecs）；旋转/裁切矩阵、声音按钮热区、同时播放/有声上限、声音图标闪现。 入口：EditorVideoLayer.sync/onPause/onResume/release；setMuted/isAudible 不变量：与文字/静态媒体同 padding 坐标；不消费编辑器触摸（MediaMaskedFrameLayout onTouch false）；静音/声源策略由 Settings 限制 测试：VideoMatrixTest；EditorPerformanceTest TODO：仅读几何/同步/上限主路径，未逐行读音频焦点/图标绘制。
- `app/src/main/java/com/sideroca/shinian/editor/EditorGifLayer.kt` [verified] — 页内 GIF/动态 WebP/APNG 覆盖层：AnimatedImageDrawable 播放，按 MediaOverlaySpec 定位/旋转/缩放/轮廓裁切。 入口：EditorGifLayer.sync/onPause/onResume/release 不变量：与静态媒体/视频同一坐标链与轮廓；不消费触摸；暂停/恢复同步 测试：UiImageFormatTest
- `app/src/main/java/com/sideroca/shinian/editor/MediaMaskedFrameLayout.kt` [verified] — 支持任意轮廓（凹边/洞）裁切的媒体覆盖层容器：dispatchDraw 用 MediaShapeRender.footprintLocalPath clipPath；不消费触摸。 入口：MediaMaskedFrameLayout.setMaskPlacement 不变量：路径与静态渲染/命中同一 MediaFootprint；onTouchEvent=false 触摸穿透 测试：MediaFootprintTest
- `app/src/main/java/com/sideroca/shinian/editor/MediaShapeRender.kt` [verified] — 统一 MediaFootprint 的 Android 绘制/裁切适配：pathFor/clip/footprintPagePath/footprintLocalPath/applyViewClip（Video/GIF Outline）；shapeKey 缓存键。 入口：MediaShapeRender.pathFor；footprintPagePath；footprintLocalPath；applyViewClip；shapeKey 不变量：只消费 MediaGeometry.footprintOf/pageFootprint；显式 footprint 优先；不另读旧 shape 字段 测试：MediaFootprintTest；MediaClipShapeBinderTest
- `app/src/main/java/com/sideroca/shinian/editor/MediaFullscreenDialog.kt` [partial] — 全屏媒体查看：纯黑沉浸、单击关闭、双击2.5×/复位、双指缩放1–8×、单指平移、视频循环/横竖屏旋转按钮与显式旋转矩阵。 入口：MediaFullscreenDialog.show 不变量：全屏保持原比例/与页内显式旋转一致；视频独立音频通道；不改文档 测试：VideoMatrixTest TODO：仅核对文件头/关键动作，未逐行读手势矩阵。
- `app/src/main/java/com/sideroca/shinian/editor/MediaNaturalSize.kt` [verified] — 新媒体插入原先尺寸：图片 BitmapFactory bounds、视频 MMR 宽高+显式 rotation 交换；带缓存。 入口：MediaNaturalSize.forImage/forVideo 不变量：视频按显式 rotation 只交换一次；无文件/失败返回 null 测试：MediaInsertionContourEdgeTest
- `app/src/main/java/com/sideroca/shinian/editor/VideoMediaNormalizer.kt` [verified] — 视频方向统一入口：加载时把带 rotation metadata 视频无损重封装成 .rot0.mp4，真实方向写 baseRotationDeg；normalize 不再改 placement 高度。 入口：VideoMediaNormalizer.normalize；normalizeDeg；totalRotation 不变量：真实方向显式存 block.baseRotationDeg；加载不静默缩放媒体尺寸；静态/视频/全屏共用 totalRotation 测试：VideoMatrixTest；LegacyRichTextMigrationTest
- `app/src/main/java/com/sideroca/shinian/editor/MediaPolygonEditorView.kt` [verified] — 媒体卡片自定义多边形点编辑器 View：归一化四点、拖顶点（凹多边形/吸附合并）、点边加点、删点/最长边加点/恢复矩形、实时裁切预览。 入口：MediaPolygonEditorView.setPoints/deleteSelectedPoint/insertPointOnLongestEdge/restoreRect 不变量：至少3点；坐标夹 0..1；松手回调 MediaPolygonGeometry 结果；只改显示形状 测试：MediaPolygonGeometryTest
- `app/src/main/java/com/sideroca/shinian/editor/RegionGrowRenderer.kt` [verified] — 新横向区域生长框装饰绘制器（两条折线生长/淡出，纯装饰不参与命中/布局）。 入口：RegionGrowRenderer.draw 不变量：只画装饰；不改变文字/区域几何 测试：RegionGrowHintTest

## `editor-panel` · 底部操作面板（工具定义/控制器/抽屉/面板壁纸）

- 状态：`verified`（核对：B237）
- 职责：编辑器底部操作面板：工具规格与默认顺序（EditorPanelSpecs）、点击/长按参数卡/拖拽交换/频次记录/自定义工具路由（EditorPanelController）、4×5 抽屉+单行格式栏 UI（EditorToolPanel）、面板壁纸 drawable。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/editor/panel/*.kt`
- 允许依赖 / 依赖方向：`core/action（BuiltInActions/registry）`, `core/edit（EditorSession）`, `editor/ui EditorUiKit`, `根目录 Settings（默认参数/顺序）`, `ui PageSpec 视图查询`
- 禁止依赖 / 约束：面板不直接实现样式/撤销规则；统一走动作层或 Activity 路由
- 先读入口：`app/src/main/java/com/sideroca/shinian/editor/panel/EditorPanelSpec.kt`, `app/src/main/java/com/sideroca/shinian/editor/panel/EditorPanelController.kt`, `app/src/main/java/com/sideroca/shinian/editor/panel/EditorToolPanel.kt`
- 测试契约：
  - **动作/面板相关测试（在 editor/core.action 包）**：`app/src/test/java/com/sideroca/shinian/core/action/EditorActionTest.kt`, `app/src/test/java/com/sideroca/shinian/editor/FrontendPolishUiTest.kt` — 面板工具顺序/默认参数/新按钮与卡片字段；动作层行为。

### 文件

- `app/src/main/java/com/sideroca/shinian/editor/panel/EditorPanelSpec.kt` [verified] — PanelToolSpec 数据类与 EditorPanelSpecs.defaultTools 默认工具列表（含 search 搜索、gif 动态图、flow_region 画区等 33 项）。 入口：PanelToolSpec；EditorPanelSpecs.defaultTools 不变量：id 唯一；actionId 可空（自定义工具走 Activity）；secondary 标记第二页/更多 测试：EditorPolishSettingsTest
- `app/src/main/java/com/sideroca/shinian/editor/panel/EditorPanelController.kt` [verified] — 面板控制器（约 1090 行）：工具顺序读取/规范化（媒体顺序/书页新页相邻）、点按/长按参数卡路由（B/I/字号/下划线/中划线/阴影/纸底/引用/字距/透明等）、默认参数持久化、使用频次记录 tapTool、动作调用 registry 与 onChanged。 入口：EditorPanelController.tapTool；invokeTool；refresh；handleTap/LongPress 不变量：按钮参数经 normalizeArg 统一颜色/数值；改动经动作层 EditorAction/EditorSession；工具顺序/默认参数写 Settings；无变化不触发 测试：EditorActionTest；FrontendPolishUiTest 拆分建议：1089 行：卡片构建方法多，可拆 panel/cards/ 子文件（字号/下划线/中划线/阴影/纸底/引用/参数卡），本轮不重构。
- `app/src/main/java/com/sideroca/shinian/editor/panel/EditorToolPanel.kt` [verified] — 底部操作面板 View（约 800 行）：单行格式栏+上滑抽屉（4×5 分页）、把手拖拽收起、长按拖拽交换按钮位置并持久化、状态高亮、面板壁纸/主题色应用。 入口：EditorToolPanel.bind/refreshStates/setDrawerOpen/applyTheme 不变量：不写业务规则；不关闭键盘；按钮顺序/状态由 controller 提供 测试：FrontendPolishUiTest
- `app/src/main/java/com/sideroca/shinian/editor/panel/PanelWallDrawable.kt` [verified] — 面板壁纸 drawable：center-crop 铺满+圆角裁切+纸色半透明遮罩保证按钮可读。 入口：PanelWallDrawable 不变量：只绘制背景，不接收触摸

## `editor-scene` · 无限画布页面/视图/存储 MVP（editor/scene）

- 状态：`partial`（核对：B237）
- 职责：终局无限画布 MVP：FinalSceneActivity 页面、SceneCanvasView 多文章块+相机变换绘制/缩放策略/命中、SceneStore 分画布保存摆放/相机/z序/成员与旧格式迁移。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/editor/scene/*.kt`
- 允许依赖 / 依赖方向：`core/model/layout`, `core/scene（SceneArticleBlock/PinchRotationGate）`, `根目录 Repo/ArticleCodec/Settings/主题`
- 禁止依赖 / 约束：文章内部仍走 ArticleLayout 本地排版，不随画布缩放改数据；低缩放禁编辑
- 先读入口：`app/src/main/java/com/sideroca/shinian/editor/scene/FinalSceneActivity.kt`, `app/src/main/java/com/sideroca/shinian/editor/scene/SceneCanvasView.kt`, `app/src/main/java/com/sideroca/shinian/editor/scene/SceneStore.kt`
- 测试契约：
  - **画布/场景核心相关测试**：`app/src/test/java/com/sideroca/shinian/core/scene/*.kt`, `app/src/test/java/com/sideroca/shinian/CanvasViewTest.kt`, `app/src/test/java/com/sideroca/shinian/CanvasMathTest.kt` — 场景模型/画布数学/双指门限；MVP UI 无独立测试。

### 文件

- `app/src/main/java/com/sideroca/shinian/editor/scene/FinalSceneActivity.kt` [partial] — 无限画布页面 MVP：加载笔记到 SceneCanvasView、相机平移/缩放/旋转、缩放阈值编辑策略、长按拖块、进入终局编辑页。 入口：FinalSceneActivity TODO：仅核对文件头与主要流程。
- `app/src/main/java/com/sideroca/shinian/editor/scene/SceneCanvasView.kt` [partial] — 无限画布视图 MVP：多文章块按相机/块变换绘制、本地文章排版缓存、低缩放禁编辑、屏幕→文章本地逆变换命中。 入口：SceneCanvasView TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/editor/scene/SceneStore.kt` [partial] — 画布状态存储：canvas_<id>.json 保存文章块变换/相机/z序/成员，scene_index.json 映射 noteId→canvasId，旧 final_scene.json 迁移。 入口：SceneStore 不变量：分文件保存；旧版首次访问迁移不丢成员 TODO：仅核对文件头。

## `editor-ui` · 编辑器旧版 UI 积木/色板/皮肤色槽（EditorUiKit/ColorSwatchGridView/SkinStore）

- 状态：`verified`（核对：B237）
- 职责：编辑器页使用的旧版 UI 套件：卡片/按钮/滑条/色板/Popup 居中卡/颜色盘/两页卡（EditorUiKit）；单 View Canvas 色块网格（ColorSwatchGridView）避免数百 View 卡顿；主题混搭语义色槽解析 SkinStore。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/editor/ui/*.kt`
- 允许依赖 / 依赖方向：`根目录 Themes/TextPalette/Settings/Touch/R.drawable`, `Android UI`
- 禁止依赖 / 约束：不直接改文档/EditorSession 业务状态；只做 UI 构建与颜色解析
- 先读入口：`app/src/main/java/com/sideroca/shinian/editor/ui/EditorUiKit.kt`, `app/src/main/java/com/sideroca/shinian/editor/ui/ColorSwatchGridView.kt`, `app/src/main/java/com/sideroca/shinian/editor/ui/SkinStore.kt`
- 测试契约：
  - **编辑器卡片/色板/重置相关测试**：`app/src/test/java/com/sideroca/shinian/editor/FrontendPolishUiTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/UiFullResetTest.kt` — 卡片文案/字段、主题色槽与完整重置不碰笔记内容。

### 文件

- `app/src/main/java/com/sideroca/shinian/editor/ui/EditorUiKit.kt` [verified] — 编辑器 UI 工具集：box/title/sectionLabel/hint/chip/actionButton/field/sliderRow（带 Ratchet 棘轮+拖动降透明）/showCard 居中 Popup（focusable 输入）/showTwoPageCard/颜色盘（传统色+64主题色+Alpha+Hex 输入）。 入口：EditorUiKit.showCard；showTwoPageCard；showColorPalette；chip；field；sliderRowWithTracking 不变量：卡片宽度最多304dp/屏高62%可滚动；滑条拖动只降卡片 alpha 不遮预览；颜色盘色块完整 7 列不截断；Popup 可点外关闭 测试：FrontendPolishUiTest；UiCardHostViewTest
- `app/src/main/java/com/sideroca/shinian/editor/ui/ColorSwatchGridView.kt` [verified] — 单 View Canvas 色块网格（7 列/30dp/gap 4dp）分页/选中回调，替代数百 TextView+GradientDrawable。 入口：ColorSwatchGridView.setColors/setSelection/columns/cellPx/gapPx/onPick 不变量：只为可见色块创建绘制不建子 View；色块完整不裁切 测试：FrontendPolishUiTest
- `app/src/main/java/com/sideroca/shinian/editor/ui/SkinStore.kt` [verified] — 主题混搭基础：64 套语义色槽+用户覆盖层+组件皮肤（图片/颜色/点击特效）解析顺序 用户覆盖→主题→fallback。 入口：SkinStore.resolveColor；ComponentSkin；resolveComponent 不变量：不覆盖不写盘；主题切换/恢复默认由 Settings/Themes 管 测试：SettingsPageProfileTest

## `frontend-root` · 拾念前端 / 主题 / 首页 / 设置 / 卡片与根目录 Activity 群（com.sideroca.shinian 根包）

- 状态：`partial`（核对：B237 / 2027-01-02）
- 职责：首页/外观页/自定义外观/主题混搭/卡片与文件夹形状/旧 UiEdit 狙击镜/壁纸与视频取景/设置搜索等前端界面与根目录入口；根目录其余非 UI 文件以 unverified 占位登记，待逐系统补全或移交。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/*.kt`
- 测试归属（scope.owns_tests）：`app/src/test/java/com/sideroca/shinian/*.kt`
- 允许依赖 / 依赖方向：`core/ui + ui 引擎（PageSpec/主题/覆盖/方案）`, `Settings/Themes/SkinStore/UiEdit（旧自定义层）`, `core/model|layout|edit 等核心（经 Activity 调用）`
- 禁止依赖 / 约束：本模块是根目录前端/Activity 群；不要把 core/ui、ui/ 的规则搬进 Activity（新逻辑优先 core/ui 或独立系统文件夹）；实验室入口保留不删，但不纳入 UI 自由度主线
- 先读入口：`app/src/main/java/com/sideroca/shinian/MainActivity.kt`, `app/src/main/java/com/sideroca/shinian/LookActivity.kt`, `app/src/main/java/com/sideroca/shinian/Settings.kt`, `app/src/main/java/com/sideroca/shinian/Themes.kt`, `app/src/main/java/com/sideroca/shinian/UiEdit.kt`, `app/src/main/java/com/sideroca/shinian/ScopeEditSession.kt`
- 测试契约：
  - **根目录前端/卡片/黑洞/设置/绘制相关测试（总契约）**：`app/src/test/java/com/sideroca/shinian/*.kt` — 根目录 14 个测试文件：设置默认/页面 profile/卡片翻转/画布/黑洞/视频矩阵/封面/对话框等；部分未逐文件通读（unverified 组，待补强）

### 文件

- `app/src/main/java/com/sideroca/shinian/AiApiServer.kt` [partial] — 本地 AI 接口（127.0.0.1:8791）：capabilities/notes/palettes/assets/state/snapshot/action/media upload；AiEditorHost/AiApiBridge；当前大多数动作要求 FinalEditActivity 前台。 入口：AiApiServer；AiEditorHost；AiApiBridge 不变量：只监听 127.0.0.1；内容限制 128MB；无 token；/v1/state 仅当前打开笔记；/v1/notes 不返回正文；无 UI/主题包接口
- `app/src/main/java/com/sideroca/shinian/App.kt` [unverified] — 黑匣子：任何崩溃都把堆栈存下来，下次打开 App 时展示（方便截图反馈） 拆分建议：UI 代理未通读；待相应系统负责人补全职责/入口/不变量（占位条目，可整体移交给更合适模块） TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/AppearanceActivity.kt` [unverified] — 外观/设置相关 Activity（待确认具体路由；与 LookActivity/主题行为相关，未全文通读）。 入口：AppearanceActivity TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/AudioLinkOverlay.kt` [partial] — 首页声音按钮连线覆盖层绘制/动画（按 HomeAudioLinkStyle/Settings）。 入口：AudioLinkOverlay
- `app/src/main/java/com/sideroca/shinian/AudioNotePlayer.kt` [unverified] — 笔记内音频条/音频胶囊播放器（MediaPlayer 状态/进度通知）。 入口：AudioNotePlayer TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/AudioNoteService.kt` [unverified] — 笔记音频前台服务（切后台/锁屏继续播放音频条）。 入口：AudioNoteService TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/BackNoteStore.kt` [unverified] — 卡片背面笔记内容存储辅助。 入口：BackNoteStore TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/Backup.kt` [unverified] — 备份/恢复 ZIP（自动备份只纯文本、导出全量清临时 zip）。 入口：Backup TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/ButtonStyleActivity.kt` [partial] — 文件夹按钮外观设置（形状/大小/颜色/预览），写 Settings/FolderPalette/ShapePaths 相关字段。 入口：ButtonStyleActivity 不变量：预览与首页文件夹共用 ShapePaths/FolderShapeDrawable
- `app/src/main/java/com/sideroca/shinian/CanvasMath.kt` [unverified] — 画布坐标/缩放/边界数学纯函数。 入口：CanvasMath 测试：CanvasMathTest TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/CanvasView.kt` [unverified] — 首页自由画布视图/卡片容器（拖拽/缩放/滚动/点击代理）。 入口：CanvasView 测试：CanvasViewTest TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/CanvasViewport.kt` [unverified] — 画布视口变换（缩放/偏移/适配）。 入口：CanvasViewport TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/CardFlipBackContent.kt` [partial] — 卡片背面粉色自由纸卡内容与渲染辅助。 入口：CardFlipBackContent
- `app/src/main/java/com/sideroca/shinian/CardFlipMath.kt` [partial] — 卡片翻转物理/角度/吸附数学（纯逻辑）。 入口：CardFlipMath 不变量：拖过半阈值吸附/甩动惯性/多圈衰减 测试：CardFlipMathTest
- `app/src/main/java/com/sideroca/shinian/CardFlipView.kt` [partial] — 首页卡片翻转视图/两面内容/翻转动画与裁剪形状（CardFlipView + clipFaceToShape）。 入口：CardFlipView 不变量：翻转角度与触摸手势；正反面切换不清数据 测试：CardFlipViewTest
- `app/src/main/java/com/sideroca/shinian/CardWallDrawable.kt` [unverified] — 卡片壁纸背景 Drawable。 入口：CardWallDrawable TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/Cleanup.kt` [unverified] — 文本清理工具（去空行/空白/格式清理等）。 入口：Cleanup TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/CropActivity.kt` [unverified] — 图片裁剪取景 Activity（壁纸/封面等；UiEditHost 排除该页）。 入口：CropActivity TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/CropOverlayView.kt` [unverified] — 取景框形状：默认 rect；首页卡片取景传 roundrect/circle/...（与卡片本体同一套 ShapePaths） 拆分建议：UI 代理未通读；待相应系统负责人补全职责/入口/不变量（占位条目，可整体移交给更合适模块） TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/Cursors.kt` [partial] — 光标样式：预览 Drawable、旧 EditText setTextCursorDrawable 兼容、导入自定义光标图（缩到高<=132/宽<=72）写 cursor_custom.png。 入口：Cursors 不变量：Settings.cursorStyle() 含 #2 策略生效样式；自定义图缺失回退 null/系统 测试：SelectionHandleStyleTest? 非直接
- `app/src/main/java/com/sideroca/shinian/CustomStyleActivity.kt` [partial] — 自定义外观页：光标（含 #2 策略 chips/导入）、燃烧音效/特效（预设/时长/自定义素材/#2 策略）、点击音（全局/空白/光标/音量）、选区手柄样式、卡片翻转、黑洞颜色等。 入口：CustomStyleActivity 不变量：设置项写 Settings；#2 策略 on/system/off；色盘/预览即时刷新 测试：SmokeTest；ClickSoundSettingsUiTest? 非直接 拆分建议：1919 行，建议拆成光标/燃烧/点击音/选区手柄/卡片翻转分节
- `app/src/main/java/com/sideroca/shinian/Db.kt` [unverified] — SQLite 数据库初始化/迁移与 DAO 辅助。 入口：Db TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/Diagnostics.kt` [unverified] — 运行诊断/事件/不变量检查辅助。 入口：Diagnostics TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/DiagnosticsActivity.kt` [unverified] — 诊断信息/日志查看 Activity。 入口：DiagnosticsActivity TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/Doc.kt` [unverified] — 文档/文件导出辅助。 入口：Doc TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/DynamicWall.kt` [partial] — 动态壁纸（GIF/视频/图片）文件/kind/矩阵/壁纸页资源辅助（wallValue/kind/pageFile/copyUri/imageViewCropMatrix/videoMatrix/windowAspect）。 入口：DynamicWall 不变量：动态图/视频按取景 focus/zoom/pan 矩阵；原动画保留 测试：VideoMatrixTest
- `app/src/main/java/com/sideroca/shinian/EditorSpans.kt` [unverified] — 编辑器自定义 Span（行内对象等旧辅助？与 core/model 关系待核）。 入口：EditorSpans TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/ExperimentActivity.kt` [unverified] — 实验室：物理实验。 入口：ExperimentActivity TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/FolderActivity.kt` [unverified] — 文件夹内页面 Activity：文件夹内笔记卡片列表/新建/整理/返回；与 MainActivity 共用部分卡片逻辑。 入口：FolderActivity TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/FolderPalette.kt` [partial] — 文件夹按钮调色板/预设颜色。 入口：FolderPalette
- `app/src/main/java/com/sideroca/shinian/FolderShapeDrawable.kt` [partial] — 文件夹按钮形状 Drawable（圆角/圆/自定义路径/颜色）。 入口：FolderShapeDrawable
- `app/src/main/java/com/sideroca/shinian/Fonts.kt` [unverified] — 正文字体：系统三档 + 内置三款（已裁剪常用字集）。 拆分建议：UI 代理未通读；待相应系统负责人补全职责/入口/不变量（占位条目，可整体移交给更合适模块） TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/Geo.kt` [unverified] — 几何计算辅助工具。 入口：Geo TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/GlowLabActivity.kt` [unverified] — 实验室：发光效果实验室。 入口：GlowLabActivity TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/GlyphLabels.kt` [unverified] — 字形/符号标签辅助。 入口：GlyphLabels TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/GravityLens.kt` [unverified] — 引力透镜效果数学/渲染辅助。 入口：GravityLens 测试：GravityLensLegacyTest TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/HoleEatView.kt` [unverified] — 黑洞吞噬删除动画覆盖视图。 入口：HoleEatView TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/HoleFx.kt` [unverified] — 首页黑洞特效/渲染逻辑。 入口：HoleFx TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/HolePreviewView.kt` [unverified] — 黑洞外观预览视图（设置/实验页）。 入口：HolePreviewView TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/HoleVideoProtoActivity.kt` [unverified] — M14 黑洞视频皮肤原型（实验入口，保留不删；不纳入 UI 自由度主线）。 入口：HoleVideoProtoActivity TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/HoleVideoView.kt` [unverified] — 黑洞视频皮肤视图。 入口：HoleVideoView TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/HoleView.kt` [unverified] — 首页黑洞主视图。 入口：HoleView TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/HomeAudioLinkStyle.kt` [partial] — 首页声音连线样式配置解析（粗细/透明度/发光/图片）。 入口：HomeAudioLinkStyle
- `app/src/main/java/com/sideroca/shinian/HomeCardSpec.kt` [partial] — 首页笔记卡片默认比例/形状/圆角读取约定（Settings.noteCardShape/Radius -> 默认值）。 入口：HomeCardSpec 不变量：每卡形状/圆角来自 Settings，供 CardFlipView/取景共用
- `app/src/main/java/com/sideroca/shinian/InlineVideoSound.kt` [unverified] — 行内视频声音按钮状态/绘制辅助。 入口：InlineVideoSound TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/LabActivity.kt` [unverified] — 实验室总入口 PageSpec lab（7 个实验入口；按用户要求不纳入自由度主线）。 入口：LabActivity TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/LayoutPreviewActivity.kt` [unverified] — 实验室：版式预览（实验室入口保留，不纳入自由度主线）。 入口：LayoutPreviewActivity TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/LayoutView.kt` [unverified] — 布局预览/排版实验辅助视图。 入口：LayoutView TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/LogActivity.kt` [partial] — 运行日志 Activity（设置→运行日志入口）。 入口：LogActivity
- `app/src/main/java/com/sideroca/shinian/Logs.kt` [unverified] — 运行日志落盘/读取/导出辅助。 入口：Logs TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/LookActivity.kt` [partial] — 外观设置页 Activity：标题/完成/搜索、LookBar 壁纸遮罩、PageSpec look 渲染与 pageActions 注册、设置页背景/操作面板壁纸、壁纸边缘平移弹窗（含 #37 滑条 UI 模式选项）、首页氛围/声音连线/布局方案等入口。 入口：LookActivity；panSpeedDialog；applySettingsPageBackground 不变量：look 主体来自 UiPack.pages.look；编辑 JSON/旧 NativeSlot 迁移；搜索不命中时结果区替换正文；修改背景/主题后 onResume recreate/refresh 测试：LookPageSpecViewTest；SettingsPageProfileTest 拆分建议：1994 行，建议拆出设置页入口/背景/搜索/弹窗 action 注册
- `app/src/main/java/com/sideroca/shinian/LookBar.kt` [partial] — 首页/设置页壁纸条控件：壁纸选择/预设/相册/动态图视频取景/遮罩浓度/卡片浓度/顶部实时预览。 入口：LookBar 不变量：回调写 Settings wall 并刷新父页面；预览用壁纸缓存/矩阵
- `app/src/main/java/com/sideroca/shinian/MainActivity.kt` [partial] — 首页 Activity：自由画布/卡片与文件夹拖拽缩放、页面标签/壁纸/黑洞集成、HomePageSpec chrome 切片渲染与 UiControl apply/overlay；#37 媒体位置滑条的 UI 隐身/半透明与点击先收起逻辑。 入口：MainActivity；dispatchTouchEvent；showWallControlsOnTap；setWallSliderUiActive；hideWallPanSlider 不变量：首页动态卡片画布不 PageSpec 化；滑条显示时按设置隐藏/降透明 mainContent/pageBar/bottomBar；滑条/喇叭按钮始终可见；点击先收起滑条并吞掉该手势防误触；旧笔记文字不丢 测试：SmokeTest；CanvasViewTest；BlackHoleHiddenTest（未全通读） 拆分建议：5473 行巨型文件，职责混杂（首页/画布/卡片/黑洞/滑条/设置入口/快捷键），后续按系统拆分首页画布、卡片视图、壁纸/滑条控制器
- `app/src/main/java/com/sideroca/shinian/MathRenderer.kt` [unverified] — 公式渲染辅助（LaTeX → 绘制/缓存）。 入口：MathRenderer TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/MathSpan.kt` [unverified] — 行内公式 Span 绘制。 入口：MathSpan TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/PageTurnOverlayView.kt` [unverified] — 书页翻页覆盖视图（magic/翻页动画配合）。 入口：PageTurnOverlayView TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/Pager.kt` [unverified] — 笔记分页辅助工具。 入口：Pager TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/PaintMeasurer.kt` [unverified] — Pager.Measurer 的 Paint 实现。字号在每次测量前同步。 拆分建议：UI 代理未通读；待相应系统负责人补全职责/入口/不变量（占位条目，可整体移交给更合适模块） TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/Palette.kt` [unverified] — 通用色彩/调色板常量工具（与 64 主题/UiPalette 不同层的旧工具）。 入口：Palette TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/PaletteStyles.kt` [unverified] — 调色板样式辅助。 入口：PaletteStyles TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/Ratchet.kt` [unverified] — 拾念主题适配的滑条棘轮卡位：实际逻辑在 UI 引擎通用 `ui/UiSeekRatchet`， 拆分建议：UI 代理未通读；待相应系统负责人补全职责/入口/不变量（占位条目，可整体移交给更合适模块） TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/ReadabilityLabActivity.kt` [unverified] — 实验室：可读性实验室。 入口：ReadabilityLabActivity TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/Repo.kt` [unverified] — 笔记/文件夹数据仓库（Repo：创建/读取/更新/列表/删除/排序/字段）。 入口：Repo 不变量：笔记内容含 ArticleCodec/RichText；删除为回收站语义 TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/RichText.kt` [partial] — 旧富文本字符串 ↔ 纯文本/span 转换（Article 新格式之前/兼容用）。 入口：RichText
- `app/src/main/java/com/sideroca/shinian/ScopeEditSession.kt` [partial] — 旧版自定义模式（狙击镜）交互会话：选中 View、拖动偏移/缩放/旋转/透明/隐藏/文字/文字色、范围编辑与清理，写 UiEdit；布局方案隔离。 入口：ScopeEditSession 不变量：输入框 EditText 不改文字；操作映射到 UiEdit keys；退出/重建恢复 测试：ScopeEditSession手测 拆分建议：1159 行，建议按手势/面板/文字编辑拆分或随旧 UiEdit 一起收口
- `app/src/main/java/com/sideroca/shinian/SearchEditText.kt` [unverified] — 首页搜索框：键盘弹起时系统返回键会先交给 IME（只收键盘，Activity.onBackPressed 收不到）， 拆分建议：UI 代理未通读；待相应系统负责人补全职责/入口/不变量（占位条目，可整体移交给更合适模块） TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/Settings.kt` [partial] — 全局设置门面（SharedPreferences "shinian"）：外观/主题/字号/字色/纸底/壁纸/面板/滑条与 #2 策略、点击音、燃烧、选区手柄、卡片形状、默认文字样式、搜索索引辅助等。 入口：Settings 不变量：字段默认值保持旧行为；新增项只往末尾或独立 key；#2 策略默认 on；旧数据未保存沿用默认 测试：SettingsPageProfileTest；SettingsStyleDefaultsTest；EditorPolishSettingsTest 拆分建议：1843 行，建议按域拆 Settings 扩展/迁移常量
- `app/src/main/java/com/sideroca/shinian/SettingsSearchIndex.kt` [partial] — 设置搜索索引：条目 title/category/activityClass/scrollText 的静态列表与搜索匹配。 入口：SettingsSearchIndex；search 不变量：搜索子串/多词/大小写不敏感；结果点击跳 Activity 或滚动高亮 测试：SettingsPageProfileTest? 间接
- `app/src/main/java/com/sideroca/shinian/SettingsSearchUi.kt` [partial] — 设置搜索滚动定位/高亮：scrollToText 在 View 树中找文本并滚动/闪烁高亮。 入口：SettingsSearchUi
- `app/src/main/java/com/sideroca/shinian/ShapePaths.kt` [partial] — 首页卡片/文件夹形状 Path 生成与裁剪公共工具。 入口：ShapePaths 不变量：所有卡片/文件夹/封面裁剪共用同一形状路径
- `app/src/main/java/com/sideroca/shinian/ShapePreviewLayout.kt` [partial] — 形状选择预览布局（卡片/文件夹形状小预览）。 入口：ShapePreviewLayout
- `app/src/main/java/com/sideroca/shinian/SpUtil.kt` [unverified] — sp → px 统一入口（兼容 Android 14+ 非线性字体缩放）： 拆分建议：UI 代理未通读；待相应系统负责人补全职责/入口/不变量（占位条目，可整体移交给更合适模块） TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/Sweep.kt` [unverified] — 清理无主媒体/临时文件；解析失败整轮跳过。 入口：Sweep TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/TextPalette.kt` [partial] — 正文/字色中国传统色板：8 常用色 + 35 传统色（7 行×5 列）。 入口：TextPalette 不变量：传统色按 35 固定，不混白色；供字色调色板使用 测试：NoteColorTest? 间接
- `app/src/main/java/com/sideroca/shinian/ThemeActivity.kt` [partial] — 64 套配色主题选择页（Themes.select），按分组展示色板。 入口：ThemeActivity 不变量：选择后持久化 themeId 并刷新
- `app/src/main/java/com/sideroca/shinian/ThemeMixActivity.kt` [partial] — 主题混搭页：PageSpec theme_mix（五 Tab NativeSlot）+ SkinStore 色槽/组件皮肤编辑 + 高级编辑入口。 入口：ThemeMixActivity 不变量：改 SkinStore 并刷新；主题包导入导出走 UiPack 测试：ThemeMixActivity手测
- `app/src/main/java/com/sideroca/shinian/Themes.kt` [partial] — 64 套主题/配色读取与 R.attr 映射（Themes.palettes/select/color/applyTheme/byId）及主题版本号。 入口：Themes 不变量：主题资源来自 assets/palettes.json；主题切换需 refresh/recreate；语义色与 SkinStore 可叠加 测试：UiControlModelTest? 间接
- `app/src/main/java/com/sideroca/shinian/Touch.kt` [unverified] — 统一触感：按下缩一点、影子收拢；松手带过冲弹回来（回弹感） 拆分建议：UI 代理未通读；待相应系统负责人补全职责/入口/不变量（占位条目，可整体移交给更合适模块） TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/TrashActivity.kt` [partial] — 回收站 Activity（恢复/彻底删除笔记）。 入口：TrashActivity
- `app/src/main/java/com/sideroca/shinian/UiEdit.kt` [partial] — 旧版 UiEdit 通用持久化：任意 View 文字/偏移/alpha/隐藏/缩放/旋转/文字缩放/文字色，key 按 id/路径/布局方案，JSON 导出导入（原始 prefs entries + layoutProfiles + screen）。 入口：UiEdit；exportJson；importJson；applyAll；keyFor 不变量：EditText 永不改文字；布局方案前缀 layout:<方案>/；导入清空旧 entries 后重放；偏移按设计宽 1440 归一化 测试：UiEdit? 无独立测试；手测 拆分建议：注：本模块是旧自定义层，与 UiPack 未统一（见代码索引 UI 架构缺口报告）
- `app/src/main/java/com/sideroca/shinian/UiEditBall.kt` [partial] — 自定义模式悬浮球（可拖动/长按隐藏/位置恢复）。 入口：UiEditBall 不变量：位置存 Settings；不抢占触摸
- `app/src/main/java/com/sideroca/shinian/UiEditHost.kt` [partial] — 狙击镜跨页面宿主：所有 AppCompatActivity onResume 挂悬浮球/重放 UiEdit.applyAll，进入 ScopeEditSession，返回键先退模式。 入口：UiEditHost；install；startScope；finishIfEditing 不变量：只支持 AppCompatActivity（CropActivity 除外）；onPause 结束 session；不改页面业务
- `app/src/main/java/com/sideroca/shinian/VideoCropActivity.kt` [unverified] — 视频/动态图取景 Activity（focusX/Y/zoom 返回给调用方）。 入口：VideoCropActivity TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/VideoFrameDecoder.kt` [unverified] — 视频首帧/关键帧解码辅助。 入口：VideoFrameDecoder TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/VideoMatrixMath.kt` [partial] — 视频/动图取景矩阵纯数学（fit/zoom/pan/focus），被 DynamicWall/VideoCrop 共用。 入口：VideoMatrixMath 测试：VideoMatrixTest
- `app/src/main/java/com/sideroca/shinian/VideoNormalizer.kt` [unverified] — 视频导入规范化（旋转/编码/尺寸）与结果缓存，供插入媒体/拍摄视频。 入口：VideoNormalizer TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/VideoPlayback.kt` [unverified] — 视频播放辅助（MediaPlayer/TextureView 等）。 入口：VideoPlayback TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）
- `app/src/main/java/com/sideroca/shinian/VideoSoundOverlayView.kt` [partial] — 视频全屏/卡片右下角声音按钮方块覆盖层（只命中按钮区域，其余触摸穿透）。 入口：VideoSoundOverlayView
- `app/src/main/java/com/sideroca/shinian/WallDrawable.kt` [unverified] — 壁纸 Drawable 辅助（位图/裁剪/变换）。 入口：WallDrawable TODO：TODO：未由 UI 代理通读；待补 role/entry/invariants/tests（占位登记，不编造）

### 备注

- 根目录仍有大量前端/数据/AI/备份/实验文件未由 UI 代理通读，已按文件登记为 unverified 占位；后续应按系统迁移入口或补读。
- MainActivity/Settings/CustomStyleActivity/ScopeEditSession 为超大/混杂文件，已写拆分建议；本轮不做业务重构。
- 旧 UiEdit（狙击镜）与 UiPack 两套自定义数据尚未统一；UiEdit 的 JSON 导出包含 raw prefs + layoutProfiles + screen。

## `fx` · 删除燃烧特效（文字/媒体/折叠/公式 + 音效/自定义贴图）

- 状态：`partial`（核对：B237）
- 职责：删除燃烧特效：文字字身燃烧/媒体折叠公式从下往上 bitmap 燃烧、粒子/火焰线、自定义贴图管理与音效播放（节流）；画质/特效不因性能降级。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/fx/*.kt`
- 允许依赖 / 依赖方向：`Android Canvas/Bitmap/SoundPool`, `根目录 Settings/BurnSound 配置`
- 禁止依赖 / 约束：不参与排版/数据删除正确性（只负责视觉/音效）
- 先读入口：`app/src/main/java/com/sideroca/shinian/fx/BurnFx.kt`, `app/src/main/java/com/sideroca/shinian/fx/BurnEffect.kt`, `app/src/main/java/com/sideroca/shinian/fx/BurnSound.kt`, `app/src/main/java/com/sideroca/shinian/fx/BurnOverlayView.kt`
- 测试契约：
  - **相关 UI/特效冒烟**：`app/src/test/java/com/sideroca/shinian/ui/UiFullResetTest.kt` — 燃烧配置/重置边界；特效像素无独立单测。

### 文件

- `app/src/main/java/com/sideroca/shinian/fx/BurnFx.kt` [partial] — 删除燃烧粒子/火焰核心：文字燃烧白热变色上飘+火星/烟/灰烬；媒体/折叠/公式位图从下往上烧；经典/冷焰/赤焰/自定义贴图。 入口：BurnFx.fire/fireAt/fireRect；BurnFx.GlyphPos 不变量：特效不改变数据/布局；系统关闭动画时按策略跳过（BurnEffectEnabled） TODO：未逐行读粒子/绘制实现。
- `app/src/main/java/com/sideroca/shinian/fx/BurnEffect.kt` [partial] — 燃烧自定义贴图管理：导入/缓存/宽泛图片格式（GIF 首帧）与贴图加载。 入口：BurnEffect TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/fx/BurnOverlayView.kt` [partial] — 删除燃烧覆盖层 View：传入已捕获屏幕位图与烧除矩形，从下往上烧，结束移除。 入口：BurnOverlayView.start TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/fx/BurnSound.kt` [partial] — 删除燃烧音效：内置/自定义音频、SoundPool 懒加载、140ms 节流、系统静音/策略判断。 入口：BurnSound.play/warmUp TODO：仅核对文件头。

## `infinity` · ∞ 盒子阵列 Android GL 渲染与内容纹理提供（infinity/）

- 状态：`partial`（核对：B237）
- 职责：∞ 盒子阵列 Android 侧：GLSurfaceView 宿主 InfinityRenderer/GLES3 后端 InfinitySceneRenderer（按材质分批 instancedMesh/内容纹理）、槽位存储 InfinitySlots、隔离原型页 InfinityProtoActivity、Note→文字贴图内容提供者。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/infinity/*.kt`
- 测试归属（scope.owns_tests）：`app/src/test/java/com/sideroca/shinian/infinity/*.kt`
- 允许依赖 / 依赖方向：`core/scene3d（InfinityField/InfinityScene/SceneFrame3D/SceneRenderer/SceneTextTextureSpec）`, `Android GLES3`, `根目录 Note/Repo`
- 禁止依赖 / 约束：GL 后端只消费 SceneFrame3D，不自己算运动/命中/层级；不修改笔记数据
- 先读入口：`app/src/main/java/com/sideroca/shinian/infinity/InfinityRenderer.kt`, `app/src/main/java/com/sideroca/shinian/infinity/InfinitySceneRenderer.kt`, `app/src/main/java/com/sideroca/shinian/infinity/NoteInfinityContentProvider.kt`
- 测试契约：
  - **∞ 内容提供者与相关核心**：`app/src/test/java/com/sideroca/shinian/infinity/*.kt` — Note 槽位→文字纹理 spec 映射/缺数据回退；GL 无自动化像素测试。

### 文件

- `app/src/main/java/com/sideroca/shinian/infinity/InfinityRenderer.kt` [partial] — ∞ GLSurfaceView.Renderer 宿主：生命周期/触摸相机/每帧 Scene3D→SceneFrame3D 交给 InfinitySceneRenderer。 入口：InfinityRenderer TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/infinity/InfinitySceneRenderer.kt` [partial] — Android GLES3 后端实现 SceneRenderer：按材质分批 InstancedMesh、内容纹理贴盒子正面 UV、资源释放。 入口：InfinitySceneRenderer TODO：未逐行读 GL 实现。
- `app/src/main/java/com/sideroca/shinian/infinity/InfinityMesh.kt` [unverified] — ∞ 盒子 cassete.bin 网格解析（分批 part 顶点/索引）。 入口：InfinityMesh TODO：仅核对声明。
- `app/src/main/java/com/sideroca/shinian/infinity/InfinitySlots.kt` [unverified] — ∞ 槽位本地数据与 InfinitySlotStore（持久化/读取）。 入口：InfinitySlot；InfinitySlotStore TODO：仅核对声明。
- `app/src/main/java/com/sideroca/shinian/infinity/InfinityProtoActivity.kt` [unverified] — ∞ 隔离原型试玩 Activity（142 槽假数据/Instanced/触摸相机/FPS），不影响 MainActivity。 入口：InfinityProtoActivity TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/infinity/SceneContentTextureProvider.kt` [partial] — 内容纹理帧快照接口/SceneContentTextureFrame（key 变全量重传，dirtyRect 局部）。 入口：SceneContentTextureProvider；SceneContentTextureFrame TODO：仅核对声明。
- `app/src/main/java/com/sideroca/shinian/infinity/NoteInfinityContentProvider.kt` [partial] — ∞ contentKey(`infinity:<slot>`)→当前页 Note 标题/正文→SceneTextTextureSpec；槽位顺序对应 notes 顺序；缺数据返回 null 回退。 入口：NoteInfinityContentProvider 不变量：只读 Note 不修改；槽位越界/空文本安全 null

## `labs` · 实验室原型试玩页（ProtoV3LabActivity）

- 状态：`partial`（核对：B237）
- 职责：实验室 v3 排版原型的 Android 试玩壳（不碰旧编辑器数据/存储）。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/labs/*.kt`
- 允许依赖 / 依赖方向：`core/proto`
- 禁止依赖 / 约束：不写正式笔记数据
- 先读入口：`app/src/main/java/com/sideroca/shinian/labs/ProtoV3LabActivity.kt`

### 文件

- `app/src/main/java/com/sideroca/shinian/labs/ProtoV3LabActivity.kt` [partial] — v3 原型试玩 Activity：左右独立段/段中插媒体/回车/点击/面积/重叠与形状占位的交互壳。 入口：ProtoV3LabActivity TODO：仅核对文件头，未逐行读 UI 细节。

## `magic` · 魔法报纸/拟真翻页 GL 渲染（PageCurl/PageMesh/LiveMedia/PageTurnRenderer/MagicPaperView）

- 状态：`partial`（核对：B237）
- 职责：翻页动画数学与 GL 渲染：PageCurl 卷页模型、PageMesh 三角网格/顶点缓冲、LiveMedia 视频/GIF 实时帧随页弯曲、PageTurnRenderer GL 渲染器、MagicPaperView GLSurfaceView 宿主（REST/TURN/HOLD 状态机）。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/magic/*.kt`
- 允许依赖 / 依赖方向：`Android GLES/GLSurfaceView/OpenGL`, `core/model（媒体/页面数据）`, `VideoFrameDecoder/GIF 层`
- 禁止依赖 / 约束：翻页动画不改文档；不改正文布局，只消费截图/live 层描述
- 先读入口：`app/src/main/java/com/sideroca/shinian/magic/MagicPaperView.kt`, `app/src/main/java/com/sideroca/shinian/magic/PageTurnRenderer.kt`, `app/src/main/java/com/sideroca/shinian/magic/PageCurl.kt`
- 测试契约：
  - **翻页/卡片数学相关测试**：`app/src/test/java/com/sideroca/shinian/CardFlipMathTest.kt` — 翻页/卡片数学核心；GL 动画无自动化像素测试。

### 文件

- `app/src/main/java/com/sideroca/shinian/magic/PageCurl.kt` [partial] — 纯 Kotlin 卷页数学：折线 foldX(t) 从右向左扫、平放/卷起区域/厚度阴影参数。 入口：PageCurl TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/magic/PageMesh.kt` [partial] — 三角网格顶点缓冲 VertexSink（位置3+明暗1+uv2+页坐标2）。 入口：VertexSink TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/magic/LiveMedia.kt` [partial] — 翻页 live 媒体层描述（元素/裁剪/可见区/UV/当前帧源）与采样。 入口：LiveMediaSpec TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/magic/PageTurnRenderer.kt` [partial] — GLSurfaceView.Renderer：编排卷页网格/两张纸页纹理/两页 live 媒体层着色器与逐帧绘制。 入口：PageTurnRenderer；TurnSpec TODO：未逐行读 GL 着色器/纹理上传。
- `app/src/main/java/com/sideroca/shinian/magic/MagicPaperView.kt` [partial] — 魔法报纸 GLSurfaceView 宿主：REST 仅画 live 小矩形透明露出下层编辑器、TURN 整屏卷页、HOLD 保持终态等切页；Listener。 入口：MagicPaperView.beginTurn/enterRest；Listener TODO：仅核对文件头。

## `paper-android` · 纸底 Android 适配（采样/绘制/标题/翻页烘焙/可读性实验室）

- 状态：`partial`（核对：B237）
- 职责：paper/ Android 实现：壁纸亮度采样（AutoPaperSampler）、局部纸底羽化绘制（PaperBackdropPainter）、标题自动纸底（PaperTitleEditText）、翻页纸页烘焙（PagePaperBaker）、可读性实验室预览（ReadabilityLabView）。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/paper/*.kt`
- 测试归属（scope.owns_tests）：`app/src/test/java/com/sideroca/shinian/paper/*.kt`
- 允许依赖 / 依赖方向：`core/paper（PaperReadability/AutoPaperCache）`, `Android Bitmap/Canvas/Drawable/VideoFrameDecoder`
- 禁止依赖 / 约束：不直接改正文数据/排版；只采样与绘制
- 先读入口：`app/src/main/java/com/sideroca/shinian/paper/AutoPaperSampler.kt`, `app/src/main/java/com/sideroca/shinian/paper/PaperBackdropPainter.kt`, `app/src/main/java/com/sideroca/shinian/paper/PaperTitleEditText.kt`
- 测试契约：
  - **自动纸底采样与编辑器纸底渲染**：`app/src/test/java/com/sideroca/shinian/paper/*.kt` — AutoPaperSampler 来源/key/首帧采样；纸底绘制在文字下方不挡字。

### 文件

- `app/src/main/java/com/sideroca/shinian/paper/AutoPaperSampler.kt` [partial] — 自动纸底背景来源（图片/动态图首帧/预览 override）与采样器：壁纸/主题变化才采样一次，输出亮度图缓存。 入口：AutoPaperSource；AutoPaperSampler TODO：未逐行读采样实现。
- `app/src/main/java/com/sideroca/shinian/paper/PaperBackdropPainter.kt` [partial] — 局部纸底公共绘制：按行窗口映射壁纸 centerCrop 5×3 采样 WCAG、三层羽化圆角块；正文/标题共用。 入口：PaperBackdropPainter.drawFeathered；drawAuto TODO：仅核对文件头与渲染调用。
- `app/src/main/java/com/sideroca/shinian/paper/PagePaperBaker.kt` [partial] — 翻页纸页烘焙：透明页内容位图+纸色/背景图/视频帧/蒙层烘成不透明纸页位图供翻页 GL 纹理。 入口：PagePaperBaker.bake TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/paper/PaperTitleEditText.kt` [partial] — 笔记标题 EditText：额外支持与正文一致的自动局部纸底。 入口：PaperTitleEditText TODO：仅核对文件头。
- `app/src/main/java/com/sideroca/shinian/paper/ReadabilityLabView.kt` [partial] — 可读性实验室预览画布（四种模式：局部纸色/自动字明度/轻字影/组合），不碰正式笔记。 入口：ReadabilityLabView TODO：仅核对文件头。

## `ui-runtime` · 通用 UI 引擎 · Android 运行时 / 渲染 / 宿主 / 数据包（ui/）

- 状态：`verified`（核对：B237 / 2027-01-02）
- 职责：PageSpec 的 Android 2D 渲染后端、控件覆盖应用器、命中旁路与点击音、弹窗/卡片/编辑器宿主、UiPack 打包/主题/壁纸/音频桥、命名方案桥。
- 归属范围（scope.owns）：`app/src/main/java/com/sideroca/shinian/ui/**`
- 测试归属（scope.owns_tests）：`app/src/test/java/com/sideroca/shinian/ui/**`
- 允许依赖 / 依赖方向：`core/ui（数据模型/PageSpec/主题/包）`, `appui/UiAppHost（宿主注入点）`, `Android UI/资源（Themes/Settings/editor 的若干桥接仍在 ui/ 内，见 forbidden_imports 警告）`
- 禁止依赖 / 约束：理想方向：ui/ 不应直接依赖 app/editor，应经 UiAppHost/appui 注入；现状仍有部分直接 import（见警告清单）；不得把渲染/布局规则写死在 Activity；PageSpec 数据来自 core/ui
- 先读入口：`app/src/main/java/com/sideroca/shinian/ui/UiControlRuntime.kt`, `app/src/main/java/com/sideroca/shinian/ui/UiPageSpecRenderer.kt`, `app/src/main/java/com/sideroca/shinian/ui/UiControlApplier.kt`, `app/src/main/java/com/sideroca/shinian/ui/UiHitOverlay.kt`, `app/src/main/java/com/sideroca/shinian/ui/UiPackZip.kt`, `app/src/main/java/com/sideroca/shinian/ui/UiEditorActivity.kt`
- 测试契约：
  - **运行时 / 渲染 / 卡片 / 覆盖 / 命中**：`app/src/test/java/com/sideroca/shinian/ui/UiAppHostDecouplingTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/UiBugfixTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/UiCardHostViewTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/UiEngineFoundationViewTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/UiPageLayoutMathTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/UiPageNodeMathTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/UiPageSpecRendererTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/UiHitOverlayRuleTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/LookPageSpecViewTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/UiFullResetTest.kt` — 覆盖 PageSpec 渲染/布局纯规则/卡片宿主/控件覆盖基线/zIndex/hideText/命中路由/整页恢复
  - **点击音**：`app/src/test/java/com/sideroca/shinian/ui/ClickSoundRuntimeTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/ClickSoundRuntimeViewTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/ClickSoundSettingsUiTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/UiClickSoundDataTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/UiClickSoundPlayerTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/UiEditorClickSoundTest.kt` — 覆盖点击音优先级/Window/Frame 手势/设置/播放/编辑器单控件点击音清除
  - **数据包 / 方案导入导出**：`app/src/test/java/com/sideroca/shinian/ui/UiAllPagesPackTest.kt`, `app/src/test/java/com/sideroca/shinian/ui/UiPackZipRoundTripTest.kt` — 覆盖 B/C zip JSON 往返、素材路径、主题/音频条/卡片、全页面 catalog

### 文件

- `app/src/main/java/com/sideroca/shinian/ui/ClickSoundRuntime.kt` [verified] — 全局点击音分发：Window.Callback/ClickSoundFrameLayout 监听真实点击，按 UiClickSoundSpec 解析并播放；同时调用 UiHitOverlay.dispatchTouch 做覆盖命中路由。 入口：ClickSoundRuntime；ClickSoundFrameLayout 不变量：一次点击只响一次；DOWN→UP 单指/slop/300ms 内才算点击；无宿主设置时静默中性 测试：ClickSoundRuntimeTest；ClickSoundRuntimeViewTest；ClickSoundSettingsUiTest
- `app/src/main/java/com/sideroca/shinian/ui/DialogPageSpecs.kt` [verified] — 静态/半静态弹窗 PageSpec 构造：reset/confirm/choice/input/slider/confirmWithExtra/panSpeed/lookHomeAmbient/lookAudioLink/nativeRoot/shell。 入口：DialogPageSpecs 不变量：所有弹窗页可被 UiPack.pages 覆盖；动作 id 约定 $pageId.confirm/cancel/pick 等 测试：UiUiFreedomTest；UiEngineFoundationViewTest
- `app/src/main/java/com/sideroca/shinian/ui/FileUiPackStore.kt` [verified] — Android filesDir 的 UiPackStorage 文件适配（ui_pack*.json / 方案文件）。 入口：FileUiPackStore；file 不变量：文件名/格式与原 UiControlRuntime 一致 测试：UiPackStoreTest
- `app/src/main/java/com/sideroca/shinian/ui/HomePageSpec.kt` [verified] — 首页 chrome 切片默认 PageSpec：topbar/canvas/bottom/pagebar/search 五切片以 NativeSlot 嵌回原 View；切片宿主固定。 入口：HomePageSpec 不变量：切片之间不可互换；兼容 B125 旧单切片根；动态卡片画布仍原生 测试：UiBugfixTest；UiEngineFoundationViewTest
- `app/src/main/java/com/sideroca/shinian/ui/InkOverlayService.kt` [partial] — 封面/卡片写画的即时光栅服务草稿（Scene3d 写画 overlay bitmap + 脏区），未直接接页面；不属主 UI 流程。 入口：InkOverlayService 不变量：服务层草稿，不依赖页面；仅 bitmap/strokes/脏区
- `app/src/main/java/com/sideroca/shinian/ui/PageSpecDialogs.kt` [verified] — 常用 PageSpec 弹窗薄封装：confirm/choice/input/slider/confirmWithExtra/shellDialog/nativeDialog，动作注册并关闭。 入口：PageSpecDialogs；ShellAction 不变量：取消/确认/返回行为与原 AlertDialog 一致；nativeDialog 整块原 View 通过 NativeSlot 测试：UiCustomHomeActivity/各种调用手测
- `app/src/main/java/com/sideroca/shinian/ui/SecondaryPageSpecs.kt` [verified] — LabPageSpec（实验室，按用户要求不纳入自由度主线）与 CustomHomePageSpec（自定义主题总入口，含 A/B/C、方案、重置入口）。 入口：LabPageSpec；CustomHomePageSpec 不变量：custom_home 可被 UiPack.pages 覆盖；actions 列表与默认节点一致 测试：UiControlModelTest；UiCustomHomeActivity手测
- `app/src/main/java/com/sideroca/shinian/ui/SettingsPageSpec.kt` [verified] — 外观页 look 的默认 PageSpec（4 个 Section：背景与声音/主题与样式/数据与工具/界面与自定义模式）+ 旧 NativeSlot 迁移。 入口：SettingsPageSpec 不变量：look 页面树可被 UiPack.pages.look 覆盖；旧 NativeSlot 迁移幂等且保留自定义节点 测试：UiUiFreedomTest；UiFreedomContractTest；LookPageSpecViewTest
- `app/src/main/java/com/sideroca/shinian/ui/TextTextureService.kt` [partial] — Android 文字栅格化贴图服务（Canvas/StaticLayout；LRU 缓存/脏区），供 3D/GL 文本纹理后端，不是设置/卡片渲染主链。 入口：TextTextureService 不变量：按 SceneTextTextureSpec.textureKey 缓存；LRU 条目/字节上限；只重绘脏区
- `app/src/main/java/com/sideroca/shinian/ui/ThemeMixPageSpec.kt` [verified] — 主题混搭页默认 PageSpec：Tabs 五页（配色/首页/笔记/设置页/无限画布）用 NativeSlot + 高级编辑入口。 入口：ThemeMixPageSpec 不变量：页签顺序/高级入口可被 UiPack.pages.theme_mix 覆盖；Tab 内容仍原生槽 测试：ThemeMixActivity手测
- `app/src/main/java/com/sideroca/shinian/ui/UiAllPagesPack.kt` [verified] — 路线 C 全页面 AI 数据包导出：manifest(catalog_all/guide/palettes/素材) + 当前整套 UiPack；用于外部 AI 读取。 入口：UiAllPagesPack；export；catalogAllJson；guideText 不变量：manifest 即标准 UiPack，可被 B/C 导入；页面列表含静态卡片/运行时 catalog 页 测试：UiAllPagesPackTest
- `app/src/main/java/com/sideroca/shinian/ui/UiAnimatedAssetDrawable.kt` [verified] — 动态图片皮肤 Drawable（GIF/动态 WebP/APNG）：fit/tint/状态静态图优先；动画帧绘制。 入口：UiAnimatedAssetDrawable 不变量：状态图优先于动画帧；stop() 释放；API28+ AnimatedImageDrawable 测试：UiCardHostViewTest
- `app/src/main/java/com/sideroca/shinian/ui/UiAppHost.kt` [verified] — 通用 UI 引擎 → 宿主应用注入点（extraDescriptors/pageForActivity/isTextInputView/clickSoundSettings/appReset），单向回调，未注入时中性默认。 入口：UiAppHost；UiClickSoundHostSettings 不变量：ui/ 不得反向 import app/editor/Settings/Themes；只在此接口注入 测试：UiAppHostDecouplingTest
- `app/src/main/java/com/sideroca/shinian/ui/UiAssetDrawable.kt` [verified] — 静态控件图片皮肤 Drawable：normal/pressed/selected/disabled 四态、FIT_CENTER/STRETCH/TILE、tint。 入口：UiAssetDrawable 不变量：原图不裁剪；NINE_PATCH 目前等同 STRETCH 测试：UiCardHostViewTest
- `app/src/main/java/com/sideroca/shinian/ui/UiCardHost.kt` [verified] — 统一参数卡宿主：PopupWindow 居中卡片 + PageSpecRenderer + UiControlApplier + UiHitOverlay；底部自定义内容区入口；nativeShell 旧卡兼容。 入口：UiCardHost；show；showNativeCard 不变量：卡片内容可被 UiPack.pages[card.*] 覆盖；点外部关闭；maxHeight 62% 测试：UiCardHostViewTest；UiEditorClickSoundTest
- `app/src/main/java/com/sideroca/shinian/ui/UiClickSound.kt` [verified] — 全局点击音 SoundPool 播放器：多路径缓存/节流/并发、内置默认短音 WAV、无自定义音回退 FX_KEY_CLICK；导入音频文件。 入口：UiClickSound；play；preload；importFile；reset 不变量：未知/缺失文件回退默认短音；45ms 节流；总开关在 Settings 测试：UiClickSoundPlayerTest
- `app/src/main/java/com/sideroca/shinian/ui/UiControlApplier.kt` [verified] — 把合并后的 UiControlRegistry 外观应用到带 controlId tag 的 View：显隐/拆掉、图片/动图/Sprite/Lottie、文字/外形/effect、alpha/scale/rotation/offset、hideText、zIndex translationZ；快照恢复基线。 入口：UiControlApplier 不变量：每次 apply 先抓基线再恢复上次覆盖；纯视觉覆盖不动命中；zIndex 不改布局只改 translationZ 测试：UiCardHostViewTest；UiEngineFoundationViewTest；LookPageSpecViewTest
- `app/src/main/java/com/sideroca/shinian/ui/UiControlAutoDiscovery.kt` [verified] — 运行时自动发现未登记的可点击 TextView/ImageView/SeekBar/CompoundButton，按 id/文案/描述/路径生成 controlId 并登记。 入口：UiControlAutoDiscovery；discover 不变量：复用已有 tag 不重复；只收基础可点控件避免把容器当按钮；id 依赖文案/路径可能不稳定 测试：UiControlRuntime手测
- `app/src/main/java/com/sideroca/shinian/ui/UiControlBoundsStore.kt` [verified] — 控件 bounds 文件存储 ui_bounds.json：记录相对页面根的控件矩形/页面尺寸，供编辑器预览/命中框换算。 入口：UiControlBoundsStore 不变量：只记录可见且宽高>0 控件；每次写整文件；滚动/多实例可能只留最后位置
- `app/src/main/java/com/sideroca/shinian/ui/UiControlCatalog.kt` [verified] — App 层静态控件目录：home 11 + note 8（含 surfaces）；编辑器工具目录由宿主 extraDescriptors 注入。 入口：UiControlCatalog 不变量：静态 id 稳定；surface kind=SURFACE 默认 NONE 命中 测试：UiFreedomContractTest 等
- `app/src/main/java/com/sideroca/shinian/ui/UiControlCatalogStore.kt` [verified] — 运行时发现控件目录 ui_catalog.json：单条/批量登记；线程内 beginBatch/endBatch 一页一写；供目录导出与后续 registry。 入口：UiControlCatalogStore 不变量：批处理只写一次文件；已存在 controlId 不重复；坏文件回退空对象 测试：UiEngineFoundationViewTest
- `app/src/main/java/com/sideroca/shinian/ui/UiControlHotspotView.kt` [verified] — 编辑器实时预览热点视图：底图=页面截图，上画控件热点框与标签；点画面选中控件。 入口：UiControlHotspotView 不变量：热点按 pageW/H 映射到 stage；无截图时显示提示；点击倒序选中
- `app/src/main/java/com/sideroca/shinian/ui/UiControlPreviewStore.kt` [verified] — 页面实时预览截图存储 ui_previews/<page>.png（1280 上限缩放），供 UI 编辑器。 入口：UiControlPreviewStore 不变量：宽高<=0 跳过；失败静默；PNG 压缩100
- `app/src/main/java/com/sideroca/shinian/ui/UiControlPreviewView.kt` [verified] — 编辑卡片里的控件预览：按真实尺寸缩放画外观+命中框；命中框可拖动并换算回模型 px。 入口：UiControlPreviewView 不变量：拖动位移按缩放比例换算；只影响命中框，不改外观 测试：UiEditorActivity手测
- `app/src/main/java/com/sideroca/shinian/ui/UiControlRuntime.kt` [verified] — UI 引擎 Android 门面：页面常量、descriptors/registry、UiPack 读写/备份/重置、PageSpec 存取/迁移、A/B/C 目录 JSON、自动发现/记录 bounds/截图/applyPage。 入口：UiControlRuntime 不变量：页面优先使用 UiPack.pages；look 载入时迁移旧 NativeSlot；applyPage 顺序 autoDiscover→recordBounds→applier 测试：UiControlRuntimeTest? 无独立测试；Ui*Test 间接覆盖
- `app/src/main/java/com/sideroca/shinian/ui/UiControlTags.kt` [verified] — 给 View 挂稳定 controlId/actionId/page 的 tag 工具（R.id.ui_control_id / ui_action_id / ui_page_id）。 入口：UiControlTags 不变量：空白 id 不写；只作元数据不改变 View 行为 测试：UiCardHostViewTest
- `app/src/main/java/com/sideroca/shinian/ui/UiCustomHomeActivity.kt` [verified] — 「自定义主题」总入口 Activity：PageSpec 渲染 custom_home；注册逐控件编辑/结构编辑/A/B/C/方案保存与管理/重置动作。 入口：UiCustomHomeActivity；openSchemeManager 不变量：PageSpec 变化 onResume 自动 recreate；方案切换前备份 测试：UiCustomHomeActivity手测
- `app/src/main/java/com/sideroca/shinian/ui/UiDialogControls.kt` [verified] — 弹窗/浮层统一接入：安装点击音 Window.Callback、对 dialog decor/popup 套 dialog 页覆盖并安装命中旁路。 入口：UiDialogControls；attach；attachPopup；attachRoot 不变量：仅 post 后 apply；原生弹窗也归 dialog 页控制；纯视觉覆盖不截触摸
- `app/src/main/java/com/sideroca/shinian/ui/UiEditorActivity.kt` [verified] — 逐控件编辑器：当前页截图热点/下拉选控件；换图、点击音、数值改视觉/命中、拆掉/恢复/重置；A 模板图、B 包、C AI 数据包导入导出；外观弹窗支持 hideText 等。 入口：UiEditorActivity 不变量：修改前 backupPack；导入预览统计；B/C 目前整包替换（merge/patch store API 尚未接 UI）；页签固定 home/note/look/dialog 测试：UiEditorClickSoundTest；UiEditorActivity手测
- `app/src/main/java/com/sideroca/shinian/ui/UiFullReset.kt` [verified] — 「恢复默认界面/主题」统一入口：清 UiPack（先备份）+ 宿主 appReset（SkinStore/Themes/Settings/壁纸/旧 UiEdit）+ 点击音缓存；不碰笔记内容。 入口：UiFullReset 不变量：一次完整事务，不碰笔记/媒体/回收站 测试：UiFullResetTest
- `app/src/main/java/com/sideroca/shinian/ui/UiHitOverlay.kt` [verified] — 命中旁路层：透明不消费 View 树触摸；窗口级 dispatchTouch 路由（DOWN 放行/滑动不触发/有效 UP CANCEL 原控件并执行动作）；按文件戳缓存 registry/候选/View 索引；保留 onTouchEvent 供直接调用。 入口：UiHitOverlay；dispatchTouch；interceptsTouch 不变量：只拦截 actionId!=null 或非空 hit 补丁的覆盖，纯视觉覆盖留给原 View；不抢滚动；命中坐标控件本地 测试：UiHitOverlayRuleTest；UiCardHostViewTest；UiEngineFoundationViewTest
- `app/src/main/java/com/sideroca/shinian/ui/UiLottieSkin.kt` [verified] — 本地 Lottie JSON 作为 View 背景动画播放（不联网、不执行脚本），离开窗口 cancel。 入口：UiLottieSkin 不变量：只读本地文件；失败返回 false 不影响调用方 测试：UiCardHostViewTest? 间接
- `app/src/main/java/com/sideroca/shinian/ui/UiMediaSkin.kt` [verified] — Android 媒体适配：资料扩展名推断、文件头 kind、AnimatedImageDrawable 解码（只动画返回，静态图继续 UiAssetDrawable）、stop 动画。 入口：UiMediaSkin 不变量：静态 WebP 不误入动画路径；API<28 只首帧 测试：UiImageFormatTest核心 + view手测
- `app/src/main/java/com/sideroca/shinian/ui/UiMotionPlayer.kt` [verified] — PageSpec 进场/退场 View 动画播放器：解释 UiMotionSpec（fade/slide/scale/rotate/spring 简化）；reset。 入口：UiMotionPlayer 不变量：未知类型按 fade/默认；只动 alpha/scale/translation/rotation 测试：UiPageSpecRendererTest
- `app/src/main/java/com/sideroca/shinian/ui/UiPackGuide.kt` [verified] — 给 AI 的「UI 数据包说明」文本生成器：schema/字段/节点/示例/当前页控件清单。 入口：UiPackGuide；text 不变量：字段说明与真实 schema 对齐；只描述、不执行 测试：UiAllPagesPackTest? 间接
- `app/src/main/java/com/sideroca/shinian/ui/UiPackSchemeBridge.kt` [verified] — Android 界面方案桥：保存当前（withCurrentTheme）/应用（备份+主题/壁纸/音频）/重命名/删除。 入口：UiPackSchemeBridge 不变量：应用方案前 backupPack；主题/壁纸/音频可为空 测试：UiCustomHomeActivity手测
- `app/src/main/java/com/sideroca/shinian/ui/UiPackZip.kt` [verified] — 路线 B：UiPack ZIP/JSON 导出与导入（manifest + images/anim/assets/wallpapers/audio 复制、路径解析）；C 数据包复用 exportPack。 入口：UiPackZip 不变量：导入素材限制 16MB/条目；路径穿越按文件名净化；只读 manifest 预览不落盘 测试：UiPackZipRoundTripTest
- `app/src/main/java/com/sideroca/shinian/ui/UiPageLayoutMath.kt` [verified] — PageSpec 布局纯计算：Column/Row/Grid/Stack 尺寸/权重/间距/锚点；数值与 Android -1/-2 兼容但无 Android 依赖。 入口：UiPageLayoutMath 不变量：pill/bubble ActionRef 按内容宽度；Styled 可覆盖宽高/weight/x/y/anchor 测试：UiPageLayoutMathTest
- `app/src/main/java/com/sideroca/shinian/ui/UiPageNodeMath.kt` [verified] — 非容器节点纯规则：slider 范围/显示缩放格式化、Condition 可见、Repeat 次数、Action 文案/可用 alpha。 入口：UiPageNodeMath 不变量：min/max 非法退化保护；valueScale 仅显示不改存储值 测试：UiPageNodeMathTest
- `app/src/main/java/com/sideroca/shinian/ui/UiPageReveal.kt` [verified] — 搜索定位：在 PageSpec 渲染树按文字找目标并自动展开 Section/切到对应 Tab；UiAndroidPageBackend 把 PageSpec 渲染成 Android View 的后端适配。 入口：UiPageReveal；UiAndroidPageBackend 不变量：只对带 RevealTag 的 section/tab 生效；找不到返回 null 测试：LookPageSpecViewTest
- `app/src/main/java/com/sideroca/shinian/ui/UiPageSpecContainerAdapter.kt` [verified] — PageSpec 容器节点 Android 渲染：Column/Row/Grid/Card/Section/Tabs/Stack/Free/Styled（含 video/sprite/lottie）；容器 controlId/hidden 打标；主题 ink/accent 透明色。 入口：UiPageSpecContainerAdapter 不变量：布局参数走 UiPageLayoutMath；容器统一 controlTag/controlDiscovered；hidden=GONE 测试：UiPageSpecRendererTest；UiEngineFoundationViewTest
- `app/src/main/java/com/sideroca/shinian/ui/UiPageSpecDialog.kt` [verified] — 用 PageSpec 构建居中紧凑弹窗：读 UiPack.pages[pageId]、渲染/滚动/窗口尺寸/IME 之外最小封装、dialog 页覆盖 attach、inputView/inputText 查询。 入口：UiPageSpecDialog 不变量：默认紧凑卡片宽<=288dp、高<=72%；不可取消时 setCancelable(false)；tagControls 才登记 测试：UiCardHostViewTest；UiEditorClickSoundTest
- `app/src/main/java/com/sideroca/shinian/ui/UiPageSpecEditorActivity.kt` [verified] — PageSpec 结构/文字编辑器：look/lab/custom_home/theme_mix + 全部 card.* 页面树重排/删除/折叠/Tabs 改名增删排序/节点改字/整页 JSON/校验/布局预览/卡片背景媒体。 入口：UiPageSpecEditorActivity 不变量：改坏可恢复默认；保存前不写盘；JSON 有 error 不应用；当前只能重排已有节点，不能从控件库新增节点 测试：UiPageSpecEditorActivity手测
- `app/src/main/java/com/sideroca/shinian/ui/UiPageSpecMediaBinder.kt` [verified] — PageSpec Styled 的媒体/外形适配：TextureView+MediaPlayer 视频背景、SpriteSheet 背景、shapeStyle 应用；gradientOrientation 映射。 入口：UiPageSpecMediaBinder 不变量：视频本地文件、默认静音循环、离开窗口释放；无文件跳过 测试：UiPageSpecRendererTest
- `app/src/main/java/com/sideroca/shinian/ui/UiPageSpecNodeAdapter.kt` [verified] — PageSpec 非容器节点渲染：Slider/Switch/SearchField/InputField/ChoiceList/Condition/Text/ActionRef/ControlRef/NativeSlot/Repeat/Spacer/Divider/Unknown；ActionRef 统一按钮高度/居中/主题透明色。 入口：UiPageSpecNodeAdapter 不变量：Slider/Switch 初值优先 UiActionState；ActionRef 禁用不可点；未知节点显示占位 测试：UiPageSpecRendererTest
- `app/src/main/java/com/sideroca/shinian/ui/UiPageSpecRenderer.kt` [verified] — PageSpec Android 2D 渲染后端入口：委托容器/节点 adapter；slot/control/repeat/theme/controlTag 注入；enterMotion/transition；渲染期间自动批处理控件目录发现。 入口：UiPageSpecRenderer 不变量：不直接读 UiPack.pages（调用方 loadPageSpec）；只渲染，不执行动作绑定；render 外包裹 catalog beginBatch/endBatch 测试：UiPageSpecRendererTest；LookPageSpecViewTest
- `app/src/main/java/com/sideroca/shinian/ui/UiPageSpecTextStyleApplier.kt` [verified] — PageSpec UiTextStyle → TextView 属性应用（字体/字号/字重斜体/颜色/字距/行距/gravity/maxLines/ellipsize/skew）；与 UiTextStyleApplier 功能重复。 入口：UiPageSpecTextStyleApplier 不变量：null 字段不改；异常吞掉 测试：UiPageSpecRendererTest
- `app/src/main/java/com/sideroca/shinian/ui/UiPageSpecTransition.kt` [verified] — PageSpec 转场接入：attach 后取 content 宿主、按 source/targetControlId 找 View 调 UiTransitionPlayer；支持 fade/zoom/sharedElement。 入口：UiPageSpecTransition 不变量：不支持的 type 不播；尺寸为 0 跳过；不修改源/目标控件属性 测试：UiPageSpecRendererTest? 间接
- `app/src/main/java/com/sideroca/shinian/ui/UiPageSpecViewQuery.kt` [verified] — 按 controlId 查渲染出来的 View 并同步状态：setText/setSwitchChecked/setSliderProgress/setActionLabel。 入口：UiPageSpecViewQuery 不变量：找不到返回 false；只在树内按 tag 深度查找 测试：UiPageSpecRendererTest；LookPageSpecViewTest
- `app/src/main/java/com/sideroca/shinian/ui/UiResetDialog.kt` [verified] — 恢复界面统一选择弹窗（dialog.reset PageSpec）：全部/首页/笔记/画布/设置页/弹窗恢复。 入口：UiResetDialog 不变量：全部走 UiFullReset / UiControlRuntime.resetPage；完成回调并关窗 测试：UiFullResetTest
- `app/src/main/java/com/sideroca/shinian/ui/UiSeekRatchet.kt` [verified] — 通用 SeekBar 棘轮/吸附/触感反馈/结束动画；调用方传 inkColor，不依赖主题。 入口：UiSeekRatchet 不变量：step>=1 吸附到 max；拖动才触发 onUserChanged；程序 setProgress 不触发 测试：UiPageSpecRendererTest? 手测
- `app/src/main/java/com/sideroca/shinian/ui/UiShapeStyleApplier.kt` [verified] — UiShapeStyle → GradientDrawable/View 属性共用映射：填充/渐变/圆角/四角/描边/图片背景/padding/elevation/alpha/visible。 入口：UiShapeStyleApplier 不变量：图片按扩展名走静态/动态；无背景需求返回 null；描边宽度至少 1px 测试：UiCardHostViewTest
- `app/src/main/java/com/sideroca/shinian/ui/UiSpriteSheetDrawable.kt` [verified] — Sprite Sheet 逐帧 Drawable：cols/rows 切帧、fps 定时、loop/once、可见性暂停。 入口：UiSpriteSheetDrawable 不变量：frameCount/fps/start/end 夹紧；fps 延迟至少 16ms
- `app/src/main/java/com/sideroca/shinian/ui/UiSurfaceRenderer.kt` [verified] — 统一 Surface Android 渲染：填充/静态位图/动态图；UiSurfaceBitmapDrawable 支持 crop、COVER 焦点裁切、FIT_CENTER/STRETCH/TILE。 入口：UiSurfaceRenderer；UiSurfaceBitmapDrawable 不变量：不可见 -> GONE；资源文件不存在回退 fill；alpha 应用到 View 测试：UiEngineFoundationViewTest
- `app/src/main/java/com/sideroca/shinian/ui/UiTemplateImage.kt` [verified] — 路线 A 模板 PNG 导出（短码/占位 hash）与导入切片（只取 contentRect、未改格跳过、按模板合并 UiPack）。 入口：UiTemplateImage 不变量：只合并非透明像素格；保留其它控件/页面/主题；临时 bitmap 回收 测试：UiTemplateImage/模板导入手测
- `app/src/main/java/com/sideroca/shinian/ui/UiTextStyleApplier.kt` [verified] — 通用 UiTextStyle → TextView 应用/快照/恢复（供 UiControlApplier 与 PageSpec 渲染器共用）。 入口：UiTextStyleApplier 不变量：Snapshot 必须可完整恢复 typeface/字号/颜色/字距/斜体/行距/maxLines/ellipsize/gravity 测试：UiCardHostViewTest
- `app/src/main/java/com/sideroca/shinian/ui/UiThemeAdapter.kt` [verified] — 拾念主题 → 通用 UiThemeTokens 适配：64 palette + SkinStore 覆盖叠加；唯一把 R.attr/Themes 带进通用渲染器的薄桥。 入口：shinianUiThemeTokens 不变量：SkinStore 色槽/形状/效果优先叠加；无 themeId 时用 R.attr 回退 测试：LookPageSpecViewTest
- `app/src/main/java/com/sideroca/shinian/ui/UiThemeAudio.kt` [verified] — 应用主题包音频：delete→燃烧音效、click/tap/cursor→点击音、ambient→当前首页氛围；复制到私有目录并更新 Settings。 入口：UiThemeAudio 不变量：按 key 覆盖并清理旧同槽文件；文件不存在跳过 测试：UiPackZipRoundTripTest
- `app/src/main/java/com/sideroca/shinian/ui/UiThemePackBridge.kt` [verified] — 拾念现有主题/壁纸/音频与统一 UiThemeSpec/UiPack 的双向桥：currentTheme/withCurrentTheme/applyTheme。 入口：UiThemePackBridge 不变量：applyTheme 只应用非空项；旧数据缺省 audioBar 不改 测试：UiPackZipRoundTripTest
- `app/src/main/java/com/sideroca/shinian/ui/UiThemeWallpapers.kt` [verified] — 应用主题包壁纸：按 fit/crop/focal 预处理成设备尺寸 JPG，再写入 Settings 首页/设置页/面板壁纸。 入口：UiThemeWallpapers 不变量：COVER/CONTAIN/STRETCH/TILE/crop；大图先采样降到 <=2048，防止 OOM 测试：UiPackZipRoundTripTest? 间接
- `app/src/main/java/com/sideroca/shinian/ui/UiTransitionPlayer.kt` [verified] — Android 2D 转场覆盖层播放器：按 UiTransitionPlan 用 ValueAnimator 动 overlay（源截图/纯色 scrim），结束清理回收。 入口：UiTransitionPlayer 不变量：只动画覆盖层不改源/目标控件；清理旧 overlay；Bitmap 回收 测试：UiPageSpecRendererTest? 间接

### 备注

- ui/ 仍有多处直接 import Settings/Themes/editor.ui.SkinStore/editor.audio.AmbientAudioStore；解耦目标是把拾念专属差异迁入 UiAppHost/appui（后续批）。
- UiTextStyleApplier 与 UiPageSpecTextStyleApplier 功能重复，后续可合并（本轮不改业务代码）。

## 超大 / 职责混杂文件警告（不阻断）

- `app/src/main/java/com/sideroca/shinian/editor/FinalEditActivity.kt`（editor-main，5735 行，1 顶层声明）：超长 5735 行；已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/MainActivity.kt`（frontend-root，5473 行，1 顶层声明）：超长 5473 行；已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/editor/ShinianEditorView.kt`（editor-main，3867 行，6 顶层声明）：超长 3867 行；已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/core/edit/EditorSession.kt`（core-edit，3695 行，5 顶层声明）：超长 3695 行；已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/LookActivity.kt`（frontend-root，1994 行，1 顶层声明）：超长 1994 行；已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/CustomStyleActivity.kt`（frontend-root，1919 行，1 顶层声明）：超长 1919 行；已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/Settings.kt`（frontend-root，1843 行，1 顶层声明）：超长 1843 行；已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/editor/EditorPageRenderer.kt`（editor-main，1160 行，1 顶层声明）：已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/ScopeEditSession.kt`（frontend-root，1159 行，1 顶层声明）：已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/editor/panel/EditorPanelController.kt`（editor-panel，1089 行，1 顶层声明）：已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/core/ui/UiControlModel.kt`（core-ui-data，1043 行，92 顶层声明）：职责混杂（1043 行 / 92 顶层声明 / 13 顶层类）
- `app/src/main/java/com/sideroca/shinian/core/flow/FlowLayoutEngine.kt`（core-flow，977 行，86 顶层声明）：职责混杂（977 行 / 86 顶层声明 / 9 顶层类）；已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/core/proto/ProtoV3.kt`（core-proto，972 行，62 顶层声明）：职责混杂（972 行 / 62 顶层声明 / 27 顶层类）；已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/core/layout/LayoutModels.kt`（core-layout，727 行，96 顶层声明）：职责混杂（727 行 / 96 顶层声明 / 14 顶层类）；已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/core/layout/ArticleLayout.kt`（core-layout，569 行，2 顶层声明）：已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/core/layout/ContourArticleLayout.kt`（core-layout，545 行，1 顶层声明）：已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/core/layout/StreamLayoutEngine.kt`（core-layout，516 行，6 顶层声明）：已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/core/data/LegacyRichTextMigration.kt`（core-data，478 行，1 顶层声明）：已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/UiEdit.kt`（frontend-root，476 行，1 顶层声明）：已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/Touch.kt`（frontend-root，144 行，1 顶层声明）：已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/App.kt`（frontend-root，66 行，1 顶层声明）：已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/CropOverlayView.kt`（frontend-root，58 行，1 顶层声明）：已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/SearchEditText.kt`（frontend-root，35 行，1 顶层声明）：已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/Fonts.kt`（frontend-root，34 行，1 顶层声明）：已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/Ratchet.kt`（frontend-root，32 行，1 顶层声明）：已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/PaintMeasurer.kt`（frontend-root，13 行，1 顶层声明）：已登记拆分建议
- `app/src/main/java/com/sideroca/shinian/SpUtil.kt`（frontend-root，13 行，1 顶层声明）：已登记拆分建议
