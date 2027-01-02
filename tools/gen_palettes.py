#!/usr/bin/env python3
"""从 app/src/main/assets/palettes.json 生成 64 套主题样式与资源映射。"""
import json, re, sys, pathlib

root = pathlib.Path(__file__).resolve().parent.parent
asset = root / "app/src/main/assets/palettes.json"
if not asset.exists():
    print("missing", asset)
    sys.exit(1)

data = json.loads(asset.read_text(encoding="utf-8"))
palettes = data["palettes"]

def sanitize(pid: str) -> str:
    s = re.sub(r"[^a-z0-9_]", "_", pid.lower())
    if not s or s[0].isdigit():
        s = "p_" + s
    return s

seen = {}
mapping = []
STYLE_HEAD = '    <style name="Theme.Shinian.{name}" parent="Theme.Shinian">\n'
def mix_hex(a: str, b: str, t: float) -> str:
    """把 accent 少量混进卡片/面板色，避免 64 配色里大量纯白按钮显得没应用主题。"""
    a = a.lstrip("#")
    b = b.lstrip("#")
    if len(a) != 6 or len(b) != 6:
        return "#" + a
    out = []
    for i in (0, 2, 4):
        ca = int(a[i:i + 2], 16)
        cb = int(b[i:i + 2], 16)
        out.append(int(round(ca + (cb - ca) * t)))
    return "#%02X%02X%02X" % tuple(out)

out = ['<?xml version="1.0" encoding="utf-8"?>\n<resources>\n']
for p in palettes:
    c = p["colors"]
    sid = sanitize(p["id"])
    if sid in seen:
        raise SystemExit("duplicate style id: " + sid)
    seen[sid] = p["id"]
    style_name = "P_" + sid
    mapping.append((p["id"], style_name))
    out.append('    <!-- %s · %s -->\n' % (p["name"], p["sectionLabel"]))
    out.append(STYLE_HEAD.format(name=style_name))
    def item(k, v):
        out.append('        <item name="%s">%s</item>\n' % (k, v))
    tint_ratio = 0.10 if p["isDark"] else 0.07
    card_tinted = mix_hex(c["card"], c["accent"], tint_ratio)
    panel_tinted = mix_hex(c["panelBg"], c["accent"], tint_ratio)
    item("cBg", c["bg"])
    item("cCard", card_tinted)
    item("cAccent", c["accent"])
    item("cInk", c["text"])
    item("cSub", c["subText"])
    item("cLine", c["cardStroke"])
    item("cPanel", panel_tinted)
    item("cPanelText", c.get("panelText", c["text"]))
    item("cPanelSub", c.get("panelSub", c["subText"]))
    item("cBarBg", c.get("barBg", c["accent"]))
    item("cBarText", c.get("barText", c["text"]))
    item("cNoteInk", c["text"])
    item("cRed", "#E0523F" if p["isDark"] else "#B03A2E")
    item("android:windowBackground", c["bg"])
    item("android:windowLightStatusBar", "false" if p["isDark"] else "true")
    item("android:colorBackground", c["bg"])
    item("colorBackgroundFloating", card_tinted)
    item("colorAccent", c["accent"])
    item("colorPrimary", c["accent"])
    item("android:textColorPrimary", c["text"])
    item("android:textColorSecondary", c["subText"])
    item("android:textColorHint", c["subText"])
    item("colorControlNormal", c["subText"])
    item("colorControlActivated", c["accent"])
    out.append('    </style>\n')
out.append('</resources>\n')
(root / "app/src/main/res/values/themes_palettes.xml").write_text("".join(out), encoding="utf-8")

kt = ['package com.sideroca.shinian\n\n', 'object PaletteStyles {\n',
      '    fun styleRes(id: String): Int? = when (id) {\n']
for pid, style_name in mapping:
    kt.append('        %s -> R.style.Theme_Shinian_%s\n' % (json.dumps(pid, ensure_ascii=False), style_name))
kt.append('        else -> null\n    }\n}\n')
(root / "app/src/main/java/com/sideroca/shinian/PaletteStyles.kt").write_text("".join(kt), encoding="utf-8")
print("generated", len(palettes), "palettes")
