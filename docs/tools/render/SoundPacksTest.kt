package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Nov 30 sync: the Sounds page's sound pack list with Galaxy's new Remove (SoundPacks). Which button each pack gets,
 * when it can be pressed, and a picture (picOut/sound_packs.png).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
class SoundPacksTest {
  private val out = System.getProperty("picOut") ?: "/tmp"

  private fun pack(id: String, name: String, installed: Boolean) = JSONObject().put("id", id).put("name", name).put("installed", installed)
  private fun job(pack: String, state: String, bytes: Long = 0, total: Long = 0) =
    JSONObject().put("id", "abc").put("pack", pack).put("state", state).put("bytes", bytes).put("total", total)

  @Test fun eachPackGetsItsButton() {
    val inst = pack("chime", "Chime", true)
    val fresh = pack("retro", "Retro", false)
    assertEquals(SoundPacks.Line("Installed - choose it with Sound Pack above", "Remove", true), SoundPacks.line(inst, null, true))
    assertEquals(SoundPacks.Line(null, "Install", true), SoundPacks.line(fresh, null, true))
    // not parked: nothing can be installed or removed
    assertEquals(false, SoundPacks.line(inst, null, false).enabled)
    assertEquals(false, SoundPacks.line(fresh, null, false).enabled)
    // one downloading: that one can be cancelled (with its progress), the others wait
    val j = job("retro", "downloading", 42, 100)
    assertEquals(SoundPacks.Line("Downloading… 42 %", "Cancel", true), SoundPacks.line(fresh, j, true))
    assertEquals(false, SoundPacks.line(inst, j, true).enabled)
    assertEquals("Verifying… 100 %", SoundPacks.line(fresh, job("retro", "verifying", 5, 5), true).sub)
    // a finished or failed job is no longer running
    assertEquals(true, SoundPacks.line(inst, job("retro", "failed"), true).enabled)
    assertEquals(true, SoundPacks.line(inst, job("retro", "complete"), true).enabled)
  }

  @Test fun picture() {
    val ctx = RuntimeEnvironment.getApplication()
    val ui = CarUi(ctx, false)
    val col = LinearLayout(ctx)
    col.orientation = LinearLayout.VERTICAL
    col.setPadding(ui.dp(24), ui.dp(16), ui.dp(24), ui.dp(16))
    col.addView(ui.header("Sound packs"))
    val box = LinearLayout(ctx)
    box.orientation = LinearLayout.VERTICAL
    col.addView(box)
    val o = JSONObject().put("parked", true).put("packs", JSONArray()
      .put(pack("chime", "Chime", true)).put(pack("retro", "Retro arcade", false)).put(pack("calm", "Calm voice", true)))
      .put("job", JSONObject.NULL)
    SoundPacks.draw(ctx, ui, null, box, o, null)
    val w = 1500; val h = 720
    col.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
    col.layout(0, 0, w, h)
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    Canvas(b).drawColor(CarUi.Companion.getBG())
    col.draw(Canvas(b))
    FileOutputStream(File(out, "sound_packs.png")).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    assertEquals(3, box.childCount)
  }
}
