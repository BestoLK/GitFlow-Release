package com.example.domain.repositories

import com.example.core.common.AppResult
import com.example.domain.models.AIConversation
import com.example.domain.models.AIMessage
import com.example.domain.models.AIProviderConfig
import com.example.domain.models.AppSettings
import com.example.domain.models.CreateGitHubRepoRequest
import com.example.domain.models.DeviceCodePrompt
import com.example.domain.models.GitAccount
import com.example.domain.models.GitHubContributor
import com.example.domain.models.GitHubNotification
import com.example.domain.models.GitHubRelease
import com.example.domain.models.GitHubRepo
import com.example.domain.models.Issue
import com.example.domain.models.PullRequest
import com.example.domain.models.Repository
import com.example.domain.models.UpdateCheckResult
import com.example.domain.models.UpdateReleaseInfo
import com.example.domain.models.WorkflowRun
import java.io.File
import kotlinx.coroutines.flow.Flow

interface RepositoryCatalogRepository {
  fun observeRepositories(): Flow<List<Repository>>

  suspend fun getRepository(id: String): Repository?

  suspend fun upsertRepository(repo: Repository)

  suspend fun deleteRepository(id: String)

  suspend fun markOpened(id: String)
}

interface AccountRepository {
  fun observeAccounts(): Flow<List<GitAccount>>

  suspend fun getActiveAccount(): GitAccount?

  suspend fun getActiveCredentials(): GitCredentials?

  suspend fun getTokenForAccount(accountId: String): String?

  suspend fun saveAccount(account: GitAccount, token: String)

  suspend fun setActiveAccount(accountId: String)

  suspend fun removeAccount(accountId: String)
}

interface GitHubRepository {
  suspend fun verifyPersonalAccessToken(token: String): AppResult<GitAccount>

  suspend fun startOAuthDeviceFlow(clientId: String): AppResult<DeviceCodePrompt>

  suspend fun pollOAuthDeviceToken(clientId: String, deviceCode: String): AppResult<String?>

  suspend fun listUserRepositories(token: String, page: Int = 1): AppResult<List<GitHubRepo>>

  suspend fun searchRepositories(token: String?, query: String): AppResult<List<GitHubRepo>>

  suspend fun getRepositoryDetails(token: String?, owner: String, repo: String): AppResult<GitHubRepo>

  suspend fun createRepository(token: String, request: CreateGitHubRepoRequest): AppResult<GitHubRepo>

  suspend fun deleteRepository(token: String, owner: String, repo: String): AppResult<Unit>

  suspend fun listBranches(token: String?, owner: String, repo: String): AppResult<List<String>>

  suspend fun listTags(token: String?, owner: String, repo: String): AppResult<List<String>>

  suspend fun listReleases(token: String?, owner: String, repo: String): AppResult<List<GitHubRelease>>

  suspend fun listContributors(token: String?, owner: String, repo: String): AppResult<List<GitHubContributor>>

  suspend fun listPullRequests(token: String?, owner: String, repo: String): AppResult<List<PullRequest>>

  suspend fun createPullRequest(
    token: String,
    owner: String,
    repo: String,
    title: String,
    body: String,
    head: String,
    base: String,
  ): AppResult<PullRequest>

  suspend fun listIssues(token: String?, owner: String, repo: String): AppResult<List<Issue>>

  suspend fun createIssue(
    token: String,
    owner: String,
    repo: String,
    title: String,
    body: String,
  ): AppResult<Issue>

  suspend fun listWorkflowRuns(token: String?, owner: String, repo: String): AppResult<List<WorkflowRun>>

  suspend fun getWorkflowRunLogsSnippet(token: String?, owner: String, repo: String, runId: Long): AppResult<String>

  suspend fun listNotifications(token: String): AppResult<List<GitHubNotification>>
}

interface AIConfigRepository {
  fun observeProviders(): Flow<List<AIProviderConfig>>

  suspend fun getActiveProvider(): AIProviderConfig?

  suspend fun getApiKey(providerId: String): String?

  suspend fun saveProvider(config: AIProviderConfig, apiKey: String?)

  suspend fun setActiveProvider(providerId: String)

  suspend fun deleteProvider(providerId: String)

  fun observeConversations(repositoryId: String): Flow<List<AIConversation>>

  fun observeMessages(conversationId: String): Flow<List<AIMessage>>

  suspend fun getConversation(conversationId: String): AIConversation?

  suspend fun createConversation(repositoryId: String, title: String): AIConversation

  suspend fun renameConversation(conversationId: String, title: String)

  suspend fun deleteConversation(conversationId: String)

  suspend fun deleteConversationsForRepository(repositoryId: String)

  suspend fun saveMessage(message: AIMessage)
}

interface SettingsRepository {
  fun observeSettings(): Flow<AppSettings>

  suspend fun getSettings(): AppSettings

  suspend fun updateSettings(transform: (AppSettings) -> AppSettings)
}

interface UpdateRepository {
  suspend fun checkForUpdate(includePrereleases: Boolean = true): AppResult<UpdateCheckResult>

  /**
   * Downloads the APK, validates its size and SHA-256 digest, and verifies the package name,
   * signature, version code and minimum SDK before returning the local file.
   */
  suspend fun downloadApk(
    release: UpdateReleaseInfo,
    onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
  ): AppResult<File>

  /** Re-validates a previously downloaded file before handing it to the package installer. */
  suspend fun verifyDownloadedApk(file: File, release: UpdateReleaseInfo): AppResult<File>

  /** Returns an already downloaded, verified APK for [release], if one exists. */
  suspend fun findVerifiedDownload(release: UpdateReleaseInfo): File?

  suspend fun deleteDownloadedApk(file: File)
}
