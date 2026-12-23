package com.example.feature.repositories

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.ai.generation.toPromptText
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import com.example.core.common.GitHubUrlParser
import com.example.core.filesystem.ImportPreviewItem
import com.example.core.security.PathSafety
import com.example.domain.models.CreateGitHubRepoRequest
import com.example.domain.models.GitBlameLine
import com.example.domain.models.GitBranch
import com.example.domain.models.GitCommit
import com.example.domain.models.GitDiff
import com.example.domain.models.GitFile
import com.example.domain.models.GitHubContributor
import com.example.domain.models.GitHubRelease
import com.example.domain.models.GitHubRepo
import com.example.domain.models.GitReflogEntry
import com.example.domain.models.GitRemote
import com.example.domain.models.GitStatus
import com.example.domain.models.GitTag
import com.example.domain.models.Issue
import com.example.domain.models.MergeConflictFile
import com.example.domain.models.PullRequest
import com.example.domain.models.RebaseStep
import com.example.domain.models.Repository
import com.example.domain.models.ResetMode
import com.example.domain.models.WorkflowRun
import com.example.domain.repositories.GitAuthor
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RepositoriesUiState(
  val localRepos: List<Repository> = emptyList(),
  val gitHubRepos: List<GitHubRepo> = emptyList(),
  val searchResults: List<GitHubRepo> = emptyList(),
  val hasActiveGitHubAccount: Boolean = false,
  val advancedMode: Boolean = false,
  val cloneProgressText: String? = null,
  val cloneProgressPercent: Int = 0,
  val isBusy: Boolean = false,
  val feedback: String? = null,
  val error: GitFlowError? = null,
  // Workspace state for active repo
  val openRepo: Repository? = null,
  val currentDir: String = "",
  val files: List<GitFile> = emptyList(),
  val selectedPaths: Set<String> = emptySet(),
  val editingFilePath: String? = null,
  val editingFileContent: String = "",
  val status: GitStatus? = null,
  val branches: List<GitBranch> = emptyList(),
  val commits: List<GitCommit> = emptyList(),
  val selectedCommitDiff: GitDiff? = null,
  val selectedCommitSha: String? = null,
  val conflicts: List<MergeConflictFile> = emptyList(),
  val remotes: List<GitRemote> = emptyList(),
  val tags: List<GitTag> = emptyList(),
  val gitConfig: Map<String, String> = emptyMap(),
  val importPreview: List<ImportPreviewItem>? = null,
  // Non-null only when the preview came from a folder tree import; drives the root-folder option.
  val importRootFolderName: String? = null,
  val importIncludeRootFolder: Boolean = false,
  // GitHub repo features
  val pullRequests: List<PullRequest> = emptyList(),
  val issues: List<Issue> = emptyList(),
  val releases: List<GitHubRelease> = emptyList(),
  val contributors: List<GitHubContributor> = emptyList(),
  val workflowRuns: List<WorkflowRun> = emptyList(),
  val selectedWorkflowLog: String? = null,
  val reflog: List<GitReflogEntry> = emptyList(),
  val blameFilePath: String? = null,
  val blameLines: List<GitBlameLine> = emptyList(),
  val isLoadingBlame: Boolean = false,
  val fileHistoryPath: String? = null,
  val fileHistory: List<GitCommit> = emptyList(),
  val isGeneratingPr: Boolean = false,
  val generatedPrTitle: String? = null,
  val generatedPrBody: String? = null,
  val prGenerationError: String? = null,
)

class RepositoriesViewModel(private val container: AppContainer) : ViewModel() {

  private val _uiState = MutableStateFlow(RepositoriesUiState())
  val uiState: StateFlow<RepositoriesUiState> = _uiState.asStateFlow()

  // Last picked SAF tree URI so the folder-import preview can be recomputed when the user toggles
  // between "contents only" and "keep folder".
  private var pendingImportTreeUri: Uri? = null

  init {
    viewModelScope.launch {
      combine(
        container.catalogRepository.observeRepositories(),
        container.accountRepository.observeAccounts(),
        container.settingsRepository.observeSettings(),
      ) { repos, accounts, settings ->
        Triple(repos, accounts.any { it.isActive } || accounts.isNotEmpty(), settings.advancedModeEnabled)
      }.collect { (repos, hasAccount, advanced) ->
        _uiState.update { state ->
          val updatedOpen = state.openRepo?.let { open -> repos.firstOrNull { it.id == open.id } ?: open }
          state.copy(
            localRepos = repos,
            hasActiveGitHubAccount = hasAccount,
            advancedMode = advanced,
            openRepo = updatedOpen,
          )
        }
      }
    }

    viewModelScope.launch {
      container.repoMutationEvents.collect { changedRepoId ->
        val open = _uiState.value.openRepo ?: return@collect
        if (changedRepoId == "*" || changedRepoId == open.id) {
          refreshWorkspaceInternal(notifyOthers = false)
        }
      }
    }
  }

