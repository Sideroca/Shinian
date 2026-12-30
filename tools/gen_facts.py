#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""从代码生成机械事实，写入 docs/00-当前事实.md 的 AUTO-FACTS 区。

只扫描源码里的结构信息（版本、页面常量、UiNode 类型、UiPack 字段、动作 id、
底部工具、静态控件目录、主题色槽、测试数量）。不写判断、不写历史。

用法：
    python3 tools/gen_facts.py            # 更新 docs/00-当前事实.md 自动区
    python3 tools/gen_facts.py --stdout   # 只打印生成的 markdown
    python3 tools/gen_facts.py --check    # 只检查自动区是否过期（不写）
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DOCS = ROOT / "docs"
FACT_DOC = DOCS / "00-当前事实.md"
START = "<!-- AUTO-FACTS:START -->"
END = "<!-- AUTO-FACTS:END -->"


def read(rel: str) -> str:
    return (ROOT / rel).read_text(encoding="utf-8")


def find_block(text: str, start: str, end: str) -> str:
    i = text.find(start)
    if i < 0:
        raise ValueError(f"start marker not found: {start[:40]}")
    i += len(start)
    j = text.find(end, i)
    if j < 0:
        raise ValueError(f"end marker not found: {end[:40]}")
    return text[i:j]


def parse_version() -> tuple[str, str]:
    s = read("app/build.gradle.kts")
    name = re.search(r'versionName\s*=\s*"([^"]+)"', s)
    code = re.search(r"versionCode\s*=\s*(\d+)", s)
    return (name.group(1) if name else "?", code.group(1) if code else "?")


def parse_page_constants() -> list[tuple[str, str]]:
    s = read("app/src/main/java/com/sideroca/shinian/ui/UiControlRuntime.kt")
    return re.findall(r'const val (\w+_PAGE) = "([^"]+)"', s)


def parse_pagespec_pages() -> list[str]:
    """已接入 UiPack.pages 覆盖的页面 id（从 loadPageSpec/defaultSpecFor 调用点归纳）。"""
    pages: list[str] = []
    home = re.search(
        r'const val PAGE_ID = "([^"]+)"',
        read("app/src/main/java/com/sideroca/shinian/ui/HomePageSpec.kt"),
    )
    if home:
        pages.append(home.group(1) + "（chrome 切片）")
    m = re.search(
        r"private fun defaultSpecFor\(page: String\).*?when \(page\) \{(.*?)\n\s*\}",
        read("app/src/main/java/com/sideroca/shinian/ui/UiPageSpecEditorActivity.kt"),
        re.S,
    )
    if m:
        for pid in re.findall(r'"([^"]+)"\s*->', m.group(1)):
            if pid not in pages:
                pages.append(pid)
    pages.append("dialog.*（UiPageSpecDialog 读取 pages[pageId]）")
    return pages


def parse_data_class_fields(rel: str, cls: str) -> list[tuple[str, str]]:
    s = read(rel)
    m = re.search(rf"data class {re.escape(cls)}\((.*?)\n\)\s*\{{", s, re.S)
    if not m:
        return []
    out: list[tuple[str, str]] = []
    for line in m.group(1).splitlines():
        mm = re.match(r"\s*val (\w+):\s*(.+?)(?:\s*=\s*.*)?,?\s*$", line)
        if mm:
            typ = mm.group(2).strip().rstrip(",").strip()
            out.append((mm.group(1), typ))
    return out


def parse_ui_node_types() -> list[str]:
    s = read("app/src/main/java/com/sideroca/shinian/core/ui/UiPageSpec.kt")
    body = find_block(s, "sealed class UiNode {", "\n}\n\ndata class UiPageSpec")
    return re.findall(r"^    data class (\w+)\(", body, re.M)


def parse_theme_tokens() -> list[tuple[str, str]]:
    s = read("app/src/main/java/com/sideroca/shinian/ThemeMixActivity.kt")
    m = re.search(r"val tokens = listOf\((.*?)\)\n", s, re.S)
    return re.findall(r'"(\w+)" to "([^"]+)"', m.group(1)) if m else []


