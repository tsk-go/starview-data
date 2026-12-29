package com.starpilot.starview

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import org.json.JSONObject

/**
 * 3.2.0: StarPilot's own route prompts on the tablet, answered with the blinker (openpilot patch 144, route_prompts.py).
 *
 * With Experimental Navigation StarPilot asks "Move left for route - signal to change lanes" and "Turning left on route -
 * signal". The comma does the work (it knows the prompt and holds the relay box): a nudge of the wheel answers a lane
 * prompt, a turn's blinker comes on by itself. Here: the switch (Blinker & lane changes page) and the card, in the place of
 * the "Change lanes?" card, which stays away while StarPilot is asking. The comma sends it as `rp` in the "i" block:
 * {on, k: lane / turn / "", s: left / right, st: ask / on, m: metres}; no `rp` = a comma without it.
 */
object RoutePrompt {
  private const val TAG = "StarView/RoutePrompt"

  class State(val on: Boolean, val kind: String, val side: String, val st: String, val metres: Int) {
    val up: Boolean get() = on && kind.isNotEmpty() && side.isNotEmpty()
    val signaling: Boolean get() = st == "on"
  }

  fun of(rp: Any?): State? {
    val j = rp as? JSONObject ?: return null
    return State(j.optBoolean("on"), j.optString("k"), j.optString("s"), j.optString("st"), j.optInt("m"))
  }

  fun far(m: Int, metric: Boolean): String = when {
    m <= 0 -> ""
    metric -> if (m < 1000) "${m / 10 * 10} m" else "%.1f km".format(m / 1000.0)
    m < 300 -> "${(m * 3.28084 / 10).toInt() * 10} ft"
    else -> "%.1f mi".format(m / 1609.34)
  }

  /** The card's two lines. */
  fun words(s: State, changing: Boolean, metric: Boolean): Pair<String, String> {
    val side = s.side.uppercase()
    val d = far(s.metres, metric)
    val at = if (d.isEmpty()) "" else "in $d  ·  "
    return when {
      s.kind == "turn" && s.signaling -> "Turning $side on route" to "signaling" + if (d.isEmpty()) "" else "  ·  $d"
      s.kind == "turn" -> "Turning $side on route" to at + "the blinker comes on by itself"
      s.signaling && changing -> "Changing lanes $side" to "for the route"
      s.signaling -> "Signaling $side…" to "waiting for StarPilot to start the lane change"
      else -> "Move $side for route" to at + "nudge the wheel ${s.side}"
    }
  }

  /** After MainActivity's own screen tick, so the old card it may just have shown goes away in the same frame. */
  fun tick(a: MainActivity, t: Telemetry) {
    try {
      val old = a.findViewById<View>(R.id.laneSuggest) ?: return
      val parent = old.parent as? FrameLayout ?: return
      val s = if (t.started && !Replay.INSTANCE.active) of(t.info["rp"]) else null
      var card = parent.findViewWithTag<RoutePromptView>(TAG)
      if (s == null || !s.up) {
        card?.visibility = View.GONE
        return
      }
      if (card == null) {
        card = RoutePromptView(a).also { it.tag = TAG }
        parent.addView(card, FrameLayout.LayoutParams(old.layoutParams as FrameLayout.LayoutParams))
      }
      follow(old, card)
      card.show(s, t.model?.laneChanging == true, SpeedAlert.metric(a))
      card.visibility = View.VISIBLE
      old.visibility = View.GONE
    } catch (e: Exception) {
      Log.w(TAG, "tick", e)
    }
  }

  /** the "Change lanes?" card's place and size, wherever the screen editor put it */
  private fun follow(old: View, card: View) {
    val from = old.layoutParams as FrameLayout.LayoutParams
    val to = card.layoutParams as FrameLayout.LayoutParams
    if (to.width != from.width || to.height != from.height || to.gravity != from.gravity || to.leftMargin != from.leftMargin ||
        to.topMargin != from.topMargin || to.rightMargin != from.rightMargin || to.bottomMargin != from.bottomMargin ||
        to.marginStart != from.marginStart || to.marginEnd != from.marginEnd) card.layoutParams = FrameLayout.LayoutParams(from)
    card.scaleX = old.scaleX; card.scaleY = old.scaleY
    card.pivotX = old.pivotX; card.pivotY = old.pivotY
    card.translationX = old.translationX; card.translationY = old.translationY; card.translationZ = old.translationZ
  }

  fun cancel() { Link.data?.request("route_prompts", mapOf("op" to "cancel")) }

  // ---- the switch

  const val TITLE = "Follow StarPilot's prompts"
  const val TEXT = "With a route. When StarPilot asks for a lane change, nudge the wheel that way: the blinker goes on and StarPilot " +
    "moves over. No nudge, nothing happens. Before a turn the blinker goes on by itself, about 100 ft before the corner. " +
    "Never toward a car in your blind spot.\nLane prompts come only with StarPilot's Experimental Navigation on (Galaxy › Navigation). " +
    "While StarPilot is asking, the tablet's own cards and blinkers below wait."
  const val MISSING = "This needs the comma software with StarPilot's Experimental Navigation."

