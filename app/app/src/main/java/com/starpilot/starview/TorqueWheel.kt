package com.starpilot.starview

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import java.util.Locale
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 2.95.0: the steering wheel button as a torque wheel (owner, Dec 15: "Now that we have 2250 I would like to have a
 * widget that shows me the torque how much torque it's using, maybe redo the steering wheel. make something nice"; of
 * the mock-ups, 4C - the LED rim - with "the center of the steering wheel ... even when it rotates it should still be
 * centered so the numbers in it look nice", in place of the wheel button).
 *
 * A dark steering wheel turns with the steering around a round hub fixed at the centre; the hub's number stays upright.
 * LEDs on the rim, fixed on screen, light from the top toward the side openpilot pushes: blue up to 1500 (stock), amber
 * to 2000, red above - the van's EPS is flashed to 2250. Dim LEDs: what openpilot asked for that the motor is still
 * ramping up to (15 a frame). A white tick: the strongest push of the last 5 s. Small marks at 1500 and 2000. The outer
 * ring is the mode colour the wheel button's circle had (green engaged, teal Always On Lateral, orange experimental,
 * red Traffic Mode, purple Switchback).
 *
 * The numbers: carOutput.actuatorsOutput.torque x 1500 is the command the comma sends (the scale stays 1500 = 1.0),
 * carControl.actuators.torque x 1500 the one asked for. The full scale is the comma's "epsMax" (openpilot patch 101: the
 * drive's limit, 2250 on the flashed Sienna, 1500 on other cars and from older commas).
 *
 * WheelButton.onDraw asks [hybDraw] first (a smali patch in 2.84.1's code, as OverlayView.drawBorder asks StatusEdge);
 * with "Torque on the wheel" off it draws the plain button as before. Its Edit tab: [TorqueWheelPanel].
 */
object TorqueWheel {
  const val STOCK = 1500
  private val painter = TorqueWheelPaint()
  private val states = WeakHashMap<View, TorqueWheelState>()
  private var failed = false

  /** a sample for the screen editor (parked: nothing to show) */
  val SAMPLE = TorqueWheelLook(sent = 1640f, asked = 1800f, peak = 1880f, max = 2250, angle = 38f,
                               mode = Color.rgb(22, 127, 64), steering = true)

  @JvmStatic
  fun hybDraw(v: WheelButton, c: Canvas): Boolean {
    if (failed) return false
    val t = v.t ?: return false
    val s = TorqueWheelSettings.load(v.context)
    if (!s.on) return false
    return try {
      draw(v, c, t, s)
      true
    } catch (e: Throwable) {
      failed = true              // the plain button from now on
      android.util.Log.w("StarView/TorqueWheel", "torque wheel off: $e")
      false
    }
  }

  private fun draw(v: WheelButton, c: Canvas, t: Telemetry, s: TorqueWheelSettings) {
    val now = SystemClock.uptimeMillis()
    val max = epsMax(t)
    val st = states.getOrPut(v) { TorqueWheelState() }
    val steering = t.started && t.latActive
    val sent = if (steering) t.outTorque * STOCK else 0f
    val asked = if (steering) t.actTorque * STOCK else 0f
    val moving = st.update(now, sent, asked, max)
    var look = TorqueWheelLook(st.sent, st.asked, st.peak(), max,
      if (t.s("rotating_wheel")) t.steeringAngleDeg else 0f, modeColor(t), steering, v.isDown(),   // isDown(): 2.84.1's own name (getIsDown is only in our copy)
      s.hub, s.peak, s.ramp, engageable = t.engageable || t.enabled)
    if (!t.started && editorOpen(v)) look = SAMPLE.copy(hub = s.hub, showPeak = s.peak, showRamp = s.ramp)
    val size = min(v.width, v.height).toFloat()
    painter.draw(c, size, v.width / 2f, v.height / 2f, look)
    if (moving) v.postInvalidateOnAnimation()        // the UI tick redraws it 20x a second; smoother while it moves
  }

  /** the comma's full scale ("epsMax", patch 101); 1500 from an older comma */
  fun epsMax(t: Telemetry): Int = (t.info["epsMax"] as? Number)?.toInt()?.takeIf { it in 500..5000 } ?: STOCK

  /** the wheel button's circle colour (WheelButton.onDraw), null where it was the plain dark circle */
  fun modeColor(t: Telemetry): Int? = when {
    t.tBool("simple_mode", false) -> null
    t.mBool("SwitchbackModeEnabled", false) -> Color.rgb(139, 108, 197)
    t.aolEnabled && !t.enabled -> Color.rgb(10, 186, 181)
    t.trafficMode && t.enabled -> Color.rgb(201, 34, 49)
    t.experimentalMode && t.enabled -> Color.rgb(218, 111, 37)
    t.enabled -> Color.rgb(22, 127, 64)
    else -> null
  }

  private fun editorOpen(v: View): Boolean {
    var p = v.parent
    while (p is ViewGroup) {
      if ((0 until p.childCount).any { p.getChildAt(it) is HudEditor }) return true
      p = p.parent
    }
    return false
  }

  /** zone colours: blue up to stock, amber up to the first flash (2000), red above */
  val AQUA = Color.rgb(40, 215, 255)
  val AMBER = Color.rgb(255, 176, 0)
  val RED = Color.rgb(255, 59, 46)
  fun zone(value: Float): Int = when {
    value <= STOCK + 0.5f -> AQUA
    value <= 2000.5f -> AMBER
    else -> RED
  }

  fun number(v: Float): String = String.format(Locale.US, "%,d", abs(v).roundToInt())
}

/** what one frame shows: torque + = left (as openpilot), the angle in degrees + = left */
data class TorqueWheelLook(
  val sent: Float, val asked: Float, val peak: Float?, val max: Int, val angle: Float, val mode: Int?,
  val steering: Boolean, val pressed: Boolean = false, val hub: String = "torque", val showPeak: Boolean = true,
  val showRamp: Boolean = true, val engageable: Boolean = true,
) {
  /** the hub's number and the word under it */
  fun hubText(): Pair<String, String> {
    if (!steering || abs(sent) < 0.5f) return "—" to ""
    val word = if (abs(sent) >= max - 0.5f) "MAX" else if (sent > 0) "LEFT" else "RIGHT"
    return when (hub) {
      "pct" -> "${(abs(sent) / max * 100f).roundToInt()}%" to word
      else -> TorqueWheel.number(sent) to word
    }
  }
}

/** the shown values: glide to the comma's (10 updates a second), the strongest push of the last 5 s */
class TorqueWheelState {
  var sent = 0f; private set
  var asked = 0f; private set
  private var lastMs = 0L
  private val hist = ArrayDeque<Pair<Long, Float>>()

  /** true while the shown values still move */
  fun update(nowMs: Long, sentRaw: Float, askedRaw: Float, max: Int): Boolean {
    val target = sentRaw.coerceIn(-max.toFloat(), max.toFloat())
    val ask = askedRaw.coerceIn(-max.toFloat(), max.toFloat())
    val dt = if (lastMs == 0L) 1f else ((nowMs - lastMs) / 1000f).coerceIn(0f, 0.5f)
    lastMs = nowMs
    val a = min(1f, dt / GLIDE_S)
    sent += (target - sent) * a
    asked += (ask - asked) * a
    if (abs(target - sent) < 1f) sent = target
    if (abs(ask - asked) < 1f) asked = ask
    while (hist.isNotEmpty() && nowMs - hist.first().first > PEAK_MS) hist.removeFirst()
    if (abs(target) >= 1f) hist.addLast(nowMs to target)
    return sent != target || asked != ask
  }

  /** the strongest push of the last 5 s (signed), null when none */
  fun peak(): Float? = hist.maxByOrNull { abs(it.second) }?.second

  companion object {
    const val GLIDE_S = 0.08f
    const val PEAK_MS = 5000L
  }
}

/** Draws the wheel at any size (the button, the Edit tab's pictures and the tests). Design units: 170 = the size. */
class TorqueWheelPaint {
  private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
  private val line = Paint(Paint.ANTI_ALIAS_FLAG).also { it.style = Paint.Style.STROKE }
  private val glow = Paint(Paint.ANTI_ALIAS_FLAG).also { it.style = Paint.Style.STROKE }
  private val text = Paint(Paint.ANTI_ALIAS_FLAG).also {
    it.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); it.textAlign = Paint.Align.CENTER
  }
  private val path = Path()
  private val oval = RectF()
  private val hubFor = floatArrayOf(Float.NaN, Float.NaN, Float.NaN)     // size, centre the gradient was made for
  private var hubShader: Shader? = null
  private var glowFor = Float.NaN

  companion object {
    const val N = 26                 // LEDs a side
    const val SPAN = 156f            // degrees from the top to the last LED
    private val RIM = Color.rgb(27, 31, 37)
    private val SPOKE = Color.rgb(38, 43, 51)
    private val UNLIT = Color.argb(23, 255, 255, 255)
    private val GREY = Color.rgb(138, 138, 138)
    private val WORD = Color.rgb(166, 166, 166)
  }

  fun draw(c: Canvas, size: Float, cx: Float, cy: Float, w: TorqueWheelLook) {
    val k = size / 170f
    val r = 62f * k
    val hub = 27f * k
    val max = w.max.toFloat()

    // the frame: dark, the mode colour around it
    fill.shader = null; fill.style = Paint.Style.FILL
    fill.color = Color.argb(if (w.pressed) 205 else 158, 0, 0, 0)
    c.drawCircle(cx, cy, 80f * k, fill)
    line.strokeCap = Paint.Cap.BUTT
    if (w.mode != null) { line.color = w.mode; line.strokeWidth = 3.2f * k } else { line.color = Color.argb(46, 255, 255, 255); line.strokeWidth = k }
    c.drawCircle(cx, cy, 80f * k - line.strokeWidth / 2, line)

    // the wheel: turns with the steering around the centre
    c.save()
    c.rotate(-w.angle, cx, cy)
    line.color = RIM; line.strokeWidth = 15f * k
    c.drawCircle(cx, cy, r, line)
    for (a in floatArrayOf(-90f, 90f, 180f)) spoke(c, cx, cy, a, hub - 2f * k, r - 9f * k, 9.5f * k, 6.5f * k, k)
    line.color = Color.WHITE; line.strokeWidth = 3f * k; line.strokeCap = Paint.Cap.ROUND
    seg(c, cx, cy, 0f, r - 7.5f * k, r + 7.5f * k)
    c.restore()

    // the LEDs: fixed on screen, from the top toward the side openpilot pushes (left = + torque)
    val sentSide = if (w.sent > 0) -1 else 1
    val askSide = if (w.asked > 0) -1 else 1
    val sent = if (w.steering) abs(w.sent) else 0f
    val asked = if (w.steering && w.showRamp) abs(w.asked) else 0f
    oval.set(cx - r, cy - r, cx + r, cy + r)
    if (sent > 0f) {                 // the glow under the lit run, one arc per colour
      if (glowFor != k) { glow.maskFilter = BlurMaskFilter(4f * k, BlurMaskFilter.Blur.NORMAL); glowFor = k }
      glow.strokeWidth = 9.5f * k
      var lo = 0f
      for (top in floatArrayOf(TorqueWheel.STOCK.toFloat(), 2000f, max)) {   // blue, amber, red pieces
        val hi = min(sent, min(top, max))
        if (hi > lo) {
          glow.color = TorqueWheel.zone(hi); glow.alpha = 200
          arc(c, sentSide, SPAN * lo / max, SPAN * hi / max, glow)
        }
        lo = maxOf(lo, min(top, max))
      }
    }
    line.strokeCap = Paint.Cap.BUTT; line.strokeWidth = 9.5f * k
    val step = SPAN / N
    val half = max / N / 2
    for (side in intArrayOf(-1, 1)) {
      for (i in 0 until N) {
        val v = (i + 0.5f) / N * max
        val lit = sent > 0f && side == sentSide && v <= sent + half
        val ghost = !lit && asked > 0f && side == askSide && v <= asked + half
        line.color = if (lit || ghost) TorqueWheel.zone(v) else UNLIT
        if (ghost) line.alpha = 90
        arc(c, side, i * step + 0.9f, (i + 1) * step - 0.9f, line)
      }
    }
    // marks at 1500 and 2000 (where they are inside the scale)
    line.color = Color.argb(153, 255, 255, 255); line.strokeWidth = 1.6f * k; line.strokeCap = Paint.Cap.ROUND
    for (mark in floatArrayOf(TorqueWheel.STOCK.toFloat(), 2000f)) {
      if (mark >= max) continue
      for (side in intArrayOf(-1, 1)) seg(c, cx, cy, side * SPAN * mark / max, r + 7f * k, r + 11f * k)
    }
    // the strongest push of the last 5 s, when it is past the lit LEDs
    val peak = w.peak
    if (w.showPeak && w.steering && peak != null && abs(peak) > sent + max / N) {
      line.color = Color.WHITE; line.strokeWidth = 3f * k
      seg(c, cx, cy, (if (peak > 0) -1 else 1) * SPAN * min(abs(peak), max) / max, r - 8f * k, r + 8f * k)
    }

    // the hub: round, at the centre, its text upright
    if (hubFor[0] != k || hubFor[1] != cx || hubFor[2] != cy || hubShader == null) {
      hubShader = RadialGradient(cx, cy - 0.3f * hub, 1.4f * hub, Color.rgb(60, 68, 82), Color.rgb(17, 21, 26), Shader.TileMode.CLAMP)
      hubFor[0] = k; hubFor[1] = cx; hubFor[2] = cy
    }
    fill.shader = hubShader
    c.drawCircle(cx, cy, hub, fill)
    fill.shader = null
    line.color = Color.argb(51, 255, 255, 255); line.strokeWidth = 1.2f * k
    c.drawCircle(cx, cy, hub, line)
    if (w.hub == "off") return
    val (num, word) = w.hubText()
    text.letterSpacing = 0f
    text.textSize = 15f * k
    text.color = if (num == "—") GREY else TorqueWheel.zone(abs(w.sent))
    c.drawText(num, cx, cy + 4f * k, text)
    if (word.isNotEmpty()) {
      text.textSize = 7.2f * k; text.letterSpacing = 0.11f; text.color = WORD
      c.drawText(word, cx, cy + 15f * k, text)
    }
    if (!w.engageable && !w.steering) {   // openpilot can't engage: dimmed as the wheel icon was
      fill.color = Color.argb(70, 0, 0, 0)
      c.drawCircle(cx, cy, 80f * k, fill)
    }
  }

  /** an arc on the LED ring from d0 to d1 degrees from the top, on the left (-1) or right (1) */
  private fun arc(c: Canvas, side: Int, d0: Float, d1: Float, p: Paint) {
    if (d1 - d0 < 0.01f) return
    if (side > 0) c.drawArc(oval, d0 - 90f, d1 - d0, false, p) else c.drawArc(oval, -d1 - 90f, d1 - d0, false, p)
  }

  /** a radial line at deg degrees from the top (clockwise), from r0 to r1 */
  private fun seg(c: Canvas, cx: Float, cy: Float, deg: Float, r0: Float, r1: Float) {
    val a = Math.toRadians(deg.toDouble())
    val sx = sin(a).toFloat(); val sy = -cos(a).toFloat()
    c.drawLine(cx + r0 * sx, cy + r0 * sy, cx + r1 * sx, cy + r1 * sy, line)
  }

  /** a tapered spoke at deg degrees from the top, from the hub (width w0) to the rim (w1) */
  private fun spoke(c: Canvas, cx: Float, cy: Float, deg: Float, r0: Float, r1: Float, w0: Float, w1: Float, k: Float) {
    val a = Math.toRadians(deg.toDouble())
    val sx = sin(a).toFloat(); val sy = -cos(a).toFloat()
    val px = -sy; val py = sx             // across the spoke
    path.reset()
    path.moveTo(cx + r0 * sx + px * w0, cy + r0 * sy + py * w0)
    path.lineTo(cx + r1 * sx + px * w1, cy + r1 * sy + py * w1)
    path.lineTo(cx + r1 * sx - px * w1, cy + r1 * sy - py * w1)
    path.lineTo(cx + r0 * sx - px * w0, cy + r0 * sy - py * w0)
    path.close()
    fill.shader = null; fill.style = Paint.Style.FILL; fill.color = SPOKE
    c.drawPath(path, fill)
    val keep = line.color; val keepW = line.strokeWidth; val keepCap = line.strokeCap
    line.color = Color.argb(26, 255, 255, 255); line.strokeWidth = k; line.strokeCap = Paint.Cap.BUTT
    c.drawPath(path, line)
    line.color = keep; line.strokeWidth = keepW; line.strokeCap = keepCap
  }
}

