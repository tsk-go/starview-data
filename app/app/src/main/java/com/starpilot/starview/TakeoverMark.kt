package com.starpilot.starview

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 3.1.0: a bookmark by itself whenever the driver steers by hand while openpilot is steering (owner, Dec 28: "the same
 * way bookmark works when I manually take over, any steer I do by hand, it gets bookmarked").
 *
 * Saved as he takes the wheel (picture, speed, lanes, openpilot's state: everything a tapped bookmark has), silently;
 * the card with "Hold to talk" comes once he lets go, so nothing covers the road while he steers. The bookmark carries
 * `auto` and `steer` (which way, how long, how hard, the wheel's angle before and after). Settings > Bookmarks has the
 * switch (on by default) and lists them apart from his own; they go after KEEP_DAYS days unless he said or wrote
 * something on them.
 *
 * What counts (Logic): the car's own "driver is steering" for HOLD_MS while openpilot steers, engaged or Always On
 * Lateral, above walking speed. Letting go for less than GAP_MS is the same takeover. The push that starts a lane change
 * is not one: a push to the blinker's side at lane-change speed waits NUDGE_MS for openpilot's lane change to start.
 */
object TakeoverMark {
  private const val TAG = "StarView/Takeover"
  private const val PREFS = "starview"
  private const val KEY = "bookmark_takeovers"
  const val KEEP_DAYS = 14
  const val HOLD_MS = 500L
  const val GAP_MS = 5_000L
  const val NUDGE_MS = 1_500L
  const val LAT_MS = 1_000L          // openpilot was steering this short before the hand
  const val LAT_OFF_MS = 3_000L      // openpilot's steering off this long: he drives himself, the takeover is over
  const val MIN_SPEED = 0.9f         // m/s
  const val LANE_CHANGE_SPEED = 8.0f // m/s, a little under openpilot's own 20 mph

  class In(val nowMs: Long, val started: Boolean, val latActive: Boolean, val pressed: Boolean, val torque: Float,
           val angle: Float, val v: Float, val left: Boolean, val right: Boolean, val laneChanging: Boolean)

  class Steer(val startMs: Long, val angleBefore: Float, val v: Float, val left: Boolean, val right: Boolean) {
    var angleAfter = angleBefore
    var lastMs = startMs
    var maxTorque = 0f
    var leftSum = 0.0
    var rightSum = 0.0

    val secs get() = (lastMs - startMs) / 1000.0

    /** which way he steered: "left", "right", or "" when it was both */
    val side: String get() {
      val all = leftSum + rightSum
      return if (all <= 0) "" else if (leftSum > 0.65 * all) "left" else if (rightSum > 0.65 * all) "right" else ""
    }

    fun text(metric: Boolean): String {
      val speed = if (metric) "${(v * 3.6f).roundToInt()} km/h" else "${(v * 2.23694f).roundToInt()} mph"
      val s = maxOf(1, secs.roundToInt())
      return "You steered ${if (side.isEmpty()) "" else "$side "}for $s s at $speed"
    }

    fun json(): JSONObject = JSONObject().put("side", side).put("secs", (secs * 10).roundToInt() / 10.0)
      .put("max_torque", maxTorque.roundToInt()).put("angle_before", (angleBefore * 10).roundToInt() / 10.0)
      .put("angle_after", (angleAfter * 10).roundToInt() / 10.0).put("speed_ms", (v * 10).roundToInt() / 10.0)
      .put("blinker", if (left) "left" else if (right) "right" else "")
  }

  enum class Event { START, END }

  /** Which moments are a takeover; no Android in it. One sample per screen tick. */
  class Logic {
    var steer: Steer? = null
      private set
    /** the takeover that just ended (with Event.END) */
    var done: Steer? = null
      private set
    private var pressMs = -1L
    private var pressed: Steer? = null    // the push under way, not yet a takeover
    private var ignore = false            // this push started a lane change
    private var latMs = Long.MIN_VALUE / 2
    private var lastTick = 0L

    fun reset() { steer = null; pressed = null; pressMs = -1L; ignore = false }

    fun feed(i: In): Event? {
      val dt = (i.nowMs - lastTick).coerceIn(0, 200)
      lastTick = i.nowMs
      if (i.latActive) latMs = i.nowMs
      val now = steer
      if (now != null) {
        if (i.pressed) add(now, i, dt)
        if (!i.started || i.nowMs - now.lastMs > GAP_MS || i.nowMs - latMs > LAT_OFF_MS) {
          done = now
          reset()
          ignore = i.pressed       // still holding the wheel with openpilot off: not a new one
          pressMs = if (i.pressed) i.nowMs else -1L
          return Event.END
        }
        return null
      }
      if (!i.pressed || !i.started) { pressed = null; pressMs = -1L; ignore = false; return null }
      if (pressMs < 0) {
        pressMs = i.nowMs
        ignore = i.v < MIN_SPEED || i.nowMs - latMs > LAT_MS
        pressed = Steer(i.nowMs, i.angle, i.v, i.left, i.right)
      }
      val p = pressed
      if (ignore || p == null) return null
      add(p, i, dt)
      val held = i.nowMs - pressMs
      if (nudge(p)) {
        if (i.laneChanging) { ignore = true; return null }
        if (held < NUDGE_MS) return null
      }
      if (held < HOLD_MS) return null
      steer = p
      pressed = null
      return Event.START
    }

    /** a push to the blinker's side at lane-change speed may only be starting openpilot's lane change */
    private fun nudge(p: Steer) = p.v >= LANE_CHANGE_SPEED && p.left != p.right &&
      (if (p.left) p.leftSum >= p.rightSum else p.rightSum >= p.leftSum)

    private fun add(s: Steer, i: In, dt: Long) {
      s.lastMs = i.nowMs
      s.angleAfter = i.angle
      s.maxTorque = maxOf(s.maxTorque, abs(i.torque))
      if (i.torque > 0) s.leftSum += i.torque * dt.toDouble() else s.rightSum += -i.torque * dt.toDouble()   // Toyota's: + is left
    }
  }

  private val logic = Logic()
  private var item: Bookmarks.Item? = null
  @Volatile private var onCache: Boolean? = null
  private var cleaned = false

  fun on(ctx: Context): Boolean = onCache ?: ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true).also { onCache = it }

  fun set(ctx: Context, on: Boolean) {
    onCache = on
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
  }

  fun isAuto(it: Bookmarks.Item) = it.json.optBoolean("auto")

  /** MainActivity's screen tick. */
  @JvmStatic
  fun tick(a: MainActivity, t: Telemetry) {
    try {
      if (!cleaned) { cleaned = true; clean(a.applicationContext) }
      if (!on(a) || Replay.INSTANCE.active) {
        if (logic.steer == null) { logic.reset(); return }
      }
      val live = t.started && !Replay.INSTANCE.active
      val e = logic.feed(In(android.os.SystemClock.elapsedRealtime(), live, t.latActive, t.steeringPressed, t.steeringTorque,
        t.steeringAngleDeg, t.vEgo, t.leftBlinker, t.rightBlinker, t.model?.laneChanging == true))
      if (e == Event.START) item = a.hybQuietBookmark()?.also { save(a, it, logic.steer!!) }
      if (e == Event.END) {
        val it = item ?: return
        item = null
        save(a, it, logic.done!!)
        a.hybShowBookmark(it.dir, "🔖  You steered - bookmarked")
      }
    } catch (e: Exception) {
      Log.w(TAG, "tick", e)
      logic.reset()
      item = null
    }
  }

  private fun save(ctx: Context, it: Bookmarks.Item, s: Steer) {
    val metric = SpeedAlert.metric(ctx)
    Bookmarks.INSTANCE.update(it) { j: JSONObject -> j.put("auto", true).put("auto_text", s.text(metric)).put("steer", s.json()); Unit }
  }

  /** Goes by itself: made by itself, KEEP_DAYS days old and nothing said or written on it. */
  fun old(it: Bookmarks.Item, nowMs: Long) = isAuto(it) && it.atMs > 0 && nowMs - it.atMs > KEEP_DAYS * 86_400_000L &&
    it.note.isNullOrBlank() && !it.hasVoice

  private fun clean(ctx: Context) {
    Thread({
      try {
        for (it in Bookmarks.INSTANCE.list(ctx)) if (old(it, System.currentTimeMillis())) Bookmarks.INSTANCE.delete(it)
      } catch (e: Exception) {
        Log.w(TAG, "clean", e)
      }
    }, "bookmark-clean").start()
  }

  /** The bookmark just made: the newest folder, made at or after [sinceMs]. */
  fun newest(ctx: Context, sinceMs: Long): Bookmarks.Item? {
    val name = Bookmarks.INSTANCE.dir(ctx).list()?.maxOrNull() ?: return null
    return Bookmarks.INSTANCE.load(File(Bookmarks.INSTANCE.dir(ctx), name))?.takeIf { it.atMs >= sinceMs }
  }
}
