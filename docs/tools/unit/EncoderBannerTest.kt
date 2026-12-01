package com.starpilot.starview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.91.1: the stall banner says what the comma's encoder restart (its patch 85) is doing; an older comma: as before. */
class EncoderBannerTest {
  private val old = "Comma video encoder stopped 42 s ago: no drive recording, no camera video.\nReboot the comma when parked."

  private fun text(fix: String?): String {
    val t = Telemetry()
    t.info = if (fix == null) mapOf("encStall" to 42) else mapOf("encStall" to 42, "encFix" to fix)
    return EncoderBanner.text(t, 42, old)
  }

  @Test fun anOlderCommaKeepsTheOldText() {
    assertEquals(old, text(null))
    assertEquals(old, text(""))
    assertEquals(old, text("live_off"))
  }

  @Test fun waitingSaysWhenItRestarts() {
    val s = text("waiting")
    assertTrue(s, s.startsWith("Comma video encoder stopped 42 s ago") && s.contains("isn't steering") && !s.contains("Reboot"))
  }

  @Test fun restartingAndFailed() {
    assertTrue(text("restarting").contains("restarting it now"))
    val f = text("failed")
    assertTrue(f, f.contains("didn't bring it back") && f.contains("Reboot the comma when parked"))
  }
}
