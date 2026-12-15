// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl

import java.util.ServiceConfigurationError
import java.util.concurrent.ConcurrentHashMap
import org.slf4j.LoggerFactory

/**
 * Central registry for discovering and managing SHACL validator providers.
 *
 * When multiple providers match [ValidationConfig.profile] and [EnginePreference] does not decide outright,
 * selection prefers the **highest** [ShaclValidatorProvider.priority] first (matching
 * [com.geoknoesis.kastor.rdf.ProviderRegistry] and `ReasonerRegistry`),
 * breaking ties by [ShaclValidatorProvider.getType].
 */
public object ValidatorRegistry {

    // SLF4J (not java.util.logging) so output honours the application's configured
    // logging backend like the rest of the library.
    private val log = LoggerFactory.getLogger(ValidatorRegistry::class.java)

    private val providers = ConcurrentHashMap<String, ShaclValidatorProvider>()

    init {
        discoverProviders()
    }

    /**
     * Register a validator provider.
     */
    @JvmStatic
    public fun register(provider: ShaclValidatorProvider) {
        providers[provider.getType()] = provider
    }

    /**
     * Create a validator with the given configuration.
     */
    @JvmStatic
    public fun createValidator(config: ValidationConfig): ShaclValidator = resolveProvider(config).createValidator(config)

    /** The provider [createValidator] uses for [config] (explicit [ValidationConfig.providerId], else preference order). */
    internal fun resolveProvider(config: ValidationConfig): ShaclValidatorProvider {
        val matching = providers.values.filter { providerMatchesProfile(it, config.profile) }
        if (matching.isEmpty()) {
            throw UnsupportedProfileException(
                "No SHACL validator provider supports profile ${config.profile}. Registered provider ids: ${providers.keys.sorted()}"
            )
        }

        config.providerId?.let { id ->
            val p = providers[id] ?: throw ProviderNotFoundException(id)
            if (!providerMatchesProfile(p, config.profile)) {
                throw UnsupportedProfileException(
                    "Provider '$id' does not support profile ${config.profile}"
                )
            }
            logResolved(p, config)
            return p
        }

        val p = sortProviders(matching, config.enginePreference).first()
        logResolved(p, config)
        return p
    }

    /**
     * Create a validator for a specific profile.
     */
    @JvmStatic
    public fun createValidator(profile: ValidationProfile): ShaclValidator {
        val config = when (profile) {
            ValidationProfile.SHACL_CORE -> ValidationConfig.shaclCore()
            ValidationProfile.SHACL_SPARQL -> ValidationConfig.shaclSparql()
            ValidationProfile.STRICT -> ValidationConfig.strict()
            ValidationProfile.PERMISSIVE -> ValidationConfig.default()
            else -> throw UnsupportedProfileException(
                "Unsupported SHACL validation profile: $profile. " +
                    "Supported profiles are SHACL_CORE, SHACL_SPARQL, STRICT, and PERMISSIVE."
            )
        }
        return createValidator(config)
    }

    /**
     * Discover all available validator providers.
     */
    @JvmStatic
    public fun discoverProviders(): List<ShaclValidatorProvider> {
        val discoveredProviders = mutableListOf<ShaclValidatorProvider>()
        val tccl = Thread.currentThread().contextClassLoader
        val apiLoader = ShaclValidatorProvider::class.java.classLoader
        val loaders = if (tccl != null && tccl !== apiLoader) listOf(tccl, apiLoader) else listOf(tccl ?: apiLoader)
        val seenClasses = HashSet<Class<*>>()
        val seenIds = HashSet<String>()
        for (loader in loaders) {
            val iterator = try {
                java.util.ServiceLoader.load(ShaclValidatorProvider::class.java, loader).iterator()
            } catch (e: VirtualMachineError) {
                throw e
            } catch (e: ServiceConfigurationError) {
                log.warn("SHACL ServiceLoader configuration error (META-INF/services)", e)
                continue
            } catch (e: Exception) {
                log.warn("SHACL ServiceLoader discovery failed", e)
                continue
            }
            discoverFrom(iterator, discoveredProviders, seenClasses, seenIds)
        }
        return discoveredProviders.toList()
    }

    internal fun discoverFrom(
        iterator: Iterator<ShaclValidatorProvider>,
        discoveredProviders: MutableList<ShaclValidatorProvider> = mutableListOf(),
        seenClasses: MutableSet<Class<*>>? = null,
        seenIds: MutableSet<String>? = null,
    ): List<ShaclValidatorProvider> {
        var consecutiveFailures = 0
        while (true) {
            try {
                if (!iterator.hasNext()) break
                val provider = iterator.next()
                if (seenClasses != null && !seenClasses.add(provider.javaClass)) {
                    consecutiveFailures = 0
                    continue
                }
                val id = provider.getType()
                if (seenIds != null && !seenIds.add(id)) {
                    consecutiveFailures = 0
                    continue
                }
                providers[id] = provider
                discoveredProviders.add(provider)
            } catch (e: VirtualMachineError) {
                throw e
            } catch (e: ServiceConfigurationError) {
                log.warn("SHACL ServiceLoader provider entry failed to load", e)
                if (++consecutiveFailures > MAX_DISCOVERY_FAILURES) break
                continue
            } catch (e: Throwable) {
                log.warn("SHACL validator provider failed to register (getType or init)", e)
                if (++consecutiveFailures > MAX_DISCOVERY_FAILURES) break
                continue
            }
            consecutiveFailures = 0
        }
        return discoveredProviders.toList()
    }

    private const val MAX_DISCOVERY_FAILURES = 100

