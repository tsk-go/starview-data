#!/usr/bin/env python3
"""sv_pedals.py [HOURS]: how gas and brakes really went, for making them smoother (Dec 28).

Reads the drives of the last HOURS (24) and, from everything older that is still on the comma, the highway minutes
(openpilot on the pedals above 50 mph; found with the small qlogs). Keeps, 20 times a second while the van moves: speed, what
openpilot wanted, what it sent, what the van did, the gas the van gave and its brake pressure, the car ahead, the set
speed, the slope, and when the driver had the pedals. No positions, no dates, no pictures. An hour is about 2 MB.

Run it PARKED (car off or Force Offroad); it stops when the car starts and goes on where it was when it is run again.
Writes /data/starview/pedals.zip. It is still a drive's data: never put it in git. The logs are only read."""
import glob
import multiprocessing
import os
import subprocess
import sys
import time

import numpy as np

sys.path.insert(0, "/data/openpilot")
from openpilot.cereal import log
from openpilot.starpilot.system.starview import logarchive
from openpilot.starpilot.system.starview.doorbelt import _messages   # streamed: a few MB, never the whole rlog

SRC = os.environ.get("SV_SRC", logarchive.SRC)
TEST = "SV_SRC" in os.environ
OUT = os.environ.get("SV_OUT", "/data/starview/pedals.zip")
PARTS = os.path.join(os.path.dirname(OUT), "pedals_parts")
VERSION, HZ, MAX_MB = 1, 20, 25.
FAST = 50 / 2.237                         # m/s
FAST_SHARE = .3                           # of the minute
HIGHWAY_MIN = 240.                        # enough of it
# name, value of 1 in the stored whole number (int16)
COLS = (("ms", None), ("v", .002), ("v_raw", .002), ("a", .001), ("a_device", .001), ("want", .001), ("sent", .001), ("plan", .001),
        ("model", .001), ("source", 1), ("gas", 1), ("gas_foot", 1), ("brake1", 1), ("brake2", 1), ("drive", 1), ("set", .01),
        ("lead_m", .01), ("lead_mps", .002), ("slope", 1e-4), ("curv", 1e-5), ("boost", .001), ("flags", 1))
SOURCES = ("cruise", "lead0", "lead1", "e2e")
FLAGS = ("long", "gas_pressed", "brake_pressed", "standstill", "lead", "model_stop", "plan_stop", "end_to_end", "permit_braking",
         "engaged", "blinker")
PERSONALITY_SHIFT = 12


def rlog(folder):
  return next((p for p in (folder + "/rlog.zst", folder + "/rlog") if os.path.exists(p)), None)


def read(path):
  car, ctl, plan, model, lead = None, None, (0., 9, 0), (0., 0), (0, 0., 0.)
  sent = slope = curv = boost = a_device = 0.
  can = [0, 0, 0, 0, 0]                     # gas the van gives, the driver's foot, brake pressure 1 / 2, drive (0x127)
  permit, e2e, engaged, person, last, rows = 0, 0, 0, 0, 0, []
  for data in _messages(path):
    with log.Event.from_bytes(data, traversal_limit_in_words=2 ** 63 - 1) as m:
      w = m.which()
      if w == "can":
        for x in m.can:
          if x.src == 0 and x.address in (0x101, 0x116, 0x127):
            d = bytes(x.dat)
            if x.address == 0x116:
              can[0], can[1] = d[0], d[1]
            elif x.address == 0x101:
              can[2], can[3] = d[3], d[7] & 0x3F
            else:
              can[4] = int.from_bytes(d[:2], "big", signed=True)
      elif w == "sendcan":
        for x in m.sendcan:
          if x.address == 0x183:
            sent = int.from_bytes(bytes(x.dat[:2]), "big", signed=True) / 1000
          elif x.address == 0x343:
            permit = bytes(x.dat)[3] >> 6 & 1
      elif w == "carControl":
        c = m.carControl
        ctl = (c.actuators.accel, c.longActive)
        slope = c.orientationNED[1] if len(c.orientationNED) > 1 else 0.
      elif w == "longitudinalPlan":
        c = m.longitudinalPlan
        src = str(c.longitudinalPlanSource)
        plan = (c.aTarget, SOURCES.index(src) if src in SOURCES else 9, c.shouldStop)
      elif w == "modelV2":
        plan_action = m.modelV2.action
        model = (plan_action.desiredAcceleration, plan_action.shouldStop)
      elif w == "radarState":
        c = m.radarState.leadOne
        lead = (c.present, c.dRel, c.vRel)
      elif w == "controlsState":
        curv = m.controlsState.curvature
      elif w == "deviceMotion":
        a_device = m.deviceMotion.accelerationDevice.x
      elif w == "starpilotLongitudinalPlan":
        boost = m.starpilotLongitudinalPlan.extraBoostMps2
      elif w == "selfdriveState":
        c = m.selfdriveState
        e2e, engaged, person = c.experimentalMode, c.enabled, c.personality.raw
      elif w == "carState":
        car = m.carState
        if ctl is None or m.logMonoTime - last < 1e9 / HZ - 4e6:
          continue
        last = m.logMonoTime
        flags = sum(1 << i for i, on in enumerate((ctl[1], car.gasPressed, car.brakePressed, car.standstill, lead[0], model[1],
                                                   plan[2], e2e, permit, engaged, car.leftBlinker or car.rightBlinker)) if on)
        rows.append((last / 1e6, car.vEgo, car.vEgoRaw, car.aEgo, a_device, ctl[0], sent, plan[0], model[0], plan[1], *can,
                     car.vCruise / 3.6, lead[1], lead[2], slope, curv, boost, flags | (person & 3) << PERSONALITY_SHIFT))
  if len(rows) < HZ:
    return None, 0
  x = np.array(rows, dtype=np.float64)
  near = np.convolve(x[:, 1] > .3, np.ones(8 * HZ + 1), "same")[:len(x)] > 0 if len(x) > 8 * HZ + 1 else x[:, 1] > .3
  if near.sum() < 2 * HZ:
    return None, 0
  x = x[near]
  start = x[0, 0]
  x[:, 0] -= start
  out = np.zeros((len(x), len(COLS)), np.int32)
  for i, (_, unit) in enumerate(COLS):
    out[:, i] = np.clip(np.nan_to_num(np.round(x[:, i] / (unit or 1.))), *((0, 2 ** 31 - 1) if unit is None else (-32768, 32767)))
  return out, start


