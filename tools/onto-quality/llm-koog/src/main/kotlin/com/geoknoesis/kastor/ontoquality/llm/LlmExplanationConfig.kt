// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.llm

import ai.koog.prompt.executor.clients.anthropic.AnthropicModels
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.ollama.client.OllamaModels
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import com.geoknoesis.kastor.ontoquality.SecretRedaction
import java.net.URI
import java.net.URISyntaxException
import java.time.Duration
import java.util.Objects

/** [text] with the user name and password of every URL replaced by `***` (the part between `://` and `@`). */
internal fun redactUrlCredentials(text: String): String = SecretRedaction.redactUrlCredentials(text)

/** The credentials of [url] (`user:password`, and the password alone), or nothing when it has none. */
internal fun urlCredentials(url: String?): List<String> = SecretRedaction.urlCredentials(url)

/**
 * Backing LLM vendor (Koog client selection).
 *
 * | Provider | [LlmExplanationConfig.maxOutputTokens] | Truncated reply |
 * | --- | --- | --- |
 * | [OPENAI] | sent as the maximum of completion tokens of the request | recognised (finish reason `length`) |
 * | [ANTHROPIC] | sent as `max_tokens` | recognised (stop reason `max_tokens`) |
 * | [OLLAMA] | **not sent**: the Koog 0.8.0 Ollama client only passes `temperature` and `num_ctx` | not reported by the client |
 *
 * Whatever the provider, a reply is also bounded by the request timeout and by the reply caps of
 * [DefaultQualityExplanationEnricher] (500,000 characters per reply, 2,000 per text field).
 */
public enum class LlmProvider {
    OPENAI,
    ANTHROPIC,
    OLLAMA,
    ;

    /** Whether requests to this provider carry [LlmExplanationConfig.maxOutputTokens] (see the table above). */
    public val honoursMaxOutputTokens: Boolean get() = this != OLLAMA

    /** Environment variable holding the API key of this provider; null when it needs none (Ollama). */
    public val apiKeyVariable: String?
        get() =
            when (this) {
                OPENAI -> LlmExplanationConfig.OPENAI_API_KEY
                ANTHROPIC -> LlmExplanationConfig.ANTHROPIC_API_KEY
                OLLAMA -> null
            }
}

/**
 * Named model presets bundled with Koog catalogs. Used when [LlmExplanationConfig.modelId] is null.
 * [AUTO] picks a small, cost-effective default per [LlmProvider].
 */
public enum class ExplanationModelPreset {
    AUTO,
    OPENAI_GPT4O_MINI,
    OPENAI_GPT4O,
    ANTHROPIC_SONNET_4_5,
    ANTHROPIC_HAIKU_4_5,
    OLLAMA_LLAMA_3_2,
}

/**
 * Configuration for the default LLM explanation enricher (Koog-backed or custom [ExplanationLlmClient]).
 *
 * Security: [baseUrl] must not carry embedded credentials (`userInfo`), and non-loopback endpoints require `https`
 * (including for Ollama) unless [allowInsecureBaseUrl] is explicitly enabled. [toString] redacts [apiKey] and any
 * URL credentials so configs can be logged safely.
 *
 * Token budget: when [maxTotalTokens] is set, total provider-reported tokens across all batches and repair attempts
 * are tracked; once reached, remaining batches are skipped and recorded in `ExplainedQualityReport.failures`.
 */