    /**
     * Get all registered providers.
     */
    @JvmStatic
    public fun getProviders(): List<ShaclValidatorProvider> = ArrayList(providers.values)

    /**
     * Get supported validation profiles.
     */
    @JvmStatic
    public fun getSupportedProfiles(): List<ValidationProfile> =
        providers.values
            .flatMap { it.getSupportedProfiles() }
            .distinct()
            .sorted()

    /**
     * Check if a validation profile is supported.
     */
    @JvmStatic
    public fun isSupported(profile: ValidationProfile): Boolean =
        providers.values.any { providerMatchesProfile(it, profile) }

    /**
     * Get providers that support a specific profile.
     */
    @JvmStatic
    public fun getProvidersForProfile(profile: ValidationProfile): List<ShaclValidatorProvider> =
        providers.values.filter { providerMatchesProfile(it, profile) }

    /**
     * Get the best provider for a profile based on capabilities and stable ordering.
     */
    @JvmStatic
    public fun getBestProviderForProfile(profile: ValidationProfile): ShaclValidatorProvider? {
        val supportingProviders = getProvidersForProfile(profile)
        if (supportingProviders.isEmpty()) return null
        return sortProviders(supportingProviders, EnginePreference.AUTO).first()
    }

    /**
     * Clear all registered providers (mainly for testing).
     */
    @JvmStatic
    public fun clear() {
        providers.clear()
    }

    /**
     * Get registry statistics.
     */
    @JvmStatic
    public fun getRegistryStatistics(): RegistryStatistics {
        val allProfiles = ValidationProfile.entries.toList()
        val supportedProfiles = getSupportedProfiles()
        val unsupportedProfiles = allProfiles - supportedProfiles.toSet()
        return RegistryStatistics(
            totalProviders = providers.size,
            supportedProfiles = supportedProfiles,
            unsupportedProfiles = unsupportedProfiles,
            providersByProfile = allProfiles.associateWith { profile ->
                getProvidersForProfile(profile).map { it.name }
            }
        )
    }

    private fun providerMatchesProfile(provider: ShaclValidatorProvider, profile: ValidationProfile): Boolean {
        if (!provider.isSupported(profile)) return false
        val cap = provider.getCapabilities()
        return when (profile) {
            ValidationProfile.SHACL_SPARQL -> cap.supportsShaclSparql
            ValidationProfile.SHACL_JS -> cap.supportsShaclJs
            ValidationProfile.SHACL_PY -> cap.supportsShaclPy
            ValidationProfile.SHACL_DASH -> cap.supportsShaclDash
            ValidationProfile.CUSTOM -> cap.supportsCustomConstraints
            ValidationProfile.COMPREHENSIVE ->
                cap.supportsShaclCore && cap.supportsShaclSparql && cap.supportsShaclJs && cap.supportsShaclPy
            else -> cap.supportsShaclCore
        }
    }

    /**
     * Providers backed by the Kastor native engine: `kastor` itself and its legacy `memory` alias. Every other
     * provider is a bridge to another engine. The alias must never count as a bridge: it would then be preferred over
     * `kastor` under [EnginePreference.BRIDGE_FIRST] when no real bridge is installed.
     */
    @Suppress("DEPRECATION")
    private fun isKastorNative(p: ShaclValidatorProvider): Boolean =
        p.getType() == "kastor" || p is com.geoknoesis.kastor.rdf.shacl.providers.MemoryShaclValidatorProvider

    private fun sortProviders(
        matching: Collection<ShaclValidatorProvider>,
        preference: EnginePreference,
    ): List<ShaclValidatorProvider> {
        val nativeFirst = preference == EnginePreference.NATIVE_FIRST || preference == EnginePreference.AUTO
        return matching.sortedWith(
            compareBy<ShaclValidatorProvider> {
                when {
                    nativeFirst && isKastorNative(it) -> 0
                    nativeFirst -> 1
                    !nativeFirst && isKastorNative(it) -> 1
                    else -> 0
                }
            }.thenByDescending { it.priority() }
                .thenBy { it.getType() },
        )
    }

    private fun logResolved(p: ShaclValidatorProvider, config: ValidationConfig) {
        log.info(
            "SHACL validator resolved: type=${p.getType()}, enginePreference=${config.enginePreference}, profile=${config.profile}",
        )
    }
}

public class RegistryStatistics(
    public val totalProviders: Int,
    public val supportedProfiles: List<ValidationProfile>,
    public val unsupportedProfiles: List<ValidationProfile>,
    public val providersByProfile: Map<ValidationProfile, List<String>>,
) {
    public fun copy(
        totalProviders: Int = this.totalProviders,
        supportedProfiles: List<ValidationProfile> = this.supportedProfiles,
        unsupportedProfiles: List<ValidationProfile> = this.unsupportedProfiles,
        providersByProfile: Map<ValidationProfile, List<String>> = this.providersByProfile,
    ): RegistryStatistics = RegistryStatistics(
        totalProviders = totalProviders,
        supportedProfiles = supportedProfiles,
        unsupportedProfiles = unsupportedProfiles,
        providersByProfile = providersByProfile,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is RegistryStatistics &&
                totalProviders == other.totalProviders &&
                supportedProfiles == other.supportedProfiles &&
                unsupportedProfiles == other.unsupportedProfiles &&
                providersByProfile == other.providersByProfile
            )

    public override fun hashCode(): Int =
        java.util.Objects.hash(totalProviders, supportedProfiles, unsupportedProfiles, providersByProfile)

    public override fun toString(): String =
        "RegistryStatistics(totalProviders=$totalProviders, supportedProfiles=$supportedProfiles, " +
            "unsupportedProfiles=$unsupportedProfiles, providersByProfile=$providersByProfile)"
}
