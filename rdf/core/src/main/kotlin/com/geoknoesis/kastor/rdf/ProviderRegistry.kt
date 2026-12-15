// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

import com.geoknoesis.kastor.rdf.provider.MemoryGraph
import com.geoknoesis.kastor.rdf.provider.MemoryRepositoryProvider
import java.util.ServiceLoader
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

public data class ProviderSelection(public val provider: RdfProvider, public val variantId: String)

public interface ProviderRegistry {
    public fun selectProvider(
        requirements: ProviderRequirements,
        preferredProviderId: String? = null,
        preferredVariantId: String? = null
    ): ProviderSelection?

    public fun register(provider: RdfProvider): Unit

    /**
     * Create a repository for [config] with the provider and variant it selects.
     *
     * @throws IllegalArgumentException if [config] names a provider that is not registered, a variant it does not
     *   have or requirements it does not meet, or if no provider is registered at all
     * @throws RdfProviderException if no registered provider offers a requested variant or inference
     * @throws RdfException if the selected provider fails to create the repository
     */
    @Throws(RdfException::class)
    public fun create(config: RdfConfig): RdfRepository

    public fun discoverProviders(): List<RdfProvider>

    public fun getAllProviders(): List<RdfProvider> = discoverProviders()

    public fun getSupportedTypes(): List<String>

    public fun supports(providerId: String): Boolean

    public fun supports(providerId: ProviderId): Boolean = supports(providerId.value)

    public fun supportsVariant(providerId: String, variantId: String): Boolean

    public fun supportsVariant(providerId: ProviderId, variantId: VariantId): Boolean =
        supportsVariant(providerId.value, variantId.value)

    public fun isSupported(type: String): Boolean = supports(type)

    public fun getProvider(providerId: String): RdfProvider?

    public fun getProvider(providerId: ProviderId): RdfProvider? = getProvider(providerId.value)

    public fun getProvidersByCategory(category: ProviderCategory): List<RdfProvider>

    public fun generateServiceDescription(
        providerId: String,
        serviceUri: String,
        variantId: String? = null
    ): RdfGraph?

    public fun getAllServiceDescriptions(baseUri: String): Map<String, RdfGraph>

    public fun discoverAllCapabilities(): Map<String, DetailedProviderCapabilities>

    public fun supportsFeature(providerId: String, feature: String, variantId: String? = null): Boolean

    public fun getSupportedFeatures(): Map<String, List<String>>

    public fun hasProviderWithFeature(feature: String): Boolean

    public fun getProviderStatistics(): Map<ProviderCategory, Int>
}

/**
 * Default registry. Providers are kept in a deterministic order - descending
 * [RdfProvider.priority], then registration order (ServiceLoader discovery order for
 * auto-discovered providers) - which [discoverProviders] and every format-based lookup use.
 */
