# 拾念 · AI 交接（当前状态 / 2026-12-30 B103）

> 仓库 `/workspace/Shinian`；**B103 / 2.6.66，versionCode 268**；HEAD `f77f056`（main，已 push `git@github.com:Sideroca/Shinian.git`），工作区 clean。
> 最新 APK：`/workspace/拾念-B103.apk`（27,689,673 bytes；versionCode 268 / 2.6.66-B103）。
> B103：UiShapeStyle 增加 imagePath/imageFit（静态/动态GIF WebP 背景图），Styled 与已有控件共享 UiShapeStyleApplier；guide/测试。
> **未构建提交**（B103 之后，待第一阶段收口统一构建）：`09be22c` Main/Folder/Trash/Log 弹窗接入；`a7d530e` catalog packSchema/guide 审计；`7216e1d` ThemePack 导出自动收集当前壁纸/音频。当前 HEAD 以上述未构建提交为准。
> B74：通用动效/转场地基：`UiMotionSpec/UiTransitionSpec/UiEasing`（PageSpec enterMotion/transition+校验）；`UiMotionPlayer` Android 2D 播放器（fade/slide/scale/rotate/spring）接入 PageSpec 渲染器、设置页、实验室、自定义主题、首页打开动画；Lab/CustomHome 接 controlTag/discover/applyPage/UiHitOverlay；Look overlay 接真实 pageActions；测试扩展。
> B71：`UiThemeTokens` 解耦渲染器（去除 R/Themes 依赖）；LabActivity/UiCustomHomeActivity 迁 PageSpec；bounds 批量写文件优化；UiHitOverlay 增加视图 scale/rotation 逆变换。
> B70：B69 PageSpec 底座（UiRenderBackend+UiSceneBackend/新节点/校验器/结构编辑器/字体滑块/搜索 reveal）+ Repeat 的宿主数据绑定入口 `repeatCountProvider`。
> **固定更新链接（本机回环，不耗流量）**：`/workspace/update/拾念.apk` 永远放最新 APK；浏览器打开
> `http://127.0.0.1:8080/api/files/path/workspaces/de8485b0-f657-4e9e-b328-31ef7816cddc/files/update/拾念.apk`
> （RikkaHub 8080 的 `/api/files/path/...`，不受 20MiB 上传限制；前提是 8080 Web 服务开启、工作区 uuid 不变）。
> 构建：优先 GitHub Codespace `shinian-build-pvrvr99gpw5hrrqw`（本机 proot 慢 1.5–4min，只兜底）。
> `export GH_TOKEN=$(cat /workspace/.keys/github_token); GH=/workspace/.tools/ghcli/bin/gh;`
> `$GH codespace ssh -c shinian-build-pvrvr99gpw5hrrqw -- 'cd /workspaces/Shinian && git pull -q && gradle :app:testDebugUnitTest --tests "com.sideroca.shinian.core.*" :app:assembleDebug --console=plain'`
> APK 取回：`$GH codespace ssh -c ... -- 'base64 -w0 /workspaces/Shinian/app/build/outputs/apk/debug/app-debug.apk' | base64 -d > /workspace/拾念-Bxx.apk`
> 推送：`GIT_SSH_COMMAND="ssh -i /workspace/.keys/shinian_deploy -o IdentitiesOnly=yes -o StrictHostKeyChecking=no -o UserKnownHostsFile=/tmp/known_hosts_shinian" git push git@github.com:Sideroca/Shinian.git main`
> 子代理纪律：只可 `stop`，禁止删除子代理会话；同时 ≤2；当前无运行中子代理。

