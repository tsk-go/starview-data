package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/**
 * Galaxy's Dec 22 settings layout on the tablet (GalaxyCards, 2.99.0; the advanced rows' sliders icon since Dec 23): the Lane Changes page with the rows Galaxy
 * sends for a 4th-gen Sienna (labels, ranges, levels and texts as feature_settings_owner gives them), automatic lane
 * changes on and off; the Display page's cards with the folded Border & Motion; a page with folded headings. Writes
 * picOut/cards_*.png (each page's column as the tablet draws it, 1472 dp wide at xhdpi like the tablet).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
class GalaxyCardsPicTest {
  private val out = System.getProperty("picOut") ?: "/tmp"
  private val onOff = JSONArray(listOf("Off", "On"))

  private fun toggle(id: String, label: String, on: Boolean, reason: String, level: String = "simple") = JSONObject()
    .put("id", id).put("key", id).put("label", label).put("value", if (on) "On" else "Off").put("choices", onOff)
    .put("available", true).put("reason", reason).put("level", level).put("defaultValue", "Off")

  private fun slider(id: String, label: String, value: String, min: Double, max: Double, step: Double, unit: String,
                     reason: String, level: String = "simple", default: String = value) = JSONObject()
    .put("id", id).put("key", id).put("label", label).put("value", value).put("minimum", min).put("maximum", max)
    .put("step", step).put("unit", unit).put("available", true).put("reason", reason).put("level", level)
    .put("defaultValue", default).put("resetAvailable", value != default)

  private fun laneChange(auto: Boolean) = JSONArray()
    .put(slider("lane_change:pace", "Lane Change Speed", "5", 1.0, 10.0, 1.0, "",
      "Sets how quickly steering moves into the adjacent lane. Higher values change lanes more quickly; lower values make steering gentler.", "advanced"))
    .put(toggle("lane_change:enabled", "Allow lane changes", true,
      "Enables lane-change assistance after you signal. With Automatic Lane Changes off, give the wheel a nudge to begin."))
    .put(slider("lane_change:speed", "Minimum lane-change speed", "20", 5.0, 100.0, 1.0, "mph",
      "Sets the lowest speed at which lane-change assistance can begin.", "advanced", default = "5"))
    .put(toggle("lane_change:one", "One change per signal", true, "Allows one assisted lane change until you release the turn signal."))
    .put(toggle("lane_change:automatic_turn_initiation", "Automatic Turn Initiation", true,
      "Allows the model to anticipate a signaled intersection turn. Off waits for driver initiation for Turn Assist."))
    .put(toggle("lane_change:auto", "Automatic Lane Changes", auto,
      "Starts an assisted lane change after the turn signal delay without a steering nudge, when the adjacent lane and blind spot are clear."))
    .put(toggle("lane_change:require_cruise", "Require Cruise for Automatic Lane Changes", false,
      "Requires factory cruise or openpilot speed control to be engaged for a nudgeless start. With cruise off, a wheel nudge still works."))
    .put(slider("lane_change:delay", "Automatic lane-change delay", "1", 0.0, 5.0, 0.1, "s",
      "Time to wait after signaling before an automatic lane change; lane and blindspot checks still apply"))
    .put(slider("lane_change:width", "Minimum adjacent lane width", "9", 0.0, 15.0, 0.5, "ft",
      "Minimum detected adjacent lane width for an automatic lane change; narrower or uncertain lanes require a driver nudge", "advanced"))
    .put(toggle("lane_change:close_gap", "Close lane-change gap", false,
      "Temporarily reduces following time during a lane change when the lane and lead gap are clear; requires StarPilot speed control"))
    .put(slider("lane_change:close_gap_seconds", "Lane-change follow gap", "0.75", 0.75, 1.0, 0.05, "s",
      "Following time while Close lane-change gap is active. Higher values leave more space; returns to the normal gap afterward.", "advanced"))

  private fun display() = JSONArray()
    .put(toggle("StarPilotDisplayPreferencesEnabled", "Screen brightness & timeouts", true, "Set the comma's screen brightness and timeouts."))
    .put(slider("ScreenBrightness", "Brightness offroad", "60", 1.0, 100.0, 1.0, "%", "Screen brightness while parked."))
    .put(slider("ScreenBrightnessOnroad", "Brightness onroad", "100", 1.0, 100.0, 1.0, "%", "Screen brightness while driving."))
    .put(toggle("TurnOffCommaScreen", "Turn off the comma's screen", false, "Turn the screen off while driving."))
    .put(slider("OnroadScreenOffMinutes", "Screen off after", "2", 1.0, 10.0, 1.0, "min", "Minutes before the screen turns off."))
    .put(toggle("HideLeadMarker", "Hide the lead marker", false, "Hide the marker on the car ahead."))
    .put(toggle("BlindSpotMetrics", "Blind spot border", true, "Color the border on the side of a car in your blind spot."))
    .put(toggle("SignalMetrics", "Turn signal border", true, "Pulse the border on the signalled side."))
    .put(toggle("DisableBorderAnimations", "Turn off border animations", false, "Keep the gradient without sweeps or glow. Overrides Reduce."))
    .put(toggle("ReduceBorderAnimations", "Reduce border animations", true, "Sweep once per change. Border glows still play."))

  private fun headings() = JSONArray()
    .put(toggle("StarPortExperiments", "Try experimental fixes", true, "Try fixes for head units that need them."))
    .put(JSONObject().put("key", "heading:gm").put("label", "GM head units").put("heading", true).put("collapsed", true).put("reason", "Fixes for GM radios."))
    .put(toggle("starport:fix:gm1", "Wake the radio on connect", true, "Experimental. Seen on two Silverados."))
    .put(toggle("starport:fix:gm2", "Hold the projection on reverse", false, "Experimental. Seen on a Bolt."))
    .put(JSONObject().put("key", "heading:ford").put("label", "Ford head units").put("heading", true).put("collapsed", true).put("reason", "Fixes for Ford radios."))
    .put(toggle("starport:fix:ford1", "Repeat the first touch", false, "Experimental. Seen on a Lightning."))

  private fun render(page: String, title: String, rows: JSONArray, name: String, w: Int = 1500, after: (LinearLayout) -> Unit = {}): LinearLayout {
    val ctx = RuntimeEnvironment.getApplication()
    val ui = CarUi(ctx, false)
    val v = GalaxySettingsView(ctx, ui, GalaxySettingsView.Root("Settings", null, emptyList(), null), { _, _ -> kotlin.Unit }, null, null)
    val data = JSONObject().put("title", title).put("page", page).put("rows", rows)
    GalaxySettingsView::class.java.getDeclaredField("data").apply { isAccessible = true }.set(v, data)
    val draw = GalaxySettingsView::class.java.getDeclaredMethod("draw", JSONObject::class.java); draw.isAccessible = true
    draw.invoke(v, data)
    shadowOf(Looper.getMainLooper()).idle()                      // GalaxyCards.arrange runs after draw
    val col = GalaxySettingsView::class.java.getDeclaredField("col").apply { isAccessible = true }.get(v) as LinearLayout
    undim(col)   // the recovered GalaxyRow.getEditable dims every row here; the tablet runs 2.84.1's own (rows as drawn there)
    after(col)
    (col.parent as? ViewGroup)?.removeView(col)
    col.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
    col.layout(0, 0, w, col.measuredHeight)
    val b = Bitmap.createBitmap(w, col.measuredHeight + 40, Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    c.drawColor(CarUi.Companion.getBG())
    c.translate(0f, 20f)
    col.draw(c)
    FileOutputStream(File(out, "cards_$name.png")).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return col
  }

  private fun undim(v: View) {
    if (v.alpha == 0.45f) v.alpha = 1f
    if (v is ViewGroup) for (i in 0 until v.childCount) undim(v.getChildAt(i))
  }

  private fun texts(v: View, out: MutableList<TextView> = mutableListOf()): MutableList<TextView> {
    if (v is TextView) out.add(v)
    if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
    return out
  }

  private fun icons(v: View, out: MutableList<android.widget.ImageView> = mutableListOf()): MutableList<android.widget.ImageView> {
    if (v is android.widget.ImageView) out.add(v)
    if (v is ViewGroup) for (i in 0 until v.childCount) icons(v.getChildAt(i), out)
    return out
  }

  private fun shown(v: View): Boolean {
    var p: View? = v
    while (p != null) { if (p.visibility != View.VISIBLE) return false; p = p.parent as? View }
    return true
  }

  private fun shownText(col: View, s: String) = texts(col).any { it.text.toString() == s && shown(it) }
  private fun anyText(col: View, s: String) = texts(col).any { it.text.toString() == s }

  @Test fun laneChangesInCards() {
    val col = render("lane_change", "Lane Changes", laneChange(true), "lane_change_auto_on")
    for (t in listOf("General", "Automatic Lane Changes", "Gap Closing")) assertTrue(t, shownText(col, t))
    assertTrue("Reset for Default", shownText(col, "↺ Reset"))
    assertFalse(anyText(col, "Default"))
    assertTrue("the slider's ends", shownText(col, "5 mph") && shownText(col, "100 mph"))
    assertFalse("no step line", texts(col).any { it.text.contains(" · step ") })
    assertEquals("Galaxy's sliders icon (Dec 23) beside the three advanced ones shown (the follow gap is hidden)", 3,
      icons(col).count { it.drawable is AdvIcon && shown(it) && it.width > 0 })
    assertFalse("no Adv text any more", anyText(col, "Adv"))
    assertTrue("brief", shownText(col, "Requires factory cruise or openpilot speed control to be engaged for a nudgeless start.  More ›"))
    assertTrue("nested rows show with the switch on", shownText(col, "Automatic lane-change delay"))
    assertFalse("the follow gap is hidden with Close lane-change gap off", shownText(col, "Lane-change follow gap"))
    // the cards in Galaxy's order: General's rows first (Lane Change Speed sits after the speed, as the table says)
    val order = texts(col).map { it.text.toString() }
    assertTrue(order.indexOf("Allow lane changes") < order.indexOf("Minimum lane-change speed"))
    assertTrue(order.indexOf("Minimum lane-change speed") < order.indexOf("Lane Change Speed"))
    assertTrue(order.indexOf("Lane Change Speed") < order.indexOf("Automatic Lane Changes"))
  }

  @Test fun automaticOffHidesItsSettings() {
    val col = render("lane_change", "Lane Changes", laneChange(false), "lane_change_auto_off")
    assertTrue(shownText(col, "Automatic Lane Changes"))
    assertFalse(shownText(col, "Automatic lane-change delay"))
    assertFalse(shownText(col, "Require Cruise for Automatic Lane Changes"))
  }

  @Test fun briefOpensAndCloses() {
    render("lane_change", "Lane Changes", laneChange(true), "lane_change_more") { col ->
      val t = texts(col).first { it.text.endsWith("More ›") }
      t.performClick()
      assertTrue(t.text.toString().startsWith("Requires factory cruise or openpilot speed control to be engaged for a nudgeless start. With cruise off"))
    }
  }

  @Test fun displayCardsAndTheFoldedBorderCard() {
    val col = render("display", "Display", display(), "display")
    for (t in listOf("Brightness & Timeouts", "Screen Sleep", "Driving Screen & Indicators", "Border & Motion")) assertTrue(t, shownText(col, t))
    assertTrue("the first folded card starts open", shownText(col, "Reduce border animations"))
    assertTrue("its on count", shownText(col, "3 on"))
    assertFalse("screen-off minutes hidden while the screen stays on", shownText(col, "Screen off after"))
    assertTrue("percent ends as Galaxy writes them", shownText(col, "1%") && shownText(col, "100%"))
    val value = texts(col).first { it.text.toString() == "60 %" }
    assertEquals("the value shown without the space", "60%", value.transformationMethod.getTransformation(value.text, value).toString())
    render("display", "Display", display(), "display_folded") { c ->
      texts(c).first { it.text.toString() == "Border & Motion" }.let { (it.parent.parent as View).performClick() }
      assertFalse(shownText(c, "Reduce border animations"))
    }
  }

  @Test fun foldedHeadings() {
    val col = render("device", "Device", headings(), "headings")
    assertTrue("the first folded heading starts open", shownText(col, "Wake the radio on connect"))
    assertFalse("the next one folded", shownText(col, "Repeat the first touch"))
    texts(col).first { it.text.startsWith("FORD HEAD UNITS") }.performClick()
    assertTrue(shownText(col, "Repeat the first touch"))
    assertFalse("one open at a time", shownText(col, "Wake the radio on connect"))
  }
}
