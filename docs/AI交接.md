# 拾念 · AI 交接（当前状态 / 2026-12-29 B43）

> 仓库 `/workspace/Shinian`；B43 / 2.6.6，versionCode 207，已 push 到 `git@github.com:Sideroca/Shinian.git`（main），工作区干净。
> 最新 APK：`/workspace/拾念-B43.apk`；下载 `http://127.0.0.1:8787/拾念-B43.apk`（serve_dl_once 常驻）。
> 云端：GitHub Actions `.github/workflows/android.yml` 自动构建 debug APK（artifact `shinian-debug-apk`；4 核 Xeon 6975P-C/15GiB，缓存命中 Build ~14s）。Codespace `shinian-build-pvrvr99gpw5hrrqw`（4 核/15GiB，Debian bookworm + JDK17 + SDK35 + build-tools 34/35 + Gradle8.9 + sshd feature；`.devcontainer/` 在仓库）。用 `gh codespace ssh -c <name> -- 'cd /workspaces/Shinian && gradle :app:assembleDebug --console=plain'`；本机 `gradle` 慢（2–4 分钟），优先云端。AGP 默认要 build-tools 34.0.0，不能只装 35。
> **子代理/会话纪律**：AI 助手只可 `stop` 子代理，**禁止 rm/delete 子代理会话**，删除只能由用户操作；子代理 ≤2 同时，优先复用旧会话，不要通读全代码。消息总线规则见 `/workspace/工作区信息/05-子代理与消息总线.md`、`/workspace/rikkahub-子代理/README.md`。
> **未提交工作树（下一次批量编译）**：`HomeAudioLinkStyle.kt`、`AudioLinkOverlay.kt`、`LookActivity.kt`、`Settings.kt`、`SettingsSearchIndex.kt` 已改/新增但尚未编译/commit —— 内容：拖拽连线改笔直细线（默认 core 1.6dp，去曲线/粗光晕）、支持线宽/透明度/光晕/颜色 JSON 参数与导入图片做连线纹理、外观页新增「首页声音按钮连线」入口与搜索索引；规范已写入交互规则 §14.11（Press-Drag-Release Target Tether）。
> **用户偏好**：中文；称 AI「小鲸鱼」；禁用「铁律」；用户是唯一使用者，自用本地离线、无账号/云同步、不因 APK 体积削弱功能、三键导航；交互以点击位置最高优先；不要频繁打包（但需要发 APK 时用户会明确要）；老笔记原文绝不能丢；不维护新旧两套长期编辑器；不要在必然删除的旧分支堆功能；UI/按钮/图标/位置/音乐/主题尽量设置里自由改；不降分辨率/不降效果；不调用其他模型 API、不用本地小模型（可做纯静态工具）。

## 先读哪些文档 / 上下文压缩后先读什么
1. `docs/架构讨论纪要-终局.md`（含 §16 3D 场景/镜头/控件皮肤记录）：终局方向是“文章内容唯一 + 多文字流区域排版 + 固定空间媒体 + 统一坐标链 + 独立 3D 场景/投影/渲染层 + 独立镜头时间线”；旧 Flow 编辑器只是迁移过渡。
2. `docs/交互规则/拾念-交互规则总表.md`：现行交互规则（§14.7 氛围音乐生命周期、§14.8 文字弹性恢复、§14.9 1 楼/2 楼设想；还有搜索/封面取景/首页快捷面板等后续更新）。
3. `docs/待办需求清单-2026-12-28.md`：用户 43 条补充需求（基准 B30）+ 文末 2026-12-29 进展/新增清单。
4. `docs/主题与皮肤混搭设计.md`（§6 每控件图片/颜色覆盖目标）、`docs/终局与镜头系统.md`、`docs/AI助手接口约定.md`。
5. `/workspace/工作区信息/02-工具与构建.md`：本地/云构建实测、Codespaces/devcontainer 坑、下载/命令。

