# 拾念 · AI 交接（当前状态 / 2027-01-02 B221）

> 状态：现行交接｜事实以 `docs/00-当前事实.md` 与仓库代码为准；本文只写当前版本、构建、已完成主干、已知遗留、下一步与文档索引。
> 读序：`docs/00-当前事实.md` → `docs/术语表.md` → `docs/代码地图-按系统.md` → `docs/code-index/INDEX.md`（文件级职责/入口/不变量/测试唯一登记；schema 见 `docs/code-index/README.md`）→ `docs/设计规范/手画文字区域架构.md` → `docs/待办需求清单-2026-12-28.md §4.6` → 本文。
> 文档纪律：代码改动后运行 `python3 tools/gen_facts.py` → `python3 tools/check_docs.py`；旧稿归档到 `docs/archive/` 并加历史横幅，不留平行现行稿。

## 版本 / APK

- 仓库：`/workspace/Shinian`；当前 `HEAD = 7d7e496`（B221 / 2.7.84）。
- 最新 APK：`/workspace/拾念-B221.apk` == `/workspace/update/拾念.apk`（28,808,778 bytes，SHA-256 `59af56af54f5a41ebada9fc0959e0a246971d40d63810cc54c40998615b52e90`）。
- 固定下载：`http://127.0.0.1:8080/api/files/path/workspaces/de8485b0-f657-4e9e-b328-31ef7816cddc/files/update/拾念.apk`
- B221 CI：Build APK 成功；Android APK 全量单测+构建遇 Robolectric 拉取网络抖动，rerun 后通过。
- 构建：push main 触发 GitHub Actions；新包下载 `https://gh-proxy.com/https://github.com/Sideroca/Shinian/releases/download/latest/Shinian.apk` 后覆盖 `/workspace/update/拾念.apk`。

## 当前已完成主干（B193–B221）

- **手画文字区域核心架构（FlowRegion）**：`core/flow/FlowRegion/FlowGraph/SketchRegularizer/FlowRegionCodec/FlowLayoutEngine/FlowBreakMaintenance/FlowAnchorPlan/FlowMediaConflict/FlowPageAdapter/FlowCommandHandler/FlowBlockRegionMaintenance/FlowRegionLineGrid`。
  - 一个原始真相 + 逻辑/视觉两层派生；媒体表现形状 `MediaFootprint` 与文字区域 `FlowRegion` 独立，媒体不挤压文字；`SimpleMediaAreaSolver` 不因 flow 修改。
  - 默认自然流（左上→右下），可选锚点 order 认领同行区间 + 未认领自然尾，非法锚点不静默回退；起点/终点独立。
  - 多 span/run、跨块、lineIndex/runIndex、FlowBreak 结构断点、pending/overflow、AUTO_GROW extension、ghost line/caret；`FlowEditRules`/精准 `hitCaretAt`/run 内任意 offset。
  - 真实页面 adapter：`FlowPageAdapter` 按 FlowGraph sequences 分 story（不再 flatten）、显式 `Article.flowBlockRegions` 归属、媒体真实 footprint → flow 行/字符 → 区域空白命中；旧渲染/选区/IME 复用；空区域输入建块/流/undo；已有文字输入 streamId 回退。
  - 画区 UI：面板「画区」点按矩形拖画；长按菜单矩形 / 多边形点按加点闭合 / 放置流动锚点（行网格吸附、order、编号）；锚点错误/pending 诊断提示。
  - AI 同源命令：`FlowCommandHandler` 的 `flow.state/list/layout/create_region/update_region/delete_region/set_order/set_anchors/create_anchor/assign_block/set_caret` 已接 App AI、FinalEditActivity.aiAction/aiState、AiApiServer capabilities；`EditorSession.revision` 单调、写命令支持 `expectedRevision`、`setFlowRegionOrders` 原子一次 undo；改形状旧锚点默认 strict 拒绝/显式 drop。
