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
 * starviewd's "edge" in the "i" block, border_cues.py). Settings › Effects › "Status border" (status_border, on; 2.98.0);
 * off, or before Android 13 (no RuntimeShader), the border is drawn as before. 2.92.1 (StarPilot Dec 6 - 7): Boost as
 * the comma four shows it - one breath a second, the breath under way finished, the brighter green with its rim - and
 * the border kept going through personality, drive-mode and bookmark notices. 2.92.2 (Dec 9, owner: "different on the
 * device and the tablet"): the glow as the comma four's software renderer draws it since Dec 7 (alpha, no extra
 * strength); its frame scaled by height was far too thick and round on the tablet, so 2.92.3 keeps the tablet's own.
 *
 * The comma's own fragment shader, in AGSL: the border's rounded rectangle and its 1024 colors around it, and the glow
 * inside it, laid over the picture with the alpha the comma four's software renderer gives it (status_edge._glow_tile).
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
    // the comma four's software glow (status_edge._glow_tile, Dec 7 - 8): alpha = pulse x amount inside the outer
    // edge, laid over the picture. Its widths stay the tablet's own (2.92.3): 1/48 of the height, a Boost rim a third
    // of the stroke - the comma four's pixels scaled up made the tablet's frame far too thick
    float inner = -d - geometry.w;
    float spread = size.y / 48.0;
    float amount;
    if (warm) {
      float delta = max(inner, 0.0) / spread;
      amount = exp(-0.5 * delta * delta);
    } else {
      // Boost: the rim, the glow past it 1.5x as strong, and drawn twice
      float rw = geometry.w / 3.0;
      float rim = (0.18 / 0.48) * clamp(0.5 + inner, 0.0, 1.0) * clamp(0.5 + rw - inner, 0.0, 1.0);
      float delta = max(inner - rw, 0.0) / spread;
      amount = 1.5 * exp(-0.5 * delta * delta) + rim;
    }
    float k = clamp(abs(pulse) * amount * clamp(-d, 0.0, 1.0), 0.0, 1.0);
    if (!warm) k = 1.0 - (1.0 - k) * (1.0 - k);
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
  private val plainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

  /** Settings › Effects: the border on / off (2.98.0, on by default) */
  const val SWITCH = "status_border"   // OverlayView.onDraw (2.84.1) calls drawBorder only with it on

  /**
   * OverlayView.drawBorder's first line: true = drawn here (skip the old border, always: 2.84.1's own picked its colour
   * on the tablet, always orange with End to End on). 2.97.0 had no border at all (owner, Dec 17: "remove the border
   * around the entire UI"); 2.98.0 brings it back the way the comma four shows it (owner, Dec 18: "make sure it's the
   * same way that's on the device of course don't use the same pixels"): its colour comes from the comma ("edgeC" in
   * the "i" block, starviewd's border_cues.py - onroad.py's displayed_edge_color worked out from the same messages),
   * drawn in the tablet's own 6 dp frame with the comma's gradient, sweeps and curve / Boost pulses. No colour from the
   * comma (one without patch 118, the car off) -> no border, never a colour of the tablet's own.
   */
  @JvmStatic
  fun hybDraw(v: OverlayView, c: Canvas): Boolean {
    val t = v.t ?: return true
    if (!t.s(SWITCH)) return true
    val color = commaColor(t) ?: return true
    if (Build.VERSION.SDK_INT < 33 || failed || !c.isHardwareAccelerated) {
      plain(c, v.width.toFloat(), v.height.toFloat(), v.resources.displayMetrics.density, color)
      return true
    }
    try {
      draw(v, c, t, color)
    } catch (e: Throwable) {
      failed = true            // a plain border from now on (a shader the GPU refuses, say)
      android.util.Log.w("StarView/Edge", "animated border off: $e")
      plain(c, v.width.toFloat(), v.height.toFloat(), v.resources.displayMetrics.density, color)
    }
    return true
  }

  /** The comma's border colour now, or null (none sent, or the car off). */
  fun commaColor(t: Telemetry): Int? {
    if (!t.started) return null
    return parse(t.info["edgeC"] as? String)
  }

  fun parse(hex: String?): Int? {
    if (hex == null || hex.length != 6) return null
    val v = hex.toIntOrNull(16) ?: return null
    return (0xFF shl 24) or v
  }

  @androidx.annotation.RequiresApi(33)
  private fun draw(v: OverlayView, c: Canvas, t: Telemetry, color: Int) {
    val cue = t.info["edge"] as? String ?: ""
    render(c, v.width.toFloat(), v.height.toFloat(), v.resources.displayMetrics.density, color,
           alertStops(t.alertSize != "none", cue), t.longActive, cue, SystemClock.uptimeMillis() / 1000.0,
           t.info["edgeM"] as? String ?: "")   // the comma's border animations (Galaxy's Visuals, Dec 22): "" / reduce / off
    if (edge.animating) v.postInvalidateOnAnimation()               // smooth sweeps and pulses between ui ticks
  }

  /** Before Android 13 (no RuntimeShader, phones) or a software canvas: the comma's colour as a plain frame. */
  fun plain(c: Canvas, w: Float, h: Float, density: Float, color: Int) {
    val (stroke, outerR) = geometry(density)
    plainPaint.color = color
    plainPaint.strokeWidth = stroke
    val half = stroke / 2f
    c.drawRoundRect(half, half, w - half, h - half, outerR - half, outerR - half, plainPaint)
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

  /**
   * The tablet's own frame: StarView's 6 dp border with its 26 dp corners (29 dp at the outer edge). 2.92.2 took the
   * comma four's proportions by height instead - 23 dp thick, 140 dp corners on this tablet - and the owner: "It looks
   * horrible what a thick border in the corners are too rounded and eats the [space]" (2.92.3 put this back).
   * Returns stroke, outer corner radius (px).
   */
  fun geometry(density: Float): Pair<Float, Float> = 6f * density to 29f * density

  /** One frame of the border on `c` (w x h px). Also used by the picture test. */
  @androidx.annotation.RequiresApi(33)
  fun render(c: Canvas, w: Float, h: Float, density: Float, tabletColor: Int, warning: Boolean, longActive: Boolean,
             cue: String, now: Double, motion: String = "") {
    if (w < 2 || h < 2) return
    val (stroke, outerR) = geometry(density)
    val pulse = edge.frame(w, h, tabletColor, warning, longActive, cue, now, motion)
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
    // the border: the four corners and thin strips between them (the shader never covers the road inside)
    val corner = min(ceil(outerR + 1f), min(w, h) / 2)
    val edgeStrip = min(ceil(stroke + 1f), corner)
    for (x in floatArrayOf(0f, w - corner)) for (y in floatArrayOf(0f, h - corner)) c.drawRect(x, y, x + corner, y + corner, paint)
    c.drawRect(corner, 0f, w - corner, edgeStrip, paint)
    c.drawRect(corner, h - edgeStrip, w - corner, h, paint)
    c.drawRect(0f, corner, edgeStrip, h - corner, paint)
    c.drawRect(w - edgeStrip, corner, w, h - corner, paint)
    if (pulse != 0.0) {
      val glow = sh[1] as RuntimeShader
      glow.setInputShader("strip", bs)
      glow.setFloatUniform("geometry", w, h, outerR - stroke, stroke)
      glow.setFloatUniform("pulse", pulse.toFloat())
      glowPaint.shader = glow
      bands(c, w, h, min(ceil(outerR + h / 12f), min(w, h) / 2), glowPaint)   // the glow reaches ~h/12 inside (upstream's depth)
    }
  }

  private fun bands(c: Canvas, w: Float, h: Float, d: Float, p: Paint) {
    c.drawRect(0f, 0f, w, d, p)
    c.drawRect(0f, h - d, w, h, p)
    c.drawRect(0f, d, d, h - d, p)
    c.drawRect(w - d, d, w, h - d, p)
  }
}
