package com.starpilot.starview

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 2.93.0: "Model confidence" - the comma four's confidence ball (how sure the driving model is of the road), as a
 * screen-editor widget drawn the tablet's way (owner, Dec 9: the ball "is too tiny and it doesn't look good"; "a toggle
 * in the cards ... so I can reposition it resize it like the rest of them"; of the mock-ups, the smooth bar: "Number 4
 * is looking great build it").
 *
 * The comma works out what its rail ball shows and sends it in the "i" block (openpilot starview/confidence.py, patch 92):
 * confLv - "hi" green (sure), "mid" yellow, "lo" red (very unsure), "off" grey (openpilot not steering), "over" white
 * (the driver overrides), "" no drive - and conf, 0 - 1. The colours are the comma's (mici's confidence_colors, the top
 * and bottom of its ball). The look: a dark pill (the cards' own), MODEL, one smooth bar filling with the value - from
 * the ball's bottom colour to its top colour, glowing, a light at its end - with marks where the colour changes (20 %
 * and 50 %), and the % on the right. The value glides between the comma's updates (twice a second at most) and a new
 * colour fades in over 0.36 s, as on the comma. Nothing shows without a drive, except in the screen editor, which shows
 * a sample to place.
 */
class ConfidenceView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
  private val dp = ctx.resources.displayMetrics.density
  private val painter = ConfidencePaint(dp)
  private var shownLv = ""
  private var shown = 0f
  private var lastMs = 0L
  private var fromTop = 0; private var fromBottom = 0
  private var fadeStart = 0L

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    setMeasuredDimension(resolveSize((ConfidencePaint.W * dp).roundToInt(), widthMeasureSpec),
                         resolveSize((ConfidencePaint.H * dp).roundToInt(), heightMeasureSpec))
  }

  private fun telemetry(): Telemetry? = (parent as? ViewGroup)?.findViewById<OverlayView>(R.id.overlay)?.t

  private fun editorOpen(): Boolean {
    val p = parent as? ViewGroup ?: return false
    return (0 until p.childCount).any { p.getChildAt(it) is HudEditor }
  }

  override fun onDraw(c: Canvas) {
    val now = SystemClock.uptimeMillis()
    val dt = if (lastMs == 0L) 0f else ((now - lastMs) / 1000f).coerceIn(0f, 0.5f)
    lastMs = now
    val t = telemetry()
    var lv = if (t != null && t.started) t.info["confLv"] as? String ?: "" else ""
    var target = (t?.info?.get("conf") as? Number)?.toFloat()
    if (lv.isEmpty() && editorOpen()) { lv = "hi"; target = 0.86f }   // the editor: a sample to place and size
    if (lv.isEmpty()) {
      shownLv = ""; shown = 0f
      postInvalidateDelayed(250)
      return
    }
    // the value glides to the comma's (sent twice a second at most); a new colour fades in over 0.36 s
    val goal = target?.coerceIn(0f, 1f) ?: 0f
    shown += (goal - shown) * min(1f, dt / 0.25f)
    if (lv != shownLv) {
      val (top, bottom) = colours(shownLv, now)
      fromTop = top; fromBottom = bottom; fadeStart = if (shownLv.isEmpty()) 0L else now
      shownLv = lv
    }
    val (top, bottom) = colours(lv, now)
    painter.draw(c, width.toFloat(), height.toFloat(), lv, shown, top, bottom)
    val moving = kotlin.math.abs(goal - shown) > 0.002f || now - fadeStart < FADE_MS
    if (moving) postInvalidateOnAnimation() else postInvalidateDelayed(100)
  }

  /** the level's colours now: the fade from the last ones while it runs */
  private fun colours(lv: String, now: Long): Pair<Int, Int> {
    val (top, bottom) = COLOURS[lv] ?: COLOURS.getValue("off")
    val u = if (fadeStart == 0L) 1f else ((now - fadeStart) / FADE_MS.toFloat()).coerceIn(0f, 1f)
    if (u >= 1f) return top to bottom
    val s = u * u * (3 - 2 * u)
    return mix(fromTop, top, s) to mix(fromBottom, bottom, s)
  }

  companion object {
    const val FADE_MS = 360L
    /** mici's confidence_colors: (top, bottom) of the comma's ball */
    val COLOURS = mapOf(
      "hi" to (Color.rgb(0, 255, 204) to Color.rgb(0, 255, 38)),
      "mid" to (Color.rgb(255, 200, 0) to Color.rgb(255, 115, 0)),
      "lo" to (Color.rgb(255, 0, 21) to Color.rgb(255, 0, 89)),
      "over" to (Color.WHITE to Color.rgb(82, 82, 82)),
      "off" to (Color.rgb(50, 50, 50) to Color.rgb(13, 13, 13)),
    )

    fun mix(a: Int, b: Int, u: Float): Int = Color.rgb(
      (Color.red(a) + (Color.red(b) - Color.red(a)) * u).roundToInt(),
      (Color.green(a) + (Color.green(b) - Color.green(a)) * u).roundToInt(),
      (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * u).roundToInt())
  }
}

