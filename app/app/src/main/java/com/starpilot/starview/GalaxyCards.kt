package com.starpilot.starview

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

/**
 * Galaxy's settings layout since StarPilot's Dec 22 update (upstream `e67f103847` "Galaxy: Reorganize settings, navigation
 * and Home shortcuts, and unify the design"), on the tablet's own settings pages. Galaxy's `setting-groups.js` arranges a
 * page's rows; its `galaxy-setting-row.js` draws each. StarView draws the same rows natively (GalaxySettingsView), so
 * after a page is drawn this lays them out the way Galaxy does:
 *
 * - cards: on the pages Galaxy groups (CARDS: display, slc, profiles, sounds, lane_change, curve, power), the rows go into
 *   titled cards with an icon and an optional line under the title, in Galaxy's order; a "terse" card says its rows'
 *   purpose once (their own descriptions are left out); a collapsible card folds, the first one open, one open at a time,
 *   with "N on" when it holds switches that are on. A setting Galaxy's table doesn't know yet stays with the row before it.
 *   Rows inside a card lose their own background and icon (the card has them) and are split by thin lines.
 * - folded headings: on the other pages a heading row Galaxy marks `collapsed` folds the rows under it the same way.
 * - nested settings (CHILDREN): a setting that belongs to a switch sits indented under it and is hidden while that switch
 *   says it doesn't apply - unless it needs a repair, or works while its switch is blocked (it may be what unblocks it).
 * - the row: "Reset" (with its arrow) where StarView said "Default"; a slider's two ends under it, left and right, instead
 *   of "min to max · step"; Galaxy's sliders icon (AdvIcon; the "Adv" tag until Dec 23) beside settings Galaxy marks
 *   advanced; our star (OursStar, 3.0.3) beside the settings that are ours or that we changed; Galaxy's long
 *   explanations (BRIEF) start as their first sentence with "More".
 *
 * Hooked from GalaxySettingsView.hybGuide (ours, called by the hybrid patch in draw right after backBar): [begin] notes
 * where the page's own views start and posts [arrange], which runs once draw has added everything. Rows are found by
 * their label (the label's TextView; a heading's upper-case header). Anything else on the page - the visual headers
 * (GalaxyVisuals), notes, the sound packs, the root's links - stays where it was. Any failure leaves the page as drawn.
 */
object GalaxyCards {
  private const val TAG = "StarView/Cards"

  class Card(val key: String, val title: String, val icon: String, val ids: List<String>, val desc: String = "",
             val collapsed: Boolean = false, val terse: Boolean = false)

  /** a row's place under a switch: [parent]'s value [hideWhen] makes [ids] irrelevant */
  class Rule(val parent: String, val hideWhen: String, val ids: List<String>)

  private fun card(key: String, title: String, icon: String, ids: List<String>, desc: String = "", collapsed: Boolean = false,
                   terse: Boolean = false) = Card("group:$key", title, icon, ids, desc, collapsed, terse)

