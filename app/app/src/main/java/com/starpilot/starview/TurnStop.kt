package com.starpilot.starview

import java.util.WeakHashMap

/**
 * 2.95.3 (owner's bookmark Dec 16, stopped for someone crossing in the middle of a right turn: "If it takes more than a
 * few seconds I guess the model forgets what he's doing. And he's not turning anymore and it's straightening out the
 * wheel"): **a stop in the middle of a turn is not the end of the turn.**
 *
 * TurnSignal (2.84.1's code) lets the route turn's blinker go when the turn looks done: the van has turned 63 degrees
 * and its yaw rate fell to a third of its peak, or 54 degrees and the yaw rate calm for half a second. Standing still,
 * both are true - so stopping 55 - 65 degrees into a turn let the blinker go at the stop, and with it the comma's turn
 * (its turn desire needs the blinker), and on pulling away the driving model, which had forgotten the turn, steered for
 * straight ahead.
 *
 * Now a "turned" finish is refused while the wheel is still turned 45 degrees or more toward the turn and the van is
 * under 2 mph; after such a stop, also while it is under 10 mph and the wheel still that far over (pulling away the yaw
 * rate is low against its peak, so the yaw rule would end it at once). The turn ends when the wheel comes back, as
 * at the end of any turn. A stop with the wheel straight (in a queue after the turn) ends it as before. The other blinker,
 * TurnSignal's 3 minutes, Park, a changed route and the driver's cancel end it as before. The comma (openpilot patch
 * 105) keeps the turn desire on through the stop while this blinker stays on.
 *
 * 2.84.1's code calls in twice (patches.py): `seen` at the start of `update`, `veto` at the start of `finish`.
 */
object TurnStop {
  const val MOVING = 0.9f          // m/s (2 mph): under it the van is standing or creeping
  const val GONE = 4.5f            // m/s (10 mph): past it, a stop earlier in the turn no longer holds it
  const val WHEEL = 45f            // degrees of steering wheel toward the turn: still turning
  const val MAX_MS = 180_000L      // TurnSignal's own 3 minutes

  @JvmField var on = true          // tests compare with 2.95.2's behaviour

  class S {
    var signaling = false
    var startMs = 0L
    var stopped = false            // stood still in this turn with the wheel turned
    var last: TurnSignal.In? = null
    var vetoes = 0
  }

  private val all = WeakHashMap<TurnSignal, S>()

  @JvmStatic
  fun state(t: TurnSignal): S? = synchronized(all) { all[t] }

  /** The wheel's angle toward the turn (TurnSignal's own `steerDeg * -dir`); NaN when unknown. */
  private fun toward(t: TurnSignal, i: TurnSignal.In): Float {
    val w = i.steerDeg
    return if (w.isFinite() && t.dir != 0) w * -t.dir else Float.NaN
  }

  @JvmStatic
  fun seen(t: TurnSignal?, i: TurnSignal.In?) {
    if (t == null || i == null) return
    TurnAway.seen(t, i)            // 3.1.1: the turn must be ahead of us
    val s = synchronized(all) { all.getOrPut(t) { S() } }
    val signaling = t.state == TurnSignal.State.SIGNALING
    if (signaling && !s.signaling) {
      s.startMs = i.nowMs
      s.stopped = false
    }
    s.signaling = signaling
    s.last = i
    if (signaling && i.vEgo < MOVING && toward(t, i) >= WHEEL) s.stopped = true
  }

  /** true: TurnSignal must not finish with [text] now. */
  @JvmStatic
  fun veto(t: TurnSignal?, text: String?): Boolean {
    if (!on || t == null || text == null || !text.startsWith("turned")) return false
    val s = state(t) ?: return false
    val i = s.last ?: return false
    if (!s.signaling || t.state != TurnSignal.State.SIGNALING) return false
    val other = if (t.dir < 0) i.rightBlinker else i.leftBlinker
    if (other || i.nowMs - s.startMs > MAX_MS) return false
    val w = toward(t, i)
    if (!w.isFinite() || w < WHEEL) return false
    val hold = i.vEgo < MOVING || (s.stopped && i.vEgo < GONE)
    if (hold) s.vetoes++
    return hold
  }
}
