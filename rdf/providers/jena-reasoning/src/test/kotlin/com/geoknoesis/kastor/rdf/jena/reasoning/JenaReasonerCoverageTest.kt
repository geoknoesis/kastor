// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.jena.reasoning

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.provider.MemoryGraph
import com.geoknoesis.kastor.rdf.reasoning.CustomRule
import com.geoknoesis.kastor.rdf.reasoning.ReasonerConfig
import com.geoknoesis.kastor.rdf.reasoning.ReasonerType
import com.geoknoesis.kastor.rdf.reasoning.ReasoningRule
import com.geoknoesis.kastor.rdf.vocab.OWL
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.RDFS
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class JenaReasonerCoverageTest {
    private val provider = JenaReasonerProvider()
    private val ex = "http://example.org/"
    private fun iri(local: String) = Iri(ex + local)

    @Test
    fun `provider metadata, OWL_MICRO, rule subsets, classify, and includeAxioms false`() {
        assertEquals("jena", provider.getType())
        assertEquals("Apache Jena Reasoner", provider.name)
        assertTrue(provider.version.isNotBlank())
        assertEquals(50, provider.priority())
        assertTrue(provider.isSupported(ReasonerType.OWL_MICRO))
        assertFalse(provider.isSupported(ReasonerType.HERMIT))

        val graph = MemoryGraph(
            listOf(
                RdfTriple(iri("Dog"), RDFS.subClassOf, iri("Animal")),
                RdfTriple(iri("fido"), RDF.type, iri("Dog")),
                RdfTriple(iri("owns"), RDFS.subPropertyOf, iri("relatedTo")),
                RdfTriple(iri("owns"), RDFS.domain, iri("Person")),
                RdfTriple(iri("owns"), RDFS.range, iri("Dog")),
                RdfTriple(iri("alice"), iri("owns"), iri("fido")),
                RdfTriple(iri("A"), OWL.sameAs, iri("B")),
            ),
        )
        val owlMicro = provider.createReasoner(ReasonerConfig(reasonerType = ReasonerType.OWL_MICRO))
        assertTrue(owlMicro.isConsistent(graph))
        val microReport = owlMicro.validateOntology(graph)
        assertTrue(microReport.isValid)
        val classification = owlMicro.classify(graph)
        assertTrue(iri("Animal") in classification.classHierarchy[iri("Dog")].orEmpty())
        assertTrue(iri("relatedTo") in classification.propertyHierarchy[iri("owns")].orEmpty())
        assertTrue(iri("Animal") in classification.instanceClassifications[iri("fido")].orEmpty())

        val noAxioms = provider.createReasoner(ReasonerConfig.rdfs().copy(includeAxioms = false)).reason(graph)
        assertNull(noAxioms.classification)

        val subset = provider.createReasoner(
            ReasonerConfig(reasonerType = ReasonerType.RDFS, enabledRules = setOf(ReasoningRule.RDFS_SUBCLASS)),
        )
        val subsetInferred = subset.getInferredTriples(graph)
        assertTrue(RdfTriple(iri("fido"), RDF.type, iri("Animal")) in subsetInferred)
        assertFalse(RdfTriple(iri("alice"), RDF.type, iri("Person")) in subsetInferred)

        val withAxiomatic = provider.createReasoner(
            ReasonerConfig.rdfs().copy(parameters = mapOf("includeAxiomaticTriples" to true)),
        )
        assertTrue(withAxiomatic.getInferredTriples(graph).size >= subsetInferred.size)

        assertThrows(IllegalArgumentException::class.java) {
            provider.createReasoner(
                ReasonerConfig(
                    reasonerType = ReasonerType.CUSTOM,
                    customRules = listOf(CustomRule("broken", "not valid syntax", "???")),
                ),
            )
        }
    }
}
