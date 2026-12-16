// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

/**
 * Configuration for RDF repositories.
 */
public class RdfConfig(
    public val providerId: String? = null,
    public val variantId: String? = null,
    public val options: Map<String, String> = emptyMap(),
    public val requirements: ProviderRequirements? = null,
) {
    public fun copy(
        providerId: String? = this.providerId,
        variantId: String? = this.variantId,
        options: Map<String, String> = this.options,
        requirements: ProviderRequirements? = this.requirements,
    ): RdfConfig = RdfConfig(
        providerId = providerId,
        variantId = variantId,
        options = options,
        requirements = requirements,
    )

    public override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RdfConfig) return false
        return providerId == other.providerId &&
            variantId == other.variantId &&
            options == other.options &&
            requirements == other.requirements
    }

    public override fun hashCode(): Int {
        var result = providerId?.hashCode() ?: 0
        result = 31 * result + (variantId?.hashCode() ?: 0)
        result = 31 * result + options.hashCode()
        result = 31 * result + (requirements?.hashCode() ?: 0)
        return result
    }

    /** Option values may contain credentials, including in URLs or provider-specific keys. */
    public override fun toString(): String =
        "RdfConfig(providerId=$providerId, variantId=$variantId, options=<redacted>, requirements=$requirements)"

    public fun providerIdTyped(): ProviderId? = providerId?.let(::ProviderId)

    public fun variantIdTyped(): VariantId? = variantId?.let(::VariantId)

    /** Returns a mutable [RdfConfigBuilder] initialized from this configuration. */
    public fun toBuilder(): RdfConfigBuilder = RdfConfigBuilder(this)

    public companion object {
        /** Returns a fresh [RdfConfigBuilder] with default settings. */
        @JvmStatic
        public fun builder(): RdfConfigBuilder = RdfConfigBuilder()

        @JvmStatic
        @JvmOverloads
        public fun of(
            providerId: ProviderId?,
            variantId: VariantId? = null,
            options: Map<String, String> = emptyMap(),
            requirements: ProviderRequirements? = null,
        ): RdfConfig = RdfConfig(providerId?.value, variantId?.value, options, requirements)
    }
}

/**
 * Typed provider identifier to avoid stringly-typed APIs.
 */
public class ProviderId(public val value: String) {
    public companion object {
        @JvmStatic
        public fun of(value: String): ProviderId = ProviderId(value)
    }

    public override fun equals(other: Any?): Boolean = this === other || (other is ProviderId && value == other.value)
    public override fun hashCode(): Int = value.hashCode()
    public override fun toString(): String = "ProviderId(value=$value)"
}

/**
 * Typed provider variant identifier to avoid stringly-typed APIs.
 */
public class VariantId(public val value: String) {
    public companion object {
        @JvmStatic
        public fun of(value: String): VariantId = VariantId(value)
    }

    public override fun equals(other: Any?): Boolean = this === other || (other is VariantId && value == other.value)
    public override fun hashCode(): Int = value.hashCode()
    public override fun toString(): String = "VariantId(value=$value)"
}

/**
 * Provider variant metadata.
 */
public class RdfVariant(
    public val id: String,
    public val description: String = "",
    public val defaultOptions: Map<String, String> = emptyMap(),
) {
    public fun copy(
        id: String = this.id,
        description: String = this.description,
        defaultOptions: Map<String, String> = this.defaultOptions,
    ): RdfVariant = RdfVariant(id = id, description = description, defaultOptions = defaultOptions)

    public override fun equals(other: Any?): Boolean =
        this === other || (other is RdfVariant && id == other.id && description == other.description && defaultOptions == other.defaultOptions)

    public override fun hashCode(): Int = java.util.Objects.hash(id, description, defaultOptions)

    public override fun toString(): String =
        "RdfVariant(id=$id, description=$description, defaultOptions=$defaultOptions)"
}

/**
 * Selection requirements for provider discovery.
 * null means "don't care", true means "must support", false means "must not support".
 */
