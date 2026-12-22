package com.example.ai.providers

import com.example.core.common.AppDispatchers
import com.example.domain.models.AIProviderConfig
import com.example.domain.models.AIProviderType
import okhttp3.OkHttpClient

class AIProviderFactory(
  private val okHttpClient: OkHttpClient,
  private val dispatchers: AppDispatchers,
) {
  fun create(config: AIProviderConfig, apiKey: String): AIProvider =
    when (config.providerType) {
      AIProviderType.ANTHROPIC ->
        AnthropicProvider(config, apiKey, okHttpClient, dispatchers)
      AIProviderType.GEMINI ->
        GeminiProvider(config, apiKey, okHttpClient, dispatchers)
      AIProviderType.OPENAI_COMPATIBLE,
      AIProviderType.DEEPSEEK,
      AIProviderType.CUSTOM ->
        OpenAICompatibleProvider(config, apiKey, okHttpClient, dispatchers)
    }
}
