// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.dsl

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.OWL
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.RDFS

/**
 * DSL for creating OWL 2 ontologies.
 * Provides a type-safe, natural language syntax for defining OWL classes, properties, restrictions, and axioms.
 */
@RdfDslMarker
public class OwlDsl {
    private val graphDsl = GraphDsl()

    // Shared, collision-free labels: see DslBlankNodes.
    private fun nextBnode(prefix: String = "b"): BlankNode = DslBlankNodes.next(prefix)

    /** Configure prefix mappings for QName resolution. */
    public fun prefixes(configure: MutableMap<String, String>.() -> Unit): Unit {
        graphDsl.prefixes(configure)
    }

    /** Add a single prefix mapping. */
    public fun prefix(name: String, namespace: String): Unit {
        graphDsl.prefix(name, namespace)
    }

    private fun resolveIri(iriOrQName: String): Iri = graphDsl.qname(iriOrQName)

    /** Define an OWL Ontology. */
    public fun ontology(ontologyIri: String, configure: OwlOntologyDsl.() -> Unit = {}): Unit {
        val ontologyResource = resolveIri(ontologyIri)
        graphDsl.triple(ontologyResource, RDF.type, OWL.Ontology)
        val dsl = OwlOntologyDsl(ontologyResource, graphDsl, ::resolveIri)
        dsl.configure()
    }

    /** Define an OWL Class. */
    public fun `class`(classIri: String, configure: OwlClassDsl.() -> Unit = {}): Unit {
        val classResource = resolveIri(classIri)
        graphDsl.triple(classResource, RDF.type, OWL.Class)
        val dsl = OwlClassDsl(classResource, graphDsl, ::resolveIri, ::nextBnode)
        dsl.configure()
    }

    /** Define an OWL Object Property. */
    public fun objectProperty(propertyIri: String, configure: OwlObjectPropertyDsl.() -> Unit = {}): Unit {
        val propertyResource = resolveIri(propertyIri)
        graphDsl.triple(propertyResource, RDF.type, OWL.ObjectProperty)
        val dsl = OwlObjectPropertyDsl(propertyResource, graphDsl, ::resolveIri, ::nextBnode)
        dsl.configure()
    }

    /** Define an OWL Datatype Property. */
    public fun dataProperty(propertyIri: String, configure: OwlDataPropertyDsl.() -> Unit = {}): Unit {
        val propertyResource = resolveIri(propertyIri)
        graphDsl.triple(propertyResource, RDF.type, OWL.DatatypeProperty)
        val dsl = OwlDataPropertyDsl(propertyResource, graphDsl, ::resolveIri, ::nextBnode)
        dsl.configure()
    }

    /** Define an OWL Annotation Property. */
    public fun annotationProperty(propertyIri: String, configure: OwlAnnotationPropertyDsl.() -> Unit = {}): Unit {
        val propertyResource = resolveIri(propertyIri)
        graphDsl.triple(propertyResource, RDF.type, OWL.AnnotationProperty)
        val dsl = OwlAnnotationPropertyDsl(propertyResource, graphDsl, ::resolveIri)
        dsl.configure()
    }

    /** Define an OWL Named Individual. */
    public fun individual(individualIri: String, configure: OwlIndividualDsl.() -> Unit = {}): Unit {
        val individualResource = resolveIri(individualIri)
        graphDsl.triple(individualResource, RDF.type, OWL.NamedIndividual)
        val dsl = OwlIndividualDsl(individualResource, graphDsl, ::resolveIri)
        dsl.configure()
    }

    /** Add a direct triple to the graph (for advanced use cases). */
    public fun triple(subject: RdfResource, predicate: Iri, obj: RdfTerm): Unit {
        graphDsl.triple(subject, predicate, obj)
    }

    /** Build the final RdfGraph from the collected triples. */
    public fun build(): MutableRdfGraph = graphDsl.build()
}

/**
 * DSL for configuring an OWL Ontology.
 */
