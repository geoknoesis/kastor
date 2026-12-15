// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.provider

import com.geoknoesis.kastor.rdf.*
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Memory repository provider implementation.
 *
 * Provides a minimal in-memory RDF repository intended for graph-only testing
 * and development. It does **not** support:
 * - SPARQL queries (`select`, `ask`, `construct`, `describe`, `update`)
 * - RDF parsing or serialization
 *
 * For full functionality (SPARQL, parsing, serialization), depend on
 * `:rdf:jena` or `:rdf:rdf4j` and use [Rdf.memory] / [Rdf.persistent], which
 * pick a real provider via `ServiceLoader`. This provider is registered
 * unconditionally so that `Rdf.repository { providerId = "memory" }` always
 * resolves, but it is never selected by the `Rdf.memory()` / `Rdf.persistent()`
 * factory methods.
 */
public class MemoryRepositoryProvider : RdfProvider {

    public override val id: String = "memory"

    public override val name: String = "Memory Repository"

    public override val version: String = "1.0.0"

    /** Graph-only (no parsing, serialization or SPARQL): try every other provider first. */
    public override val priority: Int = -100

    public override fun variants(): List<RdfVariant> {
        return listOf(RdfVariant("memory", "In-memory store"))
    }

    public override fun createRepository(variantId: String, config: RdfConfig): RdfRepository {
        if (variantId != "memory") {
            throw IllegalArgumentException("Unsupported memory variant: $variantId")
        }
        return MemoryRepository(config)
    }

    public override fun getCapabilities(variantId: String?): ProviderCapabilities {
        // Graph-only provider with serializable, undo-log backed transactions. Terms are stored as
        // given, so RDF 1.2 triple terms (object position) round-trip.
        return ProviderCapabilities(
            rdfVersion = "1.2",
            supportsTripleTerms = true,
            supportsInference = false,
            supportsTransactions = true,
            supportsNamedGraphs = true,
            supportsUpdates = false,
            supportsRdfStar = true,
            // LangString terms (including base direction) are stored as given.
            supportsBaseDirection = true,
            maxMemoryUsage = Long.MAX_VALUE
        )
    }
}

/**
 * Simple in-memory RDF repository implementation.
 *
 * - **Concurrency:** one read/write lock guards all graphs. Reads and [readTransaction] blocks run
 *   concurrently; writes and [transaction] blocks are exclusive.
 * - **Transactions** keep an undo log, so a rollback costs the size of the change, not of the repository.
 * - **Graph handles** from [getGraph] / [editGraph] / [createGraph] are live views of a graph name: they
 *   stay valid across [clear] and [removeGraph], and reading a graph never creates it.
 * - **Graph existence:** a graph created with [createGraph] is reported by [hasGraph] / [listGraphs] even while
 *   empty, until [removeGraph] or [clear]. A graph that only came into existence by writing to it is reported
 *   while it holds triples.
 * - **Transactions hold the lock for the whole block:** [transaction] holds the write lock and [readTransaction]
 *   the read lock until the block returns. Work handed to another thread that touches this repository blocks
 *   until then, so waiting for such work from inside a block deadlocks.
 * - **Rollback** runs every undo action even if one fails; undo failures are attached to the original
 *   exception as suppressed exceptions, and the original exception is rethrown.
 * - **Modification stamps** ([VersionedRdfGraph]) respect transaction isolation: the thread inside a [transaction]
 *   reads transaction-private stamps for the graphs it has changed (a new one after each of its writes), every other
 *   thread keeps reading the last committed stamp until the commit completes, a commit gives every changed graph a
 *   new committed stamp, and a rollback leaves the committed stamps as they were. Stamp reads never take the lock.
 *
 * **Resource Management:**
 * - Always use [use] or call [close] explicitly
 */
