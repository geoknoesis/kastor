// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.hermit

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.reasoning.*
import org.semanticweb.HermiT.ReasonerFactory
import org.semanticweb.owlapi.model.*
import org.semanticweb.owlapi.reasoner.OWLReasoner
import org.semanticweb.owlapi.util.*
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * HermiT (OWL 2 DL) reasoning with explicit engine disposal and bounded serialization/materialization.
 *
 * **Timeout:** [ReasonerConfig.timeout] is a wall-clock budget for the whole call, enforced at every stage:
 * - the input graph is serialized on the caller's thread (so that an enclosing transaction's view is used); the
 *   budget is checked before it starts, every [SERIALIZATION_CHECK_INTERVAL] triples while the serializer reads the
 *   graph, and again when it ends, so a slow graph cannot spend more than the budget unnoticed (writing the document
 *   out of the triples already read is not interruptible);
 * - OWL API loading **and engine creation** (HermiT's preprocessing, which ignores interrupts) run on a daemon
 *   loader thread that the caller waits for only until the deadline; a load that misses it is abandoned, finishes in
 *   the background, disposes the engine it created and is discarded;
 * - at most [MAX_IN_FLIGHT_LOADS] loads may run at once, abandoned ones included, so timed-out callers cannot make
 *   background work pile up: a call that cannot start a load before its deadline fails with a clear "too many HermiT
 *   loads in progress" error;
 * - a watchdog runs from the start of the call; once the deadline passes it calls [OWLReasoner.interrupt]
 *   **repeatedly** on the engine (as soon as one exists) until the reasoner call returns, because HermiT clears a
 *   pending interrupt whenever it starts a new internal task. All calls share **one** daemon scheduler thread
 *   (`kastor-hermit-watchdog`); a call's watchdog is cancelled and leaves the scheduler's queue when the call ends;
 * - every call into the reasoner, including the many per-entity calls made inside OWL API inferred-axiom
 *   generators, first checks the remaining budget, and materialization checks it per axiom.
 *
 * HermiT's own per-task timeout is fixed when the engine is created, so it is set to the budget remaining at
 * that point; the checks above bound every later task. A timed-out call fails with [IllegalStateException].
 *
 * **Imports are never resolved.** The graph is loaded as one in-memory document ([HermitOntologyLoading]): an
 * `owl:imports` in it is neither fetched (HTTP, `file:`) nor merged, and an unresolvable import does not fail the call.
 *
 * **Only a timeout is reported as a timeout.** A failure that is not one (the materialization threshold, an error of
 * the engine or of an inferred-axiom generator) keeps its own exception also when the deadline has passed in the
 * meantime; the timeout is then attached to it as a suppressed exception.
 *
 * **Inferred triples** are computed at the axiom level: each OWL API inferred-axiom generator runs in
 * turn, axioms already asserted in the input ontology are discarded, and the remaining axioms over named
 * entities are mapped to their RDF triples. This avoids reporting relabelled blank nodes, ontology
 * headers or declaration triples as "inferred". [ReasonerConfig.materializationThreshold] is enforced
 * for every added triple.
 */
public class HermitRdfReasoner internal constructor(
    private val config: ReasonerConfig,
    /** Creates the engine; replaceable in tests. */
    private val engineFactory: (OWLOntology, org.semanticweb.HermiT.Configuration) -> OWLReasoner,
    /** Limits background loads in flight, abandoned ones included; replaceable in tests. */
    private val loadPermits: java.util.concurrent.Semaphore,
    /** Creates the loader threads; replaceable in tests. */
    private val threads: java.util.concurrent.ThreadFactory = java.util.concurrent.ThreadFactory { task -> Thread(task, "kastor-hermit-loader") },
    /** Monotonic clock in nanoseconds that the budget is measured with; replaceable in tests. */
    private val clock: () -> Long = System::nanoTime,
    /**
     * Schedules a call's watchdog: runs the task after the first delay and then again after every repeat delay (both
     * in milliseconds) until the returned future is cancelled. The default is the scheduler shared by every call;
     * replaceable in tests, which can then run the task themselves.
     */
    private val scheduleWatchdog: (Long, Long, Runnable) -> java.util.concurrent.Future<*> = Watchdog::schedule,
) : RdfReasoner {

    internal constructor(
        config: ReasonerConfig,
        engineFactory: (OWLOntology, org.semanticweb.HermiT.Configuration) -> OWLReasoner,
    ) : this(config, engineFactory, Loads.PERMITS)

    public constructor(config: ReasonerConfig) : this(config, { ontology, options -> ReasonerFactory().createReasoner(ontology, options) }, Loads.PERMITS)

    /** Shared limit on background loads (OWL API loading plus engine creation). */
    private object Loads {
        val PERMITS = java.util.concurrent.Semaphore(MAX_IN_FLIGHT_LOADS)
        const val RUNNING = 0
        const val FINISHED = 1
        const val ABANDONED = 2
    }

    /**
     * The one scheduler of every call's watchdog: a single daemon thread, started with the first HermiT call. A
     * watchdog only sets a flag and calls [OWLReasoner.interrupt], so one thread serves any number of calls; cancelled
     * watchdogs leave the queue at once, so it holds at most one entry per call in progress.
     */
    internal object Watchdog {
        private val scheduler = java.util.concurrent.ScheduledThreadPoolExecutor(1) { task ->
            Thread(task, "kastor-hermit-watchdog").apply { isDaemon = true }
        }.apply { removeOnCancelPolicy = true }

        fun schedule(delayMillis: Long, repeatMillis: Long, task: Runnable): java.util.concurrent.Future<*> =
            scheduler.scheduleWithFixedDelay(task, delayMillis, repeatMillis, TimeUnit.MILLISECONDS)
    }

    /** Thrown when a load is abandoned at the deadline; the loader thread then owns the manager and the engine. */
    private class LoadAbandoned(cause: Throwable) : IllegalStateException(TIMEOUT_MESSAGE, cause)

    init {
        require(!config.enableIncrementalReasoning && !config.cacheResults && !config.streamingMode) { "HermiT does not support incremental, cached, or streaming reasoning" }
        require(config.materializationThreshold > 0 && config.maxMemoryUsage > 0 && !config.timeout.isNegative && !config.timeout.isZero)
        require(config.customRules.isEmpty()) { "HermiT custom rules are unsupported" }
    }
    public override fun reason(graph: RdfGraph): ReasoningResult = compute(graph, true, config.includeAxioms)
    public override fun isConsistent(graph: RdfGraph): Boolean = compute(graph, false, false).consistencyCheck.isConsistent
    public override fun getInferredTriples(graph: RdfGraph): List<RdfTriple> = compute(graph, true, false).inferredTriples
    public override fun classify(graph: RdfGraph): ClassificationResult = compute(graph, false, true).classification
        ?: throw IllegalStateException("Cannot classify an inconsistent ontology")

    private fun compute(graph: RdfGraph, materialize: Boolean, classify: Boolean): ReasoningResult {
        val start = clock()
        val deadline = start + config.timeout.budgetNanos()
        val timedOut = AtomicBoolean(false)
        fun checkBudget() {
            // What this check sees decides alone: a watchdog that fires while it runs is noticed by the next one.
            val expired = timedOut.get() || clock() - deadline >= 0
            if (expired) timedOut.set(true)
            check(!expired && !Thread.currentThread().isInterrupted) { TIMEOUT_MESSAGE }
        }
        fun remainingMillis() = TimeUnit.NANOSECONDS.toMillis(deadline - clock()).coerceAtLeast(1)
        // Conservative admission estimate; an in-process engine cannot offer a hard per-request JVM heap quota.
        require(graph.size().toLong() <= config.maxMemoryUsage / 512) { "Input exceeds HermiT memory admission budget" }
        val manager = HermitOntologyLoading.isolatedManager()
        var reasoner: OWLReasoner? = null
        var ownsResources = true
        val engineRef = java.util.concurrent.atomic.AtomicReference<OWLReasoner?>()
        val ended = AtomicBoolean(false)
        var watchdog: java.util.concurrent.Future<*>? = null
        try {
            // Started before the engine exists: once the deadline passes, keep interrupting whichever engine is live,
            // because HermiT resets a pending interrupt when a new task starts.
            watchdog = scheduleWatchdog(remainingMillis(), INTERRUPT_REPEAT_MILLIS, Runnable {
                if (ended.get()) return@Runnable
                timedOut.set(true)
                // The load may end and dispose the engine between the check above and this call; interrupting a
                // disposed engine is pointless, so a failure of it must not escape into the scheduler.
                try { engineRef.get()?.interrupt() } catch (_: RuntimeException) { }
            })
            val (ontology, engine) = try {
                loadWithinDeadline(graph, manager, deadline, timedOut, engineRef, ::checkBudget)
            } catch (abandoned: LoadAbandoned) {
                ownsResources = false // the loader thread disposes the engine and releases the manager
                throw IllegalStateException(TIMEOUT_MESSAGE, abandoned.cause)
            }
            reasoner = engine
            checkBudget()
            val budgeted = budgeted(engine, ::checkBudget)

            return try {
                val consistent = budgeted.isConsistent
                checkBudget()
                val classification = if (consistent && classify) classification(budgeted, ontology, ::checkBudget) else null
                val inferred = if (consistent && materialize) materialize(budgeted, ontology, manager.owlDataFactory, graph, ::checkBudget) else emptyList()
                checkBudget()
                val elapsed = Duration.ofNanos(clock() - start)
                ReasoningResult(graph, inferred, classification,
                    ConsistencyResult(consistent, if (consistent) emptyList() else listOf(Inconsistency(
                        InconsistencyType.CLASS_CONFLICT, "HermiT reports an inconsistent ontology", emptyList(), Severity.ERROR)), emptyList()),
                    elapsed, ReasoningStatistics(graph.size(), inferred.size, ontology.classesInSignature.size,
                        ontology.objectPropertiesInSignature.size + ontology.dataPropertiesInSignature.size,
                        mapOf("hermit" to inferred.size), Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }, elapsed))
            } catch (e: RuntimeException) {
                throw reported(e, timedOut.get())
            }
        } finally {
            ended.set(true)
            try {
                watchdog?.cancel(false)
            } finally {
                if (ownsResources) {
                    engineRef.set(null) // the watchdog no longer sees an engine that is about to be disposed
                    try { reasoner?.dispose() } finally { manager.ontologies.toList().forEach { manager.removeOntology(it) } }
                }
            }
        }
    }

    /**
     * What a failure [e] of the reasoning stage is reported as. Only a timeout is a timeout: our own budget check, or
     * HermiT's signal that a task was interrupted or ran out of time (anywhere in the cause chain, since OWL API
     * generators wrap exceptions). Any other failure is reported as itself, also when the deadline has passed
     * ([deadlinePassed]): the timeout is then only attached as a suppressed exception.
     */
    private fun reported(e: RuntimeException, deadlinePassed: Boolean): RuntimeException {
        if (e is IllegalStateException && e.message == TIMEOUT_MESSAGE) return e
        if (isTimeout(e)) return IllegalStateException(TIMEOUT_MESSAGE, e)
        if (deadlinePassed) e.addSuppressed(IllegalStateException(TIMEOUT_MESSAGE))
        return e
    }

    private fun isTimeout(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(MAX_CAUSE_DEPTH).any {
        it is org.semanticweb.owlapi.reasoner.ReasonerInterruptedException ||
            it is org.semanticweb.owlapi.reasoner.TimeOutException ||
            (it is IllegalStateException && it.message == TIMEOUT_MESSAGE)
    }

    /** [graph] as the serializer reads it: handing out its triples checks the budget every few triples. */
    private class BudgetedGraph(private val graph: RdfGraph, private val checkBudget: () -> Unit) : RdfGraph by graph {
        override fun getTriples(): List<RdfTriple> {
            checkBudget()
            return BudgetedTriples(graph.getTriples(), checkBudget)
        }
        override fun getTriplesSequence(): Sequence<RdfTriple> = sequence {
            var handedOut = 0
            for (t in graph.getTriplesSequence()) {
                if (handedOut++ % SERIALIZATION_CHECK_INTERVAL == 0) checkBudget()
                yield(t)
            }
        }
        override fun find(subject: RdfResource?, predicate: Iri?, obj: RdfTerm?): List<RdfTriple> {
            checkBudget()
            return BudgetedTriples(graph.find(subject, predicate, obj), checkBudget)
        }
    }

    private class BudgetedTriples(private val source: List<RdfTriple>, private val checkBudget: () -> Unit) : AbstractList<RdfTriple>() {
        override val size: Int get() = source.size

        override fun get(index: Int): RdfTriple {
            if (index % SERIALIZATION_CHECK_INTERVAL == 0) checkBudget()
            return source[index]
        }

        override fun iterator(): Iterator<RdfTriple> = object : Iterator<RdfTriple> {
            private val triples = source.iterator()
            private var handedOut = 0
            override fun hasNext(): Boolean = triples.hasNext()
            override fun next(): RdfTriple {
                if (handedOut++ % SERIALIZATION_CHECK_INTERVAL == 0) checkBudget()
                return triples.next()
            }
        }
    }

    private fun materialize(
        engine: OWLReasoner,
        ontology: OWLOntology,
        factory: OWLDataFactory,
        graph: RdfGraph,
        checkBudget: () -> Unit,
    ): List<RdfTriple> {
        val asserted = graph.getTriples().toHashSet()
        val result = LinkedHashSet<RdfTriple>()
        for (generator in generators()) {
            checkBudget()
            val axioms = generator.createAxioms(factory, engine)
            checkBudget()
            for (axiom in axioms) {
                checkBudget()
                if (ontology.containsAxiom(
                        axiom,
                        org.semanticweb.owlapi.model.parameters.Imports.INCLUDED,
                        org.semanticweb.owlapi.model.parameters.AxiomAnnotations.IGNORE_AXIOM_ANNOTATIONS,
                    )
                ) continue
                for (triple in triplesOf(axiom)) {
                    checkBudget()
                    if (triple in asserted || !result.add(triple)) continue
                    require(result.size.toLong() <= config.materializationThreshold) { "Inferred triples exceed materializationThreshold" }
                }
            }
        }
        return result.toList()
    }

    /**
     * Serializes [graph] (on the caller's thread, so an enclosing transaction's view is used; the budget is checked
     * before, while the serializer reads the graph, and after), then loads it with the
     * OWL API **and creates the engine** on a daemon loader thread, waiting at most until [deadline]. Neither step is
     * interruptible. A load that misses the deadline is abandoned ([LoadAbandoned]): it keeps its permit until it
     * finishes, then disposes the engine it created and releases the manager's ontologies itself.
     *
     * The created engine is published to [engineRef] as soon as it exists, so the watchdog can interrupt it.
     * If the loader thread cannot be started, its permit is returned at once and the failure propagates.
     */
    private fun loadWithinDeadline(
        graph: RdfGraph,
        manager: OWLOntologyManager,
        deadline: Long,
        timedOut: AtomicBoolean,
        engineRef: java.util.concurrent.atomic.AtomicReference<OWLReasoner?>,
        checkBudget: () -> Unit,
    ): Pair<OWLOntology, OWLReasoner> {
        // Serialization is part of the budget: nothing is read once the deadline has passed (admission may have used
        // it up), reading the graph stops at the deadline, and an overrun is a timeout, not a later failure.
        checkBudget()
        val turtle = try {
            BudgetedGraph(graph, checkBudget).serialize(RdfFormat.TURTLE)
        } catch (e: Exception) {
            // The serializer wraps what the graph throws.
            if (isTimeout(e) && !(e is IllegalStateException && e.message == TIMEOUT_MESSAGE)) throw IllegalStateException(TIMEOUT_MESSAGE, e)
            throw e
        }
        checkBudget()
        require(turtle.length.toLong() * 2 <= config.maxMemoryUsage / 2) { "Serialized ontology exceeds memory budget" }
        fun remainingNanos() = deadline - clock()
        if (remainingNanos() <= 0) {
            timedOut.set(true)
            throw IllegalStateException(TIMEOUT_MESSAGE)
        }
        val acquired = try {
            loadPermits.tryAcquire(remainingNanos().coerceAtLeast(0), TimeUnit.NANOSECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IllegalStateException(TIMEOUT_MESSAGE, e)
        }
        if (!acquired) {
            timedOut.set(true)
            throw IllegalStateException(
                "$TIMEOUT_MESSAGE: too many HermiT loads in progress (at most $MAX_IN_FLIGHT_LOADS, including abandoned ones " +
                    "that are still finishing); retry later or raise ReasonerConfig.timeout",
            )
        }
        val state = java.util.concurrent.atomic.AtomicInteger(Loads.RUNNING)
        val load = java.util.concurrent.CompletableFuture<Pair<OWLOntology, OWLReasoner>>()
        val body = Runnable {
            var engine: OWLReasoner? = null
            try {
                val ontology = manager.loadOntologyFromOntologyDocument(HermitOntologyLoading.inputDocument(turtle))
                val options = org.semanticweb.HermiT.Configuration().apply {
                    individualTaskTimeout = TimeUnit.NANOSECONDS.toMillis(remainingNanos()).coerceAtLeast(1)
                }
                engine = engineFactory(ontology, options)
                engineRef.set(engine)
                load.complete(ontology to engine)
            } catch (t: Throwable) {
                load.completeExceptionally(t)
            } finally {
                try {
                    if (!state.compareAndSet(Loads.RUNNING, Loads.FINISHED)) {
                        // Abandoned by a timed-out caller: this thread owns the engine and the manager now.
                        try { engine?.dispose() } finally { manager.ontologies.toList().forEach { manager.removeOntology(it) } }
                    }
                } finally {
                    loadPermits.release()
                }
            }
        }
        try {
            val loader = threads.newThread(body)
            loader.isDaemon = true
            loader.start()
        } catch (t: Throwable) {
            // The loader never ran, so it will never return the permit; compute() still owns the manager.
            loadPermits.release()
            throw t
        }
        return try {
            // Waits in slices so that the deadline follows the (injectable) clock.
            var loaded: Pair<OWLOntology, OWLReasoner>? = null
            while (loaded == null) {
                val remaining = remainingNanos()
                if (remaining <= 0) throw java.util.concurrent.TimeoutException()
                try {
                    loaded = load.get(minOf(remaining, WAIT_SLICE_NANOS), TimeUnit.NANOSECONDS)
                } catch (_: java.util.concurrent.TimeoutException) {
                    // re-check the budget
                }
            }
            loaded
        } catch (e: java.util.concurrent.TimeoutException) {
            timedOut.set(true)
            abandonOrFail(state, load, e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            abandonOrFail(state, load, e)
        } catch (e: java.util.concurrent.ExecutionException) {
            val cause = e.cause ?: e
            if (cause is OWLOntologyCreationException) {
                throw ReasoningException("Failed to load ontology for HermiT reasoning: ${cause.message}", RdfErrorCode.INFERENCE_ERROR, cause)
            }
            throw cause
        }
    }

    /**
     * Hands the load to the still-running loader thread ([LoadAbandoned]). If the loader finished in the meantime it
     * did not see the abandonment, so the caller keeps ownership: the engine it created is disposed here (compute()
     * never received it), the manager is released by compute()'s `finally`, and the call reports the timeout.
     */
    private fun abandonOrFail(
        state: java.util.concurrent.atomic.AtomicInteger,
        load: java.util.concurrent.CompletableFuture<Pair<OWLOntology, OWLReasoner>>,
        cause: Exception,
    ): Nothing {
        if (state.compareAndSet(Loads.RUNNING, Loads.ABANDONED)) throw LoadAbandoned(cause)
        // Finished concurrently: dispose here, since compute() never received the engine.
        runCatching { load.join() }.getOrNull()?.second?.dispose()
        throw IllegalStateException(TIMEOUT_MESSAGE, cause)
    }

    /** [engine] behind a proxy that checks the budget before every call (except `interrupt`/`dispose`). */
    private fun budgeted(engine: OWLReasoner, checkBudget: () -> Unit): OWLReasoner =
        java.lang.reflect.Proxy.newProxyInstance(OWLReasoner::class.java.classLoader, arrayOf(OWLReasoner::class.java)) { _, method, args ->
            if (method.declaringClass == OWLReasoner::class.java && method.name != "interrupt" && method.name != "dispose") checkBudget()
            try {
                method.invoke(engine, *(args ?: emptyArray()))
            } catch (e: java.lang.reflect.InvocationTargetException) {
                throw e.targetException
            }
        } as OWLReasoner

    private fun generators(): List<InferredAxiomGenerator<out OWLAxiom>> = listOf(
        InferredClassAssertionAxiomGenerator(),
        InferredSubClassAxiomGenerator(),
        InferredEquivalentClassAxiomGenerator(),
        InferredSubObjectPropertyAxiomGenerator(),
        InferredEquivalentObjectPropertyAxiomGenerator(),
        InferredInverseObjectPropertiesAxiomGenerator(),
        InferredObjectPropertyCharacteristicAxiomGenerator(),
        InferredSubDataPropertyAxiomGenerator(),
        InferredEquivalentDataPropertiesAxiomGenerator(),
        InferredDataPropertyCharacteristicAxiomGenerator(),
        InferredPropertyAssertionGenerator(),
    )

    /** RDF triples for an inferred axiom over named entities; axioms involving anonymous expressions are skipped. */
    private fun triplesOf(axiom: OWLAxiom): Sequence<RdfTriple> {
        fun iri(entity: OWLNamedObject) = Iri(entity.iri.toString())
        fun namedClass(ce: OWLClassExpression): OWLClass? = if (ce.isOWLClass) ce.asOWLClass() else null
        fun namedObjectProperty(pe: OWLPropertyExpression): OWLObjectProperty? =
            if (pe is OWLObjectProperty && !pe.isOWLTopObjectProperty) pe else null
        fun namedDataProperty(pe: OWLPropertyExpression): OWLDataProperty? =
            if (pe is OWLDataProperty && !pe.isOWLTopDataProperty) pe else null
        fun individual(i: OWLIndividual): Iri? = if (i.isNamed) Iri(i.asOWLNamedIndividual().iri.toString()) else null
        fun typed(subject: OWLNamedObject, type: String) = sequenceOf(RdfTriple(iri(subject), RDF_TYPE, Iri(type)))

        return when (axiom) {
            is OWLClassAssertionAxiom -> {
                val cls = namedClass(axiom.classExpression)?.takeUnless { it.isOWLThing } ?: return emptySequence()
                val ind = individual(axiom.individual) ?: return emptySequence()
                sequenceOf(RdfTriple(ind, RDF_TYPE, iri(cls)))
            }
            is OWLSubClassOfAxiom -> {
                val sub = namedClass(axiom.subClass)?.takeUnless { it.isOWLNothing } ?: return emptySequence()
                val sup = namedClass(axiom.superClass)?.takeUnless { it.isOWLThing } ?: return emptySequence()
                if (sub == sup) emptySequence() else sequenceOf(RdfTriple(iri(sub), SUB_CLASS_OF, iri(sup)))
            }
            is OWLEquivalentClassesAxiom -> pairs(axiom.namedClasses().toList().filterNot { it.isOWLThing || it.isOWLNothing }) { a, b ->
                RdfTriple(iri(a), EQUIVALENT_CLASS, iri(b))
            }
            is OWLSubObjectPropertyOfAxiom -> {
                val sub = namedObjectProperty(axiom.subProperty) ?: return emptySequence()
                val sup = namedObjectProperty(axiom.superProperty) ?: return emptySequence()
                if (sub == sup) emptySequence() else sequenceOf(RdfTriple(iri(sub), SUB_PROPERTY_OF, iri(sup)))
            }
            is OWLSubDataPropertyOfAxiom -> {
                val sub = namedDataProperty(axiom.subProperty) ?: return emptySequence()
                val sup = namedDataProperty(axiom.superProperty) ?: return emptySequence()
                if (sub == sup) emptySequence() else sequenceOf(RdfTriple(iri(sub), SUB_PROPERTY_OF, iri(sup)))
            }
            is OWLEquivalentObjectPropertiesAxiom -> pairs(axiom.properties().toList().mapNotNull(::namedObjectProperty)) { a, b ->
                RdfTriple(iri(a), EQUIVALENT_PROPERTY, iri(b))
            }
            is OWLEquivalentDataPropertiesAxiom -> pairs(axiom.properties().toList().mapNotNull(::namedDataProperty)) { a, b ->
                RdfTriple(iri(a), EQUIVALENT_PROPERTY, iri(b))
            }
            is OWLInverseObjectPropertiesAxiom -> {
                val first = namedObjectProperty(axiom.firstProperty) ?: return emptySequence()
                val second = namedObjectProperty(axiom.secondProperty) ?: return emptySequence()
                sequenceOf(RdfTriple(iri(first), INVERSE_OF, iri(second)))
            }
            is OWLFunctionalObjectPropertyAxiom -> namedObjectProperty(axiom.property)?.let { typed(it, OWL + "FunctionalProperty") } ?: emptySequence()
            is OWLInverseFunctionalObjectPropertyAxiom -> namedObjectProperty(axiom.property)?.let { typed(it, OWL + "InverseFunctionalProperty") } ?: emptySequence()
            is OWLSymmetricObjectPropertyAxiom -> namedObjectProperty(axiom.property)?.let { typed(it, OWL + "SymmetricProperty") } ?: emptySequence()
            is OWLAsymmetricObjectPropertyAxiom -> namedObjectProperty(axiom.property)?.let { typed(it, OWL + "AsymmetricProperty") } ?: emptySequence()
            is OWLTransitiveObjectPropertyAxiom -> namedObjectProperty(axiom.property)?.let { typed(it, OWL + "TransitiveProperty") } ?: emptySequence()
            is OWLReflexiveObjectPropertyAxiom -> namedObjectProperty(axiom.property)?.let { typed(it, OWL + "ReflexiveProperty") } ?: emptySequence()
            is OWLIrreflexiveObjectPropertyAxiom -> namedObjectProperty(axiom.property)?.let { typed(it, OWL + "IrreflexiveProperty") } ?: emptySequence()
            is OWLFunctionalDataPropertyAxiom -> namedDataProperty(axiom.property)?.let { typed(it, OWL + "FunctionalProperty") } ?: emptySequence()
            is OWLObjectPropertyAssertionAxiom -> {
                val s = individual(axiom.subject) ?: return emptySequence()
                val p = namedObjectProperty(axiom.property) ?: return emptySequence()
                val o = individual(axiom.`object`) ?: return emptySequence()
                sequenceOf(RdfTriple(s, iri(p), o))
            }
            is OWLDataPropertyAssertionAxiom -> {
                val s = individual(axiom.subject) ?: return emptySequence()
                val p = namedDataProperty(axiom.property) ?: return emptySequence()
                val literal = axiom.`object`
                val term: Literal = try {
                    if (literal.hasLang()) LangString(literal.literal, literal.lang)
                    else TypedLiteral(literal.literal, Iri(literal.datatype.iri.toString()))
                } catch (e: IllegalArgumentException) {
                    // Foreign input (e.g. xml:lang="en_US") must not make the whole result unreadable.
                    LOG.warn("Skipping inferred data property value {} of {}: not a valid RDF literal ({})", literal, s, e.message)
                    return emptySequence()
                }
                sequenceOf(RdfTriple(s, iri(p), term))
            }
            else -> emptySequence()
        }
    }

    /** Streams ordered distinct pairs lazily so callers check budget and materializationThreshold incrementally. */
    private fun <T> pairs(items: List<T>, make: (T, T) -> RdfTriple): Sequence<RdfTriple> = sequence {
        for (a in items) {
            for (b in items) {
                if (b != a) yield(make(a, b))
            }
        }
    }

    private fun classification(engine: OWLReasoner, ontology: OWLOntology, checkBudget: () -> Unit): ClassificationResult {
        val classes = ontology.classesInSignature.associate { cls ->
            checkBudget()
            Iri(cls.iri.toString()) to engine.getSuperClasses(cls, false).flattened.filterNot { it.isOWLThing }.map { Iri(it.iri.toString()) }
        }
        val instances = ontology.individualsInSignature.associate { individual ->
            checkBudget()
            Iri(individual.iri.toString()) to engine.getTypes(individual, false).flattened.filterNot { it.isOWLThing }.map { Iri(it.iri.toString()) }
        }
        val properties = ontology.objectPropertiesInSignature.associate { property ->
            checkBudget()
            Iri(property.iri.toString()) to engine.getSuperObjectProperties(property, false).flattened
                .filter { !it.isAnonymous && !it.isOWLTopObjectProperty }.map { Iri(it.asOWLObjectProperty().iri.toString()) }
        } + ontology.dataPropertiesInSignature.associate { property ->
            checkBudget()
            Iri(property.iri.toString()) to engine.getSuperDataProperties(property, false).flattened.filterNot { it.isOWLTopDataProperty }.map { Iri(it.iri.toString()) }
        }
        return ClassificationResult(classes, instances, properties)
    }

    public override fun validateOntology(graph: RdfGraph): ValidationReport {
        val r = compute(graph, false, false)
        val violations = mutableListOf<ValidationViolation>()
        if (!r.consistencyCheck.isConsistent) {
            for (inc in r.consistencyCheck.inconsistencies) {
                violations.add(
                    ValidationViolation(
                        constraint = inc.type.name,
                        resource = inc.affectedResources.firstOrNull() ?: Iri("urn:kastor:unknown"),
                        message = inc.description,
                        severity = Severity.ERROR,
                    ),
                )
            }
        }
        return ValidationReport(
            isValid = violations.isEmpty(),
            violations = violations,
            warnings = r.consistencyCheck.warnings,
            statistics =
                ValidationStatistics(
                    constraintsChecked = 1,
                    violationsFound = violations.size,
                    warningsFound = r.consistencyCheck.warnings.size,
                    validationTime = r.reasoningTime,
                ),
        )
    }

    private companion object {
        val LOG: org.slf4j.Logger = org.slf4j.LoggerFactory.getLogger(HermitRdfReasoner::class.java)
        const val TIMEOUT_MESSAGE = "HermiT reasoning timed out or was cancelled"
        /** Upper bound on background loads (OWL API loading plus engine creation) in flight, abandoned ones included. */
        val MAX_IN_FLIGHT_LOADS: Int = maxOf(2, Runtime.getRuntime().availableProcessors())
        /** Interval at which the watchdog re-issues `interrupt()` after the deadline. */
        const val INTERRUPT_REPEAT_MILLIS = 25L
        /** Triples handed to the serializer between two budget checks. */
        const val SERIALIZATION_CHECK_INTERVAL = 256
        /** How far down a cause chain a timeout signal is looked for. */
        const val MAX_CAUSE_DEPTH = 32
        /** Longest single wait for the loader before the budget is re-checked. */
        val WAIT_SLICE_NANOS: Long = TimeUnit.MILLISECONDS.toNanos(20)
        const val OWL = "http://www.w3.org/2002/07/owl#"
        val RDF_TYPE = Iri("http://www.w3.org/1999/02/22-rdf-syntax-ns#type")
        val SUB_CLASS_OF = Iri("http://www.w3.org/2000/01/rdf-schema#subClassOf")
        val SUB_PROPERTY_OF = Iri("http://www.w3.org/2000/01/rdf-schema#subPropertyOf")
        val EQUIVALENT_CLASS = Iri(OWL + "equivalentClass")
        val EQUIVALENT_PROPERTY = Iri(OWL + "equivalentProperty")
        val INVERSE_OF = Iri(OWL + "inverseOf")
    }
}

/**
 * The nanoseconds of [this] budget, at most a quarter of the `Long` range (about 73 years: no limit in practice), so
 * that `start + budget` and the differences taken from it never overflow, however long the configured timeout
 * (`Duration.ofMillis(Long.MAX_VALUE)` is a common way to say "no limit", and `toNanos()` throws for it).
 */
private fun java.time.Duration.budgetNanos(): Long = try {
    toNanos().coerceAtMost(Long.MAX_VALUE / 4)
} catch (_: ArithmeticException) {
    Long.MAX_VALUE / 4
}
