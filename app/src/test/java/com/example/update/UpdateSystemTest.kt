package com.example.update

import com.example.core.common.AppDispatchers
import com.example.core.common.AppResult
import com.example.core.network.NetworkClientFactory
import com.example.data.update.UpdateApiClient
import com.example.data.update.UpdateVersionResolver
import com.example.domain.models.UpdateCheckFrequency
import com.example.domain.models.UpdateConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UpdateSystemTest {

  private lateinit var server: MockWebServer

  @Before
  fun setUp() {
    server = MockWebServer()
    server.start()
  }

  @After
  fun tearDown() {
    server.shutdown()
  }

  private fun config() =
    UpdateConfig(
      currentVersionCode = 10100,
      currentVersionName = "1.1.0",
      releaseApiUrl = server.url("/repos/BestoLK/GitFlow-Release/releases/latest").toString(),
      releasesApiUrl = server.url("/repos/BestoLK/GitFlow-Release/releases?per_page=30").toString(),
    )

  private fun client() =
    UpdateApiClient(
      okHttpClient = OkHttpClient.Builder().build(),
      moshi = NetworkClientFactory.createMoshi(),
      dispatchers = AppDispatchers(io = Dispatchers.IO, default = Dispatchers.Default),
    )

  @Test
  fun parsesSemanticVersionsAndVersionCodes() {
    val parsed = UpdateVersionResolver.parseSemanticVersion("v1.2.3")
    assertNotNull(parsed)
    assertEquals("1.2.3", parsed!!.toVersionName())
    assertEquals(10203, parsed.toVersionCode())
    assertEquals(10100, UpdateVersionResolver.parseSemanticVersion("1.1")!!.toVersionCode())
    assertNull(UpdateVersionResolver.parseSemanticVersion("nightly"))
    assertEquals(
      UpdateVersionResolver.ParsedVersion(2, 0, 1),
      UpdateVersionResolver.parseSemanticVersion("GitFlow v2.0.1 (build 4)"),
    )
  }

  @Test
  fun explicitVersionCodeOverridesSemanticFallback() {
    val body = "Notes\n\nversionCode: 20500\nminVersionCode: 10000"
    assertEquals(20500, UpdateVersionResolver.resolveVersionCode(body, "v1.2.0", "GitFlow 1.2.0"))
    assertEquals(10000, UpdateVersionResolver.minVersionCode(body))
    assertEquals(
      10200,
      UpdateVersionResolver.resolveVersionCode("No metadata here", "v1.2.0", "GitFlow 1.2.0"),
    )
    assertEquals(
      10200,
      UpdateVersionResolver.resolveVersionCode("No metadata here", "nightly", "Release v1.2.0"),
    )
    assertNull(UpdateVersionResolver.resolveVersionCode("none", "nightly", "nightly"))
  }

  @Test
  fun resolvesVersionNameFromTagOrReleaseName() {
    assertEquals("1.4.0", UpdateVersionResolver.resolveVersionName("v1.4.0", "GitFlow 1.4.0"))
    assertEquals("1.4.0", UpdateVersionResolver.resolveVersionName("nightly", "GitFlow 1.4.0"))
    assertEquals("Custom", UpdateVersionResolver.resolveVersionName("vCustom", ""))
  }

  @Test
  fun extractsAndNormalizesSha256() {
    val hex = "0123456789ABCDEF".repeat(4)
    assertEquals(hex.lowercase(), UpdateVersionResolver.normalizeSha256("sha256:$hex"))
    assertEquals(hex.lowercase(), UpdateVersionResolver.normalizeSha256(hex))
    assertNull(UpdateVersionResolver.normalizeSha256("sha256:not-a-hash"))

    assertEquals(
      hex.lowercase(),
      UpdateVersionResolver.resolveSha256("sha256:$hex", "body without hash"),
    )
    assertEquals(
      hex.lowercase(),
      UpdateVersionResolver.resolveSha256(null, "Highlights\nSHA-256: $hex\nMore notes"),
    )
    assertEquals(
      hex.lowercase(),
      UpdateVersionResolver.resolveSha256(null, "Checksum $hex"),
    )
    assertNull(UpdateVersionResolver.resolveSha256(null, "No checksum here"))
  }

  @Test
  fun selectsVersionedApkAssetAndIgnoresArchivesAndInsecureUrls() {
    val assets =
      listOf(
        UpdateVersionResolver.UpdateAssetCandidate(
          name = "Source code (zip)",
          sizeBytes = 100,
          downloadUrl = "https://github.com/a/b/archive/v1.1.0.zip",
        ),
        UpdateVersionResolver.UpdateAssetCandidate(
          name = "GitFlow-debug.apk",
          sizeBytes = 900,
          downloadUrl = "http://example.com/GitFlow-debug.apk",
        ),
        UpdateVersionResolver.UpdateAssetCandidate(
          name = "GitFlow-v1.0.0.apk",
          sizeBytes = 800,
          downloadUrl = "https://example.com/GitFlow-v1.0.0.apk",
        ),
        UpdateVersionResolver.UpdateAssetCandidate(
          name = "GitFlow-v1.1.0.apk",
          sizeBytes = 500,
          downloadUrl = "https://example.com/GitFlow-v1.1.0.apk",
          digest = "sha256:${"a".repeat(64)}",
        ),
        UpdateVersionResolver.UpdateAssetCandidate(
          name = "GitFlow-debug-1.1.0.apk",
          sizeBytes = 400,
          downloadUrl = "https://example.com/GitFlow-debug-1.1.0.apk",
        ),
      )
    val selected = UpdateVersionResolver.selectApkAsset(assets, "1.1.0")
    assertEquals("GitFlow-v1.1.0.apk", selected?.name)
    assertNull(
      UpdateVersionResolver.selectApkAsset(
        listOf(
          UpdateVersionResolver.UpdateAssetCandidate(
            name = "GitFlow-v1.1.0.apk",
            sizeBytes = 0,
            downloadUrl = "https://example.com/GitFlow-v1.1.0.apk",
          )
        ),
        "1.1.0",
      )
    )
  }

  @Test
  fun comparesVersionsByVersionCodeThenSemanticFallback() {
    assertTrue(UpdateVersionResolver.isUpdateApplicable(10100, "1.1.0", 10101, "1.1.1"))
    assertFalse(UpdateVersionResolver.isUpdateApplicable(10100, "1.1.0", 10100, "1.1.0"))
    assertFalse(UpdateVersionResolver.isUpdateApplicable(10100, "1.1.0", 10099, "1.0.99"))
    assertTrue(UpdateVersionResolver.isUpdateApplicable(10100, "1.1.0", null, "1.2.0"))
    assertFalse(UpdateVersionResolver.isUpdateApplicable(10100, "1.1.0", null, "1.1.0"))
    assertFalse(UpdateVersionResolver.isUpdateApplicable(10100, "1.1.0", null, "nightly"))
  }

  @Test
  fun parsesLatestReleaseWithDigestFromGitHubApi() = runBlocking {
    val sha = "b".repeat(64)
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody(
          """
          {
            "id": 42,
            "tag_name": "v1.2.0",
            "name": "GitFlow v1.2.0",
            "body": "## What's new\n- Self updater\n",
            "draft": false,
            "prerelease": false,
            "published_at": "2026-12-22T10:00:00Z",
            "html_url": "https://github.com/BestoLK/GitFlow-Release/releases/tag/v1.2.0",
            "assets": [
              {
                "name": "GitFlow-v1.2.0.apk",
                "size": 12345678,
                "content_type": "application/vnd.android.package-archive",
                "digest": "sha256:$sha",
                "browser_download_url": "https://github.com/BestoLK/GitFlow-Release/releases/download/v1.2.0/GitFlow-v1.2.0.apk"
              },
              {
                "name": "source.zip",
                "size": 10,
                "browser_download_url": "https://github.com/BestoLK/GitFlow-Release/archive/v1.2.0.zip"
              }
            ]
          }
          """.trimIndent()
        )
    )

    val result = client().fetchLatestRelease(config())
    assertTrue(result is AppResult.Success)
    val release = (result as AppResult.Success).data
    assertEquals(10200, release.versionCode)
    assertEquals("1.2.0", release.versionName)
    assertEquals("GitFlow-v1.2.0.apk", release.apkAssetName)
    assertEquals(12345678L, release.apkSizeBytes)
    assertEquals(sha, release.sha256)
    assertTrue(release.changelog.contains("Self updater"))
    assertEquals("2026-12-22T10:00:00Z", release.publishedAt)
    val request = server.takeRequest()
    assertEquals("application/vnd.github+json", request.getHeader("Accept"))
    assertTrue(request.path!!.endsWith("/releases/latest"))
  }

  @Test
  fun reportsMissingReleaseAndMissingChecksum() = runBlocking {
    server.enqueue(MockResponse().setResponseCode(404).setBody("{}"))
    val notFound = client().fetchLatestRelease(config())
    assertTrue(notFound is AppResult.Failure)
    assertEquals("No Release Found", (notFound as AppResult.Failure).error.title)

    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setBody(
          """
          {
            "tag_name": "v1.2.0",
            "name": "GitFlow v1.2.0",
            "body": "No checksum published",
            "assets": [
              {
                "name": "GitFlow-v1.2.0.apk",
                "size": 100,
                "browser_download_url": "https://github.com/BestoLK/GitFlow-Release/releases/download/v1.2.0/GitFlow-v1.2.0.apk"
              }
            ]
          }
          """.trimIndent()
        )
    )
    val missingSha = client().fetchLatestRelease(config())
    assertTrue(missingSha is AppResult.Failure)
    assertEquals("Release Checksum Missing", (missingSha as AppResult.Failure).error.title)

    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setBody(
          """
          {
            "tag_name": "v1.2.0",
            "name": "GitFlow v1.2.0",
            "body": "No apk yet",
            "assets": []
          }
          """.trimIndent()
        )
    )
    val missingApk = client().fetchLatestRelease(config())
    assertTrue(missingApk is AppResult.Failure)
    assertEquals("No APK Asset Found", (missingApk as AppResult.Failure).error.title)
  }

  @Test
  fun betaChannelSelectsHighestPrereleaseFromReleasesList() = runBlocking {
    val stableSha = "c".repeat(64)
    val preSha = "d".repeat(64)
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setBody(
          """
          [
            {
              "tag_name": "v1.2.0",
              "name": "GitFlow v1.2.0",
              "body": "versionCode: 10200\nSHA-256: $stableSha",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-12-01T10:00:00Z",
              "assets": [
                {
                  "name": "GitFlow-v1.2.0.apk",
                  "size": 100,
                  "digest": "sha256:$stableSha",
                  "browser_download_url": "https://github.com/BestoLK/GitFlow-Release/releases/download/v1.2.0/GitFlow-v1.2.0.apk"
                }
              ]
            },
            {
              "tag_name": "v1.3.0-beta.1",
              "name": "GitFlow v1.3.0-beta.1",
              "body": "versionCode: 10300\nSHA-256: $preSha",
              "draft": false,
              "prerelease": true,
              "published_at": "2026-12-20T10:00:00Z",
              "assets": [
                {
                  "name": "GitFlow-v1.3.0-beta.1.apk",
                  "size": 110,
                  "digest": "sha256:$preSha",
                  "browser_download_url": "https://github.com/BestoLK/GitFlow-Release/releases/download/v1.3.0-beta.1/GitFlow-v1.3.0-beta.1.apk"
                }
              ]
            }
          ]
          """.trimIndent()
        )
    )
    val result = client().fetchLatestRelease(config(), includePrereleases = true)
    assertTrue(result is AppResult.Success)
    val release = (result as AppResult.Success).data
    assertEquals(10300, release.versionCode)
    assertTrue(release.isPrerelease)
    assertEquals("GitFlow-v1.3.0-beta.1.apk", release.apkAssetName)
    assertTrue(server.takeRequest().path!!.contains("/releases?"))
  }

  @Test
  fun betaChannelSkipsPrereleaseWithoutAsset() = runBlocking {
    val stableSha = "e".repeat(64)
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setBody(
          """
          [
            {
              "tag_name": "v1.4.0-beta.1",
              "name": "GitFlow v1.4.0-beta.1",
              "body": "versionCode: 10400",
              "prerelease": true,
              "assets": []
            },
            {
              "tag_name": "v1.2.0",
              "name": "GitFlow v1.2.0",
              "body": "versionCode: 10200\nSHA-256: $stableSha",
              "prerelease": false,
              "assets": [
                {
                  "name": "GitFlow-v1.2.0.apk",
                  "size": 100,
                  "digest": "sha256:$stableSha",
                  "browser_download_url": "https://github.com/BestoLK/GitFlow-Release/releases/download/v1.2.0/GitFlow-v1.2.0.apk"
                }
              ]
            }
          ]
          """.trimIndent()
        )
    )
    val result = client().fetchLatestRelease(config(), includePrereleases = true)
    assertTrue(result is AppResult.Success)
    val release = (result as AppResult.Success).data
    assertEquals(10200, release.versionCode)
    assertFalse(release.isPrerelease)
  }

  @Test
  fun checkFrequencyFallsBackToDaily() {
    assertEquals(UpdateCheckFrequency.DAILY, UpdateCheckFrequency.fromHours(24))
    assertEquals(UpdateCheckFrequency.DAILY, UpdateCheckFrequency.fromHours(999))
    assertEquals(UpdateCheckFrequency.EVERY_6_HOURS, UpdateCheckFrequency.fromHours(6))
  }
}
