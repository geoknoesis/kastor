// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.metrics

public data class OwlMetricsSection(
    public val entityCounts: OwlEntityCounts,
    /** The 15 OQuaRE metrics, computed with the published OQuaRE definitions and scored with the OQuaRE bands. */
    public val oquare: OquareMetrics,
    public val extensions: OwlExtensions,
    /** Kastor-adapted variants of NOCOnto, CBOOnto and TMOnto. They are **not** OQuaRE metrics (see [KastorAdaptedMetrics]). */
    public val kastorAdapted: KastorAdaptedMetrics,
)

public data class OwlEntityCounts(
    public val owlClasses: Long,
    public val rdfsClasses: Long,
    public val owlObjectProperties: Long,
    public val owlDatatypeProperties: Long,
    public val owlAnnotationProperties: Long,
    public val owlOntologies: Long,
    public val owlNamedIndividuals: Long,
    public val owlRestrictions: Long,
    public val totalNamedClasses: Long,
    public val totalProperties: Long,
)

public data class OquareMetrics(
    public val depthOfInheritanceTree: MetricValue,
    public val numberOfAncestorClasses: MetricValue,
    public val numberOfChildren: MetricValue,
    public val couplingBetweenObjects: MetricValue,
    public val weightedMethodCount: MetricValue,
    public val responseForClass: MetricValue,
    public val numberOfProperties: MetricValue,
    public val lackOfCohesionInMethods: MetricValue,
    public val relationshipRichness: MetricValue,
    public val inheritanceRichness: MetricValue,
    public val attributeRichness: MetricValue,
    public val classRichness: MetricValue,
    public val annotationRichness: MetricValue,
    public val propertiesRichness: MetricValue,
    public val tangledness: MetricValue,
) {
    public fun toList(): List<MetricValue> =
        listOf(
            depthOfInheritanceTree,
            numberOfAncestorClasses,
            numberOfChildren,
            couplingBetweenObjects,
            weightedMethodCount,
            responseForClass,
            numberOfProperties,
            lackOfCohesionInMethods,
            relationshipRichness,
            inheritanceRichness,
            attributeRichness,
            classRichness,
            annotationRichness,
            propertiesRichness,
            tangledness,
        )
}

/**
 * Kastor-adapted structural metrics, kept next to (not instead of) their OQuaRE counterparts. They use their own
 * names (`NOCOntoKastor`, `CBOOntoKastor`, `TMOntoKastor`), IRIs and documented score bands, so their values are not
 * comparable with OQuaRE scores from other tools.
 *
 * - [numberOfChildren] `NOCOntoKastor` = Σ|Sub_C| / |{C : Sub_C ≠ ∅}| — fan-out of the classes that have subclasses.
 * - [couplingBetweenObjects] `CBOOntoKastor` = Σ|Sup_C ∪ Assoc_C| / |C| — superclasses plus property-associated classes.
 * - [tangledness] `TMOntoKastor` = mean number of direct superclasses of classes with more than one; 0 without
 *   multiple inheritance.
 */
public data class KastorAdaptedMetrics(
    public val numberOfChildren: MetricValue,
    public val couplingBetweenObjects: MetricValue,
    public val tangledness: MetricValue,
) {
    public fun toList(): List<MetricValue> = listOf(numberOfChildren, couplingBetweenObjects, tangledness)
}

public data class OwlExtensions(
    public val subClassFanOut: SubClassFanOutMetrics,
    public val classHierarchyDepth: HierarchyDepthMetrics,
    public val imports: ImportsMetrics,
    public val ontologyHeaders: List<OntologyHeader>,
    /** Named OWL class IRIs tracked during metrics scan; populated when using unbounded fan-out integration mode. */
    public val integrationNamedClasses: Set<String> = emptySet(),
)

public data class SubClassFanOutMetrics(
    public val parentsWithChildren: Long,
    public val totalDirectEdges: Long,
    public val maxFanOut: Int,
    public val maxFanOutParents: List<String>,
    public val meanFanOut: Double,
    public val medianFanOut: Double,
    public val topNByFanOut: List<FanOutEntry>,
    public val fanOutDistribution: FanOutDistribution,
    /** Present when [MetricsConfig.unboundedFanOutBreakdown]; parent IRI → direct subclass count. */
    public val fullFanOutMap: Map<String, Int> = emptyMap(),
    /** Present when [MetricsConfig.unboundedFanOutBreakdown]; parent → direct child IRIs (non-empty child sets only). */
    public val fullSubClassChildrenOf: Map<String, Set<String>> = emptyMap(),
)

public data class FanOutEntry(public val parent: String, public val directChildCount: Int)

public data class FanOutDistribution(
    public val singleChild: Long,
    public val twoToFive: Long,
    public val sixToTwenty: Long,
    public val twentyOneToFifty: Long,
    public val overFifty: Long,
)

public data class HierarchyDepthMetrics(
    public val maxDepthFound: Int,
    public val deepestChainExample: List<String>?,
    public val classesAtMaxDepth: Long,
    public val cyclesDetected: Long,
    public val cycleParticipants: List<String>,
    public val depthCapHit: Boolean,
    /** Named class → DITOnto depth when [MetricsConfig.unboundedFanOutBreakdown]. */
    public val depthByClass: Map<String, Int> = emptyMap(),
)

public data class ImportsMetrics(
    public val importStatements: Long,
    public val importedIris: List<String>,
    public val versionedImports: Long,
    public val unversionedImports: Long,
)

public data class OntologyHeader(
    public val ontologyIri: String,
    public val hasLabel: Boolean,
    public val hasComment: Boolean,
    public val hasVersionIri: Boolean,
    public val hasCreator: Boolean,
    public val hasLicense: Boolean,
)
