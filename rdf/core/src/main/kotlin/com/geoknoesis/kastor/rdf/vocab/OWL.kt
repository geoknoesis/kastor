// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import com.geoknoesis.kastor.rdf.Iri

/**
 * OWL (Web Ontology Language) vocabulary.
 * A vocabulary for defining ontologies and complex relationships.
 * 
 * @see <a href="https://www.w3.org/TR/owl2-overview/">OWL 2 Web Ontology Language</a>
 */
public object OWL : Vocabulary {
    public override val namespace: String = "http://www.w3.org/2002/07/owl#"
    public override val prefix: String = "owl"
    
    // Core classes
    public val AllDifferent: Iri by lazy { term("AllDifferent") }
    public val AllDisjointClasses: Iri by lazy { term("AllDisjointClasses") }
    public val AllDisjointProperties: Iri by lazy { term("AllDisjointProperties") }
    public val Annotation: Iri by lazy { term("Annotation") }
    public val AnnotationProperty: Iri by lazy { term("AnnotationProperty") }
    public val AsymmetricProperty: Iri by lazy { term("AsymmetricProperty") }
    public val Axiom: Iri by lazy { term("Axiom") }
    public val Class: Iri by lazy { term("Class") }
    public val DataRange: Iri by lazy { term("DataRange") }
    public val DatatypeProperty: Iri by lazy { term("DatatypeProperty") }
    public val DeprecatedClass: Iri by lazy { term("DeprecatedClass") }
    public val DeprecatedProperty: Iri by lazy { term("DeprecatedProperty") }
    public val FunctionalProperty: Iri by lazy { term("FunctionalProperty") }
    public val InverseFunctionalProperty: Iri by lazy { term("InverseFunctionalProperty") }
    public val IrreflexiveProperty: Iri by lazy { term("IrreflexiveProperty") }
    public val NamedIndividual: Iri by lazy { term("NamedIndividual") }
    public val NegativePropertyAssertion: Iri by lazy { term("NegativePropertyAssertion") }
    public val ObjectProperty: Iri by lazy { term("ObjectProperty") }
    public val Ontology: Iri by lazy { term("Ontology") }
    public val OntologyProperty: Iri by lazy { term("OntologyProperty") }
    public val ReflexiveProperty: Iri by lazy { term("ReflexiveProperty") }
    public val Restriction: Iri by lazy { term("Restriction") }
    public val SymmetricProperty: Iri by lazy { term("SymmetricProperty") }
    public val Thing: Iri by lazy { term("Thing") }
    public val TransitiveProperty: Iri by lazy { term("TransitiveProperty") }
    
    // Core properties
    public val allValuesFrom: Iri by lazy { term("allValuesFrom") }
    public val annotatedProperty: Iri by lazy { term("annotatedProperty") }
    public val annotatedSource: Iri by lazy { term("annotatedSource") }
    public val annotatedTarget: Iri by lazy { term("annotatedTarget") }
    public val assertionProperty: Iri by lazy { term("assertionProperty") }
    public val backwardCompatibleWith: Iri by lazy { term("backwardCompatibleWith") }
    public val bottomDataProperty: Iri by lazy { term("bottomDataProperty") }
    public val bottomObjectProperty: Iri by lazy { term("bottomObjectProperty") }
    public val cardinality: Iri by lazy { term("cardinality") }
    public val complementOf: Iri by lazy { term("complementOf") }
    public val datatypeComplementOf: Iri by lazy { term("datatypeComplementOf") }
    public val differentFrom: Iri by lazy { term("differentFrom") }
    public val disjointUnionOf: Iri by lazy { term("disjointUnionOf") }
    public val disjointWith: Iri by lazy { term("disjointWith") }
    public val distinctMembers: Iri by lazy { term("distinctMembers") }
    public val equivalentClass: Iri by lazy { term("equivalentClass") }
    public val equivalentProperty: Iri by lazy { term("equivalentProperty") }
    public val hasKey: Iri by lazy { term("hasKey") }
    public val hasSelf: Iri by lazy { term("hasSelf") }
    public val hasValue: Iri by lazy { term("hasValue") }
    public val imports: Iri by lazy { term("imports") }
    public val incompatibleWith: Iri by lazy { term("incompatibleWith") }
    public val intersectionOf: Iri by lazy { term("intersectionOf") }
    public val inverseOf: Iri by lazy { term("inverseOf") }
    public val maxCardinality: Iri by lazy { term("maxCardinality") }
    public val maxQualifiedCardinality: Iri by lazy { term("maxQualifiedCardinality") }
    public val members: Iri by lazy { term("members") }
    public val minCardinality: Iri by lazy { term("minCardinality") }
    public val minQualifiedCardinality: Iri by lazy { term("minQualifiedCardinality") }
    public val onClass: Iri by lazy { term("onClass") }
    public val onDataRange: Iri by lazy { term("onDataRange") }
    public val onDatatype: Iri by lazy { term("onDatatype") }
    public val onProperties: Iri by lazy { term("onProperties") }
    public val onProperty: Iri by lazy { term("onProperty") }
    public val oneOf: Iri by lazy { term("oneOf") }
    public val priorVersion: Iri by lazy { term("priorVersion") }
    public val propertyChainAxiom: Iri by lazy { term("propertyChainAxiom") }
    public val propertyDisjointWith: Iri by lazy { term("propertyDisjointWith") }
    public val qualifiedCardinality: Iri by lazy { term("qualifiedCardinality") }
    public val sameAs: Iri by lazy { term("sameAs") }
    public val someValuesFrom: Iri by lazy { term("someValuesFrom") }
    public val sourceIndividual: Iri by lazy { term("sourceIndividual") }
    public val targetIndividual: Iri by lazy { term("targetIndividual") }
    public val targetValue: Iri by lazy { term("targetValue") }
    public val topDataProperty: Iri by lazy { term("topDataProperty") }
    public val topObjectProperty: Iri by lazy { term("topObjectProperty") }
    public val unionOf: Iri by lazy { term("unionOf") }
    public val versionInfo: Iri by lazy { term("versionInfo") }
    public val versionIRI: Iri by lazy { term("versionIRI") }
}









