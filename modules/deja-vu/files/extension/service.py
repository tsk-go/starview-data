"""Deja Vu: remembers the places where you took over and turns each one into a boss StarPilot has to beat.

It only watches. Nothing here steers, brakes or changes a setting. Places stay in this module's own storage on the comma;
what it hands to the screen and to Galaxy has names, hearts and distances, never a position.

A takeover: with StarPilot engaged, your hands turn the wheel for a second (two at speed: a nudge for a lane change is
shorter), or your foot takes it with the brake. It becomes a boss once you have driven on, so parking at the end never does.
A clean pass: engaged the whole way past the place, in the same direction and the same way out. One hit per boss and drive.
Taking over is always right: it counts for you and is never shown as a loss. Nothing appears while your hands are busy.
"""
import json
import math
from pathlib import Path
import subprocess
import time

HEARTS = 3
MAX_SPOTS = 100
NEAR_M = 50          # the same place: this close, driving the same way
HEADING = 50
HIT_M = 40           # how close a pass has to come
PAST_M = 45          # and how far past it is over
SHOW_S = 6.
KINDS = ("left", "right", "bend", "stop", "lane")
PLAIN = {"left": "Left turn", "right": "Right turn", "bend": "Curve", "stop": "Stop", "lane": "Lane"}
NAMES = {
  "left": ("Count Leftula", "Lefty McSwerve", "Hook Shot Hal", "Lord Leftover", "Lefty Loosey", "The Left Sock"),
  "right": ("Rim Reaper", "Curb Kisser", "Righty Tighty", "Hubcap Thief", "Mirror Muncher", "Sir Rightalot"),
  "bend": ("Bendy Wendy", "Loopy Lou", "Wet Noodle", "Banana Bend", "Curvy Carl", "Twisty Tina"),
  "stop": ("Stop Sign Stan", "Red Light Rita", "Brakey McBrake", "Sudden Steve", "Whiplash Will", "Bumper Betty"),
  "lane": ("Lane Goblin", "Captain Drift", "Wobble Bob", "Paint Eater", "Ghost Line", "Zigzag Zoe"),
}
ROMAN = ("", " II", " III", " IV", " V", " VI", " VII", " VIII", " IX", " X")
# one boss, a plain list so a hundred fit in the module's 8 KB: position (1e-5 deg), heading in, turn after it (deg, right +),
# kind, name number, takeovers, hearts left, speed (m/s), last drive a hit counted in, last drive seen
LAT, LON, HDG, TURN, KIND, NAME, TAKEN, LEFT, SPEED, HIT_DRIVE, SEEN = range(11)


def turn(a, b):
  """From heading b to heading a, right +."""
  return (a - b + 180) % 360 - 180


def metres(lat, lon, spot):
  return ((spot[LON] / 1e5 - lon) * 111320 * math.cos(math.radians(lat)), (spot[LAT] / 1e5 - lat) * 110540)


def name(spot, silly=True):
  kind = KINDS[spot[KIND]]
  if not silly:
    return f"{PLAIN[kind]} {spot[NAME] + 1}"
  names = NAMES[kind]
  number, again = spot[NAME] % len(names), spot[NAME] // len(names)
  return names[number] + (ROMAN[again] if again < len(ROMAN) else f" {again + 1}")


def hearts(count):
  return "\u2665" * count + "\u2661" * (HEARTS - count)


