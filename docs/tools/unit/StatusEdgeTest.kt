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

  @Test fun boostBreathesGreenOnceASecondForAsLongAsItShows() {
    val e = EdgeMath.Edge()
    e.frame(w, h, engaged, false, true, "", 0.0)
    var negative = 0
    var peaks = 0
    var last = 0.0
    var rising = false
    var t = 5.0
    while (t < 15.0 - 1e-9) {
      val p = -e.frame(w, h, engaged, false, true, "boost", t)
      if (p > 0) negative++
      if (p > last) rising = true else if (rising && p < last) { peaks++; rising = false }
      last = p
      t += 0.01
    }
    assertTrue(negative > 900)                                    // still breathing 10 s on
    assertEquals(10, peaks)                                       // one breath a second
    assertEquals(0.48, -e.frame(w, h, engaged, false, true, "boost", 15.5), 1e-6)   // the top of a breath
  }

  @Test fun whenBoostEndsTheBreathFinishesUnlessItIsntAllowed() {
    val e = EdgeMath.Edge()
    e.frame(w, h, engaged, false, true, "", 0.0)
    e.frame(w, h, engaged, false, true, "boost", 5.0)
    e.frame(w, h, engaged, false, true, "boost", 7.3)
    assertTrue(e.frame(w, h, engaged, false, true, "", 7.5) < 0)  // the breath under way (7 - 8 s) goes on
    assertTrue(e.frame(w, h, engaged, false, true, "", 7.9) < 0)
    assertEquals(0.0, e.frame(w, h, engaged, false, true, "", 8.0), 0.0)
    assertFalse(e.animating)
    val f = EdgeMath.Edge()
    f.frame(w, h, engaged, false, true, "", 0.0)
    f.frame(w, h, engaged, false, true, "boost", 5.0)
    f.frame(w, h, engaged, false, true, "boost", 7.3)
    assertEquals(0.0, f.frame(w, h, engaged, false, true, "off", 7.4), 0.0)       // the driver's foot: at once
    val g = EdgeMath.Edge()
    g.frame(w, h, engaged, false, true, "", 0.0)
    g.frame(w, h, engaged, false, true, "boost", 5.0)
    assertEquals(0.0, g.frame(w, h, engaged, false, false, "boost", 5.4), 0.0)    // only while openpilot drives the pedals
  }

  @Test fun theCommaFourKeepsItGoingThroughNotices() {
    // a comma from Dec 7 says "off" for every alert that stops the border; until one has, every alert stops it
    assertTrue(StatusEdge.alertStops(true, "boost"))
    assertTrue(StatusEdge.alertStops(true, "off"))
    assertFalse(StatusEdge.alertStops(true, "boost"))             // a personality change while Boost shows
    assertFalse(StatusEdge.alertStops(true, ""))
    assertFalse(StatusEdge.alertStops(false, "off"))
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

  @Test fun theFrameIsTheCommaFoursScaledByHeight() {
    // the comma four's road view is 240 pixels high: a 6-pixel stroke at its default 80 %, a 36.53-pixel outer corner
    val (stroke, corner) = StatusEdge.geometry(240f, 80)
    assertEquals(6f, stroke, 1e-4f)
    assertEquals(36.5333f, corner, 1e-3f)
    val (tStroke, tCorner) = StatusEdge.geometry(1840f, 80)     // the tablet: 1840 pixels high
    assertEquals(6f * 1840f / 240f, tStroke, 1e-3f)
    assertEquals(36.5333f * 1840f / 240f, tCorner, 1e-2f)
    assertEquals(7f * 1840f / 240f, StatusEdge.geometry(1840f, 100).first, 1e-3f)   // Galaxy's width at 100 %
    assertEquals(4f * 1840f / 240f, StatusEdge.geometry(1840f, 50).first, 1e-3f)    // round(3.5) = 4, as the comma
  }

  @Test fun theBorderWidthTheCommaSendsOrItsDefault() {
    assertEquals(80, StatusEdge.borderWidth(null))                  // an older comma sends none
    assertEquals(60, StatusEdge.borderWidth(60))
    assertEquals(60, StatusEdge.borderWidth(60.0))                  // JSON numbers may arrive as doubles
    assertEquals(80, StatusEdge.borderWidth(150))
    assertEquals(80, StatusEdge.borderWidth("70"))
  }
}
