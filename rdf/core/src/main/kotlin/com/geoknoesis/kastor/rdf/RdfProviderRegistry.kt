// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

/**
 * Unified registry for RDF providers with enhanced capabilities.
 */
public object RdfProviderRegistry : ProviderRegistry {
    @Volatile
    private var delegate: ProviderRegistry = DefaultProviderRegistry()

    public fun setDelegate(registry: ProviderRegistry): Unit {
        delegate = registry
    }

    public fun resetDelegate(): Unit {
        delegate = DefaultProviderRegistry()
    }

    public override fun selectProvider(
        requirements: ProviderRequirements,
        preferredProviderId: String?,
        preferredVariantId: String?
    ): ProviderSelection? = delegate.selectProvider(requirements, preferredProviderId, preferredVariantId)

    public override fun register(provider: RdfProvider): Unit = delegate.register(provider)
    
    /**
     * Register multiple providers at once.
     * Useful for Android/KMP initialization where ServiceLoader may not work.
     * 
     * @param providers The providers to register
     * 
     */
    public fun registerAll(vararg providers: RdfProvider): Unit {
        providers.forEach { register(it) }
    }

    public override fun create(config: RdfConfig): RdfRepository = delegate.create(config)

    public override fun discoverProviders(): List<RdfProvider> = delegate.discoverProviders()

    public override fun getAllProviders(): List<RdfProvider> = delegate.getAllProviders()

    public override fun getSupportedTypes(): List<String> = delegate.getSupportedTypes()

    public override fun supports(providerId: String): Boolean = delegate.supports(providerId)

    public override fun supports(providerId: ProviderId): Boolean = delegate.supports(providerId)

    public override fun supportsVariant(providerId: String, variantId: String): Boolean =
        delegate.supportsVariant(providerId, variantId)

    public override fun supportsVariant(providerId: ProviderId, variantId: VariantId): Boolean =
        delegate.supportsVariant(providerId, variantId)

    public override fun isSupported(type: String): Boolean = delegate.isSupported(type)

    public override fun getProvider(providerId: String): RdfProvider? = delegate.getProvider(providerId)

    public override fun getProvider(providerId: ProviderId): RdfProvider? = delegate.getProvider(providerId)

    public override fun getProvidersByCategory(category: ProviderCategory): List<RdfProvider> =
        delegate.getProvidersByCategory(category)

    public override fun generateServiceDescription(
        providerId: String,
        serviceUri: String,
        variantId: String?
    ): RdfGraph? = delegate.generateServiceDescription(providerId, serviceUri, variantId)

    public override fun getAllServiceDescriptions(baseUri: String): Map<String, RdfGraph> =
        delegate.getAllServiceDescriptions(baseUri)

    public override fun discoverAllCapabilities(): Map<String, DetailedProviderCapabilities> =
        delegate.discoverAllCapabilities()

    public override fun supportsFeature(
        providerId: String,
        feature: String,
        variantId: String?
    ): Boolean = delegate.supportsFeature(providerId, feature, variantId)

    public override fun getSupportedFeatures(): Map<String, List<String>> =
        delegate.getSupportedFeatures()

    public override fun hasProviderWithFeature(feature: String): Boolean =
        delegate.hasProviderWithFeature(feature)

    public override fun getProviderStatistics(): Map<ProviderCategory, Int> =
        delegate.getProviderStatistics()
}

/**
 * Manages the default RDF provider.
 */
public object DefaultRdfProvider {
    /**
     * Default provider ID used when no provider is specified.
     */
    public const val DEFAULT_PROVIDER_ID: String = "memory"

    // Shared mutable selection on a singleton: @Volatile gives set()/get() across
    // threads a happens-before relationship (mirrors RdfProviderRegistry.delegate).
    @Volatile
    private var current: String = DEFAULT_PROVIDER_ID
    
    public fun set(provider: String): Unit {
        current = provider
    }

    public fun set(provider: ProviderId): Unit {
        current = provider.value
    }
    
    public fun get(): String = current

    public fun getId(): ProviderId = ProviderId(current)
}
