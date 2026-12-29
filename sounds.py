#!/usr/bin/env python3
"""Makes the module's sounds: plain tones, nothing recorded. 48 kHz mono 16-bit, quiet on purpose."""
import math
from pathlib import Path
import struct
import wave

RATE = 48000
OUT = Path(__file__).parent / "modules/deja-vu/files/extension"
# note (Hz), start, length, loudness, end (Hz, for a slide)
TUNES = {
  "near": [(110, 0, .16, 1., 104), (110, .24, .30, 1., 98)],                                            # dun, dunnn
  "hit": [(392, 0, .07, .8, 392), (587, .07, .16, .9, 600)],                                            # ba-ding
  "beaten": [(330, 0, .11, .8, 330), (415, .12, .11, .8, 415), (494, .24, .11, .8, 494), (415, .36, .11, .7, 415), (659, .48, .55, 1., 659), (494, .48, .55, .5, 494)],
  "save": [(523, 0, .14, .7, 523), (440, .15, .30, .7, 440), (659, .15, .30, .5, 659)],                 # warm, two notes
  "back": [(311, 0, .16, .8, 300), (294, .18, .16, .8, 283), (277, .36, .42, .9, 233)],                 # uh, oh, ohhh
  "new": [(220, 0, .10, .7, 262), (330, .14, .20, .8, 440)],                                            # hm?
}


def tone(t, length, start, end):
  f = start + (end - start) * t / length
  p = 2 * math.pi * (start * t + (end - start) * t * t / (2 * length))
  shape = math.sin(p) + .35 * math.sin(2 * p) + .18 * math.sin(3 * p) + (.10 * math.sin(5 * p) if f < 200 else 0)
  return shape * min(1., t / .006) * min(1., (length - t) / .05) * math.exp(-1.6 * t / length)


for name, notes in TUNES.items():
  total = int((max(s + d for _, s, d, _, _ in notes) + .04) * RATE)
  mix = [0.] * total
  for f, s, d, a, e in notes:
    for i in range(int(d * RATE)):
      mix[int(s * RATE) + i] += a * tone(i / RATE, d, f, e)
  peak = max(map(abs, mix))
  with wave.open(str(OUT / f"{name}.wav"), "wb") as w:
    w.setparams((1, 2, RATE, 0, "NONE", ""))
    w.writeframes(b"".join(struct.pack("<h", int(v / peak * 32767 * .28)) for v in mix))
  print(name, round(total / RATE, 2), "s")
