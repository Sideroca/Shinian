# 拾念 · AI 交接（当前状态 / 2026-12-29 B41）

> 仓库 `/workspace/Shinian`；B41 / 2.6.4，versionCode 205。已获用户授权 push 到公开仓库 `git@github.com:Sideroca/Shinian.git`（main）。
> 最新 APK：`/workspace/拾念-B41.apk`；本地下载服务 `http://127.0.0.1:8787/拾念-B41.apk`（serve_dl_once 进程常驻，不主动退）。
> 构建：本地 Gradle `/workspace/.tools/gradle-8.9/bin/gradle`，JDK21，SDK `/workspace/.tools/android`；用 `tools/check.sh` 落日志；不要带 `--no-daemon`；不要并发 Gradle；`SmokeTest` 全量环境 aarch64 SQLite 报错非业务失败。
> 云端：GitHub Actions `.github/workflows/android.yml` 自动打 debug APK（artifact `shinian-debug-apk`；4 核 Xeon 6975P-C/15GiB，缓存后 Build 步 ~14s）。Codespaces `.devcontainer/`（4 核 16GB，Debian bookworm + JDK17 + Android SDK35 + build-tools 34/35 + Gradle8.9 + sshd feature）：冷依赖构建 ~2m14s，无 build cache 的 clean 构建 53s，有缓存 clean 4s；用 `gh codespace ssh` 进入 `/workspaces/Shinian` 跑 `gradle :app:assembleDebug --console=plain`。注意 AGP 默认需要 build-tools 34.0.0，别只装 35。
> **子代理规则（用户最新要求）**：AI 助手只可 `stop` 子代理，**不许 `rm`/delete 子代理会话**，删除只能由用户操作。`/workspace/工作区信息/05-子代理与消息总线.md` 与 `/workspace/rikkahub-子代理/README.md` 已按此修改（这两个文件不在 git）。

## 先读哪些文档
1. `docs/架构讨论纪要-终局.md`：终局架构、文字流/区域/媒体/逻辑稿/坐标链最终结论。不要按传统“整篇一条文字流”设计。
2. `docs/交互规则/拾念-交互规则总表.md`：现行交互规则；第 3 节回车/区域流转已按用户澄清更新为“自动换行/回车都留在当前激活文字流；右边区域靠点击进入，不自动跳”。
3. `docs/待办需求清单-2026-12-28.md`：用户 43 条补充需求（完成状态基准为 B30，部分已被 B31/B32 继续推进，需以代码为准）。
4. `docs/终局与镜头系统.md`：镜头脚本草案。
5. `docs/AI助手接口约定.md`：本机 8791 AI 控制台（部分已实现，部分仍是计划）。

## 当前主入口与编辑器
- **主入口已切换**：MainActivity / FolderActivity / LayoutPreviewActivity / InfiniteCanvasActivity / AI `open_note` 均跳 `.editor.FinalEditActivity`（提交 `3681e42`）。
- 旧 `FlowEditActivity / FlowEditorView / FlowLayout / FlowRegionLayout / FlowFormatPanel / AndroidFlowMeasurer / FlowTextPainter` **仍在仓库但已不在主路径**；暂留作核对旧功能，待功能对照后统一删除。旧 Manifest 条目仍在。
- 本机 AI `/v1/state`、`/v1/snapshot`、`/v1/action` 通过 `AiEditorHost` 接口既可操作旧编辑器也可操作 `FinalEditActivity`；新编辑器实现 `aiState/aiSnapshotPng/aiAction`。
- B32 修了启动闪退：`EditorVideoLayer` 不再给 `TextureView` 设 background，改用外层 `FrameLayout` 做背景/圆角/圆形裁切；位置、旋转也在外层容器。

