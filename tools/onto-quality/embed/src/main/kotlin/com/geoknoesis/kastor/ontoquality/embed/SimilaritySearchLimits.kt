// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

import java.time.Duration
import java.util.Objects

/** Cooperative limits for tree construction, cache wait and exact pair enumeration. */
public class SimilaritySearchLimits @JvmOverloads public constructor(
    public val maxDistanceEvaluations: Long = 50_000_000,
    public val maxPairs: Int = 1_000_000,
    public val timeout: Duration = Duration.ofSeconds(30),
) {
    init {
        require(maxDistanceEvaluations > 0 && maxPairs > 0)
        require(!timeout.isNegative && !timeout.isZero)
    }

    public fun copy(
        maxDistanceEvaluations: Long = this.maxDistanceEvaluations,
        maxPairs: Int = this.maxPairs,
        timeout: Duration = this.timeout,
    ): SimilaritySearchLimits =
        SimilaritySearchLimits(
            maxDistanceEvaluations = maxDistanceEvaluations,
            maxPairs = maxPairs,
            timeout = timeout,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SimilaritySearchLimits) return false
        return maxDistanceEvaluations == other.maxDistanceEvaluations &&
            maxPairs == other.maxPairs &&
            timeout == other.timeout
    }

    override fun hashCode(): Int = Objects.hash(maxDistanceEvaluations, maxPairs, timeout)

    override fun toString(): String =
        "SimilaritySearchLimits(maxDistanceEvaluations=$maxDistanceEvaluations, maxPairs=$maxPairs, timeout=$timeout)"

    public companion object {
        /** The smallest work budget [forEntityCount] chooses. */
        public const val DEFAULT_MAX_DISTANCE_EVALUATIONS: Long = 50_000_000L

        /** The shortest deadline [forEntityCount] chooses. */
        @JvmField
        public val DEFAULT_TIMEOUT: Duration = Duration.ofSeconds(30)

        /** Conservative throughput assumption for the deadline: 5,000 distance evaluations per millisecond. */
        private const val EVALUATIONS_PER_MILLI = 5_000L

        /** The longest deadline [forEntityCount] chooses on its own; a longer search needs an explicit limit. */
        @JvmField
        public val MAX_SCALED_TIMEOUT: Duration = Duration.ofMinutes(10)

        /** The largest work budget [forEntityCount] chooses: what [MAX_SCALED_TIMEOUT] allows at 5,000 evaluations per ms. */
        public const val MAX_SCALED_DISTANCE_EVALUATIONS: Long = 3_000_000_000L

        /**
         * Limits sized for [entities] embedded entities, never below the fixed defaults.
         *
         * The work budget covers the worst case of exact metric-tree search — up to `n * n` query evaluations plus
         * `n * bitLength(n)` evaluations to build the tree (high-dimensional flat scans use at most `n * (n - 1) / 2`);
         * the deadline allows [EVALUATIONS_PER_MILLI] evaluations per millisecond.
         *
         * Both are capped at [MAX_SCALED_TIMEOUT] (10 minutes) and the work it allows (3 × 10⁹ evaluations): beyond
         * about 54,700 entities an exact search that prunes poorly stops with
         * [SimilaritySearchBudgetExceededException] instead of running for an hour. Use
         * [SimilaritySearchMode.ApproximateLsh], or explicit limits, for larger vocabularies.
         */
        public fun forEntityCount(entities: Int): SimilaritySearchLimits {
            val n = entities.coerceAtLeast(0).toLong()
            val bitLength = 64 - java.lang.Long.numberOfLeadingZeros(n)
            val worstCase = n * n + n * bitLength
            val evaluations = worstCase.coerceIn(DEFAULT_MAX_DISTANCE_EVALUATIONS, MAX_SCALED_DISTANCE_EVALUATIONS)
            val timeout = maxOf(DEFAULT_TIMEOUT, Duration.ofMillis(evaluations / EVALUATIONS_PER_MILLI))
            return SimilaritySearchLimits(maxDistanceEvaluations = evaluations, timeout = timeout)
        }
    }
}

/** Chooses [SimilaritySearchLimits] once the number of embedded entities is known. */
public fun interface SimilarityLimitsPolicy {
    public fun limitsFor(entityCount: Int): SimilaritySearchLimits

    public companion object {
        /**
         * [SimilaritySearchLimits.forEntityCount], with optional fixed overrides for the work budget, the deadline and
         * the maximum number of result pairs.
         */
        @JvmStatic
        @JvmOverloads
        public fun scaled(maxDistanceEvaluations: Long? = null, timeout: Duration? = null, maxPairs: Int? = null): SimilarityLimitsPolicy =
            SimilarityLimitsPolicy { entityCount ->
                val base = SimilaritySearchLimits.forEntityCount(entityCount)
                base.copy(
                    maxDistanceEvaluations = maxDistanceEvaluations ?: base.maxDistanceEvaluations,
                    maxPairs = maxPairs ?: base.maxPairs,
                    timeout = timeout ?: base.timeout,
                )
            }

        /** The same [limits] regardless of entity count. */
        @JvmStatic
        public fun fixed(limits: SimilaritySearchLimits): SimilarityLimitsPolicy = SimilarityLimitsPolicy { limits }
    }
}
