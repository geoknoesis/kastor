// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.cert.Certificate
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory

class UrlLoadPinningTest {

    @Test
    fun `PinnedSocket connects to pinnedAddress even when endpoint names a different IP`() {
        val loopback = InetAddress.getByName("127.0.0.1")
        ServerSocket(0, 1, loopback).use { server ->
            val accepted = AtomicReference<InetAddress?>()
            val accepter = Thread {
                server.accept().use { client ->
                    accepted.set(client.localAddress)
                }
            }.apply { isDaemon = true; start() }

            // Pass a completely different (TEST-NET-1 documentation) IP as endpoint; PinnedSocket must ignore it
            // and connect strictly to pinnedAddress (127.0.0.1) on server.localPort.
            PinnedSocket(loopback).use { socket ->
                socket.connect(InetSocketAddress(InetAddress.getByName("192.0.2.1"), server.localPort), 2_000)
                assertTrue(socket.isConnected)
                assertEquals(loopback, socket.inetAddress)
            }
            accepter.join(2_000)
            assertEquals(loopback, accepted.get())
        }
    }

    @Test
    fun `PinnedSSLSocketFactory returns PinnedSocket and preserves original SNI host on TLS wrapping`() {
        val pinned = InetAddress.getByName("93.184.216.34")
        val seenHost = AtomicReference<String?>()
        val seenPort = AtomicInteger(-1)
        val fakeDelegate = object : SSLSocketFactory() {
            override fun getDefaultCipherSuites(): Array<String> = arrayOf("TLS_AES_128_GCM_SHA256")
            override fun getSupportedCipherSuites(): Array<String> = arrayOf("TLS_AES_128_GCM_SHA256")
            override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket {
                seenHost.set(host)
                seenPort.set(port)
                return s
            }
            override fun createSocket(host: String, port: Int): Socket = throw UnsupportedOperationException()
            override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket = throw UnsupportedOperationException()
            override fun createSocket(host: InetAddress, port: Int): Socket = throw UnsupportedOperationException()
            override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket = throw UnsupportedOperationException()
        }

        val factory = PinnedSSLSocketFactory(fakeDelegate, "example.org", pinned)
        val unconnected = factory.createSocket()
        assertInstanceOf(PinnedSocket::class.java, unconnected)
        assertEquals(pinned, (unconnected as PinnedSocket).pinnedAddress)

        // When HttpsClient layers TLS on top of the connected socket, the original hostname is preserved for SNI.
        factory.createSocket(unconnected, "example.org", 443, true)
        assertEquals("example.org", seenHost.get())
        assertEquals(443, seenPort.get())
        assertEquals(listOf("TLS_AES_128_GCM_SHA256"), factory.defaultCipherSuites.toList())
        assertEquals(listOf("TLS_AES_128_GCM_SHA256"), factory.supportedCipherSuites.toList())
    }

