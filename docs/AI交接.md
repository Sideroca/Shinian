# 拾念 · AI 交接（当前状态 / 2026-12-30 B68）

> 仓库 `/workspace/Shinian`；**B68 / 2.6.31，versionCode 233**；HEAD `62adb78`（main，已 push `git@github.com:Sideroca/Shinian.git`），工作区 clean。
> 最新 APK：`/workspace/拾念-B68.apk`（27,575,073 bytes，MD5 `aa3d8909b9b56773ff3499d0208899d4`，versionCode 233 / 2.6.31-B68）。
> B68：新增 PageSpec 页面树模型/渲染器（四页型测试）；设置页 LookActivity 主体改为 PageSpec 驱动（分组/折叠/原生槽/ActionRegistry），UiPack.pages 可被 AI 改写设置页层级，返回时自动重建；guide 补充 pages/actionIds；B67 色槽预设+B66版式等均包含。
> B61：UI 编辑器改为真实页面截图 + 热点框选 + 紧凑下拉 + 仅编辑选中控件；外观页拆为逐控件编辑 / A 模板图 / B ZIP/JSON / C AI 目录四个入口；ImageView 换图隐藏旧图标；命中拖动按真实控件尺寸精确换算；预览截图/尺寸记录。
> B60 = UI 自由化第一阶段可测试版：新入口「外观 → UI 自由化 · 首页试点编辑器（换图/命中区/拆掉）」，首页/笔记/外观页控件登记 + 命中旁路 + 模板 PNG/A、pack ZIP+JSON/B、AI 目录/C 基础 + 表面 + 旧 ThemeMix 迁移 + 撤销备份。
> **固定更新链接（本机回环，不耗流量）**：`/workspace/update/拾念.apk` 永远放最新 APK；浏览器打开
> `http://127.0.0.1:8080/api/files/path/workspaces/de8485b0-f657-4e9e-b328-31ef7816cddc/files/update/拾念.apk`
> （RikkaHub 8080 的 `/api/files/path/...`，不受 20MiB 上传限制；前提是 8080 Web 服务开启、工作区 uuid 不变）。
> 构建：**优先用 GitHub Codespace 云电脑** `shinian-build-pvrvr99gpw5hrrqw`（增量约 10s；本机 proot 1.5–4min）。流程：deploy-key push → `$GH codespace ssh -c shinian-build-pvrvr99gpw5hrrqw -- 'cd /workspaces/Shinian && git pull -q && gradle :app:testDebugUnitTest --tests "com.sideroca.shinian.core.*" :app:assembleDebug --console=plain'` → `base64 -w0 app-debug.apk | base64 -d > /workspace/拾念-Bxx.apk`。环境见 `/workspace/工作区信息/02-工具与构建.md`。
> 子代理/会话纪律：只可 `stop`，**禁止 rm/delete 子代理会话**；子代理 ≤2 同时，优先复用旧会话；消息总线 `/workspace/rikkahub-子代理/rikka_bus.py`。当前无运行中的子代理（选区研究子代理已 stop）。
> 用户偏好：中文；称 AI「小鲸鱼」；禁用「铁律」；纯本地离线、无账号/云同步、不因体积削弱功能、三键导航；交互点击位置优先；老笔记原文绝不能丢（旧结构/样式不重要，只要打开时文本还在）；UI/按钮/图标/位置/音乐/主题尽量设置里改；不降分辨率/不降效果；不调用其他模型 API、不用本地小模型（只做纯静态工具）；不要拿问题轰炸，一次收敛核心。

## 先读什么（防上下文压缩后迷路）

1. `docs/架构讨论纪要-终局.md`（§16 3D 场景/镜头/∞ 盒子/控件皮肤）：文章内容唯一；多文字流区域排版；媒体固定空间对象；统一坐标链；3D 独立场景/投影/渲染层；镜头独立时间线。
2. `docs/交互规则/拾念-交互规则总表.md`：现行交互规则（含 §14.12 书页模式/折叠按钮/新页/删页/空行插入/面积范围，以及 §14.7 氛围音乐、§14.8 文字弹性恢复、§14.11 Press-Drag-Release Target Tether、右缘窄缝光标、插入媒体后光标跟随、键盘/操作栏规则等）。
3. `docs/待办需求清单-2026-12-28.md`：历史 43 条 + 2026-12-29 各批进展。
4. `docs/主题与皮肤混搭设计.md`、`docs/终局与镜头系统.md`、`docs/终局数据与排版模型.md`、`docs/AI助手接口约定.md`。
5. `/workspace/工作区信息/02-工具与构建.md`、`13-图片中转站.md`；`/workspace/∞盒子阵列/`。
6. 旧文件 `/workspace/工作区信息/拾念-AI交接-2026-12-27.md` 是历史归档，已大幅过时；以本文件为准。

