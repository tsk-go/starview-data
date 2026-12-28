package com.starpilot.starview

import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.media.MediaPlayer
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 3.1.0: Settings > Bookmarks, in place of 2.84.1's BookmarksView: the same list and exports, and the bookmarks made by
 * themselves when he steers by hand (TakeoverMark) with their switch and a filter. Those can be many in a drive, so the
 * list comes PAGE at a time, the pictures are read off the screen's thread, and theirs are small.
 * Opened by SpeedAlertPage.hybPage (the start of SettingsActivity.buildPageUnsafe).
 */
class BookmarksPage(ctx: Context, ui: CarUi) : CardPage(ctx, ui) {
  private val fmt = SimpleDateFormat("EEE MMM d, h:mm:ss a", Locale.US)
  private var player: MediaPlayer? = null
  private var filter = 0                 // 0 all, 1 his own, 2 steering
  private var shown = PAGE
  private val pictures = Executors.newSingleThreadExecutor()

  init { paint() }

  override fun refresh() = paint()

  override fun onDetachedFromWindow() {
    super.onDetachedFromWindow()
    stopSound()
  }

  private fun paint() {
    col.removeAllViews()
    val all = Bookmarks.INSTANCE.list(context)
    val auto = all.filter { TakeoverMark.isAuto(it) }
    val head = card()
    add(head)
    head.addView(title("Bookmarks", "bookmark", "tablet"))
    head.addView(line("Tap 🔖 on the drive screen (or say \"bookmark\") to mark a moment; hold 🎤 on the card that pops up to " +
      "say what happened. Export them and attach the zip in a chat.", CarUi.Companion.getDIM(), 16f))
    val on = TakeoverMark.on(context)
    val row = ui.row("Bookmark when I steer by hand", "Taking the wheel while openpilot is steering saves a bookmark by itself. " +
      "Starting a lane change doesn't count. Deleted after ${TakeoverMark.KEEP_DAYS} days unless you say or write something on it.", 0, null, null).first
    val sw = ui.bigSwitch()
    sw.isChecked = on
    sw.setOnCheckedChangeListener { _, v -> TakeoverMark.set(context, v) }
    row.addView(sw)
    row.setOnClickListener { sw.toggle() }
    head.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(10) })
    val buttons = LinearLayout(context).apply { setPadding(0, ui.dp(12), 0, 0) }
    buttons.addView(ui.button("Export new", true) { export(true) })
    buttons.addView(View(context), LinearLayout.LayoutParams(ui.dp(12), 1))
    buttons.addView(ui.button("Export all", false) { export(false) })
    head.addView(buttons)
    if (all.isEmpty()) {
      head.addView(line("No bookmarks yet.", CarUi.Companion.getTEXT(), 16f))
      return
    }
    if (auto.isNotEmpty()) {
      val (bar, select) = ui.chips(listOf("All  ${all.size}", "Mine  ${all.size - auto.size}", "Steering  ${auto.size}")) { i: Int ->
        filter = i; shown = PAGE; paint(); Unit
      }
      select(filter)
      add(bar)
    } else filter = 0
    val list = when (filter) { 1 -> all.filter { !TakeoverMark.isAuto(it) }; 2 -> auto; else -> all }
    if (filter == 2) add(ui.button("Delete all ${auto.size} steering bookmarks", false) { deleteAll(auto) }.also { it.gravity = Gravity.CENTER })
    for (it in list.take(shown)) add(if (TakeoverMark.isAuto(it)) small(it) else big(it))
    if (list.size > shown) add(ui.button("Show ${minOf(PAGE, list.size - shown)} more", false) { shown += PAGE; paint() }.also { it.gravity = Gravity.CENTER })
  }

  private fun whenText(it: Bookmarks.Item) = TextView(context).apply {
    text = fmt.format(Date(it.atMs)) + if (it.json.optBoolean("exported")) "  ·  exported" else ""
    setTextColor(CarUi.Companion.getTEXT())
    textSize = 17f
    typeface = Typeface.DEFAULT_BOLD
  }

  private fun words(c: LinearLayout, it: Bookmarks.Item) {
    val where = listOf(it.title, it.place, if (TakeoverMark.isAuto(it)) "" else it.json.optString("speed")).filter { s -> !s.isNullOrEmpty() }
    if (where.isNotEmpty()) c.addView(line(where.joinToString("  ·  "), CarUi.Companion.getDIM(), 15f))
    if (!it.note.isNullOrEmpty()) c.addView(line("✎ " + it.note, CarUi.Companion.getTEXT(), 16f))
    if (!it.transcript.isNullOrEmpty()) c.addView(line("🎤 “" + it.transcript + "”", CarUi.Companion.getTEXT(), 16f))
    else if (it.hasVoice) c.addView(line("🎤 voice note (no transcript)", CarUi.Companion.getDIM(), 15f))
  }

  private fun buttons(it: Bookmarks.Item) = LinearLayout(context).apply {
    setPadding(0, ui.dp(8), 0, 0)
    fun put(label: String, f: () -> Unit) {
      if (childCount > 0) addView(View(context), LinearLayout.LayoutParams(ui.dp(10), 1))
      addView(ui.button(label, false) { f() })
    }
    if (it.hasVoice) put("▶ Play") { play(File(it.dir, "voice.wav")) }
    put("✎ Note") { edit(it) }
    put("Delete") { ask("Delete this bookmark?") { Bookmarks.INSTANCE.delete(it) } }
  }

  /** his own: as 2.84.1 showed them */
  private fun big(it: Bookmarks.Item): View = card().apply {
    addView(whenText(it))
    words(this, it)
    if (it.hasPicture) addView(picture(it, 2).apply { adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_START },
      LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
    addView(buttons(it))
  }

  /** made by itself: a small picture beside what happened */
  private fun small(it: Bookmarks.Item): View = card().apply {
    orientation = LinearLayout.HORIZONTAL
    if (it.hasPicture) addView(picture(it, 4).apply { scaleType = ImageView.ScaleType.CENTER_CROP },
      LinearLayout.LayoutParams(ui.dp(250), ui.dp(156)).apply { rightMargin = ui.dp(18) })
    addView(LinearLayout(context).apply {
      orientation = LinearLayout.VERTICAL
      addView(whenText(it))
      addView(line(it.json.optString("auto_text").ifEmpty { "You steered" }, CarUi.Companion.getACCENT(), 17f))
      words(this, it)
      addView(buttons(it))
    }, LinearLayout.LayoutParams(0, -2, 1f))
  }

  private fun picture(it: Bookmarks.Item, sample: Int): ImageView {
    val v = ImageView(context)
    val path = File(it.dir, "picture.jpg").path
    pictures.execute {
      val b: Bitmap? = try { BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) } catch (e: Throwable) { null }
      if (b != null) main.post { v.setImageBitmap(b) }
    }
    return v
  }

  private fun ask(what: String, f: () -> Unit) {
    AlertDialog.Builder(context).setTitle(what).setPositiveButton("Delete") { _, _ -> f(); paint() }.setNegativeButton("Cancel", null).show()
  }

  private fun deleteAll(items: List<Bookmarks.Item>) =
    ask("Delete all ${items.size} steering bookmarks?") { for (i in items) Bookmarks.INSTANCE.delete(i) }

  private fun export(onlyNew: Boolean) {
    val app = context.applicationContext
    Thread {
      val (err, n) = Bookmarks.INSTANCE.export(app, onlyNew)
      main.post {
        Toast.makeText(app, err ?: "Exported $n bookmark${if (n == 1) "" else "s"} to Download/StarView/Bookmarks", Toast.LENGTH_LONG).show()
        paint()
      }
    }.start()
  }

  private fun edit(it: Bookmarks.Item) {
    val et = EditText(context).apply { setText(it.note); hint = "What happened here?"; minLines = 2 }
    AlertDialog.Builder(context).setTitle("Bookmark note").setView(et).setPositiveButton("Save") { _, _ ->
      Bookmarks.INSTANCE.update(it) { j: JSONObject -> j.put("note", et.text.toString().trim()); Unit }
      paint()
    }.setNegativeButton("Cancel", null).show()
  }

  private fun play(f: File) {
    stopSound()
    try {
      player = MediaPlayer().apply { setDataSource(f.path); prepare(); start() }
    } catch (e: Exception) {
      Toast.makeText(context, "Can't play: " + e.message, Toast.LENGTH_SHORT).show()
    }
  }

  private fun stopSound() {
    try { player?.release() } catch (e: Exception) {}
    player = null
  }

  companion object { const val PAGE = 30 }
}
