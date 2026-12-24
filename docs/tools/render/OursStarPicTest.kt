package com.starpilot.starview

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.FileOutputStream

/**
 * Our star beside Galaxy's settings (OursStar, 3.0.3): rows as the comma's settings.py `_projection` sends them, with
 * starview/ours.py's `ours` ({kind, note}), from a file `picRows` {page: [title, rows]}. Every row the comma marks has
 * its star, no other has one; a tap says what is different. Writes picOut/ours_<page>.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
class OursStarPicTest {
  private val out = System.getProperty("picOut") ?: "/tmp"
  private val pages = JSONObject(File(System.getProperty("picRows") ?: "/tmp/ours_pages.json").readText())

  private fun undim(v: View) {
    if (v.alpha == 0.45f) v.alpha = 1f     // see GalaxyCardsPicTest
    if (v is ViewGroup) for (i in 0 until v.childCount) undim(v.getChildAt(i))
  }

  private fun stars(v: View, to: MutableList<ImageView> = mutableListOf()): MutableList<ImageView> {
    if (v is ImageView && v.drawable is OursStar) to.add(v)
    if (v is ViewGroup) for (i in 0 until v.childCount) stars(v.getChildAt(i), to)
    return to
  }

  private fun render(page: String): LinearLayout {
    val ctx = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
    val (title, rows) = pages.getJSONArray(page).let { it.getString(0) to it.getJSONArray(1) }
    val v = GalaxySettingsView(ctx, CarUi(ctx, false), GalaxySettingsView.Root("Settings", null, emptyList(), null), { _, _ -> kotlin.Unit }, null, null)
    val data = JSONObject().put("title", title).put("page", page).put("rows", JSONArray(rows.toString()))
    GalaxySettingsView::class.java.getDeclaredField("data").apply { isAccessible = true }.set(v, data)
    GalaxySettingsView::class.java.getDeclaredMethod("draw", JSONObject::class.java).apply { isAccessible = true }.invoke(v, data)
    shadowOf(Looper.getMainLooper()).idle()
    val col = GalaxySettingsView::class.java.getDeclaredField("col").apply { isAccessible = true }.get(v) as LinearLayout
    undim(col)
    (col.parent as? ViewGroup)?.removeView(col)
    col.measure(View.MeasureSpec.makeMeasureSpec(1500, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
    col.layout(0, 0, 1500, col.measuredHeight)
    val b = Bitmap.createBitmap(1500, col.measuredHeight + 40, Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    c.drawColor(CarUi.Companion.getBG())
    c.translate(0f, 20f)
    col.draw(c)
    FileOutputStream(File(out, "ours_$page.png")).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return col
  }

  @Test fun everyMarkedRowHasItsStarAndNoOther() {
    val wrong = mutableListOf<String>()
    for (page in pages.keys()) {
      val rows = pages.getJSONArray(page).getJSONArray(1)
      val want = (0 until rows.length()).map { rows.getJSONObject(it) }.mapNotNull { r -> OursStar.of(r)?.let { "${r.getString("label")}: ${it.title}" } }
      val got = stars(render(page)).map { it.contentDescription.toString() }
      if (want.sorted() != got.sorted()) wrong += "$page: missing ${want - got.toSet()}, extra ${got - want.toSet()}"
    }
    assertEquals("", wrong.joinToString("\n"))
  }

  @Test fun aTapSaysWhatIsDifferent() {
    stars(render("torque")).first { it.contentDescription == "Turn Assist: Changed by us" }.performClick()
    val dialog = shadowOf(ShadowDialog.getLatestDialog() as AlertDialog)
    assertEquals("Turn Assist", dialog.title.toString())
    assertEquals("Changed by us. It can use the full steering force limit you set, not just 1500.", dialog.message.toString())
  }

  @Test fun anOlderCommaOrANewKindShowsNothing() {
    assertNull(OursStar.of(JSONObject().put("id", "TurnAssist")))
    assertNull(OursStar.of(JSONObject().put("ours", JSONObject().put("kind", "something new").put("note", "x"))))
  }
}
