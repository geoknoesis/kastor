// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.llm

import ai.koog.prompt.dsl.Prompt
import ai.koog.prompt.executor.clients.ConnectionTimeoutConfig
import ai.koog.prompt.executor.clients.LLMClient
import ai.koog.prompt.executor.clients.LLMClientAPI
import ai.koog.prompt.executor.clients.anthropic.AnthropicClientSettings
import ai.koog.prompt.executor.clients.anthropic.AnthropicLLMClient
import ai.koog.prompt.executor.clients.openai.OpenAIClientSettings
import ai.koog.prompt.executor.clients.openai.OpenAILLMClient
import ai.koog.prompt.executor.ollama.client.OllamaClient
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import ai.koog.prompt.params.LLMParams
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Minimal internal seam over the LLM transport: one system + user message in, the first reply's text & metadata out.
 * Keeps batching, retries, parsing and failure isolation testable without a live provider.
 */
internal interface ExplanationLlmSession : AutoCloseable {
    /** Optional provider kind reported by a custom SPI client; `null` or blank falls back to config. */
    val providerKind: String? get() = null

    /** Optional model identifier reported by a custom SPI client; `null` or blank falls back to config. */
    val modelId: String? get() = null

    suspend fun complete(systemPrompt: String, userMessage: String): String?

    /** [complete] with what the provider says about the reply; the default knows the text only. */
    suspend fun completeReply(systemPrompt: String, userMessage: String): LlmReply = LlmReply(complete(systemPrompt, userMessage))
}

/**
 * Internal reply DTO preserving existing test construction order while also carrying input/total token counts.
 */
internal data class LlmReply(
    val text: String?,
    val finishReason: String? = null,
    val outputTokens: Int? = null,
    val inputTokens: Int? = null,
    val totalTokens: Int? = null,
) {
    val truncatedAtLimit: Boolean get() = finishReason?.trim()?.lowercase() in LENGTH_FINISH_REASONS

    fun toExplanationReply(): ExplanationLlmReply =
        ExplanationLlmReply(
            text = text,
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            totalTokens = totalTokens,
            finishReason = finishReason,
        )

    private companion object {
        val LENGTH_FINISH_REASONS =
            setOf("length", "max_tokens", "max_output_tokens", "model_length", "max_tokens_exceeded")
    }
}

/** Bridges a public [ExplanationLlmClient] into [ExplanationLlmSession]. */
internal class ClientSessionAdapter(
    private val client: ExplanationLlmClient,
    private val closeClientOnSessionClose: Boolean,
) : ExplanationLlmSession {
    override val providerKind: String get() = client.providerKind
    override val modelId: String get() = client.modelId

    override suspend fun complete(systemPrompt: String, userMessage: String): String? =
        completeReply(systemPrompt, userMessage).text

    override suspend fun completeReply(systemPrompt: String, userMessage: String): LlmReply {
        val reply = client.complete(systemPrompt, userMessage)
        return LlmReply(
            text = reply.text,
            finishReason = reply.finishReason,
            outputTokens = reply.outputTokens,
            inputTokens = reply.inputTokens,
            totalTokens = reply.totalTokens,
        )
    }

    override fun close() {
        if (closeClientOnSessionClose) client.close()
    }
}

internal const val EXPLANATION_SCHEMA_NAME = "onto_quality_explanations_v1"

