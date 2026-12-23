package com.starpilot.starview

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.graphics.RectF
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The Routes tab (3.0.0, Dec 22; owner: "I want it to be the same layout as in Galaxy so I can preview and to be able to
 * select what I want from the UI and it should be in a new tab").
 *
 * Settings' home gets a sixth tile, "Device · Routes" (the grid's empty corner). It opens this page over the drive
 * screen: Galaxy's own Routes page (assets/routes.html loads Galaxy's record-history.js, route-workspace.js and replay.js
 * from the comma with Galaxy's origin, so its list, drive page, Footage / Replay with UI, segment picker, preview and
 * Export segment / route are Galaxy's, and follow upstream) plus StarView's "Show in the video" panel beside it:
 *  - Comma's screen: Galaxy's preview and exports, with the pieces switched off for them - the page arms each of
 *    Galaxy's replay starts on the comma first (starviewd `ui_export` op arm, comma patch 121); a changed piece
 *    restarts the preview where it was. Galaxy's download links save to Download/StarView/Videos.
 *  - Tablet's screen: this tablet's own drive screen, replaying that drive (starviewd's replay), drawn scaled into
 *    Galaxy's preview box: the drive screen's root view goes in front of the page, scaled and moved onto the box, with
 *    the pieces switched off held in memory (as ReplayExport.TabletJob does while recording); export records the
 *    screen at normal speed (TabletJob, which this page steps aside for).
 * Closes by itself when the real car moves (a replay's data doesn't count).
 */
object RoutesPage {
  private const val TAG = "StarView/Routes"
  private const val PREFS = "starview_routes"
  private const val WEB_Z = 40f
  private const val ROOT_Z = 60f
  private val main = Handler(Looper.getMainLooper())

  @Volatile private var pending = false
  private var act: WeakReference<MainActivity>? = null
  private var web: WebView? = null
  private var back: OnBackPressedCallback? = null
  private var preview: TabletPreview? = null
  private var stepAside = false
  private var closing = false

  val isOpen: Boolean get() = web != null

  /** Settings' home: the Routes tile in the grid's empty corner (row 2, column 3). [ui] is the Settings screen's CarUi. */
  @JvmStatic
  fun homeTile(settings: Activity, ui: CarUi?, grid: GridLayout) {
    try {
      if (ui == null) return
      val t = ui.tile("Device · Routes", "Drives: replay with the screen, export videos", R.drawable.ic_camera, 64) {
        requestOpen()
        settings.finish()
        Unit
      }
      val lp = GridLayout.LayoutParams(GridLayout.spec(1, 1.0f), GridLayout.spec(2, 1.0f))
      lp.width = 0; lp.height = 0
      val m = ui.dp(10)
      lp.setMargins(m, m, m, m)
      grid.addView(t, lp)
    } catch (e: Throwable) {
      Log.w(TAG, "tile: $e")
    }
  }

  /** The tile: open on the drive screen at its next tick (Settings is closing). */
  @JvmStatic
  fun requestOpen() { pending = true }

  /** MainActivity.hybNavMapTick, every screen tick. */
  fun tick(a: MainActivity, t: Telemetry?) {
    try {
      if (pending) { pending = false; open(a) }
      if (web == null) return
      preview?.tick(a)
      if (t != null && moving(t)) {
        close()
        Toast.makeText(a, "Routes closed: the car is moving", Toast.LENGTH_SHORT).show()
      }
    } catch (e: Throwable) {
      Log.w(TAG, "tick: $e")
    }
  }

  /** The real car moving (a replay feeds the screen a drive's own data, which doesn't count). */
  fun moving(t: Telemetry): Boolean {
    if (Replay.INSTANCE.active) return false
    val gear = (t.gear ?: "").lowercase()
    return t.started && (t.vEgo > 0.5f || gear == "drive" || gear == "reverse" || gear == "sport" || gear == "low")
  }

  // ---------------------------------------------------------------------------------------------- open / close
  @SuppressLint("SetJavaScriptEnabled")
  fun open(a: MainActivity) {
    if (web != null) return
    val host = Link.host
    if (host == null || Link.data?.connected != true) {
      Toast.makeText(a, "Routes: connect to the comma first", Toast.LENGTH_SHORT).show()
      return
    }
    val content = a.findViewById<FrameLayout>(android.R.id.content) ?: return
    val html = try { a.assets.open("routes.html").use { it.readBytes().toString(Charsets.UTF_8) } } catch (e: Exception) {
      Log.w(TAG, "page: $e"); return
    }
    act = WeakReference(a)
    closing = false
    ReplayExport.lastMessage = null
    val w = WebView(a)
    w.setBackgroundColor(CarUi.Companion.getFRAME())
    w.settings.javaScriptEnabled = true
    w.settings.domStorageEnabled = true
    w.settings.mediaPlaybackRequiresUserGesture = false
    w.webChromeClient = WebChromeClient()
    w.addJavascriptInterface(Bridge(), "StarViewRoutes")
    val base = "http://$host:8082/"
    w.webViewClient = object : WebViewClient() {
      override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val u = request.url.toString()
        if (u.startsWith(base) && u.substring(base.length).let { it.isEmpty() || it.startsWith("#") }) return false
        // a Galaxy file (an export's MP4, footage, logs) the page navigated to instead of handing to the download listener
        if (u.startsWith(base + "api/")) { download(a, u, null, null); return true }
        // links out of the page (help, connect, relay setup) open in the browser
        try { a.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(u))) } catch (e: Exception) {}
        return true
      }
      override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) { theme(view) }
      override fun onPageFinished(view: WebView, url: String?) { theme(view) }
    }
    w.setDownloadListener { url, _, disposition, mime, _ -> download(a, url, disposition, mime) }
    w.translationZ = WEB_Z
    content.addView(w, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    w.loadDataWithBaseURL(base, html, "text/html", "utf-8", null)
    web = w
    val cb = object : OnBackPressedCallback(true) {
      override fun handleOnBackPressed() { web?.evaluateJavascript("window.sv && sv.back ? sv.back() : 0", null) ?: close() }
    }
    a.onBackPressedDispatcher.addCallback(cb)
    back = cb
    ReplayExport.onRecording = { on -> stepAside(on) }
  }

  fun close() {
    val w = web ?: return
    if (closing) return
    closing = true
    preview?.stop()
    preview = null
    back?.remove(); back = null
    ReplayExport.onRecording = null
    // Galaxy's viewer stops its replay session as it is unmounted; then the page goes
    try { w.evaluateJavascript("window.sv && sv.leave ? sv.leave() : 0", null) } catch (e: Exception) {}
    main.postDelayed({
      (w.parent as? ViewGroup)?.removeView(w)
      try { w.destroy() } catch (e: Exception) {}
      if (web === w) web = null
      closing = false
    }, 700)
  }

  /** ReplayExport.TabletJob records the whole screen: the page and the preview step aside meanwhile. */
  private fun stepAside(on: Boolean) {
    stepAside = on
    val w = web ?: return
    if (on) {
      preview?.release()
      w.visibility = View.INVISIBLE
    } else {
      w.visibility = View.VISIBLE
      preview?.reapply()
    }
  }

  /** StarView's colours over Galaxy's page, as the Tools' Galaxy pages get them (GalaxyWebPool; its inject is private in
   *  2.84.1's code, getCSS isn't). */
  private fun theme(view: WebView) {
    val css = GalaxyWebPool.INSTANCE.getCSS().replace("\\", "\\\\").replace("`", "\\`")
    view.evaluateJavascript("(function(){try{localStorage.setItem('galaxy-preview-theme','dark');}catch(e){}" +
      "var s=document.getElementById('starview-theme');if(!s){s=document.createElement('style');s.id='starview-theme';" +
      "(document.head||document.documentElement).appendChild(s);}s.textContent=`" + css + "`;})();", null)
  }

  private fun js(script: String) = main.post { web?.evaluateJavascript(script, null) }

  private fun done(id: Int, result: JSONObject) = js("window.sv && sv.done($id, JSON.parse(${JSONObject.quote(result.toString())}))")

  /** On the main thread, waiting at most [ms] (a JavascriptInterface call comes on its own thread). */
  private fun <T> onMain(ms: Long = 1500, fallback: T, f: () -> T): T {
    if (Looper.myLooper() == Looper.getMainLooper()) return f()
    var out = fallback
    val latch = CountDownLatch(1)
    main.post { try { out = f() } catch (e: Throwable) { Log.w(TAG, "main: $e") } finally { latch.countDown() } }
    latch.await(ms, TimeUnit.MILLISECONDS)
    return out
  }

  // ---------------------------------------------------------------------------------------------- the page's bridge
  private class Bridge {
    private fun ctx(): Context? = act?.get()

    @JavascriptInterface
    fun prefs(): String {
      val p = ctx()?.getSharedPreferences(PREFS, Context.MODE_PRIVATE) ?: return "{}"
      return p.getString("choice", "{}") ?: "{}"
    }

    @JavascriptInterface
    fun savePrefs(json: String) {
      try { JSONObject(json) } catch (e: Exception) { return }
      ctx()?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putString("choice", json)?.apply()
    }

    /** The tablet's pieces, "on" = on its screen now. */
    @JavascriptInterface
    fun tabletPieces(): String = onMain(fallback = "null") {
      val a = act?.get() ?: return@onMain "null"
      val pieces = TabletPieces.all(a.hybHud())
      val on = TabletPieces.showing(a, pieces)
      val arr = JSONArray()
      for (p in pieces) arr.put(JSONObject().put("key", p.key).put("label", p.label).put("group", p.group).put("on", p.key in on))
      JSONObject().put("pieces", arr).toString()
    }

    /** Asks starviewd (only the export actions: `ui_export`), answering through sv.done(id, result). */
    @JavascriptInterface
    fun request(id: Int, json: String) {
      val args = try { JSONObject(json) } catch (e: Exception) { done(id, JSONObject().put("ok", false).put("error", "bad request")); return }
      val action = args.optString("action")
      if (action != "ui_export") { done(id, JSONObject().put("ok", false).put("error", "not allowed")); return }
      val data = Link.data
      if (data == null || !data.connected) { done(id, JSONObject().put("ok", false).put("error", "comma not connected")); return }
      val map = HashMap<String, Any?>()
      for (k in args.keys()) if (k != "action") map[k] = args.get(k)
      data.request(action, map) { r -> done(id, r) }
    }

    /** The tablet's screen in Galaxy's preview box: start | stop | hold | rect | control. */
    @JavascriptInterface
    fun tablet(json: String): String = onMain(fallback = "{}") {
      val a = act?.get() ?: return@onMain "{}"
      val o = try { JSONObject(json) } catch (e: Exception) { return@onMain "{}" }
      when (o.optString("op")) {
        "start" -> {
          val p = preview ?: TabletPreview(a).also { preview = it }
          p.start(o.optString("route"), o.optDouble("at", 0.0), strings(o.optJSONArray("off")), o.optBoolean("scene"))
          val root = a.findViewById<View>(R.id.root)
          val aspect = if (root != null && root.height > 0) root.width.toDouble() / root.height else 1.6
          JSONObject().put("aspect", aspect).toString()
        }
        "stop" -> { preview?.stop(); preview = null; "{}" }
        "hold" -> { preview?.hold(strings(o.optJSONArray("off")), o.optBoolean("scene")); "{}" }
        "rect" -> { preview?.place(o); "{}" }
        "control" -> { preview?.control(o.optString("control"), o.optDouble("value", 0.0)); "{}" }
        else -> "{}"
      }
    }

    @JavascriptInterface
    fun tabletStatus(): String {
      val r = Replay.INSTANCE
      val s = r.status ?: return JSONObject().put("active", false).put("error", "The comma's replay isn't there (comma patch 7).").toString()
      val out = JSONObject()
      out.put("active", r.active)
      out.put("t", r.position(System.nanoTime()))
      out.put("dur", s.optDouble("dur", 0.0))
      out.put("paused", s.optBoolean("paused"))
      out.put("speed", s.optDouble("speed", 1.0))
      out.put("loading", s.optBoolean("loading"))
      val why = s.optString("why", s.optString("error", ""))
      if (!r.active && preview != null && why.isNotBlank()) out.put("error", "The replay stopped: $why")
      return out.toString()
    }

    /** The tablet's export (TabletJob) for the page's panel. */
    @JavascriptInterface
    fun job(): String {
      val j = ReplayExport.job
      val out = JSONObject()
      out.put("busy", j != null)
      if (j != null) { out.put("text", j.short()); out.put("progress", j.progress.toDouble()) }
      ReplayExport.lastMessage?.let { out.put("message", it) }
      return out.toString()
    }

    /** Records the tablet's screen for a segment (60 s) or the whole drive, with the pieces switched off. */
    @JavascriptInterface
    fun exportTablet(json: String): String = onMain(fallback = JSONObject().put("ok", false).put("error", "busy").toString()) {
      val a = act?.get() ?: return@onMain JSONObject().put("ok", false).put("error", "no screen").toString()
      val o = try { JSONObject(json) } catch (e: Exception) { return@onMain JSONObject().put("ok", false).put("error", "bad request").toString() }
      if (ReplayExport.job != null) return@onMain JSONObject().put("ok", false).put("error", "An export is running").toString()
      val s = Replay.INSTANCE.status
      if (!Replay.INSTANCE.active || s == null || s.optString("route") != o.optString("route")) {
        return@onMain JSONObject().put("ok", false).put("error", "The tablet's replay of this drive isn't running yet").toString()
      }
      val dur = s.optDouble("dur", 0.0)
      val first = s.optInt("first", 0) * 60.0
      val seg = if (o.isNull("segment") || !o.has("segment")) null else o.optInt("segment")
      val part = if (seg != null) ReplayExport.Part(max(first, seg * 60.0), min(dur, (seg + 1) * 60.0), seg, false, "segment $seg")
                 else ReplayExport.Part(first, dur, null, false, "drive")
      if (part.to - part.from < 1.0) return@onMain JSONObject().put("ok", false).put("error", "That part of the drive has no video").toString()
      val off = strings(o.optJSONArray("off")).toSet()
      val pieces = TabletPieces.all(a.hybHud()).filter { it.key in off }
      val roadOff = pieces.filter { it.road }.associate { it.key to false }
      val widgetsOff = pieces.filter { !it.road }.map { it.key }.toSet()
      ReplayExport.startTablet(a, part, roadOff, widgetsOff, o.optBoolean("scene"))
      JSONObject().put("ok", true).toString()
    }

    @JavascriptInterface
    fun cancelJob() { main.post { ReplayExport.job?.cancel() } }

    @JavascriptInterface
    fun close() { main.post { RoutesPage.close() } }
  }

  private fun strings(a: JSONArray?): List<String> {
    if (a == null) return emptyList()
    return (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
  }

  // ---------------------------------------------------------------------------------------------- downloads
  private val http by lazy { OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build() }

  /** Galaxy's download links (exports, footage, logs) with Galaxy's session: videos to Videos, the rest to Routes. */
  private fun download(a: Activity, url: String, disposition: String?, mime: String?) {
    val name = URLUtil.guessFileName(url, disposition, mime)
    val video = name.endsWith(".mp4", true) || (mime ?: "").startsWith("video/")
    val folder = if (video) ReplayExport.FOLDER else "Download/StarView/Routes"
    val type = if (video) "video/mp4" else (mime?.takeIf { it.isNotBlank() } ?: "application/octet-stream")
    Toast.makeText(a, "Downloading $name…", Toast.LENGTH_SHORT).show()
    val app = a.applicationContext
    Thread({
      val err = save(app, folder, name, type) { out ->
        val b = Request.Builder().url(url)
        CookieManager.getInstance().getCookie(url)?.let { b.header("Cookie", it) }
        http.newCall(b.build()).execute().use { resp ->
          val body = resp.body
          if (!resp.isSuccessful || body == null) throw java.io.IOException("Galaxy said ${resp.code}")
          body.byteStream().use { it.copyTo(out, 256 * 1024) }
        }
      }
      main.post { Toast.makeText(app, err?.let { "Couldn't save $name: $it" } ?: "Saved to $folder/$name", Toast.LENGTH_LONG).show() }
    }, "routes-download").start()
  }

  fun save(ctx: Context, folder: String, name: String, mime: String, write: (java.io.OutputStream) -> Unit): String? {
    val cv = ContentValues()
    cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
    cv.put(MediaStore.MediaColumns.MIME_TYPE, mime)
    cv.put("relative_path", folder)
    cv.put(MediaStore.MediaColumns.IS_PENDING, 1)
    val resolver = ctx.contentResolver
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return "couldn't make the file"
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

  // ---------------------------------------------------------------------------------------------- the tablet's screen
  /** Where the drive screen goes: [rect] (px in the content view) scaled from a root of [w] x [h]; null = out of sight. */
  data class Place(val scale: Float, val dx: Float, val dy: Float, val rect: RectF)

  /** The page's box (CSS px with its devicePixelRatio) as px, only while it is wholly in sight under the page's bar. */
  fun placeFor(o: JSONObject, rootW: Int, rootH: Int, webX: Float = 0f, webY: Float = 0f): Place? {
    if (!o.has("w") || rootW <= 0 || rootH <= 0) return null
    val dpr = o.optDouble("dpr", 1.0).toFloat().takeIf { it > 0f } ?: 1f
    val x = o.optDouble("x").toFloat(); val y = o.optDouble("y").toFloat()
    val w = o.optDouble("w").toFloat(); val h = o.optDouble("h").toFloat()
    val top = o.optDouble("top", 0.0).toFloat(); val viewH = o.optDouble("viewH", 1e9).toFloat()
    if (!(w > 20f && h > 20f) || x.isNaN() || y.isNaN()) return null
    if (y < top - 1f || y + h > viewH + 1f) return null
    val scale = w * dpr / rootW
    val rect = RectF(webX + x * dpr, webY + y * dpr, webX + x * dpr + rootW * scale, webY + y * dpr + rootH * scale)
    return Place(scale, rect.left, rect.top, rect)
  }

  private class TabletPreview(val act: MainActivity) {
    private var route = ""
    private var off: List<String> = emptyList()
    private var scene = false
    private val held = HashMap<String, Boolean>()
    private val moved = HashMap<View, Float>()
    private var arrowWas: Boolean? = null
    private var holding = false
    private var where: Place? = null
    private var catcher: View? = null
    private var lastRect: JSONObject? = null

    fun start(route: String, at: Double, off: List<String>, scene: Boolean) {
      this.route = route
      hold(off, scene)
      val r = Replay.INSTANCE
      if (r.active && r.status?.optString("route") == route) {
        r.control("seek", at, null)
        r.control("resume", 0.0, null)
      } else {
        Link.data?.request("replay_start", mapOf("route" to route, "at" to at)) { a ->
          if (!a.optBoolean("ok")) Log.w(TAG, "replay_start: ${a.optString("error")}")
        }
      }
    }

    fun control(op: String, value: Double) {
      val r = Replay.INSTANCE
      when (op) {
        "pause", "resume" -> r.control(op, 0.0, null)
        "seek" -> r.control("seek", max(0.0, value), null)
        "speed" -> r.control("speed", value, null)
      }
    }

    /** The pieces switched off, held in memory (never saved), as TabletJob does while it records. */
    fun hold(off: List<String>, scene: Boolean) {
      release()
      this.off = off; this.scene = scene
      reapply()
    }

    fun reapply() {
      if (holding || stepAside) return
      holding = true
      val pieces = TabletPieces.all(act.hybHud()).filter { it.key in off }
      val ui = act.hybSettings()
      for (p in pieces.filter { it.road }) { held[p.key] = ui?.get(p.key) ?: true; UiSettings.hybHold(p.key, false) }
      held["scene_view"] = ui?.get("scene_view") ?: false
      UiSettings.hybHold("scene_view", scene)
      val hud = act.hybHud()
      if (hud != null && "roadArrow" in off) { arrowWas = hud.state("roadArrow").on; hud.state("roadArrow").on = false }
      act.hybTickNow()
      lastRect?.let { place(it) }
    }

    fun release() {
      if (!holding) return
      holding = false
      for ((k, v) in held) UiSettings.hybHold(k, v)
      held.clear()
      act.hybHud()?.let { hud -> arrowWas?.let { hud.state("roadArrow").on = it } }
      arrowWas = null
      for ((v, x) in moved) v.translationX = x
      moved.clear()
      unplace()
      act.hybTickNow()
    }

    /** The drive screen scaled onto the page's box, in front of the page; out of sight while the box isn't. */
    fun place(o: JSONObject) {
      lastRect = o
      if (stepAside) return
      val root = act.findViewById<View>(R.id.root) ?: return
      val w = web ?: return
      val p = placeFor(o, root.width, root.height, w.x, w.y)
      where = p
      if (p == null) { unplace(); return }
      root.pivotX = 0f; root.pivotY = 0f
      root.scaleX = p.scale; root.scaleY = p.scale
      root.translationX = p.dx - root.left; root.translationY = p.dy - root.top
      root.translationZ = ROOT_Z
      val content = root.parent as? FrameLayout ?: return
      val c = catcher ?: View(act).also { v ->
        v.setOnTouchListener { _, e ->
          if (e.actionMasked == MotionEvent.ACTION_UP) {
            val s = Replay.INSTANCE.status
            control(if (s?.optBoolean("paused") == true) "resume" else "pause", 0.0)
          }
          true
        }
        v.translationZ = ROOT_Z + 10f
        content.addView(v, FrameLayout.LayoutParams(1, 1))
        catcher = v
      }
      val lp = c.layoutParams as FrameLayout.LayoutParams
      val cw = p.rect.width().roundToInt(); val ch = p.rect.height().roundToInt()
      if (lp.width != cw || lp.height != ch) { lp.width = cw; lp.height = ch; c.layoutParams = lp }
      c.x = p.rect.left; c.y = p.rect.top
    }

    private fun unplace() {
      val root = act.findViewById<View>(R.id.root) ?: return
      root.scaleX = 1f; root.scaleY = 1f
      root.translationX = 0f; root.translationY = 0f
      root.translationZ = 0f
      catcher?.let { (it.parent as? ViewGroup)?.removeView(it) }
      catcher = null
    }

    /** Every tick while shown: the widgets switched off, the replay bar and the export chip out of the picture. */
    fun tick(a: MainActivity) {
      if (!holding || where == null) return
      val hud = a.hybHud() ?: return
      val far = 100_000f
      fun away(v: View?) {
        if (v == null) return
        if (!moved.containsKey(v)) moved[v] = v.translationX
        if (abs(v.translationX - far) > 1f) v.translationX = far
      }
      for (it in hud.items) if (it.key in off && it.key != "roadArrow") away(a.findViewById(it.id))
      away(a.hybReplayBar())
    }

    fun stop() {
      release()
      unplace()
      if (Replay.INSTANCE.active && Replay.INSTANCE.status?.optString("route") == route) Replay.INSTANCE.control("stop", 0.0, null)
    }
  }
}
