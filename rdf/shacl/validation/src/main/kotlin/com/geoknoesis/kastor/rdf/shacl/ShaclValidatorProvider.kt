// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl

import com.geoknoesis.kastor.rdf.Dataset
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfResource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runInterruptible

/**
 * Interface for SHACL validator providers.
 * Provides a unified way to access different SHACL validation engines.
 */
public interface ShaclValidatorProvider {

    /**
     * Selection priority used by [ValidatorRegistry] when [EnginePreference] does not decide outright:
     * **higher values are preferred** (matching [com.geoknoesis.kastor.rdf.ProviderRegistry] and
     * `ReasonerRegistry`); ties are broken by [getType]. Default: `0`.
     */
    public fun priority(): Int = 0

    /**
     * Get the validator type identifier.
     */
    public fun getType(): String

    /**
     * Get the validator name.
     */
    public val name: String

    /**
     * Get the validator version.
     */
    public val version: String

    /**
     * Create a validator with the given configuration.
     */
    public fun createValidator(config: ValidationConfig): ShaclValidator

    /**
     * Get validator capabilities.
     */
    public fun getCapabilities(): ValidatorCapabilities

    /**
     * Get supported validation profiles.
     */
    public fun getSupportedProfiles(): List<ValidationProfile>

    /**
     * Check if a validation profile is supported.
     */
    public fun isSupported(profile: ValidationProfile): Boolean
}

/**
 * Core SHACL validator interface.
 */
public interface ShaclValidator {

    /**
     * Validate a data graph against a shapes graph.
     */
    public fun validate(graph: RdfGraph, shapes: RdfGraph): ValidationReport

    /**
     * Validate using a SPARQL dataset’s default graph as data. Named graphs are still visible for
     * `sh:shapesGraph` resolution when `ValidationConfig.dataset.validationDataset` is aligned by the implementation.
     */
    public fun validateDataset(dataset: Dataset, shapes: RdfGraph?): ValidationReport {
        val shapesGraph = shapes ?: Rdf.graph { }
        return validate(dataset.defaultGraph, shapesGraph)
    }

    /**
     * Stream violations after running full validation on [Dispatchers.Default] via [runInterruptible].
     * Cooperative cancellation is checked before each emitted violation.
     */
    public fun validateViolationsFlow(graph: RdfGraph, shapes: RdfGraph): Flow<ValidationViolation> =
        validateViolationsFlow(graph, shapes, Dispatchers.Default)

    /**
     * Stream violations after running full validation on [dispatcher] via [runInterruptible].
     * Cooperative cancellation is checked before each emitted violation.
     */
    public fun validateViolationsFlow(
        graph: RdfGraph,
        shapes: RdfGraph,
        dispatcher: CoroutineDispatcher,
    ): Flow<ValidationViolation> = flow {
        val report = runInterruptible(dispatcher) { validate(graph, shapes) }
        for (violation in report.violations) {
            currentCoroutineContext().ensureActive()
            emit(violation)
        }
    }

    /**
     * Validate a data graph against a list of shapes.
     *
     * **Support is implementation-defined:** many engines (including Kastor native and RDF4J `ShaclSail`)
     * only accept shapes as RDF; they throw [UnsupportedShaclOperationException] when this list is non-empty.
     * Prefer [validate] with a shapes [RdfGraph].
     */
    public fun validate(graph: RdfGraph, shapes: List<ShaclShape>): ValidationReport

    /**
     * Validate a specific resource against shapes.
     */
    public fun validateResource(graph: RdfGraph, shapes: RdfGraph, resource: RdfResource): ValidationReport

    /**
     * Validate a graph against specific constraints.
     *
     * **Support is implementation-defined:** Kastor native and RDF4J throw [UnsupportedShaclOperationException]
     * when [constraints] is non-empty; use shapes as a graph instead.
     */
    public fun validateConstraints(graph: RdfGraph, constraints: List<ShaclConstraint>): ValidationReport

    /**
     * Check if a graph conforms to the shapes (boolean result).
     */
    public fun conforms(graph: RdfGraph, shapes: RdfGraph): Boolean

    /**
     * Get validation statistics for a graph.
     */
    public fun getValidationStatistics(graph: RdfGraph, shapes: RdfGraph): ValidationStatistics
}

/**
 * Validator capabilities.
 */