@RdfDslMarker
public class OwlOntologyDsl(
    private val ontologyResource: RdfResource,
    private val graphDsl: GraphDsl,
    private val resolveIri: (String) -> Iri
) {
    /** Add owl:versionInfo. */
    public fun versionInfo(value: String): Unit {
        graphDsl.triple(ontologyResource, OWL.versionInfo, string(value))
    }

    /** Add owl:versionIRI. */
    public fun versionIRI(iri: Iri): Unit {
        graphDsl.triple(ontologyResource, OWL.versionIRI, iri)
    }

    /** Add owl:versionIRI (by IRI string). */
    public fun versionIRI(iriString: String): Unit {
        versionIRI(resolveIri(iriString))
    }

    /** Add owl:imports. */
    public fun imports(iri: Iri): Unit {
        graphDsl.triple(ontologyResource, OWL.imports, iri)
    }

    /** Add owl:imports (by IRI string). */
    public fun imports(iriString: String): Unit {
        imports(resolveIri(iriString))
    }

    /** Add multiple owl:imports. */
    public fun imports(iris: List<Iri>): Unit {
        iris.forEach { imports(it) }
    }

    /** Add multiple owl:imports (vararg version using strings). */
    public fun imports(vararg iriStrings: String): Unit {
        iriStrings.forEach { imports(it) }
    }

    /** Add owl:priorVersion. */
    public fun priorVersion(iri: Iri): Unit {
        graphDsl.triple(ontologyResource, OWL.priorVersion, iri)
    }

    /** Add owl:priorVersion (by IRI string). */
    public fun priorVersion(iriString: String): Unit {
        priorVersion(resolveIri(iriString))
    }

    /** Add owl:backwardCompatibleWith. */
    public fun backwardCompatibleWith(iri: Iri): Unit {
        graphDsl.triple(ontologyResource, OWL.backwardCompatibleWith, iri)
    }

    /** Add owl:backwardCompatibleWith (by IRI string). */
    public fun backwardCompatibleWith(iriString: String): Unit {
        backwardCompatibleWith(resolveIri(iriString))
    }

    /** Add owl:incompatibleWith. */
    public fun incompatibleWith(iri: Iri): Unit {
        graphDsl.triple(ontologyResource, OWL.incompatibleWith, iri)
    }

    /** Add owl:incompatibleWith (by IRI string). */
    public fun incompatibleWith(iriString: String): Unit {
        incompatibleWith(resolveIri(iriString))
    }
}

/**
 * DSL for configuring an OWL Class.
 */
@RdfDslMarker
public class OwlClassDsl(
    private val classResource: RdfResource,
    private val graphDsl: GraphDsl,
    private val resolveIri: (String) -> Iri,
    private val nextBnode: (String) -> BlankNode
) {
    /** Add an rdfs:label to the class. */
    public fun label(value: String, language: String? = null): Unit {
        val literal = if (language != null) lang(value, language) else string(value)
        graphDsl.triple(classResource, RDFS.label, literal)
    }

    /** Add an rdfs:comment to the class. */
    public fun comment(value: String, language: String? = null): Unit {
        val literal = if (language != null) lang(value, language) else string(value)
        graphDsl.triple(classResource, RDFS.comment, literal)
    }

    /** Declare that this class is a subclass of another class. */
    public fun subClassOf(superClass: RdfResource): Unit {
        graphDsl.triple(classResource, RDFS.subClassOf, superClass)
    }

    /** Declare that this class is a subclass of another class (by IRI string). */
    public fun subClassOf(superClassIri: String): Unit {
        subClassOf(resolveIri(superClassIri))
    }

    /** Declare that this class is equivalent to another class. */
    public fun equivalentClass(otherClass: RdfResource): Unit {
        graphDsl.triple(classResource, OWL.equivalentClass, otherClass)
    }

    /** Declare that this class is equivalent to another class (by IRI string). */
    public fun equivalentClass(otherClassIri: String): Unit {
        equivalentClass(resolveIri(otherClassIri))
    }

    /** Declare that this class is equivalent to a class expression. */
    public fun equivalentClass(block: OwlClassExpressionBuilder.() -> RdfResource): Unit {
        val builder = OwlClassExpressionBuilder(graphDsl, resolveIri, nextBnode)
        val expression = builder.block()
        graphDsl.triple(classResource, OWL.equivalentClass, expression)
    }

    /** Declare that this class is disjoint with another class. */
    public fun disjointWith(otherClass: RdfResource): Unit {
        graphDsl.triple(classResource, OWL.disjointWith, otherClass)
    }

    /** Declare that this class is disjoint with another class (by IRI string). */
    public fun disjointWith(otherClassIri: String): Unit {
        disjointWith(resolveIri(otherClassIri))
    }

    /** Declare that this class is the complement of another class. */
    public fun complementOf(otherClass: RdfResource): Unit {
        graphDsl.triple(classResource, OWL.complementOf, otherClass)
    }

    /** Declare that this class is the complement of another class (by IRI string). */
    public fun complementOf(otherClassIri: String): Unit {
        complementOf(resolveIri(otherClassIri))
    }
}

