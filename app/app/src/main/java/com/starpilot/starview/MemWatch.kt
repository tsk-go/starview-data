package com.starpilot.starview

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 2.98.0: the app's memory, to find what made it grow to 3.7 GB (Dec 17: RSS 310 MB on Dec 15, 1.5 GB on Dec 16, 3.7 GB
 * on Dec 17 when Android closed it; at 20:55 the native heap alone was 872 MB, 5 screens alive).
 *
 * The owner's Java heap snapshot (Dec 18, taken parked) held 65 MB of Java objects and 53 MB of pictures - the growth
 * isn't Java's: it is native memory (video decoding, the car detector, drawing, the Galaxy web page), which a Java
 * snapshot doesn't show. It did show one leak: the shared Galaxy web page (GalaxyWebPool) kept the first settings
 * screen it was made in, destroyed, with all its views - Chromium's autofill keeps the context the WebView was built
 * with. Built on the app's context now ([appContext], one smali patch in GalaxyWebPool.get); the screen using it is
 * still set as its base each time, as before.
 *
 * [tick] (MainActivity.hybNavMapTick) writes one line a minute to the app's own folder on the tablet
 * (Android/data/com.starpilot.starview/files/memlog.csv, the last ~2 MB): time, native heap, Java heap, total (PSS)
 * and graphics in MB, the screens alive, and what was running - the car on, the Scene, the map, the camera video, the
 * car detector, a replay; and how often the settings opened. Read from the comma:
 * `adb -d shell cat /sdcard/Android/data/com.starpilot.starview/files/memlog.csv`.
 */
object MemWatch {
  private const val EVERY_MS = 60_000L
  private const val MAX_BYTES = 2_000_000L
  private var last = 0L
  @Volatile private var busy = false
  private var registered = false
  @Volatile var alive = 0
  @Volatile var created = 0
  @Volatile var settingsOpens = 0

  /** GalaxyWebPool.get: the WebView is built on the app's context, never a screen's (see above). */
  @JvmStatic
  fun appContext(ctx: Context): Context = ctx.applicationContext ?: ctx

  @JvmStatic
  fun tick(act: MainActivity, t: Telemetry) {
    try {
      if (!registered) {
        registered = true
        (act.application as? Application)?.registerActivityLifecycleCallbacks(Screens)
        alive = maxOf(alive, 1); created = maxOf(created, 1)
      }
      val now = SystemClock.elapsedRealtime()
      if (busy || now - last < EVERY_MS) return
      last = now
      val ui = act.hybSettings()
      val state = listOf(
        "car" to t.started,
        "scene" to (ui?.get("scene_view") ?: false),
        "map" to act.hybMapOpen(),
        "detector" to (ui?.get("detector_test") ?: false),
        "replay" to Replay.INSTANCE.active,
      ).filter { it.second }.joinToString("+") { it.first }
      val dir = act.getExternalFilesDir(null) ?: return
      busy = true
      Thread({
        try { write(File(dir, "memlog.csv"), state) } catch (e: Throwable) {} finally { busy = false }
      }, "memwatch").start()
    } catch (e: Throwable) {
      android.util.Log.w("StarView/Mem", "tick: $e")
    }
  }

  private fun write(f: File, state: String) {
    val mi = Debug.MemoryInfo()
    Debug.getMemoryInfo(mi)
    val rt = Runtime.getRuntime()
    fun mb(b: Long) = String.format(Locale.US, "%.0f", b / 1e6)
    val gfx = mi.getMemoryStat("summary.graphics")?.toLongOrNull() ?: 0L     // KB
    val line = listOf(
      SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()),
      mb(Debug.getNativeHeapAllocatedSize()), mb(rt.totalMemory() - rt.freeMemory()), mb(mi.totalPss * 1024L),
      mb(gfx * 1024L), alive.toString(), created.toString(), settingsOpens.toString(), state,
    ).joinToString(",")
    if (f.length() > MAX_BYTES) {
      val keep = f.readLines().takeLast(5000)
      f.writeText(keep.joinToString("\n", postfix = "\n"))
    }
    if (!f.exists()) f.writeText("time,native_mb,java_mb,total_mb,graphics_mb,screens_alive,screens_made,settings_opens,running\n")
    f.appendText(line + "\n")
  }

  private object Screens : Application.ActivityLifecycleCallbacks {
    override fun onActivityCreated(a: Activity, b: Bundle?) {
      alive++; created++
      if (a is SettingsActivity) settingsOpens++
    }
    override fun onActivityDestroyed(a: Activity) { alive = maxOf(0, alive - 1) }
    override fun onActivityStarted(a: Activity) {}
    override fun onActivityResumed(a: Activity) {}
    override fun onActivityPaused(a: Activity) {}
    override fun onActivityStopped(a: Activity) {}
    override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
  }
}
