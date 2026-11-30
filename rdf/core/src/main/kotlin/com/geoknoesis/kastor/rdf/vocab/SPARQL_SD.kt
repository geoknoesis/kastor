// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import com.geoknoesis.kastor.rdf.Iri

/**
 * SPARQL Service Description vocabulary.
 * Based on W3C SPARQL Service Description specification.
 * 
 * @see <a href="https://www.w3.org/TR/sparql11-service-description/">SPARQL Service Description</a>
 */
public object SPARQL_SD : Vocabulary {
    public override val namespace: String = "http://www.w3.org/ns/sparql-service-description#"
    public override val prefix: String = "sd"
    
    // Core classes
    public val Service: Iri by lazy { term("Service") }
    public val Dataset: Iri by lazy { term("Dataset") }
    public val Graph: Iri by lazy { term("Graph") }
    public val NamedGraph: Iri by lazy { term("NamedGraph") }
    public val DefaultGraph: Iri by lazy { term("DefaultGraph") }
    public val Endpoint: Iri by lazy { term("Endpoint") }
    
    // Properties
    public val endpointProp: Iri by lazy { term("endpoint") }
    public val updateEndpointProp: Iri by lazy { term("updateEndpoint") }
    public val graphEndpointProp: Iri by lazy { term("graphEndpoint") }
    public val supportedLanguageProp: Iri by lazy { term("supportedLanguage") }
    public val resultFormatProp: Iri by lazy { term("resultFormat") }
    public val inputFormatProp: Iri by lazy { term("inputFormat") }
    public val defaultDatasetProp: Iri by lazy { term("defaultDataset") }
    public val namedGraphProp: Iri by lazy { term("namedGraph") }
    public val defaultGraphProp: Iri by lazy { term("defaultGraph") }
    public val defaultEntailmentRegime: Iri by lazy { term("defaultEntailmentRegime") }
    public val entailmentRegime: Iri by lazy { term("entailmentRegime") }
    public val supportedEntailmentProfile: Iri by lazy { term("supportedEntailmentProfile") }
    public val extensionFunction: Iri by lazy { term("extensionFunction") }
    public val functionName: Iri by lazy { term("functionName") }
    public val description: Iri by lazy { term("description") }
    public val isAggregate: Iri by lazy { term("isAggregate") }
    public val returnType: Iri by lazy { term("returnType") }
}









