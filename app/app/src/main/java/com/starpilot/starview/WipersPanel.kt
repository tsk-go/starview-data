package com.starpilot.starview

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 2.94.0: the screen editor's Edit tab for "Wipers" ([WipersView]), through HudEditor.hybOwnPanel: under the size, a
 * picture of the widget in Auto, Watch only and Off; then everything the comma's automatic wipers can be set to - mode,
 * sensitivity, the rear wiper, the speed rules, what a tap does - each sent to the comma at once (starviewd action
 * "auto_wipers"); then the editor's usual position and screen controls.
 */
object WipersPanel {
  fun build(content: LinearLayout, ui: CarUi, refresh: () -> Unit) {
    val ctx = content.context
    // the comma's own values: read once when the tab opens (again after 10 s), the tab drawn again when they come
    if (!WipersSettings.loaded || android.os.SystemClock.uptimeMillis() - WipersSettings.loadedAt > 10_000) {
      WipersSettings.load { ok -> if (ok) content.post { refresh() } }
    }
    val status = TextView(ctx).also { it.textSize = 14f; it.setTextColor(Color.rgb(255, 176, 0)) }
    fun set(change: Map<String, Any>) {
      WipersSettings.set(change) { ok, err ->
        if (ok) content.post { refresh() } else status.text = "Not changed: ${err ?: "no answer from the comma"}"
      }
    }

    content.addView(ui.header("What it shows"))
    content.addView(Swatch(ctx), LinearLayout.LayoutParams(-1, ui.dp(210)).also { it.bottomMargin = ui.dp(4) })
    content.addView(ui.note("The comma's road camera sees each wipe and, at a stop, each drop that lands on the glass. The " +
      "bar is the water gathered since the last wipe, the white mark where Auto wipes; driving there is no bar (the " +
      "camera can't tell drops from the moving street). On the right: wipes a minute. Tap it to wipe once; press and " +
      "hold to switch Off / Watch only / Auto."))
    content.addView(status, LinearLayout.LayoutParams(-1, -2))
    if (!WipersSettings.loaded) content.addView(ui.note("Reading the comma's settings… (connect to the comma to change them)"))

    content.addView(ui.header("Mode"))
    for ((name, key) in listOf("Auto - wipes by itself" to "auto", "Watch only" to "watch", "Off" to "off")) {
      content.addView(ui.button(name, key == WipersSettings.mode) { if (key != WipersSettings.mode) set(mapOf("mode" to key)) },
        LinearLayout.LayoutParams(-1, -2).also { it.bottomMargin = ui.dp(8) })
    }
    content.addView(ui.note("Auto times how fast the glass gets wet at each stop and wipes to match, like a rain sensor: " +
      "single wipes up to 45 seconds apart, then LO, then HI, and more often the faster you drive. Keep the stalk on " +
      "OFF; use the stalk and the comma steps aside for 30 seconds, then keeps your pace. Watch only never wipes, it " +
      "shows what it would do."))

    content.addView(ui.header("Sensitivity"))
    stepRow(content, ui, "${WipersSettings.sens} of 10\n" + sensWords(WipersSettings.sens),
      { if (WipersSettings.sens > 1) set(mapOf("sens" to WipersSettings.sens - 1)) },
      { if (WipersSettings.sens < 10) set(mapOf("sens" to WipersSettings.sens + 1)) })
    content.addView(ui.note("Higher wipes sooner, lower waits for more water. It moves the white mark on the bar."))

    content.addView(ui.header("Rear wiper"))
    val rears = listOf(0, 2, 4, 6)
    val ri = rears.indexOf(WipersSettings.rear).coerceAtLeast(0)
    stepRow(content, ui, rearName(rears[ri]), { if (ri > 0) set(mapOf("rear" to rears[ri - 1])) },
      { if (ri < rears.size - 1) set(mapOf("rear" to rears[ri + 1])) })
    content.addView(ui.note("In Auto, one rear wipe for every 2, 4 or 6 front wipes (the camera can't see the back window)."))

    content.addView(ui.header("Speed"))
    switchRow(content, ui, "Slower when stopped", "Lets a little more water gather at a light",
      WipersSettings.stopSlow) { set(mapOf("stopSlow" to it)) }
    switchRow(content, ui, "Faster on the highway", "More often the faster you drive (more rain hits the glass)", WipersSettings.hwyFast) {
      set(mapOf("hwyFast" to it))
    }
    content.addView(TextView(ctx).also { it.text = "Fastest speed allowed"; it.textSize = 17f; it.setTextColor(Color.WHITE) },
      LinearLayout.LayoutParams(-1, -2).also { it.bottomMargin = ui.dp(6) })
    choices(content, ui, listOf("LO" to "lo", "HI" to "hi"), WipersSettings.max) { set(mapOf("max" to it)) }

    content.addView(ui.header("Tap"))
    switchRow(content, ui, "Tap the widget to wipe once", "Front wipers, one wipe", WipersSettings.tap) {
      set(mapOf("tap" to it))
    }
  }

