// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdf4j

import com.geoknoesis.kastor.rdf.*
import org.eclipse.rdf4j.model.Statement
import org.eclipse.rdf4j.model.impl.LinkedHashModel
import org.eclipse.rdf4j.rio.RDFFormat
import org.eclipse.rdf4j.rio.RDFHandler
import org.eclipse.rdf4j.rio.RDFParseException
import org.eclipse.rdf4j.rio.Rio
import org.eclipse.rdf4j.rio.UnsupportedRDFormatException
import org.eclipse.rdf4j.rio.helpers.AbstractRDFHandler
import org.eclipse.rdf4j.rio.helpers.RDFHandlerWrapper
import java.io.InputStream
import java.io.StringWriter

/**
 * RDF4J format support utilities for serialization and parsing.
 *
 * This is an internal implementation detail and should not be used directly.
 * Use the provider-agnostic API via [RdfProvider.serializeGraph] and [RdfProvider.parseGraph].
 *
 * **Parsing contract** (shared with the Jena provider):
 * - Streams are handed to Rio directly; statements are converted as they are parsed.
 * - Without a base IRI, relative IRI references are a parse error, in JSON-LD too. A JSON-LD document is refused
 *   when its conversion to RDF would drop a statement (a relative reference left unresolved, also by an in-document
 *   `"@base": null`; a malformed IRI; an ill-formed language tag), see [Rdf4jJsonLd].
 * - [parseGraph] rejects quad formats (TriG, N-Quads) instead of merging their named graphs, and the graph parses
 *   ([parseGraph], [openTripleStream]) fail with [RdfFormatException] on a document of a graph format that names a
 *   graph (JSON-LD `@graph` under an `@id`) instead of merging it into the one graph.
 * - Every failure of Rio itself becomes [RdfFormatException] (with the original as cause): parse errors, unsupported
 *   formats, I/O errors, and also unchecked exceptions Rio throws on input it does not handle (Rio 5.3 throws a
 *   NullPointerException on valid RDF 1.2 Turtle / TriG annotation syntax). Failures of Kastor's own code that
 *   receives the statements (a repository write, for example) propagate unchanged.
 * - Literals whose lexical form holds an unpaired UTF-16 surrogate (which Rio produces from numeric escapes of
 *   surrogate code points) are rejected with [RdfFormatException], as the Jena provider and the SPARQL JSON reader
 *   reject them; so are numeric and temporal literals longer than [LiteralValidation.MAX_NUMERIC_LEXICAL_LENGTH], as on Jena.
 * - JSON-LD contexts must be inline: a context (or `@import`) named by URL is never loaded, whatever its scheme -
 *   also not one on RDF4J's own whitelist of well-known contexts - and fails the parse with [RdfFormatException]
 *   (the same rule as the Jena provider's).
 * - **Blank node labels are scoped to the document, everywhere in it**: a label names one node of the parsed data
 *   whether it is written as a subject, an object or a graph name, or inside a triple term, and never a node of
 *   another parse (see [DocumentBlankNodes]).
 */
internal object Rdf4jFormatSupport {

    /** Prefix of the IRIs that replace blank-node graph names when a dataset is loaded into a repository. */
    const val SKOLEM_GRAPH_PREFIX = SkolemGraphs.SKOLEM_GRAPH_PREFIX

    /** `urn:kastor:skolem:<load>:<label>`, with every byte of [label] outside `[A-Za-z0-9._-]` percent-encoded. */
    fun skolemGraphName(load: String, label: String): String = SkolemGraphs.skolemGraphName(load, label)

    /** Formats RDF4J 5.3 really implements (RDF 1.1 syntaxes; no RDF 1.2 `-1.2` aliases). */
    val ADVERTISED_FORMATS = listOf(
        "TURTLE", "TTL",
        "JSON-LD", "JSONLD",
        "RDF/XML", "RDFXML", "XML",
        "N-TRIPLES", "NT", "NTRIPLES",
        "TRIG", "TRI-G",
        "N-QUADS", "NQUADS", "NQ",
    )

