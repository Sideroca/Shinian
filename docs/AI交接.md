# 拾念 · AI 交接（当前状态 / 2026-12-31 B173）

> 状态：现行交接｜事实以 docs/00-当前事实.md 为准；本文写当前版本、构建、协作纪律、最近完成与下一步。

> **读序**：`docs/00-当前事实.md`（事实入口）→ `docs/术语表.md`（叫法）→ `docs/代码地图-按系统.md`（系统→文件夹）→ `docs/交互规则/拾念-交互规则总表.md`（行为规则）→ 本文 → 其它设计文档。`docs/archive/` 只作考古。
> **文档收尾（每次改完代码）**：`python3 tools/gen_facts.py` → `python3 tools/check_docs.py`；与代码冲突的旧句直接改/删，新增现行文档必须先归档被取代的旧文；历史文件进 `docs/archive/` 并加 `> 状态：历史归档` 横幅。

> 仓库 `/workspace/Shinian`；**B173 / 2.7.36，versionCode 338**；HEAD `f6b61d3`（main，已 push）；完整单测门禁（543 项）CI 已通过。
> 最新已构建 APK：`/workspace/拾念-B173.apk`（28,463,458 bytes，MD5 `7971cde10989b16f1fecf50b14c51786`）；固定链接 `/workspace/update/拾念.apk` 同文件。
> 固定下载链接：`http://127.0.0.1:8080/api/files/path/workspaces/de8485b0-f657-4e9e-b328-31ef7816cddc/files/update/拾念.apk`
> **构建（Codespace billing 402 已不可用，改 GitHub Actions）**：
> - 推 main 自动触发 `Android APK`（core 测试 + assembleDebug）与 `Build APK`（上传 release latest）。
> - 看结果：`export GH_TOKEN=$(cat /workspace/.keys/github_token); GH=/workspace/.tools/ghcli/bin/gh; $GH run list -R Sideroca/Shinian --limit 10`；`$GH run watch <id> -R Sideroca/Shinian --exit-status`。
> - 取 APK：`curl -L --retry 2 -o /workspace/拾念-Bxxx.apk "https://gh-proxy.com/https://github.com/Sideroca/Shinian/releases/download/latest/Shinian.apk"`，再 `cp` 到 `/workspace/update/拾念.apk`。
> - 推送 main：`GIT_SSH_COMMAND="ssh -i /workspace/.keys/shinian_deploy -o IdentitiesOnly=yes -o StrictHostKeyChecking=no -o UserKnownHostsFile=/tmp/known_hosts_shinian" git push origin main`
> - 子代理纪律：**同时最多 4 个子代理在跑**（用户 2026-12-31 定；超过先等收尾，不要硬开）；只可 stop 禁止删除会话；**优先复用旧子代理，不要随便开新会话**：任务来了先 `rikka_bus.py ls` 找最贴近的旧窗；只有确实没有可用旧窗才新建；唤醒前先发停手后的变更摘要让其先检查；子代理必须在独立 worktree/branch 工作、不碰 main，完事只回传分支/commit/测试，主窗 review → merge/cherry-pick → 构建 → stop。当前 4 个运行中（2026-12-31 起并发不再设固定上限）：`子·文字排版修正·1231`（089fe232，括号/#11/#9）、`子·媒体流修正·1231`（276e85e2，#1/#6/#8/#10+选区禁插媒体）、旧 `子·UI自由度·1230`（504e2de5，新任务 S/阴影长按卡+样式审计）、旧 `子·媒体形状判定·1230`（2494626b，新任务视频卡片两页/自定义多边形点编辑器）。旧分支均已合并 main：UI `e74ce69+27e28ab`、媒体形状 `3e38a4e+a830315`。

## 用户偏好 / 协作方式

- 中文交流，称 AI「小鲸鱼」；禁用「铁律」；用户不是程序员，少术语，讲“用户会看到什么/怎么操作”。
- 纯本地离线、无账号/云同步、不因体积削弱功能、三键导航；不调用其他模型 API、不用本地小模型；不降分辨率/效果。
- 老笔记文本绝不能丢；旧结构/样式可接受变化；每条 bug 尽量留纯 JVM 最小复现测试；源码按系统归文件夹（见代码地图）。
- 用户不要求每批都立刻真机测试；先完成第一阶段（2D UI 系统）再集中回归。但当前已打出可装的 APK，用户有空会真机验。
- **表格近期不做**；**无限画布先别动**；**实验室 6 个入口不删、不改功能，只收纳/排除在工作量之外**（以后可移到 `labs/` 但入口保留）。
- 打包策略：批量收口后统一 build/更新 `/workspace/update/拾念.apk` + 交接；不要小改一版就打一版。
- 读大文件先 `python3 tools/code_map.py --file <path>`；不要通读几千行 Activity。
- 不要编造“已完成”：当前还有大量“待真机”的项，见下。

