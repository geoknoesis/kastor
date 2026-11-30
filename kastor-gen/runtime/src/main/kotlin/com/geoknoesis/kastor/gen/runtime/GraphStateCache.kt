// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.runtime

import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.VersionedRdfGraph
import java.lang.ref.Reference
import java.lang.ref.SoftReference
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicIntegerArray
import java.util.concurrent.locks.ReentrantLock

/**
 * Bounded cache of a state derived from the content of data graphs (for example a SHACL engine's own copy of the
 * data), shared by the validation adapters. The state of a graph is rebuilt only when the graph is new to the cache
 * or its content changed.
 *
 * - **Stamped graphs** ([VersionedRdfGraph]): O(1) while the caller's stamp matches; on stamp change, reads once and
 *   compares content digest (keeping the state on unrelated repository writes).
 * - **Unstamped graphs**: reads once per [use] block and hashes every triple, unless [Settings.assumeImmutable] is set
 *   (or validations are grouped inside one [use] block via `validateAll`).
 * - **Handle vs. content identity**: handle equality applies only to [VersionedRdfGraph], [HandleEqualGraph], or
 *   `com.geoknoesis.kastor.rdf.*` graphs overriding `equals`/`hashCode`; all others match by instance or content.
 *   Graph `equals`/`hashCode` and reads never run while a cache lock is held.
 * - **Transactions & single-flight**: transaction-private stamps ([TransactionScopedGraph] or
 *   [Settings.transactionPrivate]) never pollute shared entries. Stamped reloads are single-flight per stamp, bounded
 *   by [Settings.loadWaitMillis].
 * - **Bounds**: at most [maxEntries] cached generations plus [Settings.maxTemporaryStates] temporary entries; idle
 *   entries (preferring GC'd handles, then LRU) are evicted outside the lock, and orphaned entries are swept on access.
 *
 * @param S the cached state.
 * @param maxEntries maximum number of cached states (at least 1).
 * @param exclusive true when a state supports one user at a time (runs [use] under entry lock and allows in-place
 *   updates); false for concurrent readers with generational release.
 * @param load builds the state for a snapshot of a graph's triples; must not read the data graph.
 * @param release releases a state.
 * @param owner name used in error messages.
 * @param settings optional behaviour, see [Settings].
 * @param native optional loader for graphs snapshotted in their provider's own representation.
 */