## 终局愿景（我们想去的方向，别在查遗补漏里忘掉）

> 一句话：不是“能插图的记事本”，而是一个**纯本地、可玩可造、能长期住在里面的工具**。内容永远安全；用户点到哪儿光标就在哪儿；文字围绕固定媒体形成独立文字流并弹性恢复；文章本地坐标系 → 块变换 → 场景 → 相机 → 屏幕同一条坐标链；2D 编辑器是 3D 场景的一个视角，正文仍是 2D 排版纹理。

- **M14 黑洞与动态皮肤**：原素材 `app/src/main/assets/bh/bh_m14.mp4`（1904×1072 / 24fps / 10.13s）已做 `HoleVideoView`（GL OES + 逐像素 luma-key 抠黑底 + 黑核保持）与隔离原型；尚未接首页 `HoleView`（拖动/吞卡/引力透镜/生命周期回退）。用户说**目前优先级不高，先放着**；以后：`HoleFx` 跳过画洞皮肤开关、与 `HoleView` 对齐中心/大小、复用引力透镜、自定义黑洞视频皮肤（`bh_video.mp4`、取景、首帧兜底、备份）、编辑器预览/吞噬共用视频层、复刻到位后再做 bloom/色散/染色/粒子。
- **∞ 盒子阵列（RhineLab 档案盒）**：P2 原型已并入 B48（外观页入口，GLES3/142 槽/17 材质 Instanced/LOD/HUD，未接首页）。计划 P0 收口 → P1 接口冻结（`InfinitySlot3D/SceneObject3D/SceneRenderer/CameraState`）→ P2 视觉垂直切片与集成探针 → P3 性能分级 → P4 内容层（文字/封面/日期/竖排标签/虚影/绑定 Note）→ P5 接首页 → P6 统一场景；不做 1:1 离线路径追踪，不替 Amber shell 返工。
- **统一场景 / 镜头系统**：首页、无限画布、笔记未来收敛到同一 Scene/Camera 内核；`CameraTimeline/CameraTracks` 目前只有纯数学，无播放器/脚本 UI/本地 AI API；3D 场景、灯光、材质、镜面反射、粒子、墨滴、1 楼/2 楼、空心房间分阶段；∞ 盒子可扩展为完整空心房间的一部分。
- **书页模式（状态机）**：分页与魔法翻页是独立开关；页长可不等（可多屏）；翻页翻整页；屏幕最右缘往左滑=下一页，最后一页自动新建空白页；最左缘往右滑=上一页；右下角浮动小数字页码；长按操作面板「新页」可删除当前整页；跨页媒体拖到左缘自动翻页。魔法翻页=拟真卷页（QQ 浏览器看小说那种），视频/GIF 实时纹理随卷页网格弯曲，静态图随页位图弯曲（GL 网格伪 3D，无需 3D 建模）。
- **笔记与内容上限**：形状系统（7–10 预设+统一弧角/自定义参数）；标点/字符间距（前后左右/上下偏移、行首禁则、句号视觉回上一行、单实例标点、字距与光标命中）；折叠内嵌媒体恢复真媒体块；音频波形；更多 AI 排版/工具能力；全部本地离线、老笔记原文不丢。
- **控件级皮肤与自由 UI**：`UiControlRegistry` 覆盖整个 App 每个按钮/位置/气泡的图片/颜色/状态，设置页可逐控件改，不重打包；主题/卡片/面板/壁纸/图标/音效可 DIY。
- **工程收尾**：逐步清掉旧编辑器残留；保持单一事实源；批量改完统一编译 + 真机回归；把拾念推进成“我们想长期住在里面的工具”。

## 当前架构与关键文件（B57）