## 当前代码模块（终局架构）
### core（纯 Kotlin，可单测，不依赖 Android UI）
- `core/model/Article.kt`：文章、稳定编号 BlockId、逻辑顺序、文字块/媒体块/分页块、TextStream、MediaPlacement、TextStyle（粗/斜/下划线/删除线/阴影/色/透明/字号/引用/段距/纸底/段字号提示）、InlineObject（payload 存折叠/公式/跳转/音频）。
- `core/layout/TextRegions.kt`：媒体切左/中/右/下方区域。
- `core/layout/LayoutModels.kt` / `StreamLayoutEngine.kt` / `ArticleLayout.kt`：多流独立排版、软越界、自动回退下方流、完整 CaretPosition 与点击命中、跨回退流行解析光标；空区域生成合成空流（无预存右流时点空白也能落光标，首次输入才建真实 TextStream）。
- `core/edit/EditorSession.kt`：编辑会话；输入/换行/退格/向前删/跨流跨媒体选区/复制文本/样式动作/撤销重做（快照含 pageIndex）/空区物化/插入媒体切流/媒体拖动事务/媒体几何变化后锚点重排与碰撞流合并/删除最后媒体后合流/新页 `newPage()/goToPage()` / inline object 插入/折叠展开/编辑；页数、撤销深度。
- `core/edit/SelectionMath.kt`、`TextStyleOps.kt`、`TextCleanup.kt`、`WordSelection.kt`、`SelectionHandles.kt`。
- `core/action/EditorAction.kt`：动作层/注册表（面板、AI、快捷键共用；bold/italic/underline/strike/shadow/color/alpha/size/quote/para_gap/paper/clear_format/undo/redo 等）。
- `core/data/ArticleCodec.kt`：v2 保存格式（内容/布局分开、版本号）。
- `core/data/LegacyRichTextMigration.kt`：旧 RichText JSON→Article；未知/坏数据保底原文；旧内容备份在 `FinalEditActivity` 首次保存前写到 `filesDir/legacy_note_backup/note_<id>.json`。
- `core/data/ArticlePlainText.kt`：v2 摘要/搜索/分享纯文本，`RichText.plain/rawText` 已兼容 v2。
- `core/core` 其他：`core/space/SpaceMath.kt`（文章本地→块→世界→相机→屏幕仿射及逆变换）、`core/space/CameraTimeline.kt`（关键帧/缓动/镜头插值）、`core/scene/Scene.kt`（场景块、相机、命中、有效缩放、ZoomEditPolicy：太低禁止光标与输入）。
- `core/ai/`（子代理产出，22 个测试通过）：`ProviderPresets.kt`、`AiProviderConfig.kt`、`AiRequestBuilder.kt`、`AiStreamParser.kt`、`AiHttpClient.kt`；厂商规则按闪译 Providers.kt/TranslateEngine.kt 对齐（qwen/deepseek/doubao/glm/kimi/openai/custom，思考参数映射、max_tokens/max_completion_tokens、stream_options 支持与400退让、SSE/NDJSON/整包解析）。

