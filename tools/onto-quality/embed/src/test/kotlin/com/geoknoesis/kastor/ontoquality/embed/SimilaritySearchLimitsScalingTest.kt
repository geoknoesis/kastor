// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SimilaritySearchLimitsScalingTest {
    @Test
    fun `small vocabularies keep the fixed defaults`() {
        assertEquals(SimilaritySearchLimits(), SimilaritySearchLimits.forEntityCount(0))
        assertEquals(SimilaritySearchLimits(), SimilaritySearchLimits.forEntityCount(10))
        assertEquals(50_000_000L, SimilaritySearchLimits.forEntityCount(7_000).maxDistanceEvaluations)
    }

    @Test
    fun `work budget and deadline scale with the worst-case exact search cost`() {
        val scaled = SimilaritySearchLimits.forEntityCount(20_000)
        // n * n worst-case VP-tree query evaluations + n * bitLength(n) for tree construction: 400,000,000 + 20,000 * 15.
        assertEquals(400_300_000L, scaled.maxDistanceEvaluations)
        // 5,000 distance evaluations per millisecond, never below the 30 s default.
        assertEquals(Duration.ofMillis(80_060), scaled.timeout)
        assertEquals(1_000_000, scaled.maxPairs)
        // 10,000 entities need more work than the default but still fit in the default deadline.
        val medium = SimilaritySearchLimits.forEntityCount(10_000)
        assertEquals(100_140_000L, medium.maxDistanceEvaluations)
        assertEquals(Duration.ofSeconds(30), medium.timeout)
    }

    @Test
    fun `scaling does not overflow`() {
        val huge = SimilaritySearchLimits.forEntityCount(Int.MAX_VALUE)
        assertTrue(huge.maxDistanceEvaluations > 50_000_000L)
        assertTrue(huge.timeout > Duration.ofSeconds(30))
    }

    @Test
    fun `the scaled default deadline is capped at ten minutes`() {
        // 200,000 labels: about 2e10 worst-case evaluations, which the uncapped rule turned into a 66-minute deadline.
        val large = SimilaritySearchLimits.forEntityCount(200_000)
        assertEquals(Duration.ofMinutes(10), large.timeout)
        // The work budget is capped to what the deadline allows at 5,000 evaluations per millisecond.
        assertEquals(3_000_000_000L, large.maxDistanceEvaluations)
        assertEquals(large, SimilaritySearchLimits.forEntityCount(Int.MAX_VALUE))
        // Explicit overrides are not capped.
        val explicit = SimilarityLimitsPolicy.scaled(maxDistanceEvaluations = 10_000_000_000L, timeout = Duration.ofHours(2)).limitsFor(200_000)
        assertEquals(Duration.ofHours(2), explicit.timeout)
        assertEquals(10_000_000_000L, explicit.maxDistanceEvaluations)
    }

    @Test
    fun `scaled policy accepts a result-pair override`() {
        assertEquals(1_000_000, SimilarityLimitsPolicy.scaled().limitsFor(10).maxPairs)
        val limits = SimilarityLimitsPolicy.scaled(maxDistanceEvaluations = 7L, timeout = null, maxPairs = 5).limitsFor(10)
        assertEquals(5, limits.maxPairs)
        assertEquals(7L, limits.maxDistanceEvaluations)
        assertEquals(java.time.Duration.ofSeconds(30), limits.timeout)
    }

    @Test
    fun `value classes support equals, hashCode, toString, and copy`() {
        val limits = SimilaritySearchLimits(maxDistanceEvaluations = 100L, maxPairs = 50, timeout = Duration.ofSeconds(5))
        assertEquals(limits, limits)
        assertEquals(limits, limits.copy())
        assertEquals(limits.hashCode(), limits.copy().hashCode())
        assertTrue(limits.toString().contains("SimilaritySearchLimits("))
        assertTrue(!limits.equals("other"))
        assertTrue(limits != limits.copy(maxDistanceEvaluations = 200L))
        assertTrue(limits != limits.copy(maxPairs = 51))
        assertTrue(limits != limits.copy(timeout = Duration.ofSeconds(6)))

        val lsh = SimilaritySearchMode.ApproximateLsh(tables = 16, bitsPerTable = 8, seed = 7L)
        assertEquals(lsh, lsh)
        assertEquals(lsh, lsh.copy())
        assertEquals(lsh.hashCode(), lsh.copy().hashCode())
        assertTrue(lsh.toString().contains("ApproximateLsh("))
        assertTrue(!lsh.equals("other"))
        assertTrue(lsh != lsh.copy(tables = 17))
        assertTrue(lsh != lsh.copy(bitsPerTable = 9))
        assertTrue(lsh != lsh.copy(seed = 8L))

        val files = MiniLmFiles(java.nio.file.Path.of("model.onnx"), java.nio.file.Path.of("tokenizer.json"))
        assertEquals(files, files)
        assertEquals(files, files.copy())
        assertEquals(files.hashCode(), files.copy().hashCode())
        assertTrue(files.toString().contains("MiniLmFiles("))
        assertTrue(!files.equals("other"))
        assertTrue(files != files.copy(modelPath = java.nio.file.Path.of("other.onnx")))
        assertTrue(files != files.copy(tokenizerPath = java.nio.file.Path.of("other.json")))
    }
}