- `core/model/Article.kt`：Article / BlockId / TextBlock(TextSpan、InlineObject) / MediaBlock / MediaPlacement / TextStream(anchor、blockIds、**home: StreamHome?**)；InlineObject payload 可带 fold 的 `title/hidden/hiddenArticle`、折叠样式 `shape/shapeParams/fill`。
- `core/layout/`：
  - `TextRegions`：媒体切左/中/右区域；`TextRegion.caretOnly` 右缘窄缝/零宽光标槽；满宽媒体不生成。
  - `ArticleLayout`：多流排版、home 弹性恢复、同区栈式；**单流区域续排链**（没有其他流接住越界时：顶部整行→左列→下方整行，修“首次插媒体丢文字”）；**媒体旋转按旋转后外接矩形切区域（90° 宽高互换）**。
  - `StreamLayoutEngine`；`LayoutModels`：`hitTest` 按流认领区域+行几何匹配（支持续排行），**点已有文字精确到字间；点空白行→该行最左（虚拟光标，可直接生成新段）；空区域→第 1 行最左**；媒体优先命中且支持旋转矩形。
- `core/edit/EditorSession.kt`：唯一可变会话；undo/redo；选区/跨流跨媒体；`expandSelection`（词→自然段→整块；跨块/跨页扩焦点块）；`deletePage`（删整页，后续页号前移，至少留一页，进撤销）；`pendingStyle` **完整样式快照**（无选区点按钮 → 后续输入都带；清色/清格式也生效）；`setSelection` 零长清 anchor；`insertTextInternal` 清 anchor；`deleteBackwardUtf16`；`splitOverflowToNextPage` 仍存在但**已不再由输入自动调用**（旧问题：一次跨页一次撤销，将来做书页模式再处理）。
- `core/edit/SmartSelection.kt` + `editor/AndroidWordSegmenter.kt`：长按智能选区：URL/邮箱/手机号 > 保守人名启发式（中文常见姓+上下文、英文双大写词）> ICU 分词（Android 端）> 旧 WordSelection 回退；句/段范围；扩选词→自然段→整块。
- `core/edit/SelectionHandles.kt` + `SelectionMath.kt`：跨页两端手柄独立解析（当前页只画/命中本页端点）；`caretBeforeBlock/caretAfterBlock` 供拖手柄跨媒体吸附；手柄绘制改为**水滴/图钉实心强调色**。
- `core/data/`：`ArticleCodec` v2（**只接受 formatVersion==2**，否则 null）；`LegacyRichTextMigration`（旧 RichText→v2，`\u000C` 分页拆页）；`ArticlePlainText`（含 media_fold 占位）。v2 损坏回退：`NoteArticleLoader` 从 blocks 捞纯文本；`FinalEditActivity.ensureLegacyBackupIfNeeded` 把损坏 v2 备份为 `legacy_note_backup/note_x_v2corrupt.json`。
- `core/space/`：`SpaceMath`、`CameraTracks/CameraTimeline`（`CameraChannelTrack` 空轨道不再覆盖默认相机）；`core/scene/Scene.kt` 2D 场景；`PinchRotationGate`。
- `editor/FinalEditActivity.kt`（大协调器）：新编辑器全入口；翻页 `MagicPaperView`+`TurnSpec`+`buildMagicLiveSpecs()`（VIDEO/GIF 实时随卷页网格弯曲）；**书页模式**：`Settings.bookPageMode()` 默认关，开关在**操作面板「书页」**（在「新页」旁；已从外观菜单移除）；右缘左滑到最后一页自动 `newPageAndSwitch()`；长按「新页」→ 删除当前整页；右下角 `bookPageBadge` 浮动页码；新页/翻页滚动到页顶；`deleteMediaWithBurn/Hole`、选区 `deleteSelectionWithBurn/Hole`（选区条已去掉「燃烧」按钮，只留「吞噬」）；**删字即焚**：`ShinianEditorView.onTextDeleteFx` → `BurnOverlayView.startTextBurn(BurnFx.fireAt)`；`BurnOverlayView` 结束移除改 `post`（修 onDraw 移除自身崩溃）；折叠长按卡片 `showFoldStyleCard`（长度 dp、形状 pill/rect/round/circle/diamond/parallelogram/custom、`shapeParams` JSON、导入图片取景 `fold_style/`、清除）；**字色卡重做**（预览+hex、色板、手动输入 `#RRGGBB/#AARRGGBB/0xAARRGGBB/整数/R,G,B[,A]`、透明度滑条 0–255、默认/取消/应用）；**面积滑条 1%–400% 内容宽**；旧 `EditorPanelController` 点按带 defaultArg 的按钮会用持久化默认值。
- `editor/ShinianEditorView.kt`：触摸/IME/预览重排；`mediaInsertionPlacement`：文字块末尾右侧优先（空间不够等比缩），**空行（有行无 glyph）插入媒体时放在该行左/顶，并按 `min(1, 行剩余宽/原宽, 行高/原高)` 等比缩小塞进该行**；虚拟光标用所在区域右边界算可用宽；`insertMediaAtCaret` 插入后光标自动移到媒体右边；**长按选区后轻微抖动不塌陷**（touchSlop 内不改选区）；`onTextDeleteFx`、`onInlineObjectLongPress`；`viewportHeightPx` 沿父链找 ScrollView（自动跨页已停用）。
- `core/edit` 待用样式：`applyOrStoreStyle` 以光标当前样式为基底生成完整快照，`insertTextInternal` 直接 `applyStyleRange { ps }`（可清除旧颜色/格式）。
- `editor/EditorPageRenderer.kt`：文字/媒体/折叠/公式/音频条；**光标支持火把/自定义图片**（`EditorRenderTheme.caretDrawable/caretHotspot`，`ShinianEditorView.cursorDrawableNow()` 缓存；未出帧前/`default` 走细线）；`drawSelectionHandle` 水滴形。
- `editor/EditorRenderTheme.kt`：加了 `caretDrawable`/`caretHotspot`。
- `editor/panel/`：`EditorPanelSpec` 默认顺序 A+ 在 A- 左；图片/视频/音频相邻；新增 `book_mode`（书页）；`EditorPanelController.normalizeSpecialOrder` 会顺手纠正已保存旧顺序（A+/- 相邻、媒体三件相邻、book_mode 跟新页后）；`FormatRow`/`ToolPanel` 保留。
- `editor/EditorUiKit.kt`：`showColorPalette(activity,title,initialColor?,onPick)` 新卡片；`showCard` 全屏居中；等。
- 首页/外观：`MainActivity`：
  - **卡片封面视频声音持久化** `Settings.cardVideoSoundOn/SetCardVideoSoundOn(noteId)`，holder 创建时恢复，所有 soundOn 切换点同步保存；`refreshCardVideos` 末尾 `syncCardVideoVolumes()`。
  - **封面首帧缩略图**：`DynamicWall.firstFrameScaled`（视频 getScaledFrameAtTime 512px）、`card_thumbs/` 内存+磁盘缓存；视频 `TextureView` 第一帧前 alpha=0 露出占位（深色/首帧），`onSurfaceTextureUpdated` 后 alpha=1；GIF 同样有占位。
  - **拖动卡片时封面视频继续播放**：`makeNoteBlock(registerVideo=false)` 的 `mk=="video"` 用独立 `VideoPlayback` owner `ghostcard:<id>` + TextureView，松手/销毁释放（原卡片会话/声音不断）。
  - 入场动画缩短（160ms，间隔 min(i,6)*16）。
  - 搜索框：LookActivity 搜索输入 `gravity=CENTER_VERTICAL`（N11 反馈的文字偏上）；首页搜索框原本就有 center_vertical。
