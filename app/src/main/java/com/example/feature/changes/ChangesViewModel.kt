package com.example.feature.changes

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import com.example.core.common.GitHubUrlParser
import com.example.core.filesystem.ImportPreviewItem
import com.example.domain.models.ChangedFile
import com.example.domain.models.DiffHunk
import com.example.domain.models.GitDiff
import com.example.domain.models.GitStatus
import com.example.domain.models.Repository
import com.example.domain.repositories.GitAuthor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChangesUiState(
  val repositories: List<Repository> = emptyList(),
  val activeRepository: Repository? = null,
  val status: GitStatus? = null,
  val unstagedDiff: GitDiff = GitDiff(),
  val stagedDiff: GitDiff = GitDiff(),
  val advancedMode: Boolean = false,
  val commitMessage: String = "",
  val amendLastCommit: Boolean = false,
  val customAuthorName: String = "",
  val customAuthorEmail: String = "",
  val importPreview: List<ImportPreviewItem>? = null,
  // Non-null only when the preview came from a folder tree import; drives the root-folder option.
  val importRootFolderName: String? = null,
  val importIncludeRootFolder: Boolean = false,
  val importSummaryMessage: String? = null,
  val isBusy: Boolean = false,
  val feedbackMessage: String? = null,
  val error: GitFlowError? = null,
)

class ChangesViewModel(private val container: AppContainer) : ViewModel() {

  private val _uiState = MutableStateFlow(ChangesUiState())
  val uiState: StateFlow<ChangesUiState> = _uiState.asStateFlow()

  // Last picked SAF tree URI so the folder-import preview can be recomputed when the user toggles
  // between "contents only" and "keep folder".
  private var pendingImportTreeUri: Uri? = null

  init {
    viewModelScope.launch {
      combine(
        container.catalogRepository.observeRepositories(),
        container.settingsRepository.observeSettings(),
      ) { repos, settings ->
        val active = repos.firstOrNull { it.id == settings.activeRepositoryId } ?: repos.firstOrNull()
        Triple(repos, active, settings)
      }.collect { (repos, active, settings) ->
        _uiState.update {
          it.copy(
            repositories = repos,
            activeRepository = active,
            advancedMode = settings.advancedModeEnabled,
            customAuthorName = it.customAuthorName.ifBlank { settings.defaultAuthorName },
            customAuthorEmail = it.customAuthorEmail.ifBlank { settings.defaultAuthorEmail },
          )
        }
        refreshActiveStatus()
      }
    }

    viewModelScope.launch {
      container.repoMutationEvents.collect { changedRepoId ->
        val active = _uiState.value.activeRepository ?: return@collect
        if (changedRepoId == "*" || changedRepoId == active.id) {
          refreshActiveStatus()
        }
      }
    }
  }

  fun selectRepository(repoId: String) {
    viewModelScope.launch {
      container.settingsRepository.updateSettings { it.copy(activeRepositoryId = repoId) }
    }
  }

