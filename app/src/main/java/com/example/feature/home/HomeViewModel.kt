package com.example.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import com.example.domain.models.GitAccount
import com.example.domain.models.GitCommit
import com.example.domain.models.Repository
import com.example.domain.models.SyncState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
  val repositories: List<Repository> = emptyList(),
  val activeRepository: Repository? = null,
  val activeAccount: GitAccount? = null,
  val recentCommits: List<GitCommit> = emptyList(),
  val totalPendingChanges: Int = 0,
  val isRefreshing: Boolean = false,
  val error: GitFlowError? = null,
)

class HomeViewModel(private val container: AppContainer) : ViewModel() {

  private val _uiState = MutableStateFlow(HomeUiState())
  val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

  init {
    viewModelScope.launch {
      combine(
        container.catalogRepository.observeRepositories(),
        container.accountRepository.observeAccounts(),
        container.settingsRepository.observeSettings(),
      ) { repos, accounts, settings ->
        Triple(repos, accounts.firstOrNull { it.isActive } ?: accounts.firstOrNull(), settings.activeRepositoryId)
      }.collect { (repos, activeAccount, activeId) ->
        val activeRepo = repos.firstOrNull { it.id == activeId } ?: repos.firstOrNull()
        _uiState.update {
          it.copy(
            repositories = repos,
            activeRepository = activeRepo,
            activeAccount = activeAccount,
          )
        }
        refreshRepositoryTelemetry(repos, activeRepo)
      }
    }

    viewModelScope.launch {
      container.repoMutationEvents.collect {
        val state = _uiState.value
        if (state.repositories.isNotEmpty()) {
          refreshRepositoryTelemetry(state.repositories, state.activeRepository)
        }
      }
    }
  }

  fun refresh() {
    viewModelScope.launch {
      _uiState.update { it.copy(isRefreshing = true) }
      refreshRepositoryTelemetry(_uiState.value.repositories, _uiState.value.activeRepository)
      _uiState.update { it.copy(isRefreshing = false) }
    }
  }

  fun selectRepository(repoId: String) {
    viewModelScope.launch {
      container.catalogRepository.markOpened(repoId)
      container.settingsRepository.updateSettings { it.copy(activeRepositoryId = repoId) }
    }
  }

  fun dismissError() {
    _uiState.update { it.copy(error = null) }
  }

  private suspend fun refreshRepositoryTelemetry(repos: List<Repository>, activeRepo: Repository?) {
    var pendingSum = 0
    val enriched =
      repos.map { repo ->
        when (val statusRes = container.gitManager.status(repo.localPath)) {
          is AppResult.Success -> {
            val s = statusRes.data
            pendingSum += s.totalPendingCount
            val syncState =
              when {
                s.conflicting.isNotEmpty() -> SyncState.CONFLICT
                s.totalPendingCount > 0 -> SyncState.LOCAL_CHANGES
                s.aheadCount > 0 && s.behindCount > 0 -> SyncState.DIVERGED
                s.aheadCount > 0 -> SyncState.AHEAD
                s.behindCount > 0 -> SyncState.BEHIND
                repo.remoteUrl.isNullOrBlank() -> SyncState.LOCAL_ONLY
                else -> SyncState.CLEAN
              }
            repo.copy(
              currentBranch = s.currentBranch,
              pendingChangesCount = s.totalPendingCount,
              aheadCount = s.aheadCount,
              behindCount = s.behindCount,
              syncState = syncState,
            )
          }
          is AppResult.Failure -> repo
        }
      }

    val commits =
      if (activeRepo != null) {
        when (val hist = container.gitManager.getHistory(activeRepo.localPath, limit = 6)) {
          is AppResult.Success -> hist.data
          is AppResult.Failure -> emptyList()
        }
      } else {
        emptyList()
      }

    _uiState.update {
      it.copy(
        repositories = enriched,
        activeRepository = enriched.firstOrNull { r -> r.id == activeRepo?.id } ?: enriched.firstOrNull(),
        recentCommits = commits,
        totalPendingChanges = pendingSum,
      )
    }
  }
}
