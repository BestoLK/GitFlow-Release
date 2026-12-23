package com.example.domain.models

enum class SyncState {
  CLEAN,
  AHEAD,
  BEHIND,
  DIVERGED,
  LOCAL_CHANGES,
  CONFLICT,
  LOCAL_ONLY,
}

data class Repository(
  val id: String,
  val name: String,
  val localPath: String,
  val remoteUrl: String? = null,
  val owner: String? = null,
  val defaultBranch: String = "main",
  val currentBranch: String = "main",
  val lastOpenedAt: Long = System.currentTimeMillis(),
  val lastSyncedAt: Long? = null,
  val isPrivate: Boolean = false,
  val description: String = "",
  val pendingChangesCount: Int = 0,
  val aheadCount: Int = 0,
  val behindCount: Int = 0,
  val syncState: SyncState = SyncState.LOCAL_ONLY,
)

enum class AuthType {
  PAT,
  OAUTH_DEVICE,
}

data class GitAccount(
  val id: String,
  val username: String,
  val displayName: String,
  val email: String,
  val avatarUrl: String? = null,
  val host: String = "github.com",
  val authType: AuthType = AuthType.PAT,
  val isActive: Boolean = false,
  val createdAt: Long = System.currentTimeMillis(),
)

data class GitRemote(
  val name: String,
  val fetchUrl: String,
  val pushUrl: String = fetchUrl,
)

data class GitBranch(
  val name: String,
  val fullName: String,
  val isCurrent: Boolean,
  val isRemote: Boolean,
  val upstream: String? = null,
  val tipCommitSha: String = "",
  val ahead: Int = 0,
  val behind: Int = 0,
)

data class GitCommit(
  val sha: String,
  val shortSha: String,
  val message: String,
  val fullMessage: String,
  val authorName: String,
  val authorEmail: String,
  val timestampMillis: Long,
  val parentShas: List<String> = emptyList(),
  val refs: List<String> = emptyList(),
)

data class GitFile(
  val name: String,
  val relativePath: String,
  val isDirectory: Boolean,
  val sizeBytes: Long,
  val lastModifiedMillis: Long,
  val changeStatus: FileChangeType? = null,
  val isSymbolicLink: Boolean = false,
)

enum class FileChangeType {
  ADDED,
  MODIFIED,
  DELETED,
  RENAMED,
  UNTRACKED,
  CONFLICTING,
}

data class ChangedFile(
  val path: String,
  val oldPath: String? = null,
  val type: FileChangeType,
  val isStaged: Boolean,
)

data class GitStatus(
  val currentBranch: String,
  val isDetachedHead: Boolean = false,
  val staged: List<ChangedFile> = emptyList(),
  val unstaged: List<ChangedFile> = emptyList(),
  val untracked: List<ChangedFile> = emptyList(),
  val conflicting: List<ChangedFile> = emptyList(),
  val aheadCount: Int = 0,
  val behindCount: Int = 0,
  val isMerging: Boolean = false,
  val isRebasing: Boolean = false,
) {
  val totalPendingCount: Int
    get() = staged.size + unstaged.size + untracked.size + conflicting.size

  val isClean: Boolean
    get() = totalPendingCount == 0
}

enum class DiffLineType {
  CONTEXT,
  ADDED,
  REMOVED,
  HEADER,
}

data class DiffLine(
  val type: DiffLineType,
  val content: String,
  val oldLineNumber: Int? = null,
  val newLineNumber: Int? = null,
)

data class DiffHunk(
  val index: Int,
  val header: String,
  val oldStart: Int,
  val oldCount: Int,
  val newStart: Int,
  val newCount: Int,
  val lines: List<DiffLine>,
)

data class FileDiff(
  val filePath: String,
  val oldPath: String? = null,
  val changeType: FileChangeType,
  val isBinary: Boolean = false,
  val isStaged: Boolean = false,
  val hunks: List<DiffHunk> = emptyList(),
  val rawPatch: String = "",
)

data class GitDiff(
  val files: List<FileDiff> = emptyList(),
  val totalAdditions: Int = 0,
  val totalDeletions: Int = 0,
)

data class GitTag(
  val name: String,
  val targetSha: String,
  val message: String? = null,
  val taggerName: String? = null,
)

data class MergeConflictFile(
  val path: String,
  val rawContent: String,
  val oursContent: String,
  val theirsContent: String,
  val conflictCount: Int,
)

enum class ResetMode {
  SOFT,
  MIXED,
  HARD,
}

enum class RebaseActionType {
  PICK,
  REWORD,
  SQUASH,
  DROP,
}

data class RebaseStep(
  val commitSha: String,
  val shortSha: String,
  val originalMessage: String,
  val action: RebaseActionType = RebaseActionType.PICK,
  val newMessage: String = originalMessage,
)

data class GitStash(
  val index: Int,
  val ref: String,
  val message: String,
  val branch: String? = null,
  val timestampMillis: Long = 0L,
  val shortSha: String = "",
)

data class GitBlameLine(
  val lineNumber: Int,
  val content: String,
  val commitSha: String,
  val shortSha: String,
  val authorName: String,
  val authorEmail: String,
  val timestampMillis: Long = 0L,
  val summary: String = "",
  val sourceLine: Int = 0,
)

data class GitReflogEntry(
  val index: Int,
  val oldSha: String,
  val newSha: String,
  val shortNewSha: String,
  val comment: String,
  val authorName: String,
  val timestampMillis: Long = 0L,
)
