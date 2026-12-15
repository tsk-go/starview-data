package com.starpilot.starview

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 2.95.0: the screen editor's Edit tab for "Steering wheel" ([TorqueWheel]), through HudEditor.hybOwnPanel: under the
 * size, the wheel in three moments and what it shows; torque on the wheel (off: the plain button), the hub's number,
 * the peak marker, the ramp, the wheel turning with the steering, and the full scale the comma sends; then the editor's
 * usual position and screen controls.
 */
object TorqueWheelPanel {
  fun build(content: LinearLayout, ui: CarUi, refresh: () -> Unit) {
    val ctx = content.context
    val s = TorqueWheelSettings.load(ctx)
    fun set(key: String, value: Any) { TorqueWheelSettings.set(ctx, key, value); content.post { refresh() } }

    content.addView(ui.header("Torque wheel"))
    content.addView(Swatch(ctx), LinearLayout.LayoutParams(-1, ui.dp(300)).also { it.bottomMargin = ui.dp(4) })
    content.addView(ui.note("The steering force openpilot sends. LEDs light from the top toward the side it pushes: " +
      "blue up to 1500 (stock), amber to 2000, red to 2250 (your flashed EPS). Dim LEDs: asked for, the motor still " +
      "ramping up. White tick: the strongest push of the last 5 seconds. Small marks at 1500 and 2000. The ring is the " +
      "mode colour, as on the old button. Tap it as before."))
    switchRow(content, ui, "Torque on the wheel", "Off: the plain wheel button as before", s.on) { set("on", it) }

    content.addView(ui.header("Number in the hub"))
    for ((name, key) in listOf("Torque (2,140)" to "torque", "% of max (95%)" to "pct", "Off" to "off")) {
      content.addView(ui.button(name, key == s.hub) { if (key != s.hub) set("hub", key) },
        LinearLayout.LayoutParams(-1, -2).also { it.bottomMargin = ui.dp(8) })
    }
    content.addView(ui.note("Torque: the steering command openpilot sends (1500 = stock, 2250 = your flash). Under it: " +
      "LEFT, RIGHT or MAX."))

    content.addView(ui.header("Show"))
    switchRow(content, ui, "Peak marker", "The white tick: the strongest push of the last 5 seconds", s.peak) { set("peak", it) }
    switchRow(content, ui, "Show the ramp", "Dim LEDs: what openpilot asked for that the motor is still ramping up to",
      s.ramp) { set("ramp", it) }
    val settings = UiSettings(ctx)
    switchRow(content, ui, "Wheel turns with the steering", "The spokes turn around the hub; the number stays upright",
      settings.get("rotating_wheel")) { settings.set("rotating_wheel", it); content.post { refresh() } }

    content.addView(ui.header("Max"))
    val t = (content.rootView as? ViewGroup)?.findViewById<OverlayView>(R.id.overlay)?.t
    val max = t?.let { TorqueWheel.epsMax(it) }
    content.addView(ui.note(maxNote(max, t?.info?.containsKey("epsMax") == true)))
  }

  fun maxNote(max: Int?, fromComma: Boolean): String = when {
    max == null || !fromComma -> "Follows the comma's steering limit (your Galaxy setting). Until the comma says it, the " +
      "scale is 1500."
    max > TorqueWheel.STOCK -> "Follows the comma: ${TorqueWheel.number(max.toFloat())} now (Galaxy › Steering force " +
      "limit). If the EPS ever steps back for a drive, the LEDs scale to that drive's limit."
    else -> "Follows the comma: ${TorqueWheel.number(max.toFloat())} (stock) on this car or this drive."
  }

  private fun switchRow(content: LinearLayout, ui: CarUi, name: String, sub: String, on: Boolean, change: (Boolean) -> Unit) {
    val ctx = content.context
    val row = LinearLayout(ctx).also { it.orientation = LinearLayout.HORIZONTAL; it.gravity = Gravity.CENTER_VERTICAL }
    row.addView(TextView(ctx).also {
      it.text = "$name\n$sub"; it.textSize = 16f; it.setTextColor(Color.WHITE)
    }, LinearLayout.LayoutParams(0, -2, 1f))
    val sw = ui.bigSwitch()
    sw.isChecked = on
    sw.setOnCheckedChangeListener { _, value -> change(value) }
    row.addView(sw)
    content.addView(row, LinearLayout.LayoutParams(-1, -2).also { it.bottomMargin = ui.dp(10) })
  }

  /** the wheel in three moments, one under the other, each with what it shows beside it */
  class Swatch(ctx: Context) : View(ctx) {
    private val dp = ctx.resources.displayMetrics.density
    private val painter = TorqueWheelPaint()
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).also {
      it.color = Color.WHITE; it.textSize = 15f * dp; it.typeface = Typeface.DEFAULT_BOLD
    }
    private val sub = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = Color.rgb(170, 170, 170); it.textSize = 13f * dp }
    private val green = Color.rgb(22, 127, 64)
    private val samples = listOf(
      Triple("Gentle curve", "420 to the left", TorqueWheelLook(420f, 420f, 610f, 2250, -12f, green, true)),
      Triple("Sharp turn", "2,140 right, ramping up", TorqueWheelLook(-2140f, -2250f, -2190f, 2250, 95f, green, true)),
      Triple("Full force", "2,250 - Always On Lateral", TorqueWheelLook(-2250f, -2250f, -2250f, 2250, 160f, Color.rgb(10, 186, 181), true)),
    )

    override fun onDraw(c: Canvas) {
      val s = TorqueWheelSettings.load(context)
      val row = height / samples.size.toFloat()
      val size = minOf(row * 0.94f, width * 0.4f)
      for ((i, sample) in samples.withIndex()) {
        val look = sample.third.copy(hub = s.hub, showPeak = s.peak, showRamp = s.ramp)
        val cy = row * (i + 0.5f)
        painter.draw(c, size, size / 2f, cy, look)
        c.drawText(sample.first, size + 14f * dp, cy - 2f * dp, title)
        c.drawText(sample.second, size + 14f * dp, cy + 16f * dp, sub)
      }
    }
  }
}