## 用户偏好 / 协作方式（必须遵守）
- 中文交流，称 AI「小鲸鱼」；禁用「铁律」；用户不是程序员，少堆术语，用场景和“用户会看到什么”解释。
- 偏好：纯本地离线、无账号/云同步、不因体积削弱功能、三键导航；点击位置优先；老笔记文本不能丢（旧结构/样式用户明确说无所谓，只要打开文本还在）；UI/按钮/图标/位置/音乐/主题尽量设置里改；不降分辨率/效果；不调用其他模型 API、不用本地小模型（只做纯静态工具）；不要拿问题轰炸，一次收敛核心。
- **打包策略**：用户要“批量改、批量构建”，不要改一点构建一次；是否构建测试由 AI 判断（重要节点/积累较多时构建）；用户不想在必被删除的东西上浪费时间。**没让它打包时只写代码不打包**；交付 APK 时同步更新 `/workspace/update/拾念.apk` 和固定链接。
- 用户很看重“代码支持 + 前端交互”两边都好：不能只交 JSON/输入框；要实时预览、直接点选、拖动命中框、可恢复、少瀑布流。
- 用户想要自由世界：UI 控件/主题/布局/命中区可被 AI 用数据包改写，不打包；但脚本沙箱/任意代码可后置（安全原因：防止搞坏笔记/崩溃/耗电/乱读文件，开源也不等于可任意执行）。
- 迭代原则：**不做以后必被删除的临时系统**；阶段 A 必须是阶段 B 的缩小版（详见 `docs/UI自由化-控件级皮肤与命中区设计.md` §14）。

## 先读什么
1. `docs/UI自由化-控件级皮肤与命中区设计.md`：UI 自由化完整设计；§11 跨轮需求叠加总清单、§12 白话施工顺序、§13 第一阶段 100% 清单、§14 阶段 A→B 抗返工原则。
2. `docs/交互规则/拾念-交互规则总表.md`：现行交互规则（含 §14.12 书页模式、空行插入媒体、面积 1%–400%、折叠按钮、删页等）。
3. `docs/架构讨论纪要-终局.md`、`docs/终局与镜头系统.md`、`docs/终局数据与排版模型.md`：终局六主件、坐标链、镜头、3D/∞。
4. `docs/待办需求清单-2026-12-28.md`。
5. 工具：`tools/code_map.py`（`--file` 看结构/依赖，`--impact` 看影响面，`--json`）、`tools/metrics.py`、`/workspace/_wsmap/wsmap.py`；读大文件先用 code_map 再局部读，不要通读 5 万行。

## 终局愿景（不要忘，当前只做了阶段 A 的一部分）
- 六主件一条链：逻辑稿（Article 唯一源）→ 排版几何（区域/行框/光标）→ 编辑交互（IME/选区/媒体）→ 空间/镜头（统一坐标链）→ 渲染/媒体（Canvas/GLES/未来 3D）→ 外观/AI（受控改数据）。
- **UI 自由化**：每个控件有稳定 `controlId`/`actionId`、外观（任意图不裁剪，多状态、fit、effectJson）、独立判断区（不等对映射，外观 8dp 可点 120dp）、位置/层级、可拆掉重放；背景/壁纸/纸张/卡片底也作为 Surface 统一登记；运行时改不打包。
- **AI 可改 UI 层级**：PageSpec 页面树（节点 Column/Row/Grid/Card/Section/Tabs/Text/ActionRef/ControlRef/NativeSlot/Repeat/Spacer/Divider）可由 AI 用 `UiPack.pages[pageId]` 改写；设置页先试点。**阶段 B 方向**：同一份 PageSpec/控件数据以后交给 3D 渲染后端；2D 只是恒等相机；内容仍是 2D 排版纹理。
- **3D 空间**：首页从卡片房间开始（镜头走/转/缩放、卡片贴 2D 纹理），再做过卡片传送门进入笔记 3D 展示空间，无限画布升级同一 Scene/Camera；文章编辑回 2D。M14 当前用户说优先级低；∞ 盒子 P2 只在外观页实验室；统一场景/相机目前只有纯数学。
- 其它大方向：形状系统/标点呈现层/折叠内嵌媒体真块/音频波形/控件级皮肤全 App/设置页重构/旧代码清理。

