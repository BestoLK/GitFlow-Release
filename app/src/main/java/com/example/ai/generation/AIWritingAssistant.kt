package com.example.ai.generation

import com.example.ai.providers.AIProviderFactory
import com.example.ai.providers.AIProviderMessage
import com.example.ai.providers.AIRequest
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import com.example.domain.models.DiffLineType
import com.example.domain.models.GitDiff
import com.example.domain.models.MessageRole
import com.example.domain.repositories.AIConfigRepository
import com.example.domain.repositories.SettingsRepository

data class GeneratedPullRequest(
  val title: String,
  val body: String,
)

/** Turns an AI response into a clean Conventional Commit message / PR title+body. */
object AIWritingParsers {

  fun cleanCommitMessage(raw: String): String {
    val withoutFences =
      raw
        .trim()
        .replace(Regex("""^```[a-zA-Z0-9_-]*\n?"""), "")
        .replace(Regex("""\n?```$"""), "")
        .trim()
    val lines = withoutFences.lines().map { it.trimEnd() }.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
    val joined = lines.joinToString("\n").trim()
    return joined.trim('"', '`', '\'').trim()
  }

  fun parsePullRequest(raw: String): GeneratedPullRequest? {
    val cleaned =
      raw
        .trim()
        .replace(Regex("""^```[a-zA-Z0-9_-]*\n?"""), "")
        .replace(Regex("""\n?```$"""), "")
        .trim()
    if (cleaned.isBlank()) return null
    val lines = cleaned.lines()
    val titleLine = lines.firstOrNull { it.trimStart().startsWith("TITLE:", ignoreCase = true) }
    if (titleLine != null) {
      val title = titleLine.substringAfter(':').trim().trim('"', '`', '\'')
      val bodyMarkerIndex = lines.indexOfFirst { it.trimStart().startsWith("BODY:", ignoreCase = true) }
      val body =
        if (bodyMarkerIndex >= 0) {
          val afterMarker = lines[bodyMarkerIndex].substringAfter(':').trim()
          val rest = lines.drop(bodyMarkerIndex + 1).joinToString("\n").trim()
          listOf(afterMarker, rest).filter { it.isNotBlank() }.joinToString("\n").trim()
        } else {
          lines.filter { it != titleLine }.joinToString("\n").trim()
        }
      if (title.isNotBlank()) return GeneratedPullRequest(title = title, body = body)
    }
    // Fallback: first line is the title, the rest is the body.
    val first = lines.firstOrNull { it.isNotBlank() }?.trim() ?: return null
    val body = lines.dropWhile { it.isBlank() }.drop(1).joinToString("\n").trim()
    return GeneratedPullRequest(title = first.trim('"', '`', '\''), body = body)
  }
}

/** Formats a [GitDiff] compactly for an LLM prompt. */
fun GitDiff.toPromptText(maxChars: Int = 12_000): String {
  if (files.isEmpty()) return ""
  val sb = StringBuilder()
  for (file in files) {
    if (sb.length >= maxChars) break
    sb.append("File: ").append(file.filePath)
      .append(" (").append(file.changeType.name.lowercase())
      .append(if (file.isBinary) ", binary" else "").append(")\n")
    if (!file.isBinary) {
      if (file.hunks.isEmpty() && file.rawPatch.isNotBlank()) {
        sb.append(file.rawPatch.take(2000)).append('\n')
      } else {
        for (line in file.hunks.flatMap { it.lines }) {
          val prefix =
            when (line.type) {
              DiffLineType.ADDED -> "+"
              DiffLineType.REMOVED -> "-"
              DiffLineType.CONTEXT -> " "
              DiffLineType.HEADER -> null
            } ?: continue
          sb.append(prefix).append(line.content).append('\n')
        }
      }
    }
    sb.append('\n')
  }
  return sb.toString().take(maxChars)
}

/**
 * Small helper around the configured AI provider for writing commit messages and PR
 * descriptions. Uses one-shot requests (no tools, no history) and respects the AI privacy
 * disclosure setting and the active provider configuration from Settings.
 */