public class DefaultProviderRegistry(
    private val autoDiscover: Boolean = true,
    private val registerDefaultMemoryProvider: Boolean = true,
    private val discoveryErrorHandler: (Throwable) -> Unit = {}
) : ProviderRegistry {
    private class Registration(val provider: RdfProvider, val sequence: Long)

    private val lock = ReentrantReadWriteLock()
    private val providers = LinkedHashMap<String, Registration>()
    private val providersByType = LinkedHashMap<String, RdfProvider>()
    private var nextSequence = 0L
    /** The errors of the latest discovery run only: each run replaces the list, so it never grows across runs. */
    @Volatile private var discoveryErrors: List<Throwable> = emptyList()

    init {
        if (registerDefaultMemoryProvider) {
            register(MemoryRepositoryProvider())
        }
        if (autoDiscover) {
            discoverWithServiceLoader()
        }
    }

    private fun orderedProviders(): List<RdfProvider> = lock.read {
        providers.values
            .sortedWith(compareByDescending<Registration> { it.provider.priority }.thenBy { it.sequence })
            .map { it.provider }
    }

    public override fun selectProvider(
        requirements: ProviderRequirements,
        preferredProviderId: String?,
        preferredVariantId: String?
    ): ProviderSelection? {
        val ordered = orderedProviders()
        val candidates = ordered.filter { it.id == preferredProviderId } + ordered.filterNot { it.id == preferredProviderId }
        candidates.forEach { provider ->
            val variants = if (preferredVariantId != null) {
                provider.variants().filter { it.id == preferredVariantId }
            } else {
                provider.variants()
            }
            variants.forEach { variant ->
                if (matchesRequirements(provider, variant.id, requirements)) {
                    return ProviderSelection(provider, variant.id)
                }
            }
        }
        return null
    }

    /** Registers [provider], replacing (in place, keeping its position) any provider with the same id. */
    public override fun register(provider: RdfProvider): Unit {
        lock.write {
            val previous = providers[provider.id]
            if (previous != null) {
                providersByType.entries.removeIf { it.value === previous.provider }
            }
            providers[provider.id] = Registration(provider, previous?.sequence ?: nextSequence++)
            provider.variants().forEach { variant ->
                providersByType[toTypeKey(provider.id, variant.id)] = provider
            }
        }
    }

    public override fun create(config: RdfConfig): RdfRepository {
        val selection = resolveSelection(config)
            ?: throw IllegalArgumentException("No provider found for repository config: $config")
        val variant = selection.provider.variants().firstOrNull { it.id == selection.variantId }
        val mergedOptions = (variant?.defaultOptions ?: emptyMap()) + config.options
        val mergedConfig = config.copy(
            providerId = selection.provider.id,
            variantId = selection.variantId,
            options = mergedOptions
        )
        return selection.provider.createRepository(selection.variantId, mergedConfig)
    }

    public override fun discoverProviders(): List<RdfProvider> = orderedProviders()

    public override fun getSupportedTypes(): List<String> = lock.read { providersByType.keys.toList() }

    public override fun supports(providerId: String): Boolean = lock.read {
        providers.containsKey(providerId)
    }

    public override fun supportsVariant(providerId: String, variantId: String): Boolean {
        return lock.read {
            providersByType.containsKey(toTypeKey(providerId, variantId))
        }
    }

    public override fun getProvider(providerId: String): RdfProvider? = lock.read {
        providers[providerId]?.provider
    }

    public override fun getProvidersByCategory(category: ProviderCategory): List<RdfProvider> =
        orderedProviders().filter { it.getProviderCategory() == category }

    public override fun generateServiceDescription(
        providerId: String,
        serviceUri: String,
        variantId: String?
    ): RdfGraph? {
        val provider = getProvider(providerId) ?: return null
        val resolvedVariant = variantId ?: provider.defaultVariantId()
        return provider.generateServiceDescription(serviceUri, resolvedVariant)
    }

    public override fun getAllServiceDescriptions(baseUri: String): Map<String, RdfGraph> {
        return orderedProviders().associate { provider ->
            val serviceUri = "$baseUri/${provider.id}"
            provider.id to (provider.generateServiceDescription(serviceUri, provider.defaultVariantId()) ?: MemoryGraph(emptyList()))
        }
    }

    public override fun discoverAllCapabilities(): Map<String, DetailedProviderCapabilities> {
        return orderedProviders().associate { provider ->
            provider.id to provider.getDetailedCapabilities(provider.defaultVariantId())
        }
    }

    public override fun supportsFeature(providerId: String, feature: String, variantId: String?): Boolean {
        val provider = getProvider(providerId) ?: return false
        val capabilities = provider.getDetailedCapabilities(variantId ?: provider.defaultVariantId())
        return capabilities.supportedSparqlFeatures[feature] ?: false
    }

    public override fun getSupportedFeatures(): Map<String, List<String>> {
        return orderedProviders().associate { provider ->
            val capabilities = provider.getDetailedCapabilities(provider.defaultVariantId())
            provider.id to capabilities.supportedSparqlFeatures.filter { it.value }.keys.toList()
        }
    }

    public override fun hasProviderWithFeature(feature: String): Boolean {
        return orderedProviders().any { provider ->
            val capabilities = provider.getDetailedCapabilities(provider.defaultVariantId())
            capabilities.supportedSparqlFeatures[feature] == true
        }
    }

    public override fun getProviderStatistics(): Map<ProviderCategory, Int> {
        return orderedProviders().groupBy { it.getProviderCategory() }.mapValues { it.value.size }
    }

    /** The errors of the latest provider discovery run (empty if it had none). */
    public fun getDiscoveryErrors(): List<Throwable> = discoveryErrors

    private fun toTypeKey(providerId: String, variantId: String): String {
        return "$providerId:$variantId"
    }

    /**
     * Which provider and variant create the repository for [config].
     *
     * - An explicit [RdfConfig.providerId] is honoured exactly: an unknown provider, an unsupported variant or unmet
     *   requirements fail with [IllegalArgumentException] instead of silently selecting a different provider. When
     *   inference is requested (option `inference = true`, as `Rdf.repository { inference = true }` sets it) and no
     *   variant is named, the provider's first variant with inference is used; a provider or a named variant
     *   without inference fails with [RdfProviderException].
     * - With [RdfConfig.requirements] and no provider id, the first provider and variant that match them (and
     *   support inference, when it is requested) are selected.
     * - Otherwise the default provider ([DefaultRdfProvider]) is used - unless it lacks what was asked for: a
     *   requested variant it does not have, or inference its variant does not support. The request then goes to the
     *   first other registered provider (in registry order) that has that variant and, if requested, inference. When
     *   no registered provider has it, the call fails with an [RdfProviderException] that names what is missing and
     *   the module that provides it, instead of quietly creating a repository without it.
     */
    private fun resolveSelection(config: RdfConfig): ProviderSelection? {
        val inference = config.options["inference"].equals("true", ignoreCase = true)
        fun supportsInference(provider: RdfProvider, variantId: String): Boolean =
            runCatching { provider.getCapabilities(variantId).supportsInference }.getOrDefault(false)
        fun inferenceVariants(provider: RdfProvider): List<String> =
            provider.variants().map { it.id }.filter { supportsInference(provider, it) }

        if (config.providerId != null) {
            val provider = getProvider(config.providerId)
                ?: throw IllegalArgumentException(
                    "Provider '${config.providerId}' is not registered (available: ${orderedProviders().map { it.id }})"
                )
            val resolvedVariant = config.variantId
                ?: provider.defaultVariantId().takeIf { !inference || supportsInference(provider, it) }
                ?: inferenceVariants(provider).firstOrNull()
                ?: provider.defaultVariantId()
            require(provider.supportsVariant(resolvedVariant)) {
                "Provider '${provider.id}' has no variant '$resolvedVariant' (available: ${provider.variants().map { it.id }})"
            }
            if (config.requirements != null) {
                require(matchesRequirements(provider, resolvedVariant, config.requirements)) {
                    "Provider '${provider.id}' variant '$resolvedVariant' does not satisfy ${config.requirements}"
                }
            }
            if (inference && !supportsInference(provider, resolvedVariant)) {
                val offered = inferenceVariants(provider)
                throw RdfProviderException(
                    "Inference was requested, but variant '$resolvedVariant' of provider '${provider.id}' does not " +
                        "support inference. " +
                        (if (offered.isEmpty()) "Provider '${provider.id}' has no variant with inference. "
                        else "Its variants with inference: $offered. ") + MissingCapability.inferenceHint(this),
                    RdfErrorCode.PROVIDER_NOT_SUPPORTED,
                )
            }
            return ProviderSelection(provider, resolvedVariant)
        }

        if (config.requirements != null) {
            val requirements = if (inference && config.requirements.supportsInference == null) {
                config.requirements.copy(supportsInference = true)
            } else config.requirements
            return selectProvider(requirements, null, config.variantId)
        }

        val defaultProviderId = DefaultRdfProvider.get()
        val provider = getProvider(defaultProviderId) ?: return null
        val resolvedVariant = config.variantId ?: provider.defaultVariantId()
        // The default provider serves the request if it has the variant and, when asked for, inference.
        if (provider.supportsVariant(resolvedVariant) && (!inference || supportsInference(provider, resolvedVariant))) {
            return ProviderSelection(provider, resolvedVariant)
        }
        // Otherwise another registered provider that has what the default one lacks.
        for (candidate in orderedProviders()) {
            if (candidate === provider) continue
            val variants = if (config.variantId != null) {
                listOf(config.variantId).filter { candidate.supportsVariant(it) }
            } else {
                // The provider's default variant first, then its other variants in the order it lists them.
                (listOf(candidate.defaultVariantId()) + candidate.variants().map { it.id }).distinct()
            }
            val variant = variants.firstOrNull { !inference || supportsInference(candidate, it) } ?: continue
            return ProviderSelection(candidate, variant)
        }
        throw RdfProviderException(
            MissingCapability.message(this, provider, config.variantId, inference),
            RdfErrorCode.PROVIDER_NOT_SUPPORTED,
        )
    }

    private fun matchesRequirements(
        provider: RdfProvider,
        variantId: String,
        requirements: ProviderRequirements
    ): Boolean {
        requirements.providerCategory?.let {
            if (provider.getProviderCategory() != it) return false
        }
        val capabilities = provider.getCapabilities(variantId)
        fun matches(required: Boolean?, actual: Boolean): Boolean {
            return when (required) {
                null -> true
                true -> actual
                false -> !actual
            }
        }
        if (!matches(requirements.supportsInference, capabilities.supportsInference)) return false
        if (!matches(requirements.supportsTransactions, capabilities.supportsTransactions)) return false
        if (!matches(requirements.supportsNamedGraphs, capabilities.supportsNamedGraphs)) return false
        if (!matches(requirements.supportsUpdates, capabilities.supportsUpdates)) return false
        if (!matches(requirements.supportsRdfStar, capabilities.supportsRdfStar)) return false
        if (!matches(requirements.supportsFederation, capabilities.supportsFederation)) return false
        if (!matches(requirements.supportsServiceDescription, capabilities.supportsServiceDescription)) return false
        return true
    }

    /**
     * Unregisters a provider by [providerId]. Returns `true` if a provider was removed.
     */
    public fun unregister(providerId: String): Boolean = lock.write {
        val removed = providers.remove(providerId) ?: return@write false
        providersByType.entries.removeIf { it.value.id == removed.provider.id }
        true
    }

    /**
     * Re-runs [ServiceLoader] discovery using [classLoader] (or context/API classloaders when `null`),
     * registering any newly discovered providers.
     */
    @JvmOverloads
    public fun reload(classLoader: ClassLoader? = null): Unit {
        if (classLoader != null) {
            val errors = ArrayList<Throwable>()
            try {
                val iterator = ServiceLoader.load(RdfProvider::class.java, classLoader).iterator()
                discoverFrom(iterator, errors, HashSet(), HashSet())
            } catch (e: Throwable) {
                recordDiscoveryFailure(e, errors)
            } finally {
                discoveryErrors = errors
            }
        } else {
            discoverWithServiceLoader()
        }
    }

    private fun discoverWithServiceLoader() {
        val tccl = Thread.currentThread().contextClassLoader
        val apiLoader = RdfProvider::class.java.classLoader
        val loaders = if (tccl != null && tccl !== apiLoader) listOf(tccl, apiLoader) else listOf(tccl ?: apiLoader)
        val errors = ArrayList<Throwable>()
        val seenClasses = HashSet<Class<*>>()
        val seenIds = HashSet<String>()
        try {
            for (loader in loaders) {
                val iterator = try {
                    ServiceLoader.load(RdfProvider::class.java, loader).iterator()
                } catch (e: Throwable) {
                    recordDiscoveryFailure(e, errors)
                    continue
                }
                discoverFrom(iterator, errors, seenClasses, seenIds)
            }
        } finally {
            discoveryErrors = errors
        }
    }

    /**
     * Registers every provider [iterator] yields. A provider that fails to load (a broken service file, a missing
     * class, a throwing constructor) is recorded in [getDiscoveryErrors] and skipped; the rest still register.
     * The errors of this run replace those of the previous one.
     */
    internal fun discoverFrom(iterator: Iterator<RdfProvider>) {
        val errors = ArrayList<Throwable>()
        try {
            discoverFrom(iterator, errors, null, null)
        } finally {
            discoveryErrors = errors
        }
    }

    private fun discoverFrom(
        iterator: Iterator<RdfProvider>,
        errors: MutableList<Throwable>,
        seenClasses: MutableSet<Class<*>>?,
        seenIds: MutableSet<String>?,
    ) {
        var consecutiveFailures = 0
        while (true) {
            try {
                if (!iterator.hasNext()) return
                val provider = iterator.next()
                if (seenClasses != null && !seenClasses.add(provider.javaClass)) {
                    consecutiveFailures = 0
                    continue
                }
                if (seenIds != null && !seenIds.add(provider.id)) {
                    consecutiveFailures = 0
                    continue
                }
                register(provider)
            } catch (e: Throwable) {
                recordDiscoveryFailure(e, errors)
                // A broken iterator that keeps failing on hasNext() would loop forever; ServiceLoader advances past the
                // bad entry on failure, but bound the retries so a misbehaving source cannot hang start-up.
                if (++consecutiveFailures > MAX_DISCOVERY_FAILURES) return
                continue
            }
            consecutiveFailures = 0
        }
    }

    private fun recordDiscoveryFailure(e: Throwable, errors: MutableList<Throwable>) {
        if (e is VirtualMachineError) throw e
        errors.add(e)
        try {
            discoveryErrorHandler(e)
        } catch (_: Exception) {
            // a faulty handler must not abort discovery
        }
    }

    private companion object {
        const val MAX_DISCOVERY_FAILURES = 100
    }
}

