package com.starpilot.starview

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjection
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 2.98.0: a drive's video with a screen on it, from the replay (owner: "In Galaxy in routes you have the option to
 * download segments with UI, I want to have the same option on the tablet but 1 you can select device UI or tablet UI
 * 2 you can select what part of the UI u want to export every single icon should be able to add or remove").
 *
 * While a drive replays, an "Export" chip sits above the replay bar; it opens the panel: the part (this minute, a
 * bookmark's 90 s before to 15 s after, the whole drive), the screen (the comma's or the tablet's), and every piece of
 * that screen to tick or untick ("Like my screen" = what shows now). The choices are kept per screen.
 *  - The comma's screen: made on the comma by Galaxy's own exporter with the unticked pieces left out for that one video
 *    (starviewd action `ui_export`, the comma's ui_export.py; parked only, at normal speed); the tablet downloads it.
 *  - The tablet's screen: the tablet plays that part at normal speed with only the ticked pieces and records its own
 *    screen (ExportRecord.kt: Android's screen recording; the comma allows it over its USB link first, so Android
 *    doesn't ask each time). Nothing is saved over the owner's settings: the road pieces are switched in memory
 *    (UiSettings.hybHold) and the widgets moved off screen, all put back after. A tap on the screen stops it.
 * Both land in Download/StarView/Videos.
 */
object ReplayExport {
  const val FOLDER = "Download/StarView/Videos"
  private const val PREFS = "starview_export"
  private val main = Handler(Looper.getMainLooper())
  private var chip: WeakReference<TextView>? = null
  private var panel: WeakReference<ExportPanel>? = null
  @Volatile var job: Job? = null
  @Volatile var lastMessage: String? = null
  /** 3.0.0: the Routes tab steps aside while the tablet's screen is recorded (true), and comes back after (false). */
  var onRecording: ((Boolean) -> Unit)? = null

  /** MainActivity.hybNavMapTick, every screen tick */
  @JvmStatic
  fun tick(act: MainActivity) {
    try {
      val j = job
      if (j is TabletJob) j.tick(act)
      chipTick(act)
    } catch (e: Throwable) {
      android.util.Log.w("StarView/Export", "tick: $e")
    }
  }

  // ---------------------------------------------------------------------------------------------- the chip
  private fun chipTick(act: MainActivity) {
    val bar = act.hybReplayBar()
    // 3.0.0: the Routes tab (RoutesPage) replaces the chip; a job started there still shows on its own panel
    val replaying = false && Replay.INSTANCE.active && bar != null && bar.visibility == View.VISIBLE && bar.isShown
    val recording = (job as? TabletJob)?.hiding == true
    var c = chip?.get()
    if (!replaying || recording) {
      if (c != null) c.visibility = View.GONE
      return
    }
    val root = act.findViewById<FrameLayout>(android.R.id.content) ?: return
    if (c == null || c.parent == null) {
      c = makeChip(act)
      root.addView(c, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START))
      chip = WeakReference(c)
    }
    c.visibility = View.VISIBLE
    val j = job
    c.text = when {
      j != null -> "⤓  " + j.short()
      else -> "⤓  Export video"
    }
    val rb = IntArray(2); val rr = IntArray(2)
    bar!!.getLocationInWindow(rb); root.getLocationInWindow(rr)
    val d = act.resources.displayMetrics.density
    val x = rb[0] - rr[0] + bar.width - c.width
    val y = rb[1] - rr[1] - c.height - (8 * d).roundToInt()
    val lp = c.layoutParams as FrameLayout.LayoutParams
    if (c.width > 0 && (lp.leftMargin != x || lp.topMargin != y)) { lp.leftMargin = max(0, x); lp.topMargin = max(0, y); c.layoutParams = lp }
  }

  private fun makeChip(ctx: Context): TextView {
    val d = ctx.resources.displayMetrics.density
    return TextView(ctx).apply {
      setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); typeface = Typeface.DEFAULT_BOLD
      setPadding((16 * d).roundToInt(), (9 * d).roundToInt(), (16 * d).roundToInt(), (9 * d).roundToInt())
      background = GradientDrawable().apply { setColor(Color.argb(225, 18, 20, 26)); cornerRadius = 18 * d; setStroke((1 * d).roundToInt(), Color.argb(90, 255, 255, 255)) }
      setOnClickListener { (ctx as? MainActivity)?.let { open(it) } }
    }
  }

  // ---------------------------------------------------------------------------------------------- the panel
  fun open(act: MainActivity) {
    val old = panel?.get()
    if (old != null && old.parent != null) { close(old); return }
    val root = act.findViewById<FrameLayout>(android.R.id.content) ?: return
    val dm = act.resources.displayMetrics
    val d = dm.density
    val w = min(760f * d, dm.widthPixels * 0.72f).roundToInt()
    val h = min(860f * d, dm.heightPixels * 0.9f).roundToInt()
    val p = ExportPanel(act)
    root.addView(p, FrameLayout.LayoutParams(w, h, Gravity.CENTER))
    panel = WeakReference(p)
  }

  fun close(v: View) {
    (v.parent as? ViewGroup)?.removeView(v)
    panel = null
  }

  fun refreshPanel() = main.post { panel?.get()?.refreshJob() }

  fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

  // ---------------------------------------------------------------------------------------------- drive times
  /** The drive's wall time (ms) at drive time 0, from the comma's replay status ("wall0", comma patch 117). */
  fun wall0Ms(): Long? {
    val s = Replay.INSTANCE.status ?: return null
    val w = s.optDouble("wall0", Double.NaN)
    return if (w.isNaN() || w <= 0) null else (w * 1000).toLong()
  }

  fun driveLabel(): String {
    val w = wall0Ms() ?: return Replay.INSTANCE.status?.optString("route") ?: "this drive"
    val first = Replay.INSTANCE.status?.optInt("first", 0) ?: 0
    return SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(w + first * 60_000L))
  }

  /** This drive's bookmarks: (drive time in s, label). */
  fun bookmarks(ctx: Context): List<Pair<Double, String>> {
    val w = wall0Ms() ?: return emptyList()
    val s = Replay.INSTANCE.status ?: return emptyList()
    val first = s.optInt("first", 0) * 60.0
    val dur = s.optDouble("dur", 0.0)
    val fmt = SimpleDateFormat("h:mm:ss a", Locale.US)
    return try {
      Bookmarks.INSTANCE.list(ctx).mapNotNull { b ->
        val t = (b.atMs - w) / 1000.0
        if (b.atMs <= 0 || t < first || t > dur + 5) null
        else t to (fmt.format(Date(b.atMs)) + (b.title.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""))
      }.sortedBy { it.first }
    } catch (e: Exception) {
      emptyList()
    }
  }

  /** The part chosen: [from, to] drive time (s), and the comma's segment for "this minute" (null = whole drive). */
  class Part(val from: Double, val to: Double, val segment: Int?, val window: Boolean, val name: String)

  fun part(kind: String, bookmarkT: Double?): Part? {
    val s = Replay.INSTANCE.status ?: return null
    val dur = s.optDouble("dur", 0.0)
    val first = s.optInt("first", 0) * 60.0
    val pos = Replay.INSTANCE.position(System.nanoTime())
    return when (kind) {
      "minute" -> {
        val n = floor(pos / 60.0).toInt()
        Part(max(first, n * 60.0), min(dur, (n + 1) * 60.0), n, false, "minute ${n - s.optInt("first", 0) + 1}")
      }
      "bookmark" -> {
        val t = bookmarkT ?: return null
        Part(max(first, t - 90.0), min(dur, t + 15.0), null, true, "bookmark")
      }
      else -> Part(first, dur, null, false, "drive")
    }
  }

  fun fileName(part: Part, screen: String): String {
    val w = wall0Ms()
    val at = if (w != null) SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date(w + (part.from * 1000).toLong())) else "drive"
    return "drive-$at-${part.name.replace(' ', '-')}-$screen.mp4"
  }

  // ---------------------------------------------------------------------------------------------- jobs
  abstract class Job {
    @Volatile var state = "starting"
    @Volatile var progress = 0f
    @Volatile var error: String? = null
    abstract fun short(): String
    abstract fun cancel()
    fun done(msg: String?) {
      lastMessage = msg
      if (job === this) job = null
      refreshPanel()
    }
  }

  /** Asks the comma and waits (a job's own thread). */
  fun ask(args: Map<String, Any?>, timeoutS: Long = 15): JSONObject {
    val data = Link.data ?: return JSONObject().put("ok", false).put("error", "comma not connected")
    if (!data.connected) return JSONObject().put("ok", false).put("error", "comma not connected")
    val latch = CountDownLatch(1)
    var answer: JSONObject? = null
    data.request("ui_export", args) { r -> answer = r; latch.countDown() }
    if (!latch.await(timeoutS, TimeUnit.SECONDS)) return JSONObject().put("ok", false).put("error", "the comma didn't answer")
    return answer ?: JSONObject().put("ok", false).put("error", "the comma didn't answer")
  }

  private val http by lazy {
    OkHttpClient.Builder().addInterceptor(Link.authInterceptor)
      .connectTimeout(5, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
  }

  /** Into Download/StarView/Videos; returns the error, or null. */
  fun save(ctx: Context, name: String, write: (java.io.OutputStream) -> Unit): String? {
    val cv = ContentValues()
    cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
    cv.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
    cv.put("relative_path", FOLDER)
    cv.put(MediaStore.MediaColumns.IS_PENDING, 1)
    val resolver = ctx.applicationContext.contentResolver
    val uri: Uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return "couldn't make the file"
    return try {
      resolver.openOutputStream(uri)!!.use { write(it) }
      val done = ContentValues(); done.put(MediaStore.MediaColumns.IS_PENDING, 0)
      resolver.update(uri, done, null, null)
      null
    } catch (e: Exception) {
      try { resolver.delete(uri, null, null) } catch (x: Exception) {}
      e.message ?: "couldn't save"
    }
  }

  /** The comma's screen, made on the comma (its ui_export.py with Galaxy's exporter), then downloaded. */
  class CommaJob(val ctx: Context, val route: String, val part: Part, val off: List<String>) : Job() {
    @Volatile private var cancelled = false
    override fun short() = when (state) {
      "rendering" -> "Comma rendering ${(progress * 100).roundToInt()}%"
      "downloading" -> "Downloading ${(progress * 100).roundToInt()}%"
      else -> "Starting the export…"
    }

    override fun cancel() {
      cancelled = true
      Thread { ask(mapOf("op" to "cancel")) }.start()
    }

    fun start() = Thread({ run() }, "export-comma").start()

    private fun run() {
      val args = HashMap<String, Any?>()
      args["op"] = "start"; args["route"] = route; args["off"] = JSONArray(off)
      if (part.window) args["window"] = JSONArray().put(part.from).put(part.to)
      else if (part.segment != null) args["segment"] = part.segment
      val r = ask(args, 20)
      if (!r.optBoolean("ok")) { done("The comma couldn't start it: " + r.optString("error", "refused")); return }
      state = "rendering"; refreshPanel()
      var exp: JSONObject? = null
      var quiet = 0
      while (!cancelled) {
        Thread.sleep(1000)
        val s = ask(mapOf("op" to "status"), 10)
        if (!s.optBoolean("ok")) { if (++quiet > 20) { done("Lost the comma: " + s.optString("error")); return }; continue }
        quiet = 0
        exp = s.optJSONObject("export")
        if (exp == null) { done(if (cancelled) "Export stopped" else "The comma's export ended without a video"); return }
        progress = exp.optDouble("progress", 0.0).toFloat()
        refreshPanel()
        when (exp.optString("state")) {
          "ready" -> break
          "failed", "cancelled", "stopped" -> {
            done("The comma's export failed" + (exp.optString("error").takeIf { it.isNotBlank() && it != "null" }?.let { ": ${it.replace('_', ' ')}" } ?: ""))
            return
          }
        }
      }
      if (cancelled || exp == null) { done("Export stopped"); return }
      state = "downloading"; progress = 0f; refreshPanel()
      val path = exp.optString("path"); val total = exp.optLong("bytes", 0)
      val host = Link.host
      if (host == null || path.isBlank()) { done("Couldn't download it: comma not connected"); return }
      var got = 0L
      val err = save(ctx, fileName(part, "comma")) { out ->
        val url = "http://$host:${Link.DAEMON_PORT}/fs/get?path=" + Uri.encode(path)
        http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
          val body = resp.body
          if (!resp.isSuccessful || body == null) throw java.io.IOException("the comma said ${resp.code}")
          body.byteStream().use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
              if (cancelled) throw java.io.IOException("stopped")
              val n = input.read(buf)
              if (n < 0) break
              out.write(buf, 0, n); got += n
              if (total > 0) { progress = got.toFloat() / total; refreshPanel() }
            }
          }
        }
      }
      ask(mapOf("op" to "clear", "route" to route), 10)
      done(if (err == null) "Saved to $FOLDER/${fileName(part, "comma")}" else "Couldn't download it: $err")
    }
  }

  /**
   * The tablet's screen: the replay plays the part at normal speed with only the ticked pieces while Android records the
   * screen. [roadOff]: UiSettings switches set off in memory; [widgetsOff]: HudLayout keys moved off screen.
   */
  class TabletJob(val act: MainActivity, val part: Part, val roadOff: Map<String, Boolean>, val widgetsOff: Set<String>,
                  val scene: Boolean) : Job() {
    @Volatile var hiding = false
    private var projection: MediaProjection? = null
    private var recorder: ExportRecorder? = null
    private var held = HashMap<String, Boolean>()
    private var moved = HashMap<View, Float>()
    private var arrowWas: Boolean? = null
    private var readySince = 0L
    private var seekedAt = 0L
    private var startedAt = 0L
    private var catcher: View? = null
    private val file = File(act.cacheDir, "export-tablet.mp4")

    override fun short() = when (state) {
      "recording" -> "Recording ${(progress * 100).roundToInt()}% · tap to stop"
      "saving" -> "Saving…"
      else -> "Getting ready…"
    }

    fun start() {
      state = "permission"
      Thread({
        ask(mapOf("op" to "allow_record"), 10)   // so Android doesn't ask (an older comma: Android asks once)
        main.post {
          try {
            act.startActivity(android.content.Intent(act, ExportRecordActivity::class.java))
          } catch (e: Exception) {
            done("Couldn't start the screen recording: ${e.message}")
          }
        }
      }, "export-allow").start()
    }

    /** ExportRecordService: the screen recording is allowed (or not). */
    fun projection(mp: MediaProjection?) {
      if (mp == null) { done("Android didn't allow the screen recording"); return }
      projection = mp
      state = "seeking"
      val r = Replay.INSTANCE
      r.control("pause", 0.0, null)
      r.control("speed", 1.0, null)
      r.control("seek", part.from, null)
      seekedAt = System.currentTimeMillis()
      panel?.get()?.let { close(it) }
      hide(true)
      refreshPanel()
    }

    fun tick(a: MainActivity) {
      if (hiding) enforce(a)
      val now = System.currentTimeMillis()
      val s = Replay.INSTANCE.status
      when (state) {
        "seeking" -> {
          if (s == null || !Replay.INSTANCE.active) { stop("The replay stopped"); return }
          val t = Replay.INSTANCE.position(System.nanoTime())
          val ready = !s.optBoolean("loading") && s.optBoolean("video", true) && kotlin.math.abs(t - part.from) < 1.0
          if (ready && readySince == 0L) readySince = now
          if (!ready) readySince = 0L
          if (readySince != 0L && now - readySince > 900) begin()
          else if (now - seekedAt > 20_000) stop("The replay didn't get to that part")
        }
        "recording" -> {
          val t = Replay.INSTANCE.position(System.nanoTime())
          progress = ((t - part.from) / max(1.0, part.to - part.from)).toFloat().coerceIn(0f, 1f)
          if (!Replay.INSTANCE.active || t >= part.to || (s != null && s.optBoolean("paused") && now - startedAt > 3000)) finish(true)
        }
      }
    }

    private fun begin() {
      val mp = projection ?: return stop("Lost the screen recording")
      val rec = ExportRecorder(act, mp, file)
      val err = rec.start()
      if (err != null) return stop("Couldn't record the screen: $err")
      recorder = rec
      state = "recording"; startedAt = System.currentTimeMillis()
      main.postDelayed({ Replay.INSTANCE.control("resume", 0.0, null) }, 300)
    }

    override fun cancel() = finish(false)

    private fun stop(msg: String) {
      cleanUp()
      done(msg)
    }

    private fun finish(keep: Boolean) {
      if (state == "saving") return
      val rec = recorder
      state = "saving"
      Replay.INSTANCE.control("pause", 0.0, null)
      val ok = rec?.stop() ?: false
      cleanUp()
      refreshPanel()
      if (!keep) { file.delete(); done("Recording stopped"); return }
      if (!ok || !file.exists() || file.length() == 0L) { done("The recording didn't work"); return }
      val name = fileName(part, "tablet")
      Thread({
        val err = save(act, name) { out -> file.inputStream().use { it.copyTo(out, 256 * 1024) } }
        file.delete()
        done(if (err == null) "Saved to $FOLDER/$name" else "Couldn't save it: $err")
      }, "export-save").start()
    }

    private fun cleanUp() {
      try { projection?.stop() } catch (e: Exception) {}
      projection = null
      try { act.stopService(android.content.Intent(act, ExportRecordService::class.java)) } catch (e: Exception) {}
      hide(false)
    }

    /** The pieces left out: on (true) while recording, everything back (false). */
    @SuppressLint("ClickableViewAccessibility")
    private fun hide(on: Boolean) {
      val hud = act.hybHud()
      if (on && !hiding) {
        try { onRecording?.invoke(true) } catch (e: Exception) {}
        hiding = true
        val ui = act.hybSettings()
        for ((k, v) in roadOff) { held[k] = ui?.get(k) ?: true; UiSettings.hybHold(k, v) }
        held["scene_view"] = ui?.get("scene_view") ?: false
        UiSettings.hybHold("scene_view", scene)
        if (hud != null && "roadArrow" in widgetsOff) { arrowWas = hud.state("roadArrow").on; hud.state("roadArrow").on = false }
        val root = act.findViewById<FrameLayout>(android.R.id.content)
        if (root != null) {
          val c = View(act)
          c.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_UP) finish(false); true }
          root.addView(c, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
          catcher = c
        }
        act.hybTickNow()
      } else if (!on && hiding) {
        hiding = false
        for ((k, v) in held) UiSettings.hybHold(k, v)
        held.clear()
        if (hud != null) arrowWas?.let { hud.state("roadArrow").on = it }
        arrowWas = null
        for ((v, x) in moved) v.translationX = x
        moved.clear()
        catcher?.let { (it.parent as? ViewGroup)?.removeView(it) }
        catcher = null
        act.hybTickNow()
        try { onRecording?.invoke(false) } catch (e: Exception) {}
      }
    }

    /** Every tick while recording: the unticked widgets, the replay bar and its chip off screen. */
    private fun enforce(a: MainActivity) {
      val hud = a.hybHud() ?: return
      val far = 100_000f
      fun away(v: View?) {
        if (v == null) return
        if (!moved.containsKey(v)) moved[v] = v.translationX
        if (v.translationX != far) v.translationX = far
      }
      for (it in hud.items) if (it.key in widgetsOff && it.key != "roadArrow") away(a.findViewById(it.id))
      away(a.hybReplayBar())
      away(chip?.get())
    }
  }

  // ---------------------------------------------------------------------------------------------- starting
  fun startComma(act: MainActivity, part: Part, off: List<String>) {
    val route = Replay.INSTANCE.status?.optString("route").orEmpty()
    if (route.isBlank()) { lastMessage = "No drive is replaying"; return }
    val j = CommaJob(act.applicationContext, route, part, off)
    job = j
    lastMessage = null
    j.start()
  }

  fun startTablet(act: MainActivity, part: Part, roadOff: Map<String, Boolean>, widgetsOff: Set<String>, scene: Boolean) {
    val j = TabletJob(act, part, roadOff, widgetsOff, scene)
    job = j
    lastMessage = null
    j.start()
  }

  /** ExportRecordService / ExportRecordActivity */
  @JvmStatic
  fun projection(mp: MediaProjection?) {
    main.post {
      val j = job as? TabletJob
      if (j == null) { try { mp?.stop() } catch (e: Exception) {}; return@post }
      j.projection(mp)
    }
  }
}

