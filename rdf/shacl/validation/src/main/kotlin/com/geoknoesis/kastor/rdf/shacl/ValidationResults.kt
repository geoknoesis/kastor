// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl

import com.geoknoesis.kastor.rdf.*
import java.time.Duration
import java.util.Objects

/**
 * Comprehensive SHACL validation report.
 */
public class ValidationReport(
    public val isValid: Boolean,
    public val violations: List<ValidationViolation>,
    public val warnings: List<ValidationWarning>,
    public val statistics: ValidationStatistics,
    public val validationTime: Duration,
    public val validatedResources: Int,
    public val validatedConstraints: Int,
    public val shapeViolations: Map<String, List<ValidationViolation>> = emptyMap(),
    public val constraintViolations: Map<String, List<ValidationViolation>> = emptyMap(),
    /**
     * True when the engine produced more violation rows than returned (see [ValidationConfig.maxViolations]).
     */
    public val violationsTruncated: Boolean = false,
) {

    /**
     * True when at least one result has severity [ViolationSeverity.VIOLATION] or [ViolationSeverity.ERROR].
     *
     * Unlike [isValid] (SHACL `sh:conforms`, which is false as soon as a result of severity `sh:Violation`,
     * `sh:Warning`, `sh:Info` or a custom severity exists), this helper lets callers treat lower severities as
     * non-blocking.
     *
     * When [violationsTruncated] is true the results beyond [ValidationConfig.maxViolations] are not in [violations],
     * so their severities are unknown: the helper then fails closed and returns true, so that a flood of lower-severity
     * results cannot hide a Violation reported after them.
     */
    public val hasViolations: Boolean
        get() = violationsTruncated ||
            violations.any { it.severity == ViolationSeverity.VIOLATION || it.severity == ViolationSeverity.ERROR }

    /**
     * Get all violations by severity.
     */
    public fun getViolationsBySeverity(severity: ViolationSeverity): List<ValidationViolation> {
        return violations.filter { it.severity == severity }
    }

    /**
     * Get violations for a specific resource.
     */
    public fun getViolationsForResource(resource: RdfResource): List<ValidationViolation> {
        return violations.filter { it.focusNode == resource }
    }

    /**
     * Get violations for a specific shape.
     */
    public fun getViolationsForShape(shapeUri: String): List<ValidationViolation> {
        return shapeViolations[shapeUri] ?: emptyList()
    }

    /**
     * Get violations for a specific constraint type.
     */
    public fun getViolationsForConstraint(constraintType: ConstraintType): List<ValidationViolation> {
        return violations.filter { it.constraint.constraintType == constraintType }
    }

    /**
     * Get summary of validation results.
     */
    public fun getSummary(): ValidationSummary {
        return ValidationSummary(
            isValid = isValid,
            totalViolations = violations.size,
            violationsBySeverity = violations.groupBy { it.severity }.mapValues { it.value.size },
            violationsByShape = shapeViolations.mapValues { it.value.size },
            violationsByConstraint = constraintViolations.mapValues { it.value.size },
            validationTime = validationTime,
            validatedResources = validatedResources,
            validatedConstraints = validatedConstraints
        )
    }

    public fun copy(
        isValid: Boolean = this.isValid,
        violations: List<ValidationViolation> = this.violations,
        warnings: List<ValidationWarning> = this.warnings,
        statistics: ValidationStatistics = this.statistics,
        validationTime: Duration = this.validationTime,
        validatedResources: Int = this.validatedResources,
        validatedConstraints: Int = this.validatedConstraints,
        shapeViolations: Map<String, List<ValidationViolation>> = this.shapeViolations,
        constraintViolations: Map<String, List<ValidationViolation>> = this.constraintViolations,
        violationsTruncated: Boolean = this.violationsTruncated,
    ): ValidationReport = ValidationReport(
        isValid = isValid,
        violations = violations,
        warnings = warnings,
        statistics = statistics,
        validationTime = validationTime,
        validatedResources = validatedResources,
        validatedConstraints = validatedConstraints,
        shapeViolations = shapeViolations,
        constraintViolations = constraintViolations,
        violationsTruncated = violationsTruncated,
    )

    public override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ValidationReport) return false
        return isValid == other.isValid &&
            violations == other.violations &&
            warnings == other.warnings &&
            statistics == other.statistics &&
            validationTime == other.validationTime &&
            validatedResources == other.validatedResources &&
            validatedConstraints == other.validatedConstraints &&
            shapeViolations == other.shapeViolations &&
            constraintViolations == other.constraintViolations &&
            violationsTruncated == other.violationsTruncated
    }

    public override fun hashCode(): Int = Objects.hash(
        isValid,
        violations,
        warnings,
        statistics,
        validationTime,
        validatedResources,
        validatedConstraints,
        shapeViolations,
        constraintViolations,
        violationsTruncated,
    )

    public override fun toString(): String =
        "ValidationReport(isValid=$isValid, violations=$violations, warnings=$warnings, statistics=$statistics, " +
            "validationTime=$validationTime, validatedResources=$validatedResources, " +
            "validatedConstraints=$validatedConstraints, shapeViolations=$shapeViolations, " +
            "constraintViolations=$constraintViolations, violationsTruncated=$violationsTruncated)"
}

