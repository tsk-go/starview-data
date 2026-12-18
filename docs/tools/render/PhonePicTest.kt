package com.starpilot.starview

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

/**
 * 2.98.0: StarView on a phone (PhoneMode) next to the tablet - the main screen, the screen editor with every widget,
 * Settings, in landscape and upright - and the pairing dialogs. picOut=dir (see README: render/).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhonePicTest {
  private val out = System.getProperty("picOut") ?: "/tmp"
  private fun save(v: View, w: Int, h: Int, name: String) {
    v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
    v.layout(0, 0, w, h)
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(b); c.drawColor(Color.BLACK); v.draw(c)
    FileOutputStream(File(out, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
  }

  private fun fresh() {   // one process per app on a phone; Robolectric keeps the object between tests
    PhoneMode::class.java.getDeclaredField("installed").apply { isAccessible = true }.setBoolean(PhoneMode, false)
  }

  private fun main(name: String, phone: Boolean) {
    fresh()
    val app = RuntimeEnvironment.getApplication()
    if (phone) PhoneMode.install(app)
    val sys = android.content.res.Resources.getSystem().displayMetrics
    println("PIC $name sys ${sys.widthPixels}x${sys.heightPixels} d=${sys.density} phone=${PhoneMode.isPhone}")
    val ctl = Robolectric.buildActivity(MainActivity::class.java)
    val act = try { ctl.setup().get() } catch (e: Throwable) { println("PIC setup failed: $e"); e.printStackTrace(); ctl.get() }
    repeat(5) { ShadowLooper.idleMainLooper(); ShadowLooper.runUiThreadTasksIncludingDelayedTasks() }
    val dm = act.resources.displayMetrics
    println("PIC $name act ${dm.widthPixels}x${dm.heightPixels} d=${dm.density} sw=${act.resources.configuration.smallestScreenWidthDp}")
    save(act.window.decorView, sys.widthPixels, sys.heightPixels, name)
    try {
      MainActivity::class.java.getDeclaredMethod("startHudEdit").apply { isAccessible = true }.invoke(act)
      repeat(5) { ShadowLooper.idleMainLooper(); ShadowLooper.runUiThreadTasksIncludingDelayedTasks() }
      save(act.window.decorView, sys.widthPixels, sys.heightPixels, "edit_" + name)
    } catch (e: Throwable) { println("PIC edit failed: $e"); e.printStackTrace() }
    ctl.pause().stop().destroy()
  }

  @Test @Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi") fun mainTablet() = main("main_tablet.png", false)
  @Test @Config(sdk = [35], qualifiers = "w914dp-h411dp-land-420dpi") fun mainPhoneBefore() = main("main_phone_before.png", false)
  @Test @Config(sdk = [35], qualifiers = "w914dp-h411dp-land-420dpi") fun mainPhone() = main("main_phone.png", true)

  @Test @Config(sdk = [35], qualifiers = "w411dp-h914dp-port-420dpi") fun mainPhonePortrait() = main("main_phone_port.png", true)

  private fun settings(name: String, phone: Boolean) {
    fresh()
    if (phone) PhoneMode.install(RuntimeEnvironment.getApplication())
    val sys = android.content.res.Resources.getSystem().displayMetrics
    val ctl = Robolectric.buildActivity(SettingsActivity::class.java)
    val act = try { ctl.setup().get() } catch (e: Throwable) { println("PIC settings failed: $e"); e.printStackTrace(); ctl.get() }
    repeat(5) { ShadowLooper.idleMainLooper(); ShadowLooper.runUiThreadTasksIncludingDelayedTasks() }
    val dm = act.resources.displayMetrics
    println("PIC $name act ${dm.widthPixels}x${dm.heightPixels} d=${dm.density}")
    save(act.window.decorView, sys.widthPixels, sys.heightPixels, name)
  }
  @Test @Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi") fun settingsTablet() = settings("settings_tablet.png", false)
  @Test @Config(sdk = [35], qualifiers = "w914dp-h411dp-land-420dpi") fun settingsPhone() = settings("settings_phone.png", true)
  @Test @Config(sdk = [35], qualifiers = "w411dp-h914dp-port-420dpi") fun settingsPhonePortrait() = settings("settings_phone_port.png", true)

  @Test @Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi") fun pairDialog() {
    val act = Robolectric.buildActivity(Activity::class.java).setup().get()
    TabletPair.dialog(act, "starview://pair?k=0123456789abcdef0123456789abcdef&p=8090&d=0000000000000000&h=192.168.43.1,10.0.0.5")
    ShadowLooper.idleMainLooper()
    val d = ShadowDialog.getLatestDialog()
    val sys = android.content.res.Resources.getSystem().displayMetrics
    val v = d.window!!.decorView
    v.measure(View.MeasureSpec.makeMeasureSpec((560 * sys.density).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(sys.heightPixels, View.MeasureSpec.AT_MOST))
    save(v, v.measuredWidth, v.measuredHeight, "pair_dialog.png")
    TabletPair.tap(act)
    ShadowLooper.idleMainLooper()
    val d2 = ShadowDialog.getLatestDialog().window!!.decorView
    d2.measure(View.MeasureSpec.makeMeasureSpec((560 * sys.density).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(sys.heightPixels, View.MeasureSpec.AT_MOST))
    save(d2, d2.measuredWidth, d2.measuredHeight, "pair_choice.png")
  }
}
