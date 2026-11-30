// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl.dsl

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.dsl.GraphDsl
import com.geoknoesis.kastor.rdf.sparql.lang.*
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.SHACL
import com.geoknoesis.kastor.rdf.vocab.XSD
import java.math.BigDecimal
import java.math.BigInteger
import java.util.UUID

/**
 * DSL for creating SHACL shapes graphs.
 * Provides a type-safe, natural language syntax for defining SHACL constraints.
 *
 * Blank nodes created by the DSL (nested shapes, property shapes, RDF lists, ...) carry
 * labels that are unique per `ShaclDsl` instance, so shapes graphs built independently can
 * be merged without accidentally fusing distinct blank nodes.
 */
@ShaclDslMarker
public class ShaclDsl {
    private val graphDsl = GraphDsl()
    private var bnodeCounter = 0

    /** Random per-instance scope appended to every blank node label (collision-free across graphs). */
    private val bnodeScope = UUID.randomUUID().toString().replace("-", "")

    private fun nextBnode(prefix: String = "b"): BlankNode {
        return bnode("${prefix}${++bnodeCounter}_$bnodeScope")
    }

    /**
     * Create a node shape with the given IRI or QName.
     */
    public fun nodeShape(shapeIri: String, configure: NodeShapeDsl.() -> Unit): Unit {
        val shape = resolveIri(shapeIri)
        graphDsl.triple(shape, RDF.type, SHACL.NodeShape)
        val dsl = NodeShapeDsl(shape, graphDsl, ::nextBnode)
        dsl.configure()
    }

    /**
     * Create a property shape (standalone, not part of a node shape).
     */
    public fun propertyShape(shapeIri: String, configure: PropertyShapeDsl.() -> Unit): Unit {
        val shape = resolveIri(shapeIri)
        graphDsl.triple(shape, RDF.type, SHACL.PropertyShape)
        val dsl = PropertyShapeDsl(shape, graphDsl, ::nextBnode)
        dsl.configure()
    }

    /**
     * Configure prefix mappings for QName resolution.
     */
    public fun prefixes(configure: MutableMap<String, String>.() -> Unit): Unit {
        graphDsl.prefixes(configure)
    }

    /**
     * Add a single prefix mapping.
     */
    public fun prefix(name: String, namespace: String): Unit {
        graphDsl.prefix(name, namespace)
    }

    private fun resolveIri(iriOrQName: String): Iri {
        return graphDsl.qname(iriOrQName)
    }

    /**
     * Build the final RdfGraph from the collected triples.
     */
    public fun build(): MutableRdfGraph {
        return graphDsl.build()
    }
}

// ---------------------------------------------------------------------------------------------
// Shared emission helpers
// ---------------------------------------------------------------------------------------------

/**
 * Emits a well-formed RDF list (`rdf:first` / `rdf:rest` chain terminated by `rdf:nil`)
 * and returns its head together with the triples that were added.
 */
internal fun GraphDsl.emitRdfList(
    values: List<RdfTerm>,
    nextBnode: (String) -> BlankNode,
): Pair<RdfTerm, List<RdfTriple>> {
    if (values.isEmpty()) return RDF.nil to emptyList()
    val added = mutableListOf<RdfTriple>()
    val head = nextBnode("list")
    var current = head
    values.forEachIndexed { index, element ->
        added += RdfTriple(current, RDF.first, element)
        if (index < values.size - 1) {
            val next = nextBnode("list")
            added += RdfTriple(current, RDF.rest, next)
            current = next
        } else {
            added += RdfTriple(current, RDF.rest, RDF.nil)
        }
    }
    addTriples(added)
    return head to added
}

/** Adds `subject predicate ( values... )` with a fresh RDF list. */
internal fun GraphDsl.emitListValue(
    subject: RdfResource,
    predicate: Iri,
    values: List<RdfTerm>,
    nextBnode: (String) -> BlankNode,
) {
    val (head, _) = emitRdfList(values, nextBnode)
    triple(subject, predicate, head)
}

/**
 * Single-valued parameter slots: assigning a value replaces the triples previously emitted
 * for the same parameter (including RDF list cells); assigning `null` removes them.
 */
