package com.example.feature.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.ai.conversation.OrchestratorEvent
import com.example.ai.providers.AIModel
import com.example.core.common.AppResult
import com.example.core.common.GitHubUrlParser
import com.example.domain.models.AIConversation
import com.example.domain.models.AIMessage
import com.example.domain.models.AIProviderConfig
import com.example.domain.models.ApprovalStatus
import com.example.domain.models.Repository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AIAssistantUiState(
  val repositories: List<Repository> = emptyList(),
  val activeRepository: Repository? = null,
  val providers: List<AIProviderConfig> = emptyList(),
  val activeProvider: AIProviderConfig? = null,
  val availableModels: List<AIModel> = emptyList(),
  val isLoadingModels: Boolean = false,
  val modelsError: String? = null,
  val conversations: List<AIConversation> = emptyList(),
  val activeConversation: AIConversation? = null,
  val messages: List<AIMessage> = emptyList(),
  val streamingDraft: AIMessage? = null,
  val disclosureAccepted: Boolean = false,
  val promptInput: String = "",
  val isSending: Boolean = false,
  val errorMessage: String? = null,
)

class AIAssistantViewModel(private val container: AppContainer) : ViewModel() {

  private val _uiState = MutableStateFlow(AIAssistantUiState())
  val uiState: StateFlow<AIAssistantUiState> = _uiState.asStateFlow()

  private var conversationsCollectionJob: Job? = null
  private var messagesCollectionJob: Job? = null
  private var activeOrchestratorJob: Job? = null

  private var observedRepoId: String? = null
  private var observedConversationId: String? = null
  private var creatingDefaultChatForRepoId: String? = null

  private val selectedConversationByRepo = mutableMapOf<String, String>()
  private val draftInputByRepo = mutableMapOf<String, String>()

  init {
    viewModelScope.launch {
      combine(
        container.catalogRepository.observeRepositories(),
        container.aiConfigRepository.observeProviders(),
        container.settingsRepository.observeSettings(),
      ) { repos, providers, settings ->
        val activeRepo = repos.firstOrNull { it.id == settings.activeRepositoryId } ?: repos.firstOrNull()
        val activeProvider = providers.firstOrNull { it.isActive } ?: providers.firstOrNull()
        Triple(repos, activeRepo, activeProvider to settings.aiDataDisclosureAccepted)
      }.collect { (repos, activeRepo, pair) ->
        val (activeProvider, disclosure) = pair
        val repoChanged = activeRepo?.id != observedRepoId
        val nextPromptInput =
          if (repoChanged) {
            observedRepoId?.let { prevId -> draftInputByRepo[prevId] = _uiState.value.promptInput }
            activeRepo?.id?.let { nextId -> draftInputByRepo[nextId].orEmpty() }.orEmpty()
          } else {
            _uiState.value.promptInput
          }

        if (repoChanged) {
          activeOrchestratorJob?.cancel()
          activeOrchestratorJob = null
        }

        _uiState.update {
          it.copy(
            repositories = repos,
            activeRepository = activeRepo,
            providers = providersSnapshot(activeProvider, it.providers),
            activeProvider = activeProvider,
            disclosureAccepted = disclosure,
            promptInput = nextPromptInput,
            isSending = if (repoChanged) false else it.isSending,
            streamingDraft = if (repoChanged) null else it.streamingDraft,
            errorMessage = if (repoChanged) null else it.errorMessage,
          )
        }

        if (repoChanged) {
          observedRepoId = activeRepo?.id
          if (activeRepo == null) {
            conversationsCollectionJob?.cancel()
            messagesCollectionJob?.cancel()
            observedConversationId = null
            _uiState.update {
              it.copy(conversations = emptyList(), activeConversation = null, messages = emptyList())
            }
          } else {
            subscribeToRepositoryChats(activeRepo.id)
          }
        }
      }
    }

    viewModelScope.launch {
      container.aiConfigRepository.observeProviders().collect { list ->
        val nextActive = list.firstOrNull { p -> p.isActive } ?: list.firstOrNull()
        _uiState.update { state ->
          val providerChanged = nextActive?.id != state.activeProvider?.id
          state.copy(
            providers = list,
            activeProvider = nextActive,
            availableModels = if (providerChanged) emptyList() else state.availableModels,
            modelsError = if (providerChanged) null else state.modelsError,
          )
        }
      }
    }

    viewModelScope.launch {
      container.repoMutationEvents.collect { changedRepoId ->
        val current = _uiState.value.activeRepository ?: return@collect
        if (changedRepoId == "*" || changedRepoId == current.id) {
          val synced = syncRepositoryFromGit(current)
          _uiState.update { state ->
            state.copy(
              activeRepository = if (state.activeRepository?.id == synced.id) synced else state.activeRepository
            )
          }
        }
      }
    }
  }

