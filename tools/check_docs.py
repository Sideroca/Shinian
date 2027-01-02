#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""检查 docs/ 的“现行/历史”纪律与自动事实是否过期。

错误（exit 1）：
  1. 现行文档缺 `> 状态：…` 头（文件前 25 行内）
  2. archive 里的文档缺 `历史归档` 横幅
  3. docs/00-当前事实.md 自动区与代码不一致（需重跑 tools/gen_facts.py）
  4. 现行文档引用了代码里不存在的 `EditorActionIds.X` / `UiNode.X`

提醒（不影响退出码）：
  - 现行文档里出现静态控件目录不认识的 `home.*` / `note.*` / `editor.tool.*` 反引号 id
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import gen_facts  # noqa: E402
import code_index  # noqa: E402  复用 code_map 扫描的代码索引/覆盖检查

ROOT = HERE.parent
DOCS = ROOT / "docs"
FACT_DOC = DOCS / "00-当前事实.md"
START = gen_facts.START
END = gen_facts.END

SKIP_DIRS = {"blackhole-self-lens"}


def doc_files() -> list[Path]:
    out = []
    for p in sorted(DOCS.rglob("*.md")):
        rel = p.relative_to(DOCS).as_posix()
        if rel.split("/", 1)[0] in SKIP_DIRS:
            continue
        out.append(p)
    return out


def has_status(text: str) -> bool:
    head = "\n".join(text.splitlines()[:25])
    return re.search(r"^>\s*状态：", head, re.M) is not None


def main() -> int:
    errors: list[str] = []
    warnings: list[str] = []

    # 1/2. 状态头 + 归档横幅
    for p in doc_files():
        rel = p.relative_to(DOCS).as_posix()
        text = p.read_text(encoding="utf-8")
        if rel.startswith("archive/"):
            if rel == "archive/README.md":
                continue
            if not re.search(r"^>\s*状态：历史归档", "\n".join(text.splitlines()[:25]), re.M):
                errors.append(f"[archive] 缺历史归档横幅：docs/{rel}")
            continue
        if not has_status(text):
            errors.append(f"[status] 缺 `> 状态：…` 头：docs/{rel}")

    # 3. 自动事实区是否过期
    if not FACT_DOC.exists():
        errors.append("缺少 docs/00-当前事实.md")
    else:
        doc = FACT_DOC.read_text(encoding="utf-8")
        i = doc.find(START)
        j = doc.find(END)
        if i < 0 or j < 0 or j < i:
            errors.append("docs/00-当前事实.md 缺少 AUTO-FACTS 标记")
        else:
            cur = doc[i + len(START) : j].strip("\n")
            fresh = gen_facts.build_auto_block()
            if cur != fresh:
                errors.append(
                    "docs/00-当前事实.md 自动区已过期：运行 `python3 tools/gen_facts.py`"
                )

    # 4. 旧符号引用
    action_ids = {name for name, _ in gen_facts.parse_action_ids()}
    node_types = set(gen_facts.parse_ui_node_types())
    controls = {cid for cid, _, _ in gen_facts.parse_static_controls(gen_facts.parse_panel_tools())}
    tool_ids = {t["id"] for t in gen_facts.parse_panel_tools()}

    for p in doc_files():
        rel = p.relative_to(DOCS).as_posix()
        if rel.startswith("archive/"):
            continue
        text = p.read_text(encoding="utf-8")
        for m in re.finditer(r"EditorActionIds\.([A-Z][A-Z0-9_]*)", text):
            if m.group(1) not in action_ids:
                errors.append(f"[symbol] docs/{rel} 引用了不存在的 EditorActionIds.{m.group(1)}")
        for m in re.finditer(r"UiNode\.([A-Z][A-Za-z0-9]*)", text):
            if m.group(1) not in node_types:
                errors.append(f"[symbol] docs/{rel} 引用了不存在的 UiNode.{m.group(1)}")
        for m in re.finditer(r"`(home\.[A-Za-z0-9_.]+|note\.[A-Za-z0-9_.]+|editor\.tool\.[A-Za-z0-9_]+)`", text):
            cid = m.group(1)
            if cid.startswith("editor.tool."):
                if cid[len("editor.tool.") :] not in tool_ids:
                    warnings.append(f"[id] docs/{rel} 提到未登记的 `{cid}`")
            elif cid not in controls and not cid.endswith("."):
                warnings.append(f"[id] docs/{rel} 提到静态目录里没有的 `{cid}`（可能是动态发现控件）")

    # 5. 代码索引/模块登记表检查（tools/code_index.py，内部复用 code_map 的结构扫描）
    try:
        ci = code_index.check_full(ROOT, strict=False)
        errors.extend(ci.errors)
        warnings.extend(ci.warnings)
        try:
            big = code_index.oversized_warnings(ROOT, code_index.load_modules(ROOT))
            if big:
                warnings.append(
                    f"[code-index] 超大/职责混杂文件 {len(big)} 个（不阻断，见 docs/code-index/INDEX.md 末节）"
                )
        except Exception:
            pass
    except Exception as e:
        errors.append(f"[code-index] 运行失败：{e}")

    if warnings:
        print(f"提醒 {len(warnings)} 条：")
        for w in warnings[:80]:
            print("  " + w)
        if len(warnings) > 80:
            print(f"  …还有 {len(warnings) - 80} 条")

    if errors:
        print(f"\n错误 {len(errors)} 条：")
        for e in errors:
            print("  " + e)
        print("\n可修复项：状态头/横幅手动补；自动区过期运行 `python3 tools/gen_facts.py`。")
        return 1

    print("OK: 文档纪律检查通过（状态头 / 归档横幅 / 自动事实 / 旧符号引用 / 代码索引登记与覆盖）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
