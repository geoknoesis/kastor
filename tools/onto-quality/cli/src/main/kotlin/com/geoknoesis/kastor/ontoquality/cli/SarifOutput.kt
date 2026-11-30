// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.cli

import com.geoknoesis.kastor.ontoquality.QualityFinding
import com.geoknoesis.kastor.ontoquality.QualityReport
import com.geoknoesis.kastor.ontoquality.explanation.ExplainedQualityReport
import com.geoknoesis.kastor.ontoquality.explanation.FindingExplanation
import com.geoknoesis.kastor.ontoquality.explanation.FindingRef
import com.geoknoesis.kastor.rdf.shacl.ViolationSeverity
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal const val SARIF_SCHEMA_URI = "https://json.schemastore.org/sarif-2.1.0.json"
internal const val SARIF_VERSION = "2.1.0"
private const val SKOS_VALIDATION_NAMESPACE = "https://w3id.org/kastor/skos-validation#"

/**
 * Serialises [report] (and optional LLM [explained] data) as OASIS **SARIF 2.1.0** JSON,
 * escaping C1 controls and Unicode BiDi controls (including `U+061C`) via [escapeUnsafeJsonChars].
 */
internal fun findingsToSarif(
    report: QualityReport,
    explained: ExplainedQualityReport?,
): String {
    val explanationsByRef: Map<String, FindingExplanation> =
        explained?.explanations?.associateBy { it.findingRef.hexSha256 }.orEmpty()
    val rules = LinkedHashMap<String, QualityFinding>()
    for (finding in report.findings) {
        rules.putIfAbsent(sarifRuleId(finding), finding)
    }

    val root =
        buildJsonObject {
            put("\$schema", SARIF_SCHEMA_URI)
            put("version", SARIF_VERSION)
            putJsonArray("runs") {
                addJsonObject {
                    putJsonObject("tool") {
                        putJsonObject("driver") {
                            put("name", "onto-qa")
                            put("version", resolvedCliVersion())
                            put("informationUri", ONTO_QA_REPORT_NAMESPACE)
                            putJsonArray("rules") {
                                for ((ruleId, sample) in rules) {
                                    addJsonObject { writeSarifRule(ruleId, sample) }
                                }
                            }
                        }
                    }
                    putJsonArray("invocations") {
                        addJsonObject { writeSarifInvocation(report) }
                    }
                    putJsonArray("results") {
                        for (finding in report.findings) {
                            addJsonObject { writeSarifResult(finding, explanationsByRef) }
                        }
                    }
                    putJsonObject("properties") { writeSarifRunProperties(report, explained) }
                }
            }
        }
    return escapeUnsafeJsonChars(reportJson.encodeToString(JsonObject.serializer(), root))
}

private fun JsonObjectBuilder.writeSarifRule(ruleId: String, sample: QualityFinding) {
    val shapeUri = stableShapeUri(sample.violation.shapeUri)
    val pitfall = pitfallLabel(sample.pitfall)
    put("id", ruleId)
    putJsonObject("shortDescription") {
        val desc = if (pitfall != null) "${sample.category.name} ($pitfall)" else sample.category.name
        put("text", desc)
    }
    putJsonObject("defaultConfiguration") {
        put("level", sarifLevel(sample.violation.severity))
    }
    putJsonObject("properties") {
        put("category", sample.category.name)
        put("tier", sample.tier.name)
        if (pitfall != null) put("pitfall", pitfall)
        if (shapeUri != null) put("shapeUri", shapeUri)
    }
}

private fun JsonObjectBuilder.writeSarifInvocation(report: QualityReport) {
    put("executionSuccessful", true)
    if (report.truncated) {
        putJsonArray("toolExecutionNotifications") {
            addJsonObject {
                put("level", "warning")
                putJsonObject("message") {
                    put("text", "Report truncated: finding list was capped at ${report.findings.size} finding(s) and more exist.")
                }
            }
        }
    }
    putJsonObject("properties") {
        put("conforms", report.conforms)
        put("truncated", report.truncated)
    }
}

