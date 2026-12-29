package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** 3.2.0: StarPilot's route prompts (RoutePrompt): the card's words and looks, and the switch on the blinker page.
 *  Writes picOut/prompt_cards.png and prompt_switch.png (a drawn road in place of the camera). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
class RoutePromptPicTest {
  private val out = System.getProperty("picOut") ?: "/tmp"
  private val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()

  private fun rp(k: String, s: String, st: String, m: Int, on: Boolean = true) =
    JSONObject().put("on", on).put("k", k).put("s", s).put("st", st).put("m", m)

  private fun save(b: Bitmap, name: String) = FileOutputStream(File(out, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

  private fun road(w: Int, h: Int): Bitmap {
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val y = h * .46f
    p.shader = LinearGradient(0f, 0f, 0f, y, Color.rgb(118, 146, 176), Color.rgb(206, 214, 222), Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, w.toFloat(), y, p); p.shader = null
    p.color = Color.rgb(74, 78, 84); c.drawRect(0f, y, w.toFloat(), h.toFloat(), p)
    p.color = Color.WHITE; p.strokeWidth = 9f
    c.drawLine(w * .47f, y, w * .16f, h.toFloat(), p); c.drawLine(w * .53f, y, w * .84f, h.toFloat(), p)
    return b
  }

  private fun card(o: JSONObject, changing: Boolean = false): RoutePromptView = RoutePromptView(a).apply {
    val d = resources.displayMetrics.density
    show(RoutePrompt.of(o)!!, changing, false)
    val w = (600 * d).toInt(); val h = (96 * d).toInt()
    measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
    layout(0, 0, w, h)
  }

  @Test fun words() {
    fun w(o: JSONObject, changing: Boolean = false, metric: Boolean = false) = RoutePrompt.words(RoutePrompt.of(o)!!, changing, metric)
    assertEquals("Move LEFT for route" to "in 0.5 mi  ·  nudge the wheel left", w(rp("lane", "left", "ask", 805)))
    assertEquals("Signaling RIGHT…" to "waiting for StarPilot to start the lane change", w(rp("lane", "right", "on", 700)))
    assertEquals("Changing lanes RIGHT" to "for the route", w(rp("lane", "right", "on", 600), changing = true))
    assertEquals("Turning LEFT on route" to "in 250 ft  ·  the blinker comes on by itself", w(rp("turn", "left", "ask", 78)))
    assertEquals("Turning LEFT on route" to "signaling  ·  90 ft", w(rp("turn", "left", "on", 30)))
    assertEquals("in 800 m  ·  nudge the wheel left", w(rp("lane", "left", "ask", 805), metric = true).second)
    assertNull(RoutePrompt.of(null))
    assertFalse(RoutePrompt.of(rp("", "", "", 0))!!.up)
    assertFalse(RoutePrompt.of(rp("lane", "left", "ask", 5, on = false))!!.up)
  }

  @Test fun theCards() {
    val cards = listOf(card(rp("lane", "left", "ask", 805)), card(rp("lane", "left", "on", 700)), card(rp("lane", "left", "on", 640), true),
      card(rp("turn", "right", "ask", 78)), card(rp("turn", "right", "on", 30)))
    val b = road(1500, 1330); val c = Canvas(b)
    cards.forEachIndexed { i, v -> c.save(); c.translate(150f, 40f + i * 258f); v.draw(c); c.restore() }
    save(b, "prompt_cards.png")
  }

  @Test fun overTheDrive() {
    val b = road(2944, 1840); val c = Canvas(b)
    c.save(); c.translate((2944 - 1200) / 2f, 620f); card(rp("lane", "left", "ask", 805)).draw(c); c.restore()
    save(b, "prompt_drive.png")
  }

  private fun all(v: View, to: MutableList<View> = mutableListOf()): List<View> {
    to += v
    if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), to)
    return to
  }

  private fun row(info: JSONObject?): LinearLayout {
    Link.telemetry = Telemetry().apply { applyParams(JSONObject().put("i", JSONObject().apply { if (info != null) put("rp", info) })) }
    return LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; RoutePrompt.hybRow(a, this) }
  }

  @Test fun theSwitch() {
    val col = row(rp("", "", "", 0, on = true))
    val sw = all(col).filterIsInstance<Switch>().single()
    assertTrue(sw.isEnabled && sw.isChecked)
    val pad = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 20, 60, 40); addView(col) }
    pad.measure(View.MeasureSpec.makeMeasureSpec(2100, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
    pad.layout(0, 0, 2100, pad.measuredHeight)
    val b = Bitmap.createBitmap(2100, pad.measuredHeight, Bitmap.Config.ARGB_8888); val c = Canvas(b)
    c.drawColor(CarUi.Companion.getBG()); pad.draw(c); save(b, "prompt_switch.png")
    assertFalse(all(row(rp("", "", "", 0, on = false))).filterIsInstance<Switch>().single().isChecked)
    val none = row(null)                      // a comma without it: grey, and it says what it needs
    assertFalse(all(none).filterIsInstance<Switch>().single().isEnabled)
    assertTrue(all(none).filterIsInstance<TextView>().any { it.text.contains(RoutePrompt.MISSING) })
  }

  @Test fun notConnected() {
    val sw = all(row(rp("", "", "", 0, on = false))).filterIsInstance<Switch>().single()
    Link.data = null
    sw.toggle()
    assertFalse(sw.isChecked)                 // back to what the comma has
  }
}
