package com.starpilot.starview

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 2.98.0: the StarView / StarLock pairing code on the tablet too (owner, Dec 18: the barcodes for pairing were missing -
 * StarPilot 7 had left the comma's out; it is back on the comma four's Device page, comma patch 118).
 *
 * Settings › Device › "Pair this tablet" asks which: scan the comma's code (as before), or show the code here so a phone
 * can scan it from the tablet - StarLock, or StarView on a phone. The code is the comma's own pairing link: asked from the
 * comma (starviewd action `pair_link`, with its addresses now), else built from what this tablet scanned (its key, the
 * comma's id and the addresses it had then). The link holds the pairing key: it is shown only on this screen.
 */
object TabletPair {
  private val main = Handler(Looper.getMainLooper())

  /** DevicePanel's "Pair this tablet" (2.84.1's code, one smali patch in its tap) */
  @JvmStatic
  fun tap(act: Activity) {
    AlertDialog.Builder(act).setTitle("StarView & StarLock pairing")
      .setItems(arrayOf("Scan the comma's code (pair this tablet)", "Show the code to pair a phone (StarLock, or StarView on a phone)")) { _, which ->
        if (which == 0) PairScanner.scan(act) else show(act)
      }
      .setNegativeButton("Close", null).show()
  }

  fun show(act: Activity) {
    Thread({
      val link = fromComma() ?: stored(act)
      main.post {
        if (link == null) {
          AlertDialog.Builder(act).setMessage("This tablet isn't paired yet: scan the comma's code first (on the comma: Settings › Device › StarView & StarLock).")
            .setPositiveButton("OK", null).show()
        } else {
          dialog(act, link)
        }
      }
    }, "pair-link").start()
  }

  private fun fromComma(): String? {
    val data = Link.data ?: return null
    if (!data.connected) return null
    val latch = CountDownLatch(1)
    var link: String? = null
    data.request("pair_link", emptyMap()) { r ->
      link = r.optString("uri").takeIf { r.optBoolean("ok") && it.startsWith("starview://pair?") }
      latch.countDown()
    }
    latch.await(5, TimeUnit.SECONDS)
    return link
  }

  /** The link as this tablet scanned it (key, port, dongle, hosts), or null when it never paired. */
  fun stored(ctx: Context): String? {
    val p = ctx.getSharedPreferences("starview", Context.MODE_PRIVATE)
    val k = p.getString("term_key", "") ?: ""
    if (k.isEmpty()) return null
    val d = p.getString("paired_dongle", "") ?: ""
    val h = p.getString("paired_hosts", "") ?: ""
    return "starview://pair?k=$k&p=${Link.DAEMON_PORT}" + (if (d.isNotEmpty()) "&d=$d" else "") + (if (h.isNotEmpty()) "&h=$h" else "")
  }

  fun qr(link: String, size: Int): Bitmap? = try {
    val m = QRCodeWriter().encode(link, BarcodeFormat.QR_CODE, size, size)
    val px = IntArray(size * size) { i -> if (m.get(i % size, i / size)) Color.BLACK else Color.WHITE }
    Bitmap.createBitmap(px, size, size, Bitmap.Config.RGB_565)
  } catch (e: Exception) {
    null
  }

  fun dialog(act: Activity, link: String) {
    val d = act.resources.displayMetrics.density
    val size = (minOf(act.resources.displayMetrics.widthPixels, act.resources.displayMetrics.heightPixels) * 0.55f).toInt()
      .coerceAtMost((360 * d).toInt())
    val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), 0) }
    qr(link, size)?.let { bm -> box.addView(ImageView(act).apply { setImageBitmap(bm) }, LinearLayout.LayoutParams(size, size)) }
    box.addView(TextView(act).apply {
      text = "StarLock: settings (gear) › Pairing › Scan the QR code.\nStarView on a phone: Settings › Device › Pair this tablet › Scan the comma's code."
      textSize = 14f; gravity = Gravity.CENTER; setPadding(0, (12 * d).toInt(), 0, 0)
    })
    AlertDialog.Builder(act).setTitle("Scan to pair").setView(box).setPositiveButton("Close", null).show()
  }
}
