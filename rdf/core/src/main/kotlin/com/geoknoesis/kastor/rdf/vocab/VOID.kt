// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import com.geoknoesis.kastor.rdf.Iri

/**
 * [Vocabulary of Interlinked Datasets (VoID)](https://www.w3.org/TR/void/).
 *
 * @see <a href="http://rdfs.org/ns/void#">VoID namespace</a>
 */
public object VOID : Vocabulary {
    public override val namespace: String = "http://rdfs.org/ns/void#"
    public override val prefix: String = "void"

    public val Dataset: Iri by lazy { term("Dataset") }
    public val DatasetDescription: Iri by lazy { term("DatasetDescription") }
    public val Linkset: Iri by lazy { term("Linkset") }
    public val TechnicalFeature: Iri by lazy { term("TechnicalFeature") }

    public val subset: Iri by lazy { term("subset") }
    public val rootResource: Iri by lazy { term("rootResource") }
    public val classes: Iri by lazy { term("classes") }
    public val triples: Iri by lazy { term("triples") }
    public val distinctSubjects: Iri by lazy { term("distinctSubjects") }
    public val properties: Iri by lazy { term("properties") }
    public val documents: Iri by lazy { term("documents") }
    public val feature: Iri by lazy { term("feature") }
    public val vocabulary: Iri by lazy { term("vocabulary") }
    public val sparqlEndpoint: Iri by lazy { term("sparqlEndpoint") }
    public val dataDump: Iri by lazy { term("dataDump") }
    public val uriSpace: Iri by lazy { term("uriSpace") }
    public val exampleResource: Iri by lazy { term("exampleResource") }
}
