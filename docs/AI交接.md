# 拾念 · AI 交接（当前状态 / 2026-12-31 B175）

> 状态：现行交接｜事实以 `docs/00-当前事实.md` 为准；本文写版本、构建、协作纪律、最近完成、待办与已知风险。

> **读序**：`docs/00-当前事实.md`（事实入口）→ `docs/术语表.md`（叫法）→ `docs/代码地图-按系统.md`（系统→文件夹）→ `docs/交互规则/拾念-交互规则总表.md`（行为规则）→ `docs/待办需求清单-2026-12-28.md`（现行需求）→ 本文。
> **文档收尾（每次改完代码）**：`python3 tools/gen_facts.py` → `python3 tools/check_docs.py`；与代码冲突的旧句直接改/删；历史内容进 `docs/archive/` 并加 `> 状态：历史归档` 横幅。

> 仓库 `/workspace/Shinian`；**B177 / 2.7.40，versionCode 342（构建中/待真机）**；上一版 B176 / 2.7.39，versionCode 341（其中单页 C 改动已在 B177 撤回并重做）。
> 最新 APK：构建完成后更新（B176 为 `/workspace/拾念-B176.apk`，MD5 `574d8253a06ec083a85a6c4e29f49b62`；B175 在 `/workspace/拾念-B175.apk`）。
> 固定下载链接：`http://127.0.0.1:8080/api/files/path/workspaces/de8485b0-f657-4e9e-b328-31ef7816cddc/files/update/拾念.apk`

## 构建 / 测试（2026-12-31 起）

- Codespace 因 billing 402 不可用，构建改 **GitHub Actions**（push main 自动触发）。
- `Android APK` workflow：**JDK 21**（JDK 17 下 Robolectric 的 SoundPool 动态代理会初始化失败）；预下载 Robolectric `android-all`（双源 + 超时重试）；运行**完整 `gradle :app:testDebugUnitTest`**（543 项，含 Robolectric）+ `assembleDebug`。
- `Build APK` workflow：构建并更新 release latest 的 `Shinian.apk`。
- 取包：`curl -L --retry 2 -o /workspace/拾念-Bxxx.apk "https://gh-proxy.com/https://github.com/Sideroca/Shinian/releases/download/latest/Shinian.apk"`，再 `cp` 到 `/workspace/update/拾念.apk`。
- 推送 main：`GIT_SSH_COMMAND="ssh -i /workspace/.keys/shinian_deploy -o IdentitiesOnly=yes -o StrictHostKeyChecking=no -o UserKnownHostsFile=/tmp/known_hosts_shinian" git push origin main`
- 测试注意：`App.onCreate` **不再**预热 SoundPool（避免 Robolectric Application 反复创建污染代理）；SoundPool 首次点击懒加载；没有 `isUnitTest` 生产判断（已撤）。
- 本地 aarch64 上 4 个 Robolectric SQLite 用例（`SmokeTest` 3 个 + `LookPageSpecViewTest.lookActivitySmokeExposesStableControlIdsAndClickInteractions`）因 SQLite 原生库不支持 aarch64 会失败，是环境限制；CI x86 全过。本地完整套件 546 项中其余全部通过（B177 本地实测 542 过 / 4 环境失败）。

## 子代理纪律 / 当前状态

- **同时最多 4 个子代理在跑**（用户定）；优先复用旧子代理，不随便开新会话；唤醒前发“停手后变化摘要”让其先检查；只可 stop、禁止删除会话；独立 worktree/branch、不碰 main。
- 用户要求：`子·文字排版修正·1231`（089fe232）、`子·UI自由度·1230`（504e2de5）、`子·媒体形状判定·1230`（2494626b）**这三个完成当前测试任务后不再派新任务**（均已 stop）。
- 现有可用旧会话（均 stop）：`子·排版内核·1231`（cb9bc36a，阶段0-4+测试已完成）、`子·媒体流修正·1231`（276e85e2，媒体流/音频条已完成）。
- 当前**无运行中子代理**。

## 用户偏好 / 协作方式

