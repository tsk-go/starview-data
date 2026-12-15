package com.starpilot.starview

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Dec 15 sync: Galaxy's Alpha Long and CAN cable locks (galaxy-setting-row.js / alpha-why.js), GalaxyMirror.locks */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GalaxyLocksTest {
  private fun row(vararg pairs: Pair<String, Any>) = JSONObject().also { o -> for ((k, v) in pairs) o.put(k, v) }

  @Test fun aRowWithoutLocksIsLeftAsItIs() {
    val o = row("label" to "Curve speed", "value" to "On", "reason" to "Slows for curves.")
    assertSame(o, GalaxyMirror.locks(o))
  }

  @Test fun anAlphaLockedRowSaysWhatItNeedsAndWhy() {
    val r = GalaxyRow(0, row("label" to "Speed Limit Controller", "value" to "Off", "available" to false, "alphaLong" to true,
                             "reason" to "Alpha Long Required. Matches the posted limit."))
    val text = r.shownReason
    assertTrue(text, text.startsWith("🔒 Alpha Long Required. This setting requires Alpha Longitudinal."))
    assertTrue(text, text.contains("next car start"))
    assertTrue(text, text.endsWith("\nMatches the posted limit."))      // the notice isn't said twice
    assertFalse(r.available)
  }

  @Test fun aCableLockedRowGetsTheCableText() {
    val o = GalaxyMirror.locks(row("label" to "Sync set speed", "available" to false, "cableRequired" to true, "alphaLong" to true,
                                    "reason" to ""))
    val text = o.getString("reason")
    assertTrue(text, text.startsWith("🔒 CAN Cable Required. The Tesla CAN add-on cable was not detected"))
    assertFalse(text, text.contains("Alpha"))                            // the cable comes first, as in Galaxy
  }

  @Test fun choicesThatNeedAlphaLongAreNotOffered() {
    val o = row("label" to "Wheel button", "value" to "Pause steering", "choices" to JSONArray(listOf("Pause steering", "Cycle personality",
                "Set speed", "Nothing")), "alphaLongChoices" to JSONArray(listOf("Cycle personality", "Set speed")), "reason" to "What it does.")
    val r = GalaxyRow(0, o)
    assertEquals(listOf("Pause steering", "Nothing"), r.choices)
    assertEquals("🔒 Alpha Long Required: Cycle personality, Set speed.\nWhat it does.", r.shownReason)
  }
}
