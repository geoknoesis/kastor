// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import org.slf4j.LoggerFactory
import java.nio.FloatBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.min

/** Abstraction over an ONNX inference session so the full embedding pipeline can be unit-tested offline. */
internal interface SessionRunner : AutoCloseable {
    val inputNames: List<String>
    val outputNames: Set<String>

    fun run(
        inputIds: Array<LongArray>,
        attentionMask: Array<LongArray>,
        tokenTypeIds: Array<LongArray>,
        outputName: String,
    ): SessionOutput
}

internal class SessionOutput(
    val shape: LongArray,
    val data: FloatBuffer,
)

private class OrtSessionRunner(
    modelPath: Path,
    private val modelName: String,
    intraOpThreads: Int,
) : SessionRunner {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(intraOpThreads)
        env.createSession(modelPath.toString(), options)
    }

    override val inputNames: List<String> = closingOnFailure(session) { session.inputNames.toList().sorted() }
    override val outputNames: Set<String> = closingOnFailure(session) { session.outputNames.toSet() }

    override fun run(
        inputIds: Array<LongArray>,
        attentionMask: Array<LongArray>,
        tokenTypeIds: Array<LongArray>,
        outputName: String,
    ): SessionOutput {
        val inputs = LinkedHashMap<String, OnnxTensor>()
        return closeAllOnExit(inputs.values) {
            for (inputName in inputNames) {
                inputs[inputName] = createTensorForInput(inputName, inputIds, attentionMask, tokenTypeIds)
            }
            session.run(inputs).use { result ->
                val tensor = result.get(outputName).orElseThrow() as OnnxTensor
                val shape = (tensor.info as TensorInfo).shape.copyOf()
                val src = tensor.floatBuffer
                val copy = FloatArray(src.remaining())
                src.get(copy)
                SessionOutput(shape, FloatBuffer.wrap(copy))
            }
        }
    }

    private fun createTensorForInput(
        inputName: String,
        inputIds: Array<LongArray>,
        attentionMask: Array<LongArray>,
        tokenTypeIds: Array<LongArray>,
    ): OnnxTensor =
        when {
            inputName.equals("input_ids", ignoreCase = true) -> OnnxTensor.createTensor(env, inputIds)
            inputName.equals("attention_mask", ignoreCase = true) -> OnnxTensor.createTensor(env, attentionMask)
            inputName.equals("token_type_ids", ignoreCase = true) -> OnnxTensor.createTensor(env, tokenTypeIds)
            inputName.contains("attention", ignoreCase = true) -> OnnxTensor.createTensor(env, attentionMask)
            inputName.contains("token_type", ignoreCase = true) -> OnnxTensor.createTensor(env, tokenTypeIds)
            inputName.contains("input", ignoreCase = true) -> OnnxTensor.createTensor(env, inputIds)
            else -> throw IllegalStateException(
                "Unknown ONNX input '$inputName' for model '$modelName' " +
                    "(expected input_ids / attention_mask / token_type_ids)",
            )
        }

    override fun close() {
        session.close()
    }
}

/**
 * BERT-style sentence embedding from a local ONNX model plus HuggingFace WordPiece `tokenizer.json`.
 *
 * Uses a pure-JVM [WordPieceTokenizer] with zero runtime native downloads (100% air-gapped compatible across
 * Linux, Windows, macOS, ARM64, and Alpine). The bundled preset loads `all-MiniLM-L6-v2`. For domain models
 * (e.g. BioBERT / PubMedBERT), pass your own ONNX export and `tokenizer.json` exposing `input_ids`,
 * `attention_mask`, and (if present) `token_type_ids`.
 *
 * Thread-safe: a single [SessionRunner] and tokenizer are shared; inference is serialized.
 */
