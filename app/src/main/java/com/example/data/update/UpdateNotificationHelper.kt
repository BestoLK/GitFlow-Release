package com.example.data.update

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.domain.models.UpdateReleaseInfo

object UpdateNotificationHelper {
  const val CHANNEL_ID = "gitflow_updates"
  const val EXTRA_OPEN_UPDATES = "com.gitflow.extra.OPEN_UPDATES"
  private const val NOTIFICATION_ID = 4201
  private const val REQUEST_CODE = 4202

  fun ensureChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = context.getSystemService(NotificationManager::class.java) ?: return
      if (manager.getNotificationChannel(CHANNEL_ID) == null) {
        val channel =
          NotificationChannel(
              CHANNEL_ID,
              "GitFlow updates",
              NotificationManager.IMPORTANCE_DEFAULT,
            )
            .apply { description = "Notifies when a new version of GitFlow is available." }
        manager.createNotificationChannel(channel)
      }
    }
  }

  @SuppressLint("MissingPermission")
  fun showUpdateAvailable(
    context: Context,
    release: UpdateReleaseInfo,
    installedVersionName: String,
  ) {
    ensureChannel(context)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
      return
    }
    val manager = NotificationManagerCompat.from(context)
    if (!manager.areNotificationsEnabled()) return

    val intent =
      Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_OPEN_UPDATES, true)
      }
    val pendingIntent =
      PendingIntent.getActivity(
        context,
        REQUEST_CODE,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val text = "Version ${release.versionName} is available (installed: $installedVersionName)."
    val notification =
      NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_update_notification)
        .setContentTitle("GitFlow update available")
        .setContentText(text)
        .setStyle(
          NotificationCompat.BigTextStyle()
            .bigText("$text\nTap to view the changelog and install the update.")
        )
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setAutoCancel(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(pendingIntent)
        .build()
    try {
      manager.notify(NOTIFICATION_ID, notification)
    } catch (_: SecurityException) {
      // Notification permission was revoked between the check and notify().
    }
  }
}
