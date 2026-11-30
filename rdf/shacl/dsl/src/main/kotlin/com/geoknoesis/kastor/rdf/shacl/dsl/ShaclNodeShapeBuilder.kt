// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl.dsl

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.dsl.GraphDsl
import com.geoknoesis.kastor.rdf.sparql.lang.*
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.SHACL

/**
 * DSL for configuring a SHACL NodeShape.
 */
@ShaclDslMarker
public class NodeShapeDsl(
    private val shape: RdfResource,
    private val graphDsl: GraphDsl,
    private val nextBnode: (String) -> BlankNode,
) : ShaclPathScope {
    private val slots = SingleValueSlots(shape, graphDsl, nextBnode)

    /**
     * Set the target class for this shape.
     */
    public fun targetClass(targetClass: Iri): Unit {
        graphDsl.triple(shape, SHACL.targetClass, targetClass)
    }

    /**
     * Set the target class for this shape using a string IRI or QName.
     */
    public fun targetClass(targetClass: String): Unit {
        val target = graphDsl.qname(targetClass)
        graphDsl.triple(shape, SHACL.targetClass, target)
    }

    /**
     * Add a target node.
     */
    public fun targetNode(node: Iri): Unit {
        graphDsl.triple(shape, SHACL.targetNode, node)
    }

    /**
     * Add a target node using a string IRI or QName.
     */
    public fun targetNode(node: String): Unit {
        val target = graphDsl.qname(node)
        graphDsl.triple(shape, SHACL.targetNode, target)
    }

    /**
     * Add target objects of a property.
     */
    public fun targetObjectsOf(property: Iri): Unit {
        graphDsl.triple(shape, SHACL.targetObjectsOf, property)
    }

    /**
     * Add target objects of a property using a string IRI or QName.
     */
    public fun targetObjectsOf(property: String): Unit {
        val prop = graphDsl.qname(property)
        graphDsl.triple(shape, SHACL.targetObjectsOf, prop)
    }

    /**
     * Add target subjects of a property.
     */
    public fun targetSubjectsOf(property: Iri): Unit {
        graphDsl.triple(shape, SHACL.targetSubjectsOf, property)
    }

    /**
     * Add target subjects of a property using a string IRI or QName.
     */
    public fun targetSubjectsOf(property: String): Unit {
        val prop = graphDsl.qname(property)
        graphDsl.triple(shape, SHACL.targetSubjectsOf, prop)
    }

    /**
     * Add a targetWhere constraint (SHACL 1.2).
     * This uses a node expression to dynamically compute target nodes.
     * The node expression is represented as a shape that contains the expression logic.
     */
    public fun targetWhere(configure: NodeShapeDsl.() -> Unit): Unit {
        val nodeExpr = nextBnode("targetWhere")
        graphDsl.triple(shape, SHACL.targetWhere, nodeExpr)
        graphDsl.triple(nodeExpr, RDF.type, SHACL.NodeShape)

        val dsl = NodeShapeDsl(nodeExpr, graphDsl, nextBnode)
        dsl.configure()
    }

    /**
     * Add a targetWhere constraint using a shape reference (SHACL 1.2).
     */
    public fun targetWhere(shapeRef: Iri): Unit {
        graphDsl.triple(shape, SHACL.targetWhere, shapeRef)
    }

    /**
     * Add a targetWhere constraint using a string IRI or QName (SHACL 1.2).
     */
    public fun targetWhere(shapeRef: String): Unit {
        val ref = graphDsl.qname(shapeRef)
        graphDsl.triple(shape, SHACL.targetWhere, ref)
    }

    /**
     * Add a targetWhere constraint using a SPARQL SelectExpression (SHACL 1.2 SPARQL Extensions).
     *
     * Deprecated: SHACL validators do not evaluate SPARQL node expressions as `sh:targetWhere` values; the native
     * engine rejects such shapes graphs ("Unsupported SHACL feature"). Use [targetWhere] with a shape, or a
     * SHACL-SPARQL constraint.
     */
    @Deprecated(TARGET_WHERE_EXPRESSION_DEPRECATION, level = DeprecationLevel.ERROR)
    public fun targetWhereSelect(configureQuery: SelectBuilder.() -> Unit): Unit {
        val selectExpr = nextBnode("selectExpr")
        graphDsl.triple(shape, SHACL.targetWhere, selectExpr)
        graphDsl.triple(selectExpr, RDF.type, SHACL.SelectExpression)

        val builder = SelectBuilder(emptyList())
        builder.apply(configureQuery)
        val query = builder.build()
        val queryString = SparqlRenderer.render(query)
        graphDsl.triple(selectExpr, SHACL.selectExpression, string(queryString))
    }

    /**
     * Add a targetWhere constraint using a SPARQL expression (SHACL 1.2 SPARQL Extensions).
     *
     * Deprecated for the same reason as [targetWhereSelect].
     */
    @Deprecated(TARGET_WHERE_EXPRESSION_DEPRECATION, level = DeprecationLevel.ERROR)
    public fun targetWhereExpr(expression: String): Unit {
        val exprNode = nextBnode("exprExpr")
        graphDsl.triple(shape, SHACL.targetWhere, exprNode)
        graphDsl.triple(exprNode, RDF.type, SHACL.SPARQLExprExpression)
        graphDsl.triple(exprNode, SHACL.exprExpression, string(expression))
    }

    /**
     * Add an `sh:shape` **constraint** (SHACL 1.2): every focus/value node of this shape must
     * conform to [shapeRef], like `sh:node`.
     *
     * This is *not* a target declaration. In SHACL 1.2 a node is explicitly targeted by a shape
     * when the **data graph** contains `ex:node sh:shape ex:Shape`; to select focus nodes from the
     * shapes graph use [targetNode], [targetClass], [targetSubjectsOf], [targetObjectsOf] or
     * [targetWhere].
     */
    public fun shape(shapeRef: Iri): Unit {
        graphDsl.triple(shape, SHACL.shape, shapeRef)
    }

    /**
     * Add an `sh:shape` constraint using a string IRI or QName (SHACL 1.2). See [shape].
     */
    public fun shape(shapeRef: String): Unit {
        val ref = graphDsl.qname(shapeRef)
        graphDsl.triple(shape, SHACL.shape, ref)
    }

    /**
     * Set whether this shape is closed (only allows declared properties). Single-valued: calling it again replaces
     * the previous value.
     */
    public fun closed(value: Boolean): Unit {
        slots.set(SHACL.closed, value, value.toLiteral())
    }

    /**
     * Set ignored properties for closed shapes, emitted as a single RDF list
     * (`sh:ignoredProperties ( p1 p2 ... )`). SHACL allows at most one value, so calling this
     * again replaces the previously set list.
     */
    public fun ignoredProperties(properties: List<Iri>): Unit {
        slots.setList(SHACL.ignoredProperties, properties.toList(), properties)
    }

    /**
     * Set ignored properties for closed shapes (vararg IRI/QName version). See [ignoredProperties].
     */
    public fun ignoredProperties(vararg properties: String): Unit {
        ignoredProperties(properties.map { graphDsl.qname(it) })
    }

    /**
     * Deactivate this shape. Single-valued: calling it again replaces the previous value.
     */
    public fun deactivated(value: Boolean = true): Unit {
        slots.set(SHACL.deactivated, value, value.toLiteral())
    }

    /**
     * Add a property constraint to this node shape.
     */
    public fun property(path: Iri, configure: PropertyShapeDsl.() -> Unit): Unit {
        val propertyShape = nextBnode("property")
        graphDsl.triple(shape, SHACL.property, propertyShape)
        graphDsl.triple(propertyShape, RDF.type, SHACL.PropertyShape)

        val dsl = PropertyShapeDsl(propertyShape, graphDsl, nextBnode)
        dsl.path = path
        dsl.configure()
    }

    /**
     * Add a property constraint to this node shape using a string IRI or QName.
     */
    public fun property(path: String, configure: PropertyShapeDsl.() -> Unit): Unit {
        val pathIri = graphDsl.qname(path)
        property(pathIri, configure)
    }

    /**
     * Add a property constraint whose `sh:path` is a SHACL property path (inverse, sequence, alternative,
     * zero-or-more, one-or-more or zero-or-one path; see [ShaclPathScope] for the builders):
     *
     * ```kotlin
     * property(sequence(EX.parent, EX.name)) { minCount = 1 }
     * property(inverse(EX.child)) { maxCount = 2 }
     * ```
     */
    public fun property(path: ShaclPropertyPath, configure: PropertyShapeDsl.() -> Unit): Unit {
        val propertyShape = nextBnode("property")
        graphDsl.triple(shape, SHACL.property, propertyShape)
        graphDsl.triple(propertyShape, RDF.type, SHACL.PropertyShape)

        val dsl = PropertyShapeDsl(propertyShape, graphDsl, nextBnode)
        dsl.propertyPath = path
        dsl.configure()
    }

    /**
     * Add a node constraint (reference to another shape).
     */
    public fun node(shapeRef: Iri): Unit {
        graphDsl.triple(shape, SHACL.node, shapeRef)
    }

    /**
     * Add a node constraint using a string IRI or QName.
     */
    public fun node(shapeRef: String): Unit {
        val ref = graphDsl.qname(shapeRef)
        graphDsl.triple(shape, SHACL.node, ref)
    }

    /**
     * Add a nested node shape constraint.
     */
    public fun node(configure: NodeShapeDsl.() -> Unit): Unit {
        val nestedShape = nextBnode("node")
        graphDsl.triple(shape, SHACL.node, nestedShape)
        graphDsl.triple(nestedShape, RDF.type, SHACL.NodeShape)

        val dsl = NodeShapeDsl(nestedShape, graphDsl, nextBnode)
        dsl.configure()
    }

    private fun logical(predicate: Iri, operands: List<RdfTerm>) {
        graphDsl.emitListValue(shape, predicate, operands, nextBnode)
    }

    private fun logicalBlock(predicate: Iri, configure: ShapeListDsl.() -> Unit) {
        val list = ShapeListDsl(graphDsl, nextBnode)
        list.configure()
        logical(predicate, list.operands)
    }

    /**
     * Add a logical AND constraint with a **single** operand shape configured by the block:
     * emits `sh:and ( _:operand )`. Everything declared in the block belongs to that one operand
     * (so two `property` blocks inside mean "both hold"). To combine several operand shapes use
     * [andShapes].
     */
    public fun and(configure: NodeShapeDsl.() -> Unit): Unit = logicalBlock(SHACL.and) { shape(configure) }

    /**
     * Add a logical AND constraint over the given shapes: `sh:and ( s1 s2 ... )`.
     */
    public fun and(shapes: List<Iri>): Unit = logical(SHACL.and, shapes)

    /**
     * Add a logical AND constraint over shapes given as string IRIs or QNames.
     */
    public fun and(vararg shapes: String): Unit = logical(SHACL.and, shapes.map { graphDsl.qname(it) })

    /**
     * Add a logical AND constraint whose operands are collected by the block (see [ShapeListDsl]).
     */
    public fun andShapes(configure: ShapeListDsl.() -> Unit): Unit = logicalBlock(SHACL.and, configure)

    /**
     * Add a logical OR constraint with a **single** operand shape configured by the block:
     * emits `sh:or ( _:operand )`. Note that a single-operand OR is equivalent to that operand;
     * everything declared in the block must hold together. To express alternatives use [orShapes]:
     * `orShapes { shape { ... }; shape { ... } }`.
     */
    public fun or(configure: NodeShapeDsl.() -> Unit): Unit = logicalBlock(SHACL.or) { shape(configure) }

    /**
     * Add a logical OR constraint over the given shapes: `sh:or ( s1 s2 ... )`.
     */
    public fun or(shapes: List<Iri>): Unit = logical(SHACL.or, shapes)

    /**
     * Add a logical OR constraint over shapes given as string IRIs or QNames.
     */
    public fun or(vararg shapes: String): Unit = logical(SHACL.or, shapes.map { graphDsl.qname(it) })

    /**
     * Add a logical OR constraint whose operands are collected by the block (see [ShapeListDsl]).
     */
    public fun orShapes(configure: ShapeListDsl.() -> Unit): Unit = logicalBlock(SHACL.or, configure)

    /**
     * Add a logical XONE constraint with a **single** operand shape configured by the block:
     * emits `sh:xone ( _:operand )`. To express "exactly one of several shapes" use [xoneShapes].
     */
    public fun xone(configure: NodeShapeDsl.() -> Unit): Unit = logicalBlock(SHACL.xone) { shape(configure) }

    /**
     * Add a logical XONE constraint over the given shapes: `sh:xone ( s1 s2 ... )`.
     */
    public fun xone(shapes: List<Iri>): Unit = logical(SHACL.xone, shapes)

    /**
     * Add a logical XONE constraint over shapes given as string IRIs or QNames.
     */
    public fun xone(vararg shapes: String): Unit = logical(SHACL.xone, shapes.map { graphDsl.qname(it) })

    /**
     * Add a logical XONE constraint whose operands are collected by the block (see [ShapeListDsl]).
     */
    public fun xoneShapes(configure: ShapeListDsl.() -> Unit): Unit = logicalBlock(SHACL.xone, configure)

    /**
     * Add a logical NOT constraint.
     */
    public fun not(configure: NodeShapeDsl.() -> Unit): Unit {
        val notShape = nextBnode("not")
        graphDsl.triple(shape, SHACL.not, notShape)
        graphDsl.triple(notShape, RDF.type, SHACL.NodeShape)

        val dsl = NodeShapeDsl(notShape, graphDsl, nextBnode)
        dsl.configure()
    }

    /**
     * Add a logical NOT constraint with a shape reference.
     */
    public fun not(shapeRef: Iri): Unit {
        graphDsl.triple(shape, SHACL.not, shapeRef)
    }

    /**
     * Add a logical NOT constraint with a shape reference using a string IRI or QName.
     */
    public fun not(shapeRef: String): Unit {
        val ref = graphDsl.qname(shapeRef)
        graphDsl.triple(shape, SHACL.not, ref)
    }

    /**
     * Set a custom message for this shape.
     */
    public fun message(message: String): Unit {
        graphDsl.triple(shape, SHACL.message, string(message))
    }

    /**
     * Set a custom message for this shape with language tag.
     */
    public fun message(message: String, lang: String): Unit {
        graphDsl.triple(shape, SHACL.message, lang(message, lang))
    }

    /**
     * Set the severity level for violations of this shape. Single-valued: calling it again replaces the previous value.
     */
    public fun severity(severity: Severity): Unit {
        slots.set(SHACL.severity, severity, severity.iri)
    }

    /**
     * Add a SPARQL-based constraint (SHACL-SPARQL). The query is rendered to a string and stored
     * as `sh:select`.
     *
     * @throws IllegalArgumentException if [query] is not a SELECT query (SHACL-SPARQL constraints
     *   only support `sh:select`).
     */
    public fun sparql(query: SparqlQueryAst, configure: SparqlConstraintDsl.() -> Unit = {}): Unit {
        graphDsl.emitSparqlConstraint(shape, query, nextBnode, configure)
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
