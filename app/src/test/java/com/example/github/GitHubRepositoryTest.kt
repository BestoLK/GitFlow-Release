package com.example.github

import com.example.core.common.AppDispatchers
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import com.example.core.network.NetworkClientFactory
import com.example.data.github.GitHubApiService
import com.example.data.github.GitHubAuthApi
import com.example.data.github.GitHubRepositoryImpl
import com.example.domain.models.CreateGitHubRepoRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GitHubRepositoryTest {

  private lateinit var server: MockWebServer
  private lateinit var repo: GitHubRepositoryImpl

  @Before
  fun setup() {
    server = MockWebServer()
    server.start()
    val client = NetworkClientFactory.createOkHttpClient()
    val moshi = NetworkClientFactory.createMoshi()
    val retrofit = NetworkClientFactory.createRetrofit(server.url("/").toString(), client, moshi)
    repo =
      GitHubRepositoryImpl(
        api = retrofit.create(GitHubApiService::class.java),
        authApi = retrofit.create(GitHubAuthApi::class.java),
        dispatchers = AppDispatchers(Dispatchers.IO, Dispatchers.Default, Dispatchers.Unconfined),
      )
  }

  @After
  fun tearDown() {
    server.shutdown()
  }

  @Test
  fun `verify PAT, OAuth device flow, list and create repos`() = runTest {
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setBody("""{"id":1,"login":"octocat","name":"The Octocat","email":"octo@github.com"}""")
    )
    val acctRes = repo.verifyPersonalAccessToken("ghp_test_token")
    assertTrue(acctRes is AppResult.Success)
    assertEquals("octocat", (acctRes as AppResult.Success).data.username)

    // Device flow start + pending + success
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setBody("""{"device_code":"dc_1","user_code":"ABCD-1234","verification_uri":"https://github.com/login/device","expires_in":900,"interval":5}""")
    )
    val prompt = (repo.startOAuthDeviceFlow("client_123") as AppResult.Success).data
    assertEquals("ABCD-1234", prompt.userCode)

    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"error":"authorization_pending"}"""))
    val pending = (repo.pollOAuthDeviceToken("client_123", prompt.deviceCode) as AppResult.Success).data
    assertNull(pending)

    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"access_token":"gho_final_tok"}"""))
    val token = (repo.pollOAuthDeviceToken("client_123", prompt.deviceCode) as AppResult.Success).data
    assertEquals("gho_final_tok", token)

    // Create repository
    server.enqueue(
      MockResponse()
        .setResponseCode(201)
        .setBody("""{"id":99,"name":"gitflow-demo","full_name":"octocat/gitflow-demo","owner":{"login":"octocat"},"private":true,"default_branch":"main","clone_url":"https://github.com/octocat/gitflow-demo.git","html_url":"https://github.com/octocat/gitflow-demo"}""")
    )
    val created =
      repo.createRepository(
        "gho_final_tok",
        CreateGitHubRepoRequest(name = "gitflow-demo", description = "Test", isPrivate = true),
      )
    assertTrue(created is AppResult.Success)
    assertEquals("octocat/gitflow-demo", (created as AppResult.Success).data.fullName)
  }

  @Test
  fun `handles 401 unauthorized and 403 rate limit gracefully`() = runTest {
    server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"Bad credentials"}"""))
    val authErr = repo.verifyPersonalAccessToken("bad_token")
    assertTrue(authErr is AppResult.Failure)
    assertEquals(
      GitFlowError.RecoveryAction.REAUTHENTICATE_GITHUB,
      (authErr as AppResult.Failure).error.recoveryAction,
    )

    server.enqueue(
      MockResponse()
        .setResponseCode(403)
        .addHeader("X-RateLimit-Remaining", "0")
        .setBody("""{"message":"API rate limit exceeded"}""")
    )
    val rateErr = repo.searchRepositories(null, "android git")
    assertTrue(rateErr is AppResult.Failure)
    assertTrue((rateErr as AppResult.Failure).error.title.contains("Rate Limit"))
  }
}
