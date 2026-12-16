// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.starter.jena

import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfFormat
import com.geoknoesis.kastor.rdf.RdfJava
import com.geoknoesis.kastor.rdf.sparql.SparqlEndpointConfig
import com.geoknoesis.kastor.rdf.vocab.FOAF
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files

class KastorJenaStarterTest {

    @Test
    fun `memory and RDFS repositories work out of the box with RdfJava stream queries`() {
        assertEquals("jena", KastorJena.provider().id)
        KastorJena.memory().use { repo ->
            val alice = RdfJava.iri("https://example.org/alice")
            RdfJava.addTriple(repo, alice, FOAF.name, RdfJava.literal("Alice"))
            val names = RdfJava.withSelectStream(
                repo,
                RdfJava.sandboxedSelectQuery("PREFIX foaf: <http://xmlns.com/foaf/0.1/> SELECT ?n WHERE { ?s foaf:name ?n }"),
            ) { stream -> stream.map { it.getString("n") }.toList() }
            assertEquals(listOf("Alice"), names)
        }
        KastorJena.memoryWithRdfs().use { repo ->
            assertTrue(repo.getCapabilities().supportsInference)
        }
    }

    @Test
    fun `persistent TDB2 store round-trips triples across reopen`() {
        val dbDir = Files.createTempDirectory("kastor-jena-starter-tdb2-")
        val alice = RdfJava.iri("https://example.org/alice")
        KastorJena.persistent(dbDir).use { repo ->
            repo.transaction {
                RdfJava.addTriple(this, alice, FOAF.name, RdfJava.literal("Alice"))
            }
        }
        KastorJena.persistent(dbDir).use { repo ->
            repo.readTransaction {
                assertEquals(1, defaultGraph.size())
            }
        }
    }

    @Test
    fun `native SHACL validation and remote endpoint construction work via single starter`() {
        val shapes = Rdf.parse(
            """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix foaf: <http://xmlns.com/foaf/0.1/> .
            @prefix ex: <https://example.org/> .
            ex:PersonShape a sh:NodeShape ;
              sh:targetClass foaf:Person ;
              sh:property [ sh:path foaf:name ; sh:minCount 1 ] .
            """.trimIndent(),
            RdfFormat.TURTLE,
        )
        val valid = Rdf.parse(
            "@prefix foaf: <http://xmlns.com/foaf/0.1/> . <https://example.org/a> a foaf:Person ; foaf:name \"Alice\" .",
            RdfFormat.TURTLE,
        )
        val invalid = Rdf.parse(
            "@prefix foaf: <http://xmlns.com/foaf/0.1/> . <https://example.org/b> a foaf:Person .",
            RdfFormat.TURTLE,
        )
        assertTrue(KastorJena.validate(valid, shapes).isValid)
        assertFalse(KastorJena.validate(invalid, shapes).isValid)

        KastorJena.remoteEndpoint("https://sparql.example.org/query").use { repo ->
            assertFalse(repo.isClosed())
        }
        KastorJena.remoteEndpoint(SparqlEndpointConfig(endpoint = "https://sparql.example.org/query")).use { repo ->
            assertFalse(repo.isClosed())
        }
    }
}
