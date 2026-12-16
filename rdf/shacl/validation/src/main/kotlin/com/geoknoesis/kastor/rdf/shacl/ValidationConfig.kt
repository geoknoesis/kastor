// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.vocab.SHACL
import java.time.Duration
import java.util.Objects

/**
 * Configuration for SHACL validation operations.
 *
 * Options that no bundled engine implements are rejected ([parallelValidation], [streamingMode]).
 */
public class ValidationConfig(
    public val profile: ValidationProfile = ValidationProfile.SHACL_CORE,
    /**
     * Native engine: fail with a [ShaclValidationException] instead of reporting a result when a constraint cannot
     * be decided ([ValidationViolation.isUndecided]: undefined recursion, a `sh:pattern` evaluation that exceeds
     * [patternTimeout]).
     */
    public val strictMode: Boolean = false,
    /**
     * Whether [ValidationReport.warnings] is populated with the report-level warnings of the native engine
     * (constructs skipped under [UnsupportedFeatureHandling.IGNORE_WITH_WARNING]). With `false` the list is empty,
     * and so is their RDF export (`ksh:warning`). Validation results are not affected, whatever their severity:
     * results of severity `sh:Warning` are always reported.
     */
    public val includeWarnings: Boolean = true,
    public val maxViolations: Int = 1000,
    public val timeout: Duration = Duration.ofMinutes(5),
    /**
     * Not supported by the Kastor native engine (provider ids `kastor` and `memory`): `true` is rejected with an
     * [UnsupportedShaclOperationException] when the validator is created.
     */
    public val parallelValidation: Boolean = false,
    /**
     * Not supported by the Kastor native engine (provider ids `kastor` and `memory`): `true` is rejected with an
     * [UnsupportedShaclOperationException] when the validator is created.
     */
    public val streamingMode: Boolean = false,
    public val validateClosedShapes: Boolean = true,
    /**
     * Forces a specific provider; must match [ShaclValidatorProvider.getType] (e.g. `kastor`, `rdf4j`). The legacy
     * id `memory` is an alias of `kastor`.
     */
    public val providerId: String? = null,
    /**
     * Provider ordering when several engines satisfy [profile].
     */
    public val enginePreference: EnginePreference = EnginePreference.AUTO,
    /**
     * Maximum `sh:node` / logical nesting depth per validation root (native engine).
     * Default follows architecture §9.1.
     */
    public val maxRecursionDepth: Int = 64,
    public val cache: CacheConfig = CacheConfig(),
    public val imports: ImportConfig = ImportConfig(),
    public val dataset: DatasetValidationConfig = DatasetValidationConfig(),
    /** When false (default P1a), triple terms inside `sh:in` / `sh:hasValue` cause compile failure. */
    public val allowTripleTermsInShapeParameters: Boolean = false,
    /**
     * Hard cap on **data graph + shapes graph** triple count (estimated via `RdfGraph.size`) before
     * validation runs. Default [Long.MAX_VALUE] (no limit). Lower this for untrusted input (e.g. `500_000`)
     * to bound memory; enforced by the RDF4J bridge and the native engine.
     */
    public val maxCombinedGraphTriples: Long = Long.MAX_VALUE,
    /**
     * What the native engine does with SHACL features it recognises but cannot evaluate (blank nodes at node
     * expression positions that are no node expression, SPARQL node expressions
     * used as `sh:targetWhere` values, SHACL functions called from SPARQL that have no node expression body,
     * SPARQL-based targets). SHACL-SPARQL constraints, constraint components, the SHACL 1.2 node expressions at
     * `sh:targetNode` / `sh:values` / `sh:defaultValue`, the `sh:expression` and `sh:nodeByExpression` constraints, and
     * SHACL functions are supported.
     * [UnsupportedFeatureHandling.FAIL] (default) rejects the shapes graph so such constraints are never silently
     * skipped.
     */
    public val unsupportedFeatures: UnsupportedFeatureHandling = UnsupportedFeatureHandling.FAIL,
    /**
     * Maximum number of nodes in any intermediate or final node set of one SHACL property path evaluation (native
     * engine). Exceeding it fails validation instead of exhausting memory.
     */
    public val maxPathValueNodes: Int = 1_000_000,
    /**
     * SHACL 1.2 `sh:conformanceDisallows` (native and RDF4J validators): the result severities — `sh:Violation`, `sh:Warning`,
     * `sh:Info`, `sh:Debug`, `sh:Trace` or a custom severity IRI — whose results make [ValidationReport.isValid]
     * false. `null` (default) applies the SHACL default: every severity except `sh:Debug` and `sh:Trace`. Results of
     * other severities are still reported. Results about undefined recursive dependencies
     * ([ValidationViolation.isUndefinedRecursion]) carry the source shape's declared severity, so they block exactly when
     * a failure of that shape would.
     */
    public val conformanceDisallows: Set<Iri>? = null,
    /**
     * Budget of **one** `sh:pattern` evaluation, i.e. matching one pattern against one value node (native engine).
     * Patterns run on a linear-time engine (RE2/J; no pattern backtracks), so the cost of a match grows with the
     * length of the value times the size of the compiled pattern: this budget bounds what one very long value can
     * cost.
     *
     * The budget is **counted in steps** of the regular expression engine, at 200,000 steps per millisecond of this
     * duration (the default of one second is two hundred million steps). Each character the engine reads costs as
     * many steps as the compiled pattern has instructions, which is the most work the engine can do for one read
     * (about 2.5 to 5 ns per step on current hardware), so a step count measures work, not just length. Counting steps
     * instead of measuring time makes the outcome deterministic: the same pattern and value are decided, or not, on
     * every machine, under any load and across garbage collection pauses. The wall clock is only a backstop: an
     * evaluation is also stopped when ten times this duration has passed.
     *
     * A value on which a pattern exceeds the budget is **reported**: the constraint is undecided for that value,
     * which yields a result naming the pattern, marked [ValidationViolation.isPatternTimeout] (`ksh:resultStatus
     * ksh:PatternTimeout` in RDF), with the shape's severity, so the value is not accepted and the report cannot
     * conform because of it. Validation continues with the other values and focus nodes; only [timeout] aborts a run.
     *
     * The linear-time engine does not recurse on its input, so a match can no longer exhaust the stack
     * ([ValidationViolation.isPatternTooComplex] is never reported any more).
     *
     * With [strictMode] it fails validation with a [ShaclValidationException] naming the pattern instead. Must be
     * positive; it never extends [timeout].
     */
    public val patternTimeout: Duration = Duration.ofSeconds(1),
) {

    /**
     * Whether [violation] makes a report non-conforming under [conformanceDisallows]. Its severity is the
     * violation's `sh:resultSeverity` IRI ([ValidationViolation.resultSeverityIri]) when set, otherwise the IRI of
     * its [ValidationViolation.severity]. Every validator (native, RDF4J) decides
     * [ValidationReport.isValid] with this rule.
     */
    public fun disallowsConformance(violation: ValidationViolation): Boolean =
        disallowsSeverity(violation.severity, violation.resultSeverityIri?.let { Iri(it) })

    internal fun disallowsSeverity(severity: ViolationSeverity, resultSeverityIri: Iri?): Boolean {
        val iri = resultSeverityIri ?: severity.toShaclSeverityIri()
        val disallowed = conformanceDisallows ?: return iri != SHACL.Debug && iri != SHACL.Trace
        return iri in disallowed
    }

    public fun copy(
        profile: ValidationProfile = this.profile,
        strictMode: Boolean = this.strictMode,
        includeWarnings: Boolean = this.includeWarnings,
        maxViolations: Int = this.maxViolations,
        timeout: Duration = this.timeout,
        parallelValidation: Boolean = this.parallelValidation,
        streamingMode: Boolean = this.streamingMode,
        validateClosedShapes: Boolean = this.validateClosedShapes,
        providerId: String? = this.providerId,
        enginePreference: EnginePreference = this.enginePreference,
        maxRecursionDepth: Int = this.maxRecursionDepth,
        cache: CacheConfig = this.cache,
        imports: ImportConfig = this.imports,
        dataset: DatasetValidationConfig = this.dataset,
        allowTripleTermsInShapeParameters: Boolean = this.allowTripleTermsInShapeParameters,
        maxCombinedGraphTriples: Long = this.maxCombinedGraphTriples,
        unsupportedFeatures: UnsupportedFeatureHandling = this.unsupportedFeatures,
        maxPathValueNodes: Int = this.maxPathValueNodes,
        conformanceDisallows: Set<Iri>? = this.conformanceDisallows,
        patternTimeout: Duration = this.patternTimeout,
    ): ValidationConfig = ValidationConfig(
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

    public override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ValidationConfig) return false
        return profile == other.profile &&
            strictMode == other.strictMode &&
            includeWarnings == other.includeWarnings &&
            maxViolations == other.maxViolations &&
            timeout == other.timeout &&
            parallelValidation == other.parallelValidation &&
            streamingMode == other.streamingMode &&
            validateClosedShapes == other.validateClosedShapes &&
            providerId == other.providerId &&
            enginePreference == other.enginePreference &&
            maxRecursionDepth == other.maxRecursionDepth &&
            cache == other.cache &&
            imports == other.imports &&
            dataset == other.dataset &&
            allowTripleTermsInShapeParameters == other.allowTripleTermsInShapeParameters &&
            maxCombinedGraphTriples == other.maxCombinedGraphTriples &&
            unsupportedFeatures == other.unsupportedFeatures &&
            maxPathValueNodes == other.maxPathValueNodes &&
            conformanceDisallows == other.conformanceDisallows &&
            patternTimeout == other.patternTimeout
    }

    public override fun hashCode(): Int = Objects.hash(
        profile,
        strictMode,
        includeWarnings,
        maxViolations,
        timeout,
        parallelValidation,
        streamingMode,
        validateClosedShapes,
        providerId,
        enginePreference,
        maxRecursionDepth,
        cache,
        imports,
        dataset,
        allowTripleTermsInShapeParameters,
        maxCombinedGraphTriples,
        unsupportedFeatures,
        maxPathValueNodes,
        conformanceDisallows,
        patternTimeout,
    )

    public override fun toString(): String =
        "ValidationConfig(profile=$profile, strictMode=$strictMode, includeWarnings=$includeWarnings, " +
            "maxViolations=$maxViolations, timeout=$timeout, parallelValidation=$parallelValidation, " +
            "streamingMode=$streamingMode, validateClosedShapes=$validateClosedShapes, providerId=$providerId, " +
            "enginePreference=$enginePreference, maxRecursionDepth=$maxRecursionDepth, cache=$cache, " +
            "imports=$imports, dataset=$dataset, allowTripleTermsInShapeParameters=$allowTripleTermsInShapeParameters, " +
            "maxCombinedGraphTriples=$maxCombinedGraphTriples, unsupportedFeatures=$unsupportedFeatures, " +
            "maxPathValueNodes=$maxPathValueNodes, conformanceDisallows=$conformanceDisallows, " +
            "patternTimeout=$patternTimeout)"

    /** Returns a mutable [ValidationConfigBuilder] initialized from this configuration. */
    public fun toBuilder(): ValidationConfigBuilder = ValidationConfigBuilder(this)

    public companion object {
        /** Returns a fresh [ValidationConfigBuilder] with default settings. */
        @JvmStatic
        public fun builder(): ValidationConfigBuilder = ValidationConfigBuilder()

        /** Java-friendly alias for [default] (`default` is a reserved keyword in Java). */
        @JvmStatic
        public fun defaults(): ValidationConfig = default()

        /**
         * Create a default configuration.
         */
        @JvmStatic
        public fun default(): ValidationConfig = ValidationConfig()

        /**
         * Create a configuration for SHACL Core validation.
         */
        @JvmStatic
        public fun shaclCore(): ValidationConfig = ValidationConfig(
            profile = ValidationProfile.SHACL_CORE
        )

        /**
         * Create a configuration for SHACL SPARQL validation.
         */
        @JvmStatic
        public fun shaclSparql(): ValidationConfig = ValidationConfig(
            profile = ValidationProfile.SHACL_SPARQL
        )

        /**
         * Create a configuration for strict validation.
         */
        @JvmStatic
        public fun strict(): ValidationConfig = ValidationConfig(
            strictMode = true,
            validateClosedShapes = true,
        )

        /**
         * Create a configuration for large graphs.
         */
        @JvmStatic
        public fun forLargeGraphs(): ValidationConfig = ValidationConfig(
            streamingMode = false,
            parallelValidation = false,
            maxViolations = 10000
        )

        /**
         * Create a configuration for fast validation.
         */
        @JvmStatic
        public fun forFastValidation(): ValidationConfig = ValidationConfig(
            includeWarnings = false,
            timeout = Duration.ofMinutes(1)
        )

        /**
         * Tighter caps for validating **untrusted** RDF: limits combined triples and violation collection.
         * Applies to the RDF4J and native (`kastor`) providers.
         */
        @JvmStatic
        @JvmOverloads
        public fun rdf4jUntrustedInputLimits(
            maxCombinedGraphTriples: Long = 500_000L,
            maxViolations: Int = 1_000,
        ): ValidationConfig =
            ValidationConfig(
                maxCombinedGraphTriples = maxCombinedGraphTriples,
                maxViolations = maxViolations,
            )

        /**
         * Create a configuration for memory-constrained environments.
         */
        @JvmStatic
        public fun forMemoryConstrained(): ValidationConfig = ValidationConfig(
            streamingMode = false,
            maxCombinedGraphTriples = 100_000,
            maxViolations = 100
        )
    }
}