/**
 * DSL for configuring an OWL Object Property.
 */
@RdfDslMarker
public class OwlObjectPropertyDsl(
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
    public fun range(rangeClass: RdfResource): Unit {
        graphDsl.triple(propertyResource, RDFS.range, rangeClass)
    }

    /** Declare the range of this property (by IRI string). */
    public fun range(rangeClassIri: String): Unit {
        range(resolveIri(rangeClassIri))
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

    /** Declare that this property is the inverse of another property. */
    public fun inverseOf(otherProperty: RdfResource): Unit {
        graphDsl.triple(propertyResource, OWL.inverseOf, otherProperty)
    }

    /** Declare that this property is the inverse of another property (by IRI string). */
    public fun inverseOf(otherPropertyIri: String): Unit {
        inverseOf(resolveIri(otherPropertyIri))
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

    /** Declare that this property is inverse functional. */
    public fun inverseFunctional(): Unit {
        graphDsl.triple(propertyResource, RDF.type, OWL.InverseFunctionalProperty)
    }

    /** Declare that this property is transitive. */
    public fun transitive(): Unit {
        graphDsl.triple(propertyResource, RDF.type, OWL.TransitiveProperty)
    }

    /** Declare that this property is symmetric. */
    public fun symmetric(): Unit {
        graphDsl.triple(propertyResource, RDF.type, OWL.SymmetricProperty)
    }

    /** Declare that this property is asymmetric. */
    public fun asymmetric(): Unit {
        graphDsl.triple(propertyResource, RDF.type, OWL.AsymmetricProperty)
    }

    /** Declare that this property is reflexive. */
    public fun reflexive(): Unit {
        graphDsl.triple(propertyResource, RDF.type, OWL.ReflexiveProperty)
    }

    /** Declare that this property is irreflexive. */
    public fun irreflexive(): Unit {
        graphDsl.triple(propertyResource, RDF.type, OWL.IrreflexiveProperty)
    }

    /** Add a property chain axiom. */
    public fun propertyChainAxiom(chain: List<RdfResource>): Unit {
        val listNode = createOwlRdfList(chain, graphDsl, nextBnode)
        graphDsl.triple(propertyResource, OWL.propertyChainAxiom, listNode)
    }

    /** Add a property chain axiom (by IRI strings). */
    public fun propertyChainAxiom(vararg propertyIris: String): Unit {
        propertyChainAxiom(propertyIris.map { resolveIri(it) })
    }
}

/**
 * Top-level function to create an OWL ontology using the DSL.
 */
public fun owl(block: OwlDsl.() -> Unit): MutableRdfGraph {
    val dsl = OwlDsl()
    dsl.apply(block)
    return dsl.build()
}
