// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.metrics.serialize

import com.geoknoesis.kastor.ontoquality.metrics.KastorMetricsVocab
import com.geoknoesis.kastor.ontoquality.metrics.MetricValue
import com.geoknoesis.kastor.ontoquality.metrics.VocabularyMetricsReport
import java.util.UUID

internal object TurtleSerializer {
    fun toTurtle(
        report: VocabularyMetricsReport,
        reportIri: String = "urn:kastor:metrics:report:${UUID.randomUUID()}",
    ): String {
        val node = reportIri.trim()
        require(node.isNotEmpty() && !node.any { it.code <= 0x20 || it in "<>\"{}|^`\\" }) {
            "Invalid metrics report IRI: '$reportIri'"
        }
        val props = LinkedHashMap<String, String>()
        val escapedVersion = report.moduleVersion
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
        props["kastor-m:moduleVersion"] = "\"$escapedVersion\""
        props["dct:created"] = "\"${report.computedAt}\"^^xsd:dateTime"

        val g = report.graph
        props["void:triples"] = "${g.tripleCount}"
        props["void:distinctSubjects"] = "${g.distinctSubjectCount}"
        props["void:properties"] = "${g.distinctPredicateCount}"
        props["void:distinctObjects"] = "${g.distinctObjectCount}"
        props["void:classes"] = "${g.distinctClassesUsed}"

        val metrics =
            (report.owl.oquare.toList() + report.owl.kastorAdapted.toList() +
                listOf(
                    report.skos.conceptCount,
                    report.skos.prefLabelCoverage,
                    report.skos.definitionCoverage,
                    report.skos.orphanConceptCount,
                    report.skos.siblingCohorts.cohortCount,
                    report.skos.siblingCohorts.maxCohortSize,
                ))
                .filter { it.computable }
                .sortedBy { it.metricIri }

        for (m in metrics) {
            props["<${m.metricIri}>"] = turtleLexical(m).trim()
        }

        val sortedKeys = props.keys.sorted()
        val tripleLines = ArrayList<String>()
        tripleLines.add("@prefix void: <http://rdfs.org/ns/void#> .")
        tripleLines.add("@prefix kastor-m: <https://w3id.org/kastor/metrics#> .")
        tripleLines.add("@prefix kastor-m-oquare: <https://w3id.org/kastor/metrics/oquare#> .")
        tripleLines.add("@prefix dct: <http://purl.org/dc/terms/> .")
        tripleLines.add("@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .")
        tripleLines.add("")
        tripleLines.add("<$node>")
        val inner = ArrayList<String>()
        inner.add("    a void:Dataset, kastor-m:MetricsReport")
        for (k in sortedKeys) {
            inner.add("    $k ${props[k]}")
        }

        val scored =
            (report.owl.oquare.toList().map { it to KastorMetricsVocab.oquareScoring } +
                report.owl.kastorAdapted.toList().map { it to KastorMetricsVocab.kastorAdaptedScoring })
                .filter { (m, _) -> m.computable && m.score != null }
                .sortedBy { (m, _) -> m.metricIri }
        if (scored.isNotEmpty()) {
            val blocks =
                scored.joinToString(" ,\n        ") { (m, scheme) ->
                    """
                    [
                        a kastor-m:Score ;
                        kastor-m:onMetric <${m.metricIri}> ;
                        kastor-m:scoreValue ${m.score} ;
                        kastor-m:scoringScheme <$scheme> ;
                    ]
                    """.trimIndent().replace("\n", "\n        ")
                }
            inner.add("    kastor-m:hasScore $blocks")
        }

        tripleLines.add(inner.joinToString(" ;\n"))
        tripleLines.add(" .")
        tripleLines.add("")
        return tripleLines.joinToString("\n")
    }

    /**
     * One datatype per metric, the `rdfs:range` its property declares in `kastor-metrics.ttl`: counts and depths are
     * `xsd:integer`, every ratio and mean is `xsd:decimal` (four decimals) even when its value is whole, so a
     * consumer never sees the same metric change datatype between two ontologies.
     */
    private fun turtleLexical(m: MetricValue): String {
        val v = m.rawValue
        return if (m.metricIri in KastorMetricsVocab.integerMetrics) {
            "${Math.round(v)}"
        } else {
            "\"${String.format(java.util.Locale.US, "%.4f", v)}\"^^xsd:decimal"
        }
    }
}
