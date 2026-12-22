package com.example.data.github

import com.squareup.moshi.Json
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface GitHubAuthApi {
  @FormUrlEncoded
  @Headers("Accept: application/json")
  @POST("login/device/code")
  suspend fun requestDeviceCode(
    @Field("client_id") clientId: String,
    @Field("scope") scope: String = "repo read:user user:email workflow notifications",
  ): Response<DeviceCodeResponseDto>

  @FormUrlEncoded
  @Headers("Accept: application/json")
  @POST("login/oauth/access_token")
  suspend fun pollAccessToken(
    @Field("client_id") clientId: String,
    @Field("device_code") deviceCode: String,
    @Field("grant_type") grantType: String = "urn:ietf:params:oauth:grant-type:device_code",
  ): Response<DeviceTokenResponseDto>
}

interface GitHubApiService {
  @GET("user")
  suspend fun getCurrentUser(@Header("Authorization") auth: String): Response<GitHubUserDto>

  @GET("user/repos")
  suspend fun listUserRepositories(
    @Header("Authorization") auth: String,
    @Query("sort") sort: String = "updated",
    @Query("per_page") perPage: Int = 50,
    @Query("page") page: Int = 1,
  ): Response<List<GitHubRepoDto>>

  @GET("search/repositories")
  suspend fun searchRepositories(
    @Header("Authorization") auth: String?,
    @Query("q") query: String,
    @Query("per_page") perPage: Int = 30,
  ): Response<SearchReposResponseDto>

  @GET("repos/{owner}/{repo}")
  suspend fun getRepository(
    @Header("Authorization") auth: String?,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
  ): Response<GitHubRepoDto>

  @POST("user/repos")
  suspend fun createRepository(
    @Header("Authorization") auth: String,
    @Body request: CreateRepoRequestDto,
  ): Response<GitHubRepoDto>

  @DELETE("repos/{owner}/{repo}")
  suspend fun deleteRepository(
    @Header("Authorization") auth: String,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
  ): Response<Unit>

  @GET("repos/{owner}/{repo}/branches")
  suspend fun listBranches(
    @Header("Authorization") auth: String?,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Query("per_page") perPage: Int = 100,
  ): Response<List<BranchDto>>

  @GET("repos/{owner}/{repo}/tags")
  suspend fun listTags(
    @Header("Authorization") auth: String?,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Query("per_page") perPage: Int = 100,
  ): Response<List<TagDto>>

  @GET("repos/{owner}/{repo}/releases")
  suspend fun listReleases(
    @Header("Authorization") auth: String?,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Query("per_page") perPage: Int = 30,
  ): Response<List<ReleaseDto>>

  @GET("repos/{owner}/{repo}/contributors")
  suspend fun listContributors(
    @Header("Authorization") auth: String?,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Query("per_page") perPage: Int = 30,
  ): Response<List<ContributorDto>>

  @GET("repos/{owner}/{repo}/pulls")
  suspend fun listPullRequests(
    @Header("Authorization") auth: String?,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Query("state") state: String = "all",
    @Query("per_page") perPage: Int = 30,
  ): Response<List<PullRequestDto>>

  @POST("repos/{owner}/{repo}/pulls")
  suspend fun createPullRequest(
    @Header("Authorization") auth: String,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Body body: CreatePullRequestDto,
  ): Response<PullRequestDto>

  @GET("repos/{owner}/{repo}/issues")
  suspend fun listIssues(
    @Header("Authorization") auth: String?,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Query("state") state: String = "open",
    @Query("per_page") perPage: Int = 30,
  ): Response<List<IssueDto>>

  @POST("repos/{owner}/{repo}/issues")
  suspend fun createIssue(
    @Header("Authorization") auth: String,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Body body: CreateIssueDto,
  ): Response<IssueDto>

  @GET("repos/{owner}/{repo}/actions/runs")
  suspend fun listWorkflowRuns(
    @Header("Authorization") auth: String?,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Query("per_page") perPage: Int = 20,
  ): Response<WorkflowRunsResponseDto>

  @GET("repos/{owner}/{repo}/actions/runs/{runId}/jobs")
  suspend fun listWorkflowJobs(
    @Header("Authorization") auth: String?,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Path("runId") runId: Long,
  ): Response<WorkflowJobsResponseDto>

  @GET("notifications")
  suspend fun listNotifications(
    @Header("Authorization") auth: String,
    @Query("per_page") perPage: Int = 30,
  ): Response<List<NotificationDto>>

  @GET("repos/{owner}/{repo}/actions/jobs/{jobId}/logs")
  suspend fun getJobLogs(
    @Header("Authorization") auth: String?,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Path("jobId") jobId: Long,
  ): Response<ResponseBody>
}

data class DeviceCodeResponseDto(
  @Json(name = "device_code") val deviceCode: String,
  @Json(name = "user_code") val userCode: String,
  @Json(name = "verification_uri") val verificationUri: String,
  @Json(name = "expires_in") val expiresIn: Int,
  val interval: Int = 5,
)