public class ProviderRequirements(
    public val providerCategory: ProviderCategory? = null,
    public val supportsInference: Boolean? = null,
    public val supportsTransactions: Boolean? = null,
    public val supportsNamedGraphs: Boolean? = null,
    public val supportsUpdates: Boolean? = null,
    public val supportsRdfStar: Boolean? = null,
    public val supportsFederation: Boolean? = null,
    public val supportsServiceDescription: Boolean? = null,
) {
    public fun copy(
        providerCategory: ProviderCategory? = this.providerCategory,
        supportsInference: Boolean? = this.supportsInference,
        supportsTransactions: Boolean? = this.supportsTransactions,
        supportsNamedGraphs: Boolean? = this.supportsNamedGraphs,
        supportsUpdates: Boolean? = this.supportsUpdates,
        supportsRdfStar: Boolean? = this.supportsRdfStar,
        supportsFederation: Boolean? = this.supportsFederation,
        supportsServiceDescription: Boolean? = this.supportsServiceDescription,
    ): ProviderRequirements = ProviderRequirements(
        providerCategory = providerCategory,
        supportsInference = supportsInference,
        supportsTransactions = supportsTransactions,
        supportsNamedGraphs = supportsNamedGraphs,
        supportsUpdates = supportsUpdates,
        supportsRdfStar = supportsRdfStar,
        supportsFederation = supportsFederation,
        supportsServiceDescription = supportsServiceDescription,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ProviderRequirements &&
                providerCategory == other.providerCategory &&
                supportsInference == other.supportsInference &&
                supportsTransactions == other.supportsTransactions &&
                supportsNamedGraphs == other.supportsNamedGraphs &&
                supportsUpdates == other.supportsUpdates &&
                supportsRdfStar == other.supportsRdfStar &&
                supportsFederation == other.supportsFederation &&
                supportsServiceDescription == other.supportsServiceDescription
            )

    public override fun hashCode(): Int = java.util.Objects.hash(
        providerCategory, supportsInference, supportsTransactions, supportsNamedGraphs,
        supportsUpdates, supportsRdfStar, supportsFederation, supportsServiceDescription,
    )

    public override fun toString(): String =
        "ProviderRequirements(providerCategory=$providerCategory, supportsInference=$supportsInference, " +
            "supportsTransactions=$supportsTransactions, supportsNamedGraphs=$supportsNamedGraphs, " +
            "supportsUpdates=$supportsUpdates, supportsRdfStar=$supportsRdfStar, " +
            "supportsFederation=$supportsFederation, supportsServiceDescription=$supportsServiceDescription)"

    /** Returns a mutable [ProviderRequirementsBuilder] initialized from these requirements. */
    public fun toBuilder(): ProviderRequirementsBuilder = ProviderRequirementsBuilder(this)

    public companion object {
        /** Returns a fresh [ProviderRequirementsBuilder] with all criteria unconstrained. */
        @JvmStatic
        public fun builder(): ProviderRequirementsBuilder = ProviderRequirementsBuilder()
    }
}

/**
 * Describes a SPARQL extension function that an engine provides (metadata only: name, argument and return types), as
 * listed in capabilities and service descriptions. Kastor never executes it. For a custom function that Kastor runs
 * for one query, see [SparqlFunction] and [SandboxedSelectQuery.functions].
 */