/**
 * SHACL validation violation.
 */
public class ValidationViolation(
    public val severity: ViolationSeverity,
    public val constraint: ShaclConstraint,
    /** Focus node or literal targeted by this violation (`sh:focusNode`). */
    public val focusNode: RdfTerm,
    public val message: String,
    public val path: List<RdfTerm>? = null,
    /** Offending RDF term when known; emitted as `sh:value` on `sh:ValidationResult`. */
    public val value: RdfTerm? = null,
    public val explanation: String? = null,
    public val suggestedFix: String? = null,
    public val shapeUri: String? = null,
    public val violationCode: String? = null,
    public val context: Map<String, Any> = emptyMap(),
    /** Non-standard `sh:resultSeverity` IRI (SHACL allows user-defined severities). */
    public val resultSeverityIri: String? = null,
    /**
     * Full `sh:resultPath` term when the path is not representable by [path] (inverse, alternative, closures…).
     * Blank-node path structures are described by [resultPathTriples].
     */
    public val resultPathNode: RdfTerm? = null,
    /** Triples describing the blank-node structure rooted at [resultPathNode] (empty for IRI paths). */
    public val resultPathTriples: List<RdfTriple> = emptyList(),
    /** `sh:message` values of the source shape/constraint (with language tags), emitted as `sh:resultMessage`. */
    public val resultMessages: List<Literal> = emptyList(),
    /**
     * `sh:sourceConstraint` (e.g. the SHACL-SPARQL constraint node), when applicable. For a blank-node expression of
     * `sh:expression`, or a blank-node shape of `sh:nodeByExpression`, the native engine attaches an internal handle
     * from which [toShaclValidationReportRdf] writes the node's deep copy; nothing is copied until then and no
     * internal engine types are exposed in [context].
     */
    public val sourceConstraint: RdfTerm? = null,
    /**
     * `sh:sourceConstraintComponent` when it is not implied by [constraint] (a SPARQL-based constraint component);
     * when non-null it replaces the component derived from the constraint type.
     */
    public val sourceConstraintComponent: String? = null,
    /** SHACL-SPARQL result annotations (`sh:resultAnnotation`): property to values, emitted on the `sh:ValidationResult`. */
    public val resultAnnotations: Map<Iri, List<RdfTerm>> = emptyMap(),
) {

    /** Internal handle for `sh:sourceConstraint` deep-copy serialization; never exposed in [context]. */
    internal var sourceConstraintTriples: SourceConstraintTriples? = null
        private set

    internal fun withSourceConstraintTriples(triples: SourceConstraintTriples?): ValidationViolation =
        copy().also { it.sourceConstraintTriples = triples }

    /**
     * Get a human-readable description of the violation.
     */
    public fun getDescription(): String {
        val sb = StringBuilder()
        sb.append("${severity.name}: $message")
        if (explanation != null) {
            sb.append("\n  Explanation: $explanation")
        }
        if (suggestedFix != null) {
            sb.append("\n  Suggested fix: $suggestedFix")
        }
        if (violationCode != null) {
            sb.append("\n  Violation code: $violationCode")
        }
        return sb.toString()
    }

    /**
     * True when this result does not report a failure but an **undefined** answer: the constraint's outcome depends
     * on a recursive shape dependency through a non-monotone operator (`sh:not`, `sh:xone`, `sh:qualifiedMaxCount`,
     * disjoint qualified value shapes), or a `sh:targetWhere` membership that is undefined for the same reason.
     * Such a result keeps the source shape's declared severity and constraint component, so it affects
     * [ValidationReport.isValid] exactly as a failure of that constraint would; its [violationCode] is
     * [UNDEFINED_RECURSION_CODE].
     */
    public val isUndefinedRecursion: Boolean get() = violationCode == UNDEFINED_RECURSION_CODE

    /**
     * True when this result reports that a constraint could not be decided because one `sh:pattern` evaluation used
     * up [ValidationConfig.patternTimeout] ([violationCode] is [PATTERN_TIMEOUT_CODE]). The value is not accepted as
     * conforming: the result has the source shape's severity and blocks conformance as a failure would.
     */
    public val isPatternTimeout: Boolean get() = violationCode == PATTERN_TIMEOUT_CODE

    /**
     * True when this result reports that a constraint could not be decided because the regular expression engine ran
     * out of stack while matching a `sh:pattern` ([violationCode] is [PATTERN_TOO_COMPLEX_CODE]). Like
     * [isPatternTimeout], it blocks conformance as a failure would. The native engine no longer reports it: patterns
     * run on a linear-time engine that does not recurse on its input.
     */
    public val isPatternTooComplex: Boolean get() = violationCode == PATTERN_TOO_COMPLEX_CODE

    /**
     * True when this result does not report a definite failure but a constraint the engine could **not decide**
     * ([isUndefinedRecursion], [isPatternTimeout] or [isPatternTooComplex]); [resultStatus] says which.
     */
    public val isUndecided: Boolean get() = resultStatus != null

    /**
     * The `ksh:resultStatus` of this result ([KastorShaclVocabulary.UndefinedRecursion],
     * [KastorShaclVocabulary.PatternTimeout] or [KastorShaclVocabulary.PatternTooComplex]), or `null` for an ordinary
     * failure. Exported by [toShaclValidationReportRdf].
     */
    public val resultStatus: Iri?
        get() = when (violationCode) {
            UNDEFINED_RECURSION_CODE -> KastorShaclVocabulary.UndefinedRecursion
            PATTERN_TIMEOUT_CODE -> KastorShaclVocabulary.PatternTimeout
            PATTERN_TOO_COMPLEX_CODE -> KastorShaclVocabulary.PatternTooComplex
            else -> null
        }

    public fun copy(
        severity: ViolationSeverity = this.severity,
        constraint: ShaclConstraint = this.constraint,
        focusNode: RdfTerm = this.focusNode,
        message: String = this.message,
        path: List<RdfTerm>? = this.path,
        value: RdfTerm? = this.value,
        explanation: String? = this.explanation,
        suggestedFix: String? = this.suggestedFix,
        shapeUri: String? = this.shapeUri,
        violationCode: String? = this.violationCode,
        context: Map<String, Any> = this.context,
        resultSeverityIri: String? = this.resultSeverityIri,
        resultPathNode: RdfTerm? = this.resultPathNode,
        resultPathTriples: List<RdfTriple> = this.resultPathTriples,
        resultMessages: List<Literal> = this.resultMessages,
        sourceConstraint: RdfTerm? = this.sourceConstraint,
        sourceConstraintComponent: String? = this.sourceConstraintComponent,
        resultAnnotations: Map<Iri, List<RdfTerm>> = this.resultAnnotations,
    ): ValidationViolation = ValidationViolation(
        severity = severity,
        constraint = constraint,
        focusNode = focusNode,
        message = message,
        path = path,
        value = value,
        explanation = explanation,
        suggestedFix = suggestedFix,
        shapeUri = shapeUri,
        violationCode = violationCode,
        context = context,
        resultSeverityIri = resultSeverityIri,
        resultPathNode = resultPathNode,
        resultPathTriples = resultPathTriples,
        resultMessages = resultMessages,
        sourceConstraint = sourceConstraint,
        sourceConstraintComponent = sourceConstraintComponent,
        resultAnnotations = resultAnnotations,
    ).also { it.sourceConstraintTriples = this.sourceConstraintTriples }

    public override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ValidationViolation) return false
        return severity == other.severity &&
            constraint == other.constraint &&
            focusNode == other.focusNode &&
            message == other.message &&
            path == other.path &&
            value == other.value &&
            explanation == other.explanation &&
            suggestedFix == other.suggestedFix &&
            shapeUri == other.shapeUri &&
            violationCode == other.violationCode &&
            context == other.context &&
            resultSeverityIri == other.resultSeverityIri &&
            resultPathNode == other.resultPathNode &&
            resultPathTriples == other.resultPathTriples &&
            resultMessages == other.resultMessages &&
            sourceConstraint == other.sourceConstraint &&
            sourceConstraintComponent == other.sourceConstraintComponent &&
            resultAnnotations == other.resultAnnotations &&
            sourceConstraintTriples == other.sourceConstraintTriples
    }

    public override fun hashCode(): Int = Objects.hash(
        severity,
        constraint,
        focusNode,
        message,
        path,
        value,
        explanation,
        suggestedFix,
        shapeUri,
        violationCode,
        context,
        resultSeverityIri,
        resultPathNode,
        resultPathTriples,
        resultMessages,
        sourceConstraint,
        sourceConstraintComponent,
        resultAnnotations,
        sourceConstraintTriples,
    )

    public override fun toString(): String =
        "ValidationViolation(severity=$severity, constraint=$constraint, focusNode=$focusNode, message=$message, " +
            "path=$path, value=$value, explanation=$explanation, suggestedFix=$suggestedFix, shapeUri=$shapeUri, " +
            "violationCode=$violationCode, context=$context, resultSeverityIri=$resultSeverityIri, " +
            "resultPathNode=$resultPathNode, resultPathTriples=$resultPathTriples, resultMessages=$resultMessages, " +
            "sourceConstraint=$sourceConstraint, sourceConstraintComponent=$sourceConstraintComponent, " +
            "resultAnnotations=$resultAnnotations)"

    public companion object {
        /** [violationCode] of results about undefined recursive shape dependencies (see [isUndefinedRecursion]). */
        public const val UNDEFINED_RECURSION_CODE: String = "kastor:UndefinedRecursion"

        /** [violationCode] of results about a `sh:pattern` evaluation that exceeded its budget (see [isPatternTimeout]). */
        public const val PATTERN_TIMEOUT_CODE: String = "kastor:PatternTimeout"

        /** [violationCode] of results about a `sh:pattern` evaluation that exhausted the stack (see [isPatternTooComplex]). */
        public const val PATTERN_TOO_COMPLEX_CODE: String = "kastor:PatternTooComplex"

        /**
         * Key of the [context] entry that holds the reifier (an [RdfResource]) on results of `sh:reifierShape` — the
         * reifier that fails the shape, or whose conformance could not be decided ([isUndecided]). [value] of such a
         * result is the object of the reified triple, so several reifiers of one triple are told apart by this entry
         * (exported as `ksh:reifier`, see [KastorShaclVocabulary.reifier]).
         */
        public const val REIFIER_CONTEXT_KEY: String = "reifier"
    }
}

