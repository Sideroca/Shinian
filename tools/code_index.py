#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""拾念代码索引 / 模块登记表工具。

设计目标（见 docs/code-index/README.md）：
- 登记表按系统/模块放 docs/code-index/<module>.yaml，描述放外部，不按文件建 md；
- 扫描 app/src/main|test/java 的 Kotlin 源码 vs 登记表：
  * 模块 owns / owns_tests 范围内的新增未登记文件 -> 错误；
  * 文件条目的删除/移动残留 -> 错误；重复 module / 文件 / 模块 yaml 名 -> 错误；
  * 模块范围外未归属文件 -> 警告（--strict 变错误，便于逐步收口）；
  * 超长/职责混杂文件 -> 警告清单（不阻断）；
- 生成人读总索引 docs/code-index/INDEX.md（唯一生成来源是模块 yaml，不手写两份）；
- 查询：--file / --module / --text；
- 变更检查：--base <git ref>，新增/删除/移动源码必须同步复核/更新对应模块登记表；
  仅修改逻辑的微改只警告，不强制每个小改都重写说明。
"""
from __future__ import annotations

import argparse
import fnmatch
import json
import os
import re
import subprocess
import sys
from collections import defaultdict
from pathlib import Path

try:
    import yaml  # PyYAML；CI 会在缺失时安装
except Exception as e:  # pragma: no cover
    print("code_index 需要 PyYAML：请先运行 `python3 -m pip install pyyaml`（或系统包 python3-yaml）", file=sys.stderr)
    raise SystemExit(2)

HERE = Path(__file__).resolve().parent
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))
import code_map  # 复用现有 main/test 结构扫描（package/imports/顶层 symbols/行数）

ROOT_DEFAULT = Path(__file__).resolve().parent.parent
INDEX_DIR_REL = "docs/code-index"
INDEX_MD_REL = "docs/code-index/INDEX.md"
MAIN_PREFIX = "app/src/main/java/"
TEST_PREFIX = "app/src/test/java/"
STATUSES = {"verified", "partial", "unverified"}
ALLOWED_MODULE_KEYS = {
    "module", "title", "status", "verified_against", "scope", "depends_on",
    "forbidden", "entry_points", "tests", "files", "lifecycle", "flow",
    "warnings", "notes", "owner", "forbidden_imports", "pitfalls", "impact",
}
ALLOWED_FILE_KEYS = {
    "path", "role", "entry", "invariants", "tests", "status", "verified_against",
    "risk", "split_suggestion", "notes", "todo", "depends_on", "pitfalls", "impact",
}
ALLOWED_TEST_KEYS = {"name", "paths", "contract", "notes", "status", "verified_against"}
ALLOWED_SCOPE_KEYS = {"summary", "owns", "owns_tests", "excludes"}


class Issues:
    def __init__(self) -> None:
        self.errors: list[str] = []
        self.warnings: list[str] = []

    def err(self, msg: str) -> None:
        self.errors.append(msg)

    def warn(self, msg: str) -> None:
        self.warnings.append(msg)


def as_list(v) -> list:
    if v is None:
        return []
    if isinstance(v, list):
        return v
    return [v]


def read_text(p: Path) -> str:
    return p.read_text(encoding="utf-8", errors="replace")


def rel_posix(root: Path, p: Path) -> str:
    return p.resolve().relative_to(root.resolve()).as_posix()


def match_any(path: str, patterns: list[str]) -> bool:
    return any(fnmatch.fnmatchcase(path, pat) for pat in patterns if isinstance(pat, str) and pat)


def model_glob(pattern: str) -> str:
    return pattern.replace("**/", "*/").replace("**", "*")


def match_any(path: str, patterns: list[str]) -> bool:  # noqa: F811
    for pat in patterns:
        if not isinstance(pat, str) or not pat:
            continue
        if fnmatch.fnmatchcase(path, pat) or fnmatch.fnmatchcase(path, model_glob(pat)):
            return True
    return False


def discover_kotlin(root: Path) -> tuple[list[str], list[str]]:
    main: list[str] = []
    test: list[str] = []
    for p in code_map.iter_kotlin_files(str(root), include_tests=True):
        rel = Path(p).resolve().relative_to(root.resolve()).as_posix()
        (test if rel.startswith(TEST_PREFIX) else main).append(rel)
    return sorted(main), sorted(test)


def module_yaml_files(root: Path) -> list[Path]:
    d = root / INDEX_DIR_REL
    if not d.exists():
        return []
    out = []
    for p in sorted(d.iterdir()):
        if p.is_file() and p.suffix.lower() in (".yaml", ".yml"):
            if p.name.startswith("_"):
                continue
            out.append(p)
    return out


class Module:
    def __init__(self, path: Path, data: dict):
        self.path = path
        self.rel_path = ""
        self.data = data
        self.id = str(data.get("module", "")).strip()
        self.title = str(data.get("title", self.id)).strip()
        self.status = str(data.get("status", "partial")).strip()
        self.verified_against = str(data.get("verified_against", "")).strip()
        scope = data.get("scope") if isinstance(data.get("scope"), dict) else {}
        self.summary = str(scope.get("summary", "")).strip()
        self.owns = [str(x) for x in as_list(scope.get("owns"))]
        self.owns_tests = [str(x) for x in as_list(scope.get("owns_tests"))]
        self.excludes = [str(x) for x in as_list(scope.get("excludes"))]
        self.depends_on = [str(x) for x in as_list(data.get("depends_on"))]
        self.forbidden = [str(x) for x in as_list(data.get("forbidden"))]
        self.forbidden_imports = [str(x) for x in as_list(data.get("forbidden_imports"))]
        self.entry_points = [str(x) for x in as_list(data.get("entry_points"))]
        self.files = [x for x in as_list(data.get("files")) if isinstance(x, dict)]
        self.tests = [x for x in as_list(data.get("tests")) if isinstance(x, dict)]
        self.warnings = [str(x) for x in as_list(data.get("warnings"))]
        self.notes = [str(x) for x in as_list(data.get("notes"))]
        self.lifecycle = data.get("lifecycle")
        self.flow = data.get("flow")
        self.pitfalls = [str(x) for x in as_list(data.get("pitfalls"))]
        self.impact = data.get("impact")
        self.flags: list[str] = []

    def fields(self) -> dict:
        return self.data


def load_modules(root: Path, issues: Issues | None = None) -> list[Module]:
    own_issues = issues is None
    if issues is None:
        issues = Issues()
    mods: list[Module] = []
    seen_ids: dict[str, str] = {}
    d = root / INDEX_DIR_REL
    for p in module_yaml_files(root):
        rel = rel_posix(root, p) if p.resolve().is_relative_to(root.resolve()) else str(p)
        try:
            data = yaml.safe_load(read_text(p))
        except Exception as e:
            issues.err(f"[schema] {rel}: YAML 解析失败：{e}")
            continue
        if not isinstance(data, dict):
            issues.err(f"[schema] {rel}: 根必须是 mapping")
            continue
        unknown = set(data.keys()) - ALLOWED_MODULE_KEYS
        if unknown:
            issues.warn(f"[schema] {rel}: 未识别顶层字段 {sorted(unknown)}")
        m = Module(p, data)
        m.rel_path = rel
        if not m.id:
            issues.err(f"[schema] {rel}: 缺少 module")
            continue
        if p.stem != m.id:
            issues.err(f"[schema] {rel}: 文件名 stem `{p.stem}` 应与 module `{m.id}` 一致")
        if m.id in seen_ids:
            issues.err(f"[schema] 重复 module id `{m.id}`：{seen_ids[m.id]} 与 {rel}")
        else:
            seen_ids[m.id] = rel
        if not m.title:
            issues.err(f"[schema] {rel}: 缺少 title")
        if m.status not in STATUSES:
            issues.err(f"[schema] {rel}: status 必须是 {sorted(STATUSES)}，实际 `{m.status}`")
        if not m.summary:
            issues.err(f"[schema] {rel}: 缺少 scope.summary")
        if not m.files:
            issues.warn(f"[schema] {rel}: 没有 files 条目")
        unknown_scope = set((data.get("scope") or {}).keys()) - ALLOWED_SCOPE_KEYS if isinstance(data.get("scope"), dict) else set()
        if unknown_scope:
            issues.warn(f"[schema] {rel}: scope 未识别字段 {sorted(unknown_scope)}")
        # 校验文件条目
        seen_paths: dict[str, str] = {}
        for i, f in enumerate(m.files):
            fpath = str(f.get("path", "")).strip()
            if not fpath:
                issues.err(f"[schema] {rel}: files[{i}] 缺少 path")
                continue
            if not str(f.get("role", "")).strip():
                issues.err(f"[schema] {rel}: {fpath} 缺少 role")
            if guess_dup := seen_paths.get(fpath):
                issues.err(f"[schema] {rel}: 文件重复登记 `{fpath}`（{guess_dup} 与 files[{i}]）")
            seen_paths[fpath] = f"files[{i}]"
            fstatus = str(f.get("status", m.status)).strip()
            if fstatus not in STATUSES:
                issues.err(f"[schema] {rel}: {fpath} status 非法 `{fstatus}`")
            unk = set(f.keys()) - ALLOWED_FILE_KEYS
            if unk:
                issues.warn(f"[schema] {rel}: {fpath} 未识别字段 {sorted(unk)}")
        for i, t in enumerate(m.tests):
            if not str(t.get("name", "")).strip():
                issues.err(f"[schema] {rel}: tests[{i}] 缺少 name")
            paths = as_list(t.get("paths"))
            if not paths:
                issues.err(f"[schema] {rel}: tests[{i}]（{t.get('name', '')}）缺少 paths")
            for pat in paths:
                if not str(pat).strip():
                    issues.err(f"[schema] {rel}: tests[{i}] 有空 path")
            unk = set(t.keys()) - ALLOWED_TEST_KEYS
            if unk:
                issues.warn(f"[schema] {rel}: tests[{i}] 未识别字段 {sorted(unk)}")
        mods.append(m)
    mods.sort(key=lambda m: m.id)
    return mods


def file_entry_map(mods: list[Module]) -> dict[str, list[tuple[Module, dict]]]:
    out: dict[str, list[tuple[Module, dict]]] = defaultdict(list)
    for m in mods:
        for f in m.files:
            path = str(f.get("path", "")).strip()
            if path:
                out[path].append((m, f))
    return out


def modules_for_path(mods: list[Module], path: str) -> list[Module]:
    """显式文件条目优先；其次按 owns / owns_tests 匹配。"""
    fm = file_entry_map(mods)
    if path in fm:
        return [m for m, _ in fm[path]]
    out = []
    for m in mods:
        if path.startswith(TEST_PREFIX):
            if match_any(path, m.owns_tests) or match_any(path, m.owns):
                out.append(m)
        elif path.startswith(MAIN_PREFIX):
            if match_any(path, m.owns):
                out.append(m)
    return out


def check_full(root: Path, strict: bool = False, check_index: bool = True) -> Issues:
    issues = Issues()
    mods = load_modules(root, issues)
    main_files, test_files = discover_kotlin(root)
    fm = file_entry_map(mods)

    # 重复文件条目跨模块
    for path, refs in fm.items():
        if len(refs) > 1:
            issues.err(f"[duplicate] 文件在多个模块登记：`{path}` -> " +
                       ", ".join(f"{m.id}({m.rel_path})" for m, _ in refs))

    # 文件条目：不存在/移动残留
    for path, refs in fm.items():
        if not (root / path).exists():
            for m, _ in refs:
                issues.err(f"[stale] {m.id}: 登记文件不存在（删除/移动后需清理）：{path}")
    registered_main = {p for p in fm if p.startswith(MAIN_PREFIX)}
    registered_test = {p for p in fm if p.startswith(TEST_PREFIX)}

    # 测试组路径
    test_patterns: list[tuple[Module, dict, str]] = []
    for m in mods:
        for t in m.tests:
            for pat in as_list(t.get("paths")):
                test_patterns.append((m, t, str(pat)))
    # 每个模块 owns 范围内必须有 file 条目；范围外未归属给警告
    for path in main_files:
        refs = fm.get(path, [])
        if refs:
            continue  # 已登记（跨模块重复已在上面报）
        owners = modules_for_path(mods, path)
        if owners:
            for m in owners:
                issues.err(f"[missing] {m.id}: 源码未登记（{path}）——请在 {m.rel_path} 的 files 补条目")
        else:
            msg = f"[unowned] 主源码未被任何模块 scope.owns 覆盖且未登记：{path}"
            if strict:
                issues.err(msg)
            else:
                issues.warn(msg)

    for path in test_files:
        if path in registered_test:
            continue
        matched_tests = [(m, t, pat) for (m, t, pat) in test_patterns if match_any(path, [pat])]
        if matched_tests:
            continue
        owners = modules_for_path(mods, path)
        if owners:
            for m in owners:
                issues.err(f"[missing-test] {m.id}: 测试文件未被任何 tests[].paths 覆盖：{path}")
        else:
            msg = f"[unowned-test] 测试文件未被任何模块 owns_tests/tests 覆盖：{path}"
            if strict:
                issues.err(msg)
            else:
                issues.warn(msg)

    # 测试 glob 不匹配任何文件提示（不阻断；便于发现残留）
    for m, t, pat in test_patterns:
        if not any(match_any(p, [pat]) for p in test_files):
            issues.warn(f"[stale-test-glob] {m.id}: tests「{t.get('name', '')}」路径无匹配：{pat}")

    # 依赖方向警告：复用 code_map 的 imports 扫描（只警告，不阻断；模块可用 forbidden_imports 声明）
    for m in mods:
        if not m.forbidden_imports:
            continue
        for f in m.files:
            fpath = str(f.get("path", "")).strip()
            if not fpath or not fpath.startswith(MAIN_PREFIX):
                continue
            fp = root / fpath
            if not fp.exists():
                continue
            try:
                meta = code_map.parse_file(str(fp))
            except Exception:
                continue
            bad = []
            for imp in meta.get("imports", []):
                if any(imp == p or imp.startswith(p) for p in m.forbidden_imports):
                    bad.append(imp)
            if bad:
                issues.warn(f"[dep-direction] {m.id}: {fpath} 依赖了禁止方向的 import：{', '.join(sorted(set(bad)))}")

    # 模块自身 warnings/notes 汇总
    for m in mods:
        for w in m.warnings:
            issues.warn(f"[module-note] {m.id}: {w}")

    # 索引是否最新
    if check_index:
        idx = root / INDEX_MD_REL
        expected = render_index(mods, root)
        if not idx.exists():
            issues.err(f"[index] 缺少 {INDEX_MD_REL}：运行 `python3 tools/code_index.py index`")
        elif read_text(idx) != expected:
            issues.err(f"[index] {INDEX_MD_REL} 已过期：运行 `python3 tools/code_index.py index`")

    return issues


def oversized_warnings(root: Path, mods: list[Module], lines_limit: int = 1200,
                       mixed_lines: int = 600, mixed_symbols: int = 40) -> list[dict]:
    """超长/职责混杂文件警告（不阻断）。"""
    out: list[dict] = []
    seen = set()
    for m in mods:
        for f in m.files:
            path = str(f.get("path", "")).strip()
            if not path or path in seen or not path.startswith(MAIN_PREFIX):
                continue
            seen.add(path)
            fp = root / path
            if not fp.exists():
                continue
            try:
                meta = code_map.parse_file(str(fp))
                lines = int(meta.get("lines", 0))
                symbols = len(meta.get("symbols", []))
                top_classes = sum(1 for k, _ in meta.get("symbols", []) if k in ("class", "interface", "object"))
            except Exception:
                text = read_text(fp)
                lines = text.count("\n") + (1 if text and not text.endswith("\n") else 0)
                symbols = 0
                top_classes = 0
            reasons = []
            if lines >= lines_limit:
                reasons.append(f"超长 {lines} 行")
            if lines >= mixed_lines and symbols >= mixed_symbols:
                reasons.append(f"职责混杂（{lines} 行 / {symbols} 顶层声明 / {top_classes} 顶层类）")
            if f.get("split_suggestion"):
                reasons.append("已登记拆分建议")
            if reasons:
                out.append({"module": m.id, "path": path, "lines": lines,
                            "symbols": symbols, "top_classes": top_classes,
                            "reasons": reasons})
    out.sort(key=lambda x: (-x["lines"], x["path"]))
    return out


def _fmt_val(v) -> str:
    if isinstance(v, list):
        return "；".join(str(x) for x in v)
    return str(v or "")


def render_index(mods: list[Module], root: Path) -> str:
    mods = sorted(mods, key=lambda m: m.id)
    lines: list[str] = []
    lines.append("# 拾念 · 代码索引总览（自动生成）")
    lines.append("")
    lines.append("> 状态：自动生成｜来源是 `docs/code-index/*.yaml` 各模块登记表；由 `python3 tools/code_index.py index` 生成，请勿手改。")
    lines.append(">")
    lines.append("> 修改说明：改源码后请改对应模块 YAML；然后重新运行 `python3 tools/code_index.py index`。")
    lines.append("")
    lines.append("## 模块一览")
    lines.append("")
    lines.append("| module | 标题 | 状态 | 核对版本 | 文件 | 测试组 | 摘要 |")
    lines.append("|---|---|---|---|---:|---:|---|")
    for m in mods:
        summary = m.summary.replace("\n", " ").replace("|", "\\|")
        lines.append(f"| `{m.id}` | {m.title.replace('|', '\\|')} | {m.status} | {m.verified_against or '—'} | {len(m.files)} | {len(m.tests)} | {summary} |")
    if not mods:
        lines.append("| — | — | — | — | 0 | 0 | 暂无登记表 |")
    lines.append("")
    for m in mods:
        lines.append(f"## `{m.id}` · {m.title}")
        lines.append("")
        lines.append(f"- 状态：`{m.status}`" + (f"（核对：{m.verified_against}）" if m.verified_against else ""))
        lines.append(f"- 职责：{m.summary}")
        if m.owns:
            lines.append("- 归属范围（scope.owns）：" + ", ".join(f"`{x}`" for x in m.owns))
        if m.owns_tests:
            lines.append("- 测试归属（scope.owns_tests）：" + ", ".join(f"`{x}`" for x in m.owns_tests))
        if m.depends_on:
            lines.append("- 允许依赖 / 依赖方向：" + ", ".join(f"`{x}`" for x in m.depends_on))
        if m.forbidden:
            lines.append("- 禁止依赖 / 约束：" + "；".join(str(x) for x in m.forbidden))
        if m.entry_points:
            lines.append("- 先读入口：" + ", ".join(f"`{x}`" for x in m.entry_points))
        if m.lifecycle:
            lines.append("- 生命周期 / 关键流程：" + _fmt_val(m.lifecycle))
        if m.flow:
            lines.append("- 关键流程：" + _fmt_val(m.flow))
        if m.impact:
            lines.append("- 修改影响面：" + _fmt_val(m.impact))
        if m.pitfalls:
            lines.append("- 常见坑/反例（改前必读）：")
            for pf in m.pitfalls:
                lines.append(f"  - {pf}")
        if m.tests:
            lines.append("- 测试契约：")
            for t in m.tests:
                paths = as_list(t.get("paths"))
                line = f"  - **{t.get('name', '')}**：`" + "`, `".join(str(p) for p in paths) + "`"
                if t.get("contract"):
                    line += f" — {_fmt_val(t.get('contract'))}"
                if t.get("notes"):
                    line += f"（{_fmt_val(t.get('notes'))}）"
                lines.append(line)
        lines.append("")
        lines.append("### 文件")
        lines.append("")
        for f in m.files:
            path = str(f.get("path", "")).strip()
            status = str(f.get("status", m.status)).strip()
            role = str(f.get("role", "")).strip().replace("\n", " ")
            bits = [f"- `{path}` [{status}] — {role}"]
            if f.get("entry"):
                bits.append(f"入口：{_fmt_val(f.get('entry'))}")
            if f.get("invariants"):
                bits.append(f"不变量：{_fmt_val(f.get('invariants'))}")
            if f.get("tests"):
                bits.append(f"测试：{_fmt_val(f.get('tests'))}")
            if f.get("depends_on"):
                bits.append(f"依赖：{_fmt_val(f.get('depends_on'))}")
            if f.get("risk"):
                bits.append(f"风险/边界：{_fmt_val(f.get('risk'))}")
            if f.get("pitfalls"):
                bits.append(f"常见坑：{_fmt_val(f.get('pitfalls'))}")
            if f.get("impact"):
                bits.append(f"修改影响：{_fmt_val(f.get('impact'))}")
            if f.get("split_suggestion"):
                bits.append(f"拆分建议：{_fmt_val(f.get('split_suggestion'))}")
            if f.get("todo"):
                bits.append(f"TODO：{_fmt_val(f.get('todo'))}")
            if f.get("notes"):
                bits.append(f"备注：{_fmt_val(f.get('notes'))}")
            lines.append(" ".join(bits))
        lines.append("")
        if m.notes:
            lines.append("### 备注")
            lines.append("")
            for n in m.notes:
                lines.append(f"- {n}")
            lines.append("")
    big = oversized_warnings(root, mods)
    lines.append("## 超大 / 职责混杂文件警告（不阻断）")
    lines.append("")
    if big:
        for b in big:
            lines.append(f"- `{b['path']}`（{b['module']}，{b['lines']} 行，{b['symbols']} 顶层声明）：" + "；".join(b["reasons"]))
    else:
        lines.append("- 无")
    lines.append("")
    return "\n".join(lines)


def write_index(root: Path) -> Path:
    issues = Issues()
    mods = load_modules(root, issues)
    if issues.errors:
        # 仍生成但把错误打印出来提醒
        for e in issues.errors:
            print(e, file=sys.stderr)
    out = root / INDEX_MD_REL
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(render_index(mods, root), encoding="utf-8")
    return out


def lookup(root: Path, file_q: str | None = None, module_q: str | None = None,
           text_q: str | None = None, as_json: bool = False) -> int:
    issues = Issues()
    mods = load_modules(root, issues)
    hits: list[dict] = []

    def module_brief(m: Module) -> dict:
        return {
            "module": m.id, "title": m.title, "status": m.status,
            "verified_against": m.verified_against, "summary": m.summary,
            "file": m.rel_path, "owns": m.owns, "owns_tests": m.owns_tests,
            "depends_on": m.depends_on, "forbidden": m.forbidden,
            "tests": m.tests, "files": m.files,
            "flow": m.flow, "impact": m.impact, "pitfalls": m.pitfalls,
        }

    if module_q:
        needle = module_q.strip().lower()
        for m in mods:
            if m.id.lower() == needle or m.id.lower().find(needle) >= 0 or m.title.lower().find(needle) >= 0:
                hits.append({"kind": "module", **module_brief(m)})
    if file_q:
        needle = file_q.strip().replace("\\", "/")
        # 允许传绝对/仓库相对路径
        if os.path.isabs(needle):
            try:
                needle = Path(needle).resolve().relative_to(root.resolve()).as_posix()
            except Exception:
                pass
        for m in mods:
            for f in m.files:
                path = str(f.get("path", ""))
                if path == needle or path.endswith("/" + needle) or needle in path or os.path.basename(path) == needle:
                    hits.append({
                        "kind": "file", "module": m.id, "module_title": m.title,
                        "module_file": m.rel_path, "path": path,
                        "status": f.get("status", m.status), "role": f.get("role", ""),
                        "entry": f.get("entry"), "invariants": f.get("invariants"),
                        "tests": f.get("tests"), "risk": f.get("risk"),
                        "pitfalls": f.get("pitfalls"), "impact": f.get("impact"),
                        "depends_on": f.get("depends_on"), "todo": f.get("todo"),
                    })
    if text_q:
        needle = text_q.strip().lower()
        for m in mods:
            if needle in m.id.lower() or needle in m.title.lower() or needle in m.summary.lower():
                hits.append({"kind": "module-text", "module": m.id, "title": m.title, "summary": m.summary})
            for f in m.files:
                hay = " ".join(str(x) for x in (
                    [f.get("path", ""), f.get("role", "")] + as_list(f.get("entry")) +
                    as_list(f.get("invariants")) + as_list(f.get("tests")) + as_list(f.get("risk"))
                )).lower()
                if needle in hay:
                    hits.append({
                        "kind": "file-text", "module": m.id, "path": f.get("path", ""),
                        "status": f.get("status", m.status), "role": f.get("role", ""),
                        "entry": f.get("entry"), "invariants": f.get("invariants"),
                        "tests": f.get("tests"),
                    })

    if as_json:
        print(json.dumps({"hits": hits}, ensure_ascii=False, indent=2))
        return 0 if hits else 1

    if not hits:
        print("没有匹配的登记条目（可试 --file 子串 / --module / --text）")
        return 1
    for h in hits:
        if h["kind"] == "module":
            print(f"## 模块 {h['module']} · {h['title']} [{h['status']}]（{h['file']}）")
            print(f"- 职责：{h['summary']}")
            if h.get("verified_against"):
                print(f"- 核对：{h['verified_against']}")
            if h.get("owns"):
                print("- 归属：" + ", ".join(h["owns"]))
            if h.get("depends_on"):
                print("- 依赖：" + ", ".join(h["depends_on"]))
            if h.get("forbidden"):
                print("- 禁止：" + "；".join(h["forbidden"]))
            if h.get("flow"):
                print("- 关键流程：" + _fmt_val(h["flow"]))
            if h.get("impact"):
                print("- 修改影响：" + _fmt_val(h["impact"]))
            for pf in h.get("pitfalls", []):
                print("- 常见坑：" + str(pf))
            for f in h.get("files", []):
                print(f"  - `{f.get('path', '')}` [{f.get('status', h['status'])}] {f.get('role', '')}")
                if f.get("entry"):
                    print(f"      入口：{_fmt_val(f.get('entry'))}")
                if f.get("invariants"):
                    print(f"      不变量：{_fmt_val(f.get('invariants'))}")
                if f.get("tests"):
                    print(f"      测试：{_fmt_val(f.get('tests'))}")
            for t in h.get("tests", []):
                print(f"  - 测试组 {t.get('name', '')}: " + ", ".join(str(x) for x in as_list(t.get("paths"))))
        else:
            print(f"## {h.get('path', h.get('module', ''))} ∈ {h['module']} [{h.get('status', '')}]")
            if h.get("role"):
                print(f"- 角色：{h['role']}")
            if h.get("summary"):
                print(f"- 摘要：{h['summary']}")
            if h.get("entry"):
                print(f"- 入口：{_fmt_val(h['entry'])}")
            if h.get("invariants"):
                print(f"- 不变量：{_fmt_val(h['invariants'])}")
            if h.get("tests"):
                print(f"- 测试：{_fmt_val(h['tests'])}")
            if h.get("risk"):
                print(f"- 风险/边界：{_fmt_val(h['risk'])}")
            if h.get("pitfalls"):
                print(f"- 常见坑：{_fmt_val(h['pitfalls'])}")
            if h.get("impact"):
                print(f"- 修改影响：{_fmt_val(h['impact'])}")
            if h.get("depends_on"):
                print(f"- 依赖：{_fmt_val(h['depends_on'])}")
            if h.get("todo"):
                print(f"- TODO：{_fmt_val(h['todo'])}")
    return 0


def _git(root: Path, args: list[str]) -> subprocess.CompletedProcess:
    return subprocess.run(["git", "-C", str(root)] + args, capture_output=True, text=True)


def _diff_changes(root: Path, base: str) -> tuple[dict[str, str], str | None]:
    """返回 {path: status_letter}；status 取 A/M/D/R。"""
    r = _git(root, ["diff", "--name-status", "--find-renames", base])
    if r.returncode != 0:
        return {}, (r.stderr or r.stdout).strip()
    out: dict[str, str] = {}
    for line in r.stdout.splitlines():
        if not line.strip():
            continue
        parts = line.split("\t")
        st = parts[0].strip()
        if st.startswith("R") or st.startswith("C"):
            if len(parts) >= 3:
                out[parts[1].strip()] = "D"
                out[parts[2].strip()] = "A"
        elif len(parts) >= 2:
            out[parts[1].strip()] = st[0]
    # 工作树里的未跟踪新文件不在 git diff 里，补查（CI 干净工作树无影响）。
    # 优先用 ls-files -z（不受 status.showUntrackedFiles / core.quotepath 配置影响），再用 porcelain 兜底。
    untracked: list[str] = []
    r2 = _git(root, ["ls-files", "--others", "--exclude-standard", "-z"])
    if r2.returncode == 0:
        untracked.extend(x for x in r2.stdout.split("\0") if x)
    else:
        st = _git(root, ["status", "--porcelain", "--untracked-files=all"])
        if st.returncode == 0:
            for line in st.stdout.splitlines():
                if line.startswith("?? "):
                    untracked.append(line[3:].strip())
    for p in untracked:
        if p and p not in out:
            out[p] = "A"
    return out, None


def check_changed(root: Path, base: str) -> Issues:
    issues = Issues()
    mods = load_modules(root, issues)
    changes, err = _diff_changes(root, base)
    if err:
        issues.err(f"[git] 无法对比 base `{base}`：{err}")
        return issues
    changed_yaml = {p for p in changes if p.startswith(INDEX_DIR_REL + "/") and p.lower().endswith((".yaml", ".yml"))}
    changed_main = {p: st for p, st in changes.items() if p.startswith(MAIN_PREFIX) and p.endswith(".kt")}
    changed_test = {p: st for p, st in changes.items() if p.startswith(TEST_PREFIX) and p.endswith(".kt")}

    def module_touched(m: Module) -> bool:
        return m.rel_path in changed_yaml or str((root / INDEX_DIR_REL / (m.id + ".yaml")).relative_to(root)).replace("\\", "/") in changed_yaml

    for path, st in sorted(changed_main.items()):
        mapped = modules_for_path(mods, path)
        if not mapped:
            issues.err(f"[changed] 改动的主源码未归属任何模块/未登记：{path}（git {st}）")
            continue
        # 文件存在性可能表示新增/移动；无论如何 A/D/R 必须模块登记表同步
        if st in ("A", "D", "R"):
            for m in mapped:
                if not module_touched(m):
                    issues.err(f"[changed] 主源码 {st}（新增/删除/移动）必须同步更新模块登记表 {m.rel_path}：{path}")
            # 新增/删除/移动时若文件条目缺失也抓（full check 也抓）
            if st == "A" and path not in file_entry_map(mods):
                issues.warn(f"[changed] 新增主源码尚未在 files 登记：{path}（{', '.join(m.id for m in mapped)}）")
        else:
            if not any(module_touched(m) for m in mapped):
                issues.warn(f"[changed] 改了 {path} 但未更新模块登记表（{', '.join(m.id for m in mapped)}）；小改可忽略，职责/入口/不变量变更请补登记")

    test_patterns = []
    for m in mods:
        for t in m.tests:
            for pat in as_list(t.get("paths")):
                test_patterns.append((m, str(pat)))
    for path, st in sorted(changed_test.items()):
        matched = [m for m, pat in test_patterns if match_any(path, [pat])] or modules_for_path(mods, path)
        if not matched:
            issues.err(f"[changed] 改动的测试文件未被任何模块 tests/owns_tests 覆盖：{path}（git {st}）")
            continue
        if st in ("A", "D", "R"):
            for m in matched:
                if not module_touched(m):
                    issues.err(f"[changed] 测试文件 {st} 必须同步更新模块登记表 {m.rel_path}：{path}")
        else:
            if not any(module_touched(m) for m in matched):
                issues.warn(f"[changed] 改了测试 {path} 但未更新模块登记表（{', '.join(m.id for m in matched)}）")
    return issues


def print_issues(issues: Issues, max_warn: int = 80) -> None:
    if issues.warnings:
        print(f"警告 {len(issues.warnings)} 条：")
        for w in issues.warnings[:max_warn]:
            print("  " + w)
        if len(issues.warnings) > max_warn:
            print(f"  …还有 {len(issues.warnings) - max_warn} 条")
    if issues.errors:
        print(f"错误 {len(issues.errors)} 条：")
        for e in issues.errors:
            print("  " + e)


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="拾念代码索引工具")
    ap.add_argument("--root", default=str(ROOT_DEFAULT), help="仓库根目录（默认脚本上级）")
    sub = ap.add_subparsers(dest="cmd")

    p_check = sub.add_parser("check", help="校验登记表 / 源码覆盖 / 索引新鲜度；--base 做变更检查")
    p_check.add_argument("--strict", action="store_true", help="未归属模块的源码/测试也算错误")
    p_check.add_argument("--base", help="git 基线 ref：检查自该提交以来源码改动是否更新模块登记表")
    p_check.add_argument("--json", action="store_true")
    p_check.add_argument("--no-index", action="store_true", help="不校验 INDEX.md 是否最新")

    p_idx = sub.add_parser("index", help="从模块 YAML 重新生成 docs/code-index/INDEX.md")
    p_idx.add_argument("--check", action="store_true", help="只检查是否最新，不写文件")

    p_lookup = sub.add_parser("lookup", help="按文件/模块/文本查询登记")
    p_lookup.add_argument("query", nargs="?", default=None)
    p_lookup.add_argument("--file")
    p_lookup.add_argument("--module")
    p_lookup.add_argument("--text")
    p_lookup.add_argument("--json", action="store_true")

    args = ap.parse_args(argv)
    root = Path(args.root).resolve()
    if not args.cmd:
        ap.print_help()
        return 2

    if args.cmd == "index":
        issues = Issues()
        mods = load_modules(root, issues)
        if issues.errors:
            print_issues(issues)
            return 1
        if args.check:
            cur = root / INDEX_MD_REL
            expected = render_index(mods, root)
            if not cur.exists() or read_text(cur) != expected:
                print(f"{INDEX_MD_REL} 已过期：运行 `python3 tools/code_index.py index`")
                return 1
            print(f"OK: {INDEX_MD_REL} 是最新的（{len(mods)} 个模块）")
            return 0
        out = write_index(root)
        print(f"已生成 {rel_posix(root, out) if out.resolve().is_relative_to(root.resolve()) else out}（{len(mods)} 个模块）")
        return 0

    if args.cmd == "lookup":
        fq = args.file or args.query
        mq = args.module
        tq = args.text
        if not (fq or mq or tq):
            print("用法：code_index.py lookup --file <路径/文件名> | --module <id> | --text <关键词>")
            return 2
        return lookup(root, file_q=fq, module_q=mq, text_q=tq, as_json=args.json)

    if args.cmd == "check":
        issues = check_full(root, strict=args.strict, check_index=not args.no_index)
        if args.base:
            ch = check_changed(root, args.base)
            issues.errors.extend(ch.errors)
            issues.warnings.extend(ch.warnings)
        big = oversized_warnings(root, load_modules(root))
        if args.json:
            print(json.dumps({"errors": issues.errors, "warnings": issues.warnings,
                              "oversized": big}, ensure_ascii=False, indent=2))
            return 1 if issues.errors else 0
        if big:
            print(f"超大/职责混杂警告（{len(big)} 个，不阻断）：")
            for b in big[:15]:
                print(f"  - {b['path']}（{b['module']}，{b['lines']} 行，{b['symbols']} 顶层声明）：" + "；".join(b["reasons"]))
            if len(big) > 15:
                print(f"  …其余 {len(big) - 15} 个见 INDEX.md")
        print_issues(issues)
        if issues.errors:
            print("\n错误修复：运行 `python3 tools/code_index.py index`；按提示补/改 docs/code-index/<module>.yaml；变更检查用 --base。")
            return 1
        print("OK: 代码索引检查通过（登记表 schema / 覆盖 / 残留 / 索引新鲜度）")
        return 0

    ap.print_help()
    return 2


if __name__ == "__main__":
    raise SystemExit(main())
