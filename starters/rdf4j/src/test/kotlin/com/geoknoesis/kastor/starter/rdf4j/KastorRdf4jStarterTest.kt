// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.starter.rdf4j

import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfFormat
import com.geoknoesis.kastor.rdf.RdfJava
import com.geoknoesis.kastor.rdf.sparql.SparqlEndpointConfig
import com.geoknoesis.kastor.rdf.vocab.FOAF
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class KastorRdf4jStarterTest {

    @Test
    fun `memory and RDFS repositories work out of the box with RdfJava stream queries`() {
        assertEquals("rdf4j", KastorRdf4j.provider().id)
        KastorRdf4j.memory().use { repo ->
            val alice = RdfJava.iri("https://example.org/alice")
            RdfJava.addTriple(repo, alice, FOAF.name, RdfJava.literal("Alice"))
            val names = RdfJava.withSelectStream(
                repo,
                RdfJava.sandboxedSelectQuery("PREFIX foaf: <http://xmlns.com/foaf/0.1/> SELECT ?n WHERE { ?s foaf:name ?n }"),
            ) { stream -> stream.map { it.getString("n") }.toList() }
            assertEquals(listOf("Alice"), names)
        }
        KastorRdf4j.memoryWithRdfs().use { repo ->
            assertTrue(repo.getCapabilities().supportsInference)
        }
    }

    @Test
    fun `persistent NativeStore round-trips triples across reopen`(@TempDir tempDir: Path) {
        val dbDir = tempDir.resolve("native")
        val alice = RdfJava.iri("https://example.org/alice")
        KastorRdf4j.persistent(dbDir).use { repo ->
            repo.transaction {
                RdfJava.addTriple(this, alice, FOAF.name, RdfJava.literal("Alice"))
            }
        }
        KastorRdf4j.persistent(dbDir).use { repo ->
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
        assertTrue(KastorRdf4j.validate(valid, shapes).isValid)
        assertFalse(KastorRdf4j.validate(invalid, shapes).isValid)

        KastorRdf4j.remoteEndpoint("https://sparql.example.org/query").use { repo ->
            assertFalse(repo.isClosed())
        }
        KastorRdf4j.remoteEndpoint(SparqlEndpointConfig(endpoint = "https://sparql.example.org/query")).use { repo ->
            assertFalse(repo.isClosed())
        }
    }
}