### editor（终局 Android 编辑页模块）
- `FinalEditActivity.kt`：真实笔记加载/迁移/保存 v2、自动保存、标题、撤销重做、页码/翻页、壁纸条目、选区和底部面板、AI 宿主实现、大量工具对话框。仍偏大，后续可继续拆分。
- `ShinianEditorView.kt`：状态/触摸/焦点/输入法桥/布局缓存/页面边缘横滑；长按选词、选区手柄拖动、媒体移动模式、内联对象点击；不直接做复杂绘制（委托 renderer）。
- `EditorPageRenderer.kt`：绘制选区、媒体（真实位图/视频帧/形状裁切/旋转）、文字富样式、引用条、纸底、折叠胶囊、公式位图、光标与选区手柄；媒体 bitmap / formula bitmap 通过 provider 注入。
- `EditorInputConnection.kt`、`EditorRenderTheme.kt`、`AndroidTextMeasurer.kt`、`EditorMediaCache.kt`（图片/GIF/视频首帧缓存，视频帧按 rotation metadata 旋转）、`EditorFormulaCache.kt`（离线 KaTeX 缓存）、`EditorVideoLayer.kt`（TextureView+MediaPlayer 实时视频覆盖层，与文字同滚动容器/同本地坐标；静音/粘贴；B32 外层容器裁切修复）、`EditorVideoCache`。
- `NoteArticleLoader.kt`、`AndroidLegacyMediaSize.kt`。
- `editor/panel/`：`EditorPanelSpec.kt`（工具定义）、`EditorToolPanel.kt`（单行栏+更多抽屉；长按 340ms 拖到另一个按钮交换，顺序写 `Settings.flowToolOrder()`）、`EditorPanelController.kt`（接动作层/参数对话框/自定义工具 AI 等）。
- `editor/ai/`：`AiSettingsStore.kt`（本地 SharedPreferences 存配置）、`AiProviderSettingsDialog.kt`（多厂商选择/参数/测试连接）、`AiChatDialog.kt`（笔记上下文、历史、流式回复、停止、插入光标）。
- `editor/audio/AudioRecorder.kt`：MediaRecorder 录音（m4a/AAC）；长按音频按钮开始，再长按停止并插入；Manifest 已加 RECORD_AUDIO。
- `editor/MediaFullscreenDialog.kt`：全屏图片/视频单击关闭、双击 2.5×/复位、双指缩放 1–8×、平移。
- `editor/scene/`：`SceneCanvasView.kt`（多文章按相机/块变换绘制；单指平移、双指缩放旋转、长按文章块拖动、命中、阈值才进编辑）、`FinalSceneActivity.kt`（读取真实笔记，编辑页顶部“画布”可进）、`SceneStore.kt`（保存文章块变换+相机状态到 filesDir/final_scene.json；拖动保存、相机防抖保存、onPause 保存）。

## 上下文压缩后先读（核心代码，防“两眼一抹黑”）
- `core/model/Article.kt`：Article / BlockId / ContentBlock(TextBlock/MediaBlock/PageBreakBlock) / MediaShape / MediaPlacement(x,y,width,height,shape,cornerRadius,rotationDeg) / TextStream(anchor, blockIds 只引用) / TextStyle / InlineObject。
- `core/layout/TextRegions.kt`：媒体矩形切左/中/右/下方整行区（上下带合并、最小文字宽度、pad/verticalPad）。
- `core/layout/ArticleLayout.kt`：按页组装 media/regions/streams；满宽媒体强制 x=0；流锚点→区域；自动回退关系与拓扑序；无主区域生成 `__empty_*` 合成空流；`PageLayoutResult`。
- `core/layout/StreamLayoutEngine.kt` / `LayoutModels.kt`：单流独立排版、换行/软越界/pending 交接、行内对象测量、段落 gap；`PageLayoutResult.hitTest/resolveCaret/caretSlots`（空区虚拟行、x 归左边界）。
- `core/edit/EditorSession.kt`：唯一可变会话；undo/redo 快照(pageIndex)、插入文字物化空流/虚拟前导空行、跨流/跨媒体选区删除、光标删媒体（逻辑相邻媒体）、插入媒体切后缀流、`MediaFit` 在调用方、内联对象/折叠、媒体拖动事务(gesture→end一次入栈)、`rebalanceStreamsForMedia`（媒体改几何后重锚/合并流）、`normalizeAfterMediaRemoved`（无媒体合流）、pendingStyle。
- `core/edit/TextStyleOps.kt` / `SelectionMath.kt`：区间样式规范化/裁剪/拼接；按逻辑顺序解析跨流选区/媒体。
- `core/action/EditorAction.kt`：动作注册表（面板/AI/快捷键共用，arg 传参数）。
- `core/data/ArticleCodec.kt`：v2 JSON（formatVersion=2；blocks/streams/media 分开）。
- `core/space/SpaceMath.kt` + `CameraTracks.kt` + `core/scene/Scene.kt`：文章本地→块→世界→相机→屏幕统一仿射与逆变换；相机多通道/贝塞尔/弧线；ZoomEditPolicy 低缩放禁编辑。
- Android 入口：`editor/FinalEditActivity.kt`（协调/面板/设置/保存/导入导出，很大）、`editor/ShinianEditorView.kt`（触摸/IME/选区/媒体手势/轻量预览）、`EditorPageRenderer.kt`、`EditorVideoLayer.kt`（TextureView 覆盖层+声音热区）、`EditorGifLayer.kt`、`EditorMediaCache.kt`、`editor/panel/*`、`editor/scene/*`、`editor/ui/{EditorUiKit,SkinStore}.kt`、`editor/audio/AmbientAudio.kt`；根层 `Settings.kt / Themes.kt / Backup.kt / BackNoteStore.kt / ThemeMixActivity.kt / MainActivity.kt`。

