# 拾念 · AI 交接（当前状态 / 2026-12-29 B51）

> 仓库 `/workspace/Shinian`；**B51 / 2.6.14，versionCode 216**；HEAD `086bef7`，已 push `git@github.com:Sideroca/Shinian.git`（main），工作区 clean。
> 最新 APK：`/workspace/拾念-B51.apk`（27,531,380 bytes，MD5 `aa6a9f83c72f4f2a90260000dedb2ec0`）；下载 `http://127.0.0.1:8787/拾念-B51.apk`（临时 serve_dl_once 若退出需重起：`python3 /workspace/serve_dl_once.py 8787 7200 3600` 后台）。
> 构建：**优先用 GitHub Codespace 云电脑** `shinian-build-pvrvr99gpw5hrrqw`（增量约 10s；本机 proot 1.5–4min）。命令：先 deploy-key push → `$GH codespace ssh -c ... -- 'cd /workspaces/Shinian && git pull -q && gradle :app:assembleDebug --console=plain'`；大 patch 用 stdin：`$GH codespace ssh ... -- 'cat > /tmp/p.gz' < p.gz`；APK 用 `base64 -w0 ... | base64 -d > /workspace/拾念-Bxx.apk` 取回。环境/构建详情见 `/workspace/工作区信息/02-工具与构建.md`。
> 子代理/会话纪律：只可 `stop`，**禁止 rm/delete 子代理会话**；子代理 ≤2 同时，优先复用旧会话；消息总线 `/workspace/rikkahub-子代理/rikka_bus.py`。B站检索 AI 会话 `8dbac89a-78da-4a05-b048-b0c77c7effff` 负责 RhineLab 调研/∞ 数据，已收到主助手边界：先做独立 P1/P2 原型，不碰 MainActivity/core；后续 core 接口由主助手定。
> 用户偏好：中文；称 AI「小鲸鱼」；禁用「铁律」；纯本地离线、无账号/云同步、不因体积削弱功能、三键导航；交互点击位置优先；老笔记原文绝不能丢；不维护双编辑器；UI/按钮/图标/位置/音乐/主题尽量设置里改；不降分辨率/不降效果；不调用其他模型 API、不用本地小模型（只做纯静态工具）。
> 本次开启新会话原因：M15 截图显示 RikkaHub 压缩历史 1250 条消息 / 789.5K / 1M，上下文接近上限。M15 本身是 RikkaHub 附件/工作区菜单截图（拍照/照片/草图/上传文件/网络搜索/工作区/压缩历史），无新增功能需求。

## 先读什么（防上下文压缩后迷路）
1. `docs/架构讨论纪要-终局.md`（§16 3D 场景/镜头/∞ 盒子/控件皮肤）：文章内容唯一；多文字流区域排版；媒体固定空间对象；统一坐标链；3D 独立场景/投影/渲染层；镜头独立时间线。
2. `docs/交互规则/拾念-交互规则总表.md`：现行交互规则（含 §14.7 氛围音乐、§14.8 文字弹性恢复、§14.11 Press-Drag-Release Target Tether、最右边狭缝光标、插入媒体后光标跟随、键盘/操作栏规则、面板壁纸、设置页背景等）。
3. `docs/待办需求清单-2026-12-28.md`：历史 43 条 + 2026-12-29 进展。
4. `docs/主题与皮肤混搭设计.md`（§6 控件级皮肤）、`docs/终局与镜头系统.md`、`docs/终局数据与排版模型.md`、`docs/AI助手接口约定.md`。
5. `/workspace/工作区信息/02-工具与构建.md`、`13-图片中转站.md`（图片任务）；`/workspace/∞盒子阵列/`（P0/P1/P2 数据与草案）；B站 P2 隔离原型已并入 B48（外观页底部「🧪 ∞ 盒子阵列 · 莱茵档案盒原型」）。

