package com.example.data.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import java.io.File
import java.security.MessageDigest

/**
 * Validates a downloaded APK against the installed GitFlow package before installation:
 * package name, version code, minimum SDK and signing certificate continuity.
 */
class ApkVerifier(private val context: Context) {

  data class ApkMetadata(
    val packageName: String,
    val versionCode: Long,
    val versionName: String?,
    val minSdk: Int,
    val signerSha256: Set<String>,
  )

  fun verifyDownloadedApk(
    file: File,
    expectedVersionCode: Int?,
    expectedPackageName: String = context.packageName,
  ): AppResult<ApkMetadata> {
    if (!file.exists() || file.length() <= 0L) {
      return failure(
        "Downloaded File Missing",
        "The update APK could not be found on this device.",
        "Download the update again.",
      )
    }

    val archiveInfo =
      readPackageInfo(file.absolutePath)
        ?: return failure(
          "Invalid APK",
          "The downloaded file is not a valid Android package.",
          "Download the update again.",
        )

    if (archiveInfo.packageName != expectedPackageName) {
      return failure(
        "Wrong Package",
        "The downloaded APK belongs to '${archiveInfo.packageName}', not '$expectedPackageName'.",
        "Only updates published for GitFlow can be installed.",
      )
    }

    val archiveVersionCode = versionCodeOf(archiveInfo)
    if (expectedVersionCode != null && archiveVersionCode != expectedVersionCode.toLong()) {
      return failure(
        "Version Mismatch",
        "The APK version code ($archiveVersionCode) does not match the release version code ($expectedVersionCode).",
        "Download the update again or contact the release maintainer.",
      )
    }

    val installedInfo =
      readInstalledPackageInfo(expectedPackageName)
        ?: return failure(
          "Installed Package Missing",
          "Could not read the currently installed GitFlow package.",
          "Reinstall GitFlow and try again.",
        )
    val installedVersionCode = versionCodeOf(installedInfo)
    if (archiveVersionCode <= installedVersionCode) {
      return failure(
        "Already Installed",
        "The downloaded update (version code $archiveVersionCode) is not newer than the installed app (version code $installedVersionCode).",
        "There is nothing to install.",
      )
    }

    val minSdk = archiveInfo.applicationInfo?.minSdkVersion ?: 0
    if (minSdk > Build.VERSION.SDK_INT) {
      return failure(
        "Incompatible Update",
        "This update requires Android API $minSdk or newer, but this device runs API ${Build.VERSION.SDK_INT}.",
        "Install a release compatible with this Android version.",
      )
    }

    val archiveSigners = signerCertSha256(archiveInfo)
    if (archiveSigners.isEmpty()) {
      return failure(
        "Unsigned APK",
        "The downloaded APK is not signed.",
        "Only the official signed GitFlow APK can be installed.",
      )
    }
    val installedSigners = signerCertSha256(installedInfo)
    if (installedSigners.isNotEmpty() && !installedSigners.containsAll(archiveSigners)) {
      return failure(
        "Signature Mismatch",
        "The update is signed with a different certificate than the installed GitFlow app.",
        "Android only allows updates signed with the same key. Install the official build or uninstall the existing app first.",
      )
    }

    return AppResult.Success(
      ApkMetadata(
        packageName = archiveInfo.packageName,
        versionCode = archiveVersionCode,
        versionName = archiveInfo.versionName,
        minSdk = minSdk,
        signerSha256 = archiveSigners,
      )
    )
  }

  private fun readPackageInfo(path: String): PackageInfo? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      context.packageManager.getPackageArchiveInfo(path, PackageManager.GET_SIGNING_CERTIFICATES)
    } else {
      @Suppress("DEPRECATION")
      context.packageManager.getPackageArchiveInfo(path, PackageManager.GET_SIGNATURES)
    }

  private fun readInstalledPackageInfo(packageName: String): PackageInfo? =
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
      } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
      }
    } catch (e: PackageManager.NameNotFoundException) {
      null
    }

  private fun versionCodeOf(info: PackageInfo): Long =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      info.longVersionCode
    } else {
      @Suppress("DEPRECATION")
      info.versionCode.toLong()
    }

  private fun signerCertSha256(info: PackageInfo): Set<String> {
    val signatures =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val signing = info.signingInfo
        val current = signing?.apkContentsSigners
        val history = signing?.signingCertificateHistory
        when {
          !current.isNullOrEmpty() -> current.toList()
          !history.isNullOrEmpty() -> history.toList()
          else -> emptyList()
        }
      } else {
        @Suppress("DEPRECATION")
        info.signatures?.toList().orEmpty()
      }
    return signatures.map { sha256(it.toByteArray()) }.toSet()
  }

  private fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

  private fun failure(title: String, message: String, hint: String): AppResult.Failure =
    AppResult.Failure(
      GitFlowError(
        title = title,
        message = message,
        recoveryHint = hint,
      )
    )
}
