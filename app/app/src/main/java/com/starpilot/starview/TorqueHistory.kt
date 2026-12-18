package com.starpilot.starview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 2.97.0: the torque history (owner, Dec 17: "when pressing the wheel on the tablet, it shows the history of the
 * torque"; of the mock-ups "I like the look", with the model's part too - "all of them"). A tap on the torque wheel
 * opens it over the driving screen, another tap (or its X) closes it. It used to flip the End to End switch, which
 * StarPilot no longer has (EndToEnd).
 *
 * Steering force: what the comma sent to the wheel (carOutput torque x 1500, solid, blue up to 1500, amber to 2000, red
 * above) and what openpilot asked for (carControl torque x 1500, dashed), left above the middle line, right below, lines
 * at 1500 / 2000 / the drive's limit (the comma's epsMax, 2250 on the flashed Sienna). Model: the turn openpilot asked
 * the steering for (controlsState.desiredCurvature, after the fork's turn helpers), the turn of the model's own planned
 * path (upstream's dual probe 1.3 s ahead, as Finish turns reads it) and the turn the wheel steered
 * (controlsState.curvature); left above. 1 min, 5 min or the whole drive; touch a moment to read it; the strongest push,
 * time at the limit and time above stock for the drive.
 *
 * The tablet records it itself, 10 samples a second while the car is on and StarView runs (MainActivity.hybNavMapTick):
 * nothing new from the comma. A drive is the car on, after at least a minute off; the last 3 hours are kept.
 */
object TorqueHistory {
  val log = TorqueLog()
  private var panel: WeakReference<TorqueHistoryView>? = null

  /** MainActivity.hybNavMapTick, every screen tick (20 a second) */
  @JvmStatic
  fun tick(t: Telemetry) {
    try {
      val steering = t.started && t.latActive
      val m = t.model
      log.sample(SystemClock.elapsedRealtime(), System.currentTimeMillis(), t.started, steering,
        t.outTorque * TorqueWheel.STOCK, t.actTorque * TorqueWheel.STOCK, t.steeringAngleDeg, t.vEgo,
        t.desiredCurvature, planCurve(m?.posX, m?.posY, t.vEgo), t.curvature, TorqueWheel.epsMax(t))
    } catch (e: Throwable) {
      android.util.Log.w("StarView/Torque", "history: $e")
    }
  }

  /** the wheel's tap (MainActivity's wheel touch, smali patch in 2.84.1's code): open or close the panel */
  @JvmStatic
  fun hybWheelTap(act: MainActivity) {
    try {
      val open = panel?.get()
      if (open != null && open.parent != null) {
        close(open)
        return
      }
      val root = act.findViewById<FrameLayout>(android.R.id.content) ?: return
      val dm = act.resources.displayMetrics
      val dp = dm.density
      val w = min(920f * dp, dm.widthPixels * 0.64f).roundToInt()
      val h = min(780f * dp, dm.heightPixels * 0.88f).roundToInt()
      val v = TorqueHistoryView(act, log)
      root.addView(v, FrameLayout.LayoutParams(w, h, Gravity.START or Gravity.CENTER_VERTICAL).also { it.leftMargin = (28 * dp).roundToInt() })
      panel = WeakReference(v)
    } catch (e: Throwable) {
      android.util.Log.w("StarView/Torque", "panel: $e")
    }
  }

  fun close(v: View) {
    (v.parent as? android.view.ViewGroup)?.removeView(v)
    panel = null
  }

  /**
   * The curve of the model's own planned path, as upstream's ModelTurnAssist and the comma's Finish turns read it
   * (_plan_dual_probe 1.3 s ahead, 4 - 14 m, and 3 m beyond; the gentler of the two, 0 when they disagree); NaN without
   * a plan reaching 7 m. Right-positive like openpilot's curvature on this fork.
   */
  fun planCurve(xs: FloatArray?, ys: FloatArray?, v: Float): Float {
    if (xs == null || ys == null || xs.isEmpty() || ys.isEmpty() || !(xs.last() >= 7f)) return Float.NaN
    val near = (1.3f * v).coerceIn(4f, 14f)
    val a = circle(xs, ys, near)
    val b = circle(xs, ys, near + 3f)
    if (a.isNaN() || b.isNaN()) return Float.NaN
    if (a * b <= 0f) return 0f
    return if (abs(a) < abs(b)) a else b
  }

  private fun circle(xs: FloatArray, ys: FloatArray, ahead: Float): Float {
    var px = 0f; var py = 0f
    for (i in 0 until min(xs.size, ys.size)) {
      val x = xs[i]; val y = ys[i]
      if (!x.isFinite() || !y.isFinite()) return Float.NaN
      px = x; py = y
      if (hypot(x, y) >= ahead) break
    }
    val d2 = px * px + py * py
    return if (d2 < 1f) 0f else 2f * py / d2
  }
}

/** The recorded samples: a ring of the last [cap] (3 h at 10 a second), and the drive's totals. No Android in here. */
class TorqueLog(val cap: Int = 3 * 3600 * 10) {
  val wall = LongArray(cap)
  val sent = FloatArray(cap); val asked = FloatArray(cap)
  val angle = FloatArray(cap); val speed = FloatArray(cap)
  val askK = FloatArray(cap); val planK = FloatArray(cap); val wheelK = FloatArray(cap)
  val steering = BooleanArray(cap)
  var size = 0; private set
  private var head = 0                  // next slot
  var limit = TorqueWheel.STOCK; private set     // the drive's full scale (epsMax)
  var driveStart = 0L; private set               // wall ms
  private var lastMono = Long.MIN_VALUE / 2
  private var offSince = Long.MIN_VALUE / 2
  private var wasOn = false

  // the drive's totals
  var peak = 0f; private set
  var peakWall = 0L; private set
  var atLimitS = 0.0; private set
  var aboveStockS = 0.0; private set
  var aboveStockTimes = 0; private set
  private var above = false

  /** index i (0 = oldest kept) -> slot */
  fun slot(i: Int): Int = (head - size + i + cap) % cap

  fun sample(mono: Long, wallMs: Long, started: Boolean, steer: Boolean, sentRaw: Float, askedRaw: Float, angleDeg: Float,
             v: Float, desiredK: Float, plan: Float, wheel: Float, epsMax: Int) {
    if (!started) {
      if (wasOn) offSince = mono
      wasOn = false
      return
    }
    if (!wasOn && (size == 0 || mono - offSince >= NEW_DRIVE_MS)) newDrive(wallMs)
    wasOn = true
    if (mono - lastMono < STEP_MS) return
    val dt = ((mono - lastMono) / 1000.0).coerceIn(0.0, 0.5)
    lastMono = mono
    limit = epsMax
    val s = if (steer) sentRaw.coerceIn(-epsMax.toFloat(), epsMax.toFloat()) else 0f
    val a = if (steer) askedRaw else 0f
    val k = head
    wall[k] = wallMs; sent[k] = s; asked[k] = a; angle[k] = angleDeg; speed[k] = v
    askK[k] = desiredK; planK[k] = plan; wheelK[k] = wheel; steering[k] = steer
    head = (head + 1) % cap
    if (size < cap) size++
    // totals
    if (abs(s) > abs(peak)) { peak = s; peakWall = wallMs }
    if (steer && abs(s) >= epsMax - 1f) atLimitS += dt
    val nowAbove = steer && abs(s) > TorqueWheel.STOCK + 0.5f
    if (nowAbove) aboveStockS += dt
    if (nowAbove && !above) aboveStockTimes++
    above = nowAbove
  }

  private fun newDrive(wallMs: Long) {
    size = 0; head = 0
    driveStart = wallMs
    peak = 0f; peakWall = 0L; atLimitS = 0.0; aboveStockS = 0.0; aboveStockTimes = 0; above = false
  }

  /** the first index (0 = oldest) with wall time >= t */
  fun firstAtOrAfter(t: Long): Int {
    var lo = 0; var hi = size
    while (lo < hi) {
      val mid = (lo + hi) ushr 1
      if (wall[slot(mid)] < t) lo = mid + 1 else hi = mid
    }
    return lo
  }

  /** the index nearest to wall time t, -1 when empty */
  fun nearest(t: Long): Int {
    if (size == 0) return -1
    val i = firstAtOrAfter(t)
    if (i >= size) return size - 1
    if (i == 0) return 0
    return if (t - wall[slot(i - 1)] <= wall[slot(i)] - t) i - 1 else i
  }

  fun lastWall(): Long = if (size == 0) 0L else wall[slot(size - 1)]

  companion object {
    const val STEP_MS = 90L            // 10 samples a second (the screen ticks every 50 ms)
    const val NEW_DRIVE_MS = 60_000L   // off this long: the next start is a new drive
  }
}

/** The panel: steering force and the model's turn over 1 min / 5 min / the drive, totals, touch to read a moment. */
@SuppressLint("ViewConstructor")
class TorqueHistoryView(ctx: Context, private val log: TorqueLog) : View(ctx) {
  private val dp = ctx.resources.displayMetrics.density
  private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
  private val line = Paint(Paint.ANTI_ALIAS_FLAG).also { it.style = Paint.Style.STROKE; it.strokeJoin = Paint.Join.ROUND }
  private val text = Paint(Paint.ANTI_ALIAS_FLAG)
  private val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
  private val path = Path()
  private val rect = RectF()
  private val clock = SimpleDateFormat("h:mm:ss a", Locale.US)
  private val clockShort = SimpleDateFormat("h:mm a", Locale.US)
  private val dash = DashPathEffect(floatArrayOf(5 * ctx.resources.displayMetrics.density, 4 * ctx.resources.displayMetrics.density), 0f)
  private val dots = DashPathEffect(floatArrayOf(3 * ctx.resources.displayMetrics.density, 4 * ctx.resources.displayMetrics.density), 0f)

  var range = 1; private set                // 0: 1 min, 1: 5 min, 2: the drive
  private var cursor = 0L                   // wall ms of the moment read, 0 = none
  private val chips = Array(3) { RectF() }
  private val closeBox = RectF()
  private val torqueBox = RectF()
  private val modelBox = RectF()

  init {
    isClickable = true
  }

  /** the moment read (wall ms) and the range, as a touch would set them (the picture tests) */
  fun pin(t: Long, r: Int = range) {
    range = r.coerceIn(0, 2); cursor = t; invalidate()
  }

  // ---- layout (in dp from the panel's top-left, scaled to its height)
  private fun layoutBoxes() {
    val w = width.toFloat(); val h = height.toFloat()
    val pad = 24 * dp
    val chipW = 76 * dp; val chipH = 38 * dp
    var x = w - pad - 44 * dp - 10 * dp - 3 * chipW - 2 * 8 * dp
    for (i in 0..2) { chips[i].set(x, pad, x + chipW, pad + chipH); x += chipW + 8 * dp }
    closeBox.set(w - pad - 44 * dp, pad - 3 * dp, w - pad, pad + 41 * dp)
    val left = pad + 52 * dp; val right = w - pad - 56 * dp
    val top = 104 * dp
    val totalsH = 72 * dp
    val avail = h - top - pad - totalsH - 16 * dp - 2 * 22 * dp - 48 * dp
    val torqueH = avail * 0.6f
    torqueBox.set(left, top, right, top + torqueH)
    val modelTop = torqueBox.bottom + 22 * dp + 48 * dp
    modelBox.set(left, modelTop, right, modelTop + avail - torqueH)
  }

  private fun span(now: Long): Pair<Long, Long> = when (range) {
    0 -> now - 60_000L to now
    1 -> now - 300_000L to now
    else -> {
      val start = if (log.size > 0) min(log.driveStart, log.wall[log.slot(0)]) else now - 60_000L
      start to max(now, start + 60_000L)
    }
  }

  override fun onDraw(c: Canvas) {
    layoutBoxes()
    val w = width.toFloat(); val h = height.toFloat()
    val now = if (log.size > 0) log.lastWall() else System.currentTimeMillis()
    val (t0, t1) = span(now)

    // the card
    fill.style = Paint.Style.FILL; fill.color = Color.argb(244, 22, 26, 32)
    rect.set(0f, 0f, w, h); c.drawRoundRect(rect, 22 * dp, 22 * dp, fill)
    line.pathEffect = null; line.strokeWidth = dp; line.color = Color.rgb(42, 48, 56)
    rect.set(dp / 2, dp / 2, w - dp / 2, h - dp / 2); c.drawRoundRect(rect, 22 * dp, 22 * dp, line)

    // header
    txt(c, "Steering force", 24 * dp, 50 * dp, 24f, Color.WHITE, true)
    legendTorque(c, 24 * dp, 80 * dp)
    val names = arrayOf("1 min", "5 min", "Drive")
    for (i in 0..2) {
      fill.color = if (i == range) Color.rgb(24, 95, 165) else Color.rgb(35, 41, 50)
      c.drawRoundRect(chips[i], chips[i].height() / 2, chips[i].height() / 2, fill)
      txtC(c, names[i], chips[i].centerX(), chips[i].centerY() + 6 * dp, 16f, if (i == range) Color.WHITE else Color.rgb(201, 209, 217), i == range)
    }
    txtC(c, "✕", closeBox.centerX(), closeBox.centerY() + 8 * dp, 24f, Color.rgb(154, 163, 173), false)

    // steering force
    val lim = log.limit.toFloat()
    axisSides(c, torqueBox)
    val marks = mutableListOf(TorqueWheel.STOCK.toFloat() to TorqueWheel.AQUA)
    if (2000f < lim - 1f) marks.add(2000f to TorqueWheel.AMBER)
    marks.add(lim to TorqueWheel.RED)
    for ((v, col) in marks) {
      for (s in intArrayOf(1, -1)) hline(c, torqueBox, torqueBox.centerY() - s * v / lim * torqueBox.height() / 2 * 0.92f, col, dots)
      txt(c, TorqueWheel.number(v), torqueBox.right + 8 * dp, torqueBox.centerY() - v / lim * torqueBox.height() / 2 * 0.92f + 5 * dp, 13f, col, false)
    }
    hline(c, torqueBox, torqueBox.centerY(), Color.rgb(58, 65, 75), null)
    val tScale = { v: Float -> torqueBox.centerY() - v.coerceIn(-lim * 1.08f, lim * 1.08f) / lim * torqueBox.height() / 2 * 0.92f }
    series(c, torqueBox, t0, t1, log.asked, tScale, Color.argb(115, 255, 255, 255), 1.6f, dash)
    zoned(c, torqueBox, t0, t1, tScale, lim)
    timeAxis(c, torqueBox, t0, t1)

    // the model
    val my = modelBox.top - 26 * dp
    txt(c, "Model", 24 * dp, my, 20f, Color.WHITE, true)
    legendModel(c, 24 * dp + 80 * dp, my - 5 * dp)
    axisSides(c, modelBox)
    val kMax = 0.2f                    // a 16 ft turn: the van's tightest corners reach 0.18 / m
    for (k in floatArrayOf(0.05f, 0.1f, 0.2f)) {
      for (s in intArrayOf(1, -1)) hline(c, modelBox, modelBox.centerY() - s * k / kMax * modelBox.height() / 2, Color.rgb(46, 53, 62), dots)
      txt(c, "${feet(k)} ft", modelBox.right + 8 * dp, modelBox.centerY() - k / kMax * modelBox.height() / 2 + 5 * dp, 13f, Color.rgb(154, 163, 173), false)
    }
    hline(c, modelBox, modelBox.centerY(), Color.rgb(58, 65, 75), null)
    // left up: this fork's curvature is right-positive
    val kScale = { k: Float -> modelBox.centerY() + k.coerceIn(-kMax * 1.05f, kMax * 1.05f) / kMax * modelBox.height() / 2 }
    series(c, modelBox, t0, t1, log.wheelK, kScale, Color.rgb(135, 135, 135), 2f, null)
    series(c, modelBox, t0, t1, log.planK, kScale, Color.rgb(175, 169, 236), 2f, dash)
    series(c, modelBox, t0, t1, log.askK, kScale, Color.WHITE, 2.5f, null)
    timeAxis(c, modelBox, t0, t1)

    // the moment touched
    if (cursor in t0..t1 && log.size > 0) moment(c, t0, t1)

    totals(c, w, h)
    postInvalidateDelayed(100)     // live while open
  }

  // ---- pieces
  private fun txt(c: Canvas, s: String, x: Float, y: Float, sp: Float, col: Int, b: Boolean) {
    text.textAlign = Paint.Align.LEFT; text.textSize = sp * dp; text.color = col; text.typeface = if (b) bold else Typeface.DEFAULT
    c.drawText(s, x, y, text)
  }

  private fun txtC(c: Canvas, s: String, x: Float, y: Float, sp: Float, col: Int, b: Boolean) {
    text.textAlign = Paint.Align.CENTER; text.textSize = sp * dp; text.color = col; text.typeface = if (b) bold else Typeface.DEFAULT
    c.drawText(s, x, y, text)
  }

  private fun txtR(c: Canvas, s: String, x: Float, y: Float, sp: Float, col: Int) {
    text.textAlign = Paint.Align.RIGHT; text.textSize = sp * dp; text.color = col; text.typeface = Typeface.DEFAULT
    c.drawText(s, x, y, text)
  }

  private fun hline(c: Canvas, box: RectF, y: Float, col: Int, effect: DashPathEffect?) {
    line.pathEffect = effect; line.strokeWidth = dp; line.color = col
    c.drawLine(box.left, y, box.right, y, line)
    line.pathEffect = null
  }

  private fun axisSides(c: Canvas, box: RectF) {
    txt(c, "left", 24 * dp, box.top + 16 * dp, 14f, Color.rgb(154, 163, 173), false)
    txt(c, "right", 24 * dp, box.bottom - 4 * dp, 14f, Color.rgb(154, 163, 173), false)
  }

  private fun legendTorque(c: Canvas, x: Float, y: Float) {
    line.pathEffect = null; line.strokeWidth = 3 * dp; line.color = TorqueWheel.AQUA
    c.drawLine(x, y - 5 * dp, x + 22 * dp, y - 5 * dp, line)
    txt(c, "sent to the wheel", x + 30 * dp, y, 14f, Color.rgb(201, 209, 217), false)
    val x2 = x + 30 * dp + text.measureText("sent to the wheel") + 24 * dp
    line.pathEffect = dash; line.strokeWidth = 1.6f * dp; line.color = Color.argb(150, 255, 255, 255)
    c.drawLine(x2, y - 5 * dp, x2 + 22 * dp, y - 5 * dp, line); line.pathEffect = null
    txt(c, "what openpilot asked for", x2 + 30 * dp, y, 14f, Color.rgb(201, 209, 217), false)
  }

  private fun legendModel(c: Canvas, x: Float, y: Float) {
    var xx = x
    for ((name, col, eff) in listOf(Triple("turn asked for", Color.WHITE, null), Triple("its own planned path", Color.rgb(175, 169, 236), dash),
                                    Triple("what the wheel steered", Color.rgb(135, 135, 135), null))) {
      line.pathEffect = eff; line.strokeWidth = 2.5f * dp; line.color = col
      c.drawLine(xx, y - 5 * dp, xx + 22 * dp, y - 5 * dp, line); line.pathEffect = null
      txt(c, name, xx + 30 * dp, y, 14f, Color.rgb(201, 209, 217), false)
      xx += 30 * dp + text.measureText(name) + 22 * dp
    }
  }

  private fun timeAxis(c: Canvas, box: RectF, t0: Long, t1: Long) {
    val y = box.bottom + 18 * dp
    val grey = Color.rgb(154, 163, 173)
    if (range == 2) {
      txt(c, clockShort.format(Date(t0)), box.left, y, 13f, grey, false)
    } else {
      txt(c, if (range == 0) "−1 min" else "−5 min", box.left, y, 13f, grey, false)
      txtC(c, if (range == 0) "−30 s" else "−2.5 min", box.centerX(), y, 13f, grey, false)
    }
    txtR(c, "now", box.right, y, 13f, grey)
  }

  private fun xOf(box: RectF, t0: Long, t1: Long, t: Long): Float = box.left + (t - t0).toFloat() / (t1 - t0).toFloat() * box.width()

  /**
   * One line over the window, one point per 2 px column: the column's strongest value (so peaks show at any range),
   * broken where the recording has a gap of more than a second or the value is unknown.
   */
  private fun series(c: Canvas, box: RectF, t0: Long, t1: Long, v: FloatArray, scale: (Float) -> Float, col: Int, wDp: Float,
                     effect: DashPathEffect?) {
    if (!buildPath(box, t0, t1, v, scale)) return
    line.pathEffect = effect; line.strokeWidth = wDp * dp; line.color = col
    c.save(); c.clipRect(box.left - 2 * dp, box.top - 4 * dp, box.right + 2 * dp, box.bottom + 4 * dp)
    c.drawPath(path, line)
    c.restore()
    line.pathEffect = null
  }

  /** the force sent, blue / amber / red by band, as the wheel's LEDs */
  private fun zoned(c: Canvas, box: RectF, t0: Long, t1: Long, scale: (Float) -> Float, lim: Float) {
    if (!buildPath(box, t0, t1, log.sent, scale)) return
    line.pathEffect = null; line.strokeWidth = 2.6f * dp
    val yStock = abs(scale(TorqueWheel.STOCK.toFloat()) - box.centerY())
    val yAmber = abs(scale(min(2000f, lim)) - box.centerY())
    val bands = listOf(Triple(0f, yStock, TorqueWheel.AQUA), Triple(yStock, yAmber, TorqueWheel.AMBER), Triple(yAmber, box.height(), TorqueWheel.RED))
    for ((a, b, col) in bands) {
      if (b <= a) continue
      line.color = col
      for (s in intArrayOf(-1, 1)) {
        c.save()
        val y0 = box.centerY() + s * a; val y1 = box.centerY() + s * b
        c.clipRect(box.left - 2 * dp, min(y0, y1) - (if (a == 0f) 0f else 0f), box.right + 2 * dp, max(y0, y1))
        c.drawPath(path, line)
        c.restore()
      }
    }
  }

  private fun buildPath(box: RectF, t0: Long, t1: Long, v: FloatArray, scale: (Float) -> Float): Boolean {
    path.reset()
    if (log.size == 0) return false
    val step = 2 * dp
    var i = max(0, log.firstAtOrAfter(t0) - 1)
    var col = Int.MIN_VALUE
    var best = Float.NaN
    var bestX = 0f
    var prevT = Long.MIN_VALUE
    var pen = false
    var any = false
    fun flush() {
      if (best.isNaN()) return
      val y = scale(best)
      if (pen) path.lineTo(bestX, y) else { path.moveTo(bestX, y); pen = true }
      any = true
      best = Float.NaN
    }
    while (i < log.size) {
      val k = log.slot(i)
      val t = log.wall[k]
      if (t > t1) break
      val x = xOf(box, t0, t1, t)
      val cc = floor(x / step).toInt()
      if (prevT != Long.MIN_VALUE && t - prevT > 1000L) { flush(); pen = false }
      prevT = t
      val value = v[k]
      if (value.isNaN()) { flush(); pen = false; i++; continue }
      if (cc != col) { flush(); col = cc }
      if (best.isNaN() || abs(value) > abs(best)) { best = value; bestX = x }
      i++
    }
    flush()
    return any
  }

  private fun moment(c: Canvas, t0: Long, t1: Long) {
    val i = log.nearest(cursor)
    if (i < 0) return
    val k = log.slot(i)
    val x = xOf(log.let { torqueBox }, t0, t1, log.wall[k])
    line.pathEffect = null; line.strokeWidth = dp; line.color = Color.WHITE
    c.drawLine(x, torqueBox.top - 4 * dp, x, torqueBox.bottom + 4 * dp, line)
    c.drawLine(x, modelBox.top - 4 * dp, x, modelBox.bottom + 4 * dp, line)
    val mph = (log.speed[k] * 2.23694f).roundToInt()
    val ang = log.angle[k]
    val head = "${clock.format(Date(log.wall[k]))} · $mph mph · wheel ${abs(ang).roundToInt()}° ${if (ang >= 0) "left" else "right"}"
    val s = log.sent[k]
    val force = if (!log.steering[k]) "openpilot not steering" else
      "${TorqueWheel.number(s)} ${side(s)}${if (abs(s) >= log.limit - 1f) " (max)" else ""} · asked ${TorqueWheel.number(log.asked[k])}"
    tag(c, torqueBox, x, head, force)
    val m = "asked ${turn(log.askK[k])} · its path ${turn(log.planK[k])} · wheel ${turn(log.wheelK[k])}"
    tag(c, modelBox, x, clock.format(Date(log.wall[k])), m)
  }

  private fun side(torque: Float): String = if (torque > 0) "left" else if (torque < 0) "right" else ""

  /** a curve as a turn: "190 ft left", "straight", "—" (unknown); right-positive curvature */
  private fun turn(k: Float): String = when {
    k.isNaN() -> "—"
    abs(k) < 0.002f -> "straight"
    else -> "${feet(abs(k))} ft ${if (k < 0) "left" else "right"}"
  }

  private fun feet(k: Float): Int = (3.28084f / k).roundToInt()

  private fun tag(c: Canvas, box: RectF, x: Float, top: String, main: String) {
    text.typeface = Typeface.DEFAULT; text.textSize = 13 * dp
    val w1 = text.measureText(top)
    text.textSize = 16 * dp
    val w2 = text.measureText(main)
    val w = max(w1, w2) + 24 * dp
    val h = 50 * dp
    val left = if (x + 14 * dp + w <= box.right) x + 14 * dp else x - 14 * dp - w
    rect.set(left, box.top + 6 * dp, left + w, box.top + 6 * dp + h)
    fill.style = Paint.Style.FILL; fill.color = Color.argb(240, 35, 41, 50)
    c.drawRoundRect(rect, 10 * dp, 10 * dp, fill)
    line.strokeWidth = dp; line.color = Color.rgb(58, 65, 75); line.pathEffect = null
    c.drawRoundRect(rect, 10 * dp, 10 * dp, line)
    txt(c, top, rect.left + 12 * dp, rect.top + 19 * dp, 13f, Color.rgb(154, 163, 173), false)
    txt(c, main, rect.left + 12 * dp, rect.top + 41 * dp, 16f, Color.WHITE, false)
  }

  private fun totals(c: Canvas, w: Float, h: Float) {
    val pad = 24 * dp
    val gap = 12 * dp
    val bw = (w - 2 * pad - 2 * gap) / 3
    val top = h - pad - 72 * dp
    val has = log.size > 0
    val peak = log.peak
    val boxes = listOf(
      Triple("Strongest this drive",
             if (!has || peak == 0f) "—" else "${TorqueWheel.number(peak)} ${side(peak)} · ${clockShort.format(Date(log.peakWall))}",
             if (!has || peak == 0f) Color.WHITE else TorqueWheel.zone(abs(peak))),
      Triple("At the limit (${TorqueWheel.number(log.limit.toFloat())})", if (!has) "—" else secs(log.atLimitS), Color.WHITE),
      Triple("Above stock (1500)", if (!has) "—" else "${secs(log.aboveStockS)} · ${log.aboveStockTimes} ${if (log.aboveStockTimes == 1) "time" else "times"}", Color.WHITE))
    for ((i, b) in boxes.withIndex()) {
      val x = pad + i * (bw + gap)
      rect.set(x, top, x + bw, top + 72 * dp)
      fill.style = Paint.Style.FILL; fill.color = Color.rgb(29, 34, 42)
      c.drawRoundRect(rect, 14 * dp, 14 * dp, fill)
      txt(c, b.first, x + 16 * dp, top + 28 * dp, 14f, Color.rgb(154, 163, 173), false)
      txt(c, b.second, x + 16 * dp, top + 56 * dp, 20f, b.third, true)
    }
  }

  private fun secs(s: Double): String = if (s < 60) String.format(Locale.US, "%.1f s", s) else "${(s / 60).toInt()} min ${(s % 60).toInt()} s"

  // ---- touch: the range chips, the X, a moment on either graph; the panel keeps every touch
  @SuppressLint("ClickableViewAccessibility")
  override fun onTouchEvent(e: MotionEvent): Boolean {
    layoutBoxes()
    val x = e.x; val y = e.y
    when (e.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        for (i in 0..2) if (chips[i].contains(x, y)) { range = i; cursor = 0L; invalidate(); return true }
        if (closeBox.contains(x, y)) { TorqueHistory.close(this); return true }
        pick(x, y)
      }
      MotionEvent.ACTION_MOVE -> pick(x, y)
    }
    return true
  }

  private fun pick(x: Float, y: Float) {
    val inGraph = (y >= torqueBox.top - 10 * dp && y <= torqueBox.bottom + 10 * dp) || (y >= modelBox.top - 10 * dp && y <= modelBox.bottom + 10 * dp)
    if (!inGraph || x < torqueBox.left || x > torqueBox.right) return
    val now = if (log.size > 0) log.lastWall() else System.currentTimeMillis()
    val (t0, t1) = span(now)
    cursor = t0 + ((x - torqueBox.left) / torqueBox.width() * (t1 - t0)).toLong()
    invalidate()
  }
}
