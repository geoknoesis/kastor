// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.reasoning

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.provider.MemoryGraph
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class ReasoningModelValueContractTest {

    private fun <T : Any> assertValueContract(base: T, same: T, diffs: List<T>, name: String) {
        assertEquals(base, base)
        assertEquals(base, same)
        assertEquals(base.hashCode(), same.hashCode())
        assertNotEquals(base, null)
        assertNotEquals(base, "other")
        assertTrue(base.toString().contains(name), base.toString())
        for (diff in diffs) {
            assertNotEquals(base, diff)
        }
    }

    @Test
    fun `ReasonerCapabilities and CustomRule value contracts`() {
        val caps = ReasonerCapabilities(setOf(ReasonerType.RDFS))
        assertValueContract(
            caps,
            caps.copy(),
            listOf(
                caps.copy(supportedTypes = setOf(ReasonerType.OWL_EL)),
                caps.copy(supportsIncrementalReasoning = true),
                caps.copy(supportsCustomRules = true),
                caps.copy(supportsExplanation = true),
                caps.copy(supportsConsistencyChecking = false),
                caps.copy(supportsClassification = false),
                caps.copy(maxGraphSize = 100L),
                caps.copy(typicalPerformance = PerformanceProfile.FAST),
            ),
            "ReasonerCapabilities(",
        )

        val rule = CustomRule("r1", "?s ?p ?o", "?s a :Thing", "desc")
        assertValueContract(
            rule,
            rule.copy(),
            listOf(
                rule.copy(name = "r2"),
                rule.copy(pattern = "?a ?b ?c"),
                rule.copy(conclusion = "?a a :Other"),
                rule.copy(description = "other"),
            ),
            "CustomRule(",
        )
    }

    @Test
    fun `ReasoningResults model value contracts`() {
        val s = Iri("urn:s")
        val p = Iri("urn:p")
        val o = Iri("urn:o")
        val triple = RdfTriple(s, p, o)
        val graph = MemoryGraph(listOf(triple))

        val explanation = Explanation("rdfs9", listOf(triple), triple)
        assertValueContract(
            explanation,
            explanation.copy(),
            listOf(
                explanation.copy(rule = "rdfs11"),
                explanation.copy(premises = emptyList()),
                explanation.copy(conclusion = RdfTriple(o, p, s)),
            ),
            "Explanation(",
        )

        val inconsistency = Inconsistency(InconsistencyType.CLASS_CONFLICT, "conflict", listOf(s), Severity.ERROR)
        assertValueContract(
            inconsistency,
            inconsistency.copy(),
            listOf(
                inconsistency.copy(type = InconsistencyType.DOMAIN_RANGE_VIOLATION),
                inconsistency.copy(description = "other"),
                inconsistency.copy(affectedResources = emptyList()),
                inconsistency.copy(severity = Severity.CRITICAL),
            ),
            "Inconsistency(",
        )

        val consistency = ConsistencyResult(false, listOf(inconsistency), listOf("w"), listOf(explanation))
        assertValueContract(
            consistency,
            consistency.copy(),
            listOf(
                consistency.copy(isConsistent = true),
                consistency.copy(inconsistencies = emptyList()),
                consistency.copy(warnings = emptyList()),
                consistency.copy(explanations = emptyList()),
            ),
            "ConsistencyResult(",
        )

        val classification = ClassificationResult(mapOf(s to listOf(o)), mapOf(s to listOf(o)), mapOf(p to listOf(p)))
        assertValueContract(
            classification,
            classification.copy(),
            listOf(
                classification.copy(classHierarchy = emptyMap()),
                classification.copy(instanceClassifications = emptyMap()),
                classification.copy(propertyHierarchy = emptyMap()),
                classification.copy(equivalentClasses = mapOf(s to setOf(o))),
                classification.copy(disjointClasses = mapOf(s to setOf(o))),
            ),
            "ClassificationResult(",
        )

        val stats = ReasoningStatistics(1, 2, 3, 4, mapOf("r" to 1), 512L, Duration.ofMillis(5))
        assertValueContract(
            stats,
            stats.copy(),
            listOf(
                stats.copy(totalTriples = 9),
                stats.copy(inferredTriples = 9),
                stats.copy(classesProcessed = 9),
                stats.copy(propertiesProcessed = 9),
                stats.copy(rulesApplied = emptyMap()),
                stats.copy(memoryUsage = 1024L),
                stats.copy(cpuTime = Duration.ofMillis(9)),
            ),
            "ReasoningStatistics(",
        )

        val result = ReasoningResult(graph, listOf(triple), classification, consistency, Duration.ofMillis(10), stats)
        assertValueContract(
            result,
            result.copy(),
            listOf(
                result.copy(originalGraph = MemoryGraph(emptyList())),
                result.copy(inferredTriples = emptyList()),
                result.copy(classification = null),
                result.copy(consistencyCheck = consistency.copy(isConsistent = true)),
                result.copy(reasoningTime = Duration.ofMillis(20)),
                result.copy(statistics = stats.copy(totalTriples = 0)),
            ),
            "ReasoningResult(",
        )

        val violation = ValidationViolation("c1", s, "bad", Severity.ERROR)
        assertValueContract(
            violation,
            violation.copy(),
            listOf(
                violation.copy(constraint = "c2"),
                violation.copy(resource = o),
                violation.copy(message = "other"),
                violation.copy(severity = Severity.WARNING),
            ),
            "ValidationViolation(",
        )

        val vStats = ValidationStatistics(1, 1, 0, Duration.ofMillis(2))
        assertValueContract(
            vStats,
            vStats.copy(),
            listOf(
                vStats.copy(constraintsChecked = 2),
                vStats.copy(violationsFound = 2),
                vStats.copy(warningsFound = 1),
                vStats.copy(validationTime = Duration.ofMillis(5)),
            ),
            "ValidationStatistics(",
        )

        val report = ValidationReport(false, listOf(violation), listOf("w"), vStats)
        assertValueContract(
            report,
            report.copy(),
            listOf(
                report.copy(isValid = true),
                report.copy(violations = emptyList()),
                report.copy(warnings = emptyList()),
                report.copy(statistics = vStats.copy(constraintsChecked = 9)),
            ),
            "ValidationReport(",
        )
    }
}
