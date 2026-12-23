package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.database.AIConversationDao
import com.example.core.database.AIConversationEntity
import com.example.core.database.AIMessageEntity
import com.example.core.database.AIProviderDao
import com.example.core.database.AIProviderEntity
import com.example.core.database.GitAccountDao
import com.example.core.database.GitAccountEntity
import com.example.core.database.RepositoryDao
import com.example.core.database.RepositoryEntity
import com.example.core.security.CredentialVault
import com.example.domain.models.AIConversation
import com.example.domain.models.AIMessage
import com.example.domain.models.AIPermissionLevel
import com.example.domain.models.AIProviderConfig
import com.example.domain.models.AIProviderType
import com.example.domain.models.AIToolRisk
import com.example.domain.models.AppSettings
import com.example.domain.models.ApprovalStatus
import com.example.domain.models.AuthType
import com.example.domain.models.GitAccount
import com.example.domain.models.MessageRole
import com.example.domain.models.PendingToolApproval
import com.example.domain.models.Repository
import com.example.domain.models.ThemeMode
import com.example.domain.repositories.AIConfigRepository
import com.example.domain.repositories.AccountRepository
import com.example.domain.repositories.GitCredentials
import com.example.domain.repositories.RepositoryCatalogRepository
import com.example.domain.repositories.SettingsRepository
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.settingsDataStore by preferencesDataStore(name = "gitflow_settings")

class RepositoryCatalogRepositoryImpl(
  private val dao: RepositoryDao,
) : RepositoryCatalogRepository {

  override fun observeRepositories(): Flow<List<Repository>> =
    dao.observeAll().map { list -> list.map { it.toDomain() } }

  override suspend fun getRepository(id: String): Repository? = dao.getById(id)?.toDomain()

  override suspend fun upsertRepository(repo: Repository) = dao.upsert(repo.toEntity())

  override suspend fun deleteRepository(id: String) = dao.deleteById(id)

  override suspend fun markOpened(id: String) =
    dao.updateLastOpened(id, System.currentTimeMillis())

  private fun RepositoryEntity.toDomain() =
    Repository(
      id = id,
      name = name,
      localPath = localPath,
      remoteUrl = remoteUrl,
      owner = owner,
      defaultBranch = defaultBranch,
      currentBranch = currentBranch,
      lastOpenedAt = lastOpenedAt,
      lastSyncedAt = lastSyncedAt,
      isPrivate = isPrivate,
      description = description,
    )

  private fun Repository.toEntity() =
    RepositoryEntity(
      id = id,
      name = name,
      localPath = localPath,
      remoteUrl = remoteUrl,
      owner = owner,
      defaultBranch = defaultBranch,
      currentBranch = currentBranch,
      lastOpenedAt = lastOpenedAt,
      lastSyncedAt = lastSyncedAt,
      isPrivate = isPrivate,
      description = description,
    )
}

class AccountRepositoryImpl(
  private val dao: GitAccountDao,
  private val vault: CredentialVault,
) : AccountRepository {

  override fun observeAccounts(): Flow<List<GitAccount>> =
    dao.observeAll().map { entities -> entities.map { it.toDomain() } }

  override suspend fun getActiveAccount(): GitAccount? = dao.getActive()?.toDomain()

  override suspend fun getActiveCredentials(): GitCredentials? {
    val active = dao.getActive() ?: return null
    val token = vault.getSecret(secretKey(active.id)) ?: return null
    return GitCredentials(username = active.username, token = token)
  }

  override suspend fun getTokenForAccount(accountId: String): String? =
    vault.getSecret(secretKey(accountId))

  override suspend fun saveAccount(account: GitAccount, token: String) {
    vault.saveSecret(secretKey(account.id), token)
    dao.upsert(account.toEntity())
    if (account.isActive) {
      dao.setActive(account.id)
    }
  }

  override suspend fun setActiveAccount(accountId: String) = dao.setActive(accountId)

  override suspend fun removeAccount(accountId: String) {
    vault.deleteSecret(secretKey(accountId))
    dao.deleteById(accountId)
  }

  private fun secretKey(accountId: String) = "github_token_$accountId"

  private fun GitAccountEntity.toDomain() =
    GitAccount(
      id = id,
      username = username,
      displayName = displayName,
      email = email,
      avatarUrl = avatarUrl,
      host = host,
      authType = runCatching { AuthType.valueOf(authType) }.getOrDefault(AuthType.PAT),
      isActive = isActive,
      createdAt = createdAt,
    )

  private fun GitAccount.toEntity() =
    GitAccountEntity(
      id = id,
      username = username,
      displayName = displayName,
      email = email,
      avatarUrl = avatarUrl,
      host = host,
      authType = authType.name,
      isActive = isActive,
      createdAt = createdAt,
    )
}

