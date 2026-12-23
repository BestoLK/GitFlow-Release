package com.example.data.update

import android.content.Context
import com.example.core.common.AppDispatchers
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import com.example.domain.models.UpdateCheckResult
import com.example.domain.models.UpdateConfig
import com.example.domain.models.UpdateReleaseInfo
import com.example.domain.repositories.UpdateRepository
import com.squareup.moshi.Moshi
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

class UpdateRepositoryImpl(
  private val context: Context,
  okHttpClient: OkHttpClient,
  moshi: Moshi,
  private val dispatchers: AppDispatchers,
  private val config: UpdateConfig,
  private val apkVerifier: ApkVerifier,
) : UpdateRepository {

  private val apiClient = UpdateApiClient(okHttpClient, moshi, dispatchers)

  private val downloadClient: OkHttpClient =
    okHttpClient.newBuilder()
      .connectTimeout(30, TimeUnit.SECONDS)
      .readTimeout(120, TimeUnit.SECONDS)
      .writeTimeout(120, TimeUnit.SECONDS)
      .build()

  override suspend fun checkForUpdate(includePrereleases: Boolean): AppResult<UpdateCheckResult> =
    when (val res = apiClient.fetchLatestRelease(config, includePrereleases)) {
      is AppResult.Failure -> res
      is AppResult.Success -> {
        val release = res.data
        val minVersion = release.minVersionCode
        if (minVersion != null && config.currentVersionCode < minVersion) {
          AppResult.Failure(
            GitFlowError(
              title = "Update Not Compatible",
              message =
                "Release ${release.versionName} requires installed version code $minVersion or newer (installed: ${config.currentVersionCode}).",
              recoveryHint = "Install an intermediate release first, then check again.",
            )
          )
        } else {
          val available =
            UpdateVersionResolver.isUpdateApplicable(
              currentVersionCode = config.currentVersionCode,
              currentVersionName = config.currentVersionName,
              remoteVersionCode = release.versionCode,
              remoteVersionName = release.versionName,
            )
          AppResult.Success(
            UpdateCheckResult(
              currentVersionCode = config.currentVersionCode,
              currentVersionName = config.currentVersionName,
              latestRelease = release,
              isUpdateAvailable = available,
            )
          )
        }
      }
    }

  override suspend fun downloadApk(
    release: UpdateReleaseInfo,
    onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
  ): AppResult<File> =
    withContext(dispatchers.io) {
      val expectedSha =
        release.sha256?.lowercase()
          ?: return@withContext failure(
            "Checksum Missing",
            "The release does not publish a SHA-256 checksum for its APK.",
            "Do not install this file. Ask the release maintainer to publish a checksum.",
          )
      if (!release.apkDownloadUrl.startsWith("https://", ignoreCase = true)) {
        return@withContext failure(
          "Invalid Download URL",
          "The release APK URL is not a secure HTTPS address.",
          "Only download updates published through GitHub Releases.",
        )
      }

      val updatesDir = updateDirectory()
      val finalFile = apkFileFor(release)
      val tempFile = File(updatesDir, "${finalFile.name}.part")
      tempFile.delete()

      val request =
        Request.Builder()
          .url(release.apkDownloadUrl)
          .header("Accept", "application/octet-stream")
          .header("User-Agent", "GitFlow-Android/${config.currentVersionName}")
          .get()
          .build()
      val call = downloadClient.newCall(request)
      val cancellationHandle =
        coroutineContext[Job]?.invokeOnCompletion { cause -> if (cause != null) call.cancel() }

      try {
        call.execute().use { response ->
          if (!response.isSuccessful) {
            return@withContext failure(
              "Download Failed",
              "GitHub returned HTTP ${response.code} while downloading ${release.apkAssetName}.",
              "Try again in a moment.",
            )
          }
          val body =
            response.body
              ?: return@withContext failure(
                "Download Failed",
                "GitHub returned an empty download response.",
                "Try again in a moment.",
              )
          val totalBytes =
            body.contentLength().takeIf { it > 0L }
              ?: release.apkSizeBytes.takeIf { it > 0L }
              ?: -1L
          val digest = MessageDigest.getInstance("SHA-256")
          var downloadedBytes = 0L
          var lastReportedBytes = 0L

          body.byteStream().use { input ->
            tempFile.outputStream().use { output ->
              val buffer = ByteArray(64 * 1024)
              while (true) {
                coroutineContext.ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                digest.update(buffer, 0, read)
                downloadedBytes += read
                if (downloadedBytes - lastReportedBytes >= 256 * 1024 ||
                  (totalBytes > 0L && downloadedBytes >= totalBytes)
                ) {
                  onProgress(downloadedBytes, totalBytes)
                  lastReportedBytes = downloadedBytes
                }
              }
              output.flush()
            }
          }
          onProgress(downloadedBytes, totalBytes)

          if (downloadedBytes <= 0L) {
            tempFile.delete()
            return@withContext failure(
              "Download Failed",
              "The downloaded update file is empty.",
              "Try downloading the update again.",
            )
          }
          if (release.apkSizeBytes > 0L && downloadedBytes != release.apkSizeBytes) {
            tempFile.delete()
            return@withContext failure(
              "Download Incomplete",
              "Downloaded $downloadedBytes bytes but the release asset is ${release.apkSizeBytes} bytes.",
              "Try downloading the update again.",
            )
          }

          val actualSha = digest.digest().toHex()
          if (!actualSha.equals(expectedSha, ignoreCase = true)) {
            tempFile.delete()
            return@withContext failure(
              "Integrity Check Failed",
              "The downloaded APK failed SHA-256 verification and was deleted.",
              "Try downloading the update again. If it keeps failing, do not install the file.",
            )
          }

          if (finalFile.exists()) finalFile.delete()
          if (!tempFile.renameTo(finalFile)) {
            tempFile.copyTo(finalFile, overwrite = true)
            tempFile.delete()
          }

          when (val verified = apkVerifier.verifyDownloadedApk(finalFile, release.versionCode)) {
            is AppResult.Failure -> {
              finalFile.delete()
              verified
            }
            is AppResult.Success -> AppResult.Success(finalFile)
          }
        }
      } catch (ce: CancellationException) {
        tempFile.delete()
        throw ce
      } catch (io: IOException) {
        tempFile.delete()
        coroutineContext.ensureActive()
        failure(
          "Download Failed",
          "The update download was interrupted or could not connect to GitHub.",
          "Check your internet connection and try again.",
          io.message,
        )
      } catch (t: Throwable) {
        tempFile.delete()
        coroutineContext.ensureActive()
        failure(
          "Download Failed",
          "An unexpected error occurred while downloading the update.",
          "Try again in a moment.",
          t.message,
        )
      } finally {
        cancellationHandle?.dispose()
      }
    }

  override suspend fun verifyDownloadedApk(file: File, release: UpdateReleaseInfo): AppResult<File> =
    withContext(dispatchers.io) {
      if (!file.exists()) {
        return@withContext failure(
          "Downloaded File Missing",
          "The downloaded update file no longer exists.",
          "Download the update again.",
        )
      }
      val expectedSha =
        release.sha256?.lowercase()
          ?: return@withContext failure(
            "Checksum Missing",
            "The release does not publish a SHA-256 checksum for its APK.",
            "Do not install this file.",
          )
      if (release.apkSizeBytes > 0L && file.length() != release.apkSizeBytes) {
        file.delete()
        return@withContext failure(
          "Integrity Check Failed",
          "The downloaded APK size changed after download.",
          "Download the update again.",
        )
      }
      val actualSha = sha256Of(file)
      if (!actualSha.equals(expectedSha, ignoreCase = true)) {
        file.delete()
        return@withContext failure(
          "Integrity Check Failed",
          "The downloaded APK failed SHA-256 verification and was deleted.",
          "Download the update again.",
        )
      }
      when (val verified = apkVerifier.verifyDownloadedApk(file, release.versionCode)) {
        is AppResult.Failure -> {
          file.delete()
          verified
        }
        is AppResult.Success -> AppResult.Success(file)
      }
    }

  override suspend fun findVerifiedDownload(release: UpdateReleaseInfo): File? =
    withContext(dispatchers.io) {
      val file = apkFileFor(release)
      if (!file.exists()) return@withContext null
      when (verifyDownloadedApk(file, release)) {
        is AppResult.Success -> file
        is AppResult.Failure -> null
      }
    }

  override suspend fun deleteDownloadedApk(file: File) {
    withContext(dispatchers.io) {
      if (file.exists()) file.delete()
    }
  }

  private fun updateDirectory(): File = File(context.filesDir, "updates").apply { mkdirs() }

  private fun apkFileFor(release: UpdateReleaseInfo): File {
    val rawName = release.versionName.ifBlank { release.tagName }
    val safeName = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "update" }
    return File(updateDirectory(), "GitFlow-$safeName.apk")
  }

  private fun sha256Of(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
      val buffer = ByteArray(64 * 1024)
      while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        digest.update(buffer, 0, read)
      }
    }
    return digest.digest().toHex()
  }

  private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

  private fun failure(
    title: String,
    message: String,
    hint: String,
    technicalDetail: String? = null,
  ): AppResult.Failure =
    AppResult.Failure(
      GitFlowError(
        title = title,
        message = message,
        recoveryHint = hint,
        technicalDetail = technicalDetail,
      )
    )
}
