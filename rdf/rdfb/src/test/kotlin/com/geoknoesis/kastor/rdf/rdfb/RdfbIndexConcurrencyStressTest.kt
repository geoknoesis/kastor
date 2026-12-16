// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdfb

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.vocab.FOAF
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class RdfbIndexConcurrencyStressTest {

    @Test
    fun `32 virtual threads concurrently query shared RdfbIndex deterministically`() {
        val count = 200
        val graph = Rdf.graph {
            repeat(count) { idx ->
                val subj = Iri("https://example.org/person/$idx")
                subj - FOAF.name - "Person $idx"
                subj - FOAF.age - idx
            }
        }
        val bytes = Rdfb.encodeIndexed(graph)
        Rdfb.openIndex(bytes).use { index ->
            Executors.newVirtualThreadPerTaskExecutor().use { pool ->
                val tasks = (0 until 32).map { worker ->
                    Callable {
                        repeat(25) { step ->
                            val target = (worker * 7 + step) % count
                            val subj = Iri("https://example.org/person/$target")
                            assertEquals(count.toLong() * 2L, index.count())
                            assertEquals(2L, index.count(subject = subj))
                            val nameTriples = index.find(subject = subj, predicate = FOAF.name)
                            assertEquals(1, nameTriples.size)
                            val stats = index.predicateStats(FOAF.age)
                            assertNotNull(stats)
                            assertEquals(count.toLong(), stats!!.triples)
                            val intRange = index.intRangeIds(10L, 20L)
                            assertNotNull(intRange)
                            assertEquals(11, intRange!!.count())
                        }
                    }
                }
                pool.invokeAll(tasks).forEach { it.get() }
            }
        }
    }
}
