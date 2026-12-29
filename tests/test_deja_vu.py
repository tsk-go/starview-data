"""The game on made-up drives: roads, places and speeds here are invented."""
import importlib.util
import json
import math
from pathlib import Path

DIR = Path(__file__).parents[1] / "modules/deja-vu/files/extension"


def load(name):
  spec = importlib.util.spec_from_file_location(name, DIR / f"{name}.py")
  module = importlib.util.module_from_spec(spec)
  spec.loader.exec_module(module)
  return module


S = load("service")
SETTINGS = {"card": True, "side": "left", "sounds": True, "names": True, "home": True}


class Car:
  """Drives along (heading, metres) pieces and tells the game what the comma would, four times a second, GPS once a second."""

  def __init__(self, state=None, version="1.0.0", settings=SETTINGS):
    self.state = {} if state is None else state
    self.g = S.Game(self.state, settings, version)
    self.now, self.moods, self.sounds, self.bad = 100., [], [], 0

  def drive(self, pieces, v=12., engaged=True, hands=(), brake=(), off=(), park=True, start=(10., 20.)):
    """hands: (from, to) metres with the hands turning the wheel; brake: metres where the foot takes it; off: button."""
    g = self.g
    g.onroad()
    lat, lon, m, k, eng = *start, 0., 0, engaged
    g.controls(eng, self.now)
    for heading, length in pieces:
      end = m + length
      while m < end:
        self.now += .25
        k += 1
        step = v * .25
        lat += step * math.cos(math.radians(heading)) / 110540
        lon += step * math.sin(math.radians(heading)) / (111320 * math.cos(math.radians(lat)))
        m += step
        foot = any(b <= m < b + 15 for b in brake)
        if eng and (foot or any(o <= m < o + 5 for o in off)):
          eng = False
          g.controls(False, self.now)
        elif not eng and engaged and any(x + 60 <= m < x + 64 for x in (*brake, *off)):
          eng = True
          g.controls(True, self.now)
        if k % 4 == 0:
          g.location({"latitude": lat, "longitude": lon, "speed": v, "bearingDeg": heading % 360, "horizontalAccuracy": 5., "hasFix": True}, self.now)
          g.tick(self.now)
        g.vehicle({"vEgo": v, "brakePressed": foot, "steeringPressed": any(a <= m < b for a, b in hands)}, self.now)
        if g.sound:
          self.sounds.append(g.sound)
          g.sound = None
        out = g.output()
        assert len(out) <= 32 and len(json.dumps(out)) < 8000
        assert all(len(str(x)) <= 128 and str(x).isprintable() for x in out.values() if not isinstance(x, list))
        if out["mood"] and (not self.moods or self.moods[-1] != out["mood"]):
          self.moods.append(out["mood"])
        if out["mood"] and any(a <= m < b for a, b in hands):
          self.bad += 1
    if park:
      g.offroad()
    return self

  def fresh(self):
    self.moods, self.sounds = [], []
    return self


LEFT = [(0, 600), (270, 600)]          # up the road, then a left turn


def boss():
  c = Car().drive(LEFT, hands=[(590, 625)])
  assert len(c.state["spots"]) == 1
  return c


def test_a_takeover_in_a_turn_becomes_a_boss_after_it():
  c = boss()
  b = c.state["spots"][0]
  assert S.KINDS[b[S.KIND]] == "left" and b[S.LEFT] == 3 and b[S.TAKEN] == 1
  assert c.moods == ["new"] and c.sounds == ["new"] and c.state["score"] == [1, 0, 0]
  assert c.bad == 0                    # nothing on the screen while the hands are busy


def test_three_clean_drives_beat_it_one_hit_a_drive():
  c = boss()
  for left, mood in ((2, "hit"), (1, "hit"), (0, "beaten")):
    c.fresh().drive(LEFT)
    assert c.state["spots"][0][S.LEFT] == left and c.moods == ["near", mood] and c.sounds == ["near", mood]
  assert c.state["score"] == [1, 3, 1] and c.state["since"] == [1, 0]
  c.fresh().drive(LEFT)                # beaten: quiet from now on
  assert c.moods == [] and c.g.output()["beaten"] == 1