  fun refreshActiveStatus() {
    val current = _uiState.value.activeRepository ?: return
    viewModelScope.launch {
      val repo = container.catalogRepository.getRepository(current.id) ?: current
      val statusRes = container.gitManager.status(repo.localPath)
      val unstagedRes = container.gitManager.getDiff(repo.localPath, path = null, staged = false)
      val stagedRes = container.gitManager.getDiff(repo.localPath, path = null, staged = true)
      val remotesRes = container.gitManager.listRemotes(repo.localPath)

      val statusData = (statusRes as? AppResult.Success)?.data
      val remotes = (remotesRes as? AppResult.Success)?.data.orEmpty()
      val originUrl =
        remotes.firstOrNull { it.name == "origin" }?.fetchUrl?.takeIf { it.isNotBlank() }
          ?: remotes.firstOrNull()?.fetchUrl?.takeIf { it.isNotBlank() }
      val resolvedOwner = originUrl?.let(GitHubUrlParser::extractOwner) ?: repo.owner
      val resolvedBranch = statusData?.currentBranch ?: repo.currentBranch
      val syncedRepo =
        repo.copy(
          currentBranch = resolvedBranch,
          remoteUrl = originUrl,
          owner = if (originUrl == null) null else resolvedOwner,
        )
      if (syncedRepo != repo) {
        container.catalogRepository.upsertRepository(syncedRepo)
      }

      _uiState.update { state ->
        state.copy(
          activeRepository = if (state.activeRepository?.id == syncedRepo.id) syncedRepo else state.activeRepository,
          status = statusData,
          unstagedDiff = (unstagedRes as? AppResult.Success)?.data ?: GitDiff(),
          stagedDiff = (stagedRes as? AppResult.Success)?.data ?: GitDiff(),
          error = (statusRes as? AppResult.Failure)?.error ?: state.error,
        )
      }
    }
  }

  fun updateCommitMessage(msg: String) {
    _uiState.update { it.copy(commitMessage = msg) }
  }

  fun toggleAmend(amend: Boolean) {
    _uiState.update { it.copy(amendLastCommit = amend) }
  }

  fun updateCustomAuthor(name: String, email: String) {
    _uiState.update { it.copy(customAuthorName = name, customAuthorEmail = email) }
  }

  fun stageFile(file: ChangedFile) {
    val repo = _uiState.value.activeRepository ?: return
    runRepoAction { container.gitManager.stage(repo.localPath, listOf(file.path)) }
  }

  fun unstageFile(file: ChangedFile) {
    val repo = _uiState.value.activeRepository ?: return
    runRepoAction { container.gitManager.unstage(repo.localPath, listOf(file.path)) }
  }

  fun stageAll() {
    val repo = _uiState.value.activeRepository ?: return
    val status = _uiState.value.status ?: return
    val paths = (status.unstaged + status.untracked).map { it.path }
    if (paths.isEmpty()) return
    runRepoAction { container.gitManager.stage(repo.localPath, paths) }
  }

  fun unstageAll() {
    val repo = _uiState.value.activeRepository ?: return
    val status = _uiState.value.status ?: return
    val paths = status.staged.map { it.path }
    if (paths.isEmpty()) return
    runRepoAction { container.gitManager.unstage(repo.localPath, paths) }
  }

  fun stageHunk(filePath: String, hunk: DiffHunk) {
    val repo = _uiState.value.activeRepository ?: return
    runRepoAction("Staged hunk in $filePath") {
      container.gitManager.stageHunk(repo.localPath, filePath, hunk)
    }
  }

  fun undoChanges(paths: List<String>) {
    val repo = _uiState.value.activeRepository ?: return
    runRepoAction("Reverted ${paths.size} file(s)") {
      container.gitManager.undoChanges(repo.localPath, paths)
    }
  }

