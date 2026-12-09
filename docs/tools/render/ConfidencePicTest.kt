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
 * 2.93.0: the Model confidence widget in its three looks and five states (conf_<look>_<state>.png, transparent, at
 * 100 % on this tablet's density) and the screen editor with it picked (editor_confidence_<look>.png). PIC_OUT=dir.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
class ConfidencePicTest {
  private val out = System.getProperty("picOut") ?: "/tmp"
  private fun save(b: Bitmap, name: String) = FileOutputStream(File(out, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

  @Test fun looks() {
    val ctx = RuntimeEnvironment.getApplication()
    val dp = ctx.resources.displayMetrics.density
    val painter = ConfidencePaint(dp)
    val states = listOf("hi" to 0.92f, "mid" to 0.38f, "lo" to 0.12f, "off" to 0f, "over" to 0.74f)
    for ((style, _) in ConfidenceStyle.ALL) {
      val (bw, bh) = ConfidenceStyle.size(style)
      for ((lv, v) in states) {
        val b = Bitmap.createBitmap((bw * dp).toInt(), (bh * dp).toInt(), Bitmap.Config.ARGB_8888)
        val (top, bottom) = ConfidenceView.COLOURS.getValue(lv)
        painter.draw(Canvas(b), style, b.width.toFloat(), b.height.toFloat(), lv, v, top, bottom)
        save(b, "conf_${style}_$lv.png")
      }
    }
  }

  @Test fun editor() {
    val ctx = RuntimeEnvironment.getApplication()
    for ((style, _) in ConfidenceStyle.ALL) {
      ConfidenceStyle.set(ctx, style)
      val root = FrameLayout(ctx)
      val hud = HudLayout(ctx)
      val v = ConfidenceView(ctx); v.id = R.id.confidence; root.addView(v, FrameLayout.LayoutParams(-2, -2))
      root.measure(View.MeasureSpec.makeMeasureSpec(2944, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1840, View.MeasureSpec.EXACTLY))
      root.layout(0, 0, 2944, 1840)
      hud.apply(root)
      val e = HudEditor(ctx, root, hud, { kotlin.Unit }, { kotlin.Unit })
      val f = HudEditor::class.java.getDeclaredField("selected"); f.isAccessible = true; f.set(e, hud.items.first { it.key == "confidence" })
      val t = HudEditor::class.java.getDeclaredField("tab"); t.isAccessible = true; t.setInt(e, 1)
      val r = HudEditor::class.java.getDeclaredMethod("refresh"); r.isAccessible = true; r.invoke(e)
      e.measure(View.MeasureSpec.makeMeasureSpec(2944, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1840, View.MeasureSpec.EXACTLY))
      e.layout(0, 0, 2944, 1840)
      val b = Bitmap.createBitmap(2944, 1840, Bitmap.Config.ARGB_8888)
      e.draw(Canvas(b))
      save(b, "editor_confidence_$style.png")
    }
    ConfidenceStyle.set(ctx, ConfidenceStyle.RING)
  }
}
