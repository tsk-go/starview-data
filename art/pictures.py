#!/usr/bin/env python3
"""Draws everything the module shows as a picture: the pictures in Galaxy, the logo and the boss sprites for the comma.
Needs Playwright with Chrome. FONT: a folder with lilita-one-latin-400-normal.woff2 (OFL, npm @fontsource/lilita-one)."""
import base64
import io
import math
import os
from pathlib import Path
import sys

from PIL import Image
from playwright.sync_api import sync_playwright

from bosses import KINDS, MOODS, boss, heart

HERE = Path(__file__).resolve().parent
FILES = HERE.parent / "modules/deja-vu/files"
FONT = Path(sys.argv[1])
W, H = 1200, 640
CELL = 64
FADE = 22

font = base64.b64encode((FONT / "lilita-one-latin-400-normal.woff2").read_bytes()).decode()
CSS = f"""<style>@font-face{{font-family:L;src:url(data:font/woff2;base64,{font})}} *{{margin:0;box-sizing:border-box}} body{{background:transparent}}
svg{{display:block}} .l{{font-family:L}} .i{{font-family:Inter,sans-serif}}</style>"""


def put(art, x, y, size, extra=""):
  """art drawn in 100 x 100, its middle at x, y"""
  return f'<g transform="translate({x - size / 2:.1f} {y - size / 2:.1f}) scale({size / 100:.4f})" {extra}>{art}</g>'


def rays(cx, cy, n=22, a="#3b1a86", b="#2a1166"):
  out = f'<rect width="{W}" height="{H}" fill="{b}"/>'
  for i in range(n):
    p, q = 2 * math.pi * i / n, 2 * math.pi * (i + .5) / n
    out += f'<path d="M{cx} {cy} L{cx + 1400 * math.cos(p):.0f} {cy + 1400 * math.sin(p):.0f} L{cx + 1400 * math.cos(q):.0f} {cy + 1400 * math.sin(q):.0f} Z" fill="{a}"/>'
  return out


def glow(ident, cx, cy, r, color, power=.9):
  return (f'<defs><radialGradient id="{ident}" gradientUnits="userSpaceOnUse" cx="{cx}" cy="{cy}" r="{r}"><stop offset="0" stop-color="{color}" stop-opacity="{power}"/>'
          f'<stop offset="1" stop-color="{color}" stop-opacity="0"/></radialGradient></defs><rect width="{W}" height="{H}" fill="url(#{ident})"/>')


def shade():
  return (f'<defs><linearGradient id="sh" x1="0" x2="0" y1="0" y2="1"><stop offset=".55" stop-color="#0d0524" stop-opacity="0"/><stop offset="1" stop-color="#0d0524" stop-opacity=".75"/></linearGradient></defs>'
          f'<rect width="{W}" height="{H}" fill="url(#sh)"/>')


def words(text, x, y, size, fill="#fff", anchor="middle", stroke="#17082f", width=None, spacing=0):
  width = size * .17 if width is None else width
  return (f'<text class="l" x="{x}" y="{y}" font-size="{size}" text-anchor="{anchor}" letter-spacing="{spacing}" fill="{fill}" stroke="{stroke}" stroke-width="{width}" '
          f'stroke-linejoin="round" paint-order="stroke">{text}</text>')


def title(x, y, size):
  """DEJA VU, seen twice"""
  t = "D\u00c9J\u00c0 VU"
  out = f'<g opacity=".55">{words(t, x - size * .16, y - size * .07, size, "#ff5ca8", stroke="none", width=0)}</g>'
  out += f'<g opacity=".6">{words(t, x + size * .16, y + size * .07, size, "#3fd0ff", stroke="none", width=0)}</g>'
  out += '<defs><linearGradient id="tt" x1="0" x2="0" y1="0" y2="1"><stop offset=".15" stop-color="#fff"/><stop offset=".95" stop-color="#ffd86b"/></linearGradient></defs>'
  return out + words(t, x, y, size, "url(#tt)")


def pill(text, x, y, size, color="#ff4766"):
  w = len(text) * size * .60 + size * 1.5
  return (f'<rect x="{x - w / 2:.1f}" y="{y - size * .98:.1f}" width="{w:.1f}" height="{size * 1.42:.1f}" rx="{size * .71:.1f}" fill="{color}" stroke="#17082f" stroke-width="{size * .16:.1f}"/>'
          f'<text class="l" x="{x}" y="{y}" font-size="{size}" text-anchor="middle" letter-spacing="{size * .06:.1f}" fill="#fff">{text}</text>')