class Game:
  def __init__(self, state, settings, version=""):
    self.s = state
    self.settings = settings
    self.sound = None            # what to play now, taken by handle()
    self.dirty = False
    if state.get("v") != 1:
      state.clear()
      state.update(v=1, spots=[], drives=[], drive=0, score=[0, 0, 0], ver="", since=[0, 0], story="")
    if version and state["ver"] != version:
      state.update(ver=version, since=[0, 0])
      self.dirty = True
    self.fix = None              # lat, lon, heading, speed, time
    self.v = 0.
    self.engaged = False
    self.press = None            # hands on the wheel since
    self.taking = 0.             # quiet until: a takeover is going on
    self.brake = -9.
    self.off = -9.
    self.pending = []
    self.fight = None
    self.show = None             # what the card says: mood, spot, until
    self.trip = None

  # ---- what comes in

  def vehicle(self, d, now):
    self.v = d["vEgo"]
    if d["brakePressed"]:
      self.brake = now
      # the pedal can arrive just after StarPilot let go
      if now - self.off < 1. and self.v > 2:
        self.takeover("stop", now)
    hand = d["steeringPressed"] and self.engaged and self.v > 2
    if not hand:
      self.press = None
      return
    if self.press is None:
      self.press = [now, self.where(now), False]
    self.taking = now + 5
    if not self.press[2] and now - self.press[0] >= (2. if self.v > 13 else 1.):
      self.press[2] = True
      self.takeover("steer", now, self.press[1])

  def controls(self, engaged, now):
    was, self.engaged = self.engaged, engaged
    if was and not engaged:
      self.off = now
      if now - self.brake < 1. and self.v > 2:
        self.takeover("stop", now)
      elif self.fight:
        self.fight = None        # switched off by the button: no takeover, no hit

  def location(self, d, now):
    if not d["hasFix"] or not 0 <= d["horizontalAccuracy"] <= 25:
      return
    speed, last = d["speed"], self.fix
    if speed < 2 and last is None:
      return
    heading = d["bearingDeg"] if speed >= 2 else last[2]      # standing still a GPS makes up its direction
    if last:
      moved = min(60., math.hypot((d["longitude"] - last[1]) * 111320 * math.cos(math.radians(last[0])), (d["latitude"] - last[0]) * 110540))
      if moved < 1. and speed < 2:
        moved = 0.
      self.drove(moved, heading, now)
    self.fix = (d["latitude"], d["longitude"], heading, speed, now)
    self.battle(now)

  def onroad(self):
    s = self.s
    if self.trip is None:
      s["drive"] += 1
      self.trip = {"m": 0., "saves": 0, "hits": 0, "beaten": [], "new": 0}

  def offroad(self):
    """The end of a drive: what was still waiting was the parking spot."""
    s, t = self.s, self.trip
    self.pending.clear()
    self.fight = self.show = self.press = self.fix = None
    self.engaged = False
    self.trip = None
    if not t:
      return
    if t["m"] > 800:
      s["drives"] = [*s["drives"], [t["saves"], round(t["m"] / 160.934)]][-40:]
    bits = []
    if t["beaten"]:
      bits.append("StarPilot beat " + " and ".join(t["beaten"][:2]) + "!")
    elif t["hits"]:
      bits.append(f"StarPilot landed {t['hits']} hit{'s' * (t['hits'] > 1)}.")
    if t["new"]:
      bits.append(f"{t['new']} new boss{'es' * (t['new'] > 1)} found.")
    if t["saves"]:
      bits.append(f"You saved the day {t['saves']} time{'s' * (t['saves'] > 1)}.")
    if bits or t["m"] > 800:
      s["story"] = " ".join(bits)[:120] or "A quiet drive. Not one boss dared to show up."
    self.dirty = True

  def tick(self, now):
    if self.show and now > self.show[2]:
      self.show = None

  # ---- the game

  def where(self, now):
    """Here, now: the last fix moved on by the speed (the comma's own GPS speaks once a second)."""
    if not self.fix or now - self.fix[4] > 4:
      return None
    lat, lon, heading, speed, at = self.fix
    m = speed * (now - at)
    lat2 = lat + m * math.cos(math.radians(heading)) / 110540
    return lat2, lon + m * math.sin(math.radians(heading)) / (111320 * math.cos(math.radians(lat))), heading

  def takeover(self, cause, now, place=None):
    self.taking = now + 5
    self.off = -9.
    place = place or self.where(now)
    if self.fight:
      self.fight = None
    if self.show and self.show[0] == "near":
      self.show = None
    if place is None or (self.pending and now - self.pending[-1]["t"] < 8):
      return
    self.pending.append({"at": place, "cause": cause, "t": now, "m": 0., "turn": 0., "v": self.v})

  def drove(self, m, heading, now):
    if self.trip and self.engaged:
      self.trip["m"] += m
    for p in self.pending[:]:
      p["m"] += m
      if p["m"] <= 80:
        p["turn"] = turn(heading, p["at"][2])
      if p["m"] >= 150 and now > self.taking:
        self.pending.remove(p)
        self.meet(p, now)

  def meet(self, p, now):
    """A takeover we have driven away from: an old boss, or a new one."""
    s = self.s
    lat, lon, heading = p["at"]
    self.trip = self.trip or {"m": 0., "saves": 0, "hits": 0, "beaten": [], "new": 0}
    self.trip["saves"] += 1
    s["score"][0] += 1
    self.dirty = True
    near = [(math.hypot(*metres(lat, lon, b)), b) for b in s["spots"]
            if abs(turn(b[HDG], heading)) <= HEADING and abs(turn(b[TURN], p["turn"])) <= 60]
    distance, boss = min(near, key=lambda n: n[0], default=(1e9, None))
    if distance <= NEAR_M:
      back = boss[LEFT] == 0
      boss[TAKEN] += 1
      boss[LEFT] = HEARTS
      boss[SEEN] = s["drive"]
      if back:
        s["since"][1] += 1
      return self.say("back" if back else "save", boss, now)
    kind = ("left" if p["turn"] < 0 else "right") if abs(p["turn"]) >= 45 else "stop" if p["cause"] == "stop" else \
           "bend" if abs(p["turn"]) >= 8 and p["v"] > 9 else "lane"
    k = KINDS.index(kind)
    taken = {b[NAME] for b in s["spots"] if b[KIND] == k}
    pool = len(NAMES[kind])
    start = int(abs(lat * 1e4) + abs(lon * 1e4)) % pool
    number = next(n * pool + (start + i) % pool for n in range(MAX_SPOTS) for i in range(pool) if n * pool + (start + i) % pool not in taken)
    boss = [round(lat * 1e5), round(lon * 1e5), round(heading) % 360, round(p["turn"]), k, number, 1, HEARTS, round(p["v"]), 0, s["drive"]]
    if len(s["spots"]) >= MAX_SPOTS:           # room: a beaten one first, then the one not seen the longest
      s["spots"].remove(min(s["spots"], key=lambda b: (b[LEFT] > 0, b[TAKEN] > 1, b[SEEN])))
    s["spots"].append(boss)
    self.trip["new"] += 1
    self.say("new", boss, now)

  def battle(self, now):
    lat, lon, heading, speed, _ = self.fix
    if self.fight:
      f = self.fight
      d = math.hypot(*metres(lat, lon, f["boss"]))
      f["d"] = d
      if d < f["min"]:
        f["min"] = d
      if f["min"] <= HIT_M and d > f["min"] + PAST_M:
        self.fight = None
        if self.engaged and now > self.taking and abs(turn(turn(heading, f["boss"][HDG]), f["boss"][TURN])) <= 45:
          return self.hit(f["boss"], now)
      elif d > f["first"] + 60 or (f["min"] > HIT_M and d > f["min"] + PAST_M):
        self.fight = None        # another road
      if self.fight is None and self.show and self.show[0] == "near":
        self.show = None
      return
    if now < self.taking or not self.engaged or (self.show and self.show[0] != "near"):
      return
    lead = max(100., 9 * speed)
    best = None
    for b in self.s["spots"]:
      if b[LEFT] == 0 or abs(turn(b[HDG], heading)) > HEADING:
        continue
      x, y = metres(lat, lon, b)
      d = math.hypot(x, y)
      if 15 < d <= lead and abs(turn(math.degrees(math.atan2(x, y)), heading)) <= (25 if d > 60 else 50) and (best is None or d < best[0]):
        best = d, b
    if best and speed >= 2:
      d, boss = best
      boss[SEEN] = self.s["drive"]
      self.fight = {"boss": boss, "min": d, "first": d, "d": d}
      self.say("near", boss, now, sound=boss[HIT_DRIVE] != self.s["drive"])

  def hit(self, boss, now):
    s = self.s
    if boss[HIT_DRIVE] == s["drive"]:
      self.show = None
      return
    boss[HIT_DRIVE] = s["drive"]
    boss[LEFT] -= 1
    s["score"][1] += 1
    self.trip["hits"] += 1
    self.dirty = True
    if boss[LEFT] == 0:
      s["score"][2] += 1
      s["since"][0] += 1
      self.trip["beaten"].append(name(boss, self.settings.get("names", True)))
      self.say("beaten", boss, now)
    else:
      self.say("hit", boss, now)

  def say(self, mood, boss, now, sound=True):
    self.show = [mood, boss, now + (600. if mood == "near" else SHOW_S)]
    if sound:
      self.sound = mood

  # ---- what goes out

  def output(self):
    s, silly = self.s, self.settings.get("names", True)
    alive = sorted((b for b in s["spots"] if b[LEFT]), key=lambda b: (-b[TAKEN], b[LEFT], -b[SEEN]))
    beaten = [b for b in s["spots"] if not b[LEFT]]
    saves, hits, wins = s["score"]
    out = {"mood": "", "alive": len(alive), "beaten": len(beaten),
           "home": f"{len(alive)} boss{'es' * (len(alive) != 1)} left" if s["spots"] else "No bosses yet",
           "score": f"You {saves}  \u00b7  StarPilot {hits}", "wins": wins,
           "story": s["story"] or "Take over somewhere and the first boss is born.",
           "saves": [d[0] for d in s["drives"]], "last": s["drives"][-1][0] if s["drives"] else 0}
    if len(out["saves"]) < 2:
      del out["saves"]
    if s["ver"]:
      up, back = s["since"]
      out["since"] = f"{s['ver']}: {up} beaten" + (f", {back} came back" if back else "")
    for i, b in enumerate(alive[:4], 1):
      out[f"boss{i}"] = f"{name(b, silly)}  {hearts(b[LEFT])}  {b[TAKEN]}x"
    trophies = ", ".join(name(b, silly) for b in sorted(beaten, key=lambda b: -b[SEEN]))
    out["trophies"] = trophies[:117] + "..." * (len(trophies) > 117) or "None yet"
    if self.show and self.settings.get("card", True):
      mood, b, _ = self.show
      out.update(mood=mood, boss=name(b, silly), left=b[LEFT], kind=KINDS[b[KIND]], number=b[NAME])
      if mood == "near" and self.fight:
        out["far"] = int(self.fight["d"] // 10 * 10)
    return out

  def action(self, which):
    s = self.s
    if which == "reset":
      s["v"] = 0
      self.__init__(s, self.settings, s.get("ver", ""))
    elif which == "forget":      # the top one: not StarPilot's fault, off the list
      alive = [b for b in s["spots"] if b[LEFT]]
      if alive:
        s["spots"].remove(min(alive, key=lambda b: (-b[TAKEN], b[LEFT], -b[SEEN])))
    self.dirty = True


GAME = None
SAVED = 0.
PLAYER = None


def release():
  try:
    from openpilot.starpilot.ui.brand import DISPLAY_VERSION
    return str(DISPLAY_VERSION)
  except Exception:
    return ""


def play(mood, folder):
  global PLAYER
  file = Path(folder) / f"{mood}.wav"
  if (PLAYER is None or PLAYER.poll() is not None) and file.is_file():
    try:
      PLAYER = subprocess.Popen(["aplay", "-q", str(file)], stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    except OSError:
      pass


def handle(event, data, context):
  global GAME, SAVED
  now = time.monotonic()
  if GAME is None:
    GAME = Game(context.state, context.settings, release())
  g = GAME
  if event == "vehicle":
    g.vehicle(data, now)
  elif event == "controls":
    g.controls(bool(data["enabled"]), now)
  elif event in ("location", "externalgps"):
    # both can speak on one comma: keep to the better one
    if event == "externalgps" or now - getattr(g, "ext", -9.) > 5:
      if event == "externalgps" and data["hasFix"]:
        g.ext = now
      g.location(data, now)
  elif event == "onroad":
    g.onroad()
  elif event == "offroad":
    g.offroad()
  elif event == "action":
    g.action(data.get("id"))
  elif event == "tick":
    g.tick(now)
  if g.sound:
    mood, g.sound = g.sound, None
    if context.settings.get("sounds", True):
      play(mood, context.files)
  if g.dirty and (event in ("offroad", "action") or now - SAVED > 60):
    # at most once a minute while driving, and always when the drive ends
    while len(json.dumps(context.state, separators=(",", ":"))) > 7600 and context.state["spots"]:
      context.state["spots"].pop(0)
    context.save()
    g.dirty, SAVED = False, now
  return g.output() if event in ("startup", "tick", "location", "externalgps", "offroad", "action") else None
