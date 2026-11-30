// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.testing

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.provider.MemoryGraph
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TestkitCoverageTest {

    @Test
    fun `assertGraphIsomorphic, Turtle helpers, snapshots, and strictGraphDiff cover passing and truncated failure paths`() {
        val g1 = MemoryGraph(
            listOf(
                RdfTriple(BlankNode("a"), Iri("http://example.org/p"), Literal("hello")),
                RdfTriple(Iri("http://example.org/s"), Iri("http://example.org/q"), Literal("world")),
            ),
        )
        val g2 = MemoryGraph(
            listOf(
                RdfTriple(BlankNode("b"), Iri("http://example.org/p"), Literal("hello")),
                RdfTriple(Iri("http://example.org/s"), Iri("http://example.org/q"), Literal("world")),
            ),
        )
        assertGraphIsomorphic(g1, g2)
        assertGraphIsomorphicTurtle(
            """
            _:x <http://example.org/p> "hello" .
            <http://example.org/s> <http://example.org/q> "world" .
            """.trimIndent(),
            g1,
        )
        Rdf.memory().use { repo ->
            repo.editDefaultGraph().addTriples(g1.getTriples())
            assertDefaultGraphIsomorphicTurtle(
                """
                _:z <http://example.org/p> "hello" .
                <http://example.org/s> <http://example.org/q> "world" .
                """.trimIndent(),
                repo,
            )
        }

        // Strict diff distinguishes blank node labels even when graphs are isomorphic.
        assertTrue(strictGraphDiff(g1, g1).isEmpty)
        val diff = strictGraphDiff(g1, g2)
        assertFalse(diff.isEmpty)
        assertEquals(1, diff.onlyInLeft.size)
        assertEquals(1, diff.onlyInRight.size)

        // Snapshots: full string and truncated snippet.
        val largeLeft = MemoryGraph((1..40).map { RdfTriple(Iri("http://example.org/s$it"), Iri("http://example.org/p"), Literal("L$it")) })
        val largeRight = MemoryGraph((1..40).map { RdfTriple(Iri("http://example.org/s$it"), Iri("http://example.org/p"), Literal("R$it")) })
        assertEquals(40, RdfGraphSnapshots.sortedNtriplesLines(largeLeft).size)
        assertTrue(RdfGraphSnapshots.sortedNtriplesString(largeLeft).contains("<http://example.org/s1>"))
        val truncated = RdfGraphSnapshots.formatSnippet(largeLeft, maxLines = 5)
        assertTrue(truncated.contains("... (35 more lines)"), truncated)
        val fullSnippet = RdfGraphSnapshots.formatSnippet(g1, maxLines = 10)
        assertFalse(fullSnippet.contains("more lines"), fullSnippet)

        // Non-isomorphic assertion formats preview truncation for both left and right (>32 triples).
        val defaultErr = assertThrows(AssertionError::class.java) { assertGraphIsomorphic(largeLeft, largeRight) }
        assertTrue(defaultErr.message!!.contains("... (8 more)"), defaultErr.message)
        val customErr = assertThrows(AssertionError::class.java) { assertGraphIsomorphic(g1, largeRight, "custom mismatch") }
        assertTrue(customErr.message!!.startsWith("custom mismatch"), customErr.message)
    }
}