// ---------------------------------------------------------------------------------------------- the tablet's pieces
/** One piece of the tablet's screen: a road switch (UiSettings key) or a widget (HudLayout key). */
class TabletPiece(val key: String, val label: String, val group: String, val road: Boolean)

object TabletPieces {
  val ROAD = listOf(
    TabletPiece("model_ui", "Path, lanes and edges", "Road", true),
    TabletPiece("lane_lines", "Lane lines", "Road", true),
    TabletPiece("road_edges", "Road edges", "Road", true),
    TabletPiece("lane_centering_cue", "Lane centering cue", "Road", true),
    TabletPiece("lead_marker", "Lead markers", "Road", true),
    TabletPiece("radar_tracks", "Surrounding cars", "Road", true),
    TabletPiece("roadArrow", "Road arrow", "Road", false),
    TabletPiece("alerts", "Alerts", "Road", true),
    TabletPiece(StatusEdge.SWITCH, "Border", "Road", true),
  )
  private val GROUPS = mapOf(
    "maxCard" to "Speed", "speedBox" to "Speed", "slc" to "Speed", "speedSign" to "Speed", "slcSources" to "Speed",
    "gauge" to "Speed", "curveLabel" to "Speed", "slcActions" to "Speed",
    "wheel" to "Steering and car", "personality" to "Steering and car", "dm" to "Steering and car",
    "confidence" to "Steering and car", "wipers" to "Steering and car", "pipLeft" to "Steering and car",
    "pipRight" to "Steering and car", "slowCard" to "Steering and car", "ideasChip" to "Steering and car",
    "navCard" to "Navigation", "navMap" to "Navigation", "roadName" to "Navigation", "nudgeHint" to "Navigation",
    "compass" to "Navigation", "laneSuggest" to "Navigation",
    "sceneBtn" to "Buttons", "whereBtn" to "Buttons", "mapBtn" to "Buttons", "bookmarkBtn" to "Buttons",
    "micBtn" to "Buttons", "quickBtn" to "Buttons", "saverPill" to "Buttons", "favBar" to "Buttons", "gear" to "Buttons",
    "blinkCard" to "Buttons",
  )
  val BUTTONS = GROUPS.filterValues { it == "Buttons" }.keys