    /**
     * Convert a Kastor format string to an RDF4J [RDFFormat]. The RDF 1.2 alias spellings
     * (`TURTLE-1.2`, ...) are still accepted when named explicitly, but they are not advertised
     * because Rio does not implement the RDF 1.2 syntax suite.
     */
    private fun toRdf4jFormat(format: String): RDFFormat {
        val normalized = format.uppercase().trim()
        return when (normalized) {
            "TURTLE", "TTL", "TURTLE-1.2", "TURTLE12", "TURTLESTAR" -> RDFFormat.TURTLE
            "JSON-LD", "JSONLD", "JSON-LD-1.2", "JSONLD12" -> RDFFormat.JSONLD
            "RDF/XML", "RDFXML", "XML" -> RDFFormat.RDFXML
            "N-TRIPLES", "NT", "NTRIPLES", "N-TRIPLES-1.2", "NTRIPLES12" -> RDFFormat.NTRIPLES
            "TRIG", "TRI-G", "TRIG-1.2", "TRIG12", "TRIGSTAR" -> RDFFormat.TRIG
            "N-QUADS", "NQUADS", "NQ", "N-QUADS-1.2", "NQUADS12" -> RDFFormat.NQUADS
            else -> throw RdfFormatException.UnsupportedFormat(format, ADVERTISED_FORMATS)
        }
    }

    private fun graphFormat(format: String): RDFFormat {
        val rdf4jFormat = toRdf4jFormat(format)
        if (rdf4jFormat == RDFFormat.TRIG || rdf4jFormat == RDFFormat.NQUADS) {
            throw RdfFormatException.Generic(
                "Format '$format' is a quad (dataset) format; parsing it as a single graph would drop or merge " +
                    "named graphs. Use parseDataset(...) instead.",
                RdfErrorCode.FORMAT_PARSE_ERROR,
            )
        }
        return rdf4jFormat
    }

    /**
     * A Rio parser for one document that feeds [handle] its statements with document-scoped blank nodes (see
     * [DocumentBlankNodes]). Rio keeps the labels as written (`PRESERVE_BNODE_IDS`), and they are renamed here, so
     * that labels inside triple terms get the same treatment as the others.
     */
    internal fun parser(format: RDFFormat, handle: (Statement) -> Unit): org.eclipse.rdf4j.rio.RDFParser {
        val parser = Rio.createParser(format)
        parser.parserConfig.set(org.eclipse.rdf4j.rio.helpers.BasicParserSettings.PRESERVE_BNODE_IDS, true)
        Rdf4jParsingHelpers.hardenXmlParser(parser.parserConfig)
        // JSON-LD: never load a context named by URL (RDF4J's default loads the ones on its whitelist, unbounded).
        parser.parserConfig.set(org.eclipse.rdf4j.rio.jsonld.JSONLDSettings.DOCUMENT_LOADER, Rdf4jJsonLd.REFUSING_DOCUMENT_LOADER)
        // A warning of the JSON-LD processor goes with a statement it skips: an error instead (after Rdf4jJsonLd.checked).
        parser.parserConfig.set(org.eclipse.rdf4j.rio.jsonld.JSONLDSettings.EXCEPTION_ON_WARNING, true)
        val nodes = DocumentBlankNodes()
        parser.setRDFHandler(object : AbstractRDFHandler() {
            override fun handleStatement(statement: Statement) {
                try {
                    handle(nodes.statement(statement))
                } catch (e: RDFParseException) {
                    throw e // a term Kastor rejects (checkedTriples): an error of the input
                } catch (e: RuntimeException) {
                    throw HandlerFailure(e)
                }
            }
        })
        return parser
    }

    /**
     * A failure of Kastor's own statement handler (not of Rio), carried through the parser so that [formatErrors]
     * can tell it from Rio's own failures and rethrow it unchanged.
     */
    private class HandlerFailure(cause: RuntimeException) : RuntimeException(cause)