public class OnnxEmbeddingModel internal constructor(
    modelPath: Path,
    private val tokenizer: WordPieceTokenizer,
    private val runner: SessionRunner,
    override val name: String,
    override val dimension: Int,
    override val maxTokens: Int,
    override val tokenizerDescription: String,
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
    private val knownModelSha256: String? = null,
) : EmbeddingModel, AutoCloseable {
    /** ONNX file used for loading and provenance hashing. */
    public val onnxModelPath: Path = modelPath.toAbsolutePath().normalize()

    /**
     * SHA-256 of [onnxModelPath], computed at most once per model instance (the bundled MiniLM or pinned local
     * models reuse the digest already verified on load).
     */
    public val modelSha256: String by lazy { knownModelSha256 ?: sha256Hex(onnxModelPath) }

    private val log = LoggerFactory.getLogger(OnnxEmbeddingModel::class.java)
    private var closed = false
    private val inferenceLock = ReentrantLock()

    private val inputNames: List<String> = closingOnFailure(runner) { runner.inputNames }
    private val outputName: String = closingOnFailure(runner) { EmbeddingBatching.selectOutput(runner.outputNames) }

    init {
        require(dimension > 0) { "dimension must be positive" }
        require(maxTokens > 0) { "maxTokens must be positive" }
        require(batchSize > 0) { "batchSize must be positive" }
        log.info(
            "Loaded ONNX embedding model '{}' from {} (inputs: {}, output: {}, batchSize: {})",
            name,
            onnxModelPath,
            inputNames,
            outputName,
            batchSize,
        )
    }

    @Throws(InterruptedException::class)
    override fun embed(texts: List<String>): List<FloatArray> = inferenceLock.withLock {
        check(!closed) { "Embedding model is closed" }
        // Tokenised one batch at a time: the encodings of a large vocabulary are never all in memory.
        EmbeddingBatching.embedInBatches(
            texts = texts,
            batchSize = batchSize,
            encode = { tokenizer.encode(it, addSpecialTokens = true, maxLength = maxTokens) },
            embedBatch = ::embedBatch,
        )
    }

    override fun close(): Unit = inferenceLock.withLock {
        if (!closed) {
            closed = true
            closeAllOnExit(listOf(runner)) {}
        }
    }

    private fun embedBatch(encodings: List<WordPieceEncoding>): List<FloatArray> {
        val seqLen = min(encodings.maxOf { it.ids.size }, maxTokens).coerceAtLeast(1)
        val batch = encodings.size
        val inputIds = Array(batch) { LongArray(seqLen) }
        val typeIds = Array(batch) { LongArray(seqLen) }
        val attnMask = Array(batch) { LongArray(seqLen) }

        for ((i, enc) in encodings.withIndex()) {
            val special = enc.specialTokenMask
            val keepLast = special.isNotEmpty() && special[special.size - 1] == 1L
            inputIds[i] = EmbeddingBatching.fit(enc.ids, seqLen, keepLast, tokenizer.padId)
            typeIds[i] = EmbeddingBatching.fit(enc.typeIds, seqLen, keepLast, tokenizer.padTypeId)
            attnMask[i] = EmbeddingBatching.fit(enc.attentionMask, seqLen, keepLast, 0L)
        }

        val output = runner.run(inputIds, attnMask, typeIds, outputName)
        return EmbeddingBatching.pool(output.shape, output.data, attnMask, batch, seqLen, dimension)
    }

    public companion object {
        public const val MODEL_ID_MINILM: String = "all-MiniLM-L6-v2"
        public const val MODEL_ID_CUSTOM: String = "custom"

        private const val DEFAULT_BATCH_SIZE = 8
        private const val DEFAULT_INTRA_OP_THREADS = 1

        /** Position-embedding limit of BERT-base style models such as MiniLM. */
        private const val MINILM_MAX_POSITIONS = 512

        private const val MINILM_TOKENIZER_NOTE =
            "sentence-transformers/all-MiniLM-L6-v2 (WordPiece)"

        private val SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")

        /**
         * Loads (or reuses cached) MiniLM files under [cacheRoot], defaulting to [ModelDownloader.resolveCacheRoot].
         * Respects [ModelDownloader.isOffline] (`KASTOR_MODEL_OFFLINE=1` / `-Dkastor.onto-quality.offline=true`).
         *
         * @param maxTokens truncation length (1–512).
         */
        @JvmStatic
        @JvmOverloads
        public fun fromMiniLm(cacheRoot: Path? = null, maxTokens: Int = MINILM_MAX_POSITIONS): OnnxEmbeddingModel =
            fromMiniLm(cacheRoot, maxTokens, allowDownload = !ModelDownloader.isOffline())

        /**
         * Loads cached MiniLM files under [cacheRoot], optionally disallowing network downloads ([allowDownload] = false)
         * for air-gapped deployments.
         *
         * @param maxTokens truncation length (1–512).
         */
        @JvmStatic
        public fun fromMiniLm(cacheRoot: Path?, maxTokens: Int, allowDownload: Boolean): OnnxEmbeddingModel =
            fromMiniLm(cacheRoot, maxTokens, allowDownload, DEFAULT_INTRA_OP_THREADS, DEFAULT_BATCH_SIZE)

        /**
         * Loads cached MiniLM files under [cacheRoot] with explicit threading and batch size controls.
         */
        @JvmStatic
        public fun fromMiniLm(
            cacheRoot: Path?,
            maxTokens: Int,
            allowDownload: Boolean,
            intraOpThreads: Int,
            batchSize: Int,
        ): OnnxEmbeddingModel {
            require(maxTokens in 1..MINILM_MAX_POSITIONS) { "maxTokens must be between 1 and $MINILM_MAX_POSITIONS" }
            require(intraOpThreads > 0) { "intraOpThreads must be positive" }
            require(batchSize > 0) { "batchSize must be positive" }
            val files =
                ModelDownloader.ensureMiniLm(
                    cacheRoot = ModelDownloader.resolveCacheRoot(cacheRoot),
                    timeout = Duration.ofMinutes(10),
                    allowDownload = allowDownload,
                )
            val tokenizer = WordPieceTokenizer.fromFile(files.tokenizerPath)
            val runner = OrtSessionRunner(files.modelPath, MODEL_ID_MINILM, intraOpThreads)
            return OnnxEmbeddingModel(
                modelPath = files.modelPath,
                tokenizer = tokenizer,
                runner = runner,
                name = MODEL_ID_MINILM,
                dimension = 384,
                maxTokens = maxTokens,
                tokenizerDescription = MINILM_TOKENIZER_NOTE,
                batchSize = batchSize,
                knownModelSha256 = ModelDownloader.EXPECTED_MODEL_SHA256,
            )
        }

        /**
         * Loads a user-supplied ONNX embedding model and HuggingFace WordPiece `tokenizer.json`.
         *
         * When [expectedModelSha256] or [expectedTokenizerSha256] are supplied, SHA-256 verification runs
         * *before* parsing the tokenizer or loading the ONNX model into native memory.
         */
        @JvmStatic
        @JvmOverloads
        public fun fromLocalFiles(
            onnxPath: Path,
            tokenizerPath: Path,
            name: String,
            dimension: Int,
            maxTokens: Int = 512,
            tokenizerDescription: String = name,
            expectedModelSha256: String? = null,
            expectedTokenizerSha256: String? = null,
            intraOpThreads: Int = DEFAULT_INTRA_OP_THREADS,
            batchSize: Int = DEFAULT_BATCH_SIZE,
        ): OnnxEmbeddingModel {
            require(Files.isRegularFile(onnxPath)) { "ONNX path is not a file: $onnxPath" }
            require(Files.isRegularFile(tokenizerPath)) { "Tokenizer path is not a file: $tokenizerPath" }
            require(dimension > 0) { "dimension must be positive" }
            require(maxTokens > 0) { "maxTokens must be positive" }
            require(intraOpThreads > 0) { "intraOpThreads must be positive" }
            require(batchSize > 0) { "batchSize must be positive" }

            val verifiedModelSha = expectedModelSha256?.let { verifySha256(onnxPath, it, "ONNX model") }
            expectedTokenizerSha256?.let { verifySha256(tokenizerPath, it, "tokenizer") }

            val tokenizer = WordPieceTokenizer.fromFile(tokenizerPath)
            val runner = OrtSessionRunner(onnxPath, name, intraOpThreads)
            return OnnxEmbeddingModel(
                modelPath = onnxPath,
                tokenizer = tokenizer,
                runner = runner,
                name = name,
                dimension = dimension,
                maxTokens = maxTokens,
                tokenizerDescription = tokenizerDescription,
                batchSize = batchSize,
                knownModelSha256 = verifiedModelSha,
            )
        }

        /**
         * Resolves CLI-style options: bundled MiniLM or a local ONNX + tokenizer.
         *
         * @throws IllegalArgumentException with a user-facing message if options are inconsistent.
         */
        @JvmStatic
        @JvmOverloads
        public fun fromCliOptions(
            modelId: String,
            cacheRoot: Path? = null,
            onnxPath: Path? = null,
            tokenizerPath: Path? = null,
            embeddingDim: Int? = null,
            maxTokens: Int = 512,
            displayName: String? = null,
            tokenizerNote: String? = null,
            expectedModelSha256: String? = null,
            expectedTokenizerSha256: String? = null,
            intraOpThreads: Int = DEFAULT_INTRA_OP_THREADS,
            batchSize: Int = DEFAULT_BATCH_SIZE,
        ): OnnxEmbeddingModel {
            validateCliOptions(
                modelId = modelId,
                onnxPath = onnxPath,
                tokenizerPath = tokenizerPath,
                embeddingDim = embeddingDim,
                maxTokens = maxTokens,
                expectedModelSha256 = expectedModelSha256,
                expectedTokenizerSha256 = expectedTokenizerSha256,
            )
            val id = modelId.trim()
            return when {
                id.equals(MODEL_ID_MINILM, ignoreCase = true) ->
                    fromMiniLm(cacheRoot, maxTokens, !ModelDownloader.isOffline(), intraOpThreads, batchSize)

                id.equals(MODEL_ID_CUSTOM, ignoreCase = true) -> {
                    val onnx = requireNotNull(onnxPath)
                    val tok = requireNotNull(tokenizerPath)
                    val dim = requireNotNull(embeddingDim)
                    val label =
                        displayName?.takeIf { it.isNotBlank() }
                            ?: onnx.fileName.toString().removeSuffix(".onnx").removeSuffix(".onnx.gz")
                    val tokNote = tokenizerNote?.takeIf { it.isNotBlank() } ?: label
                    fromLocalFiles(
                        onnxPath = onnx,
                        tokenizerPath = tok,
                        name = label,
                        dimension = dim,
                        maxTokens = maxTokens,
                        tokenizerDescription = tokNote,
                        expectedModelSha256 = expectedModelSha256,
                        expectedTokenizerSha256 = expectedTokenizerSha256,
                        intraOpThreads = intraOpThreads,
                        batchSize = batchSize,
                    )
                }

                else -> throw IllegalArgumentException(unknownModelMessage(modelId))
            }
        }

        /**
         * Checks CLI embedding options for consistency without touching the network or the file system, so callers
         * can report configuration errors separately from model download / load failures.
         */
        @JvmStatic
        public fun validateCliOptions(
            modelId: String,
            onnxPath: Path?,
            tokenizerPath: Path?,
            embeddingDim: Int?,
            maxTokens: Int,
        ) {
            validateCliOptions(modelId, onnxPath, tokenizerPath, embeddingDim, maxTokens, null, null)
        }

        /**
         * Checks CLI embedding options including optional SHA-256 pins for consistency without touching the network
         * or the file system.
         */
        @JvmStatic
        public fun validateCliOptions(
            modelId: String,
            onnxPath: Path?,
            tokenizerPath: Path?,
            embeddingDim: Int?,
            maxTokens: Int,
            expectedModelSha256: String?,
            expectedTokenizerSha256: String?,
        ) {
            val id = modelId.trim()
            when {
                id.equals(MODEL_ID_MINILM, ignoreCase = true) -> {
                    require(onnxPath == null && tokenizerPath == null && embeddingDim == null) {
                        "Do not use --onnx, --tokenizer, or --embedding-dim with bundled model $MODEL_ID_MINILM"
                    }
                    require(expectedModelSha256 == null && expectedTokenizerSha256 == null) {
                        "Do not use --onnx-sha256 or --tokenizer-sha256 with bundled model $MODEL_ID_MINILM (digests are pinned)"
                    }
                    require(maxTokens in 1..MINILM_MAX_POSITIONS) { "maxTokens must be between 1 and $MINILM_MAX_POSITIONS" }
                }
                id.equals(MODEL_ID_CUSTOM, ignoreCase = true) -> {
                    require(onnxPath != null) { "--onnx is required when --model $MODEL_ID_CUSTOM" }
                    require(tokenizerPath != null) { "--tokenizer is required when --model $MODEL_ID_CUSTOM" }
                    require(embeddingDim != null) { "--embedding-dim is required when --model $MODEL_ID_CUSTOM" }
                    require(embeddingDim > 0) { "dimension must be positive" }
                    require(maxTokens > 0) { "maxTokens must be positive" }
                    expectedModelSha256?.let { validateSha256Format(it, "--onnx-sha256") }
                    expectedTokenizerSha256?.let { validateSha256Format(it, "--tokenizer-sha256") }
                }
                else -> throw IllegalArgumentException(unknownModelMessage(modelId))
            }
        }

        private fun unknownModelMessage(modelId: String): String =
            "Unknown --model '$modelId'. Use $MODEL_ID_MINILM (bundled) or $MODEL_ID_CUSTOM " +
                "with --onnx, --tokenizer, and --embedding-dim."

        internal fun validateSha256Format(expected: String, label: String): String {
            val normalized = expected.trim().lowercase()
            require(SHA256_REGEX.matches(normalized)) {
                "Invalid SHA-256 digest for $label: expected 64 hexadecimal characters"
            }
            return normalized
        }

        internal fun verifySha256(path: Path, expected: String, label: String): String {
            val normalizedExpected = validateSha256Format(expected, label)
            val actual = sha256Hex(path)
            require(actual.equals(normalizedExpected, ignoreCase = true)) {
                "SHA-256 mismatch for $label at $path: expected $normalizedExpected, got $actual"
            }
            return actual
        }

        internal fun sha256Hex(path: Path): String {
            val digest = MessageDigest.getInstance("SHA-256")
            Files.newInputStream(path).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    check(!Thread.currentThread().isInterrupted) { "Model hashing interrupted" }
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { b -> "%02x".format(b) }
        }
    }
}

