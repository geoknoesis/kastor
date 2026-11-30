// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.reasoning

import com.geoknoesis.kastor.rdf.*
import java.time.Duration
import java.util.Objects

public class ReasoningResult(
    public val originalGraph: RdfGraph,
    public val inferredTriples: List<RdfTriple>,
    public val classification: ClassificationResult?,
    public val consistencyCheck: ConsistencyResult,
    public val reasoningTime: Duration,
    public val statistics: ReasoningStatistics,
) {
    public fun copy(
        originalGraph: RdfGraph = this.originalGraph,
        inferredTriples: List<RdfTriple> = this.inferredTriples,
        classification: ClassificationResult? = this.classification,
        consistencyCheck: ConsistencyResult = this.consistencyCheck,
        reasoningTime: Duration = this.reasoningTime,
        statistics: ReasoningStatistics = this.statistics,
    ): ReasoningResult = ReasoningResult(
        originalGraph = originalGraph,
        inferredTriples = inferredTriples,
        classification = classification,
        consistencyCheck = consistencyCheck,
        reasoningTime = reasoningTime,
        statistics = statistics,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ReasoningResult &&
                originalGraph == other.originalGraph &&
                inferredTriples == other.inferredTriples &&
                classification == other.classification &&
                consistencyCheck == other.consistencyCheck &&
                reasoningTime == other.reasoningTime &&
                statistics == other.statistics
            )

    public override fun hashCode(): Int =
        Objects.hash(originalGraph, inferredTriples, classification, consistencyCheck, reasoningTime, statistics)

    public override fun toString(): String =
        "ReasoningResult(originalGraph=$originalGraph, inferredTriples=$inferredTriples, classification=$classification, " +
            "consistencyCheck=$consistencyCheck, reasoningTime=$reasoningTime, statistics=$statistics)"
}

public class ClassificationResult(
    public val classHierarchy: Map<Iri, List<Iri>>, // class -> superclasses
    public val instanceClassifications: Map<Iri, List<Iri>>, // instance -> types
    public val propertyHierarchy: Map<Iri, List<Iri>>, // property -> superproperties
    public val equivalentClasses: Map<Iri, Set<Iri>> = emptyMap(),
    public val disjointClasses: Map<Iri, Set<Iri>> = emptyMap(),
) {
    public fun copy(
        classHierarchy: Map<Iri, List<Iri>> = this.classHierarchy,
        instanceClassifications: Map<Iri, List<Iri>> = this.instanceClassifications,
        propertyHierarchy: Map<Iri, List<Iri>> = this.propertyHierarchy,
        equivalentClasses: Map<Iri, Set<Iri>> = this.equivalentClasses,
        disjointClasses: Map<Iri, Set<Iri>> = this.disjointClasses,
    ): ClassificationResult = ClassificationResult(
        classHierarchy = classHierarchy,
        instanceClassifications = instanceClassifications,
        propertyHierarchy = propertyHierarchy,
        equivalentClasses = equivalentClasses,
        disjointClasses = disjointClasses,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ClassificationResult &&
                classHierarchy == other.classHierarchy &&
                instanceClassifications == other.instanceClassifications &&
                propertyHierarchy == other.propertyHierarchy &&
                equivalentClasses == other.equivalentClasses &&
                disjointClasses == other.disjointClasses
            )

    public override fun hashCode(): Int =
        Objects.hash(classHierarchy, instanceClassifications, propertyHierarchy, equivalentClasses, disjointClasses)

    public override fun toString(): String =
        "ClassificationResult(classHierarchy=$classHierarchy, instanceClassifications=$instanceClassifications, " +
            "propertyHierarchy=$propertyHierarchy, equivalentClasses=$equivalentClasses, disjointClasses=$disjointClasses)"
}

