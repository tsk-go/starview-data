package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 2.94.0: the Wipers widget (WipersView, WipersStatus, WipersPaint, WipersPanel). Copy to app/app/src/test. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
class WipersViewTest {
  private val ctx get() = RuntimeEnvironment.getApplication()

  private fun screen(info: String?, started: Boolean = true): WipersView {
    val root = FrameLayout(ctx)
    val ov = OverlayView(ctx, null); ov.id = R.id.overlay
    val t = Telemetry()
    if (info != null) t.applyParams(JSONObject("""{"p": {}, "m": {}, "i": $info}"""))
    t.setStarted(started)
    ov.t = t
    root.addView(ov, FrameLayout.LayoutParams(-1, -1))
    val v = WipersView(ctx); v.id = R.id.wipers
    root.addView(v, FrameLayout.LayoutParams(-2, -2))
    root.measure(View.MeasureSpec.makeMeasureSpec(2944, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1840, View.MeasureSpec.EXACTLY))
    root.layout(0, 0, 2944, 1840)
    return v
  }

  private fun drawn(v: WipersView): Int {
    val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
    v.draw(Canvas(b))
    var n = 0
    for (x in 0 until b.width step 4) for (y in 0 until b.height step 4) if (Color.alpha(b.getPixel(x, y)) > 0) n++
    return n
  }

  @Test fun the_comma_status_reads_as_words() {
    fun st(j: String) = WipersStatus.from(JSONObject(j))!!
    assertEquals("LO", st("""{"m": "auto", "st": "lo", "lv": 5}""").text())
    assertEquals("HI", st("""{"m": "auto", "st": "hi", "lv": 6}""").text())
    assertEquals("Every 7 s", st("""{"m": "auto", "st": "single", "lv": 3, "iv": 7.0}""").text())
    assertEquals("Waiting for rain", st("""{"m": "auto", "st": "idle"}""").text())
    assertEquals("Stalk in use", st("""{"m": "auto", "st": "stalk"}""").text())
    assertEquals("Car said no", st("""{"m": "auto", "st": "refused"}""").text())
    assertEquals("Would: every 8 s", st("""{"m": "watch", "st": "watch", "would": "single 8s"}""").text())
    assertEquals("Would: LO", st("""{"m": "watch", "st": "watch", "would": "lo"}""").text())
    assertEquals("No rain", st("""{"m": "watch", "st": "watch", "would": "off"}""").text())
    assertEquals("Stalk only", st("""{"m": "off"}""").text())
    assertEquals("WIPERS · AUTO", st("""{"m": "auto", "st": "lo"}""").label())
    val s = st("""{"m": "auto", "st": "single", "iv": 7, "wet": null, "thr": 0.21, "wpm": 8.5}""")
    assertNull(s.wet); assertEquals(0.21, s.thr!!, 1e-9); assertEquals(8.5, s.wpm!!, 1e-9)
    assertNull(WipersStatus.from(JSONObject.NULL)); assertNull(WipersStatus.from(null))
  }

  @Test fun colours_and_the_swinging_blade() {
    fun s(m: String, st: String, wpm: Double?) = WipersStatus(m, st, 0, null, null, null, wpm, null)
    assertEquals(WipersPaint.ON, s("auto", "lo", 41.0).role())
    assertEquals(WipersPaint.READY, s("auto", "idle", 0.0).role())
    assertEquals(WipersPaint.WARN, s("auto", "stalk", 41.0).role())
    assertEquals(WipersPaint.WATCH, s("watch", "watch", 0.0).role())
    assertEquals(WipersPaint.OFF, s("off", "", null).role())
    assertTrue(s("watch", "watch", 41.0).running())          // the driver's wipers: it swings too
    assertTrue(s("auto", "hi", null).running())
    assertFalse(s("auto", "single", 0.0).running())
    val rest = WipersPaint.bladeAngle(s("auto", "idle", 0.0), 777L)
    assertEquals(rest, WipersPaint.bladeAngle(s("auto", "idle", 0.0), 123L), 0f)
    val lo = s("auto", "lo", 41.0)
    assertTrue(WipersPaint.bladeAngle(lo, 730L) > rest + 50f)   // half a Lo cycle in: up the glass
  }

  @Test fun drawn_only_while_driving_and_tap_errors_are_short() {
    assertEquals(0, drawn(screen(null, started = false)))
    assertTrue(drawn(screen("""{"wip": {"m": "auto", "st": "lo", "lv": 5, "wet": 0.2, "thr": 0.25, "wpm": 41}}""")) > 100)
    assertTrue(drawn(screen("""{"wip": null}""")) > 100)       // driving, watcher not there yet: still shown
    assertEquals("Busy, try again", WipersView.shortError("wipe front: not sent (busy)"))
    assertEquals("Car said no", WipersView.shortError("wipe front: refused by the car (code 22)"))
    assertEquals("Didn't work", WipersView.shortError(""))
  }

  @Test fun settings_from_the_comma_and_the_edit_tab() {
    WipersSettings.apply(JSONObject("""{"mode": "auto", "sens": 8, "rear": 2, "stopSlow": false, "hwyFast": true, "max": "lo", "tap": false}"""))
    assertEquals("auto", WipersSettings.mode); assertEquals(8, WipersSettings.sens); assertEquals(2, WipersSettings.rear)
    assertFalse(WipersSettings.stopSlow); assertEquals("lo", WipersSettings.max); assertFalse(WipersSettings.tap)
    val content = LinearLayout(ctx).also { it.orientation = LinearLayout.VERTICAL }
    WipersPanel.build(content, CarUi(ctx, false), {})
    val words = mutableListOf<String>()
    fun walk(v: View) {
      if (v is android.widget.TextView) words += v.text.toString()
      if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
    }
    walk(content)
    val lower = words.map { it.lowercase() }
    for (w in listOf("Mode", "Sensitivity", "Rear wiper", "Speed", "Tap", "Watch only", "Auto - wipes by itself", "Every 2 front wipes",
                     "8 of 10\nwipes sooner"))
      assertTrue("missing $w in $words", lower.contains(w.lowercase()))
    assertEquals("wipes at the first drops", WipersPanel.sensWords(10))
    val hud = HudLayout(ctx)
    assertTrue(hud.items.any { it.key == "wipers" && it.label == "Wipers" && it.id == R.id.wipers })
  }
}
