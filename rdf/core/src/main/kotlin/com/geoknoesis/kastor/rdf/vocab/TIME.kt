// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import com.geoknoesis.kastor.rdf.Iri

/**
 * [OWL-Time](https://www.w3.org/TR/owl-time/) ontology (`time:`).
 *
 * @see <a href="http://www.w3.org/2006/time#">OWL-Time namespace</a>
 */
public object TIME : Vocabulary {
    public override val namespace: String = "http://www.w3.org/2006/time#"
    public override val prefix: String = "time"

    public val Instant: Iri by lazy { term("Instant") }
    public val Interval: Iri by lazy { term("Interval") }
    public val Duration: Iri by lazy { term("Duration") }
    public val TemporalEntity: Iri by lazy { term("TemporalEntity") }
    public val ProperInterval: Iri by lazy { term("ProperInterval") }
    public val DateTimeInterval: Iri by lazy { term("DateTimeInterval") }

    public val before: Iri by lazy { term("before") }
    public val after: Iri by lazy { term("after") }
    public val inside: Iri by lazy { term("inside") }
    public val during: Iri by lazy { term("during") }
    public val inXSDDateTimeStamp: Iri by lazy { term("inXSDDateTimeStamp") }
    public val inXSDDateTime: Iri by lazy { term("inXSDDateTime") }
    public val hasBeginning: Iri by lazy { term("hasBeginning") }
    public val hasEnd: Iri by lazy { term("hasEnd") }
    public val hasTime: Iri by lazy { term("hasTime") }
    public val hasDuration: Iri by lazy { term("hasDuration") }
    public val numericDuration: Iri by lazy { term("numericDuration") }
    public val unitType: Iri by lazy { term("unitType") }
}