@KastorGenInternalApi
public class GraphStateCache<S : Any>(
    public val maxEntries: Int,
    private val exclusive: Boolean,
    private val load: (triples: List<RdfTriple>, previous: S?) -> S,
    private val release: (S) -> Unit,
    private val owner: String,
    private val settings: Settings,
    private val native: NativeLoader<S>?,
) : AutoCloseable {

    /** A cache with the given [Settings] and no native loader. */
    public constructor(
        maxEntries: Int,
        exclusive: Boolean,
        load: (triples: List<RdfTriple>, previous: S?) -> S,
        release: (S) -> Unit,
        owner: String = "GraphStateCache",
        settings: Settings = Settings(),
    ) : this(maxEntries, exclusive, load, release, owner, settings, null)

    /** Optional behaviour of a [GraphStateCache]. */
    @KastorGenInternalApi
    public class Settings @JvmOverloads public constructor(
        public val assumeImmutable: Boolean = false,
        public val maxTemporaryStates: Int? = null,
        public val temporaryWaitMillis: Long = DEFAULT_TEMPORARY_WAIT_MILLIS,
        public val orphanIdleMillis: Long = DEFAULT_ORPHAN_IDLE_MILLIS,
        public val overflowWaitMillis: Long? = DEFAULT_OVERFLOW_WAIT_MILLIS,
        public val loadWaitMillis: Long = DEFAULT_LOAD_WAIT_MILLIS,
        public val transactionPrivate: ((VersionedRdfGraph) -> Boolean)? = null,
        public val probe: Probe? = null,
    ) {
        init {
            require(maxTemporaryStates == null || maxTemporaryStates >= 0) { "maxTemporaryStates must not be negative, got $maxTemporaryStates" }
            require(temporaryWaitMillis >= 0) { "temporaryWaitMillis must not be negative, got $temporaryWaitMillis" }
            require(orphanIdleMillis >= 0) { "orphanIdleMillis must not be negative, got $orphanIdleMillis" }
            require(overflowWaitMillis == null || overflowWaitMillis >= 0) { "overflowWaitMillis must not be negative, got $overflowWaitMillis" }
            require(loadWaitMillis >= 0) { "loadWaitMillis must not be negative, got $loadWaitMillis" }
        }

        @KastorGenInternalApi
        public companion object {
            public const val DEFAULT_TEMPORARY_WAIT_MILLIS: Long = 10_000
            public const val DEFAULT_ORPHAN_IDLE_MILLIS: Long = 60_000
            public const val DEFAULT_OVERFLOW_WAIT_MILLIS: Long = 250
            public const val DEFAULT_LOAD_WAIT_MILLIS: Long = 2_000
        }
    }

    /** What a [Probe] is told. */
    @KastorGenInternalApi
    public enum class Event {
        GRAPH_READ,
        DIGEST,
        LOAD,
        STAMP_REFRESH,
        TEMPORARY,
        OVERFLOW,
        LOAD_WAIT,
        SLOT_WAIT,
    }

    /** Observer of cache events, for tests and diagnostics. */
    @KastorGenInternalApi
    public fun interface Probe {
        public fun on(event: Event)
    }

    /** Loads graphs from a snapshot in their provider's own representation. */
    @KastorGenInternalApi
    public interface NativeLoader<S : Any> {
        public fun snapshot(graph: RdfGraph): Any?
        public fun encode(snapshot: Any): Iterable<String>
        public fun load(snapshot: Any, previous: S?): S
    }

    init {
        require(maxEntries >= 1) { "maxEntries must be at least 1, got $maxEntries" }
    }

    private val maxTemporaries: Int = settings.maxTemporaryStates ?: maxEntries
    private val orphanIdleNanos: Long = TimeUnit.MILLISECONDS.toNanos(settings.orphanIdleMillis)
    private val lock = ReentrantLock()
    private val stateFreed = lock.newCondition()
    private val entries = ArrayList<CacheEntry<S>>()
    private var closed = false
    private var useCounter = 0L
    private var temporariesInUse = 0
    private val counts = AtomicIntegerArray(Event.entries.size)
    private val io = GraphSnapshotIO(load, native, ::signal)

    /** Test hook: clock of the idle time of orphaned entries (nanoseconds). */
    @Volatile internal var clock: () -> Long = System::nanoTime

    /** Test hook: the reference kept to a handle. */
    @Volatile internal var referenceFactory: (graph: RdfGraph, equal: Boolean) -> Reference<RdfGraph> =
        { graph, equal -> if (equal) SoftReference(graph) else WeakReference(graph) }

    private fun signal(event: Event) {
        counts.incrementAndGet(event.ordinal)
        settings.probe?.on(event)
    }

    /** Test hook: how often [event] occurred. */
    internal fun count(event: Event): Int = counts.get(event.ordinal)

    /** Test hook: number of states built so far (including rebuilds). */
    internal val loadCount: Int get() = count(Event.LOAD)

    /** Test hook: number of content digests computed so far. */
    internal val digestCount: Int get() = count(Event.DIGEST)

    /** Test hook: number of [use] calls served by a temporary state because every cached entry was in use. */
    internal val temporaryCount: Int get() = count(Event.TEMPORARY)

    /** Number of cached states. */
    public val size: Int
        get() {
            val dead = ArrayList<CacheEntry<S>>()
            val count = locked {
                GraphStateCacheEntries.sweepOrphaned(entries, orphanIdleNanos, clock, dead)
                entries.size
            }
            GraphStateCacheEntries.releaseAll(dead, rethrow = false, release = release, logFailure = ::logReleaseFailure)
            return count
        }

    private inline fun <T> locked(action: () -> T): T {
        lock.lock()
        try {
            return action()
        } finally {
            lock.unlock()
        }
    }

    private fun transactionPrivate(graph: VersionedRdfGraph): Boolean =
        try {
            val custom = settings.transactionPrivate
            if (custom != null) custom(graph) else graph is TransactionScopedGraph && graph.isStampTransactionPrivate
        } catch (e: Exception) {
            System.getLogger(GraphStateCache::class.java.name)
                .log(System.Logger.Level.WARNING, "The transaction-private predicate failed; treating the stamp as private", e)
            true
        }

    /**
     * Runs [block] with the state of [data], building it first when [data] is new or changed.
     *
     * @throws IllegalStateException when the cache is closed
     * @throws GraphStateCacheSaturatedException when strict saturation timeout expires
     * @throws GraphStateCacheInterruptedException when interrupted while waiting
     */
    public fun <R> use(data: RdfGraph, block: (S) -> R): R {
        val handleEqual = HandleEquality.of(data)
        val hash = if (handleEqual) data.hashCode() else 0
        val (stamp, ownTransaction) = readStampAndScope(data, handleEqual, hash)
        var snapshot: GraphSnapshot? = null
        var digest: GraphDigest? = null
        var trusted = false
        var pinned: CacheEntry<S>? = null
        var flight: LoadFlight? = null
        try {
            if (ownTransaction) {
                snapshot = io.read(data)
                digest = io.digestOf(snapshot)
                val committed = pin(data, handleEqual, hash, null, PinMode.LOADED)
                if (committed != null) {
                    if (committed.loaded?.digest == digest) pinned = committed else unpin(committed)
                }
                if (pinned == null) pinned = pin(data, handleEqual, hash, null, PinMode.DETACHED)
            } else {
                if (stamp == null && settings.assumeImmutable) {
                    pinned = pin(data, handleEqual, hash, null, PinMode.LOADED)
                    trusted = pinned != null
                }
                if (pinned == null) {
                    if (stamp == null) {
                        snapshot = io.read(data)
                        digest = io.digestOf(snapshot)
                    }
                    pinned = pin(data, handleEqual, hash, digest, PinMode.SHARED)
                }
            }
            var solo = false
            while (true) {
                val entry: CacheEntry<S> = pinned ?: error("no entry was pinned")
                val peek = entry.loaded
                if (snapshot == null && (peek == null || !(trusted || peek.isFor(stamp, digest, ownTransaction)))) {
                    if (stamp != null && !solo && !entry.temporary) {
                        val ownStamp: Long = stamp
                        val inFlight = locked {
                            entry.flight ?: LoadFlight(ownStamp).also {
                                entry.flight = it
                                flight = it
                            }
                        }
                        if (inFlight !== flight) {
                            if (inFlight.stamp == ownStamp && awaitFlight(inFlight)) continue
                            solo = true
                        }
                    }
                    snapshot = io.read(data)
                    digest = io.digestOf(snapshot)
                    trusted = false
                }
                val result = runWithEntry(entry, stamp, digest, snapshot, trusted, ownTransaction, flight, block)
                flight = null
                if (result.executed) {
                    @Suppress("UNCHECKED_CAST")
                    return result.value as R
                }
                if (ownTransaction && !entry.temporary) {
                    pinned = null
                    unpin(entry)
                    pinned = pin(data, handleEqual, hash, null, PinMode.DETACHED)
                }
            }
        } finally {
            pinned?.let { entry ->
                flight?.let { endFlight(entry, it) }
                unpin(entry)
            }
        }
    }

    private fun readStampAndScope(data: RdfGraph, handleEqual: Boolean, hash: Int): Pair<Long?, Boolean> {
        if (data !is VersionedRdfGraph) return null to false
        val stamp =
            try {
                data.modificationStamp
            } catch (failure: Exception) {
                try {
                    pin(data, handleEqual, hash, null, PinMode.DISCARD)
                } catch (secondary: Exception) {
                    failure.addSuppressed(secondary)
                }
                throw failure
            }
        return stamp to transactionPrivate(data)
    }

    private fun <R> runWithEntry(
        entry: CacheEntry<S>,
        stamp: Long?,
        digest: GraphDigest?,
        snapshot: GraphSnapshot?,
        trusted: Boolean,
        ownTransaction: Boolean,
        flight: LoadFlight?,
        block: (S) -> R,
    ): RunOutcome {
        if (exclusive) {
            synchronized(entry) {
                val state =
                    try {
                        ensure(entry, stamp, digest, snapshot, trusted, ownTransaction)
                    } finally {
                        flight?.let { endFlight(entry, it) }
                    }
                if (state != null) return RunOutcome(true, block(state.value))
            }
            return RunOutcome(false, null)
        }
        val state =
            try {
                synchronized(entry) {
                    ensure(entry, stamp, digest, snapshot, trusted, ownTransaction)?.also { it.retain() }
                }
            } finally {
                flight?.let { endFlight(entry, it) }
            }
        if (state == null) return RunOutcome(false, null)
        return try {
            RunOutcome(true, block(state.value))
        } finally {
            state.relinquish()?.let { GraphStateCacheEntries.releaseQuietly(it, release, ::logReleaseFailure) }
        }
    }

    private fun awaitFlight(flight: LoadFlight): Boolean {
        signal(Event.LOAD_WAIT)
        try {
            return flight.done.await(settings.loadWaitMillis, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            throw interrupted("the load of the same graph by another caller", e)
        }
    }

    private fun endFlight(entry: CacheEntry<S>, flight: LoadFlight) {
        locked {
            if (entry.flight === flight) entry.flight = null
        }
        flight.done.countDown()
    }

    private fun interrupted(what: String, cause: InterruptedException): GraphStateCacheInterruptedException {
        Thread.currentThread().interrupt()
        return GraphStateCacheInterruptedException("$owner: interrupted while waiting for $what", cause)
    }

    private fun ensure(
        entry: CacheEntry<S>,
        stamp: Long?,
        digest: GraphDigest?,
        snapshot: GraphSnapshot?,
        trusted: Boolean,
        byContent: Boolean,
    ): CachedGraphState<S>? {
        val current = entry.loaded
        if (current != null && (trusted || current.isFor(stamp, digest, byContent))) return current.state
        if (snapshot == null || digest == null) return null
        if (byContent && !entry.temporary) return null
        if (current != null && stamp != null && current.stamps != null && current.digest == digest) {
            entry.loaded = current.alsoFor(stamp)
            signal(Event.STAMP_REFRESH)
            return current.state
        }
        val previous = if (exclusive) current?.state?.value else null
        val state = io.build(snapshot, previous)
        val generation = if (current?.state?.value === state) current.state else CachedGraphState(state)
        entry.loaded = LoadedState(generation, if (stamp != null && !byContent) longArrayOf(stamp) else null, digest)
        signal(Event.LOAD)
        if (current != null && current.state !== generation) {
            current.state.retire()?.let { GraphStateCacheEntries.releaseQuietly(it, release, ::logReleaseFailure) }
        }
        return generation
    }

    /** Pins the entry of [data] according to [mode]; null when [mode] found (or wanted) none. */
    private fun pin(data: RdfGraph, handleEqual: Boolean, hash: Int, digest: GraphDigest?, mode: PinMode): CacheEntry<S>? {
        var verified: CacheEntry<S>? = null
        var verifiedRef: HandleRef? = null
        var rejected: HashSet<CacheEntry<S>>? = null
        var deadline = Long.MIN_VALUE
        while (true) {
            val evicted = ArrayList<CacheEntry<S>>()
            var candidates: List<Triple<CacheEntry<S>, HandleRef, RdfGraph>>? = null
            var pinned: CacheEntry<S>? = null
            var miss = false
            var event: Event? = null
            lock.lock()
            try {
                check(!closed) { "$owner has been closed" }
                GraphStateCacheEntries.sweepOrphaned(entries, orphanIdleNanos, clock, evicted)
                var found: CacheEntry<S>? = null
                if (mode != PinMode.DETACHED) {
                    found = entries.firstOrNull { e -> e.handles.any { it.reference.get() === data } }
                    if (found == null) found = verified?.takeIf { !it.retired }
                    if (found == null && handleEqual) {
                        candidates = GraphStateCacheEntries.handleCandidates(entries, data, hash, rejected).takeIf { it.isNotEmpty() }
                    }
                }
                if (candidates == null) {
                    val outcome = resolveUnderLock(found, digest, mode, deadline, evicted)
                    found = outcome.entry
                    miss = outcome.miss
                    event = outcome.event
                    deadline = outcome.deadline
                    if (found != null) {
                        GraphStateCacheEntries.rememberHandle(
                            entry = found,
                            data = data,
                            handleEqual = handleEqual,
                            hash = hash,
                            created = outcome.created,
                            byHandle = outcome.byHandle,
                            verifiedRef = verifiedRef,
                            assumeImmutable = settings.assumeImmutable,
                            referenceFactory = referenceFactory,
                        )
                        found.lastUsed = ++useCounter
                        found.lastUsedNanos = clock()
                        found.users++
                        pinned = found
                    }
                }
            } finally {
                lock.unlock()
                GraphStateCacheEntries.releaseAll(evicted, rethrow = false, release = release, logFailure = ::logReleaseFailure)
            }
            event?.let(::signal)
            if (pinned != null) return pinned
            if (miss) return null
            candidates?.let { list ->
                val match = list.firstOrNull { (_, _, handle) -> handle == data }
                if (match != null) {
                    verified = match.first
                    verifiedRef = match.second
                } else {
                    val set = rejected ?: HashSet<CacheEntry<S>>().also { rejected = it }
                    list.forEach { set += it.first }
                }
            }
        }
    }

    private fun resolveUnderLock(
        initial: CacheEntry<S>?,
        digest: GraphDigest?,
        mode: PinMode,
        initialDeadline: Long,
        evicted: MutableList<CacheEntry<S>>,
    ): PinOutcome<S> {
        var found = initial
        val byHandle = found != null
        var created = false
        var miss = false
        var event: Event? = null
        var deadline = initialDeadline
        when (mode) {
            PinMode.DISCARD -> {
                if (found != null) {
                    entries.remove(found)
                    found.retired = true
                    if (found.users == 0) evicted += found
                    found = null
                }
                miss = true
            }
            PinMode.LOADED -> {
                if (found?.loaded == null) {
                    found = null
                    miss = true
                }
            }
            PinMode.SHARED, PinMode.DETACHED -> {
                if (found == null && digest != null) {
                    found = entries.firstOrNull { !it.stamped && it.loaded?.digest == digest }
                }
                if (found == null && mode == PinMode.SHARED) {
                    if (entries.size >= maxEntries) {
                        val victim = GraphStateCacheEntries.selectEvictionVictim(entries)
                        if (victim != null) {
                            entries.remove(victim)
                            victim.retired = true
                            evicted += victim
                        }
                    }
                    if (entries.size < maxEntries) {
                        found = CacheEntry<S>(temporary = false, counted = false).also { entries += it }
                        created = true
                    }
                }
                if (found == null) {
                    val temp = acquireTemporaryOrWait(mode, deadline)
                    found = temp.first
                    event = temp.second
                    deadline = temp.third
                }
            }
        }
        return PinOutcome(found, created, byHandle, miss, event, deadline)
    }

    private fun acquireTemporaryOrWait(mode: PinMode, currentDeadline: Long): Triple<CacheEntry<S>?, Event?, Long> {
        val overflowWait = settings.overflowWaitMillis
        if (temporariesInUse < maxTemporaries) {
            temporariesInUse++
            return Triple(CacheEntry(temporary = true, counted = true), Event.TEMPORARY, currentDeadline)
        }
        if (mode == PinMode.DETACHED && overflowWait != null) {
            return Triple(CacheEntry(temporary = true, counted = false), Event.OVERFLOW, currentDeadline)
        }
        val now = System.nanoTime()
        val deadline =
            if (currentDeadline == Long.MIN_VALUE) {
                now + TimeUnit.MILLISECONDS.toNanos(overflowWait ?: settings.temporaryWaitMillis)
            } else {
                currentDeadline
            }
        val remaining = deadline - now
        if (remaining > 0) {
            signal(Event.SLOT_WAIT)
            try {
                stateFreed.awaitNanos(remaining)
            } catch (e: InterruptedException) {
                throw interrupted("a free state", e)
            }
            return Triple(null, null, deadline)
        }
        if (overflowWait != null) {
            return Triple(CacheEntry(temporary = true, counted = false), Event.OVERFLOW, deadline)
        }
        throw GraphStateCacheSaturatedException(
            io.saturatedMessage(owner, maxEntries, maxTemporaries, settings.temporaryWaitMillis),
        )
    }

    private fun unpin(entry: CacheEntry<S>) {
        val holdsTemporarySlot = entry.temporary && entry.counted
        val shouldRelease = locked {
            entry.users--
            val idle = entry.users == 0
            if (idle && !holdsTemporarySlot) stateFreed.signalAll()
            idle && (entry.retired || entry.temporary)
        }
        try {
            if (shouldRelease) {
                GraphStateCacheEntries.releaseAll(listOf(entry), rethrow = false, release = release, logFailure = ::logReleaseFailure)
            }
        } finally {
            if (holdsTemporarySlot && shouldRelease) {
                locked {
                    temporariesInUse--
                    stateFreed.signalAll()
                }
            }
        }
    }

    private fun logReleaseFailure(e: Throwable) {
        System.getLogger(GraphStateCache::class.java.name)
            .log(System.Logger.Level.WARNING, "Failed to release a cached validation state", e)
    }

    /** Releases every cached state; further [use] calls throw [IllegalStateException]. */
    override fun close() {
        val idle = locked {
            closed = true
            val all = entries.toList()
            entries.clear()
            all.forEach { it.retired = true }
            stateFreed.signalAll()
            all.filter { it.users == 0 }
        }
        GraphStateCacheEntries.releaseAll(idle, rethrow = true, release = release, logFailure = ::logReleaseFailure)
    }

    @KastorGenInternalApi
    public companion object {
        /** Test hook: receives the warnings of [configuredMaxEntries] instead of the logger. */
        internal var warningSink: ((String) -> Unit)?
            get() = GraphStateCacheSettingsParser.warningSink
            set(value) {
                GraphStateCacheSettingsParser.warningSink = value
            }

        /** Test hook: forgets which invalid settings were already reported. */
        internal fun resetReportedSettings() {
            GraphStateCacheSettingsParser.resetReportedSettings()
        }

        /**
         * The cache size configured with the system property [property]: a positive integer, else logs once and uses
         * [default].
         */
        @JvmStatic
        public fun configuredMaxEntries(property: String, default: Int): Int =
            GraphStateCacheSettingsParser.configuredMaxEntries(property, default, GraphStateCache::class.java.name)
    }
}
