// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.metrics

public data class SkosMetricsSection(
    public val conceptCount: MetricValue,
    public val conceptSchemeCount: Long,
    public val collectionCount: Long,
    public val orderedCollectionCount: Long,
    public val prefLabelCoverage: MetricValue,
    public val definitionCoverage: MetricValue,
    public val orphanConceptCount: MetricValue,
    public val structuralEdgeCounts: SkosStructuralEdges,
    public val mappingEdgeCounts: SkosMappingEdges,
    public val schemesByConceptCount: Map<String, Long>,
    public val prefLabelsPerLanguage: Map<String, Long>,
    public val siblingCohorts: SkosSiblingCohorts,
)

public data class SkosStructuralEdges(
    public val broaderEdges: Long,
    public val narrowerEdges: Long,
    public val relatedEdges: Long,
    public val broaderTransitiveEdges: Long,
    public val narrowerTransitiveEdges: Long,
)

public data class SkosMappingEdges(
    public val exactMatch: Long,
    public val closeMatch: Long,
    public val broadMatch: Long,
    public val narrowMatch: Long,
    public val relatedMatch: Long,
    public val totalMappings: Long,
)

public data class SkosSiblingCohorts(
    public val cohortCount: MetricValue,
    public val totalSiblingPairs: Long,
    public val maxCohortSize: MetricValue,
    public val maxCohortParents: List<String>,
    public val cohorts: List<SkosSiblingCohort>,
    public val relatedEdgesWithinCohorts: Long,
    public val cohortSizeDistribution: CohortSizeDistribution,
)

public data class SkosSiblingCohort(
    public val parent: String,
    public val siblings: List<String>,
    public val relatedEdgesAmongSiblings: Long,
)

public data class CohortSizeDistribution(
    public val twoToFive: Long,
    public val sixToTen: Long,
    public val elevenToTwenty: Long,
    public val overTwenty: Long,
)
