// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.jena.reasoning

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.jena.JenaProvider
import com.geoknoesis.kastor.rdf.reasoning.ReasonerConfig
import com.geoknoesis.kastor.rdf.reasoning.ReasonerType
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Axiom filtering, timeout coverage of rule preparation and early threshold checks of the Jena reasoner. */
class JenaReasonerBoundsTest {
    private val ex = "http://example.org/"
    private val rdfs = "http://www.w3.org/2000/01/rdf-schema#"
    private val type = Iri("http://www.w3.org/1999/02/22-rdf-syntax-ns#type")
    private fun iri(local: String) = Iri(ex + local)
    private fun turtle(text: String): RdfGraph = JenaProvider().parseGraph(text.byteInputStream(), "TURTLE")

    private fun chain(classes: Int, instances: Int): RdfGraph = turtle(buildString {
        appendLine("@prefix rdfs: <$rdfs> . @prefix ex: <$ex> .")
        for (c in 0 until classes) appendLine("ex:C$c rdfs:subClassOf ex:C${c + 1} .")
        for (i in 0 until instances) appendLine("ex:i$i a ex:C0 .")
    })

    private val seeAlso = Iri(rdfs + "seeAlso")
    private val subPropertyOf = Iri(rdfs + "subPropertyOf")
    private val vocabularyData = turtle("""
        @prefix rdfs: <$rdfs> . @prefix ex: <$ex> .
        rdfs:seeAlso rdfs:subPropertyOf ex:link .
        ex:link rdfs:subPropertyOf ex:related .
        ex:a rdfs:seeAlso ex:b .
    """.trimIndent())

    @Test
    fun `inferences about vocabulary terms are kept and only exact axioms are dropped`() {
        for (config in listOf(ReasonerConfig.rdfs(), ReasonerConfig(reasonerType = ReasonerType.OWL_MICRO))) {
            val inferred = JenaReasoner(config).getInferredTriples(vocabularyData).toSet()
            assertTrue(RdfTriple(seeAlso, subPropertyOf, iri("related")) in inferred, "${config.reasonerType}: $inferred")
            assertTrue(RdfTriple(iri("a"), iri("link"), iri("b")) in inferred, "${config.reasonerType}")
            assertTrue(RdfTriple(iri("a"), iri("related"), iri("b")) in inferred, "${config.reasonerType}")

            // Exactly the closure of the empty graph is excluded.
            val axioms = JenaReasoner(config.copy(parameters = mapOf("includeAxiomaticTriples" to true)))
                .getInferredTriples(turtle("")).toSet()
            assertTrue(axioms.isNotEmpty(), "${config.reasonerType} has axioms")
            assertTrue(inferred.none { it in axioms }, "${config.reasonerType}: no axiom reported")
            val withAxioms = JenaReasoner(config.copy(parameters = mapOf("includeAxiomaticTriples" to true))).getInferredTriples(vocabularyData).toSet()
            assertEquals(inferred + axioms.filter { it in withAxioms }, withAxioms, "${config.reasonerType}: the axiom filter removes nothing else")
        }
    }

    @Test
    fun `timeout uses the injected clock`() {
        val now = AtomicLong()
        val clock = { now.addAndGet(TimeUnit.MILLISECONDS.toNanos(1)) }
        val reasoner = JenaReasoner(ReasonerConfig.rdfs().copy(timeout = Duration.ofMillis(50), materializationThreshold = Long.MAX_VALUE), clock, { it.prepare() }, Semaphore(4))
        val error = assertThrows(IllegalStateException::class.java) { reasoner.reason(chain(300, 300)) }
        assertTrue(error.message!!.contains("timed out"), error.message)
    }

