package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import org.json.JSONArray
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * 2.97.0: the torque history panel on a recorded drive (th_<range>.png) and on the driving screen's size
 * (th_screen.png, the panel where a tap on the wheel puts it). HIST=a json list of
 * [wall s, latActive, sent, asked, angle, vEgo, desiredCurvature, plan curvature or null, curvature] every 0.1 s
 * (docs/tools/steer or the turn tools' hist_export.py; it holds no position). PIN=wall s of the moment read. PIC_OUT=dir.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
class TorqueHistoryPicTest {
  private val out = System.getProperty("picOut") ?: "/tmp"
  private fun save(b: Bitmap, name: String) = FileOutputStream(File(out, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

  private fun load(): TorqueLog {
    val log = TorqueLog()
    val a = JSONArray(File(System.getProperty("hist")!!).readText())
    for (i in 0 until a.length()) {
      val r = a.getJSONArray(i)
      val wall = (r.getDouble(0) * 1000).toLong()
      log.sample(wall, wall, true, r.getInt(1) == 1, r.getDouble(2).toFloat(), r.getDouble(3).toFloat(), r.getDouble(4).toFloat(),
        r.getDouble(5).toFloat(), r.getDouble(6).toFloat(), if (r.isNull(7)) Float.NaN else r.getDouble(7).toFloat(),
        r.getDouble(8).toFloat(), 2250)
    }
    return log
  }

  @Test fun panel() {
    val ctx = RuntimeEnvironment.getApplication()
    val dp = ctx.resources.displayMetrics.density
    val log = load()
    val pin = ((System.getProperty("pin") ?: "0").toDouble() * 1000).toLong()
    val w = (920 * dp).toInt(); val h = (780 * dp).toInt()
    for ((r, name) in listOf(0 to "1min", 1 to "5min", 2 to "drive")) {
      val v = TorqueHistoryView(ctx, log)
      v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
      v.layout(0, 0, w, h)
      v.pin(pin, r)
      val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
      v.draw(Canvas(b))
      save(b, "th_$name.png")
      if (r == 1) {
        // on the driving screen: a dark stand-in for the road view, the panel at the left, the wheel at the right
        val sw = (1472 * dp).toInt(); val sh = (920 * dp).toInt()
        val s = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        val c = Canvas(s)
        c.drawColor(Color.rgb(13, 16, 20))
        c.drawBitmap(b, 28 * dp, (sh - h) / 2f, null)
        val px = 230 * dp
        TorqueWheelPaint().draw(c, px, sw - 200 * dp, sh / 2f, TorqueWheelLook(1430f, 1430f, 1600f, 2250, 30f, null, true))
        save(s, "th_screen.png")
      }
    }
  }
}
