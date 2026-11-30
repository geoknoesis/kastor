// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdf4j.reasoning

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.TypedLiteral
import com.geoknoesis.kastor.rdf.reasoning.ReasonerConfig
import com.geoknoesis.kastor.rdf.reasoning.ReasonerType
import com.geoknoesis.kastor.rdf.vocab.RDFS
import com.geoknoesis.kastor.rdf.vocab.XSD
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.atomic.AtomicLong

class Rdf4jReasonerBudgetTest {

    @Test
    fun `isConsistent, validateOntology, and classify enforce the configured timeout budget`() {
        val graph = Rdf.graph {
            Iri("http://example.org/Sub") - RDFS.subClassOf - Iri("http://example.org/Super")
            Iri("http://example.org/x") - Iri("http://example.org/n") - TypedLiteral("42", XSD.integer)
        }
        val config = ReasonerConfig(reasonerType = ReasonerType.RDFS, timeout = Duration.ofMillis(10))

        // Clock advances past deadline on second read.
        fun expiringClock(): () -> Long {
            val tick = AtomicLong(0L)
            return { if (tick.getAndIncrement() == 0L) 0L else Duration.ofSeconds(1).toNanos() }
        }

        assertThrows(IllegalStateException::class.java) {
            Rdf4jReasoner(config, expiringClock()).isConsistent(graph)
        }
        assertThrows(IllegalStateException::class.java) {
            Rdf4jReasoner(config, expiringClock()).validateOntology(graph)
        }
        assertThrows(IllegalStateException::class.java) {
            Rdf4jReasoner(config, expiringClock()).classify(graph)
        }
    }
}