class AIConfigRepositoryImpl(
  private val providerDao: AIProviderDao,
  private val conversationDao: AIConversationDao,
  private val vault: CredentialVault,
) : AIConfigRepository {

  private val json = Json { ignoreUnknownKeys = true }

  @Serializable
  private data class ToolCallDto(
    val callId: String,
    val toolName: String,
    val risk: String,
    val argumentsJson: String,
    val summary: String,
    val status: String,
    val resultMessage: String? = null,
  )

  override fun observeProviders(): Flow<List<AIProviderConfig>> =
    providerDao.observeAll().map { list -> list.map { it.toDomain() } }

  override suspend fun getActiveProvider(): AIProviderConfig? = providerDao.getActive()?.toDomain()

  override suspend fun getApiKey(providerId: String): String? =
    vault.getSecret(providerSecretKey(providerId))

  override suspend fun saveProvider(config: AIProviderConfig, apiKey: String?) {
    if (!apiKey.isNullOrBlank()) {
      vault.saveSecret(providerSecretKey(config.id), apiKey.trim())
    }
    providerDao.upsert(config.toEntity())
    if (config.isActive) {
      providerDao.setActive(config.id)
    }
  }

  override suspend fun setActiveProvider(providerId: String) = providerDao.setActive(providerId)

  override suspend fun deleteProvider(providerId: String) {
    vault.deleteSecret(providerSecretKey(providerId))
    providerDao.deleteById(providerId)
  }

  override fun observeConversations(repositoryId: String): Flow<List<AIConversation>> =
    conversationDao.observeConversations(repositoryId).map { list ->
      list.map { AIConversation(it.id, it.repositoryId, it.title, it.createdAt, it.updatedAt) }
    }

  override fun observeMessages(conversationId: String): Flow<List<AIMessage>> =
    conversationDao.observeMessages(conversationId).map { list -> list.map { it.toDomain() } }

  override suspend fun getConversation(conversationId: String): AIConversation? =
    conversationDao.getConversation(conversationId)?.let {
      AIConversation(it.id, it.repositoryId, it.title, it.createdAt, it.updatedAt)
    }

  override suspend fun createConversation(repositoryId: String, title: String): AIConversation {
    val now = System.currentTimeMillis()
    val entity =
      AIConversationEntity(
        id = UUID.randomUUID().toString(),
        repositoryId = repositoryId,
        title = title,
        createdAt = now,
        updatedAt = now,
      )
    conversationDao.upsertConversation(entity)
    return AIConversation(entity.id, entity.repositoryId, entity.title, entity.createdAt, entity.updatedAt)
  }

  override suspend fun renameConversation(conversationId: String, title: String) {
    conversationDao.updateConversationTitle(conversationId, title, System.currentTimeMillis())
  }

  override suspend fun deleteConversation(conversationId: String) {
    conversationDao.deleteConversationAndMessages(conversationId)
  }

  override suspend fun deleteConversationsForRepository(repositoryId: String) {
    conversationDao.deleteAllForRepository(repositoryId)
  }

  override suspend fun saveMessage(message: AIMessage) {
    val dtos =
      message.toolCalls.map {
        ToolCallDto(
          callId = it.callId,
          toolName = it.toolName,
          risk = it.risk.name,
          argumentsJson = it.argumentsJson,
          summary = it.summary,
          status = it.status.name,
          resultMessage = it.resultMessage,
        )
      }
    conversationDao.upsertMessage(
      AIMessageEntity(
        id = message.id,
        conversationId = message.conversationId,
        role = message.role.name,
        content = message.content,
        timestampMillis = message.timestampMillis,
        toolCallsJson = json.encodeToString(dtos),
      )
    )
    conversationDao.touchConversation(message.conversationId, System.currentTimeMillis())
  }

  private fun providerSecretKey(providerId: String) = "ai_provider_key_$providerId"

  private fun AIProviderEntity.toDomain() =
    AIProviderConfig(
      id = id,
      name = name,
      providerType = runCatching { AIProviderType.valueOf(providerType) }.getOrDefault(AIProviderType.OPENAI_COMPATIBLE),
      baseUrl = baseUrl,
      modelId = modelId,
      temperature = temperature,
      maxContextFiles = maxContextFiles,
      streamingEnabled = streamingEnabled,
      toolCallingEnabled = toolCallingEnabled,
      permissionLevel = runCatching { AIPermissionLevel.valueOf(permissionLevel) }.getOrDefault(AIPermissionLevel.ASSISTED),
      isActive = isActive,
    )

  private fun AIProviderConfig.toEntity() =
    AIProviderEntity(
      id = id,
      name = name,
      providerType = providerType.name,
      baseUrl = baseUrl,
      modelId = modelId,
      temperature = temperature,
      maxContextFiles = maxContextFiles,
      streamingEnabled = streamingEnabled,
      toolCallingEnabled = toolCallingEnabled,
      permissionLevel = permissionLevel.name,
      isActive = isActive,
    )

  private fun AIMessageEntity.toDomain(): AIMessage {
    val calls =
      runCatching { json.decodeFromString<List<ToolCallDto>>(toolCallsJson) }
        .getOrDefault(emptyList())
        .map {
          PendingToolApproval(
            callId = it.callId,
            toolName = it.toolName,
            risk = runCatching { AIToolRisk.valueOf(it.risk) }.getOrDefault(AIToolRisk.READ_ONLY),
            argumentsJson = it.argumentsJson,
            summary = it.summary,
            status = runCatching { ApprovalStatus.valueOf(it.status) }.getOrDefault(ApprovalStatus.PENDING),
            resultMessage = it.resultMessage,
          )
        }
    return AIMessage(
      id = id,
      conversationId = conversationId,
      role = runCatching { MessageRole.valueOf(role) }.getOrDefault(MessageRole.ASSISTANT),
      content = content,
      timestampMillis = timestampMillis,
      toolCalls = calls,
    )
  }
}

