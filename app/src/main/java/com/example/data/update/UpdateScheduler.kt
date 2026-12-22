package com.example.data.update

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object UpdateScheduler {

  fun schedule(context: Context, enabled: Boolean, intervalHours: Long) {
    val manager = WorkManager.getInstance(context.applicationContext)
    if (!enabled) {
      manager.cancelUniqueWork(UpdateCheckWorker.UNIQUE_PERIODIC_WORK_NAME)
      return
    }
    val hours = intervalHours.coerceAtLeast(1L)
    val constraints =
      Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    val request =
      PeriodicWorkRequestBuilder<UpdateCheckWorker>(hours, TimeUnit.HOURS)
        .setConstraints(constraints)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
        .build()
    manager.enqueueUniquePeriodicWork(
      UpdateCheckWorker.UNIQUE_PERIODIC_WORK_NAME,
      ExistingPeriodicWorkPolicy.UPDATE,
      request,
    )
  }

  /**
   * Schedules a one-off check on app start when the last check is older than the configured
   * interval. The check runs through WorkManager with a network constraint.
   */
  fun enqueueImmediateCheckIfDue(context: Context, lastCheckAt: Long?, intervalHours: Long) {
    val intervalMs = intervalHours.coerceAtLeast(1L) * 60L * 60L * 1000L
    val now = System.currentTimeMillis()
    if (lastCheckAt != null && now - lastCheckAt in 0 until intervalMs) return
    val constraints =
      Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    val request =
      OneTimeWorkRequestBuilder<UpdateCheckWorker>()
        .setConstraints(constraints)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
        .build()
    WorkManager.getInstance(context.applicationContext)
      .enqueueUniqueWork(
        UpdateCheckWorker.IMMEDIATE_WORK_NAME,
        ExistingWorkPolicy.KEEP,
        request,
      )
  }
}
