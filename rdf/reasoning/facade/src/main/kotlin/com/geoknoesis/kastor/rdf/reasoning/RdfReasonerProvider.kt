// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.reasoning

/**
 * Interface for RDF reasoner providers.
 * Provides a unified way to access different reasoning engines.
 */
public interface RdfReasonerProvider {

    /**
     * Get the reasoner type identifier.
     */
    public fun getType(): String

    /**
     * Get the reasoner name.
     */
    public val name: String

    /**
     * Get the reasoner version.
     */
    public val version: String

    /**
     * Create a reasoner with the given configuration.
     */
    public fun createReasoner(config: ReasonerConfig): RdfReasoner

    /**
     * Get reasoner capabilities.
     */
    public fun getCapabilities(): ReasonerCapabilities

    /**
     * Get supported reasoner types.
     */
    public fun getSupportedTypes(): List<ReasonerType>

    /**
     * Check if a reasoner type is supported.
     */
    public fun isSupported(type: ReasonerType): Boolean

    /**
     * Selection priority used by [ReasonerRegistry] when several providers support the requested
     * [ReasonerType]: the highest priority wins, ties are broken by [getType]. Backend-specific
     * reasoners should rank above the dependency-free memory fallback. Default: 0.
     */
    public fun priority(): Int = 0
}

/**
 * Core reasoner interface.
 */
public interface RdfReasoner {

    /**
     * Perform reasoning on a graph.
     */
    public fun reason(graph: com.geoknoesis.kastor.rdf.RdfGraph): ReasoningResult

    /**
     * Check consistency of a graph.
     */
    public fun isConsistent(graph: com.geoknoesis.kastor.rdf.RdfGraph): Boolean

    /**
     * Get inferred triples from a graph.
     */
    public fun getInferredTriples(graph: com.geoknoesis.kastor.rdf.RdfGraph): List<com.geoknoesis.kastor.rdf.RdfTriple>

    /**
     * Perform classification on a graph.
     */
    public fun classify(graph: com.geoknoesis.kastor.rdf.RdfGraph): ClassificationResult

    /**
     * Validate ontology constraints.
     */
    public fun validateOntology(graph: com.geoknoesis.kastor.rdf.RdfGraph): ValidationReport
}

/**
 * Reasoner capabilities.
 */
public class ReasonerCapabilities(
    public val supportedTypes: Set<ReasonerType>,
    public val supportsIncrementalReasoning: Boolean = false,
    public val supportsCustomRules: Boolean = false,
    public val supportsExplanation: Boolean = false,
    public val supportsConsistencyChecking: Boolean = true,
    public val supportsClassification: Boolean = true,
    public val maxGraphSize: Long = Long.MAX_VALUE,
    public val typicalPerformance: PerformanceProfile = PerformanceProfile.MEDIUM,
) {
    public fun copy(
        supportedTypes: Set<ReasonerType> = this.supportedTypes,
        supportsIncrementalReasoning: Boolean = this.supportsIncrementalReasoning,
        supportsCustomRules: Boolean = this.supportsCustomRules,
        supportsExplanation: Boolean = this.supportsExplanation,
        supportsConsistencyChecking: Boolean = this.supportsConsistencyChecking,
        supportsClassification: Boolean = this.supportsClassification,
        maxGraphSize: Long = this.maxGraphSize,
        typicalPerformance: PerformanceProfile = this.typicalPerformance,
    ): ReasonerCapabilities = ReasonerCapabilities(
        supportedTypes = supportedTypes,
        supportsIncrementalReasoning = supportsIncrementalReasoning,
        supportsCustomRules = supportsCustomRules,
        supportsExplanation = supportsExplanation,
        supportsConsistencyChecking = supportsConsistencyChecking,
        supportsClassification = supportsClassification,
        maxGraphSize = maxGraphSize,
        typicalPerformance = typicalPerformance,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ReasonerCapabilities &&
                supportedTypes == other.supportedTypes &&
                supportsIncrementalReasoning == other.supportsIncrementalReasoning &&
                supportsCustomRules == other.supportsCustomRules &&
                supportsExplanation == other.supportsExplanation &&
                supportsConsistencyChecking == other.supportsConsistencyChecking &&
                supportsClassification == other.supportsClassification &&
                maxGraphSize == other.maxGraphSize &&
                typicalPerformance == other.typicalPerformance
            )

    public override fun hashCode(): Int = java.util.Objects.hash(
        supportedTypes, supportsIncrementalReasoning, supportsCustomRules, supportsExplanation,
        supportsConsistencyChecking, supportsClassification, maxGraphSize, typicalPerformance,
    )

    public override fun toString(): String =
        "ReasonerCapabilities(supportedTypes=$supportedTypes, supportsIncrementalReasoning=$supportsIncrementalReasoning, " +
            "supportsCustomRules=$supportsCustomRules, supportsExplanation=$supportsExplanation, " +
            "supportsConsistencyChecking=$supportsConsistencyChecking, supportsClassification=$supportsClassification, " +
            "maxGraphSize=$maxGraphSize, typicalPerformance=$typicalPerformance)"
}

public enum class PerformanceProfile {
    FAST,      // RDFS, basic OWL
    MEDIUM,    // OWL-EL, OWL-QL
    SLOW       // OWL-DL, complex custom rules
}









