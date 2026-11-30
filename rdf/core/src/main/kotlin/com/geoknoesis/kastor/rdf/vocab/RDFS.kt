// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import com.geoknoesis.kastor.rdf.Iri

/**
 * RDFS (RDF Schema) vocabulary.
 * A vocabulary for defining classes and properties in RDF.
 * 
 * @see <a href="https://www.w3.org/TR/rdf-schema/">RDF Schema 1.1</a>
 */
public object RDFS : Vocabulary {
    public override val namespace: String = "http://www.w3.org/2000/01/rdf-schema#"
    public override val prefix: String = "rdfs"
    
    // Core classes
    public val Class: Iri by lazy { term("Class") }
    public val Container: Iri by lazy { term("Container") }
    public val ContainerMembershipProperty: Iri by lazy { term("ContainerMembershipProperty") }
    public val Datatype: Iri by lazy { term("Datatype") }
    public val Literal: Iri by lazy { term("Literal") }
    public val Resource: Iri by lazy { term("Resource") }
    
    // Core properties
    public val comment: Iri by lazy { term("comment") }
    public val domain: Iri by lazy { term("domain") }
    public val isDefinedBy: Iri by lazy { term("isDefinedBy") }
    public val label: Iri by lazy { term("label") }
    public val member: Iri by lazy { term("member") }
    public val range: Iri by lazy { term("range") }
    public val seeAlso: Iri by lazy { term("seeAlso") }
    public val subClassOf: Iri by lazy { term("subClassOf") }
    public val subPropertyOf: Iri by lazy { term("subPropertyOf") }
}