public class MemoryRepository(private val config: RdfConfig) : RdfRepository {
    private val lock = ReentrantReadWriteLock()
    private val graphs = linkedMapOf<Iri, MemoryGraph>()
    /** Graphs created explicitly with [createGraph]; listed even while empty. Guarded by [lock]. */
    private val createdGraphs = HashSet<Iri>()
    @Volatile private var closed = false
    private val transactionMode = ThreadLocal<Boolean?>()
    private val readOnlyDepth = ThreadLocal<Int>()
    /** Undo actions of the active write transaction; only touched while holding the write lock. */
    private var undoLog: MutableList<() -> Unit>? = null
    /**
     * Source of the modification stamps of every graph of this repository, so a named graph's stamp never repeats a
     * value when its backing graph is removed, re-created or restored by a rollback.
     */
    private val stamps = java.util.concurrent.atomic.AtomicLong()
    /**
     * The committed stamp of the default graph ([DEFAULT_GRAPH_KEY]) and of every named graph that ever had a backing
     * graph (its [Iri]): the stamp of the content every thread outside the open write transaction reads. Written
     * while holding the write lock, each time with a fresh value of [stamps] - by a write outside a transaction, and
     * by the commit of a transaction for the graphs it changed; read without a lock, so a stamp read never waits for
     * a writer.
     */
    private val committedStamps = java.util.concurrent.ConcurrentHashMap<Any, Long>()
    /** The thread inside the open write transaction, or null: the only thread that reads [transactionStamps]. */
    @Volatile private var transactionThread: Thread? = null
    /**
     * The transaction-private stamps of the graphs the open write transaction has changed, renewed by each of its
     * writes. Only touched by [transactionThread], while it holds the write lock; no other thread ever sees a value
     * of it: a commit publishes fresh committed stamps for its keys, a rollback drops it.
     */
    private var transactionStamps: HashMap<Any, Long>? = null

    // Access is checked before taking a lock: a write attempted while holding the read lock
    // (inside readTransaction) must fail rather than deadlock on lock upgrade. Check again inside
    // the lock, since close() may have run while this operation waited to acquire it.
    private fun checkAccess(write: Boolean) {
        check(!closed) { "Repository is closed" }
        check(!write || (transactionMode.get() != false && (readOnlyDepth.get() ?: 0) == 0)) {
            "Cannot write inside a read transaction"
        }
    }

    internal fun recordUndo(undo: () -> Unit) {
        undoLog?.add(undo)
    }

    /**
     * Gives the graph [key] a new stamp; called while holding the write lock, for every change of its content
     * (including the undo actions of a rollback). Inside a write transaction the stamp is private to it.
     */
    private fun touched(key: Any) {
        val fresh = stamps.incrementAndGet()
        val private = transactionStamps
        if (private != null) private[key] = fresh else committedStamps[key] = fresh
    }

    /**
     * The stamp of the content the calling thread would read from the graph [key] right now: the private stamp of
     * its own open write transaction if that changed the graph, otherwise the committed stamp. Takes no lock.
     */
    private fun stampOf(key: Any): Long {
        checkAccess(false)
        if (transactionThread === Thread.currentThread()) transactionStamps?.get(key)?.let { return it }
        return committedStamps[key] ?: 0L
    }

    /** A backing graph for [name] (null: the default graph); its stamps are kept by the repository under its name. */
    private fun newGraph(name: Iri?): MemoryGraph {
        val key: Any = name ?: DEFAULT_GRAPH_KEY
        touched(key)
        return MemoryGraph(emptyList(), lock, ::checkAccess, ::recordUndo, { touched(key) }, { stampOf(key) }).also { graph ->
            graph.atomicTransaction = { block -> transaction { block() } }
            graph.ownerRepository = this
            graph.ownerGraphName = name
        }
    }

    /** Records that [name] lost its backing graph; called while holding the write lock. */
    private fun markAbsent(name: Iri) = touched(name)

    /** Puts [graph] back as [name] (rollback) with a fresh stamp; called while holding the write lock. */
    private fun restore(name: Iri, graph: MemoryGraph) {
        graphs[name] = graph
        graph.touch()
    }

    private val default = newGraph(null)
    private val readOnlyDefault: RdfGraph = ReadOnlyGraphView(default)

