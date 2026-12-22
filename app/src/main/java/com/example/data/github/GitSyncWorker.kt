package com.example.data.github

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.AppContainer
import com.example.core.common.AppResult
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/**
 * Periodically fetches remote updates for tracked local repositories without automatically
 * overwriting working tree files or uploading local code.
 */
class GitSyncWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  override suspend fun doWork(): Result {
    val container = AppContainer.getInstance(applicationContext)
    val settings = container.settingsRepository.getSettings()
    if (!settings.backgroundSyncEnabled) return Result.success()

    val repos = container.catalogRepository.observeRepositories().first()
    val creds = container.accountRepository.getActiveCredentials()

    var hadTransientFailure = false
    for (repo in repos) {
      if (repo.remoteUrl.isNullOrBlank()) continue
      val fetchRes = container.gitManager.fetch(repo.localPath, credentials = creds)
      if (fetchRes is AppResult.Failure) {
        hadTransientFailure = true
      } else {
        container.catalogRepository.upsertRepository(
          repo.copy(lastSyncedAt = System.currentTimeMillis())
        )
      }
    }
    return if (hadTransientFailure) Result.retry() else Result.success()
  }

  companion object {
    private const val WORK_NAME = "gitflow_periodic_fetch"

    fun schedule(context: Context, enabled: Boolean) {
      val manager = WorkManager.getInstance(context.applicationContext)
      if (!enabled) {
        manager.cancelUniqueWork(WORK_NAME)
        return
      }
      val constraints =
        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
      val request =
        PeriodicWorkRequestBuilder<GitSyncWorker>(30, TimeUnit.MINUTES)
          .setConstraints(constraints)
          .build()
      manager.enqueueUniquePeriodicWork(
        WORK_NAME,
        ExistingPeriodicWorkPolicy.UPDATE,
        request,
      )
    }
  }
}
