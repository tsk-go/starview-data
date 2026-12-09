package com.starpilot.starview

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 2.93.0: "Model confidence" - the comma four's confidence ball (how sure the driving model is of the road), as a
 * screen-editor widget the tablet draws its own way (owner, Dec 9: the ball "is too tiny and it doesn't look good";
 * "a toggle in the cards ... so I can reposition it resize it like the rest of them").
 *
 * The comma works out what its rail ball shows and sends it in the "i" block (openpilot starview/confidence.py, patch 92):
 * confLv - "hi" green (sure), "mid" yellow, "lo" red (very unsure), "off" grey (openpilot not steering), "over" white
 * (the driver overrides), "" no drive - and conf, 0 - 1. The colours are the comma's (mici's confidence_colors, top and
 * bottom of the ball). Three looks, picked in the widget's Edit tab ([ConfidencePanel], kept in [ConfidenceStyle]):
 *  - Ring: a dark disc, a ring filling clockwise from the top with the value, the % in the middle;
 *  - Card: like the MAX card - MODEL, the %, a bar;
 *  - Meter: a pill whose light rises with the value, a glowing head at its top (the comma's moving ball as a gauge).
 * The value glides between the comma's updates (it sends them twice a second at most) and a new colour fades in over
 * 0.36 s, as on the comma. Nothing shows without a drive - except in the screen editor, which shows a sample to place.
 */
class ConfidenceView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
  private val dp = ctx.resources.displayMetrics.density
  private val painter = ConfidencePaint(dp)
  private var version = -1
  private var shownLv = ""
  private var shown = 0f
  private var lastMs = 0L
  private var fromTop = 0; private var fromBottom = 0
  private var fadeStart = 0L

  init { ConfidenceStyle.load(ctx) }

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    val (w, h) = ConfidenceStyle.size(ConfidenceStyle.style)
    setMeasuredDimension(resolveSize((w * dp).roundToInt(), widthMeasureSpec), resolveSize((h * dp).roundToInt(), heightMeasureSpec))
  }

  private fun telemetry(): Telemetry? = (parent as? ViewGroup)?.findViewById<OverlayView>(R.id.overlay)?.t

  private fun editorOpen(): Boolean {
    val p = parent as? ViewGroup ?: return false
    return (0 until p.childCount).any { p.getChildAt(it) is HudEditor }
  }

  override fun onDraw(c: Canvas) {
    if (version != ConfidenceStyle.version) {            // a new look: its own size
      version = ConfidenceStyle.version
      requestLayout()
    }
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
    painter.draw(c, ConfidenceStyle.style, width.toFloat(), height.toFloat(), lv, shown, top, bottom)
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

/** The widget's look (Edit tab), kept in prefs "starview_confidence". */
object ConfidenceStyle {
  const val RING = "ring"
  const val CARD = "card"
  const val METER = "meter"
  val ALL = listOf(RING to "Ring", CARD to "Card", METER to "Meter")
  var style = RING
    private set
  /** bumped on every change: the widget re-measures */
  var version = 0
    private set
  private var loaded = false

  /** size at 100 % (dp) */
  fun size(style: String): Pair<Int, Int> = when (style) {
    CARD -> 96 to 112
    METER -> 40 to 240
    else -> 96 to 96
  }

  fun load(ctx: Context) {
    if (loaded) return
    loaded = true
    val s = runCatching { ctx.getSharedPreferences("starview_confidence", Context.MODE_PRIVATE).getString("style", RING) }.getOrNull()
    style = if (ALL.any { it.first == s }) s!! else RING
  }

  fun set(ctx: Context, s: String) {
    if (ALL.none { it.first == s }) return
    style = s; version++; loaded = true
    runCatching { ctx.getSharedPreferences("starview_confidence", Context.MODE_PRIVATE).edit().putString("style", s).apply() }
  }
}

/** Draws one look at any size (the editor's preview and the tests use it too). */
class ConfidencePaint(private val dp: Float) {
  private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
  private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).also { it.style = Paint.Style.STROKE }
  private val text = Paint(Paint.ANTI_ALIAS_FLAG).also { it.typeface = Typeface.DEFAULT_BOLD; it.textAlign = Paint.Align.CENTER }
  private val box = RectF()
  private val m = Matrix()

  fun draw(c: Canvas, style: String, w: Float, h: Float, lv: String, value: Float, top: Int, bottom: Int) {
    val (bw, bh) = ConfidenceStyle.size(style)
    val k = min(w / (bw * dp), h / (bh * dp))           // drawn in the look's own dp, whatever the view's size
    c.save()
    c.translate((w - bw * dp * k) / 2, (h - bh * dp * k) / 2)
    c.scale(k * dp, k * dp)
    val on = lv != "off"
    when (style) {
      ConfidenceStyle.CARD -> card(c, on, value, top, bottom)
      ConfidenceStyle.METER -> meter(c, on, value, top, bottom)
      else -> ring(c, on, value, top, bottom)
    }
    c.restore()
  }

  private fun background(c: Canvas, r: RectF, radius: Float) {
    fill.shader = null; fill.maskFilter = null; fill.color = Color.argb(166, 0, 0, 0)
    c.drawRoundRect(r, radius, radius, fill)
    stroke.shader = null; stroke.maskFilter = null; stroke.strokeWidth = 1f; stroke.color = Color.argb(51, 255, 255, 255)
    c.drawRoundRect(r, radius, radius, stroke)
  }

  private fun glow(alpha: Int, colour: Int, blur: Float) {
    stroke.shader = null; fill.shader = null
    stroke.color = Color.argb(alpha, Color.red(colour), Color.green(colour), Color.blue(colour))
    fill.color = stroke.color
    val mf = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
    stroke.maskFilter = mf; fill.maskFilter = mf
  }

  private fun plain() { stroke.maskFilter = null; fill.maskFilter = null }

  private fun percent(c: Canvas, on: Boolean, value: Float, cx: Float, base: Float, size: Float, top: Int, bottom: Int) {
    text.textSize = size
    if (!on) {
      text.shader = null; text.color = Color.rgb(150, 150, 150)
      c.drawText("—", cx, base, text)
      return
    }
    val num = "${(value * 100).roundToInt()}"
    text.shader = LinearGradient(0f, base - size * 0.75f, 0f, base, top, bottom, Shader.TileMode.CLAMP)
    val small = size * 0.45f
    val wn = text.measureText(num)
    text.textSize = small; val wp = text.measureText("%"); text.textSize = size
    val x0 = cx - (wn + wp) / 2
    text.textAlign = Paint.Align.LEFT
    c.drawText(num, x0, base, text)
    text.textSize = small
    c.drawText("%", x0 + wn, base, text)
    text.textAlign = Paint.Align.CENTER; text.shader = null
  }

  private fun label(c: Canvas, s: String, cx: Float, base: Float, size: Float) {
    text.shader = null; text.color = Color.rgb(166, 166, 166); text.textSize = size; text.letterSpacing = 0.08f
    c.drawText(s, cx, base, text)
    text.letterSpacing = 0f
  }

  /** 96 x 96: a dark disc, the ring filling clockwise from the top, the % inside */
  private fun ring(c: Canvas, on: Boolean, value: Float, top: Int, bottom: Int) {
    val cx = 48f; val cy = 48f
    box.set(0.5f, 0.5f, 95.5f, 95.5f)
    background(c, box, 47.5f)
    val r = 37f; val sw = 8f
    box.set(cx - r, cy - r, cx + r, cy + r)
    stroke.shader = null; stroke.strokeWidth = sw; stroke.strokeCap = Paint.Cap.ROUND; stroke.color = Color.argb(46, 255, 255, 255)
    c.drawArc(box, 0f, 360f, false, stroke)
    if (on && value > 0.005f) {
      val sweep = 360f * value
      glow(150, bottom, 5f); stroke.strokeWidth = sw * 1.5f
      c.drawArc(box, -90f, sweep, false, stroke)
      plain(); stroke.strokeWidth = sw
      val cap = Math.toDegrees((sw / 2 / r).toDouble()).toFloat()
      val g = SweepGradient(cx, cy, intArrayOf(bottom, top, top), floatArrayOf(0f, ((sweep + 2 * cap) / 360f).coerceAtMost(1f), 1f))
      m.setRotate(-90f - cap, cx, cy); g.setLocalMatrix(m)
      stroke.shader = g
      c.drawArc(box, -90f, sweep, false, stroke)
      stroke.shader = null
      val a = Math.toRadians((-90f + sweep).toDouble())       // a light at the head
      fill.shader = null; fill.color = Color.argb(225, 255, 255, 255)
      c.drawCircle(cx + r * kotlin.math.cos(a).toFloat(), cy + r * kotlin.math.sin(a).toFloat(), sw * 0.28f, fill)
    }
    percent(c, on, value, cx, cy + 9f, 27f, top, bottom)
    label(c, "MODEL", cx, cy + 24f, 9f)
  }

  /** 96 x 112: MODEL, the %, a bar - like the MAX card */
  private fun card(c: Canvas, on: Boolean, value: Float, top: Int, bottom: Int) {
    box.set(0.5f, 0.5f, 95.5f, 111.5f)
    background(c, box, 18f)
    label(c, "MODEL", 48f, 27f, 13f)
    percent(c, on, value, 48f, 72f, 36f, top, bottom)
    val x0 = 16f; val x1 = 80f; val y = 90f
    box.set(x0, y - 3f, x1, y + 3f)
    fill.shader = null; fill.maskFilter = null; fill.color = Color.argb(46, 255, 255, 255)
    c.drawRoundRect(box, 3f, 3f, fill)
    if (on && value > 0.005f) {
      box.set(x0, y - 3f, x0 + (x1 - x0) * value, y + 3f)
      glow(150, bottom, 4f); c.drawRoundRect(box, 3f, 3f, fill); plain()
      fill.shader = LinearGradient(x0, 0f, x1, 0f, bottom, top, Shader.TileMode.CLAMP)
      c.drawRoundRect(box, 3f, 3f, fill)
      fill.shader = null
    }
  }

  /** 40 x 240: a pill whose light rises with the value, a glowing head at its top */
  private fun meter(c: Canvas, on: Boolean, value: Float, top: Int, bottom: Int) {
    box.set(0.5f, 0.5f, 39.5f, 239.5f)
    background(c, box, 19.5f)
    val x = 20f; val w = 8f; val y0 = 22f; val y1 = 218f
    box.set(x - w / 2, y0, x + w / 2, y1)
    fill.shader = null; fill.maskFilter = null; fill.color = Color.argb(46, 255, 255, 255)
    c.drawRoundRect(box, w / 2, w / 2, fill)
    if (!on) {
      fill.color = Color.rgb(90, 90, 90)
      c.drawCircle(x, y1 - w / 2, 7f, fill)
      return
    }
    val yt = y1 - (y1 - y0) * value
    box.set(x - w / 2, yt, x + w / 2, y1)
    glow(150, bottom, 6f); c.drawRoundRect(box, w / 2, w / 2, fill); plain()
    fill.shader = LinearGradient(0f, yt, 0f, y1, top, bottom, Shader.TileMode.CLAMP)
    c.drawRoundRect(box, w / 2, w / 2, fill)
    fill.shader = null
    glow(170, top, 6f); c.drawCircle(x, yt, 11f, fill); plain()
    fill.color = top; c.drawCircle(x, yt, 8f, fill)
    fill.color = Color.WHITE; c.drawCircle(x, yt, 3.5f, fill)
  }
}