    @Test
    fun `openRdfUrlStream resolves public host once and pins validated IP on HttpsURLConnection`() {
        val publicIp = InetAddress.getByName("93.184.216.34")
        val lookups = AtomicInteger()
        // Simulated DNS rebinding: first lookup returns public IP, second lookup would return loopback!
        val rebindingPolicy = UrlAddressPolicy.publicAddresses { _ ->
            if (lookups.incrementAndGet() == 1) arrayOf(publicIp)
            else arrayOf(InetAddress.getByName("127.0.0.1"))
        }

        val pinnedFactory = AtomicReference<SSLSocketFactory?>()
        val runtime = UrlLoadRuntime(open = { uri ->
            object : HttpsURLConnection(uri.toURL()) {
                override fun connect() { connected = true }
                override fun disconnect() {}
                override fun usingProxy(): Boolean = false
                override fun getResponseCode(): Int = 200
                override fun getInputStream() = ByteArrayInputStream("<urn:s> <urn:p> <urn:o> .".toByteArray())
                override fun getCipherSuite(): String = "TLS_AES_128_GCM_SHA256"
                override fun getLocalCertificates(): Array<Certificate>? = null
                override fun getServerCertificates(): Array<Certificate> = emptyArray()
                override fun setSSLSocketFactory(sf: SSLSocketFactory?) {
                    pinnedFactory.set(sf)
                    super.setSSLSocketFactory(sf)
                }
            }
        })

        val options = UrlLoadOptions(addressPolicy = rebindingPolicy)
        openRdfUrlStream("https://rebind.example/data.ttl", RdfFormat.TURTLE, options, runtime).read { it.readBytes() }

        assertEquals(1, lookups.get(), "host must be resolved once per hop")
        val installed = assertInstanceOf(PinnedSSLSocketFactory::class.java, pinnedFactory.get())
        assertEquals("rebind.example", installed.targetHost)
        assertEquals(publicIp, installed.pinnedAddress)

        // Subsequent hop whose DNS now resolves to loopback is refused before connecting.
        assertThrows(RdfAddressRefusedException::class.java) {
            openRdfUrlStream("https://rebind.example/data.ttl", RdfFormat.TURTLE, options, runtime)
        }
    }

    @Test
    fun `plain http pinning rewrites authority to literal IP and computes Host header`() {
        val ipv4 = InetAddress.getByName("93.184.216.34")
        val ipv6 = InetAddress.getByName("2606:2800:220:1:248:1893:25c8:1946")

        val defaultPortUri = java.net.URI("http://example.org/a%20b?x=1#frag")
        assertEquals(
            java.net.URI("http://93.184.216.34/a%20b?x=1#frag"),
            UrlLoadPinning.pinnedHttpUri(defaultPortUri, ipv4),
        )
        assertEquals("example.org", UrlLoadPinning.hostHeaderValue(defaultPortUri))

        val explicitDefaultPort = java.net.URI("http://example.org:80/data.ttl")
        assertEquals("example.org", UrlLoadPinning.hostHeaderValue(explicitDefaultPort))

        val customPortUri = java.net.URI("http://example.org:8080/data.ttl")
        assertEquals(
            java.net.URI("http://93.184.216.34:8080/data.ttl"),
            UrlLoadPinning.pinnedHttpUri(customPortUri, ipv4),
        )
        assertEquals("example.org:8080", UrlLoadPinning.hostHeaderValue(customPortUri))

        val ipv6Pinned = UrlLoadPinning.pinnedHttpUri(customPortUri, ipv6)
        assertTrue(ipv6Pinned.host.startsWith("[") && ipv6Pinned.host.endsWith("]"), "IPv6 literal must be bracketed: $ipv6Pinned")
        assertEquals(8080, ipv6Pinned.port)
    }

    @Test
    fun `openPinned for plain http connects strictly to pinned loopback IP without resolving hostname`() {
        val loopback = InetAddress.getByName("127.0.0.1")
        val server = com.sun.net.httpserver.HttpServer.create(InetSocketAddress(loopback, 0), 0)
        try {
            val payload = "<urn:s> <urn:p> <urn:o> .\n"
            server.createContext("/data.ttl") { exchange ->
                val bytes = payload.toByteArray()
                exchange.responseHeaders.add("Content-Type", "text/turtle")
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            server.start()
            val port = server.address.port

            // Hostname 'rebind.invalid' cannot be resolved by DNS; openPinned must connect directly to 127.0.0.1.
            val logicalUri = java.net.URI("http://rebind.invalid:$port/data.ttl")
            val conn = UrlLoadPinning.openPinned(logicalUri, loopback) as java.net.HttpURLConnection
            try {
                assertEquals("127.0.0.1", conn.url.host)
                assertEquals(port, conn.url.port)
                assertEquals(200, conn.responseCode)
                assertEquals(payload, conn.inputStream.use { it.readBytes().decodeToString() })
            } finally {
                conn.disconnect()
            }
        } finally {
            server.stop(0)
        }
    }
}
