# 拾念 · AI 交接（当前状态 / 2026-12-31 B177）

> 状态：现行交接｜事实以 `docs/00-当前事实.md` 为准；本文只写版本/构建、协作纪律、最近完成、待办状态、经验与文档索引。

> **读序**：`docs/00-当前事实.md` → `docs/术语表.md` → `docs/代码地图-按系统.md` → `docs/交互规则/拾念-交互规则总表.md` → `docs/待办需求清单-2026-12-28.md` → 本文。
> **文档收尾**：每次改完代码运行 `python3 tools/gen_facts.py` → `python3 tools/check_docs.py`；旧稿进 `docs/archive/` 并加历史归档横幅，不留平行现行文档。

> 仓库 `/workspace/Shinian`；**B180 / 2.7.43，versionCode 345（构建中/待真机）**；上一版 B179 / 2.7.42，versionCode 344。
> 最新 APK：`/workspace/update/拾念.apk`（固定链接）＝ `/workspace/拾念-B177.apk`（28,479,570 bytes，MD5 `9540dac956a51b3721f6d79c8ce37c71`）。
> 固定下载链接：`http://127.0.0.1:8080/api/files/path/workspaces/de8485b0-f657-4e9e-b328-31ef7816cddc/files/update/拾念.apk`

## 构建 / 测试

- Codespace 因 billing 402 不可用，构建改 **GitHub Actions**（push main 自动触发）：
  - `Android APK`：JDK 21（JDK 17 下 Robolectric SoundPool 动态代理会失败）、预下载 Robolectric `android-all`、完整 `gradle :app:testDebugUnitTest` + `assembleDebug`；
  - `Build APK`：构建并更新 release latest 的 `Shinian.apk`。
- 取包：`curl -L --retry 2 -o /workspace/拾念-Bxxx.apk "https://gh-proxy.com/https://github.com/Sideroca/Shinian/releases/download/latest/Shinian.apk"`，再 `cp` 到 `/workspace/update/拾念.apk`。
- 推送 main：`GIT_SSH_COMMAND="ssh -i /workspace/.keys/shinian_deploy -o IdentitiesOnly=yes -o StrictHostKeyChecking=no -o UserKnownHostsFile=/tmp/known_hosts_shinian" git push origin main`
- 测试注意：`App.onCreate` 不预热 SoundPool（SoundPool 首次点击懒加载，无生产测试环境判断）。
- 本地 aarch64 有 4 个 Robolectric SQLite 用例因原生库不支持 aarch64 失败（`SmokeTest` 3 个 + `LookPageSpecViewTest.lookActivitySmokeExposesStableControlIdsAndClickInteractions`），是环境限制；本地完整套件 B177 实测 546 项中 542 过 / 4 环境失败，完整以 CI x86 为准。
- CI 偶发 `Failed to fetch maven artifact org.robolectric:android-all-instrumented:...` 会导致大批 Robolectric 用例同错，先看日志确认是预下载网络问题再重跑，别当代码 bug。

## 子代理纪律 / 当前状态

- 同时最多 4 个子代理；一代理一系统；优先复用旧窗（先 `rikka_bus.py ls`），唤醒先发“停手后变化摘要”；独立 worktree/branch、不碰 main；只可 stop、禁止删除会话。
- 三个旧代理（`子·文字排版修正·1231`、`子·UI自由度·1230`、`子·媒体形状判定·1230`）完成当前任务后不再派新任务；可复用旧会话 `子·排版内核·1231`、`子·媒体流修正·1231`（均已 stop）。当前无运行中子代理。

## 用户偏好 / 协作方式

- 中文交流，称 AI「小鲸鱼」；禁用「铁律」；用户不是程序员，少术语，讲“用户会看到什么/怎么操作”。
- 纯本地离线、无账号/云同步、不因体积削弱功能、三键导航；不降分辨率/效果；老笔记文本绝不能丢。
- 表格近期不做；无限画布先别动；实验室 6 个入口保留不删、不纳入 UI 主线。
- **外部 AI 主题包**：文件导入导出是主路径（聊天复制粘贴易被富文本/全角空格弄坏）。B 是整套包；**C 是全页面 AI 数据包**：C 入口一键导出 `ui_all_pages_ai_pack.zip`（全页面 `catalog_all.json` + `guide.md` + `palettes.json` + 当前整套 `manifest.json` + 全部引用素材），无需逐页导出；逐页 `catalog_<page>.json` 仅备用。导回走整包 ZIP/JSON 预览（B/C 当前都是整包替换，仍缺 merge/剪贴板小补丁）。
- 不要用生产代码里的测试环境判断（曾用 `Class.forName("org.robolectric...")`，已撤）。
- 3D/∞/Interior Mapping 是未来方向；莱茵生命 ∞ 盒子复刻由另一子代理负责，本主线只做接口/数据配合。
- 文档必须“先删旧/重复再写新”，不要把新结论堆到文末或另开平行文档；本次已完成第一轮文档去重（见文末索引）。

