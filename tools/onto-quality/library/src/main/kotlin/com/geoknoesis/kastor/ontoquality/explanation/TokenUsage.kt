// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.explanation

import java.util.Objects

/**
 * Aggregated LLM token usage reported across explanation requests.
 *
 * Null fields indicate that the provider or custom client did not report that counter.
 */
public class TokenUsage @JvmOverloads public constructor(
    public val inputTokens: Int? = null,
    public val outputTokens: Int? = null,
    public val totalTokens: Int? = null,
    public val requestCount: Int = 0,
) {
    init {
        require(inputTokens == null || inputTokens >= 0) { "inputTokens must be non-negative" }
        require(outputTokens == null || outputTokens >= 0) { "outputTokens must be non-negative" }
        require(totalTokens == null || totalTokens >= 0) { "totalTokens must be non-negative" }
        require(requestCount >= 0) { "requestCount must be non-negative" }
    }

    public fun copy(
        inputTokens: Int? = this.inputTokens,
        outputTokens: Int? = this.outputTokens,
        totalTokens: Int? = this.totalTokens,
        requestCount: Int = this.requestCount,
    ): TokenUsage =
        TokenUsage(
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            totalTokens = totalTokens,
            requestCount = requestCount,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TokenUsage) return false
        return inputTokens == other.inputTokens &&
            outputTokens == other.outputTokens &&
            totalTokens == other.totalTokens &&
            requestCount == other.requestCount
    }

    override fun hashCode(): Int = Objects.hash(inputTokens, outputTokens, totalTokens, requestCount)

    override fun toString(): String =
        "TokenUsage(inputTokens=$inputTokens, outputTokens=$outputTokens, totalTokens=$totalTokens, requestCount=$requestCount)"
}