## 当前已可用功能（B35）
- 主入口终局编辑页：打开旧笔记/新 v2；旧笔记首次保存备份；正文纯文本/富样式；自动保存 v2；标题；撤销/重做；页码/新页/边缘翻页；返回先取消选区/退出。
- 编辑交互：原生 IME 自组输入桥；点击空白落区域最左并保留点击行；点已有文字精确；长按选词；可拖手柄；跨文字流/跨媒体选区；复制/剪切/粘贴/删除/分享/全选；返回取消选区。
- 格式与工具：B/I/U/删除线/阴影/字色/透明/字号±/引用/段距/纸底/清格式/撤销重做；缩进；清理（整理空格/零宽/半角空格）；分割线；公式（离线 KaTeX 真实渲染、点按编辑）；折叠选择文字（折叠胶囊、点按展开纯文本/改标题）；跳转对象（点按打开目标笔记）；图片/视频/音频插入；媒体卡片（全屏、静音、移动、旋转90°、形状切换、面积、删除）；音频选文件/长按录音/点按播放/删除/离开停；视频实时层、全屏手势；壁纸静态（取景裁剪）/GIF动态/视频静音循环；主题色、字号/行距/标题色/正文透明/底栏边距/卡片浓度；笔记 AI 配置+对话+插入回复；应用内 AI HTTP 客户端核心。
- 无限画布初版：编辑页“画布”入口→FinalSceneActivity 加载真实笔记；相机平移缩放旋转；文章块长按拖动；屏幕点击逆变换命中；相机/块变换持久化；低于有效缩放阈值（默认 0.55）不进入编辑；点击可编辑文章进入 FinalEditActivity。
- 测试：`core.language.*`、`core.edit.*`、`core.action.*`、`core.data.*`、`core.space.*`、`core.scene.*`、`core.ai.*`、`editor.*` 单测（不含环境失败的 SmokeTest）；B31/B32 assembleDebug 成功。