  fun commitStaged() {
    val repo = _uiState.value.activeRepository ?: return
    val state = _uiState.value
    val msg = state.commitMessage.trim()
    if (msg.isEmpty()) {
      _uiState.update {
        it.copy(
          error = GitFlowError("Commit Message Required", "Enter a short summary of your changes.")
        )
      }
      return
    }
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, error = null) }
      val settings = container.settingsRepository.getSettings()
      val author =
        GitAuthor(
          name = state.customAuthorName.ifBlank { settings.defaultAuthorName },
          email = state.customAuthorEmail.ifBlank { settings.defaultAuthorEmail },
        )
      when (val res = container.gitManager.commit(repo.localPath, msg, author, state.amendLastCommit)) {
        is AppResult.Success -> {
          container.notifyRepositoryChanged(repo.id)
          _uiState.update {
            it.copy(
              isBusy = false,
              commitMessage = "",
              amendLastCommit = false,
              feedbackMessage = "Committed ${res.data.shortSha}: ${res.data.message}",
            )
          }
          refreshActiveStatus()
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
    }
  }

  fun saveAndSyncEasy() {
    val repo = _uiState.value.activeRepository ?: return
    val state = _uiState.value
    val msg = state.commitMessage.trim().ifBlank { "Update files via GitFlow" }
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, error = null, feedbackMessage = null) }
      val status = state.status
      val unstagedPaths =
        status?.let { (it.unstaged + it.untracked).map { f -> f.path } }.orEmpty()
      if (unstagedPaths.isNotEmpty()) {
        val stageRes = container.gitManager.stage(repo.localPath, unstagedPaths)
        if (stageRes is AppResult.Failure) {
          _uiState.update { it.copy(isBusy = false, error = stageRes.error) }
          return@launch
        }
      }
      val settings = container.settingsRepository.getSettings()
      val account = container.accountRepository.getActiveAccount()
      val author =
        GitAuthor(
          name = account?.displayName ?: settings.defaultAuthorName,
          email = account?.email ?: settings.defaultAuthorEmail,
        )
      val refreshedStatus = (container.gitManager.status(repo.localPath) as? AppResult.Success)?.data
      var createdCommit = false
      if (refreshedStatus != null && refreshedStatus.staged.isNotEmpty()) {
        val commitRes = container.gitManager.commit(repo.localPath, msg, author)
        if (commitRes is AppResult.Failure) {
          _uiState.update { it.copy(isBusy = false, error = commitRes.error) }
          return@launch
        }
        createdCommit = true
      }

      val remotes = (container.gitManager.listRemotes(repo.localPath) as? AppResult.Success)?.data.orEmpty()
      val hasRemote = remotes.isNotEmpty() || !repo.remoteUrl.isNullOrBlank()
      val targetBranch = refreshedStatus?.currentBranch ?: repo.currentBranch

      if (hasRemote) {
        val creds = container.accountRepository.getActiveCredentials()
        when (
          val pushRes =
            container.gitManager.push(
              repoPath = repo.localPath,
              branch = targetBranch,
              credentials = creds,
            )
        ) {
          is AppResult.Success -> {
            container.catalogRepository.upsertRepository(repo.copy(lastSyncedAt = System.currentTimeMillis()))
            container.notifyRepositoryChanged(repo.id)
            _uiState.update {
              it.copy(
                isBusy = false,
                commitMessage = if (createdCommit) "" else it.commitMessage,
                feedbackMessage =
                  if (createdCommit) "Committed and pushed '$targetBranch' to remote."
                  else "Pushed '$targetBranch' to remote.",
              )
            }
          }
          is AppResult.Failure -> {
            if (createdCommit) container.notifyRepositoryChanged(repo.id)
            _uiState.update {
              it.copy(
                isBusy = false,
                commitMessage = if (createdCommit) "" else it.commitMessage,
                error = pushRes.error,
              )
            }
          }
        }
      } else {
        if (createdCommit) container.notifyRepositoryChanged(repo.id)
        _uiState.update {
          it.copy(
            isBusy = false,
            commitMessage = if (createdCommit) "" else it.commitMessage,
            feedbackMessage =
              if (createdCommit) "Saved local commit. Add a remote URL in Repo Config to push."
              else null,
            error =
              if (!createdCommit) {
                GitFlowError(
                  title = "No Remote Configured",
                  message = "This repository has no remote URL configured yet.",
                  recoveryHint = "Open the repository's Config tab and add an 'origin' GitHub HTTPS URL.",
                )
              } else null,
          )
        }
      }
      refreshActiveStatus()
    }
  }

  fun pushCurrentBranch() {
    val repo = _uiState.value.activeRepository ?: return
    val targetBranch = _uiState.value.status?.currentBranch ?: repo.currentBranch
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, error = null, feedbackMessage = null) }
      val creds = container.accountRepository.getActiveCredentials()
      when (
        val res =
          container.gitManager.push(
            repoPath = repo.localPath,
            branch = targetBranch,
            credentials = creds,
          )
      ) {
        is AppResult.Success -> {
          container.catalogRepository.upsertRepository(repo.copy(lastSyncedAt = System.currentTimeMillis()))
          container.notifyRepositoryChanged(repo.id)
          _uiState.update {
            it.copy(isBusy = false, feedbackMessage = "Pushed '$targetBranch' to remote.")
          }
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
      refreshActiveStatus()
    }
  }

  fun pullAndRetry() {
    val repo = _uiState.value.activeRepository ?: return
    val targetBranch = _uiState.value.status?.currentBranch ?: repo.currentBranch
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, error = null, feedbackMessage = null) }
      val creds = container.accountRepository.getActiveCredentials()
      when (
        val res =
          container.gitManager.pull(
            repoPath = repo.localPath,
            branch = targetBranch,
            credentials = creds,
          )
      ) {
        is AppResult.Success -> {
          container.catalogRepository.upsertRepository(repo.copy(lastSyncedAt = System.currentTimeMillis()))
          container.notifyRepositoryChanged(repo.id)
          _uiState.update { it.copy(isBusy = false, feedbackMessage = "Pulled remote changes.") }
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
      refreshActiveStatus()
    }
  }

  fun previewImportFiles(uris: List<Uri>) {
    val repo = _uiState.value.activeRepository ?: return
    if (uris.isEmpty()) return
    pendingImportTreeUri = null
    viewModelScope.launch {
      _uiState.update {
        it.copy(isBusy = true, importRootFolderName = null, importIncludeRootFolder = false)
      }
      when (val res = container.safImportManager.previewFiles(uris, repo.localPath)) {
        is AppResult.Success -> _uiState.update { it.copy(isBusy = false, importPreview = res.data) }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
    }
  }

  fun previewImportFolder(treeUri: Uri) {
    if (_uiState.value.activeRepository == null) return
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
    val repo = _uiState.value.activeRepository ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true) }
      when (
        val res =
          container.safImportManager.previewFolderTree(
            treeUri = treeUri,
            repoRootPath = repo.localPath,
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
            )
          }
      }
    }
  }

  fun confirmImportAndStage() {
    val repo = _uiState.value.activeRepository ?: return
    val items = _uiState.value.importPreview ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true) }
      when (val res = container.safImportManager.executeImport(items, repo.localPath)) {
        is AppResult.Success -> {
          if (res.data.importedPaths.isNotEmpty()) {
            container.gitManager.stage(repo.localPath, res.data.importedPaths)
          }
          val skippedNote =
            if (res.data.skippedOversizedPaths.isNotEmpty()) {
              " (${res.data.skippedOversizedPaths.size} oversized skipped)"
            } else ""
          container.notifyRepositoryChanged(repo.id)
          pendingImportTreeUri = null
          _uiState.update {
            it.copy(
              isBusy = false,
              importPreview = null,
              importRootFolderName = null,
              importIncludeRootFolder = false,
              feedbackMessage =
                "Imported and staged ${res.data.importedPaths.size} file(s)$skippedNote.",
            )
          }
          refreshActiveStatus()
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

  fun clearFeedback() {
    _uiState.update { it.copy(feedbackMessage = null) }
  }

  fun dismissMessages() {
    _uiState.update { it.copy(error = null, feedbackMessage = null) }
  }

  private fun runRepoAction(successMessage: String? = null, block: suspend () -> AppResult<Unit>) {
    val activeId = _uiState.value.activeRepository?.id
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, error = null) }
      when (val res = block()) {
        is AppResult.Success -> {
          if (activeId != null) container.notifyRepositoryChanged(activeId)
          _uiState.update { it.copy(isBusy = false, feedbackMessage = successMessage) }
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
      refreshActiveStatus()
    }
  }
}
