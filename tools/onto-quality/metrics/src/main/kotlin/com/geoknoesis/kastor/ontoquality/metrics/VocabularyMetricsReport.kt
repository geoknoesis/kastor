// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.metrics

import com.geoknoesis.kastor.ontoquality.metrics.serialize.JsonSerializer
import com.geoknoesis.kastor.ontoquality.metrics.serialize.MarkdownRenderer
import com.geoknoesis.kastor.ontoquality.metrics.serialize.TextRenderer
import com.geoknoesis.kastor.ontoquality.metrics.serialize.TurtleSerializer
import java.time.Instant

public data class VocabularyMetricsReport(
    public val graph: GraphMetricsSection,
    public val owl: OwlMetricsSection,
    public val skos: SkosMetricsSection,
    public val moduleVersion: String,
    public val oquareVersion: String,
    public val computedAt: Instant,
) {
    /** The text report; [sections] limits it to some sections (the header is always kept). */
    @JvmOverloads
    public fun describeText(sections: Set<MetricsSection> = MetricsSection.ALL): String = TextRenderer.render(this, sections)

    /** The Markdown report; [sections] limits it to some sections (the header is always kept). */
    @JvmOverloads
    public fun describeMarkdown(sections: Set<MetricsSection> = MetricsSection.ALL): String = MarkdownRenderer.render(this, sections)

    public fun toJson(): String = JsonSerializer.toJson(this)

    public fun toTurtle(): String = TurtleSerializer.toTurtle(this)

    /** Deterministic Turtle serialization using an explicit [reportIri] instead of a random UUID URN. */
    public fun toTurtle(reportIri: String): String = TurtleSerializer.toTurtle(this, reportIri)

    public companion object {
        public const val MODULE_VERSION: String = "0.3.0-SNAPSHOT"
        public const val OQUARE_VERSION: String = "Duque-Ramos 2014"

        /** Package manifest `Implementation-Version` when running from a packaged JAR, else [MODULE_VERSION]. */
        @JvmStatic
        public fun resolvedModuleVersion(): String =
            VocabularyMetricsReport::class.java.`package`?.implementationVersion?.takeIf { it.isNotBlank() }
                ?: MODULE_VERSION
    }
}

/** A section of the rendered report: graph counts, OWL (OQuaRE and Kastor-adapted) metrics, SKOS metrics. */
public enum class MetricsSection {
    GRAPH,
    OWL,
    SKOS,
    ;

    public companion object {
        /** Every section: the whole report. */
        public val ALL: Set<MetricsSection> = java.util.Collections.unmodifiableSet(java.util.EnumSet.allOf(MetricsSection::class.java))
    }
}
