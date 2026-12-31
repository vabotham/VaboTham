#!/usr/bin/env python3
"""Regenerate canonical VaboTham Concept 1 (Folded Ribbon V-Check) SVG assets.

Writes:
  - vabotham_icon_rounded.svg   (512x512, rx=112 squircle)
  - vabotham_icon_fullbleed.svg (512x512, rx=0 square master)
  - vabotham_mark_white.svg     (512x512, transparent foreground mark)

Pass --render-png to also regenerate PNG derivatives (requires `rsvg-convert`
on PATH; Pillow flattens the Play Store icon to opaque RGB if installed).
"""

import argparse
import math
import shutil
import subprocess
from pathlib import Path

OUT_DIR = Path(__file__).resolve().parent


def rounded_poly(pts, radii):
    """Build SVG path for polygon with per-vertex corner radius."""
    d = []
    n = len(pts)
    for i in range(n):
        p_prev = pts[(i - 1) % n]
        p = pts[i]
        p_next = pts[(i + 1) % n]
        r = radii[i]
        if r <= 0:
            d.append(("L" if i > 0 else "M") + f" {p[0]:.2f} {p[1]:.2f}")
            continue
        v1 = (p_prev[0] - p[0], p_prev[1] - p[1])
        v2 = (p_next[0] - p[0], p_next[1] - p[1])
        l1 = math.hypot(*v1)
        l2 = math.hypot(*v2)
        u1 = (v1[0] / l1, v1[1] / l1)
        u2 = (v2[0] / l2, v2[1] / l2)
        dot = max(-1.0, min(1.0, u1[0] * u2[0] + u1[1] * u2[1]))
        angle = math.acos(dot)
        tan_half = math.tan(angle / 2.0)
        dist = r / tan_half if tan_half > 1e-6 else 0.0
        dist = min(dist, l1 * 0.48, l2 * 0.48)
        actual_r = dist * tan_half
        s = (p[0] + u1[0] * dist, p[1] + u1[1] * dist)
        e = (p[0] + u2[0] * dist, p[1] + u2[1] * dist)
        d.append(("L" if i > 0 else "M") + f" {s[0]:.2f} {s[1]:.2f}")
        cross = u1[0] * u2[1] - u1[1] * u2[0]
        sweep = 0 if cross > 0 else 1
        d.append(f"A {actual_r:.2f} {actual_r:.2f} 0 0 {sweep} {e[0]:.2f} {e[1]:.2f}")
    d.append("Z")
    return " ".join(d)


def build_paths():
    m = 0.45
    y_bot = 396.0
    y_left_top = 186.0
    y_right_top = 116.0
    w = 82.0
    lob_x = 194.0
    rob_x = 296.0

    lo_top = (lob_x - m * (y_bot - y_left_top), y_left_top)
    li_top = (lob_x + w - m * (y_bot - y_left_top), y_left_top)
    lo_bot = (lob_x, y_bot)

    ro_top = (rob_x + m * (y_bot - y_right_top), y_right_top)
    ri_top = (rob_x - w + m * (y_bot - y_right_top), y_right_top)
    ro_bot = (rob_x, y_bot)

    dy_notch = (2 * w - (rob_x - lob_x)) / (2 * m)
    notch = (lob_x + w - m * dy_notch, y_bot - dy_notch)

    min_x = min(lo_top[0], ro_top[0])
    max_x = max(lo_top[0], ro_top[0])
    shift_x = 256.0 - (min_x + max_x) / 2.0
    shift_y = 256.0 - (y_right_top + y_bot) / 2.0

    def sh(p):
        return (p[0] + shift_x, p[1] + shift_y)

    lo_top, li_top, lo_bot = map(sh, (lo_top, li_top, lo_bot))
    ro_top, ri_top, ro_bot = map(sh, (ro_top, ri_top, ro_bot))
    notch = sh(notch)

    yb = y_bot + shift_y
    seam_bot = (notch[0] + m * (yb - notch[1]), yb)
    t_exact = (ro_bot[0] - (notch[0] + m * (yb - notch[1]))) / (2 * m)
    fold_top = (notch[0] + m * t_exact, notch[1] - t_exact)

    right_arm = rounded_poly([notch, ri_top, ro_top, ro_bot, seam_bot], [0, 12, 12, 10, 0])
    fold = (
        f"M {notch[0]:.2f} {notch[1]:.2f} "
        f"L {fold_top[0]:.2f} {fold_top[1]:.2f} "
        f"L {ro_bot[0]:.2f} {ro_bot[1]:.2f} "
        f"L {seam_bot[0]:.2f} {seam_bot[1]:.2f} Z"
    )
    left_arm = rounded_poly([lo_top, li_top, notch, seam_bot, lo_bot], [12, 12, 0, 0, 12])
    return right_arm, fold, left_arm


