"""
AEGIS icon family — single source of truth for web and Android.

Grid 24x24 · stroke 1.75 · round caps/joins · 2px optical padding · no fills unless noted.
Each icon: {"s": [stroke paths], "f": [filled paths]}.  Circles are expressed as arcs so the same
path data renders identically in SVG and in Compose (PathParser).
"""
import math

STROKE = 1.75


def circle(cx, cy, r):
    return f"M{cx - r:g} {cy:g}a{r:g} {r:g} 0 1 0 {2 * r:g} 0a{r:g} {r:g} 0 1 0 {-2 * r:g} 0z"


def gear():
    # 8-tooth gear outline (rounded by stroke-linejoin) + hub
    pts = []
    teeth, r_out, r_in = 8, 8.6, 6.4
    for i in range(teeth):
        a0 = 2 * math.pi * i / teeth
        w_out, w_in = math.radians(10.5), math.radians(16.5)
        for ang, r in ((a0 - w_in, r_in), (a0 - w_out, r_out), (a0 + w_out, r_out), (a0 + w_in, r_in)):
            pts.append((12 + r * math.sin(ang), 12 - r * math.cos(ang)))
    d = "M" + "L".join(f"{x:.2f} {y:.2f}" for x, y in pts) + "z"
    return d, circle(12, 12, 2.7)


_gear_outer, _gear_hub = gear()

