// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.reasoning

import java.time.Duration
import java.util.Objects

/**
 * Reasoner configuration.
 */
public class ReasonerConfig(
    public val reasonerType: ReasonerType,
    public val enabledRules: Set<ReasoningRule> = getDefaultRulesForType(reasonerType),
    public val timeout: Duration = Duration.ofMinutes(5),
    public val includeAxioms: Boolean = true,
    public val customRules: List<CustomRule> = emptyList(),
    public val parameters: Map<String, Any> = emptyMap(),

    // Large-scale reasoning options
    /** Defaults to false for whole-ontology DL reasoners ([ReasonerType.HERMIT], [ReasonerType.OWL_DL]) that cannot stream. */
    public val streamingMode: Boolean = reasonerType != ReasonerType.HERMIT && reasonerType != ReasonerType.OWL_DL,
    public val batchSize: Long = 10_000L,
    public val maxMemoryUsage: Long = 1024L * 1024L * 1024L, // 1GB
    public val enableIncrementalReasoning: Boolean = false,
    public val cacheResults: Boolean = false,
    public val materializationThreshold: Long = 1_000_000L
) {
    init {
        require(!timeout.isZero && !timeout.isNegative) {
            "ReasonerConfig.timeout must be positive, got $timeout"
        }
        require(materializationThreshold > 0L) {
            "ReasonerConfig.materializationThreshold must be positive, got $materializationThreshold"
        }
    }

    public fun copy(
        reasonerType: ReasonerType = this.reasonerType,
        enabledRules: Set<ReasoningRule> = this.enabledRules,
        timeout: Duration = this.timeout,
        includeAxioms: Boolean = this.includeAxioms,
        customRules: List<CustomRule> = this.customRules,
        parameters: Map<String, Any> = this.parameters,
        streamingMode: Boolean = this.streamingMode,
        batchSize: Long = this.batchSize,
        maxMemoryUsage: Long = this.maxMemoryUsage,
        enableIncrementalReasoning: Boolean = this.enableIncrementalReasoning,
        cacheResults: Boolean = this.cacheResults,
        materializationThreshold: Long = this.materializationThreshold,
    ): ReasonerConfig = ReasonerConfig(
        reasonerType = reasonerType,
        enabledRules = enabledRules,
        timeout = timeout,
        includeAxioms = includeAxioms,
        customRules = customRules,
        parameters = parameters,
        streamingMode = streamingMode,
        batchSize = batchSize,
        maxMemoryUsage = maxMemoryUsage,
        enableIncrementalReasoning = enableIncrementalReasoning,
        cacheResults = cacheResults,
        materializationThreshold = materializationThreshold,
    )

    public override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ReasonerConfig) return false
        return reasonerType == other.reasonerType &&
            enabledRules == other.enabledRules &&
            timeout == other.timeout &&
            includeAxioms == other.includeAxioms &&
            customRules == other.customRules &&
            parameters == other.parameters &&
            streamingMode == other.streamingMode &&
            batchSize == other.batchSize &&
            maxMemoryUsage == other.maxMemoryUsage &&
            enableIncrementalReasoning == other.enableIncrementalReasoning &&
            cacheResults == other.cacheResults &&
            materializationThreshold == other.materializationThreshold
    }

    public override fun hashCode(): Int = Objects.hash(
        reasonerType,
        enabledRules,
        timeout,
        includeAxioms,
        customRules,
        parameters,
        streamingMode,
        batchSize,
        maxMemoryUsage,
        enableIncrementalReasoning,
        cacheResults,
        materializationThreshold,
    )

    public override fun toString(): String =
        "ReasonerConfig(reasonerType=$reasonerType, enabledRules=$enabledRules, timeout=$timeout, " +
            "includeAxioms=$includeAxioms, customRules=$customRules, parameters=$parameters, " +
            "streamingMode=$streamingMode, batchSize=$batchSize, maxMemoryUsage=$maxMemoryUsage, " +
            "enableIncrementalReasoning=$enableIncrementalReasoning, cacheResults=$cacheResults, " +
            "materializationThreshold=$materializationThreshold)"

    public companion object {
        public fun default(): ReasonerConfig = ReasonerConfig(
            reasonerType = ReasonerType.RDFS,
            enabledRules = ReasoningRule.entries.toSet()
        )

        public fun rdfs(): ReasonerConfig = ReasonerConfig(
            reasonerType = ReasonerType.RDFS,
            enabledRules = setOf(
                ReasoningRule.RDFS_SUBCLASS,
                ReasoningRule.RDFS_SUBPROPERTY,
                ReasoningRule.RDFS_DOMAIN,
                ReasoningRule.RDFS_RANGE
            )
        )

        public fun owlEl(): ReasonerConfig = ReasonerConfig(
            reasonerType = ReasonerType.OWL_EL
        )

        public fun owlDl(): ReasonerConfig = ReasonerConfig(
            reasonerType = ReasonerType.OWL_DL,
            streamingMode = false,
            timeout = Duration.ofMinutes(10)
        )

        /** Recommended configuration for [type]; used by `RdfReasoning.reasoner(type)`. */
        public fun forType(type: ReasonerType): ReasonerConfig = when (type) {
            ReasonerType.HERMIT -> hermit()
            ReasonerType.OWL_DL -> owlDl()
            else -> ReasonerConfig(reasonerType = type)
        }

        public fun hermit(): ReasonerConfig =
            ReasonerConfig(
                reasonerType = ReasonerType.HERMIT,
                streamingMode = false,
                timeout = Duration.ofMinutes(10),
            )

        public fun forLargeGraphs(): ReasonerConfig = ReasonerConfig(
            reasonerType = ReasonerType.RDFS,
            streamingMode = true,
            batchSize = 50_000L,
            maxMemoryUsage = 2L * 1024L * 1024L * 1024L, // 2GB
            enableIncrementalReasoning = true,
            cacheResults = true,
            materializationThreshold = 100_000L
        )

        public fun forMemoryConstrained(): ReasonerConfig = ReasonerConfig(
            reasonerType = ReasonerType.RDFS,
            streamingMode = true,
            batchSize = 1_000L,
            maxMemoryUsage = 256L * 1024L * 1024L, // 256MB
            enableIncrementalReasoning = true,
            cacheResults = false,
            materializationThreshold = 10_000L
        )
    }
}

