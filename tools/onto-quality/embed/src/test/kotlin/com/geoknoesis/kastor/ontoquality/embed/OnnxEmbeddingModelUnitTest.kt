// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

import org.junit.jupiter.api.io.TempDir
import java.nio.FloatBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class OnnxEmbeddingModelUnitTest {
    @TempDir
    lateinit var tempDir: Path

    private val minimalTokenizerJson =
        """
        {
          "truncation": { "max_length": 16 },
          "padding": { "pad_id": 0, "pad_type_id": 0 },
          "normalizer": { "type": "BertNormalizer", "clean_text": true, "handle_chinese_chars": true, "strip_accents": null, "lowercase": true },
          "pre_tokenizer": { "type": "BertPreTokenizer" },
          "post_processor": {
            "type": "TemplateProcessing",
            "single": [
              { "SpecialToken": { "id": "[CLS]", "type_id": 0 } },
              { "Sequence": { "id": "A", "type_id": 0 } },
              { "SpecialToken": { "id": "[SEP]", "type_id": 0 } }
            ],
            "special_tokens": {
              "[CLS]": { "id": "[CLS]", "ids": [101], "tokens": ["[CLS]"] },
              "[SEP]": { "id": "[SEP]", "ids": [102], "tokens": ["[SEP]"] }
            }
          },
          "model": {
            "type": "WordPiece",
            "unk_token": "[UNK]",
            "vocab": { "[PAD]": 0, "[UNK]": 100, "[CLS]": 101, "[SEP]": 102, "alpha": 10, "beta": 20, "gamma": 30, "delta": 40 }
          }
        }
        """.trimIndent()

    private class FakeSessionRunner(
        override val inputNames: List<String> = listOf("attention_mask", "input_ids", "token_type_ids"),
        override val outputNames: Set<String> = setOf("last_hidden_state"),
        private val dimension: Int = 2,
        private val rank2: Boolean = false,
        private val closeFailure: Throwable? = null,
    ) : SessionRunner {
        var closedCount = 0
        val recordedBatches = mutableListOf<Array<LongArray>>()
        val recordedMasks = mutableListOf<Array<LongArray>>()

        override fun run(
            inputIds: Array<LongArray>,
            attentionMask: Array<LongArray>,
            tokenTypeIds: Array<LongArray>,
            outputName: String,
        ): SessionOutput {
            recordedBatches.add(inputIds.map { it.copyOf() }.toTypedArray())
            recordedMasks.add(attentionMask.map { it.copyOf() }.toTypedArray())
            val batch = inputIds.size
            val seqLen = inputIds[0].size
            if (rank2) {
                val data = FloatArray(batch * dimension)
                for (b in 0 until batch) {
                    val sum = inputIds[b].sum().toFloat().coerceAtLeast(1f)
                    data[b * dimension] = sum
                    data[b * dimension + 1] = 1f
                }
                return SessionOutput(longArrayOf(batch.toLong(), dimension.toLong()), FloatBuffer.wrap(data))
            }
            val data = FloatArray(batch * seqLen * dimension)
            for (b in 0 until batch) {
                for (s in 0 until seqLen) {
                    val base = (b * seqLen + s) * dimension
                    if (attentionMask[b][s] == 0L) {
                        // Put huge garbage values in padded slots to prove masked pooling ignores them.
                        data[base] = 99999f
                        data[base + 1] = -99999f
                    } else {
                        val id = inputIds[b][s].toFloat()
                        data[base] = id
                        data[base + 1] = 10f
                    }
                }
            }
            return SessionOutput(
                longArrayOf(batch.toLong(), seqLen.toLong(), dimension.toLong()),
                FloatBuffer.wrap(data),
            )
        }

        override fun close() {
            closedCount++
            closeFailure?.let { throw it }
        }
    }

    @Test
    fun `batches, truncates preserving SEP, mean-pools with mask, L2-normalizes, and closes idempotently`() {
        val modelFile = tempDir.resolve("dummy.onnx").also { Files.writeString(it, "onnx-content") }
        val expectedHash = sha256("onnx-content".toByteArray())
        val tokenizer = WordPieceTokenizer.fromJson(minimalTokenizerJson)
        val runner = FakeSessionRunner(dimension = 2)

        val model = OnnxEmbeddingModel(
            modelPath = modelFile,
            tokenizer = tokenizer,
            runner = runner,
            name = "fake-minilm",
            dimension = 2,
            maxTokens = 4,
            tokenizerDescription = "fake-wp",
            batchSize = 2,
        )

        assertEquals(expectedHash, model.modelSha256)
        assertEquals(emptyList(), model.embed(emptyList()))

        val texts = listOf("alpha beta gamma delta", "alpha", "alpha beta")
        val vectors = model.embed(texts)
        assertEquals(3, vectors.size)
        // Batch size 2 -> 2 runner invocations.
        assertEquals(2, runner.recordedBatches.size)
        // Longest input ("alpha beta gamma delta") truncated to maxTokens=4 must end with [SEP]=102.
        val longestBatch = runner.recordedBatches.last()
        assertContentEquals(longArrayOf(101, 10, 20, 102), longestBatch.single())
        // Every output vector must be unit L2 norm and unaffected by garbage in padded slots.
        for (v in vectors) {
            assertEquals(2, v.size)
            val norm = sqrt(v[0].toDouble() * v[0] + v[1].toDouble() * v[1])
            assertTrue(abs(norm - 1.0) < 1e-5, "Expected unit norm, got $norm")
            assertTrue(v[0] > 0f && v[1] > 0f, "Masked mean pooling must ignore padded garbage: ${v.contentToString()}")
        }

        model.close()
        model.close()
        assertEquals(1, runner.closedCount)
        assertFailsWith<IllegalStateException> { model.embed(listOf("alpha")) }
    }

    @Test
    fun `supports rank-2 sentence_embedding output and propagates interruption`() {
        val modelFile = tempDir.resolve("rank2.onnx").also { Files.writeString(it, "rank2") }
        val tokenizer = WordPieceTokenizer.fromJson(minimalTokenizerJson)
        val runner = FakeSessionRunner(outputNames = setOf("sentence_embedding"), dimension = 2, rank2 = true)

        OnnxEmbeddingModel(
            modelPath = modelFile,
            tokenizer = tokenizer,
            runner = runner,
            name = "rank2-model",
            dimension = 2,
            maxTokens = 8,
            tokenizerDescription = "rank2-wp",
            knownModelSha256 = "a".repeat(64),
        ).use { model ->
            assertEquals("a".repeat(64), model.modelSha256)
            val vecs = model.embed(listOf("alpha", "beta"))
            assertEquals(2, vecs.size)
            assertTrue(vecs.all { abs(sqrt(it[0].toDouble() * it[0] + it[1].toDouble() * it[1]) - 1.0) < 1e-5 })

            Thread.currentThread().interrupt()
            assertFailsWith<InterruptedException> { model.embed(listOf("alpha")) }
        }
    }

    @Test
    fun `closes runner and attaches suppressed close failure when initialization fails`() {
        val modelFile = tempDir.resolve("bad.onnx").also { Files.writeString(it, "bad") }
        val tokenizer = WordPieceTokenizer.fromJson(minimalTokenizerJson)
        val primary = IllegalStateException("outputNames failure")
        val closeErr = RuntimeException("runner close failure")
        var closed = 0
        val failingRunner = object : SessionRunner {
            override val inputNames: List<String> = listOf("input_ids")
            override val outputNames: Set<String>
                get() = throw primary

            override fun run(
                inputIds: Array<LongArray>,
                attentionMask: Array<LongArray>,
                tokenTypeIds: Array<LongArray>,
                outputName: String,
            ): SessionOutput = error("unreachable")

            override fun close() {
                closed++
                throw closeErr
            }
        }

        val thrown = assertFailsWith<IllegalStateException> {
            OnnxEmbeddingModel(
                modelPath = modelFile,
                tokenizer = tokenizer,
                runner = failingRunner,
                name = "failing",
                dimension = 2,
                maxTokens = 8,
                tokenizerDescription = "wp",
            )
        }
        assertSame(primary, thrown)
        assertEquals(1, closed)
        assertEquals(listOf<Throwable>(closeErr), thrown.suppressed.toList())
    }

    @Test
    fun `fromLocalFiles verifies SHA-256 pins before native session creation and validates CLI sha pins`() {
        val onnx = tempDir.resolve("model.onnx").also { Files.writeString(it, "fake-onnx-bytes") }
        val tok = tempDir.resolve("tokenizer.json").also { Files.writeString(it, minimalTokenizerJson) }
        val goodModelSha = sha256("fake-onnx-bytes".toByteArray())
        val goodTokSha = sha256(minimalTokenizerJson.toByteArray())
        val wrongSha = "0".repeat(64)

        // Mismatched model SHA-256 must fail BEFORE OrtEnvironment/createSession is ever touched.
        val modelErr = assertFailsWith<IllegalArgumentException> {
            OnnxEmbeddingModel.fromLocalFiles(
                onnxPath = onnx,
                tokenizerPath = tok,
                name = "custom",
                dimension = 4,
                expectedModelSha256 = wrongSha,
            )
        }
        assertTrue(modelErr.message!!.contains("SHA-256 mismatch"), modelErr.message)

        // Mismatched tokenizer SHA-256 must fail BEFORE tokenizer parsing / session creation.
        val tokErr = assertFailsWith<IllegalArgumentException> {
            OnnxEmbeddingModel.fromLocalFiles(
                onnxPath = onnx,
                tokenizerPath = tok,
                name = "custom",
                dimension = 4,
                expectedModelSha256 = goodModelSha,
                expectedTokenizerSha256 = wrongSha,
            )
        }
        assertTrue(tokErr.message!!.contains("SHA-256 mismatch"), tokErr.message)

        // Invalid hex pin rejected.
        assertFailsWith<IllegalArgumentException> {
            OnnxEmbeddingModel.validateCliOptions(
                modelId = OnnxEmbeddingModel.MODEL_ID_CUSTOM,
                onnxPath = onnx,
                tokenizerPath = tok,
                embeddingDim = 4,
                maxTokens = 64,
                expectedModelSha256 = "not-a-sha",
                expectedTokenizerSha256 = null,
            )
        }

        // Valid pins pass CLI validation for custom model, rejected for bundled MiniLM.
        OnnxEmbeddingModel.validateCliOptions(
            modelId = OnnxEmbeddingModel.MODEL_ID_CUSTOM,
            onnxPath = onnx,
            tokenizerPath = tok,
            embeddingDim = 4,
            maxTokens = 64,
            expectedModelSha256 = goodModelSha,
            expectedTokenizerSha256 = goodTokSha,
        )
        assertFailsWith<IllegalArgumentException> {
            OnnxEmbeddingModel.validateCliOptions(
                modelId = OnnxEmbeddingModel.MODEL_ID_MINILM,
                onnxPath = null,
                tokenizerPath = null,
                embeddingDim = null,
                maxTokens = 64,
                expectedModelSha256 = goodModelSha,
                expectedTokenizerSha256 = null,
            )
        }
    }

    @Test
    fun `offline fromMiniLm fails immediately without network when cache is empty`() {
        val emptyCache = tempDir.resolve("empty-cache")
        val err = assertFailsWith<IllegalStateException> {
            OnnxEmbeddingModel.fromMiniLm(cacheRoot = emptyCache, maxTokens = 128, allowDownload = false)
        }
        assertTrue(err.message!!.contains("offline"), err.message)
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
