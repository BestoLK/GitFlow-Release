package com.example.ai.providers

import com.example.core.common.AppDispatchers
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import com.example.domain.models.AIProviderConfig
import com.example.domain.models.MessageRole
import java.io.BufferedReader
import java.io.InputStreamReader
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
 * Isolated Anthropic Messages API adapter (`/v1/messages`).
 */
class AnthropicProvider(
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
        val payload = buildPayload(request, stream = false)
        val httpReq =
          Request.Builder()
            .url("${config.baseUrl.trimEnd('/')}/messages")
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()

        client.newCall(httpReq).execute().use { resp ->
          val bodyText = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            error("Anthropic HTTP ${resp.code}: ${bodyText.take(240)}")
          }
          parseMessagesResponse(bodyText)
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
        val payload = buildPayload(request, stream = true)
        val httpReq =
          Request.Builder()
            .url("${config.baseUrl.trimEnd('/')}/messages")
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()

        val textAcc = StringBuilder()
        val toolUses = mutableMapOf<Int, Triple<String, String, StringBuilder>>()
        var stopReason: String? = null

        client.newCall(httpReq).execute().use { resp ->
          if (!resp.isSuccessful) {
            error("Anthropic HTTP ${resp.code}: ${resp.body?.string().orEmpty().take(240)}")
          }
          val stream = resp.body?.byteStream() ?: error("Empty Anthropic stream")
          BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
            while (true) {
              val line = reader.readLine() ?: break
              if (!line.startsWith("data:")) continue
              val data = line.removePrefix("data:").trim()
              if (data.isBlank()) continue
              val obj = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: continue
              when (obj["type"]?.jsonPrimitive?.contentOrNull) {
                "content_block_start" -> {
                  val idx = obj["index"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                  val block = obj["content_block"]?.jsonObject
                  if (block?.get("type")?.jsonPrimitive?.contentOrNull == "tool_use") {
                    val id = block["id"]?.jsonPrimitive?.contentOrNull ?: UUID.randomUUID().toString()
                    val name = block["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    toolUses[idx] = Triple(id, name, StringBuilder())
                  }
                }
                "content_block_delta" -> {
                  val idx = obj["index"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                  val delta = obj["delta"]?.jsonObject ?: continue
                  when (delta["type"]?.jsonPrimitive?.contentOrNull) {
                    "text_delta" -> {
                      val piece = delta["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                      if (piece.isNotEmpty()) {
                        textAcc.append(piece)
                        emit(AIStreamEvent.TextDelta(piece))
                      }
                    }
                    "input_json_delta" -> {
                      val partial = delta["partial_json"]?.jsonPrimitive?.contentOrNull.orEmpty()
                      toolUses[idx]?.third?.append(partial)
                    }
                  }
                }
                "message_delta" -> {
                  stopReason =
                    obj["delta"]?.jsonObject?.get("stop_reason")?.jsonPrimitive?.contentOrNull
                      ?: stopReason
                }
              }
            }
          }
        }

        val calls =
          toolUses.toSortedMap().values.mapNotNull { (id, name, args) ->
            if (name.isBlank()) null
            else AIToolCallRequest(id, name, args.toString().ifBlank { "{}" })
          }
        AIResponse(text = textAcc.toString(), toolCalls = calls, finishReason = stopReason)
      }

      result.fold(
        onSuccess = { emit(AIStreamEvent.Completed(it)) },
        onFailure = { emit(AIStreamEvent.Failed(it.message ?: "Anthropic stream failed")) },
      )
    }.flowOn(dispatchers.io)

  override suspend fun getModels(): AppResult<List<AIModel>> =
    AppResult.Success(
      listOf(
        AIModel("claude-sonnet-4-20250514", "Claude Sonnet 4"),
        AIModel("claude-3-5-haiku-20241022", "Claude 3.5 Haiku"),
      )
    )

  private fun buildPayload(request: AIRequest, stream: Boolean): JsonObject = buildJsonObject {
    put("model", config.modelId)
    put("max_tokens", request.maxTokens)
    put("temperature", config.temperature.toDouble())
    put("stream", stream)
    if (request.systemPrompt.isNotBlank()) {
      put("system", request.systemPrompt)
    }
    put(
      "messages",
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
                  put("content", msg.content)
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
                    "content",
                    buildJsonArray {
                      for (t in toolBatch) {
                        add(
                          buildJsonObject {
                            put("type", "tool_result")
                            put("tool_use_id", t.toolCallId.orEmpty())
                            put("content", t.content)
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
                  put("role", "assistant")
                  put(
                    "content",
                    buildJsonArray {
                      if (msg.content.isNotBlank()) {
                        add(
                          buildJsonObject {
                            put("type", "text")
                            put("text", msg.content)
                          }
                        )
                      }
                      for (tc in msg.toolCalls) {
                        val parsedInput =
                          runCatching { json.parseToJsonElement(tc.argumentsJson).jsonObject }
                            .getOrDefault(buildJsonObject {})
                        add(
                          buildJsonObject {
                            put("type", "tool_use")
                            put("id", tc.callId)
                            put("name", tc.toolName)
                            put("input", parsedInput)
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
    if (config.toolCallingEnabled && request.tools.isNotEmpty()) {
      put(
        "tools",
        buildJsonArray {
          for (tool in request.tools) {
            add(
              buildJsonObject {
                put("name", tool.name)
                put("description", tool.description)
                put("input_schema", tool.parametersSchema)
              }
            )
          }
        },
      )
    }
  }

  private fun parseMessagesResponse(bodyText: String): AIResponse {
    val root = json.parseToJsonElement(bodyText).jsonObject
    val contentBlocks = root["content"]?.jsonArray.orEmpty()
    val textAcc = StringBuilder()
    val toolCalls = mutableListOf<AIToolCallRequest>()
    for (el in contentBlocks) {
      val block = el.jsonObject
      when (block["type"]?.jsonPrimitive?.contentOrNull) {
        "text" -> textAcc.append(block["text"]?.jsonPrimitive?.contentOrNull.orEmpty())
        "tool_use" -> {
          val id = block["id"]?.jsonPrimitive?.contentOrNull ?: UUID.randomUUID().toString()
          val name = block["name"]?.jsonPrimitive?.contentOrNull ?: continue
          val input = block["input"]?.toString() ?: "{}"
          toolCalls.add(AIToolCallRequest(id, name, input))
        }
      }
    }
    return AIResponse(
      text = textAcc.toString(),
      toolCalls = toolCalls,
      finishReason = root["stop_reason"]?.jsonPrimitive?.contentOrNull,
    )
  }
}