/** Words for a variant or capability that no registered provider offers, and for the module that would. */
internal object MissingCapability {
    private const val JENA = "com.geoknoesis.kastor:rdf-jena"
    private const val RDF4J = "com.geoknoesis.kastor:rdf-rdf4j"

    /** The modules of the bundled providers, by the variants they offer. */
    private val MODULES_BY_VARIANT: Map<String, String> = mapOf(
        "memory-inference" to JENA, "tdb2" to JENA, "tdb2-inference" to JENA,
        "native" to RDF4J, "memory-star" to RDF4J, "memory-rdfs" to RDF4J,
        "native-rdfs" to RDF4J, "memory-shacl" to RDF4J, "native-shacl" to RDF4J,
    )

    private fun registered(registry: ProviderRegistry): String =
        registry.discoverProviders().joinToString(prefix = "[", postfix = "]") { p -> "${p.id}: ${p.variants().map { it.id }}" }

    /** Where inference comes from, and what is registered. */
    fun inferenceHint(registry: ProviderRegistry): String =
        "Inference is provided by '$JENA' (variants 'memory-inference', 'tdb2-inference') and '$RDF4J' (variants " +
            "'memory-rdfs', 'native-rdfs'). Registered providers and variants: ${registered(registry)}."

    /** Why the request for [variantId] (null: any variant) and, with [inference], inference cannot be served. */
    fun message(registry: ProviderRegistry, default: RdfProvider, variantId: String?, inference: Boolean): String {
        val what = when {
            variantId != null && inference -> "variant '$variantId' with inference"
            variantId != null -> "variant '$variantId'"
            else -> "inference"
        }
        val lacks = when {
            variantId != null && !default.supportsVariant(variantId) -> "has no variant '$variantId'"
            else -> "does not support inference" + (variantId?.let { " in variant '$it'" } ?: "")
        }
        val module = variantId?.let { MODULES_BY_VARIANT[it] }
        val hint = when {
            inference -> (module?.let { "Variant '$variantId' is provided by '$it'. " } ?: "") + inferenceHint(registry)
            module != null ->
                "Variant '$variantId' is provided by '$module': add it to your dependencies. " +
                    "Registered providers and variants: ${registered(registry)}."
            else ->
                "No bundled provider module offers a variant of that name. " +
                    "Registered providers and variants: ${registered(registry)}."
        }
        return "No registered RDF provider offers $what: the default provider '${default.id}' $lacks, and no other " +
            "registered provider has it. $hint"
    }
}
