package com.starpilot.starview

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 2.96.0: the comma's drive logs in every exported bookmark's folder (owner, Dec 17: "the same zip file as we had till
 * now for each bookmark but that folder should also contain the logs", "the less clicking I have to do the better").
 *
 * 2.84.1's Bookmarks.export hands the whole export to `hybExport` (a hybrid patch; our source makes the same call).
 * It asks the comma which one-minute log pieces cover each bookmark (starviewd action "bookmark_logs": 90 s before
 * to 15 s after), downloads them through the files API (/fs/get) and writes them into that bookmark's folder in the
 * zip, beside its picture, voice and bookmark.json. The comma refuses while the car is on (the download shares the
 * USB hub with the eGPU): then the zip is made as before, and those bookmarks are exported once more, with their logs,
 * by themselves as soon as the car is off (checked every 30 s while any are waiting).
 *
 * 3.1.0: the ones made by themselves when he steers by hand (TakeoverMark) can be many in one drive, minutes apart, so
 * they ask for less (from 20 s before, `short`) and each log piece goes into the zip once: a folder whose piece is
 * already in another one gets a logs.txt that says where. His own keep every piece in their own folder, as before.
 */
object BookmarkLogs {
  private const val PREFS = "starview"
  private const val PENDING = "bookmark_logs_pending"
  private const val PORT = Link.DAEMON_PORT
  private const val CHECK_MS = 30_000L
  private const val BATCH = 100

  class Piece(val name: String, val path: String, val size: Long)

  /** What the comma said: logs = pieces by bookmark id (null when it couldn't answer); carOn; why it couldn't. */
  class Found(val logs: Map<String, List<Piece>>?, val carOn: Boolean, val why: String?, val host: String?) {
    val ready get() = logs != null
    val any get() = logs?.values?.any { it.isNotEmpty() } == true
  }

  private val main = Handler(Looper.getMainLooper())
  @Volatile private var started = false

  /** Bookmarks.export's first step: the export itself (as 2.84.1's, plus the logs). (toast text, how many). */
  @JvmStatic
  fun hybExport(b: Bookmarks, ctx: Context, onlyNew: Boolean): kotlin.Pair<String, Int>? {
    return try {
      val items = b.list(ctx).filter { !onlyNew || !it.json.optBoolean("exported") }
      if (items.isEmpty()) return kotlin.Pair(if (onlyNew) "No new bookmarks since the last export." else "No bookmarks yet.", 0)
      val found = find(items)
      announce(ctx, found)
      kotlin.Pair(exportItems(b, ctx, items, found), items.size)
    } catch (e: Exception) {
      kotlin.Pair("Couldn't export: " + e.message, 0)
    }
  }

  /** One zip of these bookmarks in Download/StarView/Bookmarks: each folder its files (as 2.84.1 wrote them) and the
   *  comma's logs. Marks them exported. Returns the toast's text. */
  fun exportItems(b: Bookmarks, ctx: Context, items: List<Bookmarks.Item>, found: Found): String {
    try {
      val name = "bookmarks_" + SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date()) + ".zip"
      val cv = ContentValues()
      cv.put("_display_name", name)
      cv.put("mime_type", "application/zip")
      cv.put("relative_path", "Download/StarView/Bookmarks")
      val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
        ?: throw IllegalStateException("couldn't create $name")
      var logs = 0
      val os = ctx.contentResolver.openOutputStream(uri) ?: throw IllegalStateException("couldn't write $name")
      os.use {
        ZipOutputStream(it).use { z ->
          val put = HashMap<String, String>()     // log piece -> the folder it is in
          for (item in items.sortedBy { i -> TakeoverMark.isAuto(i) }) {     // his own first
            for (f in item.dir.listFiles() ?: emptyArray()) {
              if (f.name.endsWith(".tmp") || !f.isFile) continue
              z.putNextEntry(ZipEntry(item.id + "/" + f.name))
              f.inputStream().use { s -> s.copyTo(z, 8192) }
              z.closeEntry()
            }
            logs += write(z, item, found, put)
          }
        }
      }
      for (item in items) b.update(item) { j: JSONObject -> j.put("exported", true); Unit }
      return afterExport(ctx, items, found, logs)
    } catch (e: Exception) {
      return "Couldn't export: " + e.message
    }
  }

  /** Asks the comma for the pieces around each bookmark. Blocks (export's own thread), at most 20 s. */
  fun find(items: List<Bookmarks.Item>): Found {
    val data = Link.data
    val host = Link.host
    if (data == null || host == null || !data.connected) return Found(null, false, "comma not connected", null)
    val asked = items.filter { it.atMs > 0 }
    if (asked.isEmpty()) return Found(emptyMap(), false, null, host)
    if (asked.size > BATCH) {     // the comma answers at most 100 at a time
      val all = HashMap<String, List<Piece>>()
      for (part in asked.chunked(BATCH)) all.putAll(find(part).let { f -> f.logs ?: return f })
      return Found(all, false, null, host)
    }
    val times = JSONArray()
    val short = JSONArray()
    for (it in asked) { times.put(it.atMs); if (TakeoverMark.isAuto(it)) short.put(it.atMs) }
    val latch = CountDownLatch(1)
    var answer: JSONObject? = null
    data.request("bookmark_logs", mapOf("times" to times, "short" to short)) { r -> answer = r; latch.countDown() }
    if (!latch.await(20, TimeUnit.SECONDS)) return Found(null, false, "the comma didn't answer", host)
    val r = answer ?: return Found(null, false, "the comma didn't answer", host)
    if (!r.optBoolean("ok")) return Found(null, r.optBoolean("carOn"), r.optString("error").ifBlank { "refused" }, host)
    val logs = r.optJSONObject("logs") ?: JSONObject()
    val out = HashMap<String, List<Piece>>()
    for (it in items) {
      val arr = logs.optJSONArray(it.atMs.toString()) ?: continue
      val pieces = ArrayList<Piece>()
      for (i in 0 until arr.length()) {
        val p = arr.optJSONObject(i) ?: continue
        val name = p.optString("name"); val path = p.optString("path")
        if (name.isNotBlank() && !name.contains('/') && path.startsWith("/")) pieces.add(Piece(name, path, p.optLong("size")))
      }
      out[it.id] = pieces
    }
    return Found(out, false, null, host)
  }

  /** A toast while the logs download (they can take a minute): how much is coming. */
  fun announce(ctx: Context, found: Found) {
    val total = found.logs?.values?.flatten()?.distinctBy { it.path }?.sumOf { it.size } ?: 0L
    if (total <= 0) return
    val mb = Math.max(1L, Math.round(total / 1_000_000.0))
    val app = ctx.applicationContext
    main.post { try { Toast.makeText(app, "Adding the comma's logs ($mb MB)...", Toast.LENGTH_SHORT).show() } catch (e: Exception) {} }
  }

  private val http by lazy {
    OkHttpClient.Builder().addInterceptor(Link.authInterceptor)
      .connectTimeout(5, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
  }

  /** Downloads this bookmark's pieces into its folder in the zip. Returns how many made it (or are in it already). */
  fun write(z: ZipOutputStream, item: Bookmarks.Item, found: Found, put: MutableMap<String, String> = HashMap()): Int {
    val pieces = found.logs?.get(item.id) ?: return 0
    val host = found.host ?: return 0
    var n = 0
    val elsewhere = ArrayList<String>()
    for (p in pieces) {
      val there = put[p.name]
      if (there != null && TakeoverMark.isAuto(item)) {
        elsewhere.add("${p.name} is in $there")
        n++
        continue
      }
      try {
        val url = "http://$host:$PORT/fs/get?path=" + Uri.encode(p.path)
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
          val body = r.body
          if (r.isSuccessful && body != null) {
            z.putNextEntry(ZipEntry(item.id + "/" + p.name))
            body.byteStream().use { it.copyTo(z, 256 * 1024) }
            z.closeEntry()
            put.putIfAbsent(p.name, item.id)
            n++
          }
        }
      } catch (e: Exception) {
        // a piece that fails is left out; the rest still go in (a half-written entry is closed by the next one)
      }
    }
    if (elsewhere.isNotEmpty()) {
      z.putNextEntry(ZipEntry(item.id + "/logs.txt"))
      z.write((elsewhere.joinToString("\n") + "\n").toByteArray())
      z.closeEntry()
    }
    return n
  }

  /** After a zip was written: the toast's text, and the bookmarks still waiting for their logs remembered. */
  fun afterExport(ctx: Context, items: List<Bookmarks.Item>, found: Found, logs: Int): String {
    val n = items.size
    val what = "$n bookmark" + if (n == 1) "" else "s"
    if (found.ready) {
      return if (logs > 0) "Exported $what with the comma's logs to Download/StarView/Bookmarks"
      else "Exported $what to Download/StarView/Bookmarks (the comma has no logs for them any more)"
    }
    remember(ctx, items.map { it.id })
    start(ctx)
    return if (found.carOn) "Exported $what to Download/StarView/Bookmarks. Once the car is off, a second zip with the comma's logs is made by itself."
    else "Exported $what to Download/StarView/Bookmarks without logs (${found.why}). They're added in a second zip when the comma is connected with the car off."
  }

  private fun pending(ctx: Context): MutableSet<String> =
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PENDING, "")!!
      .split(',').filter { it.isNotBlank() }.toMutableSet()

  private fun save(ctx: Context, ids: Set<String>) {
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(PENDING, ids.joinToString(",")).apply()
  }

  private fun remember(ctx: Context, ids: List<String>) = synchronized(this) { save(ctx, pending(ctx) + ids) }

  /** MainActivity's start (and every export that leaves some waiting): checks every 30 s while any are waiting. */
  fun start(ctx: Context) {
    val app = ctx.applicationContext
    synchronized(this) {
      if (started || pending(app).isEmpty()) return
      started = true
    }
    Thread({
      try {
        while (true) {
          Thread.sleep(CHECK_MS)
          if (!tick(app)) break
        }
      } catch (e: InterruptedException) {
      } finally {
        synchronized(this) { started = false }
      }
    }, "bookmark-logs").start()
  }

  /** One check: false once nothing is waiting any more. */
  private fun tick(ctx: Context): Boolean {
    val ids = synchronized(this) { pending(ctx) }
    if (ids.isEmpty()) return false
    val items = Bookmarks.INSTANCE.list(ctx).filter { it.id in ids }
    if (items.isEmpty()) { synchronized(this) { save(ctx, emptySet()) }; return false }
    val found = find(items)
    if (!found.ready) {
      // a comma without this action (older software) never will: stop asking
      if (found.why?.startsWith("unknown action") == true) { synchronized(this) { save(ctx, emptySet()) }; return false }
      return true
    }
    val done = items.map { it.id }.toSet()
    if (found.any) {
      announce(ctx, found)
      val msg = exportItems(Bookmarks.INSTANCE, ctx, items, found)
      main.post { try { Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show() } catch (e: Exception) {} }
      if (msg.startsWith("Couldn't")) return true   // the zip couldn't be made: try again at the next check
    }
    return synchronized(this) { save(ctx, pending(ctx) - done); pending(ctx).isNotEmpty() }
  }
}