    /** Wraps a handler failure from non-Rio parsers (such as [Rdf4jJsonLd]) so [formatErrors] rethrows [cause] unchanged. */
    internal fun wrapHandlerFailure(cause: RuntimeException): RuntimeException = HandlerFailure(cause)

    /** The failure of the statement handler that [error] carries, or null when [error] is a failure of Rio. */
    private fun handlerFailure(error: Throwable): RuntimeException? =
        generateSequence(error) { it.cause }.take(16).filterIsInstance<HandlerFailure>().firstOrNull()?.cause as RuntimeException?

    /**
     * The message of [error], followed by the message of its root cause when that says more (Rio's JSON-LD parser
     * reports every failure as "Could not parse JSONLD" and keeps the reason in the cause).
     */
    private fun withRootCause(error: Throwable): String {
        val message = error.message.orEmpty()
        val root = generateSequence(error) { it.cause }.take(16).last().message
        return if (root.isNullOrBlank() || root in message) message else "$message ($root)"
    }

    /**
     * Maps the failures of Rio to [RdfFormatException], including unchecked exceptions Rio throws on input it does
     * not handle; a failure of the statement handler ([HandlerFailure]) and a Kastor [RdfException] propagate unchanged.
     */
    internal fun <T> formatErrors(what: String, block: () -> T): T = try {
        block()
    } catch (e: RdfException) { throw e } catch (e: RuntimeException) {
        handlerFailure(e)?.let { throw it }
        throw when (e) {
            is RDFParseException -> RdfFormatException.Generic("Failed to parse $what: ${withRootCause(e)}", RdfErrorCode.FORMAT_PARSE_ERROR, e)
            is UnsupportedRDFormatException -> RdfFormatException.Generic("Unsupported $what: ${e.message}", RdfErrorCode.FORMAT_PARSE_ERROR, e)
            else -> RdfFormatException.Generic(
                "Failed to parse $what: the RDF4J parser failed unexpectedly (${e.javaClass.name}: ${e.message})",
                RdfErrorCode.FORMAT_PARSE_ERROR, e,
            )
        }
    } catch (e: java.io.IOException) {
        throw RdfFormatException.Generic("Failed to read $what: ${e.message}", RdfErrorCode.FORMAT_PARSE_ERROR, e)
    }

    /**
     * How triple terms are written and read, in RDF 1.2 syntax in every format that has one (Rio 5.x implements
     * RDF-star, not RDF 1.2): Turtle and TriG through Rio's RDF-star writers and readers ([Rdf4jTripleTermSyntax]),
     * N-Triples and N-Quads with Kastor's own line writer and a translation for Rio's readers ([Rdf4jLineSyntax]).
     * RDF/XML and JSON-LD have no triple-term syntax in Rio 5.x: a triple term is refused ([TripleTermRefusal]), never
     * written as the `urn:rdf4j:triple:` IRI Rio would encode it as.
     */
    private val TURTLE_FAMILY = setOf(RDFFormat.TURTLE, RDFFormat.TRIG)
    private val LINE_FORMATS = setOf(RDFFormat.NTRIPLES, RDFFormat.NQUADS)

    /** The text a [writerFor] writer wrote, with RDF 1.2 triple-term syntax in the Turtle family. */
    private fun rdf12Text(format: RDFFormat, text: String): String =
        if (format in TURTLE_FAMILY) Rdf4jTripleTermSyntax.toRdf12(text) else text

    /**
     * [input] for Rio, with RDF 1.2 triple terms in the form Rio reads (see [TURTLE_FAMILY]).
     */
    internal fun rdf12Input(format: RDFFormat, input: InputStream, baseIri: String): InputStream = when (format) {
        in TURTLE_FAMILY -> Rdf4jTripleTermSyntax.fromRdf12(input)
        in LINE_FORMATS -> Rdf4jLineSyntax.fromRdf12(input)
        else -> input
    }

