// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdf4j

import com.geoknoesis.kastor.rdf.*
import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.ValueFactory
import org.eclipse.rdf4j.model.impl.SimpleValueFactory
import org.eclipse.rdf4j.repository.Repository
import org.eclipse.rdf4j.repository.RepositoryConnection
import org.eclipse.rdf4j.repository.sail.SailRepository
import org.eclipse.rdf4j.sail.inferencer.fc.SchemaCachingRDFSInferencer
import org.eclipse.rdf4j.sail.nativerdf.NativeStore
import org.eclipse.rdf4j.sail.shacl.ShaclSail

/**
 * RDF4J-based implementation of [RdfRepository].
 *
 * **Note on Backend Types:**
 * This implementation uses RDF4J's `Repository` and `RepositoryConnection` types internally.
 * All public methods return Kastor types only.
 *
 * **Lenient reads** (opt-in, [lenientRead]): by default a graph read that meets a statement Kastor cannot represent
 * fails with [IllegalArgumentException]; with `lenientRead = true` such statements are skipped with a logged warning
 * and `size()` counts only the statements reads return.
 *
 * **Query / update datasets and blank-node graphs:** outside `GRAPH`, SPARQL queries and updates read the default
 * graph only (statements without a context), and inside `GRAPH` they read IRI-named contexts. Blank-node contexts
 * created by dataset loads or SPARQL updates are given skolem IRIs `urn:kastor:skolem:<load>:<blank node id>`;
 * pre-existing blank-node contexts in wrapped/reopened stores are left untouched and invisible to queries and
 * [listGraphs]. See `Rdf4jRepositoryQueries.kt` and `Rdf4jRepositoryDatasets.kt`.
 *
 * @param repository RDF4J Repository instance (internal implementation detail)
 * @param inference Whether the wrapped store provides inferred statements
 * @param lenientRead skip statements that are not valid Kastor terms on graph reads instead of failing
 */