## 终局愿景（不要忘）

- 六主件：逻辑稿 Article → 排版几何 → 编辑交互/IME → 空间/镜头 → 渲染/媒体 → 外观/AI。
- **UI 自由化**：controlId/actionId 稳定；外观任意图不裁剪/多状态/fit/tint/shapeStyle/textStyle/spriteSheet/lottie/video/effectJson；独立命中区；可拆/隐藏/重绑动作；壁纸/纸张/卡片/面板都是 Surface；运行时改 UI 不重新打包。
- **PageSpec 页面树**：AI 写 `UiPack.pages[page]` 改层级；PageSpec/控件/动作/命中/主题渲染后端无关；Android 2D 只是后端之一，未来 3D 用同一份数据。
- **阶段 A（2D UI 系统）先 100% 再阶段 B（3D）**；3D 先首页卡片房间/传送门，正文编辑仍 2D。
- 设计约束 §14：PageSpec 不绑定 Android View、不存屏幕像素、支持 backend 接口/ContentSlot/Repeat/动作表/校验/恢复/预览。

## 最近完成（2026-12-30，B163→B167）

- **媒体插入求解器进 core**：`core/media/MediaPlacementSolver.kt` + `MediaInsertionAnchorResolver`（宽度优先/等比/只向下/空行规则 A/无光标不插入/字间推挤特例/列范围 hasTextBelow），`ShinianEditorView.mediaInsertionPlacement` 只适配；旧 `MediaFit.fit` 不再参与插入。
- **文字流安全**：`StreamHome` 降级为列偏好 + 起始 y（无限 y，旧 `homeY1` 不再截断）；全页底部 overflow 兜底（换行符不算丢字）；同一流内选区和删除按流顺序、跨块只删 ranges/mediaIds；虚拟光标退格不跳远；IME 桥补 composing/选区/删除；fuzz 抓到并修了 `insertMedia/跨页切分 suffix 块 id 未改`（prefix/suffix 撞 id）这个严重 bug。
- **测试地基**：`EditInvariants`（validate/文字覆盖/光标可解析/选区/媒体合法性）+ `EditorFuzzTest` 固定种子长序列；CI 的 Android APK 流程跑 `core.*` 测试并失败时打印 XML 摘要。
- **纸底**：手动纸底改为连续行合并 + 旧 `PaperBackdropPainter.drawFeathered` 羽化；单击纸底立即应用、默认色跟随 `Settings.paperColor("note")` 不再写死黄色；参数卡长按可调。**自动可读性纸底仍未接 Flow 编辑器**。
- **字号/默认值**：A+/A- 合并成「字号」单按钮 + 预设/滑条/px/恢复初始/设为默认；`TextDefaults` 持久状态机（字号、透明度）在新输入文字生效、重启保留；其它按钮默认值仍是参数种子。
- **无限画布**：`SceneStore` 按画布分文件 `canvas_<id>.json` + `scene_index.json`（旧 `final_scene.json` 迁 legacy）；zIndex 落盘、拖动抬到最前；删除选中文章；singleTop/CLEAR_TOP/onNewIntent 减嵌套。
- **其他 bug 修复**：括号自动配对（居中/越过右括号/空对退格整对删）；首页唯一加号（新建页面并入菜单）；弹窗卡片不再全屏（PageSpec dialog 宽 360dp + bg_card）；字符间距不再长按自动弹；有选区键盘不在也显示底部面板；区域框应用立即预览；燃烧位图不再整屏缩放、视频燃烧用缓存帧；音频条去通用底/占位符改 ♪；纸底/主题/手柄；首页壁纸 `onResume` 最后 applyLook（#29 疑似根因）；选区手柄可自定义（水滴/圆点/竖条/导入图片 + 搜索）。
- **子代理第一批/第二批（已合并）**：
  - 媒体形状：`MediaGeometry` 拆显示框 vs 占位/判定框（6 形状 + 参数/CUSTOM Path/多边形；占位可覆盖/固定；排版/命中/选择/避让/面积全用占位框；渲染裁切不拉伸；旧数据默认不变；`MediaPlaceholderShapeTest` + fuzz 形状随机）。
  - UI 自由度：`look.settings_bg` 从 NativeSlot 迁 PageSpec（pill/dangerEntry/Switch/Styled + stable controlId）；`UiPageSpecMigrations` 旧 look NativeSlot 自动迁移；`home_ambient/audio_link/pan_speed` 弹窗 PageSpec 化；`UiCardSpecs` + `UiCardHost` 卡片 PageSpec 契约，已迁 7 张卡（paper/font_size/bold/italic/alpha/quote/para_gap）；`UiUiFreedomTest`、示例包；卡片迁移清单 `docs/卡片PageSpec迁移清单.md`。
