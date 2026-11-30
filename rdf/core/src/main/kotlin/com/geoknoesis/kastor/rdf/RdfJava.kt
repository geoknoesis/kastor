// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

import com.geoknoesis.kastor.rdf.vocab.XSD
import java.util.function.Consumer

/**
 * Idiomatic Java interop facade for `:rdf:core`.
 *
 * Kotlin `@JvmInline value class` types ([Iri], [BlankNode], [UpdateQuery], [SparqlSelectQuery], ...) are compiled
 * with mangled JVM method names when they appear directly in a Kotlin signature. This facade exposes unmangled
 * `@JvmStatic` factory and repository/graph helper methods that accept plain `String` IRIs/SPARQL text and return
 * interface/boxed RDF types ([RdfResource], [Literal], [RdfTriple], [SparqlSelect], ...) so Java callers can construct
 * terms, manage named graphs, execute updates, and run transactions without returning `Unit.INSTANCE` or knowing
 * Kotlin name-mangling conventions.
 */
public object RdfJava {

    @JvmStatic
    public fun iri(value: String): RdfResource = Iri(value)

    @JvmStatic
    public fun blankNode(id: String): RdfResource = BlankNode(id)

    @JvmStatic
    public fun literal(value: String): Literal = TypedLiteral(value, XSD.string)

    @JvmStatic
    public fun literal(value: String, datatypeIri: String): Literal = TypedLiteral(value, Iri(datatypeIri))

    @JvmStatic
    public fun langLiteral(value: String, lang: String): Literal = LangString(value, lang)

    @JvmStatic
    public fun langLiteral(value: String, lang: String, direction: Direction?): Literal = LangString(value, lang, direction)

    @JvmStatic
    public fun triple(subject: RdfResource, predicateIri: String, obj: RdfTerm): RdfTriple =
        RdfTriple(subject, Iri(predicateIri), obj)

    @JvmStatic
    public fun triple(subjectIri: String, predicateIri: String, obj: RdfTerm): RdfTriple =
        RdfTriple(Iri(subjectIri), Iri(predicateIri), obj)

    @JvmStatic
    public fun tripleTerm(triple: RdfTriple): TripleTerm = TripleTerm(triple)

    @JvmStatic
    public fun predicateIri(triple: RdfTriple): String = triple.predicate.value

    @JvmStatic
    public fun iriValue(term: RdfTerm?): String? = (term as? Iri)?.value

    @JvmStatic
    public fun blankNodeId(term: RdfTerm?): String? = (term as? BlankNode)?.id

    @JvmStatic
    public fun blankNodeIdOfSkolemGraph(graphIri: String): String? = SkolemGraphs.blankNodeIdOfSkolemGraph(graphIri)

    @JvmStatic
    public fun selectQuery(sparql: String): SparqlSelect = SparqlSelectQuery(sparql)

    @JvmStatic
    public fun askQuery(sparql: String): SparqlAsk = SparqlAskQuery(sparql)

    @JvmStatic
    public fun constructQuery(sparql: String): SparqlConstruct = SparqlConstructQuery(sparql)

    @JvmStatic
    public fun describeQuery(sparql: String): SparqlDescribe = SparqlDescribeQuery(sparql)

    @JvmStatic
    public fun addTriple(graph: MutableRdfGraph, subject: RdfResource, predicateIri: String, obj: RdfTerm): Unit {
        graph.addTriple(RdfTriple(subject, Iri(predicateIri), obj))
    }

    @JvmStatic
    public fun addTriple(graph: MutableRdfGraph, subjectIri: String, predicateIri: String, obj: RdfTerm): Unit {
        graph.addTriple(RdfTriple(Iri(subjectIri), Iri(predicateIri), obj))
    }

    @JvmStatic
    public fun find(graph: RdfGraph, subject: RdfResource?, predicateIri: String?, obj: RdfTerm?): List<RdfTriple> =
        graph.find(subject, predicateIri?.let(::Iri), obj)

    @JvmStatic
    public fun getGraph(repository: RdfRepository, graphIri: String): RdfGraph = repository.getGraph(Iri(graphIri))

    @JvmStatic
    public fun editGraph(repository: RdfRepository, graphIri: String): MutableRdfGraph = repository.editGraph(Iri(graphIri))

    @JvmStatic
    public fun createGraph(repository: RdfRepository, graphIri: String): RdfGraph = repository.createGraph(Iri(graphIri))

    @JvmStatic
    public fun hasGraph(repository: RdfRepository, graphIri: String): Boolean = repository.hasGraph(Iri(graphIri))

    @JvmStatic
    public fun removeGraph(repository: RdfRepository, graphIri: String): Boolean = repository.removeGraph(Iri(graphIri))

    @JvmStatic
    public fun listGraphIris(repository: RdfRepository): List<String> = repository.listGraphs().map { it.value }

    @JvmStatic
    @Throws(RdfException::class)
    public fun update(repository: RdfRepository, sparql: String): Unit {
        repository.update(UpdateQuery(sparql))
    }

    @JvmStatic
    @Throws(RdfException::class)
    public fun transaction(repository: RdfRepository, operations: Consumer<RdfRepository>): Unit {
        repository.transaction { operations.accept(this) }
    }

    @JvmStatic
    @Throws(RdfException::class)
    public fun readTransaction(repository: RdfRepository, operations: Consumer<RdfRepository>): Unit {
        repository.readTransaction { operations.accept(this) }
    }
}
