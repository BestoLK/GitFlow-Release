package com.example.data.github

import com.example.core.common.AppDispatchers
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import com.example.domain.models.AuthType
import com.example.domain.models.CreateGitHubRepoRequest
import com.example.domain.models.DeviceCodePrompt
import com.example.domain.models.GitAccount
import com.example.domain.models.GitHubContributor
import com.example.domain.models.GitHubNotification
import com.example.domain.models.GitHubRelease
import com.example.domain.models.GitHubRepo
import com.example.domain.models.Issue
import com.example.domain.models.PullRequest
import com.example.domain.models.WorkflowRun
import com.example.domain.repositories.GitHubRepository
import java.util.UUID
import kotlinx.coroutines.withContext
import retrofit2.Response

class GitHubRepositoryImpl(
  private val api: GitHubApiService,
  private val authApi: GitHubAuthApi,
  private val dispatchers: AppDispatchers,
) : GitHubRepository {

  override suspend fun verifyPersonalAccessToken(token: String): AppResult<GitAccount> =
    withContext(dispatchers.io) {
      safeCall("Verify GitHub token") {
        val resp = api.getCurrentUser(bearer(token))
        val dto = resp.requireBody("Verify GitHub token")
        GitAccount(
          id = UUID.randomUUID().toString(),
          username = dto.login,
          displayName = dto.name?.takeIf { it.isNotBlank() } ?: dto.login,
          email = dto.email?.takeIf { it.isNotBlank() } ?: "${dto.login}@users.noreply.github.com",
          avatarUrl = dto.avatarUrl,
          host = "github.com",
          authType = AuthType.PAT,
          isActive = true,
        )
      }
    }

  override suspend fun startOAuthDeviceFlow(clientId: String): AppResult<DeviceCodePrompt> =
    withContext(dispatchers.io) {
      safeCall("Start GitHub Device Flow") {
        require(clientId.isNotBlank()) {
          "Enter your GitHub OAuth App Client ID in Settings to use Device Flow."
        }
        val resp = authApi.requestDeviceCode(clientId = clientId.trim())
        val dto = resp.requireBody("Start GitHub Device Flow")
        DeviceCodePrompt(
          deviceCode = dto.deviceCode,
          userCode = dto.userCode,
          verificationUri = dto.verificationUri,
          expiresInSeconds = dto.expiresIn,
          intervalSeconds = dto.interval,
        )
      }
    }

  override suspend fun pollOAuthDeviceToken(
    clientId: String,
    deviceCode: String,
  ): AppResult<String?> =
    withContext(dispatchers.io) {
      safeCall("Complete GitHub Device Flow") {
        val resp = authApi.pollAccessToken(clientId = clientId.trim(), deviceCode = deviceCode)
        val dto = resp.requireBody("Complete GitHub Device Flow")
        when {
          !dto.accessToken.isNullOrBlank() -> dto.accessToken
          dto.error == "authorization_pending" || dto.error == "slow_down" -> null
          !dto.error.isNullOrBlank() ->
            error(dto.errorDescription ?: "GitHub authorization failed: ${dto.error}")
          else -> null
        }
      }
    }

  override suspend fun listUserRepositories(token: String, page: Int): AppResult<List<GitHubRepo>> =
    withContext(dispatchers.io) {
      safeCall("List repositories") {
        api.listUserRepositories(bearer(token), page = page).requireBody("List repositories").map {
          it.toDomain()
        }
      }
    }

  override suspend fun searchRepositories(
    token: String?,
    query: String,
  ): AppResult<List<GitHubRepo>> =
    withContext(dispatchers.io) {
      safeCall("Search repositories") {
        api.searchRepositories(optionalBearer(token), query).requireBody("Search repositories").items.map {
          it.toDomain()
        }
      }
    }

  override suspend fun getRepositoryDetails(
    token: String?,
    owner: String,
    repo: String,
  ): AppResult<GitHubRepo> =
    withContext(dispatchers.io) {
      safeCall("Load repository details") {
        api.getRepository(optionalBearer(token), owner, repo).requireBody("Load repository details").toDomain()
      }
    }

  override suspend fun createRepository(
    token: String,
    request: CreateGitHubRepoRequest,
  ): AppResult<GitHubRepo> =
    withContext(dispatchers.io) {
      safeCall("Create GitHub repository") {
        api
          .createRepository(
            bearer(token),
            CreateRepoRequestDto(
              name = request.name.trim(),
              description = request.description.trim(),
              isPrivate = request.isPrivate,
              autoInit = request.autoInit,
              gitignoreTemplate = request.gitignoreTemplate?.takeIf { it.isNotBlank() },
              licenseTemplate = request.licenseTemplate?.takeIf { it.isNotBlank() },
            ),
          )
          .requireBody("Create GitHub repository")
          .toDomain()
      }
    }

  override suspend fun deleteRepository(
    token: String,
    owner: String,
    repo: String,
  ): AppResult<Unit> =
    withContext(dispatchers.io) {
      safeCall("Delete GitHub repository") {
        val resp = api.deleteRepository(bearer(token), owner, repo)
        if (!resp.isSuccessful) {
          throwHttpError(resp, "Delete GitHub repository")
        }
        Unit
      }
    }

  override suspend fun listBranches(
    token: String?,
    owner: String,
    repo: String,
  ): AppResult<List<String>> =
    withContext(dispatchers.io) {
      safeCall("List GitHub branches") {
        api.listBranches(optionalBearer(token), owner, repo).requireBody("List GitHub branches").map {
          it.name
        }
      }
    }

  override suspend fun listTags(
    token: String?,
    owner: String,
    repo: String,
  ): AppResult<List<String>> =
    withContext(dispatchers.io) {
      safeCall("List GitHub tags") {
        api.listTags(optionalBearer(token), owner, repo).requireBody("List GitHub tags").map { it.name }
      }
    }

  override suspend fun listReleases(
    token: String?,
    owner: String,
    repo: String,
  ): AppResult<List<GitHubRelease>> =
    withContext(dispatchers.io) {
      safeCall("List releases") {
        api.listReleases(optionalBearer(token), owner, repo).requireBody("List releases").map {
          GitHubRelease(
            id = it.id,
            tagName = it.tagName,
            name = it.name?.takeIf { n -> n.isNotBlank() } ?: it.tagName,
            body = it.body.orEmpty(),
            isDraft = it.draft,
            isPrerelease = it.prerelease,
            publishedAt = it.publishedAt.orEmpty(),
            htmlUrl = it.htmlUrl,
          )
        }
      }
    }

  override suspend fun listContributors(
    token: String?,
    owner: String,
    repo: String,
  ): AppResult<List<GitHubContributor>> =
    withContext(dispatchers.io) {
      safeCall("List contributors") {
        api
          .listContributors(optionalBearer(token), owner, repo)
          .requireBody("List contributors")
          .map { GitHubContributor(it.login, it.avatarUrl, it.contributions) }
      }
    }

  override suspend fun listPullRequests(
    token: String?,
    owner: String,
    repo: String,
  ): AppResult<List<PullRequest>> =
    withContext(dispatchers.io) {
      safeCall("List pull requests") {
        api
          .listPullRequests(optionalBearer(token), owner, repo)
          .requireBody("List pull requests")
          .map {
            PullRequest(
              id = it.id,
              number = it.number,
              title = it.title,
              body = it.body.orEmpty(),
              state = it.state,
              authorLogin = it.user.login,
              headBranch = it.head.ref,
              baseBranch = it.base.ref,
              htmlUrl = it.htmlUrl,
              createdAt = it.createdAt,
              updatedAt = it.updatedAt,
              isDraft = it.draft,
              additions = it.additions,
              deletions = it.deletions,
            )
          }
      }
    }

  override suspend fun createPullRequest(
    token: String,
    owner: String,
    repo: String,
    title: String,
    body: String,
    head: String,
    base: String,
  ): AppResult<PullRequest> =
    withContext(dispatchers.io) {
      safeCall("Create pull request") {
        val dto =
          api
            .createPullRequest(
              bearer(token),
              owner,
              repo,
              CreatePullRequestDto(title = title, body = body, head = head, base = base),
            )
            .requireBody("Create pull request")
        PullRequest(
          id = dto.id,
          number = dto.number,
          title = dto.title,
          body = dto.body.orEmpty(),
          state = dto.state,
          authorLogin = dto.user.login,
          headBranch = dto.head.ref,
          baseBranch = dto.base.ref,
          htmlUrl = dto.htmlUrl,
          createdAt = dto.createdAt,
          updatedAt = dto.updatedAt,
          isDraft = dto.draft,
        )
      }
    }

  override suspend fun listIssues(
    token: String?,
    owner: String,
    repo: String,
  ): AppResult<List<Issue>> =
    withContext(dispatchers.io) {
      safeCall("List issues") {
        api
          .listIssues(optionalBearer(token), owner, repo)
          .requireBody("List issues")
          .filter { it.pullRequest == null }
          .map {
            Issue(
              id = it.id,
              number = it.number,
              title = it.title,
              body = it.body.orEmpty(),
              state = it.state,
              authorLogin = it.user.login,
              labels = it.labels.map { l -> l.name },
              commentsCount = it.comments,
              createdAt = it.createdAt,
              htmlUrl = it.htmlUrl,
            )
          }
      }
    }

  override suspend fun createIssue(
    token: String,
    owner: String,
    repo: String,
    title: String,
    body: String,
  ): AppResult<Issue> =
    withContext(dispatchers.io) {
      safeCall("Create issue") {
        val dto =
          api
            .createIssue(bearer(token), owner, repo, CreateIssueDto(title, body))
            .requireBody("Create issue")
        Issue(
          id = dto.id,
          number = dto.number,
          title = dto.title,
          body = dto.body.orEmpty(),
          state = dto.state,
          authorLogin = dto.user.login,
          labels = dto.labels.map { it.name },
          commentsCount = dto.comments,
          createdAt = dto.createdAt,
          htmlUrl = dto.htmlUrl,
        )
      }
    }

  override suspend fun listWorkflowRuns(
    token: String?,
    owner: String,
    repo: String,
  ): AppResult<List<WorkflowRun>> =
    withContext(dispatchers.io) {
      safeCall("List GitHub Actions runs") {
        api
          .listWorkflowRuns(optionalBearer(token), owner, repo)
          .requireBody("List GitHub Actions runs")
          .workflowRuns
          .map {
            WorkflowRun(
              id = it.id,
              name = it.name ?: "Workflow",
              status = it.status ?: "unknown",
              conclusion = it.conclusion,
              branch = it.headBranch.orEmpty(),
              event = it.event.orEmpty(),
              commitSha = it.headSha.orEmpty(),
              createdAt = it.createdAt.orEmpty(),
              htmlUrl = it.htmlUrl.orEmpty(),
              logsUrl = it.logsUrl.orEmpty(),
            )
          }
      }
    }

  override suspend fun getWorkflowRunLogsSnippet(
    token: String?,
    owner: String,
    repo: String,
    runId: Long,
  ): AppResult<String> =
    withContext(dispatchers.io) {
      safeCall("Load workflow logs") {
        val jobs =
          api
            .listWorkflowJobs(optionalBearer(token), owner, repo, runId)
            .requireBody("Load workflow logs")
            .jobs
        if (jobs.isEmpty()) return@safeCall "No workflow jobs recorded for run #$runId."
        buildString {
          for (job in jobs) {
            appendLine("Job: ${job.name} [${job.status} / ${job.conclusion ?: "running"}]")
            for (step in job.steps) {
              appendLine("  ${step.number}. ${step.name} -> ${step.conclusion ?: step.status}")
            }
            val rawLogs =
              runCatching {
                api.getJobLogs(optionalBearer(token), owner, repo, job.id).body()?.string()
              }.getOrNull()
            if (!rawLogs.isNullOrBlank()) {
              appendLine("--- Tail Logs ---")
              appendLine(rawLogs.lines().takeLast(40).joinToString("\n"))
            }
          }
        }
      }
    }

  override suspend fun listNotifications(token: String): AppResult<List<GitHubNotification>> =
    withContext(dispatchers.io) {
      safeCall("List notifications") {
        api.listNotifications(bearer(token)).requireBody("List notifications").map {
          GitHubNotification(
            id = it.id,
            reason = it.reason,
            title = it.subject.title,
            type = it.subject.type,
            repoFullName = it.repository.fullName,
            unread = it.unread,
            updatedAt = it.updatedAt,
          )
        }
      }
    }

  private fun bearer(token: String): String = "Bearer ${token.trim()}"

  private fun optionalBearer(token: String?): String? =
    token?.takeIf { it.isNotBlank() }?.let { "Bearer ${it.trim()}" }

  private fun <T> Response<T>.requireBody(context: String): T {
    if (isSuccessful) {
      return body() ?: error("$context returned an empty response body.")
    }
    throwHttpError(this, context)
  }

  private fun <T> throwHttpError(resp: Response<T>, context: String): Nothing {
    val code = resp.code()
    val remaining = resp.headers()["X-RateLimit-Remaining"]
    val errText = runCatching { resp.errorBody()?.string() }.getOrNull().orEmpty()
    when (code) {
      401 -> error("401 Unauthorized: GitHub token expired or invalid.")
      403, 429 -> {
        if (remaining == "0" || errText.contains("rate limit", ignoreCase = true)) {
          error("403 GitHub API rate limit exceeded. Wait or authenticate with a token.")
        }
        error("403 Forbidden during $context: $errText")
      }
      404 -> error("404 Resource not found or insufficient repository permissions.")
      422 -> error("422 Validation failed: $errText")
      else -> error("HTTP $code during $context: $errText")
    }
  }

  private inline fun <T> safeCall(context: String, block: () -> T): AppResult<T> =
    runCatching { block() }.fold(
      onSuccess = { AppResult.Success(it) },
      onFailure = { AppResult.Failure(GitFlowError.fromThrowable(it, context)) },
    )

  private fun GitHubRepoDto.toDomain() =
    GitHubRepo(
      id = id,
      name = name,
      fullName = fullName,
      ownerLogin = owner.login,
      ownerAvatarUrl = owner.avatarUrl,
      description = description.orEmpty(),
      isPrivate = isPrivate,
      defaultBranch = defaultBranch,
      cloneUrl = cloneUrl,
      htmlUrl = htmlUrl,
      starsCount = stargazersCount,
      forksCount = forksCount,
      openIssuesCount = openIssuesCount,
      language = language,
      updatedAt = updatedAt,
    )
}
