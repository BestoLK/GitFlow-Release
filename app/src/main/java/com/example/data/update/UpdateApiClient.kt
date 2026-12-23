package com.example.data.update

import com.example.core.common.AppDispatchers
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import com.example.domain.models.UpdateConfig
import com.example.domain.models.UpdateReleaseInfo
import com.squareup.moshi.Json
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Talks directly to the official GitHub REST API:
 * - `GET https://api.github.com/repos/OWNER/REPO/releases/latest` (stable channel)
 * - `GET https://api.github.com/repos/OWNER/REPO/releases?per_page=30` (includes pre-releases)
 */
class UpdateApiClient(
  private val okHttpClient: OkHttpClient,
  private val moshi: Moshi,
  private val dispatchers: AppDispatchers,
) {

  suspend fun fetchLatestRelease(
    config: UpdateConfig,
    includePrereleases: Boolean = false,
  ): AppResult<UpdateReleaseInfo> {
    if (!includePrereleases) {
      return when (val res = getJson(config.releaseApiUrl, config)) {
        is AppResult.Failure -> res
        is AppResult.Success -> parseDto(res.data, config)
      }
    }
    return when (val listRes = getJson(config.releasesApiUrl, config)) {
      is AppResult.Failure -> listRes
      is AppResult.Success -> {
        val dtos =
          try {
            val type = Types.newParameterizedType(List::class.java, LatestReleaseDto::class.java)
            moshi.adapter<List<LatestReleaseDto>>(type).fromJson(listRes.data)
          } catch (e: Exception) {
            null
          }
        if (dtos == null) {
          return AppResult.Failure(
            GitFlowError(
              title = "Invalid Update Response",
              message = "GitHub returned a release list that could not be understood.",
              recoveryHint = "Try again in a moment.",
            )
          )
        }
        val candidates =
          dtos
            .filter { !it.draft && it.tagName.isNotBlank() }
            .sortedByDescending { effectiveVersionCode(it) }
        if (candidates.isEmpty()) {
          return AppResult.Failure(
            GitFlowError(
              title = "No Release Found",
              message = "No published release was found in ${config.owner}/${config.repository} yet.",
              recoveryHint = "Publish a release with an APK asset on GitHub and try again.",
            )
          )
        }
        var firstFailure: AppResult.Failure? = null
        for (dto in candidates) {
          when (val parsed = parseDto(dto, config)) {
            is AppResult.Success -> return parsed
            is AppResult.Failure -> if (firstFailure == null) firstFailure = parsed
          }
        }
        firstFailure
          ?: AppResult.Failure(
            GitFlowError(
              title = "No Release Found",
              message = "No usable release was found in ${config.owner}/${config.repository}.",
              recoveryHint = "Publish a release with an APK asset on GitHub and try again.",
            )
          )
      }
    }
  }

  private fun effectiveVersionCode(dto: LatestReleaseDto): Int {
    val body = dto.body.orEmpty()
    val tag = dto.tagName.trim()
    val name = dto.name.orEmpty().trim()
    return UpdateVersionResolver.resolveVersionCode(body, tag, name) ?: 0
  }

  private fun parseDto(
    bodyText: String,
    config: UpdateConfig,
  ): AppResult<UpdateReleaseInfo> =
    try {
      val dto = moshi.adapter(LatestReleaseDto::class.java).fromJson(bodyText)
      if (dto == null) {
        AppResult.Failure(
          GitFlowError(
            title = "Invalid Update Response",
            message = "GitHub returned an empty release response.",
            recoveryHint = "Try again in a moment.",
          )
        )
      } else {
        parseDto(dto, config)
      }
    } catch (e: Exception) {
      AppResult.Failure(
        GitFlowError(
          title = "Invalid Update Response",
          message = "GitHub returned a response that could not be understood.",
          recoveryHint = "Try again in a moment.",
          technicalDetail = e.message,
        )
      )
    }

  private fun parseDto(
    dto: LatestReleaseDto,
    config: UpdateConfig,
  ): AppResult<UpdateReleaseInfo> {
    if (dto.draft) {
      return AppResult.Failure(
        GitFlowError(
          title = "No Published Release",
          message = "The latest release is still a draft and is not available to the app.",
          recoveryHint = "Publish the release on GitHub and try again.",
        )
      )
    }
    val tagName = dto.tagName.trim()
    if (tagName.isBlank()) {
      return AppResult.Failure(
        GitFlowError(
          title = "Invalid Release",
          message = "The latest GitHub release has no tag name.",
          recoveryHint = "Publish the release with a version tag such as v1.2.0.",
        )
      )
    }

    val releaseName = dto.name.orEmpty().trim()
    val changelog = dto.body.orEmpty()
    val versionName = UpdateVersionResolver.resolveVersionName(tagName, releaseName)
    val versionCode = UpdateVersionResolver.resolveVersionCode(changelog, tagName, releaseName)
    if (versionCode == null && UpdateVersionResolver.parseSemanticVersion(versionName) == null) {
      return AppResult.Failure(
        GitFlowError(
          title = "Invalid Release Version",
          message = "Release '$tagName' does not declare a readable version.",
          recoveryHint = "Use a semantic tag such as v1.2.0 or add 'versionCode: N' to the release notes.",
        )
      )
    }

    val asset =
      UpdateVersionResolver.selectApkAsset(
        assets =
          dto.assets.map {
            UpdateVersionResolver.UpdateAssetCandidate(
              name = it.name,
              sizeBytes = it.size,
              downloadUrl = it.browserDownloadUrl,
              digest = it.digest,
            )
          },
        versionName = versionName,
      )
        ?: return AppResult.Failure(
          GitFlowError(
            title = "No APK Asset Found",
            message = "The latest release (${tagName}) does not contain an installable .apk asset.",
            recoveryHint = "Publish the signed APK as a release asset on GitHub, then try again.",
          )
        )

    val sha256 = UpdateVersionResolver.resolveSha256(asset.digest, changelog)
    if (sha256 == null) {
      return AppResult.Failure(
        GitFlowError(
          title = "Release Checksum Missing",
          message = "The latest release does not publish a SHA-256 checksum for ${asset.name}.",
          recoveryHint =
            "Publish the APK through GitHub Releases (asset digests are automatic) or add a 'SHA-256: <64 hex chars>' line to the release notes.",
        )
      )
    }

    return AppResult.Success(
      UpdateReleaseInfo(
        versionCode = versionCode,
        versionName = versionName,
        tagName = tagName,
        title = releaseName.ifBlank { "GitFlow $versionName" },
        changelog = changelog.trim(),
        publishedAt = dto.publishedAt.orEmpty(),
        releaseUrl = dto.htmlUrl.orEmpty(),
        apkAssetName = asset.name,
        apkDownloadUrl = asset.downloadUrl,
        apkSizeBytes = asset.sizeBytes,
        sha256 = sha256,
        minVersionCode = UpdateVersionResolver.minVersionCode(changelog),
        isPrerelease = dto.prerelease,
      )
    )
  }

  private suspend fun getJson(url: String, config: UpdateConfig): AppResult<String> =
    withContext(dispatchers.io) {
      val request =
        Request.Builder()
          .url(url)
          .header("Accept", "application/vnd.github+json")
          .header("X-GitHub-Api-Version", "2022-11-28")
          .header("User-Agent", "GitFlow-Android/${config.currentVersionName}")
          .get()
          .build()
      val call = okHttpClient.newCall(request)
      val cancellationHandle =
        coroutineContext[Job]?.invokeOnCompletion { cause -> if (cause != null) call.cancel() }
      try {
        call.execute().use { response ->
          val bodyText = response.body?.string().orEmpty()
          if (!response.isSuccessful) {
            AppResult.Failure(
              httpError(response.code, response.header("X-RateLimit-Remaining"), config)
            )
          } else {
            AppResult.Success(bodyText)
          }
        }
      } catch (ce: CancellationException) {
        throw ce
      } catch (io: IOException) {
        coroutineContext[Job]?.ensureActive()
        AppResult.Failure(
          GitFlowError(
            title = "Update Check Failed",
            message = "Could not connect to GitHub to check for updates.",
            recoveryHint = "Check your internet connection and try again.",
            technicalDetail = io.message,
          )
        )
      } catch (t: Throwable) {
        coroutineContext[Job]?.ensureActive()
        AppResult.Failure(
          GitFlowError(
            title = "Update Check Failed",
            message = "An unexpected error occurred while checking for updates.",
            recoveryHint = "Try again in a moment.",
            technicalDetail = t.message,
          )
        )
      } finally {
        cancellationHandle?.dispose()
      }
    }

  private fun httpError(statusCode: Int, rateRemaining: String?, config: UpdateConfig): GitFlowError =
    when {
      statusCode == 404 ->
        GitFlowError(
          title = "No Release Found",
          message = "No published release was found in ${config.owner}/${config.repository} yet.",
          recoveryHint = "Publish a release with an APK asset on GitHub and try again.",
        )
      statusCode == 403 && rateRemaining == "0" ->
        GitFlowError(
          title = "GitHub Rate Limit Reached",
          message = "GitHub's unauthenticated API rate limit was reached. Please try again later.",
          recoveryHint = "Automatic update checks will retry when the limit resets.",
        )
      else ->
        GitFlowError(
          title = "Update Check Failed",
          message = "GitHub returned HTTP $statusCode while checking for updates.",
          recoveryHint = "Try again in a moment.",
        )
    }
}

data class LatestReleaseDto(
  val id: Long = 0,
  @Json(name = "tag_name") val tagName: String = "",
  val name: String? = null,
  val body: String? = null,
  val draft: Boolean = false,
  val prerelease: Boolean = false,
  @Json(name = "published_at") val publishedAt: String? = null,
  @Json(name = "html_url") val htmlUrl: String? = null,
  val assets: List<LatestReleaseAssetDto> = emptyList(),
)

data class LatestReleaseAssetDto(
  val name: String = "",
  val size: Long = 0,
  @Json(name = "content_type") val contentType: String? = null,
  val digest: String? = null,
  @Json(name = "browser_download_url") val browserDownloadUrl: String = "",
)
