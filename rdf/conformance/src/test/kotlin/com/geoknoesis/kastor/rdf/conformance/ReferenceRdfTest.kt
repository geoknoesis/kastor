// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.conformance

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfTriple
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Harness self-tests: dataset isomorphism and allowlist signature matching. */
@Tag("conformance-smoke")
class ReferenceRdfTest {
    private val g1 = "http://example.org/g1"
    private val g2 = "http://example.org/g2"
    private val p = Iri("http://example.org/p")
    private val q = Iri("http://example.org/q")
    private val o = Iri("http://example.org/o")

    private fun quads(first: String, second: String) = ReferenceRdf.dataset(listOf(
        KastorQuad(g1, RdfTriple(BlankNode(first), p, o)),
        KastorQuad(g2, RdfTriple(BlankNode(second), q, o)),
    ))

    @Test
    fun `blank nodes shared across graphs must correspond across graphs`() {
        assertTrue(ReferenceRdf.isomorphic(quads("a", "a"), quads("x", "x")), "relabelled shared blank node")
        assertTrue(ReferenceRdf.isomorphic(quads("a", "b"), quads("x", "y")), "relabelled distinct blank nodes")
        // Each graph is isomorphic on its own, but one dataset shares the node across graphs and the other does not.
        assertFalse(ReferenceRdf.isomorphic(quads("a", "a"), quads("x", "y")))
        assertFalse(ReferenceRdf.isomorphic(quads("a", "b"), quads("x", "x")))
    }

    private val load = "0123456789abcdef0123456789abcdef"
    private fun skolem(label: String, loadId: String = load) = "${ReferenceRdf.SKOLEM_GRAPH_PREFIX}$loadId:$label"

    private fun expected(nquads: String): org.apache.jena.sparql.core.DatasetGraph {
        val file = kotlin.io.path.createTempFile(suffix = ".nq")
        try {
            java.nio.file.Files.writeString(file, nquads)
            return ReferenceRdf.parse(file, TestFormat.N_QUADS, null)
        } finally {
            java.nio.file.Files.deleteIfExists(file)
        }
    }

    @Test
    fun `a skolem graph name stands for exactly the blank node whose id it carries`() {
        val shared = expected("_:g <${p.value}> <${o.value}> _:g .\n")
        val distinct = expected("_:x <${p.value}> <${o.value}> _:g .\n")
        val linked = ReferenceRdf.dataset(listOf(KastorQuad(skolem("b1"), RdfTriple(BlankNode("b1"), p, o))))
        val unlinked = ReferenceRdf.dataset(listOf(KastorQuad(skolem("b1"), RdfTriple(BlankNode("b2"), p, o))))
        assertTrue(ReferenceRdf.isomorphic(shared, linked), "graph name and term are the same blank node")
        assertFalse(ReferenceRdf.isomorphic(shared, unlinked), "a provider that loses the link must not pass")
        assertTrue(ReferenceRdf.isomorphic(distinct, unlinked))
        assertFalse(ReferenceRdf.isomorphic(distinct, linked))
    }

    @Test
    fun `skolem graph names must be well formed and come from one load`() {
        fun quad(graph: String) = KastorQuad(graph, RdfTriple(Iri("http://example.org/s"), p, o))
        // An IRI in the skolem namespace that is not of the documented form is not silently treated as a blank node.
        assertFailsWith<IllegalArgumentException> { ReferenceRdf.dataset(listOf(quad(ReferenceRdf.SKOLEM_GRAPH_PREFIX + "6f1c2a34-0000-4000-8000-000000000000"))) }
        assertFailsWith<IllegalArgumentException> { ReferenceRdf.dataset(listOf(quad(ReferenceRdf.SKOLEM_GRAPH_PREFIX + "$load:"))) }
        // Within one document a blank node label has exactly one skolem name.
        val other = "fedcba9876543210fedcba9876543210"
        assertFailsWith<IllegalArgumentException> { ReferenceRdf.dataset(listOf(quad(skolem("b1")), quad(skolem("b1", other)))) }
        ReferenceRdf.dataset(listOf(quad(skolem("b1")), quad(skolem("b2")), quad(skolem("b%201"))))
    }

    @Test
    fun `proposed allowlist patterns match the observed failure but not other failures`() {
        val parseError = RuntimeException("Failed to parse", IllegalStateException("Expected '>', found '~' [line 3]"))
        val pattern = Regex(Rdf12ConformanceRunner.proposedPattern(Rdf12ConformanceRunner.failureSignature(parseError)))
        assertTrue(pattern.containsMatchIn(Rdf12ConformanceRunner.failureSignature(parseError)))
        val other = RuntimeException("Failed to parse", IllegalStateException("Unexpected character U+3C [line 1]"))
        assertFalse(pattern.containsMatchIn(Rdf12ConformanceRunner.failureSignature(other)))

        val mismatch = "${Rdf12ConformanceRunner.EVAL_MISMATCH}: expected 2 quads, actual 1 quads, difference 0123456789abcdef"
        val mismatchPattern = Regex(Rdf12ConformanceRunner.proposedPattern(mismatch))
        assertTrue(mismatchPattern.containsMatchIn(mismatch))
        assertFalse(mismatchPattern.containsMatchIn(mismatch.replace("0123456789abcdef", "fedcba9876543210")), "a different mismatch must not match")
    }

