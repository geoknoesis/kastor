// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

import org.slf4j.LoggerFactory
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Objects
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Typed local paths to cached `all-MiniLM-L6-v2` ONNX and tokenizer files (Java-friendly). */
public class MiniLmFiles(
    public val modelPath: Path,
    public val tokenizerPath: Path,
) {
    public fun copy(
        modelPath: Path = this.modelPath,
        tokenizerPath: Path = this.tokenizerPath,
    ): MiniLmFiles = MiniLmFiles(modelPath = modelPath, tokenizerPath = tokenizerPath)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MiniLmFiles) return false
        return modelPath == other.modelPath && tokenizerPath == other.tokenizerPath
    }

    override fun hashCode(): Int = Objects.hash(modelPath, tokenizerPath)

    override fun toString(): String = "MiniLmFiles(modelPath=$modelPath, tokenizerPath=$tokenizerPath)"
}

/**
 * Downloads `all-MiniLM-L6-v2` ONNX assets on first use.
 *
 * Cache root: system property [MODEL_CACHE_PROPERTY], env [MODEL_CACHE_ENV], or
 * `~/.kastor/onto-quality/models` by default. Files live under `<cache>/all-MiniLM-L6-v2/`.
 *
 * Base URL override for corporate mirrors / artifact proxies: system property [MODEL_MIRROR_PROPERTY]
 * or environment variable [MODEL_MIRROR_ENV].
 */
public object ModelDownloader {
    private val log = LoggerFactory.getLogger(ModelDownloader::class.java)

    public const val MODEL_CACHE_PROPERTY: String = "kastor.onto-quality.model-cache"
    public const val MODEL_CACHE_ENV: String = "KASTOR_MODEL_CACHE"

    /** System property (`true` or `1`) disabling model downloads for air-gapped deployments. */
    public const val OFFLINE_PROPERTY: String = "kastor.onto-quality.offline"

    /** Environment variable (`1` or `true`) disabling model downloads for air-gapped deployments. */
    public const val OFFLINE_ENV: String = "KASTOR_MODEL_OFFLINE"

    /** System property overriding the HuggingFace base URL (e.g. `https://mirror.internal/hf`). */
    public const val MODEL_MIRROR_PROPERTY: String = "kastor.onto-quality.modelMirror"

    /** Environment variable overriding the HuggingFace base URL (e.g. `https://mirror.internal/hf`). */
    public const val MODEL_MIRROR_ENV: String = "KASTOR_MODEL_MIRROR"

    private const val DEFAULT_BASE_URL = "https://huggingface.co"
    private const val MODEL_REL_PATH =
        "/sentence-transformers/all-MiniLM-L6-v2/resolve/1110a243fdf4706b3f48f1d95db1a4f5529b4d41/onnx/model.onnx"
    private const val TOKENIZER_REL_PATH =
        "/sentence-transformers/all-MiniLM-L6-v2/resolve/1110a243fdf4706b3f48f1d95db1a4f5529b4d41/tokenizer.json"

    /** Expected SHA-256 of `model.onnx` as distributed at calibration time. */
    public const val EXPECTED_MODEL_SHA256: String = "6fd5d72fe4589f189f8ebc006442dbb529bb7ce38f8082112682524616046452"

    /** Expected SHA-256 of `tokenizer.json`. */
    public const val EXPECTED_TOKENIZER_SHA256: String =
        "be50c3628f2bf5bb5e3a7f17b1f74611b2561a3a27eeab05e5aa30f411572037"

    /** How many times a caller re-attempts after *another* caller's in-flight attempt failed. */
    private const val MAX_SHARED_FAILURE_RETRIES = 3

    /** Maximum HTTP download attempts per file on transient errors (429/502/503/504 or IOException). */
    internal const val MAX_DOWNLOAD_ATTEMPTS = 3

    private val RETRYABLE_HTTP_STATUSES = setOf(429, 502, 503, 504)
    private val DEFAULT_RETRY_BASE_DELAY: Duration = Duration.ofMillis(200)
    private val MAX_RETRY_DELAY: Duration = Duration.ofSeconds(5)