- 中文交流，称 AI「小鲸鱼」；禁用「铁律」；用户不是程序员，少术语，讲“用户会看到什么/怎么操作”。
- 纯本地离线、无账号/云同步、不因体积削弱功能、三键导航；不降分辨率/效果；老笔记文本绝不能丢。
- **表格近期不做；无限画布先别动**；实验室 6 个入口保留不删、不纳入 UI 主线（以后可收纳 `labs/`）。
- 外部 AI 主题包：**文件导入导出是主路径**（聊天复制粘贴易被富文本/半角空格弄坏）；B 是整套包本体；**C 是全页面 AI 数据包**（用户 2026-12-31 纠正：C 当前是逐页导出，希望点一下按钮导出所有页面数据，不用挨个导出）：一键导出 `ui_all_pages_ai_pack.zip`（全页面 `catalog_all.json` + `guide.md` + `palettes.json` + 当前整套 `manifest.json` + 全部引用素材）；逐页 catalog 保留备用。之前 B176 把 C 做成“单页导出/按页合并”是理解反了，已在 B177 撤回。
- 不要用生产代码里的测试环境判断（曾用 `Class.forName("org.robolectric...")`，已撤）。
- 3D/∞/Interior Mapping（看穿卡片/传送门）是用户期待的未来方向；**莱茵生命 ∞ 盒子复刻由另一个子代理负责**，本主线只做接口/数据配合，不接手该项目。

## 最近完成（B168→B175，2026-12-31）

- **B168/B169**：动态图格式统一（WebP/APNG 按文件头识别进动画层，选择器 `image/*`，AI 加 apng）；音频卡片（长按音频按钮开卡片：录音/计时/停止/取消/选文件）、音频胶囊左边距、录音后光标右置、首页视频壁纸音频按钮、撤掉回前台空白淡入；动态图壁纸取景框。
- **B170/B171**：文字排版自检（软换行选区手柄 rowHint、跨空行选区高亮、imeSetSelection 有效返回）。
- **B172/B173**：排版内核阶段0-4（`RegionGeometry/XSpan`、`MediaOutline` 多边形、轮廓逐行绕排、小数行/双带字号、光标槽/选区/媒体插入/删除接入、fuzz；默认 `LEGACY_RECT`）；UI 自由度收尾（卡片18项：14 完整 PageSpec + nativeShell 外壳、`look.lookbar` 外壳/内部 controlId、旧 look 迁移、TextDefaults 默认状态机扩到 B/I/下划线/S/阴影/引用/段距/字色、引用/分割线/缩进/折叠/下划线样式）；自动可读性纸底（`PaperReadability` + `AutoPaperSampler` + Flow 编辑器）；音频条 5 槽 `UiAudioBarSpec`；全局点击音效（`ClickSoundRuntime` + `UiClickSoundSpec` + 每控件 clickSound + UI 设置）；测试补强（UI/布局/点击/纸底，共 543 项全绿 CI）。
- **B174**：笔记外观→排版（实验）→「按形状绕排」UI 开关（`Settings.contourLayoutEnabled` → `POLYGON_V2` + `StreamLayoutConfig.useDisplayShapeContour`，默认关）；页面结构编辑器新增「卡片背景媒体…/清除卡片背景媒体」（图片/动态图/视频 → 根 Styled `imagePath`/`videoPath`，`card.media` 两页卡暂不支持）。
- **B175（未复测）**：点击音效默认关；动态图壁纸矩阵修复（CENTER_CROP + 重试）；首页视频壁纸自动开声（每页 `videoWallSoundEnabled`，导入置 true、手动关记住）；首页视频/动态图壁纸横向平移滑条；`insertMedia` 吃掉 suffix 前导换行（消多余空行）；`fitOnLine` 只在空行/行首按行高限高，文字行右侧按可用宽度/自然尺寸（不再缩成字大小）；全屏视频先 show 再 setVideoPath + 全屏/黑状态栏/隐藏 system bars/关闭恢复。
- **B176（CI 绿 / 未真机）**：修 B174 #8：下一行最左/跨流块首退格先导航到上一视觉行末尾或右侧媒体光标槽，再按一次才删媒体；修 B174 #5：虚拟光标贴媒体槽删媒体后回到原文字插入点，不再跑到行最左；补 `MediaDeleteFlowTest` 回归。**注意**：B176 里误做的“C 单页导出/按页合并导入”已在 B177 撤回。
- **B177（待真机）**：路线 C 按用户真实需求重做为**全页面 AI 数据包**：C 入口一键导出 `ui_all_pages_ai_pack.zip`（`catalog_all.json` 全页面目录 + `guide.md` + `palettes.json` 64 配色 + 当前整套 `manifest.json` + 全部引用素材；`ui/UiAllPagesPack.kt` + `UiPackZip.exportPack`）；C 导入自动识别 ZIP/JSON 走整包预览；保留单页目录备用。B176 的两条媒体/退格修复保留。
- 文档：`00-当前事实`、`术语表`、`代码地图`、`待办需求清单`（旧 42 条已归档）；`ai-neutral-kit` 尚未实现。