### 核心代码先看（防“两眼一抹黑”）
- `core/model/Article.kt`：Article / BlockId / ContentBlock(TextBlock/MediaBlock/PageBreakBlock) / MediaShape / MediaPlacement(x,y,w,h,shape,cornerRadius,rotationDeg) / TextStream(anchor, blockIds 只引用) / TextStyle / InlineObject / MediaBlock(rotationOffsetDeg, baseRotationDeg 等)。
- `core/layout/TextRegions.kt`：媒体矩形切左/中/右/下方整行区。
- `core/layout/ArticleLayout.kt` + `StreamLayoutEngine.kt` + `LayoutModels.kt`：单流独立排版、软越界/回退、多流临时落到同区域按顺序栈式排列（弹性恢复）、`PageLayoutResult.hitTest/resolveCaret/caretSlots`；满宽媒体强制 x=0。
- `core/edit/EditorSession.kt`：唯一可变会话；undo/redo、输入/删除/跨流跨媒体选区、插入媒体切流、MediaFit、内联对象/折叠、媒体拖动事务、`rebalanceStreamsForMedia`（现在不再合并/改写锚点，保留原始流以便媒体回来恢复原位）、`normalizeAfterMediaRemoved`、pendingStyle。
- `core/edit/TextStyleOps.kt`、`SelectionMath.kt`；`core/action/EditorAction.kt`；`core/data/ArticleCodec.kt`（v2）、`LegacyRichTextMigration.kt`、`ArticlePlainText.kt`；`core/space/SpaceMath.kt`（2D 仿射+逆变换）、`CameraTracks.kt`（多通道/贝塞尔/弧线）、`CameraTimeline.kt`；`core/scene/Scene.kt`（2D SceneArticleBlock / ZoomEditPolicy）、`PinchGestureMath.kt`（双指旋转 12° 门限）。
- Android 入口：`editor/FinalEditActivity.kt`（100KB+ 协调器，仍需拆）、`editor/ShinianEditorView.kt`、`EditorPageRenderer.kt`、`EditorVideoLayer.kt`、`EditorGifLayer.kt`、`EditorMediaCache.kt`、`VideoMediaNormalizer.kt`、`MediaFullscreenDialog.kt`、`editor/panel/EditorToolPanel.kt`（旧 FlowFormatPanel 样式的 4×5 分页抽屉，重写后已回退到该样式）、`editor/panel/EditorPanelController.kt`、`editor/panel/EditorPanelSpec.kt`、`editor/ui/{EditorUiKit,SkinStore}.kt`、`editor/audio/AmbientAudio.kt`、`editor/scene/{FinalSceneActivity,SceneCanvasView,SceneStore}.kt`。
- 根层：`MainActivity.kt`（4500+ 行首页自由画布/卡片/视频/壁纸/黑洞/搜索/卡片长按快捷面板）、`Settings.kt`、`Themes.kt`、`Backup.kt`、`BackNoteStore.kt`、`ThemeMixActivity.kt`、`LookActivity.kt`、`LookBar.kt`、`VideoCropActivity.kt`、`ShapePreviewLayout.kt`/`ShapePaths.kt`、`HomeCardSpec.kt`、`SettingsSearchIndex.kt`/`SettingsSearchUi.kt`、`CropActivity.kt`。

