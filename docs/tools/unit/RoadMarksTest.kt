package com.starpilot.starview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2

/**
 * 2.91.0: what is painted where a street crosses ours (LaneRibbon.paint, from LaneMap's crossings, lights and stop
 * signs). A one-way avenue of three lanes going north, a two-way street crossing it 200 m on; driven to 60 m before it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoadMarksTest {
  private val ky = 110540.0
  private val grid = FloatArray(33) { it * it * 0.1f }
  /** the camera sees the avenue's lines (we drive its middle lane) and its edges */
  private val cam = LaneFit.Cam(Array(4) { grid }, Array(4) { i -> FloatArray(33) { floatArrayOf(-5.4f, -1.8f, 1.8f, 5.4f)[i] } },
    floatArrayOf(0.9f, 0.95f, 0.95f, 0.9f), Array(2) { grid }, arrayOf(FloatArray(33) { -6.3f }, FloatArray(33) { 6.3f }), floatArrayOf(2f, 2f))

  /** one made-up place per test (2.5 km apart: LaneMap keeps what it has read) */
  private inner class Place(val lat0: Double, val lon0: Double) {
    val kx = 111320.0 * Math.cos(Math.toRadians(lat0))
    fun ll(x: Double, y: Double) = """"lat":${lat0 + y / ky},"lon":${lon0 + x / kx}"""
    fun way(id: Long, tags: String, vararg xy: Double): String {
      val pts = (0 until xy.size / 2).joinToString(",") { "{${ll(xy[2 * it], xy[2 * it + 1])}}" }
      return """{"type":"way","id":$id,"tags":{$tags},"geometry":[$pts]}"""
    }
    fun node(id: Long, x: Double, y: Double, tags: String) = """{"type":"node","id":$id,${ll(x, y)},"tags":{$tags}}"""
    /** the avenue (with [turns] as its turn:lanes), the street, and [extra] (nodes): what is drawn 60 m before it */
    fun paint(id: Long, turns: String?, vararg extra: String): List<LaneMap.MPoly> {
      val tg = """"highway":"primary","name":"Avenue $id","oneway":"yes","lanes":"3"""" + (turns?.let { ""","turn:lanes":"$it"""" } ?: "")
      val els = listOf(way(id, tg, 0.0, -300.0, 0.0, 200.0), way(id + 1, tg, 0.0, 200.0, 0.0, 600.0),
        way(id + 2, """"highway":"residential","name":"Street $id","lanes":"2"""", -150.0, 200.0, 0.0, 200.0, 150.0, 200.0)) + extra
      LaneMap.offline = true
      LaneMap.parse("""{"elements":[${els.joinToString(",")}]}""")
      LaneMap.buildNow(lat0, lon0)
      val b = LaneMap.built!!
      // (LaneMap keeps the first build's origin within 40 km: this place's metres are offset from it)
      val o = b.xy(lat0, lon0)
      val ast = LaneAnchor.State(); val rst = LaneRibbon.State()
      var fit: LaneFit.Fit? = null
      var y = -200.0; var t = 0L
      while (y <= 140.0) {
        val x = 0.0                                       // the middle lane (the avenue's middle line is its middle lane's)
        val odo = doubleArrayOf(o[0] + x, o[1] + y, PI / 2, y + 200)
        assertNotNull("placed at $y", LaneAnchor.run(b, LaneFit.Pose(o[0] + x, o[1] + y, 0.0), 0.5, cam, odo, t + 1000, ast, null, null, 0))
        fit = LaneRibbon.update(b, ast, rst, cam, odo, t + 1000) ?: fit
        y += 4.0; t += 250
      }
      // back in this place's metres
      return fit!!.built.ways.first { it.id == 1L }.paint.map { p ->
        LaneMap.MPoly(FloatArray(p.x.size) { (p.x[it] - o[0]).toFloat() }, FloatArray(p.y.size) { (p.y[it] - o[1]).toFloat() }) }
    }
  }

  private class Box(val x0: Double, val x1: Double, val y0: Double, val y1: Double) {
    val w get() = x1 - x0; val h get() = y1 - y0; val cy get() = (y0 + y1) / 2; val cx get() = (x0 + x1) / 2
  }
  private fun box(p: LaneMap.MPoly) = Box(p.x.min().toDouble(), p.x.max().toDouble(), p.y.min().toDouble(), p.y.max().toDouble())

  /** across our road ([w] > 8 m) and thin: stop lines */
  private fun stops(ps: List<LaneMap.MPoly>) = ps.map(::box).filter { it.w > 8 && it.h < 0.6 }
  /** a crosswalk's bars on our road (10 ft deep, 2 ft wide), near (before the street) and far */
  private fun bars(ps: List<LaneMap.MPoly>, near: Boolean) = ps.map(::box).filter { abs(it.h - 3.05) < 0.2 && abs(it.w - 0.6) < 0.1 && (it.cy < 200) == near }
  /** lane arrows' parts (shafts and heads): before the stop line */
  private fun arrows(ps: List<LaneMap.MPoly>): List<Box> {
    val stop = stops(ps).minOfOrNull { it.y0 } ?: 200.0
    return ps.map(::box).filter { it.y1 < stop - 0.5 && it.w < 4 }
  }

  @Test fun lightsWithNoCrossingsMappedGetTheCitysCrosswalksAStopLineAndArrows() {
    val p = Place(40.70, -74.00)
    val ps = p.paint(100, null, p.node(901, 0.0, 200.0, """"highway":"traffic_signals""""))
    val stop = stops(ps)
    assertEquals("one stop line", 1, stop.size)
    // across our three lanes (the avenue's lanes centred on its middle line: -5.4 .. 5.4 m)
    assertEquals(10.5, stop[0].w, 0.4)
    val near = bars(ps, true); val far = bars(ps, false)
    assertTrue("a crosswalk before the street: ${near.size} bars", near.size >= 8)
    assertTrue("and one past it: ${far.size}", far.size >= 8)
    // the stop line 4 ft before the crosswalk, the crosswalk out from the street (its edge 3 m from its middle)
    val walkStart = near.minOf { it.y0 }
    assertEquals(walkStart - 1.2, stop[0].y1, 0.3)
    assertTrue("the crosswalk ends before the street: ${near.maxOf { it.y1 }}", near.maxOf { it.y1 } < 197.0)
    // straight arrows in the three lanes, 20 ft before the stop line
    val ar = arrows(ps)
    val lanes = ar.map { Math.round(it.cx / 3.6) }.toSet()
    assertEquals(setOf(-1L, 0L, 1L), lanes)
    assertTrue(ar.all { it.cy < stop[0].y0 - 3 && it.cy > stop[0].y0 - 9 })
    // crosswalks across the street on both sides (bars along the street: wider than deep)
    val side = ps.map(::box).filter { abs(it.w - 3.05) < 0.25 && abs(it.h - 0.6) < 0.1 }
    assertTrue("across the street left and right: ${side.size}", side.any { it.cx < -5 } && side.any { it.cx > 5 })
  }

  @Test fun crossingsMappedWithLinesAreTwoLinesWhereMapped() {
    val p = Place(40.73, -74.00)
    val ps = p.paint(200, null, p.node(911, 0.0, 200.0, """"highway":"traffic_signals""""),
      p.node(912, 0.0, 193.0, """"highway":"crossing","crossing":"traffic_signals","crossing:markings":"lines""""))
    assertTrue("no bars where the map says lines", bars(ps, true).isEmpty())
    // two lines across the road, kerb to kerb (1 ft wide; the stop line 18 in)
    val lines = ps.map(::box).filter { it.w > 10 && it.h < 0.35 && it.y1 < 199 }
    assertEquals("two lines: ${ps.map(::box).map { "%.1f x %.2f at %.1f".format(it.w, it.h, it.cy) }}", 2, lines.size)
    assertEquals(1, stops(ps).filter { it.h > 0.4 }.size)
    // only where mapped: no crosswalk past the street (crossings mapped there, none on that side)
    assertTrue(bars(ps, false).isEmpty())
  }

  @Test fun aStopSignOnOurWayGetsAStopLineButNoCrosswalkUnlessMapped() {
    val p = Place(40.76, -74.00)
    val ps = p.paint(300, null, p.node(921, 0.0, 190.0, """"highway":"stop""""))
    assertEquals(1, stops(ps).size)
    assertTrue(bars(ps, true).isEmpty() && bars(ps, false).isEmpty())
  }

  @Test fun noLightNoSignNothingPainted() {
    val p = Place(40.79, -74.00)
    assertTrue(p.paint(400, null).isEmpty())
    // an unmarked crossing is not painted either
    val q = Place(40.82, -74.00)
    assertTrue(q.paint(500, null, q.node(931, 0.0, 193.0, """"highway":"crossing","crossing":"unmarked"""")).isEmpty())
  }

  @Test fun theMapsTurnLanesGiveTheArrows() {
    val p = Place(40.85, -74.00)
    val ps = p.paint(600, "left|through|through;right", p.node(941, 0.0, 200.0, """"highway":"traffic_signals""""))
    val ar = arrows(ps)
    // the left lane's arrow points left (its head reaches well left of its lane), the right lane's right as well
    assertTrue("a left turn arrow: ${ar.map { "%.1f..%.1f".format(it.x0, it.x1) }}", ar.any { it.x0 < -3.6 - 1.2 })
    assertTrue("a right turn arrow", ar.any { it.x1 > 3.6 + 1.2 })
    // and no straight head in the left lane (its only part reaching ahead is its shaft)
    assertTrue(ar.none { it.cx < -2.5 && it.x0 > -4.3 && it.x1 < -2.9 && it.w > 0.9 })
    // turn lanes: arrows once more 100 ft back
    assertTrue("a second set: ${ar.map { it.cy.toInt() }.toSet()}", ar.map { it.cy }.let { ys -> ys.max() - ys.min() > 25 })
  }

  @Test fun paintFromTags() {
    assertEquals(LaneMap.P_NONE, LaneMap.paintOf(mapOf("crossing" to "unmarked")))
    assertEquals(LaneMap.P_NONE, LaneMap.paintOf(mapOf("crossing:markings" to "no")))
    assertEquals(LaneMap.P_LINES, LaneMap.paintOf(mapOf("crossing:markings" to "lines")))
    assertEquals(LaneMap.P_BARS, LaneMap.paintOf(mapOf("crossing:markings" to "ladder")))
    assertEquals(LaneMap.P_BARS, LaneMap.paintOf(mapOf("crossing" to "traffic_signals")))
    assertEquals(LaneMap.P_BARS, LaneMap.paintOf(mapOf("crossing" to "marked")))
    assertEquals(LaneMap.P_BARS, LaneMap.paintOf(emptyMap()))
  }
}
