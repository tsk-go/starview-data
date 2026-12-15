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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 2.95.0: the torque wheel (TorqueWheel, TorqueWheelState, TorqueWheelPaint, TorqueWheelPanel). Copy to app/app/src/test. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
class TorqueWheelTest {
  private val ctx get() = RuntimeEnvironment.getApplication()

  @Before fun fresh() {
    ctx.getSharedPreferences(TorqueWheelSettings.PREFS, 0).edit().clear().commit()
    TorqueWheelSettings.forget()
  }

  private fun telemetry(info: String = """{"epsMax": 2250}""", started: Boolean = true): Telemetry {
    val t = Telemetry()
    t.applyParams(JSONObject("""{"p": {}, "m": {}, "i": $info}"""))
    t.setStarted(started)
    t.ui = UiSettings(ctx)
    return t
  }

  private fun wheel(t: Telemetry): WheelButton {
    val v = WheelButton(ctx, null)
    v.t = t
    val px = (120 * ctx.resources.displayMetrics.density).toInt()
    v.measure(View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY))
    v.layout(0, 0, px, px)
    return v
  }

  private fun picture(v: View): Bitmap {
    val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
    v.draw(Canvas(b))
    return b
  }

  private fun paint(look: TorqueWheelLook, size: Int = 240): Bitmap {
    val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    TorqueWheelPaint().draw(Canvas(b), size.toFloat(), size / 2f, size / 2f, look)
    return b
  }

  /** bright pixels of one colour on the LED ring's left / right half (the hub's number left out) */
  private fun lit(b: Bitmap, colour: Int, left: Boolean, ringOnly: Boolean = true): Int {
    var n = 0
    val c = b.width / 2
    val k = b.width / 170f
    for (x in (if (left) 0 until c else c until b.width)) for (y in 0 until b.height) {
      val d = Math.hypot((x - c).toDouble(), (y - c).toDouble())
      if (ringOnly && (d < 50 * k || d > 74 * k)) continue
      val p = b.getPixel(x, y)
      if (Math.abs(Color.red(p) - Color.red(colour)) < 30 && Math.abs(Color.green(p) - Color.green(colour)) < 30 &&
          Math.abs(Color.blue(p) - Color.blue(colour)) < 30) n++
    }
    return n
  }

  @Test fun the_hub_says_how_much_and_which_way() {
    val base = TorqueWheelLook(-2140f, -2250f, null, 2250, 0f, null, true)
    assertEquals("2,140" to "RIGHT", base.hubText())
    assertEquals("420" to "LEFT", base.copy(sent = 420f).hubText())
    assertEquals("2,250" to "MAX", base.copy(sent = 2250f).hubText())
    assertEquals("95%" to "RIGHT", base.copy(hub = "pct").hubText())
    assertEquals("100%" to "MAX", base.copy(sent = -1500f, max = 1500, hub = "pct").hubText())
    assertEquals("—" to "", base.copy(steering = false).hubText())
    assertEquals("—" to "", base.copy(sent = 0f).hubText())
  }

  @Test fun values_glide_the_peak_holds_five_seconds_and_stay_inside_the_scale() {
    val s = TorqueWheelState()
    assertFalse(s.update(1000, 1200f, 1500f, 2250))     // first frame: straight there, nothing left to move
    assertEquals(1200f, s.sent, 0f)
    s.update(1100, 2000f, 2000f, 2250)
    assertEquals(2000f, s.sent, 0f)                       // 0.1 s > the 0.08 s glide
    assertTrue(s.update(1110, 300f, 300f, 2250))          // 10 ms later: on its way down
    assertTrue(s.sent in 300f..2000f)
    for (ms in 1120L..1800L step 20) s.update(ms, 300f, 300f, 2250)
    assertEquals(300f, s.sent, 0f)
    assertEquals(2000f, s.peak()!!, 0f)                   // the strongest of the last 5 s
    for (ms in 1820L..6200L step 20) s.update(ms, 300f, 300f, 2250)
    assertEquals(300f, s.peak()!!, 0f)                    // older than 5 s: gone
    s.update(6300, -3000f, -3000f, 2250)
    s.update(6400, -3000f, -3000f, 2250)
    assertEquals(-2250f, s.sent, 0f)                      // never past the scale
    val idle = TorqueWheelState()
    idle.update(0, 0f, 0f, 2250)
    assertNull(idle.peak())
  }

  @Test fun the_scale_and_the_mode_colour_come_from_the_comma() {
    assertEquals(2250, TorqueWheel.epsMax(telemetry()))
    assertEquals(2000, TorqueWheel.epsMax(telemetry("""{"epsMax": 2000}""")))
    assertEquals(1500, TorqueWheel.epsMax(telemetry("""{}""")))              // an older comma
    assertEquals(1500, TorqueWheel.epsMax(telemetry("""{"epsMax": "x"}""")))
    assertEquals(1500, TorqueWheel.epsMax(telemetry("""{"epsMax": 99999}""")))
    val t = telemetry()
    assertNull(TorqueWheel.modeColor(t))
    t.setEnabled(true); assertEquals(Color.rgb(22, 127, 64), TorqueWheel.modeColor(t))
    t.setExperimentalMode(true); assertEquals(Color.rgb(218, 111, 37), TorqueWheel.modeColor(t))
    t.setEnabled(false); t.setAolEnabled(true); assertEquals(Color.rgb(10, 186, 181), TorqueWheel.modeColor(t))
    assertEquals(TorqueWheel.AQUA, TorqueWheel.zone(1500f))
    assertEquals(TorqueWheel.AMBER, TorqueWheel.zone(1501f)); assertEquals(TorqueWheel.AMBER, TorqueWheel.zone(2000f))
    assertEquals(TorqueWheel.RED, TorqueWheel.zone(2001f))
  }

  @Test fun leds_light_on_the_side_openpilot_pushes_in_its_zone_colours() {
    val left = paint(TorqueWheelLook(1200f, 1200f, null, 2250, 0f, null, true))
    assertTrue(lit(left, TorqueWheel.AQUA, left = true) > 50)
    assertEquals(0, lit(left, TorqueWheel.AQUA, left = false))
    assertEquals(0, lit(left, TorqueWheel.AMBER, left = true))
    val right = paint(TorqueWheelLook(-2250f, -2250f, null, 2250, 0f, null, true))
    assertTrue(lit(right, TorqueWheel.AQUA, left = false) > 50)
    assertTrue(lit(right, TorqueWheel.AMBER, left = false) > 20)
    assertTrue(lit(right, TorqueWheel.RED, left = false) > 20)
    assertEquals(0, lit(right, TorqueWheel.RED, left = true))
    val off = paint(TorqueWheelLook(1200f, 1200f, null, 2250, 0f, null, steering = false))
    assertEquals(0, lit(off, TorqueWheel.AQUA, left = true))
    // the scale follows the comma: at 1500 everything is blue up to the end
    val stock = paint(TorqueWheelLook(-1500f, -1500f, null, 1500, 0f, null, true))
    assertEquals(0, lit(stock, TorqueWheel.AMBER, left = false))
  }

  @Test fun the_hub_stays_centred_and_upright_when_the_wheel_turns() {
    val look = TorqueWheelLook(-2140f, -2140f, null, 2250, 0f, Color.rgb(22, 127, 64), true)
    val straight = paint(look); val turned = paint(look.copy(angle = 95f)); val other = paint(look.copy(angle = -160f))
    val c = 120; val r = (27 * 240 / 170) - 3                 // inside the hub
    var same = 0; var all = 0
    for (x in c - r..c + r) for (y in c - r..c + r) {
      if ((x - c) * (x - c) + (y - c) * (y - c) > r * r) continue
      all++
      if (straight.getPixel(x, y) == turned.getPixel(x, y) && straight.getPixel(x, y) == other.getPixel(x, y)) same++
    }
    assertEquals(all, same)                                   // the hub and its number: not one pixel moves
    var moved = 0                                             // ... while the spokes do
    for (x in 0 until 240) for (y in 0 until 240) if (straight.getPixel(x, y) != turned.getPixel(x, y)) moved++
    assertTrue(moved > 500)
  }

  @Test fun the_button_draws_the_torque_wheel_or_the_plain_button() {
    val t = telemetry()
    t.setEnabled(true); t.setLatActive(true); t.setOutTorque(-1.4f); t.setActTorque(-1.5f)
    val on = picture(wheel(t))
    assertTrue(lit(on, TorqueWheel.RED, left = false) > 10)   // 2100 right
    TorqueWheelSettings.set(ctx, "on", false)
    val plain = picture(wheel(t))
    assertEquals(0, lit(plain, TorqueWheel.RED, left = false))
    assertTrue(lit(plain, Color.rgb(22, 127, 64), left = true, ringOnly = false) > 100)   // the old green circle
  }

  @Test fun the_edit_tab_and_its_settings() {
    TorqueWheelSettings.set(ctx, "hub", "pct")
    TorqueWheelSettings.set(ctx, "peak", false)
    TorqueWheelSettings.set(ctx, "hub", "nonsense")
    TorqueWheelSettings.forget()
    val s = TorqueWheelSettings.load(ctx)
    assertEquals("torque", s.hub); assertFalse(s.peak); assertTrue(s.on); assertTrue(s.ramp)
    val content = LinearLayout(ctx).also { it.orientation = LinearLayout.VERTICAL }
    TorqueWheelPanel.build(content, CarUi(ctx, false), {})
    val words = mutableListOf<String>()
    fun walk(v: View) {
      if (v is android.widget.TextView) words += v.text.toString()
      if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
    }
    walk(content)
    val all = words.joinToString("\n").lowercase()
    for (w in listOf("Torque wheel", "Torque on the wheel", "Number in the hub", "% of max (95%)", "Peak marker", "Show the ramp",
                     "Wheel turns with the steering", "Max"))
      assertTrue("missing $w in $words", all.contains(w.lowercase()))
    assertTrue(TorqueWheelPanel.maxNote(2250, true).contains("2,250 now"))
    assertTrue(TorqueWheelPanel.maxNote(null, false).contains("1500"))
    assertTrue(HudLayout(ctx).items.any { it.key == "wheel" && it.id == R.id.wheel })
  }

  @Test fun the_screen_editor_opens_its_tab_for_the_wheel() {
    val root = FrameLayout(ctx)
    val hud = HudLayout(ctx)
    val v = WheelButton(ctx, null); v.id = R.id.wheel; v.t = telemetry(started = false)
    root.addView(v, FrameLayout.LayoutParams(240, 240))
    root.measure(View.MeasureSpec.makeMeasureSpec(2944, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1840, View.MeasureSpec.EXACTLY))
    root.layout(0, 0, 2944, 1840)
    hud.apply(root)
    val e = HudEditor(ctx, root, hud, { kotlin.Unit }, { kotlin.Unit })
    val f = HudEditor::class.java.getDeclaredField("selected"); f.isAccessible = true; f.set(e, hud.items.first { it.key == "wheel" })
    val tab = HudEditor::class.java.getDeclaredField("tab"); tab.isAccessible = true; tab.setInt(e, 1)
    val r = HudEditor::class.java.getDeclaredMethod("refresh"); r.isAccessible = true; r.invoke(e)
    val words = mutableListOf<String>()
    fun walk(x: View) {
      if (x is android.widget.TextView) words += x.text.toString()
      if (x is android.view.ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
    }
    walk(e)
    assertTrue(words.any { it.startsWith("Torque on the wheel") })
  }
}
