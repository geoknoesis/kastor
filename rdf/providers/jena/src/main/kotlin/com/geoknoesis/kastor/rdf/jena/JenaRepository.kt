// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.jena

import com.geoknoesis.kastor.rdf.*
import org.apache.jena.query.Dataset
import org.apache.jena.query.DatasetFactory
import org.apache.jena.query.ReadWrite
import org.apache.jena.rdf.model.Model
import org.apache.jena.tdb2.TDB2Factory
import java.nio.file.Paths
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Transactional Jena store. Inference is a read view and never replaces asserted data.
 *
 * **Inference views** (`*-inference` variants) are lazy RDFS inference graphs over the store, prepared once per
 * graph and per committed state instead of per query, and **never copied into memory**: backward-chained
 * entailments are computed on demand from the (possibly disk-backed) store, so a large TDB2 dataset is not
 * materialised on the heap. Prepared graphs are shared by every reader of the same **snapshot** (TDB2 data version
 * or in-memory commit generation) via a dedicated worker thread holding its own read transaction; see
 * [JenaInferenceViewManager] for lifecycle, poisoning, and commit-retention mechanics.
 *
 * **Closing.** [close] retires every view and waits for the read transactions that still hold one, bounded by the
 * *close timeout* (default [DEFAULT_CLOSE_TIMEOUT], 10 seconds) and then *close grace* (default [DEFAULT_CLOSE_GRACE],
 * 2 seconds). Operations started after [close] fail with [IllegalStateException] ("Repository is closed"). Concurrent
 * `close()` calls all return only after the store is closed.
 *
 * **Special graph names.** Jena reserves `urn:x-arq:...`:
 * - `urn:x-arq:DefaultGraph` (and `urn:x-arq:DefaultGraphNode`) **is the default graph**: [getGraph] / [editGraph]
 *   return the handle of the default graph, [hasGraph] answers for it, and [removeGraph] rejects it;
 * - `urn:x-arq:UnionGraph` is exposed as a **read-only** graph (the union of every named graph, never listed by
 *   [listGraphs], rejecting writes and [removeGraph]);
 * - any other `urn:x-arq:` name is treated cautiously as affecting/depending on every graph.
 *
 * **Query errors:** failures while preparing or evaluating a query surface as [RdfQueryException]; exceptions thrown
 * by a caller-supplied `consume` lambda propagate unchanged.
 */
