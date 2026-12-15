// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Verifies that SPARQL 1.2 built-in function identifiers live in Kastor's own namespace
 * (not squatting on W3C's `http://www.w3.org/ns/sparql#`).
 */
class Sparql12VocabularyTest {

    @Test
    fun `all built-in identifiers resolve in the Kastor sparql namespace`() {
        val ns = "https://kastor.geoknoesis.com/ns/sparql#"
        assertEquals(ns, SPARQL12.namespace)
        assertEquals("ksparql", SPARQL12.prefix)
        val terms = mapOf(
            "TRIPLE" to SPARQL12.TRIPLE, "isTRIPLE" to SPARQL12.isTRIPLE, "SUBJECT" to SPARQL12.SUBJECT,
            "PREDICATE" to SPARQL12.PREDICATE, "OBJECT" to SPARQL12.OBJECT,
            "encodeForUri" to SPARQL12.encodeForUri,
            "LANGDIR" to SPARQL12.LANGDIR, "hasLANG" to SPARQL12.hasLANG, "hasLANGDIR" to SPARQL12.hasLANGDIR,
            "STRLANGDIR" to SPARQL12.STRLANGDIR,
            "now" to SPARQL12.now, "timezone" to SPARQL12.timezone, "tz" to SPARQL12.tz,
            "rand" to SPARQL12.rand,
        )
        terms.forEach { (local, iri) -> assertEquals(ns + local, iri.value, local) }
    }
}