public class SparqlExtensionFunction(
    public val iri: String,
    public val name: String,
    public val description: String,
    public val argumentTypes: List<String> = emptyList(),
    public val returnType: String? = null,
    public val isAggregate: Boolean = false,
    public val isBuiltIn: Boolean = true,
) {
    public fun copy(
        iri: String = this.iri,
        name: String = this.name,
        description: String = this.description,
        argumentTypes: List<String> = this.argumentTypes,
        returnType: String? = this.returnType,
        isAggregate: Boolean = this.isAggregate,
        isBuiltIn: Boolean = this.isBuiltIn,
    ): SparqlExtensionFunction = SparqlExtensionFunction(
        iri = iri,
        name = name,
        description = description,
        argumentTypes = argumentTypes,
        returnType = returnType,
        isAggregate = isAggregate,
        isBuiltIn = isBuiltIn,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is SparqlExtensionFunction &&
                iri == other.iri &&
                name == other.name &&
                description == other.description &&
                argumentTypes == other.argumentTypes &&
                returnType == other.returnType &&
                isAggregate == other.isAggregate &&
                isBuiltIn == other.isBuiltIn
            )

    public override fun hashCode(): Int =
        java.util.Objects.hash(iri, name, description, argumentTypes, returnType, isAggregate, isBuiltIn)

    public override fun toString(): String =
        "SparqlExtensionFunction(iri=$iri, name=$name, description=$description, argumentTypes=$argumentTypes, " +
            "returnType=$returnType, isAggregate=$isAggregate, isBuiltIn=$isBuiltIn)"
}

/**
 * Categories of RDF providers.
 */
public enum class ProviderCategory {
    RDF_STORE,              // Jena, RDF4J, etc.
    SPARQL_ENDPOINT,        // Remote SPARQL endpoints
    REASONER,               // Inference engines
    SHACL_VALIDATOR,        // SHACL validation
    SERVICE_DESCRIPTION,    // SPARQL service description
    FEDERATION,             // Federated query support
}

/**
 * Detailed provider capabilities with extended information.
 */
public class DetailedProviderCapabilities(
    public val basic: ProviderCapabilities,
    public val providerCategory: ProviderCategory,
    public val supportedSparqlFeatures: Map<String, Boolean>,
    public val sparqlFeatures: Set<SparqlFeature> = emptySet(),
    public val customExtensionFunctions: List<SparqlExtensionFunction>,
    public val performanceMetrics: PerformanceMetrics? = null,
    public val limitations: List<String> = emptyList(),
) {
    public fun copy(
        basic: ProviderCapabilities = this.basic,
        providerCategory: ProviderCategory = this.providerCategory,
        supportedSparqlFeatures: Map<String, Boolean> = this.supportedSparqlFeatures,
        sparqlFeatures: Set<SparqlFeature> = this.sparqlFeatures,
        customExtensionFunctions: List<SparqlExtensionFunction> = this.customExtensionFunctions,
        performanceMetrics: PerformanceMetrics? = this.performanceMetrics,
        limitations: List<String> = this.limitations,
    ): DetailedProviderCapabilities = DetailedProviderCapabilities(
        basic = basic,
        providerCategory = providerCategory,
        supportedSparqlFeatures = supportedSparqlFeatures,
        sparqlFeatures = sparqlFeatures,
        customExtensionFunctions = customExtensionFunctions,
        performanceMetrics = performanceMetrics,
        limitations = limitations,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is DetailedProviderCapabilities &&
                basic == other.basic &&
                providerCategory == other.providerCategory &&
                supportedSparqlFeatures == other.supportedSparqlFeatures &&
                sparqlFeatures == other.sparqlFeatures &&
                customExtensionFunctions == other.customExtensionFunctions &&
                performanceMetrics == other.performanceMetrics &&
                limitations == other.limitations
            )

    public override fun hashCode(): Int = java.util.Objects.hash(
        basic, providerCategory, supportedSparqlFeatures, sparqlFeatures,
        customExtensionFunctions, performanceMetrics, limitations,
    )

    public override fun toString(): String =
        "DetailedProviderCapabilities(basic=$basic, providerCategory=$providerCategory, " +
            "supportedSparqlFeatures=$supportedSparqlFeatures, sparqlFeatures=$sparqlFeatures, " +
            "customExtensionFunctions=$customExtensionFunctions, performanceMetrics=$performanceMetrics, " +
            "limitations=$limitations)"
}

/**
 * Performance metrics for the provider.
 */