## 当前已完成（B37–B41，以及之前的 B33–B36）
- **B33–B36**：64 套主题 11 色槽/SkinStore/ThemeMix；背面笔记独立 Article（BackNoteStore）；氛围音乐（笔记/首页）；GIF 正文/壁纸/全屏；首页单击壁纸滑条+声音按钮（A4/m2/m3/自定义动图/灰叉静音/停留时间任意）；视频同时播放/有声上限；相机多通道核心；崩溃日志消费式弹窗/备份 v6；视频 44dp 声音热区/全屏视频预居中/媒体卡去掉全屏；插入媒体 MediaFit 避让+等比缩小；媒体拖动/缩放轻量预览；首页声音图标自由偏移；B36 修视频移动后 `EditorVideoLayer.updateSoundIcon` 无限 requestLayout 卡死的循环，长按媒体松手兜底开卡，放大媒体自动挤右/等比缩小右侧同排媒体（MediaFit.squeezeRightNeighbors、多媒体轻量预览）。
- **B37（2.6.0）**：氛围音乐全局 `AmbientAudioController` 跨页面持续、切后台保留进度回来续播；文字弹性恢复（`EditorSession.rebalanceStreamsForMedia` 不再合并/改锚点，ArticleLayout 同区多流栈式排列，媒体回来恢复原区域）；图片缓存保活（至少 4 张，不再每次重绘解码大图）+ 圆角/圆形图片 BitmapShader；搜索 `SearchEditText` 键盘弹起返回键直接退出搜索 + `maxOf(ime,nav)` inset 修复；画布双指旋转 12° 门限、缩放 0.001–1024×、空白新建空草稿返回自动清理（cleanupEmptyDraftIfNeeded）；`VideoMediaNormalizer` 接旧 `VideoNormalizer`（rot0 归一化、baseRotationDeg 显式方向，静态首帧/实时层/全屏/画布首帧/旧媒体尺寸统一）；封面视频和视频取景恢复；外观卡片重新设计（2×2 背景格、封面视频、封面取景、背景视频取景、氛围音乐）；首页卡片长按原地松手弹出快捷卡片编辑（长按拖动仍是移动）；面板顶部夹角阴影去掉；CardFlip 过期测试修复。
- **B38（2.6.1）**：修复首页卡片长按/拖动后视频封面停播、切后台回来封面消失——根因 `beginDragNote` 调 `makeNoteBlock` 生成幽灵时替换全局 `cardVideos[noteId]` 并释放原视频会话；幽灵改为 `registerVideo=false` 仅静态首帧缓存，不碰播放器；拖动结束/取消 `refreshCardVideos()`。
- **B39（2.6.2）**：修复封面视频取景框是竖屏长条/矩形的问题：新增 `HomeCardSpec`（150×138 / 圆角 12dp / roundrect），`VideoCropActivity` 支持 `shape`/`radiusDp`，`ShapePreviewLayout` 按卡片真实形状裁切框；独立封面/内部视频封面取景用卡片比例形状，笔记背景视频取景用屏幕矩形；新增 `Settings.noteCardVideoCropX/Y/Z`（内部视频作卡片封面的独立取景，默认回退 noteDynCrop）；首页快捷面板/外观卡片都可调封面取景；`HomeCardSpec` 是当前卡片形状唯一规格（未来自定义卡片形状改这里/调用方传入）。
- **B40（2.6.3）**：修首页设置图片背景后卡死 5–6 秒：`CropActivity.confirm` 的缩放/PNG 压缩移到后台线程（显示“保存中…”+禁用完成按钮，完成后主线程 setResult/finish），`LookBar` 预览解码限制 1200px，`Settings.decode` 加 2 项 LRU 位图缓存（按 path/maxDim/length/mtime key），避免 UI 线程长时间阻塞。
- **B43（2.6.6）**：巨大批次：搜索拼音/首字母；面板去纸底按钮/清理卡片含富文本清除格式/按钮拖拽排序解除父拦截+挤压动画；笔刷参数卡片当前值+持久化默认值；AI聊天卡片重做(气泡/复制/插入到笔记/模型副标题)；AI厂商选择页气泡卡片+搜索+模型候选芯片+配置页重做；DeepSeek等厂商模型信息按2026-12更新；视频音频图标1.2s自动隐藏可调；选中媒体可直接续拖；虚拟光标右侧空白退格删左/上媒体；弹窗卡片全屏居中不被键盘顶到顶；媒体手势实时文字重排(33ms节流)+StreamHome弹性恢复持久化；折叠富文本/行内对象完整展开、公式真实位图尺寸回写、音频条进度；旧EditActivity/FlowEditActivity/FlowEditorView/FlowFormatPanel及旧Manifest/旧测试删除；新测试MigrationGapsTest。\n- **B42（2.6.5）**：修首页氛围音乐控制无反应（LookActivity 对话框选音频后刷新/按钮文案/启用状态/音量即时应用；移除/暂停真正停止 AmbientAudioController；MainActivity refreshHomeAmbient 移除后 stopIfPath）；右下角声音按钮改 Activity 级触摸直管（不再被画布代理吞事件），无氛围音乐也可控制卡片封面视频声音；新增按住并拖到卡片：银白连线（AudioLinkOverlay）+目标卡片描边+触感，松手切换该卡片封面音频，无氛围时按钮点击仍可一键静音/恢复。\n- **B41（2.6.4）**：`LookActivity`（首页“外观”/设置页）标题栏下新增设置搜索栏；`SettingsSearchIndex` 索引主页面全部条目+子页面重点项（卡片浓度、卡片翻转、光标、音效、黑洞、视频声音热区、同时播放/有声上限、首页声音图标、底栏位置、行距/媒体距离、主题/色槽/按钮图片、文件夹形状、备份/回收站/日志、实验室等），支持子串包含匹配、空格分词（多词 AND）、英文不区分大小写；本页结果点击收起搜索滚动+高亮（如“卡片浓度”定位到 LookBar 滑杆），子页结果打开对应 Activity 并通过 `settings_search_query` 在 `App` 生命周期回调里自动滚动高亮；尚未支持拼音/错字纠错。
- **代码体检工具**：`tools/metrics.py`（行数/最大文件/包依赖/fan-in-out/循环依赖/公共 API/提交改动面）、`tools/code_map.py`（文件卡片/反向依赖/--impact 传递影响/--json）；当前约 61,500 主 Kotlin 行、6,232 测试行、3,490 XML；旧编辑器相关文件仍有约 1.6 万行。
- **全量单测**：251 tests，除 4 个 `SmokeTest` Robolectric SQLite 环境失败（Illegal connection pointer，非业务）外通过；`CardFlipViewTest` 过期断言已修复。

