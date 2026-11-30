// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import com.geoknoesis.kastor.rdf.Iri

/**
 * W3C [PROV-O](https://www.w3.org/TR/prov-o/) vocabulary (PROV namespace).
 *
 * Use with `rdf:type` for [Entity], [Activity], [Agent], and the `prov:` QName prefix in triple/graph DSL blocks.
 *
 * @see <a href="http://www.w3.org/ns/prov#">PROV namespace</a>
 */
public object PROV : Vocabulary {
    public override val namespace: String = "http://www.w3.org/ns/prov#"
    public override val prefix: String = "prov"

    // --- Core classes ---
    public val Entity: Iri by lazy { term("Entity") }
    public val Activity: Iri by lazy { term("Activity") }
    public val Agent: Iri by lazy { term("Agent") }
    public val Location: Iri by lazy { term("Location") }
    public val Role: Iri by lazy { term("Role") }
    public val Bundle: Iri by lazy { term("Bundle") }
    public val Collection: Iri by lazy { term("Collection") }
    public val Plan: Iri by lazy { term("Plan") }
    public val Organization: Iri by lazy { term("Organization") }
    public val Person: Iri by lazy { term("Person") }
    public val SoftwareAgent: Iri by lazy { term("SoftwareAgent") }

    // --- Starting / ending / times (datatype properties; also used by [ProvTripleBuilder]) ---
    public val startedAtTime: Iri by lazy { term("startedAtTime") }
    public val endedAtTime: Iri by lazy { term("endedAtTime") }
    public val generatedAtTime: Iri by lazy { term("generatedAtTime") }
    public val invalidatedAtTime: Iri by lazy { term("invalidatedAtTime") }

    /** Human-readable name in provenance records (`prov:label`). */
    public val label: Iri by lazy { term("label") }

    /** Literal value on qualified structures (`prov:value`). */
    public val value: Iri by lazy { term("value") }

    // --- Core starting-point relations ---
    public val wasGeneratedBy: Iri by lazy { term("wasGeneratedBy") }
    public val used: Iri by lazy { term("used") }
    public val generated: Iri by lazy { term("generated") }
    public val wasInvalidatedBy: Iri by lazy { term("wasInvalidatedBy") }
    public val invalidated: Iri by lazy { term("invalidated") }

    public val wasAssociatedWith: Iri by lazy { term("wasAssociatedWith") }
    public val wasAttributedTo: Iri by lazy { term("wasAttributedTo") }
    public val actedOnBehalfOf: Iri by lazy { term("actedOnBehalfOf") }

    public val wasDerivedFrom: Iri by lazy { term("wasDerivedFrom") }
    public val wasRevisionOf: Iri by lazy { term("wasRevisionOf") }
    public val wasQuotedFrom: Iri by lazy { term("wasQuotedFrom") }
    public val hadPrimarySource: Iri by lazy { term("hadPrimarySource") }

    public val specializationOf: Iri by lazy { term("specializationOf") }
    public val alternateOf: Iri by lazy { term("alternateOf") }
    public val hadMember: Iri by lazy { term("hadMember") }

    public val wasInformedBy: Iri by lazy { term("wasInformedBy") }
    public val wasStartedBy: Iri by lazy { term("wasStartedBy") }
    public val wasEndedBy: Iri by lazy { term("wasEndedBy") }

    public val atLocation: Iri by lazy { term("atLocation") }
    public val hadPlan: Iri by lazy { term("hadPlan") }

    public val influenced: Iri by lazy { term("influenced") }
    public val wasInfluencedBy: Iri by lazy { term("wasInfluencedBy") }
}