    /**
     * Parses [input] in [format] and delivers document-scoped statements to [handle]. JSON-LD uses single-pass
     * Titanium expansion ([Rdf4jJsonLd.parseToHandler]); other formats delegate to Rio's [parser].
     */
    internal fun parseInput(format: RDFFormat, input: InputStream, baseIri: String, handle: (Statement) -> Unit) {
        if (format == RDFFormat.JSONLD) {
            Rdf4jJsonLd.parseToHandler(input, baseIri, handle)
        } else {
            parser(format, handle).parse(rdf12Input(format, input, baseIri), baseIri)
        }
    }

    /** Refuses a statement with a triple term in a format without triple-term syntax (RDF/XML, JSON-LD). */
    private class TripleTermRefusal(private val format: RDFFormat, delegate: RDFHandler) : RDFHandlerWrapper(delegate) {
        override fun handleStatement(statement: Statement) {
            if (statement.`object` is org.eclipse.rdf4j.model.Triple || statement.subject is org.eclipse.rdf4j.model.Triple) {
                throw RdfFormatException.Generic(
                    "${format.name} cannot hold an RDF 1.2 triple term: RDF4J 5.x has no ${format.name} syntax for " +
                        "triple terms. Serialize as Turtle, TriG, N-Triples or N-Quads.",
                    RdfErrorCode.FORMAT_SERIALIZATION_ERROR,
                )
            }
            super.handleStatement(statement)
        }
    }

    private fun writerFor(format: RDFFormat, writer: StringWriter, options: SerializationOptions): RDFHandler {
        // Base declarations are only emitted for formats that have one (Turtle / TriG), matching Jena.
        val base = options.baseUri?.takeIf { format == RDFFormat.TURTLE || format == RDFFormat.TRIG }
        val target: RDFHandler = if (format in LINE_FORMATS) {
            Rdf4jLineSyntax.Writer(writer, quads = format == RDFFormat.NQUADS)
        } else {
            // Turtle / TriG: RDF-star writers (`<< s p o >>`, turned into RDF 1.2 `<<( s p o )>>` by rdf12Text).
            val writerFormat = when (format) { RDFFormat.TURTLE -> RDFFormat.TURTLESTAR; RDFFormat.TRIG -> RDFFormat.TRIGSTAR; else -> format }
            val rioWriter = if (base != null) Rio.createWriter(writerFormat, writer, base) else Rio.createWriter(writerFormat, writer)
            rioWriter.writerConfig.set(org.eclipse.rdf4j.rio.helpers.BasicWriterSettings.PRETTY_PRINT, options.prettyPrint)
            if (format in TURTLE_FAMILY) rioWriter.writerConfig.set(org.eclipse.rdf4j.rio.helpers.BasicWriterSettings.ENCODE_RDF_STAR, false)
            // Rio's Turtle / TriG writers write numbers and booleans bare by default, in their canonical form ("+1", "01"
            // and "1"^^xsd:boolean as 1, 1 and true): another literal. Written quoted, every lexical form is kept.
            rioWriter.writerConfig.set(org.eclipse.rdf4j.rio.turtle.TurtleWriterSettings.ABBREVIATE_NUMBERS, false)
            if (format in TURTLE_FAMILY) rioWriter else TripleTermRefusal(format, rioWriter)
        }
        val suppressPrefixes = format in TURTLE_FAMILY && !options.useAbbreviatedSyntax
        return object : RDFHandlerWrapper(target) {
            override fun startRDF() {
                super.startRDF()
                if (!suppressPrefixes) options.prefixMappings.forEach { (prefix, uri) -> super.handleNamespace(prefix, uri) }
            }

            override fun handleNamespace(prefix: String, uri: String) {
                if (!suppressPrefixes) super.handleNamespace(prefix, uri)
            }

            // One label per blank node, inside and outside a triple term, whatever the writer (see WriterLabels).
            override fun handleStatement(statement: Statement) = super.handleStatement(WriterLabels.statement(statement))
        }
    }