def highway(folder):
  """By the qlog: openpilot on the pedals above 50 mph for a good part of this minute."""
  path = next((q for q in (folder + "/qlog.zst", folder + "/qlog") if os.path.exists(q)), None)
  if path is None:
    return False
  fast = n = 0
  active = False
  for data in _messages(path):
    with log.Event.from_bytes(data, traversal_limit_in_words=2 ** 63 - 1) as m:
      w = m.which()
      if w == "carControl":
        active = m.carControl.longActive
      elif w == "carState":
        n += 1
        fast += active and m.carState.vEgo > FAST
  return n > 0 and fast / n > FAST_SHARE


def part(folder):
  return os.path.join(PARTS, os.path.basename(folder.rstrip("/")) + ".v%d.npy" % VERSION)


def one(job):
  """Worker: a minute's part file, made if it isn't there. -> minutes of driving, None when the car started."""
  folder, only_highway = job
  if logarchive.onroad() and not TEST:
    return None
  p = part(folder)
  try:
    if not os.path.exists(p):
      if only_highway and not highway(folder):
        return 0.
      rows, start = read(rlog(folder))
      head = np.zeros((1, len(COLS)), np.int32)
      head[0, :2] = divmod(int(start), 2 ** 30)
      with open(p + ".tmp", "wb") as f:
        np.save(f, head if rows is None else np.concatenate([head, rows]))
      os.replace(p + ".tmp", p)
    return (len(np.load(p, mmap_mode="r")) - 1) / HZ / 60
  except Exception as e:
    print("  skipped", os.path.basename(folder), type(e).__name__, str(e)[:80])
    return 0.


def merge(names):
  while names:
    keys, starts, rows = [], [], []
    for n in names:
      a = np.load(os.path.join(PARTS, n))
      if len(a) > 1:
        keys.append(n.split(".v")[0])
        starts.append(int(a[0, 0]) * 2 ** 30 + int(a[0, 1]))
        rows.append(a[1:])
    if not rows:
      return 0, 0.
    x = np.concatenate(rows)
    drives = {k: i for i, k in enumerate(sorted({k.rsplit("--", 1)[0] for k in keys}))}
    with open(OUT + ".tmp", "wb") as f:
      np.savez_compressed(f, version=VERSION, hz=HZ, names=[c for c, _ in COLS], units=[u or 1. for _, u in COLS], flags=FLAGS,
                          sources=SOURCES, ms=x[:, 0], data=x[:, 1:].astype(np.int16), lengths=[len(r) for r in rows],
                          drive=[drives[k.rsplit("--", 1)[0]] for k in keys], minute=[int(k.rsplit("--", 1)[1]) for k in keys],
                          start_ms=starts)
    size = os.path.getsize(OUT + ".tmp") / 1e6
    if size <= MAX_MB:
      os.replace(OUT + ".tmp", OUT)
      return size, len(x) / HZ / 60
    names = names[:int(len(names) * MAX_MB / size * .97)]
  return 0, 0.


def main():
  hours = float(sys.argv[1]) if len(sys.argv) > 1 else 24.
  os.nice(19)
  subprocess.run(["ionice", "-c3", "-p", str(os.getpid())], check=False, capture_output=True)
  if logarchive.onroad() and not TEST:
    sys.exit("park and turn the car off first (or Force Offroad)")
  os.makedirs(PARTS, exist_ok=True)
  now = time.time()
  found = sorted(((os.path.getmtime(rlog(d)), d) for d in glob.glob(SRC + "/*--*") if rlog(d)), reverse=True)
  recent = [(d, False) for t, d in found if (90 if not TEST else -1) < now - t < hours * 3600]
  older = [(d, True) for t, d in found if now - t >= hours * 3600]
  print("%d minutes of drives in the last %g hours, %d older ones to look through for highway" % (
    len(recent), hours, len(older)), flush=True)
  used = []
  for name, jobs, enough in (("last %g hours" % hours, recent, 1e9), ("highway", older, HIGHWAY_MIN)):
    start, have = time.monotonic(), 0.
    with multiprocessing.Pool(min(4, os.cpu_count() or 1), maxtasksperchild=50) as pool:
      for n, minutes in enumerate(pool.imap(one, jobs), 1):
        if minutes is None:
          pool.terminate()
          sys.exit("the car is on: stopped. Run it again when parked, it goes on from here.")
        have += minutes
        if minutes:
          used.append(os.path.basename(part(jobs[n - 1][0])))
        if n % 20 == 0 or n == len(jobs) or have >= enough:
          print("%s: %d of %d read, %.0f minutes kept, about %.0f min left" % (
            name, n, len(jobs), have, (time.monotonic() - start) / n * (len(jobs) - n) / 60), flush=True)
        if have >= enough:
          pool.terminate()
          break
  size, minutes = merge(used)
  if not size:
    sys.exit("no driving found")
  print("\ndone: %.0f minutes of driving, %.1f MB\n%s\nDownload that file in StarView (Files) and send it in the chat." % (minutes, size, OUT))


if __name__ == "__main__":
  main()
