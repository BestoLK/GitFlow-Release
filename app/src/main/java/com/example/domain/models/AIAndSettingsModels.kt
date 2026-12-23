package com.example.domain.models

enum class AIProviderType(val displayName: String, val defaultBaseUrl: String) {
  OPENAI_COMPATIBLE("OpenAI", "https://api.openai.com/v1/"),
  ANTHROPIC("Anthropic", "https://api.anthropic.com/v1/"),
  GEMINI("Google Gemini", "https://generativelanguage.googleapis.com/v1beta/"),
  DEEPSEEK("DeepSeek", "https://api.deepseek.com/v1/"),
  CUSTOM("Custom Endpoint", "https://api.example.com/v1/"),
}

enum class AIPermissionLevel(val label: String, val description: String) {
  READ_ONLY(
    "Read-only",
    "Can inspect repository status, files, diffs, and commit history. Cannot modify files or run Git mutations.",
  ),
  ASSISTED(
    "Assisted",
    "Can prepare file edits, branches, staging, commits, and GitHub pushes — always requiring your explicit approval.",
  ),
  CONTROLLED(
    "Controlled execution",
    "Can also execute approved merges, resets, branch deletions, and Pull Requests after explicit confirmation.",
  ),
}

enum class AIToolRisk {
  READ_ONLY,
  WRITE,
  SENSITIVE,
}

data class AIToolPermission(
  val toolName: String,
  val risk: AIToolRisk,
  val requiredLevel: AIPermissionLevel,
  val requiresConfirmation: Boolean,
  val description: String,
)

data class AIProviderConfig(
  val id: String,
  val name: String,
  val providerType: AIProviderType,
  val baseUrl: String,
  val modelId: String,
  val temperature: Float = 0.2f,
  val maxContextFiles: Int = 8,
  val streamingEnabled: Boolean = true,
  val toolCallingEnabled: Boolean = true,
  val permissionLevel: AIPermissionLevel = AIPermissionLevel.ASSISTED,
  val isActive: Boolean = false,
)

enum class MessageRole {
  SYSTEM,
  USER,
  ASSISTANT,
  TOOL,
}

enum class ApprovalStatus {
  PENDING,
  APPROVED,
  REJECTED,
  EXECUTED,
  FAILED,
}

data class PendingToolApproval(
  val callId: String,
  val toolName: String,
  val risk: AIToolRisk,
  val argumentsJson: String,
  val summary: String,
  val status: ApprovalStatus = ApprovalStatus.PENDING,
  val resultMessage: String? = null,
)

data class AIMessage(
  val id: String,
  val conversationId: String,
  val role: MessageRole,
  val content: String,
  val timestampMillis: Long = System.currentTimeMillis(),
  val toolCalls: List<PendingToolApproval> = emptyList(),
  val isStreaming: Boolean = false,
)

data class AIConversation(
  val id: String,
  val repositoryId: String,
  val title: String,
  val createdAt: Long = System.currentTimeMillis(),
  val updatedAt: Long = System.currentTimeMillis(),
)

enum class ThemeMode {
  DARK,
  SYSTEM,
  LIGHT,
}

data class AppSettings(
  val advancedModeEnabled: Boolean = false,
  val themeMode: ThemeMode = ThemeMode.DARK,
  val defaultAuthorName: String = "GitFlow Developer",
  val defaultAuthorEmail: String = "developer@gitflow.local",
  val backgroundSyncEnabled: Boolean = false,
  val aiDataDisclosureAccepted: Boolean = false,
  val activeRepositoryId: String? = null,
  val githubOAuthClientId: String = "",
  val autoUpdateCheckEnabled: Boolean = true,
  val updateCheckIntervalHours: Long = UpdateCheckFrequency.DAILY.hours,
  val lastUpdateCheckAt: Long? = null,
  val lastNotifiedUpdateVersionCode: Int? = null,
  val latestKnownVersionName: String? = null,
  val latestKnownVersionCode: Int? = null,
  val updatePromptDismissedVersionCode: Int? = null,
  val receiveBetaUpdates: Boolean = true,
)
