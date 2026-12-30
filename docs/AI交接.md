# 拾念 · AI 交接（当前状态 / 2026-12-30 B164）

> 状态：现行交接｜事实以 docs/00-当前事实.md 为准；本文只写构建、协作纪律、下一步。

> **读序**：`docs/00-当前事实.md`（事实入口）→ `docs/术语表.md`（叫法）→ `docs/代码地图-按系统.md`（系统→文件夹）→ `docs/交互规则/拾念-交互规则总表.md`（行为规则）→ 本文 → 其它设计文档。`docs/archive/` 只作考古。
> **文档收尾（每次改完代码）**：`python3 tools/gen_facts.py` → `python3 tools/check_docs.py`；与代码冲突的旧句直接改/删，新增现行文档必须先归档被取代的旧文；历史文件进 `docs/archive/` 并加 `> 状态：历史归档` 横幅。

> 仓库 `/workspace/Shinian`；**B164 / 2.7.27，versionCode 329**；HEAD `b9a3ed4`（main，已 push）。
> 最新已构建 APK：`/workspace/拾念-B164.apk`（28,220,014 bytes，MD5 `ad6d616437cbe6e7c9bd4b04b9893ded`）；固定链接 `/workspace/update/拾念.apk` 同文件。
> 固定下载链接：`http://127.0.0.1:8080/api/files/path/workspaces/de8485b0-f657-4e9e-b328-31ef7816cddc/files/update/拾念.apk`
> 构建：优先 Codespace `shinian-build-pvrvr99gpw5hrrqw`：
> `export GH_TOKEN=$(cat /workspace/.keys/github_token); GH=/workspace/.tools/ghcli/bin/gh;`
> `$GH codespace ssh -c shinian-build-pvrvr99gpw5hrrqw -- 'cd /workspaces/Shinian && git pull -q && gradle :app:testDebugUnitTest --tests "com.sideroca.shinian.core.*" :app:assembleDebug --console=plain'`
> 取回 APK：`$GH codespace ssh -c ... -- 'base64 -w0 /workspaces/Shinian/app/build/outputs/apk/debug/app-debug.apk' | base64 -d > /workspace/拾念-Bxx.apk`
> 推送：`GIT_SSH_COMMAND="ssh -i /workspace/.keys/shinian_deploy -o IdentitiesOnly=yes -o StrictHostKeyChecking=no -o UserKnownHostsFile=/tmp/known_hosts_shinian" git push git@github.com:Sideroca/Shinian.git main`
> 子代理纪律：只可 stop、禁止删除会话；同时 ≤2；当前无运行中子代理。上次两个已完成并 stop：
> - bugfix：`fix/ui-bugs-01-07` commit `40a07b1`（已 cherry-pick 成 main `ab58c0f`）
> - 弹窗清单/迁移：`sub/dialogs-1230` 源自 `/workspace/Shinian-sub-dialogs`，commit `ec715e0` / `36ef255`（已 cherry-pick 进 main）
> 子代理必须在独立 worktree/branch 工作，不碰 main；完成后我只 review、cherry-pick/merge、构建、再 stop。

## 用户偏好 / 协作方式
- 中文交流，称 AI「小鲸鱼」；禁用「铁律」；用户不是程序员，少术语，讲“用户会看到什么/怎么操作”。
- 纯本地离线、无账号/云同步、不因体积削弱功能、三键导航；不调用其他模型 API、不用本地小模型（只做纯静态工具）；不降分辨率/效果。
- 老笔记文本绝不能丢；旧结构/样式用户明确说无所谓。
- 很看重代码+前端交互两边：不能只交 JSON/输入框；要真实预览、可点击、可撤销/恢复、少瀑布流。
- **表格近期不做**：用户让子代理在研究编辑器代码，别自行实现表格；主线程先完成第一阶段 UI 系统。
- **无限画布先别动**：用户对无限画布有新想法；编辑某篇笔记进入的是专用编辑页，操作按钮属于笔记编辑页，不属于无限画布。
- **动画文件不做硬限制**：用户只要求“写提醒”，不要自动拒绝大/长素材；避免同屏太多导致卡的提醒即可。
- **点击音效**：只做数据/播放器支持，用户明确没要求现在给所有旧按钮逐个挂点击音；已只在命中层/PageSpec ActionRef 等有限路径接了。
- 打包策略：不要小改一次就构建；批量收口后统一构建/测试。用户说测试前可先完成第一阶段；交付时更新 `/workspace/update/拾念.apk` + 固定链接。
- 读大文件先用 `tools/code_map.py --file`；`tools/metrics.py`、`_wsmap/wsmap.py` 可用。不要通读几万行。
- 不要编造“已完成”：当前仍有未做/未真机验证项，见下。

