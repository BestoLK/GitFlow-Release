package com.example.ai.providers

import com.example.core.common.AppDispatchers
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import com.example.domain.models.AIProviderConfig
import com.example.domain.models.AIProviderType
import com.example.domain.models.MessageRole
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Adapter for OpenAI, DeepSeek, and any OpenAI-compatible custom endpoint (`/chat/completions`).
 */
class OpenAICompatibleProvider(
  override val config: AIProviderConfig,
  private val apiKey: String,
  private val client: OkHttpClient,
  private val dispatchers: AppDispatchers,
) : AIProvider {

  private val json = Json { ignoreUnknownKeys = true }
  private val jsonMedia = "application/json; charset=utf-8".toMediaType()

  override suspend fun supportsToolCalling(): Boolean = config.toolCallingEnabled

  override suspend fun sendMessage(request: AIRequest): AppResult<AIResponse> =
    withContext(dispatchers.io) {
      runCatching {
        val url = endpointUrl("chat/completions")
        val payload = buildPayload(request, stream = false)
        val httpReq =
          Request.Builder()
            .url(url)
            .apply {
              if (apiKey.isNotBlank()) header("Authorization", "Bearer $apiKey")
            }
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()

        client.newCall(httpReq).execute().use { resp ->
          val bodyText = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            error(formatHttpFailure(resp.code, bodyText))
          }
          parseCompletionResponse(bodyText)
        }
      }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Failure(GitFlowError.fromThrowable(it, config.name)) },
      )
    }

  override fun streamMessage(request: AIRequest): Flow<AIStreamEvent> =
    flow {
      if (!config.streamingEnabled) {
        when (val res = sendMessage(request)) {
          is AppResult.Success -> emit(AIStreamEvent.Completed(res.data))
          is AppResult.Failure -> emit(AIStreamEvent.Failed(res.error.message))
        }
        return@flow
      }

      val result = runCatching {
        val url = endpointUrl("chat/completions")
        val payload = buildPayload(request, stream = true)
        val httpReq =
          Request.Builder()
            .url(url)
            .apply {
              if (apiKey.isNotBlank()) header("Authorization", "Bearer $apiKey")
            }
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()

        val textAcc = StringBuilder()
        val toolCallBuilders = mutableMapOf<Int, Triple<String, String, StringBuilder>>()
        var finishReason: String? = null

        client.newCall(httpReq).execute().use { resp ->
          if (!resp.isSuccessful) {
            val err = resp.body?.string().orEmpty()
            error(formatHttpFailure(resp.code, err))
          }
          val stream = resp.body?.byteStream() ?: error("Empty streaming response body")
          BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
            while (true) {
              val line = reader.readLine() ?: break
              if (!line.startsWith("data:")) continue
              val data = line.removePrefix("data:").trim()
              if (data == "[DONE]") break
              if (data.isBlank()) continue

              val chunkObj = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: continue
              val choice = chunkObj["choices"]?.jsonArray?.firstOrNull()?.jsonObject ?: continue
              finishReason = choice["finish_reason"]?.jsonPrimitive?.contentOrNull ?: finishReason
              val delta = choice["delta"]?.jsonObject ?: continue

              delta["content"]?.jsonPrimitive?.contentOrNull?.let { piece ->
                if (piece.isNotEmpty()) {
                  textAcc.append(piece)
                  emit(AIStreamEvent.TextDelta(piece))
                }
              }

              delta["tool_calls"]?.jsonArray?.forEach { tcEl ->
                val tc = tcEl.jsonObject
                val rawIdx = tc["index"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                val id = tc["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                val fn = tc["function"]?.jsonObject
                val name = fn?.get("name")?.jsonPrimitive?.contentOrNull
                val argsDelta = fn?.get("arguments")?.jsonPrimitive?.contentOrNull.orEmpty()

                val targetIdx =
                  if (id != null && toolCallBuilders[rawIdx]?.let { it.first != id } == true) {
                    (toolCallBuilders.keys.maxOrNull() ?: -1) + 1
                  } else {
                    rawIdx
                  }
                val existing = toolCallBuilders[targetIdx]
                if (existing == null) {
                  toolCallBuilders[targetIdx] =
                    Triple(
                      id ?: "call_${UUID.randomUUID().toString().take(8)}",
                      name.orEmpty(),
                      StringBuilder(argsDelta),
                    )
                } else {
                  val resolvedId = id ?: existing.first
                  val resolvedName = if (!name.isNullOrBlank()) name else existing.second
                  existing.third.append(argsDelta)
                  toolCallBuilders[targetIdx] = Triple(resolvedId, resolvedName, existing.third)
                }
              }
            }
          }
        }

        val calls =
          toolCallBuilders.toSortedMap().values.mapNotNull { (id, name, args) ->
            if (name.isBlank()) null
            else AIToolCallRequest(callId = id, toolName = name, argumentsJson = args.toString().ifBlank { "{}" })
          }
        AIResponse(text = textAcc.toString(), toolCalls = calls, finishReason = finishReason)
      }

      result.fold(
        onSuccess = { emit(AIStreamEvent.Completed(it)) },
        onFailure = { emit(AIStreamEvent.Failed(it.message ?: "Streaming request failed")) },
      )
    }.flowOn(dispatchers.io)

  override suspend fun getModels(): AppResult<List<AIModel>> =
    withContext(dispatchers.io) {
      runCatching {
        val httpReq =
          Request.Builder()
            .url(endpointUrl("models"))
            .apply {
              if (apiKey.isNotBlank()) header("Authorization", "Bearer $apiKey")
            }
            .get()
            .build()
        client.newCall(httpReq).execute().use { resp ->
          val bodyText = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            error(formatHttpFailure(resp.code, bodyText))
          }
          parseModelsResponse(bodyText).ifEmpty { fallbackModels() }
        }
      }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Failure(GitFlowError.fromThrowable(it, config.name)) },
      )
    }

  private fun parseModelsResponse(bodyText: String): List<AIModel> {
    val root = runCatching { json.parseToJsonElement(bodyText) }.getOrNull() ?: return emptyList()
    val array =
      when (root) {
        is JsonArray -> root
        is JsonObject -> root["data"] as? JsonArray ?: root["models"] as? JsonArray
        else -> null
      } ?: return emptyList()

    return array
      .mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val id =
          obj["id"]?.jsonPrimitive?.contentOrNull
            ?: obj["model"]?.jsonPrimitive?.contentOrNull
            ?: obj["name"]?.jsonPrimitive?.contentOrNull
            ?: return@mapNotNull null
        val cleanId = id.trim()
        if (cleanId.isEmpty()) return@mapNotNull null
        val display =
          obj["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: cleanId
        AIModel(id = cleanId, displayName = display)
      }
      .distinctBy { it.id }
      .sortedBy { it.id.lowercase() }
  }

  private fun fallbackModels(): List<AIModel> =
    when (config.providerType) {
      AIProviderType.DEEPSEEK ->
        listOf(AIModel("deepseek-chat", "DeepSeek Chat"), AIModel("deepseek-reasoner", "DeepSeek Reasoner"))
      else ->
        listOf(AIModel("gpt-4o-mini", "GPT-4o mini"), AIModel("gpt-4o", "GPT-4o"), AIModel("o3-mini", "o3-mini"))
    }

  private fun buildPayload(request: AIRequest, stream: Boolean): JsonObject = buildJsonObject {
    put("model", config.modelId)
    put("temperature", config.temperature.toDouble())
    put("stream", stream)
    put(
      "messages",
      buildJsonArray {
        if (request.systemPrompt.isNotBlank()) {
          add(
            buildJsonObject {
              put("role", "system")
              put("content", request.systemPrompt)
            }
          )
        }
        for (msg in request.messages) {
          add(
            buildJsonObject {
              val roleStr =
                when (msg.role) {
                  MessageRole.SYSTEM -> "system"
                  MessageRole.USER -> "user"
                  MessageRole.ASSISTANT -> "assistant"
                  MessageRole.TOOL -> "tool"
                }
              put("role", roleStr)
              put("content", msg.content)
              if (msg.role == MessageRole.TOOL && !msg.toolCallId.isNullOrBlank()) {
                put("tool_call_id", msg.toolCallId)
              }
              if (msg.role == MessageRole.ASSISTANT && msg.toolCalls.isNotEmpty()) {
                put(
                  "tool_calls",
                  buildJsonArray {
                    for (tc in msg.toolCalls) {
                      add(
                        buildJsonObject {
                          put("id", tc.callId)
                          put("type", "function")
                          put(
                            "function",
                            buildJsonObject {
                              put("name", tc.toolName)
                              put("arguments", tc.argumentsJson)
                            },
                          )
                        }
                      )
                    }
                  },
                )
              }
            }
          )
        }
      },
    )
    if (config.toolCallingEnabled && request.tools.isNotEmpty()) {
      put(
        "tools",
        buildJsonArray {
          for (tool in request.tools) {
            add(
              buildJsonObject {
                put("type", "function")
                put(
                  "function",
                  buildJsonObject {
                    put("name", tool.name)
                    put("description", tool.description)
                    put("parameters", tool.parametersSchema)
                  },
                )
              }
            )
          }
        },
      )
    }
  }

  private fun parseCompletionResponse(bodyText: String): AIResponse {
    val root = json.parseToJsonElement(bodyText).jsonObject
    val choice = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
      ?: error("Provider returned no choices.")
    val msg = choice["message"]?.jsonObject ?: error("Provider returned empty message.")
    val text = msg["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val finishReason = choice["finish_reason"]?.jsonPrimitive?.contentOrNull

    val toolCalls =
      (msg["tool_calls"] as? JsonArray)?.mapNotNull { el ->
        val obj = el.jsonObject
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: UUID.randomUUID().toString()
        val fn = obj["function"]?.jsonObject ?: return@mapNotNull null
        val name = fn["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        val args = fn["arguments"]?.jsonPrimitive?.contentOrNull ?: "{}"
        AIToolCallRequest(callId = id, toolName = name, argumentsJson = args)
      }.orEmpty()

    return AIResponse(text = text, toolCalls = toolCalls, finishReason = finishReason)
  }

  private fun endpointUrl(path: String): String {
    val base =
      config.baseUrl
        .trim()
        .trimEnd('/')
        .removeSuffix("/chat/completions")
        .removeSuffix("/models")
        .trimEnd('/')
    return "$base/$path"
  }

  private fun formatHttpFailure(code: Int, body: String): String =
    when (code) {
      401, 403 -> "Authentication failed ($code). Verify your API key in AI Provider settings."
      429 -> "Rate limit reached (429). Wait briefly before retrying."
      else -> "Provider returned HTTP $code: ${body.take(240)}"
    }
}