/**
 * Key of the [ValidationViolation.context] entry that holds the [SourceConstraintTriples] of the run, from which
 * [toShaclValidationReportRdf] writes the deep copy of a blank-node [ValidationViolation.sourceConstraint] into the
 * results graph (SHACL 1.2 Node Expressions §7.1 and §7.2). It is the only way from a result to its shapes graph
 * that leaves the public API unchanged.
 */
internal const val SOURCE_CONSTRAINT_TRIPLES_CONTEXT_KEY: String = "sourceConstraintTriples"

/**
 * The blank nodes of one shapes graph with their own triples, for the deep copies of `sh:sourceConstraint` values.
 * Nothing is computed until a report is written: [of] fetches the triples of a blank node from [describe] the first
 * time it is asked, and keeps them, so all the reports and results of a run fetch each blank node once, and in total
 * no more than the shapes graph [shapesTriples]. The writer follows the blank-node objects itself, one node at a time.
 * Thread-safe (a report can be written from several threads). Two instances are equal when their shapes graphs are,
 * so that results stay comparable across runs. Comparing results compares their handles, so equality is cheap: the
 * same instance or the same graph is equal at once, and otherwise the content hash of each graph, computed once,
 * tells most different graphs apart before their triples are compared.
 */
internal class SourceConstraintTriples(
    private val shapesTriples: List<RdfTriple>,
    private val describe: (BlankNode) -> List<RdfTriple>,
) {
    private val described = HashMap<BlankNode, List<RdfTriple>>()

    /** The most triples a deep copy, or all the deep copies of a report together, can hold: the shapes graph. */
    val maxTriples: Int get() = shapesTriples.size

    @Synchronized
    fun of(node: BlankNode): List<RdfTriple> = described.getOrPut(node) { describe(node) }

    /** The content hash of [shapesTriples], computed once. */
    private val contentHash: Int by lazy { shapesTriples.hashCode() }

    override fun equals(other: Any?): Boolean =
        this === other ||
            other is SourceConstraintTriples &&
            (other.shapesTriples === shapesTriples || (other.contentHash == contentHash && other.shapesTriples == shapesTriples))

    override fun hashCode(): Int = contentHash

    override fun toString(): String = "SourceConstraintTriples(${shapesTriples.size} shapes graph triples)"
}

