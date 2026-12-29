package com.starpilot.starview

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 2.90.14: the destination's address read for the arrival card and the Scene's house-number label (made-up places). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ArrivalTest {
  private fun p(name: String?, address: String?) = Arrival.parse(name, address)

  @Test fun theHouseNumberStreetAndTown() {
    assertEquals(Arrival.Address("100", "Example Street", "Sampletown, New York", ""),
      p("100 Example Street", "100 Example Street, Sampletown, New York 10000, United States"))
    // Google's form, and a saved place's own name kept
    assertEquals(Arrival.Address("100", "Example St", "Sampletown, NY", "Home"), p("Home", "100 Example St, Sampletown, NY 10000, USA"))
    // a business: its name first in the address, the number in the next part
    assertEquals(Arrival.Address("4210", "Main St", "Sampletown, NY", "Joe's Pizza"), p("Joe's Pizza", "Joe's Pizza, 4210 Main St, Sampletown, NY 10000, USA"))
    // numbers with a letter or a range
    assertEquals("12A", p(null, "12A Sample Pkwy, Sampletown, NY").number)
    assertEquals("101-15", p(null, "101-15 Sample Blvd, Sampletown, NY 10000").number)
    // only a name and no address: the name itself is the address
    assertEquals(Arrival.Address("88", "Avenue Z", "Sampletown", ""), p("88 Avenue Z, Sampletown", null))
  }

  @Test fun placesWithoutAHouseNumber() {
    // the first part is the town, not a street
    assertEquals(Arrival.Address("", "", "Sampletown, NY", "City Airport"), p("City Airport", "Sampletown, NY 10000, USA"))
    assertEquals("City Airport", p("City Airport", "Sampletown, NY 10000, USA").tag())
    // a street without a number
    assertEquals(Arrival.Address("", "Sample Pkwy", "Sampletown, NY", "Bay Park"), p("Bay Park", "Sample Pkwy, Sampletown, NY 10000"))
    // a long name makes no label (the card still shows it)
    assertEquals("", p("The Big Long Shopping Center Name", "Sampletown, NY").tag())
    assertEquals(Arrival.Address("", "", "", "Home"), p("Home", null))
  }

  @Test fun fromFiveHundredFeetOnTheArrivalOnly() {
    val dest = JSONObject().put("name", "Home").put("address", "100 Example St, Sampletown, NY 10000").put("latitude", 40.0).put("longitude", -50.0)
    fun nav(type: String, m: Double, mod: String = "right") = JSONObject().put("maneuverType", type).put("maneuverDistance", m)
      .put("maneuverModifier", mod).put("distanceRemaining", m)
    assertNull(Arrival.of(nav("arrive", 160.0), dest))                     // 525 ft: not yet
    assertNull(Arrival.of(nav("turn", 100.0), dest))                       // a last turn first: still the turn
    val a = Arrival.of(nav("arrive", 120.0), dest)
    assertNotNull(a); a!!
    assertEquals("100", a.addr.number); assertEquals(1, a.side); assertEquals(false, a.arrived)
    assertEquals(-1, Arrival.of(nav("arrive", 30.0, "left"), dest)!!.side)
    assertEquals(false, Arrival.of(nav("arrive", 30.0, "left"), dest)!!.arrived)      // 100 ft: still counting
    assertEquals(true, Arrival.of(nav("arrive", 10.0, "left"), dest)!!.arrived)
    assertEquals(0, Arrival.of(nav("arrive", 60.0, ""), dest)!!.side)
    // no copy of the destination on the tablet: the instruction's own destination name
    assertEquals("Home", Arrival.of(nav("arrive", 60.0).put("destination", "Home"), null)!!.addr.name)
  }
}
