// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

/**
 * ABI-safe fluent builder for [ProviderCapabilities], avoiding the 26-parameter positional constructor
 * in both Kotlin and Java 21 callers.
 */
public class ProviderCapabilitiesBuilder(initial: ProviderCapabilities = ProviderCapabilities()) {
    private var rdfVersion: String = initial.rdfVersion
    private var supportsTripleTerms: Boolean = initial.supportsTripleTerms
    private var supportsInference: Boolean = initial.supportsInference
    private var supportsTransactions: Boolean = initial.supportsTransactions
    private var supportsNamedGraphs: Boolean = initial.supportsNamedGraphs
    private var supportsUpdates: Boolean = initial.supportsUpdates
    private var supportsRdfStar: Boolean = initial.supportsRdfStar
    private var supportsShacl: Boolean = initial.supportsShacl
    private var maxMemoryUsage: Long = initial.maxMemoryUsage
    private var sparqlVersion: String = initial.sparqlVersion
    private var supportsPropertyPaths: Boolean = initial.supportsPropertyPaths
    private var supportsAggregation: Boolean = initial.supportsAggregation
    private var supportsSubSelect: Boolean = initial.supportsSubSelect
    private var supportsFederation: Boolean = initial.supportsFederation
    private var supportsVersionDeclaration: Boolean = initial.supportsVersionDeclaration
    private var supportsServiceDescription: Boolean = initial.supportsServiceDescription
    private var supportedLanguages: List<String> = initial.supportedLanguages
    private var supportedResultFormats: List<String> = initial.supportedResultFormats
    private var supportedInputFormats: List<String> = initial.supportedInputFormats
    private var supportedOutputFormats: List<String> = initial.supportedOutputFormats
    private var extensionFunctions: List<SparqlExtensionFunction> = initial.extensionFunctions
    private var entailmentRegimes: List<String> = initial.entailmentRegimes
    private var namedGraphs: List<String> = initial.namedGraphs
    private var defaultGraphs: List<String> = initial.defaultGraphs
    private var sparqlFeatures: Set<SparqlFeature> = initial.sparqlFeatures
    private var supportsBaseDirection: Boolean = initial.supportsBaseDirection

    public fun rdfVersion(value: String): ProviderCapabilitiesBuilder = apply { rdfVersion = value }
    public fun supportsTripleTerms(value: Boolean): ProviderCapabilitiesBuilder = apply { supportsTripleTerms = value }
    public fun supportsInference(value: Boolean): ProviderCapabilitiesBuilder = apply { supportsInference = value }
    public fun supportsTransactions(value: Boolean): ProviderCapabilitiesBuilder = apply { supportsTransactions = value }
    public fun supportsNamedGraphs(value: Boolean): ProviderCapabilitiesBuilder = apply { supportsNamedGraphs = value }
    public fun supportsUpdates(value: Boolean): ProviderCapabilitiesBuilder = apply { supportsUpdates = value }
    public fun supportsRdfStar(value: Boolean): ProviderCapabilitiesBuilder = apply { supportsRdfStar = value }
    public fun supportsShacl(value: Boolean): ProviderCapabilitiesBuilder = apply { supportsShacl = value }
    public fun maxMemoryUsage(value: Long): ProviderCapabilitiesBuilder = apply { maxMemoryUsage = value }
    public fun sparqlVersion(value: String): ProviderCapabilitiesBuilder = apply { sparqlVersion = value }
    public fun supportsPropertyPaths(value: Boolean): ProviderCapabilitiesBuilder = apply { supportsPropertyPaths = value }
    public fun supportsAggregation(value: Boolean): ProviderCapabilitiesBuilder = apply { supportsAggregation = value }
    public fun supportsSubSelect(value: Boolean): ProviderCapabilitiesBuilder = apply { supportsSubSelect = value }
    public fun supportsFederation(value: Boolean): ProviderCapabilitiesBuilder = apply { supportsFederation = value }
    public fun supportsVersionDeclaration(value: Boolean): ProviderCapabilitiesBuilder = apply { supportsVersionDeclaration = value }
    public fun supportsServiceDescription(value: Boolean): ProviderCapabilitiesBuilder = apply { supportsServiceDescription = value }
    public fun supportedLanguages(value: List<String>): ProviderCapabilitiesBuilder = apply { supportedLanguages = value.toList() }
    public fun supportedResultFormats(value: List<String>): ProviderCapabilitiesBuilder = apply { supportedResultFormats = value.toList() }
    public fun supportedInputFormats(value: List<String>): ProviderCapabilitiesBuilder = apply { supportedInputFormats = value.toList() }
    public fun supportedOutputFormats(value: List<String>): ProviderCapabilitiesBuilder = apply { supportedOutputFormats = value.toList() }
    public fun extensionFunctions(value: List<SparqlExtensionFunction>): ProviderCapabilitiesBuilder = apply { extensionFunctions = value.toList() }
    public fun entailmentRegimes(value: List<String>): ProviderCapabilitiesBuilder = apply { entailmentRegimes = value.toList() }
    public fun namedGraphs(value: List<String>): ProviderCapabilitiesBuilder = apply { namedGraphs = value.toList() }
    public fun defaultGraphs(value: List<String>): ProviderCapabilitiesBuilder = apply { defaultGraphs = value.toList() }
    public fun sparqlFeatures(value: Set<SparqlFeature>): ProviderCapabilitiesBuilder = apply { sparqlFeatures = value.toSet() }
    public fun supportsBaseDirection(value: Boolean): ProviderCapabilitiesBuilder = apply { supportsBaseDirection = value }

    public fun build(): ProviderCapabilities = ProviderCapabilities(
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
}

/** Creates a [ProviderCapabilitiesBuilder] initialized with this instance's values. */
public fun ProviderCapabilities.toBuilder(): ProviderCapabilitiesBuilder = ProviderCapabilitiesBuilder(this)
