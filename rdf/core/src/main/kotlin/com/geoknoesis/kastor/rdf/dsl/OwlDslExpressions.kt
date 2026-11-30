// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.dsl

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.OWL
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.RDFS

internal fun createOwlRdfList(
    values: List<RdfResource>,
    graphDsl: GraphDsl,
    nextBnode: (String) -> BlankNode
): RdfTerm {
    if (values.isEmpty()) return RDF.nil

    val listHead = nextBnode("list")
    var currentNode = listHead

    values.forEachIndexed { index, element ->
        graphDsl.triple(currentNode, RDF.first, element)
        if (index < values.size - 1) {
            val nextNode = nextBnode("list")
            graphDsl.triple(currentNode, RDF.rest, nextNode)
            currentNode = nextNode
        } else {
            graphDsl.triple(currentNode, RDF.rest, RDF.nil)
        }
    }

    return listHead
}

/**
 * DSL for configuring an OWL Datatype Property.
 */
@RdfDslMarker
public class OwlDataPropertyDsl(
    private val propertyResource: RdfResource,
    private val graphDsl: GraphDsl,
    private val resolveIri: (String) -> Iri,
    private val nextBnode: (String) -> BlankNode
) {
    /** Add an rdfs:label to the property. */
    public fun label(value: String, language: String? = null): Unit {
        val literal = if (language != null) lang(value, language) else string(value)
        graphDsl.triple(propertyResource, RDFS.label, literal)
    }

    /** Add an rdfs:comment to the property. */
    public fun comment(value: String, language: String? = null): Unit {
        val literal = if (language != null) lang(value, language) else string(value)
        graphDsl.triple(propertyResource, RDFS.comment, literal)
    }

    /** Declare the domain of this property. */
    public fun domain(domainClass: RdfResource): Unit {
        graphDsl.triple(propertyResource, RDFS.domain, domainClass)
    }

    /** Declare the domain of this property (by IRI string). */
    public fun domain(domainClassIri: String): Unit {
        domain(resolveIri(domainClassIri))
    }

    /** Declare the range of this property. */
    public fun range(datatype: RdfResource): Unit {
        graphDsl.triple(propertyResource, RDFS.range, datatype)
    }

    /** Declare the range of this property (by IRI string). */
    public fun range(datatypeIri: String): Unit {
        range(resolveIri(datatypeIri))
    }

    /** Declare that this property is a subproperty of another property. */
    public fun subPropertyOf(superProperty: RdfResource): Unit {
        graphDsl.triple(propertyResource, RDFS.subPropertyOf, superProperty)
    }

    /** Declare that this property is a subproperty of another property (by IRI string). */
    public fun subPropertyOf(superPropertyIri: String): Unit {
        subPropertyOf(resolveIri(superPropertyIri))
    }

    /** Declare that this property is equivalent to another property. */
    public fun equivalentProperty(otherProperty: RdfResource): Unit {
        graphDsl.triple(propertyResource, OWL.equivalentProperty, otherProperty)
    }

    /** Declare that this property is equivalent to another property (by IRI string). */
    public fun equivalentProperty(otherPropertyIri: String): Unit {
        equivalentProperty(resolveIri(otherPropertyIri))
    }

    /** Declare that this property is disjoint with another property. */
    public fun propertyDisjointWith(otherProperty: RdfResource): Unit {
        graphDsl.triple(propertyResource, OWL.propertyDisjointWith, otherProperty)
    }

    /** Declare that this property is disjoint with another property (by IRI string). */
    public fun propertyDisjointWith(otherPropertyIri: String): Unit {
        propertyDisjointWith(resolveIri(otherPropertyIri))
    }

    /** Declare that this property is functional. */
    public fun functional(): Unit {
        graphDsl.triple(propertyResource, RDF.type, OWL.FunctionalProperty)
    }
}

/**
 * DSL for configuring an OWL Annotation Property.
 */
@RdfDslMarker
public class OwlAnnotationPropertyDsl(
    private val propertyResource: RdfResource,
    private val graphDsl: GraphDsl,
    private val resolveIri: (String) -> Iri
) {
    /** Add an rdfs:label to the property. */
    public fun label(value: String, language: String? = null): Unit {
        val literal = if (language != null) lang(value, language) else string(value)
        graphDsl.triple(propertyResource, RDFS.label, literal)
    }

    /** Add an rdfs:comment to the property. */
    public fun comment(value: String, language: String? = null): Unit {
        val literal = if (language != null) lang(value, language) else string(value)
        graphDsl.triple(propertyResource, RDFS.comment, literal)
    }

    /** Declare that this property is a subproperty of another property. */
    public fun subPropertyOf(superProperty: RdfResource): Unit {
        graphDsl.triple(propertyResource, RDFS.subPropertyOf, superProperty)
    }

    /** Declare that this property is a subproperty of another property (by IRI string). */
    public fun subPropertyOf(superPropertyIri: String): Unit {
        subPropertyOf(resolveIri(superPropertyIri))
    }
}

