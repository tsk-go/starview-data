"""The boss card on the road view: only while a boss is near or something just happened, in the place ZeroG keeps for module
cards, under ZeroG's own rules (gone for alerts, blinkers, reversing, prompts and wherever another widget sits). It stands still.
"""
import math
from pathlib import Path
import time

MANIFEST = Path(__file__).parent.name
CARD = None
LINES = {"hit": "Hit! {left} left", "beaten": "Beaten!", "save": "Good save!", "back": "It's back!", "new": "New boss"}
COLORS = {"left": (171, 130, 255), "right": (255, 138, 76), "bend": (77, 190, 255), "stop": (255, 92, 92), "lane": (92, 214, 140)}


def distance(m, metric):
  return f"{m} m" if metric else f"{round(m * 3.28084 / 50) * 50} ft"


def words(data, metric):
  """The card's second line; None: nothing to show."""
  mood = data.get("mood")
  if mood == "near":
    return distance(data["far"], metric) if data.get("far", 0) >= 10 else "Here!"
  return LINES[mood].format(left=data.get("left", 0)) if mood in LINES else None


def face(rl, cx, cy, r, kind, mood, number):
  """A boss, drawn with a few shapes. Its number changes the horns and the teeth, so they aren't all brothers."""
  color = (120, 124, 140) if mood == "beaten" else COLORS.get(kind, COLORS["lane"])
  body, dark, white = rl.Color(*color, 255), rl.Color(20, 18, 32, 255), rl.WHITE
  v = rl.Vector2
  if number % 3 == 0:
    for s in (-1, 1):
      rl.draw_circle(int(cx + s * r * .72), int(cy - r * .78), r * .3, body)
  elif number % 3 == 1:
    for s in (-1, 1):
      rl.draw_line_ex(v(cx + s * r * .55, cy - r * .7), v(cx + s * r * .95, cy - r * 1.15), r * .28, body)
  else:
    rl.draw_line_ex(v(cx, cy - r * .8), v(cx, cy - r * 1.25), r * .16, body)
    rl.draw_circle(int(cx), int(cy - r * 1.25), r * .2, body)
  rl.draw_circle(int(cx), int(cy), r, body)
  thick = max(1.5, r * .16)
  for s in (-1, 1):
    x, y = cx + s * r * .38, cy - r * .16
    if mood in ("hit", "beaten"):
      a = r * .2
      rl.draw_line_ex(v(x - a, y - a), v(x + a, y + a), thick, dark)
      rl.draw_line_ex(v(x - a, y + a), v(x + a, y - a), thick, dark)
    else:
      rl.draw_circle(int(x), int(y), r * .25, white)
      rl.draw_circle(int(x), int(y + r * .05), r * .12, dark)
      rl.draw_line_ex(v(x - s * r * .3, y - r * .2), v(x + s * r * .28, y - r * .42), thick, dark)
  my = cy + r * .42
  if mood in ("hit", "beaten"):
    rl.draw_circle(int(cx), int(my), r * .18, dark)
  else:
    rl.draw_line_ex(v(cx - r * .45, my), v(cx + r * .45, my), r * .26, dark)
    for i in range(2 + number % 2):
      x = cx - r * .3 + i * r * (.6 / (1 + number % 2))
      rl.draw_line_ex(v(x, my - r * .12), v(x, my + r * .06), r * .13, white)


def heart(rl, cx, cy, r, full):
  color = rl.Color(255, 82, 104, 255) if full else rl.Color(74, 72, 94, 255)
  for s in (-1, 1):
    rl.draw_circle(int(round(cx + s * r * .5)), int(cy - r * .2), r * .56, color)
  rl.draw_triangle(rl.Vector2(cx - r * 1.02, cy), rl.Vector2(cx, cy + r * 1.1), rl.Vector2(cx + r * 1.02, cy), color)


def card(settings):
  from openpilot.starpilot.software import zerog_services as services
  from openpilot.starpilot.software.zerog_views import Renderer
  from openpilot.starpilot.ui.presentation import FontRole

  class Card(Renderer):
    seen = {}
    refresh = 0.
    state = None

    def road(self, next_call, settings, owner, state):
      self.state = state
      return super().road(next_call, settings, owner, state)

    def paint(self, owner, key, bounds, now, *, road=False, arrow=0):
      if now >= self.refresh:
        self.refresh = now + .5
        directory = services.current()
        status = services.read(directory / (MANIFEST + ".status"))
        at = status.get("updated")
        running = status.get("status") == "Running" and isinstance(at, (int, float)) and -.01 <= now - at <= 10
        self.seen = services.read(directory / MANIFEST) if running else {}
      line = words(self.seen, bool(getattr(self.state, "metric", False)))
      if line:
        draw(owner, self.seen, line, bounds, FontRole)

  return Card([(MANIFEST, {"id": "boss", "surface": "road", "title": "Deja Vu", "position": settings.get("side", "left")})])


def draw(owner, data, line, bounds, roles):
  from openpilot.starpilot.ui.raylib import rl
  x, y, w, h = bounds
  fonts, mood, kind = owner.fonts, data["mood"], data.get("kind", "lane")
  color = rl.Color(115, 230, 164, 255) if mood in ("hit", "beaten", "save") else rl.Color(*COLORS.get(kind, COLORS["lane"]), 255)
  rl.draw_rectangle_rounded(rl.Rectangle(x, y, w, h), .36, 8, rl.Color(19, 18, 36, 232))
  face(rl, x + h * .5, y + h * .55, h * .29, kind, mood, int(data.get("number", 0)))
  left = x + h * .98
  room = x + w - h * .12 - left

  def text(label, size, px, py, limit, tint):
    label, size = str(label), int(size)
    wide = fonts.measure(label, roles.BOLD, size).width
    if wide > limit:
      size = max(9, int(size * max(.7, limit / wide)))
    fonts.draw(label, roles.BOLD, size, px, py, tint)

  text(data.get("boss", ""), h * .33, left, y + h * .11, room, color)
  px = left
  if mood == "near":
    r = h * .115
    for i in range(3):
      heart(rl, left + r * 1.1 + i * r * 2.5, y + h * .70, r, i < int(data.get("left", 0)))
    px = left + r * 8.1
  text(line, h * .33, px, y + h * .52, x + w - h * .12 - px, rl.WHITE)


def boss(next_call, settings, *args, **kwargs):
  global CARD
  if CARD is None:
    CARD = card(settings)
  return CARD.road(next_call, settings, *args, **kwargs)