## 终局愿景（不要忘）
- 六主件：逻辑稿 Article → 排版几何 → 编辑交互/IME → 空间/镜头 → 渲染/媒体 → 外观/AI。
- **UI 自由化**：控件 controlId/actionId 稳定、外观（任意图不裁剪/多状态/fit/tint/shapeStyle/textStyle/spriteSheet/lottie/video/effectJson）、独立命中区、可拆掉/隐藏/重绑已有动作；壁纸/纸张/卡片/面板都是 Surface；运行时改 UI 不重新打包。
- **PageSpec 页面树**：AI 可写 `UiPack.pages[page]` 改层级；PageSpec/控件/动作/命中/主题最终都应是渲染后端无关的；Android 2D 只是后端之一，未来 3D 用同一份数据挂到场景/面板。
- **阶段 A（2D UI 系统）先做完并封板；阶段 B（3D）后置**：首页 3D 卡片房间 → 传送门 → 笔记 3D 展示 → 无限画布 3D；正文编辑仍 2D。M14 低优先；∞ 盒子 P2 仅原型；统一场景/相机目前仅数学。
- 设计约束 §14：PageSpec 不绑定 Android View、不存屏幕像素、支持 backend 接口/ContentSlot/Repeat/动作表/校验/恢复/预览；不做必被删的临时系统。

## 当前核心实现（B163 真实状态）
### 纯 JVM `core/ui`
- `UiControlModel.kt`：`UiVisualSpec`（四状态图、fit、alpha、scale、rotation、offset、tint、fill、visible、effectJson、textStyle、shapeStyle、backgroundOnly、spriteSheet、lottie）、`UiHitRegion`、`UiControlDescriptor`/`Override`/`Registry`、`UiPack`（overrides、pages、wallpapers、batch、theme、audio）、模板槽。
- `UiPageSpec.kt`：节点 Column/Row/Grid/Card/Section/Tabs/Text/Slider/Switch/SearchField/InputField/ChoiceList/Condition/Stack/Free/Styled/ActionRef/ControlRef/NativeSlot/Repeat/Spacer/Divider/Unknown；`Styled` 支持 shapeStyle、weight/widthDp/heightDp、xDp/yDp、anchorX/anchorY、videoPath/videoLoop/videoMuted、spriteSheet、lottie。
- `UiPageValidation.kt`、`UiRenderBackend.kt`（`UiRenderBackend<T>`、`UiRenderEnvironment`、`UiSceneBackend` 桩）、`UiThemeTokens.kt`、`UiPalette.kt`、`UiThemeSpec.kt`（paletteId/colors/shapes/effects/fontFamily/noteFontSizeSp/bodyStrokePct）、`UiTextStyle.kt`、`UiShapeStyle.kt`、`UiSpriteSheetSpec.kt`、`UiLottieSpec.kt`、`UiWallpaperSpec.kt`（path/fit/crop/focal）、`UiBatchRule.kt`、`UiPageSpecCatalog.kt`、`UiPackMutations.kt`、`UiImageFormat.kt`、`ArticleRecovery.kt`。
- 测试：`UiControlModelTest`（PageSpec/节点/样式/主题/壁纸/批处理等）、`UiBugfixTest`、`InlineObjectInsertTest`。