  /** setting-groups.js CARDS (Dec 30), as it is; the icons are StarView's own glyphs nearest Galaxy's */
  val CARDS: Map<String, List<Card>> = mapOf(
    "display" to listOf(
      card("brightness", "Brightness & Timeouts", "brightness", listOf("StarPilotDisplayPreferencesEnabled", "ScreenBrightness",
        "ScreenBrightnessOnroad", "ScreenTimeout", "ScreenTimeoutOnroad")),
      card("sleep", "Screen Sleep", "screenoff", listOf("TurnOffCommaScreen", "OnroadScreenOffMinutes", "KeepScreenOnGpuLoading")),
      card("driving", "Driving Screen & Indicators", "eye", listOf("CameraView", "DriverCamera", "HideLeadMarker", "LeadInfo",
        "ShowBrakeStatus", "WheelBrakeLights", "RetainCameraSaturation", "DeveloperSidebar", "StockConfidenceBallWidget", "HidePersonalityAlerts",
        "DisablePostDriveStats")),
      card("border", "Border & Motion", "border", listOf("BlindSpotMetrics", "SignalMetrics", "DisableBorderAnimations", "ReduceBorderAnimations"),
        desc = "Colored border signals and how much they animate.", collapsed = true)),
    "slc" to listOf(
      card("signs", "Speed Limit Signs", "sign", listOf("ShowSpeedLimits")),
      card("control", "Speed Limit Control", "slc", listOf("SpeedLimitController", "SLCOnEngage")),
      card("prompts", "Limits & Prompts", "bell", listOf("SLCConfirmation", "SLCOverrideMode", "SLCWheelOverride",
        "SLCAdvanceHigherSeconds", "SLCAdvanceLowerSeconds")),
      card("sources", "Sources", "layers", listOf("SLCPriority1", "SLCPriority2", "SLCPriority3", "SLCVisionMinimumMPH")),
      card("offsets", "Offsets", "slider", listOf("slc:offset:*", "slc_reset"),
        desc = "Drive this much above or below the accepted limit in each speed range.", terse = true)),
    "profiles" to listOf(
      card("stopping", "Stopping", "stop", listOf("ForceStops", "AutoResumeStopSigns", "ForceStopDistanceOffset", "conditional:cem:stop_lights",
        "conditional:cem:model_stop_s", "profile:stopped_gap")),
      card("feel", "Driving Feel", "gauge2", listOf("LeadApproachBuffer", "FasterLeadTakeoff", "ConvergeToSetSpeed", "CoastDownhills",
        "DownhillSpeedSurplus", "LowSpeedCruiseOnSet", "DisengageOnAccelerator")),
      card("presets", "Global Presets", "plots", listOf("profile:global_acceleration", "profile:global_braking")),
      card("planner", "Planner Overrides", "planner", listOf("UseStarPilotLongitudinalPlanner", "CustomPersonalities",
        "long_repair:*", "reset_profiles"))),
    "sounds" to listOf(
      card("volumes", "Alert Volumes", "speaker", listOf("WarningImmediateVolume", "WarningSoftVolume", "RefuseVolume",
        "PromptDistractedVolume", "PromptVolume", "AolEngageVolume", "AccEngageVolume"),
        desc = "Auto starts from a 50% baseline and follows cabin noise."),
      card("alerts", "Optional Alerts", "bell", listOf("GreenLightAlert", "LeadDepartingAlert", "LoudBlindspotAlert",
        "LoudBlindspotAlertWhenDisengaged", "LoudBlindspotAlertMuteAtStandstill")),
      card("pack", "Sound Pack", "pack", listOf("SoundPack"))),
    "lane_change" to listOf(
      card("general", "General", "lanechange", listOf("lane_change:enabled", "lane_change:one", "lane_change:speed",
        "lane_change:pace", "lane_change:automatic_turn_initiation", "lane_change:reset")),
      card("auto", "Automatic Lane Changes", "lane", listOf("lane_change:auto", "lane_change:require_cruise", "lane_change:delay",
        "lane_change:width")),
      card("gap", "Gap Closing", "gap", listOf("lane_change:close_gap", "lane_change:close_gap_seconds"))),
    "curve" to listOf(
      card("curve", "Curve Speed Control", "curve", listOf("CurveSpeedController", "CurveSpeedControllerNoLead", "ShowCSCStatus",
        "GentleCurveSlowdown")),
      card("learned", "Learned Calibration", "history", listOf("curve_reset"),
        desc = "What StarPilot has learned about how you take curves.", collapsed = true)),
    "power" to listOf(
      card("parked", "Parked Power", "battery", listOf("power:*")),
      card("cooling", "Cooling", "chip", listOf("AggressiveCoolingEnabled"))),
  )

