// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql

import com.geoknoesis.kastor.rdf.UrlAddressPolicy
import java.time.Duration

/**
 * ABI-safe fluent builder for [SparqlEndpointConfig], avoiding the 23-parameter positional constructor
 * in both Kotlin and Java 21 callers.
 */
public class SparqlEndpointConfigBuilder(private var endpoint: String) {
    private var updateEndpoint: String? = null
    private var maxResponseBytes: Long = SparqlEndpointConfig.DEFAULT_MAX_RESPONSE_BYTES
    private var maxStreamedResponseBytes: Long? = null
    private var connectTimeout: Duration = Duration.ofMillis(SparqlEndpointConfig.DEFAULT_CONNECT_TIMEOUT_MILLIS.toLong())
    private var readTimeout: Duration = Duration.ofMillis(SparqlEndpointConfig.DEFAULT_READ_TIMEOUT_MILLIS.toLong())
    private var requestTimeout: Duration? = Duration.ofMinutes(SparqlEndpointConfig.DEFAULT_REQUEST_TIMEOUT_MINUTES)
    private val headers: MutableMap<String, String> = LinkedHashMap()
    private var username: String? = null
    private var password: String? = null
    private var queryMethod: SparqlQueryMethod = SparqlQueryMethod.POST
    private var updateMethod: SparqlUpdateMethod = SparqlUpdateMethod.POST
    private var insertBatchSize: Int = SparqlEndpointConfig.DEFAULT_INSERT_BATCH_SIZE
    private var streamingRequestTimeout: Duration? = Duration.ofMinutes(SparqlEndpointConfig.DEFAULT_STREAMING_REQUEST_TIMEOUT_MINUTES)
    private var followCrossOriginRedirects: Boolean = false
    private var maxRedirects: Int = SparqlEndpointConfig.DEFAULT_MAX_REDIRECTS
    private var maxGetUrlLength: Int = SparqlEndpointConfig.DEFAULT_MAX_GET_URL_LENGTH
    private var maxBlankNodeComponentTriples: Int = SparqlEndpointConfig.DEFAULT_MAX_BLANK_NODE_COMPONENT_TRIPLES
    private var maxResultRowChars: Int = SparqlEndpointConfig.DEFAULT_MAX_RESULT_ROW_CHARS
    private var strictContentType: Boolean = true
    private var malformedTerms: MalformedTermPolicy = MalformedTermPolicy.FAIL
    private var maxBufferedResultBytes: Long = SparqlEndpointConfig.DEFAULT_MAX_BUFFERED_RESULT_BYTES
    private var redirectAddressPolicy: UrlAddressPolicy = UrlAddressPolicy.PUBLIC_ADDRESSES

    public constructor(initial: SparqlEndpointConfig) : this(initial.endpoint) {
        updateEndpoint = initial.updateEndpoint
        maxResponseBytes = initial.maxResponseBytes
        maxStreamedResponseBytes = initial.maxStreamedResponseBytes
        connectTimeout = initial.connectTimeout
        readTimeout = initial.readTimeout
        requestTimeout = initial.requestTimeout
        headers.putAll(initial.headers)
        username = initial.username
        password = initial.password
        queryMethod = initial.queryMethod
        updateMethod = initial.updateMethod
        insertBatchSize = initial.insertBatchSize
        streamingRequestTimeout = initial.streamingRequestTimeout
        followCrossOriginRedirects = initial.followCrossOriginRedirects
        maxRedirects = initial.maxRedirects
        maxGetUrlLength = initial.maxGetUrlLength
        maxBlankNodeComponentTriples = initial.maxBlankNodeComponentTriples
        maxResultRowChars = initial.maxResultRowChars
        strictContentType = initial.strictContentType
        malformedTerms = initial.malformedTerms
        maxBufferedResultBytes = initial.maxBufferedResultBytes
        redirectAddressPolicy = initial.redirectAddressPolicy
    }

    public fun endpoint(value: String): SparqlEndpointConfigBuilder = apply { endpoint = value }
    public fun updateEndpoint(value: String?): SparqlEndpointConfigBuilder = apply { updateEndpoint = value }
    public fun maxResponseBytes(value: Long): SparqlEndpointConfigBuilder = apply { maxResponseBytes = value }
    public fun maxStreamedResponseBytes(value: Long?): SparqlEndpointConfigBuilder = apply { maxStreamedResponseBytes = value }
    public fun connectTimeout(value: Duration): SparqlEndpointConfigBuilder = apply { connectTimeout = value }
    public fun readTimeout(value: Duration): SparqlEndpointConfigBuilder = apply { readTimeout = value }
    public fun requestTimeout(value: Duration?): SparqlEndpointConfigBuilder = apply { requestTimeout = value }
    public fun header(name: String, value: String): SparqlEndpointConfigBuilder = apply { headers[name] = value }
    public fun headers(values: Map<String, String>): SparqlEndpointConfigBuilder = apply { headers.putAll(values) }
    public fun basicAuth(user: String, pass: String): SparqlEndpointConfigBuilder = apply { username = user; password = pass }
    public fun queryMethod(value: SparqlQueryMethod): SparqlEndpointConfigBuilder = apply { queryMethod = value }
    public fun updateMethod(value: SparqlUpdateMethod): SparqlEndpointConfigBuilder = apply { updateMethod = value }
    public fun insertBatchSize(value: Int): SparqlEndpointConfigBuilder = apply { insertBatchSize = value }
    public fun streamingRequestTimeout(value: Duration?): SparqlEndpointConfigBuilder = apply { streamingRequestTimeout = value }
    public fun followCrossOriginRedirects(value: Boolean): SparqlEndpointConfigBuilder = apply { followCrossOriginRedirects = value }
    public fun maxRedirects(value: Int): SparqlEndpointConfigBuilder = apply { maxRedirects = value }
    public fun maxGetUrlLength(value: Int): SparqlEndpointConfigBuilder = apply { maxGetUrlLength = value }
    public fun maxBlankNodeComponentTriples(value: Int): SparqlEndpointConfigBuilder = apply { maxBlankNodeComponentTriples = value }
    public fun maxResultRowChars(value: Int): SparqlEndpointConfigBuilder = apply { maxResultRowChars = value }
    public fun strictContentType(value: Boolean): SparqlEndpointConfigBuilder = apply { strictContentType = value }
    public fun malformedTerms(value: MalformedTermPolicy): SparqlEndpointConfigBuilder = apply { malformedTerms = value }
    public fun maxBufferedResultBytes(value: Long): SparqlEndpointConfigBuilder = apply { maxBufferedResultBytes = value }
    public fun redirectAddressPolicy(value: UrlAddressPolicy): SparqlEndpointConfigBuilder = apply { redirectAddressPolicy = value }

    public fun build(): SparqlEndpointConfig = SparqlEndpointConfig(
        endpoint = endpoint,
        updateEndpoint = updateEndpoint,
        maxResponseBytes = maxResponseBytes,
        maxStreamedResponseBytes = maxStreamedResponseBytes,
        connectTimeout = connectTimeout,
        readTimeout = readTimeout,
        requestTimeout = requestTimeout,
        headers = LinkedHashMap(headers),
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
}

/** Creates a [SparqlEndpointConfigBuilder] initialized with this configuration's values. */
public fun SparqlEndpointConfig.toBuilder(): SparqlEndpointConfigBuilder = SparqlEndpointConfigBuilder(this)