def make_icon_svg(right_arm, fold, left_arm, rx):
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" viewBox="0 0 512 512">\n'
        "  <defs>\n"
        '    <linearGradient id="bgGrad" x1="0%" y1="0%" x2="100%" y2="100%">\n'
        '      <stop offset="0%" stop-color="#6366F1"/>\n'
        '      <stop offset="100%" stop-color="#4F46E5"/>\n'
        "    </linearGradient>\n"
        "  </defs>\n"
        f'  <rect x="0" y="0" width="512" height="512" rx="{rx}" fill="url(#bgGrad)"/>\n'
        f'  <path d="{right_arm}" fill="#FFFFFF"/>\n'
        f'  <path d="{fold}" fill="#C7D2FE"/>\n'
        f'  <path d="{left_arm}" fill="#FFFFFF"/>\n'
        "</svg>\n"
    )


def make_mark_svg(right_arm, fold, left_arm):
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" viewBox="0 0 512 512">\n'
        f'  <path d="{right_arm}" fill="#FFFFFF"/>\n'
        f'  <path d="{fold}" fill="#C7D2FE"/>\n'
        f'  <path d="{left_arm}" fill="#FFFFFF"/>\n'
        "</svg>\n"
    )


def render_pngs():
    if not shutil.which("rsvg-convert"):
        raise SystemExit("rsvg-convert is required for --render-png")
    jobs = [
        ("vabotham_icon_rounded.svg", "vabotham_logo_512.png", 512),
        ("vabotham_icon_rounded.svg", "vabotham_favicon_64.png", 64),
        ("vabotham_icon_fullbleed.svg", "vabotham_playstore_1024.png", 1024),
    ]
    for src, dst, size in jobs:
        subprocess.run(
            ["rsvg-convert", "-w", str(size), "-h", str(size), "-o", str(OUT_DIR / dst), str(OUT_DIR / src)],
            check=True,
        )
    # Flatten Play Store icon to opaque RGB (no alpha channel) if Pillow is available.
    try:
        from PIL import Image

        ps_path = OUT_DIR / "vabotham_playstore_1024.png"
        im = Image.open(ps_path)
        if im.mode != "RGB":
            im.convert("RGB").save(ps_path)
    except ImportError:
        pass


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--render-png", action="store_true", help="Re-render PNG files via rsvg-convert")
    args = parser.parse_args()

    right_arm, fold, left_arm = build_paths()
    (OUT_DIR / "vabotham_icon_rounded.svg").write_text(make_icon_svg(right_arm, fold, left_arm, 112), encoding="utf-8")
    (OUT_DIR / "vabotham_icon_fullbleed.svg").write_text(make_icon_svg(right_arm, fold, left_arm, 0), encoding="utf-8")
    (OUT_DIR / "vabotham_mark_white.svg").write_text(make_mark_svg(right_arm, fold, left_arm), encoding="utf-8")

    if args.render_png:
        render_pngs()
    print(f"Generated brand SVGs in {OUT_DIR}")


if __name__ == "__main__":
    main()