    public override val defaultGraph: RdfGraph get() { checkAccess(false); return readOnlyDefault }
    public override fun getGraph(name: Iri): RdfGraph { checkAccess(false); return ReadOnlyGraphView(NamedGraphView(name)) }
    private fun existsUnlocked(name: Iri): Boolean = name in createdGraphs || (graphs[name]?.size() ?: 0) > 0
    public override fun hasGraph(name: Iri): Boolean = lock.read { checkAccess(false); existsUnlocked(name) }
    public override fun listGraphs(): List<Iri> = lock.read { checkAccess(false); graphs.keys.filter(::existsUnlocked) }
    public override fun createGraph(name: Iri): RdfGraph {
        checkAccess(true)
        lock.write {
            checkAccess(true)
            if (name !in graphs) {
                graphs[name] = newGraph(name)
                recordUndo { lock.write { graphs.remove(name); markAbsent(name) } }
            }
            if (createdGraphs.add(name)) recordUndo { lock.write { createdGraphs.remove(name) } }
        }
        return ReadOnlyGraphView(NamedGraphView(name))
    }
    public override fun removeGraph(name: Iri): Boolean {
        checkAccess(true)
        return lock.write {
            checkAccess(true)
            val wasCreated = createdGraphs.remove(name)
            val graph = graphs.remove(name)
            if (graph == null && !wasCreated) return@write false
            recordUndo {
                lock.write {
                    if (graph != null) restore(name, graph)
                    if (wasCreated) createdGraphs.add(name)
                }
            }
            val changed = graph?.clear() ?: false
            markAbsent(name)
            changed || wasCreated
        }
    }
    public override fun editDefaultGraph(): MutableRdfGraph { checkAccess(false); return default }
    public override fun editGraph(name: Iri): MutableRdfGraph { checkAccess(false); return NamedGraphView(name) }
    public override fun select(query: SparqlSelect): SparqlQueryResult = throw UnsupportedOperationException("Memory provider has no SPARQL engine")
    public override fun ask(query: SparqlAsk): Boolean = throw UnsupportedOperationException("Memory provider has no SPARQL engine")
    public override fun construct(query: SparqlConstruct): Sequence<RdfTriple> = throw UnsupportedOperationException("Memory provider has no SPARQL engine")
    public override fun describe(query: SparqlDescribe): Sequence<RdfTriple> = throw UnsupportedOperationException("Memory provider has no SPARQL engine")
    public override fun update(query: UpdateQuery): Unit = throw UnsupportedOperationException("Memory provider has no SPARQL engine")

    public override fun transaction(operations: RdfRepository.() -> Unit): Unit {
        checkAccess(true)
        if (transactionMode.get() != null) { operations(this); return } // nested: join the outer transaction
        lock.write {
            checkAccess(true)
            val log = ArrayList<() -> Unit>()
            val private = HashMap<Any, Long>()
            undoLog = log
            transactionStamps = private
            transactionThread = Thread.currentThread()
            transactionMode.set(true)
            // True when the content other threads will read may differ from what they read before the transaction.
            var publish = true
            try {
                operations(this)
            } catch (e: Throwable) {
                undoLog = null // undo actions must not journal themselves
                publish = false
                for (i in log.indices.reversed()) {
                    // Keep rolling back and keep the caller's failure as the primary exception.
                    try { log[i]() } catch (undoFailure: Throwable) {
                        // The content may not be what it was: the changed graphs get new committed stamps.
                        publish = true
                        if (undoFailure !== e) e.addSuppressed(undoFailure)
                    }
                }
                throw e
            } finally {
                undoLog = null
                // Still holding the write lock: the committed stamps change before the content becomes visible. A
                // complete rollback publishes nothing: the content is what the committed stamps already stand for.
                if (publish) private.keys.forEach { committedStamps[it] = stamps.incrementAndGet() }
                transactionStamps = null
                transactionThread = null
                transactionMode.remove()
            }
        }
    }

    public override fun readTransaction(operations: RdfRepository.() -> Unit): Unit {
        checkAccess(false)
        val prevDepth = readOnlyDepth.get() ?: 0
        if (transactionMode.get() != null) {
            readOnlyDepth.set(prevDepth + 1)
            try {
                operations(this)
            } finally {
                if (prevDepth == 0) readOnlyDepth.remove() else readOnlyDepth.set(prevDepth)
            }
            return
        }
        lock.read {
            checkAccess(false)
            transactionMode.set(false)
            readOnlyDepth.set(prevDepth + 1)
            try {
                operations(this)
            } finally {
                if (prevDepth == 0) readOnlyDepth.remove() else readOnlyDepth.set(prevDepth)
                transactionMode.remove()
            }
        }
    }

    public override fun clear(): Boolean {
        checkAccess(true)
        return lock.write {
            checkAccess(true)
            var changed = default.clear()
            graphs.values.forEach { if (it.clear()) changed = true }
            val removed = LinkedHashMap(graphs)
            val removedCreated = HashSet(createdGraphs)
            if (removedCreated.isNotEmpty()) changed = true
            graphs.clear()
            createdGraphs.clear()
            removed.keys.forEach(::markAbsent)
            recordUndo { lock.write { removed.forEach { (name, graph) -> restore(name, graph) }; createdGraphs.addAll(removedCreated) } }
            changed
        }
    }