- `LookActivity`/`SettingsSearchIndex`：设置搜索新增 **「文本删除特效」**（关键词 燃烧/燃烧特效/删除燃烧/冷焰/赤焰/贴图/时长…）与 **「光标 / 光标样式」**（火把/系统默认/自定义…）；`CustomStyleActivity` 的 burn 区标题改成「文本删除特效」，从搜索进来自动滚到对应区。默认：光标 `torch`（软件默认火把；`Settings.init` 有 `cursor_torch_default_v2` 一次性把旧 default 恢复 torch；用户点「系统默认」才是系统细线）；burn 默认 `classic`。
- 黑洞/魔法报纸：`HoleFx/HoleView/HolePreviewView/HoleEatView/HoleVideoView/HoleVideoProtoActivity`、`BurnFx/BurnEffect/BurnOverlayView`、`PageTurnOverlayView`、`magic/MagicPaperView+PageTurnRenderer+LiveMedia`、`PagePaperBaker`。
- **旧代码清理（B57 已做）**：删除 `NoteEditText.kt`、`FlowLayout/FlowRegions/FlowRegionLayout/FlowBlockModel/FlowTextPainter/FlowVideoSpan/FlowGifSpan/FlowAudioSpan`、`AndroidFlowMeasurer`、`NoteLinkSpan/FoldSpan/RichImageSpan/FloatImageSpan`、`InfiniteCanvasActivity/View`（外观页入口/搜索/Manifest 一并删）、`VideoFullscreenDialog`、`VideoOrientationOracle`、旧 `MediaLayout`、`activity_edit.xml` 及 9 个旧编辑器测试；`RichText.kt` 精简成纯文本兼容层（v2 → ArticleCodec/ArticlePlainText；旧 JSON 只抽 t/FOLD/MATH；不再有旧 Span 渲染类）；`EditorSpans.kt` 仅保留仍被新工具栏/纸底引用的 `FormatRow`、`TextColorSpan`、`QuoteTextSpan`、`PaperBackdropSpan`、`PaperAutoExcludeSpan`。仍保留：`ScopeEditSession`（UiEdit 用）、`Doc/Pager/LayoutView/Geo/LayoutPreviewActivity`（版式预览实验室）、`MathSpan/MathRenderer`、`PageTurnOverlayView`、`Cursors`（新编辑器用 `Cursors.previewDrawable`）。

