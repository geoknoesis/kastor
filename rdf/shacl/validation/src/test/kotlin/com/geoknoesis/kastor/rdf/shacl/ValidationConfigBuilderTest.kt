// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl

import com.geoknoesis.kastor.rdf.vocab.SHACL
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Duration

class ValidationConfigBuilderTest {

    @Test
    fun `builder and toBuilder round-trip every ValidationConfig field`() {
        val cache = CacheConfig()
        val imports = ImportConfig()
        val dataset = DatasetValidationConfig()
        val disallowed = setOf(SHACL.Violation, SHACL.Warning)

        val built = ValidationConfig.builder()
            .profile(ValidationProfile.SHACL_SPARQL)
            .strictMode(true)
            .includeWarnings(false)
            .maxViolations(42)
            .timeout(Duration.ofSeconds(90))
            .parallelValidation(false)
            .streamingMode(false)
            .validateClosedShapes(false)
            .providerId("kastor")
            .enginePreference(EnginePreference.NATIVE_FIRST)
            .maxRecursionDepth(16)
            .cache(cache)
            .imports(imports)
            .dataset(dataset)
            .allowTripleTermsInShapeParameters(true)
            .maxCombinedGraphTriples(250_000L)
            .unsupportedFeatures(UnsupportedFeatureHandling.IGNORE_WITH_WARNING)
            .maxPathValueNodes(10_000)
            .conformanceDisallows(disallowed)
            .patternTimeout(Duration.ofMillis(250))
            .build()

        assertEquals(ValidationProfile.SHACL_SPARQL, built.profile)
        assertEquals(true, built.strictMode)
        assertEquals(false, built.includeWarnings)
        assertEquals(42, built.maxViolations)
        assertEquals(Duration.ofSeconds(90), built.timeout)
        assertEquals(false, built.validateClosedShapes)
        assertEquals("kastor", built.providerId)
        assertEquals(EnginePreference.NATIVE_FIRST, built.enginePreference)
        assertEquals(16, built.maxRecursionDepth)
        assertEquals(cache, built.cache)
        assertEquals(imports, built.imports)
        assertEquals(dataset, built.dataset)
        assertEquals(true, built.allowTripleTermsInShapeParameters)
        assertEquals(250_000L, built.maxCombinedGraphTriples)
        assertEquals(UnsupportedFeatureHandling.IGNORE_WITH_WARNING, built.unsupportedFeatures)
        assertEquals(10_000, built.maxPathValueNodes)
        assertEquals(disallowed, built.conformanceDisallows)
        assertEquals(Duration.ofMillis(250), built.patternTimeout)

        val roundTripped = built.toBuilder().maxViolations(99).build()
        assertEquals(99, roundTripped.maxViolations)
        assertEquals(built.copy(maxViolations = 99), roundTripped)
    }
}
