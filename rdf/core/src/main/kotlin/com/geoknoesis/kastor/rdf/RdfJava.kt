// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

import com.geoknoesis.kastor.rdf.vocab.XSD
import java.io.IOException
import java.io.InputStream
import java.time.Duration
import java.util.Spliterator
import java.util.Spliterators
import java.util.function.Consumer
import java.util.function.Function
import java.util.stream.Stream
import java.util.stream.StreamSupport

/**
 * Idiomatic Java 21 facade for `:rdf:core`.
 *
 * Exposes `@JvmStatic` factory, serialization, streaming, query, and transaction helpers using standard Java
 * functional interfaces ([Consumer], [Function], [Stream]) so Java callers never need synthetic `*Kt` classes,
 * `Unit.INSTANCE` returns, or manual Kotlin `Sequence` iteration.
 */
public object RdfJava {

    /** Creates a validated [Iri] from [value]. @throws IllegalArgumentException if [value] is not a valid RFC 3987 IRI. */
    @JvmStatic
    public fun iri(value: String): Iri = Iri(value)

    /** Creates a [BlankNode] with non-blank identifier [id]. @throws IllegalArgumentException if [id] is blank. */
    @JvmStatic
    public fun blankNode(id: String): BlankNode = BlankNode(id)

    /** Creates an `xsd:string` [Literal]. */
    @JvmStatic
    public fun literal(value: String): Literal = TypedLiteral(value, XSD.string)

    /** Creates a typed [Literal] with the given [datatypeIri]. */
    @JvmStatic
    public fun literal(value: String, datatypeIri: String): Literal = TypedLiteral(value, Iri(datatypeIri))

    /** Creates a typed [Literal] with the given [datatype] IRI. */
    @JvmStatic
    public fun literal(value: String, datatype: Iri): Literal = TypedLiteral(value, datatype)

    /** Creates an `xsd:integer` [Literal] from an `int`. */
    @JvmStatic
    public fun literal(value: Int): Literal = TypedLiteral(value.toString(), XSD.integer)

    /** Creates an `xsd:long` [Literal] from a `long`. */
    @JvmStatic
    public fun literal(value: Long): Literal = TypedLiteral(value.toString(), XSD.long)

    /** Creates an `xsd:double` [Literal] from a `double`. */
    @JvmStatic
    public fun literal(value: Double): Literal = TypedLiteral(value.toString(), XSD.double)

    /** Creates an `xsd:boolean` [Literal] from a `boolean`. */
    @JvmStatic
    public fun literal(value: Boolean): Literal = TypedLiteral(value.toString(), XSD.boolean)

    /** Creates an `rdf:langString` [Literal] with language tag [lang]. */
    @JvmStatic
    public fun langLiteral(value: String, lang: String): Literal = LangString(value, lang)

    /** Creates an `rdf:dirLangString` (or `rdf:langString` if [direction] is null) [Literal]. */
    @JvmStatic
    public fun langLiteral(value: String, lang: String, direction: Direction?): Literal = LangString(value, lang, direction)

    /** Creates an [RdfTriple] using an [Iri] predicate. */
    @JvmStatic
    public fun triple(subject: RdfResource, predicate: Iri, obj: RdfTerm): RdfTriple =
        RdfTriple(subject, predicate, obj)

    /** Creates an [RdfTriple] using a string [predicateIri]. */
    @JvmStatic
    public fun triple(subject: RdfResource, predicateIri: String, obj: RdfTerm): RdfTriple =
        RdfTriple(subject, Iri(predicateIri), obj)

    /** Creates an [RdfTriple] from string subject and predicate IRIs. */
    @JvmStatic
    public fun triple(subjectIri: String, predicateIri: String, obj: RdfTerm): RdfTriple =
        RdfTriple(Iri(subjectIri), Iri(predicateIri), obj)

    /** Wraps [triple] as an RDF 1.2 [TripleTerm]. */
    @JvmStatic
    public fun tripleTerm(triple: RdfTriple): TripleTerm = TripleTerm(triple)

    /** Returns the string IRI value of [triple]'s predicate. */
    @JvmStatic
    public fun predicateIri(triple: RdfTriple): String = triple.predicate.value

    /** Returns the string IRI value if [term] is an [Iri], or `null` otherwise. */
    @JvmStatic
    public fun iriValue(term: RdfTerm?): String? = (term as? Iri)?.value

    /** Returns the blank node identifier if [term] is a [BlankNode], or `null` otherwise. */
    @JvmStatic
    public fun blankNodeId(term: RdfTerm?): String? = (term as? BlankNode)?.id

