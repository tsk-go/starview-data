package com.starpilot.starview

/**
 * 2.91.1: the red banner when the comma's recording encoder stops (starviewd's encStall, seconds). Since the comma's
 * patch 85 starviewd restarts the encoder by itself at the first moment openpilot isn't steering, and says what it is
 * doing in encFix ("waiting" / "restarting" / "failed"); an older comma sends none and the banner keeps its old text.
 * Called from uiTick (2.84.1's code, one smali patch: patches.py).
 */
object EncoderBanner {
  @JvmStatic
  fun text(t: Telemetry, stall: Int, old: String): String = when (t.info["encFix"] as? String) {
    "waiting" -> "Comma video encoder stopped $stall s ago: no drive recording, no camera video.\n" +
      "It restarts by itself once openpilot isn't steering (disengage, or shift to Park)."
    "restarting" -> "Comma video encoder stopped $stall s ago: restarting it now…"
    "failed" -> "Comma video encoder stopped $stall s ago and a restart didn't bring it back.\nReboot the comma when parked."
    else -> old
  }
}