    /**
     * Serialize a Kastor RdfGraph to a string using RDF4J, honouring prefixes and base from [options].
     *
     * Blank nodes are written under labels that are the same inside and outside a triple term (an id of ASCII letters
     * and digits as it is, any other id escaped, see [WriterLabels]), so that [parseGraph] reads a blank node that
     * occurs in both places back as one node.
     */
    fun serializeGraph(graph: RdfGraph, format: String, options: SerializationOptions = SerializationOptions.DEFAULT): String {
        val rdf4jFormat = toRdf4jFormat(format)
        val model = LinkedHashModel()
        graph.getTriples().forEach { triple ->
            model.add(
                Rdf4jTerms.toRdf4jResource(triple.subject),
                Rdf4jTerms.toRdf4jIri(triple.predicate),
                Rdf4jTerms.toRdf4jValue(triple.obj),
            )
        }
        val writer = StringWriter()
        Rio.write(model as Iterable<Statement>, writerFor(rdf4jFormat, writer, options))
        return rdf12Text(rdf4jFormat, writer.toString())
    }

    /**
     * Parse RDF data from an input stream into a Kastor graph using RDF4J (no base IRI).
     */
    fun parseGraph(inputStream: InputStream, format: String): MutableRdfGraph = parseGraph(inputStream, format, "")

    /**
     * Parse RDF data into a graph using an explicit base IRI.
     *
     * @param baseIri base used to resolve relative IRIs in the source; empty means "no base"
     *   (relative IRIs are then a parse error).
     */
    fun parseGraph(inputStream: InputStream, format: String, baseIri: String): MutableRdfGraph {
        val rdf4jFormat = graphFormat(format)
        val triples = mutableListOf<RdfTriple>()
        val seen = HashSet<org.eclipse.rdf4j.model.Triple>()
        formatErrors("$format data") {
            parseInput(rdf4jFormat, inputStream, baseIri) { statement -> triples.addAll(checkedTriples(graphStatement(format, statement), seen)) }
        }
        return com.geoknoesis.kastor.rdf.provider.MemoryGraph(triples)
    }

    /**
     * [statement] of a graph parse; a statement in a named graph (JSON-LD `@graph` under an `@id`) is a parse error
     * instead of being merged into the one graph, as the Jena provider does.
     */
    internal fun graphStatement(format: String, statement: Statement): Statement {
        val graph = statement.context ?: return statement
        throw RDFParseException(
            "the $format document holds statements in the named graph " +
                "${if (graph.isIRI) "<${graph.stringValue()}>" else graph.toString()}; parsing it as a single graph " +
                "would merge them into it. Use parseDataset(...) to keep the named graphs.",
        )
    }

    /**
     * Converts and validates a parsed statement; terms Kastor cannot represent become Rio parse errors.
     * Rio reads RDF 1.2 reified-triple syntax (`<< s p o >> :q :z`, annotations) as RDF-star quoted-triple
     * subjects; those map to the RDF 1.2 reified form (see [Rdf4jTerms.triplesOf]), with each `rdf:reifies`
     * triple emitted once per [seen] set.
     */
    internal fun checkedTriples(statement: Statement, seen: MutableSet<org.eclipse.rdf4j.model.Triple>?): List<RdfTriple> = try {
        Rdf4jTerms.triplesOf(statement, seen).onEach { Rdf4jTerms.requireWellFormed(it.obj); Rdf4jLiteralChecks.requireValid(it) }
    } catch (e: IllegalArgumentException) {
        throw RDFParseException("Invalid RDF term: ${e.message}").also { it.initCause(e) }
    }

    /**
     * Opens a streaming parse: Rio runs on a daemon thread and hands triples over through a bounded
     * queue, so memory stays constant regardless of document size. Closing the stream stops the
     * parser and closes [inputStream].
     */
    fun openTripleStream(inputStream: InputStream, format: String, baseIri: String? = null): TripleStream =
        openTripleStream(inputStream, format, baseIri, hooks = StreamHooks.NONE)