/**
 * [block], or, when it throws, [resources] closed in order (a failure to close is added to the thrown exception as
 * suppressed) and the exception rethrown. Used while a native resource is half initialised.
 */
internal inline fun <T> closingOnFailure(vararg resources: AutoCloseable, block: () -> T): T =
    try {
        block()
    } catch (e: Throwable) {
        for (resource in resources) {
            try {
                resource.close()
            } catch (closeFailure: Throwable) {
                e.addSuppressed(closeFailure)
            }
        }
        throw e
    }

/**
 * Executes [block] and unconditionally closes every resource in [resources] on exit (normal or exceptional),
 * accumulating close failures as suppressed exceptions so a single close failure never leaks remaining resources
 * or masks a primary exception thrown by [block].
 */
internal inline fun <T> closeAllOnExit(resources: Iterable<AutoCloseable>, block: () -> T): T {
    var primary: Throwable? = null
    return try {
        block()
    } catch (e: Throwable) {
        primary = e
        throw e
    } finally {
        var closeFailure: Throwable? = null
        for (resource in resources) {
            try {
                resource.close()
            } catch (e: Throwable) {
                if (primary != null) {
                    primary.addSuppressed(e)
                } else if (closeFailure == null) {
                    closeFailure = e
                } else {
                    closeFailure.addSuppressed(e)
                }
            }
        }
        if (primary == null && closeFailure != null) throw closeFailure
    }
}