private fun JsonObjectBuilder.writeSarifResult(
    finding: QualityFinding,
    explanationsByRef: Map<String, FindingExplanation>,
) {
    val ref = FindingRef.from(finding).hexSha256
    val focus = focusNodeToString(finding.violation.focusNode, finding.blankNodeKeys)
    val shapeUri = stableShapeUri(finding.violation.shapeUri)
    val pitfall = pitfallLabel(finding.pitfall)
    val path = resultPathToString(finding)
    val value = finding.violation.value?.let { focusNodeToString(it, finding.blankNodeKeys) }

    put("ruleId", sarifRuleId(finding))
    put("level", sarifLevel(finding.violation.severity))
    putJsonObject("message") {
        put("text", finding.stableMessage)
    }
    putJsonArray("locations") {
        addJsonObject {
            putJsonArray("logicalLocations") {
                addJsonObject {
                    put("fullyQualifiedName", focus)
                    put("kind", "resource")
                }
            }
        }
    }
    putJsonObject("fingerprints") {
        put("findingRef/v2", ref)
    }
    putJsonObject("properties") {
        put("category", finding.category.name)
        put("tier", finding.tier.name)
        if (pitfall != null) put("pitfall", pitfall)
        if (shapeUri != null) put("shapeUri", shapeUri)
        if (path != null) put("resultPath", path)
        if (value != null) put("value", value)
        explanationsByRef[ref]?.let { explanation ->
            putJsonObject("llmExplanation") {
                put("summary", explanation.summary)
                put("whyItMatters", explanation.whyItMatters)
                putJsonArray("suggestedActions") { explanation.suggestedActions.forEach { add(it) } }
                explanation.confidenceNote?.let { put("confidenceNote", it) }
                put("modelId", explanation.modelId)
                put("providerKind", explanation.providerKind)
                put("promptRunId", explanation.promptRunId)
            }
        }
    }
}

private fun JsonObjectBuilder.writeSarifRunProperties(
    report: QualityReport,
    explained: ExplainedQualityReport?,
) {
    put("schemaVersion", JSON_REPORT_SCHEMA_VERSION)
    put("conforms", report.conforms)
    put("truncated", report.truncated)
    report.metricsContext?.summary?.let { put("metricsSummary", it) }
    explained?.tokenUsage?.let { usage ->
        putJsonObject("tokenUsage") {
            put("inputTokens", usage.inputTokens)
            put("outputTokens", usage.outputTokens)
            put("totalTokens", usage.totalTokens)
            put("requestCount", usage.requestCount)
        }
    }
    if (!explained?.failures.isNullOrEmpty()) {
        putJsonArray("llmExplanationFailures") {
            for (failure in explained.failures) {
                addJsonObject {
                    putJsonArray("findingRefs") { failure.findingRefs.forEach { add(it.hexSha256) } }
                    put("reason", failure.reason)
                }
            }
        }
    }
}

/** Stable SARIF `ruleId`: never leaks anonymous `_:...` blank-node identifiers. */
internal fun sarifRuleId(finding: QualityFinding): String {
    val shape = stableShapeUri(finding.violation.shapeUri)
    if (shape != null) {
        return when {
            shape.startsWith(ONTO_QA_REPORT_NAMESPACE) -> "oqsh:${shape.removePrefix(ONTO_QA_REPORT_NAMESPACE)}"
            shape.startsWith(SKOS_VALIDATION_NAMESPACE) -> "skvsh:${shape.removePrefix(SKOS_VALIDATION_NAMESPACE)}"
            else -> shape
        }
    }
    return pitfallLabel(finding.pitfall) ?: finding.category.name
}

internal fun sarifLevel(severity: ViolationSeverity): String =
    when (severity) {
        ViolationSeverity.VIOLATION,
        ViolationSeverity.ERROR,
        -> "error"
        ViolationSeverity.WARNING -> "warning"
        ViolationSeverity.INFO,
        ViolationSeverity.DEBUG,
        ViolationSeverity.TRACE,
        -> "note"
    }
