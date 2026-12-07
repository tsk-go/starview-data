package com.starpilot.starview

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import kotlin.math.ceil
import kotlin.math.min

/**
 * 2.92.0: the comma's new status border on the tablet (StarPilot Dec 3 - 6, starpilot/ui/status_edge.py; the math is
 * EdgeMath): the colors as a gradient around the screen, the "Slingshot" sweep when the status changes, five
 * red-to-yellow pulses when a curve slowdown starts and a green pulse while Extra Boost pushes (the comma says which:
 * starviewd's "edge" in the "i" block, border_cues.py). Settings › Effects › "New border animations" (edge_anim, on);
 * off, or before Android 13 (no RuntimeShader), the border is drawn as before. 2.92.1 (StarPilot Dec 6 - 7): Boost as
 * the comma four shows it - one breath a second, the breath under way finished, the brighter green with its rim - and
 * the border kept going through personality, drive-mode and bookmark notices.
 *
 * The comma's own fragment shader, in AGSL: the border's rounded rectangle and its 1024 colors around it, and the glow
 * inside it. One difference: the comma screen-blends the glow over a dark camera picture; the tablet's Scene view is
 * light, where that hardly shows, so here it's painted over normally (60 % stronger).
 * Called from OverlayView.drawBorder (2.84.1's code, one smali patch: patches.py).
 */
object StatusEdge {
  private const val SHADER = """
uniform shader strip;
uniform float4 geometry;   // width, height, inner corner radius, stroke (px)
uniform float pulse;       // > 0 curve (warm), < 0 Boost (green), 0 the border itself
half4 main(float2 fc) {
  float2 size = geometry.xy;
  float2 uv = fc / size;
  float2 p = uv - 0.5;
  float radius = geometry.z + geometry.w;
  float2 q = abs(p) * size - size * 0.5 + radius;
  float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
  if (pulse != 0.0) {
    float u = 3.0 * clamp(1.0 - dot(uv, float2(0.74, 0.26)), 0.0, 1.0);
    bool warm = pulse > 0.0;
    float3 a = warm ? float3(179, 45, 49) : float3(0, 160, 115);
    float3 b = warm ? float3(245, 87, 38) : float3(38, 236, 125);
    float3 c = warm ? float3(255, 164, 56) : float3(167, 255, 120);
    float3 e = warm ? float3(255, 236, 153) : float3(226, 255, 183);
    float3 tint = u < 1.0 ? mix(a, b, u) : (u < 2.0 ? mix(b, c, u - 1.0) : mix(c, e, u - 2.0));
    float inner = -d - geometry.w;
    float power = abs(pulse) * 1.6;
    float rim = 0.0;
    if (!warm) {
      // the comma four's Boost (Dec 6): a rim a third of the stroke wide grows in as the breath brightens, the glow
      // starts past it, 1.5x as strong, and twice over (1 - (1 - k)^2)
      float rw = geometry.w / 3.0;
      rim = (0.18 / 0.48) * power * clamp(0.5 + inner, 0.0, 1.0) * clamp(0.5 + rw - inner, 0.0, 1.0);
      inner -= rw;
      power *= 1.5;
    }
    float delta = max(inner, 0.0) / (size.y / 48.0);
    float k = clamp((power * exp(-0.5 * delta * delta) + rim) * clamp(-d, 0.0, 1.0), 0.0, 1.0);
    if (!warm) k *= 2.0 - k;
    return half4(half3(tint / 255.0 * k), half(k));
  }
  float bezel = clamp(0.5 - d, 0.0, 1.0);
  float coverage = clamp(0.5 + d + geometry.w, 0.0, 1.0);
  float2 hit = 0.5 + p * (0.5 / max(max(abs(p.x), abs(p.y)), 0.00001));
  float w = size.x;
  float h = size.y;
  float dist = abs(p.y) >= abs(p.x) ? (p.y < 0.0 ? hit.x * w : w + h + (1.0 - hit.x) * w)
                                    : (p.x > 0.0 ? w + hit.y * h : 2.0 * w + h + (1.0 - hit.y) * h);
  float phase = (dist - w * 0.5) / (2.0 * (w + h));
  half3 rgb = strip.eval(float2(fract(phase + 0.5 / 1024.0) * 1024.0, 0.5)).rgb;
  return half4(rgb * half(bezel * coverage), half(coverage));
}
"""