  /** the top of Tablet › Settings › Blinker & lane changes (SettingsActivity.tabletBlinkerPage, right after its first note) */
  @JvmStatic
  fun hybRow(a: Activity, col: LinearLayout) {
    try {
      val ui = CarUi(a, false)
      col.addView(ui.header("StarPilot's navigation"), ui.lp(0, 4))
      val (row, text) = ui.row(TITLE, TEXT, 0, null, null)
      val sw = ui.bigSwitch()
      var asking = true
      fun paint(on: Boolean?) {
        asking = true
        sw.isEnabled = on != null
        row.alpha = if (on != null) 1f else 0.55f
        sw.isChecked = on == true
        text?.text = if (on != null) TEXT else "$TEXT\n$MISSING"
        asking = false
      }
      paint(of(Link.telemetry?.info?.get("rp"))?.on)
      sw.setOnCheckedChangeListener { _, v ->
        if (asking) return@setOnCheckedChangeListener
        val data = Link.data
        if (data == null) { paint(!v); Toast.makeText(a, "Not connected to the comma", Toast.LENGTH_SHORT).show(); return@setOnCheckedChangeListener }
        data.request("route_prompts", mapOf("op" to "set", "on" to v)) { r ->
          if (!r.optBoolean("ok")) {
            paint(!v)
            Toast.makeText(a, "The comma didn't take it: " + r.optString("error"), Toast.LENGTH_LONG).show()
          }
        }
      }
      row.addView(sw)
      row.setOnClickListener { if (sw.isEnabled) sw.toggle() }
      col.addView(row, ui.lp(0, 10))
    } catch (e: Exception) {
      Log.w(TAG, "row", e)
    }
  }
}

/** The card: the "Change lanes?" card's look, with what StarPilot asks for. */
class RoutePromptView(ctx: Context) : View(ctx) {
  private val d = ctx.resources.displayMetrics.density
  private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
  private val p = Paint(Paint.ANTI_ALIAS_FLAG)
  private val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD; textSize = 22f * d }
  private val sub = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(226, 232, 240); textSize = 15f * d }
  private val btn = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD; textSize = 17f * d; textAlign = Paint.Align.CENTER }
  private val cancelR = RectF()
  private var s = RoutePrompt.State(false, "", "", "", 0)
  private var changing = false
  private var metric = false

  fun show(state: RoutePrompt.State, changing: Boolean, metric: Boolean) {
    s = state; this.changing = changing; this.metric = metric
    invalidate()
  }

  private fun colour(lit: Boolean): Int = when {
    s.kind == "lane" && s.signaling && changing -> Color.rgb(20, 120, 60)
    s.signaling -> if (lit) Color.rgb(20, 90, 160) else Color.rgb(14, 62, 112)
    s.kind == "lane" -> if (lit) Color.rgb(200, 120, 0) else Color.rgb(90, 55, 0)
    else -> Color.argb(220, 30, 34, 42)
  }

  override fun onDraw(c: Canvas) {
    if (!s.up) return
    val w = width.toFloat(); val h = height.toFloat(); val pad = 14f * d
    bg.color = colour((System.currentTimeMillis() / 400) % 2 == 0L)
    c.drawRoundRect(0f, 0f, w, h, 18f * d, 18f * d, bg)
    val sz = 24f * d; val ax = pad + 28f * d
    arrow(c, ax, h / 2, sz, if (s.side == "left") -1 else 1)
    val tx = ax + sz + 18f * d
    var right = w - pad
    cancelR.setEmpty()
    if (s.signaling && !changing) {
      cancelR.set(w - pad - 94f * d, pad, w - pad, h - pad)
      p.color = Color.argb(160, 0, 0, 0)
      c.drawRoundRect(cancelR, 12f * d, 12f * d, p)
      c.drawText("Cancel", cancelR.centerX(), cancelR.centerY() + 6f * d, btn)
      right = cancelR.left - 10f * d
    }
    val (a, b) = RoutePrompt.words(s, changing, metric)
    fun line(text: String, paint: TextPaint, y: Float) = c.drawText(TextUtils.ellipsize(text, paint, right - tx, TextUtils.TruncateAt.END).toString(), tx, y, paint)
    line(a, title, h / 2 - 4f * d)
    line(b, sub, h / 2 + 20f * d)
    postInvalidateDelayed(200)
  }

  private fun arrow(c: Canvas, x: Float, y: Float, sz: Float, dir: Int) {
    val path = Path().apply {
      moveTo(x + dir * sz, y); lineTo(x, y - sz * .8f); lineTo(x, y - sz * .35f); lineTo(x - dir * sz, y - sz * .35f)
      lineTo(x - dir * sz, y + sz * .35f); lineTo(x, y + sz * .35f); lineTo(x, y + sz * .8f); close()
    }
    p.color = Color.WHITE
    c.drawPath(path, p)
  }

  override fun onTouchEvent(e: MotionEvent): Boolean {
    if (cancelR.isEmpty || !cancelR.contains(e.x, e.y)) return false
    if (e.actionMasked == MotionEvent.ACTION_UP) RoutePrompt.cancel()
    return true
  }
}