  /** setting-groups.js CHILDREN (Dec 22), as it is */
  val CHILDREN: Map<String, List<Rule>> = mapOf(
    "display" to listOf(
      Rule("StarPilotDisplayPreferencesEnabled", "Off", listOf("ScreenBrightness", "ScreenBrightnessOnroad", "ScreenTimeout", "ScreenTimeoutOnroad")),
      Rule("TurnOffCommaScreen", "Off", listOf("OnroadScreenOffMinutes")),
      Rule("HideLeadMarker", "Off", listOf("LeadInfo")),
      Rule("DisableBorderAnimations", "On", listOf("ReduceBorderAnimations"))),
    "slc" to listOf(Rule("SpeedLimitController", "Off", listOf("SLCOnEngage", "SLCConfirmation", "SLCOverrideMode", "SLCWheelOverride",
      "SLCAdvanceHigherSeconds", "SLCAdvanceLowerSeconds", "slc:offset:*", "slc_reset"))),
    "profiles" to listOf(Rule("ForceStops", "Off", listOf("AutoResumeStopSigns", "ForceStopDistanceOffset")), Rule("CoastDownhills", "Off", listOf("DownhillSpeedSurplus"))),
    "sounds" to listOf(Rule("LoudBlindspotAlertWhenDisengaged", "Off", listOf("LoudBlindspotAlertMuteAtStandstill"))),
    "lane_change" to listOf(
      Rule("lane_change:auto", "Off", listOf("lane_change:require_cruise", "lane_change:delay", "lane_change:width")),
      Rule("lane_change:close_gap", "Off", listOf("lane_change:close_gap_seconds"))),
    "curve" to listOf(Rule("CurveSpeedController", "Off", listOf("CurveSpeedControllerNoLead", "ShowCSCStatus"))),
    "power" to listOf(Rule("power:enabled", "Stock", listOf("power:hours", "power:volts"))),
    "sentry" to listOf(Rule("sentry:enabled", "Off", listOf("sentry:sensitivity", "sentry:warning"))),
    "starport_options" to listOf(Rule("StarPortAllowHevc", "Off", listOf("StarPortTallHevc"))),
  )

  /** setting-groups.js BRIEF: long explanations that open from their first sentence */
  val BRIEF = setOf("SLCOnEngage", "SLCConfirmation", "lane_change:require_cruise", "power:enabled")

  /** the GalaxyVisuals pages: their visual header may hold rows of its own (see [arrange]) */
  private val VISUAL_PAGES = setOf("aggressive", "curve", "lane", "relaxed", "slc", "sounds", "standard", "traffic", "wheel")

  /** one row of the page's answer, as Galaxy's setting-groups.js reads it */
  class Row(val index: Int, val id: String, val key: String, val label: String, val value: String, val available: Boolean, val repair: String,
            val confirm: Boolean, val heading: Boolean, val collapsed: Boolean, val advanced: Boolean,
            val ours: OursStar.Mark? = null)

  fun rowsOf(data: JSONObject?): List<Row> {
    val a = data?.optJSONArray("rows") ?: return emptyList()
    return (0 until a.length()).mapNotNull { i ->
      val o = a.optJSONObject(i) ?: return@mapNotNull null
      val levels = o.optJSONArray("levels")
      // settings-levels.js settingLevel
      val advanced = if (levels != null && levels.length() > 0) (0 until levels.length()).none { levels.optString(it) == "simple" }
                     else o.optString("level") == "advanced"
      Row(i, o.optString("id"), o.optString("key"), o.optString("label"), o.optString("value"), o.optBoolean("available", true),
          o.optString("repairValue"), o.optBoolean("confirm"), o.optBoolean("heading") || o.optString("key").startsWith("heading:"),
          o.optBoolean("collapsed"), advanced, OursStar.of(o))
    }
  }

  fun matches(ids: List<String>, id: String) = ids.any { it == id || (it.endsWith("*") && id.startsWith(it.dropLast(1))) }

  /** setting-groups.js anchorId: an unnamed row belongs with the next named row, or the previous one at the end */
  fun anchorId(rows: List<Row>, index: Int): String {
    rows.getOrNull(index)?.id?.takeIf { it.isNotEmpty() }?.let { return it }
    return rows.drop(index).firstOrNull { it.id.isNotEmpty() }?.id ?: rows.take(index).lastOrNull { it.id.isNotEmpty() }?.id ?: ""
  }

  /** setting-groups.js settingParent: the row's switch and whether the row is hidden under it, or null */
  fun parentOf(page: String, rows: List<Row>, index: Int): Pair<Row, Boolean>? {
    val id = anchorId(rows, index)
    if (id.isEmpty()) return null
    val rule = CHILDREN[page]?.firstOrNull { matches(it.ids, id) } ?: return null
    val parent = rows.firstOrNull { it.id == rule.parent } ?: return null
    val row = rows[index]
    val needed = row.repair.isNotEmpty() || (row.available && !parent.available)
    return parent to (parent.value == rule.hideWhen && !needed)
  }

