package com.starpilot.starview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.92.0: the comma's new status border (EdgeMath = upstream's starpilot/ui/status_edge.py). Copy to app/app/src/test. */
class StatusEdgeTest {
  private val w = 2560f
  private val h = 1600f
  private val disengaged = EdgeMath.rgb(18, 40, 57)
  private val engaged = EdgeMath.rgb(22, 127, 64)
  private val tabletOverride = EdgeMath.rgb(137, 146, 141)

  private fun ch(c: Int, s: Int) = (c shr s) and 0xFF

  @Test fun rampRunsFromTheFirstStopToTheLast() {
    val r = EdgeMath.ramp(engaged)
    assertEquals(512, r.size)
    assertEquals(EdgeMath.rgb(0x0A, 0x3F, 0x25), r[0])        // the dark stop
    assertEquals(EdgeMath.rgb(0xD7, 0xFF, 0x60), r[511])      // the bright one
    val mid = r[511 * 2 / 3]
    assertTrue(ch(mid, 8) > 0x86 && ch(mid, 8) < 0xFF)        // between the 3rd stops, Oklab-smooth
  }

  @Test fun theRestingGradientIsLightTopLeftDarkBottomRight() {
    val d = EdgeMath.diagonal(w, h)
    assertEquals(0.74f * 0.5f, d[0], 1e-3f)                     // sample 0: the top's middle
    val topLeft = d.indices.minByOrNull { d[it] }!!
    val bottomRight = d.indices.maxByOrNull { d[it] }!!
    assertEquals(0f, d[topLeft], 1e-2f)
    assertEquals(1f, d[bottomRight], 1e-2f)
  }

  @Test fun theFirstStatusIsShownAtOnceThenEngagingSweeps() {
    val e = EdgeMath.Edge()
    assertEquals(0.0, e.frame(w, h, disengaged, false, false, "", 0.0), 0.0)
    assertTrue(e.sweep.pixels.all { it == disengaged })        // dark blue has no stops: plain
    assertFalse(e.animating)
    e.frame(w, h, engaged, false, true, "", 1.0)
    assertEquals(1.0, e.sweep.started!!, 0.0)                  // the Slingshot starts
    assertTrue(e.animating)
    e.frame(w, h, engaged, false, true, "", 1.5)
    val half = e.sweep.pixels.copyOf()
    assertTrue(half.any { it == disengaged } && half.any { it != disengaged })   // part painted, part still old
    e.frame(w, h, engaged, false, true, "", 1.0 + 3 * EdgeMath.LAP + 0.1)
    assertEquals(null, e.sweep.started)                         // done after three laps
    val r = EdgeMath.ramp(engaged)
    assertTrue(e.sweep.pixels.all { it in r })                   // and every sample is on the green gradient
  }

  @Test fun fivePulsesForACurveSlowdownAndTheBorderTurnsOrange() {
    val e = EdgeMath.Edge()
    e.frame(w, h, engaged, false, true, "", 0.0)
    var peaks = 0
    var last = 0.0
    var rising = false
    var t = 10.0
    while (t < 16.0) {
      val p = e.frame(w, h, engaged, false, true, "curve", t)
      assertTrue(p >= 0.0)
      if (p > last) rising = true else if (rising && p < last) { peaks++; rising = false }
      last = p
      t += 0.01
    }
    assertEquals(5, peaks)
    assertEquals(EdgeMath.EXPERIMENTAL, e.sweep.role)            // End to End orange while it lasts
  }

  @Test fun boostPulsesGreenForAsLongAsItPushes() {
    val e = EdgeMath.Edge()
    e.frame(w, h, engaged, false, true, "", 0.0)
    var negative = 0
    var t = 5.0
    while (t < 15.0) { if (e.frame(w, h, engaged, false, true, "boost", t) < 0) negative++; t += 0.05 }
    assertTrue(negative > 100)                                    // still pulsing 10 s on
    assertEquals(0.0, e.frame(w, h, engaged, false, true, "", 15.1), 0.0)
    assertEquals(0.0, e.frame(w, h, engaged, false, false, "boost", 15.2), 0.0)   // only while openpilot drives the pedals
  }

  @Test fun alertsStopThePulsesAndShowThePlainColor() {
    val e = EdgeMath.Edge()
    e.frame(w, h, engaged, false, true, "", 0.0)
    assertEquals(0.0, e.frame(w, h, engaged, true, true, "curve", 1.25), 0.0)
    assertTrue(e.sweep.pixels.all { it == engaged })
  }

  @Test fun theTabletsOverrideGreyIsUpstreamsOverride() {
    assertEquals(EdgeMath.OVERRIDE, EdgeMath.roleOf(tabletOverride))
    assertNotEquals(EdgeMath.OVERRIDE, EdgeMath.roleOf(engaged))
    val e = EdgeMath.Edge()
    e.frame(w, h, tabletOverride, false, true, "", 0.0)
    assertTrue(e.sweep.pixels.all { it == EdgeMath.OVERRIDE })    // plain grey, no sweep
  }

  @Test fun backToChillAfterTwoSecondsWithOneLap() {
    val e = EdgeMath.Edge()
    e.frame(w, h, EdgeMath.EXPERIMENTAL, false, true, "", 0.0)
    e.frame(w, h, EdgeMath.EXPERIMENTAL, false, true, "", 5.0)
    e.frame(w, h, engaged, false, true, "", 6.0)
    assertEquals(EdgeMath.EXPERIMENTAL, e.sweep.role)             // holds orange for 2 s
    e.frame(w, h, engaged, false, true, "", 8.1)
    assertEquals(engaged, e.sweep.role)
    assertTrue(e.sweep.single)                                    // one lap back
  }
}
