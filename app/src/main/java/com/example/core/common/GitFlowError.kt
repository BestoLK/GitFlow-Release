package com.example.core.common

/**
 * User-friendly, actionable error representations so Easy Mode users never see raw Git stack traces.
 */
data class GitFlowError(
  val title: String,
  val message: String,
  val recoveryHint: String? = null,
  val recoveryAction: RecoveryAction? = null,
  val technicalDetail: String? = null,
) {
  enum class RecoveryAction {
    PULL_AND_RETRY,
    REAUTHENTICATE_GITHUB,
    RESOLVE_CONFLICTS,
    CONFIGURE_AUTHOR,
    RETRY,
  }

  companion object {
    fun fromThrowable(throwable: Throwable, context: String = "Operation"): GitFlowError {
      val raw = throwable.message.orEmpty()
      val lower = raw.lowercase()
      return when {
        lower.contains("no_remote_configured") || lower.contains("invalid remote") ->
          GitFlowError(
            title = "No Remote Configured",
            message = "This repository does not have a remote URL configured yet.",
            recoveryHint = "Open the repository's Config tab and add an 'origin' HTTPS GitHub URL.",
            recoveryAction = GitFlowError.RecoveryAction.RETRY,
            technicalDetail = raw,
          )
        lower.contains("unborn_head") ->
          GitFlowError(
            title = "Nothing to Push Yet",
            message = "Create at least one commit before pushing to a remote repository.",
            recoveryHint = "Stage your files and commit them first, then push.",
            technicalDetail = raw,
          )
        lower.contains("rejected_nonfastforward") ||
          lower.contains("non-fast-forward") ||
          lower.contains("rejected") && lower.contains("fetch first") ->
          GitFlowError(
            title = "Push Rejected",
            message = "Push failed because the remote repository contains commits that are not present locally.",
            recoveryHint = "Pull remote changes first to merge them with your work, then push again.",
            recoveryAction = RecoveryAction.PULL_AND_RETRY,
            technicalDetail = raw,
          )
        lower.contains("not authorized") ||
          lower.contains("401") ||
          lower.contains("authentication") ||
          lower.contains("credentials") ->
          GitFlowError(
            title = "Authentication Required",
            message = "GitHub could not verify your credentials or your access token has expired.",
            recoveryHint = "Reconnect your GitHub account or update your Personal Access Token in Settings.",
            recoveryAction = RecoveryAction.REAUTHENTICATE_GITHUB,
            technicalDetail = raw,
          )
        lower.contains("conflict") ->
          GitFlowError(
            title = "Merge Conflict Detected",
            message = "Some files were modified in both branches and need your decision before committing.",
            recoveryHint = "Open the Conflict Resolver to choose local, remote, or combined changes.",
            recoveryAction = RecoveryAction.RESOLVE_CONFLICTS,
            technicalDetail = raw,
          )
        lower.contains("unknownhost") ||
          lower.contains("unable to resolve host") ||
          lower.contains("timeout") ||
          lower.contains("failed to connect") ->
          GitFlowError(
            title = "Network Unavailable",
            message = "$context could not reach the remote server. Your local repository remains safe on device.",
            recoveryHint = "Check your internet connection and retry when back online.",
            recoveryAction = RecoveryAction.RETRY,
            technicalDetail = raw,
          )
        lower.contains("rate limit") || lower.contains("403") ->
          GitFlowError(
            title = "GitHub Access Denied or Rate Limited",
            message = "GitHub rejected the request (missing repo write permission, invalid token scope, or rate limit).",
            recoveryHint = "Verify your token has repository write access (repo scope) in Settings, or wait if rate limited.",
            recoveryAction = RecoveryAction.REAUTHENTICATE_GITHUB,
            technicalDetail = raw,
          )
        lower.contains("author") || lower.contains("committer") || lower.contains("identity") ->
          GitFlowError(
            title = "Git Author Missing",
            message = "Commits require a display name and email address.",
            recoveryHint = "Set your Git author name and email in Settings.",
            recoveryAction = RecoveryAction.CONFIGURE_AUTHOR,
            technicalDetail = raw,
          )
        else ->
          GitFlowError(
            title = "$context Failed",
            message = raw.ifBlank { "An unexpected error occurred while performing $context." },
            recoveryAction = RecoveryAction.RETRY,
            technicalDetail = raw,
          )
      }
    }
  }
}

sealed interface AppResult<out T> {
  data class Success<T>(val data: T) : AppResult<T>

  data class Failure(val error: GitFlowError) : AppResult<Nothing>
}
