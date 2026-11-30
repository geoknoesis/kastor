// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdf4j.reasoning

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.provider.MemoryGraph
import com.geoknoesis.kastor.rdf.reasoning.*
import com.geoknoesis.kastor.rdf.reasoning.providers.MemoryReasoner
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Duration

/** [ReasonerConfig] options are honoured (or clearly rejected) by the RDF4J reasoner. */
class Rdf4jReasonerConfigTest {
    private val ex = "http://example.org/"
    private fun iri(local: String) = Iri(ex + local)
    private val type = Iri("http://www.w3.org/1999/02/22-rdf-syntax-ns#type")
    private val subClassOf = Iri("http://www.w3.org/2000/01/rdf-schema#subClassOf")
    private val domain = Iri("http://www.w3.org/2000/01/rdf-schema#domain")

    private val schema = MemoryGraph(listOf(
        RdfTriple(iri("A"), subClassOf, iri("B")),
        RdfTriple(iri("p"), domain, iri("D")),
        RdfTriple(iri("x"), type, iri("A")),
        RdfTriple(iri("x"), iri("p"), iri("y")),
    ))

    private fun chain(classes: Int, instances: Int) = MemoryGraph(
        (0 until classes).map { RdfTriple(iri("C$it"), subClassOf, iri("C${it + 1}")) } +
            (0 until instances).map { RdfTriple(iri("i$it"), type, iri("C0")) },
    )

