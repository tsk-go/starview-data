package com.starpilot.starview

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min

/**
 * 2.95.3 TurnStop: the route turn's blinker through a stop in the middle of the turn (the owner's Dec 16 bookmark: a
 * right turn, someone crossing, stopped there). Drives the real TurnSignal through a right turn at 20 Hz: the approach,
 * the turn (a 41 ft radius at 9 mph, the wheel at 215 degrees), a stop 60 degrees in, then on round and the wheel back.
 * 2.95.2 (TurnStop.on = false) lets the blinker go half a second into the stop; 2.95.3 keeps it until the wheel comes
 * back after the turn.
 *
 * Needs org.json on the test classpath (testImplementation("org.json:json:20240303")) besides junit (docs/tools/README).
 */
class TurnStopTest {
  @After fun on() { TurnStop.on = true }

  private class Run(val stopS: Double = 10.0, val stopAtDeg: Double = 60.0, val wheelAtStop: Float = -215f,
                    val otherBlinkerAt: Double = -1.0) {
    val t = TurnSignal()
    var now = 1_000_000L
    var s = 0.0                       // m travelled
    var yawSum = 0.0                  // rad turned (right: negative)
    val turnAt = 120.0                // m: the route's turn point
    var endedAt = Double.NaN          // s since the start when the blinker let go
    var heldThroughStop = true
    var time = 0.0

    fun nav(): JSONObject {
      val past = s > turnAt + 5.0
      return JSONObject().put("maneuverType", "turn").put("maneuverModifier", if (past) "left" else "right")
        .put("maneuverPrimaryText", if (past) "I 278" else "Church Avenue")
        .put("maneuverDistance", if (past) 564.0 else turnAt - s).put("updatedAtMonotonic", time)
    }

    fun tick(v: Double, yaw: Double, steer: Float, other: Boolean = false) {
      val dt = 0.05
      time += dt; now += 50
      s += v * dt; yawSum += yaw * dt
      t.update(TurnSignal.In(now, nav(), v.toFloat(), yaw.toFloat(), other, true, 20f * 0.44704f, true,
                             Double.NaN, false, false, steer, false))
      if (endedAt.isNaN() && t.state == TurnSignal.State.DONE) endedAt = time
    }

    /** the whole turn; returns the result text */
    fun drive(): String {
      while (s < turnAt) tick(5.0, 0.0, 0f)                                   // approach at 11 mph
      val k = 0.08                                                           // 1/m: a 41 ft radius
      while (-yawSum < stopAtDeg * PI / 180) tick(4.0, -4.0 * k, -215f)      // turning at 9 mph
      val stop0 = time
      while (time - stop0 < stopS) {                                         // someone crossing
        val other = otherBlinkerAt >= 0 && time - stop0 >= otherBlinkerAt
        tick(0.0, 0.0, wheelAtStop, other)
        if (t.state == TurnSignal.State.DONE) heldThroughStop = false
      }
      var v = if (stopS > 0) 0.0 else 4.0                                  // no stop: on round at 9 mph
      while (-yawSum < 85 * PI / 180) { v = min(4.0, v + 0.1); tick(v, -v * k, -215f) }   // pulling away, still round
      var w = -215.0
      repeat(30) { w = min(0.0, w + 215.0 / 30); tick(v, v * k * w / 215.0, w.toFloat()) }  // the wheel back
      repeat(100) { tick(5.0, 0.0, 0f) }
      return t.result
    }
  }

  @Test fun theStopInTheMiddleOfTheTurnNoLongerEndsIt() {
    TurnStop.on = false
    val old = Run().also { it.drive() }
    assertTrue("2.95.2 let go in the stop", !old.heldThroughStop)
    assertEquals("turned onto Church Avenue", old.t.result)
    TurnStop.on = true
    val now = Run()
    assertEquals("turned onto Church Avenue", now.drive())
    assertTrue("held through the stop", now.heldThroughStop)
    assertTrue("ended after the stop, as the wheel came back: ${now.endedAt}", now.endedAt > old.endedAt + 10.0)
    assertTrue(TurnStop.state(now.t)!!.vetoes > 0)
  }

  @Test fun aTurnWithoutAStopEndsAsBefore() {
    TurnStop.on = false
    val old = Run(stopS = 0.0).also { it.drive() }
    TurnStop.on = true
    val now = Run(stopS = 0.0).also { it.drive() }
    assertEquals(old.t.result, now.t.result)
    assertEquals(old.endedAt, now.endedAt, 1e-9)
  }

  @Test fun theWheelAlreadyStraightEndsItAsBefore() {
    val r = Run(wheelAtStop = -20f)                  // stopped with the wheel back (a queue just round the corner)
    r.drive()
    assertTrue(!r.heldThroughStop)
  }

  @Test fun theOtherBlinkerStillEndsIt() {
    val r = Run(otherBlinkerAt = 3.0)
    r.drive()
    assertTrue(!r.heldThroughStop)
  }

  @Test fun threeMinutesAtMost() {
    val r = Run(stopS = 200.0)
    r.drive()
    assertTrue(!r.heldThroughStop)
    assertTrue(abs(r.endedAt) > 180.0)
  }
}