public class Rdf4jRepository @JvmOverloads public constructor(
    private val repository: Repository,
    internal val inference: Boolean,
    lenientRead: Boolean,
    updateLoadOptions: UrlLoadOptions = UrlLoadOptions.DEFAULT,
) : RdfRepository, DatasetClauseSupport {

    // Sail interprets these IRIs as the null context in dataset clauses, even though the graph API can store
    // ordinary named contexts with these names. Keep their source identity, but materialize dataset selections.
    @Suppress("DEPRECATION")
    public override fun supportsDatasetGraph(name: Iri): Boolean =
        name.value != org.eclipse.rdf4j.model.vocabulary.RDF4J.NIL.stringValue() &&
            name.value != org.eclipse.rdf4j.model.vocabulary.SESAME.NIL.stringValue()

    /** Wraps [repository]; graph reads are strict (see [lenientRead]). */
    public constructor(repository: Repository, inference: Boolean = false) : this(repository, inference, false, UrlLoadOptions.DEFAULT)

    /** URL-loading policy for SPARQL `UPDATE` `LOAD` operations (default: public http/https only). */
    @Volatile public var updateLoadOptions: UrlLoadOptions = updateLoadOptions

    /** Skip statements that are not valid Kastor terms on graph reads (with a warning) instead of failing. */
    @Volatile internal var lenientRead: Boolean = lenientRead
        private set

    /** Clock (nanoseconds) for timed sandboxed queries; internal test seam. */
    @Volatile internal var clock: () -> Long = System::nanoTime

    /** Switches graph reads to lenient mode (used for the provider's `lenientRead` option). */
    internal fun lenient(): Rdf4jRepository = also { lenientRead = true }

    /** Connection pinned to the current thread's active `transaction { }`, if any. */
    private val txConnection = ThreadLocal<RepositoryConnection?>()
    private val readOnlyDepth = ThreadLocal<Int>()

    /**
     * True when the store is (or wraps) a `NativeStore`: it cannot hold RDF-star triples, and it resolves literals to
     * stored ids by exact language-tag bytes once its value cache misses.
     */
    internal val nativeBase: Boolean = run {
        val base = generateSequence(repository) { (it as? org.eclipse.rdf4j.repository.DelegatingRepository)?.delegate }.last()
        val sail = (base as? SailRepository)?.sail
        generateSequence(sail) { (it as? org.eclipse.rdf4j.sail.helpers.SailWrapper)?.baseSail }.any { it is NativeStore }
    }

    /** Whether writes may store RDF-star quoted triples (memory stores). */
    internal val starCapable: Boolean get() = !nativeBase

    /** Trusted knowledge about quoted-triple subjects; only lowered by a scan when [trackQuotedSubjects] is set. */
    @Volatile private var quotedState: QuotedLevel = if (nativeBase) QuotedLevel.NONE else QuotedLevel.UNKNOWN
    @Volatile private var trackQuotedSubjects = false
    private val quotedLock = Any()
    private val quotedModifications = java.util.concurrent.atomic.AtomicLong()
    private val quotedWritersInFlight = java.util.concurrent.atomic.AtomicInteger()

    /** Result of the quoted-subject scan made inside the current thread's transaction, reused until it ends. */
    private val quotedScanInTransaction = ThreadLocal<QuotedLevel?>()

    @Volatile private var tripleValuesMayExist = false
    @Volatile private var unvalidatedWrites = false

    internal val hasTripleValuesWritten: Boolean get() = tripleValuesMayExist

    internal fun noteUnvalidatedUpdate() {
        unvalidatedWrites = true
    }

    /**
     * True when every statement is known to convert to Kastor terms, so a lenient read skips nothing.
     */
    internal val allStatementsConvertible: Boolean get() = trackQuotedSubjects && !unvalidatedWrites

    /** Records a write of a triple value (e.g. a triple-term object). */
    internal fun noteTripleValue() {
        tripleValuesMayExist = true
    }

    /** The quoted triples of this repository that have a hashed reifier id, see [HashedReifierIndex]. */
    private val hashedReifiers = HashedReifierIndex()

    /** Registers a value this repository is about to write (its oversized triples get a hashed reifier id). */
    internal fun noteWrittenValue(value: org.eclipse.rdf4j.model.Value) = hashedReifiers.written(value)

    /** Told the hashed reifiers that reads of this repository produce, so that they resolve without a scan. */
    internal val hashedReifiersRead: (String, org.eclipse.rdf4j.model.Triple) -> Unit = hashedReifiers::read

    /** Forgets what this object knows about hashed reifiers, as a new process wrapping the same store would (for tests). */
    internal fun forgetHashedReifiers() = hashedReifiers.forget()

    internal fun resolveHashedReifiers(
        conn: RepositoryConnection,
        ids: Set<String>,
        obj: TripleTerm?,
    ): Map<String, org.eclipse.rdf4j.model.Triple> {
        val resolved = HashMap<String, org.eclipse.rdf4j.model.Triple>()
        val reclaimed = hashedReifiers.lookup(ids, resolved)
        if (resolved.size == ids.size) return resolved
        if (obj != null) {
            val named: (String, org.eclipse.rdf4j.model.Triple) -> Unit = { id, triple ->
                if (id in ids && id !in resolved) {
                    resolved[id] = triple
                    hashedReifiers.read(id, triple)
                }
            }
            Rdf4jTerms.forEachHashedReifier(Rdf4jTerms.toRdf4jValue(obj), sink = named)
            if (resolved.isNotEmpty()) Rdf4jTerms.forEachHashedReifier(Rdf4jTerms.toRdf4jStarValue(obj, resolved), sink = named)
            if (resolved.size == ids.size) return resolved
        }
        if (!tripleValuesPossible()) return resolved
        val inTransaction = txConnection.get() != null
        val hasSnapshot = readSnapshotStamp.get() != null
        if (reclaimed.all { it in resolved } && hashedReifiers.covers(inTransaction, includeCommitted = !hasSnapshot)) return resolved
        val found = hashedReifiers.rebuild(inTransaction, controlled = trackQuotedSubjects && !hasSnapshot) { index ->
            conn.getStatements(null, null, null, false).use { result ->
                for (statement in result) {
                    if (statement.subject is org.eclipse.rdf4j.model.Triple || statement.`object` is org.eclipse.rdf4j.model.Triple) index(statement)
                }
            }
        }
        for (id in ids) if (id !in resolved) found[id]?.let { resolved[id] = it }
        return resolved
    }

    /** Highest quoted-subject level written by the current thread's outermost transaction, if any. */
    private val quotedWrittenInTransaction = ThreadLocal<QuotedLevel?>()

    internal fun noteQuotedWrite(level: QuotedLevel) {
        if (nativeBase || level == QuotedLevel.NONE) return
        tripleValuesMayExist = true
        if (level == QuotedLevel.UNKNOWN) hashedReifiers.invalidate()
        quotedScanInTransaction.get()?.let { cached ->
            if (level == QuotedLevel.UNKNOWN) quotedScanInTransaction.remove()
            else if (level.ordinal > cached.ordinal) quotedScanInTransaction.set(level)
        }
        val previous = quotedWrittenInTransaction.get()
        if (previous == null) quotedWritersInFlight.incrementAndGet()
        if (previous == null || level.ordinal > previous.ordinal) quotedWrittenInTransaction.set(level)
        raiseQuoted(level)
    }

    private fun raiseQuoted(level: QuotedLevel) = synchronized(quotedLock) {
        quotedModifications.incrementAndGet()
        if (level.ordinal > quotedState.ordinal) quotedState = level
    }

    internal fun quotedSubjects(conn: RepositoryConnection): QuotedLevel {
        val state = quotedState
        val snapshot = readSnapshotStamp.get()
        if (!trackQuotedSubjects || (state != QuotedLevel.UNKNOWN && (snapshot == null || snapshot == committedStamp))) return state
        val inTransaction = txConnection.get() != null
        if (inTransaction) quotedScanInTransaction.get()?.let { return it }
        val start = quotedModifications.get()
        var level = QuotedLevel.NONE
        conn.getStatements(null, null, null, false).use { result ->
            for (statement in result) {
                val found = Rdf4jTerms.quotedLevel(statement.subject, statement.`object`)
                if (found.ordinal > level.ordinal) level = found
                if (level == QuotedLevel.NESTED) break
            }
        }
        if (inTransaction) {
            quotedScanInTransaction.set(level)
        } else {
            synchronized(quotedLock) {
                if (quotedModifications.get() == start && quotedWritersInFlight.get() == 0 && quotedState == QuotedLevel.UNKNOWN) {
                    quotedState = level
                }
            }
        }
        return level
    }

    internal fun tripleValuesPossible(): Boolean = starCapable && (!trackQuotedSubjects || tripleValuesMayExist)

    private val stamps = java.util.concurrent.atomic.AtomicLong()
    @Volatile private var committedStamp = 0L
    private val commitsInFlight = java.util.concurrent.atomic.AtomicInteger()
    private class PrivateStamp(val value: Long, val committed: Long)
    private val privateStamp = ThreadLocal<PrivateStamp?>()
    private val readSnapshotStamp = ThreadLocal<Long?>()

    internal val versioned: Boolean get() = trackQuotedSubjects && !inference

    internal fun modificationStamp(): Long {
        check(!closed.get()) { "Repository is closed" }
        readSnapshotStamp.get()?.let { return it }
        val committed = committedStamp
        if (commitsInFlight.get() != 0 || committedStamp != committed) return stamps.incrementAndGet()
        val own = privateStamp.get() ?: return committed
        if (own.committed == committed) return own.value
        return PrivateStamp(stamps.incrementAndGet(), committed).also(privateStamp::set).value
    }

    private fun noteWrite() {
        privateStamp.set(PrivateStamp(stamps.incrementAndGet(), committedStamp))
    }

    internal fun <T> withWriteConnection(block: (RepositoryConnection) -> T): T {
        check((readOnlyDepth.get() ?: 0) == 0) { "Cannot write inside a read transaction" }
        var result: Any? = null
        runInTransaction(false) {
            try {
                result = withConnection(block)
            } finally {
                noteWrite()
            }
        }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    internal fun <T> withConnection(block: (RepositoryConnection) -> T): T {
        check(!closed.get()) { "Repository is closed" }
        val tx = txConnection.get()
        return if (tx != null) block(tx) else repository.connection.use { block(it) }
    }

    internal fun getRdf4jRepository(): Repository = repository

    public companion object {
        public fun MemoryRepository(): Rdf4jRepository {
            val repository = SailRepository(kastorMemoryStore())
            repository.init()
            return Rdf4jRepository(repository).withVariant("memory")
        }

        public fun NativeRepository(location: String): Rdf4jRepository {
            val repository = SailRepository(kastorNativeStore(location))
            repository.init()
            return Rdf4jRepository(repository).withVariant("native")
        }

        /**
         * In-memory store with RDF-star explicitly enabled.
         */
        public fun MemoryStarRepository(): Rdf4jRepository {
            val repository = SailRepository(kastorMemoryStore())
            repository.init()
            return Rdf4jRepository(repository).withVariant("memory-star")
        }

        /**
         * Native (persistent) store; alias of [NativeRepository]. RDF4J's `NativeStore` cannot store
         * RDF-star triple terms, so this variant does not advertise them.
         */
        public fun NativeStarRepository(location: String): Rdf4jRepository {
            val repository = SailRepository(kastorNativeStore(location))
            repository.init()
            return Rdf4jRepository(repository).withVariant("native-star")
        }

        /**
         * In-memory store wrapped with [SchemaCachingRDFSInferencer] so that RDFS
         * entailment is materialized at query time.
         */
        public fun MemoryRdfsRepository(): Rdf4jRepository {
            val repository = SailRepository(SchemaCachingRDFSInferencer(kastorMemoryStore()))
            repository.init()
            return Rdf4jRepository(repository, true).withVariant("memory-rdfs")
        }

        /**
         * Native (persistent) store wrapped with [SchemaCachingRDFSInferencer].
         */
        public fun NativeRdfsRepository(location: String): Rdf4jRepository {
            val repository = SailRepository(SchemaCachingRDFSInferencer(kastorNativeStore(location)))
            repository.init()
            return Rdf4jRepository(repository, true).withVariant("native-rdfs")
        }

        /**
         * In-memory [ShaclSail] that validates writes against shapes loaded into the
         * `RDF4J.SHACL_SHAPE_GRAPH` named graph.
         */
        public fun MemoryShaclRepository(): Rdf4jRepository {
            val repository = SailRepository(ShaclSail(kastorMemoryStore()))
            repository.init()
            return Rdf4jRepository(repository).withVariant("memory-shacl")
        }

        /**
         * Native (persistent) [ShaclSail] backed by [NativeStore].
         */
        public fun NativeShaclRepository(location: String): Rdf4jRepository {
            val repository = SailRepository(ShaclSail(kastorNativeStore(location)))
            repository.init()
            return Rdf4jRepository(repository).withVariant("native-shacl")
        }

        /** Default of [constructReifiesWindow]: bounds the memory of a streamed `CONSTRUCT` to this many triples. */
        internal const val DEFAULT_CONSTRUCT_REIFIES_WINDOW: Int = 65_536
    }

    @Volatile private var foreignBlankContexts = false

    internal val holdsNoBlankContexts: Boolean get() = trackQuotedSubjects && !foreignBlankContexts

    private var variantId: String? = null

    internal fun withVariant(id: String): Rdf4jRepository = also {
        variantId = id
        synchronized(quotedLock) {
            trackQuotedSubjects = true
            if (quotedState == QuotedLevel.UNKNOWN) quotedState = QuotedLevel.NONE
        }
        hashedReifiers.trust()
        if (nativeBase) foreignBlankContexts = repository.connection.use { conn -> !conn.isEmpty && blankContextsOf(conn).isNotEmpty() }
    }

    private val valueFactory: ValueFactory = SimpleValueFactory.getInstance()
    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)

    public override val defaultGraph: RdfGraph get() = graphHandle(null)

    internal fun graphHandle(context: org.eclipse.rdf4j.model.Resource?): Rdf4jGraph =
        if (versioned) Rdf4jVersionedGraph(this, context) else Rdf4jGraph(this, context)

    public override fun getGraph(name: Iri): RdfGraph = graphHandle(valueFactory.createIRI(name.value))

    public override fun hasGraph(name: Iri): Boolean = withConnection { conn ->
        conn.hasStatement(null, null, null, false, valueFactory.createIRI(name.value))
    }

    public override fun listGraphs(): List<Iri> = withConnection { conn -> iriContexts(conn).map { Iri(it.stringValue()) } }

    public override fun createGraph(name: Iri): RdfGraph = getGraph(name)

    public override fun removeGraph(name: Iri): Boolean = withWriteConnection { conn ->
        val context = valueFactory.createIRI(name.value)
        val had = conn.hasStatement(null, null, null, false, context)
        conn.remove(null as org.eclipse.rdf4j.model.Resource?, null as IRI?, null as org.eclipse.rdf4j.model.Value?, context)
        had
    }

    public override fun editDefaultGraph(): MutableRdfGraph = defaultGraph as MutableRdfGraph

    public override fun editGraph(name: Iri): MutableRdfGraph = getGraph(name) as MutableRdfGraph

    public override fun select(query: SparqlSelect): SparqlQueryResult = withSelectRows(query) { Rdf4jResultSet(it.toList()) }

    public override fun <T> withSelectRows(query: SparqlSelect, consume: (Sequence<BindingSet>) -> T): T =
        executeSelectRows(query, consume)

    public override fun <T> withConstructTriples(query: SparqlConstruct, consume: (Sequence<RdfTriple>) -> T): T =
        executeConstructTriples(query, consume)

    @Volatile internal var constructReifiesWindow: Int = DEFAULT_CONSTRUCT_REIFIES_WINDOW

    public override fun <T> withSelectRows(
        query: SparqlSelect,
        bindings: Map<String, RdfTerm>,
        timeout: java.time.Duration,
        consume: (Sequence<BindingSet>) -> T,
    ): T = executeSelectRowsWithBindings(query, bindings, timeout, consume)

    internal val sandboxCapable: Boolean = Rdf4jQuerySandbox.evaluatesSandboxed(repository)

    private class ContextList(val stamp: Long, val contexts: Set<IRI>)
    @Volatile private var committedContexts: ContextList? = null
    private val transactionContexts = ThreadLocal<ContextList?>()
    private val transactionStartStamp = ThreadLocal<Long?>()

    internal fun iriContexts(conn: RepositoryConnection, reuse: Boolean = true): Set<IRI> {
        if (!trackQuotedSubjects || !reuse) return enumerateIriContextsOf(conn)
        val stamp = modificationStamp()
        val shared = txConnection.get() == null ||
            (transactionStartStamp.get() == stamp && (readSnapshotStamp.get() == null || stamp == committedStamp))
        val known = if (shared) committedContexts else transactionContexts.get()
        if (known != null && known.stamp == stamp) return known.contexts
        val current = ContextList(stamp, java.util.Collections.unmodifiableSet(enumerateIriContextsOf(conn)))
        if (shared) committedContexts = current else transactionContexts.set(current)
        return current.contexts
    }

    public override fun ask(query: SparqlAsk): Boolean = executeAsk(query)

    public override fun construct(query: SparqlConstruct): Sequence<RdfTriple> = executeConstruct(query)

    public override fun describe(query: SparqlDescribe): Sequence<RdfTriple> = executeDescribe(query)

    public override fun update(query: UpdateQuery): Unit = executeUpdate(query)

    /** Test seam: runs on the committing thread between the first change of the committed stamp and `commit()`. */
    @Volatile internal var beforeCommit: (() -> Unit)? = null

    public override fun transaction(operations: RdfRepository.() -> Unit): Unit = runInTransaction(false, operations)

    public override fun readTransaction(operations: RdfRepository.() -> Unit): Unit = runInTransaction(true, operations)

    private fun runInTransaction(read: Boolean, operations: RdfRepository.() -> Unit) {
        check(!closed.get()) { "Repository is closed" }
        val prevReadDepth = readOnlyDepth.get() ?: 0
        check(read || prevReadDepth == 0) { "Cannot write inside a read transaction" }
        if (txConnection.get() != null) {
            if (!read) { operations(this); return }
            readOnlyDepth.set(prevReadDepth + 1)
            try { operations(this) } finally { if (prevReadDepth == 0) readOnlyDepth.remove() else readOnlyDepth.set(prevReadDepth) }
            return
        }
        repository.connection.use { conn ->
            txConnection.set(conn)
            if (read) readOnlyDepth.set(1)
            try {
                if (read) readSnapshotStamp.set(beginReadSnapshot(conn, inference, ::modificationStamp, stamps::incrementAndGet))
                else conn.begin()
                if (trackQuotedSubjects) transactionStartStamp.set(modificationStamp())
                operations(this)
                if (privateStamp.get() != null) {
                    commitsInFlight.incrementAndGet()
                    committedStamp = stamps.incrementAndGet()
                    try {
                        beforeCommit?.invoke()
                        conn.commit()
                    } finally {
                        committedStamp = stamps.incrementAndGet()
                        commitsInFlight.decrementAndGet()
                    }
                } else {
                    conn.commit()
                }
            } catch (e: Throwable) {
                try {
                    if (conn.isActive) conn.rollback()
                } catch (rollbackFailure: Throwable) {
                    if (rollbackFailure !== e) e.addSuppressed(rollbackFailure)
                } finally {
                    if (privateStamp.get() != null) committedStamp = stamps.incrementAndGet()
                }
                throw e
            } finally {
                txConnection.remove()
                readOnlyDepth.remove()
                readSnapshotStamp.remove()
                privateStamp.remove()
                transactionStartStamp.remove()
                transactionContexts.remove()
                quotedScanInTransaction.remove()
                quotedWrittenInTransaction.get()?.let { level ->
                    quotedWrittenInTransaction.remove()
                    raiseQuoted(level)
                    if (level == QuotedLevel.UNKNOWN) hashedReifiers.invalidate()
                    quotedWritersInFlight.decrementAndGet()
                }
                hashedReifiers.transactionEnded()
            }
        }
    }

    public override fun clear(): Boolean = withWriteConnection { conn ->
        val wasEmpty = conn.isEmpty
        conn.clear()
        !wasEmpty
    }

    public override fun isClosed(): Boolean = closed.get() || !repository.isInitialized

    public override fun getCapabilities(): ProviderCapabilities = Rdf4jProvider().getCapabilities(
        variantId ?: run {
            val sail = (repository as? SailRepository)?.sail
            val base = if (generateSequence(sail) { (it as? org.eclipse.rdf4j.sail.helpers.SailWrapper)?.baseSail }.any { it is NativeStore }) "native" else "memory"
            when {
                inference -> "$base-rdfs"
                sail is ShaclSail -> "$base-shacl"
                else -> base
            }
        }
    )

    private val storeClosed = java.util.concurrent.CountDownLatch(1)

    public override fun close() {
        check(txConnection.get() == null) { "Cannot close inside a transaction" }
        if (!closed.compareAndSet(false, true)) {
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
            return
        }
        try {
            repository.shutDown()
        } finally {
            storeClosed.countDown()
        }
    }
}