- 文档纪律：`docs/00-当前事实.md`（唯一事实入口 + 自动事实区）、`术语表.md`、`代码地图-按系统.md`、`archive/`、`tools/gen_facts.py`、`tools/check_docs.py`；按系统文件夹：`core/media`、`fx`、`paper`。

## 39 条 bug 当前进度（不含以后新发现的）

- **代码层面已完成 39/39**（2026-12-31）：
  - 32 条代码+测试完成：1、2、3、4、5、6、7、8、9、10、11、12、14、15、16、17、20、21、22、23、24、25、26、27、28、30、32、33、35、36、37、39
  - 7 条代码已改、待真机确认：13、18、19、29、31、34、38
- **完全没动 0/39**
- 说明：1/15/22 由排版内核阶段 3（光标槽/选区端点/媒体删除后光标归一化 + CaretSlotsModelTest）完成；9 自动可读性纸底已接 Flow 编辑器；11/27/28 卡片 18 项 + 设置页 lookbar 外壳/controlId + 控件可改；12 TextDefaults 默认状态机扩展；32 音频条 5 槽配色。13/18/19/29/31/34/38 代码早已修，等最终包真机确认。

## 第一阶段（2D UI 系统）剩余（按 docs/UI自由化 §13）

1. **页面覆盖补齐**：笔记主体（FinalEditActivity/ShinianEditorView 的 chrome/选择条/工具面板）、首页动态卡片画布仍是原生；设置页只剩 `look.lookbar` 一个 NativeSlot；`HomePageSpec` 已接 search/fab/pagebar/topbar/search 切片。
2. **控件登记 + 动作表清零**：全 App 每个按钮/表面稳定 controlId，旧 lambda 包 actionId，支持状态/禁用/重绑；目前只部分。
3. **自由布局/判定/表面**：zIndex 只影响命中不改绘制层叠；锚点/响应式/自由位置仍偏旧 UiEdit；首页壁纸/页面底色/笔记纸张/卡片底/面板底未统一进同一 Surface 目录。
4. **批量 A/B/C + 旧数据迁移 + 真机回归**：A 模板/B ZIP/C AI 目录+pack.json 已有基础；旧 ThemeMix/UiEdit/SkinStore 迁移需清理；**247 条真机回归清单一直未系统跑**。
5. 外部 AI 主题包下一步：聚合全 App `catalog_all.json` + `AI-README` 的“AI 工作包 zip”一键导出、剪贴板一键复制/粘贴导入、merge/补丁导入（当前 `UiPackStore.importPackJson` 是整包替换）；已 PageSpec 化页面/cards 自动进 catalog。

## 未完成/已知风险（交接必看）

- `docs/00-当前事实.md` 手写区是当前边界，读它优先于旧文档。
- 旧 `UiPack.pages.look` 中的 NativeSlot 会自动迁移成新 PageSpec（若仍残留 `look.lookbar` 保留）；旧 `UiPack.pages[dialog.look.home_ambient/audio_link/pan_speed]` 若保存过 NativeSlot("body") 仍走旧原生兜底。
- 旧笔记 `MediaShape.CIRCLE` + `shapeAspectRatio=0` 仍按旧椭圆渲染；新卡片选“圆形”会写 aspect=1 正圆。显示框可溢出占位框（允许，提示/对齐按钮在卡片）。
- 撤销栈只在内存；`onArticleChanged` 立刻自动保存；离开/重建后撤销不可用；保存前有“文字骤减留底到 pre_shrink_backup”+日志。
- 实验室 6 个（LayoutPreview/GlowLab/ReadabilityLab/Experiment/InfinityProto/HoleVideoProto）保留原入口与代码，不纳入 UI 主线；后续可收纳到 `labs/` 但不删入口。
- 子代理 worktree 可复用但需先 reset/continue；不要删除子代理会话，只 stop。

## 关键文档索引

- `docs/00-当前事实.md`：唯一事实入口 + 手写边界（**优先读**）
- `docs/代码地图-按系统.md`：系统 → 文件夹 → 入口文件
- `docs/术语表.md`：唯一叫法（TextStream/TextRegion/StreamHome/纸底 paper/参数卡/弹窗/面板/选区手柄…）
- `docs/媒体面积与插入位置计算规范.md`：媒体插入唯一公式（空行规则 A、无光标拒绝）
- `docs/卡片PageSpec迁移清单.md`：卡片 PageSpec 迁移进度
- `docs/交互规则/拾念-交互规则总表.md`：用户确认的交互行为
- `docs/UI自由化-控件级皮肤与命中区设计.md`：阶段 1 定义（§13）
- `docs/主题配置能力盘点-给设计AI.md`、`docs/AI助手接口约定.md`、`docs/弹窗PageSpec迁移清单.md`
- `docs/archive/`：旧日期快照/子代理结果（只考古）