    /**
     * What a test observes of the producer of a triple stream, instead of looking for its thread among the threads of
     * the JVM or polling for its progress.
     *
     * @property producerCreated told the producer thread of the stream, before it is started.
     * @property queueFull called on the producer thread each time it has a triple the full queue does not take: the
     *   producer reads no further input until the consumer takes a triple (or the stream is closed).
     */
    internal class StreamHooks(val producerCreated: (Thread) -> Unit = {}, val queueFull: () -> Unit = {}) {
        companion object {
            val NONE = StreamHooks()
        }
    }

    /**
     * [openTripleStream] with an injectable cleanup registrar, so tests can run the cleanup of an abandoned stream
     * deterministically instead of waiting for garbage collection, and with [hooks] to observe its producer.
     */
    internal fun openTripleStream(
        inputStream: InputStream,
        format: String,
        baseIri: String?,
        registerCleanup: (Any, Runnable) -> java.lang.ref.Cleaner.Cleanable = { stream, action -> Rdf4jTripleStream.CLEANER.register(stream, action) },
        hooks: StreamHooks = StreamHooks.NONE,
    ): TripleStream {
        val rdf4jFormat = graphFormat(format)
        return Rdf4jTripleStream(inputStream, rdf4jFormat, format, baseIri ?: "", registerCleanup, hooks)
    }

