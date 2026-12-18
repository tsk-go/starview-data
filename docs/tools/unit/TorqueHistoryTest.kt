package com.starpilot.starview

import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 2.97.0: the torque history's recorder and totals, the plan's curve, and the End to End switches gone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TorqueHistoryTest {
  private fun feed(log: TorqueLog, fromMs: Long, seconds: Double, sent: Float, steer: Boolean = true, started: Boolean = true) {
    var t = fromMs
    while (t < fromMs + seconds * 1000) {
      log.sample(t, t, started, steer, sent, sent, 0f, 5f, 0f, 0f, 0f, 2250)
      t += 50   // the screen tick
    }
  }

  @Test fun ten_samples_a_second_and_the_drive_totals() {
    val log = TorqueLog()
    feed(log, 1_000_000, 10.0, 800f)          // 10 s at 800
    assertEquals(100.0, log.size.toDouble(), 2.0)
    feed(log, 1_010_000, 2.0, -2250f)         // 2 s at the limit, to the right
    feed(log, 1_012_000, 3.0, 1700f)          // 3 s above stock, left
    feed(log, 1_015_000, 1.0, 600f)
    feed(log, 1_016_000, 1.0, 1600f)          // above stock again (the limit and 1700 were one stretch)
    assertEquals(-2250f, log.peak)
    assertEquals(2.0, log.atLimitS, 0.15)
    assertEquals(6.0, log.aboveStockS, 0.25)
    assertEquals(2, log.aboveStockTimes)
  }

  @Test fun not_steering_is_zero_force_and_a_minute_off_starts_a_new_drive() {
    val log = TorqueLog()
    feed(log, 0, 5.0, 2000f, steer = false)
    assertEquals(0f, log.peak)
    feed(log, 5_000, 30.0, 0f, started = false)  // off 30 s: the same drive
    feed(log, 35_000, 1.0, 1800f)
    assertEquals(1800f, log.peak)
    feed(log, 36_000, 61.0, 0f, started = false) // off a minute: a new drive
    feed(log, 97_000, 1.0, 300f)
    assertEquals(300f, log.peak)
    assertEquals(97_000L, log.driveStart)
    assertTrue(log.size in 9..11)
  }

  @Test fun the_ring_keeps_the_last_ones_in_order() {
    val log = TorqueLog(cap = 50)
    feed(log, 0, 10.0, 100f)
    assertEquals(50, log.size)
    for (i in 1 until log.size) assertTrue(log.wall[log.slot(i)] > log.wall[log.slot(i - 1)])
    assertEquals(log.lastWall(), log.wall[log.slot(log.nearest(Long.MAX_VALUE / 2))])
    assertEquals(0, log.nearest(0))
  }

  @Test fun the_plan_curve_reads_a_turn_as_upstreams_probe_does() {
    // a right turn of radius 10 m from 3 m ahead (y right-positive): the probe 1.3 s ahead at 4 m/s (5.2 m and 8.2 m)
    val xs = FloatArray(33); val ys = FloatArray(33)
    for (i in 0..32) {
      val s = i * 0.5f
      if (s <= 3f) { xs[i] = s; ys[i] = 0f } else {
        val a = (s - 3f) / 10f
        xs[i] = 3f + 10f * kotlin.math.sin(a); ys[i] = 10f * (1 - kotlin.math.cos(a))
      }
    }
    val k = TorqueHistory.planCurve(xs, ys, 4f)
    assertEquals(0.0206825f, k, 1e-6f)        // upstream's _plan_dual_probe on the same path (Python)
    val left = TorqueHistory.planCurve(xs, ys.map { -it }.toFloatArray(), 4f)
    assertEquals(-k, left, 1e-6f)
    assertTrue(TorqueHistory.planCurve(floatArrayOf(0f, 3f, 6f), floatArrayOf(0f, 0f, 0f), 4f).isNaN())   // reaches 6 m only
    assertTrue(TorqueHistory.planCurve(null, null, 4f).isNaN())
  }

  @Test fun the_quick_menu_drops_the_end_to_end_tile_and_the_home_button_hides() {
    val ctx = RuntimeEnvironment.getApplication()
    val tiles = Array<View?>(10) { View(ctx) }
    val kept = EndToEnd.quickTiles(tiles)
    assertEquals(9, kept.size)
    assertTrue(kept[0] === tiles[1] && kept[8] === tiles[9])
    val b = View(ctx); EndToEnd.hide(b)
    assertEquals(View.GONE, b.visibility)
    assertTrue(EndToEnd.modeChooserGone())
  }
}
