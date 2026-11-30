// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

import com.geoknoesis.kastor.rdf.provider.MemoryRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

class CoreHardeningRegressionTest {

    @Test
    fun `RdfTriple rejects SPARQL variables in object position`() {
        assertThrows(IllegalArgumentException::class.java) {
            RdfTriple(Iri("http://example.org/s"), Iri("http://example.org/p"), Var("o"))
        }
    }

    @Test
    fun `nested readTransaction inside write transaction rejects writes and restores writability on exit`() {
        MemoryRepository(RdfConfig()).use { repo ->
            val t1 = RdfTriple(Iri("http://example.org/s1"), Iri("http://example.org/p"), string("a"))
            val t2 = RdfTriple(Iri("http://example.org/s2"), Iri("http://example.org/p"), string("b"))
            val t3 = RdfTriple(Iri("http://example.org/s3"), Iri("http://example.org/p"), string("c"))
            repo.transaction {
                editDefaultGraph().addTriple(t1)
                readTransaction {
                    assertEquals(1, defaultGraph.size())
                    assertThrows(IllegalStateException::class.java) { editDefaultGraph().addTriple(t2) }
                    assertThrows(IllegalStateException::class.java) { transaction { editDefaultGraph().addTriple(t2) } }
                    assertThrows(IllegalStateException::class.java) { createGraph(Iri("http://example.org/g")) }
                }
                editDefaultGraph().addTriple(t3)
            }
            assertEquals(setOf(t1, t3), repo.defaultGraph.getTriples().toSet())
        }
    }

    @Test
    fun `BoundedInputStream skip clamps Long MAX_VALUE without signed overflow`() {
        val endless = object : InputStream() {
            override fun read(): Int = 'a'.code
            override fun skip(n: Long): Long = n
        }
        val bounded = BoundedInputStream(endless, 100L)
        assertEquals(0L, bounded.skip(0L))
        assertEquals(0L, bounded.skip(-5L))
        assertThrows(RdfInputTooLargeException::class.java) { bounded.skip(Long.MAX_VALUE) }
        // Subsequent reads stay failed closed.
        assertThrows(RdfInputTooLargeException::class.java) { bounded.read() }
    }

    @Test
    fun `openTripleStream attaches input close failure as suppressed exception`() {
        val closeFailure = IOException("close failed")
        val failingInput = object : InputStream() {
            override fun read(): Int = -1
            override fun close() {
                throw closeFailure
            }
        }
        val error = assertThrows(RdfFormatException::class.java) {
            Rdf.openTripleStream(failingInput, "NOT_A_REAL_FORMAT")
        }
        assertTrue(error.suppressed.contains(closeFailure), "expected close failure in suppressed: ${error.suppressed.toList()}")
    }

    @Test
    fun `openTripleStream falls back to next provider when earlier provider declines with zero bytes read`() {
        val formatName = "TURTLE"
        val declining = object : RdfProvider {
            override val id: String = "test-declining-stream-provider"
            override val name: String = "Declining"
            override val version: String = "1.0"
            override val priority: Int = 10_000
            override fun variants(): List<RdfVariant> = emptyList()
            override fun createRepository(variantId: String, config: RdfConfig): RdfRepository = throw UnsupportedOperationException()
            override fun getCapabilities(variantId: String?): ProviderCapabilities =
                ProviderCapabilities(supportedInputFormats = listOf(formatName))
            override fun openTripleStream(inputStream: InputStream, format: String, baseIri: String?): TripleStream =
                throw UnsupportedOperationException("not implemented")
        }
        try {
            val registry = DefaultProviderRegistry(autoDiscover = true, registerDefaultMemoryProvider = true)
            registry.register(declining)
            RdfProviderRegistry.setDelegate(registry)
            val bytes = "<http://example.org/s> <http://example.org/p> \"ok\" .".toByteArray(Charsets.UTF_8)
            Rdf.openTripleStream(ByteArrayInputStream(bytes), formatName).use { stream ->
                assertEquals(1, stream.toList().size)
            }
        } finally {
            RdfProviderRegistry.resetDelegate()
        }
    }

    @Test
    fun `core blankNodeIdOfSkolemGraph decodes valid skolem names and rejects others`() {
        val load = "0123456789abcdef0123456789abcdef"
        assertEquals("genid-1 a/b", blankNodeIdOfSkolemGraph(Iri("urn:kastor:skolem:$load:genid-1%20a%2Fb")))
        assertNull(blankNodeIdOfSkolemGraph(Iri("http://example.org/g")))
        assertNull(blankNodeIdOfSkolemGraph(Iri("urn:kastor:skolem:short:b0")))
    }
}
