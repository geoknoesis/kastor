// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.dsl

import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.lit
import com.geoknoesis.kastor.rdf.vocab.GEO

/**
 * [GeoSPARQL](https://opengeospatial.github.io/ogc-geosparql/geosparql11/spec.html) geometry linkage helpers.
 */
public fun TripleDsl.geo(block: GeoTripleBuilder.() -> Unit): Unit {
    GeoTripleBuilder(tripleSink).apply(block)
}

public fun GraphDsl.geo(block: GeoTripleBuilder.() -> Unit): Unit {
    GeoTripleBuilder(tripleSink).apply(block)
}

@RdfDslMarker
public class GeoTripleBuilder(private val out: MutableList<RdfTriple>) {

    public infix fun RdfResource.hasGeometry(g: RdfResource): Unit {
        out.add(RdfTriple(this, GEO.hasGeometry, g))
    }

    public infix fun RdfResource.defaultGeometry(g: RdfResource): Unit {
        out.add(RdfTriple(this, GEO.defaultGeometry, g))
    }

    /** [GEO.asWkt] literal with datatype [GEO.wktLiteral]. */
    public fun RdfResource.asWkt(wkt: String): Unit {
        out.add(RdfTriple(this, GEO.asWkt, lit(wkt, GEO.wktLiteral)))
    }

    public fun RdfResource.asGml(gml: String): Unit {
        out.add(RdfTriple(this, GEO.asGml, lit(gml, GEO.gmlLiteral)))
    }

    public infix fun RdfResource.sfEquals(other: RdfResource): Unit {
        out.add(RdfTriple(this, GEO.sfEquals, other))
    }

    public infix fun RdfResource.sfWithin(other: RdfResource): Unit {
        out.add(RdfTriple(this, GEO.sfWithin, other))
    }

    public infix fun RdfResource.sfContains(other: RdfResource): Unit {
        out.add(RdfTriple(this, GEO.sfContains, other))
    }

    public infix fun RdfResource.sfIntersects(other: RdfResource): Unit {
        out.add(RdfTriple(this, GEO.sfIntersects, other))
    }
}
