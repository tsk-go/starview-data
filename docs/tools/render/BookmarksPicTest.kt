package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Switch
import android.widget.TextView
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 3.1.0: Settings > Bookmarks with the ones made by themselves (BookmarksPage), the card after he let go, which old ones
 * go by themselves, and a log piece only once in the zip. Writes picOut/bookmarks_page.png, bookmarks_steering.png and
 * bookmark_card.png (made-up bookmarks, a drawn road in place of the camera).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
class BookmarksPicTest {
  private val out = System.getProperty("picOut") ?: "/tmp"
  private val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
  private var at = 1_798_480_000_000L

  private fun make(auto: String?, title: String, place: String, speed: String, note: String = "", id: String = "b$at"): Bookmarks.Item {
    val d = File(Bookmarks.INSTANCE.dir(a), id).apply { mkdirs() }
    val j = JSONObject().put("id", id).put("at_ms", at).put("speed", speed).put("place", place).put("note", note).put("lane", JSONObject().put("label", title))
    if (auto != null) j.put("auto", true).put("auto_text", auto)
    File(d, "bookmark.json").writeText(j.toString())
    val b = Bitmap.createBitmap(1344, 760, Bitmap.Config.ARGB_8888)
    val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.shader = LinearGradient(0f, 0f, 0f, 420f, Color.rgb(118, 146, 176), Color.rgb(206, 214, 222), Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, 1344f, 420f, p); p.shader = null
    p.color = Color.rgb(74, 78, 84); c.drawRect(0f, 420f, 1344f, 760f, p)
    p.color = Color.WHITE; p.strokeWidth = 9f
    c.drawLine(640f, 420f, 180f, 760f, p); c.drawLine(700f, 420f, 1160f, 760f, p)
    FileOutputStream(File(d, "picture.jpg")).use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    at -= 97_000
    return Bookmarks.INSTANCE.load(d)!!
  }

  private fun settle() { repeat(20) { Thread.sleep(40); shadowOf(Looper.getMainLooper()).idle() } }

  private fun shoot(v: View, w: Int, name: String, maxH: Int = 1700) {
    v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
    v.layout(0, 0, w, v.measuredHeight)
    val b = Bitmap.createBitmap(w, minOf(maxH, v.measuredHeight), Bitmap.Config.ARGB_8888)
    val c = Canvas(b); c.drawColor(CarUi.Companion.getBG()); v.draw(c)
    FileOutputStream(File(out, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
  }

  private fun all(v: View, to: MutableList<View> = mutableListOf()): List<View> {
    to += v
    if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), to)
    return to
  }

  private fun words(v: View) = all(v).filterIsInstance<TextView>().map { it.text.toString() }
  private fun column(p: BookmarksPage) = p.getChildAt(0)

  private fun some() {
    make("You steered left for 3 s at 9 mph", "Lane 1 of 2", "Example Avenue", "9 mph")
    make(null, "Lane 2 of 3", "Sample Parkway", "46 mph", "It hugged the right line here")
    make("You steered right for 6 s at 12 mph", "Lane 1 of 1", "Test Street", "12 mph")
    make("You steered for 11 s at 7 mph", "Lane 2 of 2", "Example Avenue", "7 mph")
  }

  @Test fun thePage() {
    some()
    val p = BookmarksPage(a, CarUi(a, false))
    settle()
    shoot(column(p), 2200, "bookmarks_page.png", 2300)
    var w = words(p)
    assertTrue(w.containsAll(listOf("All  4", "Mine  1", "Steering  3", "You steered left for 3 s at 9 mph", "✎ It hugged the right line here")))
    all(p).filterIsInstance<TextView>().first { it.text == "Steering  3" }.performClick()
    settle()
    shoot(column(p), 2200, "bookmarks_steering.png", 2300)
    w = words(p)
    assertFalse("✎ It hugged the right line here" in w)
    assertTrue("Delete all 3 steering bookmarks" in w)
    all(p).filterIsInstance<TextView>().first { it.text == "Mine  1" }.performClick()
    w = words(p)
    assertTrue("✎ It hugged the right line here" in w && w.none { it.startsWith("You steered") })
    val sw = all(p).filterIsInstance<Switch>().single()
    assertTrue(sw.isChecked && TakeoverMark.on(a))
    sw.toggle()
    assertFalse(TakeoverMark.on(a))
    assertFalse(all(BookmarksPage(a, CarUi(a, false))).filterIsInstance<Switch>().single().isChecked)
    TakeoverMark.set(a, true)
  }

