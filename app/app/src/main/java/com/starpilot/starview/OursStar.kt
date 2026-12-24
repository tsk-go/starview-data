package com.starpilot.starview

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import org.json.JSONObject

/**
 * The star beside a Galaxy setting that is ours (3.0.3; the owner, Dec 24: "something that should mark which is our own
 * switches and not upstream's", "the same way when advanced is turned on it shows a tiny logo on each one"): StarView's
 * own logo, solid for a switch we added, hollow for StarPilot's own that our code changes. Galaxy's page draws the same
 * (galaxy/web/js/starview-ours.js). The comma says which (starview/ours.py, the row's `ours` {kind, note}); an older
 * comma sends nothing and no star shows. A tap says what is different.
 */
class OursStar(private val sizePx: Int, private val hollow: Boolean) : Drawable() {
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR; strokeJoin = Paint.Join.ROUND }
  private val path = Path()

  override fun getIntrinsicWidth() = sizePx
  override fun getIntrinsicHeight() = sizePx

  override fun draw(canvas: Canvas) {
    val s = bounds.width() / 72f               // the logo's points, seen through 18..90 as in Galaxy
    path.reset()
    POINTS.forEachIndexed { i, (x, y) ->
      val px = bounds.left + (x - 18) * s
      val py = bounds.top + (y - 18) * s
      if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()
    paint.style = if (hollow) Paint.Style.STROKE else Paint.Style.FILL_AND_STROKE
    paint.strokeWidth = (if (hollow) 7f else 3f) * s
    canvas.drawPath(path, paint)
  }

  override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
  override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
  @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT

  /** what a row says about itself: [added] ours, else StarPilot's own that we changed; [note] how */
  data class Mark(val added: Boolean, val note: String) {
    val title get() = if (added) "Added by us" else "Changed by us"
  }

  companion object {
    val COLOR = Color.parseColor("#6fe3a1")
    /** res/drawable/ic_launcher_fg.xml */
    private val POINTS = listOf(54f to 22f, 62f to 44f, 86f to 46f, 67f to 61f, 73f to 84f, 54f to 72f, 35f to 84f, 41f to 61f,
                                22f to 46f, 46f to 44f)

    fun of(row: JSONObject): Mark? {
      val o = row.optJSONObject("ours") ?: return null
      return when (o.optString("kind")) {
        "added" -> Mark(true, o.optString("note"))
        "changed" -> Mark(false, o.optString("note"))
        else -> null                              // a kind this app doesn't know yet
      }
    }

    /** the star as a view, [size] pixels with [pad] around it to tap */
    fun view(ctx: Context, mark: Mark, label: String, size: Int, pad: Int) = ImageView(ctx).apply {
      setImageDrawable(OursStar(size, !mark.added))
      setPadding(pad, pad, pad, pad)
      contentDescription = "$label: ${mark.title}"
      setOnClickListener { show(it, mark, label) }
    }

    private fun show(v: View, mark: Mark, label: String) {
      AlertDialog.Builder(v.context).setTitle(label).setMessage("${mark.title}. ${mark.note}").setPositiveButton("OK", null).show()
    }
  }
}
