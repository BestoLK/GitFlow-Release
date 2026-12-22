package com.example.ai.providers

import com.example.core.common.AppResult
import com.example.domain.models.AIProviderConfig
import com.example.domain.models.MessageRole
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonObject

data class AIModel(
  val id: String,
  val displayName: String = id,
)

data class AIToolSpec(
  val name: String,
  val description: String,
  val parametersSchema: JsonObject,
)

data class AIToolCallRequest(
  val callId: String,
  val toolName: String,
  val argumentsJson: String,
)

data class AIProviderMessage(
  val role: MessageRole,
  val content: String,
  val toolCalls: List<AIToolCallRequest> = emptyList(),
  val toolCallId: String? = null,
  val toolName: String? = null,
)

data class AIRequest(
  val systemPrompt: String,
  val messages: List<AIProviderMessage>,
  val tools: List<AIToolSpec> = emptyList(),
  val temperature: Float = 0.2f,
  val maxTokens: Int = 2048,
)

data class AIResponse(
  val text: String,
  val toolCalls: List<AIToolCallRequest> = emptyList(),
  val finishReason: String? = null,
)

sealed interface AIStreamEvent {
  data class TextDelta(val delta: String) : AIStreamEvent

  data class Completed(val response: AIResponse) : AIStreamEvent

  data class Failed(val message: String) : AIStreamEvent
}

interface AIProvider {
  val config: AIProviderConfig

  suspend fun sendMessage(request: AIRequest): AppResult<AIResponse>

  fun streamMessage(request: AIRequest): Flow<AIStreamEvent>

  suspend fun supportsToolCalling(): Boolean

  suspend fun getModels(): AppResult<List<AIModel>>
}