    /** Thrown from a named frame, like an NPE raised inside a parser. */
    private fun npeFrom(className: String): NullPointerException = NullPointerException("statement may not be null").apply {
        stackTrace = arrayOf(
            StackTraceElement("java.util.Objects", "requireNonNull", "Objects.java", 1),
            StackTraceElement(className, "handleStatement", "X.java", 1),
        )
    }

    @Test
    fun `JDK exceptions keep their throwing frame in proposed patterns even with a message`() {
        val rdf4j = npeFrom("org.eclipse.rdf4j.rio.turtle.TurtleParser")
        val pattern = Regex(Rdf12ConformanceRunner.proposedPattern(Rdf12ConformanceRunner.failureSignature(rdf4j)))
        assertTrue(pattern.pattern.contains("org.eclipse.rdf4j.rio.turtle.TurtleParser"), pattern.pattern)
        assertTrue(pattern.containsMatchIn(Rdf12ConformanceRunner.failureSignature(rdf4j)))
        val kastor = npeFrom("com.geoknoesis.kastor.rdf.rdf4j.Rdf4jFormatSupport")
        assertFalse(pattern.containsMatchIn(Rdf12ConformanceRunner.failureSignature(kastor)), "the same NPE from Kastor code must not be skipped")
    }

    @Test
    fun `language tag case differences are detected`() {
        val s = Iri("http://example.org/s")
        fun data(tag: String) = ReferenceRdf.dataset(listOf(KastorQuad(null, RdfTriple(s, p, com.geoknoesis.kastor.rdf.LangString("x", tag)))))
        assertTrue(ReferenceRdf.isomorphic(data("en-GB"), data("en-GB")))
        assertFalse(ReferenceRdf.isomorphic(data("en-GB"), data("en-gb")), "tag case must be compared exactly")

        val file = kotlin.io.path.createTempFile(suffix = ".nt")
        try {
            java.nio.file.Files.writeString(file, "<http://example.org/s> <http://example.org/p> \"x\"@en-gb .\n")
            val expected = ReferenceRdf.parse(file, TestFormat.N_TRIPLES, null)
            assertTrue(ReferenceRdf.isomorphic(expected, data("en-gb")), "the expected file's tag keeps its lexical case")
            assertFalse(ReferenceRdf.isomorphic(expected, data("en-GB")))
        } finally {
            java.nio.file.Files.deleteIfExists(file)
        }
    }

    @Test
    fun `mismatch fingerprints ignore blank node labels but distinguish different results`() {
        val expected = quads("a", "b")
        assertEquals(ReferenceRdf.mismatchFingerprint(expected, quads("x", "x")), ReferenceRdf.mismatchFingerprint(quads("c", "d"), quads("y", "y")))
        val missingOne = ReferenceRdf.dataset(listOf(KastorQuad(g1, RdfTriple(BlankNode("z"), p, o))))
        assertFalse(ReferenceRdf.mismatchFingerprint(expected, missingOne) == ReferenceRdf.mismatchFingerprint(expected, quads("x", "x")))
    }

    @Test
    fun `allowlist keys are relative to the configured corpus directory, whatever it is called`() {
        val manifest = "rdf/rdf11/rdf-turtle/manifest.ttl"
        val expected = "test-data/$manifest#lantag_with_subtag"
        // -PconformanceDataDir=/x/rdf-tests: no `test-data` in the path at all.
        val corpus = java.nio.file.Path.of("build", "x", "rdf-tests").toAbsolutePath().normalize()
        val iri = corpus.resolve(manifest).toUri().toString() + "#lantag_with_subtag"
        assertFalse(iri.contains("/test-data/"), iri)
        assertEquals(expected, ConformanceAllowlist.testKey(iri, corpus))
        // The default checkout keys as before.
        val default = java.nio.file.Path.of("test-data").toAbsolutePath().normalize()
        assertEquals(expected, ConformanceAllowlist.testKey(default.resolve(manifest).toUri().toString() + "#lantag_with_subtag", default))
        // IRIs that do not name a file are their own key.
        val http = "https://w3c.github.io/rdf-tests/rdf/rdf12/rdf-n-triples/syntax#ntriples12-01"
        assertEquals(http, ConformanceAllowlist.testKey(http, corpus))
    }
}