data class DeviceTokenResponseDto(
  @Json(name = "access_token") val accessToken: String? = null,
  val error: String? = null,
  @Json(name = "error_description") val errorDescription: String? = null,
)

data class GitHubUserDto(
  val id: Long,
  val login: String,
  val name: String? = null,
  val email: String? = null,
  @Json(name = "avatar_url") val avatarUrl: String? = null,
)

data class GitHubRepoDto(
  val id: Long,
  val name: String,
  @Json(name = "full_name") val fullName: String,
  val owner: GitHubOwnerDto,
  val description: String? = null,
  @Json(name = "private") val isPrivate: Boolean = false,
  @Json(name = "default_branch") val defaultBranch: String = "main",
  @Json(name = "clone_url") val cloneUrl: String,
  @Json(name = "html_url") val htmlUrl: String,
  @Json(name = "stargazers_count") val stargazersCount: Int = 0,
  @Json(name = "forks_count") val forksCount: Int = 0,
  @Json(name = "open_issues_count") val openIssuesCount: Int = 0,
  val language: String? = null,
  @Json(name = "updated_at") val updatedAt: String = "",
)

data class GitHubOwnerDto(
  val login: String,
  @Json(name = "avatar_url") val avatarUrl: String? = null,
)

data class SearchReposResponseDto(
  val items: List<GitHubRepoDto> = emptyList(),
)

data class CreateRepoRequestDto(
  val name: String,
  val description: String,
  @Json(name = "private") val isPrivate: Boolean,
  @Json(name = "auto_init") val autoInit: Boolean,
  @Json(name = "gitignore_template") val gitignoreTemplate: String? = null,
  @Json(name = "license_template") val licenseTemplate: String? = null,
)

data class BranchDto(val name: String)

data class TagDto(val name: String)

data class ReleaseDto(
  val id: Long,
  @Json(name = "tag_name") val tagName: String,
  val name: String? = null,
  val body: String? = null,
  val draft: Boolean = false,
  val prerelease: Boolean = false,
  @Json(name = "published_at") val publishedAt: String? = null,
  @Json(name = "html_url") val htmlUrl: String = "",
)

data class ContributorDto(
  val login: String,
  @Json(name = "avatar_url") val avatarUrl: String? = null,
  val contributions: Int = 0,
)

data class PullRequestDto(
  val id: Long,
  val number: Int,
  val title: String,
  val body: String? = null,
  val state: String,
  val user: GitHubOwnerDto,
  val head: BranchRefDto,
  val base: BranchRefDto,
  @Json(name = "html_url") val htmlUrl: String = "",
  @Json(name = "created_at") val createdAt: String = "",
  @Json(name = "updated_at") val updatedAt: String = "",
  val draft: Boolean = false,
  val additions: Int = 0,
  val deletions: Int = 0,
)

data class BranchRefDto(val ref: String)

data class CreatePullRequestDto(
  val title: String,
  val body: String,
  val head: String,
  val base: String,
)

data class IssueDto(
  val id: Long,
  val number: Int,
  val title: String,
  val body: String? = null,
  val state: String,
  val user: GitHubOwnerDto,
  val labels: List<LabelDto> = emptyList(),
  val comments: Int = 0,
  @Json(name = "created_at") val createdAt: String = "",
  @Json(name = "html_url") val htmlUrl: String = "",
  @Json(name = "pull_request") val pullRequest: Any? = null,
)

data class LabelDto(val name: String)

data class CreateIssueDto(val title: String, val body: String)

data class WorkflowRunsResponseDto(
  @Json(name = "workflow_runs") val workflowRuns: List<WorkflowRunDto> = emptyList(),
)

data class WorkflowRunDto(
  val id: Long,
  val name: String? = null,
  val status: String? = null,
  val conclusion: String? = null,
  @Json(name = "head_branch") val headBranch: String? = null,
  val event: String? = null,
  @Json(name = "head_sha") val headSha: String? = null,
  @Json(name = "created_at") val createdAt: String? = null,
  @Json(name = "html_url") val htmlUrl: String? = null,
  @Json(name = "logs_url") val logsUrl: String? = null,
)

data class WorkflowJobsResponseDto(
  val jobs: List<WorkflowJobDto> = emptyList(),
)

data class WorkflowJobDto(
  val id: Long,
  val name: String,
  val status: String,
  val conclusion: String? = null,
  val steps: List<WorkflowStepDto> = emptyList(),
)

data class WorkflowStepDto(
  val name: String,
  val status: String,
  val conclusion: String? = null,
  val number: Int = 0,
)

data class NotificationDto(
  val id: String,
  val reason: String,
  val unread: Boolean,
  @Json(name = "updated_at") val updatedAt: String,
  val subject: NotificationSubjectDto,
  val repository: NotificationRepoDto,
)

data class NotificationSubjectDto(val title: String, val type: String)

data class NotificationRepoDto(@Json(name = "full_name") val fullName: String)
