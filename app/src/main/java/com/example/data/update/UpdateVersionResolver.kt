package com.example.data.update

/**
 * Pure helpers that turn a GitHub Release payload into a validated update description.
 *
 * Release metadata conventions:
 * - Tag name (or release name) carries the semantic version, e.g. `v1.2.0`.
 * - `versionCode: N` may be written anywhere in the release body to override the semantic
 *   version code computed as `major * 10000 + minor * 100 + patch`.
 * - `minVersionCode: N` (optional) declares the minimum installed version code allowed to update.
 * - The APK SHA-256 is read from GitHub's asset `digest` field (`sha256:...`) or from a
 *   `SHA-256: <hex>` line in the release body.
 */
object UpdateVersionResolver {

  data class ParsedVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val build: Int = 0,
  ) {
    fun toVersionName(): String = "$major.$minor.$patch"

    fun toVersionCode(): Int? {
      val code = major.toLong() * 10_000L + minor.toLong() * 100L + patch.toLong()
      return code.takeIf { it in 1L..Int.MAX_VALUE.toLong() }?.toInt()
    }
  }

  data class UpdateAssetCandidate(
    val name: String,
    val sizeBytes: Long,
    val downloadUrl: String,
    val digest: String? = null,
  )

  private val versionCodeRegex = Regex("""(?i)\bversionCode\s*[:=]\s*(\d+)""")
  private val minVersionCodeRegex = Regex("""(?i)\bminVersionCode\s*[:=]\s*(\d+)""")
  private val labeledSha256Regex = Regex("""(?i)\bsha[-\s]?256\s*[:=]\s*([a-f0-9]{64})\b""")
  private val bareSha256Regex = Regex("""(?i)\b([a-f0-9]{64})\b""")
  private val semverRegex =
    Regex("""(?i)(?<![0-9A-Za-z])v?(\d+)\.(\d+)(?:\.(\d+))?(?:\.(\d+))?(?![0-9])""")
  private val sha256HexRegex = Regex("""^[a-fA-F0-9]{64}$""")

  fun parseSemanticVersion(input: String): ParsedVersion? {
    val match = semverRegex.find(input.trim()) ?: return null
    val major = match.groupValues[1].toIntOrNull() ?: return null
    val minor = match.groupValues[2].toIntOrNull() ?: return null
    val patch = match.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
    val build = match.groupValues[4].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
    return ParsedVersion(major, minor, patch, build)
  }

  fun explicitVersionCode(body: String): Int? =
    versionCodeRegex.find(body)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }

  fun minVersionCode(body: String): Int? =
    minVersionCodeRegex.find(body)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }

  fun versionCodeFromName(input: String): Int? = parseSemanticVersion(input)?.toVersionCode()

  fun resolveVersionCode(body: String, tagName: String, releaseName: String): Int? =
    explicitVersionCode(body)
      ?: versionCodeFromName(tagName)
      ?: versionCodeFromName(releaseName)

  fun resolveVersionName(tagName: String, releaseName: String): String {
    parseSemanticVersion(tagName)?.let { return it.toVersionName() }
    parseSemanticVersion(releaseName)?.let { return it.toVersionName() }
    return tagName.trim().removePrefix("v").removePrefix("V").ifBlank {
      releaseName.trim().ifBlank { "unknown" }
    }
  }

  fun normalizeSha256(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val withoutAlgorithm =
      if (trimmed.startsWith("sha256:", ignoreCase = true)) {
        trimmed.substringAfter(':').trim()
      } else {
        trimmed
      }
    return withoutAlgorithm.takeIf { sha256HexRegex.matches(it) }?.lowercase()
  }

  fun resolveSha256(assetDigest: String?, body: String): String? =
    normalizeSha256(assetDigest)
      ?: labeledSha256Regex.find(body)?.groupValues?.get(1)?.lowercase()
      ?: bareSha256Regex.find(body)?.groupValues?.get(1)?.lowercase()

  fun selectApkAsset(
    assets: List<UpdateAssetCandidate>,
    versionName: String,
  ): UpdateAssetCandidate? {
    val versionToken = versionName.trim().removePrefix("v").lowercase()
    val apkAssets =
      assets.filter {
        it.name.endsWith(".apk", ignoreCase = true) &&
          it.sizeBytes > 0 &&
          it.downloadUrl.startsWith("https://", ignoreCase = true)
      }
    if (apkAssets.isEmpty()) return null
    return apkAssets.maxWithOrNull(
      compareBy<UpdateAssetCandidate> { asset ->
        val lower = asset.name.lowercase()
        var score = 0
        if (versionToken.isNotBlank() && lower.contains(versionToken)) score += 4
        if (lower.contains("gitflow")) score += 2
        if (lower.contains("release")) score += 1
        if (lower.contains("debug")) score -= 2
        score
      }.thenBy { it.sizeBytes }
    )
  }

  fun compareVersions(a: ParsedVersion, b: ParsedVersion): Int =
    compareValuesBy(a, b, { it.major }, { it.minor }, { it.patch }, { it.build })

  /**
   * `versionCode` is the primary criterion. When a release does not declare one (and its tag
   * has no semantic version), fall back to comparing semantic `versionName` values.
   */
  fun isUpdateApplicable(
    currentVersionCode: Int,
    currentVersionName: String,
    remoteVersionCode: Int?,
    remoteVersionName: String,
  ): Boolean {
    if (remoteVersionCode != null) {
      return remoteVersionCode > currentVersionCode
    }
    val current = parseSemanticVersion(currentVersionName) ?: return false
    val remote = parseSemanticVersion(remoteVersionName) ?: return false
    return compareVersions(remote, current) > 0
  }
}
