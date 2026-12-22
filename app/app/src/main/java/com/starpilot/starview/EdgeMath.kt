package com.starpilot.starview

import kotlin.math.PI
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The comma's new status border (StarPilot Dec 3 - 6, starpilot/ui/status_edge.py), the math only - no Android here,
 * so the unit tests run on a plain JVM. StatusEdge draws it.
 *
 * - Each status color ("role") has four color stops; the border shows them as a gradient around the screen, light at
 *   the top left, dark at the bottom right (Oklab between the stops, 512 steps).
 * - Changing to a role with stops: the "Slingshot" - a bright head runs around the border three times (1.025 s a lap,
 *   easing in at the end) painting the new gradient behind it. From End to End back to Chill: one lap, after 2 s.
 * - A curve slowdown (the comma's cue "curve"): the border turns End to End orange while openpilot drives the pedals,
 *   and a red-orange-yellow glow pulses inside it five times (0.5 s on, 1/6 s off). Extra Boost (cue "boost"): a green
 *   glow breathes once a second for as long as Boost shows (2.92.1, StarPilot Dec 6 - 7); when Boost ends the breath
 *   under way finishes, unless the comma says Boost isn't allowed now (cue "off": the driver's foot, an alert...).
 */
object EdgeMath {
  const val SAMPLES = 1024
  const val LAP = 1.025
  const val TAIL = 0.48
  const val CRUISE_DWELL = 2.0
  const val CURVE_PULSES_S = 19.0 / 6.0

  fun rgb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

  val OFF = rgb(18, 40, 57)
  val CRUISE = rgb(22, 127, 64)
  val EXPERIMENTAL = rgb(218, 111, 37)
  val OVERRIDE = rgb(145, 155, 149)
  val PINK = rgb(255, 105, 180)
  /** upstream's role -> its four stops */
  val COLORS: Map<Int, Array<String>> = mapOf(
    rgb(10, 186, 181) to arrayOf("07364D", "007FA4", "00CFD7", "77FFF0"),
    CRUISE to arrayOf("0A3F25", "07863C", "65D527", "D7FF60"),
    EXPERIMENTAL to arrayOf("B92B0C", "F34B0D", "FF9718", "FFDA65"),
    rgb(201, 34, 49) to arrayOf("520D36", "882047", "BD2055", "EC4372"),
    PINK to arrayOf("832667", "B84088", "F16BB3", "FFACDA"),
    rgb(139, 108, 197) to arrayOf("482B91", "7549B5", "AF87EB", "D4BCFF"),
    rgb(255, 214, 0) to arrayOf("996908", "BF9300", "F2C700", "FFE779"),
    rgb(10, 100, 98) to arrayOf("064044", "0A555A", "147675", "399690"),
  )
  /** the tablet's own status colors (UiStatus) that are the same states with a slightly different color */
  private val TABLET = mapOf(rgb(137, 146, 141) to OVERRIDE)

  fun roleOf(tabletColor: Int): Int = TABLET[tabletColor or (0xFF shl 24)] ?: (tabletColor or (0xFF shl 24))

  fun smooth(v: Double): Double { val x = min(1.0, max(0.0, v)); return x * x * (3 - 2 * x) }

  private val LMS = arrayOf(doubleArrayOf(0.41222147, 0.53633254, 0.05144599), doubleArrayOf(0.21190350, 0.68069955, 0.10739696),
                            doubleArrayOf(0.08830246, 0.28171884, 0.62997870))
  private val AX = arrayOf(doubleArrayOf(0.21045426, 0.79361779, -0.00407205), doubleArrayOf(1.97799850, -2.42859221, 0.45059371),
                           doubleArrayOf(0.02590404, 0.78277177, -0.80867577))
  private val LMS_I = inv(LMS)
  private val AX_I = inv(AX)

  private fun mul(m: Array<DoubleArray>, v: DoubleArray) = DoubleArray(3) { i -> m[i][0] * v[0] + m[i][1] * v[1] + m[i][2] * v[2] }

