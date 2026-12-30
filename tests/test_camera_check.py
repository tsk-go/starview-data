"""Camera Check on made-up pictures and a made-up clock."""
import importlib.util
import json
from pathlib import Path

import numpy as np
import pytest

DIR = Path(__file__).parents[1] / "modules/camera-check"
spec = importlib.util.spec_from_file_location("camera_check_service", DIR / "files/extension/service.py")
S = importlib.util.module_from_spec(spec)
spec.loader.exec_module(S)


class Context:
  def __init__(self, state=None):
    self.state, self.saved = state or {}, None

  def save(self):
    self.saved = json.loads(json.dumps(self.state))


class Comma:
  """The car on, four looks a second. `cost` is the CPU share of each step, `mb` the memory."""
  def __init__(self, monkeypatch, cost=None, mb=50, wide=True, state=None):
    self.now, self.used, self.picture, self.cost = 0., 0., True, cost or {}
    comma, self.opened = self, []

    class Eye:
      size, age = "1344x760", 40.

      def __init__(self, stream):
        self.stream = stream
        comma.opened.append(stream)

      def strips(self):
        return [np.zeros(S.CROP, np.float32)] * 2 if comma.picture and (wide or self.stream == S.NARROW) else None

    monkeypatch.setattr(S, "Eye", Eye)
    monkeypatch.setattr(S, "peak_mb", lambda: mb)
    monkeypatch.setattr(S.time, "monotonic", lambda: comma.now)
    monkeypatch.setattr(S.time, "process_time", lambda: comma.used)
    monkeypatch.setattr(S, "CHECK", None)
    self.context = Context(state)
    self.out = S.handle("startup", {}, self.context)

  def on(self, seconds):
    for _ in range(int(seconds * 4)):
      self.now += .25
      if not S.CHECK.done():
        self.used += .25 * self.cost.get(S.CHECK.name(), 1) / 100
      self.out = S.handle("vehicle", {"vEgo": 0.}, self.context)
    return self.out


def test_all_steps(monkeypatch):
  c = Comma(monkeypatch)
  assert c.out["result"] == "Turn the car on"
  assert c.on(20)["result"] == "Step 1 of 5"
  out = c.on(160)
  assert out["result"] == "Done: large check fits" and out["camera"] == "1344x760" and [r[0] for r in c.context.saved["rows"]] == [0, 1, 2, 3, 4]


def test_each_camera_is_opened_once_and_let_go(monkeypatch):
  c = Comma(monkeypatch)
  c.on(200)
  assert c.opened == [S.NARROW, S.WIDE] and not S.CHECK.eyes
  c = Comma(monkeypatch)
  c.on(45)
  S.handle("offroad", {}, c.context)
  assert not S.CHECK.eyes
  c = Comma(monkeypatch, cost={"Look": 1}, mb=85)
  c.on(60)
  assert S.CHECK.done() and not S.CHECK.eyes


def test_it_stops_before_zerog_would(monkeypatch):
  c = Comma(monkeypatch, cost={"Look": 1, "Small": 2, "Medium": 6, "Large": 50})
  out = c.on(200)
  assert out["result"] == "Done: medium check fits" and "Large" not in out["steps"] and "Two cameras" in out["steps"]
  c = Comma(monkeypatch, mb=85)
  assert c.on(200)["result"] == "Done: camera only" and len(c.context.saved["rows"]) == 1


def test_no_second_camera_and_no_camera(monkeypatch):
  assert Comma(monkeypatch, wide=False).on(200)["steps"].endswith("Two cameras no camera")
  c = Comma(monkeypatch)
  c.picture = False
  assert c.on(60)["result"] == "Waiting for the camera"
  c.picture = True
  assert c.on(200)["result"] == "Done: large check fits"


def test_car_off_and_stopped_by_zerog(monkeypatch):
  c = Comma(monkeypatch)
  c.on(45)
  assert c.context.saved["trying"]
  killed = json.loads(json.dumps(c.context.saved))
  S.handle("offroad", {}, c.context)
  assert not c.context.saved["trying"] and c.context.saved["step"] == 1       # goes on with the same step
  c = Comma(monkeypatch, state=killed)                                        # no goodbye: ZeroG stopped it
  assert c.out["steps"].endswith("Small too much") and c.on(200)["result"] == "Done: large check fits"


def test_run_again_and_what_is_kept(monkeypatch):
  c = Comma(monkeypatch)
  c.on(200)
  assert set(c.context.saved) == {"v", "step", "rows", "trying", "size", "age"} and len(json.dumps(c.context.saved)) < 400
  assert S.handle("action", {"id": "again"}, c.context)["result"] == "Turn the car on" and c.context.saved["rows"] == []


def test_every_value_fits(monkeypatch):
  c = Comma(monkeypatch, cost={k: 2.1 for k in S.STEPS})
  views = json.loads((DIR / "module.json").read_text())["extension"]["views"]
  for out in (c.out, c.on(200)):
    assert {v["key"] for v in views} <= out.keys() and all(len(str(v)) <= 120 and str(v).isprintable() for v in out.values())


def test_strips_and_streams():
  S.np = np
  picture = np.zeros((760, 1408), np.uint8)
  picture[:, 672:] = 255

  class Client:
    timestamp_eof = 0
    is_connected = staticmethod(lambda: True)
    recv = staticmethod(lambda ms: type("Frame", (), {"width": 1344, "height": 760, "stride": 1408, "data": memoryview(picture.tobytes() + b"\0" * 9)}))

  eye = object.__new__(S.Eye)
  eye.client = Client()
  left, right = eye.strips()
  assert left.shape == right.shape == S.CROP and left.max() == 0 and right.min() == 1
  for name, channels in S.NETS.items():
    assert S.Net(channels)(left).shape == (2,), name
  streams = pytest.importorskip("openpilot.cereal.visionipc").VisionStreamType
  assert (S.NARROW, S.WIDE) == (streams.VISION_STREAM_NARROW_ROAD, streams.VISION_STREAM_WIDE_ROAD)
