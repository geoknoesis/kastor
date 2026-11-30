// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl.dsl

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.dsl.GraphDsl
import com.geoknoesis.kastor.rdf.sparql.lang.*
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.SHACL

/**
 * DSL for configuring a SHACL PropertyShape.
 *
 * **Single-valued parameters.** The `var` properties (`minCount`, `datatype`, `pattern`, `in`, ...)
 * are single-valued slots: reading returns the last assigned value, assigning again **replaces** the
 * previously emitted triple(s) and assigning `null` removes them. This also applies to `sh:class`
 * and `sh:hasValue` when set through their `var`s, even though SHACL allows several values for
 * those parameters — use the additive functions [class] / [hasValue] to emit multiple values.
 */
@ShaclDslMarker
public class PropertyShapeDsl(
    private val propertyShape: RdfResource,
    private val graphDsl: GraphDsl,
    private val nextBnode: (String) -> BlankNode,
) : ShaclPathScope {
    private val slots = SingleValueSlots(propertyShape, graphDsl, nextBnode)

    /**
     * The `sh:path` of this property shape when it is a predicate path (set automatically by `property(path) { }`);
     * `null` when no path is set or the path is a complex path (see [propertyPath]).
     */
    public var path: Iri?
        set(value) { propertyPath = value?.let { ShaclPropertyPath.Predicate(it) } }
        get() = (propertyPath as? ShaclPropertyPath.Predicate)?.iri

    /**
     * The `sh:path` of this property shape as a SHACL property path: a predicate, or an inverse, sequence,
     * alternative, zero-or-more, one-or-more or zero-or-one path, serialized as the standard SHACL path RDF.
     * Single-valued: assigning replaces the previous path, including its blank nodes and list cells.
     */
    public var propertyPath: ShaclPropertyPath?
        set(value) = slots.setStructure(SHACL.path, value) { triples -> shaclPathToRdf(value!!, nextBnode, triples) }
        get() = slots.get(SHACL.path) as ShaclPropertyPath?

    /**
     * Set path using a string IRI or QName (replaces any previous path).
     */
    public fun path(path: String): Unit {
        this.path = graphDsl.qname(path)
    }

    /**
     * Set a SHACL property path built with the [ShaclPathScope] functions (replaces any previous path):
     * `path(sequence(EX.parent, EX.name))`.
     */
    public fun path(path: ShaclPropertyPath): Unit {
        propertyPath = path
    }

    // Cardinality constraints
    public var minCount: Int?
        set(value) = slots.set(SHACL.minCount, value, value?.toLiteral())
        get() = slots.get(SHACL.minCount) as Int?

    public var maxCount: Int?
        set(value) = slots.set(SHACL.maxCount, value, value?.toLiteral())
        get() = slots.get(SHACL.maxCount) as Int?

    // Type constraints
    public var datatype: Iri?
        set(value) = slots.set(SHACL.datatype, value, value)
        get() = slots.get(SHACL.datatype) as Iri?

    /**
     * Set datatype using a string IRI or QName (replaces any previous datatype).
     */
    public fun datatype(datatype: String): Unit {
        this.datatype = graphDsl.qname(datatype)
    }

    /**
     * Single-valued `sh:class` slot (replace semantics). Use the [class] function to add several
     * `sh:class` values.
     */
    public var `class`: Iri?
        set(value) = slots.set(SHACL.`class`, value, value)
        get() = slots.get(SHACL.`class`) as Iri?

    /**
     * Add an `sh:class` value using a string IRI or QName (additive; SHACL allows several values).
     */
    public fun `class`(classIri: String): Unit {
        val cls = graphDsl.qname(classIri)
        graphDsl.triple(propertyShape, SHACL.`class`, cls)
    }

    public var nodeKind: NodeKind?
        set(value) = slots.set(SHACL.nodeKind, value, value?.iri)
        get() = slots.get(SHACL.nodeKind) as NodeKind?

    // String constraints
    public var minLength: Int?
        set(value) = slots.set(SHACL.minLength, value, value?.toLiteral())
        get() = slots.get(SHACL.minLength) as Int?

    public var maxLength: Int?
        set(value) = slots.set(SHACL.maxLength, value, value?.toLiteral())
        get() = slots.get(SHACL.maxLength) as Int?

    public var pattern: String?
        set(value) = slots.set(SHACL.pattern, value, value?.let { string(it) })
        get() = slots.get(SHACL.pattern) as String?

    public var flags: String?
        set(value) = slots.set(SHACL.flags, value, value?.let { string(it) })
        get() = slots.get(SHACL.flags) as String?

    /** `sh:languageIn`, emitted as an RDF list of language tags. */
    @Suppress("UNCHECKED_CAST")
    public var languageIn: List<String>?
        set(value) = slots.setList(SHACL.languageIn, value?.toList(), value?.map { string(it) })
        get() = slots.get(SHACL.languageIn) as List<String>?

    public var uniqueLang: Boolean?
        set(value) = slots.set(SHACL.uniqueLang, value, value?.toLiteral())
        get() = slots.get(SHACL.uniqueLang) as Boolean?

    /**
     * Shortcut for `sh:datatype rdf:dirLangString` (RDF 1.2). Use this on a
     * property whose values are directional language strings. Replaces any previous [datatype].
     */
    public fun directionalLangString(): Unit {
        datatype = RDF.dirLangString
    }

    /**
     * Declares that values are directional language strings. **The base direction itself is not
     * constrained**: SHACL (Core 1.0/1.2) has no constraint on the base direction, and a literal's
     * lexical form never contains it, so no portable constraint can be emitted. This only emits
     * `sh:datatype rdf:dirLangString` (earlier versions also emitted an `sh:pattern` that rejected
     * every value). To enforce a specific direction, add a SHACL-SPARQL constraint supported by
     * your validator.
     */
    @Deprecated(
        "SHACL cannot constrain the base direction; this only sets sh:datatype rdf:dirLangString. " +
            "Use directionalLangString().",
        ReplaceWith("directionalLangString()"),
    )
    @Suppress("UNUSED_PARAMETER")
    public fun languageDirection(direction: Direction): Unit {
        directionalLangString()
    }

    /**
     * Set singleLine constraint (SHACL 1.2).
     * Ensures that string values do not contain line breaks.
     */
    public var singleLine: Boolean?
        set(value) = slots.set(SHACL.singleLine, value, value?.toLiteral())
        get() = slots.get(SHACL.singleLine) as Boolean?

    // Range constraints

    /** `sh:minInclusive` numeric bound. */
    public var minInclusive: Number?
        set(value) = slots.set(SHACL.minInclusive, value, value?.toBoundLiteral())
        get() = slots.get(SHACL.minInclusive) as? Number

    /** `sh:maxInclusive` numeric bound. */
    public var maxInclusive: Number?
        set(value) = slots.set(SHACL.maxInclusive, value, value?.toBoundLiteral())
        get() = slots.get(SHACL.maxInclusive) as? Number

    /** `sh:minExclusive` numeric bound. */
    public var minExclusive: Number?
        set(value) = slots.set(SHACL.minExclusive, value, value?.toBoundLiteral())
        get() = slots.get(SHACL.minExclusive) as? Number

    /** `sh:maxExclusive` numeric bound. */
    public var maxExclusive: Number?
        set(value) = slots.set(SHACL.maxExclusive, value, value?.toBoundLiteral())
        get() = slots.get(SHACL.maxExclusive) as? Number

    /** Set `sh:minInclusive` to a literal bound (e.g. an `xsd:date`); replaces any previous bound. */
    public fun minInclusive(value: Literal): Unit = slots.set(SHACL.minInclusive, value, value)

    /** Set `sh:maxInclusive` to a literal bound; replaces any previous bound. */
    public fun maxInclusive(value: Literal): Unit = slots.set(SHACL.maxInclusive, value, value)

    /** Set `sh:minExclusive` to a literal bound; replaces any previous bound. */
    public fun minExclusive(value: Literal): Unit = slots.set(SHACL.minExclusive, value, value)

    /** Set `sh:maxExclusive` to a literal bound; replaces any previous bound. */
    public fun maxExclusive(value: Literal): Unit = slots.set(SHACL.maxExclusive, value, value)

    // Binary-compatibility bridges for the former Double-typed accessors.
    @Deprecated("Binary compatibility only", level = DeprecationLevel.HIDDEN)
    @JvmName("getMinInclusive")
    public fun getMinInclusiveDouble(): Double? = minInclusive?.toDouble()

    @Deprecated("Binary compatibility only", level = DeprecationLevel.HIDDEN)
    @JvmName("setMinInclusive")
    public fun setMinInclusiveDouble(value: Double?): Unit { minInclusive = value }

    @Deprecated("Binary compatibility only", level = DeprecationLevel.HIDDEN)
    @JvmName("getMaxInclusive")
    public fun getMaxInclusiveDouble(): Double? = maxInclusive?.toDouble()

    @Deprecated("Binary compatibility only", level = DeprecationLevel.HIDDEN)
    @JvmName("setMaxInclusive")
    public fun setMaxInclusiveDouble(value: Double?): Unit { maxInclusive = value }

    @Deprecated("Binary compatibility only", level = DeprecationLevel.HIDDEN)
    @JvmName("getMinExclusive")
    public fun getMinExclusiveDouble(): Double? = minExclusive?.toDouble()

    @Deprecated("Binary compatibility only", level = DeprecationLevel.HIDDEN)
    @JvmName("setMinExclusive")
    public fun setMinExclusiveDouble(value: Double?): Unit { minExclusive = value }

    @Deprecated("Binary compatibility only", level = DeprecationLevel.HIDDEN)
    @JvmName("getMaxExclusive")
    public fun getMaxExclusiveDouble(): Double? = maxExclusive?.toDouble()

    @Deprecated("Binary compatibility only", level = DeprecationLevel.HIDDEN)
    @JvmName("setMaxExclusive")
    public fun setMaxExclusiveDouble(value: Double?): Unit { maxExclusive = value }

    /**
     * `sh:totalDigits` is **not a SHACL constraint** (neither SHACL 1.0 nor 1.2 Core defines it; it is an XSD facet),
     * so emitting it would suggest a limit no validator enforces. Kept for binary compatibility only: the getter
     * returns null and the setter throws [UnsupportedOperationException] so previously compiled callers do not lose
     * the limit silently. Enforce digit limits with `pattern` or a SPARQL constraint.
     */
    @Deprecated(DIGITS_DEPRECATION, level = DeprecationLevel.ERROR)
    public var totalDigits: Int?
        set(@Suppress("UNUSED_PARAMETER") value) = throw UnsupportedOperationException(DIGITS_DEPRECATION)
        get() = null

    /**
     * `sh:fractionDigits` is **not a SHACL constraint** (see [totalDigits]). Kept for binary compatibility only: the
     * getter returns null and the setter throws [UnsupportedOperationException]. Enforce digit limits with `pattern`
     * or a SPARQL constraint.
     */
    @Deprecated(DIGITS_DEPRECATION, level = DeprecationLevel.ERROR)
    public var fractionDigits: Int?
        set(@Suppress("UNUSED_PARAMETER") value) = throw UnsupportedOperationException(DIGITS_DEPRECATION)
        get() = null

    // Value constraints

    /**
     * Single-valued `sh:hasValue` slot (replace semantics). The `hasValue(...)` functions are
     * additive and may be called several times (SHACL allows several `sh:hasValue` values).
     */
    public var hasValue: RdfTerm?
        set(value) = slots.set(SHACL.hasValue, value, value)
        get() = slots.get(SHACL.hasValue) as RdfTerm?

    /**
     * Add an `sh:hasValue` string value (additive).
     */
    public fun hasValue(value: String): Unit {
        graphDsl.triple(propertyShape, SHACL.hasValue, string(value))
    }

    /**
     * Add an `sh:hasValue` integer value (additive).
     */
    public fun hasValue(value: Int): Unit {
        graphDsl.triple(propertyShape, SHACL.hasValue, value.toLiteral())
    }

    /**
     * Add an `sh:hasValue` double value (additive).
     */
    public fun hasValue(value: Double): Unit {
        graphDsl.triple(propertyShape, SHACL.hasValue, value.toLiteral())
    }

    /**
     * Add an `sh:hasValue` IRI value (additive).
     */
    public fun hasValue(value: Iri): Unit {
        graphDsl.triple(propertyShape, SHACL.hasValue, value)
    }

    /** `sh:in`, emitted as a single RDF list. The `in(...)` functions share this slot. */
    @Suppress("UNCHECKED_CAST")
    public var `in`: List<RdfTerm>?
        set(value) = slots.setList(SHACL.`in`, value?.toList(), value)
        get() = slots.get(SHACL.`in`) as List<RdfTerm>?

    /**
     * Set in constraint using a list of strings (replaces any previous `sh:in`).
     */
    public fun `in`(vararg values: String): Unit {
        this.`in` = values.map { string(it) }
    }

    /**
     * Set in constraint using a list of integers (replaces any previous `sh:in`).
     */
    public fun `in`(vararg values: Int): Unit {
        this.`in` = values.map { it.toLiteral() }
    }

    /**
     * Set in constraint using a list of doubles (replaces any previous `sh:in`).
     */
    public fun `in`(vararg values: Double): Unit {
        this.`in` = values.map { it.toLiteral() }
    }

    /**
     * Set in constraint using a list of IRIs (replaces any previous `sh:in`).
     */
    public fun `in`(values: List<Iri>): Unit {
        this.`in` = values.toList()
    }

    // Value comparison constraints
    public fun equals(path: Iri): Unit {
        graphDsl.triple(propertyShape, SHACL.equals, path)
    }

    public fun equals(path: String): Unit {
        val pathIri = graphDsl.qname(path)
        graphDsl.triple(propertyShape, SHACL.equals, pathIri)
    }

    public fun disjoint(path: Iri): Unit {
        graphDsl.triple(propertyShape, SHACL.disjoint, path)
    }

    public fun disjoint(path: String): Unit {
        val pathIri = graphDsl.qname(path)
        graphDsl.triple(propertyShape, SHACL.disjoint, pathIri)
    }

    public fun lessThan(path: Iri): Unit {
        graphDsl.triple(propertyShape, SHACL.lessThan, path)
    }

    public fun lessThan(path: String): Unit {
        val pathIri = graphDsl.qname(path)
        graphDsl.triple(propertyShape, SHACL.lessThan, pathIri)
    }

    public fun lessThanOrEquals(path: Iri): Unit {
        graphDsl.triple(propertyShape, SHACL.lessThanOrEquals, path)
    }

    public fun lessThanOrEquals(path: String): Unit {
        val pathIri = graphDsl.qname(path)
        graphDsl.triple(propertyShape, SHACL.lessThanOrEquals, pathIri)
    }

    // Qualified value shape constraints
    public fun qualifiedValueShape(configure: NodeShapeDsl.() -> Unit): Unit {
        val qualifiedShape = nextBnode("qualified")
        graphDsl.triple(propertyShape, SHACL.qualifiedValueShape, qualifiedShape)
        graphDsl.triple(qualifiedShape, RDF.type, SHACL.NodeShape)

        val dsl = NodeShapeDsl(qualifiedShape, graphDsl, nextBnode)
        dsl.configure()
    }

    public fun qualifiedValueShape(shapeRef: Iri): Unit {
        graphDsl.triple(propertyShape, SHACL.qualifiedValueShape, shapeRef)
    }

    public fun qualifiedValueShape(shapeRef: String): Unit {
        val ref = graphDsl.qname(shapeRef)
        graphDsl.triple(propertyShape, SHACL.qualifiedValueShape, ref)
    }

    public var qualifiedMinCount: Int?
        set(value) = slots.set(SHACL.qualifiedMinCount, value, value?.toLiteral())
        get() = slots.get(SHACL.qualifiedMinCount) as Int?

    public var qualifiedMaxCount: Int?
        set(value) = slots.set(SHACL.qualifiedMaxCount, value, value?.toLiteral())
        get() = slots.get(SHACL.qualifiedMaxCount) as Int?

    public var qualifiedValueShapesDisjoint: Boolean?
        set(value) = slots.set(SHACL.qualifiedValueShapesDisjoint, value, value?.toLiteral())
        get() = slots.get(SHACL.qualifiedValueShapesDisjoint) as Boolean?

    // Node constraint
    public fun node(shapeRef: Iri): Unit {
        graphDsl.triple(propertyShape, SHACL.node, shapeRef)
    }

    public fun node(shapeRef: String): Unit {
        val ref = graphDsl.qname(shapeRef)
        graphDsl.triple(propertyShape, SHACL.node, ref)
    }

    public fun node(configure: NodeShapeDsl.() -> Unit): Unit {
        val nestedShape = nextBnode("node")
        graphDsl.triple(propertyShape, SHACL.node, nestedShape)
        graphDsl.triple(nestedShape, RDF.type, SHACL.NodeShape)

        val dsl = NodeShapeDsl(nestedShape, graphDsl, nextBnode)
        dsl.configure()
    }

    // Metadata
    public fun name(name: String): Unit {
        graphDsl.triple(propertyShape, SHACL.name, string(name))
    }

    public fun name(name: String, lang: String): Unit {
        graphDsl.triple(propertyShape, SHACL.name, lang(name, lang))
    }

    public fun description(description: String): Unit {
        graphDsl.triple(propertyShape, SHACL.description, string(description))
    }

    public fun description(description: String, lang: String): Unit {
        graphDsl.triple(propertyShape, SHACL.description, lang(description, lang))
    }

    public fun order(order: Int): Unit {
        graphDsl.triple(propertyShape, SHACL.order, order.toLiteral())
    }

    public fun group(group: RdfResource): Unit {
        graphDsl.triple(propertyShape, SHACL.group, group)
    }

    public fun group(group: String): Unit {
        val groupIri = graphDsl.qname(group)
        graphDsl.triple(propertyShape, SHACL.group, groupIri)
    }

    public fun message(message: String): Unit {
        graphDsl.triple(propertyShape, SHACL.message, string(message))
    }

    public fun message(message: String, lang: String): Unit {
        graphDsl.triple(propertyShape, SHACL.message, lang(message, lang))
    }

    /** Severity of this property shape's results. Single-valued: calling it again replaces the previous value. */
    public fun severity(severity: Severity): Unit {
        slots.set(SHACL.severity, severity, severity.iri)
    }

    /** Deactivate this property shape. Single-valued: calling it again replaces the previous value. */
    public fun deactivated(value: Boolean = true): Unit {
        slots.set(SHACL.deactivated, value, value.toLiteral())
    }

    /**
     * Set reifierShape constraint (SHACL 1.2).
     * Specifies a shape that must be satisfied by the reifier of an RDF-star triple.
     */
    public fun reifierShape(shapeRef: Iri): Unit {
        graphDsl.triple(propertyShape, SHACL.reifierShape, shapeRef)
    }

    /**
     * Set reifierShape constraint using a string IRI or QName (SHACL 1.2).
     */
    public fun reifierShape(shapeRef: String): Unit {
        val ref = graphDsl.qname(shapeRef)
        graphDsl.triple(propertyShape, SHACL.reifierShape, ref)
    }

    /**
     * Set reifierShape constraint with nested shape definition (SHACL 1.2).
     */
    public fun reifierShape(configure: NodeShapeDsl.() -> Unit): Unit {
        val reifierShapeNode = nextBnode("reifierShape")
        graphDsl.triple(propertyShape, SHACL.reifierShape, reifierShapeNode)
        graphDsl.triple(reifierShapeNode, RDF.type, SHACL.NodeShape)

        val dsl = NodeShapeDsl(reifierShapeNode, graphDsl, nextBnode)
        dsl.configure()
    }

    /**
     * Set reificationRequired constraint (SHACL 1.2).
     * If true, requires that RDF-star triples must have a reifier (annotated statement).
     */
    public var reificationRequired: Boolean?
        set(value) = slots.set(SHACL.reificationRequired, value, value?.toLiteral())
        get() = slots.get(SHACL.reificationRequired) as Boolean?

    /**
     * Add a SPARQL-based constraint (SHACL-SPARQL), stored as `sh:select`.
     *
     * @throws IllegalArgumentException if [query] is not a SELECT query.
     */
    public fun sparql(query: SparqlQueryAst, configure: SparqlConstraintDsl.() -> Unit = {}): Unit {
        graphDsl.emitSparqlConstraint(propertyShape, query, nextBnode, configure)
    }

    /**
     * Add a SPARQL-based constraint using a SELECT query builder (SHACL-SPARQL).
     */
    public fun sparql(configureQuery: SelectBuilder.() -> Unit, configureConstraint: SparqlConstraintDsl.() -> Unit = {}): Unit {
        val builder = SelectBuilder(emptyList())
        builder.apply(configureQuery)
        val query = builder.build()
        sparql(query, configureConstraint)
    }

    /**
     * Not supported: SHACL-SPARQL constraints cannot use ASK queries.
     *
     * @throws IllegalArgumentException always.
     */
    @Deprecated(SPARQL_ASK_DEPRECATION, level = DeprecationLevel.ERROR)
    public fun sparqlAsk(configureQuery: AskBuilder.() -> Unit, configureConstraint: SparqlConstraintDsl.() -> Unit = {}): Unit {
        throw IllegalArgumentException(SPARQL_ASK_DEPRECATION)
    }
}
