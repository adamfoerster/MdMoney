#!/usr/bin/env python3
"""Renders every platform's app icon from one drawing: the MdMoney balance scale.

The drawing is the `i-money` symbol of the Família Md logo sheet, without its inner frame.
Needs `rsvg-convert`, `iconutil` (macOS) and Pillow. Run from anywhere; rewrites the icons in place.
"""
import json
import subprocess
import tempfile
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
PAPER, INK, BRASS = "#F4EEE2", "#28221B", "#9C7C43"
# (path, stroke width), in the symbol's 120-unit space.
STROKES = [
    ("M30 44 L20 68 M30 44 L40 68 M90 44 L80 68 M90 44 L100 68", 3),
    ("M60 36 L60 88 M46 88 L74 88 M30 44 L90 44 M18 68 L42 68 M78 68 L102 68", 6),
]
WEIGHT = "M22 57 a8 8 0 1 0 16 0 a8 8 0 1 0 -16 0 Z"
CENTER = (60, 62)  # of the drawing, not of the 120 box


def svg(scale, tile=""):
    """A 1024px icon with the scale centred at `scale` pixels per unit, over `tile`."""
    strokes = "".join(
        f'<path d="{d}" fill="none" stroke="{INK}" stroke-width="{w}" stroke-linecap="square"/>'
        for d, w in STROKES
    )
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" width="1024" height="1024">'
        f"{tile}<g transform=\"translate({512 - CENTER[0] * scale} {512 - CENTER[1] * scale}) "
        f'scale({scale})">{strokes}<path d="{WEIGHT}" fill="{BRASS}"/></g></svg>'
    )


def render(source, size, out):
    out.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(
        ["rsvg-convert", "-w", str(size), "-h", str(size), "-o", str(out)],
        input=source.encode(), check=True,
    )


def rounded(inset, radius):
    side = 1024 - 2 * inset
    return f'<rect x="{inset}" y="{inset}" width="{side}" height="{side}" rx="{radius}" fill="{PAPER}"/>'


def macos():
    source = svg(7.4, rounded(100, 185))
    with tempfile.TemporaryDirectory() as tmp:
        iconset = Path(tmp) / "MdMoney.iconset"
        for n in (16, 32, 128, 256, 512):
            render(source, n, iconset / f"icon_{n}x{n}.png")
            render(source, n * 2, iconset / f"icon_{n}x{n}@2x.png")
        out = ROOT / "composeApp/icons/MdMoney.icns"
        out.parent.mkdir(parents=True, exist_ok=True)
        subprocess.run(["iconutil", "-c", "icns", str(iconset), "-o", str(out)], check=True)


def windows():
    source = svg(9.6, rounded(0, 120))
    png = ROOT / "composeApp/src/jvmMain/resources/icon.png"  # the running window's icon
    render(source, 512, png)
    Image.open(png).save(
        ROOT / "composeApp/icons/MdMoney.ico",
        sizes=[(n, n) for n in (16, 24, 32, 48, 64, 128, 256)],
    )


def ios():
    catalog = ROOT / "iosApp/iosApp/Assets.xcassets"
    appicon = catalog / "AppIcon.appiconset"
    png = appicon / "icon.png"
    render(svg(8.4, f'<rect width="1024" height="1024" fill="{PAPER}"/>'), 1024, png)
    Image.open(png).convert("RGB").save(png)  # the App Store rejects an alpha channel
    info = {"author": "xcode", "version": 1}
    (catalog / "Contents.json").write_text(json.dumps({"info": info}, indent=2) + "\n")
    image = {"filename": "icon.png", "idiom": "universal", "platform": "ios", "size": "1024x1024"}
    (appicon / "Contents.json").write_text(json.dumps({"images": [image], "info": info}, indent=2) + "\n")


def android():
    res = ROOT / "composeApp/src/androidMain/res"

    def vector(ink, brass):
        paths = "".join(
            f'        <path android:pathData="{d}" android:strokeColor="{ink}"\n'
            f'            android:strokeWidth="{w}" android:strokeLineCap="square" />\n'
            for d, w in STROKES
        )
        # 0.6 keeps the drawing inside the adaptive icon's 66dp safe circle.
        return (
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="108dp" android:height="108dp"\n'
            '    android:viewportWidth="108" android:viewportHeight="108">\n'
            f'    <group android:scaleX="0.6" android:scaleY="0.6"\n'
            f'        android:translateX="{54 - CENTER[0] * 0.6:g}" android:translateY="{54 - CENTER[1] * 0.6:g}">\n'
            f'{paths}        <path android:pathData="{WEIGHT}" android:fillColor="{brass}" />\n'
            "    </group>\n</vector>\n"
        )

    files = {
        "drawable/ic_launcher_foreground.xml": vector(INK, BRASS),
        "values/ic_launcher_background.xml":
            f'<resources>\n    <color name="ic_launcher_background">{PAPER}</color>\n</resources>\n',
        "mipmap-anydpi-v26/ic_launcher.xml":
            '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
            '    <background android:drawable="@color/ic_launcher_background" />\n'
            '    <foreground android:drawable="@drawable/ic_launcher_foreground" />\n'
            '    <monochrome android:drawable="@drawable/ic_launcher_foreground" />\n'
            "</adaptive-icon>\n",
    }
    for name, text in files.items():
        (res / name).parent.mkdir(parents=True, exist_ok=True)
        (res / name).write_text(text)


if __name__ == "__main__":
    macos()
    windows()
    ios()
    android()