  /** setting-groups.js groupSettings: each card's row indexes in Galaxy's order ([shown]: the rows drawn), or null */
  fun group(page: String, rows: List<Row>, shown: List<Int>): List<Pair<Card, List<Int>>>? {
    val layout = CARDS[page] ?: return null
    if (rows.any { it.heading }) return null
    val place = IntArray(rows.size) { i -> val id = anchorId(rows, i); layout.indexOfFirst { matches(it.ids, id) } }
    for (i in place.indices) if (place[i] < 0) place[i] = if (i > 0) place[i - 1] else 0   // unknown: beside the row before
    val cards = layout.map { mutableListOf<Int>() }
    for (i in shown) if (i in place.indices) cards[place[i]].add(i)
    return layout.indices.mapNotNull { c ->
      val ids = layout[c].ids
      var last = 0
      val ranks = cards[c].associateWith { i ->
        val at = ids.indexOfFirst { matches(listOf(it), anchorId(rows, i)) }
        if (at >= 0) last = at
        last
      }
      val sorted = cards[c].sortedWith(compareBy({ ranks[it] }, { it }))
      if (sorted.isEmpty()) null else layout[c] to sorted
    }
  }

  /** a terse card's rows that say nothing of their own (setting-groups.js groupSettings' `quiet`) */
  fun quiet(card: Card, row: Row) = card.terse && row.id.isNotEmpty() && row.available && row.repair.isEmpty() && !row.confirm

  fun brief(row: Row) = row.id in BRIEF && row.available

  /** the description split as galaxy-setting-row.js briefReason does: up to the first ". ", and the rest */
  fun split(reason: String): Pair<String, String>? {
    val end = reason.indexOf(". ")
    return if (end < 0) null else reason.substring(0, end + 1) to reason.substring(end + 2)
  }

  /** a slider's two ends as galaxy-setting-row.js endpoint() writes them ("%" without a space) */
  fun ends(r: GalaxyRow): Pair<String, String>? {
    val b = r.bounds() ?: return null
    fun end(v: Double): String {
      val u = if (r.laneStrength) "" else r.unit
      val n = GalaxyRowCalls.fmt(v)
      return if (u.isEmpty()) n else if (u == "%") "$n%" else "$n $u"
    }
    return end(b.min) to (if (b.auto) "Auto" else end(b.max))
  }

  // ------------------------------------------------------------------------------------------------- the views

  /** which collapsible cards are open, per page (null: Galaxy's default - the first one) */
  private val openCards = HashMap<String, Set<String>>()
  private var generation = 0
  private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

  /** GalaxySettingsView.hybGuide: the page's own views start after what's in [col] now; [arrange] once draw is done */
  @JvmStatic
  fun begin(view: GalaxySettingsView, col: LinearLayout, page: String?, data: JSONObject?) {
    val gen = ++generation
    if (page == null || data == null || page == "hub" || page == "vasm") return
    val start = col.childCount
    main.post {                                   // after draw returns (not col.post: that waits for a window)
      if (gen != generation) return@post
      try {
        arrange(view, col, page, data, start)
      } catch (e: Throwable) {
        Log.w(TAG, "page $page left as drawn: $e")
      }
    }
  }

  private class Entry(val row: GalaxyRow, val views: MutableList<View> = mutableListOf())

  private fun textViews(v: View, out: MutableList<TextView> = mutableListOf()): MutableList<TextView> {
    if (v is TextView) out.add(v)
    if (v is ViewGroup) for (i in 0 until v.childCount) textViews(v.getChildAt(i), out)
    return out
  }

  private fun holds(v: View, r: GalaxyRow): Boolean {
    val label = r.label
    if (label.isBlank()) return false
    return textViews(v).any { val t = it.text?.toString() ?: ""; t == label || (r.heading && t == label.uppercase()) }
  }

