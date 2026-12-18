package com.starpilot.starview

import android.app.Activity
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.util.DisplayMetrics
import java.lang.ref.WeakReference
import kotlin.math.min

/**
 * 2.98.0: StarView on a phone (owner, Dec 18: "make it phone friendly if I install it on the phone everything is big and
 * doesn't look right nothing should get changed the way it looks on the tablet only on the phone").
 *
 * Every screen of StarView is laid out in dp for the tablet: 1472 x 920 dp. A phone is about 900 x 410 dp, so every
 * widget, card, panel and font kept its tablet size and filled the screen. On a phone (the screen's short side under
 * 600 dp, Android's own line between phones and tablets) StarView draws as if the short side were [SHORT_DP] dp: the
 * whole app scales down evenly, everything keeps its place against the edges, fonts with it (at 600 dp a 15 sp text
 * is ~1.6 mm on a 6.5" phone, about what the tablet's is at arm's length). A tablet is never touched: its short side
 * is 600 dp or more, nothing here runs.
 *
 * How: before each screen is made, and whenever the system puts the screen's metrics back (rotation; MainActivity
 * handles that itself), its DisplayMetrics' density is set to short side px / SHORT_DP (the usual Android
 * "screen adaptation" way: every dp and sp in StarView is converted with that density). Installed by [Init], a
 * ContentProvider Android starts before the first screen, so no screen of 2.84.1's code changes; MainActivity's
 * screen tick also checks it ([keep]).
 */
object PhoneMode : Application.ActivityLifecycleCallbacks {
  const val SHORT_DP = 600f
  const val TABLET_SW = 600f
  private val activities = ArrayList<WeakReference<Activity>>()
  @Volatile private var installed = false

  /** The density StarView uses on this device, or null on a tablet (the system's own). */
  fun density(sys: DisplayMetrics = Resources.getSystem().displayMetrics): Float? {
    val shortPx = min(sys.widthPixels, sys.heightPixels).toFloat()
    if (sys.density <= 0f || shortPx / sys.density >= TABLET_SW) return null
    return shortPx / SHORT_DP
  }

  val isPhone: Boolean get() = density() != null

  /** A phone held upright (the tablet: never). */
  val upright: Boolean get() {
    val sys = Resources.getSystem().displayMetrics
    return density(sys) != null && sys.heightPixels > sys.widthPixels
  }

  /** The screen editor's preview and panel shares (HudEditor; 0.8 / 0.2 as in 2.85.7, a phone held upright 0.55 / 0.45). */
  @JvmStatic fun editorPreview(): Float = if (upright) 0.55f else 0.8f
  @JvmStatic fun editorPanel(): Float = if (upright) 0.45f else 0.2f

  /** Sets [dm] to StarView's phone density; true when it changed anything. */
  fun apply(dm: DisplayMetrics, sys: DisplayMetrics = Resources.getSystem().displayMetrics): Boolean {
    val d = density(sys) ?: return false
    if (dm.density == d) return false
    val fontScale = if (sys.density > 0f) sys.scaledDensity / sys.density else 1f
    dm.density = d
    dm.scaledDensity = d * fontScale
    dm.densityDpi = (d * 160f).toInt()
    return true
  }

  fun apply(res: Resources): Boolean {
    val changed = apply(res.displayMetrics)
    if (changed) {
      val dm = res.displayMetrics
      @Suppress("DEPRECATION")
      res.configuration.apply {
        densityDpi = dm.densityDpi
        screenWidthDp = (dm.widthPixels / dm.density).toInt()
        screenHeightDp = (dm.heightPixels / dm.density).toInt()
        smallestScreenWidthDp = (min(dm.widthPixels, dm.heightPixels) / dm.density).toInt()
      }
    }
    return changed
  }

  /** MainActivity's screen tick: put it back if the system did (a rotation). */
  @JvmStatic
  fun keep(act: Activity) {
    try {
      if (apply(act.resources)) {
        apply(act.application.resources)
        act.window?.decorView?.requestLayout()
      }
    } catch (e: Throwable) {
      android.util.Log.w("StarView/Phone", "keep: $e")
    }
  }

  fun install(app: Application) {
    if (installed || density() == null) return
    installed = true
    apply(app.resources)
    app.registerActivityLifecycleCallbacks(this)
    app.registerComponentCallbacks(object : android.content.ComponentCallbacks {
      override fun onConfigurationChanged(c: Configuration) {
        apply(app.resources)
        synchronized(activities) { activities.mapNotNull { it.get() } }.forEach { keep(it) }
      }
      @Deprecated("Deprecated in Java")
      override fun onLowMemory() {}
    })
  }

  override fun onActivityPreCreated(a: Activity, b: Bundle?) {
    apply(a.resources)
    apply(a.application.resources)
    synchronized(activities) { activities.removeAll { it.get() == null }; activities.add(WeakReference(a)) }
  }
  override fun onActivityCreated(a: Activity, b: Bundle?) {}
  override fun onActivityStarted(a: Activity) {}
  override fun onActivityResumed(a: Activity) { keep(a) }
  override fun onActivityPaused(a: Activity) {}
  override fun onActivityStopped(a: Activity) {}
  override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
  override fun onActivityDestroyed(a: Activity) {
    synchronized(activities) { activities.removeAll { it.get() == null || it.get() === a } }
  }

  /** Started by Android before the first screen (AndroidManifest: a provider of its own). */
  class Init : ContentProvider() {
    override fun onCreate(): Boolean {
      (context?.applicationContext as? Application)?.let { install(it) }
      return true
    }
    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0
  }
}
