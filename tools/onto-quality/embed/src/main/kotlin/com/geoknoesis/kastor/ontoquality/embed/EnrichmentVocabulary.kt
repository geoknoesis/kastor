// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

import com.geoknoesis.kastor.rdf.Iri

public object EnrichmentVocabulary {
    public const val NS: String = "https://w3id.org/kastor/onto-quality#"

    public val semanticallyCloseTo: Iri = Iri("${NS}semanticallyCloseTo")
    public val Enrichment: Iri = Iri("${NS}Enrichment")
    public val model: Iri = Iri("${NS}model")
    public val modelHash: Iri = Iri("${NS}modelHash")
    public val threshold: Iri = Iri("${NS}threshold")
    public val tokenizer: Iri = Iri("${NS}tokenizer")
    public val timestamp: Iri = Iri("${NS}timestamp")
    public val entitiesProcessed: Iri = Iri("${NS}entitiesProcessed")
    public val pairsAboveThreshold: Iri = Iri("${NS}pairsAboveThreshold")

    /** `exact`, or an `approximate-lsh(…)` label when similarity pairs may be incomplete. */
    public val similaritySearchMode: Iri = Iri("${NS}similaritySearchMode")
    public val labelDefinitionDriftScore: Iri = Iri("${NS}labelDefinitionDriftScore")
}