ICONS = {
    # navigation / chrome
    "menu":        {"s": ["M5 9h14", "M5 15h14"]},
    "arrow-left":  {"s": ["M19 12H5", "M11 6l-6 6 6 6"]},
    "chevron-right": {"s": ["M9.5 6l6 6-6 6"]},
    "chevron-down":  {"s": ["M6 9.5l6 6 6-6"]},
    "close":       {"s": ["M6.5 6.5l11 11", "M17.5 6.5l-11 11"]},
    "search":      {"s": [circle(10.8, 10.8, 6.3), "M15.6 15.6L20 20"]},
    "plus":        {"s": ["M12 5v14", "M5 12h14"]},
    "check":       {"s": ["M5 12.5l4.5 4.5L19 7.5"]},
    "more":        {"f": [circle(12, 5.6, 1.45), circle(12, 12, 1.45), circle(12, 18.4, 1.45)]},
    # chat
    "chat":        {"s": ["M12 4a8 8 0 1 1-3.6 15.1L4.2 20.2l1-3.9A8 8 0 0 1 12 4z"]},
    "chat-temp":   {"s": ["M12 4a8 8 0 0 1 5.2 1.9", "M19.4 8.6a8 8 0 0 1 .5 5.8", "M17.8 17.4a8 8 0 0 1-5.8 2.6 8 8 0 0 1-3.6-.9L4.2 20.2l1-3.9a8 8 0 0 1-.9-3.5", "M4.6 9.7A8 8 0 0 1 7.4 5.5"]},
    "edit-square": {"s": ["M10.5 4.5H7a3 3 0 0 0-3 3V17a3 3 0 0 0 3 3h9.5a3 3 0 0 0 3-3v-3.5", "M17.6 4a1.9 1.9 0 0 1 2.7 2.7l-8.3 8.3-3.6.9.9-3.6L17.6 4z"]},
    "pencil":      {"s": ["M15.2 5.3l3.5 3.5L8.4 19.1 4 20l.9-4.4L15.2 5.3z", "M13.2 7.3l3.5 3.5"]},
    "copy":        {"s": ["M10 9h8a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2h-8a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2z", "M16 9V6.5A2.5 2.5 0 0 0 13.5 4h-7A2.5 2.5 0 0 0 4 6.5v7A2.5 2.5 0 0 0 6.5 16H8"]},
    "refresh":     {"s": ["M19.5 12a7.5 7.5 0 1 1-2.2-5.3", "M19.5 4.5v4.2h-4.2"]},
    "arrow-up":    {"s": ["M12 19V6", "M6.5 11.5L12 6l5.5 5.5"]},
    "play":        {"f": ["M8.6 6.3v11.4a.8.8 0 0 0 1.2.7l9-5.7a.8.8 0 0 0 0-1.4l-9-5.7a.8.8 0 0 0-1.2.7z"]},
    "pause":       {"s": ["M9 6.5v11", "M15 6.5v11"]},
    "stop":        {"f": ["M8.5 6.5h7a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2h-7a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2z"]},
    # input
    "mic":         {"s": ["M12 3.5a3 3 0 0 0-3 3V12a3 3 0 0 0 6 0V6.5a3 3 0 0 0-3-3z", "M6.5 11.5a5.5 5.5 0 0 0 11 0", "M12 17v3.5"]},
    "wave":        {"s": ["M5 10v4", "M8.5 7v10", "M12 4.5v15", "M15.5 8v8", "M19 10.5v3"]},
    # quick actions
    "graduation":  {"s": ["M2.5 9.5L12 5l9.5 4.5L12 14 2.5 9.5z", "M6.5 11.8V16c0 1.5 2.5 3 5.5 3s5.5-1.5 5.5-3v-4.2", "M21.5 9.5v5.5"]},
    "image":       {"s": ["M7 4h10a3 3 0 0 1 3 3v10a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3V7a3 3 0 0 1 3-3z", circle(9, 9, 1.5), "M4.2 16.5l4.6-4.6 4 4 3-3 4 4"]},
    # conversation menu / drawer
    "share":       {"s": ["M12 15V4", "M7.5 8.5L12 4l4.5 4.5", "M5 13v5a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-5"]},
    "export":      {"s": ["M12 4v11", "M7.5 10.5L12 15l4.5-4.5", "M5 19.5h14"]},
    "trash":       {"s": ["M4.5 7h15", "M9.5 7V5.2a1 1 0 0 1 1-1h3a1 1 0 0 1 1 1V7", "M6.5 7l.8 11.4a2 2 0 0 0 2 1.9h5.4a2 2 0 0 0 2-1.9L17.5 7", "M10 11v5.5", "M14 11v5.5"]},
    "pin":         {"s": ["M9 4h6l-.9 5.7 3.4 3.5V15H6.5v-1.8L9.9 9.7 9 4z", "M12 15v5"]},
    "eraser":      {"s": ["M7 20h12", "M4.8 14.2l8.4-8.4a2 2 0 0 1 2.8 0l2.2 2.2a2 2 0 0 1 0 2.8L11.4 18H8.2a2 2 0 0 1-1.4-.6l-2-2a1.5 1.5 0 0 1 0-1.2z", "M9.5 9.5l5 5"]},
    # settings
    "settings":    {"s": [_gear_outer, _gear_hub]},
    "user":        {"s": [circle(12, 8.3, 3.5), "M5 20c.8-3.7 3.7-5.6 7-5.6s6.2 1.9 7 5.6"]},
    "gift":        {"s": ["M4.5 12v6.5a2 2 0 0 0 2 2h11a2 2 0 0 0 2-2V12", "M3.5 8.2h17V12h-17z", "M12 8.2v12.3", "M12 8.2C10.5 5 7 4.5 7 6.6c0 1.5 1.6 1.6 5 1.6", "M12 8.2c1.5-3.2 5-3.7 5-1.6 0 1.5-1.6 1.6-5 1.6"]},
    "sun":         {"s": [circle(12, 12, 3.8), "M12 3.5v2", "M12 18.5v2", "M3.5 12h2", "M18.5 12h2", "M6 6l1.4 1.4", "M16.6 16.6L18 18", "M18 6l-1.4 1.4", "M7.4 16.6L6 18"]},
    "sliders":     {"s": ["M4.5 7h7", "M17.5 7h2", "M4.5 17h2", "M12.5 17h7", circle(14.5, 7, 2.3), circle(9.5, 17, 2.3)]},
    "speaker":     {"s": ["M5 10v4h3.5l4.5 3.6V6.4L8.5 10H5z", "M16.4 9.4a3.9 3.9 0 0 1 0 5.2", "M18.9 7a7.3 7.3 0 0 1 0 10"]},
    "shield":      {"s": ["M12 3.5l7 2.6v5.4c0 4.2-2.8 7.4-7 9-4.2-1.6-7-4.8-7-9V6.1l7-2.6z", "M9 12l2.2 2.2L15.5 10"]},
    "info":        {"s": [circle(12, 12, 8.5), "M12 11v5.2"], "f": [circle(12, 7.9, 1.05)]},
    "globe":       {"s": [circle(12, 12, 8.5), "M3.5 12h17", "M12 3.5c2.5 2.4 3.6 5.3 3.6 8.5s-1.1 6.1-3.6 8.5c-2.5-2.4-3.6-5.3-3.6-8.5S9.5 5.9 12 3.5z"]},
    "cpu":         {"s": ["M8.5 7h7a1.5 1.5 0 0 1 1.5 1.5v7a1.5 1.5 0 0 1-1.5 1.5h-7A1.5 1.5 0 0 1 7 15.5v-7A1.5 1.5 0 0 1 8.5 7z", "M10.5 10.5h3v3h-3z", "M9.5 4v3", "M14.5 4v3", "M9.5 17v3", "M14.5 17v3", "M4 9.5h3", "M4 14.5h3", "M17 9.5h3", "M17 14.5h3"]},
    "motion":      {"s": ["M3 12c3 0 3-6 6-6s3 12 6 12 3-6 6-6"]},
    "warning":     {"s": ["M12 4.2l8.4 14.6H3.6L12 4.2z", "M12 10v4.2"], "f": [circle(12, 17.1, 0.95)]},
}
