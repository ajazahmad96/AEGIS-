#!/usr/bin/env python3
"""
Traces the official AEGIS PNG artwork into clean SVG vector shapes (no embedded raster).

  python3 tools/trace_brand.py <logo.png> <icon.png>

Outputs (master vector sources):
  assets/branding/aegis-logo.svg    blue mark (3 facet tones), transparent background
  assets/branding/aegis-icon.svg    white mark on the blue rounded-square tile
  assets/branding/brand.json        shared geometry/colours consumed by tools/gen_assets.py

All edges of the artwork are straight, so shapes are fitted as polygons.
Re-run only if the source artwork changes.
"""
import json, sys, os
import cv2, numpy as np

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "assets", "branding")
SC = 4  # super-sampling for sub-pixel edges


def lum(rgb):
    return rgb.astype(np.float32) @ np.array([0.299, 0.587, 0.114], np.float32)


def contours_of(binary_up, eps_px, min_area_px):
    """binary_up: uint8 {0,1} at SC x resolution -> list of (outer, [holes]) polygons in source px."""
    cnts, hier = cv2.findContours(binary_up, cv2.RETR_CCOMP, cv2.CHAIN_APPROX_NONE)
    out = []
    if hier is None:
        return out
    hier = hier[0]
    for i, c in enumerate(cnts):
        if hier[i][3] != -1:
            continue  # holes handled with their parent
        if cv2.contourArea(c) < min_area_px * SC * SC:
            continue
        outer = cv2.approxPolyDP(c, eps_px * SC, True)[:, 0, :].astype(np.float64) / SC
        holes = []
        j = hier[i][2]
        while j != -1:
            if cv2.contourArea(cnts[j]) >= min_area_px * SC * SC:
                h = cv2.approxPolyDP(cnts[j], eps_px * SC, True)[:, 0, :].astype(np.float64) / SC
                holes.append(h)
            j = hier[j][0]
        out.append((outer, holes))
    return out


def snap_to(poly, targets, tol_vertex=3.0, tol_edge=2.2):
    """Snap overlay vertices onto silhouette vertices/edges so shared borders are collinear (no seams)."""
    verts = np.vstack(targets)
    res = []
    for p in poly:
        d = np.hypot(*(verts - p).T)
        k = int(d.argmin())
        if d[k] <= tol_vertex:
            res.append(verts[k].copy()); continue
        best, bd = p, tol_edge
        for t in targets:
            a, b = t, np.roll(t, -1, axis=0)
            ab = b - a
            tt = np.clip(((p - a) * ab).sum(1) / np.maximum((ab * ab).sum(1), 1e-9), 0, 1)
            proj = a + ab * tt[:, None]
            dd = np.hypot(*(proj - p).T)
            m = int(dd.argmin())
            if dd[m] < bd:
                bd, best = dd[m], proj[m]
        res.append(np.array(best))
    out = []
    for p in res:  # drop consecutive duplicates
        if not out or np.hypot(*(p - out[-1])) > 0.05:
            out.append(p)
    if len(out) > 1 and np.hypot(*(out[0] - out[-1])) <= 0.05:
        out.pop()
    return np.array(out)


def fmt(poly):
    pts = [f"{x:.1f}".rstrip("0").rstrip(".") + " " + f"{y:.1f}".rstrip("0").rstrip(".") for x, y in poly]
    return "M" + " L".join(pts) + " Z"


def path_of(poly_group):
    return " ".join(fmt(o) + (" " + " ".join(fmt(h) for h in holes) if holes else "") for o, holes in poly_group)


