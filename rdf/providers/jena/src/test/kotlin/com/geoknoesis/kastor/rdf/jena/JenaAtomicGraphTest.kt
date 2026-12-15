// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.jena

import com.geoknoesis.kastor.rdf.*
import org.apache.jena.rdf.model.ModelFactory
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class JenaAtomicGraphTest {
    @Test
    fun `standalone model adapters support atomic edits with commit and rollback`() {
        val model = ModelFactory.createDefaultModel()
        try {
            val graph = JenaGraph(model)
            val old = RdfTriple(Iri("urn:s"), Iri("urn:p"), string("old"))
            val added = RdfTriple(Iri("urn:s"), Iri("urn:p"), string("added"))
            graph.addTriple(old)

            // Exception inside mutateAtomically rolls back to pre-block snapshot
            assertThrows(IllegalStateException::class.java) {
                graph.mutateAtomically {
                    clear()
                    addTriple(added)
                    error("abort atomic mutation")
                }
            }
            assertEquals(listOf(old), graph.getTriples())

            // Successful mutateAtomically commits changes
            graph.mutateAtomically {
                addTriple(added)
            }
            assertEquals(2, graph.size())
            assertEquals(setOf(old, added), graph.getTriples().toSet())
        } finally { model.close() }
    }
}
