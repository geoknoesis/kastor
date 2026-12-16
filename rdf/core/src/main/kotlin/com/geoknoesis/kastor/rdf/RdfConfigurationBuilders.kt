// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

/**
 * ABI-safe fluent builder for [RdfConfig], suitable for both Java 21 and Kotlin callers.
 */
public class RdfConfigBuilder public constructor(source: RdfConfig = RdfConfig()) {
    private var providerId: String? = source.providerId
    private var variantId: String? = source.variantId
    private val options: MutableMap<String, String> = LinkedHashMap(source.options)
    private var requirements: ProviderRequirements? = source.requirements

    /** Sets the provider identifier. */
    public fun providerId(value: String?): RdfConfigBuilder = apply { providerId = value }

    /** Sets the provider identifier from a typed [ProviderId]. */
    public fun providerId(value: ProviderId?): RdfConfigBuilder = apply { providerId = value?.value }

    /** Sets the provider variant identifier. */
    public fun variantId(value: String?): RdfConfigBuilder = apply { variantId = value }

    /** Sets the provider variant identifier from a typed [VariantId]. */
    public fun variantId(value: VariantId?): RdfConfigBuilder = apply { variantId = value?.value }

    /** Adds or replaces a single provider option. */
    public fun option(key: String, value: String): RdfConfigBuilder = apply { options[key] = value }

    /** Replaces all provider options with a defensive copy of [values]. */
    public fun options(values: Map<String, String>): RdfConfigBuilder = apply {
        options.clear()
        options.putAll(values)
    }

    /** Sets the automatic provider selection requirements. */
    public fun requirements(value: ProviderRequirements?): RdfConfigBuilder = apply { requirements = value }

    /** Builds an immutable [RdfConfig]. */
    public fun build(): RdfConfig = RdfConfig(
        providerId = providerId,
        variantId = variantId,
        options = LinkedHashMap(options),
        requirements = requirements,
    )
}

/**
 * ABI-safe fluent builder for [ProviderRequirements], suitable for both Java 21 and Kotlin callers.
 */
public class ProviderRequirementsBuilder public constructor(source: ProviderRequirements = ProviderRequirements()) {
    private var providerCategory: ProviderCategory? = source.providerCategory
    private var supportsInference: Boolean? = source.supportsInference
    private var supportsTransactions: Boolean? = source.supportsTransactions
    private var supportsNamedGraphs: Boolean? = source.supportsNamedGraphs
    private var supportsUpdates: Boolean? = source.supportsUpdates
    private var supportsRdfStar: Boolean? = source.supportsRdfStar
    private var supportsFederation: Boolean? = source.supportsFederation
    private var supportsServiceDescription: Boolean? = source.supportsServiceDescription

    /** Sets the required provider category. */
    public fun providerCategory(value: ProviderCategory?): ProviderRequirementsBuilder = apply { providerCategory = value }

    /** Sets whether inference support is required (`true`), forbidden (`false`), or unconstrained (`null`). */
    public fun supportsInference(value: Boolean?): ProviderRequirementsBuilder = apply { supportsInference = value }

    /** Sets whether transaction support is required (`true`), forbidden (`false`), or unconstrained (`null`). */
    public fun supportsTransactions(value: Boolean?): ProviderRequirementsBuilder = apply { supportsTransactions = value }

    /** Sets whether named-graph support is required (`true`), forbidden (`false`), or unconstrained (`null`). */
    public fun supportsNamedGraphs(value: Boolean?): ProviderRequirementsBuilder = apply { supportsNamedGraphs = value }

    /** Sets whether SPARQL Update support is required (`true`), forbidden (`false`), or unconstrained (`null`). */
    public fun supportsUpdates(value: Boolean?): ProviderRequirementsBuilder = apply { supportsUpdates = value }

    /** Sets whether RDF-star / RDF 1.2 triple-term support is required (`true`), forbidden (`false`), or unconstrained (`null`). */
    public fun supportsRdfStar(value: Boolean?): ProviderRequirementsBuilder = apply { supportsRdfStar = value }

    /** Sets whether federation support is required (`true`), forbidden (`false`), or unconstrained (`null`). */
    public fun supportsFederation(value: Boolean?): ProviderRequirementsBuilder = apply { supportsFederation = value }

    /** Sets whether SPARQL service description support is required (`true`), forbidden (`false`), or unconstrained (`null`). */
    public fun supportsServiceDescription(value: Boolean?): ProviderRequirementsBuilder = apply { supportsServiceDescription = value }

    /** Builds an immutable [ProviderRequirements]. */
    public fun build(): ProviderRequirements = ProviderRequirements(
        providerCategory = providerCategory,
        supportsInference = supportsInference,
        supportsTransactions = supportsTransactions,
        supportsNamedGraphs = supportsNamedGraphs,
        supportsUpdates = supportsUpdates,
        supportsRdfStar = supportsRdfStar,
        supportsFederation = supportsFederation,
        supportsServiceDescription = supportsServiceDescription,
    )
}

/**
 * ABI-safe fluent builder for [UrlLoadOptions], suitable for both Java 21 and Kotlin callers.
 */
public class UrlLoadOptionsBuilder public constructor(source: UrlLoadOptions = UrlLoadOptions.DEFAULT) {
    private var allowedSchemes: Set<String> = LinkedHashSet(source.allowedSchemes)
    private var maxBytes: Long = source.maxBytes
    private var connectTimeoutMillis: Int = source.connectTimeoutMillis
    private var readTimeoutMillis: Int = source.readTimeoutMillis
    private var totalTimeoutMillis: Long = source.totalTimeoutMillis
    private var redirectPolicy: UrlRedirectPolicy = source.redirectPolicy
    private var addressPolicy: UrlAddressPolicy = source.addressPolicy

    /** Sets the allowed URL schemes. */
    public fun allowedSchemes(value: Set<String>): UrlLoadOptionsBuilder = apply { allowedSchemes = LinkedHashSet(value) }

    /** Sets the maximum response body size in bytes. */
    public fun maxBytes(value: Long): UrlLoadOptionsBuilder = apply { maxBytes = value }

    /** Sets the connection timeout in milliseconds. */
    public fun connectTimeoutMillis(value: Int): UrlLoadOptionsBuilder = apply { connectTimeoutMillis = value }

    /** Sets the per-read timeout in milliseconds. */
    public fun readTimeoutMillis(value: Int): UrlLoadOptionsBuilder = apply { readTimeoutMillis = value }

    /** Sets the overall load deadline in milliseconds (`0` disables the overall deadline). */
    public fun totalTimeoutMillis(value: Long): UrlLoadOptionsBuilder = apply { totalTimeoutMillis = value }

    /** Sets the HTTP redirect policy. */
    public fun redirectPolicy(value: UrlRedirectPolicy): UrlLoadOptionsBuilder = apply { redirectPolicy = value }

    /** Sets the target address policy (SSRF protection). */
    public fun addressPolicy(value: UrlAddressPolicy): UrlLoadOptionsBuilder = apply { addressPolicy = value }

    /** Builds a validated, immutable [UrlLoadOptions]. */
    public fun build(): UrlLoadOptions = UrlLoadOptions(
        allowedSchemes = allowedSchemes,
        maxBytes = maxBytes,
        connectTimeoutMillis = connectTimeoutMillis,
        readTimeoutMillis = readTimeoutMillis,
        totalTimeoutMillis = totalTimeoutMillis,
        redirectPolicy = redirectPolicy,
        addressPolicy = addressPolicy,
    )
}
