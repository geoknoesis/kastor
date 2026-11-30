// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfResource
import kotlin.math.sqrt
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/**
 * Exact metric-tree range search over unit embeddings. Dense outputs remain inherently quadratic.
 *
 * Keys must be [Iri]s: similarity results are materialised as `oqsh:semanticallyCloseTo` triples between
 * stable resources, and blank-node identifiers are not stable across graphs, so blank-node keys are rejected.
 */
public class SimilarityIndex internal constructor(
    embeddings: Map<RdfResource, FloatArray>,
    /** Nanosecond clock of the search deadline; tests advance a fake one instead of sleeping. */
    private val nanoClock: () -> Long,
) {
    public constructor(embeddings: Map<RdfResource, FloatArray>) : this(embeddings, System::nanoTime)

    private val entries: List<Pair<Iri, FloatArray>>
    init {
        val blank = embeddings.keys.filterNot { it is Iri }
        require(blank.isEmpty()) {
            "SimilarityIndex keys must be IRIs; ${blank.size} non-IRI (blank node) key(s) are not supported, e.g. ${blank.first()}"
        }
        entries = embeddings.entries.map { (key, value) -> (key as Iri) to value.copyOf() }
        val dimension = entries.firstOrNull()?.second?.size ?: 0
        entries.forEach { (_, vector) ->
            require(dimension > 0 && vector.size == dimension && vector.all { it.isFinite() }) { "Embedding dimensions must agree and values must be finite" }
            val norm = vector.sumOf { it.toDouble() * it }
            require(kotlin.math.abs(norm - 1.0) < 0.001) { "Similarity embeddings must be L2 normalized" }
        }
    }
    private data class Node(val index: Int, val split: Double, val near: Node?, val far: Node?) {
        // A query only emits pairs with a later entry. Entire earlier subtrees can be skipped.
        val maxIndex: Int = maxOf(index, near?.maxIndex ?: index, far?.maxIndex ?: index)
    }

    /**
     * Counts only time spent searching: the clock is paused while the lazy sequence is suspended at `yield`,
     * so slow consumers between results do not exhaust the deadline.
     */
    private class Budget(val limits: SimilaritySearchLimits, private val clock: () -> Long) {
        private val timeout = try { limits.timeout.toNanos() } catch (_: ArithmeticException) { Long.MAX_VALUE }
        private var accumulated = 0L
        private var runningSince = clock()
        private var paused = false
        private var evaluations = 0L
        fun pause() {
            if (!paused) { accumulated += clock() - runningSince; paused = true }
        }
        fun resume() {
            if (paused) { runningSince = clock(); paused = false }
        }
        private fun elapsed(): Long = accumulated + if (paused) 0L else clock() - runningSince
        fun check() {
            kotlin.check(!Thread.currentThread().isInterrupted) { "Similarity search interrupted" }
            if (elapsed() >= timeout) throw SimilaritySearchBudgetExceededException(
                "Similarity search deadline exceeded (limit ${seconds(limits.timeout)} s)",
                SimilaritySearchBudgetExceededException.Limit.DEADLINE,
            )
        }
        fun evaluate() {
            check()
            if (evaluations++ >= limits.maxDistanceEvaluations) {
                throw SimilaritySearchBudgetExceededException(
                    "Similarity distance-evaluation limit exceeded (limit ${limits.maxDistanceEvaluations} evaluations)",
                    SimilaritySearchBudgetExceededException.Limit.DISTANCE_EVALUATIONS,
                )
            }
        }
    }
    private fun distance(a: Int, b: Int, budget: Budget): Double {
        budget.evaluate()
        val av = entries[a].second; val bv = entries[b].second
        var sum = 0.0
        for (i in av.indices) { val d = av[i].toDouble() - bv[i]; sum += d * d }
        return sqrt(sum)
    }
    private fun build(indices: List<Int>, budget: Budget): Node? {
        budget.check()
        if (indices.isEmpty()) return null
        val pivot = indices.first()
        val ordered = indices.drop(1).map { it to distance(pivot, it, budget) }
            .sortedWith { a, b -> budget.check(); a.second.compareTo(b.second) }
        val median = ordered.size / 2
        return Node(pivot, ordered.getOrNull(median)?.second ?: 0.0,
            build(ordered.take(median).map { it.first }, budget), build(ordered.drop(median).map { it.first }, budget))
    }
    @Volatile private var treeReady = false
    private var root: Node? = null
    private val treeLock = ReentrantLock()
    private fun tree(budget: Budget): Node? {
        budget.check()
        if (treeReady) return root
        try {
            while (!treeLock.tryLock(10, TimeUnit.MILLISECONDS)) budget.check()
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IllegalStateException("Similarity tree wait interrupted", interrupted)
        }
        try {
            budget.check()
            if (!treeReady) {
                root = build(entries.indices.toList(), budget)
                treeReady = true
            }
            return root
        } finally { treeLock.unlock() }
    }
    private fun resultLimitExceeded(limits: SimilaritySearchLimits) =
        SimilaritySearchBudgetExceededException(
            "Similarity result limit exceeded (${limits.maxPairs} pairs)",
            SimilaritySearchBudgetExceededException.Limit.RESULT_PAIRS,
        )

    public fun pairsAboveThreshold(threshold: Double): Sequence<Pair<Iri, Iri>> =
        pairsAboveThreshold(threshold, SimilaritySearchLimits())

    /** Java-friendly eager list variant of [pairsAboveThreshold]. */
    public fun pairsAboveThresholdList(threshold: Double): List<Pair<Iri, Iri>> =
        pairsAboveThreshold(threshold).toList()

    /** Java-friendly eager list variant of [pairsAboveThreshold] with explicit [limits]. */
    public fun pairsAboveThresholdList(threshold: Double, limits: SimilaritySearchLimits): List<Pair<Iri, Iri>> =
        pairsAboveThreshold(threshold, limits).toList()

    /** Java-friendly eager list variant of [pairsAboveThreshold] with explicit [limits] and [mode]. */
    public fun pairsAboveThresholdList(
        threshold: Double,
        limits: SimilaritySearchLimits,
        mode: SimilaritySearchMode,
    ): List<Pair<Iri, Iri>> =
        pairsAboveThreshold(threshold, limits, mode).toList()

    /** Exact or approximate ([SimilaritySearchMode.ApproximateLsh]) pair enumeration under the same [limits]. */
    public fun pairsAboveThreshold(
        threshold: Double,
        limits: SimilaritySearchLimits,
        mode: SimilaritySearchMode,
    ): Sequence<Pair<Iri, Iri>> =
        when (mode) {
            SimilaritySearchMode.Exact -> pairsAboveThreshold(threshold, limits)
            is SimilaritySearchMode.ApproximateLsh -> approximatePairsAboveThreshold(threshold, limits, mode)
        }

    /**
     * Random-projection LSH candidate generation followed by exact verification. Each candidate comparison counts
     * as one distance evaluation; a pair is only compared in the first table where it collides.
     */
    private fun approximatePairsAboveThreshold(
        threshold: Double,
        limits: SimilaritySearchLimits,
        lsh: SimilaritySearchMode.ApproximateLsh,
    ): Sequence<Pair<Iri, Iri>> {
        require(threshold.isFinite() && threshold in -1.0..1.0)
        return sequence {
            val budget = Budget(limits, nanoClock)
            val n = entries.size
            if (n < 2) return@sequence
            val dimension = entries[0].second.size
            val random = java.util.Random(lsh.seed)
            val signatures = Array(lsh.tables) { LongArray(n) }
            val plane = DoubleArray(dimension)
            for (table in 0 until lsh.tables) {
                val signature = signatures[table]
                for (bit in 0 until lsh.bitsPerTable) {
                    budget.check()
                    for (k in 0 until dimension) plane[k] = random.nextGaussian()
                    val mask = 1L shl bit
                    for (i in 0 until n) {
                        val vector = entries[i].second
                        var dot = 0.0
                        for (k in 0 until dimension) dot += vector[k] * plane[k]
                        if (dot >= 0.0) signature[i] = signature[i] or mask
                    }
                }
            }
            var pairs = 0
            for (table in 0 until lsh.tables) {
                budget.check()
                val buckets = HashMap<Long, MutableList<Int>>()
                for (i in 0 until n) buckets.getOrPut(signatures[table][i]) { ArrayList(2) }.add(i)
                for (members in buckets.values) {
                    if (members.size < 2) continue
                    for (x in 0 until members.size - 1) {
                        val i = members[x]
                        for (y in x + 1 until members.size) {
                            val j = members[y]
                            // Charge candidate inspection before dedup so colliding buckets cannot spin outside the budget.
                            budget.evaluate()
                            if ((0 until table).any { signatures[it][i] == signatures[it][j] }) continue
                            val a = entries[i]
                            val b = entries[j]
                            var dot = 0.0
                            for (k in a.second.indices) dot += a.second[k].toDouble() * b.second[k]
                            if (dot >= threshold) {
                                if (pairs++ >= limits.maxPairs) {
                                    throw resultLimitExceeded(limits)
                                }
                                budget.pause()
                                yield(if (a.first.value < b.first.value) a.first to b.first else b.first to a.first)
                                budget.resume()
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Throws [SimilaritySearchBudgetExceededException] on exhaustion instead of silently returning an
     * incomplete exact result. The deadline covers tree construction and search only, not time the consumer
     * spends between elements.
     */
    public fun pairsAboveThreshold(threshold: Double, limits: SimilaritySearchLimits): Sequence<Pair<Iri, Iri>> {
        require(threshold.isFinite() && threshold in -1.0..1.0)
        return sequence {
            val budget = Budget(limits, nanoClock)
            val n = entries.size
            if (n < 2) return@sequence
            // The norm tolerance is included in the radius to avoid discarding boundary candidates.
            val radius = sqrt(2.002 - 2 * threshold) + 1e-8
            val dimension = entries[0].second.size
            if (dimension >= FLAT_SCAN_MIN_DIMENSION || radius >= FLAT_SCAN_MIN_RADIUS) {
                var pairs = 0
                for (i in 0 until n - 1) {
                    val a = entries[i]
                    val av = a.second
                    for (j in i + 1 until n) {
                        budget.evaluate()
                        val b = entries[j]
                        val bv = b.second
                        var dot = 0.0
                        for (k in av.indices) dot += av[k].toDouble() * bv[k]
                        if (dot >= threshold) {
                            if (pairs++ >= limits.maxPairs) {
                                throw resultLimitExceeded(limits)
                            }
                            budget.pause()
                            yield(if (a.first.value < b.first.value) a.first to b.first else b.first to a.first)
                            budget.resume()
                        }
                    }
                }
                return@sequence
            }
            val searchRoot = tree(budget)
            var pairs = 0
            val stack = ArrayDeque<Node>()
            for (i in entries.indices) {
                searchRoot?.let(stack::addLast)
                while (stack.isNotEmpty()) {
                    val node = stack.removeLast()
                    if (node.maxIndex <= i) continue
                    val d = if (i == node.index) 0.0 else distance(i, node.index, budget)
                    if (node.index > i && d <= radius) {
                        val a = entries[i]; val b = entries[node.index]
                        var dot = 0.0
                        for (k in a.second.indices) dot += a.second[k].toDouble() * b.second[k]
                        if (dot >= threshold) {
                            if (pairs++ >= limits.maxPairs) {
                                throw resultLimitExceeded(limits)
                            }
                            budget.pause()
                            yield(if (a.first.value < b.first.value) a.first to b.first else b.first to a.first)
                            budget.resume()
                        }
                    }
                    if (d - radius <= node.split) node.near?.let(stack::addLast)
                    if (d + radius >= node.split) node.far?.let(stack::addLast)
                }
            }
        }
    }

    private companion object {
        /** Above this dimension, VP-tree pruning loses to a flat upper-triangle scan (`n*(n-1)/2` dot products). */
        const val FLAT_SCAN_MIN_DIMENSION = 32

        /** Above this Euclidean radius (`threshold <= 0.5`), VP-tree pruning visits both children for most nodes. */
        const val FLAT_SCAN_MIN_RADIUS = 1.0
    }
}

/** [d] in seconds, exactly, without trailing zeros ("30", "0.5", "0.000000001"). */
private fun seconds(d: java.time.Duration): String =
    java.math.BigDecimal.valueOf(d.seconds).add(java.math.BigDecimal.valueOf(d.nano.toLong(), 9)).stripTrailingZeros().toPlainString()