## 39 条 bug / B174 测试反馈

- **旧 39 条代码层面 39/39**：32 条代码+测试完成；7 条待真机确认：13、18、19、29、31、34、38。
- **B174 用户测试 10 条**：1/2/3/4/9 已改（B175）；5/6/7 部分（前导空行、右侧高度）；8（下一行最左退格不能移到上一行右侧媒体）**B176 已实现核心导航，待真机**；10 是对自定义形状的肯定。
- 尚未修/需继续：删媒体后光标跑到行最左（#5）**B176 已修核心，待真机**；#8 跨行/跨流光标导航 **B176 已修核心，待真机**；#5/#6/#7 的 B175 修复待真机复测。

## 第一阶段（2D UI 系统）剩余

1. 页面覆盖：笔记主体（chrome/选择条/工具面板）、首页动态卡片画布仍原生；设置页 `look.lookbar` 是外壳+原生内嵌；15 张 nativeShell 卡内部仍原生。
2. 控件登记/动作表：全 App 稳定 controlId/actionId 仍需清零；`dialog.color_palette` 仍 NativeSlot。
3. 自由布局/判定/表面：zIndex 只命中不绘制；锚点/响应式偏旧 UiEdit；壁纸/纸张/卡片/面板 Surface 未统一。
4. 批量 A/B/C：A 模板图、B 整包已有；**C 全页面 AI 数据包（B177）** 一键导出所有页面（catalog_all + guide + palettes + 当前整套 pack + 素材），导入走整包 ZIP/JSON 预览；仍缺剪贴板小补丁导入与 merge/补丁式导入。
5. 247 条 `docs/第一阶段真机回归清单.md` 尚未系统跑。

## 已知边界 / 风险

- 排版内核轮廓开关默认关；开启后命中/选择仍是占位矩形（不是多边形）；`customShapePath` 不参与绕排；洞不持久化；一行单 span。
- 卡片背景媒体：`card.media` 两页卡不支持；nativeShell 内部不透明底可能盖住外壳媒体；视频背景生命周期/性能未真机。
- `UiPack.pages.look` 旧 NativeSlot 自动迁移；旧 dialog `NativeSlot("body")` 走原生兜底；旧 `MediaShape.CIRCLE`+宽高比0仍是椭圆。
- 撤销栈只在内存；保存前有文字骤减留底；实验室保留不删。

## 实用经验 / 技巧 / 过去走的歪路