class SettingsRepositoryImpl(private val context: Context) : SettingsRepository {

  private object Keys {
    val ADVANCED_MODE = booleanPreferencesKey("advanced_mode")
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val AUTHOR_NAME = stringPreferencesKey("author_name")
    val AUTHOR_EMAIL = stringPreferencesKey("author_email")
    val BACKGROUND_SYNC = booleanPreferencesKey("background_sync")
    val AI_DISCLOSURE = booleanPreferencesKey("ai_disclosure")
    val ACTIVE_REPO_ID = stringPreferencesKey("active_repo_id")
    val OAUTH_CLIENT_ID = stringPreferencesKey("github_oauth_client_id")
    val UPDATE_AUTO_CHECK = booleanPreferencesKey("update_auto_check")
    val UPDATE_INTERVAL_HOURS = longPreferencesKey("update_check_interval_hours")
    val UPDATE_LAST_CHECK_AT = longPreferencesKey("update_last_check_at")
    val UPDATE_LAST_NOTIFIED_CODE = intPreferencesKey("update_last_notified_version_code")
    val UPDATE_LATEST_VERSION_NAME = stringPreferencesKey("update_latest_version_name")
    val UPDATE_LATEST_VERSION_CODE = intPreferencesKey("update_latest_version_code")
    val UPDATE_PROMPT_DISMISSED_CODE = intPreferencesKey("update_prompt_dismissed_version_code")
    val UPDATE_RECEIVE_BETA = booleanPreferencesKey("update_receive_beta")
  }

