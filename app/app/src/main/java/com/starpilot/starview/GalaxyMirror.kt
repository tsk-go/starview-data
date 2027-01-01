package com.starpilot.starview

import android.content.Intent
import android.net.Uri
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.WeakHashMap

/**
 * What Galaxy's settings page does to a row before showing it, for what came after the rows were recovered
 * (StarPilot's Nov 17-18 testing update; galaxy-setting-row.js):
 *
 *  - displayScale "selected-profile" (the global acceleration / deceleration profile selectors): "StarPilot Default"
 *    is shown as "Normal" and isn't offered as a choice. The Default button still goes by the saved values (Galaxy's
 *    showDefault reads the raw row there).
 *  - learnedValue (Developer Parameters: steering delay, torque factor / friction / ratio): the learned value, shown
 *    beside the slider's value.
 *
 *  - status (Nov 24 sync: a read-only status, like Tesla's "CAN add-on cable: Detected"): Galaxy never grays it out, so
 *    it counts as available here (its icon isn't the crossed-out one, and it doesn't ask to park).
 *  - links (Nov 24 sync): buttons under the row that open a web page (https only), [links].
 *
 * Called from GalaxyRow's constructor (the row's JSON goes through [row] before anything reads it), from
 * GalaxySettingsView.sliderRow (the slider's header, [learned]) and from GalaxySettingsView.readoutRow ([links]; the
 * status rows that carry links are readouts). Galaxy's other new row fields - acceptedFindingValue,
 * and since the Nov 22 sync coordinateLocked / learningEligible (its "Manual override" / "Change confirmed" chip) -
 * only mark the FLM page's manual coordinates, which StarView doesn't draw.
 *
 *  - level / levels (Nov 29 sync): Galaxy's Simple / Advanced. One switch for the whole comma (its SettingsAdvanced,
 *    saved through Galaxy's /api/settings/mode, the page answers say which it is in settingsMode); in Simple the
 *    settings marked advanced are hidden, and a page link whose pages hold none for Simple too (settings-levels.js
 *    settingVisible). [visible] filters like GalaxyRow.visible does (the rows keep their own index: Galaxy saves by
 *    it), [hubRows] the root's page links, [modeBar] is Galaxy's mode chip at the top of every settings page. Galaxy
 *    also marks an advanced row with a small amber dot; StarView doesn't (its icons are matched on the labels). The
 *    row's other new field, id, is its key, which StarView doesn't need.
 *
 *  - alphaLong / cableRequired / alphaLongChoices (Dec 15 sync; Galaxy's alpha-why.js, set in settings.py page()): on a
 *    car that started without StarPilot's speed control, the settings that need Alpha Longitudinal are locked (dimmed,
 *    with a lock that explains why), and on a Tesla without the CAN add-on cable the ones that need the cable. [locks]
 *    puts Galaxy's lock title and its explanation in front of the row's text, and takes the choices that need Alpha
 *    Longitudinal out of a select (Galaxy shows them greyed under "Alpha Long Required"), naming them in the text.
 *    Galaxy's "Go to Alpha Longitudinal" button isn't mirrored. A 4th-gen Sienna with openpilot longitudinal never
 *    gets these locks.
 *
 *  - confirmOn (Dec 31 sync): a switch Galaxy asks about before it goes on (qlog uploads while StarPort is showing);
 *    [asksFirst] sends it through the same question as Galaxy's action rows. Off is saved at once.
 */
object GalaxyMirror {
  private const val PROFILE_DEFAULT = "StarPilot Default"
  private const val PROFILE_SHOWN = "Normal"
  private val learnedOf = WeakHashMap<GalaxyRow, String>()
  private val linksOf = WeakHashMap<GalaxyRow, List<Pair<String, String>>>()
  /** "advanced" / "simple" for a setting, the List of a page link's levels */
  private val levelOf = WeakHashMap<GalaxyRow, Any>()
  private val asksOf = WeakHashMap<GalaxyRow, Boolean>()

  /** whether Galaxy asks before this switch goes on */
  @JvmStatic
  fun asksFirst(r: GalaxyRow): Boolean = synchronized(asksOf) { asksOf[r] == true }

