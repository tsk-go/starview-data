#!/usr/bin/env python3
"""sv_steer_train.py [HOURS]: how the van really steers, for training a steering network of its own (Dec 27).

Goes through the drives on the comma, then those on the EXTDATA stick when it is there (newest first), and keeps only the
stretches where openpilot steered: speed, the curve driven and the curve asked, the force sent and what the EPS measured,
the driver's hand, wheel angle and rate, road tilt, and the model's planned sideways acceleration, 20 times a second.
No positions, no dates, no pictures. Reads HOURS of such driving (12), then stops.

Run it PARKED; it stops by itself when the car starts, and goes on where it was when it is run again. The stick needs the
USB hub's power: the car on with Force Offroad, or just after parking. Writes /data/starview/steer_train.npz. It is still a
drive's data: never put it in git. The logs themselves are only read."""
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
OUT = os.environ.get("SV_OUT", "/data/starview/steer_train.npz")
PARTS = os.path.join(os.path.dirname(OUT), "steer_train_parts")
MNT = logarchive.MNT
VERSION = 1
HZ = 20
AHEAD = (.3, .6, 1., 1.5)
# name, value of 1 in the stored whole number (int16)
COLS = (("ms", None), ("v", .002), ("a", .001), ("curv", 1e-5), ("asked_curv", 1e-5), ("torque", 1e-4), ("torque_asked", 1e-4),
        ("eps", .5), ("driver", .5), ("angle", .05), ("rate", .1), ("roll", 1e-4), ("flags", 1),
        ("plan03", .001), ("plan06", .001), ("plan10", .001), ("plan15", .001))
WANTED = ("carState", "carControl", "carOutput", "controlsState", "vehicleParameters", "modelV2")
FLAGS = ("steering", "hand", "blinker_left", "blinker_right", "brake", "gas", "engaged")
MAX_MB = 25.


def rlog(folder):
  return next((p for p in (folder + "/rlog.zst", folder + "/rlog") if os.path.exists(p)), None)


def read(path):
  """One minute's rlog -> (rows, start in ms of the drive's own clock); no rows when openpilot didn't steer."""
  now, plan, roll, rows, last = {}, (0.,) * len(AHEAD), 0., [], 0
  for data in _messages(path):
    with log.Event.from_bytes(data, traversal_limit_in_words=2 ** 63 - 1) as m:
      w = m.which()
      if w not in WANTED:
        continue
      if w == "carState":
        c = m.carState
        now[w] = (c.vEgo, c.aEgo, c.steeringTorqueEps, c.steeringTorque, c.steeringAngleDeg, c.steeringRateDeg, c.steeringPressed,
                  c.leftBlinker, c.rightBlinker, c.brakePressed, c.gasPressed)
      elif w == "carControl":
        now[w] = (m.carControl.actuators.torque, m.carControl.latActive, m.carControl.enabled)
      elif w == "carOutput":
        now[w] = m.carOutput.actuatorsOutput.torque
      elif w == "vehicleParameters":
        roll = m.vehicleParameters.roll
      elif w == "modelV2":
        y, t = m.modelV2.acceleration.y, m.modelV2.acceleration.t
        if len(y) and len(y) == len(t):
          plan = tuple(float(x) for x in np.interp(AHEAD, t, y))
      elif len(now) == 3 and m.logMonoTime - last >= 1e9 / HZ - 4e6:
        last = m.logMonoTime
        v, a, eps, driver, angle, rate, hand, left, right, brake, gas = now["carState"]
        asked, steering, engaged = now["carControl"]
        flags = sum(1 << i for i, on in enumerate((steering, hand, left, right, brake, gas, engaged)) if on)
        rows.append((last / 1e6, v, a, m.controlsState.curvature, m.controlsState.desiredCurvature, now["carOutput"], asked,
                     eps, driver, angle, rate, roll, flags, *plan))
  if not rows:
    return None, 0
  x = np.array(rows, dtype=np.float64)
  # steering at more than a walking pace, with 2 s around it (the network looks back and ahead)
  use = ((x[:, 12].astype(int) & 1) > 0) & (x[:, 1] > .3)
  near = np.convolve(use, np.ones(4 * HZ + 1), "same")[:len(use)] > 0 if len(use) > 4 * HZ + 1 else use
  if use.sum() < 2 * HZ:
    return None, 0
  x = x[near]
  start = x[0, 0]
  x[:, 0] -= start
  out = np.zeros((len(x), len(COLS)), np.int32)
  for i, (_, unit) in enumerate(COLS):
    out[:, i] = np.clip(np.nan_to_num(np.round(x[:, i] / (unit or 1.))), *((0, 2 ** 31 - 1) if unit is None else (-32768, 32767)))
  return out, start


def part(folder):
  return os.path.join(PARTS, os.path.basename(folder.rstrip("/")) + ".v%d.npy" % VERSION)