    /** Extracts the original blank-node ID from a Kastor skolemized named-graph IRI, or `null` if not skolemized. */
    @JvmStatic
    public fun blankNodeIdOfSkolemGraph(graphIri: String): String? = SkolemGraphs.blankNodeIdOfSkolemGraph(graphIri)

    /** Wraps raw SPARQL SELECT text as a [SparqlSelect]. */
    @JvmStatic
    public fun selectQuery(sparql: String): SparqlSelect = SparqlSelectQuery(sparql)

    /** Wraps untrusted SPARQL SELECT text as a [SandboxedSelectQuery] denying all `SERVICE` and `java:` calls. */
    @JvmStatic
    public fun sandboxedSelectQuery(sparql: String): SandboxedSelectQuery = SandboxedSelectQuery(sparql)

    /**
     * Wraps untrusted SPARQL SELECT text as a [SandboxedSelectQuery] permitting `SERVICE` clauses targeting only
     * [allowedServiceEndpoints] while keeping all other sandbox guarantees strictly enforced.
     */
    @JvmStatic
    public fun sandboxedSelectQuery(sparql: String, allowedServiceEndpoints: Set<String>): SandboxedSelectQuery =
        SandboxedSelectQuery.withAllowedServiceEndpoints(sparql, allowedServiceEndpoints)

    /** Wraps raw SPARQL ASK text as a [SparqlAsk]. */
    @JvmStatic
    public fun askQuery(sparql: String): SparqlAsk = SparqlAskQuery(sparql)

    /** Wraps untrusted SPARQL ASK text as a [SandboxedAskQuery] denying all `SERVICE` and `java:` calls. */
    @JvmStatic
    public fun sandboxedAskQuery(sparql: String): SandboxedAskQuery = SandboxedAskQuery(sparql)

    /** Wraps untrusted SPARQL ASK text as a [SandboxedAskQuery] permitting only [allowedServiceEndpoints]. */
    @JvmStatic
    public fun sandboxedAskQuery(sparql: String, allowedServiceEndpoints: Set<String>): SandboxedAskQuery =
        SandboxedAskQuery.withAllowedServiceEndpoints(sparql, allowedServiceEndpoints)

    /** Wraps raw SPARQL CONSTRUCT text as a [SparqlConstruct]. */
    @JvmStatic
    public fun constructQuery(sparql: String): SparqlConstruct = SparqlConstructQuery(sparql)

    /** Wraps untrusted SPARQL CONSTRUCT text as a [SandboxedConstructQuery] denying all `SERVICE` and `java:` calls. */
    @JvmStatic
    public fun sandboxedConstructQuery(sparql: String): SandboxedConstructQuery = SandboxedConstructQuery(sparql)

    /** Wraps untrusted SPARQL CONSTRUCT text as a [SandboxedConstructQuery] permitting only [allowedServiceEndpoints]. */
    @JvmStatic
    public fun sandboxedConstructQuery(sparql: String, allowedServiceEndpoints: Set<String>): SandboxedConstructQuery =
        SandboxedConstructQuery.withAllowedServiceEndpoints(sparql, allowedServiceEndpoints)

    /** Wraps raw SPARQL DESCRIBE text as a [SparqlDescribe]. */
    @JvmStatic
    public fun describeQuery(sparql: String): SparqlDescribe = SparqlDescribeQuery(sparql)

    /** Wraps untrusted SPARQL DESCRIBE text as a [SandboxedDescribeQuery] denying all `SERVICE` and `java:` calls. */
    @JvmStatic
    public fun sandboxedDescribeQuery(sparql: String): SandboxedDescribeQuery = SandboxedDescribeQuery(sparql)

    /** Wraps untrusted SPARQL DESCRIBE text as a [SandboxedDescribeQuery] permitting only [allowedServiceEndpoints]. */
    @JvmStatic
    public fun sandboxedDescribeQuery(sparql: String, allowedServiceEndpoints: Set<String>): SandboxedDescribeQuery =
        SandboxedDescribeQuery.withAllowedServiceEndpoints(sparql, allowedServiceEndpoints)

    /** Adds a triple with an [Iri] predicate to [graph]. */
    @JvmStatic
    public fun addTriple(graph: MutableRdfGraph, subject: RdfResource, predicate: Iri, obj: RdfTerm): Unit {
        graph.addTriple(RdfTriple(subject, predicate, obj))
    }

    /** Adds a triple with a string [predicateIri] to [graph]. */
    @JvmStatic
    public fun addTriple(graph: MutableRdfGraph, subject: RdfResource, predicateIri: String, obj: RdfTerm): Unit {
        graph.addTriple(RdfTriple(subject, Iri(predicateIri), obj))
    }