  /** the row's JSON as Galaxy presents it (a copy when it changes anything); remembers [r]'s learned value */
  @JvmStatic
  fun row(r: GalaxyRow, json: JSONObject): JSONObject {
    val o = locks(json)
    try {
      val learned = o.optString("learnedValue", "")
      synchronized(learnedOf) { if (learned.isNotEmpty() && learned != "null") learnedOf[r] = learned else learnedOf.remove(r) }
      val links = linksIn(o)
      synchronized(linksOf) { if (links.isNotEmpty()) linksOf[r] = links else linksOf.remove(r) }
      synchronized(asksOf) { if (o.optBoolean("confirmOn", false)) asksOf[r] = true else asksOf.remove(r) }
      val levels = o.optJSONArray("levels")
      val level: Any? = if (levels != null) (0 until levels.length()).map { levels.optString(it, "") }
        else o.optString("level", "").takeIf { it.isNotEmpty() && it != "null" }
      synchronized(levelOf) { if (level != null) levelOf[r] = level else levelOf.remove(r) }
      val status = o.optBoolean("status", false) && !o.optBoolean("available", false)
      if (o.optString("displayScale", "") != "selected-profile") {
        return if (status) JSONObject(o.toString()).put("available", true) else o
      }
      val c = JSONObject(o.toString())
      if (status) c.put("available", true)
      val value = o.optString("value", "")
      val initial = if (o.isNull("defaultValue")) null else o.optString("defaultValue", "")
      fun shown(v: String) = if (v == PROFILE_DEFAULT) PROFILE_SHOWN else v
      c.put("value", shown(value))
      // StarView shows Default when the shown value and the shown default differ; Galaxy goes by the saved ones. So
      // the default is shown like the value when the two are the same, and kept as saved (what Default then saves)
      // when they aren't - "Normal" chosen against a "StarPilot Default" default still offers Default.
      if (initial != null) c.put("defaultValue", if (initial == value) shown(value) else initial)
      val choices = o.optJSONArray("choices")
      if (choices != null) {
        val kept = JSONArray()
        for (i in 0 until choices.length()) { val ch = choices.opt(i)?.toString() ?: continue; if (ch != PROFILE_DEFAULT) kept.put(ch) }
        c.put("choices", kept)
      }
      return c
    } catch (e: Exception) {
      return o
    }
  }

  private val LOCKS = mapOf(
    "alpha" to ("Alpha Long Required" to ("This setting requires Alpha Longitudinal. If you\u2019ve already turned it on, it takes " +
      "effect at the next car start. If it stays locked after that, StarPilot can\u2019t control speed on this car with its " +
      "current setup.")),
    "cable" to ("CAN Cable Required" to ("The Tesla CAN add-on cable was not detected when the car last started, so this " +
      "has no effect. The Vehicle page says what the cable does and how to fit it.")),
  )

  /** Galaxy's locks (Dec 15 sync): the row with the lock's title and explanation in front of its text, and the choices
   *  that need Alpha Longitudinal taken out (a copy when anything changes) */
  @JvmStatic
  fun locks(o: JSONObject): JSONObject {
    try {
      val kind = if (o.optBoolean("cableRequired", false)) "cable" else if (o.optBoolean("alphaLong", false)) "alpha" else null
      val alpha = o.optJSONArray("alphaLongChoices")
      val needs = if (alpha == null) emptySet() else (0 until alpha.length()).mapNotNull { alpha.opt(it)?.toString() }.toSet()
      if (kind == null && needs.isEmpty()) return o
      val c = JSONObject(o.toString())
      var reason = if (o.isNull("reason")) "" else o.optString("reason", "").trim()
      val lines = ArrayList<String>()
      if (kind != null) {
        val (title, why) = LOCKS.getValue(kind)
        reason = reason.removePrefix(title).trimStart('.', ' ', '\n')
        lines.add("\uD83D\uDD12 $title. $why")
      }
      val choices = o.optJSONArray("choices")
      if (needs.isNotEmpty() && choices != null) {
        val kept = JSONArray()
        val held = ArrayList<String>()
        for (i in 0 until choices.length()) {
          val ch = choices.opt(i)?.toString() ?: continue
          if (ch in needs && ch != o.optString("value", "")) held.add(ch) else kept.put(ch)
        }
        c.put("choices", kept)
        if (held.isNotEmpty()) lines.add("\uD83D\uDD12 Alpha Long Required: ${held.joinToString(", ")}.")
      }
      if (reason.isNotEmpty()) lines.add(reason)
      c.put("reason", lines.joinToString("\n"))
      return c
    } catch (e: Exception) {
      return o
    }
  }

  /** Galaxy's row.links: [label, https URL] pairs (anything else is left out, as Galaxy does) */
  fun linksIn(o: JSONObject): List<Pair<String, String>> {
    val a = o.optJSONArray("links") ?: return emptyList()
    val out = ArrayList<Pair<String, String>>()
    for (i in 0 until a.length()) {
      val l = a.optJSONObject(i) ?: continue
      val label = l.optString("label", "").trim()
      val url = l.optString("url", "")
      if (label.isNotEmpty() && url.startsWith("https://")) out.add(label.take(60) to url)
    }
    return out.take(4)
  }