def parse_action_ids() -> list[tuple[str, str]]:
    s = read("app/src/main/java/com/sideroca/shinian/core/action/EditorAction.kt")
    body = find_block(s, "object EditorActionIds {", "\n}")
    return re.findall(r'const val (\w+) = "([^"]+)"', body)


def parse_panel_tools() -> list[dict[str, str]]:
    s = read("app/src/main/java/com/sideroca/shinian/editor/panel/EditorPanelSpec.kt")
    out: list[dict[str, str]] = []
    for line in s.splitlines():
        m = re.match(r'\s*PanelToolSpec\("([^"]+)", "([^"]+)"(.*)\),?\s*$', line)
        if not m:
            continue
        rest = m.group(3)
        aid = re.search(r"EditorActionIds\.(\w+)", rest)
        darg = re.search(r'defaultArg\s*=\s*"([^"]*)"', rest)
        out.append(
            {
                "id": m.group(1),
                "label": m.group(2),
                "actionId": aid.group(1) if aid else "",
                "argRequiredOnTap": "true" if "argRequiredOnTap = true" in rest else "false",
                "defaultArg": darg.group(1) if darg else "",
                "secondary": "true" if "secondary = true" in rest else "false",
            }
        )
    return out


def parse_static_controls(tools: list[dict[str, str]]) -> list[tuple[str, str, str]]:
    """(controlId, displayName, shortCode) — 静态目录 + 由面板工具推导的 editor.tool.*。"""
    s = read("app/src/main/java/com/sideroca/shinian/ui/UiControlCatalog.kt")
    out: list[tuple[str, str, str]] = []
    for m in re.finditer(
        r'^\s*(?:home|surface)\("([^"]+)", "([^"]+)", "([^"]+)"', s, re.M
    ):
        out.append((m.group(1), m.group(2), m.group(3)))
    for m in re.finditer(
        r'controlId = "(note\.[^"]+)", displayName = "([^"]+)", shortCode = "([^"]+)"',
        s,
    ):
        out.append((m.group(1), m.group(2), m.group(3)))
    for i, t in enumerate(tools):
        out.append((f"editor.tool.{t['id']}", t["label"], f"P{i + 1:02d}"))
    return out


def parse_counts() -> dict[str, int]:
    main_files = list((ROOT / "app/src/main/java").rglob("*.kt"))
    test_files = list((ROOT / "app/src/test").rglob("*.kt"))
    main_loc = sum(len(p.read_text(encoding="utf-8").splitlines()) for p in main_files)
    test_loc = sum(len(p.read_text(encoding="utf-8").splitlines()) for p in test_files)
    test_ann = sum(p.read_text(encoding="utf-8").count("@Test") for p in test_files)
    return {
        "main_files": len(main_files),
        "main_loc": main_loc,
        "test_files": len(test_files),
        "test_loc": test_loc,
        "test_ann": test_ann,
    }


