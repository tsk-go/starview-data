package com.starpilot.starview

import android.app.AlertDialog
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
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 2.94.0: "Wipers" - the comma's automatic wipers as a screen-editor widget (owner, Dec 15: "should be a widget like the
 * rest should be adjustable whatever it needs"; of the mock-ups, the pill). openpilot patches 98 - 99: the comma's road
 * camera sees each wiper pass and how wet the glass gets between wipes; in Auto it wipes by itself (single wipes 20 /
 * 12 / 7 / 4 s apart, then LO, then HI), in Watch only it says what it would do, and the stalk always wins.
 *
 * The comma sends its state in the "i" block as `wip` ([WipersStatus]): mode, what it's doing, the glass's wetness and
 * the sensitivity's line, the wipes a minute its camera sees. The look: the cards' dark pill, a wiper that swings while
 * the wipers run, WIPERS · mode, what it's doing, the wetness bar with the sensitivity mark, wipes a minute on the right.
 * A tap wipes once (if allowed in its Edit tab); a long press picks Off / Watch only / Auto. Its settings are in the
 * Edit tab ([WipersPanel]). Nothing shows without a drive, except in the screen editor, which shows a sample to place.
 */
class WipersView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
  private val dp = ctx.resources.displayMetrics.density
  private val painter = WipersPaint(dp)
  private var flashUntil = 0L
  private var note = ""
  private var noteUntil = 0L
  private val t0 = SystemClock.uptimeMillis()

  init {
    setOnClickListener { tap() }
    setOnLongClickListener { chooseMode(); true }
  }

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    setMeasuredDimension(resolveSize((WipersPaint.W * dp).roundToInt(), widthMeasureSpec),
                         resolveSize((WipersPaint.H * dp).roundToInt(), heightMeasureSpec))
  }

  private fun telemetry(): Telemetry? = (parent as? ViewGroup)?.findViewById<OverlayView>(R.id.overlay)?.t

  private fun editorOpen(): Boolean {
    val p = parent as? ViewGroup ?: return false
    return (0 until p.childCount).any { p.getChildAt(it) is HudEditor }
  }

  private fun started(): Boolean = telemetry()?.started == true

  override fun onDraw(c: Canvas) {
    val now = SystemClock.uptimeMillis()
    val t = telemetry()
    var s: WipersStatus? = null
    if (t != null && t.started) {
      s = WipersStatus.from(t.info["wip"]) ?: WipersStatus(WipersSettings.mode, "", 0, null, null, null, null, null)
    } else if (editorOpen()) {
      s = WipersStatus.SAMPLE
    }
    if (s == null) {
      postInvalidateDelayed(250)
      return
    }
    val swing = WipersPaint.bladeAngle(s, now - t0)
    val shownNote = if (now < noteUntil) note else ""
    painter.draw(c, width.toFloat(), height.toFloat(), s, swing, now < flashUntil, shownNote)
    if (s.running() || now < flashUntil) postInvalidateOnAnimation() else postInvalidateDelayed(200)
  }

  /** a tap: one wipe (Lo), if the Edit tab allows it */
  private fun tap() {
    if (editorOpen() || !WipersSettings.tap) return
    if (!started()) { say("Car is off"); return }
    val data = Link.data
    if (data == null) { say("Not connected"); return }
    flashUntil = SystemClock.uptimeMillis() + 350
    invalidate()
    data.request("wipe", mapOf("wiper" to "front")) { r ->
      say(if (r.optBoolean("ok")) "Wiped" else shortError(r.optString("error")))
    }
  }

  /** a long press: Off / Watch only / Auto */
  private fun chooseMode() {
    if (editorOpen()) return
    val names = arrayOf("Off", "Watch only", "Auto")
    val keys = arrayOf("off", "watch", "auto")
    AlertDialog.Builder(context)
      .setTitle("Wipers")
      .setSingleChoiceItems(names, keys.indexOf(WipersSettings.mode).coerceAtLeast(0)) { d, i ->
        d.dismiss()
        WipersSettings.set(mapOf("mode" to keys[i])) { ok, err -> if (!ok) say(shortError(err)) else invalidate() }
      }
      .show()
  }

  private fun say(text: String) {
    note = text
    noteUntil = SystemClock.uptimeMillis() + 2000
    postInvalidate()
  }

  companion object {
    fun shortError(e: String?): String = when {
      e.isNullOrBlank() -> "Didn't work"
      e.contains("busy") -> "Busy, try again"
      e.contains("refused") -> "Car said no"
      e.contains("not connected") -> "Not connected"
      e.length > 22 -> e.take(21) + "…"
      else -> e
    }
  }
}