### 实用技巧
- **读代码先看地图**：`python3 tools/code_map.py --file <大文件>` 看结构，再 grep 定位；不要整段读 5000 行 `MainActivity/FinalEditActivity`。
- **测试分层**：改核心逻辑先跑目标测试类（`ANDROID_HOME=/workspace/.tools/android /workspace/.tools/gradle-8.9/bin/gradle :app:testDebugUnitTest --tests "com.sideroca.shinian.core.media.MediaPlacementSolverTest" --offline --console=plain`）；批量收口再跑完整套件/推 main；不要在云端反复磨“只在全量 Robolectric 出现的环境问题”。
- **CI 关键点**：JDK 21（JDK17 下 Robolectric SoundPool 动态代理会失败）；Android workflow 预下载 Robolectric `android-all`（双源/超时重试）；`unitTests.maxHeapSize=2g`、`forkEvery=16`；主 CI 已改为完整 `:app:testDebugUnitTest`。本地 aarch64 的 4 个 `SmokeTest` SQLite 失败是机器环境，不是代码 bug。
- **APK 下载慢**：用 `https://gh-proxy.com/https://github.com/Sideroca/Shinian/releases/download/latest/Shinian.apk`；下载后 `cp` 到 `/workspace/update/拾念.apk` 并更新 `AI交接` 的 MD5。
- **文档命令**：改完代码 `python3 tools/gen_facts.py` → `python3 tools/check_docs.py`；自动事实区不要手改；旧文档要归档到 `docs/archive/` 并加 `> 状态：历史归档` 头，不要留两份平行现行文。
- **子代理**：一代理一系统；最多 4 个；优先复用旧窗（先 `rikka_bus.py ls`），唤醒先发“停手后变化摘要”；不碰 main，独立 worktree；只 stop 不删除会话；任务要给写清文件清单、边界和测试标准。
- **拆分文本块**：`insertMedia/splitOverflow` 生成 suffix 必须 `suffix.copy(id = 新 id)`，否则 prefix/suffix 同 BlockId 会撞行/撞光标（fuzz 抓到的严重 bug）；媒体插入若 suffix 以 `\n` 开头要吃掉一个前导换行，否则下方多空行。
- **媒体形状/排版**：显示形状（绘制裁切）与占位框（排版/命中/选择/面积）已分离；旧笔记默认 `LEGACY_RECT`，新轮廓开关 `Settings.contourLayoutEnabled()` 默认关；命中/选择仍按占位矩形，`customShapePath` 不参与绕排。
- **动态图**：GIF/动态 WebP/APNG 动画需 API28+（Android 8 只首帧）；按文件头嗅探，不靠扩展名；动态壁纸 `applyGifWallMatrix` 必须等 drawable intrinsic 尺寸可用后再设 MATRIX，否则缩到左上角。
- **媒体插入尺寸**：`hasTextBelow` 只在空行/行首按行高限高；文字行右侧按可写宽度/自然尺寸等比，别缩成字高。
- **UI/主题**：旧 `UiPack.pages.look` 里 NativeSlot 要 migration；旧整页 `pages.look` 会盖住新默认控件；nativeShell 卡内部原生控件会盖住外壳背景媒体；`card.media` 两页卡不走 UiCardHost；`importPackJson` 是**整包替换**。
- **测试隔离**：写 Robolectric 测试必须清 `Settings` prefs、`UiControlRuntime.savePack(app, UiPack())`、`Repo.resetForRecovery()`、`ClickSoundRuntime.resetForTest()`、`UiClickSound.reset()`，否则测试互相污染；静态单例（SoundPool/DB/SharedPreferences/UiPack 文件）是主要坑。
- **文件 vs 剪贴板**：AI 主题包一定走文件（`pack.json`/`pack.zip`），聊天复制粘贴容易被富文本/全角空格弄坏；剪贴板只做小补丁辅助。

### 过去走的歪路（别重复）
- **不要在生产代码里写“检测 Robolectric/测试环境”**：曾为绕 SoundPool 代理问题在 `App.onCreate` 加 `Class.forName("org.robolectric...")`，已撤；正确做法是 SoundPool 首次点击懒加载 + 测试显式 warmUp。
- **不要为小功能专门开新子代理**（音频条配色就开了一个新窗）：小改动主线程自己改，或并进同系统旧代理；一度开了 3 个新代理又停掉改派旧代理，浪费上下文。
- **不要把所有系统合完再跑全量测试**：UI/排版/点击/纸底的跨测试问题最后才爆发，跑了多轮云 CI；以后每系统合入前先带目标测试，再全量。
- **不要追着云端 Robolectric 环境失败反复 push 重跑**：先本地单测/单类复现，确认是环境问题就记下来/加隔离，不要为此花上百步。
- **不要用“行高限高”偷懒**：媒体一缩成文字大小用户直接说“设计太懒惰”；按可用区域等比缩小/放大。
- **不要坚持旧“home 是有限矩形”/旧 `MediaFit.fit` 横向跳列**：已改成列偏好 + 无限 y/宽度优先只向下；旧测试若冲突先看需求是否已被用户更新。
- **不要把“代码完成”说成“真机完成”**：39/39 是代码层，7 条待真机；B175 用户 10 条反馈里 8 还没修；必须真机复测。

## 关键文档索引

- `docs/00-当前事实.md`：唯一事实入口 + 手写边界（优先读）
- `docs/代码地图-按系统.md`：系统→文件夹→入口
- `docs/术语表.md`：唯一叫法
- `docs/待办需求清单-2026-12-28.md`：现行需求（旧版在 `docs/archive/2026-12-31-待办需求清单-旧.md`）
- `docs/媒体面积与插入位置计算规范.md`、`docs/交互规则/拾念-交互规则总表.md`
- `docs/UI自由化-控件级皮肤与命中区设计.md`（阶段1定义 §13）、`docs/不规则轮廓排版设计.md`
- `docs/卡片PageSpec迁移清单.md`、`docs/弹窗PageSpec迁移清单.md`、`docs/主题配置能力盘点-给设计AI.md`