### Android UI 层 `ui/`
- `UiControlRuntime`：页面常量 home/note/look/canvas/dialog；home/note/look/lab/custom_home/theme_mix 静态/动态 descriptors；autoDiscover；bounds/preview 截图；UiPack/历史栈（20 步）；load/save/backup/restore/resetPage/resetAll/loadPageSpec/savePageSpec/resetPageSpec；legacy SkinStore 迁移；catalogJson（packSchema 已补新字段）。
- `UiControlApplier`：图片/四状态/动图/Sprite/Lottie/外形/文字/背景图/effectJson 基础、removed/hidden、ImageView 原图标隐藏、恢复 BaseState、selected 状态由 PageSpec/Overlay 同步。
- `UiAssetDrawable`、`UiAnimatedAssetDrawable`、`UiMediaSkin`（GIF/WebP/APNG ImageDecoder）、`UiSpriteSheetDrawable`、`UiLottieSkin`（LottieDrawable 本地 JSON）、`UiClickSound`（SoundPool，仅有限路径播放）。
- `UiHitOverlay`：命中旁路、zIndex、旋转/缩放逆变换、动作执行、selected 同步；`UiDialogControls`（attach/attachPopup/attachRoot）。
- `UiPageSpecRenderer`：全部节点 2D 渲染；ActionRef/InputField/ChoiceList/Slider/Switch/SearchField/Condition/Styled/Lottie/Sprite/视频/锚点等；`UiPageReveal` 搜索展开 Section/切 Tab。
- `UiEditorActivity`：页面截图热点 + 选中控件属性（图片/拆恢复/位置缩放颜色/命中区数值/alpha/tint/fit/backgroundOnly/visible）、A/B/C 模式、导入预览/diff、Wallpaper/Theme/Audio 勾选、撤销多步、恢复默认。
- `UiTemplateImage`/`UiTemplateBuilder`、`UiPackZip`（images/anim/assets/wallpapers/audio 资产打包解析）、`UiPackGuide`、`UiThemePackBridge`（64 palette + SkinStore + 字体/字号/笔画 + 自动收集当前壁纸/音频）、`UiThemeWallpapers`（按屏幕比例裁剪/铺满）、`UiThemeAudio`（delete/ambient/click）、`UiDialogControls`、`UiDialogPageSpecs`/`UiPageSpecDialog`/`PageSpecDialogs`、`UiPageSpecEditorActivity`（四页 PageSpec 顶层编辑/JSON/校验/预览/恢复）、`UiCustomHomeActivity`、`LabActivity`、`ThemeMixActivity`、`UiResetDialog`（PageSpec 化）。
- `ThemeMixActivity`：页面标签（配色/首页/笔记/设置页/无限画布）已 PageSpec 化；64 套色槽预设+数值输入；各页真实控件预览网格；长按换图。
- `LabActivity` / `UiCustomHomeActivity` / `LookActivity`：PageSpec 驱动 + overrides/动作/命中层。
- 旧 `ThemeMix`/`SkinStore` 兼容保留；旧 `ThemeMix` 顶层入口已删，外观页入口是「主题与 UI」+「实验室」；`UiCustomHomeActivity` 是可选的批量/高级入口。

