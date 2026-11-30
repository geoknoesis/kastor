// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.llm

import java.util.Objects

/**
 * Reply returned by an [ExplanationLlmClient] implementation for a single completion request.
 *
 * @param text raw completion text (expected to be JSON matching the explanation schema).
 * @param inputTokens prompt/input tokens reported by the provider, or `null` when unavailable.
 * @param outputTokens completion/output tokens reported by the provider, or `null` when unavailable.
 * @param totalTokens total tokens reported by the provider, or `null` (derived from [inputTokens] + [outputTokens] when omitted).
 * @param finishReason provider stop/finish reason (e.g. `stop`, `length`, `max_tokens`), or `null` when unavailable.
 */
public class ExplanationLlmReply @JvmOverloads public constructor(
    public val text: String?,
    public val inputTokens: Int? = null,
    public val outputTokens: Int? = null,
    public val totalTokens: Int? = null,
    public val finishReason: String? = null,
) {
    /** True when the provider stopped generating because the output-token limit was reached. */
    public val truncatedAtLimit: Boolean
        get() = finishReason?.trim()?.lowercase() in LENGTH_FINISH_REASONS

    /** Effective total tokens for budget enforcement when the provider reports any token counters. */
    internal fun effectiveTotalTokens(): Int? =
        totalTokens ?: when {
            inputTokens != null && outputTokens != null -> inputTokens + outputTokens
            outputTokens != null -> outputTokens
            inputTokens != null -> inputTokens
            else -> null
        }

    public fun copy(
        text: String? = this.text,
        inputTokens: Int? = this.inputTokens,
        outputTokens: Int? = this.outputTokens,
        totalTokens: Int? = this.totalTokens,
        finishReason: String? = this.finishReason,
    ): ExplanationLlmReply =
        ExplanationLlmReply(
            text = text,
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            totalTokens = totalTokens,
            finishReason = finishReason,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ExplanationLlmReply) return false
        return text == other.text &&
            inputTokens == other.inputTokens &&
            outputTokens == other.outputTokens &&
            totalTokens == other.totalTokens &&
            finishReason == other.finishReason
    }

    override fun hashCode(): Int = Objects.hash(text, inputTokens, outputTokens, totalTokens, finishReason)

    override fun toString(): String =
        "ExplanationLlmReply(text=$text, inputTokens=$inputTokens, outputTokens=$outputTokens, " +
            "totalTokens=$totalTokens, finishReason=$finishReason)"

    private companion object {
        val LENGTH_FINISH_REASONS =
            setOf("length", "max_tokens", "max_output_tokens", "model_length", "max_tokens_exceeded")
    }
}

/**
 * Public SPI for plugging custom enterprise LLM clients (Azure OpenAI, AWS Bedrock, Google Vertex AI,
 * internal gateways, or test doubles) into [DefaultQualityExplanationEnricher].
 */
public interface ExplanationLlmClient : AutoCloseable {
    /** Display provider kind recorded on each [com.geoknoesis.kastor.ontoquality.explanation.FindingExplanation]. */
    public val providerKind: String get() = "custom"

    /** Display model identifier recorded on each [com.geoknoesis.kastor.ontoquality.explanation.FindingExplanation]. */
    public val modelId: String get() = "custom"

    /** Sends one system + user prompt and returns the completion text with optional token usage metadata. */
    public suspend fun complete(systemPrompt: String, userMessage: String): ExplanationLlmReply

    override fun close(): Unit = Unit
}
