package com.example.domain.models

data class GitHubRepo(
  val id: Long,
  val name: String,
  val fullName: String,
  val ownerLogin: String,
  val ownerAvatarUrl: String?,
  val description: String,
  val isPrivate: Boolean,
  val defaultBranch: String,
  val cloneUrl: String,
  val htmlUrl: String,
  val starsCount: Int,
  val forksCount: Int,
  val openIssuesCount: Int,
  val language: String?,
  val updatedAt: String,
)

data class CreateGitHubRepoRequest(
  val name: String,
  val description: String = "",
  val isPrivate: Boolean = true,
  val autoInit: Boolean = true,
  val gitignoreTemplate: String? = null,
  val licenseTemplate: String? = null,
)

data class PullRequest(
  val id: Long,
  val number: Int,
  val title: String,
  val body: String,
  val state: String,
  val authorLogin: String,
  val headBranch: String,
  val baseBranch: String,
  val htmlUrl: String,
  val createdAt: String,
  val updatedAt: String,
  val isDraft: Boolean = false,
  val additions: Int = 0,
  val deletions: Int = 0,
)

data class Issue(
  val id: Long,
  val number: Int,
  val title: String,
  val body: String,
  val state: String,
  val authorLogin: String,
  val labels: List<String> = emptyList(),
  val commentsCount: Int = 0,
  val createdAt: String,
  val htmlUrl: String,
)

data class GitHubRelease(
  val id: Long,
  val tagName: String,
  val name: String,
  val body: String,
  val isDraft: Boolean,
  val isPrerelease: Boolean,
  val publishedAt: String,
  val htmlUrl: String,
)

data class GitHubContributor(
  val login: String,
  val avatarUrl: String?,
  val contributions: Int,
)

data class WorkflowRun(
  val id: Long,
  val name: String,
  val status: String,
  val conclusion: String?,
  val branch: String,
  val event: String,
  val commitSha: String,
  val createdAt: String,
  val htmlUrl: String,
  val logsUrl: String,
)

data class GitHubNotification(
  val id: String,
  val reason: String,
  val title: String,
  val type: String,
  val repoFullName: String,
  val unread: Boolean,
  val updatedAt: String,
)

data class DeviceCodePrompt(
  val deviceCode: String,
  val userCode: String,
  val verificationUri: String,
  val expiresInSeconds: Int,
  val intervalSeconds: Int,
)
