// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdf4j.reasoning

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.provider.MemoryGraph
import com.geoknoesis.kastor.rdf.reasoning.PerformanceProfile
import com.geoknoesis.kastor.rdf.reasoning.ReasonerConfig
import com.geoknoesis.kastor.rdf.reasoning.ReasonerType
import com.geoknoesis.kastor.rdf.reasoning.ReasoningRule
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.RDFS
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class Rdf4jReasonerCoverageTest {
    private val provider = Rdf4jReasonerProvider()
    private val ex = "http://example.org/"
    private fun iri(local: String) = Iri(ex + local)

    @Test
    fun `provider metadata, classify, validateOntology valid, includeAxioms false, and rule validation`() {
        assertEquals("rdf4j", provider.getType())
        assertEquals("Eclipse RDF4J Reasoner", provider.name)
        assertTrue(provider.version.isNotBlank())
        assertEquals(40, provider.priority())
        assertEquals(listOf(ReasonerType.RDFS), provider.getSupportedTypes())
        assertTrue(provider.isSupported(ReasonerType.RDFS))
        val caps = provider.getCapabilities()
        assertEquals(PerformanceProfile.FAST, caps.typicalPerformance)
        assertTrue(caps.supportsClassification)
        assertTrue(caps.supportsConsistencyChecking)
        assertFalse(caps.supportsCustomRules)

        assertThrows(IllegalArgumentException::class.java) {
            provider.createReasoner(
                ReasonerConfig(reasonerType = ReasonerType.RDFS, enabledRules = setOf(ReasoningRule.RDFS_SUBCLASS)),
            )
        }

        val graph = MemoryGraph(
            listOf(
                RdfTriple(iri("Dog"), RDFS.subClassOf, iri("Animal")),
                RdfTriple(iri("fido"), RDF.type, iri("Dog")),
                RdfTriple(iri("owns"), RDFS.subPropertyOf, iri("knows")),
                RdfTriple(iri("owns"), RDFS.domain, iri("Person")),
                RdfTriple(iri("owns"), RDFS.range, iri("Dog")),
                RdfTriple(iri("alice"), iri("owns"), iri("fido")),
            ),
        )
        val reasoner = provider.createReasoner(ReasonerConfig.rdfs())
        assertTrue(reasoner.validateOntology(graph).isValid)
        val classification = reasoner.classify(graph)
        assertTrue(iri("Animal") in classification.classHierarchy[iri("Dog")].orEmpty())
        assertTrue(iri("knows") in classification.propertyHierarchy[iri("owns")].orEmpty())
        assertTrue(iri("Animal") in classification.instanceClassifications[iri("fido")].orEmpty())

        val noAxioms = provider.createReasoner(ReasonerConfig.rdfs().copy(includeAxioms = false)).reason(graph)
        assertNull(noAxioms.classification)

        val withAxiomatic = provider.createReasoner(
            ReasonerConfig.rdfs().copy(parameters = mapOf("includeAxiomaticTriples" to true)),
        )
        assertTrue(withAxiomatic.getInferredTriples(graph).size > reasoner.getInferredTriples(graph).size)
    }
}
