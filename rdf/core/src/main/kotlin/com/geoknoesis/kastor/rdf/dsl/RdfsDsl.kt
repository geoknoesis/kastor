// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.dsl

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.RDFS

/**
 * DSL for creating RDF Schema (RDFS) ontologies.
 * Provides a type-safe, natural language syntax for defining RDFS classes, properties, and relationships.
 * 
 * Example:
 * ```kotlin
 * val ontology = rdfs {
 *     prefix("ex", "http://example.org/")
 *     
 *     `class`("ex:Person") {
 *         label("Person", "en")
 *         comment("A human being", "en")
 *         subClassOf(RDFS.Resource)
 *     }
 *     
 *     property("ex:name") {
 *         label("Name", "en")
 *         domain("ex:Person")
 *         range(RDFS.Literal)
 *     }
 *     
 *     property("ex:parent") {
 *         domain("ex:Person")
 *         range("ex:Person")
 *         subPropertyOf("ex:relatedTo")
 *     }
 * }
 * ```
 */
@RdfDslMarker
public class RdfsDsl {
    private val graphDsl = GraphDsl()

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
     * Define an RDFS Class.
     */
    public fun `class`(classIri: String, configure: RdfsClassDsl.() -> Unit = {}): Unit {
        val classResource = resolveIri(classIri)
        graphDsl.triple(classResource, RDF.type, RDFS.Class)
        val dsl = RdfsClassDsl(classResource, graphDsl, ::resolveIri)
        dsl.configure()
    }
    
    /**
     * Define an RDFS Property.
     */
    public fun property(propertyIri: String, configure: RdfsPropertyDsl.() -> Unit = {}): Unit {
        val propertyResource = resolveIri(propertyIri)
        graphDsl.triple(propertyResource, RDF.type, RDF.Property)
        val dsl = RdfsPropertyDsl(propertyResource, graphDsl, ::resolveIri)
        dsl.configure()
    }
    
    /**
     * Define an RDFS Datatype.
     */
    public fun datatype(datatypeIri: String, configure: RdfsDatatypeDsl.() -> Unit = {}): Unit {
        val datatypeResource = resolveIri(datatypeIri)
        graphDsl.triple(datatypeResource, RDF.type, RDFS.Datatype)
        val dsl = RdfsDatatypeDsl(datatypeResource, graphDsl, ::resolveIri)
        dsl.configure()
    }
    
    /**
     * Add a direct triple to the graph (for advanced use cases).
     */
    public fun triple(subject: RdfResource, predicate: Iri, obj: RdfTerm): Unit {
        graphDsl.triple(subject, predicate, obj)
    }
    
    /**
     * Build the final RdfGraph from the collected triples.
     */
    public fun build(): MutableRdfGraph {
        return graphDsl.build()
    }
}

/**
 * DSL for configuring an RDFS Class.
 */
@RdfDslMarker
public class RdfsClassDsl(
    private val classResource: RdfResource,
    private val graphDsl: GraphDsl,
    private val resolveIri: (String) -> Iri
) {
    /**
     * Add an rdfs:label to the class.
     */
    public fun label(value: String, language: String? = null): Unit {
        val literal = if (language != null) {
            lang(value, language)
        } else {
            string(value)
        }
        graphDsl.triple(classResource, RDFS.label, literal)
    }
    
    /**
     * Add an rdfs:comment to the class.
     */
    public fun comment(value: String, language: String? = null): Unit {
        val literal = if (language != null) {
            lang(value, language)
        } else {
            string(value)
        }
        graphDsl.triple(classResource, RDFS.comment, literal)
    }
    
    /**
     * Declare that this class is a subclass of another class.
     */
    public fun subClassOf(superClass: RdfResource): Unit {
        graphDsl.triple(classResource, RDFS.subClassOf, superClass)
    }
    
    /**
     * Declare that this class is a subclass of another class (by IRI string).
     */
    public fun subClassOf(superClassIri: String): Unit {
        subClassOf(resolveIri(superClassIri))
    }
    
    /**
     * Add an rdfs:seeAlso link.
     */
    public fun seeAlso(iri: Iri): Unit {
        graphDsl.triple(classResource, RDFS.seeAlso, iri)
    }
    
    /**
     * Add an rdfs:seeAlso link (by IRI string).
     */
    public fun seeAlso(iriString: String): Unit {
        seeAlso(resolveIri(iriString))
    }
    
    /**
     * Add an rdfs:isDefinedBy link.
     */
    public fun isDefinedBy(iri: Iri): Unit {
        graphDsl.triple(classResource, RDFS.isDefinedBy, iri)
    }
    
    /**
     * Add an rdfs:isDefinedBy link (by IRI string).
     */
    public fun isDefinedBy(iriString: String): Unit {
        isDefinedBy(resolveIri(iriString))
    }
}

/**
 * DSL for configuring an RDFS Property.
 */