# ----------------------------------------------------------------------------------------- LOGO
def trace_logo(png):
    """Returns pieces: name -> {"base": [...], "light": [...], "mid": [...]} (polygons in source px)."""
    bgr = cv2.imread(png)
    rgb = cv2.cvtColor(bgr, cv2.COLOR_BGR2RGB)
    L = lum(rgb)
    H, W = L.shape
    up = cv2.resize(L, None, fx=SC, fy=SC, interpolation=cv2.INTER_CUBIC)
    sil_up = (up < 165).astype(np.uint8)  # ~50 % coverage between white (255) and glyph (~60)

    # facet classes from smoothed luminance (light ~71, mid ~61, dark ~53)
    Ls = cv2.GaussianBlur(L, (0, 0), 2.0)
    glyph = cv2.GaussianBlur(L, (0, 0), 0.8) < 165
    light = (glyph & (Ls >= 66.5)).astype(np.uint8)
    mid = (glyph & (Ls < 66.5) & (Ls >= 57.5)).astype(np.uint8)
    k = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (7, 7))
    def clean(m):
        m = cv2.morphologyEx(m, cv2.MORPH_OPEN, k)
        m = cv2.morphologyEx(m, cv2.MORPH_CLOSE, k)
        return m
    def up_bin(m):
        return (cv2.resize(m * 255, None, fx=SC, fy=SC, interpolation=cv2.INTER_CUBIC) > 127).astype(np.uint8)

    # The right-hand cap touches the small middle piece at a single corner point. Cut a tiny disc
    # there so the silhouette splits into the 4 separate pieces, then restore the sharp apex below.
    CONTACT = np.array([582.0, 299.5])
    cut = np.zeros_like(sil_up)
    cv2.circle(cut, (int(CONTACT[0] * SC), int(CONTACT[1] * SC)), int(5 * SC), 1, -1)
    split_up = sil_up & (1 - cut)
    split_up = cv2.morphologyEx(split_up, cv2.MORPH_OPEN, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (5, 5)))
    comps = contours_of(split_up, eps_px=1.6, min_area_px=900)
    assert len(comps) == 4, len(comps)
    def snap_apex(poly):
        out = []
        for p in poly:
            q = CONTACT.copy() if np.hypot(*(p - CONTACT)) < 8.5 else p
            if not out or np.hypot(*(q - out[-1])) > 0.05:
                out.append(q)
        if len(out) > 1 and np.hypot(*(out[0] - out[-1])) <= 0.05:
            out.pop()
        return np.array(out)
    comps = [(snap_apex(o), [snap_apex(h) for h in hs]) for o, hs in comps]
    cap_idx = [i for i, c in enumerate(comps) if c[0].mean(0)[0] > 640 and c[0].mean(0)[1] < 520]
    cap = [comps[i] for i in cap_idx]
    rest = [c for i, c in enumerate(comps) if i not in cap_idx]
    assert len(cap) == 1 and len(rest) == 3, (len(cap), len(rest))

    light_p = contours_of(up_bin(clean(light)) & split_up, eps_px=3.0, min_area_px=900)  # & silhouette: never covers holes/tips
    rest_targets = [o for o, _ in rest] + [h for _, hs in rest for h in hs]
    def belongs(poly):
        c = poly.mean(0).astype(np.float32)
        for idx, (o, _) in enumerate(rest):
            if cv2.pointPolygonTest(o.astype(np.float32), (float(c[0]), float(c[1])), False) >= 0:
                return idx
        return None
    pieces = [{"base": [r], "light": [], "mid": []} for r in rest]
    for o, hs in light_p:
        o2 = snap_to(o, rest_targets)
        hs2 = [snap_to(h, rest_targets) for h in hs]
        idx = belongs(o2)
        if idx is not None and len(o2) >= 3:
            pieces[idx]["light"].append((o2, hs2))
    named = {}
    for g in pieces:
        c = g["base"][0][0].mean(0)
        if c[1] > 600: named["bottom"] = g
        elif c[0] < 480: named["top-left"] = g
        else: named["middle"] = g
    named["top-right"] = {"base": [], "light": [], "mid": cap}
    assert len(named) == 4, named.keys()
    return named, (H, W)


# ----------------------------------------------------------------------------------------- ICON
def trace_icon(png):
    im = cv2.imread(png, cv2.IMREAD_UNCHANGED)
    rgb = cv2.cvtColor(im[:, :, :3], cv2.COLOR_BGR2RGB)
    # The supplied tile has black (or transparent) corners: the tile itself is the non-black area.
    a = ((rgb.max(2) > 12) * 255).astype(np.uint8)
    if im.shape[2] == 4:
        a = np.minimum(a, im[:, :, 3])
    H, W = a.shape
    # white glyph = very bright & opaque
    mn = rgb.min(2).astype(np.float32)
    up = cv2.resize(mn, None, fx=SC, fy=SC, interpolation=cv2.INTER_CUBIC)
    glyph_up = (up > 150).astype(np.uint8)
    # restrict to opaque area
    opaque_up = cv2.resize(a, None, fx=SC, fy=SC, interpolation=cv2.INTER_LINEAR) > 200
    glyph_up &= opaque_up.astype(np.uint8)
    glyph = contours_of(glyph_up, eps_px=1.6, min_area_px=400)
    # tile: corner radius from the alpha mask along the top edge
    row0 = np.where(a[0] > 127)[0]
    r = int(row0.min()) if len(row0) else 0  # first opaque x on row 0 ~ radius-ish
    col = np.where(a[:, 0] > 127)[0]
    r2 = int(col.min()) if len(col) else 0
    # sample background colours (top centre / bottom centre) for a faint vertical gradient
    top = rgb[int(H * 0.04):int(H * 0.06), int(W * 0.45):int(W * 0.55)].reshape(-1, 3).mean(0)
    bot = rgb[int(H * 0.95):int(H * 0.97), int(W * 0.45):int(W * 0.55)].reshape(-1, 3).mean(0)
    return glyph, (H, W), (r, r2), top, bot, a