  private fun providersSnapshot(
    active: AIProviderConfig?,
    current: List<AIProviderConfig>,
  ): List<AIProviderConfig> = if (current.isEmpty() && active != null) listOf(active) else current

  private fun subscribeToRepositoryChats(repoId: String) {
    conversationsCollectionJob?.cancel()
    messagesCollectionJob?.cancel()
    observedConversationId = null
    _uiState.update {
      it.copy(
        conversations = emptyList(),
        activeConversation = null,
        messages = emptyList(),
        streamingDraft = null,
      )
    }

    conversationsCollectionJob =
      viewModelScope.launch {
        container.aiConfigRepository.observeConversations(repoId).collect { repoConversations ->
          if (observedRepoId != repoId) return@collect

          if (repoConversations.isEmpty()) {
            if (creatingDefaultChatForRepoId != repoId) {
              creatingDefaultChatForRepoId = repoId
              try {
                val created = container.aiConfigRepository.createConversation(repoId, DEFAULT_CHAT_TITLE)
                selectedConversationByRepo[repoId] = created.id
              } finally {
                if (creatingDefaultChatForRepoId == repoId) {
                  creatingDefaultChatForRepoId = null
                }
              }
            }
            return@collect
          }

          val preferredId = selectedConversationByRepo[repoId]
          val target =
            repoConversations.firstOrNull { it.id == preferredId }
              ?: _uiState.value.activeConversation
                ?.takeIf { it.repositoryId == repoId }
                ?.let { cur -> repoConversations.firstOrNull { it.id == cur.id } }
              ?: repoConversations.first()

          selectedConversationByRepo[repoId] = target.id
          _uiState.update { state ->
            if (state.activeRepository?.id != repoId) state
            else state.copy(conversations = repoConversations, activeConversation = target)
          }
          if (observedConversationId != target.id) {
            subscribeToMessages(repoId, target.id)
          }
        }
      }
  }

  private fun subscribeToMessages(repoId: String, conversationId: String) {
    messagesCollectionJob?.cancel()
    observedConversationId = conversationId
    _uiState.update { state ->
      if (state.activeRepository?.id == repoId && state.activeConversation?.id == conversationId) {
        state.copy(messages = emptyList())
      } else {
        state
      }
    }
    messagesCollectionJob =
      viewModelScope.launch {
        container.aiConfigRepository.observeMessages(conversationId).collect { msgs ->
          _uiState.update { state ->
            if (state.activeRepository?.id == repoId && state.activeConversation?.id == conversationId) {
              state.copy(messages = msgs)
            } else {
              state
            }
          }
        }
      }
  }

  fun selectRepository(repoId: String) {
    if (_uiState.value.activeRepository?.id == repoId) return
    viewModelScope.launch {
      container.settingsRepository.updateSettings { it.copy(activeRepositoryId = repoId) }
    }
  }