## 当前已知风险 / 未完成
1. **旧编辑器未删**：`FlowEditActivity / FlowEditorView / FlowLayout / FlowRegionLayout / FlowFormatPanel / EditActivity` 等仍留仓；主入口都已到 `FinalEditActivity`，但在功能对照/真机回归前别删；不要再往旧分支加功能。
2. **首页与无限画布仍是两套临时画布**：`MainActivity` 是 View 画布（4500+ 行，自由拖卡/分页/翻转/黑洞/视频/壁纸/搜索），`FinalSceneActivity/SceneCanvasView` 是 2D 初版无限画布（`SceneStore` 写死 `final_scene.json`，只服务它）；`core/scene` 的 `SceneArticleBlock` 只有 2D 变换，无 3D/四元数/pitch-yaw 投影；镜头只有 `CameraTimeline/CameraTracks` 数学核心，无播放器/时间线 UI/脚本 JSON/API/目标绑定。计划向统一 3D 场景/相机层收敛。
3. **∞ 盒子阵列（莱茵生命复刻）**：B站检索会话已交 `/workspace/∞盒子阵列/infinity_slots.json`（142 槽 pos/quat/normal/tangent/phase/size/scale/spin，x −420..412 y −185..158 z ±107，自转 −36°/s）、复算脚本、预览图/Three.js 预览；**未接入主仓**，等统一场景/相机接口与用户确认；模型/建模不由当前 AI 负责（至少近期）。RhineLabUI 参考与调研在 `/workspace/_莱茵生命复刻调研/`。
4. **3D/灯光/材质/反射/粒子/墨滴**：全部未开始（0%）。架构 §16 记录方向：独立 GLES/Vulkan 或 WebView Three.js 渲染层、文章纹理化、坐标链、灯光材质/阴影/反射/粒子后续分期；`/workspace/EffectPipe`（只看了文件名）有 EGL/GL 引擎/EffectManifest/EffectRegistry/EffectAsset 与 ring_light/bar_light/softbox/gobo_light/beam_light/window_light/neon_lines/aura_glow/holo_foil/card_led_edge/character_lights/halo_wave/texture/material_relief 等模板可参考。
5. **1 楼 / 2 楼上下间距**：未做，仅记录在交互规则 §14.9；等 3D 场景层增加 layer/elevation/z + 阴影/视差/命中优先。
6. **形状系统**：仍只有 `MediaShape` RECT/ROUND/CIRCLE（媒体卡循环切换）；用户要求 7–10 常见形状（矩形/圆角矩形/圆/椭圆/三角/梯形/菱形/五边形/六边形等）+统一弧角调节，未做。
7. **标点/字符间距**：标点前后左右间距、上下偏移、行首禁则/句号视觉回上一行、单个标点实例调位置、字母/文字字距/上下左右偏移/行内偏移、光标命中映射均未做（见待办清单）。
8. **控件/皮肤**：`SkinStore/ThemeMixActivity` 仅覆盖 11 语义色槽 + `editor.tool.*` 28 个底部工具按钮图片；没有 `UiControlRegistry`/全 App 控件清单/统计；设置页目前是旧式长列表/瀑布流，需未来重构并让每个按钮/位置可按控件单独设图片/颜色/状态；不紧急。
9. **其他功能缺口**：折叠展开目前只恢复纯文本不能正常折回；公式尺寸/块级居中不完善；AI 工具调用闭环/多 profile/截图观察未做；分页 `\f` 迁移/翻页动画/魔法报纸视频层未做；音频条 UI/录音旧行为/动态壁纸取景不全；燃烧/黑洞特效只旧编辑器；多流多媒边界更多真机验证；2000 字删除/大笔记/多视频性能未测；备份恢复全链路未回归；旧编辑器清理待做。
10. **刚改动的风险点**：`VideoMediaNormalizer` 已接入新编辑器但带旋转 metadata 的手机视频仍需真机验证（MediaPlayer 输出方向/视频层矩阵/全屏 `vv.rotation`）；封面取景 `HomeCardSpec` 目前是固定 150×138 圆角 12dp，若以后卡片支持自定义形状需同步更新调用方；设置搜索索引是静态列表，新增设置项要补进 `SettingsSearchIndex`（子页高亮依赖文字包含匹配，改文案可能失效）；`CropActivity` 后台保存线程期间用户旋转/退出需验证；长按卡片原地松手=快捷面板、拖动=移动（用户已接受此设计）。
11. **测试环境**：全量 `SmokeTest` 在当前 Robolectric/SQLite 环境有 4 个 `Illegal connection pointer` 环境失败，非业务断言；本地构建慢，Codespace/ Actions 优先。