    private val httpClient: HttpClient =
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(60)).followRedirects(HttpClient.Redirect.NORMAL).build()

    internal data class ModelAsset(val fileName: String, val uri: URI, val sha256: String)

    /** True when [OFFLINE_PROPERTY] or [OFFLINE_ENV] disables network downloads. */
    @JvmStatic
    public fun isOffline(): Boolean = isOffline(System::getProperty, System::getenv)

    internal fun isOffline(prop: (String) -> String?, env: (String) -> String?): Boolean =
        isTruthy(prop(OFFLINE_PROPERTY)) || isTruthy(env(OFFLINE_ENV))

    private fun isTruthy(value: String?): Boolean {
        val v = value?.trim() ?: return false
        return v == "1" || v.equals("true", ignoreCase = true)
    }

    /** Resolves the configured mirror base URL, or `https://huggingface.co` by default. */
    @JvmStatic
    public fun resolveMirrorBaseUrl(): String = resolveMirrorBaseUrl(System::getProperty, System::getenv)

    internal fun resolveMirrorBaseUrl(prop: (String) -> String?, env: (String) -> String?): String {
        val configured = prop(MODEL_MIRROR_PROPERTY)?.trim()?.takeIf { it.isNotEmpty() }
            ?: env(MODEL_MIRROR_ENV)?.trim()?.takeIf { it.isNotEmpty() }
            ?: return DEFAULT_BASE_URL
        val uri = try {
            URI.create(configured)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid model mirror URL '$configured': ${e.message}", e)
        }
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase()
        require(!host.isNullOrBlank()) { "Model mirror URL must include a host: '$configured'" }
        val isLoopback = host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "[::1]"
        require(scheme == "https" || (scheme == "http" && isLoopback)) {
            "Model mirror URL must use https (plain http is allowed only for loopback hosts): '$configured'"
        }
        require(uri.rawUserInfo == null) { "Model mirror URL must not embed credentials (userInfo)" }
        return configured.trimEnd('/')
    }

    internal fun resolveMiniLmAssets(
        prop: (String) -> String? = System::getProperty,
        env: (String) -> String? = System::getenv,
    ): List<ModelAsset> {
        val base = resolveMirrorBaseUrl(prop, env)
        return listOf(
            ModelAsset("model.onnx", URI.create("$base$MODEL_REL_PATH"), EXPECTED_MODEL_SHA256),
            ModelAsset("tokenizer.json", URI.create("$base$TOKENIZER_REL_PATH"), EXPECTED_TOKENIZER_SHA256),
        )
    }

    @JvmStatic
    public fun resolveCacheRoot(overrideCacheRoot: Path? = null): Path {
        if (overrideCacheRoot != null) return overrideCacheRoot.normalize()
        System.getProperty(MODEL_CACHE_PROPERTY)?.trim()?.takeIf { it.isNotEmpty() }?.let {
            return Path.of(it).normalize()
        }
        System.getenv(MODEL_CACHE_ENV)?.trim()?.takeIf { it.isNotEmpty() }?.let {
            return Path.of(it).normalize()
        }
        return Path.of(System.getProperty("user.home"), ".kastor", "onto-quality", "models")
    }

    @JvmStatic
    public fun resolveMiniLmDir(cacheRoot: Path = resolveCacheRoot()): Path =
        cacheRoot.resolve("all-MiniLM-L6-v2")

    private val inFlight = ConcurrentHashMap<Path, CompletableFuture<List<Path>>>()

    /** Java-friendly typed entrypoint returning [MiniLmFiles] under [cacheRoot]. */
    @JvmStatic
    @JvmOverloads
    public fun ensureMiniLm(
        cacheRoot: Path = resolveCacheRoot(),
        timeout: Duration = Duration.ofMinutes(10),
        allowDownload: Boolean = !isOffline(),
    ): MiniLmFiles {
        val files = ensureAssets(resolveMiniLmDir(cacheRoot), resolveMiniLmAssets(), timeout, allowDownload)
        return MiniLmFiles(modelPath = files[0], tokenizerPath = files[1])
    }

    public fun ensureMiniLmFiles(cacheRoot: Path = resolveCacheRoot()): Pair<Path, Path> =
        ensureMiniLmFiles(cacheRoot, Duration.ofMinutes(10), allowDownload = !isOffline())

    /** Concurrent callers share only an in-flight verification; digests are never trusted indefinitely. */
    public fun ensureMiniLmFiles(cacheRoot: Path, timeout: Duration): Pair<Path, Path> =
        ensureMiniLmFiles(cacheRoot, timeout, allowDownload = !isOffline())

    /**
     * Ensures MiniLM files exist in [cacheRoot] with valid SHA-256 digests. When [allowDownload] is false (air-gapped
     * mode), missing or corrupt cache entries fail immediately without making any network connection.
     */
    public fun ensureMiniLmFiles(cacheRoot: Path, timeout: Duration, allowDownload: Boolean): Pair<Path, Path> {
        val files = ensureMiniLm(cacheRoot, timeout, allowDownload)
        return files.modelPath to files.tokenizerPath
    }

    /**
     * Ensures every asset exists in [directory] with its expected digest, downloading as needed.
     *
     * Concurrent callers for the same directory wait on one in-flight attempt, but only its **success** is
     * shared: if that attempt fails (for example because its caller had a much shorter budget), each waiter
     * retries under its own [timeout], at most [MAX_SHARED_FAILURE_RETRIES] times.
     */
    internal fun ensureAssets(
        directory: Path,
        assets: List<ModelAsset>,
        timeout: Duration,
        allowDownload: Boolean = !isOffline(),
    ): List<Path> {
        val budget = DownloadBudget(timeout)
        val dir = directory.toAbsolutePath().normalize()
        if (!allowDownload) {
            // Read-only / air-gapped verification: never create directories, lockfiles, or delete files.
            if (!Files.isDirectory(dir)) {
                throw IllegalStateException(
                    "Model cache directory $dir does not exist and downloads are disabled (offline mode)"
                )
            }
            val key = dir.toRealPath()
            return assets.map { asset ->
                val target = key.resolve(asset.fileName)
                ensureFile(target, asset.uri, asset.sha256, asset.fileName, budget, allowDownload = false)
                target
            }
        }
        Files.createDirectories(dir)
        val key = dir.toRealPath()
        var sharedFailures = 0
        while (true) {
            val future = CompletableFuture<List<Path>>()
            val existing = inFlight.putIfAbsent(key, future)
            if (existing == null) return downloadAsOwner(key, assets, budget, allowDownload, future)
            try {
                return existing.get(budget.remaining().toNanos(), TimeUnit.NANOSECONDS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                budget.check()
                throw e
            } catch (_: TimeoutException) {
                throw SocketTimeoutException("Model initialization wait timed out")
            } catch (e: ExecutionException) {
                // Do not inherit another caller's failure: retry under this caller's own budget.
                inFlight.remove(key, existing)
                budget.check()
                if (++sharedFailures > MAX_SHARED_FAILURE_RETRIES) throw e.cause ?: e
                log.info("Concurrent model initialization failed ({}); retrying with this caller's budget", e.cause?.toString())
            }
        }
    }

    private fun downloadAsOwner(
        key: Path,
        assets: List<ModelAsset>,
        budget: DownloadBudget,
        allowDownload: Boolean,
        future: CompletableFuture<List<Path>>,
    ): List<Path> {
        try {
            val result = withModelCacheLock(key, budget) {
                assets.map { asset ->
                    val target = key.resolve(asset.fileName)
                    ensureFile(target, asset.uri, asset.sha256, asset.fileName, budget, allowDownload)
                    target
                }
            }
            future.complete(result)
            return result
        } catch (e: Throwable) {
            future.completeExceptionally(e)
            throw e
        } finally {
            inFlight.remove(key, future)
        }
    }

    internal fun ensureFile(
        target: Path,
        uri: URI,
        expectedSha256: String,
        label: String,
        budget: DownloadBudget = DownloadBudget(Duration.ofMinutes(10)),
        allowDownload: Boolean = !isOffline(),
        retryBaseDelay: Duration = DEFAULT_RETRY_BASE_DELAY,
    ) {
        budget.check()
        if (verifyExistingCache(target, expectedSha256, label, budget, allowDownload)) return
        if (!allowDownload) {
            throw IllegalStateException(
                "Cached $label at $target is missing or invalid and downloads are disabled " +
                    "(offline mode; unset $OFFLINE_ENV / $OFFLINE_PROPERTY or pre-populate the cache)",
            )
        }
        downloadWithRetries(target, uri, expectedSha256, label, budget, retryBaseDelay)
    }

    private fun verifyExistingCache(
        target: Path,
        expectedSha256: String,
        label: String,
        budget: DownloadBudget,
        allowDownload: Boolean,
    ): Boolean {
        if (Files.isSymbolicLink(target)) {
            if (allowDownload) {
                log.warn("Cached {} at {} is a symbolic link; deleting it", label, target)
                Files.deleteIfExists(target)
            } else {
                log.warn("Cached {} at {} is a symbolic link; refusing in offline read-only mode", label, target)
            }
            return false
        }
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return false
        if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            throw IllegalStateException("Cached $label at $target is not a regular file")
        }
        val hash = if (Files.size(target) <= 512L * 1024 * 1024) sha256Hex(target, budget) else null
        if (hash != null && hash.equals(expectedSha256, ignoreCase = true)) return true
        log.warn(
            "Cached {} at {} is corrupt ({}){}",
            label,
            target,
            if (hash == null) "larger than 512 MiB" else "SHA-256 $hash, expected $expectedSha256",
            if (allowDownload) "; deleting it and downloading again" else " (read-only offline mode: not modified)",
        )
        if (allowDownload) {
            Files.deleteIfExists(target)
        }
        return false
    }

    private class RetryableHttpException(val statusCode: Int, val retryAfter: Duration?, message: String) :
        IOException(message)

    private fun downloadWithRetries(
        target: Path,
        uri: URI,
        expectedSha256: String,
        label: String,
        budget: DownloadBudget,
        retryBaseDelay: Duration,
    ) {
        for (attempt in 1..MAX_DOWNLOAD_ATTEMPTS) {
            budget.check()
            try {
                downloadOnce(target, uri, expectedSha256, label, budget, attempt)
                return
            } catch (e: RetryableHttpException) {
                budget.check()
                if (attempt >= MAX_DOWNLOAD_ATTEMPTS) {
                    throw IllegalArgumentException("HTTP ${e.statusCode} downloading $label", e)
                }
                val delay = computeRetryDelay(attempt, retryBaseDelay, e.retryAfter, budget)
                log.warn("HTTP {} downloading {} (attempt {}/{}); retrying in {} ms", e.statusCode, label, attempt, MAX_DOWNLOAD_ATTEMPTS, delay.toMillis())
                sleepWithBudget(delay, budget)
            } catch (e: InterruptedIOException) {
                budget.check()
                throw e
            } catch (e: IOException) {
                budget.check()
                if (attempt >= MAX_DOWNLOAD_ATTEMPTS) throw e
                val delay = computeRetryDelay(attempt, retryBaseDelay, null, budget)
                log.warn("Transient I/O error downloading {} (attempt {}/{}): {}; retrying in {} ms", label, attempt, MAX_DOWNLOAD_ATTEMPTS, e.message, delay.toMillis())
                sleepWithBudget(delay, budget)
            }
        }
    }

    private fun downloadOnce(
        target: Path,
        uri: URI,
        expectedSha256: String,
        label: String,
        budget: DownloadBudget,
        attempt: Int,
    ) {
        log.info("Downloading {} from {} (attempt {}/{}) …", label, uri, attempt, MAX_DOWNLOAD_ATTEMPTS)
        val request = HttpRequest.newBuilder(uri).timeout(budget.remaining()).GET().build()
        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream())
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            budget.check()
            throw e
        }
        response.body().use { input ->
            val owner = Thread.currentThread()
            val watchdog = modelDownloadWatchdog.scheduleAtFixedRate({
                if (owner.isInterrupted || budget.expired()) runCatching { input.close() }
            }, 0, 10, TimeUnit.MILLISECONDS)
            try {
                val status = response.statusCode()
                if (status in RETRYABLE_HTTP_STATUSES) {
                    val retryAfter = parseRetryAfter(response.headers().firstValue("Retry-After").orElse(null))
                    throw RetryableHttpException(status, retryAfter, "HTTP $status downloading $label")
                }
                require(status in 200..299) { "HTTP $status downloading $label" }
                streamAndVerify(input, target, expectedSha256, label, budget)
            } catch (e: Exception) {
                budget.check()
                throw e
            } finally {
                watchdog.cancel(false)
            }
        }
    }

    private fun streamAndVerify(
        input: java.io.InputStream,
        target: Path,
        expectedSha256: String,
        label: String,
        budget: DownloadBudget,
    ) {
        val temporary = Files.createTempFile(target.parent, ".download-", ".tmp")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var count = 0L
            Files.newOutputStream(temporary).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    budget.check()
                    val n = input.read(buffer)
                    budget.check()
                    if (n < 0) break
                    count += n
                    require(count <= 512L * 1024 * 1024) { "Model asset exceeds 512 MiB" }
                    digest.update(buffer, 0, n)
                    output.write(buffer, 0, n)
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            require(hash.equals(expectedSha256, true)) { "SHA-256 mismatch downloading $label" }
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun computeRetryDelay(
        attempt: Int,
        baseDelay: Duration,
        retryAfter: Duration?,
        budget: DownloadBudget,
    ): Duration {
        val backoff = baseDelay.multipliedBy(1L shl (attempt - 1).coerceAtMost(4))
        val desired = (retryAfter ?: backoff).coerceIn(Duration.ZERO, MAX_RETRY_DELAY)
        val remaining = budget.remaining()
        return if (desired > remaining) remaining else desired
    }

    private fun sleepWithBudget(delay: Duration, budget: DownloadBudget) {
        val millis = delay.toMillis()
        if (millis <= 0L) return
        try {
            Thread.sleep(millis)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            budget.check()
            throw InterruptedIOException("Model download retry sleep interrupted").apply { initCause(e) }
        }
        budget.check()
    }

    internal fun parseRetryAfter(headerValue: String?, nowEpochMillis: Long = System.currentTimeMillis()): Duration? {
        val trimmed = headerValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        trimmed.toLongOrNull()?.let { seconds ->
            return if (seconds >= 0L) Duration.ofSeconds(seconds) else null
        }
        return try {
            val targetMillis = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
            Duration.ofMillis((targetMillis - nowEpochMillis).coerceAtLeast(0L))
        } catch (_: Exception) {
            null
        }
    }

    private fun sha256Hex(path: Path, budget: DownloadBudget): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                budget.check()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
