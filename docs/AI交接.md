# 拾念 · AI 交接（当前状态 / 2026-12-29 B51）

> 仓库 `/workspace/Shinian`；**B51 / 2.6.14，versionCode 216**；HEAD `c89aa8f`+B51，已 push `git@github.com:Sideroca/Shinian.git`（main）。
> 最新 APK：`/workspace/拾念-B51.apk`；下载 `http://127.0.0.1:8787/拾念-B51.apk`。
> 云端构建：Codespace `shinian-build-pvrvr99gpw5hrrqw`（4核/15GiB，JDK17，SDK35，build-tools 34/35，Gradle8.9，sshd）；大 patch 用 `gh codespace ssh ... -- 'cat > /tmp/patch.gz' < patch.gz`（stdin，避免 Argument list too long），然后 `gunzip` + `git apply`。GitHub Actions `.github/workflows/android.yml` 也会构建 debug APK。
> 子代理/会话纪律：AI 只可 `stop`，**禁止 rm/delete 子代理会话**；子代理 ≤2 同时，优先复用旧会话；不要通读全代码。消息总线 `/workspace/rikkahub-子代理/rikka_bus.py`。
> 用户偏好：中文；称 AI「小鲸鱼」；禁用「铁律」；纯本地离线、无账号/云同步、不因体积削弱功能、三键导航；交互点击位置优先；老笔记原文绝不能丢；不维护双编辑器；UI/按钮/图标/位置/音乐/主题尽量设置里改；不降分辨率不降效果；不调用其他模型 API、不用本地小模型（只做纯静态工具）。

## 先读什么（防上下文压缩后迷路）
1. `docs/架构讨论纪要-终局.md`（§16 3D 场景/镜头/∞ 盒子/控件皮肤）：文章内容唯一；多文字流区域排版；媒体固定空间对象；统一坐标链；3D 独立场景/投影/渲染层；镜头独立时间线。
2. `docs/交互规则/拾念-交互规则总表.md`：现行交互规则（§14.7 氛围音乐、§14.8 文字弹性恢复、§14.9 1/2 楼、§14.10 封面取景/设置搜索、§14.11 Press-Drag-Release Target Tether）。
3. `docs/待办需求清单-2026-12-28.md`：原 43 条 + 2026-12-29 进展。
4. `docs/主题与皮肤混搭设计.md`（§6 控件级皮肤目标）、`docs/终局与镜头系统.md`、`docs/AI助手接口约定.md`。
5. `/workspace/工作区信息/02-工具与构建.md`、`13-图片中转站.md`（图片任务）；B站检索 AI 会话 `8dbac89a-78da-4a05-b048-b0c77c7effff` 负责 RhineLab 调研/∞ 数据，已收到主助手的接口边界（先做独立 P1/P2 原型，不碰 MainActivity/core）。
6. 代码体检：`tools/metrics.py`、`tools/code_map.py --file/--impact/--json`（纯本地无模型 API）。