/** Draws the bar at any size (the widget, the editor's preview and the tests). */
class ConfidencePaint(private val dp: Float) {
  private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
  private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).also { it.style = Paint.Style.STROKE }
  private val text = Paint(Paint.ANTI_ALIAS_FLAG).also { it.typeface = Typeface.DEFAULT_BOLD }
  private val box = RectF()

  companion object {
    /** size at 100 % (dp) */
    const val W = 236f
    const val H = 56f
    private const val X0 = 22f      // the bar
    private const val X1 = 160f
    private const val YC = 36f
    private const val TH = 10f
    /** where the comma's colour changes: red below 20 %, yellow below 50 %, green above */
    val MARKS = floatArrayOf(0.2f, 0.5f)
  }

  fun draw(c: Canvas, w: Float, h: Float, lv: String, value: Float, top: Int, bottom: Int) {
    val k = min(w / (W * dp), h / (H * dp))              // drawn in its own dp, whatever the view's size
    c.save()
    c.translate((w - W * dp * k) / 2, (h - H * dp * k) / 2)
    c.scale(k * dp, k * dp)
    // the cards' pill
    box.set(0.5f, 0.5f, W - 0.5f, H - 0.5f)
    plain(); fill.color = Color.argb(166, 0, 0, 0)
    c.drawRoundRect(box, H / 2, H / 2, fill)
    stroke.strokeWidth = 1f; stroke.color = Color.argb(51, 255, 255, 255)
    c.drawRoundRect(box, H / 2, H / 2, stroke)
    text.shader = null; text.color = Color.rgb(166, 166, 166); text.textSize = 8.5f; text.letterSpacing = 0.08f
    text.textAlign = Paint.Align.LEFT
    c.drawText("MODEL", X0, 22f, text)
    text.letterSpacing = 0f
    // the track and the marks
    box.set(X0, YC - TH / 2, X1, YC + TH / 2)
    fill.color = Color.argb(35, 255, 255, 255)
    c.drawRoundRect(box, TH / 2, TH / 2, fill)
    stroke.strokeWidth = 1.5f; stroke.color = Color.argb(70, 255, 255, 255)
    for (m in MARKS) {
      val x = X0 + (X1 - X0) * m
      c.drawLine(x, YC - TH / 2 - 4f, x, YC + TH / 2 + 4f, stroke)
    }
    val on = lv != "off"
    if (on) {
      val xe = X0 + (X1 - X0) * value.coerceIn(0.04f, 1f)
      box.set(X0, YC - TH / 2, xe, YC + TH / 2)
      glow(150, bottom, 4f); Fresh.roundRect(c, box, TH / 2, TH / 2, fill); plain()
      fill.shader = LinearGradient(X0, 0f, xe, 0f, bottom, top, Shader.TileMode.CLAMP)
      c.drawRoundRect(box, TH / 2, TH / 2, fill)
      fill.shader = null
      glow(170, top, 5f); c.drawCircle(xe - TH / 2, YC, 9f, fill); plain()       // the light at its end
      fill.color = Color.WHITE; c.drawCircle(xe - TH / 2, YC, 3.5f, fill)
    }
    // the %
    text.textAlign = Paint.Align.RIGHT; text.textSize = 19f
    if (on) {
      text.color = top
      c.drawText("${(value * 100).roundToInt()}%", W - 18f, 40f, text)
    } else {
      text.color = Color.rgb(150, 150, 150)
      c.drawText("—", W - 18f, 40f, text)
    }
    c.restore()
  }

  private fun glow(alpha: Int, colour: Int, blur: Float) {
    fill.shader = null
    fill.color = Color.argb(alpha, Color.red(colour), Color.green(colour), Color.blue(colour))
    fill.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
  }

  private fun plain() { fill.maskFilter = null; fill.shader = null }
}