  private fun inv(m: Array<DoubleArray>): Array<DoubleArray> {
    val (a, b, c) = Triple(m[0][0], m[0][1], m[0][2]); val (d, e, f) = Triple(m[1][0], m[1][1], m[1][2])
    val (g, h, i) = Triple(m[2][0], m[2][1], m[2][2])
    val bA = e * i - f * h; val bB = -(d * i - f * g); val bC = d * h - e * g; val det = a * bA + b * bB + c * bC
    return arrayOf(doubleArrayOf(bA / det, -(b * i - c * h) / det, (b * f - c * e) / det),
                   doubleArrayOf(bB / det, (a * i - c * g) / det, -(a * f - c * d) / det),
                   doubleArrayOf(bC / det, -(a * h - b * g) / det, (a * e - b * d) / det))
  }

  private val ramps = HashMap<Int, IntArray>()

  /** 512 colors from the role's first stop to its last (upstream's ramp(): Oklab between the stops). */
  fun ramp(role: Int): IntArray = synchronized(ramps) {
    ramps.getOrPut(role) {
      val lab = COLORS.getValue(role).map { hex ->
        val c = DoubleArray(3) { j -> hex.substring(2 * j, 2 * j + 2).toInt(16) / 255.0 }
        val lin = DoubleArray(3) { j -> if (c[j] <= 0.04045) c[j] / 12.92 else ((c[j] + 0.055) / 1.055).pow(2.4) }
        mul(AX, mul(LMS, lin).map { cbrt(it) }.toDoubleArray())
      }
      IntArray(512) { s ->
        val x = s * 3.0 / 511; val i = min(2, floor(x).toInt()); val f = x - i
        val l = DoubleArray(3) { j -> lab[i][j] + (lab[i + 1][j] - lab[i][j]) * f }
        val lin = mul(LMS_I, mul(AX_I, l).map { it * it * it }.toDoubleArray()).map { min(1.0, max(0.0, it)) }
        val o = lin.map { (255 * (if (it <= 0.0031308) 12.92 * it else 1.055 * it.pow(1 / 2.4) - 0.055)).roundToInt() }
        rgb(o[0], o[1], o[2])
      }
    }
  }

  /** Where each of the border's 1024 samples sits on upstream's diagonal (0.74 x + 0.26 y), from the top middle round. */
  fun diagonal(w: Float, h: Float): FloatArray {
    val per = 2 * (w + h)
    val xs = floatArrayOf(0f, w, w + h, 2 * w + h, per)
    val px = floatArrayOf(0f, 1f, 1f, 0f, 0f); val py = floatArrayOf(0f, 0f, 1f, 1f, 0f)
    return FloatArray(SAMPLES) { k ->
      val dist = ((k.toFloat() / SAMPLES) * per + w / 2) % per
      var j = 0
      while (j < 3 && dist > xs[j + 1]) j++
      val f = if (xs[j + 1] > xs[j]) (dist - xs[j]) / (xs[j + 1] - xs[j]) else 0f
      0.74f * (px[j] + (px[j + 1] - px[j]) * f) + 0.26f * (py[j] + (py[j + 1] - py[j]) * f)
    }
  }

  /** The glow's strength at `elapsed` s: 0.48 sin^2 over 0.5 s, then 1/6 s dark (1.5 pulses a second). */
  fun pulseStrength(elapsed: Double): Double {
    val ph = ((elapsed % (2.0 / 3.0)) + 2.0 / 3.0) % (2.0 / 3.0)
    return if (ph < 0.5) 0.48 * sin(2 * PI * ph).pow(2) else 0.0
  }

  /** Boost's breath at `elapsed` s: 0.48 sin^2, one a second (upstream Dec 6 "one breath per second"). */
  fun breath(elapsed: Double): Double = 0.48 * sin(PI * elapsed).pow(2)

  /** upstream's Sweep: the border's 1024 colors, and the Slingshot from the old ones to a new role. */
  class Sweep {
    var role: Int? = null
    var started: Double? = null
    var single = false
    val pixels = IntArray(SAMPLES) { rgb(255, 255, 255) }
    private val origin = IntArray(SAMPLES)
    private var stat = IntArray(SAMPLES)

