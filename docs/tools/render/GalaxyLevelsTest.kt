package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Nov 29 sync: Galaxy's Simple / Advanced (GalaxyMirror.visible / hubRows / modeBar). Rows as Galaxy's settings.py
 * _projection sends them (level), page links as the hub sends them (levels), the page's settingsMode. Simple hides what
 * is marked advanced (and a heading left with nothing under it), Advanced shows everything, a comma without the field
 * shows everything with no switch; the rows keep Galaxy's own index (Galaxy saves by it). Writes
 * picOut/galaxy_simple.png and galaxy_advanced.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
class GalaxyLevelsTest {
  private val out = System.getProperty("picOut") ?: "/tmp"
  /** GalaxyRow's Java Companion field (Kotlin reads GalaxyRow.Companion as the class) */
  private val rowsOf = GalaxyRow::class.java.getField("Companion").get(null) as GalaxyRow.Companion

  @After fun reset() { GalaxyMirror.mode = null }

  private fun toggle(label: String, on: Boolean, level: String) = JSONObject()
    .put("id", label.replace(" ", "")).put("label", label).put("value", if (on) "On" else "Off").put("choices", JSONArray(listOf("On", "Off")))
    .put("available", true).put("reason", "").put("level", level)

  private fun heading(label: String, level: String) = JSONObject().put("key", "heading:$label").put("label", label).put("heading", true).put("level", level)

  private fun rows() = JSONArray()
    .put(heading("Steering", "simple"))
    .put(toggle("Always On Lateral", true, "simple"))
    .put(toggle("Pause on brake", false, "advanced"))
    .put(heading("Developer", "simple"))
    .put(toggle("Raw torque override", false, "advanced"))
    .put(toggle("Show steering learning", true, "advanced"))
    .put(toggle("Lane Centering", true, "simple"))

  private fun parsed(mode: String?): List<String> {
    val page = JSONObject().put("page", "lateral").put("rows", rows())
    if (mode != null) page.put("settingsMode", mode)
    GalaxyMirror.noteMode(page)
    return rowsOf.visible("lateral", rowsOf.parse(page)).map { "${it.index}:${it.label}" }
  }

  @Test fun simpleHidesAdvancedAndKeepsIndices() {
    assertEquals(listOf("0:Steering", "1:Always On Lateral", "3:Developer", "6:Lane Centering"), parsed("simple"))
    GalaxyMirror.mode = null
    assertEquals(7, parsed("advanced").size)
    GalaxyMirror.mode = null
    assertEquals("a comma without Simple / Advanced shows everything", 7, parsed(null).size)
  }

  @Test fun aHeadingWithNothingLeftGoes() {
    val page = JSONObject().put("page", "x").put("settingsMode", "simple").put("rows", JSONArray()
      .put(heading("Only advanced here", "simple")).put(toggle("A", false, "advanced")).put(heading("Kept", "simple")).put(toggle("B", true, "simple")))
    GalaxyMirror.noteMode(page)
    assertEquals(listOf("Kept", "B"), rowsOf.visible("x", rowsOf.parse(page)).map { it.label })
  }

  @Test fun pageLinksByTheirLevels() {
    fun link(page: String, levels: List<String>) = JSONObject().put("label", page).put("page", page).put("value", "").put("available", true).put("levels", JSONArray(levels))
    val hub = JSONObject().put("page", "hub").put("settingsMode", "simple").put("rows", JSONArray()
      .put(link("lateral", listOf("advanced", "simple"))).put(link("developer", listOf("advanced"))).put(link("empty", emptyList())))
    GalaxyMirror.noteMode(hub)
    assertEquals(listOf("lateral"), GalaxyMirror.hubRows(rowsOf.parse(hub)).map { it.page })
    GalaxyMirror.mode = "advanced"
    // Galaxy's settingVisible: an empty levels list shows in neither mode
    assertEquals(listOf("lateral", "developer"), GalaxyMirror.hubRows(rowsOf.parse(hub)).map { it.page })
  }

  private fun render(mode: String, name: String) {
    GalaxyMirror.mode = null
    val ctx = RuntimeEnvironment.getApplication()
    val ui = CarUi(ctx, false)
    val v = GalaxySettingsView(ctx, ui, GalaxySettingsView.Root("Settings", null, emptyList(), null), { _, _ -> kotlin.Unit }, null, null)
    val page = JSONObject().put("title", "Steering").put("page", "lateral").put("settingsMode", mode).put("rows", rows())
    val data = GalaxySettingsView::class.java.getDeclaredField("data"); data.isAccessible = true; data.set(v, page)
    val draw = GalaxySettingsView::class.java.getDeclaredMethod("draw", JSONObject::class.java); draw.isAccessible = true
    draw.invoke(v, page)
    val w = 1600; val h = 1100
    v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
    v.layout(0, 0, w, h)
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    Canvas(b).drawColor(CarUi.Companion.getBG())
    v.draw(Canvas(b))
    FileOutputStream(File(out, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
  }

  @Test fun pictures() {
    render("simple", "galaxy_simple.png")
    render("advanced", "galaxy_advanced.png")
  }
}
