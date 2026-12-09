package com.starpilot.starview

import android.content.Context
import android.graphics.Canvas
import android.view.View
import android.widget.LinearLayout

/**
 * 2.93.0: the screen editor's Edit tab for "Model confidence" ([ConfidenceView]), through HudEditor.hybOwnPanel: under
 * the size, a picture of the bar sure, unsure and very unsure and what the colours mean; then the editor's usual
 * position and screen controls.
 */
object ConfidencePanel {
  fun build(content: LinearLayout, ui: CarUi, @Suppress("UNUSED_PARAMETER") refresh: () -> Unit) {
    val ctx = content.context
    content.addView(ui.header("What it shows"))
    content.addView(Swatch(ctx), LinearLayout.LayoutParams(-1, ui.dp(170)).also { it.bottomMargin = ui.dp(4) })
    content.addView(ui.note("How sure the driving model is of the road, as on the comma's own screen: green sure, yellow " +
      "unsure, red very unsure (the marks show where the colour changes); grey while openpilot isn't steering, white " +
      "while you override. Shows while driving."))
  }

  /** the bar sure / unsure / very unsure, one under the other */
  class Swatch(ctx: Context) : View(ctx) {
    private val dp = ctx.resources.displayMetrics.density
    private val painter = ConfidencePaint(dp)
    private val samples = listOf("hi" to 0.92f, "mid" to 0.38f, "lo" to 0.12f)

    override fun onDraw(c: Canvas) {
      val row = height / 3f
      val k = minOf(row / (ConfidencePaint.H * dp) * 0.92f, width / (ConfidencePaint.W * dp), 1f)
      val w = ConfidencePaint.W * dp * k; val h = ConfidencePaint.H * dp * k
      for ((i, s) in samples.withIndex()) {
        val (top, bottom) = ConfidenceView.COLOURS.getValue(s.first)
        c.save()
        c.translate((width - w) / 2, i * row + (row - h) / 2)
        painter.draw(c, w, h, s.first, s.second, top, bottom)
        c.restore()
      }
    }
  }
}
