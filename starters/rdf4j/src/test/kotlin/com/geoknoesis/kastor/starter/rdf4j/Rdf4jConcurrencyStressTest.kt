// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.starter.rdf4j

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfJava
import com.geoknoesis.kastor.rdf.SandboxedAskQuery
import com.geoknoesis.kastor.rdf.SandboxedConstructQuery
import com.geoknoesis.kastor.rdf.SandboxedDescribeQuery
import com.geoknoesis.kastor.rdf.SandboxedSelectQuery
import com.geoknoesis.kastor.rdf.add
import com.geoknoesis.kastor.rdf.vocab.FOAF
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class Rdf4jConcurrencyStressTest {

    @Test
    fun `virtual threads concurrently write read and execute sandboxed 4-form queries safely`() {
        val writers = 16
        val readers = 16
        val writesPerWorker = 10

        KastorRdf4j.memory().use { repo ->
            val completedReads = AtomicInteger(0)
            Executors.newVirtualThreadPerTaskExecutor().use { pool ->
                val tasks = mutableListOf<Callable<Unit>>()
                repeat(writers) { w ->
                    tasks += Callable {
                        repeat(writesPerWorker) { i ->
                            repo.transaction {
                                add {
                                    Iri("https://example.org/r$w/item$i") - FOAF.name - "item-$w-$i"
                                }
                            }
                        }
                    }
                }
                repeat(readers) {
                    tasks += Callable {
                        repeat(10) {
                            repo.readTransaction {
                                withSelectRows(SandboxedSelectQuery("SELECT (COUNT(*) AS ?c) WHERE { ?s ?p ?o }")) { rows ->
                                    assertTrue(rows.count() == 1)
                                }
                                ask(SandboxedAskQuery("ASK { ?s ?p ?o }"))
                                construct(SandboxedConstructQuery("CONSTRUCT { ?s ?p ?o } WHERE { ?s ?p ?o } LIMIT 5"))
                                describe(SandboxedDescribeQuery("DESCRIBE <https://example.org/r0/item0>"))
                            }
                            completedReads.incrementAndGet()
                        }
                    }
                }
                pool.invokeAll(tasks).forEach { it.get() }
            }

            assertEquals(readers * 10, completedReads.get())
            val total = RdfJava.readTransactionResult(repo) { tx -> tx.defaultGraph.size() }
            assertEquals(writers * writesPerWorker, total)
        }
    }
}
