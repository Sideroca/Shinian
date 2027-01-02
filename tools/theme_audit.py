#!/usr/bin/env python3
"""主题色审计：找出主界面里残留的旧默认纸色/旧金色色值，防止默认竹青主题换肤漏网。

用法：
  python3 tools/theme_audit.py                 # 全量扫描并列出命中
  python3 tools/theme_audit.py --strict        # 主界面范围存在未登记的旧默认色时返回 1
  python3 tools/theme_audit.py --hardcoded     # 附带统计主界面各文件硬编码颜色数量
  python3 tools/theme_audit.py --json          # 机器可读输出

规则来源：
- 旧默认纸色（default Theme.Shinian 旧值）：F6F2E8 / FBF8F0 / FFFDF7 / E6DDC6 / 8D8370 / B08D4F / 23201A
  （另有旧编辑器 fallback：F7F4EC / 9C7A54 / 3A342B / 26231F）
- 新默认竹青：bg EFF3EA / card,panel F6F7F4 / accent 789262 / text 3B4634 / subText 9E8368 / cardStroke C5D1BC
- 笔记纸张/正文不随本次默认主题改动：笔记纸张 F6F2E8（编辑器未选主题时）与正文 23201A 属有意保留；
  调色预设「米白」FBF8F0 也属固定预设，不在此列清理。
- 实验/黑洞/无限画布/调色盘色名等特殊视觉在 NON_UI_HINTS / 目录里按原样跳过。
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
JAVA_ROOT = ROOT / "app/src/main/java/com/sideroca/shinian"
RES_ROOT = ROOT / "app/src/main/res"

# 旧默认纸色/旧金色 -> 语义槽与新竹青参考值
LEGACY_DEFAULT = {
    "F6F2E8": ("bg", "#EFF3EA"),
    "FBF8F0": ("panel/card", "#F6F7F4"),
    "FFFDF7": ("card/paper", "#F6F7F4"),
    "E6DDC6": ("cardStroke", "#C5D1BC"),
    "8D8370": ("subText", "#9E8368"),
    "B08D4F": ("accent", "#789262"),
    "23201A": ("text", "#3B4634"),
    "F7F4EC": ("panel/card", "#F6F7F4"),
    "9C7A54": ("accent", "#789262"),
    "3A342B": ("text/panelText", "#3B4634"),
    "26231F": ("text", "#3B4634"),
}

HEX_RE = re.compile(r"(?<![0-9A-Fa-f])(?:0x)?(?:FF)?([0-9A-Fa-f]{6})(?![0-9A-Fa-f])")

# 特殊视觉/实验/命名色盘：不要求跟随默认主题
SKIP_DIRS = {
    "magic", "labs", "infinity", "core", "data",
}
SKIP_FILES = {
    # 黑洞/实验/画布/调色盘固定色名
    "HoleFx.kt", "Palette.kt", "TextPalette.kt", "Cursors.kt", "FolderPalette.kt",
    "ExperimentActivity.kt", "GlowLabActivity.kt", "ReadabilityLabActivity.kt",
    "SceneCanvasView.kt", "FinalSceneActivity.kt", "PageTurnRenderer.kt",
    # 视频占位深色（特殊视觉）
    "MainActivity.kt",
}

# 有意保留的旧值（行内容包含这些片段时不算遗留）
ALLOWED_SNIPPETS = [
    # Settings 的固定预设「米白」/「冷白」等预设色块，不随默认 UI 主题走
    "1 -> d.setColor(0xFFFBF8F0.toInt())",
    "9 -> d.setColor(0xFFF4F6F9.toInt())",
    # 编辑器默认主题下笔记纸张/正文保持旧默认（明确任务约定）
    "0xFFF6F2E8.toInt() else themeBg",
    "0xFF23201A.toInt() else themeInk",
    "if (try { Settings.themeId().isEmpty() }",
    # 编辑器 View 独立使用时的旧笔记默认 fallback（具体页面由 FinalEditActivity 用 notePaperColor/noteInkColor 按默认主题覆盖）
    "var textColor: Int = 0xFF26231F.toInt()",
    "var paperColor: Int = 0xFFFBF8F0.toInt()",
]


def category(rel: str) -> str:
    parts = set(Path(rel).parts)
    if parts & SKIP_DIRS:
        return "special"
    if Path(rel).name in SKIP_FILES:
        return "special"
    return "main"


def normalize_hex(raw: str) -> str | None:
    u = raw.upper()
    if u.startswith("0X"):
        u = u[2:]
    if len(u) == 8 and u.startswith("FF"):
        u = u[2:]
    return u if len(u) == 6 else None


def scan_file(path: Path) -> list[dict]:
    rel = str(path.relative_to(ROOT / "app/src/main/java/com/sideroca/shinian")) if JAVA_ROOT in path.parents else str(path.relative_to(RES_ROOT))
    try:
        lines = path.read_text(encoding="utf-8", errors="replace").splitlines()
    except OSError:
        return []
    hits = []
    for i, line in enumerate(lines, 1):
        # hex tokens like 0xFFF6F2E8 or #F6F2E8 / #FFF6F2E8
        candidates = re.findall(r"0x[0-9A-Fa-f]{6,8}|#[0-9A-Fa-f]{6,8}", line)
        for c in candidates:
            h = normalize_hex(c)
            if h in LEGACY_DEFAULT and not any(s in line for s in ALLOWED_SNIPPETS):
                slot, newv = LEGACY_DEFAULT[h]
                hits.append({
                    "file": rel, "line": i, "hex": "#" + h, "color": c,
                    "slot": slot, "new": newv, "category": category(rel),
                    "text": line.strip()[:180],
                })
    return hits


def iter_files():
    for dp, dns, fs in os.walk(JAVA_ROOT):
        dns[:] = [d for d in dns if d not in ("build",)]
        for f in fs:
            if f.endswith(".kt"):
                yield Path(dp) / f
    for sub in ("layout", "drawable", "color"):
        base = RES_ROOT / sub
        if base.exists():
            for p in base.rglob("*.xml"):
                yield p


def scan_hardcoded(files) -> list[dict]:
    """主界面文件里所有非透明/非纯黑白的硬编码颜色，用于人工评估优先级。"""
    out = []
    ignore = {"FFFFFFFF", "FF000000", "00000000"}
    for path in files:
        rel = str(path.relative_to(ROOT / "app/src/main/java/com/sideroca/shinian")) if JAVA_ROOT in path.parents else str(path.relative_to(RES_ROOT))
        if category(rel) != "main" or not Path(rel).name.endswith(".kt"):
            continue
        try:
            lines = path.read_text(encoding="utf-8", errors="replace").splitlines()
        except OSError:
            continue
        for i, line in enumerate(lines, 1):
            for c in re.findall(r"0x[0-9A-Fa-f]{8}|#[0-9A-Fa-f]{6,8}", line):
                h = normalize_hex(c)
                if h and h not in ignore:
                    out.append({"file": rel, "line": i, "color": c})
    return out


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--strict", action="store_true", help="主界面存在未登记旧默认色时返回 1")
    ap.add_argument("--json", action="store_true", help="JSON 输出")
    ap.add_argument("--hardcoded", action="store_true", help="同时统计主界面所有硬编码颜色")
    args = ap.parse_args()

    files = list(iter_files())
    hits = []
    for f in files:
        hits.extend(scan_file(f))

    main_hits = [h for h in hits if h["category"] == "main"]
    special_hits = [h for h in hits if h["category"] == "special"]

    result = {
        "legacy_total": len(hits),
        "legacy_main": len(main_hits),
        "legacy_special": len(special_hits),
        "hits": hits,
    }
    if args.hardcoded:
        hc = scan_hardcoded(files)
        by_file = Counter(x["file"] for x in hc)
        result["hardcoded_main_total"] = len(hc)
        result["hardcoded_main_top"] = by_file.most_common(20)

    if args.json:
        print(json.dumps(result, ensure_ascii=False, indent=2))
    else:
        print(f"旧默认色残留：合计 {len(hits)}（主界面 {len(main_hits)}，特殊视觉 {len(special_hits)}）")
        if main_hits:
            print("\n主界面残留（应清掉或加入允许清单）：")
            for h in main_hits:
                print(f"  {h['file']}:{h['line']}  {h['color']} -> {h['slot']} 建议 {h['new']}\n    {h['text']}")
        if not main_hits:
            print("主界面：没有未登记的旧默认色 ✔")
        if args.hardcoded:
            print(f"\n主界面硬编码颜色总数：{result['hardcoded_main_total']}")
            for f, n in result["hardcoded_main_top"]:
                print(f"  {n:3d}  {f}")
        if special_hits and not args.strict:
            print("\n特殊视觉/实验/画布（保持原样，仅列出）：")
            for h in special_hits[:12]:
                print(f"  {h['file']}:{h['line']}  {h['color']}")
            if len(special_hits) > 12:
                print(f"  … 其余 {len(special_hits) - 12} 条")

    if args.strict and main_hits:
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
