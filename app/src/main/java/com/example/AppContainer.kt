package com.example

import android.content.Context
import com.example.ai.conversation.AIConversationOrchestrator
import com.example.ai.generation.AIWritingAssistant
import com.example.ai.permissions.AIToolPermissionManager
import com.example.ai.providers.AIProviderFactory
import com.example.ai.tools.GitToolRegistry
import com.example.core.common.AppDispatchers
import com.example.core.database.GitFlowDatabase
import com.example.core.filesystem.FileOperations
import com.example.core.filesystem.SafImportManager
import com.example.core.network.NetworkClientFactory
import com.example.core.security.CredentialVault
import com.example.core.security.KeystoreCredentialVault
import com.example.data.git.JGitRepositoryManager
import com.example.data.github.GitHubApiService
import com.example.data.github.GitHubAuthApi
import com.example.data.github.GitHubRepositoryImpl
import com.example.data.local.AIConfigRepositoryImpl
import com.example.data.local.AccountRepositoryImpl
import com.example.data.local.RepositoryCatalogRepositoryImpl
import com.example.data.local.SettingsRepositoryImpl
import com.example.data.update.ApkVerifier
import com.example.data.update.UpdateRepositoryImpl
import com.example.domain.models.UpdateConfig
import com.example.domain.repositories.AIConfigRepository
import com.example.domain.repositories.AccountRepository
import com.example.domain.repositories.GitHubRepository
import com.example.domain.repositories.GitRepositoryManager
import com.example.domain.repositories.RepositoryCatalogRepository
import com.example.domain.repositories.SettingsRepository
import com.example.domain.repositories.UpdateRepository
import java.io.File
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class AppContainer(context: Context) {
  val appContext: Context = context.applicationContext
  val dispatchers = AppDispatchers()

  private val _repoMutationEvents = MutableSharedFlow<String>(extraBufferCapacity = 32)
  val repoMutationEvents: SharedFlow<String> = _repoMutationEvents.asSharedFlow()

  suspend fun notifyRepositoryChanged(repoIdOrAll: String = "*") {
    _repoMutationEvents.emit(repoIdOrAll)
  }

  val repositoriesRootDir: File =
    File(appContext.filesDir, "repositories").apply { if (!exists()) mkdirs() }

  private val database: GitFlowDatabase = GitFlowDatabase.create(appContext)
  val credentialVault: CredentialVault = KeystoreCredentialVault(appContext)

  val okHttpClient = NetworkClientFactory.createOkHttpClient(enableDebugLogging = false)
  private val moshi = NetworkClientFactory.createMoshi()

  private val gitHubApi: GitHubApiService =
    NetworkClientFactory.createRetrofit("https://api.github.com/", okHttpClient, moshi)
      .create(GitHubApiService::class.java)

  private val gitHubAuthApi: GitHubAuthApi =
    NetworkClientFactory.createRetrofit("https://github.com/", okHttpClient, moshi)
      .create(GitHubAuthApi::class.java)

  val gitManager: GitRepositoryManager = JGitRepositoryManager(dispatchers)
  val fileOperations = FileOperations(dispatchers)
  val safImportManager = SafImportManager(appContext, dispatchers)

  val catalogRepository: RepositoryCatalogRepository =
    RepositoryCatalogRepositoryImpl(database.repositoryDao())
  val accountRepository: AccountRepository =
    AccountRepositoryImpl(database.gitAccountDao(), credentialVault)
  val gitHubRepository: GitHubRepository =
    GitHubRepositoryImpl(gitHubApi, gitHubAuthApi, dispatchers)
  val aiConfigRepository: AIConfigRepository =
    AIConfigRepositoryImpl(
      database.aiProviderDao(),
      database.aiConversationDao(),
      credentialVault,
    )
  val settingsRepository: SettingsRepository = SettingsRepositoryImpl(appContext)

  val updateRepository: UpdateRepository =
    UpdateRepositoryImpl(
      context = appContext,
      okHttpClient = okHttpClient,
      moshi = moshi,
      dispatchers = dispatchers,
      config =
        UpdateConfig(
          currentVersionCode = BuildConfig.VERSION_CODE,
          currentVersionName = BuildConfig.VERSION_NAME,
        ),
      apkVerifier = ApkVerifier(appContext),
    )

  val aiProviderFactory = AIProviderFactory(okHttpClient, dispatchers)
  val aiWritingAssistant =
    AIWritingAssistant(
      providerFactory = aiProviderFactory,
      aiConfigRepository = aiConfigRepository,
      settingsRepository = settingsRepository,
    )
  val aiPermissionManager = AIToolPermissionManager()
  val gitToolRegistry =
    GitToolRegistry(
      gitManager = gitManager,
      fileOperations = fileOperations,
      permissionManager = aiPermissionManager,
      accountRepository = accountRepository,
      gitHubRepository = gitHubRepository,
      settingsRepository = settingsRepository,
      catalogRepository = catalogRepository,
      onRepositoryMutated = { repoId -> notifyRepositoryChanged(repoId) },
    )
  val aiOrchestrator =
    AIConversationOrchestrator(
      providerFactory = aiProviderFactory,
      permissionManager = aiPermissionManager,
      toolRegistry = gitToolRegistry,
      aiConfigRepository = aiConfigRepository,
    )

  companion object {
    @Volatile private var instance: AppContainer? = null

    fun getInstance(context: Context): AppContainer =
      instance ?: synchronized(this) {
        instance ?: AppContainer(context).also { instance = it }
      }
  }
}