public class LlmExplanationConfig @JvmOverloads public constructor(
    public val provider: LlmProvider,
    public val apiKey: String? = null,
    public val baseUrl: String? = null,
    /**
     * Raw provider model id (e.g. `gpt-4o`, `claude-sonnet-4-5-20250929`).
     * When set, overrides [modelPreset].
     */
    public val modelId: String? = null,
    public val modelPreset: ExplanationModelPreset = ExplanationModelPreset.AUTO,
    /** Upper bound for a single LLM request (including the JSON repair request). */
    public val requestTimeout: Duration = Duration.ofSeconds(60),
    /** Additional attempts after a transient failure — timeout, HTTP 408 / 429 / 5xx, connection error (0 disables retries). */
    public val maxRetries: Int = 2,
    /** Base delay before the first retry; doubled for each further retry, then jittered to between half and all of it. */
    public val retryBackoff: Duration = Duration.ofSeconds(1),
    /** Upper bound for a whole enrichment run (all batches, retries and waits); later batches are recorded as failures. */
    public val maxTotalDuration: Duration = Duration.ofMinutes(10),
    /**
     * Consecutive identical batch failures — non-retryable (e.g. HTTP 401, `insufficient_quota`) or retryable with retries
     * exhausted (e.g. HTTP 503 throughout) — after which the remaining batches are not sent.
     */
    public val circuitBreakerThreshold: Int = 3,
    /**
     * Most tokens the model may generate for one request (sent as the provider's "max tokens" parameter).
     */
    public val maxOutputTokens: Int = DEFAULT_MAX_OUTPUT_TOKENS,
    /**
     * Optional cumulative token budget across all requests of a single enrichment run.
     * Once reached, remaining batches are skipped and recorded as failures.
     */
    public val maxTotalTokens: Int? = null,
    /**
     * Allows plaintext `http://` for non-loopback [baseUrl] endpoints (e.g. internal cluster Ollama).
     * Disabled by default to prevent accidental credential or ontology leakage over plaintext networks.
     */
    public val allowInsecureBaseUrl: Boolean = false,
) {
    init {
        if (baseUrl != null) validateBaseUrl(baseUrl, provider, allowInsecureBaseUrl)
        require(!requestTimeout.isNegative && !requestTimeout.isZero) { "requestTimeout must be positive" }
        require(maxRetries in 0..10) { "maxRetries must be between 0 and 10" }
        require(!retryBackoff.isNegative) { "retryBackoff must not be negative" }
        require(!maxTotalDuration.isNegative && !maxTotalDuration.isZero) { "maxTotalDuration must be positive" }
        require(circuitBreakerThreshold >= 1) { "circuitBreakerThreshold must be at least 1" }
        require(maxOutputTokens in 1..MAX_OUTPUT_TOKENS_LIMIT) { "maxOutputTokens must be between 1 and $MAX_OUTPUT_TOKENS_LIMIT" }
        require(maxTotalTokens == null || maxTotalTokens >= 1) { "maxTotalTokens must be at least 1" }
    }

    /** Returns a copy of this configuration with the specified overrides. */
    public fun copy(
        provider: LlmProvider = this.provider,
        apiKey: String? = this.apiKey,
        baseUrl: String? = this.baseUrl,
        modelId: String? = this.modelId,
        modelPreset: ExplanationModelPreset = this.modelPreset,
        requestTimeout: Duration = this.requestTimeout,
        maxRetries: Int = this.maxRetries,
        retryBackoff: Duration = this.retryBackoff,
        maxTotalDuration: Duration = this.maxTotalDuration,
        circuitBreakerThreshold: Int = this.circuitBreakerThreshold,
        maxOutputTokens: Int = this.maxOutputTokens,
        maxTotalTokens: Int? = this.maxTotalTokens,
        allowInsecureBaseUrl: Boolean = this.allowInsecureBaseUrl,
    ): LlmExplanationConfig =
        LlmExplanationConfig(
            provider = provider,
            apiKey = apiKey,
            baseUrl = baseUrl,
            modelId = modelId,
            modelPreset = modelPreset,
            requestTimeout = requestTimeout,
            maxRetries = maxRetries,
            retryBackoff = retryBackoff,
            maxTotalDuration = maxTotalDuration,
            circuitBreakerThreshold = circuitBreakerThreshold,
            maxOutputTokens = maxOutputTokens,
            maxTotalTokens = maxTotalTokens,
            allowInsecureBaseUrl = allowInsecureBaseUrl,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LlmExplanationConfig) return false
        return provider == other.provider &&
            apiKey == other.apiKey &&
            baseUrl == other.baseUrl &&
            modelId == other.modelId &&
            modelPreset == other.modelPreset &&
            requestTimeout == other.requestTimeout &&
            maxRetries == other.maxRetries &&
            retryBackoff == other.retryBackoff &&
            maxTotalDuration == other.maxTotalDuration &&
            circuitBreakerThreshold == other.circuitBreakerThreshold &&
            maxOutputTokens == other.maxOutputTokens &&
            maxTotalTokens == other.maxTotalTokens &&
            allowInsecureBaseUrl == other.allowInsecureBaseUrl
    }

    override fun hashCode(): Int =
        Objects.hash(
            provider,
            apiKey,
            baseUrl,
            modelId,
            modelPreset,
            requestTimeout,
            maxRetries,
            retryBackoff,
            maxTotalDuration,
            circuitBreakerThreshold,
            maxOutputTokens,
            maxTotalTokens,
            allowInsecureBaseUrl,
        )

    override fun toString(): String =
        "LlmExplanationConfig(provider=$provider, apiKey=${if (apiKey == null) "null" else "***"}, baseUrl=${baseUrl?.let(::redactUrlCredentials)}, " +
            "modelId=$modelId, modelPreset=$modelPreset, requestTimeout=$requestTimeout, maxRetries=$maxRetries, " +
            "retryBackoff=$retryBackoff, maxTotalDuration=$maxTotalDuration, circuitBreakerThreshold=$circuitBreakerThreshold, " +
            "maxOutputTokens=$maxOutputTokens, maxTotalTokens=$maxTotalTokens, allowInsecureBaseUrl=$allowInsecureBaseUrl)"

    /**
     * One line saying that [maxOutputTokens] cannot be enforced for [provider], or null when the provider honours
     * it. Callers print it once (the `onto-qa` CLI does, on stderr and in its `--explain-dry-run` output).
     */
    public fun maxOutputTokensNotice(): String? =
        if (provider.honoursMaxOutputTokens) {
            null
        } else {
            "the limit of $maxOutputTokens output tokens is not sent to ${provider.name.lowercase()} (the bundled Koog client passes only " +
                "temperature and num_ctx to Ollama); replies are bounded by the model, the request timeout " +
                "(${requestTimeout.seconds} s) and the reply cap of ${DefaultQualityExplanationEnricher.MAX_REPLY_CHARS} characters"
        }

    /** Java-friendly fluent builder for [LlmExplanationConfig]. */
    public class Builder public constructor(private var provider: LlmProvider) {
        private var apiKey: String? = null
        private var baseUrl: String? = null
        private var modelId: String? = null
        private var modelPreset: ExplanationModelPreset = ExplanationModelPreset.AUTO
        private var requestTimeout: Duration = Duration.ofSeconds(60)
        private var maxRetries: Int = 2
        private var retryBackoff: Duration = Duration.ofSeconds(1)
        private var maxTotalDuration: Duration = Duration.ofMinutes(10)
        private var circuitBreakerThreshold: Int = 3
        private var maxOutputTokens: Int = DEFAULT_MAX_OUTPUT_TOKENS
        private var maxTotalTokens: Int? = null
        private var allowInsecureBaseUrl: Boolean = false

        public fun provider(value: LlmProvider): Builder = apply { provider = value }

        public fun apiKey(value: String?): Builder = apply { apiKey = value }

        public fun baseUrl(value: String?): Builder = apply { baseUrl = value }

        public fun modelId(value: String?): Builder = apply { modelId = value }

        public fun modelPreset(value: ExplanationModelPreset): Builder = apply { modelPreset = value }

        public fun requestTimeout(value: Duration): Builder = apply { requestTimeout = value }

        public fun maxRetries(value: Int): Builder = apply { maxRetries = value }

        public fun retryBackoff(value: Duration): Builder = apply { retryBackoff = value }

        public fun maxTotalDuration(value: Duration): Builder = apply { maxTotalDuration = value }

        public fun circuitBreakerThreshold(value: Int): Builder = apply { circuitBreakerThreshold = value }

        public fun maxOutputTokens(value: Int): Builder = apply { maxOutputTokens = value }

        public fun maxTotalTokens(value: Int?): Builder = apply { maxTotalTokens = value }

        public fun allowInsecureBaseUrl(value: Boolean): Builder = apply { allowInsecureBaseUrl = value }

        public fun build(): LlmExplanationConfig =
            LlmExplanationConfig(
                provider = provider,
                apiKey = apiKey,
                baseUrl = baseUrl,
                modelId = modelId,
                modelPreset = modelPreset,
                requestTimeout = requestTimeout,
                maxRetries = maxRetries,
                retryBackoff = retryBackoff,
                maxTotalDuration = maxTotalDuration,
                circuitBreakerThreshold = circuitBreakerThreshold,
                maxOutputTokens = maxOutputTokens,
                maxTotalTokens = maxTotalTokens,
                allowInsecureBaseUrl = allowInsecureBaseUrl,
            )
    }

    public companion object {
        public const val OPENAI_API_KEY: String = "OPENAI_API_KEY"
        public const val ANTHROPIC_API_KEY: String = "ANTHROPIC_API_KEY"

        /** Default of [maxOutputTokens]. */
        public const val DEFAULT_MAX_OUTPUT_TOKENS: Int = 8192

        /** Upper bound of [maxOutputTokens]. */
        public const val MAX_OUTPUT_TOKENS_LIMIT: Int = 1_000_000

        /** Creates a fluent [Builder] targeting [provider]. */
        @JvmStatic
        public fun builder(provider: LlmProvider): Builder = Builder(provider)
    }

    internal fun resolvedModel(): LLModel {
        val explicit = modelId?.trim()?.takeIf { it.isNotEmpty() }
        if (explicit != null) {
            return when (provider) {
                LlmProvider.OPENAI -> normalizeOpenAiExplicit(explicit)
                LlmProvider.ANTHROPIC -> normalizeAnthropicExplicit(explicit)
                LlmProvider.OLLAMA -> normalizeOllamaExplicit(explicit)
            }
        }
        return when (provider) {
            LlmProvider.OPENAI ->
                when (modelPreset) {
                    ExplanationModelPreset.OPENAI_GPT4O -> OpenAIModels.Chat.GPT4o
                    ExplanationModelPreset.OPENAI_GPT4O_MINI -> OpenAIModels.Chat.GPT4oMini
                    else -> OpenAIModels.Chat.GPT4oMini
                }
            LlmProvider.ANTHROPIC ->
                when (modelPreset) {
                    ExplanationModelPreset.ANTHROPIC_SONNET_4_5 -> AnthropicModels.Sonnet_4_5
                    ExplanationModelPreset.ANTHROPIC_HAIKU_4_5 -> AnthropicModels.Haiku_4_5
                    else -> AnthropicModels.Haiku_4_5
                }
            LlmProvider.OLLAMA ->
                when (modelPreset) {
                    ExplanationModelPreset.OLLAMA_LLAMA_3_2 -> OllamaModels.Meta.LLAMA_3_2
                    else -> OllamaModels.Meta.LLAMA_3_2
                }
        }
    }

    private fun normalizeOpenAiExplicit(mid: String): LLModel =
        when (mid.lowercase()) {
            "gpt-4o-mini",
            "gpt4o-mini",
            -> OpenAIModels.Chat.GPT4oMini
            "gpt-4o",
            "gpt4o",
            -> OpenAIModels.Chat.GPT4o
            else ->
                OpenAIModels.Chat.GPT4oMini.copy(
                    id = mid,
                    capabilities = OpenAIModels.Chat.GPT4oMini.capabilities?.filterNot { it is LLMCapability.Schema },
                )
        }

    private fun normalizeAnthropicExplicit(mid: String): LLModel =
        when (mid.lowercase()) {
            "sonnet",
            "claude-sonnet-4-5",
            -> AnthropicModels.Sonnet_4_5
            "haiku",
            "claude-haiku-4-5",
            -> AnthropicModels.Haiku_4_5
            else ->
                AnthropicModels.Sonnet_4_5.copy(
                    id = mid,
                    capabilities = AnthropicModels.Sonnet_4_5.capabilities?.filterNot { it is LLMCapability.Schema },
                )
        }

    private fun normalizeOllamaExplicit(mid: String): LLModel =
        when (mid.lowercase()) {
            "llama3.2",
            "llama-3.2",
            -> OllamaModels.Meta.LLAMA_3_2
            else -> LLModel(LLMProvider.Ollama, mid)
        }

    /** Stable string for cache keys and tracing. */
    internal fun modelKey(): String =
        modelId?.trim()?.takeIf { it.isNotEmpty() }
            ?: "${provider.name}:${modelPreset.name}"
}

