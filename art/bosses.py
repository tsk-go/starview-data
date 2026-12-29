"""The bosses, drawn as SVG in a 100 x 100 box. Used for the sprites on the comma, the logo and the pictures in Galaxy."""
import math

KINDS = ("left", "right", "bend", "stop", "lane")
MOODS = ("angry", "out", "shock")
#            light      main       dark       ink (lids, outline)
COLORS = {
  "left": ("#d9c2ff", "#9a63ff", "#5a24c8", "#2b0f66"),
  "right": ("#ffd0a1", "#ff8a3d", "#c94a10", "#5e1c04"),
  "bend": ("#bfeaff", "#3fb4ff", "#0f6fc9", "#062f63"),
  "stop": ("#ffb4b4", "#ff4d55", "#b9141f", "#520309"),
  "lane": ("#c9f7c9", "#4fd07f", "#148a4b", "#053f22"),
}
INK = "#17122b"


def poly(points):
  return " ".join(f"{x:.2f},{y:.2f}" for x, y in points)


def body(kind, key):
  light, main, dark, ink = COLORS[kind]
  fill, line = f"url(#b{key})", f'stroke="{ink}" stroke-width="3.2" stroke-linejoin="round"'
  if kind == "left":        # a count: collar, round face, widow's peak, pointed ears
    back = (f'<path d="M14 92 L8 50 L32 74 Z M86 92 L92 50 L68 74 Z" fill="#c2184b" {line}/>'
            f'<path d="M18 46 L6 30 L26 34 Z M82 46 L94 30 L74 34 Z" fill="{main}" {line}/>')
    face = f'<path d="M50 14 C75 14 87 31 87 51 C87 75 69 90 50 90 C31 90 13 75 13 51 C13 31 25 14 50 14 Z" fill="{fill}" {line}/>'
    front = f'<path d="M15 43 C17 24 31 13 50 13 C69 13 83 24 85 43 C76 30 66 27 58 29 L50 41 L42 29 C34 27 24 30 15 43 Z" fill="#41307f" stroke="#1d1147" stroke-width="2"/>'
  elif kind == "right":     # a devil: big horns
    back = (f'<path d="M24 34 C8 28 5 14 11 4 C16 14 25 17 38 20 Z M76 34 C92 28 95 14 89 4 C84 14 75 17 62 20 Z" fill="#fff1d6" {line}/>')
    face = f'<path d="M50 16 C76 16 88 34 88 53 C88 76 70 90 50 90 C30 90 12 76 12 53 C12 34 24 16 50 16 Z" fill="{fill}" {line}/>'
    front = ""
  elif kind == "bend":      # a noodle: wobbly outline, one springy antenna
    back = (f'<path d="M50 24 C38 18 62 14 50 9" fill="none" stroke="{ink}" stroke-width="6.4" stroke-linecap="round"/>'
            f'<path d="M50 24 C38 18 62 14 50 9" fill="none" stroke="{main}" stroke-width="3" stroke-linecap="round"/>'
            f'<circle cx="50" cy="7" r="5.4" fill="#ffe066" {line}/>')
    points = []
    for i in range(73):
      a = math.radians(i * 5)
      r = 36.5 + 2.6 * math.sin(7 * a + .4)
      points.append((50 + r * 1.03 * math.cos(a), 55 + r * .98 * math.sin(a)))
    face = f'<polygon points="{poly(points)}" fill="{fill}" {line}/>'
    front = ""
  elif kind == "stop":      # eight sides and a white rim
    def octagon(r):
      return poly([(50 + r * math.cos(math.radians(22.5 + 45 * i)), 53 + r * math.sin(math.radians(22.5 + 45 * i))) for i in range(8)])
    back = f'<path d="M45 86 L45 98 L55 98 L55 86 Z" fill="#b9bfd0" {line}/>'
    face = f'<polygon points="{octagon(41.5)}" fill="#fff" {line}/><polygon points="{octagon(36.5)}" fill="{fill}"/>'
    front = ""
  else:                     # a goblin: long ears, a mohawk of lane paint
    back = (f'<path d="M20 48 L-1 27 L31 33 Z M80 48 L101 27 L69 33 Z" fill="{main}" {line}/>'
            f'<path d="M43 24 L45 5 L55 5 L57 24 Z" fill="#ffd93d" {line}/>')
    face = f'<path d="M50 18 C74 18 86 34 86 52 C86 76 69 90 50 90 C31 90 14 76 14 52 C14 34 26 18 50 18 Z" fill="{fill}" {line}/>'
    front = '<path d="M47.6 27 L52.4 27 L51.9 19 L48.1 19 Z" fill="#ffd93d"/>'
  shine = '' if kind == "left" else '<path d="M25 40 C29 30 37 25 45 24" fill="none" stroke="#fff" stroke-opacity=".55" stroke-width="4" stroke-linecap="round"/>'
  if kind == "stop":
    shine = '<path d="M24 45 L36 26" fill="none" stroke="#fff" stroke-opacity=".5" stroke-width="4" stroke-linecap="round"/>'
  return back, face, front + shine


