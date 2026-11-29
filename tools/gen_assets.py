#!/usr/bin/env python3
"""
Generates every platform asset from the SVG masters (assets/branding/*.svg, tools/aegis_icons.py).

  python3 tools/gen_assets.py

Web      -> rewrites the AEGIS:ICONS / AEGIS:LOGO marker blocks in index.html,
            writes assets/icons/aegis-icons.svg (sprite) and assets/icons/icons.json
Android  -> android/app/src/main/res/drawable/{aegis_logo,ic_launcher_foreground,ic_launcher_monochrome,ic_launcher_background}.xml
            android/app/src/main/java/com/ajaz/aegis/ui/brand/{AegisLogoData,AegisIconData}.kt
"""
import json, os, re, sys
sys.path.insert(0, os.path.dirname(__file__))
from aegis_icons import ICONS, STROKE

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BRAND = json.load(open(os.path.join(ROOT, "assets/branding/brand.json")))
RES = os.path.join(ROOT, "android/app/src/main/res")
KT = os.path.join(ROOT, "android/app/src/main/java/com/ajaz/aegis/ui/brand")


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    open(path, "w").write(text)


# ------------------------------------------------------------------------------------ web sprite
def symbol(name, ic):
    body = "".join(f'<path d="{d}"/>' for d in ic.get("s", []))
    body += "".join(f'<path fill="currentColor" stroke="none" d="{d}"/>' for d in ic.get("f", []))
    return f'<symbol id="i-{name}" viewBox="0 0 24 24">{body}</symbol>'


def sprite_inner():
    return "\n".join("    " + symbol(n, ic) for n, ic in ICONS.items())


def logo_symbol():
    vb = BRAND["viewBox"]
    parts = []
    for name in ("top-left", "top-right", "middle", "bottom"):
        paths = "".join(f'<path fill="{BRAND["colors"][p["tone"]]}" fill-rule="evenodd" d="{p["d"]}"/>' for p in BRAND["pieces"][name])
        parts.append(f'<g id="logo-{name}" class="piece">{paths}</g>')
    return vb, "".join(parts)


def mark_symbols():
    """Symbols for the logo (whole) and the white mark of the app icon."""
    vb, parts = logo_symbol()
    s = f'<symbol id="aegis-logo" viewBox="{vb[0]} {vb[1]} {vb[2]} {vb[3]}">{parts}</symbol>'
    # white mark for the icon tile (bounding box of the glyph)
    nums = [float(x) for x in re.findall(r"-?\d+\.?\d*", BRAND["icon"]["glyph"])]
    xs, ys = nums[0::2], nums[1::2]
    return s


SPLASH_STAGGER = {"top-left": ("0s", "-18px", "-10px"), "top-right": (".1s", "18px", "-10px"),
                  "middle": (".2s", "10px", "-6px"), "bottom": (".3s", "0px", "16px")}


def splash_pieces():
    out = []
    for name in ("top-left", "top-right", "middle", "bottom"):
        d, dx, dy = SPLASH_STAGGER[name]
        paths = "".join(f'<path fill="{BRAND["colors"][p["tone"]]}" fill-rule="evenodd" d="{p["d"]}"/>' for p in BRAND["pieces"][name])
        out.append(f'            <g class="piece" style="--d:{d};--dx:{dx};--dy:{dy}">{paths}</g>')
    return "\n".join(out)


def patch_marker(html, name, content):
    pat = re.compile(rf"(<!-- AEGIS:{name}:START -->).*?(<!-- AEGIS:{name}:END -->)", re.S)
    if not pat.search(html):
        return html, False
    return pat.sub(lambda m: f"{m.group(1)}\n{content}\n    {m.group(2)}", html), True