## 下一步建议顺序
1. **用户正在真机测试 B41**：先收集/修 B37–B41 的回归（特别是视频方向/视频背景、卡片封面取景、首页壁纸、搜索栏、氛围音乐、画布缩放/空草稿、设置搜索）。
2. **结构收口（不扩功能）**：抽取首页 `MainActivity.showHomeCardMenu` 与 `FinalEditActivity.showWallpaperMenu` 重复的外观/封面/取景 UI 为共享控制器/面板；避免继续膨胀 `FinalEditActivity`；清理临时重复设置入口。
3. **统一场景/镜头接口**：把 `core/space` 升级到 3D 变换/投影（保留现有 2D 接口），首页/无限画布共享 Scene/Camera/Transform 抽象；接 `CameraTimeline/CameraTracks` 播放器/脚本 API/AI `/v1/camera/*`；之后再把 ∞ 盒子数据接入统一场景层。
4. **控件清单**：实现 `UiControlRegistry`（稳定 ID/页面/样式来源/状态）+ 设置页重构（等用户优先级）；同时按用户需要补拼音搜索/模糊纠错搜索。
5. **形状系统 → 标点/字符间距**：按 docs 需求实现（注意原文不改、渲染/命中统一走 `TextStyle`/布局）。
6. **旧编辑器删除**：功能对照+真机回归后删除旧 Flow/EditActivity/Manifest/旧测试，保留迁移工具与旧 RichText 读取；`tools/metrics.py`/`code_map.py` 用于验收代码规模/影响面。
7. **3D 渲染预研**：参考 EffectPipe 文件名/结构（先读 `MODULES.md/API.md` 再决定是否复用）与 RhineLabUI 思路；先做隔离原型（GLSurfaceView 或 WebView Three.js），不碰正文编辑器；灯光/材质/反射/GPU 粒子分阶段做。

## 工具/环境速查
- 构建：`cd /workspace/Shinian && LOG=/tmp/x.log TIMEOUT=580 bash tools/check.sh /workspace/.tools/gradle-8.9/bin/gradle :app:assembleDebug --console=plain`（本地慢；优先 Codespace/Actions）。
- Codespace：`export GH_TOKEN=$(cat /workspace/.keys/github_token); GH=/workspace/.tools/ghcli/bin/gh; $GH codespace ssh -c shinian-build-pvrvr99gpw5hrrqw -- 'cd /workspaces/Shinian && git pull -q && gradle :app:assembleDebug --console=plain'`；APK 用 base64 pipe 转回；下载服务 `python3 serve_dl_once.py 8787 ...`（进程常驻），链接 `http://127.0.0.1:8787/拾念-Bxx.apk`。推送用 `/workspace/.keys/shinian_deploy` deploy key；token 在 `/workspace/.keys/github_token`（勿写入文档/回复）。
- 代码体检：`python3 tools/metrics.py`、`python3 tools/code_map.py [--file ...|--impact ...|--json]`。
- 消息总线：`/workspace/rikkahub-子代理/rikka_bus.py send <conversation-id> "..."`；不要删除会话；B站检索会话 id `8dbac89a-78da-4a05-b048-b0c77c7effff`。
- 代码规模（2026-12-29）：主 Kotlin 165 文件 61,500 行；测试 54 文件 6,232 行；res XML 3,490 行；旧编辑器相关仍约 16,000+ 行。
