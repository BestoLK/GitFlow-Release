package com.example.data.git

import com.example.core.common.AppDispatchers
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import com.example.core.security.PathSafety
import com.example.domain.models.ChangedFile
import com.example.domain.models.DiffHunk
import com.example.domain.models.DiffLine
import com.example.domain.models.DiffLineType
import com.example.domain.models.FileChangeType
import com.example.domain.models.FileDiff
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
import com.example.domain.models.RebaseActionType
import com.example.domain.models.RebaseStep
import com.example.domain.models.ResetMode
import com.example.domain.repositories.GitAuthor
import com.example.domain.repositories.GitCredentials
import com.example.domain.repositories.GitRepositoryManager
import com.example.domain.repositories.MergeOutcome
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.CreateBranchCommand
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.ListBranchCommand
import org.eclipse.jgit.api.MergeResult
import org.eclipse.jgit.api.RebaseCommand
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.diff.DiffFormatter
import org.eclipse.jgit.dircache.DirCache
import org.eclipse.jgit.dircache.DirCacheBuilder
import org.eclipse.jgit.dircache.DirCacheEntry
import org.eclipse.jgit.dircache.DirCacheIterator
import org.eclipse.jgit.lib.BranchTrackingStatus
import org.eclipse.jgit.lib.ConfigConstants
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.FileMode
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.lib.ProgressMonitor
import org.eclipse.jgit.lib.RebaseTodoLine
import org.eclipse.jgit.lib.RepositoryState
import org.eclipse.jgit.revwalk.RevCommit
import org.eclipse.jgit.revwalk.RevSort
import org.eclipse.jgit.revwalk.RevTree
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.RemoteRefUpdate
import org.eclipse.jgit.transport.URIish
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import org.eclipse.jgit.treewalk.AbstractTreeIterator
import org.eclipse.jgit.treewalk.CanonicalTreeParser
import org.eclipse.jgit.treewalk.EmptyTreeIterator
import org.eclipse.jgit.treewalk.FileTreeIterator
import org.eclipse.jgit.treewalk.TreeWalk
import org.eclipse.jgit.treewalk.filter.PathFilterGroup

/**
 * Production Eclipse JGit 6.10.0 implementation of [GitRepositoryManager].
 * Executes all operations on [AppDispatchers.io] and maps failures to user-friendly [GitFlowError].
 */