/**
 * SHACL validation warning.
 */
public class ValidationWarning(
    public val message: String,
    public val resource: RdfResource? = null,
    public val shapeUri: String? = null,
    public val constraint: ShaclConstraint? = null,
    public val explanation: String? = null,
) {
    public fun copy(
        message: String = this.message,
        resource: RdfResource? = this.resource,
        shapeUri: String? = this.shapeUri,
        constraint: ShaclConstraint? = this.constraint,
        explanation: String? = this.explanation,
    ): ValidationWarning = ValidationWarning(message, resource, shapeUri, constraint, explanation)

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ValidationWarning && message == other.message && resource == other.resource &&
                shapeUri == other.shapeUri && constraint == other.constraint && explanation == other.explanation
            )

    public override fun hashCode(): Int = java.util.Objects.hash(message, resource, shapeUri, constraint, explanation)

    public override fun toString(): String =
        "ValidationWarning(message=$message, resource=$resource, shapeUri=$shapeUri, constraint=$constraint, explanation=$explanation)"
}

/**
 * Validation statistics.
 */
public class ValidationStatistics(
    public val totalResources: Int,
    public val validatedResources: Int,
    public val totalConstraints: Int,
    public val validatedConstraints: Int,
    public val shapesProcessed: Int,
    public val constraintsByType: Map<ConstraintType, Int>,
    public val violationsByType: Map<ConstraintType, Int>,
    public val warningsByType: Map<ConstraintType, Int>,
    public val averageValidationTimePerResource: Duration,
    public val memoryUsage: Long? = null,
) {
    public fun copy(
        totalResources: Int = this.totalResources,
        validatedResources: Int = this.validatedResources,
        totalConstraints: Int = this.totalConstraints,
        validatedConstraints: Int = this.validatedConstraints,
        shapesProcessed: Int = this.shapesProcessed,
        constraintsByType: Map<ConstraintType, Int> = this.constraintsByType,
        violationsByType: Map<ConstraintType, Int> = this.violationsByType,
        warningsByType: Map<ConstraintType, Int> = this.warningsByType,
        averageValidationTimePerResource: Duration = this.averageValidationTimePerResource,
        memoryUsage: Long? = this.memoryUsage,
    ): ValidationStatistics = ValidationStatistics(
        totalResources, validatedResources, totalConstraints, validatedConstraints, shapesProcessed,
        constraintsByType, violationsByType, warningsByType, averageValidationTimePerResource, memoryUsage,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ValidationStatistics && totalResources == other.totalResources &&
                validatedResources == other.validatedResources && totalConstraints == other.totalConstraints &&
                validatedConstraints == other.validatedConstraints && shapesProcessed == other.shapesProcessed &&
                constraintsByType == other.constraintsByType && violationsByType == other.violationsByType &&
                warningsByType == other.warningsByType && averageValidationTimePerResource == other.averageValidationTimePerResource &&
                memoryUsage == other.memoryUsage
            )

    public override fun hashCode(): Int = java.util.Objects.hash(
        totalResources, validatedResources, totalConstraints, validatedConstraints, shapesProcessed,
        constraintsByType, violationsByType, warningsByType, averageValidationTimePerResource, memoryUsage,
    )

    public override fun toString(): String =
        "ValidationStatistics(totalResources=$totalResources, validatedResources=$validatedResources, " +
            "totalConstraints=$totalConstraints, validatedConstraints=$validatedConstraints, shapesProcessed=$shapesProcessed, " +
            "constraintsByType=$constraintsByType, violationsByType=$violationsByType, warningsByType=$warningsByType, " +
            "averageValidationTimePerResource=$averageValidationTimePerResource, memoryUsage=$memoryUsage)"
}