@RdfDslMarker
public class RdfsPropertyDsl(
    private val propertyResource: RdfResource,
    private val graphDsl: GraphDsl,
    private val resolveIri: (String) -> Iri
) {
    /**
     * Add an rdfs:label to the property.
     */
    public fun label(value: String, language: String? = null): Unit {
        val literal = if (language != null) {
            lang(value, language)
        } else {
            string(value)
        }
        graphDsl.triple(propertyResource, RDFS.label, literal)
    }
    
    /**
     * Add an rdfs:comment to the property.
     */
    public fun comment(value: String, language: String? = null): Unit {
        val literal = if (language != null) {
            lang(value, language)
        } else {
            string(value)
        }
        graphDsl.triple(propertyResource, RDFS.comment, literal)
    }
    
    /**
     * Declare the domain of this property.
     */
    public fun domain(domainClass: RdfResource): Unit {
        graphDsl.triple(propertyResource, RDFS.domain, domainClass)
    }
    
    /**
     * Declare the domain of this property (by IRI string).
     */
    public fun domain(domainClassIri: String): Unit {
        domain(resolveIri(domainClassIri))
    }
    
    /**
     * Declare multiple domains for this property.
     */
    public fun domains(vararg domainClasses: RdfResource): Unit {
        domainClasses.forEach { domain(it) }
    }
    
    /**
     * Declare multiple domains for this property (by IRI strings).
     */
    public fun domains(vararg domainClassIris: String): Unit {
        domainClassIris.forEach { domain(it) }
    }
    
    /**
     * Declare the range of this property.
     */
    public fun range(rangeClass: RdfResource): Unit {
        graphDsl.triple(propertyResource, RDFS.range, rangeClass)
    }
    
    /**
     * Declare the range of this property (by IRI string).
     */
    public fun range(rangeClassIri: String): Unit {
        range(resolveIri(rangeClassIri))
    }
    
    /**
     * Declare multiple ranges for this property.
     */
    public fun ranges(vararg rangeClasses: RdfResource): Unit {
        rangeClasses.forEach { range(it) }
    }
    
    /**
     * Declare multiple ranges for this property (by IRI strings).
     */
    public fun ranges(vararg rangeClassIris: String): Unit {
        rangeClassIris.forEach { range(it) }
    }
    
    /**
     * Declare that this property is a subproperty of another property.
     */
    public fun subPropertyOf(superProperty: RdfResource): Unit {
        graphDsl.triple(propertyResource, RDFS.subPropertyOf, superProperty)
    }
    
    /**
     * Declare that this property is a subproperty of another property (by IRI string).
     */
    public fun subPropertyOf(superPropertyIri: String): Unit {
        subPropertyOf(resolveIri(superPropertyIri))
    }
    
    /**
     * Add an rdfs:seeAlso link.
     */
    public fun seeAlso(iri: Iri): Unit {
        graphDsl.triple(propertyResource, RDFS.seeAlso, iri)
    }
    
    /**
     * Add an rdfs:seeAlso link (by IRI string).
     */
    public fun seeAlso(iriString: String): Unit {
        seeAlso(resolveIri(iriString))
    }
    
    /**
     * Add an rdfs:isDefinedBy link.
     */
    public fun isDefinedBy(iri: Iri): Unit {
        graphDsl.triple(propertyResource, RDFS.isDefinedBy, iri)
    }
    
    /**
     * Add an rdfs:isDefinedBy link (by IRI string).
     */
    public fun isDefinedBy(iriString: String): Unit {
        isDefinedBy(resolveIri(iriString))
    }
}

/**
 * DSL for configuring an RDFS Datatype.
 */
@RdfDslMarker
public class RdfsDatatypeDsl(
    private val datatypeResource: RdfResource,
    private val graphDsl: GraphDsl,
    private val resolveIri: (String) -> Iri
) {
    /**
     * Add an rdfs:label to the datatype.
     */
    public fun label(value: String, language: String? = null): Unit {
        val literal = if (language != null) {
            lang(value, language)
        } else {
            string(value)
        }
        graphDsl.triple(datatypeResource, RDFS.label, literal)
    }
    
    /**
     * Add an rdfs:comment to the datatype.
     */
    public fun comment(value: String, language: String? = null): Unit {
        val literal = if (language != null) {
            lang(value, language)
        } else {
            string(value)
        }
        graphDsl.triple(datatypeResource, RDFS.comment, literal)
    }
    
    /**
     * Add an rdfs:seeAlso link.
     */
    public fun seeAlso(iri: Iri): Unit {
        graphDsl.triple(datatypeResource, RDFS.seeAlso, iri)
    }
    
    /**
     * Add an rdfs:seeAlso link (by IRI string).
     */
    public fun seeAlso(iriString: String): Unit {
        seeAlso(resolveIri(iriString))
    }
    
    /**
     * Add an rdfs:isDefinedBy link.
     */
    public fun isDefinedBy(iri: Iri): Unit {
        graphDsl.triple(datatypeResource, RDFS.isDefinedBy, iri)
    }
    
    /**
     * Add an rdfs:isDefinedBy link (by IRI string).
     */
    public fun isDefinedBy(iriString: String): Unit {
        isDefinedBy(resolveIri(iriString))
    }
}

/**
 * Top-level function to create an RDFS ontology using the DSL.
 */
public fun rdfs(block: RdfsDsl.() -> Unit): MutableRdfGraph {
    val dsl = RdfsDsl()
    dsl.apply(block)
    return dsl.build()
}

