// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.hermit

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.reasoning.ReasonerConfig
import com.geoknoesis.kastor.rdf.reasoning.ReasonerType
import com.geoknoesis.kastor.rdf.vocab.OWL
import com.geoknoesis.kastor.rdf.vocab.RDF
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HermitIncrementalMaterializationTest {

    @Test
    fun `equivalent class pairs enforce materializationThreshold incrementally`() {
        // 20 equivalent classes produce 20 * 19 = 380 ordered owl:equivalentClass pairs.
        val graph = Rdf.graph {
            val classes = (1..20).map { Iri("http://example.org/C$it") }
            classes.forEach { c -> c - RDF.type - OWL.Class }
            for (i in 0 until classes.lastIndex) {
                classes[i] - OWL.equivalentClass - classes[i + 1]
            }
        }
        val reasoner = HermitRdfReasoner(
            ReasonerConfig(
                reasonerType = ReasonerType.HERMIT,
                materializationThreshold = 25,
            ),
        )
        val err = assertThrows(IllegalArgumentException::class.java) {
            reasoner.getInferredTriples(graph)
        }
        assertTrue(err.message.orEmpty().contains("materializationThreshold"), "unexpected error: $err")
    }
}
