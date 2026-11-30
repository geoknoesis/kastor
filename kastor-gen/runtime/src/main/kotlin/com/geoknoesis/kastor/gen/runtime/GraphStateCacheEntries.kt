// SPDX-License-Identifier: Apache-2.0
@file:OptIn(KastorGenInternalApi::class)

package com.geoknoesis.kastor.gen.runtime

import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.VersionedRdfGraph
import java.lang.ref.Reference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch

/** How many stamps are remembered for one state, and how many handles for one entry. */
internal const val MAX_CACHE_STAMPS: Int = 4
internal const val MAX_CACHE_HANDLES: Int = 8

/**
 * What a state was built from: the content [digest], and for a stamped graph the modification [stamps] that are
 * known to identify that content (the newest last; a few are kept, because the stamp of a store moves when any
 * of its graphs changes and threads read it at different times).
 */
internal class LoadedState<S : Any>(
    val state: CachedGraphState<S>,
    val stamps: LongArray?,
    val digest: GraphDigest,
) {
    fun isFor(stamp: Long?, digest: GraphDigest?, byContent: Boolean): Boolean =
        if (stamp != null && !byContent) stamps != null && stamp in stamps else this.digest == digest

    fun alsoFor(stamp: Long): LoadedState<S> {
        val known = stamps ?: LongArray(0)
        val kept =
            if (known.size >= MAX_CACHE_STAMPS) {
                known.copyOfRange(known.size - MAX_CACHE_STAMPS + 1, known.size)
            } else {
                known
            }
        return LoadedState(state, kept + stamp, digest)
    }
}

/** A handle an entry is found by. */
internal class HandleRef(val reference: Reference<RdfGraph>, val equal: Boolean, val hash: Int)

/** A load of a stamped graph that a caller is running; the callers with the same [stamp] wait for [done]. */
internal class LoadFlight(val stamp: Long) {
    val done: CountDownLatch = CountDownLatch(1)
}

internal class CacheEntry<S : Any>(val temporary: Boolean, val counted: Boolean) {
    // Guarded by the cache lock.

    /** The handles this entry is found by; more than one only under [GraphStateCache.Settings.assumeImmutable]. */
    var handles: List<HandleRef> = emptyList()

    /** Whether the graph has a modification stamp (the entry is then found by handle only). */
    var stamped: Boolean = false
    var lastUsed: Long = 0L
    var lastUsedNanos: Long = 0L
    var users: Int = 0
    var retired: Boolean = false
    var flight: LoadFlight? = null

    /** Written under this entry's monitor; read without it for the content lookup and the staleness peek. */
    @Volatile var loaded: LoadedState<S>? = null

    fun hasLiveHandle(): Boolean = handles.any { it.reference.get() != null }
}

/** The content of a graph as read by one caller: the triples, or a provider-native snapshot. */
internal class GraphSnapshot(val triples: List<RdfTriple>?, val native: Any?)

internal enum class PinMode {
    /** The entry of the graph: found by handle, then by content, else a new, a temporary or a private one. */
    SHARED,

    /** The entry found by handle, and only when it holds a state; nothing is created. */
    LOADED,

    /** A private, temporary state for a transaction; waits up to `temporaryWaitMillis` only without overflow. */
    DETACHED,

    /** Removes the entry found by handle (its state is released once nobody uses it); nothing is pinned. */
    DISCARD,
}

/** Entry eviction, handle-matching, orphan sweeping, and state release helpers for [GraphStateCache]. */
internal object GraphStateCacheEntries {
    /** Selects an idle entry to evict: prefers one with no live handle, then least recently used. */
    fun <S : Any> selectEvictionVictim(entries: List<CacheEntry<S>>): CacheEntry<S>? {
        val idle = entries.filter { it.users == 0 }
        return idle.filter { !it.hasLiveHandle() }.minByOrNull { it.lastUsed }
            ?: idle.minByOrNull { it.lastUsed }
    }

    /** Candidate collection holds the cache lock; actual handle equality is checked after unlocking. */
    fun <S : Any> handleCandidates(
        entries: List<CacheEntry<S>>,
        data: RdfGraph,
        hash: Int,
        rejected: Set<CacheEntry<S>>?,
    ): List<Triple<CacheEntry<S>, HandleRef, RdfGraph>> {
        val candidates = ArrayList<Triple<CacheEntry<S>, HandleRef, RdfGraph>>()
        for (entry in entries) {
            if (rejected?.contains(entry) == true) continue
            for (ref in entry.handles) {
                if (!ref.equal || ref.hash != hash) continue
                val handle = ref.reference.get() ?: continue
                if (handle.javaClass === data.javaClass) candidates += Triple(entry, ref, handle)
            }
        }
        return candidates
    }

    /** Refreshes handle metadata while the cache lock is held; never calls graph equality or reads graph content. */
    fun <S : Any> rememberHandle(
        entry: CacheEntry<S>,
        data: RdfGraph,
        handleEqual: Boolean,
        hash: Int,
        created: Boolean,
        byHandle: Boolean,
        verifiedRef: HandleRef?,
        assumeImmutable: Boolean,
        referenceFactory: (graph: RdfGraph, equal: Boolean) -> Reference<RdfGraph>,
    ) {
        if (entry.temporary || entry.handles.any { it.reference.get() === data }) return
        val live = entry.handles.filter { it.reference.get() != null }
        if (!created && live.isNotEmpty() && !byHandle && !assumeImmutable) return
        val fresh = HandleRef(referenceFactory(data, handleEqual), handleEqual, hash)
        if (created || live.isEmpty()) {
            entry.handles = listOf(fresh)
            if (created) entry.stamped = data is VersionedRdfGraph
        } else if (byHandle) {
            // Replace the equal handle that was compared with the most recently used one.
            entry.handles = (live.filter { it !== verifiedRef } + fresh).takeLast(MAX_CACHE_HANDLES)
        } else if (assumeImmutable) {
            // An immutable graph found by content may be found by this handle without another graph read.
            entry.handles = (live + fresh).takeLast(MAX_CACHE_HANDLES)
        }
    }

