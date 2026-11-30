// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.dsl

import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.lang
import com.geoknoesis.kastor.rdf.lit
import com.geoknoesis.kastor.rdf.string
import com.geoknoesis.kastor.rdf.vocab.DCTERMS
import com.geoknoesis.kastor.rdf.vocab.XSD

/**
 * Dublin Core Terms helpers for [TripleDsl] and [GraphDsl] (see [DCTERMS]).
 */
public fun TripleDsl.dcterms(block: DctermsTripleBuilder.() -> Unit): Unit {
    DctermsTripleBuilder(tripleSink).apply(block)
}

public fun GraphDsl.dcterms(block: DctermsTripleBuilder.() -> Unit): Unit {
    DctermsTripleBuilder(tripleSink).apply(block)
}

@RdfDslMarker
public class DctermsTripleBuilder(private val out: MutableList<RdfTriple>) {

    public fun RdfResource.title(text: String, language: String? = null): Unit {
        out.add(RdfTriple(this, DCTERMS.title, literalFor(text, language)))
    }

    public fun RdfResource.description(text: String, language: String? = null): Unit {
        out.add(RdfTriple(this, DCTERMS.description, literalFor(text, language)))
    }

    public fun RdfResource.abstractText(text: String, language: String? = null): Unit {
        out.add(RdfTriple(this, DCTERMS.abstract, literalFor(text, language)))
    }

    public fun RdfResource.alternative(text: String, language: String? = null): Unit {
        out.add(RdfTriple(this, DCTERMS.alternative, literalFor(text, language)))
    }

    public infix fun RdfResource.creator(agent: RdfResource): Unit {
        out.add(RdfTriple(this, DCTERMS.creator, agent))
    }

    public infix fun RdfResource.publisher(agent: RdfResource): Unit {
        out.add(RdfTriple(this, DCTERMS.publisher, agent))
    }

    public infix fun RdfResource.license(term: RdfResource): Unit {
        out.add(RdfTriple(this, DCTERMS.license, term))
    }

    public fun RdfResource.license(uri: String): Unit {
        out.add(RdfTriple(this, DCTERMS.license, string(uri)))
    }

    public fun RdfResource.identifier(id: String): Unit {
        out.add(RdfTriple(this, DCTERMS.identifier, string(id)))
    }

    public fun RdfResource.issuedLexical(isoDate: String): Unit {
        out.add(RdfTriple(this, DCTERMS.issued, lit(isoDate, XSD.date)))
    }

    public fun RdfResource.modifiedLexical(isoDate: String): Unit {
        out.add(RdfTriple(this, DCTERMS.modified, lit(isoDate, XSD.date)))
    }

    public fun RdfResource.createdLexical(isoDate: String): Unit {
        out.add(RdfTriple(this, DCTERMS.created, lit(isoDate, XSD.date)))
    }

    public infix fun RdfResource.dcType(type: RdfResource): Unit {
        out.add(RdfTriple(this, DCTERMS.type, type))
    }

    public fun RdfResource.language(tag: String): Unit {
        out.add(RdfTriple(this, DCTERMS.language, string(tag)))
    }

    public infix fun RdfResource.dcSubject(term: RdfTerm): Unit {
        out.add(RdfTriple(this, DCTERMS.subject, term))
    }

    public infix fun RdfResource.spatial(loc: RdfResource): Unit {
        out.add(RdfTriple(this, DCTERMS.spatial, loc))
    }

    public infix fun RdfResource.temporal(interval: RdfResource): Unit {
        out.add(RdfTriple(this, DCTERMS.temporal, interval))
    }

    public infix fun RdfResource.rightsHolder(agent: RdfResource): Unit {
        out.add(RdfTriple(this, DCTERMS.rightsHolder, agent))
    }

    private fun literalFor(text: String, language: String?): RdfTerm =
        if (language != null) lang(text, language) else string(text)
}