public class JenaRepository private constructor(
    private val dataset: Dataset,
    internal val inference: Boolean = false,
    private val variantId: String = if (inference) "memory-inference" else "memory",
    /** A snapshot view nobody has used for this long is released (its worker ends its read transaction). */
    viewIdleTimeout: java.time.Duration = DEFAULT_VIEW_IDLE_TIMEOUT,
    /** Longest time [close] waits for readers that still hold an inference view. */
    closeTimeout: java.time.Duration = DEFAULT_CLOSE_TIMEOUT,
    /** Longest time [close] then waits for the workers it stopped under those readers. */
    closeGrace: java.time.Duration = DEFAULT_CLOSE_GRACE,
) : RdfRepository, DescribesQueryDataset {
    private val closed = AtomicBoolean(false)

    /**
     * How a SPARQL `LOAD` opens its source, as [Rdf.parseFromUrl] does. The default allows `http`/`https` to public
     * addresses only (no `file:`, loopback or internal network); a repository that loads trusted local sources opts in,
     * for example with `UrlLoadOptions.ALLOW_ALL_ADDRESSES.withAllowedSchemes(setOf("http", "https", "file"))`.
     */
    @Volatile public var updateLoadOptions: UrlLoadOptions = UrlLoadOptions.DEFAULT

    /** Released when the `close()` call that won [closed] has closed the store (or failed to). */
    private val storeClosed = java.util.concurrent.CountDownLatch(1)

    init {
        require(!viewIdleTimeout.isNegative && !viewIdleTimeout.isZero) { "viewIdleTimeout must be positive, got $viewIdleTimeout" }
        require(!closeTimeout.isNegative) { "closeTimeout must not be negative, got $closeTimeout" }
        require(!closeGrace.isNegative) { "closeGrace must not be negative, got $closeGrace" }
    }

    public companion object {
        /**
         * Default time an unused inference view (and, for TDB2, the read transaction its worker holds, which pins the
         * store version and can delay compaction) is kept for reuse before it is released.
         */
        @JvmField
        public val DEFAULT_VIEW_IDLE_TIMEOUT: java.time.Duration = java.time.Duration.ofSeconds(1)

        /**
         * Default of the time [close] waits for read transactions that still hold an inference view (see
         * [MemoryRepositoryWithInference] and [Tdb2RepositoryWithInference] to change it).
         */
        @JvmField
        public val DEFAULT_CLOSE_TIMEOUT: java.time.Duration = java.time.Duration.ofSeconds(10)

        /**
         * Default of the further time [close] waits, after it stopped the views of readers that outlasted the close
         * timeout, for their workers to end their read transactions.
         */
        @JvmField
        public val DEFAULT_CLOSE_GRACE: java.time.Duration = java.time.Duration.ofSeconds(2)

        public fun MemoryRepository(): JenaRepository = JenaRepository(DatasetFactory.createTxnMem())

        /** In-memory store with lazy RDFS inference; an inference view unused for [viewIdleTimeout] is released. */
        @JvmOverloads
        public fun MemoryRepositoryWithInference(viewIdleTimeout: java.time.Duration = DEFAULT_VIEW_IDLE_TIMEOUT): JenaRepository =
            JenaRepository(DatasetFactory.createTxnMem(), true, "memory-inference", viewIdleTimeout)

        /**
         * In-memory store with lazy RDFS inference and an explicit [close] policy: `close()` waits up to
         * [closeTimeout] for read transactions that still hold an inference view, then stops their views and waits up
         * to [closeGrace] for the workers to end. Both may be zero (do not wait); neither may be negative.
         */
        public fun MemoryRepositoryWithInference(
            viewIdleTimeout: java.time.Duration,
            closeTimeout: java.time.Duration,
            closeGrace: java.time.Duration,
        ): JenaRepository = JenaRepository(DatasetFactory.createTxnMem(), true, "memory-inference", viewIdleTimeout, closeTimeout, closeGrace)

        public fun Tdb2Repository(location: String): JenaRepository =
            JenaRepository(TDB2Factory.connectDataset(Paths.get(location).toAbsolutePath().toString()), false, "tdb2")

        /**
         * TDB2 store with lazy RDFS inference. Each inference view's worker holds a TDB2 read transaction, which pins
         * the store version (and can delay compaction) while the view is kept; a view unused for [viewIdleTimeout] is
         * released, and [close] releases all of them.
         */
        @JvmOverloads
        public fun Tdb2RepositoryWithInference(location: String, viewIdleTimeout: java.time.Duration = DEFAULT_VIEW_IDLE_TIMEOUT): JenaRepository =
            JenaRepository(TDB2Factory.connectDataset(Paths.get(location).toAbsolutePath().toString()), true, "tdb2-inference", viewIdleTimeout)

        /**
         * TDB2 store with lazy RDFS inference and an explicit [close] policy (see the in-memory overload): `close()`
         * waits up to [closeTimeout] for readers holding an inference view, then up to [closeGrace] for the workers
         * it stopped.
         */
        public fun Tdb2RepositoryWithInference(
            location: String,
            viewIdleTimeout: java.time.Duration,
            closeTimeout: java.time.Duration,
            closeGrace: java.time.Duration,
        ): JenaRepository = JenaRepository(
            TDB2Factory.connectDataset(Paths.get(location).toAbsolutePath().toString()), true, "tdb2-inference",
            viewIdleTimeout, closeTimeout, closeGrace,
        )

        private val UNION_GRAPH_KEY: String = org.apache.jena.sparql.core.Quad.unionGraph.uri

        /** The names Jena reads as the default graph. */
        private val DEFAULT_GRAPH_ALIASES: Set<String> = setOf(
            org.apache.jena.sparql.core.Quad.defaultGraphIRI.uri,
            org.apache.jena.sparql.core.Quad.defaultGraphNodeGenerated.uri,
        )

        /** Key of the graph named [name]: the default graph's key for its aliases, else the name. */
        private fun graphKeyOf(name: String): String = if (name in DEFAULT_GRAPH_ALIASES) JENA_DEFAULT_GRAPH_KEY else name
    }

    private val tdb2: Boolean = variantId.startsWith("tdb2")

    /**
     * In-memory stores only: commit sequence number, used like a seqlock: even while no commit is in flight, odd
     * while one is. Every write commit moves it by two (before and after `commit()`).
     */
    private val generation = AtomicLong()

    /** Source of modification stamps (see [modificationStamp]): every value is handed out for one state only. */
    private val stamps = AtomicLong()

    /** Guards [stampedSnapshot] and [snapshotStamp]. */
    private val stampLock = Any()

    /** The committed snapshot [snapshotStamp] was issued for; null after a write transaction of this repository ended. */
    private var stampedSnapshot: JenaSnapshot? = null
    private var snapshotStamp = 0L

    /** Stamp of the calling thread's write transaction; renewed by each of its writes. */
    private val writeStamp = ThreadLocal<Long?>()
    private val readOnlyDepth = ThreadLocal<Int>()

    /**
     * Snapshot seen by this thread's read transaction, or null when it is not provable. Set for every variant except
     * plain TDB2, which looks its data version up when a modification stamp is asked for.
     */
    private val readSnapshot = ThreadLocal<JenaSnapshot?>()

    /** Transactions this repository began on the store for its callers (diagnostic: cheap reads must not begin one). */
    private val transactionsBegun = AtomicLong()

    /** Test seams of the inference views. */
    internal val hooks = JenaInferenceHooks().also {
        it.closeWaitNanos = closeTimeout.toNanos()
        it.closeGraceNanos = closeGrace.toNanos()
    }

    private val views = JenaInferenceViewManager(
        dataset = dataset,
        inference = inference,
        tdb2 = tdb2,
        variantId = variantId,
        viewIdleNanos = viewIdleTimeout.toNanos(),
        hooks = hooks,
        closed = closed,
        generation = generation,
        readSnapshot = readSnapshot,
        snapshotAfterBegin = ::snapshotAfterBegin,
    )

    internal fun <T> withRead(block: () -> T): T = inTransaction(ReadWrite.READ, null, block)

    /** Runs [block] in a write transaction; it may write to **any** graph (updates, loads, clearing the store). */
    internal fun <T> withWrite(block: () -> T): T = inTransaction(ReadWrite.WRITE, JENA_ALL_GRAPHS, block)

    /**
     * Runs [block] in a write transaction; it writes to the graph [graphKey] **only** (a reserved name other than the
     * default graph's aliases is not a graph of its own: such a write counts for every graph).
     */
    internal fun <T> withWrite(graphKey: String, block: () -> T): T =
        inTransaction(ReadWrite.WRITE, if (jenaDependsOnEveryGraph(graphKey)) JENA_ALL_GRAPHS else graphKey, block)

    /** Runs [block] in a write transaction that writes nothing by itself: each write in it names its graph. */
    internal fun <T> inWriteTransaction(block: () -> T): T = inTransaction(ReadWrite.WRITE, null, block)

    private fun <T> inTransaction(mode: ReadWrite, writes: String?, block: () -> T): T {
        check(!closed.get()) { "Repository is closed" }
        if (dataset.isInTransaction) {
            check(mode != ReadWrite.WRITE || (dataset.transactionMode() == ReadWrite.WRITE && (readOnlyDepth.get() ?: 0) == 0)) { "Cannot write inside a read transaction" }
            if (mode != ReadWrite.WRITE) return block()
            views.noteNestedWriteBefore(writes)
            try {
                return block()
            } finally {
                views.noteNestedWriteAfter()
                writeStamp.set(stamps.incrementAndGet())
            }
        }
        val before = generation.get()
        dataset.begin(mode)
        transactionsBegun.incrementAndGet()
        try {
            if (mode == ReadWrite.READ) {
                if (inference || !tdb2) readSnapshot.set(snapshotAfterBegin(before))
            } else {
                writeStamp.set(stamps.incrementAndGet())
                views.onWriteTransactionBegin(writes)
            }
            val result = block()
            if (mode == ReadWrite.WRITE) commit()
            return result
        } catch (e: Throwable) {
            if (mode == ReadWrite.WRITE) dataset.abort()
            throw e
        } finally {
            if (mode == ReadWrite.WRITE) {
                writeStamp.remove()
                synchronized(stampLock) { stampedSnapshot = null }
            }
            readSnapshot.remove()
            views.onTransactionEnd()
            try {
                dataset.end()
            } catch (e: RuntimeException) {
                if (!closed.get()) throw e
            }
        }
    }

    /** Snapshot of the transaction the current thread just began. */
    private fun snapshotAfterBegin(generationBefore: Long): JenaSnapshot? {
        if (tdb2) {
            val storage = org.apache.jena.tdb2.sys.TDBInternal.getDatasetGraphTDB(dataset.asDatasetGraph()) ?: return null
            val transaction = storage.txnSystem.threadTransaction ?: return null
            return JenaSnapshot(storage, transaction.dataVersion)
        }
        val after = generation.get()
        return if (generationBefore == after && generationBefore % 2 == 0L) JenaSnapshot(this, generationBefore) else null
    }

    private fun commit() {
        if (tdb2) {
            dataset.commit()
            if (inference) views.retireCurrentView()
            return
        }
        generation.incrementAndGet()
        var committed = false
        try {
            dataset.commit()
            committed = true
        } finally {
            val written = views.takeWrittenGraphs(committed)
            if (inference) views.recordWrites(written, generation.get() + 1)
            generation.incrementAndGet()
            if (inference) views.retireCurrentViewAfterWrites(written)
        }
    }

    internal fun modificationStamp(): Long {
        check(!closed.get()) { "Repository is closed" }
        if (dataset.isInTransaction) return transactionStamp()
        if (tdb2) return withRead { transactionStamp() }
        val committed = generation.get()
        return if (committed % 2 == 0L) snapshotStamp(JenaSnapshot(this, committed)) else stamps.incrementAndGet()
    }

    private fun transactionStamp(): Long {
        if (dataset.transactionMode() == ReadWrite.WRITE) return writeStamp.get() ?: stamps.incrementAndGet()
        val snapshot = readSnapshot.get() ?: (if (tdb2) snapshotAfterBegin(0L) else null) ?: return stamps.incrementAndGet()
        return snapshotStamp(snapshot)
    }

    private fun snapshotStamp(snapshot: JenaSnapshot): Long = synchronized(stampLock) {
        val stamped = stampedSnapshot
        if (stamped == null || !stamped.sameAs(snapshot)) {
            stampedSnapshot = snapshot
            snapshotStamp = stamps.incrementAndGet()
        }
        snapshotStamp
    }

    internal fun storeTransactionsBegun(): Long = transactionsBegun.get()
    internal fun readModel(graphKey: String, model: Model): Model = views.readModel(graphKey, model)
    internal fun queryDataset(): Dataset = views.queryDataset()
    internal fun inferenceBaseReads(): Long = views.inferenceBaseReads()
    internal fun privateInferenceViewsBuilt(): Long = views.privateInferenceViewsBuilt()
    internal fun currentInferenceView(): Any? = views.currentInferenceView()
    internal fun isPoisonedInferenceView(view: Any?): Boolean = views.isPoisonedInferenceView(view)
    internal fun keptInferenceViewReads(): Long = views.keptInferenceViewReads()
    internal fun inferenceWorkerThreads(): List<Thread> = views.inferenceWorkerThreads()
    internal fun queuedInferenceSteps(): Int = views.queuedInferenceSteps()
    internal fun preparedInferenceGraphs(): Set<String> = views.preparedInferenceGraphs()
    internal fun cachedInferenceGraph(graphKey: String = JENA_DEFAULT_GRAPH_KEY): org.apache.jena.reasoner.InfGraph? =
        views.cachedInferenceGraph(graphKey)

    // Created in a read transaction once (TDB2 resolves the graph view of the connected storage); handing it out
    // afterwards costs no transaction.
    private val defaultGraphView by lazy { withRead { JenaRepositoryGraph(dataset.defaultModel, this, JENA_DEFAULT_GRAPH_KEY) } }

    public override val defaultGraph: RdfGraph
        get() {
            check(!closed.get()) { "Repository is closed" }
            return defaultGraphView
        }

    /**
     * Handle of the graph named [name]. Jena's reserved names are normalised (see "Special graph names" in the class
     * documentation): an alias of the default graph returns the default graph's handle, the union graph a read-only
     * handle.
     */
    public override fun getGraph(name: Iri): RdfGraph {
        val key = graphKeyOf(name.value)
        if (key == JENA_DEFAULT_GRAPH_KEY) return defaultGraph
        val handle = { JenaRepositoryGraph(dataset.getNamedModel(key), this, key, readOnly = key == UNION_GRAPH_KEY) }
        // An in-memory store creates the graph view without touching the data: no transaction is needed.
        if (tdb2 || dataset.isInTransaction) return withRead(handle)
        check(!closed.get()) { "Repository is closed" }
        return handle()
    }

    public override fun hasGraph(name: Iri): Boolean = withRead {
        val key = graphKeyOf(name.value)
        !(if (key == JENA_DEFAULT_GRAPH_KEY) dataset.defaultModel else dataset.getNamedModel(key)).isEmpty
    }

    public override fun listGraphs(): List<Iri> = withRead { dataset.listNames().asSequence().map(::Iri).toList() }
    public override fun createGraph(name: Iri): RdfGraph = getGraph(name)

    /**
     * Removes the named graph [name]. Jena's reserved names (`urn:x-arq:...`) are rejected with
     * [IllegalArgumentException]: the default graph and the union graph are not named graphs that can be removed.
     */
    public override fun removeGraph(name: Iri): Boolean {
        require(!name.value.startsWith(JENA_RESERVED_GRAPH_PREFIX)) {
            "'${name.value}' is a name reserved by Jena, not a named graph that can be removed" +
                (if (name.value in DEFAULT_GRAPH_ALIASES) " (clear the default graph instead)" else "")
        }
        return withWrite(name.value) {
            val existed = dataset.containsNamedModel(name.value)
            dataset.removeNamedModel(name.value)
            existed
        }
    }

    public override fun editDefaultGraph(): MutableRdfGraph = defaultGraph as MutableRdfGraph

    /** As [getGraph]; the handle of the union graph refuses every write with [UnsupportedOperationException]. */
    public override fun editGraph(name: Iri): MutableRdfGraph = getGraph(name) as MutableRdfGraph

    public override fun select(query: SparqlSelect): SparqlQueryResult = withSelectRows(query) { JenaResultSet(it.toList()) }

    public override fun <T> withSelectRows(query: SparqlSelect, consume: (Sequence<BindingSet>) -> T): T =
        executeSelectRows(query, consume)

    public override fun ask(query: SparqlAsk): Boolean = executeAsk(query)

    public override fun <T> withSelectRows(
        query: SparqlSelect,
        bindings: Map<String, RdfTerm>,
        timeout: java.time.Duration,
        consume: (Sequence<BindingSet>) -> T,
    ): T = executeSelectRowsWithBindings(query, bindings, timeout, consume)

    public override fun <T> withConstructTriples(query: SparqlConstruct, consume: (Sequence<RdfTriple>) -> T): T =
        executeConstructTriples(query, consume)

    public override fun construct(query: SparqlConstruct): Sequence<RdfTriple> =
        withConstructTriples(query) { it.toList().asSequence() }

    public override fun describe(query: SparqlDescribe): Sequence<RdfTriple> = executeDescribe(query)

    public override fun update(query: UpdateQuery): Unit = executeUpdate(query)

    // The transaction writes nothing by itself: each write inside it is a nested call that names its graph.
    public override fun transaction(operations: RdfRepository.() -> Unit): Unit = inTransaction(ReadWrite.WRITE, null) { operations(this) }

    public override fun readTransaction(operations: RdfRepository.() -> Unit) {
        val prev = readOnlyDepth.get() ?: 0; readOnlyDepth.set(prev + 1)
        try { withRead { operations(this) } } finally { if (prev == 0) readOnlyDepth.remove() else readOnlyDepth.set(prev) }
    }

    public override fun clear(): Boolean = withWrite {
        val hadData = !dataset.isEmpty
        dataset.defaultModel.removeAll()
        dataset.listNames().asSequence().toList().forEach { dataset.removeNamedModel(it) }
        hadData
    }

    public override fun isClosed(): Boolean = closed.get()

    /**
     * Closes the repository (see "Closing" in the class documentation). The first call does the work; a call made
     * while it is in progress **waits for it** and returns only once the store is closed, like the first one, so
     * that every caller may rely on the store being released (delete a TDB2 directory, reconnect, ...). Later calls
     * return at once.
     */
    public override fun close() {
        check(!dataset.isInTransaction) { "Cannot close inside a transaction" }
        if (!closed.compareAndSet(false, true)) {
            awaitStoreClosed()
            return
        }
        try {
            views.closeViews()
            dataset.close()
            hooks.onStoreClosed()
        } finally {
            // Also when closing failed: nobody may wait forever for a close that will not be retried.
            storeClosed.countDown()
        }
    }

    private fun awaitStoreClosed() {
        var interrupted = false
        while (true) {
            try {
                storeClosed.await()
                break
            } catch (_: InterruptedException) {
                interrupted = true
            }
        }
        if (interrupted) Thread.currentThread().interrupt()
    }

    public override fun getCapabilities(): ProviderCapabilities = JenaProvider().getCapabilities(variantId)

    internal fun getJenaDataset(): Dataset = dataset
}
