// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.dsl

import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.lang
import com.geoknoesis.kastor.rdf.string
import com.geoknoesis.kastor.rdf.toLiteral
import com.geoknoesis.kastor.rdf.vocab.DCAT

/**
 * [DCAT](https://www.w3.org/TR/vocab-dcat/) catalog / dataset / distribution helpers for [TripleDsl] and [GraphDsl].
 */
public fun TripleDsl.dcat(block: DcatTripleBuilder.() -> Unit): Unit {
    DcatTripleBuilder(tripleSink).apply(block)
}

public fun GraphDsl.dcat(block: DcatTripleBuilder.() -> Unit): Unit {
    DcatTripleBuilder(tripleSink).apply(block)
}

@RdfDslMarker
public class DcatTripleBuilder(private val out: MutableList<RdfTriple>) {

    /** [DCAT.datasetProp] from catalog to dataset. */
    public infix fun RdfResource.dataset(ds: RdfResource): Unit {
        out.add(RdfTriple(this, DCAT.datasetProp, ds))
    }

    /** [DCAT.distributionProp] from dataset to distribution. */
    public infix fun RdfResource.distribution(dist: RdfResource): Unit {
        out.add(RdfTriple(this, DCAT.distributionProp, dist))
    }

    /** [DCAT.catalogProp] from dataset to catalog. */
    public infix fun RdfResource.inCatalog(catalog: RdfResource): Unit {
        out.add(RdfTriple(this, DCAT.catalogProp, catalog))
    }

    /** [DCAT.record] on catalog. */
    public infix fun RdfResource.catalogRecord(rec: RdfResource): Unit {
        out.add(RdfTriple(this, DCAT.record, rec))
    }

    /** [DCAT.service] on catalog. */
    public infix fun RdfResource.service(svc: RdfResource): Unit {
        out.add(RdfTriple(this, DCAT.service, svc))
    }

    /** [DCAT.servesDataset] from data service to dataset. */
    public infix fun RdfResource.servesDataset(ds: RdfResource): Unit {
        out.add(RdfTriple(this, DCAT.servesDataset, ds))
    }

    public fun RdfResource.accessURL(url: String): Unit {
        out.add(RdfTriple(this, DCAT.accessURL, string(url)))
    }

    public fun RdfResource.downloadURL(url: String): Unit {
        out.add(RdfTriple(this, DCAT.downloadURL, string(url)))
    }

    public fun RdfResource.mediaType(mt: String): Unit {
        out.add(RdfTriple(this, DCAT.mediaType, string(mt)))
    }

    public fun RdfResource.byteSize(bytes: Long): Unit {
        out.add(RdfTriple(this, DCAT.byteSize, bytes.toLiteral()))
    }

    public fun RdfResource.keyword(text: String, language: String? = null): Unit {
        out.add(RdfTriple(this, DCAT.keyword, literalFor(text, language)))
    }

    public fun RdfResource.landingPage(url: String): Unit {
        out.add(RdfTriple(this, DCAT.landingPage, string(url)))
    }

    public infix fun RdfResource.theme(concept: RdfResource): Unit {
        out.add(RdfTriple(this, DCAT.theme, concept))
    }

    public fun RdfResource.endpointURL(url: String): Unit {
        out.add(RdfTriple(this, DCAT.endpointURL, string(url)))
    }

    public fun RdfResource.endpointDescription(url: String): Unit {
        out.add(RdfTriple(this, DCAT.endpointDescription, string(url)))
    }

    private fun literalFor(text: String, language: String?): RdfTerm =
        if (language != null) lang(text, language) else string(text)
}
