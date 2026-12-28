package com.starpilot.starview

/**
 * 2.98.1 (Dec 20, owner: "I don't want turn signals to be turned on so early it should turn on right before the turn";
 * on the law: "Yes"): where the route turn's blinker comes on.
 *
 * 2.84.1's rule (TurnSignal.Companion.startDistance) signalled up to 12 s plus 15 m before the turn (at 20 mph about
 * 360 ft), so at a red light with cars ahead the blinker was on 150 - 200 ft back from the corner, and the comma's
 * driving model (Parallax above all, which reads the lamp itself) took it as "turn now" toward the parked cars.
 * Now it comes on about 105 ft before the turn at every speed: on for the whole last 100 ft that New York's law asks
 * (VTL 1163(b)), with a step to spare for the 20 ticks a second and the route's distance. A street crossing ours
 * before the turn still holds it until we are past it (2.84.1's rule, kept: never more than 5 m short of 100 ft).
 * Moving into a turn lane is LaneSuggest's own signal ("lane"), not this one.
 */
object TurnLead {
    const val START_M = 32.0      // ~105 ft
    const val FLOOR_M = 31.5      // 2.84.1's floor, ~103 ft

    @JvmStatic
    fun start(v: Double, minLc: Double, useTurnDesires: Boolean, crossGap: Double): Double {
        if (TurnAway.blocked) return -1.0   // 3.1.1: never for a turn we are driving away from
        var s = START_M
        if (crossGap.isFinite() && crossGap - 5.0 >= TurnSignal.LAW_M) s = minOf(s, crossGap - 5.0)
        return maxOf(s, FLOOR_M)
    }
}
