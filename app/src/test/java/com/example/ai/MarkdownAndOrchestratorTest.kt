package com.example.ai

import androidx.compose.ui.graphics.Color
import com.example.AppContainer
import com.example.ai.conversation.AIConversationOrchestrator
import com.example.ai.conversation.OrchestratorEvent
import com.example.ai.permissions.AIToolPermissionManager
import com.example.ai.providers.AIModel
import com.example.ai.providers.AIProviderFactory
import com.example.ai.providers.OpenAICompatibleProvider
import com.example.ai.tools.GitToolRegistry
import com.example.core.common.AppDispatchers
import com.example.core.common.AppResult
import com.example.core.common.GitHubUrlParser
import com.example.core.designsystem.MarkdownParser
import com.example.core.designsystem.MdBlock
import com.example.core.designsystem.MdInlineStyleTokens
import com.example.core.designsystem.buildMarkdownInlineAnnotatedString
import com.example.core.filesystem.FileOperations
import com.example.data.git.JGitRepositoryManager
import com.example.domain.models.AIConversation
import com.example.domain.models.AIMessage
import com.example.domain.models.AIPermissionLevel
import com.example.domain.models.AIProviderConfig
import com.example.domain.models.AIProviderType
import com.example.domain.models.AppSettings
import com.example.domain.models.ApprovalStatus
import com.example.domain.models.GitStatus
import com.example.domain.models.MessageRole
import com.example.domain.models.Repository
import com.example.domain.repositories.AIConfigRepository
import com.example.domain.repositories.AccountRepository
import com.example.domain.repositories.GitAuthor
import com.example.domain.repositories.GitHubRepository
import com.example.domain.repositories.GitRepositoryManager
import com.example.domain.repositories.RepositoryCatalogRepository
import com.example.domain.repositories.SettingsRepository
import com.example.feature.ai.AIAssistantViewModel
import com.example.feature.ai.filterAIModels
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class MarkdownAndOrchestratorTest {

  @get:Rule val tempFolder = TemporaryFolder()
  private lateinit var server: MockWebServer
  private val dispatchers = AppDispatchers(Dispatchers.IO, Dispatchers.Default, Dispatchers.Unconfined)

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
    server = MockWebServer()
    server.start()
  }

  @After
  fun tearDown() {
    server.shutdown()
    Dispatchers.resetMain()
  }

  @Test
  fun `markdown parser parses headings tables fenced code blocks lists and quotes`() {
    val sample =
      """
      ## Working Tree Status: Clean

      There are **no pending changes** on `main` and `push_changes` stays untouched.

      | Item | Value |
      |---|---|
      | Branch | `main` |
      | Staged | 0 files |

      ```kotlin
      fun greet() = println("Hello GitFlow")
      ```

      - First item
      - Second item

      > Ready to push when approved.
      """.trimIndent()

    val blocks = MarkdownParser.parseBlocks(sample)
    assertTrue(blocks.any { it is MdBlock.Heading && it.level == 2 && it.text.contains("Clean") })
    val table = blocks.filterIsInstance<MdBlock.Table>().single()
    assertEquals(listOf("Item", "Value"), table.headers)
    assertEquals(2, table.rows.size)
    assertEquals("`main`", table.rows[0][1])

    val code = blocks.filterIsInstance<MdBlock.CodeBlock>().single()
    assertEquals("kotlin", code.language)
    assertTrue(code.code.contains("println"))

    val list = blocks.filterIsInstance<MdBlock.ListBlock>().single()
    assertEquals(2, list.items.size)
    assertTrue(blocks.any { it is MdBlock.BlockQuote })

    // Verify snake_case identifiers do not get stripped/italicized by _..._
    val tokens = MdInlineStyleTokens(Color.Cyan, Color.DarkGray, Color.Cyan)
    val annotated = buildMarkdownInlineAnnotatedString("Run **push_changes** and stage_files_now", tokens)
    assertEquals("Run push_changes and stage_files_now", annotated.text)
    assertTrue(annotated.spanStyles.isNotEmpty())
  }

  @Test
  fun `markdown parser handles unclosed streaming code fence gracefully`() {
    val streaming =
      """
      ### Streaming
      ```bash
      git status
      """.trimIndent()
    val blocks = MarkdownParser.parseBlocks(streaming)
    val code = blocks.filterIsInstance<MdBlock.CodeBlock>().single()
    assertEquals("bash", code.language)
    assertEquals(false, code.isClosed)
    assertEquals("git status", code.code)
  }

  @Test
  fun `github url parser handles mixed case trailing slash and ssh`() {
    val https = GitHubUrlParser.parse("https://GitHub.com/BestoLK/harbor/")
    assertNotNull(https)
    assertEquals("BestoLK", https!!.owner)
    assertEquals("harbor", https.repoName)

    val ssh = GitHubUrlParser.parse("git@github.com:octocat/hello-world.git")
    assertNotNull(ssh)
    assertEquals("octocat", ssh!!.owner)
    assertEquals("hello-world", ssh.repoName)
  }

  @Test
  fun `deriveConversationTitle summarizes prompts cleanly`() {
    assertEquals("New Chat", AIAssistantViewModel.deriveConversationTitle("   \n  "))
    assertEquals("Fix push auth bug", AIAssistantViewModel.deriveConversationTitle("  Fix   push\nauth bug "))
    val long = "Explain every single diff in this repository and summarize commit history cleanly"
    val derived = AIAssistantViewModel.deriveConversationTitle(long)
    assertTrue(derived.length <= 44)
    assertTrue(derived.endsWith("..."))
  }

  @Test
  fun `openAiCompatibleProvider fetches sorts and filters models from endpoint`() = runTest {
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """
        {
          "data": [
            {"id": "qwen/qwen3-coder:free", "name": "Qwen 3 Coder Free"},
            {"id": "deepseek/deepseek-v3", "name": "DeepSeek V3"},
            {"id": "anthropic/claude-sonnet-4"},
            {"id": "deepseek/deepseek-v3", "name": "DeepSeek V3"}
          ]
        }
        """.trimIndent()
      )
    )
    val cfg =
      AIProviderConfig(
        id = "p1",
        name = "OpenRouter",
        providerType = AIProviderType.CUSTOM,
        baseUrl = server.url("/api/v1/chat/completions").toString(),
        modelId = "deepseek/deepseek-v3",
      )
    val provider = OpenAICompatibleProvider(cfg, "sk-or-test", OkHttpClient(), dispatchers)
    val res = provider.getModels()
    assertTrue(res is AppResult.Success)
    val models = (res as AppResult.Success).data
    assertEquals(3, models.size)
    assertEquals("anthropic/claude-sonnet-4", models[0].id)
    assertEquals("DeepSeek V3", models[1].displayName)
    assertEquals("/api/v1/models", server.takeRequest().path)

    val filtered = filterAIModels(models, "qwen free")
    assertEquals(listOf("qwen/qwen3-coder:free"), filtered.map { it.id })

    // Verify 401 surfaces clear failure instead of silently returning fake models
    server.enqueue(MockResponse().setResponseCode(401).setBody("Unauthorized"))
    val failRes = provider.getModels()
    assertTrue(failRes is AppResult.Failure)
  }

  @Test
  fun `ai assistant fetches models and updates active provider modelId`() = runTest {
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"data":[{"id":"gpt-4o"},{"id":"deepseek/deepseek-r1:free","name":"DeepSeek R1 Free"}]}"""
      )
    )
    val initialProvider =
      AIProviderConfig(
        id = "p1",
        name = "OpenRouter",
        providerType = AIProviderType.OPENAI_COMPATIBLE,
        baseUrl = server.url("/v1/").toString(),
        modelId = "gpt-4o",
        isActive = true,
      )
    val providersFlow = MutableStateFlow(listOf(initialProvider))
    val fakeAiRepo = mockk<AIConfigRepository>(relaxed = true)
    every { fakeAiRepo.observeProviders() } returns providersFlow
    coEvery { fakeAiRepo.getApiKey("p1") } returns "sk-test"
    coEvery { fakeAiRepo.saveProvider(any(), any()) } answers {
      val updated = firstArg<AIProviderConfig>()
      providersFlow.value = listOf(updated)
    }

    val catalogRepo = mockk<RepositoryCatalogRepository>()
    every { catalogRepo.observeRepositories() } returns MutableStateFlow(emptyList())
    val settingsRepo = mockk<SettingsRepository>()
    every { settingsRepo.observeSettings() } returns MutableStateFlow(AppSettings())

    val testDispatchers = AppDispatchers(Dispatchers.Unconfined, Dispatchers.Unconfined, Dispatchers.Unconfined)
    val container = mockk<AppContainer>(relaxed = true)
    every { container.catalogRepository } returns catalogRepo
    every { container.aiConfigRepository } returns fakeAiRepo
    every { container.settingsRepository } returns settingsRepo
    every { container.aiProviderFactory } returns AIProviderFactory(OkHttpClient(), testDispatchers)
    every { container.repoMutationEvents } returns MutableSharedFlow()

    val vm = AIAssistantViewModel(container)
    vm.fetchAvailableModels()
    assertEquals(2, vm.uiState.value.availableModels.size)

    vm.selectModel("deepseek/deepseek-r1:free")
    assertEquals("deepseek/deepseek-r1:free", vm.uiState.value.activeProvider?.modelId)
  }

  @Test
  fun `ai assistant isolates chats and history strictly per repository`() = runTest {
    val repoA = Repository("repo-a", "harbor", "/tmp/harbor", currentBranch = "main")
    val repoB = Repository("repo-b", "atlas", "/tmp/atlas", currentBranch = "develop")

    val reposFlow = MutableStateFlow(listOf(repoA, repoB))
    val settingsFlow =
      MutableStateFlow(
        AppSettings(aiDataDisclosureAccepted = true, activeRepositoryId = repoA.id)
      )
    val provider =
      AIProviderConfig(
        id = "p1",
        name = "TestProvider",
        providerType = AIProviderType.OPENAI_COMPATIBLE,
        baseUrl = server.url("/v1/").toString(),
        modelId = "gpt-4o-mini",
        streamingEnabled = false,
        toolCallingEnabled = false,
        isActive = true,
      )

    val conversationsFlow = MutableStateFlow<List<AIConversation>>(emptyList())
    val messagesFlow = MutableStateFlow<List<AIMessage>>(emptyList())
    var clock = 1000L

    val fakeAiConfigRepo =
      object : AIConfigRepository {
        override fun observeProviders(): Flow<List<AIProviderConfig>> = MutableStateFlow(listOf(provider))
        override suspend fun getActiveProvider(): AIProviderConfig = provider
        override suspend fun getApiKey(providerId: String): String = "sk-test"
        override suspend fun saveProvider(config: AIProviderConfig, apiKey: String?) = Unit
        override suspend fun setActiveProvider(providerId: String) = Unit
        override suspend fun deleteProvider(providerId: String) = Unit

        override fun observeConversations(repositoryId: String): Flow<List<AIConversation>> =
          conversationsFlow.map { list ->
            list.filter { it.repositoryId == repositoryId }.sortedByDescending { it.updatedAt }
          }

        override fun observeMessages(conversationId: String): Flow<List<AIMessage>> =
          messagesFlow.map { list ->
            list.filter { it.conversationId == conversationId }.sortedBy { it.timestampMillis }
          }

        override suspend fun getConversation(conversationId: String): AIConversation? =
          conversationsFlow.value.firstOrNull { it.id == conversationId }

        override suspend fun createConversation(repositoryId: String, title: String): AIConversation {
          clock += 10
          val created = AIConversation(UUID.randomUUID().toString(), repositoryId, title, clock, clock)
          conversationsFlow.value = conversationsFlow.value + created
          return created
        }

        override suspend fun renameConversation(conversationId: String, title: String) {
          clock += 10
          conversationsFlow.value =
            conversationsFlow.value.map {
              if (it.id == conversationId) it.copy(title = title, updatedAt = clock) else it
            }
        }

        override suspend fun deleteConversation(conversationId: String) {
          messagesFlow.value = messagesFlow.value.filterNot { it.conversationId == conversationId }
          conversationsFlow.value = conversationsFlow.value.filterNot { it.id == conversationId }
        }

        override suspend fun deleteConversationsForRepository(repositoryId: String) {
          val ids = conversationsFlow.value.filter { it.repositoryId == repositoryId }.map { it.id }.toSet()
          messagesFlow.value = messagesFlow.value.filterNot { it.conversationId in ids }
          conversationsFlow.value = conversationsFlow.value.filterNot { it.repositoryId == repositoryId }
        }

        override suspend fun saveMessage(message: AIMessage) {
          clock += 10
          val cur = messagesFlow.value.toMutableList()
          val idx = cur.indexOfFirst { it.id == message.id }
          if (idx >= 0) cur[idx] = message else cur.add(message)
          messagesFlow.value = cur
          conversationsFlow.value =
            conversationsFlow.value.map {
              if (it.id == message.conversationId) it.copy(updatedAt = clock) else it
            }
        }
      }

    val catalogRepo = mockk<RepositoryCatalogRepository>()
    every { catalogRepo.observeRepositories() } returns reposFlow
    coEvery { catalogRepo.getRepository(any()) } answers {
      val id = firstArg<String>()
      reposFlow.value.firstOrNull { it.id == id }
    }
    coEvery { catalogRepo.upsertRepository(any()) } returns Unit

    val settingsRepo = mockk<SettingsRepository>()
    every { settingsRepo.observeSettings() } returns settingsFlow
    coEvery { settingsRepo.getSettings() } answers { settingsFlow.value }
    coEvery { settingsRepo.updateSettings(any()) } answers {
      val transform = firstArg<(AppSettings) -> AppSettings>()
      settingsFlow.value = transform(settingsFlow.value)
    }

    val gitMgr = mockk<GitRepositoryManager>()
    coEvery { gitMgr.listRemotes(any()) } returns AppResult.Success(emptyList())
    coEvery { gitMgr.status(any()) } answers {
      val path = firstArg<String>()
      val branch = if (path == repoA.localPath) "main" else "develop"
      AppResult.Success(GitStatus(currentBranch = branch))
    }

    val permMgr = AIToolPermissionManager()
    val acctRepo = mockk<AccountRepository>(relaxed = true)
    val registry =
      GitToolRegistry(
        gitManager = gitMgr,
        fileOperations = FileOperations(dispatchers),
        permissionManager = permMgr,
        accountRepository = acctRepo,
        gitHubRepository = mockk<GitHubRepository>(),
        settingsRepository = settingsRepo,
      )
    val orchestrator =
      AIConversationOrchestrator(
        providerFactory = AIProviderFactory(OkHttpClient(), dispatchers),
        permissionManager = permMgr,
        toolRegistry = registry,
        aiConfigRepository = fakeAiConfigRepo,
      )

    val container = mockk<AppContainer>()
    every { container.catalogRepository } returns catalogRepo
    every { container.aiConfigRepository } returns fakeAiConfigRepo
    every { container.settingsRepository } returns settingsRepo
    every { container.gitManager } returns gitMgr
    every { container.aiOrchestrator } returns orchestrator
    every { container.repoMutationEvents } returns MutableSharedFlow()

    val vm = AIAssistantViewModel(container)

    // Repo A starts with its own initial isolated chat
    val repoAChat1 = vm.uiState.value.activeConversation
    assertNotNull(repoAChat1)
    assertEquals(repoA.id, repoAChat1!!.repositoryId)
    assertEquals(1, vm.uiState.value.conversations.size)

    // Seed a message into Repo A's first chat and create a second chat in Repo A
    fakeAiConfigRepo.saveMessage(
      AIMessage("m-a1", repoAChat1.id, MessageRole.USER, "Check harbor repo", timestampMillis = 100L)
    )
    assertEquals(1, vm.uiState.value.messages.size)

    vm.createNewChat("Feature branch review")
    val repoAChat2 = vm.uiState.value.activeConversation
    assertNotNull(repoAChat2)
    assertNotEquals(repoAChat1.id, repoAChat2!!.id)
    assertEquals("Feature branch review", repoAChat2.title)
    assertEquals(2, vm.uiState.value.conversations.size)
    assertTrue(vm.uiState.value.messages.isEmpty())

    // Switch to Repo B: must never see Repo A's chats or messages
    vm.selectRepository(repoB.id)
    assertEquals(repoB.id, vm.uiState.value.activeRepository?.id)
    val repoBChat = vm.uiState.value.activeConversation
    assertNotNull(repoBChat)
    assertEquals(repoB.id, repoBChat!!.repositoryId)
    assertEquals(1, vm.uiState.value.conversations.size)
    assertFalse(vm.uiState.value.conversations.any { it.repositoryId == repoA.id })
    assertTrue(vm.uiState.value.messages.isEmpty())

    // Add message to Repo B chat
    fakeAiConfigRepo.saveMessage(
      AIMessage("m-b1", repoBChat.id, MessageRole.USER, "Check atlas repo", timestampMillis = 200L)
    )
    assertEquals("Check atlas repo", vm.uiState.value.messages.single().content)

    // Switch back to Repo A: must restore Repo A's selected chat (repoAChat2), NOT Repo B's message
    vm.selectRepository(repoA.id)
    assertEquals(repoA.id, vm.uiState.value.activeRepository?.id)
    assertEquals(repoAChat2.id, vm.uiState.value.activeConversation?.id)
    assertTrue(vm.uiState.value.messages.isEmpty())

    // Switch to Repo A's first chat from history and rename it
    vm.selectConversation(repoAChat1.id)
    assertEquals("Check harbor repo", vm.uiState.value.messages.single().content)
    vm.renameConversation(repoAChat1.id, "Harbor status check")
    assertEquals(
      "Harbor status check",
      vm.uiState.value.conversations.first { it.id == repoAChat1.id }.title,
    )

    // Delete Repo A's active chat: falls back to remaining Repo A chat without touching Repo B
    vm.deleteConversation(repoAChat1.id)
    assertEquals(1, vm.uiState.value.conversations.size)
    assertEquals(repoAChat2.id, vm.uiState.value.activeConversation?.id)
    assertEquals(1, conversationsFlow.value.count { it.repositoryId == repoB.id })
  }

  @Test
  fun `orchestrator runs multi-tool loop and continues after batch tool approval`() = runTest {
    val repoDir = tempFolder.newFolder("multi_tool_repo")
    val gitMgr = JGitRepositoryManager(dispatchers)
    gitMgr.initialize(repoDir.absolutePath, "main")
    File(repoDir, "app.txt").writeText("v1")
    gitMgr.stage(repoDir.absolutePath, listOf("app.txt"))
    gitMgr.commit(repoDir.absolutePath, "Initial commit", GitAuthor("Dev", "dev@local"))
    File(repoDir, "app.txt").writeText("v2")

    val settingsRepo = mockk<SettingsRepository>()
    coEvery { settingsRepo.getSettings() } returns AppSettings()
    val acctRepo = mockk<AccountRepository>()
    coEvery { acctRepo.getActiveAccount() } returns null
    coEvery { acctRepo.getActiveCredentials() } returns null

    val fakeMessages = MutableStateFlow<List<AIMessage>>(emptyList())
    val fakeAiConfigRepo =
      object : AIConfigRepository {
        override fun observeProviders(): Flow<List<AIProviderConfig>> = MutableStateFlow(emptyList())
        override suspend fun getActiveProvider(): AIProviderConfig? = null
        override suspend fun getApiKey(providerId: String): String? = "sk-test"
        override suspend fun saveProvider(config: AIProviderConfig, apiKey: String?) = Unit
        override suspend fun setActiveProvider(providerId: String) = Unit
        override suspend fun deleteProvider(providerId: String) = Unit
        override fun observeConversations(repositoryId: String): Flow<List<AIConversation>> = MutableStateFlow(emptyList())
        override fun observeMessages(conversationId: String): Flow<List<AIMessage>> =
          fakeMessages.map { list -> list.filter { it.conversationId == conversationId } }
        override suspend fun getConversation(conversationId: String): AIConversation? = null
        override suspend fun createConversation(repositoryId: String, title: String) =
          AIConversation("c1", repositoryId, title)
        override suspend fun renameConversation(conversationId: String, title: String) = Unit
        override suspend fun deleteConversation(conversationId: String) = Unit
        override suspend fun deleteConversationsForRepository(repositoryId: String) = Unit
        override suspend fun saveMessage(message: AIMessage) {
          val cur = fakeMessages.value.toMutableList()
          val idx = cur.indexOfFirst { it.id == message.id }
          if (idx >= 0) cur[idx] = message else cur.add(message)
          fakeMessages.value = cur
        }
      }

    val permMgr = AIToolPermissionManager()
    val registry =
      GitToolRegistry(
        gitManager = gitMgr,
        fileOperations = FileOperations(dispatchers),
        permissionManager = permMgr,
        accountRepository = acctRepo,
        gitHubRepository = mockk<GitHubRepository>(),
        settingsRepository = settingsRepo,
      )
    val orchestrator =
      AIConversationOrchestrator(
        providerFactory = AIProviderFactory(OkHttpClient(), dispatchers),
        permissionManager = permMgr,
        toolRegistry = registry,
        aiConfigRepository = fakeAiConfigRepo,
      )

    // Turn 1: AI calls read-only git_status
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"choices":[{"message":{"content":"","tool_calls":[{"id":"c_status","type":"function","function":{"name":"git_status","arguments":"{}"}}]},"finish_reason":"tool_calls"}]}"""
      )
    )
    // Turn 2: AI sees git_status output, proposes BOTH stage_files and create_commit
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"choices":[{"message":{"content":"I will stage and commit your changes.","tool_calls":[{"id":"c_stage","type":"function","function":{"name":"stage_files","arguments":"{\"paths\":[\"app.txt\"]}"}},{"id":"c_commit","type":"function","function":{"name":"create_commit","arguments":"{\"message\":\"Update app.txt\"}"}}]},"finish_reason":"tool_calls"}]}"""
      )
    )
    // Turn 3 (after user approves batch): AI receives tool outputs and responds with final summary
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"choices":[{"message":{"content":"## Completed\nStaged and committed `app.txt`."},"finish_reason":"stop"}]}"""
      )
    )

    val cfg =
      AIProviderConfig(
        id = "p1",
        name = "Test",
        providerType = AIProviderType.OPENAI_COMPATIBLE,
        baseUrl = server.url("/v1/").toString(),
        modelId = "gpt-4o-mini",
        streamingEnabled = false,
        toolCallingEnabled = true,
        permissionLevel = AIPermissionLevel.ASSISTED,
      )
    val repo = Repository("r1", "multi_tool_repo", repoDir.absolutePath)

    val firstPhase =
      orchestrator
        .sendUserMessage("conv1", "Stage and commit app.txt", emptyList(), repo, cfg, "sk-test")
        .toList()

    val waiting = firstPhase.filterIsInstance<OrchestratorEvent.WaitingForApproval>().single().message
    assertEquals(2, waiting.toolCalls.size)
    assertTrue(waiting.toolCalls.all { it.status == ApprovalStatus.PENDING })

    val resolved = orchestrator.handleAllToolApprovals(waiting, approved = true, repo, cfg)
    assertTrue(resolved.toolCalls.all { it.status == ApprovalStatus.EXECUTED })

    val resumedPhase =
      orchestrator
        .continueAfterToolResolution("conv1", fakeMessages.value, repo, cfg, "sk-test")
        .toList()
    val finished = resumedPhase.filterIsInstance<OrchestratorEvent.Finished>().single().message
    assertTrue(finished.content.contains("## Completed"))

    // Verify 3rd provider request included the assistant message with tool_calls AND two tool result messages
    server.takeRequest() // req 1
    server.takeRequest() // req 2
    val req3Body = server.takeRequest().body.readUtf8()
    assertTrue(req3Body.contains("\"role\":\"tool\""))
    assertTrue(req3Body.contains("c_stage"))
    assertTrue(req3Body.contains("c_commit"))
  }
}
