"""2.92.0: compiles StatusEdge.kt's AGSL shader with Skia (pip install skia-python) and renders it at rest, with the
curve pulse and with Boost's pulse over a light Scene-like picture (Robolectric can't: Android's software canvas
refuses RuntimeShader). The strip of 1024 colors is upstream's ramp along its diagonal (status_edge.py).
2.98.0: every colour the comma sends (EdgeMath.kt's ramps; a colour without one is drawn plain), and
agsl_states.png - one tile per border the comma can show.

  python3 status_edge_agsl.py app/app/src/main/java/com/starpilot/starview/StatusEdge.kt OUT_DIR
"""
import re, sys, math
import numpy as np, skia
src = open(sys.argv[1]).read()
sksl = re.search(r'private const val SHADER = """(.*?)"""', src, re.S).group(1)
effect = skia.RuntimeEffect.MakeForShader(sksl); err = "see stderr"
if effect is None:
    print("COMPILE ERROR:", err); sys.exit(1)
print("compiled OK")
# upstream's ramp + diagonal (status_edge.py); the ramps as EdgeMath.kt has them
import os
edge_math = open(os.path.join(os.path.dirname(sys.argv[1]), 'EdgeMath.kt')).read()
NAMED = {n: tuple(int(v) for v in m) for n, *m in re.findall(r'val (\w+) = rgb\((\d+), (\d+), (\d+)\)', edge_math)}
COLORS = {}
for key, stops in re.findall(r'^\s*(rgb\(\d+, \d+, \d+\)|[A-Z]+) to arrayOf\(([^)]*)\)', edge_math, re.M):
    rgb_ = tuple(int(v) for v in re.findall(r'\d+', key)) if key.startswith('rgb') else NAMED[key]
    COLORS[rgb_] = tuple(re.findall(r'"([0-9A-F]{6})"', stops))
def ramp(role):
    if role not in COLORS:   # plain (off, override): one colour all round
        return np.tile(np.array(role, np.uint8), (512, 1))
    rgb = np.array([tuple(bytes.fromhex(c)) for c in COLORS[role]]) / 255.0
    linear = np.where(rgb <= 0.04045, rgb / 12.92, ((rgb + 0.055) / 1.055) ** 2.4)
    lms = np.array([[0.41222147, 0.53633254, 0.05144599], [0.21190350, 0.68069955, 0.10739696], [0.08830246, 0.28171884, 0.62997870]])
    axes = np.array([[0.21045426, 0.79361779, -0.00407205], [1.97799850, -2.42859221, 0.45059371], [0.02590404, 0.78277177, -0.80867577]])
    lab = np.cbrt(linear @ lms.T) @ axes.T
    samples = np.column_stack([np.interp(np.linspace(0, 3, 512), range(4), v) for v in lab.T])
    linear = np.clip(((samples @ np.linalg.inv(axes).T) ** 3) @ np.linalg.inv(lms).T, 0, 1)
    return np.rint(255 * np.where(linear <= 0.0031308, 12.92 * linear, 1.055 * linear ** (1 / 2.4) - 0.055)).astype(np.uint8)
W, H, D = 1280, 800, 1.0
PHASE = np.arange(1024) / 1024
dist = (PHASE * (2 * (W + H)) + W / 2) % (2 * (W + H))
px = np.interp(dist, [0, W, W + H, 2 * W + H, 2 * (W + H)], [0, 1, 1, 0, 0]); py = np.interp(dist, [0, W, W + H, 2 * W + H, 2 * (W + H)], [0, 0, 1, 1, 0])
diag = 0.74 * px + 0.26 * py
def strip(role):
    s = ramp(role)[((1.0 - diag) * 511).astype(int)]
    a = np.concatenate([s, np.full((1024, 1), 255, np.uint8)], axis=1).reshape(1, 1024, 4)
    img = skia.Image.fromarray(np.ascontiguousarray(a), colorType=skia.ColorType.kRGBA_8888_ColorType)
    return img.makeShader(skia.TileMode.kRepeat, skia.TileMode.kClamp, skia.SamplingOptions(skia.FilterMode.kLinear))
def shot(name, role, pulse):
    surf = skia.Surface(W, H); c = surf.getCanvas()
    c.clear(skia.Color(226, 230, 235))
    p = skia.Paint(AntiAlias=True, Color=skia.Color(184, 190, 198))
    path = skia.Path(); path.moveTo(560, 150); path.lineTo(720, 150); path.lineTo(1120, 800); path.lineTo(160, 800); path.close(); c.drawPath(path, p)
    stroke, outer = 6 * D, 29 * D   # the tablet's own frame (2.92.3)
    def bands(d, paint):
        for r in ((0, 0, W, d), (0, H - d, W, H), (0, d, d, H - d), (W - d, d, W, H - d)):
            c.drawRect(skia.Rect.MakeLTRB(*r), paint)
    for pv, depth in ((0.0, math.ceil(outer + 1)), (pulse, math.ceil(outer + H / 12))):
        if pv == 0.0 and depth != math.ceil(outer + 1):
            continue
        b = skia.RuntimeShaderBuilder(effect)
        b.setUniform('geometry', [W, H, outer - stroke, stroke]); b.setUniform('pulse', float(pv)); b.setChild('strip', strip(role))
        bands(depth, skia.Paint(Shader=b.makeShader()))
    surf.makeImageSnapshot().save(sys.argv[2] + '/' + name, skia.kPNG)
shot('agsl_rest.png', (22, 127, 64), 0.0)
shot('agsl_curve.png', (218, 111, 37), 0.48)
shot('agsl_boost.png', (22, 127, 64), -0.48)
# 2.98.0: the borders the comma four shows (border_cues.py COLORS), one tile each
STATES = [("Engaged", (22, 127, 64), 0.0), ("Always On Lateral", (10, 186, 181), 0.0), ("Slowing down", (218, 111, 37), 0.0),
          ("Curve slowdown pulse", (218, 111, 37), 0.48), ("Extra Boost", (22, 127, 64), -0.48), ("Traffic Mode", (201, 34, 49), 0.0),
          ("Gas override", (145, 155, 149), 0.0), ("openpilot on the pedals only", (255, 105, 180), 0.0)]
from PIL import Image, ImageDraw, ImageFont
tiles = []
for i, (label, role, pv) in enumerate(STATES):
    shot(f'state_{i}.png', role, pv)
    im = Image.open(sys.argv[2] + f'/state_{i}.png').convert('RGB').resize((640, 400))
    ImageDraw.Draw(im).text((24, 352), label, fill=(20, 20, 20), font=ImageFont.load_default(28))
    tiles.append(im); os.remove(sys.argv[2] + f'/state_{i}.png')
sheet = Image.new('RGB', (2 * 640 + 30, 4 * 400 + 50), (13, 16, 20))
for i, im in enumerate(tiles):
    sheet.paste(im, (10 + (i % 2) * 650, 10 + (i // 2) * 410))
sheet.save(sys.argv[2] + '/agsl_states.png')
print("rendered")
