// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.explanation

/**
 * Advisory natural-language explanation for one [com.geoknoesis.kastor.ontoquality.QualityFinding]; not entailment.
 */
public data class FindingExplanation(
    public val findingRef: FindingRef,
    public val summary: String,
    public val whyItMatters: String?,
    public val suggestedActions: List<String>,
    public val confidenceNote: String?,
    public val modelId: String,
    public val providerKind: String,
    public val promptRunId: String,
)
