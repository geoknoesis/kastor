// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.explanation

import com.geoknoesis.kastor.rdf.shacl.ViolationSeverity
import java.util.Objects

/**
 * Options controlling which findings are explained by a [QualityExplanationEnricher] and how they are batched.
 *
 * Immutable evolution-safe configuration class (non-`data` class so new optional settings can be added
 * without breaking binary compatibility).
 */
public class ExplanationOptions @JvmOverloads public constructor(
    public val maxFindings: Int = 50,
    public val minSeverity: ViolationSeverity = ViolationSeverity.WARNING,
    /** Max findings per LLM request (smaller batches = safer token limits). */
    public val batchSize: Int = 12,
) {
    init {
        require(maxFindings > 0) { "maxFindings must be positive" }
        require(batchSize > 0) { "batchSize must be positive" }
    }

    public fun copy(
        maxFindings: Int = this.maxFindings,
        minSeverity: ViolationSeverity = this.minSeverity,
        batchSize: Int = this.batchSize,
    ): ExplanationOptions =
        ExplanationOptions(
            maxFindings = maxFindings,
            minSeverity = minSeverity,
            batchSize = batchSize,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ExplanationOptions) return false
        return maxFindings == other.maxFindings &&
            minSeverity == other.minSeverity &&
            batchSize == other.batchSize
    }

    override fun hashCode(): Int = Objects.hash(maxFindings, minSeverity, batchSize)

    override fun toString(): String =
        "ExplanationOptions(maxFindings=$maxFindings, minSeverity=$minSeverity, batchSize=$batchSize)"

    public class Builder {
        private var maxFindings: Int = 50
        private var minSeverity: ViolationSeverity = ViolationSeverity.WARNING
        private var batchSize: Int = 12

        public fun maxFindings(value: Int): Builder = apply { maxFindings = value }

        public fun minSeverity(value: ViolationSeverity): Builder = apply { minSeverity = value }

        public fun batchSize(value: Int): Builder = apply { batchSize = value }

        public fun build(): ExplanationOptions =
            ExplanationOptions(
                maxFindings = maxFindings,
                minSeverity = minSeverity,
                batchSize = batchSize,
            )
    }

    public companion object {
        @JvmStatic
        public fun builder(): Builder = Builder()
    }
}

private fun ViolationSeverity.rank(): Int =
    when (this) {
        ViolationSeverity.TRACE,
        ViolationSeverity.DEBUG,
        ViolationSeverity.INFO,
        -> 0
        ViolationSeverity.WARNING -> 1
        ViolationSeverity.VIOLATION,
        ViolationSeverity.ERROR,
        -> 2
    }

public fun ViolationSeverity.isAtLeast(min: ViolationSeverity): Boolean =
    this.rank() >= min.rank()