    /**
     * Deterministic: time is an injected clock that only moves when the scenario says so (a preparation "takes" the
     * whole budget; waiting for a permit that is not free "takes" the rest of it), and the workers are the ones this
     * reasoner's own thread factory created, joined instead of being looked up among the JVM's threads.
     */
    @Test
    @org.junit.jupiter.api.Timeout(300)
    fun `an uninterruptible rule preparation is abandoned at the deadline and abandoned work is capped`() {
        val release = CountDownLatch(1)
        val started = AtomicInteger()
        val now = AtomicLong()
        val timeout = Duration.ofHours(1)
        // Emulates Jena's prepare(): it outlasts the caller's budget and ignores interrupts until released.
        val stuckPrepare: (org.apache.jena.rdf.model.InfModel) -> Unit = {
            started.incrementAndGet()
            now.addAndGet(timeout.toNanos())
            while (true) {
                try {
                    release.await()
                    break
                } catch (_: InterruptedException) {
                    // keep going, like uninterruptible preparation
                }
            }
        }
        val cap = 2
        // A timed acquire never waits: when no permit is free, the caller's whole remaining budget elapses at once.
        val permits = object : Semaphore(cap) {
            override fun tryAcquire(timeout: Long, unit: TimeUnit): Boolean {
                if (tryAcquire()) return true
                now.addAndGet(unit.toNanos(timeout))
                return false
            }
        }
        val workers = java.util.concurrent.CopyOnWriteArrayList<Thread>()
        val threads = java.util.concurrent.ThreadFactory { task -> Thread(task, "kastor-jena-prepare").also { workers.add(it) } }
        val reasoner = JenaReasoner(ReasonerConfig.rdfs().copy(timeout = timeout), now::get, stuckPrepare, permits, threads)
        val graph = chain(3, 3)
        try {
            repeat(cap) {
                val error = assertThrows(IllegalStateException::class.java) { reasoner.getInferredTriples(graph) }
                assertTrue(error.message!!.contains("timed out"), error.message)
                assertFalse(error.message!!.contains("too many rule preparations"), error.message)
            }
            assertEquals(cap, workers.size, "each timed-out call abandoned one preparation")
            assertTrue(workers.all { it.isAlive }, "abandoned preparations go on in the background")
            assertEquals(0, permits.availablePermits(), "abandoned preparations keep their permits while they run")
            repeat(5) {
                val error = assertThrows(IllegalStateException::class.java) { reasoner.getInferredTriples(graph) }
                assertTrue(error.message!!.contains("too many rule preparations"), error.message)
                assertEquals(cap, workers.size, "abandoned preparations must not pile up")
            }
            assertEquals(cap, started.get(), "rejected calls must not start more preparations")
        } finally {
            release.countDown()
        }
        workers.forEach { it.join() }
        assertEquals(cap, permits.availablePermits(), "every abandoned preparation returns its permit when it finishes")
        assertFalse(JenaReasoner(ReasonerConfig.rdfs(), System::nanoTime, { it.prepare() }, permits).getInferredTriples(graph).isEmpty(), "permits are released")
    }

    /**
     * What happens after a successful preparation (validate(), the first hasNext() of a lazy closure) cannot be
     * interrupted either: it runs on the same bounded worker, and the caller is released at the deadline. The clock is
     * injected and the worker is held by a latch, so nothing here depends on elapsed time.
     */
    @Test
    @org.junit.jupiter.api.Timeout(300)
    fun `an uninterruptible use of the prepared model is abandoned at the deadline too`() {
        val calls = listOf<(JenaReasoner, RdfGraph) -> Any?>(
            { r, g -> r.isConsistent(g) },
            { r, g -> r.validateOntology(g) },
            { r, g -> r.reason(g) },
            { r, g -> r.getInferredTriples(g) },
            { r, g -> r.classify(g) },
        )
        for (call in calls) {
            val release = CountDownLatch(1)
            val started = CountDownLatch(1)
            val now = AtomicLong()
            val timeout = Duration.ofHours(1)
            val stuckUse: (org.apache.jena.rdf.model.InfModel) -> Unit = {
                started.countDown()
                now.addAndGet(timeout.toNanos())
                // The bound only turns a regression (the caller itself running here) into a failure instead of a hang.
                val giveUp = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
                while (System.nanoTime() < giveUp) {
                    try {
                        if (release.await(1, TimeUnit.SECONDS)) break
                    } catch (_: InterruptedException) {
                        // keep going, like Jena's uninterruptible evaluation
                    }
                }
            }
            val permits = Semaphore(1)
            val workers = java.util.concurrent.CopyOnWriteArrayList<Thread>()
            val threads = java.util.concurrent.ThreadFactory { task -> Thread(task, "kastor-jena-prepare").also { workers.add(it) } }
            val reasoner = JenaReasoner(ReasonerConfig.rdfs().copy(timeout = timeout), now::get, { it.prepare() }, permits, threads, stuckUse)
            try {
                val error = assertThrows(IllegalStateException::class.java) { call(reasoner, chain(3, 3)) }
                assertTrue(error.message!!.contains("timed out"), error.message)
                assertTrue(started.await(60, TimeUnit.SECONDS))
                assertEquals(1, workers.size)
                assertTrue(workers.single().isAlive, "the abandoned work goes on in the background")
                assertEquals(0, permits.availablePermits(), "and keeps its permit while it runs")
            } finally {
                release.countDown()
            }
            workers.forEach { it.join() }
            assertEquals(1, permits.availablePermits(), "the permit is returned when the abandoned work finishes")
        }
    }

