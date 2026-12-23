package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

/**
 * 3.0.0: the Routes tab (RoutesPage). Settings' home with its new tile, the drive screen the tablet's preview scales into
 * Galaxy's box, where it goes for a box the page reports, and when the page closes for a moving car.
 * The page itself (assets/routes.html: Galaxy's own Routes page) is checked in Chrome: render/routes_page.py.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoutesPicTest {
  private val out = System.getProperty("picOut") ?: "/tmp"
  private fun save(v: View, w: Int, h: Int, name: String) {
    v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
    v.layout(0, 0, w, h)
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(b); c.drawColor(Color.BLACK); v.draw(c)
    FileOutputStream(File(out, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
  }
  private fun idle() = repeat(5) { ShadowLooper.idleMainLooper(); ShadowLooper.runUiThreadTasksIncludingDelayedTasks() }

  @Test @Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
  fun settingsHomeHasTheRoutesTile() {
    val ctl = Robolectric.buildActivity(SettingsActivity::class.java)
    val act = ctl.setup().get()
    idle()
    val sys = android.content.res.Resources.getSystem().displayMetrics
    save(act.window.decorView, sys.widthPixels, sys.heightPixels, "routes_settings_home.png")
    fun find(v: View, text: String): View? {
      if (v is android.widget.TextView && v.text.toString() == text) return v
      if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), text)?.let { return it }
      return null
    }
    val tile = find(act.window.decorView, "Device · Routes")
    assertNotNull("the sixth tile", tile)
    var t: View? = tile
    while (t != null && !t.hasOnClickListeners()) t = t.parent as? View
    t!!.performClick()
    idle()
    assertTrue("Settings closes for the drive screen", act.isFinishing)
    ctl.pause().stop().destroy()
  }

  @Test @Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
  fun theDriveScreenForTheTabletsPreview() {
    val ctl = Robolectric.buildActivity(MainActivity::class.java)
    val act = try { ctl.setup().get() } catch (e: Throwable) { ctl.get() }
    idle()
    val sys = android.content.res.Resources.getSystem().displayMetrics
    save(act.window.decorView, sys.widthPixels, sys.heightPixels, "routes_drive_screen.png")
    ctl.pause().stop().destroy()
  }

  private fun box(x: Double, y: Double, w: Double, h: Double, top: Double = 56.0, viewH: Double = 920.0, dpr: Double = 2.0) =
    JSONObject().put("x", x).put("y", y).put("w", w).put("h", h).put("top", top).put("viewH", viewH).put("dpr", dpr)

  @Test
  fun theDriveScreenGoesOntoThePagesBoxAndOnlyWhileItIsInSight() {
    // the page's box at 34, 199 CSS px, 1016 wide (dpr 2), the drive screen 2944 x 1840 px
    val p = RoutesPage.placeFor(box(34.0, 199.0, 1016.0, 635.0), 2944, 1840)!!
    assertEquals(2032f / 2944f, p.scale, 1e-4f)
    assertEquals(68f, p.dx, 0.01f); assertEquals(398f, p.dy, 0.01f)
    assertEquals(68f + 2032f, p.rect.right, 0.5f)
    assertEquals(398f + 1840f * p.scale, p.rect.bottom, 0.5f)
    assertNull("scrolled up under the page's bar", RoutesPage.placeFor(box(34.0, 30.0, 1016.0, 635.0), 2944, 1840))
    assertNull("its bottom below the screen", RoutesPage.placeFor(box(34.0, 400.0, 1016.0, 635.0), 2944, 1840))
    assertNull("no box", RoutesPage.placeFor(JSONObject().put("op", "rect"), 2944, 1840))
    assertNull("no drive screen yet", RoutesPage.placeFor(box(34.0, 199.0, 1016.0, 635.0), 0, 0))
  }

  @Test
  fun theRealCarMovingClosesThePageAReplayDoesnt() {
    val t = Telemetry()
    t.started = true; t.gear = "park"; t.vEgo = 0f
    assertFalse("parked with the car on", RoutesPage.moving(t))
    t.gear = "drive"
    assertTrue("in gear", RoutesPage.moving(t))
    t.gear = "park"; t.vEgo = 3f
    assertTrue("rolling", RoutesPage.moving(t))
    t.started = false; t.vEgo = 0f; t.gear = "drive"
    assertFalse("the car off", RoutesPage.moving(t))
    Replay.INSTANCE.update(JSONObject().put("active", true))
    t.started = true; t.vEgo = 12f
    assertFalse("a replay's speed", RoutesPage.moving(t))
    Replay.INSTANCE.update(JSONObject().put("active", false))
  }
}