  @Test fun manyComeAPageAtATime() {
    for (i in 0 until 75) make("You steered left for 2 s at ${i + 3} mph", "", "", "", id = "m%03d".format(i))
    val p = BookmarksPage(a, CarUi(a, false))
    fun n() = words(p).count { it.startsWith("You steered") }
    assertEquals(30, n())
    all(p).filterIsInstance<TextView>().first { it.text == "Show 30 more" }.performClick()
    assertEquals(60, n())
    all(p).filterIsInstance<TextView>().first { it.text == "Show 15 more" }.performClick()
    assertEquals(75, n())
    assertTrue(words(p).none { it.startsWith("Show ") })
  }

  @Test fun noneYetHasNoFilter() {
    val w = words(BookmarksPage(a, CarUi(a, false)))
    assertTrue("No bookmarks yet." in w && w.none { it.startsWith("Steering") })
  }

  @Test fun theCard() {
    val it = make("You steered left for 3 s at 9 mph", "Lane 1 of 2", "Example Avenue", "9 mph")
    val f = { false }
    val card = BookmarkCard(a, f, { })
    card.show(it)
    (card.getChildAt(0) as TextView).text = "🔖  You steered - bookmarked"
    val box = FrameLayout(a).apply { setPadding(40, 40, 40, 40); addView(card, FrameLayout.LayoutParams(-2, -2)) }
    shoot(box, 1100, "bookmark_card.png")
    assertEquals("Lane 1 of 2  ·  Example Avenue", (card.getChildAt(1) as TextView).text.toString())
  }

  @Test fun oldOnesGoByThemselves() {
    val day = 86_400_000L
    val plain = make("You steered", "", "", "")
    val noted = make("You steered", "", "", "", "too close to the parked cars")
    val mine = make(null, "", "", "")
    assertFalse(TakeoverMark.old(plain, plain.atMs + 13 * day))
    assertTrue(TakeoverMark.old(plain, plain.atMs + 15 * day))
    assertFalse(TakeoverMark.old(noted, noted.atMs + 400 * day))
    assertFalse(TakeoverMark.old(mine, mine.atMs + 400 * day))
  }

  @Test fun theNewestIsFound() {
    val first = make(null, "", "", "", id = "20261228_130000")
    val at0 = at
    make("You steered", "", "", "", id = "20261228_130000_2")
    assertEquals("20261228_130000_2", TakeoverMark.newest(a, at0)!!.id)
    assertNull(TakeoverMark.newest(a, first.atMs + 60_000))
  }

  @Test fun aLogPieceGoesInOnce() {
    val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
    val s = ServerSocket(Link.DAEMON_PORT, 5, InetAddress.getByName("127.0.0.1"))      // a stand-in for starviewd's files API
    Thread {
      try {
        while (true) s.accept().use { c ->
          val r = c.getInputStream().bufferedReader()
          asked += r.readLine()
          while (!r.readLine().isNullOrEmpty()) {}
          c.getOutputStream().apply { write("HTTP/1.1 200 OK\r\nContent-Length: 3\r\nConnection: close\r\n\r\nlog".toByteArray()); flush() }
        }
      } catch (e: java.io.IOException) {}
    }.start()
    try {
      val mine = make(null, "", "", "", id = "mine"); val mine2 = make(null, "", "", "", id = "mine2")
      val one = make("You steered", "", "", "", id = "one"); val two = make("You steered", "", "", "", id = "two")
      fun p(n: Int) = BookmarkLogs.Piece("r--$n--rlog.zst", "/data/r--$n/rlog.zst", 3)
      val found = BookmarkLogs.Found(mapOf("mine" to listOf(p(1), p(2)), "mine2" to listOf(p(2)), "one" to listOf(p(2), p(3)), "two" to listOf(p(3))), false, null, "127.0.0.1")
      val bytes = ByteArrayOutputStream(); val put = HashMap<String, String>()
      ZipOutputStream(bytes).use { z -> for (i in listOf(mine, mine2, one, two)) BookmarkLogs.write(z, i, found, put) }
      val got = HashMap<String, String>()
      ZipInputStream(ByteArrayInputStream(bytes.toByteArray())).use { z -> generateSequence { z.nextEntry }.forEach { e -> got[e.name] = String(z.readBytes()) } }
      assertEquals(setOf("mine/r--1--rlog.zst", "mine/r--2--rlog.zst", "mine2/r--2--rlog.zst", "one/r--3--rlog.zst", "one/logs.txt", "two/logs.txt"), got.keys)
      assertEquals("r--2--rlog.zst is in mine\n", got["one/logs.txt"])
      assertEquals("r--3--rlog.zst is in one\n", got["two/logs.txt"])
      assertEquals(4, asked.size)
    } finally {
      s.close()
    }
  }
}