/**
 * Validation profiles for different SHACL constraint types.
 */
public enum class ValidationProfile {
    SHACL_CORE,           // Core SHACL constraints (PropertyShape, NodeShape)
    SHACL_SPARQL,         // SPARQL-based constraints
    SHACL_JS,             // JavaScript-based constraints
    SHACL_PY,             // Python-based constraints
    SHACL_DASH,           // DASH extensions
    CUSTOM,               // Custom constraint types
    STRICT,               // Strict validation mode
    PERMISSIVE,           // Permissive validation mode
    COMPREHENSIVE         // All available constraint types
}

/**
 * SHACL Shape representation.
 */
public class ShaclShape(
    public val shapeUri: String,
    public val targetClass: String? = null,
    public val targetNode: String? = null,
    public val targetSubjectsOf: String? = null,
    public val targetObjectsOf: String? = null,
    public val deactivated: Boolean = false,
    public val closed: Boolean = false,
    public val ignoredProperties: List<String> = emptyList(),
    public val constraints: List<ShaclConstraint> = emptyList(),
) {
    public fun copy(
        shapeUri: String = this.shapeUri,
        targetClass: String? = this.targetClass,
        targetNode: String? = this.targetNode,
        targetSubjectsOf: String? = this.targetSubjectsOf,
        targetObjectsOf: String? = this.targetObjectsOf,
        deactivated: Boolean = this.deactivated,
        closed: Boolean = this.closed,
        ignoredProperties: List<String> = this.ignoredProperties,
        constraints: List<ShaclConstraint> = this.constraints,
    ): ShaclShape = ShaclShape(
        shapeUri = shapeUri, targetClass = targetClass, targetNode = targetNode,
        targetSubjectsOf = targetSubjectsOf, targetObjectsOf = targetObjectsOf,
        deactivated = deactivated, closed = closed, ignoredProperties = ignoredProperties, constraints = constraints,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ShaclShape && shapeUri == other.shapeUri && targetClass == other.targetClass &&
                targetNode == other.targetNode && targetSubjectsOf == other.targetSubjectsOf &&
                targetObjectsOf == other.targetObjectsOf && deactivated == other.deactivated &&
                closed == other.closed && ignoredProperties == other.ignoredProperties && constraints == other.constraints
            )

    public override fun hashCode(): Int = java.util.Objects.hash(
        shapeUri, targetClass, targetNode, targetSubjectsOf, targetObjectsOf, deactivated, closed, ignoredProperties, constraints,
    )

    public override fun toString(): String =
        "ShaclShape(shapeUri=$shapeUri, targetClass=$targetClass, targetNode=$targetNode, " +
            "targetSubjectsOf=$targetSubjectsOf, targetObjectsOf=$targetObjectsOf, deactivated=$deactivated, " +
            "closed=$closed, ignoredProperties=$ignoredProperties, constraints=$constraints)"
}

