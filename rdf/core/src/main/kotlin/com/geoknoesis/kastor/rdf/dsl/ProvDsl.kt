// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.dsl

import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.lang
import com.geoknoesis.kastor.rdf.lit
import com.geoknoesis.kastor.rdf.string
import com.geoknoesis.kastor.rdf.vocab.PROV
import com.geoknoesis.kastor.rdf.vocab.XSD

/**
 * Human-readable [PROV-O](https://www.w3.org/TR/prov-o/) triple helpers inside [TripleDsl] or [GraphDsl] blocks.
 *
 * Example:
 * ```kotlin
 * repo.add {
 *   prov {
 *     dataset wasGeneratedBy extraction
 *     extraction used rawFile
 *     extraction wasAssociatedWith softwareAgent
 *     dataset wasAttributedTo person
 *     extraction.startedAtTime("2024-01-15T10:00:00")
 *   }
 * }
 * ```
 */
public fun TripleDsl.prov(block: ProvTripleBuilder.() -> Unit): Unit {
    ProvTripleBuilder(tripleSink).apply(block)
}

public fun GraphDsl.prov(block: ProvTripleBuilder.() -> Unit): Unit {
    ProvTripleBuilder(tripleSink).apply(block)
}

/**
 * Collects PROV assertions using [PROV] predicate IRIs.
 */
@RdfDslMarker
public class ProvTripleBuilder(private val out: MutableList<RdfTriple>) {

    // --- Generation / use / invalidation ---

    /** Entity [PROV.wasGeneratedBy] activity. */
    public infix fun RdfResource.wasGeneratedBy(activity: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.wasGeneratedBy, activity))
    }

    /** Activity [PROV.used] entity. */
    public infix fun RdfResource.used(entity: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.used, entity))
    }

    /** Activity [PROV.generated] entity. */
    public infix fun RdfResource.generated(entity: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.generated, entity))
    }

    /** Activity [PROV.invalidated] entity. */
    public infix fun RdfResource.invalidated(entity: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.invalidated, entity))
    }

    /** Entity [PROV.wasInvalidatedBy] activity. */
    public infix fun RdfResource.wasInvalidatedBy(activity: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.wasInvalidatedBy, activity))
    }

    // --- Agents / delegation / attribution ---

    /** Activity [PROV.wasAssociatedWith] agent (or activity). */
    public infix fun RdfResource.wasAssociatedWith(agent: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.wasAssociatedWith, agent))
    }

    /** Entity [PROV.wasAttributedTo] agent. */
    public infix fun RdfResource.wasAttributedTo(agent: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.wasAttributedTo, agent))
    }

    /** Delegate [PROV.actedOnBehalfOf] responsible agent. */
    public infix fun RdfResource.actedOnBehalfOf(responsible: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.actedOnBehalfOf, responsible))
    }

    // --- Derivation ---

    public infix fun RdfResource.wasDerivedFrom(prior: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.wasDerivedFrom, prior))
    }

    public infix fun RdfResource.wasRevisionOf(prior: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.wasRevisionOf, prior))
    }

    public infix fun RdfResource.wasQuotedFrom(prior: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.wasQuotedFrom, prior))
    }

    public infix fun RdfResource.hadPrimarySource(source: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.hadPrimarySource, source))
    }

    // --- Structure ---

    public infix fun RdfResource.specializationOf(general: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.specializationOf, general))
    }

    public infix fun RdfResource.alternateOf(other: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.alternateOf, other))
    }

    /** Collection [PROV.hadMember] entity. */
    public infix fun RdfResource.hadMember(member: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.hadMember, member))
    }

    // --- Activity ordering / control ---

    public infix fun RdfResource.wasInformedBy(prior: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.wasInformedBy, prior))
    }

    public infix fun RdfResource.wasStartedBy(trigger: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.wasStartedBy, trigger))
    }

    public infix fun RdfResource.wasEndedBy(trigger: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.wasEndedBy, trigger))
    }

    public infix fun RdfResource.atLocation(loc: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.atLocation, loc))
    }

    /** Activity [PROV.hadPlan] plan entity. */
    public infix fun RdfResource.hadPlan(plan: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.hadPlan, plan))
    }

    // --- Influence ---

    public infix fun RdfResource.influenced(influencee: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.influenced, influencee))
    }

    public infix fun RdfResource.wasInfluencedBy(influencer: RdfResource): Unit {
        out.add(RdfTriple(this, PROV.wasInfluencedBy, influencer))
    }

    // --- Time and labels (`xsd:dateTime` for times; use dot form for labels) ---

    public fun RdfResource.startedAtTime(isoDateTime: String): Unit {
        out.add(RdfTriple(this, PROV.startedAtTime, lit(isoDateTime, XSD.dateTime)))
    }

    public fun RdfResource.endedAtTime(isoDateTime: String): Unit {
        out.add(RdfTriple(this, PROV.endedAtTime, lit(isoDateTime, XSD.dateTime)))
    }

    public fun RdfResource.generatedAtTime(isoDateTime: String): Unit {
        out.add(RdfTriple(this, PROV.generatedAtTime, lit(isoDateTime, XSD.dateTime)))
    }

    public fun RdfResource.invalidatedAtTime(isoDateTime: String): Unit {
        out.add(RdfTriple(this, PROV.invalidatedAtTime, lit(isoDateTime, XSD.dateTime)))
    }

    /** [PROV.label] as plain or language-tagged literal. */
    public fun RdfResource.provLabel(text: String, language: String? = null): Unit {
        out.add(RdfTriple(this, PROV.label, literalFor(text, language)))
    }

    /** [PROV.value] for qualified PROV structures. */
    public fun RdfResource.provValue(term: RdfTerm): Unit {
        out.add(RdfTriple(this, PROV.value, term))
    }

    private fun literalFor(text: String, language: String?): RdfTerm =
        if (language != null) lang(text, language) else string(text)
}