    /**
     * Removes the entries that can no longer be found by their handle and adds those that can be released now to
     * [released]; entries in use are released by their last user. Must be called while holding the cache lock.
     */
    fun <S : Any> sweepOrphaned(
        entries: MutableList<CacheEntry<S>>,
        orphanIdleNanos: Long,
        clock: () -> Long,
        released: MutableList<CacheEntry<S>>,
    ) {
        var now = 0L
        var timed = false
        val iterator = entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.handles.isEmpty() || entry.hasLiveHandle()) continue
            if (entry.users > 0) continue
            var drop = entry.stamped || entry.handles.any { it.equal } || entry.loaded == null
            if (!drop) {
                if (!timed) {
                    now = clock()
                    timed = true
                }
                drop = now - entry.lastUsedNanos >= orphanIdleNanos
            }
            if (drop) {
                iterator.remove()
                entry.retired = true
                released += entry
            }
        }
    }

    /** Releases the states of [released] entries; every entry is attempted even when a release throws. */
    fun <S : Any> releaseAll(
        released: List<CacheEntry<S>>,
        rethrow: Boolean,
        release: (S) -> Unit,
        logFailure: (Throwable) -> Unit,
    ) {
        var failure: Throwable? = null
        for (entry in released) {
            val state = synchronized(entry) { entry.loaded.also { entry.loaded = null } }?.state?.retire() ?: continue
            try {
                release(state)
            } catch (e: Throwable) {
                if (rethrow) {
                    failure?.addSuppressed(e) ?: run { failure = e }
                } else {
                    logFailure(e)
                }
            }
        }
        failure?.let { throw it }
    }

    fun <S : Any> releaseQuietly(
        state: S,
        release: (S) -> Unit,
        logFailure: (Throwable) -> Unit,
    ) {
        try {
            release(state)
        } catch (e: Throwable) {
            logFailure(e)
        }
    }
}

internal class RunOutcome(val executed: Boolean, val value: Any?)

internal class PinOutcome<S : Any>(
    val entry: CacheEntry<S>?,
    val created: Boolean,
    val byHandle: Boolean,
    val miss: Boolean,
    val event: GraphStateCache.Event?,
    val deadline: Long,
)

/** Snapshot reading, content digesting, state building, and error message helpers for [GraphStateCache]. */
internal class GraphSnapshotIO<S : Any>(
    private val load: (triples: List<RdfTriple>, previous: S?) -> S,
    private val native: GraphStateCache.NativeLoader<S>?,
    private val signal: (GraphStateCache.Event) -> Unit,
) {
    private val digester = GraphDigester()

    fun read(data: RdfGraph): GraphSnapshot {
        signal(GraphStateCache.Event.GRAPH_READ)
        val own = native?.snapshot(data)
        return if (own != null) GraphSnapshot(null, own) else GraphSnapshot(data.getTriples(), null)
    }

    fun digestOf(snapshot: GraphSnapshot): GraphDigest {
        val digest =
            if (snapshot.triples != null) {
                digester.digest(snapshot.triples)
            } else {
                digester.digestEncoded(checkNotNull(native).encode(checkNotNull(snapshot.native)))
            }
        signal(GraphStateCache.Event.DIGEST)
        return digest
    }

    fun build(snapshot: GraphSnapshot, previous: S?): S =
        if (snapshot.triples != null) {
            load(snapshot.triples, previous)
        } else {
            checkNotNull(native).load(checkNotNull(snapshot.native), previous)
        }
    fun saturatedMessage(owner: String, maxEntries: Int, maxTemporaries: Int, waitMillis: Long): String =
        "$owner is saturated: all $maxEntries cached states and all $maxTemporaries temporary states are in use and " +
            "none became free within $waitMillis ms. More than ${maxEntries + maxTemporaries} " +
            "distinct graphs are being used at the same time: raise the cache size (maxCachedGraphs), or reduce the " +
            "number of concurrent callers"
}

/** Parses and reports invalid system-property cache size configurations at most once per (property, value). */
internal object GraphStateCacheSettingsParser {
    private val reportedSettings: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile var warningSink: ((String) -> Unit)? = null

    fun resetReportedSettings() {
        reportedSettings.clear()
    }

    fun configuredMaxEntries(property: String, default: Int, loggerName: String): Int {
        val raw = System.getProperty(property) ?: return default
        val value = raw.trim().toIntOrNull()
        if (value != null && value >= 1) return value
        if (reportedSettings.add("$property=$raw")) {
            val message =
                "Ignoring the system property $property=\"$raw\": it must be a positive integer. Using the default, $default."
            val sink = warningSink
            if (sink != null) {
                sink(message)
            } else {
                System.getLogger(loggerName).log(System.Logger.Level.WARNING, message)
            }
        }
        return default
    }
}
