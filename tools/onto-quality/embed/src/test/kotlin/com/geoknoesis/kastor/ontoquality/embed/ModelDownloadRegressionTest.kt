// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Path
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

class ModelDownloadRegressionTest {
    @TempDir lateinit var directory: Path
    @Test fun `redirects are followed and corrupt downloads never become cache entries`() {
        val bytes = "model-test-data".toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/asset") { exchange ->
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/redirect") { exchange ->
            exchange.responseHeaders.add("Location", "/asset")
            exchange.sendResponseHeaders(302, -1); exchange.close()
        }
        server.start()
        try {
            val url = URI("http://127.0.0.1:${server.address.port}/redirect")
            val target = directory.resolve("asset")
            ModelDownloader.ensureFile(target, url, hash, "fixture")
            assertContentEquals(bytes, Files.readAllBytes(target))
            val bad = directory.resolve("bad")
            assertFailsWith<IllegalArgumentException> { ModelDownloader.ensureFile(bad, url, "0".repeat(64), "bad") }
            assertFalse(Files.exists(bad))
            Files.list(directory).use { files -> assertEquals(listOf(target), files.toList()) }
        } finally { server.stop(0) }
    }

    @Test fun `transient 429 and 503 responses retry up to 3 attempts while 404 fails immediately`() {
        val bytes = "retry-success-data".toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val flakyAttempts = AtomicInteger()
        val notFoundAttempts = AtomicInteger()
        val always503Attempts = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/flaky") { exchange ->
            when (flakyAttempts.incrementAndGet()) {
                1 -> {
                    exchange.responseHeaders.add("Retry-After", "0")
                    exchange.sendResponseHeaders(429, -1)
                    exchange.close()
                }
                2 -> {
                    exchange.sendResponseHeaders(503, -1)
                    exchange.close()
                }
                else -> {
                    exchange.sendResponseHeaders(200, bytes.size.toLong())
                    exchange.responseBody.use { it.write(bytes) }
                }
            }
        }
        server.createContext("/not-found") { exchange ->
            notFoundAttempts.incrementAndGet()
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.createContext("/always-503") { exchange ->
            always503Attempts.incrementAndGet()
            exchange.sendResponseHeaders(503, -1)
            exchange.close()
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val okTarget = directory.resolve("ok.onnx")
            ModelDownloader.ensureFile(
                target = okTarget,
                uri = URI("$base/flaky"),
                expectedSha256 = hash,
                label = "flaky",
                retryBaseDelay = Duration.ofMillis(1),
            )
            assertContentEquals(bytes, Files.readAllBytes(okTarget))
            assertEquals(3, flakyAttempts.get())

            assertFailsWith<IllegalArgumentException> {
                ModelDownloader.ensureFile(
                    target = directory.resolve("missing.onnx"),
                    uri = URI("$base/not-found"),
                    expectedSha256 = hash,
                    label = "missing",
                    retryBaseDelay = Duration.ofMillis(1),
                )
            }
            assertEquals(1, notFoundAttempts.get(), "404 must not retry")

            assertFailsWith<IllegalArgumentException> {
                ModelDownloader.ensureFile(
                    target = directory.resolve("exhausted.onnx"),
                    uri = URI("$base/always-503"),
                    expectedSha256 = hash,
                    label = "exhausted",
                    retryBaseDelay = Duration.ofMillis(1),
                )
            }
            assertEquals(ModelDownloader.MAX_DOWNLOAD_ATTEMPTS, always503Attempts.get())
        } finally { server.stop(0) }
    }

    @Test fun `mirror base URL override rewrites asset URIs and rejects credentials`() {
        val defaultAssets = ModelDownloader.resolveMiniLmAssets({ null }, { null })
        assertTrue(defaultAssets.all { it.uri.toString().startsWith("https://huggingface.co/") })

        val mirrorAssets = ModelDownloader.resolveMiniLmAssets(
            prop = { null },
            env = { if (it == ModelDownloader.MODEL_MIRROR_ENV) "https://mirror.corp.example/hf/" else null },
        )
        assertEquals(2, mirrorAssets.size)
        assertTrue(mirrorAssets[0].uri.toString().startsWith("https://mirror.corp.example/hf/sentence-transformers/"))
        assertTrue(mirrorAssets[1].uri.toString().endsWith("/tokenizer.json"))

        assertFailsWith<IllegalArgumentException> {
            ModelDownloader.resolveMirrorBaseUrl(
                prop = { if (it == ModelDownloader.MODEL_MIRROR_PROPERTY) "https://user:pass@mirror.example/hf" else null },
                env = { null },
            )
        }
        assertFailsWith<IllegalArgumentException> {
            ModelDownloader.resolveMirrorBaseUrl({ "ftp://mirror.example/hf" }, { null })
        }

        // Retry-After parsing (integer seconds and RFC 7231 HTTP-date).
        assertEquals(Duration.ofSeconds(12), ModelDownloader.parseRetryAfter("12"))
        assertEquals(
            Duration.ofSeconds(60),
            ModelDownloader.parseRetryAfter("Wed, 21 Oct 2015 07:28:00 GMT", nowEpochMillis = 1445412420000L),
        )
        assertNull(ModelDownloader.parseRetryAfter("not-a-date"))
    }
}