### B33–B35 新增（2026-12-28～29）
- **B33（2.4.0）**：64 套主题补齐 11 语义色槽/shape/effects；`SkinStore`+设置页「主题混搭」色槽覆盖与工具按钮图片覆盖；背面笔记独立 Article 存储/编辑（`BackNoteStore`）；笔记与首页独立氛围音乐（`AmbientAudio`，不占正文块）；GIF 正文实时层/壁纸/全屏；首页单击壁纸滑条+声音按钮（A4/m2/m3 三图标+自定义动图+中央淡灰╳静音，停留时间 0.1s～任意）；视频同时播放/同时有声上限设置（默认 4/1，手动取消静音可抢占，自动静音在媒体卡标识）；相机多通道轨道/贝塞尔/弧线（`CameraTracks.kt`）。
- **B34（2.5.0）**：崩溃弹窗消费式一次性（启动取出即清，含 `lastLog`，清崩溃也清两者，崩溃头带版本）；编辑页光标/键盘/媒体层同步/视频透明首帧/长按/全屏居中/待用样式；画布只按当前文章+成员持久化、空白处按世界坐标新建文章；操作按钮恒实心不透明；文案统一「外观」；`Backup` v6 支持 `files/` 子目录并纳入 media/backnotes/ambient/skin_components/dyn_*/dynnote_*/video_*/audio_* 等；长按媒体卡去掉全屏项。
- **B41（2.6.4）**：外观/设置页新增设置项搜索栏：可搜索卡片浓度/字体/主题/深色子页入口等全部索引项；本页项滚到并高亮，子页项自动打开并滚动高亮关键词；新增 SettingsSearchIndex/SettingsSearchUi。\n- **B40（2.6.3）**：修首页壁纸设置图片后冻住 5-6 秒：CropActivity 保存/缩放/PNG 压缩移到后台线程并显示保存中，避免 UI 线程长时间阻塞；LookBar 预览解码限制 1200px；Settings.decode 加 LRU 位图缓存，页面切换复用。\n- **B39（2.6.2）**：修复封面视频取景：独立封面/卡片封面取景改用卡片真实比例(150/138)+圆角形状(HomeCardSpec/ShapePreviewLayout/ShapePaths)，新增笔记内部视频作为卡片封面的独立取景设置 noteCardVideoCrop（默认继承背景视频取景）；区分封面取景与笔记背景视频取景（全屏矩形）；首页快捷面板/外观卡片均可调整封面取景。\n- **B38（2.6.1）**：修长按卡片生成拖拽幽灵时调用 makeNoteBlock 替换全局 cardVideos 导致原卡片视频封面停止/消失；幽灵改为静态首帧且不动播放器；拖动结束/取消刷新卡片视频。\n- **B37（2.6.0）**：氛围音乐全局跨页面持续/切后台保留进度回来续播；文字弹性恢复（媒体移开/回原位不永久合并流，同区多流栈式排布）；图片缓存保活 + 圆角/圆形图片 BitmapShader；搜索框返回键退出搜索 + 导航栏 inset 修复；画布双指旋转 12° 门限、缩放 0.001–1024×、空白新建空草稿自动回收；VideoNormalizer 接入新编辑器（rot0 归一化、显式方向、静态/实时/全屏/画布首帧统一）；VideoCrop 恢复（笔记背景/独立封面/取景）；外观卡片重新设计（2×2 背景格/封面视频/视频取景/氛围音乐）；首页卡片长按松手快捷编辑（不必进笔记）；面板顶部夹角阴影去掉；CardFlip 过期测试修复。\n- **B36（2.5.2）**：修视频移动结束全 App 极端卡顿（`EditorVideoLayer.updateSoundIcon` 每次 sync 都 setImageResource → requestLayout→onLayout→sync 无限布局循环；改为状态 key 变化才更新）；长按媒体松手兜底：按够 300ms 即使计时器被卡顿延迟也打开媒体卡，不误触发全屏；放大媒体时自动右推/等比缩小右侧同排媒体（`MediaFit.squeezeRightNeighbors`，手势预览支持多媒体同时变化，和缩放同一次撤销；缩小不反向放大别人）。
- **B35（2.5.1）**：笔记内视频 44dp 隐形声音热区（默认右下，四角可选；图标可自定义/透明度 0；点热区只切声音不触发全屏）；全屏视频准备前先按真实比例算好居中尺寸防跳变；氛围音乐状态持久化+「每次打开自动播放」选项；插入媒体用 `MediaFit.fit` 避让已有媒体并等比缩小，否则下移；媒体拖动/缩放改成轻量预览（拖动中不重排全文，仅改 placement + overlay，结束时重排一次；拖视频隐藏静态帧防双影；`ShinianEditorView.begin/update/endMediaGesturePreview`）；首页声音图标位置可自由偏移（默认左上 15dp）；CI/Codespaces 构建链见 `docs/` 与 `/workspace/工作区信息/02-工具与构建.md`。