    fun select(role: Int, diag: FloatArray, now: Double, resized: Boolean = false, singleLap: Boolean = false) {
      if (role != this.role) {
        single = singleLap
        pixels.copyInto(origin)
        started = if (this.role == null || role !in COLORS) null else now
        this.role = role
      } else if (!resized) return
      stat = if (role in COLORS) { val r = ramp(role); IntArray(SAMPLES) { r[((1 - diag[it]) * 511).toInt().coerceIn(0, 511)] } }
             else IntArray(SAMPLES) { role }
      if (started == null) stat.copyInto(pixels)
    }

    fun advance(now: Double) { started?.let { sling(max(0.0, now - it)) } }

    /** upstream's _update_sweep with animations off (Dec 22): no Slingshot, the new gradient at once */
    fun settle() { started = null; stat.copyInto(pixels) }

    private fun mix(a: Int, b: Int, t: Double): Int {
      fun ch(s: Int) = ((a shr s) and 0xFF) + (((b shr s) and 0xFF) - ((a shr s) and 0xFF)) * t
      return rgb(ch(16).roundToInt().coerceIn(0, 255), ch(8).roundToInt().coerceIn(0, 255), ch(0).roundToInt().coerceIn(0, 255))
    }

    private fun sling(elapsed: Double) {
      val n = elapsed / LAP
      val r = ramp(role!!)
      if (single) {
        val width = 0.24
        if (n < 1 + width) {
          val head = n - 0.16 * sin(PI * min(n, 1.0)).pow(2)
          for (i in 0 until SAMPLES) {
            val age = head - i.toDouble() / SAMPLES
            val heat = smooth(age / .035) * (1 - smooth(age / width))
            val col = mix(r[(511 * heat).toInt().coerceIn(0, 511)], stat[i], smooth(age / width))
            pixels[i] = mix(origin[i], col, smooth(age / .025))
          }
          return
        }
      }
      if (single || n >= 3) { stat.copyInto(pixels); started = null; return }
      var head = n - 0.24 * 0.82 * (1 - exp(-n / 0.3)) * max(0.0, 1 - n / 3).pow(2)
      val dock = min(1.0, max(0.0, (head - 2.55) / 0.45))
      head += 0.45 * dock * dock * (1 - dock) * (3 - 2 * dock)
      for (i in 0 until SAMPLES) {
        val phase = i.toDouble() / SAMPLES
        val age = head - phase
        val last = age >= 2
        val behind = if (last) age - 2 else ((age % 1) + 1) % 1
        val incoming = (if (age >= 1) 1.0 else 0.0) * smooth((phase - 0.90) / 0.10)
        val closing = if (last) 1.0 else incoming
        val width = TAIL * (1 - 0.85 * closing * smooth(head - 2))
        val body = 1 - smooth(behind / width)
        val heat = smooth(behind / min(0.036, 0.18 * width)) * (body + (1 - body) * closing)
        var settle = closing * (1 - body)
        settle += (if (last) 1.0 else 0.0) * (1 - settle) * max(incoming, 1 - (1 - smooth(dock)).pow(2))
        val col = mix(r[(511 * heat).toInt().coerceIn(0, 511)], stat[i], settle)
        val o = smooth(phase / 0.024)
        val alpha = smooth(age / 0.018) * (o + (1 - o) * smooth((age - 1) / 0.018))
        pixels[i] = mix(origin[i], col, alpha)
      }
    }
  }

  /** upstream's StatusEdge state (glow(), cruise_handoff(), draw()'s strip choice), one per screen. */
  class Edge {
    val sweep = Sweep()
    private var curveStarted: Double? = null
    private var curveLeft: Double? = null
    private var boostStarted: Double? = null
    private var breathEnd = 0.0
    private var cruiseMode: Int? = null
    private var pendingSince: Double? = null
    private var established: Int? = null
    private var solid: Int? = null
    var diag = FloatArray(SAMPLES)
    private var size = Pair(-1f, -1f)
    /** true while a Slingshot runs or a glow pulses (the screen should redraw smoothly) */
    var animating = false
      private set