/** Strict JSON Schema for [LlmExplanationPayload] compatible with Koog 0.8.0 `LLMParams.Schema.JSON`. */
internal val EXPLANATION_JSON_SCHEMA: JsonObject =
    buildJsonObject {
        put("type", "object")
        put("additionalProperties", false)
        put(
            "properties",
            buildJsonObject {
                put(
                    "schemaVersion",
                    buildJsonObject {
                        put("type", "integer")
                    },
                )
                put(
                    "items",
                    buildJsonObject {
                        put("type", "array")
                        put(
                            "items",
                            buildJsonObject {
                                put("type", "object")
                                put("additionalProperties", false)
                                put(
                                    "properties",
                                    buildJsonObject {
                                        put("findingRef", buildJsonObject { put("type", "string") })
                                        put("summary", buildJsonObject { put("type", "string") })
                                        put(
                                            "whyItMatters",
                                            buildJsonObject {
                                                put("type", JsonArray(listOf(JsonPrimitive("string"), JsonPrimitive("null"))))
                                            },
                                        )
                                        put(
                                            "suggestedActions",
                                            buildJsonObject {
                                                put("type", "array")
                                                put("items", buildJsonObject { put("type", "string") })
                                            },
                                        )
                                        put(
                                            "confidenceNote",
                                            buildJsonObject {
                                                put("type", JsonArray(listOf(JsonPrimitive("string"), JsonPrimitive("null"))))
                                            },
                                        )
                                    },
                                )
                                put(
                                    "required",
                                    buildJsonArray {
                                        add(JsonPrimitive("findingRef"))
                                        add(JsonPrimitive("summary"))
                                        add(JsonPrimitive("whyItMatters"))
                                        add(JsonPrimitive("suggestedActions"))
                                        add(JsonPrimitive("confidenceNote"))
                                    },
                                )
                            },
                        )
                    },
                )
            },
        )
        put(
            "required",
            buildJsonArray {
                add(JsonPrimitive("schemaVersion"))
                add(JsonPrimitive("items"))
            },
        )
    }

/** Selects Koog 0.8.0 `LLMParams.Schema.JSON` matching [model]'s declared capabilities, or `null` if unsupported. */
internal fun explanationJsonSchemaFor(model: LLModel?): LLMParams.Schema.JSON? {
    if (model == null) return null
    return when {
        model.supports(LLMCapability.Schema.JSON.Standard) ->
            LLMParams.Schema.JSON.Standard(EXPLANATION_SCHEMA_NAME, EXPLANATION_JSON_SCHEMA)
        model.supports(LLMCapability.Schema.JSON.Basic) ->
            LLMParams.Schema.JSON.Basic(EXPLANATION_SCHEMA_NAME, EXPLANATION_JSON_SCHEMA)
        else -> null
    }
}

/** The request for one batch; bounded to [maxOutputTokens] and using structured JSON output when supported by [model]. */
internal fun explanationPrompt(
    systemPrompt: String,
    userMessage: String,
    maxOutputTokens: Int,
    model: LLModel? = null,
): Prompt =
    Prompt
        .builder("onto-quality-explain")
        .system(systemPrompt)
        .user(userMessage)
        .build()
        .withParams(
            LLMParams(
                maxTokens = maxOutputTokens,
                schema = explanationJsonSchemaFor(model),
            ),
        )

/** The text of a Koog response with its finish reason and token counts, where the provider gave them. */
internal fun replyOf(response: Message.Response?): LlmReply =
    LlmReply(
        text = response?.content,
        finishReason = (response as? Message.Assistant)?.finishReason,
        outputTokens = response?.metaInfo?.outputTokensCount,
        inputTokens = response?.metaInfo?.inputTokensCount,
        totalTokens = response?.metaInfo?.totalTokensCount,
    )

/** Koog-backed session (OpenAI, Anthropic or Ollama per [LlmExplanationConfig.provider]) with Ktor [HttpTimeout]. */
internal class KoogExplanationLlmSession(config: LlmExplanationConfig) : ExplanationLlmSession {
    private val model = config.resolvedModel()
    private val httpClient: HttpClient = createHttpClient(config)
    private val client: LLMClientAPI =
        try {
            createLlmClient(config, baseClient = httpClient)
        } catch (e: Throwable) {
            runCatching { httpClient.close() }.onFailure { e.addSuppressed(it) }
            throw e
        }
    private val maxOutputTokens = config.maxOutputTokens

    override suspend fun complete(systemPrompt: String, userMessage: String): String? =
        completeReply(systemPrompt, userMessage).text