class AIWritingAssistant(
  private val providerFactory: AIProviderFactory,
  private val aiConfigRepository: AIConfigRepository,
  private val settingsRepository: SettingsRepository,
) {

  suspend fun generateCommitMessage(
    diffText: String,
    branch: String,
    repositoryName: String,
  ): AppResult<String> {
    if (diffText.isBlank()) {
      return failure(
        "Nothing to Describe",
        "Stage or modify some files first, then ask AI to write a commit message.",
      )
    }
    val raw =
      callModel(
        systemPrompt =
          "You are an expert Git commit message writer. " +
            "Write ONE Conventional Commit message for the supplied diff: type(scope): short summary " +
            "(types: feat, fix, docs, style, refactor, perf, test, build, ci, chore). " +
            "Keep the subject under 72 characters; add a short body with bullet points only if it adds real value. " +
            "Return only the commit message text, no code fences, no quotes, no explanation.",
        userPrompt =
          "Repository: $repositoryName\nBranch: $branch\n\nStaged/working diff:\n$diffText",
        maxTokens = 400,
      )
    return when (raw) {
      is AppResult.Failure -> raw
      is AppResult.Success -> {
        val cleaned = AIWritingParsers.cleanCommitMessage(raw.data)
        if (cleaned.isBlank()) {
          failure("Empty AI Response", "The AI provider returned an empty commit message.")
        } else {
          AppResult.Success(cleaned)
        }
      }
    }
  }

  suspend fun generatePullRequest(
    diffText: String,
    commitMessages: List<String>,
    head: String,
    base: String,
    repositoryName: String,
  ): AppResult<GeneratedPullRequest> {
    if (diffText.isBlank() && commitMessages.isEmpty()) {
      return failure(
        "Nothing to Describe",
        "This branch has no changes compared with '$base' yet.",
      )
    }
    val commitsBlock =
      if (commitMessages.isEmpty()) "(no commit list available)"
      else commitMessages.joinToString("\n") { "- $it" }
    val userPrompt =
      buildString {
        append("Repository: ").append(repositoryName).append('\n')
        append("Head branch: ").append(head).append('\n')
        append("Base branch: ").append(base).append('\n')
        append("\nCommits:\n").append(commitsBlock).append('\n')
        append("\nBranch diff:\n").append(diffText)
      }
    val raw =
      callModel(
        systemPrompt =
          "You write clear GitHub pull request titles and descriptions. " +
            "Return exactly this format and nothing else:\n" +
            "TITLE: <concise PR title under 72 characters>\n" +
            "BODY:\n<markdown description with a short summary, bullet list of changes, and a Notes/Testing section when relevant>",
        userPrompt = userPrompt,
        maxTokens = 900,
      )
    return when (raw) {
      is AppResult.Failure -> raw
      is AppResult.Success -> {
        val parsed = AIWritingParsers.parsePullRequest(raw.data)
          ?: return failure("Empty AI Response", "The AI provider returned an empty pull request description.")
        AppResult.Success(parsed)
      }
    }
  }

  private suspend fun callModel(
    systemPrompt: String,
    userPrompt: String,
    maxTokens: Int,
  ): AppResult<String> {
    val settings = settingsRepository.getSettings()
    if (!settings.aiDataDisclosureAccepted) {
      return failure(
        "AI Data Disclosure Required",
        "Accept the AI data-sharing notice in Settings -> AI Providers before using AI generation.",
      )
    }
    val providerConfig =
      aiConfigRepository.getActiveProvider()
        ?: return failure(
          "No AI Provider",
          "Add and activate an AI provider in Settings -> AI Providers first.",
        )
    val apiKey = aiConfigRepository.getApiKey(providerConfig.id).orEmpty()
    if (apiKey.isBlank()) {
      return failure(
        "Missing API Key",
        "Add an API key for '${providerConfig.name}' in Settings -> AI Providers.",
      )
    }
    val provider = providerFactory.create(providerConfig, apiKey)
    val request =
      AIRequest(
        systemPrompt = systemPrompt,
        messages = listOf(AIProviderMessage(role = MessageRole.USER, content = userPrompt)),
        temperature = 0.2f,
        maxTokens = maxTokens,
      )
    return when (val res = provider.sendMessage(request)) {
      is AppResult.Failure -> res
      is AppResult.Success -> {
        val text = res.data.text.trim()
        if (text.isBlank()) {
          failure("Empty AI Response", "The AI provider returned an empty response.")
        } else {
          AppResult.Success(text)
        }
      }
    }
  }

  private fun failure(title: String, message: String): AppResult.Failure =
    AppResult.Failure(
      GitFlowError(
        title = title,
        message = message,
        recoveryHint = "Open Settings -> AI Providers to configure the assistant.",
      )
    )
}
