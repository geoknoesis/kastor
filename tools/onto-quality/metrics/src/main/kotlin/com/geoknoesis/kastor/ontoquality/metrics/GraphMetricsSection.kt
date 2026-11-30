// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.metrics

public data class GraphMetricsSection(
    public val tripleCount: Long,
    public val distinctSubjectCount: Long,
    public val distinctPredicateCount: Long,
    public val distinctObjectCount: Long,
    public val blankNodeSubjectCount: Long,
    public val literalObjectCount: Long,
    public val iriObjectCount: Long,
    public val distinctClassesUsed: Long,
)