def test_twice_past_it_in_one_drive_is_one_hit():
  c = boss().fresh()
  c.drive(LEFT, park=False)
  c.drive(LEFT)
  assert c.state["spots"][0][S.LEFT] == 2


def test_taking_over_again_counts_for_you_and_fills_the_hearts():
  c = boss()
  c.drive(LEFT)
  c.fresh().drive(LEFT, hands=[(585, 620)])
  b = c.state["spots"][0]
  assert len(c.state["spots"]) == 1 and b[S.TAKEN] == 2 and b[S.LEFT] == 3
  assert c.moods == ["near", "save"] and c.state["score"][0] == 2


def test_a_beaten_boss_can_come_back():
  c = boss()
  for _ in range(3):
    c.drive(LEFT)
  c.fresh().drive(LEFT, hands=[(590, 625)])
  assert c.moods == ["back"] and c.state["since"] == [1, 1] and c.state["spots"][0][S.LEFT] == 3


def test_not_engaged_is_nobodys_fight():
  c = boss().fresh()
  c.drive(LEFT, engaged=False, hands=[(590, 625)])
  assert c.moods == [] and c.state["spots"][0][S.LEFT] == 3 and c.state["score"][0] == 1


def test_switched_off_by_the_button_before_it_is_no_hit_and_no_takeover():
  c = boss().fresh()
  c.drive(LEFT, off=[570])
  assert c.state["spots"][0][S.LEFT] == 3 and c.state["score"] == [1, 0, 0] and "hit" not in c.moods


def test_the_brake_is_a_takeover_but_parking_is_not():
  c = Car().drive([(90, 900)], brake=[400])
  assert S.KINDS[c.state["spots"][0][S.KIND]] == "stop"
  c = Car().drive([(90, 900)], brake=[880])          # home: braked and parked
  assert c.state["spots"] == [] and c.state["score"][0] == 0


def test_a_nudge_for_a_lane_change_is_no_takeover():
  assert Car().drive([(0, 2000)], v=29., hands=[(800, 840)]).state["spots"] == []      # 1.4 s at 65 mph
  assert len(Car().drive([(0, 2000)], v=29., hands=[(800, 900)]).state["spots"]) == 1   # 3.4 s
  assert Car().drive([(0, 900)], v=9., hands=[(400, 405)]).state["spots"] == []


def test_straight_on_or_the_other_way_is_another_road():
  c = boss().fresh()
  c.drive([(0, 1200)])                 # past the corner, straight on
  assert c.state["spots"][0][S.LEFT] == 3 and "hit" not in c.moods
  c.fresh().drive([(180, 1200)], start=(10. + 1200 / 110540, 20.))
  assert c.moods == []


def test_a_curve_a_right_turn_and_a_lane():
  kind = lambda c: S.KINDS[c.state["spots"][0][S.KIND]]
  assert kind(Car().drive([(0, 600), (90, 600)], hands=[(590, 625)])) == "right"
  assert kind(Car().drive([(0, 600), (12, 100), (24, 600)], v=20., hands=[(590, 660)])) == "bend"
  assert kind(Car().drive([(0, 1200)], v=20., hands=[(590, 660)])) == "lane"


def test_an_update_starts_its_own_count():
  c = boss()
  for _ in range(3):
    c.drive(LEFT)
  assert c.state["ver"] == "1.0.0" and c.state["since"] == [1, 0]
  c = Car(c.state, "1.1.0").drive(LEFT, hands=[(590, 625)])
  assert c.state["ver"] == "1.1.0" and c.state["since"] == [0, 1]


