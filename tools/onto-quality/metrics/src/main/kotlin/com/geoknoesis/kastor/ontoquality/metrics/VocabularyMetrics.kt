// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.metrics

import com.geoknoesis.kastor.ontoquality.metrics.compute.GraphScanner
import com.geoknoesis.kastor.ontoquality.metrics.compute.OquareCalculators
import com.geoknoesis.kastor.ontoquality.metrics.compute.SkosCalculators
import com.geoknoesis.kastor.ontoquality.metrics.compute.HotSpotExtractor
import com.geoknoesis.kastor.rdf.RdfGraph
import java.time.Clock
import java.time.Instant

public object VocabularyMetrics {
    public fun compute(graph: RdfGraph, config: MetricsConfig = MetricsConfig.default()): VocabularyMetricsReport =
        compute(graph, config, Clock.systemUTC())

    /** Computes metrics using [clock] for deterministic [VocabularyMetricsReport.computedAt] timestamps. */
    public fun compute(
        graph: RdfGraph,
        config: MetricsConfig,
        clock: Clock,
    ): VocabularyMetricsReport {
        val bundle = GraphScanner.scan(graph, config)
        val owl = computeOwl(config, bundle)
        val skos = computeSkos(graph, config, bundle)
        return VocabularyMetricsReport(
            graph = bundle.graphMetrics,
            owl = owl,
            skos = skos,
            moduleVersion = VocabularyMetricsReport.resolvedModuleVersion(),
            oquareVersion = VocabularyMetricsReport.OQUARE_VERSION,
            computedAt = Instant.now(clock),
        )
    }

    public fun computeOwl(graph: RdfGraph, config: MetricsConfig = MetricsConfig.default()): OwlMetricsSection {
        val bundle = GraphScanner.scan(graph, config)
        return computeOwl(config, bundle)
    }

    public fun computeSkos(graph: RdfGraph, config: MetricsConfig = MetricsConfig.default()): SkosMetricsSection {
        val bundle = GraphScanner.scan(graph, config)
        return computeSkos(graph, config, bundle)
    }

    public fun computeGraph(graph: RdfGraph): GraphMetricsSection = GraphScanner.scan(graph, MetricsConfig.default()).graphMetrics

    private fun computeOwl(
        config: MetricsConfig,
        bundle: com.geoknoesis.kastor.ontoquality.metrics.compute.ScanBundle,
    ): OwlMetricsSection {
        val iq = bundle.intermediate
        val scores = config.emitOQuaREScores
        val oq =
            OquareMetrics(
                depthOfInheritanceTree = OquareCalculators.depthOfInheritanceTree(iq, scores),
                numberOfAncestorClasses = OquareCalculators.numberOfAncestorClasses(iq, scores),
                numberOfChildren = OquareCalculators.numberOfChildren(iq, scores),
                couplingBetweenObjects = OquareCalculators.couplingBetweenObjects(iq, scores),
                weightedMethodCount = OquareCalculators.weightedMethodCount(iq, scores),
                responseForClass = OquareCalculators.responseForClass(iq, scores),
                numberOfProperties = OquareCalculators.numberOfProperties(iq, scores),
                lackOfCohesionInMethods = OquareCalculators.lackOfCohesionInMethods(iq, scores),
                relationshipRichness = OquareCalculators.relationshipRichness(iq, scores),
                inheritanceRichness = OquareCalculators.inheritanceRichness(iq, scores),
                attributeRichness = OquareCalculators.attributeRichness(iq, scores),
                classRichness = OquareCalculators.classRichness(iq, scores),
                annotationRichness = OquareCalculators.annotationRichness(iq, scores),
                propertiesRichness = OquareCalculators.propertiesRichness(iq, scores),
                tangledness = OquareCalculators.tangledness(iq, scores),
            )
        val extensions =
            HotSpotExtractor.buildOwlExtensions(iq, bundle.imports, bundle.ontologyHeaders, config)
        val kastorAdapted =
            KastorAdaptedMetrics(
                numberOfChildren = OquareCalculators.numberOfChildrenKastor(iq, scores),
                couplingBetweenObjects = OquareCalculators.couplingBetweenObjectsKastor(iq, scores),
                tangledness = OquareCalculators.tanglednessKastor(iq, scores),
            )
        return OwlMetricsSection(
            entityCounts = bundle.owlEntityCounts,
            oquare = oq,
            extensions = extensions,
            kastorAdapted = kastorAdapted,
        )
    }

    private fun computeSkos(
        graph: RdfGraph,
        config: MetricsConfig,
        bundle: com.geoknoesis.kastor.ontoquality.metrics.compute.ScanBundle,
    ): SkosMetricsSection = SkosCalculators.compute(graph, bundle.skosScratch, config)
}
