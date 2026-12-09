"""2.92.2: the comma four's border as its own software renderer draws it (status_edge.py, Dec 8: the frame, the sweep's
resting gradient, the glow) next to the tablet's AGSL (StatusEdge.kt, old and new), at rest, at a curve pulse's peak and
at a Boost breath's peak, over the same camera-like picture. pip install skia-python pillow numpy.

  python3 status_edge_compare.py OLD/StatusEdge.kt app/app/src/main/java/com/starpilot/starview/StatusEdge.kt out.png
"""
import re, sys, math
import numpy as np, skia
from PIL import Image, ImageDraw, ImageFont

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

def strip_colors(role, W, H):
    PHASE = np.arange(1024) / 1024
    dist = (PHASE * (2 * (W + H)) + W / 2) % (2 * (W + H))
    px = np.interp(dist, [0, W, W + H, 2 * W + H, 2 * (W + H)], [0, 1, 1, 0, 0]); py = np.interp(dist, [0, W, W + H, 2 * W + H, 2 * (W + H)], [0, 0, 1, 1, 0])
    return ramp(role)[((1.0 - (0.74 * px + 0.26 * py)) * 511).astype(int)]

def scene(W, H):
    """a camera-like road picture, the same at any size"""
    y, x = np.mgrid[0:H, 0:W] / np.array([H, W])[:, None, None]
    img = np.zeros((H, W, 3))
    sky = np.array([70, 92, 120]) * (1 - y[..., None]) + np.array([150, 160, 170]) * y[..., None]
    img[:] = sky
    horizon = 0.45
    ground = y > horizon
    img[ground] = np.array([58, 60, 62])
    t = np.clip((y - horizon) / (1 - horizon), 0, 1)
    half = 0.04 + 0.55 * t
    road = ground & (abs(x - 0.5) < half)
    img[road] = (np.array([88, 90, 94]) * (1 - 0.3 * t[..., None]))[road]
    for off in (-1, 1):
        line = ground & (abs(x - 0.5 - off * half * 0.33) < 0.004 + 0.006 * t) & ((t * 12) % 1 < 0.55)
        img[line] = [225, 225, 220]
    return img

def sdf(W, H, outerR):
    y, x = np.mgrid[0:H, 0:W] + 0.5
    px, py = x / W - .5, y / H - .5
    qx, qy = abs(px) * W - W / 2 + outerR, abs(py) * H - H / 2 + outerR
    d = np.hypot(np.maximum(qx, 0), np.maximum(qy, 0)) + np.minimum(np.maximum(qx, qy), 0) - outerR
    return px, py, d

def comma_four(role, pulse, border_width=80):
    W, H = 476, 240
    stroke = round(7 * border_width / 100); outerR = 36.53333333333333
    px, py, d = sdf(W, H, outerR)
    out = scene(W, H)
    # border color along the perimeter
    hx, hy = .5 + px * (.5 / np.maximum(np.maximum(abs(px), abs(py)), 1e-5)), .5 + py * (.5 / np.maximum(np.maximum(abs(px), abs(py)), 1e-5))
    per = np.where(abs(py) >= abs(px), np.where(py < 0, hx * W, W + H + (1 - hx) * W), np.where(px > 0, W + hy * H, 2 * W + H + (1 - hy) * H))
    phase = np.rint((per - W / 2) * 1024 / (2 * (W + H))).astype(int) % 1024
    col = strip_colors(role, W, H)[phase].astype(float)
    outer = np.clip(.5 - d, 0, 1); inner = np.clip(.5 + d + stroke, 0, 1)
    out = col * (outer * inner)[..., None] + out * (1 - inner)[..., None]
    if pulse:
        warm = pulse > 0
        stops = ((179,45,49),(245,87,38),(255,164,56),(255,236,153)) if warm else ((0,160,115),(38,236,125),(167,255,120),(226,255,183))
        u = 3 * np.clip(1 - (.74 * (px + .5) + .26 * (py + .5)), 0, 1)
        tint = np.stack([np.interp(u, np.arange(4), ch) for ch in zip(*stops)], -1)
        ins = -d - stroke; bezel = np.clip(-d, 0, 1)
        if warm:
            amount = np.exp(-.5 * (np.maximum(ins, 0) / (H / 48)) ** 2)
        else:
            rim = (.18 / .48) * np.clip(.5 + ins, 0, 1) * np.clip(2.5 - ins, 0, 1)
            amount = 1.5 * np.exp(-.5 * (np.maximum(ins - 2, 0) / 7) ** 2) + rim
        a = np.clip(np.rint(255 * .48 * bezel * amount) / 255 * (round(min(abs(pulse) / .48, 1) * 255) / 255), 0, 1)
        for _ in range(1 if warm else 2):
            out = tint * a[..., None] + out * (1 - a[..., None])
    return np.clip(np.rint(out), 0, 255).astype(np.uint8)

