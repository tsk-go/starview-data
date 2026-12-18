package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

/** 2.98.0: the Export video panel as it opens over a replay, both screens (ex_comma.png, ex_tablet.png). PIC_OUT=dir. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
class ReplayExportPicTest {
  private val out = System.getProperty("picOut") ?: "/tmp"
  private fun save(b: Bitmap, name: String) = FileOutputStream(File(out, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

  private val comma = listOf(
    "path" to "Path", "lane_lines" to "Lane lines and road edges", "markers" to "Lead car and stop markers", "alerts" to "Alerts",
    "border" to "Border").map { (k, l) -> JSONObject().put("key", k).put("label", l).put("group", "Road").put("on", true) } +
    listOf("max_speed" to "Set speed", "speed_limit" to "Speed limit", "steering_wheel" to "Steering wheel",
      "driver_monitor" to "Driver monitoring", "torque_bar" to "Torque bar", "model_confidence" to "Model confidence",
      "conditional_mode" to "CEM and driving mode", "following_distance" to "Following distance", "pip_left" to "Adj Spot Camera",
      "driving_mode_descriptions" to "Driving Mode Descriptions", "clock" to "Clock", "stopped_timer" to "Stopped timer",
      "weather" to "Weather", "nav_card" to "Turn-by-turn", "nav_chip" to "Nav indicator", "rear_fog" to "Rear fog indicator")
      .map { (k, l) -> JSONObject().put("key", k).put("label", l).put("group", "Screen").put("on", k !in setOf("clock", "weather", "stopped_timer", "driving_mode_descriptions")) }

  @Test fun panel() {
    Replay.INSTANCE.update(JSONObject().put("active", true).put("route", "000001c6--8409464079").put("t", 1442.0).put("dur", 2280.0)
      .put("first", 0).put("paused", true).put("wall0", 1_797_555_600.0))
    val act = Robolectric.buildActivity(MainActivity::class.java).get()
    val dp = act.resources.displayMetrics.density
    val w = (760 * dp).toInt(); val h = (828 * dp).toInt()
    for (screen in listOf("comma", "tablet")) {
      val p = ExportPanel(act)
      p.comma(comma)
      p.showScreen(screen)
      ShadowLooper.idleMainLooper()
      p.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
      p.layout(0, 0, w, h)
      val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
      p.draw(Canvas(b))
      val sw = (1472 * dp).toInt(); val sh = (920 * dp).toInt()
      val s = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
      val c = Canvas(s)
      c.drawColor(Color.rgb(13, 16, 20))
      c.drawBitmap(b, (sw - w) / 2f, (sh - h) / 2f, null)
      save(s, "ex_$screen.png")
    }
  }
}