/**
 * SHACL Constraint representation.
 */
public class ShaclConstraint(
    public val constraintType: ConstraintType,
    public val path: String? = null,
    public val severity: ViolationSeverity = ViolationSeverity.VIOLATION,
    public val message: String? = null,
    public val parameters: Map<String, Any> = emptyMap(),
) {
    public fun copy(
        constraintType: ConstraintType = this.constraintType,
        path: String? = this.path,
        severity: ViolationSeverity = this.severity,
        message: String? = this.message,
        parameters: Map<String, Any> = this.parameters,
    ): ShaclConstraint = ShaclConstraint(
        constraintType = constraintType, path = path, severity = severity, message = message, parameters = parameters,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ShaclConstraint && constraintType == other.constraintType && path == other.path &&
                severity == other.severity && message == other.message && parameters == other.parameters
            )

    public override fun hashCode(): Int = java.util.Objects.hash(constraintType, path, severity, message, parameters)

    public override fun toString(): String =
        "ShaclConstraint(constraintType=$constraintType, path=$path, severity=$severity, message=$message, parameters=$parameters)"
}

/**
 * SHACL constraint types.
 */
public enum class ConstraintType {
    // Property constraints
    PROPERTY_SHAPE,
    /** Native use: `sh:closed` violations (maps to `ClosedConstraintComponent`). */
    CLOSED,
    MIN_COUNT,
    MAX_COUNT,
    UNIQUE_LANG,
    LANGUAGE_IN,
    EQUALS,
    DISJOINT,
    LESS_THAN,
    LESS_THAN_OR_EQUALS,
    NOT,
    AND,
    OR,
    XONE,
    NODE,
    NODE_BY_EXPRESSION,
    /** SHACL 1.2 Node Expressions `sh:expression` (maps to `sh:ExpressionConstraintComponent`). */
    EXPRESSION,