    public override fun isClosed(): Boolean = closed

    public override fun close(): Unit {
        check(transactionMode.get() == null) { "Cannot close inside a transaction" }
        lock.write {
            if (!closed) {
                clear(); closed = true
            }
        }
    }

    public override fun getCapabilities(): ProviderCapabilities = MemoryRepositoryProvider().getCapabilities("memory")

    /**
     * Live view of a named graph; resolves the backing graph on every call. Its [modificationStamp] is the stamp the
     * repository keeps for the name (stamps are unique across the repository), also while the name has no backing
     * graph. It is read like the stamp of the default graph: without taking the lock, as the calling thread sees the
     * graph (see [VersionedRdfGraph]), failing once the repository is closed.
     */
    private inner class NamedGraphView(private val name: Iri) : AtomicMutableRdfGraph, VersionedRdfGraph, SourceTrackedGraph {
        override val sourceRepository: RdfRepository get() = this@MemoryRepository
        override val sourceGraphName: Iri get() = name
        override fun mutateAtomically(operations: MutableRdfGraph.() -> Unit) {
            transaction { operations(this@NamedGraphView) }
        }
        private val repository: MemoryRepository get() = this@MemoryRepository

        private inline fun <T> reading(block: (MemoryGraph?) -> T): T = lock.read { checkAccess(false); block(graphs[name]) }

        private inline fun <T> writing(create: Boolean, block: (MemoryGraph?) -> T): T {
            checkAccess(true)
            return lock.write {
                checkAccess(true)
                block(if (create) graphs[name] ?: newGraph(name).also { created(name, it) } else graphs[name])
            }
        }

        /** Adds the backing graph [graph] of [name]; a rolled-back transaction removes it again if it is still empty. */
        private fun created(name: Iri, graph: MemoryGraph) {
            graphs[name] = graph
            recordUndo {
                lock.write {
                    if (graphs[name] === graph && graph.size() == 0) { graphs.remove(name); markAbsent(name) }
                }
            }
        }

        override val modificationStamp: Long get() = stampOf(name)

        override fun find(subject: RdfResource?, predicate: Iri?, obj: RdfTerm?): List<RdfTriple> =
            reading { it?.find(subject, predicate, obj) ?: emptyList() }
        override fun hasTriple(triple: RdfTriple): Boolean = reading { it?.hasTriple(triple) ?: false }
        override fun getTriples(): List<RdfTriple> = reading { it?.getTriples() ?: emptyList() }
        override fun getTriplesSequence(): Sequence<RdfTriple> = getTriples().asSequence()
        override fun size(): Int = reading { it?.size() ?: 0 }
        override fun addTriple(triple: RdfTriple) = writing(create = true) { it!!.addTriple(triple) }
        override fun addTriples(triples: Collection<RdfTriple>) {
            if (triples.isEmpty()) { checkAccess(true); return } // nothing to add: no backing graph, no new stamp
            writing(create = true) { it!!.addTriples(triples) }
        }
        override fun removeTriple(triple: RdfTriple): Boolean = writing(create = false) { it?.removeTriple(triple) ?: false }
        override fun removeTriples(triples: Collection<RdfTriple>): Boolean = writing(create = false) { it?.removeTriples(triples) ?: false }
        override fun clear(): Boolean = writing(create = false) { it?.clear() ?: false }

        override fun equals(other: Any?): Boolean =
            other is MemoryRepository.NamedGraphView && other.repository === repository && other.name == name
        override fun hashCode(): Int = name.hashCode()
        override fun toString(): String = "MemoryGraph($name)"
    }