/** What the comma's auto wipers are doing (openpilot auto_wipers.py's status, trimmed by starviewd as "wip"). */
data class WipersStatus(val mode: String, val st: String, val lv: Int, val iv: Double?, val wet: Double?, val thr: Double?,
                        val wpm: Double?, val would: String?) {
  /** the wipers are going (the camera sees them), or the comma holds them on LO / HI */
  fun running(): Boolean = (wpm ?: 0.0) >= 1.0 || (mode == "auto" && (st == "lo" || st == "hi"))

  fun label(): String = "WIPERS · " + when (mode) { "auto" -> "AUTO"; "off" -> "OFF"; else -> "WATCH" }

  /** the line under the label */
  fun text(): String = when (mode) {
    "off" -> "Stalk only"
    "auto" -> when (st) {
      "idle" -> "Waiting for rain"
      "single" -> "Every ${(iv ?: 0.0).roundToInt()} s"
      "lo" -> "LO"
      "hi" -> "HI"
      "stalk" -> "Stalk in use"
      "refused" -> "Car said no"
      else -> "Starting…"
    }
    else -> when {
      would == null -> "Watching"
      would == "off" -> "No rain"
      would == "lo" -> "Would: LO"
      would == "hi" -> "Would: HI"
      would.startsWith("single") -> "Would: every " + would.removePrefix("single").trim().removeSuffix("s") + " s"
      else -> "Would: $would"
    }
  }

  /** what colour it is in */
  fun role(): Int = when {
    mode == "off" -> WipersPaint.OFF
    mode == "auto" && (st == "stalk" || st == "refused") -> WipersPaint.WARN
    mode == "auto" && (st == "single" || st == "lo" || st == "hi") -> WipersPaint.ON
    mode == "auto" -> WipersPaint.READY
    else -> WipersPaint.WATCH
  }

  companion object {
    val SAMPLE = WipersStatus("auto", "lo", 5, null, 0.17, 0.25, 41.0, null)

    fun from(o: Any?): WipersStatus? {
      val j = o as? JSONObject ?: return null
      fun num(k: String): Double? = if (j.isNull(k) || !j.has(k)) null else j.optDouble(k).takeIf { !it.isNaN() }
      return WipersStatus(j.optString("m", "watch"), j.optString("st", ""), j.optInt("lv", 0), num("iv"), num("wet"),
                          num("thr"), num("wpm"), if (j.isNull("would") || !j.has("would")) null else j.optString("would"))
    }
  }
}

