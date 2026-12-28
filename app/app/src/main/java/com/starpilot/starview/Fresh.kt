package com.starpilot.starview

import android.graphics.Canvas
import android.graphics.ComposePathEffect
import android.graphics.CornerPathEffect
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathEffect
import android.graphics.RectF

/**
 * 3.1.1: draws a shape that is different in every frame (the Scene's road, its lines, the see-through map's streets).
 *
 * Android's renderer (Skia) keeps the picture of every path it draws, in case the same path comes again. The road's
 * shape is new in every frame, so each frame left some ten pictures behind, up to the whole screen's size, that were
 * never used again: up to 780 MB of them on this tablet, thrown away and made anew all the time, and the graphics
 * driver's own memory for them only grew - 3.4 GB in 16 minutes, then StarView crashed (Dec 23 and Dec 28: "Scudo
 * ERROR: internal map failure", in libGLES_mali under the RenderThread).
 *
 * A path drawn with a path effect is never kept: its picture's memory is used again by the next one. [none] is such an
 * effect that changes nothing to be seen (corners rounded by 0.01 px). Measured with Skia's own GPU renderer
 * (docs/tools/skia_memory): a Scene frame left 1.4 MB behind, now nothing.
 *
 * Only for shapes that change: an icon that stays the same is better kept.
 */
object Fresh {
  private val none: PathEffect = CornerPathEffect(0.01f)
  private val bar = Path()
  private val box = RectF()
  /** tests only: draws as before, to compare the two pictures */
  internal var asBefore = false

  @JvmStatic
  fun path(c: Canvas, path: Path, p: Paint) {
    if (p.pathEffect != null || asBefore) { c.drawPath(path, p); return }         // has one already (rounded corners, [dash])
    if (path.fillType != Path.FillType.WINDING && p.style == Paint.Style.FILL && p.maskFilter == null) {
      // an effect loses the "holes" rule; a clip keeps it, and a clip's picture isn't kept either
      path.computeBounds(box, true)
      box.inset(-1f, -1f)
      val s = c.save()
      c.clipPath(path)
      c.drawRect(box, p)
      c.restoreToCount(s)
      return
    }
    p.pathEffect = none
    try { c.drawPath(path, p) } finally { p.pathEffect = null }
  }

  /** a bar whose length changes, for one with a blurred glow (its blur is a picture of its own) */
  fun roundRect(c: Canvas, r: RectF, rx: Float, ry: Float, p: Paint) {
    bar.rewind()
    bar.addRoundRect(r, rx, ry, Path.Direction.CW)
    path(c, bar, p)
  }

  /** a dashed line that is never kept (a plain DashPathEffect is) */
  fun dash(intervals: FloatArray, phase: Float): PathEffect = ComposePathEffect(DashPathEffect(intervals, phase), none)
}