internal class SingleValueSlots(
    private val subject: RdfResource,
    private val graphDsl: GraphDsl,
    private val nextBnode: (String) -> BlankNode,
) {
    private class Entry(val value: Any, val triples: List<RdfTriple>)

    private val entries = mutableMapOf<Iri, Entry>()

    fun get(predicate: Iri): Any? = entries[predicate]?.value

    fun set(predicate: Iri, value: Any?, obj: RdfTerm?) {
        clear(predicate)
        if (value == null || obj == null) return
        val t = RdfTriple(subject, predicate, obj)
        graphDsl.triple(t.subject, t.predicate, t.obj)
        entries[predicate] = Entry(value, listOf(t))
    }

    fun setList(predicate: Iri, value: Any?, items: List<RdfTerm>?) {
        clear(predicate)
        if (value == null || items == null) return
        val (head, listTriples) = graphDsl.emitRdfList(items, nextBnode)
        val t = RdfTriple(subject, predicate, head)
        graphDsl.triple(t.subject, t.predicate, t.obj)
        entries[predicate] = Entry(value, listTriples + t)
    }

    /**
     * Like [set] for a value serialized as a structure: [build] returns the object term and appends the triples
     * describing it (blank nodes, RDF lists), which are replaced together with the parameter triple.
     */
    fun setStructure(predicate: Iri, value: Any?, build: (MutableList<RdfTriple>) -> RdfTerm) {
        clear(predicate)
        if (value == null) return
        val structure = mutableListOf<RdfTriple>()
        val t = RdfTriple(subject, predicate, build(structure))
        graphDsl.addTriples(structure)
        graphDsl.triple(t.subject, t.predicate, t.obj)
        entries[predicate] = Entry(value, structure + t)
    }

    private fun clear(predicate: Iri) {
        entries.remove(predicate)?.triples?.forEach { graphDsl.removeTriple(it) }
    }
}

/**
 * Emits a SHACL-SPARQL constraint. Only SELECT queries are valid for `sh:SPARQLConstraint`
 * (`sh:select`); ASK queries belong to `sh:SPARQLAskValidator` in constraint components, and
 * CONSTRUCT / DESCRIBE are not used by SHACL-SPARQL constraints at all.
 */
internal fun GraphDsl.emitSparqlConstraint(
    subject: RdfResource,
    query: SparqlQueryAst,
    nextBnode: (String) -> BlankNode,
    configure: SparqlConstraintDsl.() -> Unit,
) {
    require(query is SelectQueryAst) {
        "SHACL-SPARQL constraints (sh:SPARQLConstraint) only support SELECT queries (sh:select); " +
            "got ${query::class.simpleName}. ASK queries are only valid as sh:SPARQLAskValidator " +
            "of a constraint component; rewrite the check as a SELECT that returns one row per violation."
    }
    val sparqlConstraint = nextBnode("sparql")
    triple(subject, SHACL.sparql, sparqlConstraint)
    triple(sparqlConstraint, RDF.type, SHACL.SPARQLConstraint)
    triple(sparqlConstraint, SHACL.select, string(SparqlRenderer.render(query)))
    SparqlConstraintDsl(sparqlConstraint, this, nextBnode).configure()
}

internal const val TARGET_WHERE_EXPRESSION_DEPRECATION =
    "SPARQL node expressions are not evaluated as sh:targetWhere values: SHACL validators (including the Kastor native " +
        "engine, which rejects them as an unsupported SHACL feature) cannot compute these targets. Use targetWhere " +
        "with a shape, or a SHACL-SPARQL constraint."

internal const val DIGITS_DEPRECATION =
    "sh:totalDigits / sh:fractionDigits are not SHACL constraints and are no longer emitted; use pattern or a SPARQL constraint"

internal const val SPARQL_ASK_DEPRECATION =
    "sh:ask is not allowed on SHACL-SPARQL constraints (only sh:select is); this function never " +
        "produced a valid shapes graph and now throws IllegalArgumentException. Express the check as a " +
        "SELECT query that returns one row per violation and use sparql(configureQuery = { ... })."

/** Converts a Kotlin number to the matching XSD literal for range bounds. */
internal fun Number.toBoundLiteral(): Literal = when (this) {
    is Int, is Long, is Short, is Byte -> Literal(this.toLong().toString(), XSD.integer)
    is BigInteger -> this.toLiteral()
    is BigDecimal -> this.toLiteral()
    is Double -> this.toLiteral()
    is Float -> this.toLiteral()
    else -> throw IllegalArgumentException(
        "Unsupported bound type ${this::class.qualifiedName}; use Int, Long, Short, Byte, BigInteger, " +
            "BigDecimal, Double, Float or pass a Literal"
    )
}

/**
 * Collects the operand shapes of a logical constraint (`sh:and`, `sh:or`, `sh:xone`).
 * The operands are emitted, in declaration order, as one RDF list.
 */