### 已迁移 PageSpec 页面
- `look`（设置页主体）：四 Section、字体/字号/笔画通用节点、NativeSlot（LookBar/设置背景/壁纸平移/氛围/声音连线）。
- `lab`、`custom_home`、`theme_mix`：默认 PageSpec + `UiPack.pages` 可覆盖，返回页面检测变体重建。
- 弹窗：恢复初始 `dialog.reset` 已 PageSpec；51 个弹窗已迁（6 条保留原生） `DialogPageSpecs/PageSpecDialogs`：第一批14（log.clear、trash item/purge/empty、look layout_new/delete/uiedit_clear/font、home.tools/note_delete/folder_delete、custom_style.bh_image、note.page_menu、ui_pagespec_validation）+ 第二批10（ai_profile_delete、look layout_profiles/backup/autobackup/autobackup_restore、home page_menu/page_delete/tidy_mode、folder.move、note.fold_menu）+ 第三批6（ai_profile_new、home page_new/page_rename/folder_rename、note.fold_title、home.back_note_proto；input 支持 maxLength）+ 收尾8（look.uiedit_import、look.font_size、look.font_stroke、folder.delete、ui_pagespec_json、log.crash、home.crash、ui_guide；新增 Slider/三按钮确认/多行输入 helper）；收尾清零：NativeSlot 外壳迁 13 个复杂弹窗（ai_provider/ai_provider_form/ai_chat、look.home_ambient/audio_link/pan_speed、home.new_item、theme_mix.color、custom_style.bh_color、color_palette、ui_import_preview、ui_visual、ui_hit）；最终保留原生 6 条并写明理由：#1 全屏媒体手势、#2/#3 Scope Popup（非 FrameLayout 根，attach 会坏布局）、#8 非 Activity 兜底、#25 启动 DB 致命弹窗（不可取消）、#51 showCard 基础设施（已接 attachPopup）。待按 `docs/弹窗PageSpec迁移清单.md` 继续。
- **首页 PageSpec 安全切片（B125+B127+B128+B129+B137）**：`ui/HomePageSpec.kt` 同一份树按切片渲染；底部 search/fab chrome（`home.chrome.search/fab`）+ 页面标签栏 pageBar/pageRow（`home.chrome.pagebar`，NativeSlot 保留动态 pageRow）+ 顶栏（`home.chrome.topbar`，Row 外壳+NativeSlot 保留原顶栏整行 tvTitle/btnTidy/btnAppear 等）+ 搜索层（`home.chrome.search`，NativeSlot 保留原 searchLayer 整体）+ 动态画布主体（`home.chrome.canvas`，整块 CanvasView/rowsBox 作为 NativeSlot 保留原 parent/LP/卡片/拖拽/视频/缩放/监听）；原 `btnSearchBar`/`fabAdd`/`pageRow`/顶栏监听/Touch/tag/命中层/横滚/insets 保留；`UiPack.pages["home"]` 可覆盖（兼容 B125 单切片旧覆盖），渲染异常回退。卡片内部仍不拆。
- **尚未 PageSpec 化**：笔记主体（仍是代码布局 + overrides；需 NativeSlot 包动态画布/编辑器/选择条/工具面板，风险较高）；**无限画布 `FinalSceneActivity` 几乎未动**（仅 CANVAS_PAGE 常量/恢复占位/ThemeMix 空页签，没有控件/PageSpec/overlay）。

### 动画/音效/资源能力
- 属性动画：`UiMotionPlayer` fade/slide/scale/rotate/spring，页面 `enterMotion` + 首页启动淡入；`transition` 只数据/校验，无转场编排器。
- 动图：GIF/动态 WebP/APNG（ImageDecoder/AnimatedImageDrawable，保留 fit/tint/四状态）；SpriteSheet（fps/loop/区间/可见暂停）；Lottie 本地 JSON；PageSpec Styled 视频背景（TextureView+MediaPlayer，循环静音、离屏释放）。
- 壁纸：`wallpapers` 支持 home/settings/panel，`fit COVER/CONTAIN/STRETCH/TILE` + crop/focal，导入前可选是否应用；支持音频 delete/ambient/click 数据与播放路径（click 未全挂旧按钮）。
- 主题：64 套 palette（`paletteId`）、11 色槽、shape/effects、字体/字号/笔画；ThemePack 导出自动采集当前主题/壁纸/音频；导入预览可分别勾选主题/壁纸/音频。
- A/B/C：A 模板导出/导入（合并进现有 UiPack，不再整包替换）；B pack.zip/json（含 pages/theme/wallpapers/audio/batch/动画/资产）；C AI 控件目录/说明 + pack.json 导入；目录静态控件 + 动态发现。

## 当前验证 / 已合并子代理
- B163：Codespace `:app:testDebugUnitTest --tests "com.sideroca.shinian.core.*" :app:assembleDebug` 成功；APK B118 已下载、固定链接已更新。
- 无真机自动化；B58–B163 大量功能等待用户真机测试。
- 子代理产出已合并：
  - bugfix `40a07b1`（动图扩展名/UiAnimatedAssetDrawable/导入摘要/按页恢复/模板合并/折叠选区/v2恢复；`UiBugfixTest`/`InlineObjectInsertTest`）；
  - 弹窗清单 `ec715e0`（`docs/弹窗PageSpec迁移清单.md` 57 条）与迁移 `36ef255`（14 弹窗）。
- 子代理会话已 stop；对应 worktree `/workspace/Shinian-sub-dialogs` 可复用（但需先 reset --hard main）。

