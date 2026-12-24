package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.time.Duration

/**
 * Galaxy's Dec 23 advanced mark on the tablet (AdvIcon): the sliders icon large at six moments of its 5.6 s drift
 * (adv_phases.png), the same in the Simple / Advanced switch's plain colour, and the switch itself in both modes
 * (adv_chip.png). The rows themselves: GalaxyCardsPicTest's Lane Changes pictures (Lane Change Speed and Minimum
 * lane-change speed are advanced).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
class AdvIconPicTest {
  private val out = System.getProperty("picOut") ?: "/tmp"

  private fun save(b: Bitmap, name: String) = FileOutputStream(File(out, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

  @Test fun phases() {
    val size = 160; val gap = 40
    val b = Bitmap.createBitmap(7 * (size + gap) + gap, size + 2 * gap + 40, Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    c.drawColor(CarUi.Companion.getBG())
    val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.GRAY; textSize = 22f }
    val icon = AdvIcon(size)
    icon.setBounds(0, 0, size, size)
    val samples = mutableListOf<Int>()
    for (i in 0 until 6) {
      c.save(); c.translate((gap + i * (size + gap)).toFloat(), gap.toFloat()); icon.draw(c); c.restore()
      c.drawText("%.1f s".format(i * 0.933), (gap + i * (size + gap)).toFloat(), (size + gap + 32).toFloat(), label)
      samples += b.getPixel(gap + i * (size + gap) + (2.5 * size / 16).toInt(), gap + (3.5 * size / 16).toInt())
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(933))
    }
    val solid = AdvIcon(size, Color.parseColor("#cbb3ff"))
    solid.setBounds(0, 0, size, size)
    c.save(); c.translate((gap + 6 * (size + gap)).toFloat(), gap.toFloat()); solid.draw(c); c.restore()
    c.drawText("switch", (gap + 6 * (size + gap)).toFloat(), (size + gap + 32).toFloat(), label)
    save(b, "adv_phases.png")
    assertTrue("the band drifts", samples.toSet().size > 1)
    assertNotEquals(CarUi.Companion.getBG(), samples[0])
  }

  @Test fun chip() {
    val ctx = RuntimeEnvironment.getApplication()
    val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(CarUi.Companion.getBG()) }
    try {
      for (m in listOf("advanced", "simple")) {
        GalaxyMirror.mode = m
        GalaxyMirror.modeBar(col, "lane_change", null) { }
      }
    } finally {
      GalaxyMirror.mode = null   // the other picture tests draw every row
    }
    val w = 1100
    col.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
    col.layout(0, 0, w, col.measuredHeight)
    val b = Bitmap.createBitmap(w, col.measuredHeight, Bitmap.Config.ARGB_8888)
    col.draw(Canvas(b))
    save(b, "adv_chip.png")
  }
}
