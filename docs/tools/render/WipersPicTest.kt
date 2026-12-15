package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * 2.94.0: the Wipers pill in its states (wipers_<name>.png, transparent, at 100 % on this tablet's density) and the
 * screen editor with it picked (editor_wipers.png). PIC_OUT=dir.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
class WipersPicTest {
  private val out = System.getProperty("picOut") ?: "/tmp"
  private fun save(b: Bitmap, name: String) = FileOutputStream(File(out, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

  @Test fun states() {
    val dp = RuntimeEnvironment.getApplication().resources.displayMetrics.density
    val painter = WipersPaint(dp)
    val states = listOf(
      "auto_lo" to WipersStatus("auto", "lo", 5, null, 0.17, 0.25, 41.0, null),
      "auto_hi" to WipersStatus("auto", "hi", 6, null, 0.31, 0.25, 60.0, null),
      "auto_single" to WipersStatus("auto", "single", 3, 7.0, 0.09, 0.25, 8.0, null),
      "auto_idle" to WipersStatus("auto", "idle", 0, null, 0.02, 0.25, 0.0, null),
      "auto_stalk" to WipersStatus("auto", "stalk", 0, null, 0.05, 0.25, 41.0, null),
      "watch" to WipersStatus("watch", "watch", 0, null, 0.12, 0.25, 0.0, "single 8s"),
      "watch_lo" to WipersStatus("watch", "watch", 0, null, 0.28, 0.21, 41.0, "lo"),
      "off" to WipersStatus("off", "", 0, null, null, null, null, null))
    for ((name, s) in states) {
      val b = Bitmap.createBitmap((WipersPaint.W * dp).toInt(), (WipersPaint.H * dp).toInt(), Bitmap.Config.ARGB_8888)
      painter.draw(Canvas(b), b.width.toFloat(), b.height.toFloat(), s, WipersPaint.bladeAngle(s, 300L), false, "")
      save(b, "wipers_$name.png")
    }
    val b = Bitmap.createBitmap((WipersPaint.W * dp).toInt(), (WipersPaint.H * dp).toInt(), Bitmap.Config.ARGB_8888)
    val s = WipersStatus.SAMPLE
    painter.draw(Canvas(b), b.width.toFloat(), b.height.toFloat(), s, WipersPaint.bladeAngle(s, 300L), true, "Wiped")
    save(b, "wipers_tapped.png")
  }

  @Test fun editor() {
    val ctx = RuntimeEnvironment.getApplication()
    WipersSettings.apply(org.json.JSONObject("""{"mode": "auto", "sens": 6, "rear": 4, "stopSlow": true, "hwyFast": true, "max": "hi", "tap": true}"""))
    val root = FrameLayout(ctx)
    val hud = HudLayout(ctx)
    val v = WipersView(ctx); v.id = R.id.wipers; root.addView(v, FrameLayout.LayoutParams(-2, -2))
    root.measure(View.MeasureSpec.makeMeasureSpec(2944, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1840, View.MeasureSpec.EXACTLY))
    root.layout(0, 0, 2944, 1840)
    hud.apply(root)
    val e = HudEditor(ctx, root, hud, { kotlin.Unit }, { kotlin.Unit })
    val f = HudEditor::class.java.getDeclaredField("selected"); f.isAccessible = true; f.set(e, hud.items.first { it.key == "wipers" })
    val t = HudEditor::class.java.getDeclaredField("tab"); t.isAccessible = true; t.setInt(e, 1)
    val r = HudEditor::class.java.getDeclaredMethod("refresh"); r.isAccessible = true; r.invoke(e)
    for ((i, h) in listOf(1840, 4200).withIndex()) {
      e.measure(View.MeasureSpec.makeMeasureSpec(2944, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
      e.layout(0, 0, 2944, h)
      val b = Bitmap.createBitmap(2944, h, Bitmap.Config.ARGB_8888)
      e.draw(Canvas(b))
      save(b, if (i == 0) "editor_wipers.png" else "editor_wipers_long.png")
    }
  }
}