    private fun glow(role0: Int, warning: Boolean, curve: Boolean, longActive: Boolean, boost: Boolean, boostAllowed: Boolean,
                     now: Double): Pair<Int, Double> {
      var role = role0
      if (warning || role !in setOf(CRUISE, EXPERIMENTAL, OFF, PINK)) {
        curveStarted = null; curveLeft = null; boostStarted = null
        return role to 0.0
      }
      if (curve) {
        val cl = curveLeft
        if (curveStarted == null || (cl != null && now - cl >= CRUISE_DWELL)) curveStarted = now
        curveLeft = null; boostStarted = null
        val elapsed = now - curveStarted!!
        if (longActive) role = EXPERIMENTAL
        return role to (if (elapsed < CURVE_PULSES_S) pulseStrength(elapsed) else 0.0)
      }
      if (curveStarted != null) {
        val cl = curveLeft
        if (cl == null) curveLeft = now else if (now - cl >= CRUISE_DWELL) { curveStarted = null; curveLeft = null }
      }
      if (longActive && boostAllowed && (boost || boostStarted != null)) {
        val bs = boostStarted ?: now.also { boostStarted = it }
        val elapsed = now - bs
        if (boost) breathEnd = bs + ceil(elapsed)          // only finish a breath that has already been shown
        if (boost || now < breathEnd) return role to -breath(elapsed)
      }
      boostStarted = null
      return role to 0.0
    }

    private fun handoff(role: Int, active: Boolean, now: Double): Pair<Int, Boolean> {
      if (!active || (role != CRUISE && role != EXPERIMENTAL)) { cruiseMode = null; pendingSince = null; return role to false }
      var single = false
      if (cruiseMode == EXPERIMENTAL && role == CRUISE) {
        val p = pendingSince ?: now.also { pendingSince = it }
        if (now - p < CRUISE_DWELL || sweep.started != null) return cruiseMode!! to false
        single = true
      }
      cruiseMode = role; pendingSince = null
      return role to single
    }

    /**
     * One frame. tabletColor: the tablet's UiStatus color; cue: the comma's "edge" ("curve" / "boost" / "" / "off");
     * motion: the comma's border animations ("edgeM", Galaxy's Visuals since the Dec 22 sync): "" all of them, "reduce"
     * one sweep per change with the glows kept, "off" the gradient alone (upstream's status_edge.draw: off wins).
     * Returns the glow: > 0 the curve's warm pulse, < 0 Boost's green one, 0 none. `sweep.pixels` is the border.
     */
    fun frame(w: Float, h: Float, tabletColor: Int, warning: Boolean, longActive: Boolean, cue: String, now: Double,
              motion: String = ""): Double {
      val resized = size != Pair(w, h)
      if (resized) { size = Pair(w, h); diag = diagonal(w, h) }
      val animate = motion != "off"
      var (role, pulse) = glow(roleOf(tabletColor), warning, cue == "curve" && !warning, longActive, cue == "boost" && !warning,
                               cue != "off", now)
      var (r2, single) = handoff(role, longActive && !warning, now)
      if (!animate) pulse = 0.0 else if (motion == "reduce") single = true
      role = r2
      if (warning || (role !in COLORS && role != OFF)) {
        if (warning || role != OVERRIDE) established = null
        if (role != solid) {
          sweep.role = null; sweep.started = null
          sweep.pixels.fill(role)
          solid = role
        }
      } else if (resized || role != sweep.role || sweep.started != null) {
        val fromOverride = solid == OVERRIDE
        solid = null
        sweep.select(role, diag, now, resized, single)
        if (!animate) sweep.settle()
        else {
          if (fromOverride && role in COLORS && established != null && established != role) sweep.started = now
          sweep.advance(now)
        }
        established = role
      }
      animating = animate && (sweep.started != null || pulse != 0.0 ||
                  (cue == "curve" && curveStarted != null && now - curveStarted!! < CURVE_PULSES_S) ||
                  (cue == "boost" && longActive) || boostStarted != null)
      return pulse
    }
  }
}
