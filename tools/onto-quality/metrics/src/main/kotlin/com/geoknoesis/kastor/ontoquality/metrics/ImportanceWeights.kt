// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.metrics

/**
 * Weights for the importance score formula used by [com.geoknoesis.kastor.ontoquality.metrics.integration.KastorMetricsProvider].
 * Higher fan-out, more incoming references, and shallower depth all increase importance.
 */
public data class ImportanceWeights(
    /** Weight on log(1 + transitive descendant count). */
    public val fanOutWeight: Double,
    /** Weight on log(1 + properties having this class as domain or range). */
    public val incomingPropertiesWeight: Double,
    /** Weight on 1 / depth below owl:Thing (roots = 1; cycle participants 0.5) — shallower is more central after normalization. */
    public val shallowDepthWeight: Double,
    /** Small bonus for having an `rdfs:label`. */
    public val labelPresenceWeight: Double,
) {
    public companion object {
        @JvmStatic
        public fun default(): ImportanceWeights =
            ImportanceWeights(
                fanOutWeight = 0.4,
                incomingPropertiesWeight = 0.3,
                shallowDepthWeight = 0.2,
                labelPresenceWeight = 0.1,
            )
    }
}