  fun arrange(view: GalaxySettingsView, col: LinearLayout, page: String, data: JSONObject, start: Int) {
    val ctx = col.context
    val density = ctx.resources.displayMetrics.density
    fun dp(v: Int) = (v * density + 0.5f).toInt()
    val rows = rowsOf(data)
    val gx = GalaxyRowCalls.parse(data)
    var drawn: List<GalaxyRow> = GalaxyRowCalls.visible(page, gx).filter { r: GalaxyRow -> r.label != "Saved spot-monitor settings" }
    if (page in VISUAL_PAGES) {
      // rows the visual header draws itself are not rows of their own here (the same call draw makes, into nothing)
      val ui = CarUi(ctx, false)
      val own: Set<Int> = GalaxyVisuals.INSTANCE.header(ctx, ui, page, drawn, LinearLayout(ctx),
        { _: GalaxyRow, _: String -> Unit }, { _: GalaxyRow -> Unit })
      drawn = drawn.filter { r: GalaxyRow -> r.index !in own }
    }

    // the page's views, each with the row it belongs to (a links strip with the row before it)
    val children = (start until col.childCount).map { col.getChildAt(it) }
    val entries = mutableListOf<Entry>()
    val before = mutableListOf<View>()
    val after = mutableListOf<View>()
    var next = 0
    for (v in children) {
      if (after.isNotEmpty()) { after.add(v); continue }
      if (v.tag == GalaxyMirror.LINKS_TAG && entries.isNotEmpty()) { entries.last().views.add(v); continue }
      // the page's own title, not a row, when its first setting has the same name (Parked Power; until 3.0.3 it was taken
      // for that setting and the page stayed without its cards)
      if (entries.isEmpty() && v is TextView && v.text?.toString() == data.optString("title")) { before.add(v); continue }
      val k = (next until drawn.size).firstOrNull { holds(v, drawn[it]) }
      if (k == null) { if (entries.isEmpty()) before.add(v) else after.add(v); continue }
      entries.add(Entry(drawn[k], mutableListOf(v)))
      next = k + 1
    }
    if (entries.isEmpty()) return
    val byIndex = entries.associateBy { it.row.index }

    // the row itself
    for (e in entries) {
      val r = e.row
      val row = rows.getOrNull(r.index)
      for (v in e.views) restyle(v, r, row, dp(1).toFloat())
    }

    // nested settings: hidden while their switch says they don't apply; indented under it when it is in the same card
    // (Galaxy's nested(card, entry)) - a card from the table, or on other pages the stretch under the same heading
    val groups = group(page, rows, entries.map { it.row.index })
    val cardOf = HashMap<Int, Int>()
    if (groups != null) groups.forEachIndexed { c, (_, idx) -> idx.forEach { cardOf[it] = c } }
    else { var h = 0; rows.forEach { r -> if (r.heading) h++; cardOf[r.index] = h } }
    for (e in entries) {
      val (parent, hidden) = parentOf(page, rows, e.row.index) ?: continue
      if (byIndex[parent.index] == null || cardOf[parent.index] != cardOf[e.row.index]) {
        if (hidden) e.views.forEach { it.visibility = View.GONE }
        continue
      }
      val nest = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; tag = NEST_TAG }
      val line = View(ctx).apply { setBackgroundColor(CarUi.Companion.getPAGE_DIV()) }
      nest.addView(line, LinearLayout.LayoutParams(dp(3), ViewGroup.LayoutParams.MATCH_PARENT).apply { leftMargin = dp(30); rightMargin = dp(4) })
      val inner = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
      nest.addView(inner, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
      val at = col.indexOfChild(e.views.first())
      for (v in e.views) { col.removeView(v); inner.addView(v, matchWrap(v)) }
      col.addView(nest, at, CarUi(ctx, false).lp(0, 8))
      e.views.clear(); e.views.add(nest)
      if (hidden) nest.visibility = View.GONE
    }

    if (groups != null) cards(col, page, groups, rows, byIndex, ::dp)
    else foldHeadings(page, rows, entries)
  }

  private fun matchWrap(v: View) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
    bottomMargin = (v.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
  }

