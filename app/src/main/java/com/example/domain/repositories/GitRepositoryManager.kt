package com.example.domain.repositories

import com.example.core.common.AppResult
import com.example.domain.models.DiffHunk
import com.example.domain.models.GitBlameLine
import com.example.domain.models.GitBranch
import com.example.domain.models.GitCommit
import com.example.domain.models.GitDiff
import com.example.domain.models.GitReflogEntry
import com.example.domain.models.GitRemote
import com.example.domain.models.GitStash
import com.example.domain.models.GitStatus
import com.example.domain.models.GitTag
import com.example.domain.models.MergeConflictFile
import com.example.domain.models.RebaseStep
import com.example.domain.models.ResetMode

data class GitCredentials(
  val username: String,
  val token: String,
)

data class GitAuthor(
  val name: String,
  val email: String,
)

/**
 * Engine-agnostic Git abstraction (Part 4 Section 9).
 * JGitRepositoryManager implements this today; any alternative engine (e.g. libgit2 JNI) can drop
 * in behind this boundary without touching domain or UI layers.
 */
interface GitRepositoryManager {
  suspend fun initialize(path: String, initialBranch: String = "main"): AppResult<Unit>

  suspend fun clone(
    url: String,
    path: String,
    credentials: GitCredentials? = null,
    branch: String? = null,
    onProgress: ((String, Int) -> Unit)? = null,
  ): AppResult<Unit>

  suspend fun validateRepository(path: String): AppResult<String>

  suspend fun status(repoPath: String): AppResult<GitStatus>

  suspend fun stage(repoPath: String, paths: List<String>): AppResult<Unit>

  suspend fun unstage(repoPath: String, paths: List<String>): AppResult<Unit>

  suspend fun stageHunk(repoPath: String, filePath: String, hunk: DiffHunk): AppResult<Unit>

  suspend fun undoChanges(repoPath: String, paths: List<String>): AppResult<Unit>

  suspend fun commit(
    repoPath: String,
    message: String,
    author: GitAuthor,
    amend: Boolean = false,
  ): AppResult<GitCommit>

  suspend fun push(
    repoPath: String,
    remote: String = "origin",
    branch: String? = null,
    credentials: GitCredentials? = null,
    force: Boolean = false,
  ): AppResult<Unit>

  suspend fun pull(
    repoPath: String,
    remote: String = "origin",
    branch: String? = null,
    credentials: GitCredentials? = null,
  ): AppResult<Unit>

  suspend fun fetch(
    repoPath: String,
    remote: String = "origin",
    credentials: GitCredentials? = null,
  ): AppResult<Unit>

  suspend fun listBranches(repoPath: String): AppResult<List<GitBranch>>

  suspend fun createBranch(
    repoPath: String,
    name: String,
    checkout: Boolean = true,
  ): AppResult<GitBranch>

  suspend fun checkout(repoPath: String, branchOrRef: String): AppResult<Unit>

  suspend fun deleteBranch(repoPath: String, name: String, force: Boolean = false): AppResult<Unit>

  suspend fun merge(repoPath: String, branchName: String): AppResult<MergeOutcome>

  suspend fun getConflicts(repoPath: String): AppResult<List<MergeConflictFile>>

  suspend fun resolveConflict(
    repoPath: String,
    filePath: String,
    resolvedContent: String,
  ): AppResult<Unit>

  suspend fun cherryPick(repoPath: String, commitSha: String): AppResult<GitCommit>

  suspend fun revertCommit(repoPath: String, commitSha: String): AppResult<GitCommit>

  suspend fun reset(repoPath: String, targetRef: String, mode: ResetMode): AppResult<Unit>

  suspend fun interactiveRebase(
    repoPath: String,
    upstreamSha: String,
    steps: List<RebaseStep>,
  ): AppResult<Unit>

  suspend fun getHistory(repoPath: String, limit: Int = 100): AppResult<List<GitCommit>>

  suspend fun getFileHistory(
    repoPath: String,
    filePath: String,
    limit: Int = 100,
  ): AppResult<List<GitCommit>>

  suspend fun blame(repoPath: String, filePath: String): AppResult<List<GitBlameLine>>

  suspend fun getReflog(repoPath: String, limit: Int = 50): AppResult<List<GitReflogEntry>>

  suspend fun stashList(repoPath: String): AppResult<List<GitStash>>

  suspend fun stashSave(
    repoPath: String,
    message: String? = null,
    includeUntracked: Boolean = true,
  ): AppResult<GitStash?>

  suspend fun stashApply(repoPath: String, index: Int = 0): AppResult<Unit>

  suspend fun stashPop(repoPath: String, index: Int = 0): AppResult<Unit>

  suspend fun stashDrop(repoPath: String, index: Int = 0): AppResult<Unit>

  /** Diff between two refs (tree-to-tree). A null/blank [fromRef] diffs against the empty tree. */
  suspend fun getDiffBetween(
    repoPath: String,
    fromRef: String?,
    toRef: String,
  ): AppResult<GitDiff>

  /** Diff of commits that would be pushed for [branch] (upstream..HEAD, or last commit). */
  suspend fun getPushDiff(repoPath: String, branch: String): AppResult<GitDiff>

  suspend fun getDiff(
    repoPath: String,
    path: String? = null,
    staged: Boolean = false,
  ): AppResult<GitDiff>

  suspend fun getCommitDiff(repoPath: String, commitSha: String): AppResult<GitDiff>

  suspend fun listRemotes(repoPath: String): AppResult<List<GitRemote>>

  suspend fun addRemote(repoPath: String, name: String, url: String): AppResult<Unit>

  suspend fun removeRemote(repoPath: String, name: String): AppResult<Unit>

  suspend fun listTags(repoPath: String): AppResult<List<GitTag>>

  suspend fun createTag(repoPath: String, name: String, message: String? = null): AppResult<GitTag>

  suspend fun getConfig(repoPath: String): AppResult<Map<String, String>>

  suspend fun setConfig(
    repoPath: String,
    section: String,
    subsection: String?,
    name: String,
    value: String,
  ): AppResult<Unit>
}

data class MergeOutcome(
  val merged: Boolean,
  val hasConflicts: Boolean,
  val conflictingPaths: List<String> = emptyList(),
  val summary: String,
)