public class ConsistencyResult(
    public val isConsistent: Boolean,
    public val inconsistencies: List<Inconsistency>,
    public val warnings: List<String>,
    public val explanations: List<Explanation> = emptyList(),
) {
    public fun copy(
        isConsistent: Boolean = this.isConsistent,
        inconsistencies: List<Inconsistency> = this.inconsistencies,
        warnings: List<String> = this.warnings,
        explanations: List<Explanation> = this.explanations,
    ): ConsistencyResult = ConsistencyResult(
        isConsistent = isConsistent,
        inconsistencies = inconsistencies,
        warnings = warnings,
        explanations = explanations,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ConsistencyResult &&
                isConsistent == other.isConsistent &&
                inconsistencies == other.inconsistencies &&
                warnings == other.warnings &&
                explanations == other.explanations
            )

    public override fun hashCode(): Int = Objects.hash(isConsistent, inconsistencies, warnings, explanations)

    public override fun toString(): String =
        "ConsistencyResult(isConsistent=$isConsistent, inconsistencies=$inconsistencies, warnings=$warnings, explanations=$explanations)"
}

public class Inconsistency(
    public val type: InconsistencyType,
    public val description: String,
    public val affectedResources: List<RdfTerm>,
    public val severity: Severity = Severity.ERROR,
) {
    public fun copy(
        type: InconsistencyType = this.type,
        description: String = this.description,
        affectedResources: List<RdfTerm> = this.affectedResources,
        severity: Severity = this.severity,
    ): Inconsistency = Inconsistency(
        type = type,
        description = description,
        affectedResources = affectedResources,
        severity = severity,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is Inconsistency &&
                type == other.type &&
                description == other.description &&
                affectedResources == other.affectedResources &&
                severity == other.severity
            )

    public override fun hashCode(): Int = Objects.hash(type, description, affectedResources, severity)

    public override fun toString(): String =
        "Inconsistency(type=$type, description=$description, affectedResources=$affectedResources, severity=$severity)"
}

public enum class InconsistencyType {
    CLASS_CONFLICT, PROPERTY_CONFLICT, DOMAIN_RANGE_VIOLATION,
    FUNCTIONAL_PROPERTY_VIOLATION, CARDINALITY_VIOLATION,
    DISJOINTNESS_VIOLATION, EQUIVALENCE_CONFLICT
}

public enum class Severity {
    INFO, WARNING, ERROR, CRITICAL
}

public class Explanation(
    public val rule: String,
    public val premises: List<RdfTriple>,
    public val conclusion: RdfTriple,
) {
    public fun copy(
        rule: String = this.rule,
        premises: List<RdfTriple> = this.premises,
        conclusion: RdfTriple = this.conclusion,
    ): Explanation = Explanation(rule = rule, premises = premises, conclusion = conclusion)

    public override fun equals(other: Any?): Boolean =
        this === other || (other is Explanation && rule == other.rule && premises == other.premises && conclusion == other.conclusion)

    public override fun hashCode(): Int = Objects.hash(rule, premises, conclusion)

    public override fun toString(): String =
        "Explanation(rule=$rule, premises=$premises, conclusion=$conclusion)"
}