  fun createLocalRepository(name: String, initialBranch: String = "main", createReadme: Boolean = true) {
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, error = null) }
      val safeName = runCatching { PathSafety.sanitizeFileName(name) }.getOrElse {
        _uiState.update { s -> s.copy(isBusy = false, error = GitFlowError.fromThrowable(it, "Create repository")) }
        return@launch
      }
      val dir = uniqueRepoDir(safeName)
      when (val initRes = container.gitManager.initialize(dir.absolutePath, initialBranch.ifBlank { "main" })) {
        is AppResult.Success -> {
          if (createReadme) {
            File(dir, "README.md").writeText("# $safeName\n\nCreated locally with GitFlow.\n")
            container.gitManager.stage(dir.absolutePath, listOf("README.md"))
            val settings = container.settingsRepository.getSettings()
            val acct = container.accountRepository.getActiveAccount()
            container.gitManager.commit(
              dir.absolutePath,
              "Initial commit",
              GitAuthor(acct?.displayName ?: settings.defaultAuthorName, acct?.email ?: settings.defaultAuthorEmail),
            )
          }
          val repo =
            Repository(
              id = UUID.randomUUID().toString(),
              name = safeName,
              localPath = dir.absolutePath,
              defaultBranch = initialBranch.ifBlank { "main" },
              currentBranch = initialBranch.ifBlank { "main" },
            )
          container.catalogRepository.upsertRepository(repo)
          container.settingsRepository.updateSettings { it.copy(activeRepositoryId = repo.id) }
          container.notifyRepositoryChanged(repo.id)
          _uiState.update { it.copy(isBusy = false, feedback = "Created repository '$safeName'.") }
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = initRes.error) }
      }
    }
  }

  fun cloneRepository(url: String, customName: String = "", ownerHint: String? = null, isPrivate: Boolean = false) {
    viewModelScope.launch {
      val trimmedUrl = url.trim()
      if (trimmedUrl.isBlank()) {
        _uiState.update { it.copy(error = GitFlowError("URL Required", "Enter a Git clone URL.")) }
        return@launch
      }
      val derivedName =
        customName.trim().ifBlank {
          trimmedUrl.substringAfterLast('/').removeSuffix(".git").ifBlank { "repository" }
        }
      val safeName = PathSafety.sanitizeFileName(derivedName)
      val destDir = uniqueRepoDir(safeName)

      _uiState.update { it.copy(isBusy = true, error = null, cloneProgressText = "Connecting...", cloneProgressPercent = 0) }
      val creds = container.accountRepository.getActiveCredentials()
      val res =
        container.gitManager.clone(
          url = trimmedUrl,
          path = destDir.absolutePath,
          credentials = creds,
        ) { task, pct ->
          _uiState.update { it.copy(cloneProgressText = task, cloneProgressPercent = pct) }
        }

      when (res) {
        is AppResult.Success -> {
          val branch = (container.gitManager.validateRepository(destDir.absolutePath) as? AppResult.Success)?.data ?: "main"
          val parsedOwner = ownerHint ?: GitHubUrlParser.extractOwner(trimmedUrl)
          val repo =
            Repository(
              id = UUID.randomUUID().toString(),
              name = safeName,
              localPath = destDir.absolutePath,
              remoteUrl = trimmedUrl,
              owner = parsedOwner,
              defaultBranch = branch,
              currentBranch = branch,
              isPrivate = isPrivate,
            )
          container.catalogRepository.upsertRepository(repo)
          container.settingsRepository.updateSettings { it.copy(activeRepositoryId = repo.id) }
          container.notifyRepositoryChanged(repo.id)
          _uiState.update {
            it.copy(isBusy = false, cloneProgressText = null, feedback = "Cloned '$safeName' successfully.")
          }
        }
        is AppResult.Failure -> {
          destDir.deleteRecursively()
          _uiState.update { it.copy(isBusy = false, cloneProgressText = null, error = res.error) }
        }
      }
    }
  }

  fun importExistingLocalRepository(path: String) {
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, error = null) }
      when (val check = container.gitManager.validateRepository(path.trim())) {
        is AppResult.Success -> {
          val dir = File(path.trim())
          val remotes = (container.gitManager.listRemotes(dir.absolutePath) as? AppResult.Success)?.data.orEmpty()
          val originUrl = remotes.firstOrNull { it.name == "origin" }?.fetchUrl ?: remotes.firstOrNull()?.fetchUrl
          val repo =
            Repository(
              id = UUID.randomUUID().toString(),
              name = dir.name,
              localPath = dir.absolutePath,
              remoteUrl = originUrl,
              owner = originUrl?.let(GitHubUrlParser::extractOwner),
              defaultBranch = check.data,
              currentBranch = check.data,
            )
          container.catalogRepository.upsertRepository(repo)
          container.settingsRepository.updateSettings { it.copy(activeRepositoryId = repo.id) }
          container.notifyRepositoryChanged(repo.id)
          _uiState.update { it.copy(isBusy = false, feedback = "Imported repository '${dir.name}'.") }
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = check.error) }
      }
    }
  }

  fun deleteLocalRepository(repo: Repository, deleteFilesFromDisk: Boolean) {
    viewModelScope.launch {
      container.aiConfigRepository.deleteConversationsForRepository(repo.id)
      container.catalogRepository.deleteRepository(repo.id)
      if (deleteFilesFromDisk) {
        File(repo.localPath).deleteRecursively()
      }
      container.notifyRepositoryChanged(repo.id)
      _uiState.update {
        it.copy(
          openRepo = if (it.openRepo?.id == repo.id) null else it.openRepo,
          feedback = "Removed '${repo.name}'.",
        )
      }
    }
  }

  fun loadMyGitHubRepositories() {
    viewModelScope.launch {
      val creds = container.accountRepository.getActiveCredentials()
      if (creds == null) {
        _uiState.update {
          it.copy(error = GitFlowError("GitHub Not Connected", "Add a GitHub account in Settings first."))
        }
        return@launch
      }
      _uiState.update { it.copy(isBusy = true, error = null) }
      when (val res = container.gitHubRepository.listUserRepositories(creds.token)) {
        is AppResult.Success -> _uiState.update { it.copy(isBusy = false, gitHubRepos = res.data) }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
    }
  }

  fun searchGitHubRepositories(query: String) {
    if (query.isBlank()) return
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, error = null) }
      val token = container.accountRepository.getActiveCredentials()?.token
      when (val res = container.gitHubRepository.searchRepositories(token, query.trim())) {
        is AppResult.Success -> _uiState.update { it.copy(isBusy = false, searchResults = res.data) }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
    }
  }

  fun createGitHubRepository(request: CreateGitHubRepoRequest, cloneAfterCreate: Boolean) {
    viewModelScope.launch {
      val creds = container.accountRepository.getActiveCredentials()
      if (creds == null) {
        _uiState.update {
          it.copy(error = GitFlowError("GitHub Not Connected", "Connect your GitHub account in Settings."))
        }
        return@launch
      }
      _uiState.update { it.copy(isBusy = true, error = null) }
      when (val res = container.gitHubRepository.createRepository(creds.token, request)) {
        is AppResult.Success -> {
          val created = res.data
          _uiState.update {
            it.copy(
              isBusy = false,
              gitHubRepos = listOf(created) + it.gitHubRepos,
              feedback = "Created GitHub repo '${created.fullName}'.",
            )
          }
          if (cloneAfterCreate) {
            cloneRepository(created.cloneUrl, created.name, created.ownerLogin, created.isPrivate)
          }
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
    }
  }

  fun deleteGitHubRepository(repo: GitHubRepo) {
    viewModelScope.launch {
      val creds = container.accountRepository.getActiveCredentials() ?: return@launch
      _uiState.update { it.copy(isBusy = true, error = null) }
      when (val res = container.gitHubRepository.deleteRepository(creds.token, repo.ownerLogin, repo.name)) {
        is AppResult.Success ->
          _uiState.update {
            it.copy(
              isBusy = false,
              gitHubRepos = it.gitHubRepos.filterNot { r -> r.id == repo.id },
              feedback = "Deleted GitHub repository '${repo.fullName}'.",
            )
          }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
    }
  }

  fun openRepositoryWorkspace(repoId: String) {
    viewModelScope.launch {
      val repo = container.catalogRepository.getRepository(repoId) ?: return@launch
      container.catalogRepository.markOpened(repoId)
      container.settingsRepository.updateSettings { it.copy(activeRepositoryId = repoId) }
      _uiState.update {
        it.copy(
          openRepo = repo,
          currentDir = "",
          selectedPaths = emptySet(),
          editingFilePath = null,
          selectedCommitDiff = null,
          selectedWorkflowLog = null,
        )
      }
      refreshWorkspace()
    }
  }

  fun refreshWorkspace() {
    viewModelScope.launch { refreshWorkspaceInternal(notifyOthers = false) }
  }

  private suspend fun refreshWorkspaceInternal(notifyOthers: Boolean) {
    val open = _uiState.value.openRepo ?: return
    val repo = container.catalogRepository.getRepository(open.id) ?: open
    val status = (container.gitManager.status(repo.localPath) as? AppResult.Success)?.data
    val files =
      (container.fileOperations.listDirectory(repo.localPath, _uiState.value.currentDir, status)
        as? AppResult.Success)?.data.orEmpty()
    val branches = (container.gitManager.listBranches(repo.localPath) as? AppResult.Success)?.data.orEmpty()
    val commits = (container.gitManager.getHistory(repo.localPath, 80) as? AppResult.Success)?.data.orEmpty()
    val conflicts = (container.gitManager.getConflicts(repo.localPath) as? AppResult.Success)?.data.orEmpty()
    val remotes = (container.gitManager.listRemotes(repo.localPath) as? AppResult.Success)?.data.orEmpty()
    val tags = (container.gitManager.listTags(repo.localPath) as? AppResult.Success)?.data.orEmpty()
    val config = (container.gitManager.getConfig(repo.localPath) as? AppResult.Success)?.data.orEmpty()
    val reflog = (container.gitManager.getReflog(repo.localPath, 30) as? AppResult.Success)?.data.orEmpty()

    val originUrl =
      remotes.firstOrNull { it.name == "origin" }?.fetchUrl?.takeIf { it.isNotBlank() }
        ?: remotes.firstOrNull()?.fetchUrl?.takeIf { it.isNotBlank() }
    val resolvedOwner = originUrl?.let(GitHubUrlParser::extractOwner) ?: repo.owner
    val resolvedBranch = status?.currentBranch ?: repo.currentBranch

    val syncedRepo =
      repo.copy(
        currentBranch = resolvedBranch,
        remoteUrl = originUrl,
        owner = if (originUrl == null) null else resolvedOwner,
      )
    if (syncedRepo != repo) {
      container.catalogRepository.upsertRepository(syncedRepo)
    }

    _uiState.update {
      it.copy(
        openRepo = syncedRepo,
        status = status,
        files = files,
        branches = branches,
        commits = commits,
        conflicts = conflicts,
        remotes = remotes,
        tags = tags,
        gitConfig = config,
        reflog = reflog,
      )
    }
    if (notifyOthers) {
      container.notifyRepositoryChanged(syncedRepo.id)
    }
  }

  fun navigateDirectory(relativeDir: String) {
    _uiState.update { it.copy(currentDir = relativeDir, selectedPaths = emptySet()) }
    refreshWorkspace()
  }

  fun navigateUpDirectory() {
    val cur = _uiState.value.currentDir
    if (cur.isBlank()) return
    val parent = cur.substringBeforeLast('/', "")
    navigateDirectory(parent)
  }

  fun toggleFileSelection(relativePath: String) {
    _uiState.update { state ->
      val next = state.selectedPaths.toMutableSet()
      if (!next.add(relativePath)) next.remove(relativePath)
      state.copy(selectedPaths = next)
    }
  }

  fun openFileForEditing(relativePath: String) {
    val repo = _uiState.value.openRepo ?: return
    viewModelScope.launch {
      when (val res = container.fileOperations.readTextFile(repo.localPath, relativePath)) {
        is AppResult.Success ->
          _uiState.update { it.copy(editingFilePath = relativePath, editingFileContent = res.data) }
        is AppResult.Failure -> _uiState.update { it.copy(error = res.error) }
      }
    }
  }

  fun updateEditingContent(content: String) {
    _uiState.update { it.copy(editingFileContent = content) }
  }

  fun saveEditedFile() {
    val repo = _uiState.value.openRepo ?: return
    val path = _uiState.value.editingFilePath ?: return
    val content = _uiState.value.editingFileContent
    viewModelScope.launch {
      when (val res = container.fileOperations.writeTextFile(repo.localPath, path, content)) {
        is AppResult.Success -> {
          refreshWorkspaceInternal(notifyOthers = true)
          _uiState.update { it.copy(editingFilePath = null, feedback = "Saved '$path'.") }
        }
        is AppResult.Failure -> _uiState.update { it.copy(error = res.error) }
      }
    }
  }

  fun closeEditor() {
    _uiState.update { it.copy(editingFilePath = null) }
  }

  fun createNewFile(fileName: String) {
    val repo = _uiState.value.openRepo ?: return
    val clean = runCatching { PathSafety.sanitizeFileName(fileName) }.getOrElse {
      _uiState.update { s -> s.copy(error = GitFlowError.fromThrowable(it, "Create file")) }
      return
    }
    val rel = if (_uiState.value.currentDir.isBlank()) clean else "${_uiState.value.currentDir}/$clean"
    viewModelScope.launch {
      when (val res = container.fileOperations.writeTextFile(repo.localPath, rel, "")) {
        is AppResult.Success -> {
          refreshWorkspaceInternal(notifyOthers = true)
          openFileForEditing(rel)
        }
        is AppResult.Failure -> _uiState.update { it.copy(error = res.error) }
      }
    }
  }

  fun createDirectory(dirName: String) {
    val repo = _uiState.value.openRepo ?: return
    val clean = runCatching { PathSafety.sanitizeFileName(dirName) }.getOrElse {
      _uiState.update { s -> s.copy(error = GitFlowError.fromThrowable(it, "Create folder")) }
      return
    }
    val rel = if (_uiState.value.currentDir.isBlank()) clean else "${_uiState.value.currentDir}/$clean"
    runWorkspaceOp("Created folder '$clean'") { container.fileOperations.createDirectory(repo.localPath, rel) }
  }

  fun renameEntry(oldPath: String, newName: String) {
    val repo = _uiState.value.openRepo ?: return
    viewModelScope.launch {
      when (val res = container.fileOperations.renameEntry(repo.localPath, oldPath, newName)) {
        is AppResult.Success -> {
          refreshWorkspaceInternal(notifyOthers = true)
          _uiState.update { it.copy(selectedPaths = emptySet(), feedback = "Renamed to '${res.data}'.") }
        }
        is AppResult.Failure -> _uiState.update { it.copy(error = res.error) }
      }
    }
  }

  fun deleteSelectedEntries() {
    val repo = _uiState.value.openRepo ?: return
    val paths = _uiState.value.selectedPaths.toList()
    if (paths.isEmpty()) return
    viewModelScope.launch {
      when (val res = container.fileOperations.deleteEntries(repo.localPath, paths)) {
        is AppResult.Success -> {
          refreshWorkspaceInternal(notifyOthers = true)
          _uiState.update { it.copy(selectedPaths = emptySet(), feedback = "Deleted ${paths.size} item(s).") }
        }
        is AppResult.Failure -> _uiState.update { it.copy(error = res.error) }
      }
    }
  }

  fun previewImportFiles(uris: List<Uri>) {
    val repo = _uiState.value.openRepo ?: return
    if (uris.isEmpty()) return
    pendingImportTreeUri = null
    viewModelScope.launch {
      _uiState.update { it.copy(importRootFolderName = null, importIncludeRootFolder = false) }
      when (val res = container.safImportManager.previewFiles(uris, repo.localPath, _uiState.value.currentDir)) {
        is AppResult.Success -> _uiState.update { it.copy(importPreview = res.data) }
        is AppResult.Failure -> _uiState.update { it.copy(error = res.error) }
      }
    }
  }

  fun previewImportFolder(treeUri: Uri) {
    if (_uiState.value.openRepo == null) return
    pendingImportTreeUri = treeUri
    loadFolderImportPreview(treeUri, includeRootFolder = false)
  }

  /**
   * Switches the pending folder import between keeping the selected folder itself
   * (`Stats/app.py`) and importing only its contents (`app.py`).
   */
  fun setImportIncludeRootFolder(includeRootFolder: Boolean) {
    val treeUri = pendingImportTreeUri ?: return
    if (_uiState.value.importIncludeRootFolder == includeRootFolder) return
    loadFolderImportPreview(treeUri, includeRootFolder)
  }

  private fun loadFolderImportPreview(treeUri: Uri, includeRootFolder: Boolean) {
    val repo = _uiState.value.openRepo ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true) }
      when (
        val res =
          container.safImportManager.previewFolderTree(
            treeUri = treeUri,
            repoRootPath = repo.localPath,
            targetSubdir = _uiState.value.currentDir,
            preserveRootFolderName = includeRootFolder,
          )
      ) {
        is AppResult.Success ->
          _uiState.update {
            it.copy(
              isBusy = false,
              importPreview = res.data.items,
              importRootFolderName = res.data.rootFolderName,
              importIncludeRootFolder = includeRootFolder,
            )
          }
        is AppResult.Failure ->
          _uiState.update {
            it.copy(
              isBusy = false,
              error = res.error,
              importPreview = null,
              importRootFolderName = null,
              importIncludeRootFolder = false,
            )
          }
      }
    }
  }

  fun confirmImportIntoWorkspace() {
    val repo = _uiState.value.openRepo ?: return
    val items = _uiState.value.importPreview ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true) }
      when (val res = container.safImportManager.executeImport(items, repo.localPath)) {
        is AppResult.Success -> {
          if (res.data.importedPaths.isNotEmpty()) {
            container.gitManager.stage(repo.localPath, res.data.importedPaths)
          }
          refreshWorkspaceInternal(notifyOthers = true)
          pendingImportTreeUri = null
          _uiState.update {
            it.copy(
              isBusy = false,
              importPreview = null,
              importRootFolderName = null,
              importIncludeRootFolder = false,
              feedback = "Imported and staged ${res.data.importedPaths.size} file(s).",
            )
          }
        }
        is AppResult.Failure -> {
          pendingImportTreeUri = null
          _uiState.update {
            it.copy(
              isBusy = false,
              importPreview = null,
              importRootFolderName = null,
              importIncludeRootFolder = false,
              error = res.error,
            )
          }
        }
      }
    }
  }

  fun dismissImportPreview() {
    pendingImportTreeUri = null
    _uiState.update {
      it.copy(importPreview = null, importRootFolderName = null, importIncludeRootFolder = false)
    }
  }

  fun pull() {
    val repo = _uiState.value.openRepo ?: return
    val targetBranch = _uiState.value.status?.currentBranch ?: repo.currentBranch
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, error = null) }
      val creds = container.accountRepository.getActiveCredentials()
      when (val res = container.gitManager.pull(repo.localPath, branch = targetBranch, credentials = creds)) {
        is AppResult.Success -> {
          container.catalogRepository.upsertRepository(repo.copy(lastSyncedAt = System.currentTimeMillis()))
          refreshWorkspaceInternal(notifyOthers = true)
          _uiState.update { it.copy(isBusy = false, feedback = "Pulled latest changes on '$targetBranch'.") }
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
    }
  }

  fun push(force: Boolean = false) {
    val repo = _uiState.value.openRepo ?: return
    val targetBranch = _uiState.value.status?.currentBranch ?: repo.currentBranch
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, error = null) }
      val creds = container.accountRepository.getActiveCredentials()
      when (
        val res =
          container.gitManager.push(repo.localPath, branch = targetBranch, credentials = creds, force = force)
      ) {
        is AppResult.Success -> {
          container.catalogRepository.upsertRepository(repo.copy(lastSyncedAt = System.currentTimeMillis()))
          refreshWorkspaceInternal(notifyOthers = true)
          _uiState.update { it.copy(isBusy = false, feedback = "Pushed '$targetBranch' to remote.") }
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
    }
  }

  fun fetch() {
    val repo = _uiState.value.openRepo ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, error = null) }
      val creds = container.accountRepository.getActiveCredentials()
      when (val res = container.gitManager.fetch(repo.localPath, credentials = creds)) {
        is AppResult.Success -> {
          refreshWorkspaceInternal(notifyOthers = true)
          _uiState.update { it.copy(isBusy = false, feedback = "Fetched remote refs.") }
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
    }
  }

  fun createBranch(name: String, checkout: Boolean = true) {
    val repo = _uiState.value.openRepo ?: return
    viewModelScope.launch {
      when (val res = container.gitManager.createBranch(repo.localPath, name, checkout)) {
        is AppResult.Success -> {
          refreshWorkspaceInternal(notifyOthers = true)
          _uiState.update { it.copy(feedback = "Created branch '${res.data.name}'.") }
        }
        is AppResult.Failure -> _uiState.update { it.copy(error = res.error) }
      }
    }
  }

  fun checkoutBranch(name: String) {
    val repo = _uiState.value.openRepo ?: return
    runWorkspaceOp("Switched to '$name'") { container.gitManager.checkout(repo.localPath, name) }
  }

  fun deleteBranch(name: String, force: Boolean = false) {
    val repo = _uiState.value.openRepo ?: return
    runWorkspaceOp("Deleted branch '$name'") { container.gitManager.deleteBranch(repo.localPath, name, force) }
  }

  fun mergeBranch(name: String) {
    val repo = _uiState.value.openRepo ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true) }
      when (val res = container.gitManager.merge(repo.localPath, name)) {
        is AppResult.Success -> {
          val msg =
            if (res.data.hasConflicts) "Merge has conflicts in ${res.data.conflictingPaths.size} file(s)."
            else res.data.summary
          refreshWorkspaceInternal(notifyOthers = true)
          _uiState.update { it.copy(isBusy = false, feedback = msg) }
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
    }
  }

  fun resolveConflict(filePath: String, content: String) {
    val repo = _uiState.value.openRepo ?: return
    runWorkspaceOp("Resolved conflict in '$filePath'") {
      container.gitManager.resolveConflict(repo.localPath, filePath, content)
    }
  }

  fun inspectCommitDiff(commitSha: String) {
    val repo = _uiState.value.openRepo ?: return
    viewModelScope.launch {
      when (val res = container.gitManager.getCommitDiff(repo.localPath, commitSha)) {
        is AppResult.Success ->
          _uiState.update { it.copy(selectedCommitSha = commitSha, selectedCommitDiff = res.data) }
        is AppResult.Failure -> _uiState.update { it.copy(error = res.error) }
      }
    }
  }

  fun closeCommitDiff() {
    _uiState.update { it.copy(selectedCommitSha = null, selectedCommitDiff = null) }
  }

  fun cherryPick(sha: String) {
    val repo = _uiState.value.openRepo ?: return
    viewModelScope.launch {
      when (val res = container.gitManager.cherryPick(repo.localPath, sha)) {
        is AppResult.Success -> {
          refreshWorkspaceInternal(notifyOthers = true)
          _uiState.update { it.copy(feedback = "Cherry-picked ${sha.take(7)} -> ${res.data.shortSha}.") }
        }
        is AppResult.Failure -> _uiState.update { it.copy(error = res.error) }
      }
    }
  }

  fun revertCommit(sha: String) {
    val repo = _uiState.value.openRepo ?: return
    viewModelScope.launch {
      when (val res = container.gitManager.revertCommit(repo.localPath, sha)) {
        is AppResult.Success -> {
          refreshWorkspaceInternal(notifyOthers = true)
          _uiState.update { it.copy(feedback = "Reverted ${sha.take(7)} in ${res.data.shortSha}.") }
        }
        is AppResult.Failure -> _uiState.update { it.copy(error = res.error) }
      }
    }
  }

  fun resetTo(ref: String, mode: ResetMode) {
    val repo = _uiState.value.openRepo ?: return
    runWorkspaceOp("Reset ($mode) to ${ref.take(7)}") {
      container.gitManager.reset(repo.localPath, ref, mode)
    }
  }

  fun runInteractiveRebase(upstreamSha: String, steps: List<RebaseStep>) {
    val repo = _uiState.value.openRepo ?: return
    runWorkspaceOp("Interactive rebase completed") {
      container.gitManager.interactiveRebase(repo.localPath, upstreamSha, steps)
    }
  }

  fun addRemote(name: String, url: String) {
    val repo = _uiState.value.openRepo ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, error = null) }
      when (val res = container.gitManager.addRemote(repo.localPath, name.trim(), url.trim())) {
        is AppResult.Success -> {
          refreshWorkspaceInternal(notifyOthers = true)
          _uiState.update { it.copy(isBusy = false, feedback = "Saved remote '${name.trim()}'.") }
          if (!_uiState.value.openRepo?.owner.isNullOrBlank()) {
            loadGitHubRepoFeatures()
          }
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
    }
  }

  fun removeRemote(name: String) {
    val repo = _uiState.value.openRepo ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, error = null) }
      when (val res = container.gitManager.removeRemote(repo.localPath, name)) {
        is AppResult.Success -> {
          refreshWorkspaceInternal(notifyOthers = true)
          val stillHasOwner = !_uiState.value.openRepo?.owner.isNullOrBlank()
          _uiState.update {
            it.copy(
              isBusy = false,
              feedback = "Removed remote '$name'.",
              pullRequests = if (stillHasOwner) it.pullRequests else emptyList(),
              issues = if (stillHasOwner) it.issues else emptyList(),
              releases = if (stillHasOwner) it.releases else emptyList(),
              contributors = if (stillHasOwner) it.contributors else emptyList(),
              workflowRuns = if (stillHasOwner) it.workflowRuns else emptyList(),
            )
          }
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
    }
  }

  fun createTag(name: String, message: String?) {
    val repo = _uiState.value.openRepo ?: return
    viewModelScope.launch {
      when (val res = container.gitManager.createTag(repo.localPath, name, message)) {
        is AppResult.Success -> {
          refreshWorkspaceInternal(notifyOthers = true)
          _uiState.update { it.copy(feedback = "Created tag '${res.data.name}'.") }
        }
        is AppResult.Failure -> _uiState.update { it.copy(error = res.error) }
      }
    }
  }

  fun updateGitConfig(section: String, name: String, value: String) {
    val repo = _uiState.value.openRepo ?: return
    runWorkspaceOp("Updated $section.$name") {
      container.gitManager.setConfig(repo.localPath, section, null, name, value)
    }
  }

  fun loadGitHubRepoFeatures() {
    val repo = _uiState.value.openRepo ?: return
    val parsed = GitHubUrlParser.parse(repo.remoteUrl)
    val owner = parsed?.owner ?: repo.owner ?: return
    val repoName = parsed?.repoName ?: repo.name
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, error = null) }
      val token = container.accountRepository.getActiveCredentials()?.token
      val prs = container.gitHubRepository.listPullRequests(token, owner, repoName)
      val issues = container.gitHubRepository.listIssues(token, owner, repoName)
      val releases = container.gitHubRepository.listReleases(token, owner, repoName)
      val contribs = container.gitHubRepository.listContributors(token, owner, repoName)
      val runs = container.gitHubRepository.listWorkflowRuns(token, owner, repoName)
      _uiState.update {
        it.copy(
          isBusy = false,
          pullRequests = (prs as? AppResult.Success)?.data.orEmpty(),
          issues = (issues as? AppResult.Success)?.data.orEmpty(),
          releases = (releases as? AppResult.Success)?.data.orEmpty(),
          contributors = (contribs as? AppResult.Success)?.data.orEmpty(),
          workflowRuns = (runs as? AppResult.Success)?.data.orEmpty(),
          error = (prs as? AppResult.Failure)?.error,
        )
      }
    }
  }

  fun createPullRequest(title: String, body: String, head: String, base: String) {
    val repo = _uiState.value.openRepo ?: return
    val parsed = GitHubUrlParser.parse(repo.remoteUrl)
    val owner = parsed?.owner ?: repo.owner ?: return
    val repoName = parsed?.repoName ?: repo.name
    viewModelScope.launch {
      val creds = container.accountRepository.getActiveCredentials()
      if (creds == null) {
        _uiState.update { it.copy(error = GitFlowError("Account Required", "Connect GitHub in Settings.")) }
        return@launch
      }
      _uiState.update { it.copy(isBusy = true) }
      when (
        val res =
          container.gitHubRepository.createPullRequest(creds.token, owner, repoName, title, body, head, base)
      ) {
        is AppResult.Success -> {
          _uiState.update {
            it.copy(
              isBusy = false,
              pullRequests = listOf(res.data) + it.pullRequests,
              feedback = "Opened PR #${res.data.number}.",
            )
          }
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
    }
  }

  fun createIssue(title: String, body: String) {
    val repo = _uiState.value.openRepo ?: return
    val parsed = GitHubUrlParser.parse(repo.remoteUrl)
    val owner = parsed?.owner ?: repo.owner ?: return
    val repoName = parsed?.repoName ?: repo.name
    viewModelScope.launch {
      val creds = container.accountRepository.getActiveCredentials()
      if (creds == null) {
        _uiState.update { it.copy(error = GitFlowError("Account Required", "Connect GitHub in Settings.")) }
        return@launch
      }
      _uiState.update { it.copy(isBusy = true) }
      when (val res = container.gitHubRepository.createIssue(creds.token, owner, repoName, title, body)) {
        is AppResult.Success -> {
          _uiState.update {
            it.copy(
              isBusy = false,
              issues = listOf(res.data) + it.issues,
              feedback = "Created issue #${res.data.number}.",
            )
          }
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
    }
  }

  fun loadWorkflowLog(runId: Long) {
    val repo = _uiState.value.openRepo ?: return
    val parsed = GitHubUrlParser.parse(repo.remoteUrl)
    val owner = parsed?.owner ?: repo.owner ?: return
    val repoName = parsed?.repoName ?: repo.name
    viewModelScope.launch {
      val token = container.accountRepository.getActiveCredentials()?.token
      when (val res = container.gitHubRepository.getWorkflowRunLogsSnippet(token, owner, repoName, runId)) {
        is AppResult.Success -> _uiState.update { it.copy(selectedWorkflowLog = res.data) }
        is AppResult.Failure -> _uiState.update { it.copy(error = res.error) }
      }
    }
  }

  fun closeWorkflowLog() {
    _uiState.update { it.copy(selectedWorkflowLog = null) }
  }

  fun undoLastOperation() {
    val repo = _uiState.value.openRepo ?: return
    val previous = _uiState.value.reflog.firstOrNull()?.oldSha
    if (previous.isNullOrBlank() || previous.all { it == '0' }) {
      _uiState.update {
        it.copy(error = GitFlowError("Nothing to Undo", "No previous HEAD state was found in the reflog."))
      }
      return
    }
    runWorkspaceOp("Undid last operation (restored ${previous.take(7)})") {
      container.gitManager.reset(repo.localPath, previous, ResetMode.HARD)
    }
  }

  fun restoreToReflog(newSha: String) {
    val repo = _uiState.value.openRepo ?: return
    runWorkspaceOp("Restored to ${newSha.take(7)}") {
      container.gitManager.reset(repo.localPath, newSha, ResetMode.HARD)
    }
  }

  fun loadBlame(filePath: String) {
    val repo = _uiState.value.openRepo ?: return
    viewModelScope.launch {
      _uiState.update {
        it.copy(blameFilePath = filePath, blameLines = emptyList(), isLoadingBlame = true, error = null)
      }
      when (val res = container.gitManager.blame(repo.localPath, filePath)) {
        is AppResult.Success ->
          _uiState.update { it.copy(isLoadingBlame = false, blameLines = res.data) }
        is AppResult.Failure ->
          _uiState.update {
            it.copy(isLoadingBlame = false, blameFilePath = null, blameLines = emptyList(), error = res.error)
          }
      }
    }
  }

  fun closeBlame() {
    _uiState.update { it.copy(blameFilePath = null, blameLines = emptyList(), isLoadingBlame = false) }
  }

  fun loadFileHistory(filePath: String) {
    val repo = _uiState.value.openRepo ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(fileHistoryPath = filePath, fileHistory = emptyList(), error = null) }
      when (val res = container.gitManager.getFileHistory(repo.localPath, filePath)) {
        is AppResult.Success ->
          _uiState.update { it.copy(fileHistory = res.data) }
        is AppResult.Failure ->
          _uiState.update { it.copy(fileHistoryPath = null, fileHistory = emptyList(), error = res.error) }
      }
    }
  }

  fun closeFileHistory() {
    _uiState.update { it.copy(fileHistoryPath = null, fileHistory = emptyList()) }
  }

  fun generatePrDescription(head: String, base: String) {
    val repo = _uiState.value.openRepo ?: return
    if (_uiState.value.isGeneratingPr) return
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isGeneratingPr = true,
          prGenerationError = null,
          generatedPrTitle = null,
          generatedPrBody = null,
        )
      }
      val diff =
        (container.gitManager.getDiffBetween(repo.localPath, base, head) as? AppResult.Success)?.data
      val diffText = diff?.toPromptText().orEmpty()
      val commits = _uiState.value.commits.take(10).map { it.message }
      when (
        val res =
          container.aiWritingAssistant.generatePullRequest(
            diffText = diffText,
            commitMessages = commits,
            head = head,
            base = base,
            repositoryName = repo.name,
          )
      ) {
        is AppResult.Success ->
          _uiState.update {
            it.copy(
              isGeneratingPr = false,
              generatedPrTitle = res.data.title,
              generatedPrBody = res.data.body,
            )
          }
        is AppResult.Failure ->
          _uiState.update { it.copy(isGeneratingPr = false, prGenerationError = res.error.message) }
      }
    }
  }

  fun consumeGeneratedPr() {
    _uiState.update { it.copy(generatedPrTitle = null, generatedPrBody = null) }
  }

  fun clearPrGenerationError() {
    _uiState.update { it.copy(prGenerationError = null) }
  }

  fun clearFeedback() {
    _uiState.update { it.copy(feedback = null) }
  }

  fun dismissMessages() {
    _uiState.update { it.copy(error = null, feedback = null) }
  }

  private fun runWorkspaceOp(successMessage: String, op: suspend () -> AppResult<Unit>) {
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, error = null) }
      when (val res = op()) {
        is AppResult.Success -> {
          refreshWorkspaceInternal(notifyOthers = true)
          _uiState.update { it.copy(isBusy = false, feedback = successMessage) }
        }
        is AppResult.Failure -> {
          refreshWorkspaceInternal(notifyOthers = false)
          _uiState.update { it.copy(isBusy = false, error = res.error) }
        }
      }
    }
  }

  private fun uniqueRepoDir(name: String): File {
    var candidate = File(container.repositoriesRootDir, name)
    var index = 1
    while (candidate.exists()) {
      candidate = File(container.repositoriesRootDir, "${name}_$index")
      index++
    }
    return candidate
  }
}