def hexc(c):
    return "#%02X%02X%02X" % tuple(int(round(v)) for v in c)


def main(logo_png, icon_png):
    os.makedirs(OUT, exist_ok=True)
    pieces, _ = trace_logo(logo_png)
    allpts = np.vstack([o for g in pieces.values() for o, _ in (g["base"] + g["mid"])])
    x0, y0 = np.floor(allpts.min(0)) - 6
    x1, y1 = np.ceil(allpts.max(0)) + 6
    vb = [int(x0), int(y0), int(x1 - x0), int(y1 - y0)]

    # facet colours = median of the real artwork pixels of each class (eroded to avoid edge blending)
    rgb = cv2.cvtColor(cv2.imread(logo_png), cv2.COLOR_BGR2RGB)
    Lm = lum(rgb); Ls = cv2.GaussianBlur(Lm, (0, 0), 2.0); gl = cv2.GaussianBlur(Lm, (0, 0), 0.8) < 150
    er = cv2.erode(gl.astype(np.uint8), np.ones((9, 9), np.uint8)).astype(bool)
    COL = {}
    for name, sel in (("light", er & (Ls >= 66.5)), ("mid", er & (Ls < 66.5) & (Ls >= 57.5)), ("dark", er & (Ls < 57.5))):
        COL[name] = hexc(np.median(rgb[sel], axis=0))

    seq = ["top-left", "top-right", "middle", "bottom"]  # splash choreography order
    svg = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{vb[0]} {vb[1]} {vb[2]} {vb[3]}" role="img" aria-label="AEGIS logo">',
           "  <title>AEGIS</title>"]
    data = {"viewBox": vb, "colors": COL, "pieces": {}}
    for n in seq:
        g = pieces[n]
        svg.append(f'  <g id="piece-{n}">')
        parts = []
        if g["base"]: parts.append(("dark", g["base"]))
        if g["mid"]: parts.append(("mid", g["mid"]))
        if g["light"]: parts.append(("light", g["light"]))
        data["pieces"][n] = []
        for tone, polys in parts:
            d = path_of(polys)
            svg.append(f'    <path fill="{COL[tone]}" fill-rule="evenodd" d="{d}"/>')
            data["pieces"][n].append({"tone": tone, "d": d})
        svg.append("  </g>")
    svg.append("</svg>")
    open(os.path.join(OUT, "aegis-logo.svg"), "w").write("\n".join(svg) + "\n")

    # ---- icon
    glyph, (H, W), (r1, r2), top, bot, alpha = trace_icon(icon_png)
    # corner radius: measure at the diagonal for robustness
    diag = np.where(alpha.diagonal() > 127)[0][0]
    radius = round(diag / (1 - 1 / np.sqrt(2)) / 1.0)  # point on the arc at 45 deg: d = r(1-1/sqrt2)*sqrt2 along diagonal -> approx
    # derive from 45-degree arc point: offset from corner along each axis = r(1 - 1/sqrt(2))
    radius = round(diag / (1 - 1 / np.sqrt(2)))
    d_glyph = path_of(glyph)
    icon = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" role="img" aria-label="AEGIS app icon">',
            "  <title>AEGIS</title>",
            "  <defs>",
            '    <linearGradient id="tile" x1="0" y1="0" x2="0" y2="1">',
            f'      <stop offset="0" stop-color="{hexc(top)}"/>',
            f'      <stop offset="1" stop-color="{hexc(bot)}"/>',
            "    </linearGradient>",
            "  </defs>",
            f'  <rect width="{W}" height="{H}" rx="{radius}" fill="url(#tile)"/>',
            f'  <path id="mark" fill="#FFFFFF" fill-rule="evenodd" d="{d_glyph}"/>',
            "</svg>"]
    open(os.path.join(OUT, "aegis-icon.svg"), "w").write("\n".join(icon) + "\n")
    data["icon"] = {"size": [W, H], "radius": int(radius), "top": hexc(top), "bottom": hexc(bot), "glyph": d_glyph}
    json.dump(data, open(os.path.join(OUT, "brand.json"), "w"), indent=1)
    print("logo viewBox", vb, "colors", COL)
    print("icon tile", W, H, "radius", radius, "gradient", hexc(top), "->", hexc(bot))


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
