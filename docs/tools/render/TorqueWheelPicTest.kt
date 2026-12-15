package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * 2.95.0: the torque wheel in five moments (tw_<n>.png, transparent, at its 120 dp on this tablet's density, and at
 * 2x for a close look: tw_<n>_big.png), the plain button for comparison (tw_plain.png), and the screen editor with
 * the wheel picked (editor_wheel.png). PIC_OUT=dir.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
class TorqueWheelPicTest {
  private val out = System.getProperty("picOut") ?: "/tmp"
  private fun save(b: Bitmap, name: String) = FileOutputStream(File(out, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
  private val green = Color.rgb(22, 127, 64)

  @Test fun states() {
    val dp = RuntimeEnvironment.getApplication().resources.displayMetrics.density
    val looks = listOf(
      TorqueWheelLook(420f, 420f, 610f, 2250, -12f, green, true),
      TorqueWheelLook(-2140f, -2250f, -2190f, 2250, 95f, green, true),
      TorqueWheelLook(-2250f, -2250f, -2250f, 2250, 160f, Color.rgb(10, 186, 181), true),
      TorqueWheelLook(1180f, 1180f, 1320f, 2250, -60f, Color.rgb(218, 111, 37), true),
      TorqueWheelLook(0f, 0f, null, 2250, 0f, null, false),
      TorqueWheelLook(-1690f, -1690f, -1800f, 2250, 70f, green, true, hub = "pct"),
    )
    for ((i, look) in looks.withIndex()) {
      for ((suffix, scale) in listOf("" to 1f, "_big" to 2f)) {
        val px = (120 * dp * scale).toInt()
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        TorqueWheelPaint().draw(Canvas(b), px.toFloat(), px / 2f, px / 2f, look)
        save(b, "tw_$i$suffix.png")
      }
    }
  }

  @Test fun plain() {
    val ctx = RuntimeEnvironment.getApplication()
    ctx.getSharedPreferences(TorqueWheelSettings.PREFS, 0).edit().putBoolean("on", false).commit()
    TorqueWheelSettings.forget()
    val t = Telemetry(); t.applyParams(JSONObject("""{"p": {}, "m": {}, "i": {"epsMax": 2250}}""")); t.setStarted(true)
    t.ui = UiSettings(ctx); t.setEnabled(true); t.setEngageable(true)
    val v = WheelButton(ctx, null); v.t = t
    val px = (120 * ctx.resources.displayMetrics.density).toInt()
    v.measure(View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY))
    v.layout(0, 0, px, px)
    val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    v.draw(Canvas(b))
    save(b, "tw_plain.png")
    ctx.getSharedPreferences(TorqueWheelSettings.PREFS, 0).edit().clear().commit()
    TorqueWheelSettings.forget()
  }

  @Test fun editor() {
    val ctx = RuntimeEnvironment.getApplication()
    val root = FrameLayout(ctx)
    val hud = HudLayout(ctx)
    val ov = OverlayView(ctx, null); ov.id = R.id.overlay
    val t = Telemetry(); t.applyParams(JSONObject("""{"p": {}, "m": {}, "i": {"epsMax": 2250}}""")); t.ui = UiSettings(ctx)
    ov.t = t
    root.addView(ov, FrameLayout.LayoutParams(-1, -1))
    val px = (120 * ctx.resources.displayMetrics.density).toInt()
    val v = WheelButton(ctx, null); v.id = R.id.wheel; v.t = t; root.addView(v, FrameLayout.LayoutParams(px, px))
    root.measure(View.MeasureSpec.makeMeasureSpec(2944, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1840, View.MeasureSpec.EXACTLY))
    root.layout(0, 0, 2944, 1840)
    hud.apply(root)
    val e = HudEditor(ctx, root, hud, { kotlin.Unit }, { kotlin.Unit })
    root.addView(e, FrameLayout.LayoutParams(-1, -1))           // as MainActivity does: the wheel then shows its sample
    val f = HudEditor::class.java.getDeclaredField("selected"); f.isAccessible = true; f.set(e, hud.items.first { it.key == "wheel" })
    val tab = HudEditor::class.java.getDeclaredField("tab"); tab.isAccessible = true; tab.setInt(e, 1)
    val r = HudEditor::class.java.getDeclaredMethod("refresh"); r.isAccessible = true; r.invoke(e)
    e.measure(View.MeasureSpec.makeMeasureSpec(2944, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1840, View.MeasureSpec.EXACTLY))
    e.layout(0, 0, 2944, 1840)
    val b = Bitmap.createBitmap(2944, 1840, Bitmap.Config.ARGB_8888)
    e.draw(Canvas(b))
    save(b, "editor_wheel.png")
    val content = android.widget.LinearLayout(ctx).also { it.orientation = android.widget.LinearLayout.VERTICAL; it.setBackgroundColor(Color.rgb(16, 18, 22)) }
    root.addView(content, FrameLayout.LayoutParams(-1, -2))
    TorqueWheelPanel.build(content, CarUi(ctx, false), {})
    val w = (300 * ctx.resources.displayMetrics.density).toInt()
    content.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
    content.layout(0, 0, w, content.measuredHeight)
    val pb = Bitmap.createBitmap(w, content.measuredHeight, Bitmap.Config.ARGB_8888)
    content.draw(Canvas(pb))
    save(pb, "panel_wheel.png")
  }
}