  fun all(hud: HudLayout?): List<TabletPiece> {
    val out = ArrayList(ROAD)
    for (it in hud?.items.orEmpty()) {
      if (it.key == "roadArrow") continue
      val label = it.label.replace("Navigation - ", "").replace(" - test", "").replace(" (test)", "").replaceFirstChar { c -> c.uppercase() }
      out.add(TabletPiece(it.key, label, GROUPS[it.key] ?: "Other", false))
    }
    return out
  }

  /** "Like my screen": what shows now (the buttons left out - they're for tapping, not for watching). */
  fun showing(act: MainActivity, pieces: List<TabletPiece>): Set<String> {
    val ui = act.hybSettings()
    val hud = act.hybHud()
    val on = HashSet<String>()
    for (p in pieces) {
      val shows = when {
        p.key == "roadArrow" -> hud?.enabled("roadArrow") ?: true
        p.road -> ui?.get(p.key) ?: true
        p.key in BUTTONS -> false
        else -> hud?.items?.firstOrNull { it.key == p.key }?.let { act.findViewById<View>(it.id)?.isShown } ?: false
      }
      if (shows) on.add(p.key)
    }
    return on
  }
}

// ---------------------------------------------------------------------------------------------- views
/** Chips that wrap to the next line. */
class ExportFlow(ctx: Context) : ViewGroup(ctx) {
  private val gap = (8 * ctx.resources.displayMetrics.density).roundToInt()

