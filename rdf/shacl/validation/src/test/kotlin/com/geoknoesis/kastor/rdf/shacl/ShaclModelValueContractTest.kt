// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.provider.MemoryGraph
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class ShaclModelValueContractTest {

    private fun <T : Any> assertValueContract(base: T, same: T, diffs: List<T>, name: String) {
        assertEquals(base, base)
        assertEquals(base, same)
        assertEquals(base.hashCode(), same.hashCode())
        assertNotEquals(base, null)
        assertNotEquals(base, "other")
        assertTrue(base.toString().contains(name), base.toString())
        for (diff in diffs) {
            assertNotEquals(base, diff)
        }
    }

    @Test
    fun `ValidatorCapabilities and ShapeCacheStatistics and RegistryStatistics contracts`() {
        val caps = ValidatorCapabilities(true, true, false, false, false, false, false, false, false)
        assertValueContract(
            caps,
            caps.copy(),
            listOf(
                caps.copy(supportsShaclCore = false),
                caps.copy(supportsShaclSparql = false),
                caps.copy(supportsShaclJs = true),
                caps.copy(supportsShaclPy = true),
                caps.copy(supportsShaclDash = true),
                caps.copy(supportsCustomConstraints = true),
                caps.copy(supportsParallelValidation = true),
                caps.copy(supportsStreamingValidation = true),
                caps.copy(supportsIncrementalValidation = true),
                caps.copy(supportsRdf12TripleTermsInData = true),
                caps.copy(supportsRdf12TripleTermsInShapeParameters = true),
                caps.copy(maxGraphSize = 10L),
                caps.copy(performanceProfile = PerformanceProfile.FAST),
            ),
            "ValidatorCapabilities(",
        )

        val cacheStats = ShapeCacheStatistics(2, 1, 10L, 3L, 1L)
        assertValueContract(
            cacheStats,
            cacheStats.copy(),
            listOf(
                cacheStats.copy(entries = 5),
                cacheStats.copy(versionTags = 2),
                cacheStats.copy(hits = 11L),
                cacheStats.copy(misses = 4L),
                cacheStats.copy(evictions = 2L),
            ),
            "ShapeCacheStatistics(",
        )

        val regStats = RegistryStatistics(1, listOf(ValidationProfile.SHACL_CORE), emptyList(), mapOf(ValidationProfile.SHACL_CORE to listOf("kastor")))
        assertValueContract(
            regStats,
            regStats.copy(),
            listOf(
                regStats.copy(totalProviders = 2),
                regStats.copy(supportedProfiles = emptyList()),
                regStats.copy(unsupportedProfiles = listOf(ValidationProfile.SHACL_JS)),
                regStats.copy(providersByProfile = emptyMap()),
            ),
            "RegistryStatistics(",
        )
    }

    @Test
    @Suppress("DEPRECATION")
    fun `ValidationConfig models and shapes contracts`() {
        val cache = CacheConfig("v1", ShapesDigestMode.SHAPES_STRUCTURAL_DIGEST_V1)
        assertValueContract(cache, cache.copy(), listOf(cache.copy(shapesGraphVersion = "v2")), "CacheConfig(")

        val imp = ImportConfig(true, 16, false)
        assertValueContract(
            imp,
            imp.copy(),
            listOf(imp.copy(resolveOwlImports = false), imp.copy(maxImportDepth = 8), imp.copy(allowImportFetch = true)),
            "ImportConfig(",
        )

        val stream = StreamingConfigExtension(500, StreamingBufferPolicy.BATCH_FALLBACK)
        assertValueContract(
            stream,
            stream.copy(),
            listOf(stream.copy(maxPerFocusBuffer = 1000)),
            "StreamingConfigExtension(",
        )

        val g = Iri("urn:g")
        val ds = DatasetValidationConfig(g, mapOf(g to MemoryGraph(emptyList())), true, null)
        assertValueContract(
            ds,
            ds.copy(),
            listOf(
                ds.copy(shapesGraphNamedGraph = null),
                ds.copy(auxiliaryGraphs = emptyMap()),
                ds.copy(discoverShapesGraphFromData = false),
            ),
            "DatasetValidationConfig(",
        )

        val constraint = ShaclConstraint(ConstraintType.MIN_COUNT, "urn:p", ViolationSeverity.VIOLATION, "msg", mapOf("min" to 1))
        assertValueContract(
            constraint,
            constraint.copy(),
            listOf(
                constraint.copy(constraintType = ConstraintType.MAX_COUNT),
                constraint.copy(path = null),
                constraint.copy(severity = ViolationSeverity.WARNING),
                constraint.copy(message = null),
                constraint.copy(parameters = emptyMap()),
            ),
            "ShaclConstraint(",
        )

        val shape = ShaclShape("urn:shape", "urn:C", "urn:n", "urn:so", "urn:oo", false, true, listOf("urn:ig"), listOf(constraint))
        assertValueContract(
            shape,
            shape.copy(),
            listOf(
                shape.copy(shapeUri = "urn:other"),
                shape.copy(targetClass = null),
                shape.copy(targetNode = null),
                shape.copy(targetSubjectsOf = null),
                shape.copy(targetObjectsOf = null),
                shape.copy(deactivated = true),
                shape.copy(closed = false),
                shape.copy(ignoredProperties = emptyList()),
                shape.copy(constraints = emptyList()),
            ),
            "ShaclShape(",
        )
    }

    @Test
    fun `ValidationWarning ValidationStatistics and ValidationSummary contracts`() {
        val c = ShaclConstraint(ConstraintType.MIN_COUNT)
        val warn = ValidationWarning("w", Iri("urn:r"), "urn:s", c, "exp")
        assertValueContract(
            warn,
            warn.copy(),
            listOf(
                warn.copy(message = "w2"),
                warn.copy(resource = null),
                warn.copy(shapeUri = null),
                warn.copy(constraint = null),
                warn.copy(explanation = null),
            ),
            "ValidationWarning(",
        )

        val stats = ValidationStatistics(
            10, 8, 5, 4, 2,
            mapOf(ConstraintType.MIN_COUNT to 1),
            mapOf(ConstraintType.MIN_COUNT to 1),
            emptyMap(),
            Duration.ofMillis(3),
            128L,
        )
        assertValueContract(
            stats,
            stats.copy(),
            listOf(
                stats.copy(totalResources = 11),
                stats.copy(validatedResources = 9),
                stats.copy(totalConstraints = 6),
                stats.copy(validatedConstraints = 5),
                stats.copy(shapesProcessed = 3),
                stats.copy(constraintsByType = emptyMap()),
                stats.copy(violationsByType = emptyMap()),
                stats.copy(warningsByType = mapOf(ConstraintType.MIN_COUNT to 1)),
                stats.copy(averageValidationTimePerResource = Duration.ofMillis(4)),
                stats.copy(memoryUsage = null),
            ),
            "ValidationStatistics(",
        )

        val summary = ValidationSummary(
            false, 1,
            mapOf(ViolationSeverity.VIOLATION to 1),
            mapOf("urn:s" to 1),
            mapOf("MIN_COUNT" to 1),
            Duration.ofMillis(5),
            8, 4,
        )
        assertValueContract(
            summary,
            summary.copy(),
            listOf(
                summary.copy(isValid = true),
                summary.copy(totalViolations = 0),
                summary.copy(violationsBySeverity = emptyMap()),
                summary.copy(violationsByShape = emptyMap()),
                summary.copy(violationsByConstraint = emptyMap()),
                summary.copy(validationTime = Duration.ofMillis(6)),
                summary.copy(validatedResources = 9),
                summary.copy(validatedConstraints = 5),
            ),
            "ValidationSummary(",
        )
    }
}
