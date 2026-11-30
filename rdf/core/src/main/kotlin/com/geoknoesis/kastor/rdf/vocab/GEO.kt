// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import com.geoknoesis.kastor.rdf.Iri

/**
 * [GeoSPARQL](https://opengeospatial.github.io/ogc-geosparql/geosparql11/spec.html) core RDF vocabulary (`geo:`).
 *
 * @see <a href="http://www.opengis.net/ont/geosparql#">GeoSPARQL ontology namespace</a>
 */
public object GEO : Vocabulary {
    public override val namespace: String = "http://www.opengis.net/ont/geosparql#"
    public override val prefix: String = "geo"

    public val Feature: Iri by lazy { term("Feature") }
    public val Geometry: Iri by lazy { term("Geometry") }
    public val SpatialObject: Iri by lazy { term("SpatialObject") }

    public val hasGeometry: Iri by lazy { term("hasGeometry") }
    public val defaultGeometry: Iri by lazy { term("defaultGeometry") }
    public val asWkt: Iri by lazy { term("asWKT") }
    public val asGml: Iri by lazy { term("asGML") }
    public val wktLiteral: Iri by lazy { term("wktLiteral") }
    public val gmlLiteral: Iri by lazy { term("gmlLiteral") }

    public val sfEquals: Iri by lazy { term("sfEquals") }
    public val sfDisjoint: Iri by lazy { term("sfDisjoint") }
    public val sfIntersects: Iri by lazy { term("sfIntersects") }
    public val sfTouches: Iri by lazy { term("sfTouches") }
    public val sfCrosses: Iri by lazy { term("sfCrosses") }
    public val sfWithin: Iri by lazy { term("sfWithin") }
    public val sfContains: Iri by lazy { term("sfContains") }
    public val sfOverlaps: Iri by lazy { term("sfOverlaps") }
}
