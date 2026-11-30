package com.starpilot.starview

import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import org.json.JSONObject
import java.util.WeakHashMap

/**
 * Nov 30 sync: Galaxy's sound pack catalog with upstream's new Remove (`/api/sounds/delete` {pack}: parked, nothing
 * downloading, never the pack in use - the comma answers "select a different sound pack before removing this one").
 * Replaces 2.84.1's GalaxyExtras.soundPacks on the Sounds page (SettingsActivity.galaxyPage$lambda$15, built from our
 * source): the same list - Install, Cancel with the progress, the last failure - plus Remove (asked once) on every
 * installed pack. After a removal, and when a download finishes, the page is loaded again so the Sound Pack choice
 * above offers what is on the comma now (Galaxy's refreshSoundChoices).
 */
object SoundPacks {
  private val RUNNING = setOf("downloading", "verifying")
  private val main = Handler(Looper.getMainLooper())
  /** each list's last job state, to see a download finish */
  private val lastJob = WeakHashMap<LinearLayout, String>()

  /** Galaxy7's Java companion (Kotlin reads Galaxy7.Companion as the nested class) */
  private fun galaxy(): Galaxy7? = try {
    (Galaxy7::class.java.getField("Companion").get(null) as Galaxy7.Companion).current()
  } catch (e: Throwable) {
    null
  }

  @JvmStatic
  fun addTo(ctx: Context, ui: CarUi, col: LinearLayout) {
    val g = galaxy() ?: return
    val box = LinearLayout(ctx)
    box.orientation = LinearLayout.VERTICAL
    col.addView(ui.header("Sound packs"))
    col.addView(box, ui.lp(0, ui.gap))
    load(ctx, ui, g, box)
  }

  private fun load(ctx: Context, ui: CarUi, g: Galaxy7, box: LinearLayout) {
    g.get("/api/sounds") { o, e -> draw(ctx, ui, g, box, o, e) }
  }

  /** what to show for one pack: its line under the name, and its button (null: none) */
  internal data class Line(val sub: String?, val button: String?, val enabled: Boolean)

  internal fun line(pack: JSONObject, job: JSONObject?, parked: Boolean): Line {
    val id = pack.optString("id")
    val running = job != null && job.optString("state") in RUNNING
    if (running && job!!.optString("pack") == id) {
      val pct = (job.optLong("bytes") * 100.0 / job.optLong("total").coerceAtLeast(1)).toInt()
      val what = if (job.optString("state") == "verifying") "Verifying" else "Downloading"
      return Line("$what… $pct %", "Cancel", true)
    }
    return if (pack.optBoolean("installed")) Line("Installed - choose it with Sound Pack above", "Remove", parked && !running)
    else Line(null, "Install", parked && !running)
  }

  /** the list from /api/sounds' answer (g null: a picture, the buttons do nothing) */
  internal fun draw(ctx: Context, ui: CarUi, g: Galaxy7?, box: LinearLayout, o: JSONObject?, err: String?) {
    box.removeAllViews()
    if (o == null) {
      box.addView(ui.note(err ?: "Loading…"))
      return
    }
    val job = o.optJSONObject("job")
    val parked = o.optBoolean("parked")
    val running = job != null && job.optString("state") in RUNNING
    val state = job?.optString("state")
    if (g != null && lastJob[box] in RUNNING && state == "complete") reloadPage(ctx, ui, g, box)   // a new pack to choose
    lastJob[box] = state
    if (!parked) box.addView(ui.note("Park the car to install or remove sound packs."), ui.lp(0, ui.gap))
    val packs = o.optJSONArray("packs")
    if (packs == null || packs.length() == 0) box.addView(ui.note("No sound packs are available."))
    for (i in 0 until (packs?.length() ?: 0)) {
      val pack = packs!!.optJSONObject(i) ?: continue
      val id = pack.optString("id")
      val name = pack.optString("name", id)
      val l = line(pack, job, parked)
      val row = ui.row(name, l.sub, 0, null, null).first
      if (l.button != null) {
        val b = ui.button(l.button, false) {
          if (g != null) when (l.button) {
            "Cancel" -> post(ctx, ui, g, box, "/api/sounds/cancel", JSONObject().put("job", job!!.optString("id")), false)
            "Install" -> post(ctx, ui, g, box, "/api/sounds/download", JSONObject().put("pack", id), false)
            else -> AlertDialog.Builder(ctx).setTitle("Remove $name?")
              .setMessage("Its sounds are deleted from the comma. You can install it again later.")
              .setPositiveButton("Remove") { _, _ -> post(ctx, ui, g, box, "/api/sounds/delete", JSONObject().put("pack", id), true) }
              .setNegativeButton("Keep", null).show()
          }
          Unit
        }
        b.isEnabled = l.enabled
        b.alpha = if (l.enabled) 1f else 0.45f
        row.addView(b)
      }
      box.addView(row, ui.lp(0, ui.gap))
    }
    if (state == "failed") box.addView(ui.note("Last download failed: " + job!!.optString("error")))
    if (g != null && running && box.isAttachedToWindow) main.postDelayed({ if (box.isAttachedToWindow) load(ctx, ui, g, box) }, 1000L)
  }

  private fun post(ctx: Context, ui: CarUi, g: Galaxy7, box: LinearLayout, path: String, body: JSONObject, page: Boolean) {
    g.post(path, body) { _, e ->
      if (e != null) Toast.makeText(ctx, e, Toast.LENGTH_LONG).show()
      if (page && e == null) reloadPage(ctx, ui, g, box) else load(ctx, ui, g, box)
    }
  }

  /** the whole Sounds page again (its Sound Pack choices), else just this list */
  private fun reloadPage(ctx: Context, ui: CarUi, g: Galaxy7, box: LinearLayout) {
    var v: View? = box
    while (v != null && v !is GalaxySettingsView) v = v.parent as? View
    if (v is GalaxySettingsView) v.hybReload() else load(ctx, ui, g, box)
  }
}
