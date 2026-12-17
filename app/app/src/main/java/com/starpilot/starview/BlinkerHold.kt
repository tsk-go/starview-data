package com.starpilot.starview

import kotlin.math.hypot

/**
 * 2.96.0: the street check works at a red light (owner's Dec 17 drive: turns from a red light or behind cars not taken,
 * "it forgets or something"). BlinkerTurn looks for a street on the blinker's side only with a heading, and the GPS
 * gives one only above 2 m/s (4.5 mph). A blinker put on at a stop or crawling behind cars found no street, so the
 * tablet told the comma "none" (no street there) and the comma held its turn back until the van passed 4.5 mph - about
 * 1.5 s after pulling away, already in the intersection (12:29 and 12:31 that day). Turning the blinker off and on at
 * the light lost a street already found the same way.
 *
 * The van doesn't turn while it stands: the last heading seen moving stays good while the van is within HOLD_M of
 * where it was seen. With no heading at all the tablet says nothing (not "none"), so the comma does what it does
 * without the tablet (StarPilot's Turn Signal Guidance). BlinkerTurn.tick calls both (a hybrid patch in the shipped
 * build, the same calls in our source).
 */
object BlinkerHold {
  const val HOLD_M = 15.0

  @Volatile private var yaw = Double.NaN
  @Volatile private var e = Double.NaN
  @Volatile private var n = Double.NaN
  @Volatile private var known = false

  /** The heading to look for streets with: [yawNow] when the GPS has one, else the last one while the van is still
   *  where it was seen (NaN when there is none). [pos] is the van in OsmRoads' local frame. */
  @JvmStatic
  fun heading(pos: kotlin.Pair<Double, Double>?, yawNow: Double): Double {
    val pe = pos?.first; val pn = pos?.second
    if (!yawNow.isNaN()) {
      yaw = yawNow
      e = pe ?: Double.NaN; n = pn ?: Double.NaN
      known = true
      return yawNow
    }
    known = pe != null && pn != null && !yaw.isNaN() && !e.isNaN() && hypot(pe - e, pn - n) <= HOLD_M
    return if (known) yaw else Double.NaN
  }

  /** Whether "no street on that side" may be said: only when the street map placed us and there is a heading. */
  @JvmStatic
  fun mappedForNone(): Boolean = known && BlinkerTurn.INSTANCE.mapped
}