- **媒体/排版**：`MediaFootprint` 统一形状轮廓（渲染/命中/视频 GIF 裁剪同源）；旋转只视觉不改占位框；静态媒体在文字上、编辑辅助层 `EditorChromeView` 永远在媒体上；`SimpleMediaAreaSolver` 单向几何 + 2dp/4dp 保护；媒体拖拽/缩放 `MediaCollisionSolver`；Q24/A7–A9 等旧 bug 已修；视频自然尺寸 normalize 一次；全屏视频 TextureView 黑底修复。
- **其他已落地**：首页卡片每卡形状/圆角与取景比例、字色 Canvas 色板、字号默认状态机、大空格、卡片透明 28%、全屏横竖屏按钮、自动备份存储止血、UI 引擎 `UiAppHost` 边界/核心解耦、`core/proto` v3 原型不接主线。
- **B221 新增纯核心（尚未接 UI/排版/渲染）**：
  - `SketchCorrection.kt`：FILL / POLYGONIZE / RAW 三档手绘纠正 + sourceStroke/面积；
  - `FlowFrame.kt` + FlowRibbonPath：任意角度/竖排/古式竖排/弯曲 ribbon 数学；
  - `MediaClipShapeOps.kt`：复用 `MediaFootprint` 的媒体画形操作（裁入占位框/归一化/预设/洞/面积）。

## 已知遗留 / 下一步优先

1. `deletePage` 尚未删除/前移 `flowRegions.pageIndex`（并检查 flowBlockRegions/flowBreaks/media/streams 页号一致）。
2. `splitOverflowToNextPage` 尚未映射 FlowBreak（以及 flowRegions/flowBlockRegions 的跨页语义）。
3. 三块新核心尚未接入：`SketchCorrection` 接 FlowRegion 数据/画图 UI；`MediaClipShapeOps` 接 `MediaFootprint` 统一链；`FlowFrame` 晚一档，先保持默认水平 frame。
4. 画区 UI 仍缺：顶点拖拽/删点、区域移动缩放、锚点拖动/删除/重排、区域 order/链接、隐藏顶点、extension 调整、块归属选择；三档纠正 UI 未做。
5. Flow 页真实交互仍需真机验收：多边形/锚点、已有文字输入/退格/选区/IME、多 run 选区、合并块/删块归属、删页/拆页、媒体重叠提示、旧笔记打开。
6. AI 命令层：未实现/未宣传 `flow.set_markers/hidden_vertices/clear_breaks/sanitize`、`media.set_clip_shape/draw_clip_shape`；全按钮 CommandBus 平权仍目标；外部 API 安全（token/来源）与危险命令可撤销待补；`revision` 单操作多 copy 会多步增长但协议只比较等/过期。
7. Flow 页自身仍需防“最小归属规则”边界：普通流无显式归属时按顺序分配、一个 story 多 region/多块、选区跨 story、FlowFrame 任意流向未接。
8. 旧文档/设计口径：`docs/待办需求清单` §4.6 是路线图（含 FlowFrame/FILL/AI 同源），不要当下一批全做；旧交接已归档 `docs/archive/2027-01-01-AI交接-B177.md`。

## 关键系统入口（文件级索引统一看 `docs/code-index/INDEX.md`，本节只留系统级入口）

- 纯 JVM core：`core/flow/*`、`core/edit/EditorSession.kt`、`core/layout/LayoutModels.kt`、`core/model/Article.kt`、`core/model/MediaFootprint.kt`、`core/media/SimpleMediaAreaSolver.kt`
- Android：`editor/ShinianEditorView.kt`、`EditorPageRenderer.kt`、`EditorChromeView.kt`、`FinalEditActivity.kt`、`AiApiServer.kt`
- 文档：`docs/00-当前事实.md`、`docs/代码地图-按系统.md`、`docs/设计规范/手画文字区域架构.md`、`docs/待办需求清单-2026-12-28.md §4.6`、`docs/术语表.md`
- 归档：`docs/archive/2027-01-01-AI交接-B177.md`；`docs/archive/` 其余历史稿只作考古

> 注：更详细的主 AI 压缩恢复摘要保存在 `/workspace/工作区信息/主AI交接-2027-01-02.md`；若与本文/仓库冲突，以仓库代码与 `docs/00-当前事实.md` 为准。