## B68 当前 UI 自由化实现（真实代码状态）
### core/ui（纯 JVM 数据与规则）
- `UiControlModel.kt`：
  - `UiControlKind`（CONTROL/SURFACE）、`UiPoint`、`UiHitKind`（RECT/OVAL/POLYGON/NONE）
  - `UiHitRegion`：x/y/width/height/rotationDeg/points（归一化点）/enabled，`contains()` 旋转/椭圆/多边形判定
  - `UiVisualSpec`：normal/pressed/selected/disabled 图片、fit（FIT_CENTER/STRETCH/TILE/NINE_PATCH）、alpha、scaleX/Y、rotationDeg、offsetX/Y、tintColor、fillColor、visible、effectJson（仅保存，渲染层暂未解释特效）
  - `UiControlDescriptor`、`UiControlOverride`（removed/hidden/actionId/zIndex/visual/hit）、`UiControlRegistry`（visual/hit/action/apply/clear）
  - `UiPack`（formatVersion/name/baseThemeId/overrides/**pages: Map<pageId,UiPageSpec>**）JSON 往返
  - `UiControlHitTest`（zIndex + removed/hidden + surface 过滤）
  - `UiTemplateSlot`（code/controlId/page/x,y,w,h/state/placeholderHash/contentX/Y/W/H）、`UiTemplateSheet`
- `UiActionRegistry.kt`：actionId -> handler + stateProvider(UiActionState enabled/selected/visible/label)；execute 遵守 enabled。
- `UiTemplateBuilder.kt`：Route A 模板格子布局（每格含短码条+透明内容区；格子只是打包容器不是最终按钮框）。
- `UiPageSpec.kt`：`UiPageSpec(pageId,title,version,root,meta)`、`UiNode` 各类、`UiTabSpec`、`UiPageCodec` JSON 编解码；未知节点安全降级为空 Column。四页型测试（设置/笔记面板/首页 Repeat/弹窗）在 `UiControlModelTest`。
- 测试 `UiControlModelTest`：视觉/命中分离、旋转命中、removed 不命中、zIndex、UiPack + pages、模板往返、PageSpec 四页型、动作表等。

### Android UI 运行时 `ui/`
- `UiControlRuntime.kt`：
  - 页面常量 HOME_PAGE="home"/NOTE_PAGE="note"/LOOK_PAGE="look"/CANVAS_PAGE="canvas"
  - home descriptors（5 按钮 + S01 首页底色/壁纸底、S02 页面底盘、S03 笔记卡片底）、note descriptors（N01 外观/N02 画布/N03 撤销/N04 重做/N05 笔记纸张底 + editor.tool.* 28 工具）
  - `descriptors(ctx,page)` = 静态 + 动态发现目录（`ui_catalog.json`）
  - `discoverControl` / `autoDiscover`：扫描未 tag 的可点击 TextView/ImageView、SeekBar/CompoundButton；按资源名/文字/contentDescription/视图路径 fallback 生成 `page.auto.*` id，支持未命名控件。
  - `applyPage(ctx,root,page)`：autoDiscover -> recordBoundsTree（记录每个控件相对页面根的 x/y/w/h + `__page__` 页面尺寸到 `ui_bounds.json`）-> `UiControlApplier.apply`
  - `capturePreview(ctx,page,root)`：存页面截图到 `ui_previews/<page>.png`（首页/笔记/外观页 onPause 调用）
  - `pack` 持久化到 `ui_pack.json`；`load/save/backupPack/restoreBackup/resetToDefault/resetPage/resetAll/exportPackJson/importPackJson/applyPack/clearOverrides`；`resetPage` 同时移除该页 `pages` 覆盖与控件覆盖；`migrateLegacySkinIfNeeded` 一次性迁移旧 SkinStore components 图片。
  - `loadPageSpec(ctx,page,default)` / `savePageSpec` / `resetPageSpec`：优先用 `UiPack.pages[page]`。
  - `catalogJson(ctx,page)`：输出控件清单/模板/packSchema；look 页还带 `defaultPageSpec`/`currentPageSpec`/`actionIds`。
- `UiControlTags.kt`：`tag(v,controlId)` / `idOf(v)`，R.id ui_control_id / ui_control_base。
- `UiControlApplier.kt`：遍历 tagged views 应用 override：removed=GONE、hidden=INVISIBLE、图片皮肤（任意图，多状态，ImageView 隐藏原图标，TextView 文字透明）、fillColor、alpha/scale/rotation/offset；保存 BaseState 以恢复默认。
- `UiAssetDrawable.kt`：不裁剪图片绘制，FIT_CENTER/STRETCH/TILE，normal/pressed/selected/disabled 状态与着色。
- `UiHitOverlay.kt`：页面根上的轻量触摸旁路层；只拦截有 override 的控件，未命中返回 false 交给原 View 树；命中按 actionId 执行，没有动作时 view.performClick()；跳过 Surface/不可见控件；命中坐标相对原控件左上（支持放大/缩小/负偏移）。目前安装在 MainActivity/FinalEditActivity/LookActivity 的 android.R.id.content 上。
- `UiControlPreviewView.kt`：编辑器单控件预览（真实尺寸等比缩放、命中虚线、可拖命中框、按真实尺寸换算）。
- `UiControlHotspotView.kt`：编辑器页面实时截图 + 控件热点（按页面真实尺寸缩小映射，点击画面框选控件）；底部固定高度，长页面超出部分用下拉选择。
- `UiEditorActivity.kt`：入口 `mode` = edit/template/pack/ai，页面 extras `page`/`controlId` 可预选
  - edit：页面截图+热点+紧凑 Spinner+只显示选中控件编辑（选图/拆掉恢复/位置缩放颜色/命中区数值/重置/预览拖命中框）
  - A：模板图导出（系统 SAF）、导入填好模板图（按 sheet 坐标切内容区、空白跳）
  - B：pack.zip/pack.json 导出导入、重置全部、撤销上一步
  - C：导出 catalog + 数据包说明、查看/导出 `UiPackGuide.md`、导入 pack.json
  - 顶部「恢复默认」→ `UiResetDialog`（全部/只首页/只笔记/只无限画布/只设置页）；每次修改前 backupPack
- `UiTemplateImage.kt`：Route A 导出 `ui_templates/<page>_template.png` + json（格子短码条+透明内容区），导入只切 contentRect，透明空白跳过，不裁剪不强制形状。
- `UiPackZip.kt`：Route B zip `manifest.json + images/*` 导入/导出，图片路径重写为 filesDir/ui_assets 绝对路径；pages 随 manifest 保留。
- `UiPackGuide.kt`：内置说明（pack.json 示例、pages/节点类型、available action ids、字段说明、模板规则、安全说明）；C 入口可查看/导出 md。
- `SettingsPageSpec.kt`：设置页默认 PageSpec；`SettingsPageSpec.default()` 和 `actionIds`（look.theme/theme_mix/folder_button/custom_style/backup/trash/logs/custom_mode/ui_edit_ball/layout_profiles/ui_json_export/ui_json_import/ui_edit_clear/lab）。
- `UiCustomHomeActivity.kt`：「自定义主题」总入口页：逐控件编辑（实时预览）+ 批量三入口（A 模板 / B 包 / C AI 数据包）+ 一键恢复初始。
- `UiResetDialog.kt`：恢复初始选择框（全部/首页/笔记/无限画布/设置页）。
- `UiPageSpecRenderer.kt`：PageSpec 的 Android 2D 渲染后端；支持全部 UiNode 节点；ActionRef 用 ActionRegistry + state.label；Tag controlId/discoverControl；NativeSlot 由 slotProvider 提供；Repeat/未知降级；无 Android View 类型进入数据。

### 已迁移/接入的页面
- **设置页 `LookActivity`**：
  - 外观页 body 主体已由 PageSpec 生成：`loaded spec = UiControlRuntime.loadPageSpec(this,"look",SettingsPageSpec.default())`；若返回时 pack.pages 改动，`onResume` 检测 json 变化自动 recreate。
  - 默认 PageSpec 四个 Section（背景与声音 / 主题与样式 / 数据与工具 / 界面与自定义模式），复杂组件是 NativeSlot：look.lookbar/look.settings_bg/look.wall_pan/look.home_ambient/look.audio_link/look.font/look.size/look.stroke。
  - 旧的长列表 entry 调用已从 LookActivity 移除（font/size/stroke 等仍在 slot provider 中创建）；动作走 pageActions；`LookActivity` 仍保留顶部标题/搜索/搜索result和页面背景/设置逻辑。
  - 搜索搜索栏仍用旧 `SettingsSearchUi.scrollToText`；当前默认 Section 全展开，保证搜索能滚到文字；若 AI 改 Tabs/折叠需再补搜索 reveal。
  - 外观页设置入口现在只有：`主题与 UI · 配色 / 各页面按钮 / 自定义` → ThemeMixActivity；`实验室 · 原型 / 效果预览` → LabActivity；旧独立「自定义主题」顶层入口已移除（UiCustomHome 从 ThemeMix 底部高级按钮可进）。
- **主题混搭 `ThemeMixActivity`**：
  - 顶部页面标签：配色 / 首页 / 笔记 / 设置页 / 无限画布（不是瀑布流）。
  - 配色 tab：11 个色槽 2 列网格；点色槽弹框：顶部预览、64 套传统配色该槽预设色块（去重、8列）、手动输入 #RRGGBB/#AARRGGBB/0x../整数/R,G,B、跟随基础主题；保存到 SkinStore colors。
  - 首页/笔记/设置页/无限画布 tab：从 UiControlRuntime.descriptors(ctx,page) 生成**真实控件预览网格**（有 pack 图片则显示图片，否则文字）；**点一下**打开 UiEditorActivity 对应 page+controlId 详细编辑，**长按**快速选图更新 UiPack override；底部「高级编辑/模板图/ZIP包/AI数据包」进入 UiCustomHomeActivity。
  - note 页工具图片上传现在写 UiPack（不再写 SkinStore components）；旧 SkinStore components 首次迁移。
- **实验室 `LabActivity`**：设置页只留一个「实验室」入口 → LabActivity 列表（版式预览/发光实验室/可读性/试验田/∞盒子原型/M14原型），再点进具体页面；SettingsSearchIndex 加了实验室条目（旧具体实验室索引仍直接跳具体页）。
- **首页 `MainActivity`**：
  - 5 个控件 tag：home.search / home.appearance / home.tidy / home.new_folder / home.new_search_folder；surface tag：home.surface.base(bgBase) / home.surface.page(mainContent) / home.card.surface(block.front 每张卡片)。
  - setupHomeUiActions 注册 home.search/home.appearance/home.tidy/home.newFolder；onCreate 安装 UiHitOverlay；renderFolders 结束/onResume applyPage；onPause capturePreview(HOME_PAGE)。
  - 之前 B58/B59 修复保留：封面视频声音持久化、首帧缩略图磁盘缓存、TextureView 首帧前 alpha=0、拖动 ghost 视频、入场动画缩短；首页搜索手势返回收键盘自动退出搜索；声氛围按钮可关闭全局氛围（含笔记带过来的）。
- **笔记 `FinalEditActivity`**：
  - 顶栏 tag：note.appearance/note.canvas/note.undo/note.redo；底部工具面板每个按钮 `editor.tool.<spec.id>`（EditorToolPanel makeButton）。
  - buildUi 末尾/onResume applyPage(NOTE_PAGE)+applyNotePaperSurfaceFromRuntime；安装 UiHitOverlay；onPause capturePreview(NOTE_PAGE)。
  - 笔记纸张 Surface `note.surface.paper`：`ShinianEditorView.applyPaperSurface(bitmap,fillColor)` 画在纸底（centerCrop）；无覆盖恢复 null。
  - 之前修复保留：删字燃烧坐标+音效、媒体插入自然尺寸（MediaNaturalSize）、视频全屏小按钮热区、状态栏沉浸、音频进度条拖动/后台 AudioNoteService、行内对象命中、键盘点击优化等。
- **旧迁移**：旧编辑器主类 B43 已删；B57 又删了 NoteEditText/FlowLayout/FlowBlockModel/InfiniteCanvas 等旧文件；旧数据按需迁移，用户说旧笔记结构/样式无所谓，文本保住即可。

## 当前验证状态
- B68 构建：Codespace `:app:testDebugUnitTest --tests "com.sideroca.shinian.core.*" :app:assembleDebug` **成功**；APK `/workspace/拾念-B68.apk` 已下载、固定链接已更新。之后如有新改动，需要重新提交/构建/更新 APK。
- 没有真实设备自动化；用户会手动测试，很多 B58–B68 功能等真机验收。
- 本地 proot 可编译但慢；SmokeTest 有 SQLite/环境失败，不作为业务通过依据；core 单测用 Robolectric（含 org.json 测试需 @RunWith Robolectric）。

## 还没有完成 / 下一步
### Phase 1 剩余（优先）
1. **PageSpec 真正可控**：
   - 设置页主体已 PageSpec 驱动，但 PageSpec 编辑 UI/预览还没有；目前只能 AI/用户写 pack.json `pages.look` 导入；要补一个页面结构编辑器/导入预览、以及搜索对 Tabs/折叠节点的 reveal。
   - ThemeMix/Lab/UiCustomHome/弹窗/首页/笔记面板仍是代码构建，后续逐页改 PageSpec；先把设置页/主题混搭/实验室迁完。
   - PageSpec 渲染器目前只实现基础组件（Column/Row/Grid/Card/Section/Tabs/Text/ActionRef/ControlRef/NativeSlot/Repeat/Spacer/Divider）；没有 Slider/Switch/Search 节点（当前设置页滑条/开关用 NativeSlot），需要未来加通用组件并替换 slots。
2. **UI 控件登记/动作表覆盖**：弹窗内部按钮、部分设置页滑条/特殊控件还没全部登记；自动发现补了 SeekBar/CompoundButton/未命名路径 fallback，但不覆盖 dialog 内部；需要弹窗/页面专用登记 + action 适配。
3. **表面**：目前首页底/页面底盘/卡片底、笔记纸张已接入；更多（面板底、搜索框底、文件夹底、状态栏色调、主题渐变等）没全接；`UiVisualSpec.effectJson` 尚无渲染解释。
4. **编辑器体验**：截图预览仅当前视口，长页面下拉选择；命中框拖动已缩放精确；外观偏移/缩放还是数值+预览，可后续做直接拖动；旧 SkinStore/UiEdit 兼容未完全统一。
5. **数据与恢复**：撤销上一步只有单层 backup（`ui_pack_backup.json`），尚无多步历史；重置初始支持全部/首页/笔记/无限画布/设置页（`UiResetDialog`）并备份；`UiPack.pages` 与控件覆盖随 ZIP/JSON 导入导出。
6. **ThemeMix**：色槽预设64套+数值输入已做；页面 tabs/预览网格已做；底层仍写 SkinStore colors（可接受，未来迁移到 UiPack/统一）；
7. **测试/文档**：补 PageSpec/renderer/导入导出的测试，更新 rules/待办；真机回归。

### 之后阶段
- **Phase B / 3D 方向**：先把 PageSpec/动作/命中模型保持后端无关；然后做 Scene/Camera/Projection 接口 + `UiRenderBackend` 3D 映射桩（按 §14 关卡）；再首页 3D 卡片房间小样 → 卡片传送门 → 笔记 3D 展示 → 无限画布 3D；正文仍 2D 编辑。
- **M14/∞/统一场景/3D/形状标点/音频波形/UiControlRegistry 全覆盖**：按终局愿景推进，用户说 M14 暂低优先；∞ 盒子 P2 仅原型；统一场景/相机目前只有数学。
- **脚本沙箱**：用户同意后置；UiPack 数据够用，不执行任意代码。
- **清理**：继续删旧路径（旧 ThemeMix component 读取路径、旧 UiEdit 等）；新增 UI 功能先走 PageSpec/Registry/UiPack，不要再往旧结构堆。

## 关键工作提醒
- 大改后批量构建测试；交付 APK 时统一 `/workspace/拾念-Bxx.apk` + 覆盖 `/workspace/update/拾念.apk` + 更新本文件/版本号。
- 读大文件先用 `python3 tools/code_map.py --file ...`。
- 用户不喜欢瀑布流、技术术语、被问很多问题；UI 交互要看真实预览、能一键恢复、可撤销。
- 当前最新已交付是 B68（2.6.31 / 233）；文档中提到的后续“待做”不要误当成已实现。