public class ReasoningStatistics(
    public val totalTriples: Int,
    public val inferredTriples: Int,
    public val classesProcessed: Int,
    public val propertiesProcessed: Int,
    public val rulesApplied: Map<String, Int>,
    public val memoryUsage: Long,
    public val cpuTime: Duration,
) {
    public fun copy(
        totalTriples: Int = this.totalTriples,
        inferredTriples: Int = this.inferredTriples,
        classesProcessed: Int = this.classesProcessed,
        propertiesProcessed: Int = this.propertiesProcessed,
        rulesApplied: Map<String, Int> = this.rulesApplied,
        memoryUsage: Long = this.memoryUsage,
        cpuTime: Duration = this.cpuTime,
    ): ReasoningStatistics = ReasoningStatistics(
        totalTriples = totalTriples,
        inferredTriples = inferredTriples,
        classesProcessed = classesProcessed,
        propertiesProcessed = propertiesProcessed,
        rulesApplied = rulesApplied,
        memoryUsage = memoryUsage,
        cpuTime = cpuTime,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ReasoningStatistics &&
                totalTriples == other.totalTriples &&
                inferredTriples == other.inferredTriples &&
                classesProcessed == other.classesProcessed &&
                propertiesProcessed == other.propertiesProcessed &&
                rulesApplied == other.rulesApplied &&
                memoryUsage == other.memoryUsage &&
                cpuTime == other.cpuTime
            )

    public override fun hashCode(): Int = Objects.hash(
        totalTriples, inferredTriples, classesProcessed, propertiesProcessed, rulesApplied, memoryUsage, cpuTime,
    )

    public override fun toString(): String =
        "ReasoningStatistics(totalTriples=$totalTriples, inferredTriples=$inferredTriples, " +
            "classesProcessed=$classesProcessed, propertiesProcessed=$propertiesProcessed, " +
            "rulesApplied=$rulesApplied, memoryUsage=$memoryUsage, cpuTime=$cpuTime)"
}

public class ValidationReport(
    public val isValid: Boolean,
    public val violations: List<ValidationViolation>,
    public val warnings: List<String>,
    public val statistics: ValidationStatistics,
) {
    public fun copy(
        isValid: Boolean = this.isValid,
        violations: List<ValidationViolation> = this.violations,
        warnings: List<String> = this.warnings,
        statistics: ValidationStatistics = this.statistics,
    ): ValidationReport = ValidationReport(
        isValid = isValid,
        violations = violations,
        warnings = warnings,
        statistics = statistics,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ValidationReport &&
                isValid == other.isValid &&
                violations == other.violations &&
                warnings == other.warnings &&
                statistics == other.statistics
            )

    public override fun hashCode(): Int = Objects.hash(isValid, violations, warnings, statistics)

    public override fun toString(): String =
        "ValidationReport(isValid=$isValid, violations=$violations, warnings=$warnings, statistics=$statistics)"
}

public class ValidationViolation(
    public val constraint: String,
    public val resource: RdfTerm,
    public val message: String,
    public val severity: Severity,
) {
    public fun copy(
        constraint: String = this.constraint,
        resource: RdfTerm = this.resource,
        message: String = this.message,
        severity: Severity = this.severity,
    ): ValidationViolation = ValidationViolation(
        constraint = constraint,
        resource = resource,
        message = message,
        severity = severity,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ValidationViolation &&
                constraint == other.constraint &&
                resource == other.resource &&
                message == other.message &&
                severity == other.severity
            )

    public override fun hashCode(): Int = Objects.hash(constraint, resource, message, severity)

    public override fun toString(): String =
        "ValidationViolation(constraint=$constraint, resource=$resource, message=$message, severity=$severity)"
}

public class ValidationStatistics(
    public val constraintsChecked: Int,
    public val violationsFound: Int,
    public val warningsFound: Int,
    public val validationTime: Duration,
) {
    public fun copy(
        constraintsChecked: Int = this.constraintsChecked,
        violationsFound: Int = this.violationsFound,
        warningsFound: Int = this.warningsFound,
        validationTime: Duration = this.validationTime,
    ): ValidationStatistics = ValidationStatistics(
        constraintsChecked = constraintsChecked,
        violationsFound = violationsFound,
        warningsFound = warningsFound,
        validationTime = validationTime,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ValidationStatistics &&
                constraintsChecked == other.constraintsChecked &&
                violationsFound == other.violationsFound &&
                warningsFound == other.warningsFound &&
                validationTime == other.validationTime
            )

    public override fun hashCode(): Int =
        Objects.hash(constraintsChecked, violationsFound, warningsFound, validationTime)

    public override fun toString(): String =
        "ValidationStatistics(constraintsChecked=$constraintsChecked, violationsFound=$violationsFound, " +
            "warningsFound=$warningsFound, validationTime=$validationTime)"
}