  fun createNewChat(customTitle: String? = null) {
    val repo = _uiState.value.activeRepository ?: return
    val title = customTitle?.trim()?.takeIf { it.isNotBlank() }?.take(60) ?: DEFAULT_CHAT_TITLE
    activeOrchestratorJob?.cancel()
    activeOrchestratorJob = null

    viewModelScope.launch {
      val created = container.aiConfigRepository.createConversation(repo.id, title)
      selectedConversationByRepo[repo.id] = created.id
      _uiState.update { state ->
        if (state.activeRepository?.id != repo.id) state
        else {
          val updatedList = listOf(created) + state.conversations.filterNot { it.id == created.id }
          state.copy(
            conversations = updatedList,
            activeConversation = created,
            messages = emptyList(),
            streamingDraft = null,
            isSending = false,
            errorMessage = null,
          )
        }
      }
      if (_uiState.value.activeRepository?.id == repo.id) {
        subscribeToMessages(repo.id, created.id)
      }
    }
  }

  fun selectConversation(conversationId: String) {
    val repo = _uiState.value.activeRepository ?: return
    val target =
      _uiState.value.conversations.firstOrNull { it.id == conversationId && it.repositoryId == repo.id }
        ?: return
    if (_uiState.value.activeConversation?.id == target.id) return

    activeOrchestratorJob?.cancel()
    activeOrchestratorJob = null
    selectedConversationByRepo[repo.id] = target.id
    _uiState.update {
      it.copy(
        activeConversation = target,
        streamingDraft = null,
        isSending = false,
        errorMessage = null,
      )
    }
    subscribeToMessages(repo.id, target.id)
  }

  fun renameConversation(conversationId: String, newTitle: String) {
    val repo = _uiState.value.activeRepository ?: return
    val cleanTitle = newTitle.trim().take(60)
    if (cleanTitle.isBlank()) return
    val belongsToRepo = _uiState.value.conversations.any { it.id == conversationId && it.repositoryId == repo.id }
    if (!belongsToRepo) return

    viewModelScope.launch {
      container.aiConfigRepository.renameConversation(conversationId, cleanTitle)
    }
  }

  fun deleteConversation(conversationId: String) {
    val repo = _uiState.value.activeRepository ?: return
    val belongsToRepo = _uiState.value.conversations.any { it.id == conversationId && it.repositoryId == repo.id }
    if (!belongsToRepo) return

    val deletingActive = _uiState.value.activeConversation?.id == conversationId
    if (deletingActive) {
      activeOrchestratorJob?.cancel()
      activeOrchestratorJob = null
      selectedConversationByRepo.remove(repo.id)
      observedConversationId = null
      _uiState.update {
        it.copy(
          messages = emptyList(),
          streamingDraft = null,
          isSending = false,
          errorMessage = null,
        )
      }
    }

    viewModelScope.launch {
      container.aiConfigRepository.deleteConversation(conversationId)
    }
  }

  fun acceptPrivacyDisclosure() {
    viewModelScope.launch {
      container.settingsRepository.updateSettings { it.copy(aiDataDisclosureAccepted = true) }
    }
  }

  fun selectProvider(providerId: String) {
    viewModelScope.launch { container.aiConfigRepository.setActiveProvider(providerId) }
  }

