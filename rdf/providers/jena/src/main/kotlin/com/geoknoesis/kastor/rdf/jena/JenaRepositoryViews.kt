// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.jena

import com.geoknoesis.kastor.rdf.RdfErrorCode
import com.geoknoesis.kastor.rdf.RdfRepositoryException
import org.apache.jena.graph.Graph
import org.apache.jena.graph.Node
import org.apache.jena.graph.NodeFactory
import org.apache.jena.query.Dataset
import org.apache.jena.query.DatasetFactory
import org.apache.jena.query.QueryCancelledException
import org.apache.jena.query.ReadWrite
import org.apache.jena.rdf.model.Model
import org.apache.jena.rdf.model.ModelFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal const val JENA_DEFAULT_GRAPH_KEY: String = ""

/** In `writtenGraphs`: a write that may have changed any graph ("*" is not a graph key: keys are "" or IRIs). */
internal const val JENA_ALL_GRAPHS: String = "*"

/** Most graph keys `lastWrite` holds; beyond it every graph counts as written and tracking starts over. */
private const val MAX_TRACKED_GRAPHS: Int = 10_000

/** Prefix of the graph names Jena reserves (see "Special graph names" in [JenaRepository]). */
internal const val JENA_RESERVED_GRAPH_PREFIX: String = "urn:x-arq:"

/**
 * Whether the graph of [graphKey] is computed from other graphs (the union graph, and by caution any other
 * reserved name): its content may change with a write to **any** graph.
 */
internal fun jenaDependsOnEveryGraph(graphKey: String): Boolean = graphKey.startsWith(JENA_RESERVED_GRAPH_PREFIX)

/** Committed state seen by a read transaction: [version] of the storage identified by [store]. */
internal class JenaSnapshot(val store: Any, val version: Long) {
    fun sameAs(other: JenaSnapshot): Boolean = store === other.store && version == other.version
    fun newerThan(other: JenaSnapshot): Boolean = store !== other.store || version > other.version
}

/**
 * Manages lazy RDFS inference views (shared per committed snapshot and private per write/unprovable transaction)
 * for [JenaRepository].
 */
