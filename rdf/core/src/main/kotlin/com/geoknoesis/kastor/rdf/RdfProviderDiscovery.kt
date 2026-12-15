// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

import com.geoknoesis.kastor.rdf.provider.MemoryRepositoryProvider

/**
 * Capability-based provider discovery helpers for [Rdf.memoryWithInference] and [Rdf.persistent].
 */
internal object RdfProviderDiscovery {
    private val PREFERRED_INFERENCE_VARIANTS = listOf("memory-inference", "memory-rdfs")
    private val PREFERRED_PERSISTENT_VARIANTS = listOf("tdb2", "native", "persistent", "disk", "file")

    fun findMemoryInference(registry: ProviderRegistry = RdfProviderRegistry): Pair<String, String>? {
        val providers = eligibleProviders(registry)
        for (provider in providers) {
            val preferred = PREFERRED_INFERENCE_VARIANTS.firstOrNull { id ->
                provider.supportsVariant(id) && supportsInference(provider, id)
            }
            if (preferred != null) return provider.id to preferred
            val memoryVariant = provider.variants().firstOrNull { variant ->
                variant.id.contains("memory", ignoreCase = true) && supportsInference(provider, variant.id)
            }
            if (memoryVariant != null) return provider.id to memoryVariant.id
        }
        for (provider in providers) {
            val anyInference = provider.variants().firstOrNull { variant ->
                supportsInference(provider, variant.id)
            }
            if (anyInference != null) return provider.id to anyInference.id
        }
        return when {
            registry.supportsVariant("jena", "memory-inference") -> "jena" to "memory-inference"
            registry.supportsVariant("rdf4j", "memory-rdfs") -> "rdf4j" to "memory-rdfs"
            else -> null
        }
    }

    fun findPersistent(registry: ProviderRegistry = RdfProviderRegistry): Pair<String, String>? {
        val providers = eligibleProviders(registry)
        for (provider in providers) {
            val preferred = PREFERRED_PERSISTENT_VARIANTS.firstOrNull { provider.supportsVariant(it) }
            if (preferred != null) return provider.id to preferred
            val nonMemory = provider.variants().firstOrNull { variant ->
                val id = variant.id.lowercase()
                !id.startsWith("memory") && !id.contains("in-memory") && id != "sparql"
            }
            if (nonMemory != null) return provider.id to nonMemory.id
        }
        return when {
            registry.supportsVariant("jena", "tdb2") -> "jena" to "tdb2"
            registry.supportsVariant("rdf4j", "native") -> "rdf4j" to "native"
            else -> null
        }
    }

    private fun eligibleProviders(registry: ProviderRegistry): List<RdfProvider> {
        val base = registry.discoverProviders().filter {
            it !is MemoryRepositoryProvider && it.getProviderCategory() != ProviderCategory.SPARQL_ENDPOINT
        }
        val preferredId = DefaultRdfProvider.get().takeIf { it != DefaultRdfProvider.DEFAULT_PROVIDER_ID }
            ?: return base
        return base.filter { it.id == preferredId } + base.filterNot { it.id == preferredId }
    }

    private fun supportsInference(provider: RdfProvider, variantId: String): Boolean =
        runCatching { provider.getCapabilities(variantId).supportsInference }.getOrDefault(false)
}