/**
 * DSL for configuring an OWL Individual.
 */
@RdfDslMarker
public class OwlIndividualDsl(
    private val individualResource: RdfResource,
    private val graphDsl: GraphDsl,
    private val resolveIri: (String) -> Iri
) {
    /** Declare the type of this individual. */
    public fun `is`(classResource: RdfResource): Unit {
        graphDsl.triple(individualResource, RDF.type, classResource)
    }

    /** Declare the type of this individual (by IRI string). */
    public fun `is`(classIri: String): Unit {
        `is`(resolveIri(classIri))
    }

    /** Declare that this individual is the same as another individual. */
    public fun sameAs(otherIndividual: RdfResource): Unit {
        graphDsl.triple(individualResource, OWL.sameAs, otherIndividual)
    }

    /** Declare that this individual is the same as another individual (by IRI string). */
    public fun sameAs(otherIndividualIri: String): Unit {
        sameAs(resolveIri(otherIndividualIri))
    }

    /** Declare that this individual is different from another individual. */
    public fun differentFrom(otherIndividual: RdfResource): Unit {
        graphDsl.triple(individualResource, OWL.differentFrom, otherIndividual)
    }

    /** Declare that this individual is different from another individual (by IRI string). */
    public fun differentFrom(otherIndividualIri: String): Unit {
        differentFrom(resolveIri(otherIndividualIri))
    }

    /**
     * Add a property assertion using the natural language syntax.
     * Usage: `with(graphDsl) { individual("ex:alice") { has(FOAF.name) with "Alice" } }`.
     */
    public infix fun has(predicate: Iri): SubjectPredicateChain =
        SubjectPredicateChain(individualResource, predicate)

    /**
     * Add a property assertion using the natural language syntax (by IRI string).
     */
    public fun has(predicateIri: String): SubjectPredicateChain =
        SubjectPredicateChain(individualResource, resolveIri(predicateIri))

    /** Add a property assertion directly. */
    public fun property(predicate: Iri, value: RdfTerm): Unit {
        graphDsl.triple(individualResource, predicate, value)
    }

    /** Add a property assertion directly (by IRI string). */
    public fun property(predicateIri: String, value: RdfTerm): Unit {
        property(resolveIri(predicateIri), value)
    }

    /** Add a property assertion directly with string value. */
    public fun property(predicateIri: String, value: String): Unit {
        property(resolveIri(predicateIri), string(value))
    }

    /** Add a property assertion directly with int value. */
    public fun property(predicateIri: String, value: Int): Unit {
        property(resolveIri(predicateIri), value.toLiteral())
    }
}

/**
 * Builder for OWL class expressions (union, intersection, complement, restrictions, etc.).
 */
@RdfDslMarker
public class OwlClassExpressionBuilder(
    private val graphDsl: GraphDsl,
    private val resolveIri: (String) -> Iri,
    private val nextBnode: (String) -> BlankNode
) {
    /** Create a union of classes. */
    public fun unionOf(vararg classes: RdfResource): RdfResource {
        val unionNode = nextBnode("union")
        graphDsl.triple(unionNode, RDF.type, OWL.Class)
        val listNode = createOwlRdfList(classes.toList(), graphDsl, nextBnode)
        graphDsl.triple(unionNode, OWL.unionOf, listNode)
        return unionNode
    }

    /** Create a union of classes (by IRI strings). */
    public fun unionOf(vararg classIris: String): RdfResource =
        unionOf(*classIris.map { resolveIri(it) }.toTypedArray())

    /** Create an intersection of classes. */
    public fun intersectionOf(vararg classes: RdfResource): RdfResource {
        val intersectionNode = nextBnode("intersection")
        graphDsl.triple(intersectionNode, RDF.type, OWL.Class)
        val listNode = createOwlRdfList(classes.toList(), graphDsl, nextBnode)
        graphDsl.triple(intersectionNode, OWL.intersectionOf, listNode)
        return intersectionNode
    }

    /** Create an intersection of classes (by IRI strings). */
    public fun intersectionOf(vararg classIris: String): RdfResource =
        intersectionOf(*classIris.map { resolveIri(it) }.toTypedArray())

    /** Create a complement of a class. */
    public fun complementOf(classResource: RdfResource): RdfResource {
        val complementNode = nextBnode("complement")
        graphDsl.triple(complementNode, RDF.type, OWL.Class)
        graphDsl.triple(complementNode, OWL.complementOf, classResource)
        return complementNode
    }

    /** Create a complement of a class (by IRI string). */
    public fun complementOf(classIri: String): RdfResource = complementOf(resolveIri(classIri))

    /** Create a oneOf (enumeration) class. */
    public fun oneOf(vararg individuals: RdfResource): RdfResource {
        val oneOfNode = nextBnode("oneOf")
        graphDsl.triple(oneOfNode, RDF.type, OWL.Class)
        val listNode = createOwlRdfList(individuals.toList(), graphDsl, nextBnode)
        graphDsl.triple(oneOfNode, OWL.oneOf, listNode)
        return oneOfNode
    }

    /** Create a oneOf (enumeration) class (by IRI strings). */
    public fun oneOf(vararg individualIris: String): RdfResource =
        oneOf(*individualIris.map { resolveIri(it) }.toTypedArray())

    /** Create a restriction (allValuesFrom, someValuesFrom, hasValue, cardinality, etc.). */
    public fun restriction(property: RdfResource, configure: OwlRestrictionBuilder.() -> Unit): RdfResource {
        val restrictionNode = nextBnode("restriction")
        graphDsl.triple(restrictionNode, RDF.type, OWL.Restriction)
        graphDsl.triple(restrictionNode, OWL.onProperty, property)
        val builder = OwlRestrictionBuilder(restrictionNode, graphDsl, resolveIri, nextBnode)
        builder.configure()
        return restrictionNode
    }

    /** Create a restriction (by property IRI string). */
    public fun restriction(propertyIri: String, configure: OwlRestrictionBuilder.() -> Unit): RdfResource =
        restriction(resolveIri(propertyIri), configure)
}

