// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql

import com.geoknoesis.kastor.rdf.UrlAddressPolicy
import java.time.Duration

/** How SPARQL queries are sent (SPARQL 1.1 Protocol §2.1). */
public enum class SparqlQueryMethod {
    /** `POST` with an `application/sparql-query` body (default). */
    POST,
    /** `POST` with an `application/x-www-form-urlencoded` body (`query=...`). */
    POST_FORM,
    /**
     * `GET` with a `query=...` URL parameter. Requests whose URL would exceed
     * [SparqlEndpointConfig.maxGetUrlLength] are sent as [POST_FORM] instead.
     */
    GET,
}

/** How SPARQL updates are sent (SPARQL 1.1 Protocol §2.2). */
public enum class SparqlUpdateMethod {
    /** `POST` with an `application/sparql-update` body (default). */
    POST,
    /** `POST` with an `application/x-www-form-urlencoded` body (`update=...`). */
    POST_FORM,
}

/**
 * What happens to a SELECT result row that holds a term the RDF model refuses: an IRI (of a `uri`
 * binding or of a literal's `datatype`) that is not an absolute IRI or contains characters an IRI
 * must not contain, a language tag that is not well-formed, a blank node without a label, or text
 * with an unpaired surrogate escape. Endpoints do return such terms: they store what was loaded,
 * relative IRIs and IRIs with spaces included.
 *
 * The policy only concerns terms. A response that is not JSON, or not a SPARQL 1.1/1.2 JSON result
 * (missing or repeated members, members of the wrong type, variables that `head` does not declare),
 * fails under every policy, as do I/O errors and the size limits.
 */
public enum class MalformedTermPolicy {
    /** The query fails with [com.geoknoesis.kastor.rdf.RdfQueryException] at the first such row (default). */
    FAIL,

    /**
     * The whole row is left out of the result and the remaining rows are delivered. A row is never
     * delivered with the offending variable unbound, because that would be indistinguishable from a
     * solution in which the variable really is unbound (an `OPTIONAL` that did not match). The
     * adapter logs one warning per query (logger `com.geoknoesis.kastor.rdf.sparql.SparqlRepository`)
     * with the number of rows skipped and the first offending term.
     *
     * Skipped rows are not counted or reported in any other way: aggregates computed by the endpoint
     * (`COUNT`, and therefore [SparqlGraph.size]) still include them, and `LIMIT`/`OFFSET` apply
     * before they are skipped, so a page may hold fewer rows than requested.
     */
    SKIP_ROW,
}

