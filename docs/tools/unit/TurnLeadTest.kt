package com.starpilot.starview

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.98.1 TurnLead: the route turn's blinker comes on about 105 ft before the turn at every speed (2.84.1: up to 12 s
 * plus 15 m before it - ~360 ft at 20 mph). Drives the real TurnSignal toward a right turn at 20 Hz and notes how far
 * from the turn it starts signalling.
 *
 * Needs org.json on the test classpath (testImplementation("org.json:json:20240303")) besides junit (docs/tools/README).
 */
class TurnLeadTest {
  private fun signalsAt(mph: Double, crossGap: Double = Double.NaN): Double {
    val t = TurnSignal()
    var now = 1_000_000L
    var time = 0.0
    var s = 0.0
    val turnAt = 450.0
    val v = mph * 0.44704
    while (s < turnAt - 1.0) {
      time += 0.05; now += 50; s += v * 0.05
      val nav = JSONObject().put("maneuverType", "turn").put("maneuverModifier", "right")
        .put("maneuverPrimaryText", "Church Avenue").put("maneuverDistance", turnAt - s).put("updatedAtMonotonic", time)
      t.update(TurnSignal.In(now, nav, v.toFloat(), 0f, false, false, 20f * 0.44704f, true, crossGap, false, false, 0f, false))
      if (t.holdSide != 0) return turnAt - s
    }
    return Double.NaN
  }

  @Test fun about105FeetAtEverySpeed() {
    for (mph in listOf(5.0, 12.0, 20.0, 30.0, 40.0)) {
      val m = signalsAt(mph)
      val ft = m / 0.3048
      assertTrue("$mph mph: signals at $ft ft", ft in 100.0..106.0)
    }
  }

  @Test fun theRule() {
    for (v in listOf(0.0, 4.0, 9.0, 18.0, 30.0)) assertEquals(TurnLead.START_M, TurnLead.start(v, 8.9, true, Double.NaN), 1e-9)
    // a street crossing ours before the turn: wait until past it, never under 2.84.1's 31.5 m floor
    assertEquals(31.5, TurnLead.start(9.0, 8.9, true, 36.5), 1e-9)
    assertEquals(TurnLead.FLOOR_M, TurnLead.start(9.0, 8.9, true, 35.6), 1e-9)
    assertEquals(TurnLead.START_M, TurnLead.start(9.0, 8.9, true, 80.0), 1e-9)
    assertEquals(TurnLead.START_M, TurnLead.start(9.0, 8.9, true, 20.0), 1e-9)   // too close to wait for: as 2.84.1
    assertTrue(TurnLead.FLOOR_M >= TurnSignal.LAW_M)
  }
}
