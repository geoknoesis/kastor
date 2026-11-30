// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.llm

import io.ktor.client.plugins.ResponseException
import kotlinx.coroutines.TimeoutCancellationException
import java.io.IOException
import java.nio.channels.UnresolvedAddressException
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * How an LLM request failure should be handled.
 *
 * @param retryable true for transient failures (timeouts, HTTP 408 / 429 / 5xx, connection errors); false for client
 *   errors, exhausted quotas (`insufficient_quota`), TLS / certificate failures and unknown errors.
 * @param signature short, stable description used in failure reasons and to detect repeated identical failures.
 * @param retryAfter server-requested delay before retrying, when the provider error carries one.
 */
internal data class LlmFailureKind(
    val retryable: Boolean,
    val signature: String,
    val retryAfter: Duration? = null,
)

/**
 * Classifies LLM transport failures without depending on provider client internals.
 *
 * Inspects Ktor `ResponseException` headers, structured `statusCode` properties, and message headers across the
 * cause chain. Parses RFC 7231 `Retry-After` in both integer/decimal seconds and HTTP-date (`IMF-fixdate` / RFC 1123)
 * formats, as well as `"try again in N s/ms"` phrases.
 */
internal object LlmFailureClassifier {
    private const val MAX_CAUSE_DEPTH = 16
    private const val MAX_RETRY_AFTER_SECONDS = 3600.0
    private val STATUS_IN_MESSAGE = Regex("""(?im)^\s*(?:status(?:\s*code)?|http)\s*[:=]?\s*(\d{3})\b""")
    private val BODY_MARKER = Regex("""(?i)(?:\berror body\b|\bresponse body\b|\bbody\s*:|\bText:)""")
    private val HTTP_STATUS_LINE = Regex("""(?i)\bHTTP/\d(?:\.\d)?\s+(\d{3})\b""")
    private val KTOR_RESPONSE_ERROR = Regex("""(?i)\b(?:server|client|redirect) error\(\S+\s+\S*?:\s+(\d{3})\b""")
    private val INSUFFICIENT_QUOTA = Regex("""(?i)\binsufficient_quota\b""")

    private val TRANSPORT_EXCEPTION_TYPES =
        setOf(
            "java.util.concurrent.TimeoutException",
            "io.ktor.client.plugins.HttpRequestTimeoutException",
            "io.ktor.client.network.sockets.ConnectTimeoutException",
            "io.ktor.client.network.sockets.SocketTimeoutException",
        )

    private val RETRY_AFTER_VALUE = Regex("""(?i)retry-after["']?\s*[:=]\s*["']?([^"'\r\n;]+)["']?""")
    private val NUMERIC_SECONDS = Regex("""^\d+(?:\.\d+)?\b""")
    private val TRY_AGAIN_IN = Regex("""(?i)try again in\s+(\d+(?:\.\d+)?)\s*(ms|s)\b""")
    private val RFC850_DATE_FORMAT =
        DateTimeFormatter.ofPattern("EEEE, dd-MMM-yy HH:mm:ss zzz", Locale.US)

    fun classify(failure: Throwable, nowEpochMillis: Long = System.currentTimeMillis()): LlmFailureKind {
        if (failure is TimeoutCancellationException) return LlmFailureKind(retryable = true, signature = "timeout")
        val chain = generateSequence(failure) { t -> t.cause?.takeIf { it !== t } }.take(MAX_CAUSE_DEPTH).toList()
        val retryAfter = chain.firstNotNullOfOrNull { retryAfterOf(it, nowEpochMillis) }
        val status = chain.firstNotNullOfOrNull(::structuredStatusOf) ?: chain.firstNotNullOfOrNull(::statusInMessage)
        if (chain.any(::isInsufficientQuota)) {
            return LlmFailureKind(retryable = false, signature = if (status != null) "HTTP $status insufficient_quota" else "insufficient_quota")
        }
        chain.firstOrNull(::isTlsFailure)?.let {
            return LlmFailureKind(retryable = false, signature = "TLS/certificate error (${it.javaClass.simpleName})")
        }
        if (status != null) {
            val retryable = status == 408 || status == 429 || status in 500..599
            return LlmFailureKind(retryable, "HTTP $status", retryAfter.takeIf { retryable })
        }
        chain.firstOrNull(::isTransportFailure)?.let {
            return LlmFailureKind(retryable = true, signature = "connection error (${it.javaClass.simpleName})", retryAfter = retryAfter)
        }
        val firstLine = failure.message?.lineSequence()?.firstOrNull()?.take(200)
        return LlmFailureKind(retryable = false, signature = "${failure.javaClass.simpleName}: $firstLine")
    }