    /**
     * Serialize a Kastor RdfRepository (dataset) to a string using RDF4J, honouring prefixes and base.
     *
     * Every graph is written as the graph API returns it (the view [serializeGraph] writes for one graph), so that
     * parsing the document gives graphs isomorphic to the original ones: a statement with an RDF-star subject is
     * written in its RDF 1.2 reified form (the reifier blank node `_:r` as subject, plus `_:r rdf:reifies <<( s p o )>>`),
     * and each `rdf:reifies` triple is written once per graph, whether it is stored (an explicit one), implied by a
     * statement about the quoted triple, or both. (Writing the stored statements as they are would write the quoted
     * triple as a subject **and** the stored `_:r rdf:reifies` statement; a parser gives that blank node a new label,
     * and the graph read back would have two reifiers for one triple.)
     *
     * Statements are streamed from the store, graph by graph (the default graph first); only the `rdf:reifies` triples
     * of the graph being written are remembered. Statements without a quoted-triple subject are written as stored.
     * Explicit statements only are written, also for an inference repository. Blank-node contexts of a wrapped store
     * are written with their blank graph label ([parseDataset] skolemizes it).
     *
     * A blank node that occurs inside a triple term **and** outside of it (for example the reifier of an annotation on
     * an annotated triple) stays one node when the document is parsed by [parseDataset] / [parseGraph]: a triple term
     * is written in RDF 1.2 syntax with the labels of the blank nodes inside it ([Rdf4jTripleTermSyntax],
     * [Rdf4jLineSyntax]), every blank node is
     * written under a label no Rio writer changes ([WriterLabels]), and the parsers of this object give a label the
     * same node inside and outside a triple term ([DocumentBlankNodes]). This holds for [serializeGraph] too. (Rio's
     * own parsers, used directly, keep the labels inside a triple term as written.)
     *
     * @throws IllegalArgumentException when a statement with a quoted-triple subject holds a term Kastor cannot
     *   represent and the repository's reads are strict (lenient repositories skip it with a warning, as graph reads do).
     */
    fun serializeDataset(repository: RdfRepository, format: String, options: SerializationOptions = SerializationOptions.DEFAULT): String {
        val rdf4jFormat = toRdf4jFormat(format)
        val rdf4jRepo = repository as? Rdf4jRepository
        if (rdf4jRepo == null) {
            // Generic RdfRepository fallback (e.g. MemoryRepository or foreign provider)
            val writer = StringWriter()
            try {
                val handler = writerFor(rdf4jFormat, writer, options)
                handler.startRDF()
                val vf = org.eclipse.rdf4j.model.impl.SimpleValueFactory.getInstance()
                val defaultReifies = HashSet<RdfTriple>()
                repository.defaultGraph.getTriplesSequence().forEach { triple ->
                    val stmt = vf.createStatement(
                        Rdf4jTerms.toRdf4jResource(triple.subject),
                        Rdf4jTerms.toRdf4jIri(triple.predicate),
                        Rdf4jTerms.toRdf4jValue(triple.obj),
                    )
                    writeView(stmt, null, defaultReifies, handler)
                }
                for (graphIri in repository.listGraphs()) {
                    val ctx = vf.createIRI(graphIri.value)
                    val namedReifies = HashSet<RdfTriple>()
                    repository.getGraph(graphIri).getTriplesSequence().forEach { triple ->
                        val stmt = vf.createStatement(
                            Rdf4jTerms.toRdf4jResource(triple.subject),
                            Rdf4jTerms.toRdf4jIri(triple.predicate),
                            Rdf4jTerms.toRdf4jValue(triple.obj),
                            ctx,
                        )
                        writeView(stmt, ctx, namedReifies, handler)
                    }
                }
                handler.endRDF()
                return rdf12Text(rdf4jFormat, writer.toString())
            } catch (e: org.eclipse.rdf4j.rio.RDFHandlerException) {
                throw RdfFormatException.Generic("Failed to serialize dataset: ${e.message}", RdfErrorCode.FORMAT_SERIALIZATION_ERROR, e)
            }
        }

        return rdf4jRepo.withConnection { connection ->
            val writer = StringWriter()
            try {
                val handler = writerFor(rdf4jFormat, writer, options)
                handler.startRDF()
                connection.namespaces.use { namespaces -> namespaces.forEach { handler.handleNamespace(it.prefix, it.name) } }
                val contexts = ArrayList<org.eclipse.rdf4j.model.Resource?>()
                contexts.add(null)
                connection.contextIDs.use { ids -> ids.forEach { contexts.add(it) } }
                var skipped = 0
                for (context in contexts) {
                    val reifies = HashSet<RdfTriple>()
                    connection.getStatements(null, null, null, false, context).use { statements ->
                        for (statement in statements) {
                            try {
                                writeView(statement, context, reifies, handler)
                            } catch (e: IllegalArgumentException) {
                                if (!rdf4jRepo.lenientRead) throw e
                                if (skipped++ == 0) LOG.warn("Skipping RDF4J statement(s) that are not valid RDF terms for Kastor; first: {} ({})", statement, e.message)
                            }
                        }
                    }
                }
                handler.endRDF()
                rdf12Text(rdf4jFormat, writer.toString())
            } catch (e: org.eclipse.rdf4j.rio.RDFHandlerException) {
                throw RdfFormatException.Generic("Failed to serialize dataset: ${e.message}", RdfErrorCode.FORMAT_SERIALIZATION_ERROR, e)
            }
        }
    }

    /** Writes [statement] of the graph [context] as the graph API reads it; [reifies] holds the `rdf:reifies` triples written. */
    private fun writeView(
        statement: Statement,
        context: org.eclipse.rdf4j.model.Resource?,
        reifies: MutableSet<RdfTriple>,
        handler: RDFHandler,
    ) {
        val reifiesIri = com.geoknoesis.kastor.rdf.vocab.RDF.reifies
        if (!Rdf4jTerms.hasQuotedSubject(statement)) {
            // Written as stored. A stored `_:r rdf:reifies <<( s p o )>>` may also be implied by another statement.
            val explicitReifies = statement.`object` is org.eclipse.rdf4j.model.Triple && statement.predicate.stringValue() == reifiesIri.value
            if (!explicitReifies || reifies.add(Rdf4jTerms.triplesOf(statement).first())) handler.handleStatement(statement)
            return
        }
        val valueFactory = org.eclipse.rdf4j.model.impl.SimpleValueFactory.getInstance()
        for (triple in Rdf4jTerms.triplesOf(statement)) {
            if (triple.predicate == reifiesIri && triple.obj is TripleTerm && !reifies.add(triple)) continue
            val subject = Rdf4jTerms.toRdf4jResource(triple.subject)
            val predicate = Rdf4jTerms.toRdf4jIri(triple.predicate)
            val obj = Rdf4jTerms.toRdf4jValue(triple.obj)
            handler.handleStatement(
                if (context == null) valueFactory.createStatement(subject, predicate, obj) else valueFactory.createStatement(subject, predicate, obj, context),
            )
        }
    }

