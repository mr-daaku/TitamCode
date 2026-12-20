package com.example.runtime

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity

/**
 * Foreground service keeping interactive PTY/proot sessions alive while navigating
 * or when the screen turns off (Android 14+ foregroundServiceType="specialUse", F8, Section 4.7).
 */
class TerminalService : Service() {

  private var wakeLock: PowerManager.WakeLock? = null

  override fun onCreate() {
    super.onCreate()
    createNotificationChannel()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_STOP_ALL -> {
        onStopAllCallback?.invoke()
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        return START_NOT_STICKY
      }
      else -> {
        val count = intent?.getIntExtra(EXTRA_SESSION_COUNT, 1) ?: 1
        val keepAwake = intent?.getBooleanExtra(EXTRA_KEEP_AWAKE, true) ?: true
        if (keepAwake) acquireWakeLock() else releaseWakeLock()
        val notification = buildNotification(count)
        if (Build.VERSION.SDK_INT >= 34) {
          ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
          )
        } else {
          startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
      }
    }
  }

  override fun onDestroy() {
    releaseWakeLock()
    super.onDestroy()
  }

  override fun onBind(intent: Intent?): IBinder? = null

  private fun acquireWakeLock() {
    if (wakeLock?.isHeld == true) return
    val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TitanCode:TerminalWakeLock").apply {
      setReferenceCounted(false)
      acquire(4 * 60 * 60 * 1000L) // safety cap 4 hours
    }
  }

  private fun releaseWakeLock() {
    runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
    wakeLock = null
  }

  private fun createNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
      val ch = NotificationChannel(
        CHANNEL_ID,
        "TitanCode Terminal Sessions",
        NotificationManager.IMPORTANCE_LOW,
      ).apply {
        description = "Keeps active Linux terminal sessions running in the background."
        setShowBadge(false)
      }
      mgr.createNotificationChannel(ch)
    }
  }

  private fun buildNotification(sessionCount: Int): Notification {
    val openIntent = Intent(this, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val openPi = PendingIntent.getActivity(
      this, 0, openIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val stopIntent = Intent(this, TerminalService::class.java).apply { action = ACTION_STOP_ALL }
    val stopPi = PendingIntent.getService(
      this, 1, stopIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val plural = if (sessionCount == 1) "1 session" else "$sessionCount sessions"
    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(android.R.drawable.ic_menu_edit)
      .setContentTitle("TitanCode terminal · $plural")
      .setContentText("Tap to return or Stop all to end running processes.")
      .setContentIntent(openPi)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .addAction(0, "Open", openPi)
      .addAction(0, "Stop all", stopPi)
      .build()
  }

  companion object {
    const val CHANNEL_ID = "titancode_terminal_fgs"
    const val NOTIFICATION_ID = 4201
    const val ACTION_STOP_ALL = "com.example.runtime.STOP_ALL_TERMINALS"
    const val EXTRA_SESSION_COUNT = "session_count"
    const val EXTRA_KEEP_AWAKE = "keep_awake"

    @Volatile var onStopAllCallback: (() -> Unit)? = null

    fun sync(context: Context, sessionCount: Int, keepAwake: Boolean) {
      runCatching {
        if (sessionCount <= 0) {
          context.stopService(Intent(context, TerminalService::class.java))
        } else {
          val intent = Intent(context, TerminalService::class.java)
            .putExtra(EXTRA_SESSION_COUNT, sessionCount)
            .putExtra(EXTRA_KEEP_AWAKE, keepAwake)
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
          } else {
            context.startService(intent)
          }
        }
      }
    }
  }
}