public class PerformanceMetrics(
    public val maxQueryComplexity: Int,
    public val maxResultSize: Long,
    public val averageResponseTime: Double,
    public val concurrentQueryLimit: Int,
    public val memoryUsageLimit: Long,
) {
    public fun copy(
        maxQueryComplexity: Int = this.maxQueryComplexity,
        maxResultSize: Long = this.maxResultSize,
        averageResponseTime: Double = this.averageResponseTime,
        concurrentQueryLimit: Int = this.concurrentQueryLimit,
        memoryUsageLimit: Long = this.memoryUsageLimit,
    ): PerformanceMetrics = PerformanceMetrics(
        maxQueryComplexity = maxQueryComplexity,
        maxResultSize = maxResultSize,
        averageResponseTime = averageResponseTime,
        concurrentQueryLimit = concurrentQueryLimit,
        memoryUsageLimit = memoryUsageLimit,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is PerformanceMetrics &&
                maxQueryComplexity == other.maxQueryComplexity &&
                maxResultSize == other.maxResultSize &&
                averageResponseTime.compareTo(other.averageResponseTime) == 0 &&
                concurrentQueryLimit == other.concurrentQueryLimit &&
                memoryUsageLimit == other.memoryUsageLimit
            )

    public override fun hashCode(): Int = java.util.Objects.hash(
        maxQueryComplexity, maxResultSize, averageResponseTime, concurrentQueryLimit, memoryUsageLimit,
    )

    public override fun toString(): String =
        "PerformanceMetrics(maxQueryComplexity=$maxQueryComplexity, maxResultSize=$maxResultSize, " +
            "averageResponseTime=$averageResponseTime, concurrentQueryLimit=$concurrentQueryLimit, " +
            "memoryUsageLimit=$memoryUsageLimit)"
}

/**
 * Enhanced provider capabilities with SPARQL 1.2 support.
 */
