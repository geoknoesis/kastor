// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.llm

import ai.koog.prompt.executor.ollama.client.OllamaClient
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Verifies [LlmExplanationConfig.baseUrl] validation and wiring across OpenAI, Anthropic and Ollama clients. */
class LlmBaseUrlConfigTest {
    @Test
    fun `baseUrl validation enforces scheme, host and https-or-loopback for API-key providers`() {
        for (provider in LlmProvider.entries) {
            for (bad in listOf("", "   ", "ftp://example.com", "localhost:8080", "http://", "https://", "not a url")) {
                val e = assertFailsWith<IllegalArgumentException>("$provider '$bad'") {
                    LlmExplanationConfig(provider = provider, baseUrl = bad)
                }
                assertFalse(e.message.orEmpty().contains("secret"), e.message)
            }
        }
        // Plaintext HTTP to non-loopback hosts is rejected by default for ALL providers (including Ollama).
        for (provider in LlmProvider.entries) {
            val err =
                assertFailsWith<IllegalArgumentException> {
                    LlmExplanationConfig(provider = provider, apiKey = "sk-test", baseUrl = "http://proxy.internal:8080")
                }
            assertTrue(err.message!!.contains("https"), err.message)

            // Embedded credentials (userInfo) in baseUrl are rejected for ALL providers.
            val credErr =
                assertFailsWith<IllegalArgumentException> {
                    LlmExplanationConfig(provider = provider, baseUrl = "https://user:pass@proxy.example.com")
                }
            assertTrue(credErr.message!!.contains("userInfo"), credErr.message)

            // HTTPS and loopback HTTP are accepted.
            for (allowed in listOf("https://gateway.example.com", "http://localhost:8080", "http://127.0.0.1:8080", "http://[::1]:8080")) {
                val cfg = LlmExplanationConfig(provider = provider, apiKey = "sk-test", baseUrl = allowed)
                assertEquals(allowed, cfg.baseUrl)
            }
        }
        // Non-loopback HTTP is allowed only when allowInsecureBaseUrl=true is explicitly set.
        for (allowed in listOf("http://ollama_server:11434", "http://ollama.internal:11434")) {
            val cfg = LlmExplanationConfig(provider = LlmProvider.OLLAMA, baseUrl = allowed, allowInsecureBaseUrl = true)
            assertEquals(allowed, cfg.baseUrl)
        }
    }

    @Test
    fun `OpenAI, Anthropic and Ollama clients receive the configured baseUrl and requestTimeout`() {
        val openAiCfg = LlmExplanationConfig(
            provider = LlmProvider.OPENAI,
            apiKey = "sk-test",
            baseUrl = "https://proxy.example.com",
            requestTimeout = Duration.ofSeconds(17),
        )
        assertEquals("https://proxy.example.com", KoogExplanationLlmSession.openAiSettings(openAiCfg).baseUrl)
        assertEquals(17_000L, KoogExplanationLlmSession.openAiSettings(openAiCfg).timeoutConfig.requestTimeoutMillis)
        KoogExplanationLlmSession.createLlmClient(openAiCfg).close()

        val anthropicCfg = LlmExplanationConfig(
            provider = LlmProvider.ANTHROPIC,
            apiKey = "ak-test",
            baseUrl = "https://claude-proxy.example.com",
            requestTimeout = Duration.ofSeconds(23),
        )
        assertEquals("https://claude-proxy.example.com", KoogExplanationLlmSession.anthropicSettings(anthropicCfg).baseUrl)
        assertEquals(23_000L, KoogExplanationLlmSession.anthropicSettings(anthropicCfg).timeoutConfig.requestTimeoutMillis)
        KoogExplanationLlmSession.createLlmClient(anthropicCfg).close()

        val ollamaCfg = LlmExplanationConfig(
            provider = LlmProvider.OLLAMA,
            baseUrl = "http://ollama_server:11434",
            allowInsecureBaseUrl = true,
        )
        val ollamaClient = KoogExplanationLlmSession.createLlmClient(ollamaCfg) as OllamaClient
        try {
            assertEquals("http://ollama_server:11434", ollamaClient.baseUrl)
        } finally {
            ollamaClient.close()
        }
    }

    @Test
    fun `OpenAI and Anthropic sessions actually send requests to the configured loopback baseUrl`() =
        runBlocking {
            val hits = AtomicInteger()
            val lastAuth = AtomicReference<String?>()
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/") { exchange ->
                hits.incrementAndGet()
                lastAuth.set(exchange.requestHeaders.getFirst("Authorization") ?: exchange.requestHeaders.getFirst("x-api-key"))
                exchange.requestBody.readAllBytes()
                val body = """{"error":{"message":"local mock rejected"}}""".toByteArray()
                exchange.sendResponseHeaders(401, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            server.start()
            try {
                val base = "http://127.0.0.1:${server.address.port}"
                for (provider in listOf(LlmProvider.OPENAI, LlmProvider.ANTHROPIC)) {
                    val before = hits.get()
                    val cfg =
                        LlmExplanationConfig(
                            provider = provider,
                            apiKey = "sk-local-test-key",
                            baseUrl = base,
                            requestTimeout = Duration.ofSeconds(10),
                            maxRetries = 0,
                        )
                    KoogExplanationLlmSession(cfg).use { session ->
                        assertFailsWith<Exception> {
                            session.completeReply("sys", "user")
                        }
                    }
                    assertTrue(hits.get() > before, "$provider must route requests to custom baseUrl, not public vendor API")
                    assertTrue(lastAuth.get()?.contains("sk-local-test-key") == true, "$provider auth header missing")
                }
            } finally {
                server.stop(0)
            }
        }
}
