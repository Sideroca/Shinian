# 拾念 · 代码索引 / 模块登记表（schema 与维护规则）

> 状态：现行｜外部代码说明体系的唯一规则入口。描述放外部、按系统/模块分组登记；**不按每个文件建 Markdown、不在源码里塞长说明**。

## 1. 为什么这样做
- 代理/人读一个系统时，先读对应模块 YAML（一个文件看完整模块），需要细节再按入口打开源码；
- 源码只保留正常公共 API KDoc；说明集中在 `docs/code-index/<module>.yaml`；
- 新增/删除/移动源码文件、或职责/入口/不变量改变时，模块登记表必须同步更新——由 `tools/code_index.py` 自动检查，不靠自觉。

## 2. 文件约定
```
docs/code-index/
  README.md            # 本规则（手写，现行）
  INDEX.md             # 人读总索引（自动生成，禁止手改）
  <module>.yaml        # 各系统/模块登记表；文件名 stem == module id
```
- 一个系统/模块一个 YAML；不要按文件拆 md。模块文件必须自带：
  - `module`（稳定 id，英数短横线；与文件名一致，如 `core-ui-data.yaml` → `module: core-ui-data`）；
  - `title`、`status`（`verified` / `partial` / `unverified`）；建议 `verified_against`（如 `B237 / 2027-01-02`）。
- **归属范围** `scope.owns` / `scope.owns_tests`（仓库相对 glob）：
  - 你 owns 的主源码目录里，每个 `.kt` 都要有 `files` 条目；
  - `scope.owns_tests` 里的测试文件必须被 `tests[].paths` 覆盖（测试按模块/测试组登记契约，不必逐个写长文）；
  - 不属于任何模块范围的源码会报 `[unowned]` 警告（`--strict` 变错误，用于最终收口）。

### 模块字段（YAML）
```yaml
module: core-ui-data
title: 通用 UI 引擎 · 数据层（core/ui）
status: verified                 # verified | partial | unverified
verified_against: B237 / 2027-01-02
owner: ui-engine                 # 可选：负责代理/人
scope:
  summary: 1–3 句职责说明……
  owns:
    - app/src/main/java/com/sideroca/shinian/core/ui/**
  owns_tests:
    - app/src/test/java/com/sideroca/shinian/core/ui/**
  excludes: [ …… ]              # 可选
depends_on: [ …… ]               # 允许依赖/依赖方向（模块 id 或外部说明）
forbidden:                       # 禁止依赖方向/边界（人读）
  - core/ui 不得 import android / app / editor
forbidden_imports:               # 可选：机器检查的禁止 import 前缀（警告）
  - android.
  - com.sideroca.shinian.editor.
entry_points:                    # 先读什么
  - app/src/main/java/.../UiControlModel.kt
tests:                           # 测试契约组（覆盖 tests paths）
  - name: UI 数据/补丁/命中
    paths:
      - app/src/test/java/com/sideroca/shinian/core/ui/UiEngineFoundationTest.kt
    contract: 覆盖补丁默认基线/merge-diff、统一命中、容器 controlId/hidden
    notes: unverified 可选
lifecycle: ……                    # 可选：生命周期/关键流程（复杂系统）
flow: ……                         # 可选：端到端数据流/调用链（复杂系统强烈建议写，读一个模块不用翻源码）
impact: ……                       # 可选：改本模块会波及哪些模块/回归
pitfalls:                        # 可选但强烈建议：本模块最常见的错改/反例（改前必读）
  - 不要把 UiHitOverlay 改回会消费触摸的顶层 View，否则滚动会被吃掉
warnings: [ …… ]                 # 可选：模块级提醒
notes: [ …… ]                    # 可选
files:                           # 主要源文件（owns 范围内必须全覆盖）
  - path: app/src/main/java/com/sideroca/shinian/core/ui/UiControlModel.kt
    role: 1–2 句：这个文件为什么存在
    entry: [UiControlOverride, UiControlRegistry, UiControlHitTest]   # 公共入口（类/对象/函数）
    invariants: [补丁空字段跟随默认基线；override 未登记也不丢]       # 关键不变量/数据安全约束
    tests: [UiEngineFoundationTest, UiControlModelTest]              # 相关测试（名称或文件）
    status: verified             # 可选：覆盖模块状态
    verified_against: B237       # 可选
    risk: ……                     # 可选：风险/边界
    pitfalls: [ …… ]             # 可选但强烈建议：该文件最容易改错/误解的点（1–3 条，带后果）
    impact: ……                   # 可选：改这个文件必须连带检查/更新的文件/测试
    split_suggestion: ……         # 可选：巨型/职责混杂文件的拆分建议（本轮不改代码）
    todo: ……                     # 未读/待补时如实写
    notes: ……
```
允许字段以 `tools/code_index.py` 的 `ALLOWED_*` 常量为准；未识别字段只警告。

