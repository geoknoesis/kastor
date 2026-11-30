// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.dsl

import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.lit
import com.geoknoesis.kastor.rdf.vocab.TIME
import com.geoknoesis.kastor.rdf.vocab.XSD

/**
 * [OWL-Time](https://www.w3.org/TR/owl-time/) temporal relation helpers.
 */
public fun TripleDsl.time(block: TimeTripleBuilder.() -> Unit): Unit {
    TimeTripleBuilder(tripleSink).apply(block)
}

public fun GraphDsl.time(block: TimeTripleBuilder.() -> Unit): Unit {
    TimeTripleBuilder(tripleSink).apply(block)
}

@RdfDslMarker
public class TimeTripleBuilder(private val out: MutableList<RdfTriple>) {

    public infix fun RdfResource.before(other: RdfResource): Unit {
        out.add(RdfTriple(this, TIME.before, other))
    }

    public infix fun RdfResource.after(other: RdfResource): Unit {
        out.add(RdfTriple(this, TIME.after, other))
    }

    public infix fun RdfResource.during(other: RdfResource): Unit {
        out.add(RdfTriple(this, TIME.during, other))
    }

    public infix fun RdfResource.inside(other: RdfResource): Unit {
        out.add(RdfTriple(this, TIME.inside, other))
    }

    public infix fun RdfResource.hasBeginning(instant: RdfResource): Unit {
        out.add(RdfTriple(this, TIME.hasBeginning, instant))
    }

    public infix fun RdfResource.hasEnd(instant: RdfResource): Unit {
        out.add(RdfTriple(this, TIME.hasEnd, instant))
    }

    public infix fun RdfResource.hasTime(temporal: RdfResource): Unit {
        out.add(RdfTriple(this, TIME.hasTime, temporal))
    }

    public fun RdfResource.inXSDDateTimeStamp(iso: String): Unit {
        out.add(RdfTriple(this, TIME.inXSDDateTimeStamp, lit(iso, XSD.dateTimeStamp)))
    }

    public fun RdfResource.inXSDDateTime(iso: String): Unit {
        out.add(RdfTriple(this, TIME.inXSDDateTime, lit(iso, XSD.dateTime)))
    }

    public fun RdfResource.numericDuration(value: Double): Unit {
        out.add(RdfTriple(this, TIME.numericDuration, lit(value.toString(), XSD.decimal)))
    }

    public infix fun RdfResource.unitType(unit: RdfResource): Unit {
        out.add(RdfTriple(this, TIME.unitType, unit))
    }
}
