// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.dsl

import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.vocab.BFO
import com.geoknoesis.kastor.rdf.vocab.RO

/**
 * Human-readable BFO / RO triple helpers inside [TripleDsl] or [GraphDsl] blocks.
 *
 * Example:
 * ```kotlin
 * repo.add {
 *   bfo {
 *     cell partOf tissue
 *     tissue partOf organ
 *     quality inheresIn cell
 *     process hasParticipant cell
 *   }
 * }
 * ```
 */
public fun TripleDsl.bfo(block: BfoTripleBuilder.() -> Unit): Unit {
    BfoTripleBuilder(tripleSink).apply(block)
}

public fun GraphDsl.bfo(block: BfoTripleBuilder.() -> Unit): Unit {
    BfoTripleBuilder(tripleSink).apply(block)
}

/**
 * Collects instance-level assertions using readable BFO/RO-oriented names.
 * Predicates match OBO: [BFO.partOf], [BFO.hasPart], [RO.locatedIn], etc.
 */
@RdfDslMarker
public class BfoTripleBuilder(private val out: MutableList<RdfTriple>) {

    /** `part` [BFO.partOf] `whole` (continuant or occurrent parthood). */
    public infix fun RdfResource.partOf(whole: RdfResource): Unit {
        out.add(RdfTriple(this, BFO.partOf, whole))
    }

    /** `whole` [BFO.hasPart] `part`. */
    public infix fun RdfResource.hasPart(part: RdfResource): Unit {
        out.add(RdfTriple(this, BFO.hasPart, part))
    }

    /** `inner` [RO.locatedIn] `outer` (independent continuant location). */
    public infix fun RdfResource.locatedIn(outer: RdfResource): Unit {
        out.add(RdfTriple(this, RO.locatedIn, outer))
    }

    /** `continuant` [RO.participatesIn] `process`. */
    public infix fun RdfResource.participatesIn(process: RdfResource): Unit {
        out.add(RdfTriple(this, RO.participatesIn, process))
    }

    /** `process` [RO.hasParticipant] `continuant`. */
    public infix fun RdfResource.hasParticipant(continuant: RdfResource): Unit {
        out.add(RdfTriple(this, RO.hasParticipant, continuant))
    }

    /** Dependent [RO.inheresIn] bearer (RO "characteristic of"). */
    public infix fun RdfResource.inheresIn(bearer: RdfResource): Unit {
        out.add(RdfTriple(this, RO.inheresIn, bearer))
    }

    /** Bearer [RO.bearerOf] dependent (inverse of [inheresIn]). */
    public infix fun RdfResource.bearerOf(dependent: RdfResource): Unit {
        out.add(RdfTriple(this, RO.bearerOf, dependent))
    }
}
