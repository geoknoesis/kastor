// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.metrics

public object KastorMetricsVocab {
    public const val NS: String = "https://w3id.org/kastor/metrics#"
    public const val OQUARE_NS: String = "https://w3id.org/kastor/metrics/oquare#"

    public const val depthOfInheritanceTree: String = "${NS}depthOfInheritanceTree"
    public const val numberOfAncestorClasses: String = "${NS}numberOfAncestorClasses"

    /** NOCOnto, published OQuaRE formula (Σ|Sub_C| / (|C| − |Root|)). */
    public const val numberOfChildrenOquare: String = "${NS}numberOfChildrenOquare"

    /** CBOOnto, published OQuaRE formula (Σ|Sup_C| / (|C| − |Root|)). */
    public const val couplingBetweenObjectsOquare: String = "${NS}couplingBetweenObjectsOquare"

    /**
     * Retired: in 0.2.x this IRI carried a different formula (Σ|Sub_C| / (|C| − 1)). The published OQuaRE metric is [numberOfChildrenOquare];
     * a metric IRI never changes meaning, so this one is no longer emitted.
     */
    @Deprecated("Retired 0.2.x metric (Σ|Sub_C| / (|C| − 1)); use numberOfChildrenOquare", ReplaceWith("KastorMetricsVocab.numberOfChildrenOquare"))
    public const val numberOfChildren: String = "${NS}numberOfChildren"

    /**
     * Retired: in 0.2.x this IRI carried a different formula (Σ|Sup_C| / (|C| − 1)). The published OQuaRE metric is [couplingBetweenObjectsOquare];
     * a metric IRI never changes meaning, so this one is no longer emitted.
     */
    @Deprecated("Retired 0.2.x metric (Σ|Sup_C| / (|C| − 1)); use couplingBetweenObjectsOquare", ReplaceWith("KastorMetricsVocab.couplingBetweenObjectsOquare"))
    public const val couplingBetweenObjects: String = "${NS}couplingBetweenObjects"

    public const val weightedMethodCount: String = "${NS}weightedMethodCount"
    public const val responseForClass: String = "${NS}responseForClass"
    public const val numberOfProperties: String = "${NS}numberOfProperties"
    public const val lackOfCohesionInMethods: String = "${NS}lackOfCohesionInMethods"
    public const val relationshipRichness: String = "${NS}relationshipRichness"
    public const val inheritanceRichness: String = "${NS}inheritanceRichness"
    public const val attributeRichness: String = "${NS}attributeRichness"
    public const val classRichness: String = "${NS}classRichness"
    public const val annotationRichness: String = "${NS}annotationRichness"
    public const val propertiesRichness: String = "${NS}propertiesRichness"

    /** TMOnto, published OQuaRE formula (|C_DP| / |C|). */
    public const val tanglednessOquare: String = "${NS}tanglednessOquare"

    /**
     * Retired: in 0.2.x this IRI carried a different formula (owl:Thing-to-leaf paths / |leaves|). The published OQuaRE metric is [tanglednessOquare];
     * a metric IRI never changes meaning, so this one is no longer emitted.
     */
    @Deprecated("Retired 0.2.x metric (paths / leaves); use tanglednessOquare", ReplaceWith("KastorMetricsVocab.tanglednessOquare"))
    public const val tangledness: String = "${NS}tangledness"

    /** Kastor-adapted variants (not OQuaRE); see [KastorAdaptedMetrics]. */
    public const val numberOfChildrenKastor: String = "${NS}numberOfChildrenKastor"
    public const val couplingBetweenObjectsKastor: String = "${NS}couplingBetweenObjectsKastor"
    public const val tanglednessKastor: String = "${NS}tanglednessKastor"

    public const val conceptCount: String = "${NS}conceptCount"
    public const val prefLabelCoverage: String = "${NS}prefLabelCoverage"
    public const val definitionCoverage: String = "${NS}definitionCoverage"
    public const val orphanConceptCount: String = "${NS}orphanConceptCount"
    public const val siblingCohortCount: String = "${NS}siblingCohortCount"
    public const val maxSiblingCohortSize: String = "${NS}maxSiblingCohortSize"

    /**
     * Metrics whose property has `rdfs:range xsd:integer` in `kastor-metrics.ttl`; every other metric is an
     * `xsd:decimal`. A metric is always written with its declared datatype, whatever its value.
     */
    internal val integerMetrics: Set<String> =
        setOf(depthOfInheritanceTree, conceptCount, orphanConceptCount, siblingCohortCount, maxSiblingCohortSize)

    public const val oquareDITOnto: String = "${OQUARE_NS}DITOnto"
    public const val oquareNACOnto: String = "${OQUARE_NS}NACOnto"
    public const val oquareNOCOnto: String = "${OQUARE_NS}NOCOnto"
    public const val oquareCBOOnto: String = "${OQUARE_NS}CBOOnto"
    public const val oquareWMCOnto: String = "${OQUARE_NS}WMCOnto"
    public const val oquareRFCOnto: String = "${OQUARE_NS}RFCOnto"
    public const val oquareNOMOnto: String = "${OQUARE_NS}NOMOnto"
    public const val oquareLCOMOnto: String = "${OQUARE_NS}LCOMOnto"
    public const val oquareRROnto: String = "${OQUARE_NS}RROnto"
    public const val oquareINROnto: String = "${OQUARE_NS}INROnto"
    public const val oquareAROnto: String = "${OQUARE_NS}AROnto"
    public const val oquareCROnto: String = "${OQUARE_NS}CROnto"
    public const val oquareANOnto: String = "${OQUARE_NS}ANOnto"
    public const val oquarePROnto: String = "${OQUARE_NS}PROnto"
    public const val oquareTMOnto: String = "${OQUARE_NS}TMOnto"

    public const val oquareScoring: String = "${OQUARE_NS}DuqueRamos2014Scoring"

    /** Score bands of the Kastor-adapted variants (documented in the module README and `kastor-metrics.ttl`). */
    public const val kastorAdaptedScoring: String = "${NS}KastorAdaptedScoring"
}