  /** the row's link buttons, under the row (Galaxy's gx-row__links: tonal buttons that open the page) */
  @JvmStatic
  fun links(col: LinearLayout, r: GalaxyRow) {
    val links = synchronized(linksOf) { linksOf[r] } ?: return
    try {
      val ctx = col.context
      val ui = CarUi(ctx, false)
      val line = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(ui.dp(16), 0, ui.dp(16), 0) }
      for ((i, link) in links.withIndex()) {
        if (i > 0) line.addView(android.view.View(ctx), LinearLayout.LayoutParams(ui.dp(10), 1))
        line.addView(ui.button("\u2197 ${link.first}", false) {
          try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.second)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
          } catch (e: Exception) {
            android.util.Log.w("StarView/Galaxy", "link", e)
          }
        })
      }
      line.tag = LINKS_TAG   // GalaxyCards keeps it with its row
      col.addView(line, ui.lp(0, ui.gap))
    } catch (e: Exception) {
    }
  }

  /** the tag of a row's link strip (it is a view of its own in the page's column) */
  const val LINKS_TAG = "galaxy-links"

  /** the learned value beside a slider's value (Galaxy's gx-setting-learned: small, secondary text) */
  @JvmStatic
  fun learned(header: LinearLayout, r: GalaxyRow) {
    val text = synchronized(learnedOf) { learnedOf[r] } ?: return
    try {
      val d = header.context.resources.displayMetrics.density
      val tv = TextView(header.context)
      tv.text = text
      tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
      tv.setTextColor(CarUi.Companion.getDIM())
      tv.gravity = Gravity.END or Gravity.CENTER_VERTICAL
      tv.setPadding((8 * d).toInt(), 0, (4 * d).toInt(), 0)
      tv.maxLines = 2
      header.addView(tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    } catch (e: Exception) {
    }
  }

  // ------------------------------------------------------------------ Nov 29: Galaxy's Simple / Advanced
  /** "simple" / "advanced" as the comma said last (a page's settingsMode); null: a comma without it - everything
   *  shows and there's no switch */
  @Volatile @JvmField var mode: String? = null
  /** galaxy.css: `.gx-settings__mode button[aria-pressed="true"]:has(.gx-advanced-label)` (Dec 23) */
  private val ADV_ON_BG = android.graphics.Color.parseColor("#382b59")
  private val ADV_ON_TEXT = android.graphics.Color.parseColor("#cbb3ff")
  private val hiddenOn = HashMap<String, Int>()

  /** takes the mode from a page's answer (null or without it: nothing changes) */
  @JvmStatic
  fun noteMode(page: JSONObject?) {
    val m = page?.optString("settingsMode", "") ?: return
    if (m == "simple" || m == "advanced") mode = m
  }

  /** Galaxy's settingVisible: a page link shows when its pages hold a setting for Simple (or in Advanced); a setting
   *  when it isn't marked advanced (or in Advanced) */
  fun shown(r: GalaxyRow, advanced: Boolean): Boolean {
    return when (val l = synchronized(levelOf) { levelOf[r] }) {
      is List<*> -> l.any { it == "simple" || advanced }
      "advanced" -> advanced
      else -> true
    }
  }

  /** [rows] as GalaxyRow.visible gave them, less what Galaxy hides in Simple; a heading with nothing left under it goes
   *  too (hybrid patch at the end of GalaxyRow.Companion.visible) */
  @JvmStatic
  fun visible(page: String?, rows: List<GalaxyRow>): List<GalaxyRow> {
    return try {
      val advanced = mode != "simple"
      val kept = rows.filter { it.heading || shown(it, advanced) }
      val out = kept.filterIndexed { i, r -> !r.heading || kept.getOrNull(i + 1)?.let { !it.heading } == true }
      synchronized(hiddenOn) { hiddenOn[page ?: ""] = rows.count { !it.heading } - out.count { !it.heading } }
      if (out.size == rows.size) rows else out
    } catch (e: Exception) {
      rows
    }
  }

  /** the root's page links, the same way (hybrid patch in GalaxySettingsView.drawRoot) */
  @JvmStatic
  fun hubRows(rows: List<GalaxyRow>): List<GalaxyRow> = visible("hub", rows)

  /** Galaxy's mode chip: the mode, tap to switch ([switch] gets the other one); what Simple hides on this page; and the
   *  page's guide link ([guidePage], GalaxySettingsView.hybGuide) at the right */
  fun modeBar(col: LinearLayout, page: String?, guidePage: String?, switch: (String) -> Unit) {
    val m = mode
    if (m == null) { if (guidePage != null) guide(col, guidePage); return }
    val c = col.context
    val ui = CarUi(c, false)
    val line = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    val advanced = m == "advanced"
    val chip = ui.button(if (advanced) "Advanced" else "▾  Simple", false) { switch(if (advanced) "simple" else "advanced") }
    if (advanced) {
      // Galaxy's Advanced button since Dec 23: purple while on, the sliders icon in its own colour (AdvIcon, solid)
      chip.backgroundTintList = android.content.res.ColorStateList.valueOf(ADV_ON_BG)
      chip.setTextColor(ADV_ON_TEXT)
      chip.setCompoundDrawablesRelativeWithIntrinsicBounds(AdvIcon(ui.dp(20), ADV_ON_TEXT), null, null, null)
      chip.compoundDrawablePadding = ui.dp(8)
    }
    line.addView(chip)
    val hidden = synchronized(hiddenOn) { hiddenOn[page ?: ""] } ?: 0
    val note = TextView(c).apply {
      text = when {
        advanced -> "Every setting · tap for Simple"
        hidden == 1 -> "1 advanced setting hidden"
        hidden > 1 -> "$hidden advanced settings hidden"
        else -> "Tap for the advanced settings too"
      }
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
      setTextColor(CarUi.Companion.getDIM())
      setPadding(ui.dp(10), 0, ui.dp(6), 0)
      maxLines = 2
    }
    line.addView(note, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    if (guidePage != null) guide(line, guidePage)
    col.addView(line, ui.lp(0, ui.gap))
  }

  // ------------------------------------------------------------------ Nov 18 (2): the wiki guide of a settings page
  /** Galaxy's settings pages gained a guide link in their header (upstream `wiki-links.js` SETTINGS_WIKI_LINKS: the
   *  API's page ids -> the wiki; a page without its own guide gets none, never the general one). StarView draws those
   *  pages itself, so it shows the same link (GalaxySettingsView.hybGuide, after the back bar). */
  private const val WIKI = "https://wiki.firestar.link/"
  private const val SETTINGS = "usage/settings/"
  private const val CAMERAS = "exclusive/cameras-and-monitoring/"
  private val WIKI_PAGES = mapOf(
    "hub" to SETTINGS,
    "lateral" to SETTINGS + "#steering",
    "longitudinal" to SETTINGS + "#driving-controls",
    "personalities" to SETTINGS + "#customize-driving-personalities",
    "starport_options" to "exclusive/starport/",
    "aol" to SETTINGS + "#always-on-lateral",
    "conditional" to SETTINGS + "#conditional-experimental-mode-recommended",
    "curve" to "usage/operation/#curve-speed-controller",
    "slc" to "exclusive/speed-limit-controller/#vision-speed-limits",
    "torque" to SETTINGS + "#lateral-tuning",
    "profiles" to SETTINGS + "#customize-driving-personalities",
    "aggressive" to SETTINGS + "#customize-driving-personalities",
    "standard" to SETTINGS + "#customize-driving-personalities",
    "relaxed" to SETTINGS + "#customize-driving-personalities",
    "lane" to "exclusive/lane-centering/",
    "lane_change" to SETTINGS + "#lane-changes",
    "wheel" to SETTINGS + "#wheel-controls",
    "sounds" to SETTINGS + "#alerts-and-sounds",
    "sentry" to "exclusive/sentry-mode/#settings",
    "pip" to CAMERAS + "#pip-blind-spot-camera-preview",
  )

  /** the guide for settings page [page] (Galaxy's own inheritance: "a/b" falls back to "a"), or null */
  fun wikiLink(page: String?): String? {
    var key = page ?: return null
    while (key.isNotEmpty()) {
      WIKI_PAGES[key]?.let { return WIKI + it }
      key = key.substring(0, key.lastIndexOf('/').coerceAtLeast(0))
    }
    return null
  }

  /** adds the page's "Guide" link to [col] (right-aligned, the accent colour); opens the wiki in the tablet's browser */
  fun guide(col: LinearLayout, page: String?) {
    val url = wikiLink(page) ?: return
    val c = col.context
    val dp = c.resources.displayMetrics.density
    val t = TextView(c)
    t.text = "\uD83D\uDCD6  Guide"
    t.setTextColor(CarUi.Companion.getACCENT())
    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
    t.gravity = Gravity.END
    t.setPadding((6 * dp).toInt(), 0, (10 * dp).toInt(), (2 * dp).toInt())
    t.setOnClickListener {
      try {
        c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
          .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
      } catch (e: Throwable) { android.util.Log.w("StarView/Galaxy", "guide", e) }
    }
    col.addView(t)
  }
}
