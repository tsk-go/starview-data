package com.starpilot.starview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 3.1.0 TakeoverMark.Logic: which moments get a bookmark by themselves. Made-up drives at 20 samples a second, and with
 * -DtakeLogs=DIR the owner's logged ones (never in git: one text file per drive, a sample a line "ms lat pressed torque
 * angle speed left right laneChanging"), where it prints what it finds.
 * Needs org.json on the test classpath, as TurnStopTest.
 */
class TakeoverMarkTest {
  private class Drive {
    val l = TakeoverMark.Logic()
    var ms = 1_000_000L
    val starts = mutableListOf<Long>()
    val ends = mutableListOf<TakeoverMark.Steer>()
    var lat = true; var v = 6f; var left = false; var right = false; var changing = false; var angle = 0f; var on = true

    fun run(s: Double, torque: Float = 0f): Drive {
      repeat((s * 20).toInt()) {
        ms += 50
        if (torque != 0f) angle += torque / 100f
        when (l.feed(TakeoverMark.In(ms, on, lat, torque != 0f, torque, angle, v, left, right, changing))) {
          TakeoverMark.Event.START -> starts += ms
          TakeoverMark.Event.END -> ends += l.done!!
          null -> {}
        }
      }
      return this
    }
  }

  @Test fun takingTheWheelIsOne() {
    val d = Drive().run(5.0)
    val t0 = d.ms
    d.run(3.0, 250f)
    assertEquals(1, d.starts.size)
    assertTrue("saved as he takes it", d.starts[0] - t0 in 500..600)
    assertTrue("not over while he may take it again", d.ends.isEmpty())
    d.run(6.0)
    assertEquals(1, d.ends.size)
    assertEquals("left", d.ends[0].side)
    assertEquals(3.0, d.ends[0].secs, 0.1)
    assertEquals(250f, d.ends[0].maxTorque)
    assertEquals("You steered left for 3 s at 13 mph", d.ends[0].text(false))
    assertEquals("You steered left for 3 s at 22 km/h", d.ends[0].text(true))
    assertTrue(d.ends[0].json().getDouble("angle_after") > 100)
  }

  @Test fun lettingGoForAMomentIsTheSameOne() {
    val d = Drive().run(2.0).run(1.0, -200f).run(3.0).run(2.0, -200f).run(4.0).run(1.0, -200f).run(6.0)
    assertEquals(1, d.starts.size)
    assertEquals(1, d.ends.size)
    assertEquals("right", d.ends[0].side)
    d.run(1.0, 150f).run(6.0)
    assertEquals(2, d.starts.size)
  }

  @Test fun bothWaysHasNoSide() {
    val d = Drive().run(2.0).run(2.0, 200f).run(2.0, -200f).run(6.0)
    assertEquals("", d.ends[0].side)
    assertEquals("You steered for 4 s at 13 mph", d.ends[0].text(false))
  }

  @Test fun aTouchIsNot() {
    val d = Drive().run(2.0)
    repeat(10) { d.run(0.3, 180f).run(1.0) }
    assertTrue(d.starts.isEmpty() && d.ends.isEmpty())
  }

  @Test fun drivingHimselfIsNot() {
    val d = Drive().apply { lat = false }.run(5.0).run(4.0, 200f).run(8.0)
    assertTrue(d.starts.isEmpty())
    val parked = Drive().apply { v = 0.2f }.run(5.0).run(4.0, 200f).run(8.0)
    assertTrue(parked.starts.isEmpty())
    val off = Drive().apply { on = false }.run(5.0).run(4.0, 200f)
    assertTrue(off.starts.isEmpty())
  }

  @Test fun takingOverAndSwitchingOpenpilotOffIsOne() {
    val d = Drive().run(3.0).run(1.0, 220f)
    d.lat = false
    d.run(20.0, 220f)
    assertEquals(1, d.starts.size)
    assertEquals(1, d.ends.size)
    assertTrue("over once openpilot is off", d.ends[0].secs < 5)
  }

  @Test fun theCarGoingOffEndsIt() {
    val d = Drive().run(3.0).run(1.0, 220f)
    d.on = false
    d.run(1.0)
    assertEquals(1, d.ends.size)
  }

  @Test fun theNudgeOfALaneChangeIsNot() {
    val d = Drive().apply { v = 20f; left = true }.run(2.0).run(0.7, 180f)
    d.changing = true
    d.run(1.5, 180f).run(4.0)
    d.changing = false; d.left = false
    d.run(6.0)
    assertTrue(d.starts.isEmpty())
    // but fighting the lane change under way is
    d.right = true
    d.run(1.0)
    d.changing = true
    d.run(1.0).run(1.0, 250f)
    assertEquals(1, d.starts.size)
  }

  @Test fun aTurnWithTheBlinkerOnIsOne() {
    val slow = Drive().apply { v = 5f; right = true }.run(2.0).run(3.0, -300f)       // below lane-change speed: at once
    assertEquals(1, slow.starts.size)
    val fast = Drive().apply { v = 12f; right = true }.run(2.0)
    val t0 = fast.ms
    fast.run(4.0, -300f)                                                           // no lane change started: a little later
    assertEquals(1, fast.starts.size)
    assertTrue(fast.starts[0] - t0 in 1500..1600)
    val away = Drive().apply { v = 12f; right = true }.run(2.0)
    val t1 = away.ms
    away.run(2.0, 300f)                                                            // away from the blinker: at once
    assertTrue(away.starts[0] - t1 in 500..600)
  }

  @Test fun switchedOffInTheMiddleStartsOver() {
    val d = Drive().run(2.0).run(1.0, 200f)
    d.l.reset()
    assertNull(d.l.steer)
    d.run(6.0)
    assertTrue(d.ends.isEmpty())
  }

  @Test fun theLoggedDrives() {
    val dir = System.getProperty("takeLogs") ?: return
    for (f in File(dir).listFiles()!!.sorted()) {
      val l = TakeoverMark.Logic(); val out = mutableListOf<String>(); var n = 0
      for (s in f.readLines()) {
        val x = s.split(' ')
        when (l.feed(TakeoverMark.In(x[0].toLong(), true, x[1] == "1", x[2] == "1", x[3].toFloat(), x[4].toFloat(), x[5].toFloat(), x[6] == "1", x[7] == "1", x[8] == "1"))) {
          TakeoverMark.Event.START -> n++
          TakeoverMark.Event.END -> out += l.done!!.text(false)
          null -> {}
        }
      }
      println("LOG ${f.name}: $n  " + out.joinToString("; "))
    }
  }
}
