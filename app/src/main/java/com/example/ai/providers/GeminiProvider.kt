package com.example.ai.providers

import com.example.core.common.AppDispatchers
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import com.example.domain.models.AIProviderConfig
import com.example.domain.models.MessageRole
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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
 * Google Gemini REST API adapter using user-supplied API key via `x-goog-api-key` header.
 */
class GeminiProvider(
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
        val modelPath = config.modelId.removePrefix("models/")
        val url = "${config.baseUrl.trimEnd('/')}/models/$modelPath:generateContent"
        val payload = buildPayload(request)
        val httpReq =
          Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()

        client.newCall(httpReq).execute().use { resp ->
          val bodyText = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            error("Gemini HTTP ${resp.code}: ${bodyText.take(240)}")
          }
          parseGeminiResponse(bodyText)
        }
      }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Failure(GitFlowError.fromThrowable(it, config.name)) },
      )
    }

  override fun streamMessage(request: AIRequest): Flow<AIStreamEvent> =
    flow {
      // Uses generateContent and emits incremental text chunks smoothly to support unified streaming UI
      when (val res = sendMessage(request)) {
        is AppResult.Success -> {
          if (res.data.text.isNotEmpty()) {
            emit(AIStreamEvent.TextDelta(res.data.text))
          }
          emit(AIStreamEvent.Completed(res.data))
        }
        is AppResult.Failure -> emit(AIStreamEvent.Failed(res.error.message))
      }
    }.flowOn(dispatchers.io)

  override suspend fun getModels(): AppResult<List<AIModel>> =
    withContext(dispatchers.io) {
      if (apiKey.isBlank()) {
        return@withContext AppResult.Success(defaultModels())
      }
      runCatching {
        val url = "${config.baseUrl.trimEnd('/')}/models"
        val httpReq =
          Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .get()
            .build()
        client.newCall(httpReq).execute().use { resp ->
          val bodyText = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) error("Gemini HTTP ${resp.code}: ${bodyText.take(240)}")
          val root = json.parseToJsonElement(bodyText).jsonObject
          root["models"]
            ?.jsonArray
            ?.mapNotNull { el ->
              val name = el.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.removePrefix("models/")
                ?: return@mapNotNull null
              val display = el.jsonObject["displayName"]?.jsonPrimitive?.contentOrNull ?: name
              if (name.contains("gemini")) AIModel(name, display) else null
            }
            ?.distinctBy { it.id }
            ?.sortedBy { it.id.lowercase() }
            ?.ifEmpty { defaultModels() } ?: defaultModels()
        }
      }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Failure(GitFlowError.fromThrowable(it, config.name)) },
      )
    }

  private fun defaultModels() =
    listOf(
      AIModel("gemini-2.5-flash", "Gemini 2.5 Flash"),
      AIModel("gemini-2.5-pro", "Gemini 2.5 Pro"),
    )

  private fun buildPayload(request: AIRequest): JsonObject = buildJsonObject {
    if (request.systemPrompt.isNotBlank()) {
      put(
        "systemInstruction",
        buildJsonObject {
          put("parts", buildJsonArray { add(buildJsonObject { put("text", request.systemPrompt) }) })
        },
      )
    }
    put(
      "contents",
      buildJsonArray {
        val msgs = request.messages.filter { it.role != MessageRole.SYSTEM }
        var idx = 0
        while (idx < msgs.size) {
          val msg = msgs[idx]
          when (msg.role) {
            MessageRole.USER -> {
              add(
                buildJsonObject {
                  put("role", "user")
                  put("parts", buildJsonArray { add(buildJsonObject { put("text", msg.content) }) })
                }
              )
              idx++
            }
            MessageRole.TOOL -> {
              val toolBatch = mutableListOf<AIProviderMessage>()
              while (idx < msgs.size && msgs[idx].role == MessageRole.TOOL) {
                toolBatch.add(msgs[idx])
                idx++
              }
              add(
                buildJsonObject {
                  put("role", "user")
                  put(
                    "parts",
                    buildJsonArray {
                      for (t in toolBatch) {
                        add(
                          buildJsonObject {
                            put(
                              "functionResponse",
                              buildJsonObject {
                                put("name", t.toolName ?: "tool")
                                put("response", buildJsonObject { put("result", t.content) })
                              },
                            )
                          }
                        )
                      }
                    },
                  )
                }
              )
            }
            MessageRole.ASSISTANT -> {
              add(
                buildJsonObject {
                  put("role", "model")
                  put(
                    "parts",
                    buildJsonArray {
                      if (msg.content.isNotBlank()) {
                        add(buildJsonObject { put("text", msg.content) })
                      }
                      for (tc in msg.toolCalls) {
                        val argsObj =
                          runCatching { json.parseToJsonElement(tc.argumentsJson).jsonObject }
                            .getOrDefault(buildJsonObject {})
                        add(
                          buildJsonObject {
                            put(
                              "functionCall",
                              buildJsonObject {
                                put("name", tc.toolName)
                                put("args", argsObj)
                              },
                            )
                          }
                        )
                      }
                    },
                  )
                }
              )
              idx++
            }
            MessageRole.SYSTEM -> idx++
          }
        }
      },
    )
    put(
      "generationConfig",
      buildJsonObject {
        put("temperature", config.temperature.toDouble())
        put("maxOutputTokens", request.maxTokens)
      },
    )
    if (config.toolCallingEnabled && request.tools.isNotEmpty()) {
      put(
        "tools",
        buildJsonArray {
          add(
            buildJsonObject {
              put(
                "functionDeclarations",
                buildJsonArray {
                  for (tool in request.tools) {
                    add(
                      buildJsonObject {
                        put("name", tool.name)
                        put("description", tool.description)
                        put("parameters", tool.parametersSchema)
                      }
                    )
                  }
                },
              )
            }
          )
        },
      )
    }
  }

  private fun parseGeminiResponse(bodyText: String): AIResponse {
    val root = json.parseToJsonElement(bodyText).jsonObject
    val candidate = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
      ?: error("Gemini returned no candidates.")
    val parts = candidate["content"]?.jsonObject?.get("parts")?.jsonArray.orEmpty()
    val textAcc = StringBuilder()
    val calls = mutableListOf<AIToolCallRequest>()

    for (el in parts) {
      val part = el.jsonObject
      part["text"]?.jsonPrimitive?.contentOrNull?.let { textAcc.append(it) }
      part["functionCall"]?.jsonObject?.let { fc ->
        val name = fc["name"]?.jsonPrimitive?.contentOrNull ?: return@let
        val args = fc["args"]?.toString() ?: "{}"
        calls.add(
          AIToolCallRequest(
            callId = "gemini_${UUID.randomUUID().toString().take(8)}",
            toolName = name,
            argumentsJson = args,
          )
        )
      }
    }

    return AIResponse(
      text = textAcc.toString(),
      toolCalls = calls,
      finishReason = candidate["finishReason"]?.jsonPrimitive?.contentOrNull,
    )
  }
}