    /** Adds a triple with string subject and predicate IRIs to [graph]. */
    @JvmStatic
    public fun addTriple(graph: MutableRdfGraph, subjectIri: String, predicateIri: String, obj: RdfTerm): Unit {
        graph.addTriple(RdfTriple(Iri(subjectIri), Iri(predicateIri), obj))
    }

    /** Shorthand adding a triple directly to [repository]'s default graph. */
    @JvmStatic
    public fun addTriple(repository: RdfRepository, subject: RdfResource, predicate: Iri, obj: RdfTerm): Unit {
        repository.editDefaultGraph().addTriple(RdfTriple(subject, predicate, obj))
    }

    /** Shorthand adding a triple with a string [predicateIri] directly to [repository]'s default graph. */
    @JvmStatic
    public fun addTriple(repository: RdfRepository, subject: RdfResource, predicateIri: String, obj: RdfTerm): Unit {
        repository.editDefaultGraph().addTriple(RdfTriple(subject, Iri(predicateIri), obj))
    }

    /** Finds triples matching the nullable pattern in [graph]. */
    @JvmStatic
    public fun find(graph: RdfGraph, subject: RdfResource?, predicateIri: String?, obj: RdfTerm?): List<RdfTriple> =
        graph.find(subject, predicateIri?.let(::Iri), obj)

    /** Finds triples matching the nullable pattern with an [Iri] predicate in [graph]. */
    @JvmStatic
    public fun find(graph: RdfGraph, subject: RdfResource?, predicate: Iri?, obj: RdfTerm?): List<RdfTriple> =
        graph.find(subject, predicate, obj)

    /** Serializes [graph] to [format] using default serialization options. */
    @JvmStatic
    @Throws(RdfException::class)
    public fun serialize(graph: RdfGraph, format: RdfFormat): String = graph.serialize(format)

    /** Serializes [graph] to [format] using explicit [options]. */
    @JvmStatic
    @Throws(RdfException::class)
    public fun serialize(graph: RdfGraph, format: RdfFormat, options: SerializationOptions): String =
        graph.serialize(format, options)

    /** Opens a scoped [TripleStream] over [inputStream] in [format] (closing the stream owns [inputStream]). */
    @JvmStatic
    @Throws(RdfException::class, IOException::class)
    public fun openTripleStream(inputStream: InputStream, format: RdfFormat): TripleStream =
        Rdf.openTripleStream(inputStream, format)

    /** Opens a scoped [TripleStream] over [inputStream] in [format] with explicit [baseIri]. */
    @JvmStatic
    @Throws(RdfException::class, IOException::class)
    public fun openTripleStream(inputStream: InputStream, format: RdfFormat, baseIri: String?): TripleStream =
        Rdf.openTripleStream(inputStream, format, baseIri)

    /** Returns a read-only view of named graph [graphIri] in [repository]. */
    @JvmStatic
    public fun getGraph(repository: RdfRepository, graphIri: String): RdfGraph = repository.getGraph(Iri(graphIri))

    /** Returns a mutable view of named graph [graphIri] in [repository]. */
    @JvmStatic
    public fun editGraph(repository: RdfRepository, graphIri: String): MutableRdfGraph = repository.editGraph(Iri(graphIri))

    /** Creates named graph [graphIri] in [repository] and returns its read-only view. */
    @JvmStatic
    public fun createGraph(repository: RdfRepository, graphIri: String): RdfGraph = repository.createGraph(Iri(graphIri))

    /** Checks whether named graph [graphIri] exists in [repository]. */
    @JvmStatic
    public fun hasGraph(repository: RdfRepository, graphIri: String): Boolean = repository.hasGraph(Iri(graphIri))

    /** Removes named graph [graphIri] from [repository]. */
    @JvmStatic
    public fun removeGraph(repository: RdfRepository, graphIri: String): Boolean = repository.removeGraph(Iri(graphIri))

    /** Lists all named graph IRIs in [repository] as strings. */
    @JvmStatic
    public fun listGraphIris(repository: RdfRepository): List<String> = repository.listGraphs().map { it.value }

    /** Executes a SPARQL UPDATE string on [repository]. */
    @JvmStatic
    @Throws(RdfException::class)
    public fun update(repository: RdfRepository, sparql: String): Unit {
        repository.update(UpdateQuery(sparql))
    }

    /** Executes [operations] inside a write transaction on [repository]. */
    @JvmStatic
    @Throws(RdfException::class)
    public fun transaction(repository: RdfRepository, operations: Consumer<RdfRepository>): Unit {
        repository.transaction { operations.accept(this) }
    }