    /**
     * Unmodifiable read-only wrapper preventing downcasts to [MutableRdfGraph] while preserving
     * [VersionedRdfGraph] and [SourceTrackedGraph] metadata for dataset and SHACL optimizations.
     */
    private class ReadOnlyGraphView<G>(private val delegate: G) :
        RdfGraph, VersionedRdfGraph, SourceTrackedGraph where G : RdfGraph, G : VersionedRdfGraph, G : SourceTrackedGraph {
        override val modificationStamp: Long get() = delegate.modificationStamp
        override val sourceRepository: RdfRepository? get() = delegate.sourceRepository
        override val sourceGraphName: Iri? get() = delegate.sourceGraphName
        override fun hasTriple(triple: RdfTriple): Boolean = delegate.hasTriple(triple)
        override fun getTriples(): List<RdfTriple> = delegate.getTriples()
        override fun getTriplesSequence(): Sequence<RdfTriple> = delegate.getTriplesSequence()
        override fun find(subject: RdfResource?, predicate: Iri?, obj: RdfTerm?): List<RdfTriple> =
            delegate.find(subject, predicate, obj)
        override fun size(): Int = delegate.size()
        override fun equals(other: Any?): Boolean = other is ReadOnlyGraphView<*> && delegate == other.delegate
        override fun hashCode(): Int = delegate.hashCode()
        override fun toString(): String = delegate.toString()
    }

    private companion object {
        /** Key of the default graph in the stamp tables (named graphs are keyed by their [Iri]). */
        val DEFAULT_GRAPH_KEY = Any()
    }
}

/**
 * Insertion ordered graph with subject/predicate/object indexes.
 *
 * Reads return snapshots ([getTriples] / [getTriplesSequence] copy the current triples), so they are
 * safe to iterate while the graph is modified.
 */
