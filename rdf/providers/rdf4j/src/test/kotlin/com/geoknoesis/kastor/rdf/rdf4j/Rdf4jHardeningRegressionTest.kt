// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdf4j

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.ProviderCapabilities
import com.geoknoesis.kastor.rdf.RdfFormatException
import com.geoknoesis.kastor.rdf.RdfRepository
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.SerializationOptions
import com.geoknoesis.kastor.rdf.string
import org.eclipse.rdf4j.rio.RDFFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class Rdf4jHardeningRegressionTest {

    @Test
    fun `parseDataset works on non-transactional foreign repository without calling transaction`() {
        val trig = """
            @prefix ex: <http://example.org/> .
            ex:s ex:p "default" .
            ex:g1 { ex:s2 ex:p2 "named" . }
        """.trimIndent()
        Rdf4jRepository.MemoryRepository().use { backing ->
            val nonTx = object : RdfRepository by backing {
                override fun getCapabilities(): ProviderCapabilities =
                    backing.getCapabilities().copy(supportsTransactions = false)
                override fun transaction(operations: RdfRepository.() -> Unit): Unit =
                    throw UnsupportedOperationException("Transactions are not supported")
                override fun readTransaction(operations: RdfRepository.() -> Unit): Unit =
                    throw UnsupportedOperationException("Read transactions are not supported")
            }
            Rdf4jProvider().parseDataset(nonTx, trig.byteInputStream(), "TRIG")
            assertEquals(1, nonTx.defaultGraph.size())
            assertEquals(1, nonTx.getGraph(Iri("http://example.org/g1")).size())
            assertTrue(
                RdfTriple(Iri("http://example.org/s"), Iri("http://example.org/p"), string("default")) in
                    nonTx.defaultGraph.getTriples(),
            )
            assertTrue(
                RdfTriple(Iri("http://example.org/s2"), Iri("http://example.org/p2"), string("named")) in
                    nonTx.getGraph(Iri("http://example.org/g1")).getTriples(),
            )
        }
    }

    @Test
    fun `JSON-LD parse with invalid baseIri throws RdfFormatException`() {
        val jsonLd = """{"@id": "http://example.org/s", "http://example.org/p": "v"}"""
        val badBase = "http://example.org/bad space"
        val provider = Rdf4jProvider()

        assertThrows(RdfFormatException::class.java) {
            provider.parseGraph(jsonLd.byteInputStream(), "JSON-LD", badBase)
        }
        assertThrows(RdfFormatException::class.java) {
            provider.openTripleStream(jsonLd.byteInputStream(), "JSON-LD", badBase).use { it.toList() }
        }
        Rdf4jRepository.MemoryRepository().use { repo ->
            assertThrows(RdfFormatException::class.java) {
                provider.parseDataset(repo, jsonLd.byteInputStream(), "JSON-LD", badBase)
            }
        }
    }

    @Test
    fun `JSON-LD bounded reader rejects documents exceeding maxBytes with RdfFormatException`() {
        val jsonLd = """{"@id": "http://example.org/s", "http://example.org/p": "0123456789"}"""
        val error = assertThrows(RdfFormatException::class.java) {
            Rdf4jJsonLd.parseToHandler(jsonLd.byteInputStream(), "", {}, maxBytes = 16L)
        }
        assertTrue(error.message.orEmpty().contains("16"), error.message)
    }

    @Test
    fun `SerializationOptions prettyPrint and useAbbreviatedSyntax affect RDF4J Turtle output`() {
        val provider = Rdf4jProvider()
        Rdf4jRepository.MemoryRepository().use { repo ->
            val graph = repo.editDefaultGraph()
            val s = Iri("http://example.org/s")
            graph.addTriple(RdfTriple(s, Iri("http://example.org/p1"), string("v1")))
            graph.addTriple(RdfTriple(s, Iri("http://example.org/p2"), string("v2")))

            val pretty = provider.serializeGraph(
                graph,
                "TURTLE",
                SerializationOptions(
                    prettyPrint = true,
                    useAbbreviatedSyntax = true,
                    prefixMappings = mapOf("ex" to "http://example.org/"),
                ),
            )
            val flat = provider.serializeGraph(
                graph,
                "TURTLE",
                SerializationOptions(
                    prettyPrint = false,
                    useAbbreviatedSyntax = false,
                    prefixMappings = mapOf("ex" to "http://example.org/"),
                ),
            )
            assertTrue(pretty.contains("ex:s"), pretty)
            assertFalse(flat.contains("ex:s"), flat)
            assertTrue(flat.contains("<http://example.org/s>"), flat)
            assertEquals(
                provider.parseGraph(pretty.byteInputStream(), "TURTLE").getTriples().toSet(),
                provider.parseGraph(flat.byteInputStream(), "TURTLE").getTriples().toSet(),
            )
        }
    }
}
