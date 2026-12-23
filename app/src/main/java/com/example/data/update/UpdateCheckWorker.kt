package com.example.data.update

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.AppContainer
import com.example.core.common.AppResult

/**
 * Periodic WorkManager worker that checks the public GitHub release feed and posts a single
 * notification per newly discovered version.
 */
class UpdateCheckWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  override suspend fun doWork(): Result {
    val container = AppContainer.getInstance(applicationContext)
    val settings = container.settingsRepository.getSettings()
    if (!settings.autoUpdateCheckEnabled) return Result.success()

    val now = System.currentTimeMillis()
    return when (val res = container.updateRepository.checkForUpdate(settings.receiveBetaUpdates)) {
      is AppResult.Failure -> {
        container.settingsRepository.updateSettings { it.copy(lastUpdateCheckAt = now) }
        Result.success()
      }
      is AppResult.Success -> {
        val data = res.data
        val release = data.latestRelease
        container.settingsRepository.updateSettings {
          it.copy(
            lastUpdateCheckAt = now,
            latestKnownVersionName = release?.versionName ?: data.currentVersionName,
            latestKnownVersionCode = release?.versionCode,
          )
        }
        if (data.isUpdateAvailable && release != null) {
          val latestSettings = container.settingsRepository.getSettings()
          if (latestSettings.lastNotifiedUpdateVersionCode != release.versionCode &&
            latestSettings.updatePromptDismissedVersionCode != release.versionCode
          ) {
            UpdateNotificationHelper.showUpdateAvailable(
              applicationContext,
              release,
              data.currentVersionName,
            )
            container.settingsRepository.updateSettings {
              it.copy(lastNotifiedUpdateVersionCode = release.versionCode)
            }
          }
        }
        Result.success()
      }
    }
  }

  companion object {
    const val UNIQUE_PERIODIC_WORK_NAME = "gitflow_update_check_periodic"
    const val IMMEDIATE_WORK_NAME = "gitflow_update_check_immediate"
  }
}
