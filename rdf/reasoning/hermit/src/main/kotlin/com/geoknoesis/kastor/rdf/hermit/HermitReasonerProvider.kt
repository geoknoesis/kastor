// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.hermit

import com.geoknoesis.kastor.rdf.reasoning.ReasonerCapabilities
import com.geoknoesis.kastor.rdf.reasoning.ReasonerConfig
import com.geoknoesis.kastor.rdf.reasoning.ReasonerType
import com.geoknoesis.kastor.rdf.reasoning.RdfReasoner
import com.geoknoesis.kastor.rdf.reasoning.RdfReasonerProvider
import com.geoknoesis.kastor.rdf.reasoning.PerformanceProfile

/**
 * Registers **HermiT** (OWL 2 DL) via **OWL API 5.x**, materializing inferred axioms as RDF triples.
 *
 * [ReasonerType.HERMIT] and [ReasonerType.OWL_DL] (HermiT is an OWL 2 DL reasoner) are supported here; use Jena/RDF4J providers for RDFS / OWL Micro.
 */
public class HermitReasonerProvider : RdfReasonerProvider {

    public override fun getType(): String = "hermit"

    public override val name: String = "HermiT (OWL API)"

    public override val version: String = "1.4.5.x"

    /** Preferred for the OWL 2 DL types it supports. */
    public override fun priority(): Int = 100

    public override fun createReasoner(config: ReasonerConfig): RdfReasoner {
        require(isSupported(config.reasonerType)) {
            "HermitReasonerProvider only supports ReasonerType.HERMIT and ReasonerType.OWL_DL, got ${config.reasonerType}"
        }
        return HermitRdfReasoner(config)
    }

    public override fun getCapabilities(): ReasonerCapabilities =
        ReasonerCapabilities(
            supportedTypes = setOf(ReasonerType.HERMIT, ReasonerType.OWL_DL),
            supportsIncrementalReasoning = false,
            supportsCustomRules = false,
            supportsExplanation = false,
            supportsConsistencyChecking = true,
            supportsClassification = true,
            typicalPerformance = PerformanceProfile.SLOW,
        )

    public override fun getSupportedTypes(): List<ReasonerType> = listOf(ReasonerType.HERMIT, ReasonerType.OWL_DL)

    public override fun isSupported(type: ReasonerType): Boolean = type == ReasonerType.HERMIT || type == ReasonerType.OWL_DL
}