/**
 * Builder for OWL restrictions.
 */
@RdfDslMarker
public class OwlRestrictionBuilder(
    private val restrictionNode: RdfResource,
    private val graphDsl: GraphDsl,
    private val resolveIri: (String) -> Iri,
    private val nextBnode: (String) -> BlankNode
) {
    /** Add allValuesFrom constraint. */
    public fun allValuesFrom(classResource: RdfResource): Unit {
        graphDsl.triple(restrictionNode, OWL.allValuesFrom, classResource)
    }

    /** Add allValuesFrom constraint (by IRI string). */
    public fun allValuesFrom(classIri: String): Unit {
        allValuesFrom(resolveIri(classIri))
    }

    /** Add someValuesFrom constraint. */
    public fun someValuesFrom(classResource: RdfResource): Unit {
        graphDsl.triple(restrictionNode, OWL.someValuesFrom, classResource)
    }

    /** Add someValuesFrom constraint (by IRI string). */
    public fun someValuesFrom(classIri: String): Unit {
        someValuesFrom(resolveIri(classIri))
    }

    /** Add hasValue constraint. */
    public fun hasValue(value: RdfTerm): Unit {
        graphDsl.triple(restrictionNode, OWL.hasValue, value)
    }

    /** Add cardinality constraint. */
    public fun cardinality(n: Int): Unit {
        graphDsl.triple(restrictionNode, OWL.cardinality, n.toLiteral())
    }

    /** Add minCardinality constraint. */
    public fun minCardinality(n: Int): Unit {
        graphDsl.triple(restrictionNode, OWL.minCardinality, n.toLiteral())
    }

    /** Add maxCardinality constraint. */
    public fun maxCardinality(n: Int): Unit {
        graphDsl.triple(restrictionNode, OWL.maxCardinality, n.toLiteral())
    }

    /** Add qualifiedCardinality constraint. */
    public fun qualifiedCardinality(n: Int, classResource: RdfResource): Unit {
        graphDsl.triple(restrictionNode, OWL.qualifiedCardinality, n.toLiteral())
        graphDsl.triple(restrictionNode, OWL.onClass, classResource)
    }

    /** Add qualifiedCardinality constraint (by IRI string). */
    public fun qualifiedCardinality(n: Int, classIri: String): Unit {
        qualifiedCardinality(n, resolveIri(classIri))
    }

    /** Add minQualifiedCardinality constraint. */
    public fun minQualifiedCardinality(n: Int, classResource: RdfResource): Unit {
        graphDsl.triple(restrictionNode, OWL.minQualifiedCardinality, n.toLiteral())
        graphDsl.triple(restrictionNode, OWL.onClass, classResource)
    }

    /** Add minQualifiedCardinality constraint (by IRI string). */
    public fun minQualifiedCardinality(n: Int, classIri: String): Unit {
        minQualifiedCardinality(n, resolveIri(classIri))
    }

    /** Add maxQualifiedCardinality constraint. */
    public fun maxQualifiedCardinality(n: Int, classResource: RdfResource): Unit {
        graphDsl.triple(restrictionNode, OWL.maxQualifiedCardinality, n.toLiteral())
        graphDsl.triple(restrictionNode, OWL.onClass, classResource)
    }

    /** Add maxQualifiedCardinality constraint (by IRI string). */
    public fun maxQualifiedCardinality(n: Int, classIri: String): Unit {
        maxQualifiedCardinality(n, resolveIri(classIri))
    }

    /** Add hasSelf constraint. */
    public fun hasSelf(value: Boolean): Unit {
        graphDsl.triple(restrictionNode, OWL.hasSelf, boolean(value))
    }
}
