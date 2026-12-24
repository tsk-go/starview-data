package com.starpilot.starview

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Galaxy's mark for an advanced setting since StarPilot's Dec 23 update (upstream `3004787aa2` "Match Galaxy Advanced
 * controls with a subtle animated sliders icon"; galaxy.css `.gx-setting-level`), in place of the "Adv" text: three
 * slider lines with their knobs (a 16 x 16 outline, stroke 1.45), shown through a band of purple, blue and a white
 * glint that drifts across it every 5.6 s (`gx-advanced-flow`: a 110 degree gradient three icons wide, slid from
 * -200 % to 0 of the icon). With the system's animations off it stands still where Galaxy's stands (-75 %).
 * [solid]: one plain colour and no motion, as in Galaxy's Simple / Advanced switch (`background: currentColor`).
 */
class AdvIcon(private val sizePx: Int, private val solid: Int? = null) : Drawable(), Runnable {
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
  }
  private val path = Path()
  private val local = Matrix()
  private var shader: LinearGradient? = null
  private var builtFor = -1f

  override fun getIntrinsicWidth() = sizePx
  override fun getIntrinsicHeight() = sizePx

  private fun build(w: Float) {
    if (w == builtFor) return
    builtFor = w
    val s = w / 16f
    path.reset()
    // M1.5 3.5h8m3 0h2 M1.5 8h2m3 0h8 m-13 4.5h7m3 0h3
    fun line(x0: Float, x1: Float, y: Float) { path.moveTo(x0 * s, y * s); path.lineTo(x1 * s, y * s) }
    line(1.5f, 9.5f, 3.5f); line(12.5f, 14.5f, 3.5f)
    line(1.5f, 3.5f, 8f); line(6.5f, 14.5f, 8f)
    line(1.5f, 8.5f, 12.5f); line(11.5f, 14.5f, 12.5f)
    path.addCircle(11f * s, 3.5f * s, 1.5f * s, Path.Direction.CW)
    path.addCircle(5f * s, 8f * s, 1.5f * s, Path.Direction.CW)
    path.addCircle(10f * s, 12.5f * s, 1.5f * s, Path.Direction.CW)
    paint.strokeWidth = 1.45f * s
    if (solid != null) {
      paint.shader = null
      paint.color = solid
      return
    }
    // the band: a box 3 icons wide and 1 high, the CSS gradient line through its centre at 110 degrees
    val bw = 3 * w; val bh = w
    val a = Math.toRadians(110.0)
    val dx = sin(a).toFloat(); val dy = (-cos(a)).toFloat()
    val half = (abs(bw * dx) + abs(bh * dy)) / 2
    val cx = bw / 2; val cy = bh / 2
    shader = LinearGradient(cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half, COLORS, STOPS,
      Shader.TileMode.CLAMP)
    paint.shader = shader
  }

  /** where the band starts, in icon widths (Galaxy's translateX of the 3-wide box) */
  private fun offset(): Float {
    if (!moving()) return -0.75f
    val t = (SystemClock.uptimeMillis() % PERIOD_MS).toFloat() / PERIOD_MS
    return -2f + 2f * t
  }

  private fun moving() = solid == null && ValueAnimator.areAnimatorsEnabled()

  override fun draw(canvas: Canvas) {
    val b = bounds
    val w = minOf(b.width(), b.height()).toFloat()
    if (w <= 0f) return
    build(w)
    canvas.save()
    canvas.translate(b.left + (b.width() - w) / 2, b.top + (b.height() - w) / 2)
    shader?.let {
      local.setTranslate(offset() * w, 0f)
      it.setLocalMatrix(local)
    }
    canvas.drawPath(path, paint)
    canvas.restore()
    if (moving() && isVisible) scheduleSelf(this, SystemClock.uptimeMillis() + FRAME_MS)
  }

  override fun run() = invalidateSelf()

  override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
    if (!visible) unscheduleSelf(this)
    return super.setVisible(visible, restart)
  }

  override fun setAlpha(alpha: Int) { paint.alpha = alpha }
  override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
  @Deprecated("Deprecated in Java")
  override fun getOpacity() = PixelFormat.TRANSLUCENT

  companion object {
    const val PERIOD_MS = 5600L
    const val FRAME_MS = 33L
    // galaxy.css: #c3a2ff 20%, #afaaff 32%, #6fdcff 44%, #e0faff 50%, #6fdcff 56%, #afaaff 68%, #c3a2ff 80%
    val COLORS = intArrayOf(Color.parseColor("#c3a2ff"), Color.parseColor("#afaaff"), Color.parseColor("#6fdcff"),
      Color.parseColor("#e0faff"), Color.parseColor("#6fdcff"), Color.parseColor("#afaaff"), Color.parseColor("#c3a2ff"))
    val STOPS = floatArrayOf(.20f, .32f, .44f, .50f, .56f, .68f, .80f)
  }
}