def gen_web():
    sprite = (
        '<svg xmlns="http://www.w3.org/2000/svg" width="0" height="0" style="position:absolute" aria-hidden="true">\n'
        + sprite_inner() + "\n</svg>\n"
    )
    standalone = '<svg xmlns="http://www.w3.org/2000/svg">\n' + sprite_inner() + "\n</svg>\n"
    write(os.path.join(ROOT, "assets/icons/aegis-icons.svg"), standalone)
    write(os.path.join(ROOT, "assets/icons/icons.json"), json.dumps({"stroke": STROKE, "grid": 24, "icons": ICONS}, indent=1))
    idx = os.path.join(ROOT, "index.html")
    html = open(idx).read()
    html, ok1 = patch_marker(html, "ICONS", "    <svg width=\"0\" height=\"0\" style=\"position:absolute\" aria-hidden=\"true\" focusable=\"false\">\n" + sprite_inner() + "\n    </svg>")
    html, ok2 = patch_marker(html, "LOGO", "    <svg width=\"0\" height=\"0\" style=\"position:absolute\" aria-hidden=\"true\" focusable=\"false\">" + mark_symbols() + "</svg>")
    html, ok3 = patch_marker(html, "SPLASHLOGO", splash_pieces())
    open(idx, "w").write(html)
    print("web: splash marker", ok3, "| icons marker", ok1, "| logo marker", ok2)


# ------------------------------------------------------------------------------------ android
def hex_argb(h):
    return "#FF" + h.lstrip("#").upper()


def vd_path(d, fill, evenodd=True):
    return f'    <path\n        android:fillColor="{fill}"\n        android:fillType="{"evenOdd" if evenodd else "nonZero"}"\n        android:pathData="{d}" />'