public class MemoryGraph internal constructor(
    initialTriples: Collection<RdfTriple>,
    private val lock: ReentrantReadWriteLock,
    private val access: (Boolean) -> Unit,
    private val recordUndo: ((() -> Unit) -> Unit)?,
    /** Tells the owning repository that the content changed (it keeps the stamps); `null` for a stand-alone graph. */
    private val onChange: (() -> Unit)? = null,
    /** The stamp the owning repository keeps for this graph, as the calling thread sees it; `null` as [onChange]. */
    private val repositoryStamp: (() -> Long)? = null,
) : AtomicMutableRdfGraph, VersionedRdfGraph, SourceTrackedGraph {
    public constructor() : this(emptyList())
    public constructor(initialTriples: Collection<RdfTriple>) : this(initialTriples, ReentrantReadWriteLock(), {}, null)

    private val triples = linkedSetOf<RdfTriple>()
    private val subjects = mutableMapOf<RdfResource, MutableSet<RdfTriple>>()
    private val predicates = mutableMapOf<Iri, MutableSet<RdfTriple>>()
    private val objects = mutableMapOf<RdfTerm, MutableSet<RdfTriple>>()
    internal var atomicTransaction: ((() -> Unit) -> Unit)? = null
    internal var ownerRepository: MemoryRepository? = null
    internal var ownerGraphName: Iri? = null
    public override val sourceRepository: RdfRepository? get() = ownerRepository
    public override val sourceGraphName: Iri? get() = ownerGraphName
    private var atomicUndo: MutableList<() -> Unit>? = null
    @Volatile private var atomicThread: Thread? = null
    private var atomicStamp = 0L

    public override fun mutateAtomically(operations: MutableRdfGraph.() -> Unit): Unit {
        atomicTransaction?.let { transaction -> transaction { operations(this) }; return }
        access(true)
        lock.write {
            access(true)
            if (atomicUndo != null) { operations(this); return@write }
            val undo = ArrayList<() -> Unit>()
            val started = stamp
            atomicStamp = started
            atomicThread = Thread.currentThread()
            atomicUndo = undo
            try {
                operations(this)
            } catch (failure: Throwable) {
                atomicUndo = null
                undo.asReversed().forEach { action ->
                    try { action() } catch (rollback: Throwable) {
                        if (rollback !== failure) failure.addSuppressed(rollback)
                    }
                }
                throw failure
            } finally {
                atomicUndo = null
                // Commit (or a rollback that changed and restored the content) publishes a value the graph never had:
                // the private stamps the mutating thread read are never returned again (VersionedRdfGraph rules 4-6).
                if (atomicStamp != started) stamp = atomicStamp + 1
                atomicThread = null
            }
        }
    }
    /** The stamp of a stand-alone graph: moved (under the write lock) by every change of the content. */
    @Volatile private var stamp = 0L
    /**
     * The stamp of the content the calling thread would read right now (see [VersionedRdfGraph]). Read without
     * taking the lock, so it never waits for a write or a transaction of another thread: a cache keyed by the stamp
     * keeps serving the committed content while a long transaction is open. For a graph of a repository, the thread
     * inside a write transaction reads the transaction-private stamp of its latest write to the graph, and every
     * other thread the last committed stamp. It fails with [IllegalStateException] once the owning repository is
     * closed, like a read of the content (a stand-alone graph has no repository and never fails).
     */
    public override val modificationStamp: Long get() {
        val ofRepository = repositoryStamp ?: return if (atomicThread === Thread.currentThread()) atomicStamp else stamp
        return ofRepository()
    }

    /** Moves the stamp to a new value; called while holding the write lock. */
    internal fun touch() {
        if (onChange != null) onChange.invoke()
        else if (atomicThread === Thread.currentThread()) atomicStamp++
        else stamp++
    }
    init { if (initialTriples.isNotEmpty()) addTriples(initialTriples) }

    private fun addUnlocked(triple: RdfTriple) {
        if (triples.add(triple)) {
            touch()
            subjects.getOrPut(triple.subject) { linkedSetOf() }.add(triple)
            predicates.getOrPut(triple.predicate) { linkedSetOf() }.add(triple)
            objects.getOrPut(triple.obj) { linkedSetOf() }.add(triple)
            recordUndo?.invoke { removeTriple(triple) }
            atomicUndo?.add { removeTriple(triple) }
        }
    }

    private fun removeUnlocked(triple: RdfTriple): Boolean {
        if (!triples.remove(triple)) return false
        touch()
        fun <K> remove(index: MutableMap<K, MutableSet<RdfTriple>>, key: K) {
            index[key]?.let { it.remove(triple); if (it.isEmpty()) index.remove(key) }
        }
        remove(subjects, triple.subject); remove(predicates, triple.predicate); remove(objects, triple.obj)
        recordUndo?.invoke { addTriple(triple) }
        atomicUndo?.add { addTriple(triple) }
        return true
    }

    public override fun addTriple(triple: RdfTriple): Unit { access(true); lock.write { access(true); addUnlocked(triple) } }
    public override fun addTriples(triples: Collection<RdfTriple>): Unit { access(true); lock.write { access(true); triples.forEach(::addUnlocked) } }
    public override fun removeTriple(triple: RdfTriple): Boolean { access(true); return lock.write { access(true); removeUnlocked(triple) } }
    public override fun removeTriples(triples: Collection<RdfTriple>): Boolean {
        access(true)
        return lock.write {
            access(true)
            var changed = false
            triples.forEach { if (removeUnlocked(it)) changed = true }
            changed
        }
    }
    public override fun hasTriple(triple: RdfTriple): Boolean { access(false); return lock.read { access(false); triple in triples } }
    public override fun getTriples(): List<RdfTriple> { access(false); return lock.read { access(false); ArrayList(triples) } }
    public override fun getTriplesSequence(): Sequence<RdfTriple> = getTriples().asSequence()
    public override fun find(subject: RdfResource?, predicate: Iri?, obj: RdfTerm?): List<RdfTriple> {
        access(false)
        return lock.read {
            access(false)
            val candidates = listOfNotNull(subject?.let { subjects[it].orEmpty() }, predicate?.let { predicates[it].orEmpty() },
                obj?.let { objects[it].orEmpty() }).minByOrNull { it.size } ?: triples
            candidates.filter { (subject == null || it.subject == subject) && (predicate == null || it.predicate == predicate) && (obj == null || it.obj == obj) }
        }
    }
    public override fun size(): Int { access(false); return lock.read { access(false); triples.size } }
    public override fun clear(): Boolean {
        access(true)
        return lock.write {
            access(true)
            if (triples.isEmpty()) return@write false
            val snapshot = triples.toList()
            triples.clear(); subjects.clear(); predicates.clear(); objects.clear()
            touch()
            recordUndo?.invoke { addTriples(snapshot) }
            atomicUndo?.add { addTriples(snapshot) }
            true
        }
    }
}

/**
 * Simple empty SPARQL query result implementation.
 * Implemented as a singleton object for efficiency.
 */
public object EmptySparqlQueryResult : SparqlQueryResult {

    public override fun iterator(): Iterator<BindingSet> = emptyList<BindingSet>().iterator()

    public override fun count(): Int = 0

    public override fun first(): BindingSet? = null

    public override fun toList(): List<BindingSet> = emptyList()

    public override fun asSequence(): Sequence<BindingSet> = emptySequence()
}
