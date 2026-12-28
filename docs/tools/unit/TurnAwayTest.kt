package com.starpilot.starview

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 3.1.1 TurnAway: the route turn's blinker only for a turn we are coming to (owner's near miss, Dec 28). The real
 *  TurnSignal at 20 Hz, the route's distance 5 times a second. Needs org.json on the test classpath (TurnLeadTest). */
class TurnAwayTest {
  @After fun back() { TurnAway.on = true }

  /** [dist] metres to the turn over time (s); returns the seconds the blinker was on */
  private fun run(seconds: Double, v: Float, side: String = "left", steer: Float = 0f, dist: (Double) -> Double): List<Double> {
    val t = TurnSignal()
    val on = ArrayList<Double>()
    var now = 1_000_000L
    var time = 0.0
    while (time < seconds) {
      time += 0.05; now += 50
      val at = Math.floor(time * 5) / 5
      val nav = JSONObject().put("maneuverType", "turn").put("maneuverModifier", side).put("maneuverPrimaryText", "Some Drive")
        .put("maneuverDistance", dist(at)).put("updatedAtMonotonic", 100 + at)
      t.update(TurnSignal.In(now, nav, v, 0f, false, false, 20f * 0.44704f, true, Double.NaN, false, false, steer, false))
      if (t.holdSide != 0) on.add(time)
    }
    return on
  }

  /** the route's own distances from 14:49:03 on: 2.8, 4.2, 6.3, 9.3 ... 100 m */
  private fun behind(s: Double) = 2.8 + 0.9 * s + 0.55 * s * s

  @Test fun noBlinkerForATurnFallingBehind() {
    assertEquals(emptyList<Double>(), run(12.0, 4f) { behind(it) })
    TurnAway.on = false
    assertTrue("3.1.0 signalled", run(12.0, 4f) { behind(it) }.isNotEmpty())
  }

  @Test fun theBlinkerGoesWhenWeDriveAwayFromTheTurn() {
    val on = run(20.0, 5f) { if (it < 8) 60 - 5 * it - 0.0 else 20 + 5 * (it - 8) }      // to 20 m before it, then back
    assertTrue(on.first() in 5.0..6.5)                                                   // ~105 ft before, as always
    assertTrue("off at ${on.last()}", on.last() in 9.0..9.8)                              // 6 m back
  }

  @Test fun comingBackToTheTurnSignalsAgain() {
    val on = run(30.0, 5f) { if (it < 12) behind(it) else maxOf(4.0, behind(12.0) - 5 * (it - 12)) }
    assertTrue(on.isNotEmpty() && on.first() > 20)
  }

  @Test fun aWaitAndAWobblingDistanceKeepIt() {
    val on = run(40.0, 0.4f) { if (it < 9) 70 - 5 * it else 25 + (if ((it * 5).toInt() % 2 == 0) 2.5 else 0.0) }
    assertTrue(on.last() > 39.8)
  }

  @Test fun alreadyTurningKeepsIt() {
    val on = run(20.0, 3f, steer = 200f) { if (it < 12) 40 - 3 * it else 4 + 2 * (it - 12) }
    assertTrue(on.last() > 16)
  }
}
