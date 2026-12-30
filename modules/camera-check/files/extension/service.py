"""Can a module look at the road camera, and what does it cost? Pictures are only looked at in memory, never saved or sent."""
import time

np = None                                        # loaded with the first picture: a module has 2 s to start
STEP_S = 30.                                     # each step this long
STEPS = ("Look", "Small", "Medium", "Large", "Two cameras")
NETS = {"Small": (8, 16, 24), "Medium": (16, 32, 48), "Large": (32, 64, 96)}
MAX_CPU, MAX_MB = 7., 80.                        # ZeroG stops a module at 10 % and 96 MB, stay well under
NARROW, WIDE = 0, 2                              # StarPilot's VisionStreamType, the two road cameras
CROP = (48, 64)                                  # one side of the street, height x width


def peak_mb():
  try:
    with open("/proc/self/status") as f:
      return next(int(line.split()[1]) for line in f if line.startswith("VmHWM")) / 1024
  except (OSError, StopIteration):
    return 0.


class Eye:
  """One road camera, always its newest picture. Open it once and let go of it soon: readers and pictures are shared
  with the driving model."""
  def __init__(self, stream):
    from msgq.visionipc import VisionIpcClient
    self.client = VisionIpcClient("camerad", stream, True)

  def strips(self):
    """The left and the right side of the street, brightness only, made small. None without a picture."""
    if not self.client.is_connected() and not self.client.connect(False):
      return None
    frame = self.client.recv(100)
    if frame is None:
      return None
    height, width, stride = frame.height, frame.width, frame.stride
    data = np.frombuffer(frame.data, np.uint8, height * stride).reshape(height, stride)
    data.flags.writeable = False
    step = max(1, min(height // 2 // CROP[0], width // 3 // CROP[1]))
    h, w, top = CROP[0] * step, CROP[1] * step, height * 2 // 5
    self.size = f"{width}x{height}"
    self.age = (time.clock_gettime_ns(getattr(time, "CLOCK_BOOTTIME", time.CLOCK_MONOTONIC)) - self.client.timestamp_eof) / 1e6
    # every second pixel of a block is plenty for its brightness
    skip = max(1, step // 2)
    out = []
    for left in (0, width - w):
      block = data[top:top + h:skip, left:left + w:skip].astype(np.float32)
      n = step // skip if step % skip == 0 else 1
      block = block[:CROP[0] * n, :CROP[1] * n].reshape(CROP[0], n, CROP[1], n).mean((1, 3))
      out.append(block / 255.)
    return out


class Net:
  """A pretend 'car or empty?' net: right size, random numbers. Its answer means nothing, only its cost does."""
  def __init__(self, channels):
    rng, last, self.layers = np.random.default_rng(0), 1, []
    for c in channels:
      self.layers.append(rng.normal(0, .1, (last * 9, c)).astype(np.float32))
      last = c
    self.out = rng.normal(0, .1, (last, 2)).astype(np.float32)

  def __call__(self, x):
    x = x[..., None]
    for weights in self.layers:
      v = np.lib.stride_tricks.sliding_window_view(x, (3, 3), (0, 1))[::2, ::2]
      x = np.maximum(v.reshape(*v.shape[:2], -1) @ weights, 0)
    return x.mean((0, 1)) @ self.out


class Check:
  def __init__(self, state):
    self.s = state
    if state.get("v") != 1:
      state.clear()
      state.update(v=1, step=0, rows=[], trying=False)
    self.eyes, self.net, self.begin, self.waited = {}, None, None, None
    if state["trying"]:                          # ZeroG stopped the module in the middle of this step
      self.row(-2)

  def done(self):
    return self.s["step"] >= len(STEPS)

  def name(self):
    return STEPS[self.s["step"]]

  def row(self, cpu, ms=0., mb=0):
    self.s["rows"].append([self.s["step"], round(cpu, 1), round(ms, 1), round(mb)])
    self.s["step"] += 1
    self.s["trying"] = False
    self.net = self.begin = None
    if self.done():
      self.eyes = {}

  def close(self):
    """The car is off. A step that was cut short starts over the next time. True when there is something to save."""
    trying, self.s["trying"] = self.s["trying"], False
    self.eyes, self.net, self.begin, self.waited = {}, None, None, None
    return trying

  def restart(self, now):
    self.begin, self.cpu, self.looks, self.spent = now, time.process_time(), 0, 0.

  def look(self, now):
    """Four times a second while the car is on. True when there is something to save."""
    global np
    if self.done():
      return False
    if np is None:
      import numpy as np
      return False
    if self.begin is None:
      for stream in (NARROW, WIDE)[:1 + (self.name() == "Two cameras")]:
        if stream not in self.eyes:
          self.eyes[stream] = Eye(stream)
      self.net = Net(NETS[self.name()]) if self.name() in NETS else None
      self.restart(now)
      self.s["trying"] = True
      return True
    t = time.perf_counter()
    seen = [eye.strips() for eye in self.eyes.values()]
    if any(s is None for s in seen):             # no picture yet: the step starts over once there is one
      self.waited = now if self.waited is None else self.waited
      self.restart(now)
      if len(seen) > 1 and seen[0] is not None and now - self.waited > 10:
        self.row(-1)                             # this comma has no second road camera
        self.waited = None
        return True
      return False
    self.waited = None
    if self.net:
      for side in seen[0]:
        self.net(side)
    self.spent += time.perf_counter() - t
    self.looks += 1
    self.s["size"], self.s["age"] = self.eyes[NARROW].size, round(self.eyes[NARROW].age)
    if now - self.begin < STEP_S:
      return False
    cpu, mb = 100 * (time.process_time() - self.cpu) / (now - self.begin), peak_mb()
    self.row(cpu, 1000 * self.spent / self.looks, mb)
    while not self.done() and (self.name() in NETS and cpu * 3 > MAX_CPU or mb > MAX_MB):
      self.s["step"] += 1                        # the next one could be too much
    if self.done():
      self.eyes = {}
    return True

  def output(self):
    s, rows = self.s, [r for r in self.s["rows"] if r[1] >= 0]
    nets = [STEPS[r[0]] for r in rows if STEPS[r[0]] in NETS and r[1] <= MAX_CPU]
    if self.done():
      result = f"Done: {nets[-1].lower()} check fits" if nets else "Done: camera only" if rows else "Done: no picture"
    elif self.waited is not None:
      result = "Waiting for the camera"
    elif self.s["rows"] or self.begin is not None:
      result = f"Step {s['step'] + 1} of {len(STEPS)}"
    else:
      result = "Turn the car on"
    steps = ", ".join(f"{STEPS[r[0]]} {r[1]:g}% {r[2]:g}ms {r[3]}MB" if r[1] >= 0 else
                      f"{STEPS[r[0]]} {'no camera' if r[1] == -1 else 'too much'}" for r in s["rows"])
    return {"result": result, "cpu": max((r[1] for r in rows), default=0), "memory": max((r[3] for r in rows), default=0),
            "time": max((r[2] for r in rows), default=0), "camera": s.get("size", "None yet"),
            "steps": steps or "Nothing yet", "age": s.get("age", 0)}


CHECK = None


def handle(event, data, context):
  global CHECK
  if CHECK is None:
    CHECK = Check(context.state)
  save = False
  if event == "vehicle":
    save = CHECK.look(time.monotonic())
  elif event == "offroad":
    save = CHECK.close()
  elif event == "action" and data.get("id") == "again":
    context.state.clear()
    CHECK, save = Check(context.state), True
  if save:
    context.save()
  return CHECK.output()