  override fun onMeasure(wSpec: Int, hSpec: Int) {
    val w = MeasureSpec.getSize(wSpec)
    var x = 0; var y = 0; var row = 0
    for (i in 0 until childCount) {
      val c = getChildAt(i)
      if (c.visibility == GONE) continue
      c.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
      if (x > 0 && x + c.measuredWidth > w) { x = 0; y += row + gap; row = 0 }
      x += c.measuredWidth + gap
      row = max(row, c.measuredHeight)
    }
    setMeasuredDimension(w, y + row)
  }

  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val w = r - l
    var x = 0; var y = 0; var row = 0
    for (i in 0 until childCount) {
      val c = getChildAt(i)
      if (c.visibility == GONE) continue
      if (x > 0 && x + c.measuredWidth > w) { x = 0; y += row + gap; row = 0 }
      c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
      x += c.measuredWidth + gap
      row = max(row, c.measuredHeight)
    }
  }
}

/** The Export video panel. */
@SuppressLint("SetTextI18n", "ViewConstructor")
class ExportPanel(val act: MainActivity) : FrameLayout(act) {
  private val d = act.resources.displayMetrics.density
  private fun dp(v: Float) = (v * d).roundToInt()
  private val prefs = ReplayExport.prefs(act)
  private var partKind = prefs.getString("part", "minute") ?: "minute"
  private var screen = prefs.getString("screen", "comma") ?: "comma"
  private var scene = prefs.getBoolean("scene", false)
  private var bookmarkT: Double? = null
  private val bookmarks = ReplayExport.bookmarks(act)
  private var commaPieces: List<JSONObject>? = null
  private var commaError: String? = null
  private val tabletPieces = TabletPieces.all(act.hybHud() ?: HudLayout(act))
  private val commaOn = HashSet<String>()
  private val tabletOn = HashSet<String>()
  private val body = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
  private val footer = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

