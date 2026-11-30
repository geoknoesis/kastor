// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import com.geoknoesis.kastor.rdf.Iri

/**
 * DCAT (Data Catalog Vocabulary) vocabulary.
 * A vocabulary for describing data catalogs and datasets.
 * 
 * @see <a href="https://www.w3.org/TR/vocab-dcat/">DCAT Specification</a>
 */
public object DCAT : Vocabulary {
    public override val namespace: String = "http://www.w3.org/ns/dcat#"
    public override val prefix: String = "dcat"
    
    // Core classes
    public val Catalog: Iri by lazy { term("Catalog") }
    public val Dataset: Iri by lazy { term("Dataset") }
    public val Distribution: Iri by lazy { term("Distribution") }
    public val DataService: Iri by lazy { term("DataService") }
    public val CatalogRecord: Iri by lazy { term("CatalogRecord") }
    public val Relationship: Iri by lazy { term("Relationship") }
    public val Role: Iri by lazy { term("Role") }

    // Core properties
    public val datasetProp: Iri by lazy { term("dataset") }
    public val distributionProp: Iri by lazy { term("distribution") }
    public val catalogProp: Iri by lazy { term("catalog") }
    public val record: Iri by lazy { term("record") }
    public val service: Iri by lazy { term("service") }
    public val accessURL: Iri by lazy { term("accessURL") }
    public val downloadURL: Iri by lazy { term("downloadURL") }
    public val mediaType: Iri by lazy { term("mediaType") }
    public val byteSize: Iri by lazy { term("byteSize") }
    public val keyword: Iri by lazy { term("keyword") }
    public val landingPage: Iri by lazy { term("landingPage") }
    public val theme: Iri by lazy { term("theme") }
    public val servesDataset: Iri by lazy { term("servesDataset") }
    public val endpointURL: Iri by lazy { term("endpointURL") }
    public val endpointDescription: Iri by lazy { term("endpointDescription") }
}