private val REGISTRY_HOST = Regex("[A-Za-z0-9_-]+(\\.[A-Za-z0-9_-]+)*\\.?")

private fun registryBasedHost(authority: String): String? {
    val hostAndPort = authority.substringAfterLast('@')
    val port = hostAndPort.substringAfterLast(':', "")
    val host = if (port.isNotEmpty() && port.all { it in '0'..'9' }) hostAndPort.substringBeforeLast(':') else hostAndPort
    return host.takeIf { REGISTRY_HOST.matches(it) }
}

private fun isIpv4Loopback(host: String): Boolean {
    val parts = host.split('.')
    if (parts.size != 4) return false
    val octets = parts.map { it.toIntOrNull() ?: return false }
    return octets[0] == 127 && octets.all { it in 0..255 }
}

private fun isLoopbackHost(host: String): Boolean =
    host.equals("localhost", ignoreCase = true) ||
        host == "::1" ||
        host == "[::1]" ||
        isIpv4Loopback(host)

/**
 * Validates [baseUrl] without echoing it (it may carry credentials):
 * - requires `http` or `https` with a host
 * - rejects embedded credentials (`userInfo != null` or `@` in authority)
 * - requires `https` for non-loopback hosts across ALL providers unless [allowInsecureBaseUrl] is explicitly true.
 */
private fun validateBaseUrl(baseUrl: String, provider: LlmProvider, allowInsecureBaseUrl: Boolean) {
    val trimmed = baseUrl.trim()
    require(trimmed.isNotEmpty()) { "baseUrl must not be blank" }
    val uri = try { URI(trimmed) } catch (_: URISyntaxException) { null }
    val scheme = uri?.scheme?.lowercase()
    val hasUserInfo = uri?.rawUserInfo != null || uri?.rawAuthority?.contains('@') == true
    require(!hasUserInfo) {
        "baseUrl must not contain embedded credentials (userInfo); configure credentials via apiKey or headers instead"
    }
    val host = uri?.host?.takeIf { it.isNotEmpty() } ?: uri?.rawAuthority?.let(::registryBasedHost)
    require(uri != null && scheme in setOf("http", "https") && !host.isNullOrEmpty()) {
        "baseUrl must be an http or https URL with a host"
    }
    if (scheme == "http" && !isLoopbackHost(host)) {
        require(allowInsecureBaseUrl) {
            "baseUrl for ${provider.name.lowercase()} must use https (or http only for loopback hosts such as localhost or 127.0.0.1; set allowInsecureBaseUrl=true to override)"
        }
    }
}