internal class JenaInferenceViewManager(
    private val dataset: Dataset,
    private val inference: Boolean,
    private val tdb2: Boolean,
    private val variantId: String,
    private val viewIdleNanos: Long,
    private val hooks: JenaInferenceHooks,
    private val closed: AtomicBoolean,
    private val generation: AtomicLong,
    private val readSnapshot: ThreadLocal<JenaSnapshot?>,
    private val snapshotAfterBegin: (Long) -> JenaSnapshot?,
) {
    /** Every inference view whose worker has not been awaited yet; [closeViews] retires and awaits them all. */
    private val openViews: MutableSet<SnapshotView> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Guards [currentView] replacement. Lock order: [viewLock], then a [SnapshotView]'s monitor. */
    private val viewLock = Any()

    /** Shared inference view of the newest snapshot read so far, if any. */
    @Volatile private var currentView: SnapshotView? = null

    /**
     * Inference views held by this thread's read transaction (released when the transaction ends). Usually one; a
     * second one when the transaction reads a graph that the first cannot serve (see [SnapshotView.serves]) or when
     * the first was poisoned.
     */
    private val transactionViews = ThreadLocal<ArrayList<SnapshotView>?>()

    /** Whether commits record which graphs they wrote, so that views can outlive commits to other graphs. */
    private val tracksWrittenGraphs: Boolean = inference && !tdb2

    /**
     * Keys of the graphs written by the calling thread's write transaction so far ([JENA_ALL_GRAPHS] when a write
     * could not be attributed to single graphs); only set while [tracksWrittenGraphs].
     */
    private val writtenGraphs = ThreadLocal<HashSet<String>?>()

    /**
     * In-memory inference stores: for each graph key, the commit generation (the snapshot version) that first
     * contains its latest tracked write. Together with [lastUntrackedWrite] it tells whether a graph is the same in
     * two snapshots.
     */
    private val lastWrite = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Generation of the latest commit whose writes were not attributed to single graphs (it may have changed any). */
    private val lastUntrackedWrite = AtomicLong()

    /** Generation of the latest commit that wrote anything at all: what a graph that [jenaDependsOnEveryGraph] goes by. */
    private val lastWriteToAnyGraph = AtomicLong()

    /** Store triples read by inference views so far (diagnostic: views must stream, not drain the store). */
    private val baseReads = AtomicLong()

    /** Transaction-private inference models built so far (diagnostic). */
    private val privateViewsBuilt = AtomicLong()

    /** Reads answered from a kept shared view across commits (diagnostic). */
    private val keptViewReads = AtomicLong()

    /** The worker threads of this repository's inference views that are running. */
    private val workerThreads: MutableSet<Thread> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Private inference models of this thread's transaction, by graph key; dropped on write or transaction end. */
    private val privateViews = ThreadLocal<HashMap<String, Model>?>()

    fun noteNestedWriteBefore(writes: String?) {
        if (writes != null) writtenGraphs.get()?.add(writes)
        privateViews.remove()
    }

    fun noteNestedWriteAfter() {
        privateViews.remove()
    }

    fun onWriteTransactionBegin(writes: String?) {
        if (tracksWrittenGraphs) {
            writtenGraphs.set(HashSet<String>().also { if (writes != null) it.add(writes) })
        }
    }

    fun onTransactionEnd() {
        privateViews.remove()
        writtenGraphs.remove()
        transactionViews.get()?.let { held ->
            transactionViews.remove()
            held.forEach { it.release() }
        }
    }

    fun takeWrittenGraphs(committed: Boolean): Set<String>? =
        writtenGraphs.get()?.takeIf { committed && JENA_ALL_GRAPHS !in it }

    /** Records that the commit producing snapshot [version] wrote the graphs [written] (null: possibly any graph). */
    fun recordWrites(written: Set<String>?, version: Long) {
        if (written == null || written.isNotEmpty()) lastWriteToAnyGraph.set(version)
        if (written == null || lastWrite.size + written.size > MAX_TRACKED_GRAPHS) {
            // Nothing is forgotten by this: every graph now counts as written by this commit.
            lastUntrackedWrite.set(version)
            lastWrite.clear()
        } else {
            written.forEach { lastWrite[it] = version }
        }
    }

    /**
     * After a commit that wrote [written] (null: possibly any graph): the current view is retired when one of the
     * graphs it has prepared was written (any write counts for a prepared graph that [jenaDependsOnEveryGraph]), and
     * kept otherwise, so that its preparation and backward-chaining tables survive commits to other graphs. Keeping
     * it is only an economy: whether a view may serve a graph to a reader is decided per read by [SnapshotView.serves].
     */
    fun retireCurrentViewAfterWrites(written: Set<String>?) {
        val view = synchronized(viewLock) {
            val current = currentView ?: return
            if (written != null && (written.isEmpty() || current.preparedGraphs().none { it in written || jenaDependsOnEveryGraph(it) })) return
            currentView = null
            current
        }
        view.retire()
    }

    fun retireCurrentView() {
        val view = synchronized(viewLock) { currentView.also { currentView = null } }
        view?.retire()
    }

    /**
     * Read view of [model] (identified by [graphKey]). Must be called inside a transaction.
     * Inference views are shared per snapshot of the current read transaction and prepared per graph on first use;
     * inside a write transaction a private view is used so uncommitted changes are visible.
     */
    fun readModel(graphKey: String, model: Model): Model {
        if (!inference) return model
        if (dataset.transactionMode() == ReadWrite.WRITE) return privateView(graphKey, model)
        // Unprovable snapshot: a private lazy view, confined to this thread and never shared.
        val snapshot = readSnapshot.get() ?: return privateView(graphKey, model)
        return ModelFactory.createModelForGraph(RestartableInferenceGraph { sharedGraph(snapshot, graphKey, model) })
    }

    private fun sharedGraph(snapshot: JenaSnapshot, graphKey: String, model: Model): Graph {
        // Only the transaction that created the graph may resolve it (its views are released when it ends).
        check(readSnapshot.get() === snapshot) { "An inference view was used outside the read transaction it belongs to" }
        val held = transactionViews.get() ?: ArrayList<SnapshotView>(2).also { transactionViews.set(it) }
        val poisoned = held.filter { it.poisoned }
        if (poisoned.isNotEmpty()) {
            held.removeAll(poisoned)
            poisoned.forEach { it.release() }
        }
        val view = held.firstOrNull { it.serves(graphKey, snapshot) }
            ?: acquireView(snapshot, graphKey)?.also { held.add(it) }
            ?: return privateView(graphKey, model).graph
        if (!view.snapshot.sameAs(snapshot)) keptViewReads.incrementAndGet()
        return view.graph(graphKey)
    }

    private fun privateView(graphKey: String, model: Model): Model {
        val cache = privateViews.get() ?: HashMap<String, Model>().also { privateViews.set(it) }
        return cache.getOrPut(graphKey) {
            privateViewsBuilt.incrementAndGet()
            ModelFactory.createInfModel(
                org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory.theInstance().create(null),
                ModelFactory.createModelForGraph(CancellableGraph(model.graph, baseReads) { hooks.onStoreRead() }),
            )
        }
    }

    private fun acquireView(snapshot: JenaSnapshot, graphKey: String): SnapshotView? {
        currentView?.takeIf { it.serves(graphKey, snapshot) && it.tryAcquire() }?.let { return it }
        val opened = openView(snapshot) ?: return null
        var replaced: SnapshotView? = null
        val view = synchronized(viewLock) {
            val existing = currentView
            if (existing != null && existing.serves(graphKey, snapshot) && existing.tryAcquire()) {
                existing
            } else if (!opened.tryAcquire()) {
                null // close() retired it in the meantime
            } else {
                if (existing == null || !existing.usable() || snapshot.newerThan(existing.snapshot)) {
                    currentView = opened
                    replaced = existing
                } else {
                    opened.retire()
                }
                opened
            }
        }
        if (view !== opened) opened.retire()
        replaced?.retire()
        return view
    }

    private fun forgetView(view: SnapshotView) {
        synchronized(viewLock) { if (currentView === view) currentView = null }
    }

    fun inferenceBaseReads(): Long = baseReads.get()
    fun privateInferenceViewsBuilt(): Long = privateViewsBuilt.get()
    fun currentInferenceView(): Any? = currentView
    fun isPoisonedInferenceView(view: Any?): Boolean = (view as? SnapshotView)?.poisoned == true
    fun keptInferenceViewReads(): Long = keptViewReads.get()
    fun inferenceWorkerThreads(): List<Thread> = snapshotOf(workerThreads)
    fun queuedInferenceSteps(): Int = currentView?.queuedSteps() ?: 0
    fun preparedInferenceGraphs(): Set<String> = currentView?.preparedGraphs() ?: emptySet()
    fun cachedInferenceGraph(graphKey: String = JENA_DEFAULT_GRAPH_KEY): org.apache.jena.reasoner.InfGraph? =
        currentView?.preparedGraph(graphKey)?.inf

    private inner class SnapshotView(val snapshot: JenaSnapshot, private val worker: InferenceWorker) : InferenceExecutor {
        private val graphs = java.util.concurrent.ConcurrentHashMap<String, SharedInferenceGraph>()
        private var holders = 0
        private var retired = false
        private var stopped = false
        private var idleSince = 0L
        private var idleCheck: java.util.concurrent.ScheduledFuture<*>? = null
        private val stoppedSignal = java.util.concurrent.CountDownLatch(1)

        @Volatile var poisoned = false
            private set

        @Volatile private var abandoned = false

        fun usable(): Boolean = !poisoned && synchronized(this) { !retired && !stopped }

        fun serves(graphKey: String, reader: JenaSnapshot): Boolean {
            if (snapshot.sameAs(reader)) return true
            if (!tracksWrittenGraphs || snapshot.store !== reader.store || snapshot.version > reader.version) return false
            val lastWritten =
                if (jenaDependsOnEveryGraph(graphKey)) lastWriteToAnyGraph.get() else maxOf(lastWrite[graphKey] ?: 0L, lastUntrackedWrite.get())
            return lastWritten <= snapshot.version
        }

        fun tryAcquire(): Boolean = synchronized(this) {
            if (retired || stopped || poisoned) false else { holders++; true }
        }

        fun release() = synchronized(this) {
            holders--
            if (holders == 0) {
                idleSince = hooks.clock()
                stopIfUnused()
                if (!retired && idleCheck == null) scheduleIdleCheck(viewIdleNanos)
            }
        }

        fun retire() = synchronized(this) {
            retired = true
            idleCheck?.cancel(false)
            idleCheck = null
            stopIfUnused()
        }

        private fun scheduleIdleCheck(delayNanos: Long) {
            idleCheck = hooks.schedule(delayNanos, Runnable { idleCheckFired() })
        }

        private fun idleCheckFired() {
            val idle = synchronized(this) {
                idleCheck = null
                if (retired || holders > 0) {
                    false
                } else {
                    val left = viewIdleNanos - (hooks.clock() - idleSince)
                    if (left > 0) scheduleIdleCheck(left)
                    left <= 0
                }
            }
            if (!idle) return
            forgetView(this)
            retire()
        }

        private fun stopIfUnused() {
            if (retired && holders == 0) stop()
        }

        private fun stop() {
            if (stopped) return
            stopped = true
            graphs.clear()
            worker.shutdown {
                try { if (dataset.isInTransaction) dataset.end() } finally { openViews.remove(this) }
            }
            stoppedSignal.countDown()
        }

        fun abandon() = synchronized(this) {
            abandoned = true
            retired = true
            stop()
        }

        fun awaitStopped(deadlineNanos: Long): Boolean {
            fun leftMillis() = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime()).coerceAtLeast(1)
            if (!stoppedSignal.await(leftMillis(), TimeUnit.MILLISECONDS)) return false
            return worker.awaitTermination(leftMillis())
        }

        fun describe(): String = synchronized(this) {
            val readers = if (holders == 1) "1 reader" else "$holders readers"
            "inference view of snapshot ${snapshot.version} ($readers, ${worker.queuedSteps()} queued step(s))"
        }

        fun queuedSteps(): Int = worker.queuedSteps()
        fun preparedGraphs(): Set<String> = graphs.keys.toSet()
        fun preparedGraph(graphKey: String): SharedInferenceGraph? = graphs[graphKey]

        fun graph(graphKey: String): SharedInferenceGraph =
            graphs[graphKey] ?: call { graphs[graphKey] ?: prepareIsolated(graphKey).also { graphs[graphKey] = it } }

        private fun prepareIsolated(graphKey: String): SharedInferenceGraph = try {
            prepare(graphKey)
        } catch (_: QueryCancelledException) {
            throw CleanStepCancellation()
        } catch (failure: Throwable) {
            throw CleanStepFailure(failure)
        }

        private fun prepare(graphKey: String): SharedInferenceGraph {
            val store = dataset.asDatasetGraph()
            val base = if (graphKey == JENA_DEFAULT_GRAPH_KEY) store.defaultGraph else store.getGraph(NodeFactory.createURI(graphKey))
            val inf = org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory.theInstance().create(null)
                .bind(CancellableGraph(base, baseReads) { hooks.onStoreRead() })
            inf.prepare()
            return SharedInferenceGraph(inf, this)
        }

        override fun <T> call(block: () -> T): T {
            checkUsable()
            return worker.call(hooks.cancelGraceNanos, onStuck = ::poison, onSubmitted = { hooks.onStepSubmitted() }) {
                checkUsable()
                checkpoint()
                try {
                    block()
                } catch (clean: CleanStepCancellation) {
                    throw clean
                } catch (clean: CleanStepFailure) {
                    throw clean.failure
                } catch (broken: Throwable) {
                    poison()
                    throw broken
                }
            }
        }

        override fun checkpoint() {
            hooks.onStepCheckpoint()
            InferenceCancellation.checkpoint()
        }

        override fun resultTaken() = hooks.onStepResult()

        private fun checkUsable() {
            if (abandoned) throw RdfRepositoryException("Repository is closed", RdfErrorCode.REPOSITORY_CLOSED)
            if (poisoned) throw inferenceViewInvalidated()
        }

        override fun submitQuietly(block: () -> Unit) = worker.submitQuietly(block)

        private fun poison() {
            poisoned = true
            forgetView(this)
            retire()
        }

        override fun toString(): String = "SnapshotView(${snapshot.version})"
    }

    private fun openView(snapshot: JenaSnapshot): SnapshotView? {
        val worker = InferenceWorker("kastor-jena-inference", workerThreads)
        val endTransaction = { if (dataset.isInTransaction) dataset.end() }
        val opened = try {
            hooks.onOpenView()
            worker.call(hooks.cancelGraceNanos, onStuck = {}) {
                val before = generation.get()
                dataset.begin(ReadWrite.READ)
                val seen = snapshotAfterBegin(before)
                (seen != null && seen.sameAs(snapshot)).also { if (!it) dataset.end() }
            }
        } catch (e: Throwable) {
            worker.shutdown(endTransaction)
            throw e
        }
        if (!opened) {
            worker.shutdown(endTransaction)
            return null
        }
        val view = SnapshotView(snapshot, worker)
        openViews.add(view)
        // A view opened while close() ran is not seen by it: stop it here instead.
        if (closed.get()) { view.retire(); openViews.remove(view); return null }
        return view
    }

    fun queryDataset(): Dataset {
        if (!inference) return dataset
        return DatasetFactory.wrap(InferenceDatasetGraph())
    }

    private inner class InferenceDatasetGraph : org.apache.jena.sparql.core.DatasetGraphCollection(),
        org.apache.jena.sparql.core.TransactionalNotSupportedMixin {
        private val store = dataset.asDatasetGraph()
        private val defaultView = LazyGraph { readModel(JENA_DEFAULT_GRAPH_KEY, dataset.defaultModel).graph }
        private val namedViews = HashMap<Node, Graph>()

        override fun listGraphNodes(): Iterator<Node> = store.listGraphNodes().asSequence().toList().iterator()
        override fun getDefaultGraph(): Graph = defaultView
        override fun getGraph(graphNode: Node): Graph {
            if (org.apache.jena.sparql.core.Quad.isDefaultGraph(graphNode)) return defaultView
            if (!graphNode.isURI) return Graph.emptyGraph
            return namedViews.getOrPut(graphNode) { LazyGraph { readModel(graphNode.uri, dataset.getNamedModel(graphNode.uri)).graph } }
        }
        override fun addGraph(graphName: Node, graph: Graph) = throw UnsupportedOperationException("Inference views are read-only")
        override fun removeGraph(graphName: Node) = throw UnsupportedOperationException("Inference views are read-only")
        override fun prefixes(): org.apache.jena.riot.system.PrefixMap = store.prefixes()
        override fun supportsTransactions(): Boolean = false
        override fun supportsTransactionAbort(): Boolean = false
    }

    fun closeViews() {
        synchronized(viewLock) { currentView = null }
        val views = snapshotOf(openViews)
        views.forEach { it.retire() }
        hooks.onCloseWaiting()
        val waitNanos = hooks.closeWaitNanos
        val deadline = System.nanoTime() + waitNanos
        val inUse = views.filterNot { awaitAndForget(it, deadline) }
        if (inUse.isNotEmpty()) {
            val description = inUse.joinToString("; ") { it.describe() }
            hooks.warn(
                "Closing Jena repository '$variantId' although ${inUse.size} inference view(s) were still in use after " +
                    "${TimeUnit.NANOSECONDS.toMillis(waitNanos)} ms: $description. " +
                    "Their views are stopped now; further reads of those readers fail with 'Repository is closed'.",
            )
            inUse.forEach { it.abandon() }
            val grace = System.nanoTime() + hooks.closeGraceNanos
            val running = inUse.filterNot { awaitAndForget(it, grace) }
            if (running.isNotEmpty()) {
                hooks.warn(
                    "Jena repository '$variantId': ${running.size} inference worker(s) are still running a reasoning " +
                        "step and hold a read transaction while the store is closed: ${running.joinToString("; ") { it.describe() }}",
                )
            }
        }
    }

    private fun awaitAndForget(view: SnapshotView, deadlineNanos: Long): Boolean =
        view.awaitStopped(deadlineNanos).also { stopped -> if (stopped) openViews.remove(view) }
}

/** Copy of a concurrently modified collection that tolerates elements removed while copying (unlike `toList()`). */
internal fun <T> snapshotOf(collection: Collection<T>): List<T> = ArrayList(collection)