## 第一阶段剩余（按优先级）
1. **首页/笔记主体 PageSpec 化**：需先把 `MainActivity`（~5092 行）与 `FinalEditActivity`（~3288 行）的 chrome 与动态内容边界拆清，用 `NativeSlot` 包画布/编辑器/选择条/工具面板；保留 IME/选区/拖拽/视频/搜索层insets。属于中高风险，别硬改。
2. **弹窗迁移续做**：已迁 51 个、6 条保留原生；按 `docs/弹窗PageSpec迁移清单.md` 让子代理续做剩余简单确认/列表/输入/单选（三按钮 #44 需扩 helper；颜色面板/AI 设置/导入预览/多行 JSON/长文本/Scope/全屏媒体暂留原实现或 NativeSlot）。
3. **无限画布**：用户明确暂不动；等用户想法。现在只有 CANVAS_PAGE 常量/重置占位，FinalSceneActivity 未接 UI 系统。
4. **最后控件/表面审计**：少量特殊控件/Surface 可能仍漏；`effectJson` 只有基础 alpha/elevation/textColor；selected 自动绑定只覆盖 PageSpec/命中层路径；旧页面仍有硬编码；zIndex 只影响命中不影响绘制顺序；ThemePack 里复杂动画/音频边界要真机验证。
5. **真机回归**：`docs/第一阶段真机回归清单.md` 247 条（B94 基准；B95–B163 新功能需补测：ThemePack 音频/主题细项、Lottie、SpriteSheet、视频背景、InputField/ChoiceList/弹窗 PageSpec、按页恢复、模板合并等）；未跑前不能算第一阶段完成。

## 关键文档索引
- `docs/AI交接.md`（本文件，B163 当前状态）
- `docs/第一阶段真机回归清单.md`（247 条验收清单，B94 基准+补充说明）
- `docs/弹窗PageSpec迁移清单.md`（57 条弹窗盘点，已迁 51、6 条保留原生）
- `docs/媒体面积与插入位置计算规范.md`（媒体插入面积/宽度优先/高度约束/字间推挤唯一公式草案）
- `docs/主题配置能力盘点-给设计AI.md`（已更新到 B136：统一 ThemePack/样式/壁纸/音频/批量/PageSpec/动效边界与限制）
- `docs/UI自由化-控件级皮肤与命中区设计.md`（含 §11 总清单、§12 施工顺序、§13 第一阶段 100% 定义、§14 抗返工原则）
- `docs/标点与字符间距设计-安卓兼容.md`（子代理补充）
- `docs/3D架构决策-JVM核心与原生渲染.md`（JVM 核心/原生渲染/手势与层级/文字即时贴图/盒子抽出写画用户要求）
- `docs/交互规则/拾念-交互规则总表.md`、`docs/架构讨论纪要-终局.md`、`docs/终局与镜头系统.md`、`docs/终局数据与排版模型.md`
- 工作区副本：`/workspace/工作区信息/拾念-AI交接-2026-12-30.md`、`第一阶段真机回归清单-2026-12-30.md` 等；旧 12-29/12-27 交接已标历史归档。

## 工作提醒
- 用户要求“先完成第一阶段再叫我测试”；在未完成真实封板前不要宣称完成。
- 批量收口后统一构建、下载 APK、更新 `/workspace/update/拾念.apk`、更新本文件和版本号。
- 子代理写代码必须独立 worktree/branch；主窗审查 diff，cherry-pick/merge，冲突自己解决（上次 `UiControlRuntime.resetPage` 冲突以 `UiPackMutations` 方案为准）；完成后 stop，不删除会话。
- 读大文件先 `python3 tools/code_map.py --file`；不要盲目重写 5000 行 Activity。
- **文档只留一份现行真相**：能力/字段/清单写进 `docs/00-当前事实.md`（机械事实自动生成）或对应现行文档；不要新建“XX总结/XX交接2”。子代理结果只进 `docs/archive/`，可复用结论先摘进现行文档。
- **术语只按 `docs/术语表.md`**：新代码/新文档不用禁用别名（如把参数卡叫“弹窗”、把 `TextStream` 叫 Flow 流）。