def mascot(x, y, size, ghosts=True):
  art, out = boss("right", 2, "angry", "logo"), ""
  if ghosts:
    for dx, color, o in ((-.40, "#ff5ca8", .50), (.40, "#3fd0ff", .50), (-.21, "#ff5ca8", .75), (.21, "#3fd0ff", .75)):
      ident = f"f{abs(int(dx * 100))}{'l' if dx < 0 else 'r'}"
      out += (f'<defs><filter id="{ident}" color-interpolation-filters="sRGB"><feFlood flood-color="{color}"/><feComposite in2="SourceAlpha" operator="in"/></filter></defs>'
              + put(f'<g filter="url(#{ident})" opacity="{o}">{boss("right", 2, "angry", ident)}</g>', x + dx * size, y + abs(dx) * size * .06, size * (1 - abs(dx) * .28)))
  return out + put(art, x, y, size)


def cover():
  cx = W / 2
  out = rays(cx, 250) + glow("g1", cx, 235, 520, "#a14bff", .75) + shade()
  out += "".join(heart(cx + (i - 1) * 84, 52, 27) for i in range(3))
  out += mascot(cx, 268, 350)
  return out + title(cx, 548, 156) + pill("BOSS FIGHT", cx, 612, 38)


def logo():
  return put(f'<g>{boss("right", 2, "angry", "home")}</g>', 50, 51, 98)


def comma():
  """The comma four's road view with the card, as big as fits."""
  s, ox, oy = 2.0, 64, 122
  c = rays(W / 2, 330, a="#331673", b="#271060") + glow("g2", W / 2, 330, 700, "#8a3bff", .45)
  c += words("Heads up before every bad spot", W / 2, 78, 58)
  c += f'<g transform="translate({ox} {oy}) scale({s})"><defs><clipPath id="cp"><rect width="536" height="240" rx="26"/></clipPath>'
  c += '<linearGradient id="sky" x1="0" x2="0" y1="0" y2="1"><stop offset="0" stop-color="#34486a"/><stop offset=".52" stop-color="#c98a6b"/></linearGradient>'
  c += '<linearGradient id="pa" x1="0" x2="0" y1="1" y2="0"><stop offset="0" stop-color="#2fe08a" stop-opacity=".95"/><stop offset="1" stop-color="#2fe08a" stop-opacity=".25"/></linearGradient></defs>'
  c += '<g clip-path="url(#cp)"><rect width="536" height="240" fill="url(#sky)"/><path d="M0 122 L60 100 L118 116 L190 92 L262 118 L340 96 L420 118 L480 102 L536 118 L536 240 L0 240 Z" fill="#33304a"/>'
  c += '<rect y="124" width="536" height="116" fill="#24232f"/><path d="M-60 240 L262 124 L330 124 L596 240 Z" fill="#3a3946"/>'
  c += '<path d="M172 240 C226 200 300 158 322 125 L334 125 C330 158 330 196 372 240 Z" fill="url(#pa)"/>'
  c += '<path d="M60 240 C150 190 250 150 292 124" stroke="#fff" stroke-width="3.4" fill="none" opacity=".85"/><path d="M486 240 C420 196 372 158 356 124" stroke="#fff" stroke-width="3.4" fill="none" opacity=".85"/>'
  c += '<rect x="16" y="16" width="64" height="66" rx="17" fill="#000" fill-opacity=".55" stroke="#fff" stroke-opacity=".4" stroke-width="1.6"/><text class="i" x="48" y="38" font-size="12" font-weight="700" text-anchor="middle" fill="#73e6a4">MAX</text><text class="i" x="48" y="66" font-size="26" font-weight="700" text-anchor="middle" fill="#fff">40</text>'
  c += '<text class="i" x="446" y="62" font-size="54" font-weight="700" text-anchor="middle" fill="#fff">31</text><text class="i" x="446" y="80" font-size="13" text-anchor="middle" fill="#e4e4ee">mph</text>'
  c += '</g><rect x="2.5" y="2.5" width="531" height="235" rx="24" fill="none" stroke="#19b566" stroke-width="5"/></g>'
  # the card, twice its real size so it can be read here
  x, y, w, h = 318, 214, 472, 142
  c += f'<g filter="drop-shadow(0 10px 22px rgba(0,0,0,.55))"><rect x="{x}" y="{y}" width="{w}" height="{h}" rx="48" fill="#131224" stroke="#ff8a3d" stroke-width="4"/></g>'
  c += put(boss("right", 2, "angry", "card"), x + 78, y + h / 2 - 1, 118)
  c += f'<text class="i" x="{x + 152}" y="{y + 60}" font-size="46" font-weight="800" fill="#ff9a55">Rim Reaper</text>'
  c += "".join(heart(x + 172 + i * 46, y + 102, 17, i < 2) for i in range(3)) + f'<text class="i" x="{x + 306}" y="{y + 116}" font-size="42" font-weight="700" fill="#fff">300 ft</text>'
  return c