    /** Executes [operations] inside a write transaction on [repository] and returns its computed result. */
    @JvmStatic
    @Throws(RdfException::class)
    public fun <T> transaction(repository: RdfRepository, operations: Function<RdfRepository, T>): T {
        var result: T? = null
        repository.transaction { result = operations.apply(this) }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    /**
     * Executes [operations] inside a write transaction on [repository] and returns its computed result.
     *
     * Unambiguous Java 21 overload for single-expression returning lambdas (e.g. `tx -> tx.getDefaultGraph().size()`).
     */
    @JvmStatic
    @Throws(RdfException::class)
    public fun <T> transactionResult(repository: RdfRepository, operations: Function<RdfRepository, T>): T =
        transaction(repository, operations)

    /** Executes [operations] inside a read-only transaction on [repository]. */
    @JvmStatic
    @Throws(RdfException::class)
    public fun readTransaction(repository: RdfRepository, operations: Consumer<RdfRepository>): Unit {
        repository.readTransaction { operations.accept(this) }
    }

    /** Executes [operations] inside a read-only transaction on [repository] and returns its computed result. */
    @JvmStatic
    @Throws(RdfException::class)
    public fun <T> readTransaction(repository: RdfRepository, operations: Function<RdfRepository, T>): T {
        var result: T? = null
        repository.readTransaction { result = operations.apply(this) }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    /**
     * Executes [operations] inside a read-only transaction on [repository] and returns its computed result.
     *
     * Unambiguous Java 21 overload for single-expression returning lambdas (e.g. `tx -> tx.getDefaultGraph().size()`).
     */
    @JvmStatic
    @Throws(RdfException::class)
    public fun <T> readTransactionResult(repository: RdfRepository, operations: Function<RdfRepository, T>): T =
        readTransaction(repository, operations)

    /**
     * Executes a SPARQL SELECT query and passes a Java [Stream] of [BindingSet] rows to [consume]
     * inside the query's resource scope. Do not retain the stream after [consume] returns.
     */
    @JvmStatic
    @Throws(RdfException::class)
    public fun <T> withSelectStream(
        queryable: SparqlQueryable,
        query: SparqlSelect,
        consume: Function<Stream<BindingSet>, T>,
    ): T = queryable.withSelectRows(query) { rows ->
        consume.apply(toJavaStream(rows))
    }

    /**
     * Executes a bound, timed SPARQL SELECT query and passes a Java [Stream] of [BindingSet] rows to [consume]
     * inside the query's resource scope.
     */
    @JvmStatic
    @Throws(RdfException::class)
    public fun <T> withSelectStream(
        queryable: SparqlQueryable,
        query: SparqlSelect,
        bindings: Map<String, RdfTerm>,
        timeout: Duration,
        consume: Function<Stream<BindingSet>, T>,
    ): T = queryable.withSelectRows(query, bindings, timeout) { rows ->
        consume.apply(toJavaStream(rows))
    }

    /**
     * Executes a SPARQL CONSTRUCT query and returns the resulting triples as an immutable Java [List].
     */
    @JvmStatic
    @Throws(RdfException::class)
    public fun construct(queryable: SparqlQueryable, query: SparqlConstruct): List<RdfTriple> =
        queryable.withConstructTriples(query) { triples -> triples.toList() }

    /**
     * Executes a SPARQL CONSTRUCT query and passes a Java [Stream] of [RdfTriple] results to [consume]
     * inside the query's resource scope. Do not retain the stream after [consume] returns.
     */
    @JvmStatic
    @Throws(RdfException::class)
    public fun <T> withConstructStream(
        queryable: SparqlQueryable,
        query: SparqlConstruct,
        consume: Function<Stream<RdfTriple>, T>,
    ): T = queryable.withConstructTriples(query) { triples ->
        consume.apply(toJavaStream(triples))
    }

    /**
     * Executes a SPARQL DESCRIBE query and returns the resulting triples as an immutable Java [List].
     */
    @JvmStatic
    @Throws(RdfException::class)
    public fun describe(queryable: SparqlQueryable, query: SparqlDescribe): List<RdfTriple> =
        queryable.describe(query).toList()

    /**
     * Executes a SPARQL DESCRIBE query and passes a Java [Stream] of [RdfTriple] results to [consume].
     */
    @JvmStatic
    @Throws(RdfException::class)
    public fun <T> withDescribeStream(
        queryable: SparqlQueryable,
        query: SparqlDescribe,
        consume: Function<Stream<RdfTriple>, T>,
    ): T = consume.apply(toJavaStream(queryable.describe(query)))

    private fun <E> toJavaStream(sequence: Sequence<E>): Stream<E> =
        StreamSupport.stream(Spliterators.spliteratorUnknownSize(sequence.iterator(), Spliterator.ORDERED), false)
}