  /** Reset for Default, the slider's two ends, the advanced icon, the brief explanation (galaxy-setting-row.js, Dec 22 / 23) */
  private fun restyle(v: View, r: GalaxyRow, row: Row?, px: Float) {
    fun dp(x: Int) = (x * px + 0.5f).toInt()
    val texts = textViews(v)
    for (t in texts) if (t.text?.toString() == "Default" && t.hasOnClickListeners()) {
      // galaxy-setting-row.js: a small text button "↺ Reset" (gx-btn--text gx-btn--sm) for the old "Default"
      t.text = "↺ Reset"
      t.minWidth = 0; t.minimumWidth = 0; t.minHeight = 0; t.minimumHeight = 0
      t.textSize = 15f
      t.setTextColor(CarUi.Companion.getPAGE_EDGE())
      t.background = null
      t.setPadding(dp(10), dp(8), dp(10), dp(8))
    }
    if (r.control == GalaxyRow.Control.SLIDER && !r.laneStrength && r.unit == "%") {
      // Galaxy writes "60%" (no space) since Dec 22; the value's own text stays GalaxyRow.withUnit's, only shown so
      for (t in texts) if ((t.text?.toString() ?: "").endsWith(" %")) t.transformationMethod = NoSpacePercent
    }
    if (r.control == GalaxyRow.Control.SLIDER) {
      val range = texts.firstOrNull { (it.text?.toString() ?: "").contains(" · step ") }
      val e = ends(r)
      val parent = range?.parent as? ViewGroup
      if (range != null && e != null && parent != null) {
        val at = parent.indexOfChild(range)
        val pair = LinearLayout(v.context).apply {
          orientation = LinearLayout.HORIZONTAL
          setPadding(dp(2), dp(2), dp(2), 0)
        }
        fun end(s: String, g: Int) = TextView(v.context).apply {
          text = s; textSize = 13f; setTextColor(CarUi.Companion.getDIM()); gravity = g
        }
        pair.addView(end(e.first, Gravity.START), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        pair.addView(end(e.second, Gravity.END), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        parent.removeView(range)
        parent.addView(pair, at)
      }
    }
    if (row == null) return
    val marks = mutableListOf<Pair<View, LinearLayout.LayoutParams>>()
    // our star (OursStar, 3.0.3), then Galaxy's sliders icon since Dec 23 (was the "Adv" text; AdvIcon), in Galaxy's order
    row.ours?.let {
      marks += OursStar.view(v.context, it, r.label, dp(22), dp(9)) to
        LinearLayout.LayoutParams(dp(40), dp(40)).apply { leftMargin = dp(1); rightMargin = dp(-9); topMargin = dp(-9); bottomMargin = dp(-9) }
    }
    if (row.advanced) marks += ImageView(v.context).apply {
      setImageDrawable(AdvIcon(dp(22)))
      contentDescription = "Advanced control"
    } to LinearLayout.LayoutParams(dp(22), dp(22)).apply { leftMargin = dp(10) }
    if (marks.isNotEmpty()) {
      val label = texts.firstOrNull { it.text?.toString() == r.label }
      val holder = label?.parent as? LinearLayout
      if (label != null && holder != null) {
        if (holder.orientation == LinearLayout.HORIZONTAL) {
          marks.forEachIndexed { i, (m, lp) -> holder.addView(m, holder.indexOfChild(label) + 1 + i, lp) }
        } else {
          val at = holder.indexOfChild(label)
          holder.removeView(label)
          val line = LinearLayout(v.context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
          line.addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
          for ((m, lp) in marks) line.addView(m, lp)
          holder.addView(line, at)
        }
      }
    }
    if (brief(row)) {
      val reason = r.shownReason.replace("https://firestar.link/discord", "the StarPilot Discord")
      val parts = split(reason)
      val desc = texts.firstOrNull { it.text?.toString() == reason }
      if (parts != null && desc != null) {
        val short = parts.first + "  More ›"
        val long = reason + "  Less ‹"
        desc.text = short
        desc.setOnClickListener { desc.text = if (desc.text.toString() == short) long else short }
      }
    }
  }

  private const val NEST_TAG = "galaxy-nest"

  /** shows "60 %" as "60%" (the TextView's text is left as it is, so the slider's own updates keep working) */
  private object NoSpacePercent : android.text.method.TransformationMethod {
    override fun getTransformation(source: CharSequence?, view: View?): CharSequence =
      source?.toString()?.replace(" %", "%") ?: ""
    override fun onFocusChanged(view: View?, sourceText: CharSequence?, focused: Boolean, direction: Int,
                                previouslyFocusedRect: android.graphics.Rect?) {}
  }

  /** a row inside a card: no background of its own, no icon chip (the card has them); a nested row's own row too */
  private fun inCard(v: View, px: Float) {
    if (v.tag == NEST_TAG) {
      val inner = (v as ViewGroup).getChildAt(1) as ViewGroup
      for (i in 0 until inner.childCount) inCard(inner.getChildAt(i), px)
      return
    }
    v.background = null
    val chip = (46 * px + 0.5f).toInt()
    fun strip(g: View) {
      if (g !is ViewGroup) return
      val first = g.getChildAt(0)
      val lp = first?.layoutParams
      if (g is LinearLayout && g.orientation == LinearLayout.HORIZONTAL && lp != null && lp.width == chip && lp.height == chip) {
        first.visibility = View.GONE
        return
      }
      for (i in 0 until g.childCount) strip(g.getChildAt(i))
    }
    strip(v)
  }

  private fun cards(col: LinearLayout, page: String, groups: List<Pair<Card, List<Int>>>, rows: List<Row>,
                    byIndex: Map<Int, Entry>, dp: (Int) -> Int) {
    val ctx = col.context
    val px = ctx.resources.displayMetrics.density
    val firstView = groups.flatMap { it.second }.mapNotNull { byIndex[it]?.views?.firstOrNull() }.minByOrNull { col.indexOfChild(it) } ?: return
    var at = col.indexOfChild(firstView)
    // Galaxy's default: the first collapsible card with a row to show is open
    val firstFold = groups.firstOrNull { (c, idx) -> c.collapsed && idx.any { byIndex[it]?.views?.any { v -> v.visibility != View.GONE } == true } }?.first?.key
    val bodies = mutableListOf<Triple<Card, View, TextView?>>()
    fun isOpen(c: Card) = !c.collapsed || (openCards[page]?.contains(c.key) ?: (c.key == firstFold))
    for ((c, idx) in groups) {
      val box = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { setColor(CarUi.Companion.getCARD()); cornerRadius = dp(14).toFloat() }
        setPadding(0, 0, 0, dp(4))
      }
      val head = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), dp(16), dp(18), dp(8))
      }
      val icon = ImageView(ctx).apply { setImageDrawable(SvIcon.INSTANCE.drawable(if (SvIcon.INSTANCE.has(c.icon)) c.icon else "layers", CarUi.Companion.getACCENT(), dp(26))) }
      head.addView(icon, LinearLayout.LayoutParams(dp(26), dp(26)).apply { rightMargin = dp(14) })
      val words = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
      words.addView(TextView(ctx).apply {
        text = c.title; textSize = 19f; setTypeface(typeface, Typeface.BOLD); setTextColor(CarUi.Companion.getACCENT())
      })
      if (c.desc.isNotEmpty()) words.addView(TextView(ctx).apply { text = c.desc; textSize = 14f; setTextColor(CarUi.Companion.getDIM()) })
      head.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
      var chevron: TextView? = null
      if (c.collapsed) {
        val on = idx.count { i -> rows.getOrNull(i)?.value == "On" && byIndex[i]?.views?.any { it.visibility != View.GONE } == true }
        if (on > 0) head.addView(TextView(ctx).apply {
          text = "$on on"; textSize = 13f; setTextColor(CarUi.Companion.getACCENT()); setPadding(dp(10), dp(3), dp(10), dp(3))
          background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setStroke(dp(1), CarUi.Companion.getACCENT()) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(12) })
        chevron = TextView(ctx).apply { textSize = 22f; setTextColor(CarUi.Companion.getDIM()) }
        head.addView(chevron)
      }
      box.addView(head)
      val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
      var any = false
      for (i in idx) {
        val e = byIndex[i] ?: continue
        for (v in e.views) {
          if (any) body.addView(View(ctx).apply { setBackgroundColor(CarUi.Companion.getTAB_SEP()) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { leftMargin = dp(20); rightMargin = dp(18) })
          col.removeView(v)
          val row = rows.getOrNull(i)
          if (row != null && quiet(c, row)) quietDesc(v, e.row)
          inCard(v, px)
          body.addView(v, matchWrap(v).apply { bottomMargin = 0 })
          any = true
        }
      }
      // a nested row's divider goes with it when it's hidden: the line just before a hidden row hides too
      for (j in 1 until body.childCount) {
        val v = body.getChildAt(j)
        if (v.visibility == View.GONE) body.getChildAt(j - 1).takeIf { it.layoutParams.height == 1 }?.visibility = View.GONE
      }
      box.addView(body)
      if (!any) continue
      val visibleRows = (0 until body.childCount).any { body.getChildAt(it).let { v -> v.layoutParams.height != 1 && v.visibility != View.GONE } }
      if (!visibleRows) box.visibility = View.GONE
      col.addView(box, at++, CarUi(ctx, false).lp(0, 3).apply { bottomMargin = dp(14) })
      bodies.add(Triple(c, body, chevron))
    }
    fun paint() {
      for ((c, body, chev) in bodies) {
        val open = isOpen(c)
        body.visibility = if (open) View.VISIBLE else View.GONE
        chev?.text = if (open) "⌃" else "⌄"
      }
    }
    for ((c, _, chev) in bodies) if (c.collapsed) {
      val head = (chev?.parent as? View) ?: continue
      head.isClickable = true
      head.setOnClickListener {
        openCards[page] = if (isOpen(c)) emptySet() else setOf(c.key)
        paint()
      }
    }
    paint()
  }