    private fun isTransportFailure(t: Throwable): Boolean =
        t is IOException || t is UnresolvedAddressException || t is TimeoutCancellationException ||
            generateSequence<Class<*>>(t.javaClass) { it.superclass }.any { it.name in TRANSPORT_EXCEPTION_TYPES }

    private fun isTlsFailure(t: Throwable): Boolean =
        t is javax.net.ssl.SSLException || t is java.security.cert.CertificateException ||
            t is java.security.cert.CertPathValidatorException || t is java.security.cert.CertPathBuilderException

    private fun isInsufficientQuota(t: Throwable): Boolean =
        listOfNotNull(t.message, property(t, "getErrorBody") as? String).any { INSUFFICIENT_QUOTA.containsMatchIn(it) }

    private fun structuredStatusOf(t: Throwable): Int? {
        if (t is ResponseException) {
            val code = t.response.status.value
            if (code in 100..599) return code
        }
        return (property(t, "getStatusCode") as? Number)?.toInt()?.takeIf { it in 100..599 }
    }

    private fun statusInMessage(t: Throwable): Int? {
        val full = t.message ?: return null
        val message = full.substring(0, BODY_MARKER.find(full)?.range?.first ?: full.length)
        return sequenceOf(STATUS_IN_MESSAGE, HTTP_STATUS_LINE, KTOR_RESPONSE_ERROR)
            .firstNotNullOfOrNull { it.find(message)?.groupValues?.get(1)?.toInt()?.takeIf { code -> code in 100..599 } }
    }

    private fun retryAfterOf(t: Throwable, nowEpochMillis: Long): Duration? {
        if (t is ResponseException) {
            t.response.headers["Retry-After"]?.let { parseRetryAfterValue(it, nowEpochMillis) }?.let { return it }
        }
        for (text in listOfNotNull(t.message, property(t, "getErrorBody") as? String)) {
            RETRY_AFTER_VALUE.find(text)?.let { match ->
                parseRetryAfterValue(match.groupValues[1], nowEpochMillis)?.let { return it }
            }
            TRY_AGAIN_IN.find(text)?.let {
                val value = it.groupValues[1].toDouble()
                return seconds(if (it.groupValues[2].equals("ms", ignoreCase = true)) value / 1000.0 else value)
            }
        }
        return null
    }

    /** Parses an RFC 7231 `Retry-After` value: non-negative delay-seconds OR HTTP-date (RFC 1123 / RFC 850). */
    internal fun parseRetryAfterValue(raw: String, nowEpochMillis: Long = System.currentTimeMillis()): Duration? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        NUMERIC_SECONDS.find(trimmed)?.let { numMatch ->
            return seconds(numMatch.value.toDouble())
        }
        val parsed =
            parseHttpDate(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME)
                ?: parseHttpDate(trimmed, RFC850_DATE_FORMAT)
                ?: return null
        val deltaMillis = (parsed.toInstant().toEpochMilli() - nowEpochMillis).coerceAtLeast(0L)
        return seconds(deltaMillis / 1000.0)
    }

    private fun parseHttpDate(value: String, formatter: DateTimeFormatter): ZonedDateTime? =
        try {
            ZonedDateTime.parse(value, formatter)
        } catch (_: Exception) {
            null
        }

    private fun seconds(value: Double): Duration =
        Duration.ofMillis((value.coerceIn(0.0, MAX_RETRY_AFTER_SECONDS) * 1000).toLong())

    private fun property(t: Throwable, getter: String): Any? =
        try {
            val method = t.javaClass.getMethod(getter)
            if (method.parameterCount != 0) {
                null
            } else {
                runCatching { method.isAccessible = true }
                method.invoke(t)
            }
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: RuntimeException) {
            null
        }
}
