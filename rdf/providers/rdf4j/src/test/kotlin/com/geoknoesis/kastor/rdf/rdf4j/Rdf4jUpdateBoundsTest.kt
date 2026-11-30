// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdf4j

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfAddressRefusedException
import com.geoknoesis.kastor.rdf.RdfQueryException
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.TypedLiteral
import com.geoknoesis.kastor.rdf.UpdateQuery
import com.geoknoesis.kastor.rdf.UrlLoadOptions
import com.geoknoesis.kastor.rdf.sparql.internal.SandboxLimitException
import org.eclipse.rdf4j.model.Value
import org.eclipse.rdf4j.model.ValueFactory
import org.eclipse.rdf4j.query.algebra.evaluation.function.Function
import org.eclipse.rdf4j.query.algebra.evaluation.function.FunctionRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

class Rdf4jUpdateBoundsTest {

    private val trustedFiles: UrlLoadOptions =
        UrlLoadOptions.ALLOW_ALL_ADDRESSES.withAllowedSchemes(setOf("http", "https", "file"))

    @Test
    fun `LOAD blocks file, loopback, and cloud metadata URLs by default`() {
        val doc = kotlin.io.path.createTempFile("kastor-rdf4j-lfi", ".ttl").toFile().apply {
            writeText("<http://e/s> <http://e/p> \"secret\" .\n")
            deleteOnExit()
        }
        val hits = AtomicInteger()
        ServerSocket(0).use { server ->
            val listener = Thread {
                try {
                    server.accept().close()
                    hits.incrementAndGet()
                } catch (_: Exception) {
                }
            }.apply { isDaemon = true; start() }
            try {
                Rdf4jRepository.MemoryRepository().use { repo ->
                    val fileErr = assertThrows(RdfQueryException::class.java) {
                        repo.update(UpdateQuery("LOAD <${doc.toURI()}>"))
                    }
                    assertTrue(
                        generateSequence<Throwable>(fileErr) { it.cause }.any { it is RdfAddressRefusedException } ||
                            fileErr.message.orEmpty().contains("scheme", ignoreCase = true) ||
                            fileErr.message.orEmpty().contains("refuse", ignoreCase = true),
                        "expected refusal for file: LOAD, got: $fileErr",
                    )

                    val loopbackErr = assertThrows(RdfQueryException::class.java) {
                        repo.update(UpdateQuery("LOAD <http://127.0.0.1:${server.localPort}/data.ttl>"))
                    }
                    assertTrue(
                        generateSequence<Throwable>(loopbackErr) { it.cause }.any { it is RdfAddressRefusedException },
                        "expected RdfAddressRefusedException for loopback LOAD, got: $loopbackErr",
                    )

                    val metadataErr = assertThrows(RdfQueryException::class.java) {
                        repo.update(UpdateQuery("LOAD <http://169.254.169.254/latest/meta-data/>"))
                    }
                    assertTrue(
                        generateSequence<Throwable>(metadataErr) { it.cause }.any { it is RdfAddressRefusedException },
                        "expected RdfAddressRefusedException for metadata LOAD, got: $metadataErr",
                    )

                    assertEquals(0, repo.defaultGraph.size())
                    assertEquals(0, hits.get(), "refused loopback LOAD must never open a socket")

                    // LOAD SILENT absorbs refusals without loading data or hitting the socket.
                    repo.update(UpdateQuery("LOAD SILENT <${doc.toURI()}>"))
                    repo.update(UpdateQuery("LOAD SILENT <http://127.0.0.1:${server.localPort}/data.ttl>"))
                    assertEquals(0, repo.defaultGraph.size())
                    assertEquals(0, hits.get())
                }
            } finally {
                server.close()
                listener.join(1_000)
            }
        }
    }

