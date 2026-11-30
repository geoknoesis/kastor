// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql

import com.geoknoesis.kastor.rdf.InternalKastorApi
import com.geoknoesis.kastor.rdf.UrlLoadPinningSupport
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpHeaders
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Optional
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLSession

/**
 * Starts one HTTP exchange pinned strictly to a pre-validated [InetAddress], closing the DNS-rebinding TOCTOU window
 * between `redirectAddressPolicy` validation and socket connection.
 */
internal fun interface PinnedHttpTransport {
    fun send(request: HttpRequest, body: ByteArray?, pinnedAddress: InetAddress): CompletableFuture<HttpResponse<InputStream>>
}

/**
 * [PinnedHttpTransport] backed by [UrlLoadPinningSupport.openPinned] (`Proxy.NO_PROXY`, `PinnedSSLSocketFactory` for
 * `https:`, pinned literal IP + explicit `Host` header for plain `http:`).
 */
@OptIn(InternalKastorApi::class)
internal class PinnedUrlConnectionTransport(
    private val connectTimeout: Duration,
    private val readTimeout: Duration,
) : PinnedHttpTransport {

    override fun send(
        request: HttpRequest,
        body: ByteArray?,
        pinnedAddress: InetAddress,
    ): CompletableFuture<HttpResponse<InputStream>> {
        val activeConnection = AtomicReference<HttpURLConnection?>()
        val future = object : CompletableFuture<HttpResponse<InputStream>>() {
            override fun cancel(mayInterruptIfRunning: Boolean): Boolean {
                val cancelled = super.cancel(mayInterruptIfRunning)
                if (cancelled) {
                    runCatching { activeConnection.get()?.disconnect() }
                }
                return cancelled
            }
        }
        AddressChecks.executor.execute {
            if (future.isCancelled) return@execute
            var connection: HttpURLConnection? = null
            var handedOff = false
            try {
                val conn = UrlLoadPinningSupport.openPinned(request.uri(), pinnedAddress) as HttpURLConnection
                connection = conn
                activeConnection.set(conn)
                if (future.isCancelled) {
                    runCatching { conn.disconnect() }
                    return@execute
                }
                configureConnection(conn, request, body)
                connectAndWrite(conn, body)
                val status = conn.responseCode
                val response = buildResponse(request, conn, status)
                if (future.complete(response)) {
                    handedOff = true
                } else {
                    runCatching { response.body().close() }
                }
            } catch (t: Throwable) {
                future.completeExceptionally(t)
            } finally {
                if (!handedOff) {
                    runCatching { connection?.disconnect() }
                }
            }
        }
        return future
    }

    private fun configureConnection(conn: HttpURLConnection, request: HttpRequest, body: ByteArray?) {
        conn.instanceFollowRedirects = false
        conn.connectTimeout = timeoutMillis(connectTimeout)
        conn.readTimeout = timeoutMillis(readTimeout)
        conn.requestMethod = request.method()
        conn.setRequestProperty("Connection", "close")
        for ((name, values) in request.headers().map()) {
            if (name.equals("Host", ignoreCase = true) || name.equals("Connection", ignoreCase = true)) continue
            for (value in values) {
                conn.addRequestProperty(name, value)
            }
        }
        if (body != null) {
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(body.size)
        }
    }

    private fun connectAndWrite(conn: HttpURLConnection, body: ByteArray?) {
        try {
            conn.connect()
        } catch (e: SocketTimeoutException) {
            throw HttpConnectTimeoutException(e.message ?: "connect timed out").apply { initCause(e) }
        }
        if (body != null) {
            conn.outputStream.use { out ->
                out.write(body)
                out.flush()
            }
        }
    }

    private fun buildResponse(
        request: HttpRequest,
        conn: HttpURLConnection,
        status: Int,
    ): HttpResponse<InputStream> {
        val rawHeaders = LinkedHashMap<String, List<String>>()
        for ((key, value) in conn.headerFields) {
            if (key != null && value != null) {
                rawHeaders[key] = value
            }
        }
        val headers = HttpHeaders.of(rawHeaders) { _, _ -> true }
        val rawBody = if (status in 200..299) {
            conn.inputStream
        } else {
            conn.errorStream ?: InputStream.nullInputStream()
        }
        val disconnectingBody = object : FilterInputStream(rawBody) {
            override fun close() {
                try {
                    super.close()
                } finally {
                    runCatching { conn.disconnect() }
                }
            }
        }
        return PinnedHttpResponse(request, status, headers, disconnectingBody)
    }

    private fun timeoutMillis(duration: Duration): Int {
        if (Durations.isUnbounded(duration)) return 0
        return Durations.millis(duration).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }
}

private class PinnedHttpResponse(
    private val req: HttpRequest,
    private val status: Int,
    private val hdrs: HttpHeaders,
    private val stream: InputStream,
) : HttpResponse<InputStream> {
    override fun statusCode(): Int = status
    override fun request(): HttpRequest = req
    override fun previousResponse(): Optional<HttpResponse<InputStream>> = Optional.empty()
    override fun headers(): HttpHeaders = hdrs
    override fun body(): InputStream = stream
    override fun sslSession(): Optional<SSLSession> = Optional.empty()
    override fun uri(): URI = req.uri()
    override fun version(): HttpClient.Version = HttpClient.Version.HTTP_1_1
}