## 最近完成（摘要，B168→B177）

- **B168–B173**：动态图格式统一（WebP/APNG 文件头识别、API28+ 动画）；音频卡片/录音；文字排版自检；排版内核阶段 0–4（`RegionGeometry/XSpan`、`MediaOutline`、轮廓逐行绕排、小数行、光标/选区/媒体接入、fuzz，默认 `LEGACY_RECT`）；UI 自由度收尾（卡片 PageSpec/nativeShell、look 迁移、TextDefaults 状态机、引用/分割线/缩进/折叠/下划线）；自动可读性纸底；音频条 5 槽 `UiAudioBarSpec`；全局点击音（`ClickSoundRuntime` + `UiClickSoundSpec`）。
- **B174**：笔记外观→排版（实验）→「按形状绕排」UI 开关（`Settings.contourLayoutEnabled` → `POLYGON_V2` + `useDisplayShapeContour`，默认关）；页面结构编辑器新增卡片背景媒体（图片/动态图/视频 → 根 Styled `imagePath`/`videoPath`，`card.media` 暂不支持）。
- **B175**：点击音效默认关；动态图壁纸矩阵修复；首页视频壁纸自动开声 + 横向平移滑条；`insertMedia` 吃掉 suffix 前导换行（消多余空行）；`fitOnLine` 文字行右侧不按行高硬缩；全屏视频先 show 再 setVideoPath + 黑状态栏/隐藏系统栏。
- **B176**：修 B174 反馈 #5（虚拟光标贴媒体槽删媒体后回到原文字插入点，不再跑行最左）与 #8（下一行最左/跨流块首退格先导航到上一视觉行末尾或右侧媒体光标槽，再按一次才删媒体）；补 `MediaDeleteFlowTest` 回归。注意：B176 里误做的“C 单页导出/按页合并导入”已在 B177 撤回。
- **B177**：路线 C 重做为**全页面 AI 数据包**：C 入口一键导出 `ui_all_pages_ai_pack.zip`（`catalog_all.json` + `guide.md` + `palettes.json` + 当前整套 `manifest.json` + 全部引用素材；`ui/UiAllPagesPack.kt` + `UiPackZip.exportPack`）；C 导入自动识别 ZIP/JSON 走整包预览；保留单页目录备用；保留 B176 两条修复。
- **B178**：修 `UiHitOverlay` 触摸旁路：只有改绑 `actionId` 或独立 `hit` 的 override 才截触摸，纯视觉覆盖（`visual.shapeStyle/textStyle/图片`）把触摸留给原 View，修复“导入全控件视觉覆盖包后设置页不能滚动/像卡死”。
- **B179**：新增 `UiFullReset.resetAll` 完整恢复默认：UiPack 先备份再清空 + SkinStore 色槽/形状/效果/组件 + 主题回默认纸色 + 字体/字号/笔画/音频条/燃烧音效/点击音路径 + 首页所有页/设置页/面板壁纸 + 旧 UiEdit 与布局方案；设置页「恢复默认界面 / 主题」（旧“清空全部界面自定义”按钮）与 `UiResetDialog`“恢复全部”、UiEditor「重置全部 UI 覆盖」统一走它。补 `UiFullResetTest`。
- **B180**：修标点回挂：`StreamLineShaper` 行尾挂出标点槽总宽限制为最多一个标点宽度，连续 `。。。` 只有第一个可挂出，其余回到下一行；下一行宽度/光标槽保持正常（Q11）。补 `PunctuationHangLayoutTest` 回归。

## B174 用户测试 10 条 / 旧 39 条

- B174 10 条：1/2/3/4/9 已在 B175 改；5/6/7 部分（前导空行、右侧高度）；8 下一行最左退格已在 B176 改核心；10 是对自定义形状的肯定。**B175/B176 的修复都只到代码+测试层，尚未真机复测**。
- 旧 39 条：代码层面 39/39；7 条仍待真机确认：13 返回层级、18 空文档退格、19 视频燃烧帧、29 壁纸顺序、31 燃烧删文字、34 音频燃烧占位、38 回车空行。