def eye(x, y, r, side, mood, kind):
  _, main, dark, ink = COLORS[kind]
  if mood == "out":
    a = r * .72
    return f'<path d="M{x - a} {y - a} L{x + a} {y + a} M{x - a} {y + a} L{x + a} {y - a}" stroke="{INK}" stroke-width="{r * .52:.2f}" stroke-linecap="round"/>'
  out = f'<circle cx="{x}" cy="{y}" r="{r}" fill="#fff" stroke="{ink}" stroke-width="2.4"/>'
  if mood == "shock":
    return out + f'<circle cx="{x}" cy="{y}" r="{r * .3:.2f}" fill="{INK}"/>'
  out += f'<circle cx="{x - side * r * .22:.2f}" cy="{y + r * .2:.2f}" r="{r * .5:.2f}" fill="{INK}"/>'
  out += f'<circle cx="{x - side * r * .22 + r * .18:.2f}" cy="{y + r * .02:.2f}" r="{r * .16:.2f}" fill="#fff"/>'
  w = r * 1.3
  if side:      # a lid coming down toward the nose
    inner, outer = x - side * w, x + side * w
    out += f'<path d="M{inner:.2f} {y - r * .02:.2f} L{outer:.2f} {y - r * .82:.2f} L{outer:.2f} {y - r * 1.4:.2f} L{inner:.2f} {y - r * 1.2:.2f} Z" fill="{dark}"/>'
    out += f'<path d="M{inner:.2f} {y - r * .02:.2f} L{outer:.2f} {y - r * .82:.2f}" stroke="{ink}" stroke-width="{r * .36:.2f}" stroke-linecap="round"/>'
  else:         # one big eye: both lids meet over it
    out += f'<path d="M{x - w} {y - r * .85} L{x} {y - r * .28} L{x + w} {y - r * .85} L{x + w} {y - r * 1.35} L{x - w} {y - r * 1.35} Z" fill="{dark}"/>'
    out += f'<path d="M{x - w} {y - r * .85} L{x} {y - r * .28} L{x + w} {y - r * .85}" fill="none" stroke="{ink}" stroke-width="{r * .26:.2f}" stroke-linecap="round" stroke-linejoin="round"/>'
  return out


def mouth(mood, fangs):
  if mood == "out":
    return (f'<path d="M37 71 C42 64 58 64 63 71 C60 78 40 78 37 71 Z" fill="{INK}"/>'
            '<path d="M52 73 C54 71 61 72 60 78 C60 84 53 85 52 79 Z" fill="#ff7aa2" stroke="#17122b" stroke-width="1.8"/>')
  if mood == "shock":
    return f'<ellipse cx="50" cy="73" rx="7" ry="8.5" fill="{INK}"/><ellipse cx="50" cy="77" rx="4" ry="3" fill="#ff7aa2"/>'
  out = f'<path d="M27 63 C38 69 62 69 73 63 C72 79 61 84 50 84 C39 84 28 79 27 63 Z" fill="{INK}"/>'
  if fangs:
    out += '<path d="M33 66.4 L43 68.2 L38.6 77 Z M67 66.4 L57 68.2 L61.4 77 Z" fill="#fff"/>'
  else:
    out += '<path d="M32 66 L39 67.6 L36 73 Z M41 68 L48.6 68.6 L45 74 Z M51.4 68.6 L59 68 L55 74 Z M61 67.6 L68 66 L64 73 Z" fill="#fff"/>'
  return out + '<path d="M41 80.5 C46 76.5 54 76.5 59 80.5 C55 83.4 45 83.4 41 80.5 Z" fill="#ff5c8a"/>'


def boss(kind, eyes=2, mood="angry", key=""):
  """eyes: 1, 2 or 3."""
  key = f"{kind}{eyes}{mood}{key}"
  light, main, dark, _ = COLORS[kind]
  back, face, front = body(kind, key)
  spots = {1: [(50, 48, 13.5, 0)], 2: [(35, 49, 10.5, -1), (65, 49, 10.5, 1)],
           3: [(31, 51, 8.6, -1), (69, 51, 8.6, 1), (50, 43 if kind != "left" else 49, 8.6, 0)]}[eyes]
  return (f'<defs><radialGradient id="b{key}" cx=".36" cy=".26" r=".85"><stop offset="0" stop-color="{light}"/><stop offset=".42" stop-color="{main}"/>'
          f'<stop offset="1" stop-color="{dark}"/></radialGradient></defs>{back}{face}{front}' + "".join(eye(*s, mood, kind) for s in spots) + mouth(mood, kind == "left"))


def heart(x, y, s, full=True):
  fill = "#ff4766" if full else "#3b3357"
  shine = f'<path d="M{x - s * .55} {y - s * .28} C{x - s * .5} {y - s * .5} {x - s * .36} {y - s * .55} {x - s * .25} {y - s * .5}" stroke="#fff" stroke-opacity=".8" stroke-width="{s * .16}" fill="none" stroke-linecap="round"/>' if full else ""
  return (f'<path d="M{x} {y + s * .92} C{x - s * 1.5} {y - s * .1} {x - s * .85} {y - s * 1.1} {x} {y - s * .42} C{x + s * .85} {y - s * 1.1} {x + s * 1.5} {y - s * .1} {x} {y + s * .92} Z" '
          f'fill="{fill}" stroke="#17122b" stroke-width="{s * .2}" stroke-linejoin="round"/>{shine}')