def one(folder):
  """Worker: a folder's part file, made if it isn't there. -> minutes of steering, or None when the car started."""
  if logarchive.onroad() and "SV_SRC" not in os.environ:
    return None
  p = part(folder)
  try:
    if not os.path.exists(p):
      rows, start = read(rlog(folder))
      a = np.zeros((1, len(COLS)), np.int32) if rows is None else rows
      head = np.zeros((1, len(COLS)), np.int32)
      head[0, :2] = divmod(int(start), 2 ** 30)
      with open(p + ".tmp", "wb") as f:
        np.save(f, np.concatenate([head, a]) if rows is not None else head)
      os.replace(p + ".tmp", p)
    return (len(np.load(p, mmap_mode="r")) - 1) / HZ / 60
  except Exception as e:
    print("  skipped", os.path.basename(folder), str(e)[:80])
    return 0.


def folders(root):
  """Finished minutes, newest first (the newest minute may still be written)."""
  found = [(os.path.getmtime(rlog(d)), d) for d in glob.glob(root + "/*--*") if rlog(d)]
  return [d for t, d in sorted(found, reverse=True) if time.time() - t > 90]


def go(name, todo, have, need):
  start, n = time.monotonic(), 0
  with multiprocessing.Pool(min(4, os.cpu_count() or 1), maxtasksperchild=50) as pool:
    for minutes in pool.imap(one, todo):
      n += 1
      if minutes is None:
        pool.terminate()
        print("the car is on: stopped. Run it again when parked, it goes on from here.")
        return have, False
      have += minutes
      if n % 20 == 0 or n == len(todo):
        print("%s: %d of %d minutes read, %.1f hours of steering so far, %.0f min left at most" % (
          name, n, len(todo), have / 60, (time.monotonic() - start) / n * (len(todo) - n) / 60), flush=True)
      if have >= need:
        pool.terminate()
        break
  return have, True


def merge(names):
  """The parts -> one file under MAX_MB, the newest first until it is full."""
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
    # the drives as numbers: which minutes belong together is all that is needed
    drives = {k: i for i, k in enumerate(sorted({k.rsplit("--", 1)[0] for k in keys}))}
    with open(OUT + ".tmp", "wb") as f:
      np.savez_compressed(f, version=VERSION, hz=HZ, names=[c for c, _ in COLS], units=[u or 1. for _, u in COLS], flags=FLAGS,
                          ms=x[:, 0], data=x[:, 1:].astype(np.int16),
                          lengths=[len(r) for r in rows], drive=[drives[k.rsplit("--", 1)[0]] for k in keys],
                          minute=[int(k.rsplit("--", 1)[1]) for k in keys], start_ms=starts)
    size = os.path.getsize(OUT + ".tmp") / 1e6
    if size <= MAX_MB:
      os.replace(OUT + ".tmp", OUT)
      return size, len(x) / HZ / 3600
    names = names[:int(len(names) * MAX_MB / size * .97)]
  return 0, 0.


def main():
  need = float(sys.argv[1]) * 60 if len(sys.argv) > 1 else 12 * 60.
  os.nice(19)
  subprocess.run(["ionice", "-c3", "-p", str(os.getpid())], check=False, capture_output=True)
  if logarchive.onroad() and "SV_SRC" not in os.environ:
    sys.exit("park and turn the car off first (or Force Offroad)")
  os.makedirs(PARTS, exist_ok=True)
  own = folders(SRC)
  print("on the comma: %d minutes of drives" % len(own))
  have, going = go("comma", own, 0., need)
  order = [os.path.basename(part(d)) for d in own]
  locked = mounted = False
  if going and have < need and "SV_SRC" not in os.environ:
    try:
      dev = logarchive.stick()
      if not dev:
        print("the stick isn't there (the USB hub is off a few minutes after the car): going on with the comma's own drives")
      else:
        for _ in range(60):                        # never beside a copy
          try:
            fd = os.open(logarchive.LOCK, os.O_CREAT | os.O_EXCL | os.O_WRONLY)
            os.write(fd, str(os.getpid()).encode())
            os.close(fd)
            locked = True
            break
          except FileExistsError:
            try:
              alive = os.path.exists("/proc/%d" % int(open(logarchive.LOCK).read()))
            except (OSError, ValueError):
              alive = False
            if alive:
              print("the log copy to the stick is running: waiting...", flush=True)
              time.sleep(10)
            else:
              try:
                os.unlink(logarchive.LOCK)
              except OSError:
                pass
        if locked:
          if not logarchive.mounted(MNT):
            os.makedirs(MNT, exist_ok=True)
            code, text = logarchive.sh("mount -t ext4 -o ro,noatime %s %s" % (dev, MNT))
            mounted = code == 0
            if code:
              print("the stick doesn't mount:", text[-120:])
          done = set(order)
          more = [d for d in folders(MNT) if os.path.basename(part(d)) not in done] if logarchive.mounted(MNT) else []
          print("on the stick: %d more minutes of drives" % len(more))
          if more:
            have, going = go("stick", more, have, need)
            order += [os.path.basename(part(d)) for d in more]
    finally:
      if mounted:
        logarchive.sh("umount %s" % MNT)
      if locked:
        try:
          os.unlink(logarchive.LOCK)
        except OSError:
          pass
  there = set(os.listdir(PARTS))
  size, hours = merge([n for n in order if n in there])
  print("wrote %s: %.1f hours of steering, %.1f MB" % (OUT, hours, size) if size else "no steering found in those drives")


if __name__ == "__main__":
  main()
