package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/** 3.1.1: shapes drawn with Fresh (never kept by the renderer) look the same as before: the Scene, the road arrow, the
 *  see-through map, the model confidence bar, a ring. Set up like PicTest. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1472dp-h920dp-land-xhdpi")
class FreshPicTest {
  private val out = File(System.getProperty("picOut") ?: "/tmp").also { it.mkdirs() }

  @After fun back() { Fresh.asBefore = false; NavOverlay.editing = false }

  private fun shot(v: View, w: Int, h: Int): Bitmap {
    v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
    v.layout(0, 0, w, h)
    return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
  }

  /** share of pixels more than 24 of 255 off, and the picture must not be empty */
  private fun same(name: String, a: Bitmap, b: Bitmap) {
    FileOutputStream(File(out, "fresh_$name.png")).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val n = a.width * a.height
    val x = IntArray(n); val y = IntArray(n)
    a.getPixels(x, 0, a.width, 0, 0, a.width, a.height); b.getPixels(y, 0, a.width, 0, 0, a.width, a.height)
    var off = 0
    for (i in 0 until n) {
      val d = maxOf(abs(Color.red(x[i]) - Color.red(y[i])), abs(Color.green(x[i]) - Color.green(y[i])), abs(Color.blue(x[i]) - Color.blue(y[i])), abs(Color.alpha(x[i]) - Color.alpha(y[i])))
      if (d > 24) off++
    }
    println("$name: $off of $n pixels off, ${x.toSet().size} colours")
    assertTrue("$name is drawn", x.toSet().size > 20)
    assertTrue("$name: $off pixels off", off < n / 20_000)
  }

  private fun both(name: String, draw: () -> Bitmap) {
    Fresh.asBefore = true; val a = draw()
    Fresh.asBefore = false; same(name, a, draw())
  }

  private fun model(bend: Float): ModelSnapshot {
    val xs = FloatArray(33) { it * it * 0.19f }
    fun line(r: Float) = FloatArray(33) { r + bend * xs[it] * xs[it] / 2000f }
    val z = FloatArray(33) { 1.2f }
    return ModelSnapshot(1, xs, line(0f), z, FloatArray(33), Array(4) { xs }, arrayOf(line(-5.4f), line(-1.8f), line(1.8f), line(5.4f)), Array(4) { z },
      floatArrayOf(0.8f, 0.95f, 0.95f, 0.7f), Array(2) { xs }, arrayOf(line(-7.4f), line(7.4f)), Array(2) { z }, floatArrayOf(0.2f, 0.2f),
      FloatArray(4) { 0.1f }, FloatArray(33) { 0.2f }, true, 0f, false, 0, false, FloatArray(8), 0f)
  }

  @Test fun theScene() {
    val ctx = RuntimeEnvironment.getApplication()
    for (steady in listOf(true, false)) for (bend in listOf(0f, 1.2f)) both("scene_${if (steady) "steady" else "old"}_${if (bend == 0f) "straight" else "bend"}") {
      val v = LaneSceneView(ctx)
      v.steady = steady
      v.frame = LaneSceneView.Frame(model(bend), null, null, 0.0,
        listOf(LaneSceneView.Thing(1, "car_sedan", 0.0, 22.0, 0.0, true, false), LaneSceneView.Thing(2, "car_suv", -3.6, 9.0, 0.0, false, false)),
        true, false, false, null, LaneSceneView.Lanes(1, 1, LaneMap.EDGE_YELLOW), atNs = 1_000_000_000L)
      shot(v, 2944, 1840)
    }
  }

  @Test fun theSeeThroughMap() {
    NavOverlay.editing = true
    both("map") { shot(NavMapView(RuntimeEnvironment.getApplication()).also { it.t = Telemetry() }, 500, 880) }
  }

  @Test fun theConfidenceBar() = both("confidence") {
    Bitmap.createBitmap(472, 112, Bitmap.Config.ARGB_8888).also { ConfidencePaint(2f).draw(Canvas(it), 472f, 112f, "hi", 0.63f, Color.rgb(0, 255, 204), Color.rgb(0, 255, 38)) }
  }

  @Test fun aRingKeepsItsHoleAndThePaintIsLeftAsItWas() {
    fun ring() = Path().apply { addRect(20f, 20f, 180f, 180f, Path.Direction.CW); addRect(60f, 60f, 140f, 140f, Path.Direction.CW); fillType = Path.FillType.EVEN_ODD }
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    val b = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
    Fresh.path(Canvas(b), ring(), p)
    assertEquals(0, b.getPixel(100, 100)); assertEquals(Color.WHITE, b.getPixel(40, 100)); assertEquals(0, b.getPixel(5, 5))
    Fresh.path(Canvas(b), Path().apply { addCircle(100f, 100f, 30f, Path.Direction.CW) }, p)
    assertNull(p.pathEffect)
    assertEquals(Color.WHITE, b.getPixel(100, 100))
  }
}
