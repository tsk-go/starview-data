package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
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

  private fun lit(v: View): Int {
    val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
    v.draw(Canvas(b))
    val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
    return px.count { Color.alpha(it) > 0 }
  }

  @Test fun theCommasColoursAndSizes() {
    assertEquals(Color.rgb(0, 255, 204) to Color.rgb(0, 255, 38), ConfidenceView.COLOURS["hi"])
    assertEquals(Color.rgb(255, 200, 0) to Color.rgb(255, 115, 0), ConfidenceView.COLOURS["mid"])
    assertEquals(Color.rgb(255, 0, 21) to Color.rgb(255, 0, 89), ConfidenceView.COLOURS["lo"])
    assertEquals(Color.WHITE to Color.rgb(82, 82, 82), ConfidenceView.COLOURS["over"])
    assertEquals(Color.rgb(50, 50, 50) to Color.rgb(13, 13, 13), ConfidenceView.COLOURS["off"])
    assertEquals(96 to 96, ConfidenceStyle.size(ConfidenceStyle.RING))
    assertEquals(96 to 112, ConfidenceStyle.size(ConfidenceStyle.CARD))
    assertEquals(40 to 240, ConfidenceStyle.size(ConfidenceStyle.METER))
    assertEquals(Color.rgb(128, 128, 128), ConfidenceView.mix(Color.BLACK, Color.WHITE, 0.5f))
  }

  @Test fun drawnWhileDrivingOnlyAndSizedByItsLook() {
    ConfidenceStyle.set(ctx, ConfidenceStyle.RING)
    val v = screen("""{"confLv": "hi", "conf": 0.9}""")
    assertEquals(192, v.width); assertEquals(192, v.height)              // 96 dp at xhdpi
    assertTrue(lit(v) > 20000)
    assertEquals(0, lit(screen("""{"confLv": "", "conf": null}""")))      // no drive
    assertEquals(0, lit(screen("""{"confLv": "hi", "conf": 0.9}""", started = false)))
    assertEquals(0, lit(screen("""{"onroad": true}""")))                  // an older comma: nothing to show
    assertTrue(lit(screen("""{"confLv": "off", "conf": null}""")) > 20000)   // grey: openpilot not steering
    ConfidenceStyle.set(ctx, ConfidenceStyle.METER)
    val m = screen("""{"confLv": "lo", "conf": 0.1}""")
    assertEquals(80, m.width); assertEquals(480, m.height)
    ConfidenceStyle.set(ctx, ConfidenceStyle.RING)
  }

  @Test fun theEditTabPicksTheLookAndKeepsIt() {
    ConfidenceStyle.set(ctx, ConfidenceStyle.RING)
    val content = LinearLayout(ctx)
    var refreshed = 0
    ConfidencePanel.build(content, CarUi(ctx, false), { refreshed++ })
    val chips = (0 until content.childCount).map { content.getChildAt(it) }.filterIsInstance<LinearLayout>().first()
    val labels = (0 until chips.childCount).map { (chips.getChildAt(it) as TextView).text.toString() }
    assertEquals(listOf("✓ Ring", "Card", "Meter"), labels)
    val before = ConfidenceStyle.version
    chips.getChildAt(1).performClick()
    assertEquals(ConfidenceStyle.CARD, ConfidenceStyle.style)
    assertEquals(before + 1, ConfidenceStyle.version)
    assertEquals(1, refreshed)
    assertEquals("card", ctx.getSharedPreferences("starview_confidence", 0).getString("style", null))
    ConfidenceStyle.set(ctx, "bogus")
    assertEquals(ConfidenceStyle.CARD, ConfidenceStyle.style)
    ConfidenceStyle.set(ctx, ConfidenceStyle.RING)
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