    @Test
    fun `a worker thread that cannot be started returns its permit and leaves the reasoner usable`() {
        val permits = Semaphore(2)
        val graph = chain(3, 3)
        val failing = java.util.concurrent.ThreadFactory { throw OutOfMemoryError("unable to create native thread") }
        val reasoner = JenaReasoner(ReasonerConfig.rdfs(), System::nanoTime, { it.prepare() }, permits, failing)
        repeat(5) {
            assertThrows(OutOfMemoryError::class.java) { reasoner.getInferredTriples(graph) }
            assertEquals(2, permits.availablePermits(), "the permit of a worker that never ran must be returned")
        }
        val unstartable = java.util.concurrent.ThreadFactory { task -> object : Thread(task) { override fun start() { throw IllegalThreadStateException("no start") } } }
        assertThrows(IllegalThreadStateException::class.java) {
            JenaReasoner(ReasonerConfig.rdfs(), System::nanoTime, { it.prepare() }, permits, unstartable).getInferredTriples(graph)
        }
        assertEquals(2, permits.availablePermits())
        assertFalse(JenaReasoner(ReasonerConfig.rdfs(), System::nanoTime, { it.prepare() }, permits).getInferredTriples(graph).isEmpty())
    }

    @Test
    fun `an abandoned preparation releases its permit only after closing its models`() {
        val now = AtomicLong()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val model = java.util.concurrent.atomic.AtomicReference<org.apache.jena.rdf.model.InfModel>()
        val blockingPrepare: (org.apache.jena.rdf.model.InfModel) -> Unit = {
            model.set(it)
            started.countDown()
            release.await(10, TimeUnit.SECONDS)
            it.prepare()
        }
        // Records, at the moment the permit is returned, whether the abandoned worker has already closed its models.
        val openAtRelease = java.util.concurrent.CompletableFuture<Boolean>()
        val acquired = java.util.concurrent.atomic.AtomicBoolean()
        val permits = object : Semaphore(1) {
            override fun tryAcquire(timeout: Long, unit: TimeUnit): Boolean =
                super.tryAcquire(timeout, unit).also { if (it) acquired.set(true) }

            override fun release() {
                model.get()?.let { openAtRelease.complete(!it.isClosed) }
                super.release()
            }
        }
        // The injected clock passes the deadline once the preparation holds its permit, so the caller abandons it
        // deterministically instead of waiting.
        val clock = { if (acquired.get()) now.get() + Duration.ofHours(2).toNanos() else now.get() }
        val reasoner = JenaReasoner(ReasonerConfig.rdfs().copy(timeout = Duration.ofHours(1)), clock, blockingPrepare, permits)
        assertTimeoutPreemptively(Duration.ofSeconds(10)) {
            assertThrows(IllegalStateException::class.java) { reasoner.getInferredTriples(chain(3, 3)) }
        }
        release.countDown()
        assertFalse(openAtRelease.get(10, TimeUnit.SECONDS), "permit released before the models were closed")
    }

    @Test
    fun `materialization threshold fails right after preparation when forward deductions exceed it`() {
        val prepared = AtomicInteger()
        // A forward (`->`) transitive rule: preparation itself builds the whole closure (~20,000 triples for 200 links).
        // (Jena's RDFS reasoner derives subclass transitivity by backward chaining, so its forward deductions stay small.)
        val transitive = ReasonerConfig(
            reasonerType = ReasonerType.CUSTOM,
            customRules = listOf(com.geoknoesis.kastor.rdf.reasoning.CustomRule("trans", "(?a <${ex}next> ?b), (?b <${ex}next> ?c)", "(?a <${ex}next> ?c)")),
            materializationThreshold = 50,
        )
        val reasoner = JenaReasoner(transitive, System::nanoTime, { prepared.incrementAndGet(); it.prepare() }, Semaphore(4))
        val links = turtle(buildString {
            appendLine("@prefix ex: <$ex> .")
            for (i in 0 until 200) appendLine("ex:n$i ex:next ex:n${i + 1} .")
        })
        val error = assertThrows(IllegalArgumentException::class.java) { reasoner.reason(links) }
        assertTrue(error.message!!.contains("materializationThreshold"), error.message)
        // The early check reports the forward-closure lower bound, i.e. it fails before the closure is read.
        assertTrue(error.message!!.contains("forward closure"), "fails before reading the closure: ${error.message}")
        assertEquals(1, prepared.get())
    }

