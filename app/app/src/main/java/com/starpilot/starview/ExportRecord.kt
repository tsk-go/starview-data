package com.starpilot.starview

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 2.98.0: the tablet's own screen recorded for an export of the tablet's screen (ReplayExport.TabletJob).
 *
 * Android's screen recording (MediaProjection): this see-through activity asks for it (the comma first sets StarView's
 * PROJECT_MEDIA app op over its USB link, so Android grants it without asking; else Android asks once), the
 * foreground service holds it (Android 14+ wants a "mediaProjection" service running before it is used), and
 * [ExportRecorder] mirrors the screen into an H.264 MP4 with MediaRecorder.
 */
class ExportRecordActivity : Activity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    try {
      val mpm = getSystemService(MediaProjectionManager::class.java)
      @Suppress("DEPRECATION")
      startActivityForResult(mpm.createScreenCaptureIntent(), ASK)
    } catch (e: Exception) {
      ReplayExport.projection(null)
      finish()
    }
  }

  @Deprecated("Deprecated in Java")
  override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
    @Suppress("DEPRECATION")
    super.onActivityResult(requestCode, resultCode, data)
    if (requestCode == ASK && resultCode == RESULT_OK && data != null) {
      try {
        startForegroundService(Intent(this, ExportRecordService::class.java).putExtra("code", resultCode).putExtra("data", data))
      } catch (e: Exception) {
        ReplayExport.projection(null)
      }
    } else {
      ReplayExport.projection(null)
    }
    finish()
    @Suppress("DEPRECATION")
    overridePendingTransition(0, 0)
  }

  companion object { const val ASK = 7 }
}

class ExportRecordService : Service() {
  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val nm = getSystemService(NotificationManager::class.java)
    nm.createNotificationChannel(NotificationChannel(CHANNEL, "Video export", NotificationManager.IMPORTANCE_LOW))
    val n = Notification.Builder(this, CHANNEL).setContentTitle("StarView").setContentText("Recording the screen for a video")
      .setSmallIcon(android.R.drawable.presence_video_online).setOngoing(true).build()
    if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
    else startForeground(NOTE, n)
    val code = intent?.getIntExtra("code", 0) ?: 0
    val data: Intent? = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra("data", Intent::class.java)
      else @Suppress("DEPRECATION") intent?.getParcelableExtra("data")
    val mp = try {
      if (data != null) getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data) else null
    } catch (e: Exception) {
      null
    }
    ReplayExport.projection(mp)
    if (mp == null) stopSelf()
    return START_NOT_STICKY
  }

  companion object {
    const val CHANNEL = "export"
    const val NOTE = 4207
  }
}

/** The screen mirrored into [file] (MP4, H.264): at most 1920 wide, 30 frames a second. */
class ExportRecorder(private val ctx: Context, private val mp: MediaProjection, private val file: File) {
  private var recorder: MediaRecorder? = null
  private var display: VirtualDisplay? = null
  private val callback = object : MediaProjection.Callback() {
    override fun onStop() { }
  }

  /** null when recording, else why not */
  fun start(): String? = try {
    val dm = DisplayMetrics()
    @Suppress("DEPRECATION")
    (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
    val (w, h) = size(dm.widthPixels, dm.heightPixels)
    file.delete()
    val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
    r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
    r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
    r.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
    r.setVideoSize(w, h)
    r.setVideoFrameRate(30)
    r.setVideoEncodingBitRate(12_000_000)
    r.setOutputFile(file.absolutePath)
    r.prepare()
    mp.registerCallback(callback, Handler(Looper.getMainLooper()))
    val dpi = max(120, (dm.densityDpi * w.toFloat() / dm.widthPixels).roundToInt())
    display = mp.createVirtualDisplay("StarView export", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null)
    r.start()
    recorder = r
    null
  } catch (e: Exception) {
    release()
    e.message ?: e.toString()
  }

  /** true when the file is complete */
  fun stop(): Boolean {
    val r = recorder ?: return false
    val ok = try { r.stop(); true } catch (e: Exception) { false }
    release()
    return ok
  }

  private fun release() {
    try { display?.release() } catch (e: Exception) {}
    display = null
    try { recorder?.release() } catch (e: Exception) {}
    recorder = null
    try { mp.unregisterCallback(callback) } catch (e: Exception) {}
  }

  companion object {
    /** The recording's size: the screen's, at most 1920 on the long side, both even (16 for the encoders). */
    fun size(w: Int, h: Int): Pair<Int, Int> {
      val scale = minOf(1f, 1920f / max(w, h))
      fun even(v: Float) = max(16, (v.roundToInt() / 16) * 16)
      return even(w * scale) to even(h * scale)
    }
  }
}
