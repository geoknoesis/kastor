// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl

import com.geoknoesis.kastor.rdf.Iri
import java.time.Duration

/**
 * ABI-safe fluent builder for [ValidationConfig] suitable for both Java 21 and Kotlin callers.
 */
public class ValidationConfigBuilder public constructor(source: ValidationConfig = ValidationConfig()) {
    private var profile: ValidationProfile = source.profile
    private var strictMode: Boolean = source.strictMode
    private var includeWarnings: Boolean = source.includeWarnings
    private var maxViolations: Int = source.maxViolations
    private var timeout: Duration = source.timeout
    private var parallelValidation: Boolean = source.parallelValidation
    private var streamingMode: Boolean = source.streamingMode
    private var validateClosedShapes: Boolean = source.validateClosedShapes
    private var providerId: String? = source.providerId
    private var enginePreference: EnginePreference = source.enginePreference
    private var maxRecursionDepth: Int = source.maxRecursionDepth
    private var cache: CacheConfig = source.cache
    private var imports: ImportConfig = source.imports
    private var dataset: DatasetValidationConfig = source.dataset
    private var allowTripleTermsInShapeParameters: Boolean = source.allowTripleTermsInShapeParameters
    private var maxCombinedGraphTriples: Long = source.maxCombinedGraphTriples
    private var unsupportedFeatures: UnsupportedFeatureHandling = source.unsupportedFeatures
    private var maxPathValueNodes: Int = source.maxPathValueNodes
    private var conformanceDisallows: Set<Iri>? = source.conformanceDisallows
    private var patternTimeout: Duration = source.patternTimeout

    public fun profile(value: ValidationProfile): ValidationConfigBuilder = apply { profile = value }
    public fun strictMode(value: Boolean): ValidationConfigBuilder = apply { strictMode = value }
    public fun includeWarnings(value: Boolean): ValidationConfigBuilder = apply { includeWarnings = value }
    public fun maxViolations(value: Int): ValidationConfigBuilder = apply { maxViolations = value }
    public fun timeout(value: Duration): ValidationConfigBuilder = apply { timeout = value }
    public fun parallelValidation(value: Boolean): ValidationConfigBuilder = apply { parallelValidation = value }
    public fun streamingMode(value: Boolean): ValidationConfigBuilder = apply { streamingMode = value }
    public fun validateClosedShapes(value: Boolean): ValidationConfigBuilder = apply { validateClosedShapes = value }
    public fun providerId(value: String?): ValidationConfigBuilder = apply { providerId = value }
    public fun enginePreference(value: EnginePreference): ValidationConfigBuilder = apply { enginePreference = value }
    public fun maxRecursionDepth(value: Int): ValidationConfigBuilder = apply { maxRecursionDepth = value }
    public fun cache(value: CacheConfig): ValidationConfigBuilder = apply { cache = value }
    public fun imports(value: ImportConfig): ValidationConfigBuilder = apply { imports = value }
    public fun dataset(value: DatasetValidationConfig): ValidationConfigBuilder = apply { dataset = value }
    public fun allowTripleTermsInShapeParameters(value: Boolean): ValidationConfigBuilder = apply { allowTripleTermsInShapeParameters = value }
    public fun maxCombinedGraphTriples(value: Long): ValidationConfigBuilder = apply { maxCombinedGraphTriples = value }
    public fun unsupportedFeatures(value: UnsupportedFeatureHandling): ValidationConfigBuilder = apply { unsupportedFeatures = value }
    public fun maxPathValueNodes(value: Int): ValidationConfigBuilder = apply { maxPathValueNodes = value }
    public fun conformanceDisallows(value: Set<Iri>?): ValidationConfigBuilder = apply { conformanceDisallows = value }
    public fun patternTimeout(value: Duration): ValidationConfigBuilder = apply { patternTimeout = value }

    public fun build(): ValidationConfig = ValidationConfig(
        profile = profile,
        strictMode = strictMode,
        includeWarnings = includeWarnings,
        maxViolations = maxViolations,
        timeout = timeout,
        parallelValidation = parallelValidation,
        streamingMode = streamingMode,
        validateClosedShapes = validateClosedShapes,
        providerId = providerId,
        enginePreference = enginePreference,
        maxRecursionDepth = maxRecursionDepth,
        cache = cache,
        imports = imports,
        dataset = dataset,
        allowTripleTermsInShapeParameters = allowTripleTermsInShapeParameters,
        maxCombinedGraphTriples = maxCombinedGraphTriples,
        unsupportedFeatures = unsupportedFeatures,
        maxPathValueNodes = maxPathValueNodes,
        conformanceDisallows = conformanceDisallows,
        patternTimeout = patternTimeout,
    )
}