public enum class ReasonerType {
    RDFS, OWL_EL, OWL_QL, OWL_RL, OWL_DL, CUSTOM, PELLET, HERMIT, FACT_PLUS_PLUS,

    /** Jena OWL Micro rule reasoner — fast, incomplete OWL fragment. */
    OWL_MICRO,
}

public enum class ReasoningRule {
    // RDFS Rules
    RDFS_SUBCLASS, RDFS_SUBPROPERTY, RDFS_DOMAIN, RDFS_RANGE,

    // OWL Rules
    OWL_EQUIVALENT_CLASS, OWL_DISJOINT_CLASS, OWL_FUNCTIONAL_PROPERTY,
    OWL_INVERSE_FUNCTIONAL_PROPERTY, OWL_SYMMETRIC_PROPERTY,
    OWL_TRANSITIVE_PROPERTY, OWL_SAME_AS, OWL_DIFFERENT_FROM,
    OWL_INVERSE_OF, OWL_UNION_OF, OWL_INTERSECTION_OF,

    // Custom Rules
    CUSTOM_RULE
}

public class CustomRule(
    public val name: String,
    public val pattern: String, // SPARQL-like pattern
    public val conclusion: String,
    public val description: String = "",
) {
    public fun copy(
        name: String = this.name,
        pattern: String = this.pattern,
        conclusion: String = this.conclusion,
        description: String = this.description,
    ): CustomRule = CustomRule(name = name, pattern = pattern, conclusion = conclusion, description = description)

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is CustomRule &&
                name == other.name &&
                pattern == other.pattern &&
                conclusion == other.conclusion &&
                description == other.description
            )

    public override fun hashCode(): Int = java.util.Objects.hash(name, pattern, conclusion, description)

    public override fun toString(): String =
        "CustomRule(name=$name, pattern=$pattern, conclusion=$conclusion, description=$description)"
}

/**
 * Get default rules for a reasoner type.
 */
private fun getDefaultRulesForType(type: ReasonerType): Set<ReasoningRule> {
    return when (type) {
        ReasonerType.RDFS -> setOf(
            ReasoningRule.RDFS_SUBCLASS,
            ReasoningRule.RDFS_SUBPROPERTY,
            ReasoningRule.RDFS_DOMAIN,
            ReasoningRule.RDFS_RANGE
        )
        ReasonerType.OWL_EL -> setOf(
            ReasoningRule.RDFS_SUBCLASS,
            ReasoningRule.RDFS_SUBPROPERTY,
            ReasoningRule.OWL_EQUIVALENT_CLASS,
            ReasoningRule.OWL_DISJOINT_CLASS
        )
        ReasonerType.OWL_RL -> setOf(
            ReasoningRule.RDFS_SUBCLASS,
            ReasoningRule.RDFS_SUBPROPERTY,
            ReasoningRule.OWL_FUNCTIONAL_PROPERTY,
            ReasoningRule.OWL_INVERSE_FUNCTIONAL_PROPERTY,
            ReasoningRule.OWL_SYMMETRIC_PROPERTY,
            ReasoningRule.OWL_TRANSITIVE_PROPERTY
        )
        ReasonerType.OWL_DL -> ReasoningRule.entries.toSet()
        ReasonerType.HERMIT -> ReasoningRule.entries.toSet()
        ReasonerType.CUSTOM -> emptySet()
        else -> emptySet()
    }
}