## B52–B57 本轮修复/改动摘要

- **B52**（内部批次）：`ArticleLayout` 单流区域续排链修“无媒体长文首次插媒体丢文字”；`hitTest` 按流区域+行几何重写；`EditorSession` selectionAnchor 零长清理/insert 回滚/expanded fold 对象裁剪/空流回收/UTF-16 删除；`MediaPlacement` 4 处 pageIndex 硬编码改正；去掉自动按可视高度拆页与媒体自动新页；v2 严格版本校验+损坏备份/纯文本兜底；`ArticlePlainText` 补 media_fold；`CameraChannelTrack` 空轨道；合成流 id 精确位模式；`ArticleCodec` 只接受 v2。
- **B53**：折叠按钮长按自定义（长度/形状预设+参数/导入图片取景）；智能长按选区（URL/邮箱/手机/ICU 词/人名启发式/扩选）；`SelectionHandles` 跨页独立解析；`SelectionMath` 媒体前后光标；`EditorInputConnection` UTF-16 删除；待用样式完整快照；`EditorPanelController` 点按使用持久化 defaultArg。
- **B54**：书页模式状态机（可开关、边缘翻整页、自动新页、删页、浮动页码、跨页媒体拖左缘自动翻页）；选区条加「扩选」+ URL/邮件/搜索按钮；跨页扩选；`SettingsSearchIndex` 补文本删除特效/光标样式；`ShinianEditorView` 长按选区抖动门限。
- **B55**：首页封面视频声音持久化、首帧缩略图缓存与占位、拖动卡片实时 ghost 视频、缩短入场动画；面板顺序 A+/-、图/视频/音频相邻；点空白行落该行最左；选区条去掉燃烧、间距 6dp；面积范围（后 B57 改 1-400%）；旧手写页面/搜索/默认光标调整等。
- **B56**：选区时底部操作面板不再隐藏（可与选区条同时用）；火把/自定义光标接入新编辑器；删字即焚（onTextDeleteFx）；字色卡重做；首页缩略图；空行插入媒体先做定位/宽度；搜索框文字居中。
- **B57**：`BurnOverlayView` onDraw 移除自身崩溃（改 post）；面积滑条 1%–400%；空行插入媒体按行高+行剩余宽等比缩小；旋转媒体按旋转 AABB 避让与命中；清理旧编辑器死代码/旧测试（APK 体积略降）。
- **B58**：删字燃烧坐标加 View padding 且按字形左边缘起笔；恢复燃烧音效（删字/媒体/选区燃烧 + onResume warmUp）；新媒体插入优先按文件原先像素尺寸（`MediaNaturalSize`：图片 BitmapFactory 边界、视频元数据+朝向），空间不够才等比缩小，不再用固定 55%/260dp 默认面积；小视频声音热区不再吞掉全屏单击；全屏媒体再次强制隐藏状态栏；行内对象（音频/折叠/公式）仅点击字形盒内才触发，点右侧空白不再误切音频；音频条进度条可拖拽定位（预览后松手 seek）；新增 `AudioNoteService` 前台服务 + `FOREGROUND_SERVICE(_MEDIA_PLAYBACK)`/通知，音频播放时切后台/锁屏继续播放，暂停/停止/播完/删除自动收起；点击空白/媒体右侧多次才弹键盘修复（面板隐藏同步收抽屉、去掉每次点击强制 restartInput、showSoftInput 失败 70ms 重试）。
- **B59**：VideoCropActivity 取景框改为等真正 layout 后按卡片 aspect 150:138 + 圆角比例计算（修之前 host.post 在 layout 前取尺寸导致始终 100×100 正方形/不按卡片形状取景）；音频进度条只有拖动超过 touchSlop 才进入 seek，单击整条音频不按点击位置起播（未播放从头播/暂停恢复）；笔记顶部删除「返回」文字按钮、标题单独第二排下移、撤销/重做去掉圆角气泡框只留图标。