    private val LOG: org.slf4j.Logger = org.slf4j.LoggerFactory.getLogger(Rdf4jFormatSupport::class.java)

    /**
     * Parse RDF dataset data from an input stream into a Kastor repository using RDF4J (no base IRI).
     * Blank-node graph names are skolemized, see the overload with a base IRI.
     */
    fun parseDataset(repository: RdfRepository, inputStream: InputStream, format: String) {
        parseDataset(repository, inputStream, format, "")
    }

    /**
     * Parse a dataset using an explicit base IRI.
     *
     * **Blank-node graph names are skolemized** (TriG `_:g { }` or `[] { }`, an N-Quads graph label `_:g`), like the
     * Jena provider does: Kastor repositories name graphs by [Iri], so a blank-node context would be stored but
     * unreachable through `listGraphs` / `getGraph`. A blank graph name becomes
     * `urn:kastor:skolem:<load>:<blank node id>` ([skolemGraphName]), the same form the Jena provider uses, with one
     * random `<load>` id (32 hex digits) per call: the same label within a document names the same graph, and
     * separate loads never share a skolem graph (blank nodes are scoped to the document). Only the graph name is
     * replaced; the same blank node used as a subject or object inside the data stays a blank node, and the id in
     * the graph name is its [org.eclipse.rdf4j.model.BNode.getID]. The mapping is stateless.
     *
     * Blank node labels are scoped to the document, also inside triple terms (see [DocumentBlankNodes]).
     */
    internal fun parseStatements(format: String, rdf4jFormat: RDFFormat, inputStream: InputStream, baseIri: String, handle: (Statement) -> Unit) {
        formatErrors("$format dataset") { parseInput(rdf4jFormat, inputStream, baseIri, handle) }
    }

    fun parseDataset(
        repository: RdfRepository,
        inputStream: InputStream,
        format: String,
        baseIri: String,
    ) {
        val rdf4jFormat = toRdf4jFormat(format)
        val rdf4jRepo = repository as? Rdf4jRepository
        if (rdf4jRepo == null) {
            Rdf4jParsingHelpers.parseForeignDataset(repository, inputStream, format, rdf4jFormat, baseIri)
            return
        }

        rdf4jRepo.withWriteConnection { connection ->
            // withWriteConnection runs inside a transaction (joining an outer transaction { } on this
            // thread), so a parse failure mid-stream rolls back instead of leaving partial data.
            formatErrors("$format dataset") {
                val load = java.util.UUID.randomUUID().toString().replace("-", "")
                parseInput(rdf4jFormat, inputStream, baseIri) { statement ->
                    checkedTriples(statement, null)
                    rdf4jRepo.noteQuotedWrite(Rdf4jTerms.quotedLevel(statement.subject, statement.`object`))
                    if (statement.`object` is org.eclipse.rdf4j.model.Triple) rdf4jRepo.noteTripleValue()
                    rdf4jRepo.noteWrittenValue(statement.subject)
                    rdf4jRepo.noteWrittenValue(statement.`object`)
                    val context = when (val name = statement.context) {
                        is org.eclipse.rdf4j.model.BNode -> connection.valueFactory.createIRI(skolemGraphName(load, name.id))
                        else -> name
                    }
                    if (context != null) {
                        connection.add(statement.subject, statement.predicate, statement.`object`, context)
                    } else {
                        connection.add(statement.subject, statement.predicate, statement.`object`)
                    }
                }
            }
        }
    }
}