    @Test
    fun `consistency checks are not bounded by the materialization threshold`() {
        // The forward transitive rule makes preparation build ~20,000 deductions, far above the threshold.
        val transitive = ReasonerConfig(
            reasonerType = ReasonerType.CUSTOM,
            customRules = listOf(com.geoknoesis.kastor.rdf.reasoning.CustomRule("trans", "(?a <${ex}next> ?b), (?b <${ex}next> ?c)", "(?a <${ex}next> ?c)")),
            materializationThreshold = 50,
        )
        val links = turtle(buildString {
            appendLine("@prefix ex: <$ex> .")
            for (i in 0 until 200) appendLine("ex:n$i ex:next ex:n${i + 1} .")
        })
        val reasoner = JenaReasoner(transitive)
        assertTrue(reasoner.isConsistent(links))
        assertTrue(reasoner.validateOntology(links).isValid)
        // Calls that report inferred triples still enforce it.
        assertThrows(IllegalArgumentException::class.java) { reasoner.getInferredTriples(links) }
    }

    /**
     * An interrupted caller returns at once; the worker it abandons must stop at its next budget check instead of
     * reading the closure until the (one hour) deadline while holding its permit. The worker is held in the
     * `afterPrepare` seam until the caller is gone; the budget checks it makes after that are counted.
     */
    @Test
    @org.junit.jupiter.api.Timeout(300)
    fun `an interrupted call stops its abandoned worker at the next budget check`() {
        val calls = listOf<(JenaReasoner, RdfGraph) -> Any?>(
            { r, g -> r.reason(g) },
            { r, g -> r.getInferredTriples(g) },
            { r, g -> r.classify(g) },
        )
        for (call in calls) {
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val workers = java.util.concurrent.CopyOnWriteArrayList<Thread>()
            val released = java.util.concurrent.atomic.AtomicBoolean()
            val workerClockReads = AtomicInteger()
            val clock = {
                if (released.get() && Thread.currentThread() in workers) workerClockReads.incrementAndGet()
                System.nanoTime()
            }
            val hold: (org.apache.jena.rdf.model.InfModel) -> Unit = {
                entered.countDown()
                var interrupted = false
                while (true) {
                    try {
                        release.await()
                        break
                    } catch (_: InterruptedException) {
                        interrupted = true
                    }
                }
                if (interrupted) Thread.currentThread().interrupt()
            }
            val permits = Semaphore(1)
            val threads = java.util.concurrent.ThreadFactory { task -> Thread(task, "kastor-jena-prepare").also { workers.add(it) } }
            val reasoner = JenaReasoner(ReasonerConfig.rdfs().copy(timeout = Duration.ofHours(1)), clock, { it.prepare() }, permits, threads, hold)
            val graph = chain(20, 50) // over a thousand inferred triples, each read with a budget check
            var failure: Throwable? = null
            val caller = Thread { failure = runCatching { call(reasoner, graph) }.exceptionOrNull() }
            caller.isDaemon = true
            caller.start()
            try {
                assertTrue(entered.await(60, TimeUnit.SECONDS), "the worker is running")
                caller.interrupt()
                caller.join(TimeUnit.SECONDS.toMillis(60))
                assertFalse(caller.isAlive, "the interrupted caller returns")
                assertTrue(failure is IllegalStateException && failure!!.message!!.contains("timed out"), failure.toString())
            } finally {
                released.set(true)
                release.countDown()
            }
            assertTrue(permits.tryAcquire(60, TimeUnit.SECONDS), "the abandoned worker returns its permit")
            permits.release()
            workers.forEach { it.join(TimeUnit.SECONDS.toMillis(60)) }
            assertTrue(workerClockReads.get() <= 1, "the abandoned worker stopped at once, but read the clock ${workerClockReads.get()} times")
        }
    }
}
