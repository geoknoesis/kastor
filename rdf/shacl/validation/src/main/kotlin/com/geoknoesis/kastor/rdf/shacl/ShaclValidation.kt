// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl

/**
 * Factory object for accessing SHACL validation capabilities.
 *
 * **Portable reporting:** use [ValidationReport.toShaclValidationReportRdf] to materialize an
 * `sh:ValidationReport` / `sh:ValidationResult` RDF graph. For deterministic comparison across engines,
 * use [ValidationViolation.paritySortKey] and [ValidationReport.sortedParityViolationKeys].
 *
 * **Datasets:** [ShaclValidator.validateDataset] validates the dataset’s default graph as data; configure
 * [ValidationConfig.dataset] (`validationDataset`, `auxiliaryGraphs`, `shapesGraphNamedGraph`, `discoverShapesGraphFromData`)
 * so `sh:shapesGraph` and optional named-graph shapes resolve consistently with native validation.
 */
public object ShaclValidation {

    /**
     * Create a validator with the given configuration.
     */
    @JvmStatic
    public fun validator(config: ValidationConfig): ShaclValidator {
        return ValidatorRegistry.createValidator(config)
    }

    /**
     * Create a validator for a specific validation profile.
     */
    @JvmStatic
    public fun validator(profile: ValidationProfile): ShaclValidator {
        return ValidatorRegistry.createValidator(profile)
    }

    /**
     * Create a default validator.
     */
    @JvmStatic
    public fun validator(): ShaclValidator {
        return ValidatorRegistry.createValidator(ValidationConfig.default())
    }

    /**
     * Create a strict validator.
     */
    @JvmStatic
    public fun strictValidator(): ShaclValidator {
        return ValidatorRegistry.createValidator(ValidationConfig.strict())
    }

    /**
     * Create a validator optimized for large graphs.
     */
    @JvmStatic
    public fun largeGraphValidator(): ShaclValidator {
        return ValidatorRegistry.createValidator(ValidationConfig.forLargeGraphs())
    }

    /**
     * Create a validator optimized for fast validation.
     */
    @JvmStatic
    public fun fastValidator(): ShaclValidator {
        return ValidatorRegistry.createValidator(ValidationConfig.forFastValidation())
    }

    /**
     * Create a validator for memory-constrained environments.
     */
    @JvmStatic
    public fun memoryConstrainedValidator(): ShaclValidator {
        return ValidatorRegistry.createValidator(ValidationConfig.forMemoryConstrained())
    }

    /**
     * Get all available validator providers.
     */
    @JvmStatic
    public fun validatorProviders(): List<ShaclValidatorProvider> {
        return ValidatorRegistry.getProviders()
    }

    /**
     * Get supported validation profiles.
     */
    @JvmStatic
    public fun supportedProfiles(): List<ValidationProfile> {
        return ValidatorRegistry.getSupportedProfiles()
    }

    /**
     * Check if a validation profile is supported.
     */
    @JvmStatic
    public fun isSupported(profile: ValidationProfile): Boolean {
        return ValidatorRegistry.isSupported(profile)
    }

    /**
     * Get the best validator provider for a profile.
     */
    @JvmStatic
    public fun getBestProvider(profile: ValidationProfile): ShaclValidatorProvider? {
        return ValidatorRegistry.getBestProviderForProfile(profile)
    }

    /**
     * Get registry statistics.
     */
    @JvmStatic
    public fun getRegistryStatistics(): RegistryStatistics {
        return ValidatorRegistry.getRegistryStatistics()
    }

    /**
     * Serializes [report] into a standard W3C SHACL RDF graph (`sh:ValidationReport` / `sh:ValidationResult`).
     * Java-friendly static entry point avoiding the synthetic `ValidationReportRdfKt` class.
     */
    @JvmStatic
    public fun toReportRdf(report: ValidationReport): com.geoknoesis.kastor.rdf.RdfGraph =
        report.toShaclValidationReportRdf()
}