  /** a terse card's row: its own description goes (the card says it once) */
  private fun quietDesc(v: View, r: GalaxyRow) {
    val reason = r.shownReason.replace("https://firestar.link/discord", "the StarPilot Discord")
    if (reason.isBlank()) return
    textViews(v).firstOrNull { it.text?.toString() == reason }?.visibility = View.GONE
  }

  /** the pages Galaxy cards by their headings: a heading marked `collapsed` folds the rows under it */
  private fun foldHeadings(page: String, rows: List<Row>, entries: List<Entry>) {
    val folds = mutableListOf<Pair<Row, Pair<TextView, List<View>>>>()
    var i = 0
    while (i < entries.size) {
      val e = entries[i]
      val row = rows.getOrNull(e.row.index)
      if (row == null || !row.heading || !row.collapsed) { i++; continue }
      val head = textViews(e.views.first()).firstOrNull()
      if (head == null) { i++; continue }
      val under = mutableListOf<View>()
      var j = i + 1
      while (j < entries.size && rows.getOrNull(entries[j].row.index)?.heading != true) { under.addAll(entries[j].views); j++ }
      folds.add(row to (head to under))
      i = j
    }
    if (folds.isEmpty()) return
    fun key(r: Row) = r.id.ifEmpty { r.key }.ifEmpty { r.label }   // Galaxy's card key: row.id || row.key
    val firstFold = folds.firstOrNull { (_, p) -> p.second.any { it.visibility != View.GONE } }?.first?.let { key(it) }
    val hidden = HashMap<View, Boolean>()
    for ((_, p) in folds) for (v in p.second) hidden[v] = v.visibility == View.GONE   // hidden by its switch: stays hidden
    fun isOpen(r: Row) = openCards[page]?.contains(key(r)) ?: (key(r) == firstFold)
    fun paint() {
      for ((r, p) in folds) {
        val open = isOpen(r)
        p.first.text = r.label.uppercase() + if (open) "   ⌃" else "   ⌄"
        for (v in p.second) v.visibility = if (open && hidden[v] != true) View.VISIBLE else View.GONE
      }
    }
    for ((r, p) in folds) {
      p.first.isClickable = true
      p.first.setOnClickListener {
        openCards[page] = if (isOpen(r)) emptySet() else setOf(key(r))
        paint()
      }
    }
    paint()
  }
}
