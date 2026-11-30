// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.dsl

import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.string
import com.geoknoesis.kastor.rdf.toLiteral
import com.geoknoesis.kastor.rdf.vocab.VOID

/**
 * [VoID](https://www.w3.org/TR/void/) dataset description helpers for [TripleDsl] and [GraphDsl].
 */
public fun TripleDsl.voidMeta(block: VoidTripleBuilder.() -> Unit): Unit {
    VoidTripleBuilder(tripleSink).apply(block)
}

public fun GraphDsl.voidMeta(block: VoidTripleBuilder.() -> Unit): Unit {
    VoidTripleBuilder(tripleSink).apply(block)
}

@RdfDslMarker
public class VoidTripleBuilder(private val out: MutableList<RdfTriple>) {

    public infix fun RdfResource.voidSubset(other: RdfResource): Unit {
        out.add(RdfTriple(this, VOID.subset, other))
    }

    public infix fun RdfResource.voidRoot(res: RdfResource): Unit {
        out.add(RdfTriple(this, VOID.rootResource, res))
    }

    public infix fun RdfResource.voidVocabulary(vocab: RdfResource): Unit {
        out.add(RdfTriple(this, VOID.vocabulary, vocab))
    }

    public infix fun RdfResource.voidFeature(feat: RdfResource): Unit {
        out.add(RdfTriple(this, VOID.feature, feat))
    }

    public fun RdfResource.voidTriples(count: Long): Unit {
        out.add(RdfTriple(this, VOID.triples, count.toLiteral()))
    }

    public fun RdfResource.voidClasses(count: Long): Unit {
        out.add(RdfTriple(this, VOID.classes, count.toLiteral()))
    }

    public fun RdfResource.voidDistinctSubjects(count: Long): Unit {
        out.add(RdfTriple(this, VOID.distinctSubjects, count.toLiteral()))
    }

    public fun RdfResource.voidProperties(count: Long): Unit {
        out.add(RdfTriple(this, VOID.properties, count.toLiteral()))
    }

    public fun RdfResource.voidDocuments(count: Long): Unit {
        out.add(RdfTriple(this, VOID.documents, count.toLiteral()))
    }

    public fun RdfResource.sparqlEndpoint(url: String): Unit {
        out.add(RdfTriple(this, VOID.sparqlEndpoint, string(url)))
    }

    public fun RdfResource.dataDump(url: String): Unit {
        out.add(RdfTriple(this, VOID.dataDump, string(url)))
    }

    public fun RdfResource.uriSpace(prefix: String): Unit {
        out.add(RdfTriple(this, VOID.uriSpace, string(prefix)))
    }
}
