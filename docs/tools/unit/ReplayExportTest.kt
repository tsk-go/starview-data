package com.starpilot.starview

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** 2.98.0: the parts of a drive, the file names, the bookmarks in a drive, the tablet's pieces, the recording size and
 *  the in-memory switches (nothing saved). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReplayExportTest {
  private val wall0 = 1_797_528_000.0     // drive time 0 (a Thursday evening, UTC)

  private fun replaying(t: Double, dur: Double = 600.0, first: Int = 0) =
    Replay.INSTANCE.update(JSONObject().put("active", true).put("route", "000001c6--8409464079").put("t", t).put("dur", dur)
      .put("first", first).put("paused", true).put("wall0", wall0))

  @Test fun this_minute_is_the_segment_being_watched() {
    replaying(130.0)
    val p = ReplayExport.part("minute", null)!!
    assertEquals(120.0, p.from, 1e-9); assertEquals(180.0, p.to, 1e-9)
    assertEquals(2, p.segment); assertFalse(p.window)
  }

  @Test fun a_bookmarks_part_is_90_s_before_to_15_s_after_inside_the_drive() {
    replaying(130.0)
    val p = ReplayExport.part("bookmark", 300.0)!!
    assertEquals(210.0, p.from, 1e-9); assertEquals(315.0, p.to, 1e-9); assertTrue(p.window); assertNull(p.segment)
    val early = ReplayExport.part("bookmark", 40.0)!!
    assertEquals(0.0, early.from, 1e-9)
    val late = ReplayExport.part("bookmark", 595.0)!!
    assertEquals(600.0, late.to, 1e-9)
    assertNull(ReplayExport.part("bookmark", null))
  }

  @Test fun the_whole_drive_from_its_first_recorded_segment() {
    replaying(400.0, dur = 900.0, first = 3)
    val p = ReplayExport.part("drive", null)!!
    assertEquals(180.0, p.from, 1e-9); assertEquals(900.0, p.to, 1e-9); assertNull(p.segment); assertFalse(p.window)
  }

  @Test fun bookmarks_of_this_drive_only() {
    replaying(130.0)
    val ctx = RuntimeEnvironment.getApplication()
    val dir = Bookmarks.INSTANCE.dir(ctx)
    for ((id, at) in listOf("a" to wall0 + 300, "b" to wall0 - 4000, "c" to wall0 + 5000)) {
      File(dir, id).mkdirs()
      File(File(dir, id), "bookmark.json").writeText(JSONObject().put("at_ms", (at * 1000).toLong()).toString())
    }
    val b = ReplayExport.bookmarks(ctx)
    assertEquals(1, b.size)
    assertEquals(300.0, b[0].first, 0.01)
  }

  @Test fun file_names_say_when_and_which_screen() {
    replaying(130.0)
    val n = ReplayExport.fileName(ReplayExport.part("minute", null)!!, "comma")
    assertTrue(n, n.matches(Regex("drive-\\d{4}-\\d\\d-\\d\\d-\\d{4}-minute-3-comma\\.mp4")))
  }

  @Test fun the_tablets_pieces_are_the_road_and_every_widget_of_the_screen_editor() {
    val ctx = RuntimeEnvironment.getApplication()
    val hud = HudLayout(ctx)
    val all = TabletPieces.all(hud)
    val keys = all.map { it.key }
    for (r in TabletPieces.ROAD) assertTrue(r.key, r.key in keys)
    for (it in hud.items) assertTrue(it.key, it.key in keys)
    assertEquals(1, keys.count { it == "roadArrow" })
    assertEquals("Buttons", all.first { it.key == "bookmarkBtn" }.group)
    assertEquals("Speed", all.first { it.key == "maxCard" }.group)
  }

  @Test fun the_recording_is_at_most_1920_wide_and_even() {
    assertEquals(1920 to 1200, ExportRecorder.size(2560, 1600))
    assertEquals(1920 to 1200, ExportRecorder.size(1920, 1200))
    assertEquals(1280 to 800, ExportRecorder.size(1280, 800))
    val (w, h) = ExportRecorder.size(2000, 1200)
    assertTrue(w <= 1920 && w % 16 == 0 && h % 16 == 0)
  }

  @Test fun held_switches_live_in_memory_only() {
    val ctx = RuntimeEnvironment.getApplication()
    val ui = UiSettings(ctx)
    ui.set("lane_lines", true)
    UiSettings.hybHold("lane_lines", false)
    assertFalse(ui.get("lane_lines"))
    assertTrue(ctx.getSharedPreferences("starview_ui", 0).getBoolean("lane_lines", false))
    UiSettings.hybHold("lane_lines", true)
    assertTrue(ui.get("lane_lines"))
  }
}