  init {
    background = GradientDrawable().apply { setColor(Color.rgb(20, 22, 28)); cornerRadius = 20 * d; setStroke(dp(1f), Color.argb(60, 255, 255, 255)) }
    isClickable = true
    val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22f), dp(18f), dp(22f), dp(18f)) }
    val head = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    head.addView(text("Export video", 21f, Color.WHITE, true), LinearLayout.LayoutParams(0, -2, 1f))
    head.addView(text("Drive " + ReplayExport.driveLabel(), 14f, MUTED, false))
    head.addView(text("  ✕", 22f, Color.WHITE, true).apply { setPadding(dp(14f), 0, 0, 0); setOnClickListener { ReplayExport.close(this@ExportPanel) } })
    col.addView(head)
    val scroll = ScrollView(act).apply { isFillViewport = false }
    scroll.addView(body)
    col.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    col.addView(footer)
    addView(col, LayoutParams(-1, -1))
    if (bookmarks.isEmpty() && partKind == "bookmark") partKind = "minute"
    bookmarkT = bookmarks.lastOrNull { it.first <= Replay.INSTANCE.position(System.nanoTime()) + 15 }?.first ?: bookmarks.firstOrNull()?.first
    val savedTablet = prefs.getString("tablet_off", null)
    val showing = TabletPieces.showing(act, tabletPieces)
    if (savedTablet == null) tabletOn.addAll(showing)
    else { val off = savedTablet.split(',').toSet(); tabletPieces.filter { it.key !in off }.forEach { tabletOn.add(it.key) } }
    build()
    loadComma()
  }

  private fun loadComma() {
    Thread({
      val r = ReplayExport.ask(mapOf("op" to "pieces"), 10)
      post {
        if (r.optBoolean("ok")) {
          val arr = r.optJSONArray("pieces") ?: JSONArray()
          comma((0 until arr.length()).mapNotNull { arr.optJSONObject(it) })
        } else if (commaPieces == null) {
          commaError = r.optString("error", "the comma didn't answer")
          build()
        }
      }
    }, "export-pieces").start()
  }

  /** The comma's list of pieces ({key, label, group, on}), ticked as last time or as the comma's screen shows now. */
  fun comma(list: List<JSONObject>) {
    commaPieces = list
    commaError = null
    val saved = prefs.getString("comma_off", null)
    commaOn.clear()
    if (saved == null) list.filter { it.optBoolean("on", true) }.forEach { commaOn.add(it.optString("key")) }
    else { val off = saved.split(',').toSet(); list.map { it.optString("key") }.filter { it !in off }.forEach { commaOn.add(it) } }
    build()
  }

  /** For the pictures and tests: which screen the panel shows. */
  fun showScreen(s: String) { screen = s; build() }

  fun refreshJob() = buildFooter()

  // ------------------------------------------------------------------------------------------ content
  private fun build() {
    body.removeAllViews()
    label("Part")
    seg(listOf("minute" to "This minute", "bookmark" to "From a bookmark", "drive" to "Whole drive"), partKind,
      disabled = if (bookmarks.isEmpty()) setOf("bookmark") else emptySet()) { partKind = it; build() }
    if (partKind == "bookmark") {
      val row = ExportFlow(act)
      for ((t, l) in bookmarks) row.addView(chip(l, bookmarkT == t) { bookmarkT = t; build() })
      body.addView(row, lp(top = 8f))
      body.addView(text("90 seconds before the bookmark to 15 seconds after.", 13f, MUTED, false), lp(top = 6f))
    } else if (bookmarks.isEmpty()) {
      body.addView(text("No bookmarks in this drive.", 13f, MUTED, false), lp(top = 6f))
    }
    label("Screen")
    seg(listOf("comma" to "Comma's screen", "tablet" to "Tablet's screen"), screen) { screen = it; build() }
    if (screen == "tablet") {
      label("Background")
      seg(listOf("camera" to "Road camera", "scene" to "Scene"), if (scene) "scene" else "camera") { scene = it == "scene"; build() }
    }
    val hdr = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    hdr.addView(text("What's on the video", 14f, MUTED, false), LinearLayout.LayoutParams(0, -2, 1f))
    hdr.addView(link("All") { setAll(true) })
    hdr.addView(link("None") { setAll(false) })
    hdr.addView(link("Like my screen") { likeScreen() })
    body.addView(hdr, lp(top = 18f))
    if (screen == "comma") {
      val list = commaPieces
      when {
        list != null -> groups(list.map { Triple(it.optString("key"), it.optString("label"), it.optString("group", "Screen")) }, commaOn)
        commaError != null -> body.addView(text("The comma's list: $commaError", 14f, WARN, false), lp(top = 8f))
        else -> body.addView(text("Asking the comma for its list…", 14f, MUTED, false), lp(top = 8f))
      }
    } else {
      groups(tabletPieces.map { Triple(it.key, it.label, it.group) }, tabletOn)
    }
    buildFooter()
  }

  private fun groups(items: List<Triple<String, String, String>>, on: MutableSet<String>) {
    for (g in items.map { it.third }.distinct()) {
      body.addView(text(g, 13f, MUTED, false), lp(top = 12f))
      val row = ExportFlow(act)
      for ((k, l, gr) in items) if (gr == g) row.addView(chip(l, k in on, check = true) { if (k in on) on.remove(k) else on.add(k); build() })
      body.addView(row, lp(top = 6f))
    }
  }

  private fun setAll(v: Boolean) {
    if (screen == "comma") { commaOn.clear(); if (v) commaPieces?.forEach { commaOn.add(it.optString("key")) } }
    else { tabletOn.clear(); if (v) tabletPieces.forEach { tabletOn.add(it.key) } }
    build()
  }

  private fun likeScreen() {
    if (screen == "comma") { commaOn.clear(); commaPieces?.filter { it.optBoolean("on", true) }?.forEach { commaOn.add(it.optString("key")) } }
    else { tabletOn.clear(); tabletOn.addAll(TabletPieces.showing(act, tabletPieces)) }
    build()
  }

  private fun buildFooter() {
    footer.removeAllViews()
    val j = ReplayExport.job
    if (j != null) {
      footer.addView(text(j.short(), 15f, Color.WHITE, true), lp(top = 12f))
      footer.addView(Bar(act, j.progress), LinearLayout.LayoutParams(-1, dp(8f)).also { it.topMargin = dp(8f) })
      footer.addView(button("Cancel", primary = false) { j.cancel() }, lp(top = 12f))
      return
    }
    ReplayExport.lastMessage?.let { footer.addView(text(it, 14f, if (it.startsWith("Saved")) OK else WARN, false), lp(top = 10f)) }
    val part = ReplayExport.part(partKind, bookmarkT)
    val secs = if (part != null) (part.to - part.from).roundToInt() else 0
    val how = if (screen == "comma") "Made on the comma with Galaxy's exporter, at normal speed: about ${clock(secs)}. Parked only."
      else "The tablet plays it full screen and records it, at normal speed: about ${clock(secs)}. Tap the screen to stop."
    footer.addView(text("$how Saved to ${ReplayExport.FOLDER}.", 13f, MUTED, false), lp(top = 10f))
    val ready = part != null && (screen == "tablet" || commaPieces != null)
    footer.addView(button(if (ready) "Export" else "Export (waiting for the comma)", primary = true) { if (ready && part != null) go(part) }, lp(top = 12f))
  }

  private fun go(part: ReplayExport.Part) {
    prefs.edit().putString("part", partKind).putString("screen", screen).putBoolean("scene", scene).apply()
    if (screen == "comma") {
      val keys = commaPieces?.map { it.optString("key") }.orEmpty()
      val off = keys.filter { it !in commaOn }
      prefs.edit().putString("comma_off", off.joinToString(",")).apply()
      ReplayExport.startComma(act, part, off)
    } else {
      val off = tabletPieces.filter { it.key !in tabletOn }
      prefs.edit().putString("tablet_off", off.joinToString(",") { it.key }).apply()
      val roadOff = off.filter { it.road }.associate { it.key to false }
      val widgetsOff = off.filter { !it.road }.map { it.key }.toSet()
      ReplayExport.startTablet(act, part, roadOff, widgetsOff, scene)
    }
    buildFooter()
  }

  // ------------------------------------------------------------------------------------------ small views
  private fun clock(s: Int) = if (s >= 3600) String.format(Locale.US, "%d h %02d min", s / 3600, (s / 60) % 60)
    else if (s >= 60) String.format(Locale.US, "%d min %02d s", s / 60, s % 60) else "$s s"

  private fun lp(top: Float = 0f) = LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(top) }

  private fun label(s: String) = body.addView(text(s, 14f, MUTED, false), lp(top = 16f))

  private fun text(s: String, sp: Float, color: Int, bold: Boolean) = TextView(act).apply {
    text = s; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    if (bold) typeface = Typeface.DEFAULT_BOLD
  }

  private fun link(s: String, on: () -> Unit) = text(s, 14f, LINK, false).apply { setPadding(dp(14f), dp(4f), 0, dp(4f)); setOnClickListener { on() } }

  private fun seg(opts: List<Pair<String, String>>, cur: String, disabled: Set<String> = emptySet(), pick: (String) -> Unit) {
    val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
    for ((i, o) in opts.withIndex()) {
      val (k, l) = o
      val sel = k == cur
      val off = k in disabled
      val v = text(l, 15f, if (off) Color.argb(90, 255, 255, 255) else Color.WHITE, true).apply {
        gravity = Gravity.CENTER; setPadding(dp(8f), dp(11f), dp(8f), dp(11f))
        background = GradientDrawable().apply { setColor(if (sel) BLUE else CHIP); cornerRadius = 10 * d }
        if (!off) setOnClickListener { pick(k) }
      }
      row.addView(v, LinearLayout.LayoutParams(0, -2, 1f).also { if (i > 0) it.leftMargin = dp(8f) })
    }
    body.addView(row, lp(top = 6f))
  }

  private fun chip(s: String, on: Boolean, check: Boolean = false, tap: () -> Unit) = text((if (check && on) "✓  " else "") + s, 14f,
    if (on) Color.rgb(191, 240, 210) else Color.rgb(150, 156, 170), false).apply {
    setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
    background = GradientDrawable().apply {
      setColor(if (on) Color.rgb(23, 58, 42) else CHIP); cornerRadius = 18 * d
      setStroke(dp(1f), if (on) Color.rgb(46, 138, 90) else Color.rgb(44, 49, 61))
    }
    setOnClickListener { tap() }
  }

  private fun button(s: String, primary: Boolean, tap: () -> Unit) = text(s, 16f, Color.WHITE, true).apply {
    gravity = Gravity.CENTER; setPadding(dp(10f), dp(13f), dp(10f), dp(13f))
    background = GradientDrawable().apply { setColor(if (primary) BLUE else CHIP); cornerRadius = 12 * d }
    setOnClickListener { tap() }
  }

  private class Bar(ctx: Context, val f: Float) : View(ctx) {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(35, 39, 51) }
    private val fg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(46, 138, 90) }
    override fun onDraw(c: Canvas) {
      val r = height / 2f
      c.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), r, r, bg)
      c.drawRoundRect(RectF(0f, 0f, width * f.coerceIn(0f, 1f), height.toFloat()), r, r, fg)
    }
  }

  companion object {
    val MUTED = Color.rgb(154, 160, 173)
    val LINK = Color.rgb(127, 176, 255)
    val BLUE = Color.rgb(47, 111, 224)
    val CHIP = Color.rgb(35, 39, 51)
    val OK = Color.rgb(140, 220, 170)
    val WARN = Color.rgb(245, 190, 120)
  }
}
