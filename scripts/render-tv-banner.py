#!/usr/bin/env python3
"""Render our existing vector artwork as an opaque legacy-launcher PNG.

Requires CairoSVG 2.9.1 and Pillow 13.0.0; see design/assets/README.md.
"""
import io
from pathlib import Path
import xml.etree.ElementTree as ET

import cairosvg
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"
vector = ET.parse(ROOT / "design/assets/tv_banner.xml").getroot()
svg = ET.Element("svg", xmlns="http://www.w3.org/2000/svg", viewBox="0 0 320 180")
for path in vector:
    attributes = {}
    for source, target in {
        "pathData": "d", "fillColor": "fill", "strokeColor": "stroke",
        "strokeWidth": "stroke-width", "strokeLineCap": "stroke-linecap",
        "strokeLineJoin": "stroke-linejoin",
    }.items():
        value = path.get(ANDROID + source)
        if value is not None:
            attributes[target] = "none" if value == "@android:color/transparent" else value
    ET.SubElement(svg, "path", attributes)
rendered = cairosvg.svg2png(bytestring=ET.tostring(svg), output_width=640, output_height=360)
image = Image.open(io.BytesIO(rendered))
assert image.convert("RGBA").getchannel("A").getextrema() == (255, 255)
destination = ROOT / "app/src/main/res/drawable-nodpi/tv_banner.png"
destination.parent.mkdir(parents=True, exist_ok=True)
image.convert("RGB").save(destination, optimize=True)
print(destination.relative_to(ROOT))
