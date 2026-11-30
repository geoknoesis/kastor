// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.reasoning

import java.util.concurrent.ConcurrentHashMap

/**
 * Registry for RDF reasoner providers.
 *
 * Provider selection is deterministic: among the providers supporting a [ReasonerType], the one with
 * the highest [RdfReasonerProvider.priority] wins (ties broken by [RdfReasonerProvider.getType]).
 */
public object ReasonerRegistry {

    private val providers = ConcurrentHashMap<String, RdfReasonerProvider>()

    /** Failures of the most recent discovery run; each run replaces them, so repeated discovery does not pile up. */
    @Volatile
    private var discoveryErrors: List<Throwable> = emptyList()

    private val selectionOrder =
        compareByDescending<RdfReasonerProvider> { it.priority() }.thenBy { it.getType() }

    init {
        // Auto-discover providers using ServiceLoader
        discoverProviders()
    }

    /**
     * Register a reasoner provider.
     */
    @JvmStatic
    public fun register(provider: RdfReasonerProvider) {
        providers[provider.getType()] = provider
    }

    /** Removes a provider by type (test support). */
    internal fun unregister(type: String) {
        providers.remove(type)
    }

    /**
     * Create a reasoner with the given configuration.
     */
    @JvmStatic
    public fun createReasoner(config: ReasonerConfig): RdfReasoner {
        val provider = findProviderForType(config.reasonerType)
            ?: throw IllegalArgumentException("No provider found for reasoner type: ${config.reasonerType}")

        return provider.createReasoner(config)
    }

    /**
     * Create a reasoner by type with that type's recommended configuration ([ReasonerConfig.forType]).
     */
    @JvmStatic
    public fun createReasoner(type: ReasonerType): RdfReasoner {
        return createReasoner(ReasonerConfig.forType(type))
    }

    /**
     * Discover available reasoner providers. A provider that fails to load is recorded in [getDiscoveryErrors] and
     * skipped, and a provider already registered for a type (for example by [register]) is not replaced.
     */
    @JvmStatic
    public fun discoverProviders(): List<RdfReasonerProvider> {
        val tccl = Thread.currentThread().contextClassLoader
        val apiLoader = RdfReasonerProvider::class.java.classLoader
        val loaders = if (tccl != null && tccl !== apiLoader) listOf(tccl, apiLoader) else listOf(tccl ?: apiLoader)
        val errors = ArrayList<Throwable>()
        val seenClasses = HashSet<Class<*>>()
        try {
            for (loader in loaders) {
                val iterator = try {
                    java.util.ServiceLoader.load(RdfReasonerProvider::class.java, loader).iterator()
                } catch (e: Throwable) {
                    if (e is VirtualMachineError) throw e
                    errors.add(e)
                    continue
                }
                discoverFrom(iterator, errors, seenClasses)
            }
        } finally {
            discoveryErrors = errors.toList()
        }
        return getProviders()
    }

    /**
     * Failures hit by the most recent discovery run ([discoverProviders]); the providers that did load are registered
     * regardless. Each run replaces the list.
     */
    @JvmStatic
    public fun getDiscoveryErrors(): List<Throwable> = discoveryErrors

    internal fun discoverFrom(iterator: Iterator<RdfReasonerProvider>) {
        val errors = ArrayList<Throwable>()
        try {
            discoverFrom(iterator, errors, null)
        } finally {
            discoveryErrors = errors.toList()
        }
    }

    private fun discoverFrom(
        iterator: Iterator<RdfReasonerProvider>,
        errors: MutableList<Throwable>,
        seenClasses: MutableSet<Class<*>>?,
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
                providers.putIfAbsent(provider.getType(), provider)
            } catch (e: Throwable) {
                if (e is VirtualMachineError) throw e
                errors.add(e)
                if (++consecutiveFailures > 100) return
                continue
            }
            consecutiveFailures = 0
        }
    }

    /**
     * Get all registered providers, in selection order (highest priority first).
     */
    @JvmStatic
    public fun getProviders(): List<RdfReasonerProvider> {
        return providers.values.sortedWith(selectionOrder)
    }

    /**
     * Get supported reasoner types.
     */
    @JvmStatic
    public fun getSupportedTypes(): List<ReasonerType> {
        return getProviders().flatMap { it.getSupportedTypes() }.distinct()
    }

    /**
     * Check if a reasoner type is supported.
     */
    @JvmStatic
    public fun isSupported(type: ReasonerType): Boolean {
        return providers.values.any { it.isSupported(type) }
    }

    /** The provider that [createReasoner] uses for [type], or null. */
    @JvmStatic
    public fun findProviderForType(type: ReasonerType): RdfReasonerProvider? {
        return getProviders().firstOrNull { it.isSupported(type) }
    }
}
