package com.starpilot.starview

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 2.93.0: the screen editor's Edit tab for "Model confidence" ([ConfidenceView]), through HudEditor.hybOwnPanel: under
 * the size, its look - Ring, Card or Meter - with a picture of the chosen one sure, unsure and very unsure; then the
 * editor's usual position and screen controls. A change shows on the screen at once and is kept ([ConfidenceStyle]).
 */
object ConfidencePanel {
  fun build(content: LinearLayout, ui: CarUi, refresh: () -> Unit) {
    val ctx = content.context
    ConfidenceStyle.load(ctx)
    content.addView(ui.header("Look"))
    val line = LinearLayout(ctx).also { it.orientation = LinearLayout.HORIZONTAL }
    for ((k, pair) in ConfidenceStyle.ALL.withIndex()) {
      val (key, name) = pair
      val lp = LinearLayout.LayoutParams(0, ui.dp(54), 1f)
      if (k > 0) lp.marginStart = ui.dp(8)
      line.addView(chip(ctx, ui, name, key == ConfidenceStyle.style) { ConfidenceStyle.set(ctx, key); refresh() }, lp)
    }
    content.addView(line, LinearLayout.LayoutParams(-1, -2).also { it.bottomMargin = ui.dp(8) })
    content.addView(Swatch(ctx), LinearLayout.LayoutParams(-1, ui.dp(if (ConfidenceStyle.style == ConfidenceStyle.METER) 200 else 132))
      .also { it.bottomMargin = ui.dp(4) })
    content.addView(ui.note("How sure the driving model is of the road, as on the comma's own screen: green sure, yellow " +
      "unsure, red very unsure; grey while openpilot isn't steering, white while you override. Shows while driving."))
  }

  private fun chip(ctx: Context, ui: CarUi, name: String, on: Boolean, pick: () -> Unit): View {
    val bg = GradientDrawable()
    bg.setColor(if (on) Color.rgb(34, 52, 72) else Color.rgb(28, 30, 36))
    bg.cornerRadius = ui.dp(12).toFloat()
    if (on) bg.setStroke(ui.dp(3), Color.WHITE) else bg.setStroke(ui.dp(1), Color.argb(90, 255, 255, 255))
    return TextView(ctx).also {
      it.text = if (on) "✓ $name" else name
      it.textSize = 16f; it.typeface = Typeface.DEFAULT_BOLD; it.gravity = Gravity.CENTER
      it.setTextColor(Color.WHITE)
      it.background = bg
      it.setOnClickListener { pick() }
    }
  }

  /** the chosen look, sure / unsure / very unsure, side by side */
  class Swatch(ctx: Context) : View(ctx) {
    private val dp = ctx.resources.displayMetrics.density
    private val painter = ConfidencePaint(dp)
    private val samples = listOf("hi" to 0.92f, "mid" to 0.38f, "lo" to 0.12f)

    override fun onDraw(c: Canvas) {
      val style = ConfidenceStyle.style
      val (bw, bh) = ConfidenceStyle.size(style)
      val k = minOf((height - 8 * dp) / (bh * dp), (width - 4 * 10 * dp) / (3 * bw * dp), 1.25f)
      val w = bw * dp * k; val h = bh * dp * k
      val gap = (width - 3 * w) / 4
      for ((i, s) in samples.withIndex()) {
        val (top, bottom) = ConfidenceView.COLOURS.getValue(s.first)
        c.save()
        c.translate(gap + i * (w + gap), (height - h) / 2)
        painter.draw(c, style, w, h, s.first, s.second, top, bottom)
        c.restore()
      }
    }
  }
}