class JGitRepositoryManager(
  private val dispatchers: AppDispatchers,
) : GitRepositoryManager {

  override suspend fun initialize(path: String, initialBranch: String): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        val dir = File(path)
        if (!dir.exists()) dir.mkdirs()
        Git.init().setInitialBranch(initialBranch).setDirectory(dir).call().close()
        Unit
      }.toAppResult("Initialize repository")
    }

  override suspend fun clone(
    url: String,
    path: String,
    credentials: GitCredentials?,
    branch: String?,
    onProgress: ((String, Int) -> Unit)?,
  ): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        val dir = File(path)
        if (!dir.exists()) dir.mkdirs()
        val cmd = Git.cloneRepository().setURI(url).setDirectory(dir)
        if (!branch.isNullOrBlank()) {
          cmd.setBranch(branch)
        }
        credentials.toProvider()?.let { cmd.setCredentialsProvider(it) }
        if (onProgress != null) {
          cmd.setProgressMonitor(
            object : ProgressMonitor {
              private var currentTask = "Cloning"
              private var totalWork = 0
              private var completed = 0

              override fun start(totalTasks: Int) = Unit

              override fun beginTask(title: String?, totalWork: Int) {
                currentTask = title ?: "Cloning"
                this.totalWork = totalWork
                completed = 0
                onProgress(currentTask, 0)
              }

              override fun update(work: Int) {
                completed += work
                val pct =
                  if (totalWork > 0) ((completed * 100) / totalWork).coerceIn(0, 100) else 0
                onProgress(currentTask, pct)
              }

              override fun endTask() {
                onProgress(currentTask, 100)
              }

              override fun isCancelled(): Boolean = false

              override fun showDuration(enabled: Boolean) = Unit
            }
          )
        }
        cmd.call().close()
        Unit
      }.toAppResult("Clone repository")
    }

  override suspend fun validateRepository(path: String): AppResult<String> =
    withContext(dispatchers.io) {
      runCatching {
        val dir = File(path)
        require(dir.exists() && dir.isDirectory) { "Directory does not exist: $path" }
        Git.open(dir).use { git ->
          git.repository.branch ?: "HEAD"
        }
      }.toAppResult("Open repository")
    }

  override suspend fun status(repoPath: String): AppResult<GitStatus> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val repo = git.repository
          val s = git.status().call()
          val branchName = repo.branch ?: "HEAD"
          val fullBranchRef = repo.fullBranch ?: ""
          val isDetached = !fullBranchRef.startsWith(Constants.R_HEADS) && repo.resolve(Constants.HEAD) != null

          val staged = buildList {
            s.added.forEach { add(ChangedFile(it, type = FileChangeType.ADDED, isStaged = true)) }
            s.changed.forEach { add(ChangedFile(it, type = FileChangeType.MODIFIED, isStaged = true)) }
            s.removed.forEach { add(ChangedFile(it, type = FileChangeType.DELETED, isStaged = true)) }
          }.sortedBy { it.path }

          val unstaged = buildList {
            s.modified.forEach { add(ChangedFile(it, type = FileChangeType.MODIFIED, isStaged = false)) }
            s.missing.forEach { add(ChangedFile(it, type = FileChangeType.DELETED, isStaged = false)) }
          }.sortedBy { it.path }

          val untracked =
            s.untracked
              .map { ChangedFile(it, type = FileChangeType.UNTRACKED, isStaged = false) }
              .sortedBy { it.path }

          val conflicting =
            s.conflicting
              .map { ChangedFile(it, type = FileChangeType.CONFLICTING, isStaged = false) }
              .sortedBy { it.path }

          val tracking = runCatching { BranchTrackingStatus.of(repo, branchName) }.getOrNull()
          val state = repo.repositoryState

          GitStatus(
            currentBranch = branchName,
            isDetachedHead = isDetached,
            staged = staged,
            unstaged = unstaged,
            untracked = untracked,
            conflicting = conflicting,
            aheadCount = tracking?.aheadCount ?: 0,
            behindCount = tracking?.behindCount ?: 0,
            isMerging =
              state == RepositoryState.MERGING || state == RepositoryState.MERGING_RESOLVED,
            isRebasing =
              state == RepositoryState.REBASING ||
                state == RepositoryState.REBASING_INTERACTIVE ||
                state == RepositoryState.REBASING_MERGE,
          )
        }
      }.toAppResult("Status")
    }

  override suspend fun stage(repoPath: String, paths: List<String>): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        if (paths.isEmpty()) return@runCatching Unit
        openGit(repoPath).use { git ->
          val repoRoot = git.repository.workTree
          val toAdd = mutableListOf<String>()
          val toRemove = mutableListOf<String>()
          for (rawPath in paths) {
            if (rawPath == ".") {
              toAdd.add(".")
            } else {
              val target = PathSafety.resolveSafe(repoRoot, rawPath)
              if (target.exists()) {
                toAdd.add(rawPath)
              } else {
                toRemove.add(rawPath)
              }
            }
          }
          if (toAdd.isNotEmpty()) {
            val addCmd = git.add()
            toAdd.forEach { addCmd.addFilepattern(it) }
            addCmd.call()
          }
          if (toRemove.isNotEmpty()) {
            val rmCmd = git.rm()
            toRemove.forEach { rmCmd.addFilepattern(it) }
            rmCmd.call()
          }
          Unit
        }
      }.toAppResult("Stage files")
    }

  override suspend fun unstage(repoPath: String, paths: List<String>): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        if (paths.isEmpty()) return@runCatching Unit
        openGit(repoPath).use { git ->
          val hasHead = git.repository.resolve(Constants.HEAD) != null
          if (hasHead) {
            val resetCmd = git.reset()
            paths.forEach { resetCmd.addPath(it) }
            resetCmd.call()
          } else {
            // Unborn HEAD: remove entries directly from index without touching working tree
            val lock = git.repository.lockDirCache()
            try {
              val builder = lock.builder()
              val pathSet = paths.toSet()
              val cache = git.repository.readDirCache()
              for (i in 0 until cache.entryCount) {
                val entry = cache.getEntry(i)
                if (entry.pathString !in pathSet && !paths.contains(".")) {
                  builder.add(entry)
                }
              }
              builder.commit()
            } finally {
              lock.unlock()
            }
          }
          Unit
        }
      }.toAppResult("Unstage files")
    }

  override suspend fun stageHunk(
    repoPath: String,
    filePath: String,
    hunk: DiffHunk,
  ): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val repo = git.repository
          val repoRoot = repo.workTree
          PathSafety.resolveSafe(repoRoot, filePath)

          // Read current index version (or empty if new file)
          val dirCache = repo.lockDirCache()
          try {
            val existingEntry = dirCache.getEntry(filePath)
            val baseContent =
              if (existingEntry != null) {
                val loader = repo.open(existingEntry.objectId)
                String(loader.bytes, StandardCharsets.UTF_8)
              } else {
                ""
              }

            val updatedIndexText = DiffParser.applyHunkToText(baseContent, hunk)
            val updatedBytes = updatedIndexText.toByteArray(StandardCharsets.UTF_8)
            val objectId =
              repo.newObjectInserter().use { inserter ->
                val id = inserter.insert(Constants.OBJ_BLOB, updatedBytes)
                inserter.flush()
                id
              }

            val builder: DirCacheBuilder = dirCache.builder()
            for (i in 0 until dirCache.entryCount) {
              val entry = dirCache.getEntry(i)
              if (entry.pathString != filePath) {
                builder.add(entry)
              }
            }
            val newEntry = DirCacheEntry(filePath)
            newEntry.fileMode = existingEntry?.fileMode ?: FileMode.REGULAR_FILE
            newEntry.setObjectId(objectId)
            newEntry.setLength(updatedBytes.size)
            builder.add(newEntry)
            builder.commit()
          } finally {
            dirCache.unlock()
          }
          Unit
        }
      }.toAppResult("Stage hunk")
    }

  override suspend fun undoChanges(repoPath: String, paths: List<String>): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        if (paths.isEmpty()) return@runCatching Unit
        openGit(repoPath).use { git ->
          val status = git.status().call()
          val untrackedSet = status.untracked
          val repoRoot = git.repository.workTree

          val trackedToRestore = mutableListOf<String>()
          for (p in paths) {
            if (p in untrackedSet) {
              val file = PathSafety.resolveSafe(repoRoot, p)
              if (file.exists()) file.deleteRecursively()
            } else {
              trackedToRestore.add(p)
            }
          }
          if (trackedToRestore.isNotEmpty()) {
            val reset = git.reset()
            trackedToRestore.forEach { reset.addPath(it) }
            reset.call()
            val checkout = git.checkout()
            trackedToRestore.forEach { checkout.addPath(it) }
            checkout.call()
          }
          Unit
        }
      }.toAppResult("Undo local changes")
    }

  override suspend fun commit(
    repoPath: String,
    message: String,
    author: GitAuthor,
    amend: Boolean,
  ): AppResult<GitCommit> =
    withContext(dispatchers.io) {
      runCatching {
        require(message.isNotBlank()) { "Commit message cannot be empty" }
        require(author.name.isNotBlank() && author.email.isNotBlank()) {
          "Author name and email are required"
        }
        openGit(repoPath).use { git ->
          val ident = PersonIdent(author.name, author.email)
          val revCommit =
            git
              .commit()
              .setAuthor(ident)
              .setCommitter(ident)
              .setMessage(message.trim())
              .setAmend(amend)
              .call()
          revCommit.toDomain(emptyList())
        }
      }.toAppResult("Commit")
    }

  override suspend fun push(
    repoPath: String,
    remote: String,
    branch: String?,
    credentials: GitCredentials?,
    force: Boolean,
  ): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val repo = git.repository
          val remotes = git.remoteList().call()
          val remoteCfg = remotes.firstOrNull { it.name == remote }
          if (remoteCfg == null || (remoteCfg.urIs.isEmpty() && remoteCfg.pushURIs.isEmpty())) {
            error("NO_REMOTE_CONFIGURED: Remote '$remote' is not configured for this repository.")
          }
          if (repo.resolve(Constants.HEAD) == null) {
            error("UNBORN_HEAD: No commits on current branch yet.")
          }

          val targetBranch =
            branch?.takeIf { it.isNotBlank() }
              ?: repo.branch?.takeIf { it.isNotBlank() }
              ?: error("Cannot determine branch to push.")

          val cmd =
            git
              .push()
              .setRemote(remote)
              .setForce(force)
              .setRefSpecs(RefSpec("refs/heads/$targetBranch:refs/heads/$targetBranch"))
          credentials.toProvider()?.let { cmd.setCredentialsProvider(it) }

          val results = cmd.call().toList()
          var handledAnyUpdate = false
          var pushedNewCommits = false

          for (pushResult in results) {
            for (update in pushResult.remoteUpdates) {
              handledAnyUpdate = true
              when (update.status) {
                RemoteRefUpdate.Status.OK -> pushedNewCommits = true
                RemoteRefUpdate.Status.UP_TO_DATE -> Unit
                RemoteRefUpdate.Status.REJECTED_NONFASTFORWARD ->
                  error("REJECTED_NONFASTFORWARD: Remote contains commits not present locally.")
                RemoteRefUpdate.Status.REJECTED_OTHER_REASON,
                RemoteRefUpdate.Status.REJECTED_NODELETE,
                RemoteRefUpdate.Status.REJECTED_REMOTE_CHANGED ->
                  error(update.message ?: "Push rejected by remote (${update.status})")
                RemoteRefUpdate.Status.NON_EXISTING ->
                  error(update.message ?: "Remote ref does not exist and could not be created.")
                RemoteRefUpdate.Status.NOT_ATTEMPTED,
                RemoteRefUpdate.Status.AWAITING_REPORT ->
                  error(update.message ?: "Push update did not complete (${update.status}).")
                null -> error("Unknown push status returned by remote.")
              }
            }
          }

          if (!handledAnyUpdate) {
            error("Remote '$remote' did not acknowledge any branch update for '$targetBranch'.")
          }

          // Configure upstream tracking if missing so ahead/behind counts work after first push
          if (pushedNewCommits) {
            val cfg = repo.config
            if (cfg.getString(ConfigConstants.CONFIG_BRANCH_SECTION, targetBranch, ConfigConstants.CONFIG_KEY_REMOTE) == null) {
              cfg.setString(ConfigConstants.CONFIG_BRANCH_SECTION, targetBranch, ConfigConstants.CONFIG_KEY_REMOTE, remote)
              cfg.setString(
                ConfigConstants.CONFIG_BRANCH_SECTION,
                targetBranch,
                ConfigConstants.CONFIG_KEY_MERGE,
                Constants.R_HEADS + targetBranch,
              )
              cfg.save()
            }
          }
          Unit
        }
      }.toAppResult("Push")
    }

  override suspend fun pull(
    repoPath: String,
    remote: String,
    branch: String?,
    credentials: GitCredentials?,
  ): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val targetBranch = branch ?: git.repository.branch
          val cmd = git.pull().setRemote(remote)
          if (!targetBranch.isNullOrBlank()) {
            cmd.setRemoteBranchName(targetBranch)
          }
          credentials.toProvider()?.let { cmd.setCredentialsProvider(it) }
          val result = cmd.call()
          if (!result.isSuccessful) {
            val mergeStatus = result.mergeResult?.mergeStatus
            if (mergeStatus == MergeResult.MergeStatus.CONFLICTING) {
              error("Pull resulted in a merge conflict that needs resolution.")
            } else {
              error("Pull was not successful: ${mergeStatus ?: "unknown error"}")
            }
          }
          Unit
        }
      }.toAppResult("Pull")
    }

  override suspend fun fetch(
    repoPath: String,
    remote: String,
    credentials: GitCredentials?,
  ): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val cmd = git.fetch().setRemote(remote).setRemoveDeletedRefs(true)
          credentials.toProvider()?.let { cmd.setCredentialsProvider(it) }
          cmd.call()
          Unit
        }
      }.toAppResult("Fetch")
    }

  override suspend fun listBranches(repoPath: String): AppResult<List<GitBranch>> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val repo = git.repository
          val currentFull = repo.fullBranch
          val refs =
            git.branchList().setListMode(ListBranchCommand.ListMode.ALL).call()
          refs
            .filter { !it.name.endsWith("/HEAD") }
            .map { ref ->
              val isRemote = ref.name.startsWith(Constants.R_REMOTES)
              val shortName =
                when {
                  isRemote -> ref.name.removePrefix(Constants.R_REMOTES)
                  else -> ref.name.removePrefix(Constants.R_HEADS)
                }
              val tracking =
                if (!isRemote) {
                  runCatching { BranchTrackingStatus.of(repo, shortName) }.getOrNull()
                } else null
              GitBranch(
                name = shortName,
                fullName = ref.name,
                isCurrent = ref.name == currentFull,
                isRemote = isRemote,
                upstream = tracking?.remoteTrackingBranch?.removePrefix(Constants.R_REMOTES),
                tipCommitSha = ref.objectId?.name.orEmpty(),
                ahead = tracking?.aheadCount ?: 0,
                behind = tracking?.behindCount ?: 0,
              )
            }
            .sortedWith(compareBy<GitBranch> { it.isRemote }.thenByDescending { it.isCurrent }.thenBy { it.name })
        }
      }.toAppResult("List branches")
    }

  override suspend fun createBranch(
    repoPath: String,
    name: String,
    checkout: Boolean,
  ): AppResult<GitBranch> =
    withContext(dispatchers.io) {
      runCatching {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty() && !cleanName.contains(" ")) {
          "Branch name cannot be blank or contain spaces"
        }
        openGit(repoPath).use { git ->
          val ref = git.branchCreate().setName(cleanName).call()
          if (checkout) {
            git.checkout().setName(cleanName).call()
          }
          GitBranch(
            name = cleanName,
            fullName = ref.name,
            isCurrent = checkout,
            isRemote = false,
            tipCommitSha = ref.objectId?.name.orEmpty(),
          )
        }
      }.toAppResult("Create branch")
    }

  override suspend fun checkout(repoPath: String, branchOrRef: String): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val isRemoteRef = branchOrRef.startsWith("origin/") || git.repository.findRef("refs/remotes/$branchOrRef") != null
          if (isRemoteRef) {
            val localName = branchOrRef.substringAfter('/')
            val localExists = git.repository.findRef("refs/heads/$localName") != null
            if (localExists) {
              git.checkout().setName(localName).call()
            } else {
              git
                .checkout()
                .setCreateBranch(true)
                .setName(localName)
                .setUpstreamMode(CreateBranchCommand.SetupUpstreamMode.TRACK)
                .setStartPoint(branchOrRef)
                .call()
            }
          } else {
            git.checkout().setName(branchOrRef).call()
          }
          Unit
        }
      }.toAppResult("Switch branch")
    }

  override suspend fun deleteBranch(
    repoPath: String,
    name: String,
    force: Boolean,
  ): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          git.branchDelete().setBranchNames(name).setForce(force).call()
          Unit
        }
      }.toAppResult("Delete branch")
    }

  override suspend fun merge(repoPath: String, branchName: String): AppResult<MergeOutcome> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val targetId =
            git.repository.resolve(branchName)
              ?: error("Branch or reference not found: $branchName")
          val result = git.merge().include(targetId).call()
          val conflicts = result.conflicts?.keys?.toList().orEmpty()
          MergeOutcome(
            merged = result.mergeStatus.isSuccessful,
            hasConflicts = result.mergeStatus == MergeResult.MergeStatus.CONFLICTING,
            conflictingPaths = conflicts,
            summary = "Merge ${result.mergeStatus.name}",
          )
        }
      }.toAppResult("Merge branch")
    }

  override suspend fun getConflicts(repoPath: String): AppResult<List<MergeConflictFile>> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val status = git.status().call()
          val root = git.repository.workTree
          status.conflicting.sorted().mapNotNull { relPath ->
            val file = PathSafety.resolveSafe(root, relPath)
            if (!file.exists()) return@mapNotNull null
            val raw = file.readText(StandardCharsets.UTF_8)
            parseConflictMarkers(relPath, raw)
          }
        }
      }.toAppResult("Inspect conflicts")
    }

  override suspend fun resolveConflict(
    repoPath: String,
    filePath: String,
    resolvedContent: String,
  ): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val target = PathSafety.resolveSafe(git.repository.workTree, filePath)
          target.writeText(resolvedContent, StandardCharsets.UTF_8)
          git.add().addFilepattern(filePath).call()
          Unit
        }
      }.toAppResult("Resolve conflict")
    }

  override suspend fun cherryPick(repoPath: String, commitSha: String): AppResult<GitCommit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val id = git.repository.resolve(commitSha) ?: error("Commit not found: $commitSha")
          val result = git.cherryPick().include(id).call()
          val newHead =
            result.newHead ?: error("Cherry-pick could not complete (${result.status})")
          newHead.toDomain(emptyList())
        }
      }.toAppResult("Cherry-pick")
    }

  override suspend fun revertCommit(repoPath: String, commitSha: String): AppResult<GitCommit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val id = git.repository.resolve(commitSha) ?: error("Commit not found: $commitSha")
          val reverted =
            git.revert().include(id).call() ?: error("Revert generated conflicts or aborted.")
          reverted.toDomain(emptyList())
        }
      }.toAppResult("Revert commit")
    }

  override suspend fun reset(
    repoPath: String,
    targetRef: String,
    mode: ResetMode,
  ): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val resetType =
            when (mode) {
              ResetMode.SOFT -> ResetCommand.ResetType.SOFT
              ResetMode.MIXED -> ResetCommand.ResetType.MIXED
              ResetMode.HARD -> ResetCommand.ResetType.HARD
            }
          git.reset().setRef(targetRef).setMode(resetType).call()
          Unit
        }
      }.toAppResult("Reset")
    }

  override suspend fun interactiveRebase(
    repoPath: String,
    upstreamSha: String,
    steps: List<RebaseStep>,
  ): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val stepByShortSha = steps.associateBy { it.shortSha }
          val handler =
            object : RebaseCommand.InteractiveHandler {
              override fun prepareSteps(todoSteps: MutableList<RebaseTodoLine>) {
                for (line in todoSteps) {
                  val matched =
                    stepByShortSha[line.commit.name()]
                      ?: steps.firstOrNull { it.commitSha.startsWith(line.commit.name()) }
                  if (matched != null) {
                    line.action =
                      when (matched.action) {
                        RebaseActionType.PICK -> RebaseTodoLine.Action.PICK
                        RebaseActionType.REWORD -> RebaseTodoLine.Action.REWORD
                        RebaseActionType.SQUASH -> RebaseTodoLine.Action.SQUASH
                        RebaseActionType.DROP -> RebaseTodoLine.Action.COMMENT
                      }
                  }
                }
              }

              override fun modifyCommitMessage(commit: String): String {
                val firstLine = commit.lineSequence().firstOrNull().orEmpty()
                return steps
                  .firstOrNull {
                    it.action == RebaseActionType.REWORD &&
                      (it.originalMessage == firstLine || commit.contains(it.originalMessage))
                  }
                  ?.newMessage ?: commit
              }
            }

          val upstreamId =
            git.repository.resolve(upstreamSha) ?: error("Upstream commit not found: $upstreamSha")
          val result =
            git
              .rebase()
              .setUpstream(upstreamId)
              .runInteractively(handler)
              .call()
          if (!result.status.isSuccessful) {
            error("Interactive rebase stopped with status: ${result.status}")
          }
          Unit
        }
      }.toAppResult("Interactive rebase")
    }

  override suspend fun getHistory(repoPath: String, limit: Int): AppResult<List<GitCommit>> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val repo = git.repository
          if (repo.resolve(Constants.HEAD) == null) return@runCatching emptyList()

          // Map commit IDs to branch/tag labels
          val refLabels = mutableMapOf<ObjectId, MutableList<String>>()
          for (ref in repo.refDatabase.refs) {
            val peeled = repo.refDatabase.peel(ref)
            val targetId = peeled.peeledObjectId ?: peeled.objectId ?: continue
            val label =
              when {
                ref.name == Constants.HEAD -> null
                ref.name.startsWith(Constants.R_HEADS) -> ref.name.removePrefix(Constants.R_HEADS)
                ref.name.startsWith(Constants.R_REMOTES) -> ref.name.removePrefix(Constants.R_REMOTES)
                ref.name.startsWith(Constants.R_TAGS) -> "tag:${ref.name.removePrefix(Constants.R_TAGS)}"
                else -> null
              }
            if (label != null) {
              refLabels.getOrPut(targetId) { mutableListOf() }.add(label)
            }
          }

          git.log().setMaxCount(limit).call().map { commit ->
            commit.toDomain(refLabels[commit.id].orEmpty())
          }
        }
      }.toAppResult("Load history")
    }

  override suspend fun getFileHistory(
    repoPath: String,
    filePath: String,
    limit: Int,
  ): AppResult<List<GitCommit>> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val repo = git.repository
          val headId = repo.resolve(Constants.HEAD) ?: return@runCatching emptyList()
          RevWalk(repo).use { walk ->
            walk.markStart(walk.parseCommit(headId))
            walk.sort(RevSort.TOPO)
            var currentPath = filePath
            val result = mutableListOf<GitCommit>()
            for (commit in walk) {
              val blobId = resolveBlobId(repo, commit.tree, currentPath) ?: continue
              val parentBlobs = commit.parents.map { resolveBlobId(repo, it.tree, currentPath) }
              val changed = commit.parentCount == 0 || parentBlobs.any { it != blobId }
              if (!changed) continue
              result.add(commit.toDomain(emptyList()))
              // Follow pure renames: if the path did not exist in the parent, locate the same
              // blob under its previous name so older commits keep matching.
              if (commit.parentCount == 1 && parentBlobs[0] == null) {
                val oldPath = findPathByBlobId(repo, commit.getParent(0).tree, blobId)
                if (oldPath != null) currentPath = oldPath
              }
              if (result.size >= limit) break
            }
            result
          }
        }
      }.toAppResult("File history")
    }

  override suspend fun blame(repoPath: String, filePath: String): AppResult<List<GitBlameLine>> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val repo = git.repository
          if (repo.resolve(Constants.HEAD) == null) return@runCatching emptyList()
          val result = git.blame().setFilePath(filePath).setFollowFileRenames(true).call()
          result.computeAll()
          val raw = result.resultContents
          val lines = mutableListOf<GitBlameLine>()
          for (i in 0 until raw.size()) {
            val commit = result.getSourceCommit(i)
            val author = result.getSourceAuthor(i)
            lines.add(
              GitBlameLine(
                lineNumber = i + 1,
                content = raw.getString(i),
                commitSha = commit.name,
                shortSha = commit.name.take(7),
                authorName = author?.name ?: commit.authorIdent.name,
                authorEmail = author?.emailAddress ?: commit.authorIdent.emailAddress,
                timestampMillis = commit.commitTime.toLong() * 1000L,
                summary = commit.shortMessage,
                sourceLine = result.getSourceLine(i),
              )
            )
          }
          lines
        }
      }.toAppResult("Blame")
    }

  override suspend fun getReflog(repoPath: String, limit: Int): AppResult<List<GitReflogEntry>> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          git
            .reflog()
            .setRef(Constants.HEAD)
            .call()
            .take(limit)
            .mapIndexed { idx, entry ->
              val who = entry.who
              val newSha = entry.newId?.name ?: ObjectId.zeroId().name
              GitReflogEntry(
                index = idx,
                oldSha = entry.oldId?.name ?: ObjectId.zeroId().name,
                newSha = newSha,
                shortNewSha = newSha.take(7),
                comment = entry.comment ?: "",
                authorName = who?.name ?: "",
                timestampMillis = who?.whenAsInstant?.toEpochMilli() ?: 0L,
              )
            }
        }
      }.toAppResult("Load reflog")
    }

  override suspend fun stashList(repoPath: String): AppResult<List<GitStash>> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          git.stashList().call().mapIndexed { idx, commit -> commit.toStash(idx) }
        }
      }.toAppResult("List stashes")
    }

  override suspend fun stashSave(
    repoPath: String,
    message: String?,
    includeUntracked: Boolean,
  ): AppResult<GitStash?> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val cmd = git.stashCreate().setIncludeUntracked(includeUntracked)
          val clean = message?.trim().orEmpty()
          if (clean.isNotEmpty()) {
            // MessageFormat treats single quotes specially.
            val safe = clean.replace("'", "''")
            cmd.setIndexMessage("index on {0}: $safe")
            cmd.setWorkingDirectoryMessage("On {0}: $safe")
          }
          val created = cmd.call() ?: return@runCatching null
          val list = git.stashList().call().toList()
          val idx = list.indexOfFirst { it.name == created.name }.coerceAtLeast(0)
          (list.getOrNull(idx) ?: created).toStash(idx)
        }
      }.toAppResult("Save stash")
    }

  override suspend fun stashApply(repoPath: String, index: Int): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          git.stashApply().setStashRef("stash@{$index}").call()
          Unit
        }
      }.toAppResult("Apply stash")
    }

  override suspend fun stashPop(repoPath: String, index: Int): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          git.stashApply().setStashRef("stash@{$index}").call()
          git.stashDrop().setStashRef(index).call()
          Unit
        }
      }.toAppResult("Pop stash")
    }

  override suspend fun stashDrop(repoPath: String, index: Int): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          git.stashDrop().setStashRef(index).call()
          Unit
        }
      }.toAppResult("Drop stash")
    }

  override suspend fun getDiffBetween(
    repoPath: String,
    fromRef: String?,
    toRef: String,
  ): AppResult<GitDiff> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val repo = git.repository
          val toId = resolveAnyRef(repo, toRef) ?: error("Ref not found: $toRef")
          val fromId =
            if (fromRef.isNullOrBlank()) {
              null
            } else {
              resolveAnyRef(repo, fromRef) ?: error("Ref not found: $fromRef")
            }
          RevWalk(repo).use { rw ->
            val toCommit = rw.parseCommit(toId)
            val newTreeIter =
              CanonicalTreeParser().apply {
                repo.newObjectReader().use { reset(it, toCommit.tree.id) }
              }
            val oldTreeIter: AbstractTreeIterator =
              if (fromId != null) {
                val fromCommit = rw.parseCommit(fromId)
                CanonicalTreeParser().apply {
                  repo.newObjectReader().use { reset(it, fromCommit.tree.id) }
                }
              } else {
                EmptyTreeIterator()
              }
            val out = ByteArrayOutputStream()
            DiffFormatter(out).use { formatter ->
              formatter.setRepository(repo)
              formatter.format(oldTreeIter, newTreeIter)
            }
            DiffParser.parse(out.toString(StandardCharsets.UTF_8), isStaged = false)
          }
        }
      }.toAppResult("Compare refs")
    }

  override suspend fun getPushDiff(repoPath: String, branch: String): AppResult<GitDiff> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val repo = git.repository
          val headId = repo.resolve(Constants.HEAD) ?: error("No commits yet")
          val remoteNames = runCatching { repo.config.getSubsections("remote") }.getOrNull().orEmpty()
          val candidates = buildList {
            add("refs/remotes/origin/$branch")
            remoteNames.forEach { add("refs/remotes/$it/$branch") }
          }
          val upstreamId = candidates.firstNotNullOfOrNull { runCatching { repo.resolve(it) }.getOrNull() }
          RevWalk(repo).use { rw ->
            val headCommit = rw.parseCommit(headId)
            val fromId =
              upstreamId ?: headCommit.parents.firstOrNull()?.id
            val newTreeIter =
              CanonicalTreeParser().apply {
                repo.newObjectReader().use { reset(it, headCommit.tree.id) }
              }
            val oldTreeIter: AbstractTreeIterator =
              if (fromId != null) {
                val fromCommit = rw.parseCommit(fromId)
                CanonicalTreeParser().apply {
                  repo.newObjectReader().use { reset(it, fromCommit.tree.id) }
                }
              } else {
                EmptyTreeIterator()
              }
            val out = ByteArrayOutputStream()
            DiffFormatter(out).use { formatter ->
              formatter.setRepository(repo)
              formatter.format(oldTreeIter, newTreeIter)
            }
            DiffParser.parse(out.toString(StandardCharsets.UTF_8), isStaged = false)
          }
        }
      }.toAppResult("Push diff")
    }

  override suspend fun getDiff(
    repoPath: String,
    path: String?,
    staged: Boolean,
  ): AppResult<GitDiff> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val repo = git.repository
          val hasHead = repo.resolve(Constants.HEAD) != null
          val out = ByteArrayOutputStream()
          val diffCmd = git.diff().setOutputStream(out).setCached(staged)
          if (staged && !hasHead) {
            diffCmd.setOldTree(EmptyTreeIterator())
            diffCmd.setNewTree(DirCacheIterator(repo.readDirCache()))
          }
          if (!path.isNullOrBlank()) {
            diffCmd.setPathFilter(PathFilterGroup.createFromStrings(path))
          }
          diffCmd.call()
          val parsed = DiffParser.parse(out.toString(StandardCharsets.UTF_8), isStaged = staged)

          // Append bounded previews for untracked files when viewing unstaged changes
          if (!staged) {
            val status = git.status().call()
            val untrackedTargets =
              if (path.isNullOrBlank()) status.untracked.sorted()
              else status.untracked.filter { it == path }
            val extraFiles = mutableListOf<FileDiff>()
            var extraAdds = 0
            for (rel in untrackedTargets.take(25)) {
              val file = PathSafety.resolveSafe(repo.workTree, rel)
              if (!file.exists() || !file.isFile) continue
              if (file.length() > 128_000L) {
                extraFiles.add(
                  FileDiff(
                    filePath = rel,
                    changeType = FileChangeType.UNTRACKED,
                    isBinary = true,
                    isStaged = false,
                  )
                )
                continue
              }
              val bytes = file.readBytes()
              if (bytes.any { it == 0.toByte() }) {
                extraFiles.add(
                  FileDiff(
                    filePath = rel,
                    changeType = FileChangeType.UNTRACKED,
                    isBinary = true,
                    isStaged = false,
                  )
                )
              } else {
                val allLines = bytes.toString(StandardCharsets.UTF_8).lines()
                val previewLimit = 150
                val shownLines = allLines.take(previewLimit)
                val diffLines =
                  listOf(
                    DiffLine(DiffLineType.HEADER, "@@ -0,0 +1,${allLines.size} @@"),
                  ) +
                    shownLines.mapIndexed { idx, line ->
                      DiffLine(DiffLineType.ADDED, line, newLineNumber = idx + 1)
                    } +
                    if (allLines.size > previewLimit) {
                      listOf(
                        DiffLine(
                          DiffLineType.CONTEXT,
                          "... (${allLines.size - previewLimit} more lines omitted from preview)",
                        )
                      )
                    } else emptyList()
                extraAdds += allLines.size
                extraFiles.add(
                  FileDiff(
                    filePath = rel,
                    changeType = FileChangeType.UNTRACKED,
                    isBinary = false,
                    isStaged = false,
                    hunks =
                      listOf(
                        DiffHunk(
                          index = 0,
                          header = "@@ -0,0 +1,${allLines.size} @@",
                          oldStart = 0,
                          oldCount = 0,
                          newStart = 1,
                          newCount = allLines.size,
                          lines = diffLines,
                        )
                      ),
                  )
                )
              }
            }
            if (extraFiles.isNotEmpty()) {
              return@runCatching GitDiff(
                files = parsed.files + extraFiles,
                totalAdditions = parsed.totalAdditions + extraAdds,
                totalDeletions = parsed.totalDeletions,
              )
            }
          }
          parsed
        }
      }.toAppResult("Generate diff")
    }

  override suspend fun getCommitDiff(repoPath: String, commitSha: String): AppResult<GitDiff> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val repo = git.repository
          val commitId = repo.resolve(commitSha) ?: error("Commit not found: $commitSha")
          val out = ByteArrayOutputStream()
          RevWalk(repo).use { revWalk ->
            val commit = revWalk.parseCommit(commitId)
            val newTreeIter =
              CanonicalTreeParser().apply {
                repo.newObjectReader().use { reset(it, commit.tree.id) }
              }
            val oldTreeIter =
              if (commit.parentCount > 0) {
                val parent = revWalk.parseCommit(commit.getParent(0).id)
                CanonicalTreeParser().apply {
                  repo.newObjectReader().use { reset(it, parent.tree.id) }
                }
              } else {
                org.eclipse.jgit.treewalk.EmptyTreeIterator()
              }
            DiffFormatter(out).use { formatter ->
              formatter.setRepository(repo)
              formatter.format(oldTreeIter, newTreeIter)
            }
          }
          DiffParser.parse(out.toString(StandardCharsets.UTF_8), isStaged = true)
        }
      }.toAppResult("Commit diff")
    }

  override suspend fun listRemotes(repoPath: String): AppResult<List<GitRemote>> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          git.remoteList().call().map { remoteConfig ->
            val fetch = remoteConfig.urIs.firstOrNull()?.toString().orEmpty()
            val push = remoteConfig.pushURIs.firstOrNull()?.toString() ?: fetch
            GitRemote(name = remoteConfig.name, fetchUrl = fetch, pushUrl = push)
          }
        }
      }.toAppResult("List remotes")
    }

  override suspend fun addRemote(repoPath: String, name: String, url: String): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val cleanName = name.trim()
          val cleanUrl = url.trim()
          val existing = git.remoteList().call().any { it.name == cleanName }
          if (existing) {
            git.remoteSetUrl().setRemoteName(cleanName).setRemoteUri(URIish(cleanUrl)).call()
          } else {
            git.remoteAdd().setName(cleanName).setUri(URIish(cleanUrl)).call()
          }
          Unit
        }
      }.toAppResult("Add remote")
    }

  override suspend fun removeRemote(repoPath: String, name: String): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          git.remoteRemove().setRemoteName(name).call()
          Unit
        }
      }.toAppResult("Remove remote")
    }

  override suspend fun listTags(repoPath: String): AppResult<List<GitTag>> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          git.tagList().call().map { ref ->
            GitTag(
              name = ref.name.removePrefix(Constants.R_TAGS),
              targetSha = ref.objectId?.name.orEmpty(),
            )
          }
        }
      }.toAppResult("List tags")
    }

  override suspend fun createTag(
    repoPath: String,
    name: String,
    message: String?,
  ): AppResult<GitTag> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val cmd = git.tag().setName(name.trim())
          if (!message.isNullOrBlank()) {
            cmd.setMessage(message.trim()).setAnnotated(true)
          }
          val ref = cmd.call()
          GitTag(
            name = ref.name.removePrefix(Constants.R_TAGS),
            targetSha = ref.objectId?.name.orEmpty(),
            message = message,
          )
        }
      }.toAppResult("Create tag")
    }

  override suspend fun getConfig(repoPath: String): AppResult<Map<String, String>> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val cfg = git.repository.config
          buildMap {
            for (section in cfg.sections) {
              for (name in cfg.getNames(section)) {
                // Never expose embedded credentials in remote URLs if any exist
                val value = cfg.getString(section, null, name).orEmpty()
                put("$section.$name", sanitizeConfigValue(name, value))
              }
              for (sub in cfg.getSubsections(section)) {
                for (name in cfg.getNames(section, sub)) {
                  val value = cfg.getString(section, sub, name).orEmpty()
                  put("$section.$sub.$name", sanitizeConfigValue(name, value))
                }
              }
            }
          }
        }
      }.toAppResult("Read Git config")
    }

  override suspend fun setConfig(
    repoPath: String,
    section: String,
    subsection: String?,
    name: String,
    value: String,
  ): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        openGit(repoPath).use { git ->
          val cfg = git.repository.config
          cfg.setString(section, subsection, name, value)
          cfg.save()
        }
      }.toAppResult("Update Git config")
    }

  private fun RevCommit.toStash(index: Int): GitStash {
    val msg = shortMessage
    val branch = Regex("""^(?:WIP on|On|index on) ([^:]+):""").find(msg)?.groupValues?.get(1)
    return GitStash(
      index = index,
      ref = "stash@{$index}",
      message = msg,
      branch = branch,
      timestampMillis = commitTime.toLong() * 1000L,
      shortSha = name.take(7),
    )
  }

  private fun resolveBlobId(repo: org.eclipse.jgit.lib.Repository, tree: RevTree, path: String): ObjectId? {
    val walk = TreeWalk.forPath(repo, path, tree) ?: return null
    return try {
      if (walk.isSubtree) null else walk.getObjectId(0)
    } finally {
      walk.close()
    }
  }

  private fun findPathByBlobId(repo: org.eclipse.jgit.lib.Repository, tree: RevTree, blobId: ObjectId): String? {
    TreeWalk(repo).use { walk ->
      walk.addTree(tree)
      walk.isRecursive = true
      while (walk.next()) {
        if (!walk.isSubtree && walk.getObjectId(0) == blobId) return walk.pathString
      }
    }
    return null
  }

  private fun resolveAnyRef(repo: org.eclipse.jgit.lib.Repository, ref: String): ObjectId? {
    val trimmed = ref.trim()
    if (trimmed.isEmpty()) return null
    val candidates =
      listOf(
        trimmed,
        "refs/remotes/origin/$trimmed",
        "refs/heads/$trimmed",
        "refs/tags/$trimmed",
      )
    return candidates.firstNotNullOfOrNull { candidate ->
      runCatching { repo.resolve(candidate) }.getOrNull()
    }
  }

  private fun openGit(repoPath: String): Git = Git.open(File(repoPath))

  private fun GitCredentials?.toProvider(): UsernamePasswordCredentialsProvider? =
    this?.let { UsernamePasswordCredentialsProvider(it.username.ifBlank { "x-access-token" }, it.token) }

  private fun RevCommit.toDomain(refs: List<String>): GitCommit =
    GitCommit(
      sha = name,
      shortSha = name.take(7),
      message = shortMessage,
      fullMessage = fullMessage,
      authorName = authorIdent.name,
      authorEmail = authorIdent.emailAddress,
      timestampMillis = commitTime.toLong() * 1000L,
      parentShas = parents.map { it.name },
      refs = refs,
    )

  private fun sanitizeConfigValue(key: String, value: String): String {
    if (key.contains("password", ignoreCase = true) || key.contains("token", ignoreCase = true)) {
      return "****"
    }
    return value.replace(Regex("https://[^@]+@"), "https://****@")
  }

  private fun parseConflictMarkers(path: String, raw: String): MergeConflictFile {
    val lines = raw.lines()
    val ours = StringBuilder()
    val theirs = StringBuilder()
    var mode = 0 // 0=common, 1=ours, 2=theirs
    var conflicts = 0
    for (line in lines) {
      when {
        line.startsWith("<<<<<<<") -> {
          mode = 1
          conflicts++
        }
        line.startsWith("=======") -> mode = 2
        line.startsWith(">>>>>>>") -> mode = 0
        else -> {
          when (mode) {
            0 -> {
              ours.appendLine(line)
              theirs.appendLine(line)
            }
            1 -> ours.appendLine(line)
            2 -> theirs.appendLine(line)
          }
        }
      }
    }
    return MergeConflictFile(
      path = path,
      rawContent = raw,
      oursContent = ours.toString().trimEnd('\n'),
      theirsContent = theirs.toString().trimEnd('\n'),
      conflictCount = conflicts,
    )
  }

  private inline fun <T> Result<T>.toAppResult(context: String): AppResult<T> =
    fold(
      onSuccess = { AppResult.Success(it) },
      onFailure = { AppResult.Failure(GitFlowError.fromThrowable(it, context)) },
    )
}