## 第一阶段（2D UI 系统）剩余

1. 页面覆盖：笔记主体、首页动态卡片画布仍原生；设置页 `look.lookbar` 是外壳+原生内嵌；15 张 nativeShell 卡内部仍原生。
2. 控件登记/动作表：全 App 稳定 controlId/actionId 仍需清零；`dialog.color_palette` 仍 PageSpec 外壳 + NativeSlot。
3. 自由布局/判定/表面：zIndex 只命中不绘制；锚点/响应式偏旧 UiEdit；壁纸/纸张/卡片/面板 Surface 未统一。
4. A/B/C：C 全页面包/B 整包已有；仍缺剪贴板小补丁、merge/补丁导入。
5. 旧 B94 真机回归清单已归档（`docs/archive/2026-12-31-第一阶段真机回归清单-B94.md`），需要时按当前 B177 功能重列再跑。

## 已知边界 / 风险

完整清单见 `docs/00-当前事实.md` 手写区；重点：笔记主体未 PageSpec 化；轮廓开关默认关且命中/选择仍矩形、`customShapePath` 不绕排、洞不持久化、一行单 span；卡片背景媒体 `card.media` 不支持、nativeShell 内部可能盖住背景；撤销栈只在内存；老笔记文本不能丢。

## 实用经验 / 技巧 / 过去走的歪路

### 实用技巧
- **读代码先看地图**：`python3 tools/code_map.py --file <大文件>` 再 grep/sed 定位；不要整段读 5000 行 Activity。
- **测试分层**：先跑目标测试类，再批量收口/完整套件；改完代码 `gen_facts.py` → `check_docs.py`。
- **拆分文本块**：`insertMedia/splitOverflow` 生成 suffix 必须 `suffix.copy(id = 新 id)`；媒体插入若 suffix 以 `\n` 开头要吃掉一个前导换行。
- **媒体形状/排版**：显示形状（绘制裁切）与占位框（排版/命中/选择/面积）分离；轮廓开关 `Settings.contourLayoutEnabled()` 默认关。
- **动态图**：GIF/动态 WebP/APNG 需 API28+；按文件头嗅探；动态壁纸矩阵等 intrinsic 尺寸可用后再设。
- **测试隔离**：Robolectric 测试必须清 `Settings` prefs、UiPack、Repo、`ClickSoundRuntime/UiClickSound` 等静态状态。
- **文件 vs 剪贴板**：AI 主题包走文件（pack.json/pack.zip），剪贴板只做小补丁。

### 过去走的歪路（别重复）
- 不要在生产代码里写“检测 Robolectric/测试环境”（已撤，改 SoundPool 懒加载）。
- 不要把小功能专门开新子代理；不要把系统合完才第一次跑全量测试；不要追着云端 Robolectric 网络失败反复 push，先看日志确认环境问题。
- 不要用“行高限高”把右侧图片缩成文字大小；不要坚持旧有限矩形 `home`/旧 `MediaFit.fit` 横向跳列。
- 不要把“代码完成”说成“真机完成”；39/39 是代码层，B175/B176 修复仍待真机。
- 不要只往文档里加字：改文档先删旧/重复，再写新；被取代旧稿直接归档。

## 关键文档索引

- `docs/00-当前事实.md`：唯一事实入口 + 稳定边界（优先读）
- `docs/术语表.md`、`docs/代码地图-按系统.md`
- `docs/交互规则/拾念-交互规则总表.md`：行为规则
- `docs/待办需求清单-2026-12-28.md`：现行需求
- `docs/设计规范/`：`手画文字区域架构.md`（核心架构）、`媒体面积与插入位置计算规范.md`、`不规则轮廓排版设计.md`、`标点与字符间距设计-安卓兼容.md`、`UI自由化-控件级皮肤与命中区设计.md`、`3D架构决策-JVM核心与原生渲染.md`、`终局数据与排版模型.md`、`终局与镜头系统.md`
- `docs/清单/`：`卡片PageSpec迁移清单.md`、`弹窗PageSpec迁移清单.md`
- `docs/接口/`：`AI助手接口约定.md`、`主题配置能力盘点-给设计AI.md`
- `docs/交互规则/`：`拾念-交互规则总表.md`
- `docs/archive/`：历史归档（旧待办、旧 B94 回归清单、旧架构纪要、旧主题混搭设计、弹窗旧盘点、3D 研究报告）
- `docs/examples/`、`docs/blackhole-self-lens/`：示例 JSON 与黑洞概念图