def roster():
  out = rays(W / 2, 330, a="#331673", b="#271060") + glow("g3", W / 2, 360, 640, "#a14bff", .5) + shade()
  out += words("Meet your bosses", W / 2, 92, 74)
  names = (("left", "Count Leftula", "left turns"), ("right", "Rim Reaper", "right turns"), ("bend", "Loopy Lou", "curves"), ("stop", "Red Light Rita", "stops"), ("lane", "Lane Goblin", "lanes"))
  for i, (kind, name, where) in enumerate(names):
    x, y = 172 + i * 214, 300 + (34 if i % 2 else 0)
    out += f'<ellipse cx="{x}" cy="{y + 106}" rx="80" ry="15" fill="#0d0524" opacity=".55"/>' + put(boss(kind, (2, 2, 1, 2, 3)[i], "angry", f"r{i}"), x, y, 204)
    out += words(name, x, y + 160, 33) + f'<text class="i" x="{x}" y="{y + 198}" font-size="25" font-weight="600" text-anchor="middle" fill="#d9ccff">{where}</text>'
  return out


def rules():
  out = rays(W / 2, 330, a="#331673", b="#271060") + glow("g4", W / 2, 330, 640, "#a14bff", .5) + shade()
  out += words("Three clean drives and it's beaten", W / 2, 88, 56)
  steps = (("angry", 3, "You took over here", "a boss is born"), ("angry", 2, "StarPilot gets past", "one hit"), ("out", 0, "Three hits", "beaten!"), ("shock", 3, "You take over again", "good save!"))
  for i, (mood, left, a, b) in enumerate(steps):
    x = 175 + i * 283.3
    out += f'<rect x="{x - 127:.1f}" y="136" width="254" height="436" rx="40" fill="#160a36" fill-opacity=".72" stroke="#8d5cff" stroke-opacity=".55" stroke-width="3"/>'
    out += put(boss("stop", 2, mood, f"s{i}"), x, 262, 188) + "".join(heart(x + (k - 1) * 56, 402, 20, k < left) for k in range(3))
    out += f'<text class="i" x="{x}" y="478" font-size="24.5" font-weight="600" text-anchor="middle" fill="#e9e1ff">{a}</text>' + words(b, x, 532, 39, "#ffd86b" if i != 2 else "#73e6a4", width=6)
  return out


def main():
  (FILES / "pictures").mkdir(exist_ok=True)
  for old in (FILES / "pictures").iterdir():
    old.unlink()
  with sync_playwright() as p:
    browser = p.chromium.launch(executable_path=os.environ.get("CHROME", "/usr/bin/google-chrome"))

    def draw(svg, w, h, box, scale=1):
      page = browser.new_page(viewport={"width": w, "height": h}, device_scale_factor=scale)
      page.set_content(CSS + f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="{box}">{svg}</svg>')
      page.evaluate("document.fonts.load('20px L').then(()=>document.fonts.ready)")
      page.wait_for_timeout(150)
      raw = page.screenshot(omit_background=True)
      page.close()
      return Image.open(io.BytesIO(raw))

    for name, art in (("1-cover", cover()), ("2-road", comma()), ("3-bosses", roster()), ("4-rules", rules())):
      # Galaxy shows them 600 wide at most, on its own purple: the sides fade into it
      picture = draw(art, W, H, f"0 0 {W} {H}").convert("RGB").resize((W // 2, H // 2), Image.LANCZOS).convert("RGBA")
      row = bytes(min(255, 255 * (min(x, W // 2 - 1 - x) + 1) // FADE) for x in range(W // 2))
      picture.putalpha(Image.frombytes("L", (W // 2, H // 2), row * (H // 2)))
      picture.save(FILES / f"pictures/{name}.png", optimize=True)
    draw(logo(), 128, 128, "0 0 100 100").save(FILES / "extension/logo.png", optimize=True)
    # one sheet: a row per mood, five kinds with 2, 1 and 3 eyes; the last column a full and an empty heart
    sheet = "".join(f'<g transform="translate({(k * 3 + e) * CELL} {m * CELL}) scale({CELL / 108:.5f}) translate(4 3)">{boss(kind, eyes, mood, "x")}</g>'
                    for m, mood in enumerate(MOODS) for k, kind in enumerate(KINDS) for e, eyes in enumerate((2, 1, 3)))
    sheet += "".join(f'<g transform="translate({15 * CELL} {m * CELL}) scale({CELL / 100:.4f})">{heart(50, 47, 45, full)}</g>' for m, full in enumerate((True, False)))
    w, h = CELL * 16, CELL * 3
    draw(sheet, w, h, f"0 0 {w} {h}").save(FILES / "extension/bosses.png", optimize=True)
    browser.close()
  for f in sorted((FILES / "pictures").iterdir()) + [FILES / "extension/logo.png", FILES / "extension/bosses.png"]:
    print(f.name, Image.open(f).size, f.stat().st_size // 1024, "KB")


if __name__ == "__main__":
  main()