    @Test
    fun `rule subsets are rejected because the RDF4J inferencer cannot select rules`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            Rdf4jReasoner(ReasonerConfig(reasonerType = ReasonerType.RDFS, enabledRules = setOf(ReasoningRule.RDFS_SUBCLASS)))
        }
        assertTrue(error.message!!.contains("enabledRules"), error.message)
        // The complete RDFS rule set (also inside a larger set) is accepted.
        Rdf4jReasoner(ReasonerConfig.default())
        Rdf4jReasoner(ReasonerConfig.rdfs())
    }

    @Test
    fun `inferences that relate vocabulary terms are kept when they follow from asserted schema`() {
        val owl = "http://www.w3.org/2002/07/owl#"
        val rdfProperty = Iri("http://www.w3.org/1999/02/22-rdf-syntax-ns#Property")
        val range = Iri("http://www.w3.org/2000/01/rdf-schema#range")
        val xsdString = Iri("http://www.w3.org/2001/XMLSchema#string")
        val graph = MemoryGraph(listOf(
            RdfTriple(Iri(owl + "ObjectProperty"), subClassOf, rdfProperty),
            RdfTriple(Iri(owl + "FunctionalProperty"), subClassOf, Iri(owl + "ObjectProperty")),
            RdfTriple(iri("p"), range, xsdString),
        ))
        val inferred = Rdf4jReasoner(ReasonerConfig.rdfs()).getInferredTriples(graph).toSet()
        assertTrue(RdfTriple(Iri(owl + "FunctionalProperty"), subClassOf, rdfProperty) in inferred, "$inferred")
        assertTrue(RdfTriple(Iri(owl + "ObjectProperty"), type, Iri("http://www.w3.org/2000/01/rdf-schema#Class")) in inferred, "$inferred")
        // Datatype axioms hold without any data: they are not inferences even though the schema mentions xsd:string.
        assertTrue(inferred.none { it.subject == xsdString }, "${inferred.filter { it.subject == xsdString }}")
    }

    @Test
    fun `a worker thread that cannot be started returns its permit and leaves the reasoner usable`() {
        val permits = java.util.concurrent.Semaphore(2)
        val failing = java.util.concurrent.ThreadFactory { throw OutOfMemoryError("unable to create native thread") }
        val reasoner = Rdf4jReasoner(ReasonerConfig.rdfs(), System::nanoTime, { it.commit() }, permits, failing)
        repeat(5) {
            assertThrows(OutOfMemoryError::class.java) { reasoner.getInferredTriples(schema) }
            assertEquals(2, permits.availablePermits(), "the permit of a worker that never ran must be returned")
        }
        val unstartable = java.util.concurrent.ThreadFactory { task -> object : Thread(task) { override fun start() { throw IllegalThreadStateException("no start") } } }
        assertThrows(IllegalThreadStateException::class.java) {
            Rdf4jReasoner(ReasonerConfig.rdfs(), System::nanoTime, { it.commit() }, permits, unstartable).getInferredTriples(schema)
        }
        assertEquals(2, permits.availablePermits())
        val working = Rdf4jReasoner(ReasonerConfig.rdfs(), System::nanoTime, { it.commit() }, permits)
        assertTrue(RdfTriple(iri("x"), type, iri("B")) in working.getInferredTriples(schema))
    }

    @Test
    fun `exactly the axiomatic triples are dropped by default`() {
        val inferred = Rdf4jReasoner(ReasonerConfig.rdfs()).getInferredTriples(schema).toSet()
        assertTrue(RdfTriple(iri("x"), type, iri("B")) in inferred)
        assertTrue(RdfTriple(iri("x"), type, iri("D")) in inferred)

        val includeAxioms = ReasonerConfig.rdfs().copy(parameters = mapOf("includeAxiomaticTriples" to true))
        val withAxioms = Rdf4jReasoner(includeAxioms).getInferredTriples(schema).toSet()
        val axioms = Rdf4jReasoner(includeAxioms).getInferredTriples(MemoryGraph(emptyList())).toSet()
        assertTrue(axioms.isNotEmpty())
        assertEquals(withAxioms - axioms, inferred, "only the closure of the empty store is filtered")

        // Parity with the memory reasoner: every memory entailment is produced; RDF4J's inferencer adds only the RDFS
        // typing and reflexive entailments that the memory reasoner does not implement.
        val memory = MemoryReasoner(ReasonerConfig.rdfs()).getInferredTriples(schema).toSet()
        assertTrue(inferred.containsAll(memory), "missing: ${memory - inferred}")
        val rdfsTyping = setOf(
            "http://www.w3.org/2000/01/rdf-schema#Resource", "http://www.w3.org/2000/01/rdf-schema#Class",
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#Property", "http://www.w3.org/2000/01/rdf-schema#Datatype",
            "http://www.w3.org/2000/01/rdf-schema#Literal",
        )
        val reflexive = setOf(subClassOf, Iri("http://www.w3.org/2000/01/rdf-schema#subPropertyOf"))
        val unexplained = (inferred - memory).filterNot { t ->
            (t.predicate == type && (t.obj as? Iri)?.value in rdfsTyping) ||
                (t.predicate in reflexive && (t.subject == t.obj || (t.obj as? Iri)?.value in rdfsTyping))
        }
        assertTrue(unexplained.isEmpty(), "RDF4J-only entailments beyond RDFS typing: $unexplained")
    }

    @Test
    fun `inferences about vocabulary terms are kept`() {
        val seeAlso = Iri("http://www.w3.org/2000/01/rdf-schema#seeAlso")
        val subPropertyOf = Iri("http://www.w3.org/2000/01/rdf-schema#subPropertyOf")
        val graph = MemoryGraph(listOf(
            RdfTriple(seeAlso, subPropertyOf, iri("link")),
            RdfTriple(iri("link"), subPropertyOf, iri("related")),
            RdfTriple(iri("a"), seeAlso, iri("b")),
        ))
        val inferred = Rdf4jReasoner(ReasonerConfig.rdfs()).getInferredTriples(graph).toSet()
        assertTrue(RdfTriple(seeAlso, subPropertyOf, iri("related")) in inferred, "$inferred")
        assertTrue(RdfTriple(iri("a"), iri("related"), iri("b")) in inferred, "$inferred")
    }

    @Test
    fun `materializationThreshold bounds the inferred triples`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            Rdf4jReasoner(ReasonerConfig.rdfs().copy(materializationThreshold = 10)).reason(chain(10, 10))
        }
        assertTrue(error.message!!.contains("materializationThreshold"), error.message)
    }

    @Test
    fun `materializationThreshold bounds classification like the other calls`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            Rdf4jReasoner(ReasonerConfig.rdfs().copy(materializationThreshold = 10)).classify(chain(10, 10))
        }
        assertTrue(error.message!!.contains("materializationThreshold"), error.message)
        val classes = Rdf4jReasoner(ReasonerConfig.rdfs().copy(materializationThreshold = 10_000)).classify(chain(10, 10)).classHierarchy
        assertTrue(classes.isNotEmpty())
    }

    @Test
    fun `timeout uses the injected clock`() {
        val now = java.util.concurrent.atomic.AtomicLong()
        val clock = { now.addAndGet(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(1)) }
        val error = assertThrows(IllegalStateException::class.java) {
            Rdf4jReasoner(ReasonerConfig.rdfs().copy(timeout = Duration.ofMillis(30), materializationThreshold = Long.MAX_VALUE), clock).reason(chain(300, 300))
        }
        assertTrue(error.message!!.contains("timed out"), error.message)
    }

    /**
     * Deterministic: time is an injected clock that only moves when the scenario says so (a commit "takes" the whole
     * budget; waiting for a permit that is not free "takes" the rest of it), and the workers are the ones this
     * reasoner's own thread factory created, joined instead of being looked up among the JVM's threads.
     */
    @Test
    @org.junit.jupiter.api.Timeout(300)
    fun `an uninterruptible inferencer commit is abandoned at the deadline and abandoned work is capped`() {
        val release = java.util.concurrent.CountDownLatch(1)
        val started = java.util.concurrent.atomic.AtomicInteger()
        val now = java.util.concurrent.atomic.AtomicLong()
        val timeout = Duration.ofHours(1)
        // Emulates the inferencer's commit(), which computes the closure: it outlasts the caller's budget and ignores
        // interrupts until released.
        val stuckCommit: (org.eclipse.rdf4j.repository.RepositoryConnection) -> Unit = { connection ->
            started.incrementAndGet()
            now.addAndGet(timeout.toNanos())
            while (true) {
                try {
                    release.await()
                    break
                } catch (_: InterruptedException) {
                    // uninterruptible, like SchemaCachingRDFSInferencer's commit
                }
            }
            connection.commit()
        }
        val cap = 2
        // A timed acquire never waits: when no permit is free, the caller's whole remaining budget elapses at once.
        val permits = object : java.util.concurrent.Semaphore(cap) {
            override fun tryAcquire(timeout: Long, unit: java.util.concurrent.TimeUnit): Boolean {
                if (tryAcquire()) return true
                now.addAndGet(unit.toNanos(timeout))
                return false
            }
        }
        val workers = java.util.concurrent.CopyOnWriteArrayList<Thread>()
        val threads = java.util.concurrent.ThreadFactory { task -> Thread(task, "kastor-rdf4j-inference").also { workers.add(it) } }
        val reasoner = Rdf4jReasoner(ReasonerConfig.rdfs().copy(timeout = timeout), now::get, stuckCommit, permits, threads)
        val graph = chain(3, 3)
        try {
            repeat(cap) {
                val error = assertThrows(IllegalStateException::class.java) { reasoner.getInferredTriples(graph) }
                assertTrue(error.message!!.contains("timed out"), error.message)
                assertFalse(error.message!!.contains("too many RDFS inferences"), error.message)
            }
            assertEquals(cap, workers.size, "each timed-out call abandoned one inference")
            assertTrue(workers.all { it.isAlive }, "abandoned inferences go on in the background")
            assertEquals(0, permits.availablePermits(), "abandoned inferences keep their permits while they run")
            repeat(5) {
                val error = assertThrows(IllegalStateException::class.java) { reasoner.getInferredTriples(graph) }
                assertTrue(error.message!!.contains("too many RDFS inferences"), error.message)
                assertEquals(cap, workers.size, "abandoned inferences must not pile up")
            }
            assertEquals(cap, started.get(), "rejected calls must not start more inferences")
        } finally {
            release.countDown()
        }
        workers.forEach { it.join() }
        assertEquals(cap, permits.availablePermits(), "every abandoned inference returns its permit when it finishes")
        val inferred = Rdf4jReasoner(ReasonerConfig.rdfs(), System::nanoTime, { it.commit() }, permits).getInferredTriples(graph)
        assertTrue(RdfTriple(iri("i0"), type, iri("C3")) in inferred, "permits are released")
    }

    @Test
    fun `an abandoned inference releases its permit only after shutting its store down`() {
        val now = java.util.concurrent.atomic.AtomicLong()
        val started = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val repository = java.util.concurrent.atomic.AtomicReference<org.eclipse.rdf4j.repository.Repository>()
        val blockingCommit: (org.eclipse.rdf4j.repository.RepositoryConnection) -> Unit = {
            repository.set(it.repository)
            started.countDown()
            release.await(10, java.util.concurrent.TimeUnit.SECONDS)
            it.commit()
        }
        // Records, at the moment the permit is returned, whether the abandoned worker has already shut its store down.
        val storeOpenAtRelease = java.util.concurrent.CompletableFuture<Boolean>()
        val permits = object : java.util.concurrent.Semaphore(1) {
            override fun release() {
                repository.get()?.let { storeOpenAtRelease.complete(it.isInitialized) }
                super.release()
            }
        }
        // The injected clock passes the deadline as soon as the commit starts, so the call abandons it deterministically.
        val clock = { if (started.count == 0L) now.get() + Duration.ofHours(1).toNanos() else now.get() }
        val reasoner = Rdf4jReasoner(ReasonerConfig.rdfs().copy(timeout = Duration.ofHours(1)), clock, blockingCommit, permits)
        assertTimeoutPreemptively(Duration.ofSeconds(10)) {
            assertThrows(IllegalStateException::class.java) { reasoner.getInferredTriples(chain(3, 3)) }
        }
        release.countDown()
        assertFalse(storeOpenAtRelease.get(10, java.util.concurrent.TimeUnit.SECONDS), "permit released before the store was shut down")
    }

    @Test
    fun `waiting for the inferencer commit uses the injected clock`() {
        val now = java.util.concurrent.atomic.AtomicLong()
        // The injected clock is already past the deadline once the commit starts: the caller must not wait for it.
        val started = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val blockingCommit: (org.eclipse.rdf4j.repository.RepositoryConnection) -> Unit = {
            started.countDown()
            release.await(10, java.util.concurrent.TimeUnit.SECONDS)
            it.commit()
        }
        val clock = { if (started.count == 0L) now.get() + Duration.ofHours(1).toNanos() else now.get() }
        val reasoner = Rdf4jReasoner(ReasonerConfig.rdfs().copy(timeout = Duration.ofHours(1)), clock, blockingCommit, java.util.concurrent.Semaphore(1))
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(5)) {
                val error = assertThrows(IllegalStateException::class.java) { reasoner.getInferredTriples(chain(3, 3)) }
                assertTrue(error.message!!.contains("timed out"), error.message)
            }
        } finally {
            release.countDown()
        }
    }

    @Test
    fun `OWL Micro is rejected with a clear error`() {
        val provider = Rdf4jReasonerProvider()
        assertFalse(provider.isSupported(ReasonerType.OWL_MICRO))
        val error = assertThrows(IllegalArgumentException::class.java) { provider.createReasoner(ReasonerConfig(reasonerType = ReasonerType.OWL_MICRO)) }
        assertTrue(error.message!!.contains("OWL_MICRO"), error.message)
    }

    /** A timeout too long for a nanosecond deadline (`Duration.ofMillis(Long.MAX_VALUE)`) means no limit, as for the memory reasoner. */
    @Test
    fun `a timeout too long for nanoseconds means no limit`() {
        val expected = Rdf4jReasoner(ReasonerConfig.rdfs()).getInferredTriples(schema).toSet()
        assertTrue(expected.isNotEmpty())
        for (timeout in listOf(java.time.Duration.ofMillis(Long.MAX_VALUE), java.time.Duration.ofSeconds(Long.MAX_VALUE), java.time.Duration.ofNanos(Long.MAX_VALUE))) {
            assertEquals(expected, Rdf4jReasoner(ReasonerConfig.rdfs().copy(timeout = timeout)).getInferredTriples(schema).toSet(), "$timeout")
        }
    }
}