/** Draws the pill at any size (the widget, the editor's preview and the tests). */
class WipersPaint(private val dp: Float) {
  private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
  private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).also { it.style = Paint.Style.STROKE; it.strokeCap = Paint.Cap.ROUND }
  private val text = Paint(Paint.ANTI_ALIAS_FLAG).also { it.typeface = Typeface.DEFAULT_BOLD }
  private val box = RectF()

  companion object {
    /** size at 100 % (dp) */
    const val W = 280f
    const val H = 60f
    const val OFF = 0; const val WATCH = 1; const val READY = 2; const val ON = 3; const val WARN = 4
    val COLOURS = intArrayOf(Color.rgb(122, 122, 122), Color.rgb(200, 200, 200), Color.WHITE, Color.rgb(40, 215, 255),
                             Color.rgb(255, 176, 0))
    private const val X0 = 62f      // the bar
    private const val X1 = 214f
    private const val REST = -62f   // the blade parked (degrees from straight up)

    /** the blade's angle: swinging at the wipes-a-minute the camera sees (or LO / HI's own) while running, else parked */
    fun bladeAngle(s: WipersStatus, ms: Long): Float {
      if (!s.running()) return REST
      val perMin = s.wpm?.takeIf { it >= 1.0 } ?: if (s.st == "hi") 60.0 else 41.0
      val period = 60_000.0 / perMin
      val u = (ms % period.toLong()) / period
      return (REST + 100f * (0.5 - 0.5 * kotlin.math.cos(2 * Math.PI * u))).toFloat()
    }
  }

  fun draw(c: Canvas, w: Float, h: Float, s: WipersStatus, blade: Float, flash: Boolean, note: String) {
    val k = min(w / (W * dp), h / (H * dp))
    c.save()
    c.translate((w - W * dp * k) / 2, (h - H * dp * k) / 2)
    c.scale(k * dp, k * dp)
    val colour = COLOURS[s.role()]
    // the cards' pill
    box.set(0.5f, 0.5f, W - 0.5f, H - 0.5f)
    plain(); fill.color = Color.argb(166, 0, 0, 0)
    c.drawRoundRect(box, H / 2, H / 2, fill)
    stroke.strokeWidth = if (flash) 2.5f else 1f
    stroke.color = if (flash) Color.WHITE else Color.argb(51, 255, 255, 255)
    c.drawRoundRect(box, H / 2, H / 2, stroke)
    // the wiper: the glass's arc, the blade on its pivot, a few drops while it rains
    val px = 32f; val py = 44f
    stroke.strokeWidth = 2.4f; stroke.color = withAlpha(colour, if (s.mode == "off") 120 else 220)
    box.set(px - 19f, py - 19f, px + 19f, py + 19f)
    c.drawArc(box, 200f, 140f, false, stroke)
    stroke.strokeWidth = 3.2f; stroke.color = colour
    val a = Math.toRadians(blade.toDouble())
    c.drawLine(px, py, px + (25f * sin(a)).toFloat(), py - (25f * kotlin.math.cos(a)).toFloat(), stroke)
    fill.color = colour; c.drawCircle(px, py, 3f, fill)
    if ((s.wet ?: 0.0) > 0.05 && s.mode != "off") {
      fill.color = withAlpha(colour, 200)
      c.drawCircle(px - 10f, py - 20f, 1.6f, fill); c.drawCircle(px + 9f, py - 24f, 1.4f, fill); c.drawCircle(px + 4f, py - 15f, 1.2f, fill)
    }
    // WIPERS · mode, and what it's doing (or a short answer to a tap)
    text.shader = null; text.color = Color.rgb(166, 166, 166); text.textSize = 8.5f; text.letterSpacing = 0.08f
    text.textAlign = Paint.Align.LEFT
    c.drawText(s.label(), X0, 17f, text)
    text.letterSpacing = 0f
    val line = if (note.isNotEmpty()) note else s.text()
    text.textSize = 15f; text.color = if (note.isNotEmpty()) Color.WHITE else colour
    c.drawText(fit(line, X1 - X0 + 10f), X0, 35f, text)
    // the glass's wetness, the sensitivity's mark
    val span = max(0.5, (s.thr ?: 0.25) * 2)
    box.set(X0, 43f, X1, 49f)
    fill.color = Color.argb(35, 255, 255, 255)
    c.drawRoundRect(box, 3f, 3f, fill)
    val wet = s.wet
    if (wet != null && s.mode != "off") {
      val xe = X0 + (X1 - X0) * (wet / span).coerceIn(0.03, 1.0).toFloat()
      box.set(X0, 43f, xe, 49f)
      val deep = if (s.role() == ON) Color.rgb(26, 143, 255) else Color.rgb(110, 110, 110)
      glow(110, colour, 3f); Fresh.roundRect(c, box, 3f, 3f, fill); plain()
      fill.shader = LinearGradient(X0, 0f, xe, 0f, deep, colour, Shader.TileMode.CLAMP)
      c.drawRoundRect(box, 3f, 3f, fill)
      fill.shader = null
    }
    val thr = s.thr
    if (thr != null && s.mode != "off") {
      val xt = X0 + (X1 - X0) * (thr / span).coerceIn(0.0, 1.0).toFloat()
      stroke.strokeWidth = 1.8f; stroke.color = Color.argb(200, 255, 255, 255)
      c.drawLine(xt, 40f, xt, 52f, stroke)
    }
    // wipes a minute
    text.textAlign = Paint.Align.RIGHT; text.textSize = 19f
    val wpm = s.wpm
    if (s.mode == "off" || wpm == null) {
      text.color = Color.rgb(150, 150, 150); c.drawText("—", W - 18f, 35f, text)
    } else {
      text.color = if (wpm >= 1.0) colour else Color.rgb(200, 200, 200)
      c.drawText("${wpm.roundToInt()}", W - 18f, 33f, text)
      text.textSize = 8f; text.color = Color.rgb(166, 166, 166); text.letterSpacing = 0.06f
      c.drawText("/MIN", W - 18f, 45f, text)
      text.letterSpacing = 0f
    }
    c.restore()
  }

  private fun fit(s: String, room: Float): String {
    if (text.measureText(s) <= room) return s
    var t = s
    while (t.length > 1 && text.measureText("$t…") > room) t = t.dropLast(1)
    return "$t…"
  }

  private fun withAlpha(colour: Int, alpha: Int) = Color.argb(alpha, Color.red(colour), Color.green(colour), Color.blue(colour))

  private fun glow(alpha: Int, colour: Int, blur: Float) {
    fill.shader = null
    fill.color = withAlpha(colour, alpha)
    fill.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
  }

  private fun plain() { fill.maskFilter = null; fill.shader = null }
}

