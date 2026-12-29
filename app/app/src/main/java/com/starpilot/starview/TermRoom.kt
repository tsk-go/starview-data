package com.starpilot.starview

import android.content.Context
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.max

/**
 * 3.2.1: the terminal gets the whole screen on a phone.
 *
 * Settings has a bar on top and a list of pages on the left; on a phone they left the terminal about half the screen.
 * Opened on a phone the terminal hides both, and a small arrow in its top left corner (beside the shell tabs, term.html
 * leaves the room for it) brings them back and hides them again. Back works as always. A tablet is never touched.
 */
object TermRoom {
  private const val TAG = "StarView/TermRoom"
  /** the arrow's size in the terminal page's own px (the screen's real density, not PhoneMode's); term.html: body.phone #tabs */
  const val ARROW_W = 40f
  const val ARROW_H = 32f

  /** SettingsActivity.open, right after the terminal went into [holder] (the frame beside the list of pages) */
  @JvmStatic
  fun opened(holder: FrameLayout) {
    try {
      if (!PhoneMode.isPhone) return
      val body = holder.parent as? LinearLayout ?: return
      val col = body.parent as? LinearLayout ?: return
      if (col.childCount < 2 || body.childCount < 2) return
      Room(holder, body, col).start()
    } catch (e: Exception) {
      Log.w(TAG, "opened", e)
    }
  }

  private class Room(val holder: FrameLayout, val body: LinearLayout, val col: LinearLayout) {
    val header: View = col.getChildAt(0)
    val rail: View = body.getChildAt(0)
    val colPad = intArrayOf(col.paddingLeft, col.paddingTop, col.paddingRight, col.paddingBottom)
    val holderPad = intArrayOf(holder.paddingLeft, holder.paddingTop, holder.paddingRight, holder.paddingBottom)
    val arrow = Arrow(holder.context)
    var full = true
    var side = intArrayOf(0, 0, 0)   // left, right, bottom: the camera hole and a button bar, nothing under them

    fun start() {
      val d = Resources.getSystem().displayMetrics.density
      holder.addView(arrow, FrameLayout.LayoutParams((ARROW_W * d).toInt(), (ARROW_H * d).toInt(), Gravity.TOP or Gravity.START))
      arrow.setOnClickListener { full = !full; apply() }
      ViewCompat.setOnApplyWindowInsetsListener(col) { _, insets -> read(insets); apply(); insets }
      // another page went into the frame: the bar and the list belong to it again
      arrow.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {}
        override fun onViewDetachedFromWindow(v: View) {
          if (!holder.isAttachedToWindow) return
          ViewCompat.setOnApplyWindowInsetsListener(col, null)
          full = false
          apply()
        }
      })
      ViewCompat.getRootWindowInsets(holder)?.let { read(it) }
      apply()
      ViewCompat.requestApplyInsets(col)
    }

    fun read(i: WindowInsetsCompat) {
      val hole = i.getInsets(WindowInsetsCompat.Type.displayCutout())
      val bar = i.getInsets(WindowInsetsCompat.Type.tappableElement())
      val keyboard = i.isVisible(WindowInsetsCompat.Type.ime())   // the screen itself makes room for it
      side = intArrayOf(max(hole.left, bar.left), max(hole.right, bar.right), if (keyboard) 0 else bar.bottom)
    }

    fun apply() {
      header.visibility = if (full) View.GONE else View.VISIBLE
      rail.visibility = if (full) View.GONE else View.VISIBLE
      if (full) {
        col.setPadding(side[0], 0, side[1], side[2])
        holder.setPadding(0, 0, 0, 0)
      } else {
        col.setPadding(colPad[0], colPad[1], colPad[2], colPad[3])
        holder.setPadding(holderPad[0], holderPad[1], holderPad[2], holderPad[3])
      }
      arrow.open = !full
      arrow.contentDescription = if (full) "Show the bar and the menu" else "Hide the bar and the menu"
    }
  }

  /** > : the bar and the menu are hidden, a tap brings them back; < hides them */
  class Arrow(ctx: Context) : View(ctx) {
    var open = false
      set(v) { field = v; invalidate() }
    private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(22, 127, 64) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.WHITE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    override fun onDraw(c: Canvas) {
      val u = width / ARROW_W
      c.drawRoundRect(5f * u, 4f * u, width - 5f * u, height - 2f * u, 7f * u, 7f * u, back)
      line.strokeWidth = 2.4f * u
      val x = width / 2f; val y = height / 2f + u; val s = if (open) -1f else 1f
      path.rewind()
      path.moveTo(x - 2.5f * u * s, y - 6f * u); path.lineTo(x + 3.5f * u * s, y); path.lineTo(x - 2.5f * u * s, y + 6f * u)
      c.drawPath(path, line)
    }
  }
}
