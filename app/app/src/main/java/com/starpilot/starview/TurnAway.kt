package com.starpilot.starview

import java.util.WeakHashMap

/**
 * 3.1.1 (owner's bookmark Dec 28, "Almost drove me into a car"): the route turn's blinker only for a turn we are coming to.
 *
 * He had made the route's last left turn, turned around and come back out the other way. The route still said "turn left"
 * at the corner beside him, and its distance grew: 9 ft, 14, 20, 30 ... TurnSignal (2.84.1's code) only looks at how far
 * the turn is, so it put the left blinker on, the comma took it as the route's turn and at 13 mph the van turned left
 * where there is no street. (The comma, openpilot patch 135, now sees it too and asks for a new route.)
 *
 * Now the distance must have come down by TOWARD_M before the blinker comes on, and a blinker that is on for a turn that
 * falls behind (AWAY_M farther than at its nearest, the wheel not turned into it) goes off.
 * Called from TurnStop.seen at the start of TurnSignal.update; TurnLead.start asks [blocked].
 */
object TurnAway {
  const val TOWARD_M = 3.0
  const val AWAY_M = 6.0
  const val WHEEL = 45f          // degrees toward the turn: already turning

  @JvmField var on = true        // tests compare with 3.1.0

  class S {
    var key = ""
    var stamp = Double.NaN
    var high = 0.0
    var low = 0.0
    var way = 0                  // 1 coming to it, -1 driving away, 0 not known yet

    fun feed(k: String, at: Double, d: Double) {
      if (k != key) { key = k; stamp = at; high = d; low = d; way = 0; return }
      if (at == stamp) return
      stamp = at
      if (way <= 0) high = maxOf(high, d)
      if (way >= 0) low = minOf(low, d)
      if (way <= 0 && d <= high - TOWARD_M) { way = 1; low = d }
      else if (way >= 0 && d >= low + AWAY_M) { way = -1; high = d }
    }
  }

  private val all = WeakHashMap<TurnSignal, S>()
  @Volatile private var last: S? = null

  /** no blinker for this turn now: we aren't coming to it */
  val blocked: Boolean get() = on && last.let { it != null && it.way != 1 }

  fun seen(t: TurnSignal, i: TurnSignal.In) {
    val nav = i.nav ?: return
    val d = nav.optDouble("maneuverDistance", Double.NaN)
    if (!d.isFinite()) return
    val s = synchronized(all) { all.getOrPut(t) { S() } }
    last = s
    s.feed(nav.optString("maneuverType") + "|" + nav.optString("maneuverModifier") + "|" + nav.optString("maneuverPrimaryText"),
      nav.optDouble("updatedAtMonotonic", 0.0), d)
    if (on && s.way < 0 && t.state == TurnSignal.State.SIGNALING && !(i.steerDeg.isFinite() && i.steerDeg * -t.dir >= WHEEL)) t.cancel(i.nowMs)
  }
}
