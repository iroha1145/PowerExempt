"""把几张截图等高拼成一张，方便一次看完。用法：uv run --with pillow python tools/sheet.py <输出> <高度> <图>..."""
import sys

from PIL import Image

out, height, *paths = sys.argv[1:]
height, gap = int(height), 24
shots = []
for path in paths:
    image = Image.open(path).convert("RGB")
    shots.append(image.resize((round(image.width * height / image.height), height), Image.LANCZOS))
sheet = Image.new("RGB", (sum(s.width for s in shots) + gap * (len(shots) + 1), height + gap * 2), "#c9ced8")
x = gap
for shot in shots:
    sheet.paste(shot, (x, gap))
    x += shot.width + gap
sheet.save(out)