    override suspend fun completeReply(systemPrompt: String, userMessage: String): LlmReply =
        replyOf(client.execute(explanationPrompt(systemPrompt, userMessage, maxOutputTokens, model), model).firstOrNull())

    override fun close() {
        var first: Throwable? = null
        try {
            client.close()
        } catch (e: Throwable) {
            first = e
        }
        try {
            httpClient.close()
        } catch (e: Throwable) {
            if (first == null) first = e else first.addSuppressed(e)
        }
        if (first != null) throw first
    }

    internal companion object {
        private const val MAX_CONNECT_TIMEOUT_MS = 30_000L

        internal fun timeoutConfig(config: LlmExplanationConfig): ConnectionTimeoutConfig {
            val reqMs = config.requestTimeout.toMillis().coerceAtLeast(1L)
            return ConnectionTimeoutConfig(
                requestTimeoutMillis = reqMs,
                connectTimeoutMillis = minOf(reqMs, MAX_CONNECT_TIMEOUT_MS),
                socketTimeoutMillis = reqMs,
            )
        }

        internal fun createHttpClient(config: LlmExplanationConfig): HttpClient {
            val timeouts = timeoutConfig(config)
            return HttpClient {
                followRedirects = false
                install(HttpTimeout) {
                    requestTimeoutMillis = timeouts.requestTimeoutMillis
                    connectTimeoutMillis = timeouts.connectTimeoutMillis
                    socketTimeoutMillis = timeouts.socketTimeoutMillis
                }
            }
        }

        internal fun openAiSettings(config: LlmExplanationConfig): OpenAIClientSettings {
            val timeouts = timeoutConfig(config)
            val base = config.baseUrl?.trim()?.takeIf { it.isNotEmpty() }
            return if (base != null) {
                OpenAIClientSettings(baseUrl = base, timeoutConfig = timeouts)
            } else {
                OpenAIClientSettings(timeoutConfig = timeouts)
            }
        }

        internal fun anthropicSettings(config: LlmExplanationConfig): AnthropicClientSettings {
            val timeouts = timeoutConfig(config)
            val base = config.baseUrl?.trim()?.takeIf { it.isNotEmpty() }
            return if (base != null) {
                AnthropicClientSettings(baseUrl = base, timeoutConfig = timeouts)
            } else {
                AnthropicClientSettings(timeoutConfig = timeouts)
            }
        }

        internal fun createLlmClient(
            config: LlmExplanationConfig,
            env: (String) -> String? = System::getenv,
            baseClient: HttpClient = createHttpClient(config),
        ): LLMClient =
            when (config.provider) {
                LlmProvider.OPENAI -> {
                    val key = resolveApiKey(config, env)
                    OpenAILLMClient(key, openAiSettings(config), baseClient)
                }
                LlmProvider.ANTHROPIC -> {
                    val key = resolveApiKey(config, env)
                    AnthropicLLMClient(key, anthropicSettings(config), baseClient)
                }
                LlmProvider.OLLAMA -> {
                    val base = config.baseUrl?.trim()?.takeIf { it.isNotEmpty() } ?: "http://localhost:11434"
                    OllamaClient(base, baseClient, timeoutConfig(config))
                }
            }
    }
}

/**
 * The API key of [config]'s provider, trimmed: [LlmExplanationConfig.apiKey], else the provider's environment variable
 * (read through [env]). A blank value (an exported but empty variable) is a missing key, not a key to send.
 */
internal fun resolveApiKey(config: LlmExplanationConfig, env: (String) -> String? = System::getenv): String {
    val variable = config.provider.apiKeyVariable ?: error("${config.provider.name.lowercase()} needs no API key")
    val name = if (config.provider == LlmProvider.OPENAI) "OpenAI" else "Anthropic"
    return config.apiKey?.trim()?.takeIf { it.isNotEmpty() }
        ?: env(variable)?.trim()?.takeIf { it.isNotEmpty() }
        ?: error("$name API key missing: set $variable (it is unset or blank) or pass apiKey")
}
