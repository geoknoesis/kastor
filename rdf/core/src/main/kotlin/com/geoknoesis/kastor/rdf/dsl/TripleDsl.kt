// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.dsl

import com.geoknoesis.kastor.rdf.*

/**
 * Container for multiple individual values using curly braces syntax.
 */
public class MultipleIndividualValues(public val values: List<RdfTerm>)

/**
 * Container for RDF list values using parentheses syntax.
 */
public class RdfListValues(public val values: List<RdfTerm>)

/**
 * Container for RDF Bag values.
 */
public class RdfBagValues(public val values: List<RdfTerm>)

/**
 * Container for RDF Seq values.
 */
public class RdfSeqValues(public val values: List<RdfTerm>)

/**
 * Container for RDF Alt values.
 */
public class RdfAltValues(public val values: List<RdfTerm>)

/**
 * Container for RDF-star embedded triples.
 */
public class RdfStarTriple(
    public val subject: RdfResource,
    public val predicate: Iri,
    public val obj: RdfTerm
)

/**
 * Create multiple individual values using curly braces syntax: {value1, value2, value3}
 * Creates individual triples for each value.
 */
public fun values(vararg values: RdfTerm): MultipleIndividualValues = MultipleIndividualValues(values.toList())
public fun values(): MultipleIndividualValues = MultipleIndividualValues(emptyList())
public fun values(vararg values: String): MultipleIndividualValues = MultipleIndividualValues(values.map { string(it) })
public fun values(vararg values: Int): MultipleIndividualValues = MultipleIndividualValues(values.map { it.toLiteral() })
public fun values(vararg values: Long): MultipleIndividualValues = MultipleIndividualValues(values.map { it.toLiteral() })
public fun values(vararg values: Double): MultipleIndividualValues = MultipleIndividualValues(values.map { it.toLiteral() })
public fun values(vararg values: Float): MultipleIndividualValues = MultipleIndividualValues(values.map { it.toLiteral() })
public fun values(vararg values: Boolean): MultipleIndividualValues = MultipleIndividualValues(values.map { it.toLiteral() })

/**
 * Create RDF list values using parentheses syntax: (value1, value2, value3)
 * Creates proper RDF List structure.
 */
public fun list(vararg values: RdfTerm): RdfListValues = RdfListValues(values.toList())
public fun list(): RdfListValues = RdfListValues(emptyList())
public fun list(vararg values: String): RdfListValues = RdfListValues(values.map { string(it) })
public fun list(vararg values: Int): RdfListValues = RdfListValues(values.map { it.toLiteral() })
public fun list(vararg values: Long): RdfListValues = RdfListValues(values.map { it.toLiteral() })
public fun list(vararg values: Double): RdfListValues = RdfListValues(values.map { it.toLiteral() })
public fun list(vararg values: Float): RdfListValues = RdfListValues(values.map { it.toLiteral() })
public fun list(vararg values: Boolean): RdfListValues = RdfListValues(values.map { it.toLiteral() })

/**
 * Create RDF Bag values: bag(value1, value2, value3)
 * Creates rdf:Bag container with rdf:_1, rdf:_2, rdf:_3, etc.
 */
public fun bag(vararg values: RdfTerm): RdfBagValues = RdfBagValues(values.toList())
public fun bag(): RdfBagValues = RdfBagValues(emptyList())
public fun bag(vararg values: String): RdfBagValues = RdfBagValues(values.map { string(it) })
public fun bag(vararg values: Int): RdfBagValues = RdfBagValues(values.map { it.toLiteral() })
public fun bag(vararg values: Long): RdfBagValues = RdfBagValues(values.map { it.toLiteral() })
public fun bag(vararg values: Double): RdfBagValues = RdfBagValues(values.map { it.toLiteral() })
public fun bag(vararg values: Float): RdfBagValues = RdfBagValues(values.map { it.toLiteral() })
public fun bag(vararg values: Boolean): RdfBagValues = RdfBagValues(values.map { it.toLiteral() })

/**
 * Create RDF Seq values: seq(value1, value2, value3)
 * Creates rdf:Seq container with rdf:_1, rdf:_2, rdf:_3, etc.
 */
public fun seq(vararg values: RdfTerm): RdfSeqValues = RdfSeqValues(values.toList())
public fun seq(): RdfSeqValues = RdfSeqValues(emptyList())
public fun seq(vararg values: String): RdfSeqValues = RdfSeqValues(values.map { string(it) })
public fun seq(vararg values: Int): RdfSeqValues = RdfSeqValues(values.map { it.toLiteral() })
public fun seq(vararg values: Long): RdfSeqValues = RdfSeqValues(values.map { it.toLiteral() })
public fun seq(vararg values: Double): RdfSeqValues = RdfSeqValues(values.map { it.toLiteral() })
public fun seq(vararg values: Float): RdfSeqValues = RdfSeqValues(values.map { it.toLiteral() })
public fun seq(vararg values: Boolean): RdfSeqValues = RdfSeqValues(values.map { it.toLiteral() })

/**
 * Create RDF Alt values: alt(value1, value2, value3)
 * Creates rdf:Alt container with rdf:_1, rdf:_2, etc.
 */
public fun alt(vararg values: RdfTerm): RdfAltValues = RdfAltValues(values.toList())
public fun alt(): RdfAltValues = RdfAltValues(emptyList())
public fun alt(vararg values: String): RdfAltValues = RdfAltValues(values.map { string(it) })
public fun alt(vararg values: Int): RdfAltValues = RdfAltValues(values.map { it.toLiteral() })
public fun alt(vararg values: Long): RdfAltValues = RdfAltValues(values.map { it.toLiteral() })
public fun alt(vararg values: Double): RdfAltValues = RdfAltValues(values.map { it.toLiteral() })
public fun alt(vararg values: Float): RdfAltValues = RdfAltValues(values.map { it.toLiteral() })
public fun alt(vararg values: Boolean): RdfAltValues = RdfAltValues(values.map { it.toLiteral() })

/**
 * Create an embedded triple structure (RDF 1.2 triple term: `<<( s p o )>>`).
 *
 * In RDF 1.2 a triple term may only appear as the **object** of another triple
 * (it is not a resource and cannot be a subject). The DSL helpers that consume
 * this struct emit it accordingly.
 */
public fun embedded(subject: RdfResource, predicate: Iri, obj: RdfTerm): RdfStarTriple =
    RdfStarTriple(subject, predicate, obj)

/**
 * Elegant DSL for creating RDF triples.
 * Supports multiple syntax styles for maximum developer productivity.
 *
 * The syntax is defined by [TripleBuilderDsl]; triples collected here are added to a
 * repository or graph by `add { }` / `addToGraph(name) { }`.
 */
@RdfDslMarker
public class TripleDsl : TripleBuilderDsl<TripleDsl>()

/**
 * Helper class for minus operator syntax.
 */
public data class SubjectPredicateChain(public val subject: RdfResource, public val predicate: Iri)
