// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.jena.reasoning

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.reasoning.CustomRule
import com.geoknoesis.kastor.rdf.reasoning.ReasonerConfig
import com.geoknoesis.kastor.rdf.reasoning.ReasonerType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class JenaReasonerCustomCacheTest {

    @Test
    fun `CUSTOM reasoner rules are not retained in the static AXIOMS cache`() {
        val probe = JenaReasoner(ReasonerConfig(reasonerType = ReasonerType.RDFS))
        val beforeKeys = probe.cachedAxiomKeys()
        val graph = Rdf.graph {
            Iri("http://example.org/a") - Iri("http://example.org/p") - Iri("http://example.org/b")
        }
        repeat(5) { idx ->
            val rule = CustomRule(
                name = "custom_$idx",
                pattern = "(?x <http://example.org/p> ?y)",
                conclusion = "(?x <http://example.org/q$idx> ?y)",
            )
            val reasoner = JenaReasoner(ReasonerConfig(reasonerType = ReasonerType.CUSTOM, customRules = listOf(rule)))
            val inferred = reasoner.getInferredTriples(graph)
            assertTrue(
                RdfTriple(Iri("http://example.org/a"), Iri("http://example.org/q$idx"), Iri("http://example.org/b")) in inferred,
                "expected custom rule $idx to fire",
            )
        }
        assertEquals(beforeKeys, probe.cachedAxiomKeys(), "CUSTOM rules must not grow static AXIOMS map")
    }
}
