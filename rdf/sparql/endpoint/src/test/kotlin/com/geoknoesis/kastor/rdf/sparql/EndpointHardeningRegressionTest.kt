// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Direction
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.LangString
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.RdfConfig
import com.geoknoesis.kastor.rdf.RdfQueryException
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.SparqlConstructQuery
import com.geoknoesis.kastor.rdf.SparqlDescribeQuery
import com.geoknoesis.kastor.rdf.TripleTerm
import com.geoknoesis.kastor.rdf.UrlAddressPolicy
import com.geoknoesis.kastor.rdf.vocab.XSD
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EndpointHardeningRegressionTest {

    @Test
    fun `AddressChecks uses a bounded thread pool and bounded queue`() {
        val pool = AddressChecks.executor
        assertTrue(pool.maximumPoolSize in 16..1024, "expected bounded pool size, got ${pool.maximumPoolSize}")
        assertTrue(pool.allowsCoreThreadTimeOut())
        assertEquals(AddressChecks.MAX_QUEUED_CHECKS, pool.queue.remainingCapacity() + pool.queue.size)
    }

    @Test
    fun `SPARQL endpoint capabilities do not falsely advertise service description support`() {
        assertFalse(SparqlProvider().getCapabilities("endpoint").supportsServiceDescription)
    }

    @Test
    fun `JsonBindingRows decodes SPARQL 1_2 triple terms, nested triples, and directional lang strings`() {
        val doc = """
            {
              "head": { "vars": ["t", "nested", "rtl", "ltr"] },
              "results": {
                "bindings": [
                  {
                    "t": {
                      "type": "triple",
                      "value": {
                        "subject": { "type": "bnode", "value": "b1" },
                        "predicate": { "type": "uri", "value": "urn:p" },
                        "object": { "type": "literal", "value": "مرحبا", "xml:lang": "ar", "its:dir": "rtl" }
                      }
                    },
                    "nested": {
                      "value": {
                        "subject": { "type": "uri", "value": "urn:outer" },
                        "predicate": { "type": "uri", "value": "urn:claims" },
                        "object": {
                          "type": "triple",
                          "value": {
                            "subject": { "type": "uri", "value": "urn:s" },
                            "predicate": { "type": "uri", "value": "urn:p2" },
                            "object": { "type": "literal", "value": "42", "datatype": "http://www.w3.org/2001/XMLSchema#integer" }
                          }
                        }
                      },
                      "type": "triple"
                    },
                    "rtl": { "type": "literal", "value": "سلام", "xml:lang": "fa", "its:dir": "rtl" },
                    "ltr": {
                      "type": "literal",
                      "value": "Hello",
                      "xml:lang": "en",
                      "its:dir": "ltr",
                      "datatype": "http://www.w3.org/1999/02/22-rdf-syntax-ns#dirLangString"
                    }
                  }
                ]
              }
            }
        """.trimIndent()
        val decoder = JsonBindingRows(doc.byteInputStream())
        val rows = decoder.rows().toList()
        assertEquals(1, rows.size)
        val row = rows.single()
        assertEquals(
            TripleTerm(RdfTriple(BlankNode("b1"), Iri("urn:p"), LangString("مرحبا", "ar", Direction.RTL))),
            row.get("t"),
        )
        assertEquals(
            TripleTerm(
                RdfTriple(
                    Iri("urn:outer"),
                    Iri("urn:claims"),
                    TripleTerm(RdfTriple(Iri("urn:s"), Iri("urn:p2"), Literal("42", XSD.integer))),
                ),
            ),
            row.get("nested"),
        )
        assertEquals(LangString("سلام", "fa", Direction.RTL), row.get("rtl"))
        assertEquals(LangString("Hello", "en", Direction.LTR), row.get("ltr"))
        assertTrue(decoder.retainedBytes > 0)
    }

    @Test
    fun `JsonBindingRows rejects invalid SPARQL 1_2 triple and directional bindings`() {
        fun wrap(binding: String) = """{"head":{"vars":["x"]},"results":{"bindings":[{"x":$binding}]}}"""
        val invalidStructural = listOf(
            """{"type":"triple","value":"not-an-object"}""",
            """{"type":"triple","value":[]}""",
            """{"type":"triple","value":{"subject":{"type":"uri","value":"urn:s"},"predicate":{"type":"uri","value":"urn:p"}}}""",
            """{"type":"triple","value":{"subject":{"type":"uri","value":"urn:s"},"subject":{"type":"uri","value":"urn:s"},"predicate":{"type":"uri","value":"urn:p"},"object":{"type":"uri","value":"urn:o"}}}""",
            """{"type":"triple","value":{"subject":{"type":"uri","value":"urn:s"},"predicate":{"type":"uri","value":"urn:p"},"object":{"type":"uri","value":"urn:o"}},"xml:lang":"en"}""",
            """{"type":"uri","value":"urn:s","its:dir":"ltr"}""",
            """{"type":"literal","value":"hi","xml:lang":"en","its:dir":"ltr","its:dir":"ltr"}""",
            """{"type":"literal","value":"hi","xml:lang":"en","its:dir":"auto"}""",
            """{"type":"literal","value":"hi","its:dir":"ltr"}""",
            """{"type":"literal","value":"hi","xml:lang":"en","its:dir":"ltr","datatype":"http://www.w3.org/1999/02/22-rdf-syntax-ns#langString"}""",
        )
        for (bad in invalidStructural) {
            assertThrows(IllegalStateException::class.java, { JsonBindingRows(wrap(bad).byteInputStream()).rows().toList() }, bad)
        }

        // Literal subject / predicate is a term-model error: fails under FAIL, skips under SKIP_ROW.
        val badSubject = wrap(
            """{"type":"triple","value":{"subject":{"type":"literal","value":"s"},"predicate":{"type":"uri","value":"urn:p"},"object":{"type":"uri","value":"urn:o"}}}""",
        )
        val badPredicate = wrap(
            """{"type":"triple","value":{"subject":{"type":"uri","value":"urn:s"},"predicate":{"type":"bnode","value":"p"},"object":{"type":"uri","value":"urn:o"}}}""",
        )
        for (doc in listOf(badSubject, badPredicate)) {
            assertThrows(IllegalStateException::class.java, { JsonBindingRows(doc.byteInputStream()).rows().toList() }, doc)
            val lenient = JsonBindingRows(doc.byteInputStream(), malformedTerms = MalformedTermPolicy.SKIP_ROW)
            assertEquals(emptyList<Any>(), lenient.rows().toList())
            assertEquals(1L, lenient.skippedRows)
        }

        // Excessive nesting depth is rejected cleanly.
        var nested = """{"type":"uri","value":"urn:leaf"}"""
        repeat(JsonBindingTerms.MAX_TRIPLE_DEPTH + 1) {
            nested = """{"type":"triple","value":{"subject":{"type":"uri","value":"urn:s"},"predicate":{"type":"uri","value":"urn:p"},"object":$nested}}"""
        }
        val deepErr = assertThrows(IllegalStateException::class.java) {
            JsonBindingRows(wrap(nested).byteInputStream()).rows().toList()
        }
        assertTrue(deepErr.message!!.contains("nested more than"), deepErr.message)
    }

    @Test
    fun `SparqlRepository supports CONSTRUCT and DESCRIBE across RDF graph media types`() {
        val s = Iri("http://example.org/alice")
        val p = Iri("http://example.org/name")
        val o = Literal("Alice", XSD.string)
        val ntriples = "<http://example.org/alice> <http://example.org/name> \"Alice\" .\n"
        val turtle = "<#self> <http://example.org/name> \"Alice\" .\n"

        LocalEndpoint { exchange, request ->
            val (status, contentType, body) = when {
                request.body.contains("CONSTRUCT") && request.body.contains("badtype") ->
                    Triple(200, "text/html", "<html>login</html>")
                request.body.contains("CONSTRUCT") && request.body.contains("fail500") ->
                    Triple(500, "text/plain", "boom")
                request.body.contains("CONSTRUCT") && request.body.contains("notype") ->
                    Triple(200, null, ntriples)
                request.body.contains("CONSTRUCT") ->
                    Triple(200, "application/n-triples; charset=utf-8", ntriples)
                else ->
                    Triple(200, "text/turtle", turtle)
            }
            contentType?.let { exchange.responseHeaders.add("Content-Type", it) }
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }.use { endpoint ->
            SparqlRepository(SparqlEndpointConfig(endpoint.url)).use { repo ->
                val constructed = repo.construct(SparqlConstructQuery("CONSTRUCT { ?s ?p ?o } WHERE { ?s ?p ?o }")).toList()
                assertEquals(listOf(RdfTriple(s, p, o)), constructed)
                val accept = endpoint.requests.first().headers["accept"].orEmpty()
                assertTrue(accept.contains("application/n-triples"), accept)
                assertTrue(accept.contains("text/turtle"), accept)

                val described = repo.describe(SparqlDescribeQuery("DESCRIBE <http://example.org/alice>")).toList()
                assertEquals(listOf(RdfTriple(Iri("${endpoint.url}#self"), p, o)), described)

                val missingType = repo.construct(SparqlConstructQuery("CONSTRUCT { ?s ?p ?o } WHERE { # notype\n ?s ?p ?o }")).toList()
                assertEquals(listOf(RdfTriple(s, p, o)), missingType)

                assertThrows(RdfQueryException::class.java) {
                    repo.construct(SparqlConstructQuery("CONSTRUCT { ?s ?p ?o } WHERE { # badtype\n ?s ?p ?o }"))
                }
                assertThrows(RdfQueryException::class.java) {
                    repo.construct(SparqlConstructQuery("CONSTRUCT { ?s ?p ?o } WHERE { # fail500\n ?s ?p ?o }"))
                }
            }
            val closedRepo = SparqlRepository(SparqlEndpointConfig(endpoint.url))
            closedRepo.close()
            assertThrows(IllegalStateException::class.java) {
                closedRepo.construct(SparqlConstructQuery("CONSTRUCT { ?s ?p ?o } WHERE { ?s ?p ?o }"))
            }
            assertThrows(IllegalStateException::class.java) {
                closedRepo.describe(SparqlDescribeQuery("DESCRIBE <http://example.org/alice>"))
            }
        }
    }

    @Test
    fun `SparqlProvider and SparqlEndpointConfig fromOptions cover variant and option branches`() {
        val provider = SparqlProvider()
        assertEquals("sparql", provider.id)
        assertEquals("SPARQL Repository", provider.name)
        assertEquals(listOf("sparql"), provider.variants().map { it.id })
        assertThrows(IllegalArgumentException::class.java) {
            provider.createRepository("unknown", RdfConfig())
        }
        assertThrows(IllegalArgumentException::class.java) {
            SparqlEndpointConfig.fromOptions(emptyMap())
        }
        val config = SparqlEndpointConfig.fromOptions(
            mapOf(
                "location" to "https://example.org/sparql",
                "updateLocation" to "https://example.org/update",
                "queryMethod" to "post_form",
                "updateMethod" to "post_form",
                "requestTimeoutMillis" to "none",
                "streamingRequestTimeoutMillis" to "none",
                "maxStreamedResponseBytes" to "none",
                "followCrossOriginRedirects" to "true",
                "strictContentType" to "false",
                "malformedTerms" to "skip_row",
                "redirectAddressPolicy" to "ALLOW_ALL",
                "maxRedirects" to "3",
                "maxGetUrlLength" to "1500",
                "maxBlankNodeComponentTriples" to "500",
                "maxResultRowChars" to "8192",
                "maxBufferedResultBytes" to "65536",
            ),
        )
        assertEquals(SparqlQueryMethod.POST_FORM, config.queryMethod)
        assertEquals(SparqlUpdateMethod.POST_FORM, config.updateMethod)
        assertNull(config.requestTimeout)
        assertNull(config.streamingRequestTimeout)
        assertNull(config.maxStreamedResponseBytes)
        assertTrue(config.followCrossOriginRedirects)
        assertFalse(config.strictContentType)
        assertEquals(MalformedTermPolicy.SKIP_ROW, config.malformedTerms)
        assertEquals(UrlAddressPolicy.ALLOW_ALL, config.redirectAddressPolicy)
        assertEquals(3, config.maxRedirects)

        for (bad in listOf(
            mapOf("location" to "https://example.org/sparql", "strictContentType" to "maybe"),
            mapOf("location" to "https://example.org/sparql", "queryMethod" to "PUT"),
            mapOf("location" to "https://example.org/sparql", "redirectAddressPolicy" to "CUSTOM"),
        )) {
            assertThrows(IllegalArgumentException::class.java) { SparqlEndpointConfig.fromOptions(bad) }
        }
    }
}
