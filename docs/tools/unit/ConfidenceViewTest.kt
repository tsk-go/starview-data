package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 2.93.0: the Model confidence widget (ConfidenceView, ConfidencePanel). Copy to app/app/src/test. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
class ConfidenceViewTest {
  private val ctx get() = RuntimeEnvironment.getApplication()

  /** the widget on a root with the overlay it reads the comma's telemetry from */
  private fun screen(info: String?, started: Boolean = true): ConfidenceView {
    val root = FrameLayout(ctx)
    val ov = OverlayView(ctx, null); ov.id = R.id.overlay
    val t = Telemetry()
    if (info != null) t.applyParams(JSONObject("""{"p": {}, "m": {}, "i": $info}"""))
    t.setStarted(started)
    ov.t = t
    root.addView(ov, FrameLayout.LayoutParams(-1, -1))
    val v = ConfidenceView(ctx); v.id = R.id.confidence
    root.addView(v, FrameLayout.LayoutParams(-2, -2))
    root.measure(View.MeasureSpec.makeMeasureSpec(2944, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1840, View.MeasureSpec.EXACTLY))
    root.layout(0, 0, 2944, 1840)
    return v
  }

  private fun pixels(v: View): Pair<Bitmap, IntArray> {
    val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
    v.draw(Canvas(b))
    val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
    return b to px
  }

  private fun lit(v: View) = pixels(v).second.count { Color.alpha(it) > 0 }

  @Test fun theCommasColoursSizeAndMarks() {
    assertEquals(Color.rgb(0, 255, 204) to Color.rgb(0, 255, 38), ConfidenceView.COLOURS["hi"])
    assertEquals(Color.rgb(255, 200, 0) to Color.rgb(255, 115, 0), ConfidenceView.COLOURS["mid"])
    assertEquals(Color.rgb(255, 0, 21) to Color.rgb(255, 0, 89), ConfidenceView.COLOURS["lo"])
    assertEquals(Color.WHITE to Color.rgb(82, 82, 82), ConfidenceView.COLOURS["over"])
    assertEquals(Color.rgb(50, 50, 50) to Color.rgb(13, 13, 13), ConfidenceView.COLOURS["off"])
    assertArrayEquals(floatArrayOf(0.2f, 0.5f), ConfidencePaint.MARKS, 0f)     // confidence.py: over 0.5 green, over 0.2 yellow
    assertEquals(Color.rgb(128, 128, 128), ConfidenceView.mix(Color.BLACK, Color.WHITE, 0.5f))
  }

  @Test fun drawnWhileDrivingOnly() {
    val v = screen("""{"confLv": "hi", "conf": 0.9}""")
    assertEquals(472, v.width); assertEquals(112, v.height)              // 236 x 56 dp at xhdpi
    assertTrue(lit(v) > 30000)
    assertEquals(0, lit(screen("""{"confLv": "", "conf": null}""")))      // no drive
    assertEquals(0, lit(screen("""{"confLv": "hi", "conf": 0.9}""", started = false)))
    assertEquals(0, lit(screen("""{"onroad": true}""")))                  // an older comma: nothing to show
    assertTrue(lit(screen("""{"confLv": "off", "conf": null}""")) > 30000)   // the pill with an empty bar
  }

  @Test fun theBarFillsWithTheValue() {
    val d = 2f
    fun paint(lv: String, v: Float): Float {
      val b = Bitmap.createBitmap((236 * d).toInt(), (56 * d).toInt(), Bitmap.Config.ARGB_8888)
      val (top, bottom) = ConfidenceView.COLOURS.getValue(lv)
      ConfidencePaint(d).draw(Canvas(b), b.width.toFloat(), b.height.toFloat(), lv, v, top, bottom)
      val y = (36 * d).toInt(); var last = -1
      for (x in (22 * d).toInt() until (160 * d).toInt()) {
        val p = b.getPixel(x, y)
        val sat = maxOf(Color.red(p), Color.green(p), Color.blue(p)) - minOf(Color.red(p), Color.green(p), Color.blue(p))
        if (sat > 120) last = x
      }
      return if (last < 0) 0f else (last / d - 22f) / (160f - 22f)
    }
    assertEquals(0.92f, paint("hi", 0.92f), 0.05f)
    assertEquals(0.38f, paint("mid", 0.38f), 0.05f)
    assertEquals(0.12f, paint("lo", 0.12f), 0.05f)
    assertEquals(0f, paint("off", 0f), 0f)                                 // grey: no fill
  }

  @Test fun theEditTabShowsWhatItMeans() {
    val content = LinearLayout(ctx)
    ConfidencePanel.build(content, CarUi(ctx, false), {})
    val kids = (0 until content.childCount).map { content.getChildAt(it) }
    assertTrue(kids.any { it is ConfidencePanel.Swatch })
    assertTrue(kids.filterIsInstance<android.widget.TextView>().any { it.text.contains("green sure, yellow unsure, red very unsure") })
  }

  @Test fun inTheWidgetListBesideTheFollowingDistance() {
    val hud = HudLayout(ctx)
    val it = hud.items.first { it.key == "confidence" }
    assertEquals(R.id.confidence, it.id)
    assertEquals("Model confidence", it.label)
    assertTrue(it.canHide && it.defaultOn)
    assertEquals(236, it.anchor.dx); assertEquals(20, it.anchor.dy)
  }
}
