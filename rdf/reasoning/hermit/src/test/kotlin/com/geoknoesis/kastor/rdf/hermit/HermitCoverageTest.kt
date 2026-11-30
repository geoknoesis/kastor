// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.hermit

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfFormat
import com.geoknoesis.kastor.rdf.reasoning.CustomRule
import com.geoknoesis.kastor.rdf.reasoning.PerformanceProfile
import com.geoknoesis.kastor.rdf.reasoning.ReasonerConfig
import com.geoknoesis.kastor.rdf.reasoning.ReasonerType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HermitCoverageTest {

    private val provider = HermitReasonerProvider()

    @Test
    fun `provider metadata, capabilities, and config validation branches`() {
        assertEquals("hermit", provider.getType())
        assertEquals("HermiT (OWL API)", provider.name)
        assertTrue(provider.version.isNotBlank())
        assertEquals(100, provider.priority())
        assertEquals(listOf(ReasonerType.HERMIT, ReasonerType.OWL_DL), provider.getSupportedTypes())
        assertTrue(provider.isSupported(ReasonerType.HERMIT))
        assertTrue(provider.isSupported(ReasonerType.OWL_DL))
        assertFalse(provider.isSupported(ReasonerType.RDFS))
        val caps = provider.getCapabilities()
        assertEquals(PerformanceProfile.SLOW, caps.typicalPerformance)
        assertTrue(caps.supportsClassification)
        assertTrue(caps.supportsConsistencyChecking)
        assertFalse(caps.supportsCustomRules)
        assertThrows(IllegalArgumentException::class.java) { provider.createReasoner(ReasonerConfig.rdfs()) }
        assertNotNull(provider.createReasoner(ReasonerConfig.owlDl()))

        assertThrows(IllegalArgumentException::class.java) {
            HermitRdfReasoner(ReasonerConfig.hermit().copy(streamingMode = true))
        }
        assertThrows(IllegalArgumentException::class.java) {
            HermitRdfReasoner(ReasonerConfig.hermit().copy(enableIncrementalReasoning = true))
        }
        assertThrows(IllegalArgumentException::class.java) {
            HermitRdfReasoner(ReasonerConfig.hermit().copy(cacheResults = true))
        }
        assertThrows(IllegalArgumentException::class.java) {
            HermitRdfReasoner(ReasonerConfig.hermit().copy(customRules = listOf(CustomRule("r", "a", "b"))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            HermitRdfReasoner(ReasonerConfig.hermit().copy(maxMemoryUsage = 0L))
        }
    }

    @Test
    fun `classify, validateOntology, getInferredTriples, and includeAxioms false cover DL branches`() {
        val consistentTurtle = """
            @prefix owl: <http://www.w3.org/2002/07/owl#> .
            @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
            @prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
            @prefix ex: <http://example.org/ns#> .

            ex:A a owl:Class .
            ex:B a owl:Class ; owl:equivalentClass ex:A .
            ex:C a owl:Class ; owl:disjointWith ex:A .
            ex:p a owl:ObjectProperty ; rdfs:subPropertyOf ex:q .
            ex:q a owl:ObjectProperty .
            ex:i a owl:NamedIndividual, ex:A .
        """.trimIndent()
        val consistent = Rdf.parse(consistentTurtle, RdfFormat.TURTLE)
        val reasoner = provider.createReasoner(ReasonerConfig.hermit())

        assertTrue(reasoner.isConsistent(consistent))
        val validReport = reasoner.validateOntology(consistent)
        assertTrue(validReport.isValid)
        assertTrue(validReport.violations.isEmpty())

        val classification = reasoner.classify(consistent)
        assertTrue(Iri("http://example.org/ns#B") in classification.instanceClassifications[Iri("http://example.org/ns#i")].orEmpty())
        assertTrue(Iri("http://example.org/ns#q") in classification.propertyHierarchy[Iri("http://example.org/ns#p")].orEmpty())
        assertTrue(reasoner.getInferredTriples(consistent).isNotEmpty())

        val noAxioms = provider.createReasoner(ReasonerConfig.hermit().copy(includeAxioms = false)).reason(consistent)
        assertNull(noAxioms.classification)

        val inconsistentTurtle = """
            @prefix owl: <http://www.w3.org/2002/07/owl#> .
            @prefix ex: <http://example.org/ns#> .
            ex:A a owl:Class ; owl:disjointWith ex:B .
            ex:B a owl:Class .
            ex:i a owl:NamedIndividual, ex:A, ex:B .
        """.trimIndent()
        val inconsistent = Rdf.parse(inconsistentTurtle, RdfFormat.TURTLE)
        assertFalse(reasoner.isConsistent(inconsistent))
        val invalidReport = reasoner.validateOntology(inconsistent)
        assertFalse(invalidReport.isValid)
        assertEquals(1, invalidReport.violations.size)
        assertThrows(IllegalStateException::class.java) { reasoner.classify(inconsistent) }
    }
}
