// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality

import java.util.Objects

/**
 * Options for [QualityReport.describeMarkdown].
 *
 * Immutable evolution-safe configuration class (non-`data` class so new optional settings can be added
 * without breaking binary compatibility).
 *
 * @property maxTopFindings cap for the "Top findings by importance" section when [QualityReport.metricsContext] is set.
 * @property useAsciiSeverityMarkers use `[VIOLATION]`-style markers instead of emoji (better for plain terminals / CI logs).
 */
public class MarkdownReportOptions @JvmOverloads public constructor(
    public val maxTopFindings: Int = 10,
    public val useAsciiSeverityMarkers: Boolean = false,
) {
    public fun copy(
        maxTopFindings: Int = this.maxTopFindings,
        useAsciiSeverityMarkers: Boolean = this.useAsciiSeverityMarkers,
    ): MarkdownReportOptions =
        MarkdownReportOptions(
            maxTopFindings = maxTopFindings,
            useAsciiSeverityMarkers = useAsciiSeverityMarkers,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MarkdownReportOptions) return false
        return maxTopFindings == other.maxTopFindings &&
            useAsciiSeverityMarkers == other.useAsciiSeverityMarkers
    }

    override fun hashCode(): Int = Objects.hash(maxTopFindings, useAsciiSeverityMarkers)

    override fun toString(): String =
        "MarkdownReportOptions(maxTopFindings=$maxTopFindings, useAsciiSeverityMarkers=$useAsciiSeverityMarkers)"

    public class Builder {
        private var maxTopFindings: Int = 10
        private var useAsciiSeverityMarkers: Boolean = false

        public fun maxTopFindings(value: Int): Builder = apply { maxTopFindings = value }

        public fun useAsciiSeverityMarkers(value: Boolean): Builder = apply { useAsciiSeverityMarkers = value }

        public fun build(): MarkdownReportOptions =
            MarkdownReportOptions(
                maxTopFindings = maxTopFindings,
                useAsciiSeverityMarkers = useAsciiSeverityMarkers,
            )
    }

    public companion object {
        @JvmStatic
        public fun builder(): Builder = Builder()
    }
}