    // Value constraints
    DATATYPE,
    CLASS,
    NODE_KIND,
    MIN_LENGTH,
    MAX_LENGTH,
    PATTERN,
    FLAGS,
    MIN_INCLUSIVE,
    MAX_INCLUSIVE,
    MIN_EXCLUSIVE,
    MAX_EXCLUSIVE,
    IN,
    HAS_VALUE,

    // SPARQL constraints
    SPARQL_CONSTRAINT,
    SPARQL_CONSTRAINT_COMPONENT,

    // Qualified value shapes (native)
    QUALIFIED_VALUE_SHAPE,
    QUALIFIED_MIN_COUNT,
    QUALIFIED_MAX_COUNT,

    /** SHACL 1.2 list constraints */
    MIN_LIST_LENGTH,
    MAX_LIST_LENGTH,
    MEMBER_SHAPE,
    UNIQUE_MEMBERS,
    SUBSET_OF,
    SINGLE_LINE,
    SOME_VALUE,
    ROOT_CLASS,
    UNIQUE_VALUES_FOR,
    /** Like `sh:node`; maps to `sh:ShapeConstraintComponent`. */
    SHAPE,
    REIFIER_SHAPE,
    REIFICATION_REQUIRED,

    // JavaScript constraints
    JS_CONSTRAINT,

    // Python constraints
    PY_CONSTRAINT,

    // Custom constraints
    CUSTOM_CONSTRAINT
}

/**
 * Violation severity levels.
 */
public enum class ViolationSeverity {
    INFO, // Informational message
    WARNING, // Warning that should be addressed
    VIOLATION, // Constraint violation
    ERROR, // Critical error
    /** SHACL 1.2 diagnostic severity (lighter than Info). */
    DEBUG,
    TRACE,
}









