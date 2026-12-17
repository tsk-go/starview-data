package com.starpilot.starview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * 2.96.0 BlinkerHold: the street check at a red light (the owner's Dec 17 drive: at 12:29 and 12:31 the blinker went
 * on at a stop, the tablet had no heading, said "no street there", and the comma held the turn back until 4.5 mph).
 */
class BlinkerHoldTest {
  private fun at(e: Double, n: Double) = kotlin.Pair(e, n)

  @Test fun theLastHeadingStaysWhileTheVanStands() {
    val north = PI / 2
    assertEquals(north, BlinkerHold.heading(at(0.0, 0.0), north), 1e-9)          // moving: the GPS's own
    assertEquals(north, BlinkerHold.heading(at(0.5, 3.0), Double.NaN), 1e-9)     // stopped a few feet on
    assertEquals(north, BlinkerHold.heading(at(1.0, 14.0), Double.NaN), 1e-9)    // crept up in a queue
    assertTrue(BlinkerHold.heading(at(0.0, 20.0), Double.NaN).isNaN())           // 65 ft on without one: gone
    assertFalse(BlinkerHold.mappedForNone())                                     // and no "none" then
  }

  @Test fun noPositionNoHeading() {
    BlinkerHold.heading(at(0.0, 0.0), 0.0)
    assertTrue(BlinkerHold.heading(null, Double.NaN).isNaN())
    assertFalse(BlinkerHold.mappedForNone())
  }

  @Test fun theKeeperFindsTheCornerAtAStopWithTheHeldHeading() {
    // the blinker put on at the light, the van standing (0 m/s): BlinkerTurn's own Keeper (2.84.1's code)
    val yaw = BlinkerHold.heading(at(0.0, 0.0), PI / 2).let { BlinkerHold.heading(at(0.0, 0.0), Double.NaN) }
    val corner = BlinkerTurn.Corner(0.0, 12.0, 12.0, -1, "a street")
    val k = BlinkerTurn.Keeper()
    val side = k.tick(true, -1, 0.0, false, at(0.0, 0.0), yaw) { _, _, _, _ -> listOf(corner) }
    assertEquals(-1, side)                                                     // "left": a street there
    // without it (2.95.3): no heading, no search, nothing found -> the tablet said "none"
    val k2 = BlinkerTurn.Keeper()
    assertEquals(0, k2.tick(true, -1, 0.0, false, at(0.0, 0.0), Double.NaN) { _, _, _, _ -> listOf(corner) })
  }
}
