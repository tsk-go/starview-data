"""The boss card on the road view: only while a boss is near or something just happened, in the place ZeroG keeps for module
cards, under ZeroG's own rules (gone for alerts, blinkers, reversing, prompts and wherever another widget sits). It stands still.
"""
from pathlib import Path
import time

MANIFEST = Path(__file__).parent.name
CARD = None
SHEET = None
CELL = 64
KINDS = ("left", "right", "bend", "stop", "lane")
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


def cell(kind, mood, number):
  """Which picture of the sheet: a column per boss (five kinds, two, one or three eyes), a row per mood."""
  row = 1 if mood in ("hit", "beaten") else 2 if mood == "save" else 0
  return (KINDS.index(kind) if kind in KINDS else 4) * 3 + number % 3, row


def sprite(rl, column, row, x, y, size, tint):
  """One picture of bosses.png, its middle at x, y. Without the sheet: a plain dot."""
  global SHEET
  if SHEET is None:
    SHEET = rl.load_texture(str(Path(__file__).parent / "bosses.png"))
    if SHEET.id:
      rl.set_texture_filter(SHEET, rl.TextureFilter.TEXTURE_FILTER_BILINEAR)
  if not SHEET.id:
    rl.draw_circle(int(x), int(y), size * .3, tint)
    return
  source = rl.Rectangle(column * CELL, row * CELL, CELL, CELL)
  rl.draw_texture_pro(SHEET, source, rl.Rectangle(x - size / 2, y - size / 2, size, size), rl.Vector2(0, 0), 0, tint)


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
  sprite(rl, *cell(kind, mood, int(data.get("number", 0))), x + h * .52, y + h * .5, h * .92, rl.Color(165, 165, 185, 255) if mood == "beaten" else rl.WHITE)
  left = x + h * 1.02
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
    r = h * .32
    for i in range(3):
      sprite(rl, 15, 0 if i < int(data.get("left", 0)) else 1, left + r * (.5 + i), y + h * .71, r * 1.12, rl.WHITE)
    px = left + r * 3.2
  text(line, h * .33, px, y + h * .52, x + w - h * .12 - px, rl.WHITE)


def boss(next_call, settings, *args, **kwargs):
  global CARD
  if CARD is None:
    CARD = card(settings)
  return CARD.road(next_call, settings, *args, **kwargs)