    @Test
    fun `LOAD with trusted options loads triples and targets named graph`() {
        val ttl = kotlin.io.path.createTempFile("kastor-rdf4j-load", ".ttl").toFile().apply {
            writeText("<http://e/a> <http://e/p> 42 , \"x\"@en .\n")
            deleteOnExit()
        }
        val trig = kotlin.io.path.createTempFile("kastor-rdf4j-load", ".trig").toFile().apply {
            writeText("<http://e/g1> { <http://e/a> <http://e/p> 1 . }\n")
            deleteOnExit()
        }
        Rdf4jRepository.MemoryRepository().use { repo ->
            repo.updateLoadOptions = trustedFiles
            repo.update(UpdateQuery("LOAD <${ttl.toURI()}>"))
            repo.update(UpdateQuery("LOAD <${ttl.toURI()}> INTO GRAPH <http://e/loaded>"))
            repo.update(UpdateQuery("LOAD SILENT <${ttl.toURI()}.missing>"))

            assertEquals(2, repo.defaultGraph.size())
            assertEquals(2, repo.getGraph(Iri("http://e/loaded")).size())

            repo.update(UpdateQuery("LOAD <${trig.toURI()}> INTO GRAPH <http://e/loadedTrig>"))
            assertEquals(1, repo.getGraph(Iri("http://e/loadedTrig")).size())
            assertEquals(0, repo.getGraph(Iri("http://e/g1")).size())
        }
    }

    @Test
    fun `UPDATE WHERE blocks SERVICE, SERVICE SILENT, non-standard functions, and sandbox-limit expressions`() {
        val globalIri = "urn:kastor:test:update-global-fn"
        val calls = AtomicInteger()
        val globalFn = object : Function {
            override fun getURI(): String = globalIri
            @Suppress("OVERRIDE_DEPRECATION")
            override fun evaluate(valueFactory: ValueFactory, vararg args: Value): Value {
                calls.incrementAndGet()
                return valueFactory.createLiteral("called")
            }
        }
        FunctionRegistry.getInstance().add(globalFn)
        try {
            Rdf4jRepository.MemoryRepository().use { repo ->
                repo.update(UpdateQuery("INSERT DATA { <http://e/s> <http://e/p> 1 }"))

                for (service in listOf(
                    "INSERT { <http://e/s> <http://e/q> ?o } WHERE { SERVICE <http://127.0.0.1:9/sparql> { ?s ?p ?o } }",
                    "DELETE { <http://e/s> <http://e/p> ?o } INSERT { <http://e/s> <http://e/q> ?o } WHERE { SERVICE SILENT <http://127.0.0.1:9/sparql> { ?s ?p ?o } }",
                )) {
                    val err = assertThrows(RdfQueryException::class.java) { repo.update(UpdateQuery(service)) }
                    assertTrue(err.message.orEmpty().contains("SERVICE", ignoreCase = true), "expected SERVICE refusal: $err")
                }

                // Non-standard global RDF4J function must not be invoked in UPDATE WHERE.
                repo.update(UpdateQuery("INSERT { <http://e/s> <http://e/ext> ?v } WHERE { <http://e/s> <http://e/p> ?o BIND(<$globalIri>(?o) AS ?v) }"))
                assertEquals(0, calls.get(), "non-standard global RDF4J function must never be called from UPDATE WHERE")
                assertEquals(0, repo.defaultGraph.find(predicate = Iri("http://e/ext")).size)

                // Huge computed CONCAT/STRDT expressions must hit SandboxLimitException.
                val doublings = "BIND(\"1111111111\" AS ?a0) " + (1..17).joinToString(" ") { "BIND(CONCAT(?a${it - 1}, ?a${it - 1}) AS ?a$it)" }
                val strdtErr = assertThrows(RdfQueryException::class.java) {
                    repo.update(
                        UpdateQuery(
                            "PREFIX xsd: <http://www.w3.org/2001/XMLSchema#> " +
                                "INSERT { <http://e/s> <http://e/big> ?v } WHERE { $doublings BIND(STRDT(?a17, xsd:integer) AS ?v) }",
                        ),
                    )
                }
                assertTrue(
                    generateSequence<Throwable>(strdtErr) { it.cause }.any { it is SandboxLimitException },
                    "expected SandboxLimitException in cause chain, got: $strdtErr",
                )

                // Realistic updates still work normally.
                val xsd = "http://www.w3.org/2001/XMLSchema#"
                repo.update(
                    UpdateQuery(
                        "PREFIX xsd: <$xsd> DELETE { <http://e/s> <http://e/p> ?n } INSERT { <http://e/s> <http://e/p> ?k } " +
                            "WHERE { <http://e/s> <http://e/p> ?n BIND(?n + 1 AS ?k) }",
                    ),
                )
                assertTrue(
                    RdfTriple(Iri("http://e/s"), Iri("http://e/p"), TypedLiteral("2", Iri("${xsd}integer"))) in
                        repo.defaultGraph.getTriples(),
                )
            }
        } finally {
            FunctionRegistry.getInstance().remove(globalFn)
        }
    }
}
