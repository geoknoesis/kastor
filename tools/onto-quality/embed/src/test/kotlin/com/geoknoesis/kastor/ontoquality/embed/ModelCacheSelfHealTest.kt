// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelCacheSelfHealTest {
    @TempDir lateinit var directory: Path

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun `corrupted cached asset is deleted and downloaded again once`() {
        val good = "model-bytes".toByteArray()
        val requests = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/good") { exchange ->
            requests.incrementAndGet()
            exchange.sendResponseHeaders(200, good.size.toLong())
            exchange.responseBody.use { it.write(good) }
        }
        server.createContext("/bad") { exchange ->
            requests.incrementAndGet()
            val bad = "tampered".toByteArray()
            exchange.sendResponseHeaders(200, bad.size.toLong())
            exchange.responseBody.use { it.write(bad) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val target = directory.resolve("model.onnx")
            Files.write(target, "truncated".toByteArray())

            ModelDownloader.ensureFile(target, URI("$base/good"), sha256(good), "fixture")
            assertContentEquals(good, Files.readAllBytes(target))
            assertEquals(1, requests.get())

            // An intact cache is used as-is.
            ModelDownloader.ensureFile(target, URI("$base/good"), sha256(good), "fixture")
            assertEquals(1, requests.get())

            // A corrupted cache whose re-download is also wrong fails once and leaves no cache entry behind.
            Files.write(target, "truncated".toByteArray())
            assertFailsWith<IllegalArgumentException> { ModelDownloader.ensureFile(target, URI("$base/bad"), sha256(good), "fixture") }
            assertEquals(2, requests.get())
            assertFalse(Files.exists(target))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `CLI option validation is separate from model loading`() {
        val minilm = OnnxEmbeddingModel.MODEL_ID_MINILM
        val custom = OnnxEmbeddingModel.MODEL_ID_CUSTOM
        OnnxEmbeddingModel.validateCliOptions(minilm, null, null, null, 512)
        OnnxEmbeddingModel.validateCliOptions(custom, directory.resolve("m.onnx"), directory.resolve("t.json"), 384, 512)
        assertEquals(
            "Do not use --onnx, --tokenizer, or --embedding-dim with bundled model $minilm",
            assertFailsWith<IllegalArgumentException> {
                OnnxEmbeddingModel.validateCliOptions(minilm, directory.resolve("m.onnx"), null, null, 512)
            }.message,
        )
        assertEquals(
            "maxTokens must be between 1 and 512",
            assertFailsWith<IllegalArgumentException> { OnnxEmbeddingModel.validateCliOptions(minilm, null, null, null, 513) }.message,
        )
        assertEquals(
            "--onnx is required when --model $custom",
            assertFailsWith<IllegalArgumentException> {
                OnnxEmbeddingModel.validateCliOptions(custom, null, directory.resolve("t.json"), 384, 512)
            }.message,
        )
        assertFailsWith<IllegalArgumentException> { OnnxEmbeddingModel.validateCliOptions("bogus", null, null, null, 512) }
    }

    @Test
    fun `offline mode fails fast on missing or corrupt cache without network calls and uses valid cache`() {
        val good = "cached-model-bytes".toByteArray()
        val goodHash = sha256(good)
        val requests = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/good") { exchange ->
            requests.incrementAndGet()
            exchange.sendResponseHeaders(200, good.size.toLong())
            exchange.responseBody.use { it.write(good) }
        }
        server.start()
        try {
            val uri = URI("http://127.0.0.1:${server.address.port}/good")
            val target = directory.resolve("offline.onnx")

            // Missing cache fails fast in offline mode with zero HTTP calls.
            val missing =
                assertFailsWith<IllegalStateException> {
                    ModelDownloader.ensureFile(target, uri, goodHash, "model.onnx", DownloadBudget(Duration.ofSeconds(10)), allowDownload = false)
                }
            assertTrue(missing.message!!.contains("offline"), missing.message)
            assertEquals(0, requests.get())

            // Corrupt cache fails fast in offline mode with zero HTTP calls and without mutating a potentially read-only cache dir.
            Files.write(target, "corrupt".toByteArray())
            assertFailsWith<IllegalStateException> {
                ModelDownloader.ensureFile(target, uri, goodHash, "model.onnx", DownloadBudget(Duration.ofSeconds(10)), allowDownload = false)
            }
            assertEquals(0, requests.get())
            assertTrue(Files.exists(target, LinkOption.NOFOLLOW_LINKS))

            // Valid cached file succeeds in offline mode with zero HTTP calls.
            Files.write(target, good)
            ModelDownloader.ensureFile(target, uri, goodHash, "model.onnx", DownloadBudget(Duration.ofSeconds(10)), allowDownload = false)
            assertEquals(0, requests.get())
        } finally {
            server.stop(0)
        }

        // Offline env / system property parsing.
        assertFalse(ModelDownloader.isOffline({ null }, { null }))
        assertTrue(ModelDownloader.isOffline({ if (it == ModelDownloader.OFFLINE_PROPERTY) "true" else null }, { null }))
        assertTrue(ModelDownloader.isOffline({ null }, { if (it == ModelDownloader.OFFLINE_ENV) "1" else null }))
        assertTrue(ModelDownloader.isOffline({ null }, { if (it == ModelDownloader.OFFLINE_ENV) "TRUE" else null }))
        assertFalse(ModelDownloader.isOffline({ "false" }, { "0" }))
    }

    @Test
    fun `symlinks in cache (live and dangling) are removed without following or touching target`() {
        val outside = directory.resolve("outside.txt").also { Files.writeString(it, "sensitive") }
        val liveLink = directory.resolve("live.onnx")
        val danglingLink = directory.resolve("dangling.onnx")
        val created =
            try {
                Files.createSymbolicLink(liveLink, outside)
                Files.createSymbolicLink(danglingLink, directory.resolve("does-not-exist"))
                true
            } catch (_: IOException) {
                false
            } catch (_: UnsupportedOperationException) {
                false
            }
        assumeTrue(created, "this platform or account cannot create symbolic links")

        val dummyUri = URI("http://127.0.0.1:1/never-called")
        assertFailsWith<IllegalStateException> {
            ModelDownloader.ensureFile(liveLink, dummyUri, sha256("sensitive".toByteArray()), "live", allowDownload = false)
        }
        assertFalse(Files.exists(liveLink, LinkOption.NOFOLLOW_LINKS), "live symlink must be deleted")
        assertEquals("sensitive", Files.readString(outside), "symlink target must never be modified or deleted")

        assertFailsWith<IllegalStateException> {
            ModelDownloader.ensureFile(danglingLink, dummyUri, "0".repeat(64), "dangling", allowDownload = false)
        }
        assertFalse(Files.exists(danglingLink, LinkOption.NOFOLLOW_LINKS), "dangling symlink must be deleted")
    }
}
