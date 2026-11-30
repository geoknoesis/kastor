// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.reasoning

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.TypedLiteral
import com.geoknoesis.kastor.rdf.provider.MemoryGraph
import com.geoknoesis.kastor.rdf.reasoning.providers.MemoryReasonerProvider
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.RDFS
import com.geoknoesis.kastor.rdf.vocab.XSD
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class ReasoningCoverageTest {
    private val ex = "http://example.org/"
    private fun iri(local: String) = Iri(ex + local)

    @Test
    fun `ReasonerConfig factories and defaults cover all reasoner types`() {
        assertEquals(ReasonerType.RDFS, ReasonerConfig.default().reasonerType)
        assertEquals(ReasonerType.RDFS, ReasonerConfig.rdfs().reasonerType)
        assertEquals(ReasonerType.OWL_EL, ReasonerConfig.owlEl().reasonerType)
        assertEquals(ReasonerType.OWL_DL, ReasonerConfig.owlDl().reasonerType)
        assertFalse(ReasonerConfig.owlDl().streamingMode)
        assertEquals(ReasonerType.HERMIT, ReasonerConfig.hermit().reasonerType)
        assertFalse(ReasonerConfig.hermit().streamingMode)
        assertEquals(ReasonerType.HERMIT, ReasonerConfig.forType(ReasonerType.HERMIT).reasonerType)
        assertEquals(ReasonerType.OWL_DL, ReasonerConfig.forType(ReasonerType.OWL_DL).reasonerType)
        assertEquals(ReasonerType.OWL_RL, ReasonerConfig.forType(ReasonerType.OWL_RL).reasonerType)
        assertEquals(ReasonerType.CUSTOM, ReasonerConfig.forType(ReasonerType.CUSTOM).reasonerType)
        assertEquals(ReasonerType.OWL_MICRO, ReasonerConfig.forType(ReasonerType.OWL_MICRO).reasonerType)
        assertTrue(ReasonerConfig.forLargeGraphs().enableIncrementalReasoning)
        assertFalse(ReasonerConfig.forMemoryConstrained().cacheResults)
    }

    @Test
    fun `RdfReasoning facade and ReasonerRegistry expose providers and reject unsupported types`() {
        assertTrue(RdfReasoning.reasonerProviders().isNotEmpty())
        assertTrue(RdfReasoning.supportedReasonerTypes().contains(ReasonerType.RDFS))
        assertTrue(RdfReasoning.isSupported(ReasonerType.RDFS))
        assertFalse(RdfReasoning.isSupported(ReasonerType.FACT_PLUS_PLUS))
        assertThrows(IllegalArgumentException::class.java) {
            RdfReasoning.reasoner(ReasonerType.FACT_PLUS_PLUS)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MemoryReasonerProvider().createReasoner(ReasonerConfig.owlEl())
        }
        val customRule = CustomRule("r1", "(?a ?p ?b)", "(?b ?q ?a)", "desc")
        assertEquals("r1", customRule.name)
        assertEquals("desc", customRule.description)
    }

    @Test
    fun `MemoryReasoner exercises includeAxioms false, rule subsets, classify, getInferredTriples, and ill-typed validation`() {
        val graph = MemoryGraph(
            listOf(
                RdfTriple(iri("Dog"), RDFS.subClassOf, iri("Animal")),
                RdfTriple(iri("fido"), RDF.type, iri("Dog")),
                RdfTriple(iri("ownsPet"), RDFS.subPropertyOf, iri("knows")),
                RdfTriple(iri("ownsPet"), RDFS.domain, iri("Person")),
                RdfTriple(iri("ownsPet"), RDFS.range, iri("Dog")),
                RdfTriple(iri("alice"), iri("ownsPet"), iri("fido")),
            ),
        )
        val noAxioms = RdfReasoning.reasoner(ReasonerConfig(reasonerType = ReasonerType.RDFS, includeAxioms = false))
        val noAxiomsResult = noAxioms.reason(graph)
        assertNull(noAxiomsResult.classification)
        assertTrue(noAxiomsResult.inferredTriples.isNotEmpty())

        val full = RdfReasoning.reasoner(ReasonerConfig.rdfs())
        val classification = full.classify(graph)
        assertTrue(iri("Animal") in classification.classHierarchy[iri("Dog")].orEmpty())
        assertTrue(iri("knows") in classification.propertyHierarchy[iri("ownsPet")].orEmpty())
        assertTrue(iri("Animal") in classification.instanceClassifications[iri("fido")].orEmpty())
        assertTrue(full.getInferredTriples(graph).contains(RdfTriple(iri("alice"), RDF.type, iri("Person"))))
        assertTrue(full.validateOntology(graph).isValid)

        val badGraph = MemoryGraph(
            listOf(RdfTriple(iri("alice"), iri("age"), TypedLiteral("not-an-int", XSD.integer))),
        )
        assertFalse(full.isConsistent(badGraph))
        val report = full.validateOntology(badGraph)
        assertFalse(report.isValid)
        assertTrue(report.violations.isNotEmpty())

        val explanation = Explanation("rdfs9", listOf(graph.getTriples().first()), graph.getTriples().first())
        assertNotNull(explanation.conclusion)
        val stats = ValidationStatistics(1, 0, 0, Duration.ofMillis(1))
        assertEquals(1, stats.constraintsChecked)
    }
}
