package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

/**
 * 3.2.1: the terminal takes the whole screen on a phone (TermRoom): the bar and the list of pages hidden, the arrow, back
 * again, another page; the tablet as before. picOut=dir: the frames, the terminal itself blank (Robolectric draws no web
 * page; term.html is drawn with Chrome at the sizes printed here).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TermRoomPicTest {
  private val out = System.getProperty("picOut") ?: "/tmp"

  private fun lay(act: SettingsActivity, name: String?) {
    repeat(4) { ShadowLooper.idleMainLooper() }
    val sys = android.content.res.Resources.getSystem().displayMetrics
    val v = act.window.decorView
    v.measure(View.MeasureSpec.makeMeasureSpec(sys.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(sys.heightPixels, View.MeasureSpec.EXACTLY))
    v.layout(0, 0, sys.widthPixels, sys.heightPixels)
    if (name == null) return
    val b = Bitmap.createBitmap(sys.widthPixels, sys.heightPixels, Bitmap.Config.ARGB_8888)
    val c = Canvas(b); c.drawColor(Color.BLACK); v.draw(c)
    FileOutputStream(File(out, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
  }

  private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
  private fun web(act: SettingsActivity): View = TermWeb.INSTANCE.web!!.also { w -> assertTrue(all(act.window.decorView).any { it === w }) }
  private fun arrow(act: SettingsActivity) = all(act.window.decorView).filterIsInstance<TermRoom.Arrow>().firstOrNull()
  /** measured: Robolectric's WebView never takes its frame, its width stays 0 */
  private fun box(v: View): List<Int> { val p = IntArray(2); v.getLocationInWindow(p); return listOf(p[0], p[1], v.measuredWidth, v.measuredHeight) }

  private fun open(phone: Boolean): SettingsActivity {
    PhoneMode::class.java.getDeclaredField("installed").apply { isAccessible = true }.setBoolean(PhoneMode, false)
    TermWeb::class.java.getDeclaredField("web").apply { isAccessible = true }.set(null, null)
    val app = RuntimeEnvironment.getApplication()
    if (phone) PhoneMode.install(app)
    Link.host = "10.0.0.2"
    return Robolectric.buildActivity(SettingsActivity::class.java,
      android.content.Intent(app, SettingsActivity::class.java).putExtra("host", "10.0.0.2").putExtra("tab", "terminal")).setup().get()
  }

  private fun page(act: SettingsActivity, page: String) =
    SettingsActivity::class.java.getDeclaredMethod("open", String::class.java).apply { isAccessible = true }.invoke(act, page)

  private fun phone(name: String) {
    val sys = android.content.res.Resources.getSystem().displayMetrics
    val act = open(true)
    lay(act, "term_$name.png")
    assertEquals(listOf(0, 0, sys.widthPixels, sys.heightPixels), box(web(act)))
    println("PIC $name full web=${box(web(act))} arrow=${box(arrow(act)!!)} density=${sys.density}")
    // the camera hole and a button bar: nothing of the terminal under them; the keyboard makes its own room
    val col = web(act).parent.parent.parent as View
    fun insets(hole: Int, bar: Int, keyboard: Boolean) {
      ViewCompat.dispatchApplyWindowInsets(col, WindowInsetsCompat.Builder()
        .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(hole, 0, 0, 0))
        .setInsets(WindowInsetsCompat.Type.tappableElement(), Insets.of(0, 0, 0, bar))
        .setVisible(WindowInsetsCompat.Type.ime(), keyboard).build())
      lay(act, null)
    }
    insets(90, 60, false)
    assertEquals(listOf(sys.widthPixels - 90, sys.heightPixels - 60), box(web(act)).drop(2))
    insets(90, 60, true)
    assertEquals(listOf(sys.widthPixels - 90, sys.heightPixels), box(web(act)).drop(2))
    insets(0, 0, false)
    arrow(act)!!.performClick()
    lay(act, "term_${name}_open.png")
    val open = box(web(act))
    println("PIC $name open web=$open arrow=${box(arrow(act)!!)}")
    assertTrue(open[0] > 0 && open[1] > 0 && open[2] < sys.widthPixels)
    arrow(act)!!.performClick()
    lay(act, null)
    assertEquals(listOf(0, 0, sys.widthPixels, sys.heightPixels), box(web(act)))
    page(act, "tablet:about")                       // another page: the bar, the list and the frame's edges are back
    lay(act, null)
    assertNull(arrow(act))
    page(act, "native:terminal"); arrow(act)!!.performClick()
    lay(act, null)
    assertEquals(open, box(web(act)))
    page(act, "native:terminal")                    // Terminal tapped again while it is open
    lay(act, null)
    assertEquals(1, all(act.window.decorView).filterIsInstance<TermRoom.Arrow>().size)
    assertEquals(listOf(0, 0, sys.widthPixels, sys.heightPixels), box(web(act)))
    @Suppress("DEPRECATION") act.onBackPressed()    // Back: Settings' first screen, as before
    lay(act, null)
    assertNull(arrow(act))
    assertTrue(!act.isFinishing)
  }

  @Test @Config(sdk = [35], qualifiers = "w853dp-h384dp-land-450dpi") fun phoneLandscape() = phone("phone")
  @Test @Config(sdk = [35], qualifiers = "w384dp-h853dp-port-450dpi") fun phoneUpright() = phone("phone_port")

  @Test @Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi") fun tabletAsBefore() {
    val act = open(false)
    lay(act, "term_tablet.png")
    assertNull(arrow(act))
    val w = box(web(act))
    println("PIC tablet web=$w")
    assertNotNull(w); assertTrue(w[0] > 300 && w[1] > 100)
  }
}