def tablet(kt, role, pulse, W=2944, H=1840, density=2.0, new=True, border_width=80):
    src = open(kt).read()
    sksl = re.search(r'private const val SHADER = """(.*?)"""', src, re.S).group(1)
    effect = skia.RuntimeEffect.MakeForShader(sksl)
    assert effect is not None, "shader did not compile"
    if new:
        unit = H / 240; stroke = round(7 * border_width / 100) * unit; outerR = 36.533333 * unit
    else:
        stroke, outerR = 6 * density, 29 * density
    bg = scene(W, H).astype(np.uint8)
    rgba = np.concatenate([bg, np.full((H, W, 1), 255, np.uint8)], -1)
    surf = skia.Surface(W, H); c = surf.getCanvas()
    c.drawImage(skia.Image.fromarray(np.ascontiguousarray(rgba), colorType=skia.ColorType.kRGBA_8888_ColorType), 0, 0)
    s = strip_colors(role, W, H)
    a = np.concatenate([s, np.full((1024, 1), 255, np.uint8)], axis=1).reshape(1, 1024, 4)
    img = skia.Image.fromarray(np.ascontiguousarray(a), colorType=skia.ColorType.kRGBA_8888_ColorType)
    sh = img.makeShader(skia.TileMode.kRepeat, skia.TileMode.kClamp, skia.SamplingOptions(skia.FilterMode.kLinear))
    def bands(dep, paint):
        for r in ((0, 0, W, dep), (0, H - dep, W, H), (0, dep, dep, H - dep), (W - dep, dep, W, H - dep)):
            c.drawRect(skia.Rect.MakeLTRB(*r), paint)
    for pv, dep in ((0.0, math.ceil(outerR + 1)), (pulse, math.ceil(outerR + H / 12))):
        if pv == 0.0 and dep != math.ceil(outerR + 1):
            continue
        b = skia.RuntimeShaderBuilder(effect)
        b.setUniform('geometry', [W, H, outerR - stroke, stroke]); b.setUniform('pulse', float(pv)); b.setChild('strip', sh)
        bands(min(dep, H // 2), skia.Paint(Shader=b.makeShader()))
    arr = surf.makeImageSnapshot().toarray(colorType=skia.ColorType.kRGBA_8888_ColorType)
    return arr[..., :3] if arr.shape[-1] == 4 else arr

if __name__ == '__main__':
    now_kt, new_kt, out = sys.argv[1], sys.argv[2], sys.argv[3]
    ROW_H = 300
    states = [("At rest (engaged)", (22,127,64), 0.0), ("Curve slowdown (pulse at its peak)", (218,111,37), 0.48), ("Extra Boost (breath at its peak)", (22,127,64), -0.48)]
    rows = [("comma four (its own drawing code)", lambda r, p: comma_four(r, p)),
            ("tablet now (2.92.1)", lambda r, p: tablet(now_kt, r, p, new=False)),
            ("tablet new (2.92.2)", lambda r, p: tablet(new_kt, r, p, new=True))]
    try:
        f = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf', 22); fs = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf', 18)
    except Exception:
        f = fs = None
    tiles = []
    for name, fn in rows:
        row = []
        for title, role, pulse in states:
            im = Image.fromarray(fn(role, pulse)); im = im.resize((round(im.width * ROW_H / im.height), ROW_H), Image.LANCZOS)
            row.append(im)
        tiles.append((name, row))
    colw = max(im.width for _, row in tiles for im in row)
    pad, lab = 16, 40
    Wt = 3 * colw + 4 * pad; Ht = lab + len(tiles) * (ROW_H + lab) + pad
    sheet = Image.new('RGB', (Wt, Ht), (24, 26, 30)); d = ImageDraw.Draw(sheet)
    for i, (title, _, _) in enumerate(states):
        d.text((pad + i * (colw + pad), 10), title, fill=(235, 235, 235), font=f)
    for j, (name, row) in enumerate(tiles):
        y = lab + j * (ROW_H + lab)
        d.text((pad, y + 6), name, fill=(200, 205, 210), font=fs)
        for i, im in enumerate(row):
            sheet.paste(im, (pad + i * (colw + pad), y + lab - 6))
    sheet.save(out)
    print(sheet.size)