/**
 * The comma's auto wipers settings (openpilot auto_wipers.py, /data/starview/auto_wipers.json), as last read from or
 * sent to the comma (starviewd action "auto_wipers"). The widget and its Edit tab use them; the comma checks every
 * change and answers with what it kept.
 */
object WipersSettings {
  var mode = "watch"; var sens = 5; var rear = 4; var stopSlow = true; var hwyFast = true; var max = "hi"; var tap = true
  var loaded = false
  var loadedAt = 0L

  fun apply(s: JSONObject?) {
    if (s == null) return
    mode = s.optString("mode", mode); sens = s.optInt("sens", sens); rear = s.optInt("rear", rear)
    stopSlow = s.optBoolean("stopSlow", stopSlow); hwyFast = s.optBoolean("hwyFast", hwyFast)
    max = s.optString("max", max); tap = s.optBoolean("tap", tap)
    loaded = true
    loadedAt = SystemClock.uptimeMillis()
  }

  /** reads them from the comma; done(true) when they came */
  fun load(done: (Boolean) -> Unit) {
    val data = Link.data ?: return done(false)
    data.request("auto_wipers", mapOf("op" to "status")) { r ->
      if (r.optBoolean("ok")) apply(r.optJSONObject("settings"))
      done(r.optBoolean("ok"))
    }
  }

  /** changes some of them on the comma: done(ok, error) */
  fun set(change: Map<String, Any>, done: (Boolean, String?) -> Unit) {
    val data = Link.data ?: return done(false, "not connected")
    data.request("auto_wipers", mapOf("op" to "set") + change) { r ->
      if (r.optBoolean("ok")) apply(r.optJSONObject("settings"))
      done(r.optBoolean("ok"), r.optString("error").ifBlank { null })
    }
  }
}