  private fun Preferences.toAppSettings(): AppSettings =
    AppSettings(
      advancedModeEnabled = this[Keys.ADVANCED_MODE] ?: false,
      themeMode =
        runCatching { ThemeMode.valueOf(this[Keys.THEME_MODE] ?: ThemeMode.DARK.name) }
          .getOrDefault(ThemeMode.DARK),
      defaultAuthorName = this[Keys.AUTHOR_NAME] ?: "GitFlow Developer",
      defaultAuthorEmail = this[Keys.AUTHOR_EMAIL] ?: "developer@gitflow.local",
      backgroundSyncEnabled = this[Keys.BACKGROUND_SYNC] ?: false,
      aiDataDisclosureAccepted = this[Keys.AI_DISCLOSURE] ?: false,
      activeRepositoryId = this[Keys.ACTIVE_REPO_ID],
      githubOAuthClientId = this[Keys.OAUTH_CLIENT_ID] ?: "",
      autoUpdateCheckEnabled = this[Keys.UPDATE_AUTO_CHECK] ?: true,
      updateCheckIntervalHours =
        this[Keys.UPDATE_INTERVAL_HOURS] ?: com.example.domain.models.UpdateCheckFrequency.DAILY.hours,
      lastUpdateCheckAt = this[Keys.UPDATE_LAST_CHECK_AT],
      lastNotifiedUpdateVersionCode = this[Keys.UPDATE_LAST_NOTIFIED_CODE],
      latestKnownVersionName = this[Keys.UPDATE_LATEST_VERSION_NAME],
      latestKnownVersionCode = this[Keys.UPDATE_LATEST_VERSION_CODE],
      updatePromptDismissedVersionCode = this[Keys.UPDATE_PROMPT_DISMISSED_CODE],
      receiveBetaUpdates = this[Keys.UPDATE_RECEIVE_BETA] ?: true,
    )

  override fun observeSettings(): Flow<AppSettings> =
    context.settingsDataStore.data.map { prefs -> prefs.toAppSettings() }

  override suspend fun getSettings(): AppSettings = observeSettings().first()

  override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
    context.settingsDataStore.edit { prefs ->
      val next = transform(prefs.toAppSettings())
      prefs[Keys.ADVANCED_MODE] = next.advancedModeEnabled
      prefs[Keys.THEME_MODE] = next.themeMode.name
      prefs[Keys.AUTHOR_NAME] = next.defaultAuthorName
      prefs[Keys.AUTHOR_EMAIL] = next.defaultAuthorEmail
      prefs[Keys.BACKGROUND_SYNC] = next.backgroundSyncEnabled
      prefs[Keys.AI_DISCLOSURE] = next.aiDataDisclosureAccepted
      if (next.activeRepositoryId == null) {
        prefs.remove(Keys.ACTIVE_REPO_ID)
      } else {
        prefs[Keys.ACTIVE_REPO_ID] = next.activeRepositoryId
      }
      prefs[Keys.OAUTH_CLIENT_ID] = next.githubOAuthClientId
      prefs[Keys.UPDATE_AUTO_CHECK] = next.autoUpdateCheckEnabled
      prefs[Keys.UPDATE_INTERVAL_HOURS] = next.updateCheckIntervalHours
      if (next.lastUpdateCheckAt == null) {
        prefs.remove(Keys.UPDATE_LAST_CHECK_AT)
      } else {
        prefs[Keys.UPDATE_LAST_CHECK_AT] = next.lastUpdateCheckAt
      }
      if (next.lastNotifiedUpdateVersionCode == null) {
        prefs.remove(Keys.UPDATE_LAST_NOTIFIED_CODE)
      } else {
        prefs[Keys.UPDATE_LAST_NOTIFIED_CODE] = next.lastNotifiedUpdateVersionCode
      }
      if (next.latestKnownVersionName == null) {
        prefs.remove(Keys.UPDATE_LATEST_VERSION_NAME)
      } else {
        prefs[Keys.UPDATE_LATEST_VERSION_NAME] = next.latestKnownVersionName
      }
      if (next.latestKnownVersionCode == null) {
        prefs.remove(Keys.UPDATE_LATEST_VERSION_CODE)
      } else {
        prefs[Keys.UPDATE_LATEST_VERSION_CODE] = next.latestKnownVersionCode
      }
      if (next.updatePromptDismissedVersionCode == null) {
        prefs.remove(Keys.UPDATE_PROMPT_DISMISSED_CODE)
      } else {
        prefs[Keys.UPDATE_PROMPT_DISMISSED_CODE] = next.updatePromptDismissedVersionCode
      }
      prefs[Keys.UPDATE_RECEIVE_BETA] = next.receiveBetaUpdates
    }
  }
}