  fun fetchAvailableModels() {
    val provider = _uiState.value.activeProvider ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingModels = true, modelsError = null) }
      val apiKey = container.aiConfigRepository.getApiKey(provider.id).orEmpty()
      val client = container.aiProviderFactory.create(provider, apiKey)
      when (val res = client.getModels()) {
        is AppResult.Success ->
          _uiState.update { state ->
            if (state.activeProvider?.id != provider.id) state
            else state.copy(isLoadingModels = false, availableModels = res.data, modelsError = null)
          }
        is AppResult.Failure ->
          _uiState.update { state ->
            if (state.activeProvider?.id != provider.id) state
            else state.copy(isLoadingModels = false, modelsError = res.error.message)
          }
      }
    }
  }

  fun selectModel(modelId: String) {
    val clean = modelId.trim()
    val provider = _uiState.value.activeProvider ?: return
    if (clean.isBlank() || clean == provider.modelId) return
    viewModelScope.launch {
      container.aiConfigRepository.saveProvider(provider.copy(modelId = clean), apiKey = null)
    }
  }

  fun updatePromptInput(text: String) {
    _uiState.value.activeRepository?.id?.let { repoId -> draftInputByRepo[repoId] = text }
    _uiState.update { it.copy(promptInput = text) }
  }

  fun sendPrompt(overrideText: String? = null) {
    val prompt = (overrideText ?: _uiState.value.promptInput).trim()
    if (prompt.isEmpty() || _uiState.value.isSending) return
    val repo = _uiState.value.activeRepository ?: return
    val provider = _uiState.value.activeProvider ?: return
    val conv = _uiState.value.activeConversation?.takeIf { it.repositoryId == repo.id } ?: return

    activeOrchestratorJob?.cancel()
    activeOrchestratorJob =
      viewModelScope.launch {
        val apiKey = container.aiConfigRepository.getApiKey(provider.id).orEmpty()
        if (apiKey.isBlank()) {
          _uiState.update {
            it.copy(
              errorMessage =
                "API key missing for '${provider.name}'. Add your API key in Settings -> AI Providers."
            )
          }
          return@launch
        }

        if (conv.title == DEFAULT_CHAT_TITLE || conv.title == LEGACY_DEFAULT_CHAT_TITLE) {
          container.aiConfigRepository.renameConversation(conv.id, deriveConversationTitle(prompt))
        }

        val liveRepo = syncRepositoryFromGit(repo)
        draftInputByRepo.remove(repo.id)
        _uiState.update {
          it.copy(
            activeRepository = liveRepo,
            promptInput = if (overrideText == null) "" else it.promptInput,
            isSending = true,
            errorMessage = null,
            streamingDraft = null,
          )
        }
        val historySnapshot =
          _uiState.value.messages.filter { it.conversationId == conv.id }
        collectOrchestratorEvents(
          conversationId = conv.id,
          flow =
            container.aiOrchestrator.sendUserMessage(
              conversationId = conv.id,
              userPrompt = prompt,
              history = historySnapshot,
              repository = liveRepo,
              providerConfig = provider,
              apiKey = apiKey,
            ),
        )
      }
  }

  fun resolveToolApproval(message: AIMessage, callId: String, approved: Boolean) {
    if (_uiState.value.isSending) return
    val repo = _uiState.value.activeRepository ?: return
    val provider = _uiState.value.activeProvider ?: return
    val activeConv = _uiState.value.activeConversation ?: return
    if (activeConv.repositoryId != repo.id || message.conversationId != activeConv.id) return

    activeOrchestratorJob?.cancel()
    activeOrchestratorJob =
      viewModelScope.launch {
        _uiState.update { it.copy(isSending = true, errorMessage = null) }
        val liveRepo = syncRepositoryFromGit(repo)
        val updatedMessage =
          container.aiOrchestrator.handleToolApproval(
            message = message,
            callId = callId,
            approved = approved,
            repository = liveRepo,
            providerConfig = provider,
          )
        maybeContinueAfterTools(updatedMessage, liveRepo, provider)
      }
  }

  fun resolveAllToolApprovals(message: AIMessage, approved: Boolean) {
    if (_uiState.value.isSending) return
    val repo = _uiState.value.activeRepository ?: return
    val provider = _uiState.value.activeProvider ?: return
    val activeConv = _uiState.value.activeConversation ?: return
    if (activeConv.repositoryId != repo.id || message.conversationId != activeConv.id) return

    activeOrchestratorJob?.cancel()
    activeOrchestratorJob =
      viewModelScope.launch {
        _uiState.update { it.copy(isSending = true, errorMessage = null) }
        val liveRepo = syncRepositoryFromGit(repo)
        val updatedMessage =
          container.aiOrchestrator.handleAllToolApprovals(
            message = message,
            approved = approved,
            repository = liveRepo,
            providerConfig = provider,
          )
        maybeContinueAfterTools(updatedMessage, liveRepo, provider)
      }
  }

  private suspend fun maybeContinueAfterTools(
    updatedMessage: AIMessage,
    repo: Repository,
    provider: AIProviderConfig,
  ) {
    val hasRemainingPending = updatedMessage.toolCalls.any { it.status == ApprovalStatus.PENDING }
    if (hasRemainingPending) {
      _uiState.update { it.copy(isSending = false) }
      return
    }

    val apiKey = container.aiConfigRepository.getApiKey(provider.id).orEmpty()
    if (apiKey.isBlank()) {
      _uiState.update { it.copy(isSending = false) }
      return
    }

    val convId = updatedMessage.conversationId
    val latestMessages = container.aiConfigRepository.observeMessages(convId).first()
    val refreshedRepo = syncRepositoryFromGit(repo)
    collectOrchestratorEvents(
      conversationId = convId,
      flow =
        container.aiOrchestrator.continueAfterToolResolution(
          conversationId = convId,
          history = latestMessages,
          repository = refreshedRepo,
          providerConfig = provider,
          apiKey = apiKey,
        ),
    )
  }

  private suspend fun collectOrchestratorEvents(
    conversationId: String,
    flow: kotlinx.coroutines.flow.Flow<OrchestratorEvent>,
  ) {
    flow.collect { ev ->
      if (_uiState.value.activeConversation?.id != conversationId) return@collect
      when (ev) {
        is OrchestratorEvent.MessageUpdated -> {
          if (ev.message.isStreaming && ev.message.conversationId == conversationId) {
            _uiState.update { it.copy(streamingDraft = ev.message) }
          }
        }
        is OrchestratorEvent.WaitingForApproval,
        is OrchestratorEvent.Finished -> {
          _uiState.update { it.copy(streamingDraft = null, isSending = false) }
        }
        is OrchestratorEvent.Error -> {
          _uiState.update {
            it.copy(streamingDraft = null, isSending = false, errorMessage = ev.errorMessage)
          }
        }
      }
    }
  }

  private suspend fun syncRepositoryFromGit(repo: Repository): Repository {
    val latest = container.catalogRepository.getRepository(repo.id) ?: repo
    val remotes = (container.gitManager.listRemotes(latest.localPath) as? AppResult.Success)?.data.orEmpty()
    val originUrl =
      remotes.firstOrNull { it.name == "origin" }?.fetchUrl?.takeIf { it.isNotBlank() }
        ?: remotes.firstOrNull()?.fetchUrl?.takeIf { it.isNotBlank() }
    val statusBranch =
      (container.gitManager.status(latest.localPath) as? AppResult.Success)?.data?.currentBranch
        ?: latest.currentBranch
    val parsed = GitHubUrlParser.parse(originUrl)
    val synced =
      latest.copy(
        currentBranch = statusBranch,
        remoteUrl = originUrl,
        owner = if (originUrl == null) null else (parsed?.owner ?: latest.owner),
      )
    if (synced != latest) {
      container.catalogRepository.upsertRepository(synced)
    }
    return synced
  }

  fun dismissError() {
    _uiState.update { it.copy(errorMessage = null) }
  }

  companion object {
    const val DEFAULT_CHAT_TITLE = "New Chat"
    const val LEGACY_DEFAULT_CHAT_TITLE = "Repository Assistant"

    internal fun deriveConversationTitle(prompt: String): String {
      val collapsed = prompt.trim().replace(Regex("\\s+"), " ")
      if (collapsed.isBlank()) return DEFAULT_CHAT_TITLE
      return if (collapsed.length <= 44) collapsed else collapsed.take(41).trimEnd() + "..."
    }
  }
}