def test_a_hundred_bosses_fit_and_the_names_differ():
  c = Car()
  for i in range(130):
    c.drive(LEFT, hands=[(590, 625)], start=(10. + i * .02, 20.))
  spots = c.state["spots"]
  assert len(spots) == S.MAX_SPOTS and len({S.name(b) for b in spots}) == S.MAX_SPOTS
  assert len(json.dumps(c.state, separators=(",", ":"))) < 8000


def test_forget_and_start_over():
  c = boss()
  c.drive([(90, 900)], brake=[400])
  c.g.action("forget")
  assert len(c.state["spots"]) == 1
  c.g.action("reset")
  assert c.state["spots"] == [] and c.state["score"] == [0, 0, 0] and c.state["ver"] == "1.0.0"


def test_a_bad_gps_or_none_makes_no_boss():
  c = Car()
  c.g.onroad()
  c.g.controls(True, 1.)
  for i in range(12):
    c.g.vehicle({"vEgo": 10., "brakePressed": False, "steeringPressed": True}, 1. + i * .25)
    c.g.location({"latitude": 1., "longitude": 2., "speed": 10., "bearingDeg": 0., "horizontalAccuracy": 80., "hasFix": True}, 1. + i * .25)
  c.g.offroad()
  assert c.state["spots"] == []


def test_plain_names_and_no_card():
  c = Car(settings={**SETTINGS, "names": False, "card": False}).drive(LEFT, hands=[(590, 625)])
  assert c.moods == [] and c.g.output()["top"].startswith("Left turn")


def test_the_page_in_galaxy():
  views = json.loads((DIR.parents[1] / "module.json").read_text())["extension"]["views"]
  keys = {v["key"] for v in views if "key" in v}
  out = Car().g.output()                # before the first boss: no empty card
  assert keys <= out.keys() and out["top"] == out["list"] == "No bosses yet" and out["trophies"] == "None yet"
  assert out["alive"] == out["beaten"] == out["you"] == out["pilot"] == 0
  c = boss()
  out = c.g.output()
  assert out["top"] == out["list"] == S.name(c.state["spots"][0]) + " \u2665\u2665\u2665" and (out["you"], out["pilot"]) == (1, 0)
  for _ in range(3):
    c.drive(LEFT)
  out = c.g.output()
  assert out["top"] == out["list"] == "All beaten!" and out["trophies"] == S.name(c.state["spots"][0]) and (out["you"], out["pilot"]) == (1, 3)
  for i in range(20):
    c.drive(LEFT, hands=[(590, 625)], start=(11. + i * .02, 20.))
  assert " more" in c.g.output()["list"] and len(c.g.output()["list"]) <= 120


def test_a_game_saved_by_0_2_0_goes_on():
  c = boss()
  c.state["story"] = "1 new boss found."
  before = json.loads(json.dumps(c.state["spots"]))
  c = Car(c.state)
  assert "story" not in c.state and c.state["spots"] == before
  c.drive(LEFT)
  assert c.state["spots"][0][S.LEFT] == 2


def test_names_are_plain_letters_and_fit():
  # the comma's own font has no accents
  assert all(n.isascii() and len(n) <= 14 for names in S.NAMES.values() for n in names)


def test_the_cards_words():
  h = load("hooks")
  assert h.words({"mood": "near", "far": 90}, False) == "300 ft" and h.words({"mood": "near", "far": 90}, True) == "90 m"
  assert h.words({"mood": "near", "far": 0}, False) == "Here!" and h.words({"mood": ""}, False) is None and h.words({}, False) is None
  assert h.words({"mood": "hit", "left": 2}, False) == "Hit! 2 left"


def test_every_boss_has_its_picture():
  h = load("hooks")
  assert h.KINDS == S.KINDS and h.cell("left", "near", 0) == (0, 0) and h.cell("lane", "hit", 5) == (14, 1) and h.cell("stop", "save", 1) == (10, 2)
  raw = (DIR / "bosses.png").read_bytes()
  assert int.from_bytes(raw[16:20], "big") == 16 * h.CELL and int.from_bytes(raw[20:24], "big") == 3 * h.CELL
