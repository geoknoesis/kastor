// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.net.URLConnection
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory

/**
 * DNS-pinning helpers for [openRdfUrlStream] so an `http` or `https` request validated by
 * [UrlAddressPolicy.PUBLIC_ADDRESSES] connects only to the validated [InetAddress] (closing the DNS-rebinding TOCTOU
 * window) while preserving the original hostname for TLS SNI, certificate hostname verification, `Host` header, and
 * relative-IRI base resolution.
 */
internal object UrlLoadPinning {

    /**
     * Opens a direct (`Proxy.NO_PROXY`) connection for [uri], pinning [pinnedAddress]:
     * - For `https:`: keeps the original hostname URI and installs [PinnedSSLSocketFactory] (preserving TLS SNI,
     *   certificate hostname verification, and `Host` header).
     * - For plain `http:`: connects directly to the pinned literal IP URI with `Proxy.NO_PROXY` and sets an explicit
     *   `Host` header preserving the original host and non-default port.
     */
    fun openPinned(uri: URI, pinnedAddress: InetAddress): URLConnection {
        if (uri.scheme.equals("http", ignoreCase = true)) {
            val connection = pinnedHttpUri(uri, pinnedAddress).toURL().openConnection(Proxy.NO_PROXY)
            hostHeaderValue(uri)?.let { connection.setRequestProperty("Host", it) }
            return connection
        }
        val connection = uri.toURL().openConnection(Proxy.NO_PROXY)
        pinIfHttps(connection, uri.host, pinnedAddress)
        return connection
    }

    /** Formats [address] as a URI host literal (IPv6 bracketed, without scope id). */
    internal fun literalHost(address: InetAddress): String {
        val raw = address.hostAddress.substringBefore('%')
        return if (raw.contains(':')) "[$raw]" else raw
    }

    /** Rewrites [uri] to target [pinnedAddress] literally while preserving raw path, query, fragment, and port. */
    internal fun pinnedHttpUri(uri: URI, pinnedAddress: InetAddress): URI {
        val authority = buildString {
            uri.rawUserInfo?.let { append(it).append('@') }
            append(literalHost(pinnedAddress))
            if (uri.port >= 0) append(':').append(uri.port)
        }
        val raw = buildString {
            append(uri.scheme).append("://").append(authority)
            uri.rawPath?.let { append(it) }
            uri.rawQuery?.let { append('?').append(it) }
            uri.rawFragment?.let { append('#').append(it) }
        }
        return URI(raw)
    }

    /** Value for the HTTP `Host` header of [uri] (original host, plus `:port` when non-default). */
    internal fun hostHeaderValue(uri: URI): String? {
        val host = uri.host?.takeIf { it.isNotEmpty() } ?: return null
        val defaultPort = if (uri.scheme.equals("https", ignoreCase = true)) 443 else 80
        return if (uri.port >= 0 && uri.port != defaultPort) "$host:${uri.port}" else host
    }

    /** Installs [PinnedSSLSocketFactory] on [connection] when it is an [HttpsURLConnection]. */
    fun pinIfHttps(connection: URLConnection, host: String?, pinnedAddress: InetAddress) {
        if (connection is HttpsURLConnection && !host.isNullOrEmpty()) {
            connection.sslSocketFactory = PinnedSSLSocketFactory(connection.sslSocketFactory, host, pinnedAddress)
        }
    }
}

/**
 * Internal bridge exposing single-lookup DNS resolution and pinned URL connections to sibling Kastor modules
 * (such as `:rdf:sparql`).
 */
@InternalKastorApi
public object UrlLoadPinningSupport {
    /**
     * Evaluates [policy] for [uri]. When [policy] is backed by [UrlAddressPolicy.PUBLIC_ADDRESSES], resolves DNS
     * once and returns `(allowed, pinnedAddress)` so the caller can pin the TCP connection to `pinnedAddress`.
     */
    public fun resolvePinnedAddress(policy: UrlAddressPolicy, uri: URI): Pair<Boolean, InetAddress?> {
        val publicPolicy = UrlAddressPolicy.asPublicAddressesPolicy(policy)
        if (publicPolicy != null) {
            val resolved = publicPolicy.resolveAllowed(uri)
            return (resolved != null) to resolved?.firstOrNull()
        }
        return policy.allows(uri) to null
    }

    /** Opens a `Proxy.NO_PROXY` connection to [uri] pinned strictly to [pinnedAddress]. */
    public fun openPinned(uri: URI, pinnedAddress: InetAddress): URLConnection =
        UrlLoadPinning.openPinned(uri, pinnedAddress)
}

/**
 * Unconnected TCP socket that ignores any IP resolved later by the caller and connects exclusively to
 * [pinnedAddress] on the requested port.
 */
internal class PinnedSocket(val pinnedAddress: InetAddress) : Socket() {

    override fun connect(endpoint: SocketAddress) = connect(endpoint, 0)

    override fun connect(endpoint: SocketAddress, timeout: Int) {
        val port = (endpoint as? InetSocketAddress)?.port
            ?: throw IOException("Unsupported socket address: $endpoint")
        super.connect(InetSocketAddress(pinnedAddress, port), timeout)
    }
}

/**
 * [SSLSocketFactory] that forces TCP connections to [pinnedAddress] while delegating TLS handshakes (including
 * SNI and endpoint identification) to [delegate] with the original [targetHost].
 *
 * JDK's `HttpsClient` obtains an unconnected socket via [createSocket](), connects it, sees that the returned
 * [PinnedSocket] is not an `SSLSocket`, and layers TLS over it via `createSocket(socket, host, port, true)`.
 * All other overloads likewise connect to [pinnedAddress] before layering TLS with the original hostname.
 */
internal class PinnedSSLSocketFactory(
    private val delegate: SSLSocketFactory,
    val targetHost: String,
    val pinnedAddress: InetAddress,
) : SSLSocketFactory() {

    override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites

    override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

    override fun createSocket(): Socket = PinnedSocket(pinnedAddress)

    override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket =
        delegate.createSocket(s, host, port, autoClose)

    override fun createSocket(host: String, port: Int): Socket =
        connectAndWrap(host, port, null, 0)

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        connectAndWrap(host, port, localHost, localPort)

    override fun createSocket(host: InetAddress, port: Int): Socket =
        connectAndWrap(targetHost, port, null, 0)

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
        connectAndWrap(targetHost, port, localAddress, localPort)

    private fun connectAndWrap(sniHost: String, port: Int, localHost: InetAddress?, localPort: Int): Socket {
        val raw = PinnedSocket(pinnedAddress)
        try {
            if (localHost != null) raw.bind(InetSocketAddress(localHost, localPort))
            raw.connect(InetSocketAddress(pinnedAddress, port))
            return delegate.createSocket(raw, sniHost, port, true)
        } catch (e: Throwable) {
            runCatching { raw.close() }
            throw e
        }
    }
}