/**
 * Connection settings for [SparqlRepository].
 *
 * @property endpoint query endpoint (`http` or `https`, without a `#fragment`). Credentials embedded in the URL
 *   (`https://user:pass@host/sparql`) are removed from the request URL and sent as HTTP Basic
 *   authentication unless [username] is set.
 * @property updateEndpoint update endpoint; defaults to [endpoint].
 * @property maxResponseBytes cap for the bytes of responses that are read into memory:
 *   [SparqlRepository.select] (and the reads built on it: [SparqlGraph] reads, `listGraphs`) and ASK.
 *   It bounds the response, not the heap of the decoded rows, which [maxBufferedResultBytes] bounds.
 *   Of a successful UPDATE response at most this much is read and discarded; the rest of a larger body
 *   is abandoned without failing the update, which the server has already applied.
 * @property maxStreamedResponseBytes cap for [SparqlRepository.withSelectRows], whose rows are
 *   streamed to the consumer; `null` (default) means unbounded.
 * @property connectTimeout TCP connect timeout. Like every timeout here it must be positive; a
 *   duration too long to be counted in nanoseconds (about 292 years, so
 *   `Duration.ofMillis(Long.MAX_VALUE)` or `ChronoUnit.FOREVER.duration`) means "no limit".
 * @property readTimeout maximum wait for any single read of the response body. When
 *   [requestTimeout] is `null` it also bounds the wait for the response headers: once for the whole
 *   request, however many redirects are followed (not once per redirect).
 * @property requestTimeout deadline for one request. For buffered calls (select, ASK, UPDATE) it
 *   covers the whole exchange including reading the response. For streamed rows
 *   ([SparqlRepository.withSelectRows] without a per-call timeout) it only covers the time until the
 *   response headers arrive (all redirects included), so a slow row consumer is never cut off by
 *   it. `null` disables the deadline (the wait for response headers is then bounded by
 *   [readTimeout]). A per-call timeout passed to `withSelectRows(query, bindings, timeout)` replaces
 *   it and bounds the whole call. The adapter measures these waits itself and sets no timer on the
 *   HTTP request, so the behaviour does not depend on how the JDK's HTTP client interprets a request
 *   timeout (from JDK 26 it also covers reading the response body).
 * @property headers extra HTTP headers sent with every request (e.g. API keys). Never sent to a
 *   different origin after a redirect. Names must be RFC 9110 tokens; values may hold visible ASCII,
 *   ISO-8859-1 characters, and spaces or tabs between them (no other control character, and no
 *   leading or trailing white space). The headers the adapter or the HTTP client sets itself are
 *   refused: `Accept` and `Content-Type` (a custom value would make every request or response
 *   unreadable), `Content-Length`, `Transfer-Encoding`, `Host`, `Connection`, `Expect` and
 *   `Upgrade`. An `Authorization` header (a bearer token, say) is allowed, but not together with
 *   [username] or with credentials in an endpoint URL. All of this is checked when the
 *   configuration is created. A warning is logged once per endpoint when a header whose name says
 *   that it carries a credential (`Authorization`, `Cookie`, `X-API-Key`, ...) would be sent over
 *   plain `http`.
 * @property username HTTP Basic user; requires [password]. A warning is logged once per endpoint
 *   when Basic credentials would be sent over plain `http`.
 * @property insertBatchSize maximum triples per `INSERT DATA`/`DELETE DATA` request. Triples joined
 *   by blank nodes are never split across requests; see [SparqlGraph].
 * @property streamingRequestTimeout optional overall deadline for a streamed
 *   [SparqlRepository.withSelectRows] call, including the wait for the response headers and the
 *   time the consumer spends on rows; when it is shorter than [requestTimeout] (or a per-call
 *   timeout) it also ends the header wait. Default one hour: without an overall cap a server that
 *   sends one byte just inside every [readTimeout] would hold the calling thread forever, because
 *   the per-read timeout is never exceeded. Raise it for streams that legitimately run longer. `null`
 *   removes the cap (only [requestTimeout] until the headers and [readTimeout] per read apply).
 * @property followCrossOriginRedirects follow `307`/`308` (and, for GET, `301`/`302`/`303`)
 *   redirects to a different scheme, host or port. Custom [headers] and credentials are never sent
 *   to the other origin (a warning is logged when they are dropped). Default `false`: such
 *   redirects fail with a clear error. A redirect from `https` to plain `http` is always refused,
 *   because the query would be re-sent unencrypted. Every cross-origin target must also pass
 *   [redirectAddressPolicy] (public addresses only, by default).
 * @property maxRedirects maximum redirects followed per request.
 * @property maxGetUrlLength longest request URL sent with [SparqlQueryMethod.GET]; longer queries
 *   are sent as a form-encoded POST instead (many servers and proxies reject long URLs).
 * @property maxBlankNodeComponentTriples largest group of triples connected through blank nodes that
 *   [SparqlGraph.addTriples] accepts. Such a group must be sent in one request because blank-node
 *   labels are scoped to a request; larger groups are rejected before anything is sent.
 * @property maxResultRowChars largest single JSON value that is read while parsing SELECT results:
 *   one binding row, or one skipped value such as `head`. It is measured in characters of the JSON
 *   text (UTF-16 code units, so a character outside the Basic Multilingual Plane counts as two;
 *   quotes, escapes and white space inside the value count too). It applies to
 *   [SparqlRepository.select] and [SparqlRepository.withSelectRows] alike, so a streamed response
 *   with [maxStreamedResponseBytes] `null` still never holds an unbounded row. A value of exactly
 *   this size is accepted; a longer one fails with [com.geoknoesis.kastor.rdf.RdfQueryException].
 *   Default 4 Mi characters. A row is decoded once, straight from the stream, and only what its
 *   bindings need is kept: the variable names and each term's `type`, `value`, `xml:lang` and
 *   `datatype`. Of `head` only the variable names of `vars` are kept (`head` is one value, so they
 *   are bounded by this limit too); unknown members and nested values are checked and skipped
 *   without being stored, however large they are. The heap a row needs is therefore that of its decoded strings
 *   (at most two bytes per character of the row, 8 MB at the default), plus roughly 200 bytes for
 *   every variable it binds (a binding takes at least 27 characters, so a row made of nothing but
 *   minimal bindings stays below 8 bytes per character, about 32 MB at the default), plus a scratch
 *   buffer of up to twice the size of its largest string while that string is being read.
 *   Values may be nested at most 128 levels deep.
 * @property strictContentType whether a successful SELECT/ASK response must declare a JSON media
 *   type (`application/sparql-results+json`, `application/json`, any `+json` type; `text/plain` is
 *   also accepted for ASK; a response without a Content-Type is always parsed). Default `true`: any
 *   other type, such as the HTML of a login page, fails with
 *   [com.geoknoesis.kastor.rdf.RdfQueryException] naming the type. Set it to `false` for a legacy
 *   server that labels its JSON results `text/json`, `application/javascript` or similar: the
 *   Content-Type is then ignored and the body is parsed as SPARQL JSON results (a body that is not
 *   such JSON still fails, as a result-format error).
 * @property malformedTerms what happens to a SELECT result row with a term the RDF model refuses
 *   (an invalid IRI, for example). Default [MalformedTermPolicy.FAIL]: the query fails at that row,
 *   which for a streamed result is after the rows before it were delivered.
 *   [MalformedTermPolicy.SKIP_ROW] leaves such rows out and logs one warning per query; it is the
 *   counterpart of the RDF4J provider's `lenientRead` for graph reads. See [MalformedTermPolicy].
 * @property maxBufferedResultBytes cap for the heap that the rows of a buffered SELECT
 *   ([SparqlRepository.select], [SparqlGraph] reads, `listGraphs`) retain once decoded, as estimated
 *   while they are read: the row objects, the terms and their strings (two bytes per character), and
 *   the list slot of each row; variable names, datatype IRIs and language tags that repeat are held
 *   once, and rows that bind nothing are one shared object. Decoded rows take more heap than their
 *   JSON: rows of short terms take up to about three and a half times their size in the response,
 *   and the estimate, which errs high, at most about four times. A result
 *   whose estimate exceeds the cap fails with [com.geoknoesis.kastor.rdf.RdfQueryException] naming
 *   this setting, before the rest of the response is read. Default 256 MiB, above what a response
 *   within the default [maxResponseBytes] retains; raise it together with [maxResponseBytes].
 *   Streamed rows ([SparqlRepository.withSelectRows]) are not buffered and not held to it. A graph
 *   read ([SparqlGraph.getTriples]) builds triples from the rows, which takes about as much again.
 * @property redirectAddressPolicy decides whether a cross-origin redirect (followed only with
 *   [followCrossOriginRedirects]) may be sent to its target, before anything is sent there. Default
 *   [UrlAddressPolicy.PUBLIC_ADDRESSES], as for URL loading in the core module: a redirect to
 *   loopback, a private or link-local address (a cloud metadata service such as `169.254.169.254`)
 *   or a host name that resolves to one is refused with [com.geoknoesis.kastor.rdf.RdfQueryException].
 *   Use [UrlAddressPolicy.ALLOW_ALL] when an endpoint on the internal network legitimately redirects to
 *   another internal host. Redirects within the configured origin are not checked: that host was
 *   chosen by whoever configured the endpoint. See [UrlAddressPolicy.PUBLIC_ADDRESSES] for what the
 *   check does not cover (DNS rebinding, proxies). The policy (and its host name lookup) runs on a
 *   daemon thread and counts against the request's header wait: a lookup that hangs ends the call
 *   with that timeout, and its thread ends when the system resolver gives up.
 */