def gen_android():
    vb = BRAND["viewBox"]
    # --- static full-colour logo (VectorDrawable)
    paths = []
    for name in ("top-left", "top-right", "middle", "bottom"):
        for p in BRAND["pieces"][name]:
            paths.append(vd_path(p["d"], hex_argb(BRAND["colors"][p["tone"]])))
    x0, y0, w, h = vb
    logo = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<!-- GENERATED by tools/gen_assets.py from assets/branding/aegis-logo.svg - do not edit by hand -->\n'
        f'<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="{w}dp"\n    android:height="{h}dp"\n'
        f'    android:viewportWidth="{w}"\n    android:viewportHeight="{h}">\n'
        f'  <group android:translateX="{-x0}" android:translateY="{-y0}">\n' + "\n".join(paths) + "\n  </group>\n</vector>\n"
    )
    write(os.path.join(RES, "drawable/aegis_logo.xml"), logo)

    # --- launcher: white mark scaled into the 108dp adaptive canvas (safe zone ~66dp)
    ic = BRAND["icon"]
    nums = [float(v) for v in re.findall(r"-?\d+\.?\d*", ic["glyph"])]
    xs, ys = nums[0::2], nums[1::2]
    gx0, gx1, gy0, gy1 = min(xs), max(xs), min(ys), max(ys)
    gw, gh = gx1 - gx0, gy1 - gy0
    target = 56.0                     # dp of the mark's longer side inside the 108dp canvas
    sc = target / max(gw, gh)
    tx = 54 - (gx0 + gw / 2) * sc
    ty = 54 - (gy0 + gh / 2) * sc
    def fg(fill):
        return (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            '<!-- GENERATED by tools/gen_assets.py from assets/branding/aegis-icon.svg - do not edit by hand -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="108dp"\n    android:height="108dp"\n'
            '    android:viewportWidth="108"\n    android:viewportHeight="108">\n'
            f'  <group android:translateX="{tx:.3f}" android:translateY="{ty:.3f}" android:scaleX="{sc:.5f}" android:scaleY="{sc:.5f}">\n'
            + vd_path(ic["glyph"], fill) + "\n  </group>\n</vector>\n"
        )
    write(os.path.join(RES, "drawable/ic_launcher_foreground.xml"), fg("#FFFFFFFF"))
    write(os.path.join(RES, "drawable/ic_launcher_monochrome.xml"), fg("#FF000000"))
    write(os.path.join(RES, "drawable/ic_launcher_background.xml"),
          '<?xml version="1.0" encoding="utf-8"?>\n'
          '<!-- GENERATED: tile colours sampled from the supplied app icon -->\n'
          '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    xmlns:aapt="http://schemas.android.com/aapt"\n'
          '    android:width="108dp"\n    android:height="108dp"\n    android:viewportWidth="108"\n    android:viewportHeight="108">\n'
          '    <path android:pathData="M0,0h108v108h-108z">\n        <aapt:attr name="android:fillColor">\n'
          f'            <gradient android:startX="54" android:startY="0" android:endX="54" android:endY="108" android:type="linear">\n'
          f'                <item android:offset="0" android:color="{hex_argb(ic["top"])}" />\n'
          f'                <item android:offset="1" android:color="{hex_argb(ic["bottom"])}" />\n'
          '            </gradient>\n        </aapt:attr>\n    </path>\n</vector>\n')

    # --- Kotlin: logo pieces (for the animated splash) and brand colours
    def kstr(s): return '"' + s.replace('"', '\\"') + '"'
    pieces = []
    for name in ("top-left", "top-right", "middle", "bottom"):
        shapes = ",\n            ".join(f'LogoShape({kstr(p["d"])}, 0x{BRAND["colors"][p["tone"]].lstrip("#")}FF)'.replace("FF)", ")") for p in BRAND["pieces"][name])
        pieces.append(f'        LogoPiece(\n            "{name}",\n            listOf(\n            {shapes}\n            )\n        )')
    kt = (
        "package com.ajaz.aegis.ui.brand\n\n"
        "// GENERATED by tools/gen_assets.py from assets/branding/aegis-logo.svg - do not edit by hand.\n\n"
        "class LogoShape(val pathData: String, val argb: Long)\n"
        "class LogoPiece(val name: String, val shapes: List<LogoShape>)\n\n"
        "object AegisLogoData {\n"
        f"    const val X = {x0}f\n    const val Y = {y0}f\n    const val WIDTH = {w}f\n    const val HEIGHT = {h}f\n\n"
        "    val pieces: List<LogoPiece> = listOf(\n" + ",\n".join(pieces) + "\n    )\n}\n"
    )
    kt = re.sub(r"0x([0-9A-Fa-f]{6})\)", lambda m: f"0xFF{m.group(1)})", kt)
    write(os.path.join(KT, "AegisLogoData.kt"), kt)

    # --- Kotlin: icon family
    items = []
    for n, icn in ICONS.items():
        camel = "".join(w.capitalize() for w in n.split("-"))
        s = ", ".join(kstr(d) for d in icn.get("s", []))
        f = ", ".join(kstr(d) for d in icn.get("f", []))
        items.append(f'    val {camel}: ImageVector by lazy {{ build({kstr(camel)}, listOf({s}), listOf({f})) }}')
    icons = (
        "package com.ajaz.aegis.ui.brand\n\n"
        "import androidx.compose.ui.graphics.Color\nimport androidx.compose.ui.graphics.SolidColor\nimport androidx.compose.ui.graphics.StrokeCap\n"
        "import androidx.compose.ui.graphics.StrokeJoin\nimport androidx.compose.ui.graphics.vector.ImageVector\n"
        "import androidx.compose.ui.graphics.vector.addPathNodes\nimport androidx.compose.ui.unit.dp\n\n"
        "// GENERATED by tools/gen_assets.py from tools/aegis_icons.py - do not edit by hand.\n"
        "// Same path data as the web sprite (assets/icons/aegis-icons.svg): 24x24 grid, 1.75 stroke, round caps/joins.\n\n"
        "object AegisIcons {\n"
        "    private fun build(name: String, strokes: List<String>, fills: List<String>): ImageVector {\n"
        "        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)\n"
        "        strokes.forEach {\n"
        f"            b.addPath(pathData = addPathNodes(it), stroke = SolidColor(Color.Black), strokeLineWidth = {STROKE}f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)\n"
        "        }\n"
        "        fills.forEach { b.addPath(pathData = addPathNodes(it), fill = SolidColor(Color.Black)) }\n"
        "        return b.build()\n    }\n\n" + "\n".join(items) + "\n}\n"
    )
    write(os.path.join(KT, "AegisIcons.kt"), icons)
    print("android: logo + launcher vectors, AegisLogoData.kt, AegisIcons.kt (%d icons)" % len(ICONS))


if __name__ == "__main__":
    gen_web()
    gen_android()
