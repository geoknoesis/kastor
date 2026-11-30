// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality

import com.geoknoesis.kastor.ontoquality.catalog.BundledCatalogs
import com.geoknoesis.kastor.ontoquality.catalog.EvaluationScopes
import com.geoknoesis.kastor.ontoquality.embed.EnrichmentVocabulary
import com.geoknoesis.kastor.ontoquality.reasoning.KASTOR_DOC_K07_SHAPE_URI
import com.geoknoesis.kastor.rdf.Iri
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Verifies that all production shape libraries and vocabulary constants use canonical `https://w3id.org/kastor/...`
 * namespaces rather than placeholder `example.org` IRIs.
 */
class NamespaceMigrationTest {
    private val forbiddenPatterns =
        listOf(
            "example.org/owl-quality",
            "example[.]org/owl-quality",
            "example.org/skos-validation",
            "example.org/shacl-qc-design",
            "example.org/oops-pitfall-registry",
        )

    private val shapeResources =
        listOf(
            "shapes/owl-quality-shacl.ttl",
            "shapes/skos-validation-shacl.ttl",
            "shapes/embedding-quality-shacl.ttl",
            "shapes/modern-engineering-shacl.ttl",
            "shapes/rdf12-quality-shacl.ttl",
            "shapes/oops-pitfall-registry-shacl.ttl",
            "shapes/shacl-qc-design-shacl.ttl",
            "shapes/dq-constraints-shacl.ttl",
        )

    @Test
    fun `no bundled shape resource contains legacy example_org namespaces`() {
        for (resource in shapeResources) {
            val text =
                checkNotNull(javaClass.classLoader.getResourceAsStream(resource)) { "Missing resource $resource" }
                    .use { String(it.readAllBytes(), Charsets.UTF_8) }
            for (forbidden in forbiddenPatterns) {
                assertFalse(text.contains(forbidden), "Resource $resource still contains legacy namespace '$forbidden'")
            }
        }
    }

    @Test
    fun `production constants and parsed catalog graphs use w3id_org kastor namespaces`() {
        assertTrue(EnrichmentVocabulary.NS.startsWith("https://w3id.org/kastor/onto-quality#"))
        assertTrue(EvaluationScopes.EVALUATED_ON.value.startsWith("https://w3id.org/kastor/onto-quality#"))
        assertTrue(KASTOR_DOC_K07_SHAPE_URI.startsWith("https://w3id.org/kastor/onto-quality#"))

        for (catalog in BundledCatalogs.allWithOopsRegistry + BundledCatalogs.SHACL_QC_DESIGN) {
            for (triple in catalog.loadShapesGraph().getTriples()) {
                for (term in listOf(triple.subject, triple.predicate, triple.obj)) {
                    if (term is Iri) {
                        for (forbidden in forbiddenPatterns) {
                            assertFalse(
                                term.value.contains(forbidden),
                                "Catalog ${catalog.id} emitted legacy IRI ${term.value}",
                            )
                        }
                    }
                }
            }
        }
    }
}