/** the Edit tab's choices, kept on the tablet (prefs "starview_torque_wheel") */
class TorqueWheelSettings private constructor() {
  var on = true; private set
  var hub = "torque"; private set          // torque | pct | off
  var peak = true; private set
  var ramp = true; private set

  companion object {
    const val PREFS = "starview_torque_wheel"
    val HUBS = listOf("torque", "pct", "off")
    private var shared: TorqueWheelSettings? = null

    fun load(ctx: Context): TorqueWheelSettings {
      shared?.let { return it }
      val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
      return TorqueWheelSettings().also {
        it.on = p.getBoolean("on", true)
        it.hub = p.getString("hub", "torque").takeIf { h -> h in HUBS } ?: "torque"
        it.peak = p.getBoolean("peak", true)
        it.ramp = p.getBoolean("ramp", true)
        shared = it
      }
    }

    fun set(ctx: Context, key: String, value: Any) {
      val s = load(ctx)
      val e = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
      when (key) {
        "on" -> { s.on = value as Boolean; e.putBoolean(key, s.on) }
        "hub" -> { s.hub = (value as String).takeIf { it in HUBS } ?: "torque"; e.putString(key, s.hub) }
        "peak" -> { s.peak = value as Boolean; e.putBoolean(key, s.peak) }
        "ramp" -> { s.ramp = value as Boolean; e.putBoolean(key, s.ramp) }
        else -> return
      }
      e.apply()
    }

    /** tests: read the prefs again */
    fun forget() { shared = null }
  }
}