def build_auto_block() -> str:
    version, code = parse_version()
    lines: list[str] = []
    lines.append("### 自动事实（代码扫描；由 `tools/gen_facts.py` 生成）")
    lines.append("")
    lines.append(f"**版本**：`versionName = {version}`，`versionCode = {code}`（来自 `app/build.gradle.kts`）")
    lines.append("")
    lines.append("### 页面 / 页面 id")
    consts = parse_page_constants()
    if consts:
        lines.append("- UiControlRuntime 常量：" + "、".join(f"`{v}`（{k}）" for k, v in consts))
    lines.append("- `UiPack.pages` 已接入：" + "、".join(f"`{p.split('（')[0]}`" + ("（chrome 切片）" if "chrome" in p else "") for p in parse_pagespec_pages()))
    lines.append("")
    lines.append("### UiNode 类型（`core/ui/UiPageSpec.kt`）")
    lines.append("、".join(f"`{n}`" for n in parse_ui_node_types()))
    lines.append("")
    lines.append("### UiPack 字段（`core/ui/UiControlModel.kt`）")
    lines.append("、".join(f"`{n}`" for n, _ in parse_data_class_fields(
        "app/src/main/java/com/sideroca/shinian/core/ui/UiControlModel.kt", "UiPack")))
    lines.append("")
    lines.append("### UiControlOverride 字段")
    lines.append("、".join(f"`{n}`" for n, _ in parse_data_class_fields(
        "app/src/main/java/com/sideroca/shinian/core/ui/UiControlModel.kt", "UiControlOverride")))
    lines.append("")
    lines.append("### UiVisualSpec 字段")
    lines.append("、".join(f"`{n}`" for n, _ in parse_data_class_fields(
        "app/src/main/java/com/sideroca/shinian/core/ui/UiControlModel.kt", "UiVisualSpec")))
    lines.append("")
    lines.append("### UiThemeSpec 字段")
    lines.append("、".join(f"`{n}`" for n, _ in parse_data_class_fields(
        "app/src/main/java/com/sideroca/shinian/core/ui/UiThemeSpec.kt", "UiThemeSpec")))
    lines.append("")
    lines.append("### 主题 11 色槽")
    lines.append("、".join(f"`{k}`（{v}）" for k, v in parse_theme_tokens()))
    lines.append("")
    lines.append("### 底部工具（`EditorPanelSpecs.defaultTools()`）")
    lines.append("| id | 显示 | actionId | 点按弹参数卡 | 默认参数 | secondary |")
    lines.append("|---|---|---|---|---|---|")
    action_map = dict(parse_action_ids())
    tools = parse_panel_tools()
    for t in tools:
        aid = t["actionId"]
        if aid in action_map:
            aid = action_map[aid]
        lines.append(
            f"| `{t['id']}` | {t['label']} | {('`' + aid + '`') if aid else '—'} | "
            f"{t['argRequiredOnTap']} | {('`' + t['defaultArg'] + '`') if t['defaultArg'] else '—'} | {t['secondary']} |"
        )
    lines.append("")
    lines.append("### 动作 id（`EditorActionIds`）")
    lines.append("、".join(f"`{v}`" for _, v in parse_action_ids()))
    lines.append("")
    lines.append("### 静态控件目录（`UiControlCatalog` + 面板工具推导）")
    controls = parse_static_controls(parse_panel_tools())
    lines.append(f"共 {len(controls)} 个：")
    lines.append("")
    lines.append("| controlId | 显示名 | 短码 |")
    lines.append("|---|---|---|")
    for cid, name, short in controls:
        lines.append(f"| `{cid}` | {name} | `{short}` |")
    lines.append("")
    c = parse_counts()
    lines.append("### 规模 / 测试")
    lines.append(
        f"- 主代码 Kotlin 文件 {c['main_files']} 个 / {c['main_loc']} 行；"
        f"测试文件 {c['test_files']} 个 / {c['test_loc']} 行；`@Test` 注解 {c['test_ann']} 个。"
    )
    lines.append("")
    lines.append("> 以上由 `tools/gen_facts.py` 生成；若代码改了而这里没变，运行生成脚本。")
    return "\n".join(lines)


def replace_auto_block(doc: str, auto: str) -> str:
    i = doc.find(START)
    j = doc.find(END)
    if i < 0 or j < 0 or j < i:
        raise ValueError(f"{FACT_DOC} 缺少 AUTO-FACTS 标记")
    return doc[: i + len(START)] + "\n" + auto + "\n" + doc[j:]


def read_doc_auto() -> str | None:
    if not FACT_DOC.exists():
        return None
    doc = FACT_DOC.read_text(encoding="utf-8")
    i = doc.find(START)
    j = doc.find(END)
    if i < 0 or j < 0 or j < i:
        return None
    return doc[i + len(START) : j].strip("\n")


def main() -> int:
    auto = build_auto_block()
    args = set(sys.argv[1:])
    if "--stdout" in args:
        print(auto)
        return 0
    if "--check" in args:
        cur = read_doc_auto()
        if cur is None:
            print("ERROR: docs/00-当前事实.md 缺少 AUTO-FACTS 标记")
            return 1
        if cur != auto:
            print("ERROR: docs/00-当前事实.md 自动区已过期；运行 python3 tools/gen_facts.py")
            return 1
        print("OK: 自动区与代码一致")
        return 0
    doc = FACT_DOC.read_text(encoding="utf-8")
    FACT_DOC.write_text(replace_auto_block(doc, auto), encoding="utf-8")
    print(f"已更新 {FACT_DOC.relative_to(ROOT)} 自动区（{len(auto.splitlines())} 行）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
