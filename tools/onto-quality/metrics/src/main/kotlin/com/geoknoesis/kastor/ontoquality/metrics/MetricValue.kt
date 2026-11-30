// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.metrics

public data class MetricValue(
    public val metricIri: String,
    public val oquareName: String?,
    public val rawValue: Double,
    public val score: Int?,
    public val computable: Boolean,
    public val notes: String?,
)