## 已知风险 / 还没做完
1. **B32 真机闪退是否完全解决待用户确认**：B31 的 `EditorVideoLayer.applyShape` TextureView background 崩溃已修（B32）；若 B32 仍崩需 logcat。
2. **旧编辑器尚未删**：主入口已切走，但旧 FlowEditActivity/View/Layout/FormatPanel 仍在仓库；删除前需做功能对照并真机回归。旧 `FlowEditActivity` 仍实现 `AiEditorHost`，保留无碍但最终删除。
3. **折叠富内容**：展开目前只恢复纯文本（旧折叠内富样式/媒体未完整恢复），不能正常折回（只能撤销）；旧 `FoldSpan` 富内容在迁移 payload 中保留，需实现展开/折叠完整。
4. **公式尺寸**：插入时宽度估算，KaTeX 真实位图回写宽度/基线未做；独立公式块级居中/换行不完善。
5. **AI 工具调用闭环**：目前应用内 AI 是聊天+插入回复；尚未把动作层做成模型工具调用（模型返回动作→执行/撤销），未传截图/选区/布局观察；`AiProviderConfig` 目前单配置，不是多 profile 列表；旧 AI `measure_text/newspaper_row` 等新宿主未全支持。本地 `/v1` 新编辑器已接，但完整渲染图/试排接口未做。
6. **无限画布**：媒体覆盖层尚未套文章块+相机总变换（目前视频层只在编辑页滚动容器内）；画布内直接编辑文章/变换后光标/触摸尚未实现（目前点击可编辑块跳编辑页）；LOD、首行定宽、镜头脚本播放/API 未接；`CameraTimeline` 只有纯计算核心。
7. **分页/翻页**：新页与小页号/边缘翻页已有，但旧笔记中的 `\f` 分页符迁移、段落/媒体自动跨页、翻页动画/魔法报纸视频层未做。
8. **媒体/音频**：视频方向 overlay 与 metadata 可能仍需真机调；全屏媒体手势已做但旋转/缩放边界/双击测试真机待验；音频条 UI 只是通用对象盒，无进度/波形；录音未移植旧所有行为；动态壁纸视频未做取景缩放（只有默认铺满）。
9. **特效与外观**：黑洞预览/吞噬、燃烧删除、文字浮现、翻页魔法报纸、面板壁纸、挤压动画、64主题卡片全覆盖、背面笔记、卡片翻转等未迁入；旧 `HoleFx/BurnFx` 仍只服务旧编辑器。
10. **多流边界**：自动回退下方流已做、空区合成流已做、媒体改尺寸/删除有重排，但多张媒体同排的挤压/重叠规则、媒体移动后文字流精确路由、段落跨流等仍需更多场景测试。
11. **数据安全验证**：v2 在备份/恢复/回收站/AI `/v1/notes` 摘要的兼容需跑全链路；旧迁移非显式媒体位置/嵌套折叠富内容有损；全量 `SmokeTest` 环境失败未隔离。
12. **性能**：2000字删除、大笔记、多视频、无限画布 LOD 未测未优化。
13. **旧代码清理**：待补功能后删除旧编辑器文件、旧 Manifest 条目、旧测试；保留 `RichText` 旧格式读取工具/span 数据类用于迁移和旧数据兼容。

## 下一步顺序
1. 真机验收 B32：打开旧笔记/测试报告笔记、视频/图片/公式/折叠/音频/录音/AI/动态壁纸/画布；继续修崩溃/交互。
2. 补折叠完整展开/收起、公式尺寸回写、多流多媒体边界；再跑核心测试。
3. 旧编辑器功能对照并清理：删除旧 `FlowEditActivity/FlowEditorView/FlowLayout/FlowRegionLayout/FlowFormatPanel/AndroidFlowMeasurer/FlowTextPainter` 及旧测试/Manifest 入口；保留迁移兼容工具。
4. 无限画布真终局：文章块/相机持久化已做，继续媒体覆盖层总变换、画布内编辑、LOD/首行定宽、镜头时间线播放/脚本 API。
5. 特效与旧外观缺口、AI 工具调用闭环、备份恢复/性能回归、最终 APK。

## 用户偏好与纪律
- 中文；称 AI「小鲸鱼」；用户提效果/需求，技术路线 AI 判断；禁用「铁律」。
- 不要擅自 push；不频繁构建 APK，批次收口；文档只放仓库 `docs/`（历史规则文档已清理过：旧 `AI对话日志.md / 拾念-需求与规则总表.md / Flow内核重构设计.md` 已删）。
- **子代理只能停止，不能删除**（删除只能用户操作）；子代理 ≤2 同时，优先复用旧会话，别通读全代码，只读关键资料/文件。工作区子代理说明在 `/workspace/工作区信息/05-子代理与消息总线.md`。
- 用户强调：老笔记原文绝不能丢；不维护新旧两套长期运行编辑器；不要过渡工程上堆功能；大修大改可以，纯自用无运营压力。
