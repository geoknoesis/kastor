// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import com.geoknoesis.kastor.rdf.Iri

/**
 * SKOS (Simple Knowledge Organization System) vocabulary.
 * A vocabulary for representing knowledge organization systems.
 * 
 * @see <a href="https://www.w3.org/TR/skos-reference/">SKOS Reference</a>
 */
public object SKOS : Vocabulary {
    public override val namespace: String = "http://www.w3.org/2004/02/skos/core#"
    public override val prefix: String = "skos"
    
    // Core classes
    public val Concept: Iri by lazy { term("Concept") }
    public val ConceptScheme: Iri by lazy { term("ConceptScheme") }
    public val Collection: Iri by lazy { term("Collection") }
    public val OrderedCollection: Iri by lazy { term("OrderedCollection") }
    
    // Core properties
    public val prefLabel: Iri by lazy { term("prefLabel") }
    public val altLabel: Iri by lazy { term("altLabel") }
    public val hiddenLabel: Iri by lazy { term("hiddenLabel") }
    public val definition: Iri by lazy { term("definition") }
    public val scopeNote: Iri by lazy { term("scopeNote") }
    public val example: Iri by lazy { term("example") }
    public val note: Iri by lazy { term("note") }
    public val changeNote: Iri by lazy { term("changeNote") }
    public val editorialNote: Iri by lazy { term("editorialNote") }
    public val historyNote: Iri by lazy { term("historyNote") }
    public val semanticRelation: Iri by lazy { term("semanticRelation") }
    public val broader: Iri by lazy { term("broader") }
    public val narrower: Iri by lazy { term("narrower") }
    public val broaderTransitive: Iri by lazy { term("broaderTransitive") }
    public val narrowerTransitive: Iri by lazy { term("narrowerTransitive") }
    public val related: Iri by lazy { term("related") }
    public val broaderMatch: Iri by lazy { term("broaderMatch") }
    public val narrowerMatch: Iri by lazy { term("narrowerMatch") }
    public val relatedMatch: Iri by lazy { term("relatedMatch") }
    public val exactMatch: Iri by lazy { term("exactMatch") }
    public val closeMatch: Iri by lazy { term("closeMatch") }
    public val mappingRelation: Iri by lazy { term("mappingRelation") }
    public val inScheme: Iri by lazy { term("inScheme") }
    public val hasTopConcept: Iri by lazy { term("hasTopConcept") }
    public val topConceptOf: Iri by lazy { term("topConceptOf") }
    public val member: Iri by lazy { term("member") }
    public val memberList: Iri by lazy { term("memberList") }
    public val notation: Iri by lazy { term("notation") }
}