### 信息密度要求（给写登记表的 AI）
目的：别的 AI 只读登记表 + 少量入口，就能安全改代码，不必被迫通读全文。**宁可每条多写 2–4 行有效信息，也不要写空话漏掉会害人踩坑的约束。** 每个文件条目尽量覆盖：
1. 为什么存在 / 边界（什么不归它管）；
2. 公共入口与主要调用方；
3. 隐藏不变量/数据契约（序列化默认值、旧数据兼容、坐标/单位、顺序、并发、状态机、资源生命周期）；
4. **常见坑**（最容易被改错/误解的 1–3 点 + 错误后果，如破坏旧 JSON、吃掉滚动、丢默认值）；
5. 对应测试/回归契约；
6. 改它必须连带检查什么（如 codec 改字段要迁移 + 往返测试 + 渲染适配）。
不要逐行解释代码；也不要只写“负责 X”这种无法防止踩坑的空话。模块级 `flow/pitfalls` 对跨文件链路尤其重要。`forbidden_imports` 会复用 `tools/code_map.py` 的 imports 扫描给出依赖方向警告（只警告、不阻断）。**不熟就写 `status: unverified` + `todo`，不要编造。**

## 3. 工具用法
```bash
python3 tools/code_index.py check              # 全量检查：schema/重复/缺失/残留/索引新鲜度/超大警告
python3 tools/code_index.py check --strict     # 未归属源码/测试也算错误（最终收口用）
python3 tools/code_index.py index              # 由模块 YAML 重新生成 docs/code-index/INDEX.md
python3 tools/code_index.py index --check      # 只检查 INDEX.md 是否最新
python3 tools/code_index.py lookup --file UiControlModel.kt
python3 tools/code_index.py lookup --module core-ui-data
python3 tools/code_index.py lookup --text 命中区
python3 tools/code_index.py check --base origin/main   # 按 git 改动检查模块登记表是否同步复核
python3 tools/test_code_index.py               # 工具自检/单测（无需 Gradle）
```
- `check` 默认：模块 owns 范围内源码缺条目 / 文件条目残留 / 重复 module 或文件 / INDEX 过期 = 错误；不在任何模块范围的文件 = 警告（`--strict` 变错误）。
- `check --base <ref>`：
  - **新增 / 删除 / 移动/重命名源码或测试** 且对应模块 YAML 未更新 → **错误**（必须同步）；
  - 仅修改已有源码逻辑、模块 YAML 未改 → **警告**（微改可接受；职责/入口/不变量变更请顺手更新）。
- 超大/职责混杂文件只输出警告清单（默认 ≥1200 行，或 ≥600 行且顶层声明 ≥40），不阻断构建；条目里可补 `split_suggestion`。
- 人读总索引 `docs/code-index/INDEX.md` 由工具生成；`check` 会校验它是否最新，禁止手写两份。

## 4. 维护规则（必须遵守）
1. **新增源码/测试文件**：在同一提交里给它所属模块 YAML 加 `files` 条目（或让 `tests[].paths` 覆盖新测试），然后运行 `python3 tools/code_index.py index`。
2. **删除/移动/重命名**：同步删/改对应条目或 glob；`check --base` 会抓残留。
3. **改变职责/公共入口/关键不变量/依赖方向**：更新对应 `role/entry/invariants/depends_on/forbidden/tests` 并更新 `verified_against`；不要只改代码。
4. **没读过/不熟**：`status: unverified` + `todo`，不要编造；之后补。
5. **巨型文件**：只登记职责/边界/拆分建议，本轮不做业务重构。
6. **合并/提交前**：
   - 本地跑 `python3 tools/code_index.py check`（+ `check --base` 如适用）与 `python3 tools/check_docs.py`；
   - CI（`Android APK`）会跑 `tools/check_docs.py`、`code_index.py check`、`code_index.py index --check`、`tools/test_code_index.py`。
7. **模块边界**：一个系统一个 YAML；跨模块依赖写进 `depends_on`，不要复制别系统的文件条目。

## 5. 当前模块（2027-01-02 起）
- UI 引擎/前端负责：`core-ui-data.yaml`、`ui-runtime.yaml`、`ui-editor-pack.yaml`、`appui-host.yaml`、`frontend-root.yaml`；
- 排版/编辑器负责：核心排版/编辑器/画区/媒体/数据/纸底/特效等模块 YAML（按同一 schema 新增；文件名 stem == module id）；
- 新增模块后必须运行 `code_index.py index` 重新生成 `INDEX.md`。

## 主题色维护自检

默认主题已改为茶文化·竹青（11 语义槽）；改默认色/主题槽后运行：

```bash
python3 tools/theme_audit.py --strict --hardcoded
```

它扫描主界面残留的旧默认纸色/旧金色并列出硬编码颜色 top 文件；实验页/黑洞/无限画布/固定调色盘在允许清单里跳过，笔记纸张/正文旧默认与「米白」预设按任务约定保留。