## 当前架构与关键文件
- `core/model/Article.kt`：Article / BlockId / TextBlock(TextSpan、InlineObject) / MediaBlock / MediaPlacement / TextStream(anchor、blockIds、**home: StreamHome?**) / TextStyle。
- `core/layout/`：`TextRegions.kt`（媒体切区域）；`ArticleLayout.kt`（按流排版、同区多流栈式不重叠、**home 未遮挡时优先回原区域**）；`StreamLayoutEngine.kt`；`LayoutModels.kt`（hitTest/resolveCaret/虚拟光标）。
- `core/edit/EditorSession.kt`：唯一可变会话；undo/redo；输入/删除/跨流跨媒体选区；媒体插入/MediaFit/拖动事务；**deleteBackward 虚拟光标删左/上相邻媒体**；**foldSelection/expandFold 富文本快照**；`resizeInlineObject`（公式尺寸回写）；`layout()` 首次给流记录 `home` 并设 `lastPage`。
- `core/data/ArticleCodec.kt`：v2 JSON，含 `StreamHome` 字段（homeX0/X1/Y0/Y1）；`LegacyRichTextMigration.kt` 旧 RichText → v2，保留旧数据原文；`ArticlePlainText.kt`。
- `core/space/`：2D `SpaceMath`、`CameraTracks`、`CameraTimeline`（无 3D/播放器/API）；`core/scene/Scene.kt`（2D 场景块/ZoomEditPolicy）。
- `core/ai/`：`ProviderPresets.kt`（2026-12 从 RikkaHub `models_dev.json` + DeepSeek 官方价格页对齐；DeepSeek 当前 `deepseek-flash`=V4.1-Flash-1214、`deepseek-v4-pro`=V4-Pro-0813；不含中转站）、`AiRequestBuilder/StreamParser/HttpClient`。
- 新编辑器：`editor/FinalEditActivity.kt`（100KB+ 协调器，仍需拆）、`ShinianEditorView.kt`（触摸/IME/实时重排预览/文字浮现）、`EditorPageRenderer.kt`（文字/媒体/折叠/公式/**音频条进度**）、`EditorVideoLayer.kt`（实时视频；声音图标**默认 1.2s 自动隐藏**、可设置 0=常驻）、`EditorMediaCache.kt`、`VideoMediaNormalizer.kt`、`MediaFullscreenDialog.kt`、`editor/panel/EditorToolPanel.kt`（旧 FlowFormatPanel 4×5 抽屉、拖拽排序、挤压动画、居中主题色把手）、`EditorPanelController.kt`（各按钮滑块**当前值+默认值**、持久化默认参数）、`EditorPanelSpec.kt`（已去纸底按钮、已去单独清格式按钮；清理卡片含富文本清除格式）、`editor/ui/EditorUiKit.kt`（`showCard` **全屏居中、不受键盘顶起影响**）、`SkinStore.kt`。
- `editor/ai/AiChatDialog.kt`（主题气泡聊天：流式/复制/**插入到笔记**/停止）、`AiProviderSettingsDialog.kt`（气泡式厂商选择页+搜索+模型/思考候选芯片+重做配置表单）、`AiSettingsStore.kt`。
- `editor/scene/`：`FinalSceneActivity/SceneCanvasView/SceneStore`（2D 无限画布初版，`final_scene.json`）。
- 首页：`MainActivity.kt`（自由画布 View、分页、卡片翻转、视频、黑洞、搜索、快捷卡片面板、Activity 级声音按钮 + 拖到卡片的银白连线 `AudioLinkOverlay.kt`/`HomeAudioLinkStyle.kt`）；`LookActivity.kt`（外观页：壁纸/氛围音乐/声音连线参数/设置搜索）；`SettingsSearchIndex.kt`（支持中文子串/多词/英文大小写/**拼音+首字母**）；`Settings.kt`（含 `tool_default_*`、`noteCardVideoCrop`/`noteGifCrop`、`homeAudioLink*`、`videoSoundIconShowMs` 等）；`CropActivity/VideoCropActivity`（图片/视频/动态图取景）；`HomeCardSpec.kt`（卡片150×138圆角12dp）。
- 自定义模式：`UiEditHost/UiEditBall/ScopeEditSession/UiEdit.kt`（长按首页标题召唤球；点球弹卡片：开始编辑/隐藏工具条/删除球；返回键不关球；跨页跟随；长按球也打开卡片）。
- 旧代码：已删除 `EditActivity.kt`、`FlowEditActivity.kt`、`FlowEditorView.kt`、`FlowFormatPanel.kt` 及对应测试、Manifest 旧入口；仍保留 `RichText`/旧 Span/`LegacyRichTextMigration` 兼容（旧数据迁移必需），以及 `FlowLayout/FlowRegionLayout/FlowTextPainter/InfiniteCanvas*` 等无限画布实验 2D 旧实现（仍在用）。
- 构建/测试：B43 在 Codespace `:app:assembleDebug` 成功；核心/editor 单测（含 `MigrationGapsTest`、`MediaStreamRebalanceTest`、`PinchGestureTest`、`VideoMatrixRotatedTest`）通过；全量 `SmokeTest` 仍有 Robolectric SQLite 环境失败（非业务）。

## 最近已完成（B37–B44 要点）
- B51：插入图片/视频/GIF/AI 媒体后光标自动移到媒体右边（右侧区域/右缘窄缝 caretOnly 槽）；M14 黑洞视频隔离原型（原视频 `assets/bh/bh_m14.mp4`，`HoleVideoView` GLES OES 循环 + 逐像素动态亮度抠黑底 + 中心黑核不透明，外观页入口「🧪 M14 黑洞视频皮肤原型」，暂不接首页 HoleView）。
- B50（复杂迁移大收口）：旧笔记 `\u000C`（`\f`）分页迁移→`PageBreakBlock`/分页流；AI 多配置 profile（新建/切换/删除/兼容旧单配置）、选区文本观察、📷 完整画面截图（等比缩到最长边≤1280，不裁切）、多轮工具调用闭环（insert_text/set_title/invoke_tool/measure_text/newspaper_row）、`measure_text`、`newspaper_row` 左右交替布版（自动缩字号/nextRowY）；翻页改用 `MagicPaperView`+`LiveMediaSpec` 实时视频/GIF 随卷页网格弯曲；文字段落自动跨页（`EditorSession.splitOverflowToNextPage` 拆块/保留样式/PageBreakBlock/光标跟随）+ 图片视频超页自动新页；面板壁纸（外观页选图+`CropActivity` 手动截取、`PanelWallDrawable`、备份/搜索）；选区「燃烧」「吞噬」删除（`BurnOverlayView`/`HoleEatView`，复用 BurnFx/HoleFx 与自定义贴图设置）+ 媒体卡片燃烧/吞噬删除；面板选中按钮使用同构 `bg_btn_line_on` 并保留 padding，选中不改变按钮大小/气泡几何。
- B49：设置页背景修复（系统状态/导航栏改纯主题纸色不再漏首页壁纸；新增「设置页背景」勾选项：跟随首页壁纸 / 设置页自定义壁纸，互斥，`settings_wall.jpg` 入备份与搜索）；最右边媒体窄缝/右内边距光标（`TextRegions` 尾部窄缝/零宽槽 `caretOnly`，不抢已有真实流分配，输入后靠 StreamHome 保持）；∞ 原型 orbit 方向修正 + 多指缩放抬指 reanchor 防角度跳；面板按钮拖拽松手不弹参数卡（`dragMoved`，仅原地长按松手弹卡）。
- B48：合入 B站检索的 →∞ 盒子阵列 P2 隔离原型（`shinian/infinity/` 4 文件 + assets/infinity 3.3MB，GLES3/142槽/17材质 Instanced/LOD/HUD），外观页底部加入口「🧪 ∞ 盒子阵列 · 莱茵档案盒原型」，manifest 注册非 launcher Activity；未接 MainActivity/core，未动现有首页。
- B47：修正键盘/光标/操作栏规则——点击后光标立刻出现；底部操作栏平时**完全隐藏**，只有光标已出现且键盘也出现（且无文字选区）时才显示；只有光标没有键盘时不显示；键盘收起隐藏。点击区域空白处光标→区域最后一行文字末尾（无文字→区域第1行最左）；笔记背景视频默认带声音循环；`ArticleLayoutTest/EditorSessionTest/EmptyRegionStreamTest` 更新，`MigrationGapsTest` 改 Robolectric 跑通。
- B44→B45：修“在文字右边插入视频/图片却跑到下一行偏下”——`ShinianEditorView.mediaInsertionPlacement` 返回位置+尺寸：光标在文字块末尾且右侧有最小空间时，媒体放到光标右侧并与当前行顶部对齐；右侧空间不够就**按原宽高比先缩小新媒体**到刚好放进右侧剩余空间（交互规则 §5「新来的先缩小适应剩余空位，原有媒体不动」），不再直接掉到下一行；只有右侧连最小宽度(10dp)都放不下或光标在文字中间时才回退当前行下方；空笔记居中。图片/GIF/视频/AI 插入统一使用。
- B37：氛围音乐全局 `AmbientAudioController` 跨页/切后台保留进度；文字弹性恢复；图片缓存+BitmapShader；搜索返回键+导航栏 inset；画布旋转 12° 门限/缩放 0.001–1024×/空草稿回收；VideoNormalizer 接入新编辑器（rot0/显式方向）；外观卡片改版；首页长按松手快捷卡片面板；面板顶部夹角阴影去掉。
- B38：修首页卡片长按/拖动视频封面停播、切后台封面消失（拖拽幽灵不抢 `cardVideos`）。
- B39：封面视频/卡片取景按卡片比例形状；区分独立封面/内部视频封面/笔记背景取景；`noteCardVideoCrop`。
- B40：修首页壁纸图片保存卡死 5–6s（CropActivity 后台压缩、LookBar 预览 1200、decode LRU）。
- B41：外观/设置页搜索栏（子串/多词/子页高亮）。
- B42：氛围音乐对话框按钮无反应修复；右下声音按钮 Activity 直管触摸；多卡片可同时出声（VideoPlayback `audibleOwners`）、连线不控制氛围音乐；`AudioLinkOverlay` 按住拖到卡片切换封面音频，目标描边+触感。
- B43：搜索拼音/首字母；面板清理/去纸底/按钮拖拽；参数卡片默认值持久化；AI 聊天/厂商页重做与模型更新；视频声音图标 1.2s 自动隐藏；选中媒体续拖；虚拟光标退格删媒体；卡片全屏居中；媒体手势 33ms 实时重排 + StreamHome 弹性恢复；折叠富文本展开、公式真实尺寸、音频条进度；旧编辑器主类删除。

## 已知缺口 / 未完成（截至 B43）
1. **旧特效未迁移**：燃烧删除、黑洞吞噬预览、面板壁纸、魔法报纸等仍是旧实现/未接进 `FinalEditActivity`；`HoleFx/BurnFx` 仍在根包但新编辑器未接。
2. **旧折叠内嵌媒体**：旧 RichText 折叠 JSON 里的图片/视频在新模型是块级对象，目前展开保留路径占位 `media_fold`，不会丢数据但未恢复为真正媒体块；新折叠内行内对象（公式/跳转/音频）完整恢复。
3. 音频条只有进度条，无复杂波形；旧录音行为边界未全量回归；媒体旋转/多流多媒体边界仍需更多真机测试。
4. **用户明确暂缓**：AI 工具调用闭环、截图/选区观察、多配置 profile、AI measure/newspaper；分页 `\f` 迁移、段落/媒体自动跨页、翻页动画、魔法报纸视频层。
5. **∞ 盒子阵列**：P0 数据在 `/workspace/∞盒子阵列/infinity_slots.json`（142 槽）；代码尚未接。已和 B站 AI 对齐：主助手先定 A1/A2（core/space 3D + InfinitySlot/SceneObject3D），B站先做不碰首页的独立 GLSurfaceView 原型（假数据142盒/17材质 Instanced/帧率），不得改 MainActivity/FinalEditActivity/FinalSceneActivity。
6. **架构收敛**：首页仍 `MainActivity` View 画布、无限画布 `FinalSceneActivity/SceneCanvasView` 2D 初版，两套临时场景；没有 3D/投影/GL 渲染层、灯光/材质/反射/GPU 粒子/房间；1 楼/2 楼未做；控件级皮肤 `UiControlRegistry` 与设置页重构未做；形状系统/标点字距未做。
7. **旧清理**：`NoteEditText/Cursors/MagicPaperView/InfiniteCanvas*` 等旧文件仍在，待后续按依赖清理；`MainActivity/FinalEditActivity` 仍偏大，需抽共享外观/卡片控制器。
8. **真机验证**：B43 刚打包，用户尚未全面验收；重点测实时文字重排/弹性恢复、折叠/公式/音频条、虚拟光标删媒体、面板默认值/拖拽、AI 页面、弹窗居中、键盘贴底栏、GIF 取景、自定义模式球、多路音频。

## 下一步建议
1. 先让用户真机测试 B43，收集/修回归；不要继续堆未验证功能。
2. 补旧特效（燃烧删除/黑洞预览/面板壁纸/魔法报纸）或明确再排期；补折叠内嵌媒体；补媒体边界/多流测试。
3. 统一场景/镜头内核：`core/space` 3D（保留 2D 接口）、`InfinitySlot/SceneObject3D`、最小 `SceneRenderer` 契约；与 B站 AI 对接 P1/P2；再决定首页 ∞ 层接入（当前页独占、独立层、不碰 `dataSig/hx/hy/fx/fy`）。
4. 架构瘦身：抽 `MainActivity`/`FinalEditActivity` 共享卡片外观/封面/取景控制器；清理旧残留；`tools/metrics.py`/`code_map.py` 验收；最终统一 3D 场景/灯光/粒子/房间。