  fun rearName(n: Int): String = if (n == 0) "Off" else "Every $n front wipes"

  private fun stepRow(content: LinearLayout, ui: CarUi, value: String, minus: () -> Unit, plus: () -> Unit) {
    val ctx = content.context
    val row = LinearLayout(ctx).also { it.orientation = LinearLayout.HORIZONTAL; it.gravity = Gravity.CENTER_VERTICAL }
    row.addView(ui.stepper("−") { minus() })
    row.addView(TextView(ctx).also {
      it.text = value; it.textSize = 18f; it.setTextColor(Color.WHITE); it.gravity = Gravity.CENTER
    }, LinearLayout.LayoutParams(0, -2, 1f))
    row.addView(ui.stepper("+") { plus() })
    content.addView(row, LinearLayout.LayoutParams(-1, -2).also { it.bottomMargin = ui.dp(6) })
  }

  fun sensWords(s: Int): String = when {
    s <= 2 -> "waits for a lot of water"
    s <= 4 -> "waits a little longer"
    s <= 6 -> "middle"
    s <= 8 -> "wipes sooner"
    else -> "wipes at the first drops"
  }

  /** buttons in a row, the current one lit */
  private fun <T> choices(content: LinearLayout, ui: CarUi, items: List<Pair<String, T>>, now: T, pick: (T) -> Unit) {
    val line = LinearLayout(content.context).also { it.orientation = LinearLayout.HORIZONTAL }
    for ((i, item) in items.withIndex()) {
      val lp = LinearLayout.LayoutParams(0, -2, 1f)
      if (i > 0) lp.marginStart = ui.dp(8)
      line.addView(ui.button(item.first, item.second == now) { if (item.second != now) pick(item.second) }, lp)
    }
    content.addView(line, LinearLayout.LayoutParams(-1, -2).also { it.bottomMargin = ui.dp(8) })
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

  /** the widget in Auto (LO), Watch only and Off, one under the other */
  class Swatch(ctx: Context) : View(ctx) {
    private val dp = ctx.resources.displayMetrics.density
    private val painter = WipersPaint(dp)
    private val samples = listOf(
      WipersStatus.SAMPLE,
      WipersStatus("watch", "watch", 0, null, 0.12, 0.25, 0.0, "single 8s"),
      WipersStatus("off", "", 0, null, null, null, null, null))

    override fun onDraw(c: Canvas) {
      val row = height / 3f
      val k = minOf(row / (WipersPaint.H * dp) * 0.9f, width / (WipersPaint.W * dp), 1f)
      val w = WipersPaint.W * dp * k; val h = WipersPaint.H * dp * k
      for ((i, s) in samples.withIndex()) {
        c.save()
        c.translate((width - w) / 2, i * row + (row - h) / 2)
        painter.draw(c, w, h, s, WipersPaint.bladeAngle(s, 400L), false, "")
        c.restore()
      }
    }
  }
}