  /** the border's state (one screen); a picture test may start it over */
  var edge = EdgeMath.Edge()
  private var shaders: Array<Any>? = null  // two RuntimeShaders (API 33+: border, glow), kept as Any for older Androids
  private var failed = false
  private val strip: Bitmap by lazy { Bitmap.createBitmap(EdgeMath.SAMPLES, 1, Bitmap.Config.ARGB_8888) }
  private val paint = Paint()
  private val glowPaint = Paint()
  private var uploaded: IntArray? = null

  /** OverlayView.drawBorder's first line: true = drawn here (skip the old border). */
  @JvmStatic
  fun hybDraw(v: OverlayView, c: Canvas): Boolean {
    if (Build.VERSION.SDK_INT < 33 || failed) return false
    val t = v.t ?: return false
    if (!t.s("edge_anim")) return false
    if (!c.isHardwareAccelerated) return false   // a software canvas (a screenshot of the view) can't run RuntimeShader
    return try {
      draw(v, c, t)
      true
    } catch (e: Throwable) {
      failed = true            // the old border from now on (a shader the GPU refuses, say)
      android.util.Log.w("StarView/Edge", "new border off: $e")
      false
    }
  }

  @androidx.annotation.RequiresApi(33)
  private fun draw(v: OverlayView, c: Canvas, t: Telemetry) {
    val cue = if (t.started) (t.info["edge"] as? String ?: "") else ""
    render(c, v.width.toFloat(), v.height.toFloat(), v.resources.displayMetrics.density, v.uiStatus.color,
           alertStops(t.alertSize != "none", cue), t.longActive, cue, SystemClock.uptimeMillis() / 1000.0)
    if (edge.animating) v.postInvalidateOnAnimation()               // smooth sweeps and pulses between ui ticks
  }

  /** a comma that sends "off" (Dec 7 and later) once seen: it judges the alerts, see alertStops */
  private var commaJudgesAlerts = false

  /**
   * Whether the comma's alert stops the border's animation. The comma four keeps it going through a personality or
   * drive-mode change and a bookmark (Dec 6); the tablet doesn't keep the alert's type, but a comma from Dec 7 on says
   * "off" for every other alert, so an alert while its cue isn't "off" is one of those notices. An older comma never
   * says "off": every alert stops it, as in 2.92.0.
   */
  fun alertStops(alert: Boolean, cue: String): Boolean {
    if (cue == "off") commaJudgesAlerts = true
    return alert && !(commaJudgesAlerts && cue != "off")
  }

  /** One frame of the border on `c` (w x h px). Also used by the picture test. */
  @androidx.annotation.RequiresApi(33)
  fun render(c: Canvas, w: Float, h: Float, density: Float, tabletColor: Int, warning: Boolean, longActive: Boolean,
             cue: String, now: Double) {
    if (w < 2 || h < 2) return
    val stroke = 6f * density                      // the old border's 6 dp
    val outerR = 29f * density                     // its 26 dp corners, measured at the outer edge
    val pulse = edge.frame(w, h, tabletColor, warning, longActive, cue, now)
    val px = edge.sweep.pixels
    if (uploaded == null || !px.contentEquals(uploaded)) {
      strip.setPixels(px, 0, EdgeMath.SAMPLES, 0, 0, EdgeMath.SAMPLES, 1)
      uploaded = px.copyOf()
    }
    val sh = shaders ?: arrayOf<Any>(RuntimeShader(SHADER), RuntimeShader(SHADER)).also { shaders = it }
    val border = sh[0] as RuntimeShader
    val bs = BitmapShader(strip, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
    border.setInputShader("strip", bs)
    border.setFloatUniform("geometry", w, h, outerR - stroke, stroke)
    border.setFloatUniform("pulse", 0f)
    paint.shader = border
    // the border: four bands along the edges (the shader never covers the road inside)
    bands(c, w, h, min(ceil(outerR + 1f), min(w, h) / 2), paint)
    if (pulse != 0.0) {
      val glow = sh[1] as RuntimeShader
      glow.setInputShader("strip", bs)
      glow.setFloatUniform("geometry", w, h, outerR - stroke, stroke)
      glow.setFloatUniform("pulse", pulse.toFloat())
      glowPaint.shader = glow
      bands(c, w, h, min(ceil(outerR + h / 12f), min(w, h) / 2), glowPaint)   // the glow reaches ~h/12 inside
    }
  }

  private fun bands(c: Canvas, w: Float, h: Float, d: Float, p: Paint) {
    c.drawRect(0f, 0f, w, d, p)
    c.drawRect(0f, h - d, w, h, p)
    c.drawRect(0f, d, d, h - d, p)
    c.drawRect(w - d, d, w, h - d, p)
  }
}
