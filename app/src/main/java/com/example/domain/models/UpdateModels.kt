package com.example.domain.models

/**
 * Configuration for the built-in self-updater.
 *
 * The updater only ever checks releases of this application's own public release repository.
 * Changing the distribution repository only requires changing [owner] and [repository] here.
 */
data class UpdateConfig(
  val owner: String = "BestoLK",
  val repository: String = "GitFlow-Release",
  val apkAssetSuffix: String = ".apk",
  val currentVersionCode: Int,
  val currentVersionName: String,
  val releaseApiUrl: String = "https://api.github.com/repos/$owner/$repository/releases/latest",
  val releasesApiUrl: String = "https://api.github.com/repos/$owner/$repository/releases?per_page=30",
)

data class UpdateReleaseInfo(
  val versionCode: Int?,
  val versionName: String,
  val tagName: String,
  val title: String,
  val changelog: String,
  val publishedAt: String,
  val releaseUrl: String,
  val apkAssetName: String,
  val apkDownloadUrl: String,
  val apkSizeBytes: Long,
  val sha256: String?,
  val minVersionCode: Int? = null,
  val isPrerelease: Boolean = false,
)

data class UpdateCheckResult(
  val currentVersionCode: Int,
  val currentVersionName: String,
  val latestRelease: UpdateReleaseInfo?,
  val isUpdateAvailable: Boolean,
)

enum class UpdateCheckFrequency(val hours: Long, val label: String) {
  EVERY_6_HOURS(6, "Every 6 hours"),
  EVERY_12_HOURS(12, "Every 12 hours"),
  DAILY(24, "Daily"),
  EVERY_3_DAYS(72, "Every 3 days"),
  WEEKLY(168, "Weekly"),
  ;

  companion object {
    fun fromHours(hours: Long): UpdateCheckFrequency =
      entries.firstOrNull { it.hours == hours } ?: DAILY
  }
}