public class ProviderCapabilities(
    /**
     * The RDF specification version this provider conforms to. `"1.1"` for
     * the bundled in-memory provider; `"1.2"` for Jena/RDF4J in their current
     * pinned versions.
     */
    public val rdfVersion: String = "1.1",
    /**
     * True if the provider supports RDF 1.2 triple terms (`<<( s p o )>>`)
     * including `rdf:reifies`. False on legacy RDF 1.1-only providers.
     */
    public val supportsTripleTerms: Boolean = false,
    public val supportsInference: Boolean = false,
    public val supportsTransactions: Boolean = false,
    public val supportsNamedGraphs: Boolean = false,
    public val supportsUpdates: Boolean = false,
    /**
     * True if the provider preserves RDF-star quoted triples (legacy semantics)
     * during round-trip. In RDF 1.2 [supportsTripleTerms] is the relevant flag;
     * this field stays for backwards compatibility.
     */
    public val supportsRdfStar: Boolean = false,
    /** True if the provider validates writes against SHACL shapes (e.g. RDF4J `ShaclSail`). */
    public val supportsShacl: Boolean = false,
    public val maxMemoryUsage: Long = Long.MAX_VALUE,
    public val sparqlVersion: String = "1.1",
    public val supportsPropertyPaths: Boolean = false,
    public val supportsAggregation: Boolean = false,
    public val supportsSubSelect: Boolean = false,
    public val supportsFederation: Boolean = false,
    public val supportsVersionDeclaration: Boolean = false,
    public val supportsServiceDescription: Boolean = false,
    public val supportedLanguages: List<String> = emptyList(),
    public val supportedResultFormats: List<String> = emptyList(),
    public val supportedInputFormats: List<String> = emptyList(),
    public val supportedOutputFormats: List<String> = emptyList(),
    public val extensionFunctions: List<SparqlExtensionFunction> = emptyList(),
    public val entailmentRegimes: List<String> = emptyList(),
    public val namedGraphs: List<String> = emptyList(),
    public val defaultGraphs: List<String> = emptyList(),
    public val sparqlFeatures: Set<SparqlFeature> = emptySet(),
    /**
     * True if the provider stores the RDF 1.2 base direction of `rdf:dirLangString` literals natively,
     * so a [LangString] with a [Direction] round-trips as a directional literal in storage, SPARQL and
     * serializers (Jena, the in-memory provider).
     */
    public val supportsBaseDirection: Boolean = false,
) {
    public fun copy(
        rdfVersion: String = this.rdfVersion,
        supportsTripleTerms: Boolean = this.supportsTripleTerms,
        supportsInference: Boolean = this.supportsInference,
        supportsTransactions: Boolean = this.supportsTransactions,
        supportsNamedGraphs: Boolean = this.supportsNamedGraphs,
        supportsUpdates: Boolean = this.supportsUpdates,
        supportsRdfStar: Boolean = this.supportsRdfStar,
        supportsShacl: Boolean = this.supportsShacl,
        maxMemoryUsage: Long = this.maxMemoryUsage,
        sparqlVersion: String = this.sparqlVersion,
        supportsPropertyPaths: Boolean = this.supportsPropertyPaths,
        supportsAggregation: Boolean = this.supportsAggregation,
        supportsSubSelect: Boolean = this.supportsSubSelect,
        supportsFederation: Boolean = this.supportsFederation,
        supportsVersionDeclaration: Boolean = this.supportsVersionDeclaration,
        supportsServiceDescription: Boolean = this.supportsServiceDescription,
        supportedLanguages: List<String> = this.supportedLanguages,
        supportedResultFormats: List<String> = this.supportedResultFormats,
        supportedInputFormats: List<String> = this.supportedInputFormats,
        supportedOutputFormats: List<String> = this.supportedOutputFormats,
        extensionFunctions: List<SparqlExtensionFunction> = this.extensionFunctions,
        entailmentRegimes: List<String> = this.entailmentRegimes,
        namedGraphs: List<String> = this.namedGraphs,
        defaultGraphs: List<String> = this.defaultGraphs,
        sparqlFeatures: Set<SparqlFeature> = this.sparqlFeatures,
        supportsBaseDirection: Boolean = this.supportsBaseDirection,
    ): ProviderCapabilities = ProviderCapabilities(
        rdfVersion = rdfVersion,
        supportsTripleTerms = supportsTripleTerms,
        supportsInference = supportsInference,
        supportsTransactions = supportsTransactions,
        supportsNamedGraphs = supportsNamedGraphs,
        supportsUpdates = supportsUpdates,
        supportsRdfStar = supportsRdfStar,
        supportsShacl = supportsShacl,
        maxMemoryUsage = maxMemoryUsage,
        sparqlVersion = sparqlVersion,
        supportsPropertyPaths = supportsPropertyPaths,
        supportsAggregation = supportsAggregation,
        supportsSubSelect = supportsSubSelect,
        supportsFederation = supportsFederation,
        supportsVersionDeclaration = supportsVersionDeclaration,
        supportsServiceDescription = supportsServiceDescription,
        supportedLanguages = supportedLanguages,
        supportedResultFormats = supportedResultFormats,
        supportedInputFormats = supportedInputFormats,
        supportedOutputFormats = supportedOutputFormats,
        extensionFunctions = extensionFunctions,
        entailmentRegimes = entailmentRegimes,
        namedGraphs = namedGraphs,
        defaultGraphs = defaultGraphs,
        sparqlFeatures = sparqlFeatures,
        supportsBaseDirection = supportsBaseDirection,
    )

    public override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ProviderCapabilities) return false
        return rdfVersion == other.rdfVersion &&
            supportsTripleTerms == other.supportsTripleTerms &&
            supportsInference == other.supportsInference &&
            supportsTransactions == other.supportsTransactions &&
            supportsNamedGraphs == other.supportsNamedGraphs &&
            supportsUpdates == other.supportsUpdates &&
            supportsRdfStar == other.supportsRdfStar &&
            supportsShacl == other.supportsShacl &&
            maxMemoryUsage == other.maxMemoryUsage &&
            sparqlVersion == other.sparqlVersion &&
            supportsPropertyPaths == other.supportsPropertyPaths &&
            supportsAggregation == other.supportsAggregation &&
            supportsSubSelect == other.supportsSubSelect &&
            supportsFederation == other.supportsFederation &&
            supportsVersionDeclaration == other.supportsVersionDeclaration &&
            supportsServiceDescription == other.supportsServiceDescription &&
            supportedLanguages == other.supportedLanguages &&
            supportedResultFormats == other.supportedResultFormats &&
            supportedInputFormats == other.supportedInputFormats &&
            supportedOutputFormats == other.supportedOutputFormats &&
            extensionFunctions == other.extensionFunctions &&
            entailmentRegimes == other.entailmentRegimes &&
            namedGraphs == other.namedGraphs &&
            defaultGraphs == other.defaultGraphs &&
            sparqlFeatures == other.sparqlFeatures &&
            supportsBaseDirection == other.supportsBaseDirection
    }

    public override fun hashCode(): Int {
        var result = rdfVersion.hashCode()
        result = 31 * result + supportsTripleTerms.hashCode()
        result = 31 * result + supportsInference.hashCode()
        result = 31 * result + supportsTransactions.hashCode()
        result = 31 * result + supportsNamedGraphs.hashCode()
        result = 31 * result + supportsUpdates.hashCode()
        result = 31 * result + supportsRdfStar.hashCode()
        result = 31 * result + supportsShacl.hashCode()
        result = 31 * result + maxMemoryUsage.hashCode()
        result = 31 * result + sparqlVersion.hashCode()
        result = 31 * result + supportsPropertyPaths.hashCode()
        result = 31 * result + supportsAggregation.hashCode()
        result = 31 * result + supportsSubSelect.hashCode()
        result = 31 * result + supportsFederation.hashCode()
        result = 31 * result + supportsVersionDeclaration.hashCode()
        result = 31 * result + supportsServiceDescription.hashCode()
        result = 31 * result + supportedLanguages.hashCode()
        result = 31 * result + supportedResultFormats.hashCode()
        result = 31 * result + supportedInputFormats.hashCode()
        result = 31 * result + supportedOutputFormats.hashCode()
        result = 31 * result + extensionFunctions.hashCode()
        result = 31 * result + entailmentRegimes.hashCode()
        result = 31 * result + namedGraphs.hashCode()
        result = 31 * result + defaultGraphs.hashCode()
        result = 31 * result + sparqlFeatures.hashCode()
        result = 31 * result + supportsBaseDirection.hashCode()
        return result
    }

    public override fun toString(): String =
        "ProviderCapabilities(rdfVersion=$rdfVersion, supportsTripleTerms=$supportsTripleTerms, " +
            "supportsInference=$supportsInference, supportsTransactions=$supportsTransactions, " +
            "supportsNamedGraphs=$supportsNamedGraphs, supportsUpdates=$supportsUpdates, " +
            "supportsRdfStar=$supportsRdfStar, supportsShacl=$supportsShacl, maxMemoryUsage=$maxMemoryUsage, " +
            "sparqlVersion=$sparqlVersion, supportsPropertyPaths=$supportsPropertyPaths, " +
            "supportsAggregation=$supportsAggregation, supportsSubSelect=$supportsSubSelect, " +
            "supportsFederation=$supportsFederation, supportsVersionDeclaration=$supportsVersionDeclaration, " +
            "supportsServiceDescription=$supportsServiceDescription, supportedLanguages=$supportedLanguages, " +
            "supportedResultFormats=$supportedResultFormats, supportedInputFormats=$supportedInputFormats, " +
            "supportedOutputFormats=$supportedOutputFormats, extensionFunctions=$extensionFunctions, " +
            "entailmentRegimes=$entailmentRegimes, namedGraphs=$namedGraphs, defaultGraphs=$defaultGraphs, " +
            "sparqlFeatures=$sparqlFeatures, supportsBaseDirection=$supportsBaseDirection)"
}

/**
 * Canonical SPARQL feature identifiers for typed capability checks.
 */
public enum class SparqlFeature {
    RDF_STAR,
    PROPERTY_PATHS,
    AGGREGATION,
    SUBSELECT,
    INFERENCE,
    ENTAILMENT,
    FEDERATION,
    SERVICE_DESCRIPTION,
    VERSION_DECLARATION,
}
