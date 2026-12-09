"""2.92.0: compiles StatusEdge.kt's AGSL shader with Skia (pip install skia-python) and renders it at rest, with the
curve pulse and with Boost's pulse over a light Scene-like picture (Robolectric can't: Android's software canvas
refuses RuntimeShader). The strip of 1024 colors is upstream's ramp along its diagonal (status_edge.py).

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
# upstream's ramp + diagonal (status_edge.py)
COLORS = {(22,127,64): ('0A3F25','07863C','65D527','D7FF60'), (218,111,37): ('B92B0C','F34B0D','FF9718','FFDA65')}
def ramp(role):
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
    stroke, outer = round(7 * 80 / 100) * H / 240, 36.533333 * H / 240   # 2.92.2: the comma four's frame scaled by height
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
print("rendered")