@ShaclDslMarker
public class ShapeListDsl internal constructor(
    private val graphDsl: GraphDsl,
    private val nextBnode: (String) -> BlankNode,
) {
    internal val operands = mutableListOf<RdfTerm>()

    /** Add an anonymous (blank node) node shape as the next operand. */
    public fun shape(configure: NodeShapeDsl.() -> Unit): Unit {
        val operand = nextBnode("shape")
        graphDsl.triple(operand, RDF.type, SHACL.NodeShape)
        NodeShapeDsl(operand, graphDsl, nextBnode).configure()
        operands += operand
    }

    /** Add a shape reference as the next operand. */
    public fun shape(shapeRef: Iri): Unit {
        operands += shapeRef
    }

    /** Add a shape reference (IRI or QName) as the next operand. */
    public fun shape(shapeRef: String): Unit {
        operands += graphDsl.qname(shapeRef)
    }
}

/**
 * SHACL node kind enumeration.
 */
public enum class NodeKind(public val iri: Iri) {
    IRI(SHACL.IRI),
    BlankNode(SHACL.BlankNode),
    Literal(SHACL.Literal),
    BlankNodeOrIRI(SHACL.BlankNodeOrIRI),
    BlankNodeOrLiteral(SHACL.BlankNodeOrLiteral),
    IRIOrLiteral(SHACL.IRIOrLiteral),
}

/**
 * SHACL severity enumeration.
 */
public enum class Severity(public val iri: Iri) {
    Violation(SHACL.Violation),
    Warning(SHACL.Warning),
    Info(SHACL.Info),
}

/**
 * DSL for configuring a SHACL SPARQL constraint (SHACL 1.2 SPARQL Extensions).
 */
@ShaclDslMarker
public class SparqlConstraintDsl(
    private val sparqlConstraint: RdfResource,
    private val graphDsl: GraphDsl,
    private val nextBnode: (String) -> BlankNode,
) {
    private val slots = SingleValueSlots(sparqlConstraint, graphDsl, nextBnode)

    /**
     * Add prefix declarations for the SPARQL query, emitted as
     * `sh:prefixes [ sh:declare [ sh:prefix "p" ; sh:namespace "ns"^^xsd:anyURI ] , ... ]`.
     */
    public fun prefixes(configure: MutableMap<String, String>.() -> Unit): Unit {
        val prefixMap = linkedMapOf<String, String>()
        prefixMap.configure()
        if (prefixMap.isEmpty()) return

        val declarations = nextBnode("prefixes")
        graphDsl.triple(sparqlConstraint, SHACL.prefixes, declarations)
        prefixMap.forEach { (prefix, namespace) ->
            val decl = nextBnode("declare")
            graphDsl.triple(declarations, SHACL.declare, decl)
            graphDsl.triple(decl, SHACL.prefixProperty, string(prefix))
            graphDsl.triple(decl, SHACL.namespaceProperty, Literal(namespace, XSD.anyURI))
        }
    }

    /**
     * Add a parameter declaration.
     */
    public fun parameter(parameter: Iri): Unit {
        graphDsl.triple(sparqlConstraint, SHACL.parameter, parameter)
    }

    /**
     * Add a parameter declaration using a string IRI or QName.
     */
    public fun parameter(parameter: String): Unit {
        val param = graphDsl.qname(parameter)
        graphDsl.triple(sparqlConstraint, SHACL.parameter, param)
    }

    /**
     * Set a label template for validation results.
     */
    public fun labelTemplate(template: String): Unit {
        graphDsl.triple(sparqlConstraint, SHACL.labelTemplate, string(template))
    }

    /**
     * Set a label template with language tag.
     */
    public fun labelTemplate(template: String, lang: String): Unit {
        graphDsl.triple(sparqlConstraint, SHACL.labelTemplate, lang(template, lang))
    }

    /**
     * Set a custom message for this constraint.
     */
    public fun message(message: String): Unit {
        graphDsl.triple(sparqlConstraint, SHACL.message, string(message))
    }

    /**
     * Set a custom message with language tag.
     */
    public fun message(message: String, lang: String): Unit {
        graphDsl.triple(sparqlConstraint, SHACL.message, lang(message, lang))
    }

    /**
     * Set the severity level for violations of this constraint. Single-valued: calling it again replaces the
     * previous value.
     */
    public fun severity(severity: Severity): Unit {
        slots.set(SHACL.severity, severity, severity.iri)
    }

    /**
     * Deactivate this constraint. Single-valued: calling it again replaces the previous value.
     */
    public fun deactivated(value: Boolean = true): Unit {
        slots.set(SHACL.deactivated, value, value.toLiteral())
    }
}

/**
 * Create a SHACL shapes graph using the DSL.
 */
public fun shacl(configure: ShaclDsl.() -> Unit): MutableRdfGraph {
    val dsl = ShaclDsl()
    dsl.configure()
    return dsl.build()
}
