// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.llm

import ai.koog.prompt.executor.clients.anthropic.AnthropicModels
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.ollama.client.OllamaModels
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LlmExplanationConfigTest {
    @Test
    fun `resolvedModel covers all providers, presets, explicit aliases, and custom models`() {
        assertEquals(OpenAIModels.Chat.GPT4oMini, LlmExplanationConfig(LlmProvider.OPENAI).resolvedModel())
        assertEquals(OpenAIModels.Chat.GPT4o, LlmExplanationConfig(LlmProvider.OPENAI, modelPreset = ExplanationModelPreset.OPENAI_GPT4O).resolvedModel())
        assertEquals(OpenAIModels.Chat.GPT4oMini, LlmExplanationConfig(LlmProvider.OPENAI, modelPreset = ExplanationModelPreset.OPENAI_GPT4O_MINI).resolvedModel())
        assertEquals(OpenAIModels.Chat.GPT4o, LlmExplanationConfig(LlmProvider.OPENAI, modelId = "gpt4o").resolvedModel())
        assertEquals(OpenAIModels.Chat.GPT4oMini, LlmExplanationConfig(LlmProvider.OPENAI, modelId = "gpt-4o-mini").resolvedModel())
        assertEquals("o3-mini", LlmExplanationConfig(LlmProvider.OPENAI, modelId = "o3-mini").resolvedModel().id)

        assertEquals(AnthropicModels.Haiku_4_5, LlmExplanationConfig(LlmProvider.ANTHROPIC).resolvedModel())
        assertEquals(AnthropicModels.Sonnet_4_5, LlmExplanationConfig(LlmProvider.ANTHROPIC, modelPreset = ExplanationModelPreset.ANTHROPIC_SONNET_4_5).resolvedModel())
        assertEquals(AnthropicModels.Haiku_4_5, LlmExplanationConfig(LlmProvider.ANTHROPIC, modelPreset = ExplanationModelPreset.ANTHROPIC_HAIKU_4_5).resolvedModel())
        assertEquals(AnthropicModels.Sonnet_4_5, LlmExplanationConfig(LlmProvider.ANTHROPIC, modelId = "sonnet").resolvedModel())
        assertEquals(AnthropicModels.Haiku_4_5, LlmExplanationConfig(LlmProvider.ANTHROPIC, modelId = "haiku").resolvedModel())
        assertEquals("claude-custom", LlmExplanationConfig(LlmProvider.ANTHROPIC, modelId = "claude-custom").resolvedModel().id)

        assertEquals(OllamaModels.Meta.LLAMA_3_2, LlmExplanationConfig(LlmProvider.OLLAMA).resolvedModel())
        assertEquals(OllamaModels.Meta.LLAMA_3_2, LlmExplanationConfig(LlmProvider.OLLAMA, modelPreset = ExplanationModelPreset.OLLAMA_LLAMA_3_2).resolvedModel())
        assertEquals(OllamaModels.Meta.LLAMA_3_2, LlmExplanationConfig(LlmProvider.OLLAMA, modelId = "llama3.2").resolvedModel())
        assertEquals("qwen2.5:14b", LlmExplanationConfig(LlmProvider.OLLAMA, modelId = "qwen2.5:14b").resolvedModel().id)
    }

    @Test
    fun `validates all numeric, duration, and loopback bounds`() {
        assertFailsWith<IllegalArgumentException> { LlmExplanationConfig(LlmProvider.OPENAI, requestTimeout = Duration.ZERO) }
        assertFailsWith<IllegalArgumentException> { LlmExplanationConfig(LlmProvider.OPENAI, requestTimeout = Duration.ofSeconds(-1)) }
        assertFailsWith<IllegalArgumentException> { LlmExplanationConfig(LlmProvider.OPENAI, maxRetries = -1) }
        assertFailsWith<IllegalArgumentException> { LlmExplanationConfig(LlmProvider.OPENAI, maxRetries = 11) }
        assertFailsWith<IllegalArgumentException> { LlmExplanationConfig(LlmProvider.OPENAI, retryBackoff = Duration.ofMillis(-1)) }
        assertFailsWith<IllegalArgumentException> { LlmExplanationConfig(LlmProvider.OPENAI, maxTotalDuration = Duration.ZERO) }
        assertFailsWith<IllegalArgumentException> { LlmExplanationConfig(LlmProvider.OPENAI, circuitBreakerThreshold = 0) }
        assertFailsWith<IllegalArgumentException> { LlmExplanationConfig(LlmProvider.OPENAI, maxOutputTokens = 0) }
        assertFailsWith<IllegalArgumentException> { LlmExplanationConfig(LlmProvider.OPENAI, maxOutputTokens = LlmExplanationConfig.MAX_OUTPUT_TOKENS_LIMIT + 1) }
        assertFailsWith<IllegalArgumentException> { LlmExplanationConfig(LlmProvider.OPENAI, maxTotalTokens = 0) }
        assertFailsWith<IllegalArgumentException> { LlmExplanationConfig(LlmProvider.OPENAI, maxTotalTokens = -10) }

        // Valid boundaries.
        val valid = LlmExplanationConfig(
            provider = LlmProvider.OPENAI,
            baseUrl = "http://127.0.0.2:8080",
            retryBackoff = Duration.ZERO,
            maxRetries = 10,
            maxTotalTokens = 5000,
        )
        assertEquals("OPENAI:AUTO", valid.modelKey())
        assertTrue(valid.toString().contains("maxTotalTokens=5000"))
        assertEquals("custom-id", valid.copy(modelId = " custom-id ").modelKey())
    }
}