## 已知缺口 / 下一步优先（按用户口径）

1. **真机验收 B55–B57 新改动**（最重要）：选区时操作面板是否出现、选区条是否正常；火把/自定义光标；删字燃烧粒子；字色卡手动输入+透明度；首页封面首帧/拖动 ghost 视频；空行插入媒体；旋转媒体避让；书页模式自动新页/删页/跨页拖媒体/卷页视频层；设置搜索文本删除特效/光标样式；面板面序。
2. **书页模式完整化**：目前是基础状态机；手指跟手卷页（`MagicPaperView.beginInteractive/dragTo` 未接）、整页/多屏页翻页快照语义、`splitOverflowToNextPage` 的撤销分组旧问题（当前已不自动调用，书页模式下再决定是否启用）、删页边界/空页/PageBreak 规则。
3. **媒体插入/排版“彻底讨论”余项**：空行插入已按行高塞入，但 `insertMedia` 在空段处拆块可能多留一个空段，需用真机/测试确认第 3 行是否被顶；多列多媒体极端组合未大回归；`MediaFit` 与旋转外接框交互未全量验证。
4. **旧笔记/迁移**：用户说旧笔记无所谓，只要打开文本在——`NoteArticleLoader` 保留旧 JSON 迁移（文本不丢）；旧折叠内嵌媒体仍 `media_fold` 占位不是真媒体块；`ArticleCodec` 不保留未来未知字段；无损坏 v2 备份恢复 UI。旧 `LayoutPreviewActivity/Doc/Pager` 实验室仍在（未删）。
5. **M14 黑洞接首页（暂缓，优先级低）**：见终局愿景。
6. **∞ 盒子阵列、统一场景/镜头、3D/1楼2楼/空心房间、形状系统、标点字距、音频波形、UiControlRegistry/设置页重构**：均未做；见终局愿景。
7. **性能/测试**：2000 字删除卡顿未做；首页首次仍要异步生成缩略图；`SmokeTest` Robolectric 在云电脑/本机因 SQLite/指针环境失败（非核心业务），core 单测全过；UI 无自动化，靠真机。
8. **文档维护**：`待办需求清单`/`交互规则` 已多轮追加，仍可能有旧条目跟新实现冲突（以本文件 + 最新代码为准）；`工作区信息/拾念-AI交接-2026-12-27.md` 已过时。

## 工作方式提醒

- 批量改完再统一编译/打包；交付 APK 前在 Codespace 跑 `assembleDebug` + `core.*` 单测；本地 proot 慢，只作兜底。
- 用户要可理解的中文、少术语；说清“做什么/为什么/怎么测”；能不问就不问，先按默认合理方案做，最多收敛 1–3 个核心问题。
- 老笔记文本绝不能丢；改规则同步 `交互规则/待办`；新功能先写 core + 纯 JVM 测试，再接 Android UI。
- 固定更新链接：`/workspace/update/拾念.apk` + 本机 8080 `/api/files/path/...`（见文件头）；每次构建后覆盖该文件即可，链接不变。
- 用户当前重点：先把日常使用里的 bug（选区按钮、字色卡、燃烧闪退、媒体面积/空行插入、旋转避让、首页首帧）修顺；大方向（M14/∞/3D/皮肤）先挂着。