public class SparqlEndpointConfig @JvmOverloads public constructor(
    public val endpoint: String,
    public val updateEndpoint: String? = null,
    public val maxResponseBytes: Long = DEFAULT_MAX_RESPONSE_BYTES,
    public val maxStreamedResponseBytes: Long? = null,
    public val connectTimeout: Duration = Duration.ofMillis(DEFAULT_CONNECT_TIMEOUT_MILLIS.toLong()),
    public val readTimeout: Duration = Duration.ofMillis(DEFAULT_READ_TIMEOUT_MILLIS.toLong()),
    public val requestTimeout: Duration? = Duration.ofMinutes(DEFAULT_REQUEST_TIMEOUT_MINUTES),
    headers: Map<String, String> = emptyMap(),
    public val username: String? = null,
    public val password: String? = null,
    public val queryMethod: SparqlQueryMethod = SparqlQueryMethod.POST,
    public val updateMethod: SparqlUpdateMethod = SparqlUpdateMethod.POST,
    public val insertBatchSize: Int = DEFAULT_INSERT_BATCH_SIZE,
    public val streamingRequestTimeout: Duration? = Duration.ofMinutes(DEFAULT_STREAMING_REQUEST_TIMEOUT_MINUTES),
    public val followCrossOriginRedirects: Boolean = false,
    public val maxRedirects: Int = DEFAULT_MAX_REDIRECTS,
    public val maxGetUrlLength: Int = DEFAULT_MAX_GET_URL_LENGTH,
    public val maxBlankNodeComponentTriples: Int = DEFAULT_MAX_BLANK_NODE_COMPONENT_TRIPLES,
    public val maxResultRowChars: Int = DEFAULT_MAX_RESULT_ROW_CHARS,
    public val strictContentType: Boolean = true,
    public val malformedTerms: MalformedTermPolicy = MalformedTermPolicy.FAIL,
    public val maxBufferedResultBytes: Long = DEFAULT_MAX_BUFFERED_RESULT_BYTES,
    public val redirectAddressPolicy: UrlAddressPolicy = UrlAddressPolicy.PUBLIC_ADDRESSES,
) {
    /** Immutable defensive snapshot of custom request headers, validated in full at construction time. */
    public val headers: Map<String, String> = java.util.Collections.unmodifiableMap(LinkedHashMap(headers))

    init {
        HttpTarget.parse(endpoint)
        updateEndpoint?.let(HttpTarget::parse)
        require(maxResponseBytes > 0) { "maxResponseBytes must be positive" }
        require(maxStreamedResponseBytes == null || maxStreamedResponseBytes > 0) { "maxStreamedResponseBytes must be positive or null" }
        requirePositive(connectTimeout, "connectTimeout")
        requirePositive(readTimeout, "readTimeout")
        requestTimeout?.let { requirePositive(it, "requestTimeout") }
        streamingRequestTimeout?.let { requirePositive(it, "streamingRequestTimeout") }
        require(insertBatchSize > 0) { "insertBatchSize must be positive" }
        require(maxRedirects >= 0) { "maxRedirects must not be negative" }
        require(maxGetUrlLength > 0) { "maxGetUrlLength must be positive" }
        require(maxBlankNodeComponentTriples > 0) { "maxBlankNodeComponentTriples must be positive" }
        require(maxResultRowChars > 0) { "maxResultRowChars must be positive" }
        require(maxBufferedResultBytes > 0) { "maxBufferedResultBytes must be positive" }
        require((username == null) == (password == null)) { "username and password must be set together" }
        require(username == null || ':' !in username) { "username must not contain ':' (RFC 7617: it separates user and password)" }
        if (headers.keys.any { it.equals("Authorization", ignoreCase = true) }) {
            // Two sources for one header: neither is silently dropped.
            require(username == null) { "Set either username and password or an Authorization header, not both" }
            require(listOfNotNull(endpoint, updateEndpoint).none { HttpTarget.parse(it).userInfoAuthorization != null }) {
                "Set either credentials in the endpoint URL or an Authorization header, not both"
            }
        }
        headers.forEach { (name, value) ->
            // Checked here in full, so that a request is never refused when it is built.
            require(HEADER_NAME.matches(name)) { "Invalid HTTP header name: '${printable(name)}'" }
            require(name.lowercase() !in RESTRICTED_HEADERS) { "HTTP header '$name' is managed by the HTTP client and cannot be set" }
            ADAPTER_HEADERS[name.lowercase()]?.let { why -> throw IllegalArgumentException("HTTP header '$name' cannot be set: $why") }
            require(value.none { it == '\r' || it == '\n' }) { "HTTP header '$name' must not contain line breaks" }
            require(value.all(::isFieldValueChar)) {
                "HTTP header '$name' has an invalid value: only visible ASCII, space, tab and ISO-8859-1 characters are allowed (RFC 9110)"
            }
            require(value.isEmpty() || (!isFieldSpace(value.first()) && !isFieldSpace(value.last()))) {
                "HTTP header '$name' has an invalid value: it must not start or end with a space or tab (RFC 9110)"
            }
        }
    }

    /**
     * The names of the custom [headers] that carry a credential, judging by the name: `Authorization`,
     * `Proxy-Authorization`, `Cookie`, and any name with `auth`, `key`, `token`, `secret`, `password`,
     * `credential` or `session` in it (`X-API-Key`, `X-Auth-Token`, ...).
     */
    internal fun credentialHeaders(): List<String> = headers.keys.filter { name ->
        val lower = name.lowercase()
        lower == "cookie" || CREDENTIAL_WORDS.any { it in lower }
    }

    public fun copy(
        endpoint: String = this.endpoint,
        updateEndpoint: String? = this.updateEndpoint,
        maxResponseBytes: Long = this.maxResponseBytes,
        maxStreamedResponseBytes: Long? = this.maxStreamedResponseBytes,
        connectTimeout: Duration = this.connectTimeout,
        readTimeout: Duration = this.readTimeout,
        requestTimeout: Duration? = this.requestTimeout,
        headers: Map<String, String> = this.headers,
        username: String? = this.username,
        password: String? = this.password,
        queryMethod: SparqlQueryMethod = this.queryMethod,
        updateMethod: SparqlUpdateMethod = this.updateMethod,
        insertBatchSize: Int = this.insertBatchSize,
        streamingRequestTimeout: Duration? = this.streamingRequestTimeout,
        followCrossOriginRedirects: Boolean = this.followCrossOriginRedirects,
        maxRedirects: Int = this.maxRedirects,
        maxGetUrlLength: Int = this.maxGetUrlLength,
        maxBlankNodeComponentTriples: Int = this.maxBlankNodeComponentTriples,
        maxResultRowChars: Int = this.maxResultRowChars,
        strictContentType: Boolean = this.strictContentType,
        malformedTerms: MalformedTermPolicy = this.malformedTerms,
        maxBufferedResultBytes: Long = this.maxBufferedResultBytes,
        redirectAddressPolicy: UrlAddressPolicy = this.redirectAddressPolicy,
    ): SparqlEndpointConfig = SparqlEndpointConfig(
        endpoint = endpoint,
        updateEndpoint = updateEndpoint,
        maxResponseBytes = maxResponseBytes,
        maxStreamedResponseBytes = maxStreamedResponseBytes,
        connectTimeout = connectTimeout,
        readTimeout = readTimeout,
        requestTimeout = requestTimeout,
        headers = headers,
        username = username,
        password = password,
        queryMethod = queryMethod,
        updateMethod = updateMethod,
        insertBatchSize = insertBatchSize,
        streamingRequestTimeout = streamingRequestTimeout,
        followCrossOriginRedirects = followCrossOriginRedirects,
        maxRedirects = maxRedirects,
        maxGetUrlLength = maxGetUrlLength,
        maxBlankNodeComponentTriples = maxBlankNodeComponentTriples,
        maxResultRowChars = maxResultRowChars,
        strictContentType = strictContentType,
        malformedTerms = malformedTerms,
        maxBufferedResultBytes = maxBufferedResultBytes,
        redirectAddressPolicy = redirectAddressPolicy,
    )

    public override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SparqlEndpointConfig) return false
        return endpoint == other.endpoint &&
            updateEndpoint == other.updateEndpoint &&
            maxResponseBytes == other.maxResponseBytes &&
            maxStreamedResponseBytes == other.maxStreamedResponseBytes &&
            connectTimeout == other.connectTimeout &&
            readTimeout == other.readTimeout &&
            requestTimeout == other.requestTimeout &&
            headers == other.headers &&
            username == other.username &&
            password == other.password &&
            queryMethod == other.queryMethod &&
            updateMethod == other.updateMethod &&
            insertBatchSize == other.insertBatchSize &&
            streamingRequestTimeout == other.streamingRequestTimeout &&
            followCrossOriginRedirects == other.followCrossOriginRedirects &&
            maxRedirects == other.maxRedirects &&
            maxGetUrlLength == other.maxGetUrlLength &&
            maxBlankNodeComponentTriples == other.maxBlankNodeComponentTriples &&
            maxResultRowChars == other.maxResultRowChars &&
            strictContentType == other.strictContentType &&
            malformedTerms == other.malformedTerms &&
            maxBufferedResultBytes == other.maxBufferedResultBytes &&
            redirectAddressPolicy == other.redirectAddressPolicy
    }

    public override fun hashCode(): Int {
        var result = endpoint.hashCode()
        result = 31 * result + (updateEndpoint?.hashCode() ?: 0)
        result = 31 * result + maxResponseBytes.hashCode()
        result = 31 * result + (maxStreamedResponseBytes?.hashCode() ?: 0)
        result = 31 * result + connectTimeout.hashCode()
        result = 31 * result + readTimeout.hashCode()
        result = 31 * result + (requestTimeout?.hashCode() ?: 0)
        result = 31 * result + headers.hashCode()
        result = 31 * result + (username?.hashCode() ?: 0)
        result = 31 * result + (password?.hashCode() ?: 0)
        result = 31 * result + queryMethod.hashCode()
        result = 31 * result + updateMethod.hashCode()
        result = 31 * result + insertBatchSize
        result = 31 * result + (streamingRequestTimeout?.hashCode() ?: 0)
        result = 31 * result + followCrossOriginRedirects.hashCode()
        result = 31 * result + maxRedirects
        result = 31 * result + maxGetUrlLength
        result = 31 * result + maxBlankNodeComponentTriples
        result = 31 * result + maxResultRowChars
        result = 31 * result + strictContentType.hashCode()
        result = 31 * result + malformedTerms.hashCode()
        result = 31 * result + maxBufferedResultBytes.hashCode()
        result = 31 * result + redirectAddressPolicy.hashCode()
        return result
    }

    /**
     * Never prints passwords, header values, or credentials embedded in endpoint URLs: user information and the query
     * string of an endpoint (`?apikey=...`) are shown as `***@` and `?...`.
     */
    public override fun toString(): String =
        "SparqlEndpointConfig(endpoint=${HttpTarget.redact(endpoint)}, updateEndpoint=${updateEndpoint?.let(HttpTarget::redact)}, " +
            "maxResponseBytes=$maxResponseBytes, maxStreamedResponseBytes=$maxStreamedResponseBytes, " +
            "connectTimeout=$connectTimeout, readTimeout=$readTimeout, requestTimeout=$requestTimeout, " +
            "headers=${headers.keys}, username=$username, password=${password?.let { "***" }}, " +
            "queryMethod=$queryMethod, updateMethod=$updateMethod, insertBatchSize=$insertBatchSize, " +
            "streamingRequestTimeout=$streamingRequestTimeout, followCrossOriginRedirects=$followCrossOriginRedirects, " +
            "maxRedirects=$maxRedirects, maxGetUrlLength=$maxGetUrlLength, maxBlankNodeComponentTriples=$maxBlankNodeComponentTriples, " +
            "maxResultRowChars=$maxResultRowChars, strictContentType=$strictContentType, malformedTerms=$malformedTerms, " +
            "maxBufferedResultBytes=$maxBufferedResultBytes, redirectAddressPolicy=$redirectAddressPolicy)"

    public companion object {
        public const val DEFAULT_MAX_RESPONSE_BYTES: Long = 32L * 1024 * 1024
        public const val DEFAULT_CONNECT_TIMEOUT_MILLIS: Int = 30_000
        public const val DEFAULT_READ_TIMEOUT_MILLIS: Int = 60_000
        public const val DEFAULT_REQUEST_TIMEOUT_MINUTES: Long = 5
        public const val DEFAULT_STREAMING_REQUEST_TIMEOUT_MINUTES: Long = 60
        public const val DEFAULT_INSERT_BATCH_SIZE: Int = 5_000
        public const val DEFAULT_MAX_REDIRECTS: Int = 5
        public const val DEFAULT_MAX_GET_URL_LENGTH: Int = 2_000
        public const val DEFAULT_MAX_BLANK_NODE_COMPONENT_TRIPLES: Int = 100_000
        public const val DEFAULT_MAX_RESULT_ROW_CHARS: Int = 4 * 1024 * 1024

        /**
         * 256 MiB: eight times [DEFAULT_MAX_RESPONSE_BYTES]. The estimate of a decoded result is at most about four
         * times the size of its response (a response of nothing but empty rows), so no response within the default
         * byte cap reaches it.
         */
        public const val DEFAULT_MAX_BUFFERED_RESULT_BYTES: Long = 256L * 1024 * 1024

        /** An RFC 9110 `token`. */
        private val HEADER_NAME = Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")

        private fun isFieldSpace(c: Char) = c == ' ' || c == '\t'

        /** RFC 9110 `field-content`: visible ASCII, `obs-text` (0x80-0xFF), space and tab; no other control character. */
        private fun isFieldValueChar(c: Char) = isFieldSpace(c) || c.code in 0x21..0x7E || c.code in 0x80..0xFF

        private fun printable(text: String) = text.map { if (it.code in 0x20..0x7E) it else '?' }.joinToString("")
        private val RESTRICTED_HEADERS = setOf("connection", "content-length", "expect", "host", "upgrade", "transfer-encoding")

        /** Headers the adapter sets on every request, with the reason a custom value is refused. */
        private val ADAPTER_HEADERS = mapOf(
            "accept" to "the adapter asks for application/sparql-results+json (or application/json), the only result formats it reads",
            "content-type" to "the adapter sets it to the media type of the request body it sends (see queryMethod and updateMethod)",
        )

        private val CREDENTIAL_WORDS = listOf("auth", "key", "token", "secret", "password", "credential", "session")

        /**
         * Build a configuration from provider options ([com.geoknoesis.kastor.rdf.RdfConfig.options]):
         * `location` (required), `updateLocation`, `maxResponseBytes`, `maxStreamedResponseBytes`,
         * `connectTimeoutMillis`, `readTimeoutMillis`, `requestTimeoutMillis`,
         * `streamingRequestTimeoutMillis`, `username`, `password`, `queryMethod`
         * (`POST`/`POST_FORM`/`GET`), `updateMethod` (`POST`/`POST_FORM`), `insertBatchSize`,
         * `followCrossOriginRedirects` (`true`/`false`), `maxRedirects`, `maxGetUrlLength`,
         * `maxBlankNodeComponentTriples`, `maxResultRowChars`, `strictContentType` (`true`/`false`),
         * `malformedTerms` (`FAIL`/`SKIP_ROW`), `maxBufferedResultBytes`, `redirectAddressPolicy`
         * (`PUBLIC_ADDRESSES`/`ALLOW_ALL`), and `header.<Name>` for custom headers.
         * `maxStreamedResponseBytes`, `requestTimeoutMillis` and `streamingRequestTimeoutMillis`
         * accept `none` for unbounded.
         */
        @JvmStatic
        public fun fromOptions(options: Map<String, String>): SparqlEndpointConfig {
            val endpoint = options["location"] ?: throw IllegalArgumentException("SPARQL endpoint URL required (option 'location')")
            fun long(key: String): Long? = options[key]?.let {
                it.trim().toLongOrNull() ?: throw IllegalArgumentException("Option '$key' must be a number, got '$it'")
            }
            fun optionalLong(key: String, default: Long?): Long? =
                if (options[key]?.trim()?.equals("none", ignoreCase = true) == true) null else long(key) ?: default
            fun <E : Enum<E>> enum(key: String, values: Array<E>, default: E): E = options[key]?.let { raw ->
                values.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
                    ?: throw IllegalArgumentException("Option '$key' must be one of ${values.joinToString()}, got '$raw'")
            } ?: default
            fun boolean(key: String, default: Boolean): Boolean = options[key]?.trim()?.let { raw ->
                when (raw.lowercase()) {
                    "true" -> true
                    "false" -> false
                    else -> throw IllegalArgumentException("Option '$key' must be true or false, got '$raw'")
                }
            } ?: default

            val defaults = SparqlEndpointConfig(endpoint)
            return SparqlEndpointConfig(
                endpoint = endpoint,
                updateEndpoint = options["updateLocation"],
                maxResponseBytes = long("maxResponseBytes") ?: defaults.maxResponseBytes,
                maxStreamedResponseBytes = optionalLong("maxStreamedResponseBytes", defaults.maxStreamedResponseBytes),
                connectTimeout = long("connectTimeoutMillis")?.let(Duration::ofMillis) ?: defaults.connectTimeout,
                readTimeout = long("readTimeoutMillis")?.let(Duration::ofMillis) ?: defaults.readTimeout,
                requestTimeout = optionalLong("requestTimeoutMillis", defaults.requestTimeout?.toMillis())?.let(Duration::ofMillis),
                headers = options.filterKeys { it.startsWith("header.") }.mapKeys { it.key.removePrefix("header.") },
                username = options["username"],
                password = options["password"],
                queryMethod = enum("queryMethod", SparqlQueryMethod.values(), defaults.queryMethod),
                updateMethod = enum("updateMethod", SparqlUpdateMethod.values(), defaults.updateMethod),
                insertBatchSize = long("insertBatchSize")?.let(Math::toIntExact) ?: defaults.insertBatchSize,
                streamingRequestTimeout = optionalLong("streamingRequestTimeoutMillis", defaults.streamingRequestTimeout?.toMillis())?.let(Duration::ofMillis),
                followCrossOriginRedirects = boolean("followCrossOriginRedirects", defaults.followCrossOriginRedirects),
                maxRedirects = long("maxRedirects")?.let(Math::toIntExact) ?: defaults.maxRedirects,
                maxGetUrlLength = long("maxGetUrlLength")?.let(Math::toIntExact) ?: defaults.maxGetUrlLength,
                maxBlankNodeComponentTriples = long("maxBlankNodeComponentTriples")?.let(Math::toIntExact)
                    ?: defaults.maxBlankNodeComponentTriples,
                maxResultRowChars = long("maxResultRowChars")?.let(Math::toIntExact) ?: defaults.maxResultRowChars,
                strictContentType = boolean("strictContentType", defaults.strictContentType),
                malformedTerms = enum("malformedTerms", MalformedTermPolicy.values(), defaults.malformedTerms),
                maxBufferedResultBytes = long("maxBufferedResultBytes") ?: defaults.maxBufferedResultBytes,
                redirectAddressPolicy = addressPolicy(options["redirectAddressPolicy"]) ?: defaults.redirectAddressPolicy,
            )
        }

        private fun requirePositive(duration: Duration, name: String) = Durations.requirePositive(duration, name)

        private fun addressPolicy(raw: String?): UrlAddressPolicy? = when (raw?.trim()?.uppercase()) {
            null -> null
            "PUBLIC_ADDRESSES" -> UrlAddressPolicy.PUBLIC_ADDRESSES
            "ALLOW_ALL" -> UrlAddressPolicy.ALLOW_ALL
            else -> throw IllegalArgumentException("Option 'redirectAddressPolicy' must be PUBLIC_ADDRESSES or ALLOW_ALL, got '$raw'")
        }
    }
}
