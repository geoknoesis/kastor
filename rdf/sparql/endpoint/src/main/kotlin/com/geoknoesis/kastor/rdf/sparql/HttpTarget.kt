// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql

import com.geoknoesis.kastor.rdf.ProviderCapabilities
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import java.util.Base64

/**
 * What this HTTP adapter itself supports. The remote server may support more (SPARQL 1.2,
 * federation, ...), but this client only speaks SPARQL 1.1 Protocol with JSON results, does not
 * decode triple terms or directional literals, and has no transactions.
 */
internal val SPARQL_ENDPOINT_CAPABILITIES = ProviderCapabilities(
    supportsInference = false,
    supportsTransactions = false,
    supportsNamedGraphs = true,
    supportsUpdates = true,
    supportsRdfStar = false,
    supportsTripleTerms = false,
    // Directional literals are not decoded from JSON results and remote support cannot be assumed.
    supportsBaseDirection = false,
    maxMemoryUsage = Long.MAX_VALUE,
    sparqlVersion = "1.1",
    supportsPropertyPaths = true,
    supportsAggregation = true,
    supportsSubSelect = true,
    supportsFederation = false,
    supportsVersionDeclaration = false,
    supportsServiceDescription = false,
)

/** A validated http(s) endpoint with URL-embedded credentials split off. */
internal class HttpTarget private constructor(val url: URL, val userInfoAuthorization: String?) {

    /** [url] with `name=value` appended to its query string. */
    fun withParameter(name: String, value: String): URL {
        val base = url.toString()
        val separator = if (url.query == null) "?" else "&"
        return URI("$base$separator$name=${formEncode(value)}").toURL()
    }

    val isPlainHttp: Boolean get() = url.protocol.equals("http", ignoreCase = true)

    companion object {
        fun parse(endpoint: String): HttpTarget {
            val uri = try {
                URI(endpoint)
            } catch (e: URISyntaxException) {
                // Not chained: the cause's message and input hold the whole URL, credentials included.
                // Its reason is fixed text from the parser and the index is a position, so both are kept.
                throw IllegalArgumentException("Invalid SPARQL endpoint URL (${e.reason} at index ${e.index}): ${redact(endpoint)}")
            }
            val scheme = uri.scheme?.lowercase()
            require(scheme == "http" || scheme == "https") {
                "SPARQL endpoint must be an http(s) URL, got '${redact(endpoint)}'"
            }
            hostProblem(uri)?.let { problem -> throw IllegalArgumentException("SPARQL endpoint URL $problem: '${redact(endpoint)}'") }
            // A fragment is never sent to the server, and a GET query parameter would be appended after it.
            require(uri.rawFragment == null) { "SPARQL endpoint URL must not contain a fragment ('#...'): '${redact(endpoint)}'" }
            val authorization = uri.rawUserInfo?.let { info ->
                // Split before decoding: an encoded ':' (%3A) in the user name is not the separator.
                basicAuthorization(decode(info.substringBefore(':')), if (':' in info) decode(info.substringAfter(':')) else "")
            }
            val clean = uri.rawUserInfo?.let { endpoint.replaceFirst("$it@", "") } ?: endpoint
            return HttpTarget(URI(clean).toURL(), authorization)
        }

        /**
         * [endpoint] with its user information replaced by `***` and its query and fragment by `?...`
         * ([withoutSecrets]): an API key in the query (`?apikey=...`) is a credential too. User information is
         * cut out textually, up to the last `@` before the first `/`, even when the URL parses: `java.net.URI`
         * ends user information at the first `@`, so for `http://u:p@s?s@host/` it would leave part of the
         * password in place.
         */
        fun redact(endpoint: String): String = withoutSecrets(endpoint)

        /** Percent-decodes [text] as UTF-8; unlike a form decoder, `+` stays `+`. */
        private fun decode(text: String): String = java.net.URLDecoder.decode(text.replace("+", "%2B"), Charsets.UTF_8)

        /**
         * Why [uri] has no usable host (to complete "... URL <problem>"), or `null` when it has one.
         * `java.net.URI` reads no host from an authority whose name has an underscore
         * (`http://my_fuseki:3030/ds`), and the JDK HTTP client refuses such a URI ("unsupported
         * URI"), so it is named here instead of failing on the first request.
         */
        fun hostProblem(uri: URI): String? {
            if (!uri.host.isNullOrEmpty()) return null
            val authority = uri.rawAuthority?.substringAfterLast('@')?.substringBeforeLast(':').orEmpty()
            return when {
                authority.isEmpty() -> "has no host"
                '_' in authority ->
                    "has the host name '${errorDetail(authority)}', which contains '_': the JDK HTTP client cannot connect to such a " +
                        "name; use a name without '_' (a DNS alias or an /etc/hosts entry) or the IP address"
                else -> "has no valid host name ('${errorDetail(authority)}')"
            }
        }

        fun basicAuthorization(user: String, password: String): String {
            require(':' !in user) { "A Basic authentication user name must not contain ':' (RFC 7617)" }
            return "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray(Charsets.UTF_8))
        }

        fun formEncode(value: String): String =
            java.net.URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")
    }
}
