// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.metrics

import java.util.Collections
import java.util.Objects

/**
 * Configuration for [VocabularyMetrics] computation.
 *
 * Immutable evolution-safe configuration class (non-`data` class so new optional settings can be added
 * without breaking binary compatibility).
 */
public class MetricsConfig @JvmOverloads public constructor(
    public val emitOQuaREScores: Boolean = true,
    /** Has no effect: metrics are computed over exactly the graph passed in. Kept for binary compatibility. */
    @Deprecated(
        "Has no effect. Metrics are always computed over the graph passed to VocabularyMetrics.compute; " +
            "materialise inferences first (e.g. OntoQualityReasoning.expand) to measure an inferred graph.",
    )
    public val useInferredGraph: Boolean = false,
    public val maxDepthCap: Int = 50,
    public val topNHotSpots: Int = 20,
    /**
     * When `true`, subclass fan-out metrics include an uncapped [SubClassFanOutMetrics.fullFanOutMap]
     * and full parent→children adjacency ([SubClassFanOutMetrics.fullSubClassChildrenOf]), and hierarchy
     * depth metrics include [HierarchyDepthMetrics.depthByClass]. Intended for downstream consumers
     * (e.g. SHACL finding prioritization); produces larger in-memory reports and JSON payloads.
     */
    public val unboundedFanOutBreakdown: Boolean = false,
    excludedNamespaces: Set<String> = DEFAULT_EXCLUDED_NAMESPACES,
    public val includePerParentBreakdowns: Boolean = true,
) {
    public val excludedNamespaces: Set<String> =
        Collections.unmodifiableSet(LinkedHashSet(excludedNamespaces))

    init {
        require(maxDepthCap >= 1) { "maxDepthCap must be at least 1 (was $maxDepthCap)" }
        require(topNHotSpots >= 0) { "topNHotSpots must be non-negative (was $topNHotSpots)" }
    }

    @Suppress("DEPRECATION")
    public fun copy(
        emitOQuaREScores: Boolean = this.emitOQuaREScores,
        useInferredGraph: Boolean = this.useInferredGraph,
        maxDepthCap: Int = this.maxDepthCap,
        topNHotSpots: Int = this.topNHotSpots,
        unboundedFanOutBreakdown: Boolean = this.unboundedFanOutBreakdown,
        excludedNamespaces: Set<String> = this.excludedNamespaces,
        includePerParentBreakdowns: Boolean = this.includePerParentBreakdowns,
    ): MetricsConfig =
        MetricsConfig(
            emitOQuaREScores = emitOQuaREScores,
            useInferredGraph = useInferredGraph,
            maxDepthCap = maxDepthCap,
            topNHotSpots = topNHotSpots,
            unboundedFanOutBreakdown = unboundedFanOutBreakdown,
            excludedNamespaces = excludedNamespaces,
            includePerParentBreakdowns = includePerParentBreakdowns,
        )

    @Suppress("DEPRECATION")
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MetricsConfig) return false
        return emitOQuaREScores == other.emitOQuaREScores &&
            useInferredGraph == other.useInferredGraph &&
            maxDepthCap == other.maxDepthCap &&
            topNHotSpots == other.topNHotSpots &&
            unboundedFanOutBreakdown == other.unboundedFanOutBreakdown &&
            excludedNamespaces == other.excludedNamespaces &&
            includePerParentBreakdowns == other.includePerParentBreakdowns
    }

    @Suppress("DEPRECATION")
    override fun hashCode(): Int =
        Objects.hash(
            emitOQuaREScores,
            useInferredGraph,
            maxDepthCap,
            topNHotSpots,
            unboundedFanOutBreakdown,
            excludedNamespaces,
            includePerParentBreakdowns,
        )

    @Suppress("DEPRECATION")
    override fun toString(): String =
        "MetricsConfig(emitOQuaREScores=$emitOQuaREScores, useInferredGraph=$useInferredGraph, " +
            "maxDepthCap=$maxDepthCap, topNHotSpots=$topNHotSpots, " +
            "unboundedFanOutBreakdown=$unboundedFanOutBreakdown, excludedNamespaces=$excludedNamespaces, " +
            "includePerParentBreakdowns=$includePerParentBreakdowns)"

    public class Builder {
        private var emitOQuaREScores: Boolean = true
        private var maxDepthCap: Int = 50
        private var topNHotSpots: Int = 20
        private var unboundedFanOutBreakdown: Boolean = false
        private var excludedNamespaces: Set<String> = DEFAULT_EXCLUDED_NAMESPACES
        private var includePerParentBreakdowns: Boolean = true

        public fun emitOQuaREScores(value: Boolean): Builder = apply { emitOQuaREScores = value }

        public fun maxDepthCap(value: Int): Builder = apply { maxDepthCap = value }

        public fun topNHotSpots(value: Int): Builder = apply { topNHotSpots = value }

        public fun unboundedFanOutBreakdown(value: Boolean): Builder = apply { unboundedFanOutBreakdown = value }

        public fun excludedNamespaces(value: Set<String>): Builder = apply { excludedNamespaces = value }

        public fun includePerParentBreakdowns(value: Boolean): Builder = apply { includePerParentBreakdowns = value }

        @Suppress("DEPRECATION")
        public fun build(): MetricsConfig =
            MetricsConfig(
                emitOQuaREScores = emitOQuaREScores,
                useInferredGraph = false,
                maxDepthCap = maxDepthCap,
                topNHotSpots = topNHotSpots,
                unboundedFanOutBreakdown = unboundedFanOutBreakdown,
                excludedNamespaces = excludedNamespaces,
                includePerParentBreakdowns = includePerParentBreakdowns,
            )
    }

    public companion object {
        @JvmStatic
        public fun default(): MetricsConfig = MetricsConfig()

        @JvmStatic
        public fun builder(): Builder = Builder()

        public val DEFAULT_EXCLUDED_NAMESPACES: Set<String> =
            Collections.unmodifiableSet(
                linkedSetOf(
                    "http://www.w3.org/1999/02/22-rdf-syntax-ns#",
                    "http://www.w3.org/2000/01/rdf-schema#",
                    "http://www.w3.org/2002/07/owl#",
                    "http://www.w3.org/2001/XMLSchema#",
                    "http://www.w3.org/2004/02/skos/core#",
                    "http://purl.org/dc/terms/",
                    "http://www.w3.org/ns/dcat#",
                    "http://xmlns.com/foaf/0.1/",
                    "http://www.w3.org/ns/prov#",
                    "http://www.w3.org/ns/shacl#",
                    "http://purl.org/vocab/vann/",
                    "http://creativecommons.org/ns#",
                ),
            )
    }
}