public class ValidatorCapabilities(
    public val supportsShaclCore: Boolean,
    public val supportsShaclSparql: Boolean,
    public val supportsShaclJs: Boolean,
    public val supportsShaclPy: Boolean,
    public val supportsShaclDash: Boolean,
    public val supportsCustomConstraints: Boolean,
    public val supportsParallelValidation: Boolean,
    public val supportsStreamingValidation: Boolean,
    public val supportsIncrementalValidation: Boolean,
    public val supportsRdf12TripleTermsInData: Boolean = false,
    public val supportsRdf12TripleTermsInShapeParameters: Boolean = false,
    public val maxGraphSize: Long = Long.MAX_VALUE,
    public val performanceProfile: PerformanceProfile = PerformanceProfile.MEDIUM,
) {
    public fun copy(
        supportsShaclCore: Boolean = this.supportsShaclCore,
        supportsShaclSparql: Boolean = this.supportsShaclSparql,
        supportsShaclJs: Boolean = this.supportsShaclJs,
        supportsShaclPy: Boolean = this.supportsShaclPy,
        supportsShaclDash: Boolean = this.supportsShaclDash,
        supportsCustomConstraints: Boolean = this.supportsCustomConstraints,
        supportsParallelValidation: Boolean = this.supportsParallelValidation,
        supportsStreamingValidation: Boolean = this.supportsStreamingValidation,
        supportsIncrementalValidation: Boolean = this.supportsIncrementalValidation,
        supportsRdf12TripleTermsInData: Boolean = this.supportsRdf12TripleTermsInData,
        supportsRdf12TripleTermsInShapeParameters: Boolean = this.supportsRdf12TripleTermsInShapeParameters,
        maxGraphSize: Long = this.maxGraphSize,
        performanceProfile: PerformanceProfile = this.performanceProfile,
    ): ValidatorCapabilities = ValidatorCapabilities(
        supportsShaclCore = supportsShaclCore,
        supportsShaclSparql = supportsShaclSparql,
        supportsShaclJs = supportsShaclJs,
        supportsShaclPy = supportsShaclPy,
        supportsShaclDash = supportsShaclDash,
        supportsCustomConstraints = supportsCustomConstraints,
        supportsParallelValidation = supportsParallelValidation,
        supportsStreamingValidation = supportsStreamingValidation,
        supportsIncrementalValidation = supportsIncrementalValidation,
        supportsRdf12TripleTermsInData = supportsRdf12TripleTermsInData,
        supportsRdf12TripleTermsInShapeParameters = supportsRdf12TripleTermsInShapeParameters,
        maxGraphSize = maxGraphSize,
        performanceProfile = performanceProfile,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ValidatorCapabilities &&
                supportsShaclCore == other.supportsShaclCore &&
                supportsShaclSparql == other.supportsShaclSparql &&
                supportsShaclJs == other.supportsShaclJs &&
                supportsShaclPy == other.supportsShaclPy &&
                supportsShaclDash == other.supportsShaclDash &&
                supportsCustomConstraints == other.supportsCustomConstraints &&
                supportsParallelValidation == other.supportsParallelValidation &&
                supportsStreamingValidation == other.supportsStreamingValidation &&
                supportsIncrementalValidation == other.supportsIncrementalValidation &&
                supportsRdf12TripleTermsInData == other.supportsRdf12TripleTermsInData &&
                supportsRdf12TripleTermsInShapeParameters == other.supportsRdf12TripleTermsInShapeParameters &&
                maxGraphSize == other.maxGraphSize &&
                performanceProfile == other.performanceProfile
            )

    public override fun hashCode(): Int = java.util.Objects.hash(
        supportsShaclCore, supportsShaclSparql, supportsShaclJs, supportsShaclPy, supportsShaclDash,
        supportsCustomConstraints, supportsParallelValidation, supportsStreamingValidation,
        supportsIncrementalValidation, supportsRdf12TripleTermsInData, supportsRdf12TripleTermsInShapeParameters,
        maxGraphSize, performanceProfile,
    )

    public override fun toString(): String =
        "ValidatorCapabilities(supportsShaclCore=$supportsShaclCore, supportsShaclSparql=$supportsShaclSparql, " +
            "supportsShaclJs=$supportsShaclJs, supportsShaclPy=$supportsShaclPy, supportsShaclDash=$supportsShaclDash, " +
            "supportsCustomConstraints=$supportsCustomConstraints, supportsParallelValidation=$supportsParallelValidation, " +
            "supportsStreamingValidation=$supportsStreamingValidation, supportsIncrementalValidation=$supportsIncrementalValidation, " +
            "supportsRdf12TripleTermsInData=$supportsRdf12TripleTermsInData, " +
            "supportsRdf12TripleTermsInShapeParameters=$supportsRdf12TripleTermsInShapeParameters, " +
            "maxGraphSize=$maxGraphSize, performanceProfile=$performanceProfile)"
}

/**
 * Performance profiles for validators.
 */
public enum class PerformanceProfile {
    FAST,      // Optimized for speed, basic validation
    MEDIUM,    // Balanced performance and features
    THOROUGH   // Comprehensive validation, slower but more thorough
}