## 架构与关键文件（当前）
- `core/model/Article.kt`：Article / BlockId / TextBlock(TextSpan、InlineObject) / MediaBlock / MediaPlacement / TextStream(anchor、blockIds、**home: StreamHome?**、`StreamHome` 弹性原区域)。
- `core/layout/`：`TextRegions`（媒体切区域；`TextRegion.caretOnly` 右上窄缝/零宽光标槽；满宽媒体不生成）；`ArticleLayout`（多流排版、home 恢复、同区栈式、`caretOnly` 不接管真实流）；`StreamLayoutEngine`；`LayoutModels`（点击已有文字精确、空白点击→区域最后一行文字末尾/空区域第 1 行最左；媒体优先命中）。
- `core/edit/EditorSession.kt`：唯一可变会话；undo/redo；输入删除/跨流跨媒体选区；媒体插入/MediaFit/拖动事务；虚拟光标退格删左/上相邻媒体；折叠富文本快照；`resizeInlineObject`；`addTextStreamBlock`（newspaper_row）；**`splitOverflowToNextPage`**（段落自动跨页按越界视觉行拆块、保留样式/对象、插 PageBreakBlock、光标跟随）；layout 首次记录 StreamHome/lastPage。
- `core/data/`：`ArticleCodec` v2（含 StreamHome homeX0/X1/Y0/Y1）；`LegacyRichTextMigration`（旧 RichText→v2；**按 `\u000C` 分页符拆页**，页前缀重映射、PageBreakBlock）；`ArticlePlainText`。
- `core/ai/`：`AiRequestBuilder`（多模态 `AiMessage.images`→content image_url 数组；assistant tool_calls / tool 消息；`tools` schema 仅非 MINIMAL 发送）；`AiStreamParser`（流式 text + tool_calls 累积 `finalToolCalls()`）；`AiHttpClient.stream(..., tools, onToolCalls)`；`ProviderPresets`（2026-12 对齐，DeepSeek `deepseek-flash`=V4.1-Flash-1214、`deepseek-v4-pro`=V4-Pro-0813；不收中转站）。
- `core/space/`：2D `SpaceMath`、`CameraTracks/CameraTimeline` 纯数学（无 3D/播放器/API）；`core/scene/Scene.kt` 2D 场景。
- `editor/FinalEditActivity.kt`（大协调器）：新编辑器全部入口；**翻页用 `MagicPaperView` + `TurnSpec` + `buildMagicLiveSpecs()`（VIDEO/GIF 实时随卷页网格弯曲）**；`captureOuterBitmap`；自动跨页媒体插入触发；燃烧删除 `BurnOverlayView`/`deleteMediaWithBurn`、黑洞吞噬 `HoleEatView`/`deleteMediaWithHole`；选区燃烧/吞噬 `deleteSelectionWithBurn/Hole`；面板壁纸加载；AI 对话构造（工具回调/选区文本/截图）。
- `editor/ShinianEditorView.kt`：触摸/IME/预览重排/文字浮现；**`mediaInsertionPlacement`**（文字末尾右侧放媒体，右侧不够按比例缩小新媒体；满宽/中间光标才回退下一行）；**`insertMediaAtCaret` 插入后光标自动移到媒体右边**；`selectionRectInView`；`viewportHeightPx/currentPageContentBottom`；`afterDocumentChanged` 自动跨页（最多 4 次）。
- `editor/EditorPageRenderer.kt`（文字/媒体/折叠/公式/**音频条进度**）、`EditorVideoLayer`（声音图标默认 1.2s 隐藏可调）、`EditorMediaCache`、`VideoMediaNormalizer`、`MediaFullscreenDialog`；`editor/ui/EditorUiKit.kt`（`showCard` 全屏居中不受键盘影响）、`SkinStore`；`editor/panel/EditorToolPanel.kt`（4×5 抽屉、拖拽交换+挤压动画、`setInputActive` 平时 GONE、选中背景同构 `bg_btn_line_on` 不改大小、`PanelWallDrawable` 面板壁纸）；`EditorPanelController.kt`（参数卡当前值+持久化默认值、去纸底按钮、清理卡含富文本清格式、默认参数 `toolDefaultArg`）。
- `editor/ai/`：`AiChatDialog`（气泡/复制/插入到笔记/选区文本/📷完整画面截图等比≤1280不裁切/工具循环最多5轮 tools=insert_text,set_title,invoke_tool,measure_text,newspaper_row；本地执行回调）；`AiProviderSettingsDialog`（气泡厂商选择/搜索/模型候选芯片/多档案 chips+新建+长按删除）；`AiSettingsStore`（profiles_json/active_profile_id，兼容旧 provider_config）。
- 首页/外观：`MainActivity`（自由 View 画布/分页/卡片翻转/视频/黑洞/搜索/快捷面板/声音按钮+AudioLinkOverlay/HomeAudioLinkStyle）；`LookActivity`（外观页：LookBar 壁纸条、设置页背景两组勾选（跟随首页/自定义 `settings_wall.jpg`）、操作面板壁纸（`panel_wallpaper.jpg`，CropActivity 手动截取）、首页氛围音乐、声音连线参数、∞ 原型入口、**M14 黑洞视频原型入口**）；`SettingsSearchIndex`（拼音/首字母/多词；含设置页背景、操作面板壁纸）；`Settings`（含 tool_default_*、panelWallpaperFile、settingsWallWallMode、noteGifCrop、homeAudioLink*、videoSoundIconShowMs、burnEffectStyle、bhStyle/bhColor 等）；`CropActivity/VideoCropActivity`；`HomeCardSpec`（150×138 圆角12dp）。
- 黑洞/魔法报纸资产：`HoleFx`（Canvas 程序化洞，sky/colors/custom `bh_custom.png`）、`HoleView`（首页固定黑洞，`Canvas.drawBitmapMesh` 引力透镜、suck 吞 View、拖动）、`HolePreviewView`（编辑器黑洞预览透镜）、`HoleEatView`（删除吞噬）；`BurnFx`/`BurnEffect`（燃烧删除+自定义导入贴图）、`PageTurnOverlayView`（静态卷页回退）、`magic/MagicPaperView+PageTurnRenderer+LiveMedia`（卷页+实时视频层）、`PagePaperBaker`。
- **M14 原素材与原型（B51）**：原片 `/workspace/picker/275af1348057376e5eee0fe258b076e1e9f67c1d71a8eab5468f96a7deb55f7b.mp4`（1904×1072 / 24fps / 10.13s / H.264 3.57Mbps + AAC）；已原样拷入 `app/src/main/assets/bh/bh_m14.mp4`。新增 `HoleVideoView.kt`（GLSurfaceView + OES 视频循环，**逐像素动态 luma-key 抠黑底（非固定圆裁切）**，仅中心视界黑核强制不透明，当前保留原声 volume=1），`HoleVideoProtoActivity.kt`（纸色背景隔离原型），外观页底部入口「🧪 M14 黑洞视频皮肤原型」。**尚未接首页 `HoleView` 的拖动/吞卡/引力透镜**。
- 构建/旧清理：`EditActivity/FlowEditActivity/FlowEditorView/FlowFormatPanel` 及旧测试/Manifest 入口已在 B43 删除；`NoteEditText/Cursors/MagicPaperView/HolePreviewView/InfiniteCanvas*` 等旧文件仍在（部分仍被复用/待清理）。

## B43–B51 已完成摘要
- B43：搜索拼音/首字母；面板清理卡含富文本清除格式；点击/长按/拖拽排序（父拦截解除+挤压动画+松手不弹卡 `dragMoved`）；参数卡当前值+持久化默认值；AI 聊天/厂商选择页重做+模型更新；视频声音图标 1.2s 自动隐藏；选中媒体续拖；虚拟光标右侧空白退格删左/上媒体；弹窗卡片全屏居中；媒体手势 33ms 实时文字重排+StreamHome 弹性恢复持久化；折叠富文本/行内对象完整展开、公式真实位图尺寸回写、音频条进度；旧编辑器主类删除；`MigrationGapsTest`。
- B44→B45：文字右边插入媒体不再掉下一行——右侧空间够则贴光标右侧+行顶对齐；不够先按比例缩小新媒体到剩余空间（规则 §5）；右侧连 10dp 都不够/文字中间才回退下一行；图片/GIF/视频/AI 插入统一。
- B46→B47：点击空白区域光标→区域文字末尾（无文字→区域第 1 行最左）；底部操作栏平时**完全隐藏**，只有光标+键盘同时存在（且无文字选区）时显示；点击后光标立刻出现；笔记背景视频默认带声（修封面/壁纸同视频进笔记静音）；设置页系统栏不再漏首页壁纸，设置页背景勾选「跟随首页/自定义」`settings_wall.jpg`。
- B48：并入 B站 ∞盒子阵列 P2 原型（外观页入口；GLES3/142槽/17材质 Instanced/LOD/HUD；未接首页）。
- B49：设置页背景/操作栏等修复；右缘窄缝/右内边距光标 `TextRegions.caretOnly`；∞ orbit 方向 + 多指 reanchor；面板按钮拖拽松手不弹参数卡。
- B50：复杂迁移收口——旧 `\f` 分页迁移；AI 多配置 profile、选区文本观察、📷完整画面截图（等比≤1280不裁切）、工具循环、`measure_text`、`newspaper_row`；翻页 `MagicPaperView`+`LiveMediaSpec` 实时视频/GIF 弯曲；文字段落自动跨页+媒体超页自动新页；面板壁纸（外观页选图/CropActivity/`PanelWallDrawable`/备份/搜索）；选区「燃烧」「吞噬」删除 + 媒体卡片燃烧/吞噬；面板选中按钮同构背景不改大小。
- B51：插入图片/视频/GIF/AI 媒体后光标自动移到媒体右边；M14 黑洞视频 GL 隔离原型（原素材、逐像素动态抠黑底、非圆裁切、外观页入口）。

## 已知缺口 / 下一步优先
1. **M14 黑洞视频接入首页（当前最高优先）**：先用户确认 B51 原型观感；再：
   - 将 `HoleVideoView` 与 `HoleView` 结合，复用现有位置/半径/拖动/吞卡片/引力透镜（透镜是独立系统，不改）；
   - `HoleFx` 增加跳过画洞皮肤开关（video 模式走视频，GL 失败回退原 skin/首帧）；
   - 对齐 M14 黑洞中心/大小（原 1904×1072，中心黑核约 13.5% 宽）与 `HoleView.hole` 半径；拖动/active 生命周期暂停/恢复视频；
   - 用户明确：**先尽量 1:1 复刻原素材（原帧/原色/原声? 不要固定圆抠图），复刻到位后再做增强（bloom/色散/染色/粒子等）**；
   - 后续把自定义黑洞视频皮肤导入（`bh_video.mp4`、缩放/偏移取景、首帧兜底、备份、CustomStyleActivity 入口）做齐；编辑器 `HolePreviewView`/`HoleEatView` 可共用视频层。
2. **旧特效/迁移真机验收**：B50 的自动跨页（段落/媒体）、翻页实时视频层、面板壁纸、选区/媒体燃烧&吞噬删除、按钮选中不变大小、AI 新功能、设置页背景、右缘窄缝光标等均需真机测试；发现 bug 按轨道 A 修。
3. **∞ 盒子阵列**：P2 原型已并入 B48（外观页入口，实时 142 槽假数据）。B站 AI 收到主助手边界：等正式 `core/space` 3D + `InfinitySlot3D/SceneObject3D` + 最小 `SceneRenderer` 接口再收 `InfinityRenderer`；P3 手势/View 合成/文字贴图/虚影/Note 绑定由主助手拍板。计划：P0收口→P1接口冻结→P2视觉垂直切片（材质/光/后期）与P2.5集成探针并行→P3全弧性能分级→P4内容层→P5正式接首页→P6统一场景；不要 1:1 追离线 path tracing，不为了原片 Amber shell 模型返工（archive-cassette 够用）。
4. **剩余旧项**：旧折叠内嵌媒体恢复为真媒体块（当前 `media_fold` 路径占位不丢）；音频波形；媒体旋转/缩放边界与多流多媒体更多测试；旧文件残留清理；形状系统/标点字距/1楼2楼/3D 场景灯光粒子/∞接入/控件级皮肤 `UiControlRegistry`/设置页重构。
5. **真机验证清单（B51）**：M14 原型入口在外观页最底；插入媒体后光标是否在右；自动跨页是否自然；翻页视频层、AI 截图/工具、多配置、面板壁纸、选区特效、设置页背景、∞ 原型 orbit/多指；B51 APK 27.5MB 比 B50 大约 4.5MB（M14 原素材）。

## 未来想做的事（终局愿景）
- **M14 黑洞与动态皮肤**：先把 M14 原素材按原帧/原色/原声忠实接入首页 `HoleView`，复用独立引力透镜/拖动/吞卡系统；复刻到位后再做增强（bloom、色散、粒子、主题染色、自定义黑洞视频/图片导入、编辑器预览与吞噬共用视频层）。
- **∞ 盒子阵列（RhineLab 档案盒）**：从当前 P2 骨架推进到真正的“拾念自己的 ∞ 档案馆”——统一 `core/space` 3D / `InfinitySlot3D` / `SceneObject3D` / `SceneRenderer` / `CameraState` 接口；GLES3 材质与光（透射玻璃近似、clearcoat、菲涅尔、预烘 IBL、暖冷双光带、bloom/AA/tonemap、可选 DOF）；文字/封面/日期贴到盒面、竖排标签/编号、空槽虚影；首页当前页前 N 槽绑定 Note、可拖可缩放可点开笔记；参数化槽数/间距/尺寸/自转/呼吸/配色/灯光（4 预设+64 色+任意 hex）；LOD 分级、60fps 默认/可选 120fps；与 RhineLabFilm 03:36 同机位对拍，但不做 1:1 离线路径追踪复刻，目标是有自己交互与灯光上限的“超越 100%”。
- **统一场景/镜头内核**：首页、无限画布、笔记未来收敛到同一 Scene/Camera 内核；`CameraTimeline` 播放器/脚本/UI/API；3D 场景、灯光、材质、镜面反射、粒子、墨滴、1 楼/2 楼、空心房间（分阶段）；∞ 盒子可扩展为完整空心房间/3D 场景的一部分。
- **笔记与内容上限**：形状系统（7–10 预设+统一弧角）；标点/字符间距（前后左右/上下偏移、行首禁则、句号视觉回上一行、单实例标点、字距与光标命中）；折叠内嵌媒体恢复真媒体块；音频波形；更多 AI 排版/工具能力；全部保持本地离线、老笔记原文不丢。
- **控件级皮肤与自由 UI**：`UiControlRegistry` 覆盖整个 App 每个按钮/位置/气泡的图片/颜色/状态，设置页可逐控件改，不重打包；主题/卡片/面板/壁纸/图标/音效都可自由 DIY；保持“高上限、可玩、可造”的拾念。
- **工程收尾**：清理剩余旧文件与残留旧路径；保持单一事实源与批量编译/真机回归节奏；把拾念从“能用的本地笔记”推进成“我们想长期住在里面的工具”。

## 工作方式提醒
- 用户强调：**批量改完再统一编译/打包**；但每次准备交付 APK 前要在 Codespace 跑 `assembleDebug` + core/editor 单测（必要时检查完整日志）。
- 用户要的是可理解的中文沟通，少堆术语；说清“做什么/为什么/怎么测”。
- 新会话开场先读本文件，再看本次要改的局部代码；不要把整个 6 万行仓库通读。
- 老笔记原文绝不能丢；改规则要同步改 `交互规则/待办` 文档；不要把临时实现写进数据模型。
