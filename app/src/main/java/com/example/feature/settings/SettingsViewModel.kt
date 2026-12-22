package com.example.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.ai.providers.AIModel
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import com.example.data.github.GitSyncWorker
import com.example.data.update.UpdateScheduler
import com.example.domain.models.AIPermissionLevel
import com.example.domain.models.AIProviderConfig
import com.example.domain.models.AIProviderType
import com.example.domain.models.AppSettings
import com.example.domain.models.AuthType
import com.example.domain.models.DeviceCodePrompt
import com.example.domain.models.GitAccount
import com.example.domain.models.GitHubNotification
import com.example.domain.models.ThemeMode
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
  val settings: AppSettings = AppSettings(),
  val accounts: List<GitAccount> = emptyList(),
  val providers: List<AIProviderConfig> = emptyList(),
  val notifications: List<GitHubNotification> = emptyList(),
  val devicePrompt: DeviceCodePrompt? = null,
  val fetchedModels: List<AIModel> = emptyList(),
  val isFetchingModels: Boolean = false,
  val fetchModelsError: String? = null,
  val isBusy: Boolean = false,
  val feedback: String? = null,
  val error: GitFlowError? = null,
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

  private val _uiState = MutableStateFlow(SettingsUiState())
  val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

  init {
    viewModelScope.launch {
      combine(
        container.settingsRepository.observeSettings(),
        container.accountRepository.observeAccounts(),
        container.aiConfigRepository.observeProviders(),
      ) { settings, accounts, providers ->
        Triple(settings, accounts, providers)
      }.collect { (settings, accounts, providers) ->
        _uiState.update {
          it.copy(settings = settings, accounts = accounts, providers = providers)
        }
      }
    }
  }

  fun setAdvancedMode(enabled: Boolean) {
    viewModelScope.launch {
      container.settingsRepository.updateSettings { it.copy(advancedModeEnabled = enabled) }
    }
  }

  fun setThemeMode(mode: ThemeMode) {
    viewModelScope.launch {
      container.settingsRepository.updateSettings { it.copy(themeMode = mode) }
    }
  }

  fun saveGitAuthor(name: String, email: String) {
    viewModelScope.launch {
      container.settingsRepository.updateSettings {
        it.copy(defaultAuthorName = name.trim(), defaultAuthorEmail = email.trim())
      }
      _uiState.update { it.copy(feedback = "Updated default Git author identity.") }
    }
  }

  fun setBackgroundSync(enabled: Boolean) {
    viewModelScope.launch {
      container.settingsRepository.updateSettings { it.copy(backgroundSyncEnabled = enabled) }
      GitSyncWorker.schedule(container.appContext, enabled)
    }
  }

  fun setAutoUpdateChecks(enabled: Boolean) {
    viewModelScope.launch {
      container.settingsRepository.updateSettings { it.copy(autoUpdateCheckEnabled = enabled) }
      val settings = container.settingsRepository.getSettings()
      UpdateScheduler.schedule(container.appContext, enabled, settings.updateCheckIntervalHours)
      if (enabled) {
        UpdateScheduler.enqueueImmediateCheckIfDue(
          container.appContext,
          settings.lastUpdateCheckAt,
          settings.updateCheckIntervalHours,
        )
      }
    }
  }

  fun setUpdateCheckFrequency(hours: Long) {
    viewModelScope.launch {
      container.settingsRepository.updateSettings { it.copy(updateCheckIntervalHours = hours) }
      val settings = container.settingsRepository.getSettings()
      UpdateScheduler.schedule(
        container.appContext,
        settings.autoUpdateCheckEnabled,
        settings.updateCheckIntervalHours,
      )
    }
  }

  fun saveOAuthClientId(clientId: String) {
    viewModelScope.launch {
      container.settingsRepository.updateSettings { it.copy(githubOAuthClientId = clientId.trim()) }
    }
  }

  fun connectWithPat(token: String) {
    if (token.isBlank()) return
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, error = null) }
      when (val res = container.gitHubRepository.verifyPersonalAccessToken(token.trim())) {
        is AppResult.Success -> {
          container.accountRepository.saveAccount(res.data, token.trim())
          _uiState.update {
            it.copy(isBusy = false, feedback = "Connected GitHub account @${res.data.username}.")
          }
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
    }
  }

  fun startOAuthDeviceFlow(clientId: String) {
    viewModelScope.launch {
      saveOAuthClientId(clientId)
      _uiState.update { it.copy(isBusy = true, error = null) }
      when (val res = container.gitHubRepository.startOAuthDeviceFlow(clientId)) {
        is AppResult.Success -> {
          _uiState.update { it.copy(isBusy = false, devicePrompt = res.data) }
          pollForDeviceToken(clientId, res.data)
        }
        is AppResult.Failure -> _uiState.update { it.copy(isBusy = false, error = res.error) }
      }
    }
  }

  private fun pollForDeviceToken(clientId: String, prompt: DeviceCodePrompt) {
    viewModelScope.launch {
      val deadlineMs = System.currentTimeMillis() + (prompt.expiresInSeconds * 1000L)
      while (_uiState.value.devicePrompt?.deviceCode == prompt.deviceCode &&
        System.currentTimeMillis() < deadlineMs
      ) {
        delay((prompt.intervalSeconds.coerceAtLeast(5)) * 1000L)
        when (val pollRes = container.gitHubRepository.pollOAuthDeviceToken(clientId, prompt.deviceCode)) {
          is AppResult.Success -> {
            val token = pollRes.data
            if (!token.isNullOrBlank()) {
              when (val userRes = container.gitHubRepository.verifyPersonalAccessToken(token)) {
                is AppResult.Success -> {
                  val acct = userRes.data.copy(authType = AuthType.OAUTH_DEVICE, isActive = true)
                  container.accountRepository.saveAccount(acct, token)
                  _uiState.update {
                    it.copy(
                      devicePrompt = null,
                      feedback = "Connected @${acct.username} via GitHub Device Flow.",
                    )
                  }
                }
                is AppResult.Failure ->
                  _uiState.update { it.copy(devicePrompt = null, error = userRes.error) }
              }
              return@launch
            }
          }
          is AppResult.Failure -> {
            _uiState.update { it.copy(devicePrompt = null, error = pollRes.error) }
            return@launch
          }
        }
      }
    }
  }

  fun cancelDeviceFlow() {
    _uiState.update { it.copy(devicePrompt = null) }
  }

  fun switchAccount(accountId: String) {
    viewModelScope.launch { container.accountRepository.setActiveAccount(accountId) }
  }

  fun disconnectAccount(accountId: String) {
    viewModelScope.launch {
      container.accountRepository.removeAccount(accountId)
      _uiState.update { it.copy(feedback = "Disconnected account.") }
    }
  }

  fun loadNotifications() {
    viewModelScope.launch {
      val creds = container.accountRepository.getActiveCredentials() ?: return@launch
      when (val res = container.gitHubRepository.listNotifications(creds.token)) {
        is AppResult.Success -> _uiState.update { it.copy(notifications = res.data) }
        is AppResult.Failure -> _uiState.update { it.copy(error = res.error) }
      }
    }
  }

  fun saveAIProvider(
    existingId: String?,
    name: String,
    type: AIProviderType,
    baseUrl: String,
    modelId: String,
    apiKey: String,
    temperature: Float,
    streaming: Boolean,
    toolCalling: Boolean,
    permissionLevel: AIPermissionLevel,
  ) {
    viewModelScope.launch {
      val cfg =
        AIProviderConfig(
          id = existingId ?: UUID.randomUUID().toString(),
          name = name.trim().ifBlank { type.displayName },
          providerType = type,
          baseUrl = baseUrl.trim().ifBlank { type.defaultBaseUrl },
          modelId = modelId.trim(),
          temperature = temperature,
          streamingEnabled = streaming,
          toolCallingEnabled = toolCalling,
          permissionLevel = permissionLevel,
          isActive = true,
        )
      container.aiConfigRepository.saveProvider(cfg, apiKey.takeIf { it.isNotBlank() })
      _uiState.update { it.copy(feedback = "Saved AI provider '${cfg.name}'.") }
    }
  }

  fun fetchModelsForConfig(
    type: AIProviderType,
    baseUrl: String,
    apiKey: String,
    existingProviderId: String? = null,
  ) {
    viewModelScope.launch {
      _uiState.update { it.copy(isFetchingModels = true, fetchModelsError = null) }
      val resolvedKey =
        apiKey.trim().ifBlank {
          existingProviderId?.let { container.aiConfigRepository.getApiKey(it) }.orEmpty()
        }
      val tempCfg =
        AIProviderConfig(
          id = existingProviderId ?: "preview",
          name = type.displayName,
          providerType = type,
          baseUrl = baseUrl.trim().ifBlank { type.defaultBaseUrl },
          modelId = "",
        )
      val provider = container.aiProviderFactory.create(tempCfg, resolvedKey)
      when (val res = provider.getModels()) {
        is AppResult.Success ->
          _uiState.update {
            it.copy(isFetchingModels = false, fetchedModels = res.data, fetchModelsError = null)
          }
        is AppResult.Failure ->
          _uiState.update {
            it.copy(isFetchingModels = false, fetchModelsError = res.error.message)
          }
      }
    }
  }

  fun clearFetchedModels() {
    _uiState.update {
      it.copy(fetchedModels = emptyList(), isFetchingModels = false, fetchModelsError = null)
    }
  }

  fun activateProvider(id: String) {
    viewModelScope.launch { container.aiConfigRepository.setActiveProvider(id) }
  }

  fun deleteProvider(id: String) {
    viewModelScope.launch { container.aiConfigRepository.deleteProvider(id) }
  }

  fun clearFeedback() {
    _uiState.update { it.copy(feedback = null) }
  }

  fun dismissMessages() {
    _uiState.update { it.copy(error = null, feedback = null) }
  }
}