/**
 * Validation summary.
 */
public class ValidationSummary(
    public val isValid: Boolean,
    public val totalViolations: Int,
    public val violationsBySeverity: Map<ViolationSeverity, Int>,
    public val violationsByShape: Map<String, Int>,
    public val violationsByConstraint: Map<String, Int>,
    public val validationTime: Duration,
    public val validatedResources: Int,
    public val validatedConstraints: Int,
) {
    public fun copy(
        isValid: Boolean = this.isValid,
        totalViolations: Int = this.totalViolations,
        violationsBySeverity: Map<ViolationSeverity, Int> = this.violationsBySeverity,
        violationsByShape: Map<String, Int> = this.violationsByShape,
        violationsByConstraint: Map<String, Int> = this.violationsByConstraint,
        validationTime: Duration = this.validationTime,
        validatedResources: Int = this.validatedResources,
        validatedConstraints: Int = this.validatedConstraints,
    ): ValidationSummary = ValidationSummary(
        isValid, totalViolations, violationsBySeverity, violationsByShape,
        violationsByConstraint, validationTime, validatedResources, validatedConstraints,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ValidationSummary && isValid == other.isValid && totalViolations == other.totalViolations &&
                violationsBySeverity == other.violationsBySeverity && violationsByShape == other.violationsByShape &&
                violationsByConstraint == other.violationsByConstraint && validationTime == other.validationTime &&
                validatedResources == other.validatedResources && validatedConstraints == other.validatedConstraints
            )

    public override fun hashCode(): Int = java.util.Objects.hash(
        isValid, totalViolations, violationsBySeverity, violationsByShape,
        violationsByConstraint, validationTime, validatedResources, validatedConstraints,
    )

    public override fun toString(): String =
        "ValidationSummary(isValid=$isValid, totalViolations=$totalViolations, violationsBySeverity=$violationsBySeverity, " +
            "violationsByShape=$violationsByShape, violationsByConstraint=$violationsByConstraint, " +
            "validationTime=$validationTime, validatedResources=$validatedResources, validatedConstraints=$validatedConstraints)"

    /**
     * Get a human-readable summary.
     */
    public fun getDescription(): String {
        val sb = StringBuilder()
        sb.append("Validation ${if (isValid) "PASSED" else "FAILED"}")
        sb.append("\n  Total violations: $totalViolations")
        if (violationsBySeverity.isNotEmpty()) {
            sb.append("\n  Violations by severity:")
            violationsBySeverity.forEach { (severity, count) ->
                sb.append("\n    $severity: $count")
            }
        }
        sb.append("\n  Validated resources: $validatedResources")
        sb.append("\n  Validated constraints: $validatedConstraints")
        sb.append("\n  Validation time: ${validationTime.toMillis()}ms")
        return sb.toString()
    }
}

/**
 * Detailed explanation of a validation result.
 */
public data class ValidationExplanation(
    public val violation: ValidationViolation,
    public val reasoning: String,
    public val examples: List<String> = emptyList(),
    public val references: List<String> = emptyList()
)

/**
 * Validation suggestion for fixing violations.
 */
public data class ValidationSuggestion(
    public val violation: ValidationViolation,
    public val suggestedAction: String,
    public val codeExample: String? = null,
    public val confidence: Double = 1.0
)









