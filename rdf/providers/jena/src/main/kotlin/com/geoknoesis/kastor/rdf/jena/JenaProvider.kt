// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.jena

import com.geoknoesis.kastor.rdf.*
import org.apache.jena.irix.IRIxResolver
import org.apache.jena.riot.Lang
import org.apache.jena.riot.RDFLanguages
import org.apache.jena.riot.RDFParser
import org.apache.jena.riot.RDFParserBuilder
import org.apache.jena.riot.RiotException

/**
 * Jena provider implementation for the RDF API.
 *
 * **Parsing contract** (shared with the RDF4J provider):
 * - Input streams are handed to the Jena parser directly (no intermediate String copy), so the
 *   document's declared encoding (e.g. RDF/XML `encoding="ISO-8859-1"`) is honoured.
 * - Without a base IRI, relative IRI references are a parse error (no implicit `file:` base), in every format.
 *   With a base IRI they resolve against it.
 * - A JSON-LD document is refused when its conversion to RDF would drop a statement: JSON-LD's toRdf algorithm skips
 *   the statements with a term that is not an absolute IRI (a relative reference left unresolved, also by an
 *   in-document `"@base": null`; a malformed IRI) and the values with an ill-formed language tag, with only a logged
 *   warning ([JenaJsonLd.parseToStream]).
 * - [parseGraph] rejects quad formats (TriG, N-Quads) with [RdfFormatException]: parsing them as a
 *   single graph would silently drop or merge named graphs. Use [parseDataset] instead. A graph format whose
 *   document names a graph (JSON-LD `@graph` under an `@id`) fails the graph parses ([parseGraph],
 *   [openTripleStream], [parseStreaming], [JenaBridge.fromString] / `fromFile` / `fromUrl`) with
 *   [RdfFormatException] too, instead of Jena's default of dropping the named graph with a logged warning.
 * - Syntax errors surface as [RdfFormatException].
 * - JSON-LD contexts must be inline: a context (or `@import`) named by URL is never loaded, whatever its scheme,
 *   and fails the parse with [RdfFormatException] (see [JenaParsing.noRemoteDocuments]).
 * - [parseDataset] **skolemizes blank-node graph names** (TriG `_:g { }`, an N-Quads graph label `_:g`) on
 *   every load path: Kastor repositories name graphs by IRI only, so a blank graph name becomes the IRI
 *   `urn:kastor:skolem:<load>:<blank node id>` ([JenaParsing.SKOLEM_GRAPH_PREFIX]), where `<load>` is a random
 *   128-bit id (32 hex digits) drawn once per `parseDataset` call and `<blank node id>` is the id the parser gave
 *   the blank node (percent-encoded where needed). The graph is then listed by `listGraphs()` and readable with
 *   `getGraph(...)`. Consequences:
 *   - The name is a function of the load and the blank node alone: the same label within a document names the
 *     same graph, and nothing is remembered per graph name, so memory stays constant even for N-Quads input with
 *     one blank graph per statement.
 *   - **Loading the same document again creates new graphs** (blank nodes are scoped to one document, so two loads
 *     never share a skolem graph); the earlier graphs stay until they are removed.
 *   - **A blank node used both as a graph name and inside triples** stays a blank node in the triples and is
 *     skolemized only as the graph name. Rewriting the triple occurrences too would need a second pass (while
 *     streaming, a blank node seen in a triple may only later turn out to name a graph) or would turn every blank
 *     node of the document into an IRI. The link is not lost: the term's [BlankNode.id] is the `<blank node id>`
 *     part of the graph name (the public function [blankNodeIdOfSkolemGraph] recovers it).
 */
public class JenaProvider : RdfProvider {

    public override val id: String = "jena"
    public override val name: String = "Jena Repository"
    public override val version: String = org.apache.jena.Jena.VERSION

    public override fun variants(): List<RdfVariant> {
        return listOf(
            RdfVariant("memory", "In-memory store"),
            RdfVariant("memory-inference", "In-memory store with inference"),
            RdfVariant("tdb2", "TDB2 persistent store"),
            RdfVariant("tdb2-inference", "TDB2 store with inference")
        )
    }

    public override fun createRepository(variantId: String, config: RdfConfig): RdfRepository {
        return when (variantId) {
            "memory" -> JenaRepository.MemoryRepository()
            "memory-inference" -> JenaRepository.MemoryRepositoryWithInference(viewIdleTimeout(config), closeTimeout(config), closeGrace(config))
            "tdb2" -> {
                val location = config.options["location"] ?: "data"
                JenaRepository.Tdb2Repository(location)
            }
            "tdb2-inference" -> {
                val location = config.options["location"] ?: "data"
                JenaRepository.Tdb2RepositoryWithInference(location, viewIdleTimeout(config), closeTimeout(config), closeGrace(config))
            }
            else -> throw IllegalArgumentException("Unsupported Jena repository variant: $variantId")
        }
    }

    /**
     * Idle timeout of inference views: option `viewIdleTimeoutMillis` (a positive number of milliseconds), default
     * [JenaRepository.DEFAULT_VIEW_IDLE_TIMEOUT].
     */
    private fun viewIdleTimeout(config: RdfConfig): java.time.Duration {
        val raw = config.options["viewIdleTimeoutMillis"] ?: return JenaRepository.DEFAULT_VIEW_IDLE_TIMEOUT
        val millis = requireNotNull(raw.trim().toLongOrNull()?.takeIf { it > 0 }) {
            "viewIdleTimeoutMillis must be a positive number of milliseconds, got '$raw'"
        }
        return java.time.Duration.ofMillis(millis)
    }

    /**
     * How long `close()` waits for readers that still hold an inference view: option `closeTimeoutMillis` (a number of
     * milliseconds, 0 or more), default [JenaRepository.DEFAULT_CLOSE_TIMEOUT].
     */
    private fun closeTimeout(config: RdfConfig): java.time.Duration =
        nonNegativeMillis(config, "closeTimeoutMillis") ?: JenaRepository.DEFAULT_CLOSE_TIMEOUT

    /**
     * How long `close()` then waits for the workers of the views it stopped: option `closeGraceMillis` (a number of
     * milliseconds, 0 or more), default [JenaRepository.DEFAULT_CLOSE_GRACE].
     */
    private fun closeGrace(config: RdfConfig): java.time.Duration =
        nonNegativeMillis(config, "closeGraceMillis") ?: JenaRepository.DEFAULT_CLOSE_GRACE

    private fun nonNegativeMillis(config: RdfConfig, option: String): java.time.Duration? {
        val raw = config.options[option] ?: return null
        val millis = requireNotNull(raw.trim().toLongOrNull()?.takeIf { it >= 0 }) {
            "$option must be a number of milliseconds (0 or more), got '$raw'"
        }
        return java.time.Duration.ofMillis(millis)
    }

    public override fun getCapabilities(variantId: String?): ProviderCapabilities {
        return ProviderCapabilities(
            rdfVersion = "1.2",
            supportsTripleTerms = true,
            supportsInference = variantId?.endsWith("-inference") == true,
            supportsTransactions = true,
            supportsNamedGraphs = true,
            supportsUpdates = true,
            supportsRdfStar = true,
            // Jena models rdf:dirLangString natively (NodeFactory.createLiteralDirLang).
            supportsBaseDirection = true,
            maxMemoryUsage = Long.MAX_VALUE,
            sparqlVersion = "1.2",
            supportsPropertyPaths = true,
            supportsAggregation = true,
            supportsSubSelect = true,
            supportsVersionDeclaration = true,
            // generateServiceDescription is not implemented by this provider.
            supportsServiceDescription = false,
            supportedInputFormats = JenaParsing.FORMATS,
            supportedOutputFormats = JenaParsing.FORMATS // Jena supports same formats for input and output
        )
    }

    /** Preferred over RDF4J (40) and the in-core memory store (-100) when several providers support a format. */
    public override val priority: Int = 50

    public override fun serializeGraph(graph: RdfGraph, format: String, options: SerializationOptions): String {
        return JenaBridge.toString(graph, format, options)
    }

    public override fun serializeDataset(repository: RdfRepository, format: String, options: SerializationOptions): String {
        val jenaRepo = repository as? JenaRepository
        if (jenaRepo != null) {
            // Serialize the same view that graph reads expose (including inferences for inference variants).
            return jenaRepo.withRead { JenaBridge.serializeDataset(jenaRepo.queryDataset(), format, options) }
        }
        // Generic RdfRepository fallback (e.g. MemoryRepository or foreign provider): materialize into a transient Jena dataset.
        val transient = org.apache.jena.query.DatasetFactory.createTxnMem()
        try {
            val defaultModel = transient.defaultModel
            repository.defaultGraph.getTriplesSequence().forEach { defaultModel.graph.add(JenaTerms.toJenaTriple(it)) }
            for (graphIri in repository.listGraphs()) {
                val named = transient.getNamedModel(graphIri.value)
                repository.getGraph(graphIri).getTriplesSequence().forEach { named.graph.add(JenaTerms.toJenaTriple(it)) }
            }
            return JenaBridge.serializeDataset(transient, format, options)
        } finally {
            transient.close()
        }
    }

    public override fun parseGraph(inputStream: java.io.InputStream, format: String): MutableRdfGraph =
        parseGraph(inputStream, format, null)

    public override fun parseGraph(
        inputStream: java.io.InputStream,
        format: String,
        baseIri: String?,
    ): MutableRdfGraph {
        val lang = JenaParsing.graphLang(format)
        val model = org.apache.jena.rdf.model.ModelFactory.createDefaultModel()
        try {
            JenaParsing.parseWithFormatErrors(format) { JenaParsing.parseStream(inputStream, lang, baseIri, JenaGraphParsing.validatingGraph(format, model.graph)) }
        } catch (failure: Throwable) {
            model.close()
            throw failure
        }
        // Parsed data is already validated: keep strict reads.
        return JenaGraph(model)
    }

    /** Compatibility API is eager so abandoning an ordinary Sequence cannot leak a producer. */
    public override fun parseStreaming(inputStream: java.io.InputStream, format: String): Sequence<RdfTriple> =
        parseStreamingWithBase(inputStream, format, null)

    public override fun openTripleStream(inputStream: java.io.InputStream, format: String): TripleStream =
        openTripleStreamWithBase(inputStream, format, null)

    public override fun parseStreaming(inputStream: java.io.InputStream, format: String, baseIri: String?): Sequence<RdfTriple> =
        parseStreamingWithBase(inputStream, format, baseIri)

    public override fun openTripleStream(inputStream: java.io.InputStream, format: String, baseIri: String?): TripleStream =
        openTripleStreamWithBase(inputStream, format, baseIri)

    /**
     * Eager compatibility parse with a base IRI; the caller's stream is not closed.
     * Implementation target for the core `parseStreaming(inputStream, format, baseIri)` provider method.
     */
    internal fun parseStreamingWithBase(inputStream: java.io.InputStream, format: String, baseIri: String?): Sequence<RdfTriple> =
        openTripleStreamWithBase(object : java.io.FilterInputStream(inputStream) { override fun close() = Unit }, format, baseIri)
            .use { it.toList().asSequence() }

    /**
     * Lazy streaming parse resolving relative IRIs against [baseIri] (`null`: relative IRIs are a parse error).
     * Jena parses on a background thread; read-ahead is bounded to [STREAM_CHUNK_SIZE] x [STREAM_QUEUE_SIZE] triples.
     * Implementation target for the core `openTripleStream(inputStream, format, baseIri)` provider method.
     */
    internal fun openTripleStreamWithBase(inputStream: java.io.InputStream, format: String, baseIri: String?): TripleStream =
        openTripleStreamWithBase(inputStream, format, baseIri, STREAM_CLEANER::register)

    /**
     * [openTripleStreamWithBase] with an injectable cleanup registrar, so tests can trigger the cleanup of an
     * abandoned stream deterministically instead of waiting for garbage collection.
     */
    internal fun openTripleStreamWithBase(
        inputStream: java.io.InputStream,
        format: String,
        baseIri: String?,
        registerCleanup: (Any, Runnable) -> java.lang.ref.Cleaner.Cleanable,
    ): TripleStream {
        val lang = JenaParsing.graphLang(format)
        if (lang == Lang.JSONLD) {
            val collected = ArrayList<org.apache.jena.graph.Triple>()
            val sink = JenaParsing.validating(object : org.apache.jena.riot.system.StreamRDFBase() {
                override fun triple(triple: org.apache.jena.graph.Triple) { collected.add(triple) }
                override fun quad(quad: org.apache.jena.sparql.core.Quad) {
                    if (!quad.isDefaultGraph) throw JenaGraphParsing.refuseNamedGraph(format, quad.graph)
                    collected.add(quad.asTriple())
                }
            })
            JenaParsing.parseWithFormatErrors(format) { JenaJsonLd.parseToStream(inputStream, baseIri, sink) }
            val iter = collected.iterator()
            val parser = object : org.apache.jena.atlas.iterator.IteratorCloseable<org.apache.jena.graph.Triple> {
                override fun hasNext() = iter.hasNext()
                override fun next(): org.apache.jena.graph.Triple = iter.next()
                override fun remove() = throw UnsupportedOperationException("remove")
                override fun close() = Unit
            }
            return JenaTripleStream(StreamResources(inputStream, parser), format, registerCleanup)
        }
        // Elements, not asyncParseTriples(): that one silently drops quads, so a named graph would vanish.
        val builder = JenaParsing.parseWithFormatErrors(format) { JenaParsing.parser(inputStream, lang, baseIri) }
        val elements = org.apache.jena.riot.system.AsyncParser.of(builder)
            .setChunkSize(STREAM_CHUNK_SIZE)
            .setQueueSize(STREAM_QUEUE_SIZE)
            .streamElements()
        val triples = elements.map { JenaGraphParsing.graphTripleOf(format, it) }.filter { it != null }.iterator()
        val parser = object : org.apache.jena.atlas.iterator.IteratorCloseable<org.apache.jena.graph.Triple> {
            override fun hasNext() = triples.hasNext()
            override fun next(): org.apache.jena.graph.Triple = triples.next()!!
            override fun remove() = throw UnsupportedOperationException("remove")
            override fun close() = elements.close()
        }
        return JenaTripleStream(StreamResources(inputStream, parser), format, registerCleanup)
    }

    /**
     * What an open stream holds: the caller's input and Jena's background parser (thread `AsyncParser`, blocked on a
     * bounded queue while nobody reads). Closing it stops and joins that thread. It must never reference the
     * [JenaTripleStream] itself, so an abandoned stream stays collectable and its cleaner can run.
     */
    internal class StreamResources(
        private val input: java.io.InputStream,
        val parser: org.apache.jena.atlas.iterator.IteratorCloseable<org.apache.jena.graph.Triple>,
    ) : Runnable {
        @Volatile var closed = false
            private set

        override fun run() {
            if (closed) return
            closed = true
            try { input.close() } catch (_: java.io.IOException) { } finally { parser.close() }
        }
    }

    /**
     * Lazy Jena triple stream. [close] stops the parser thread and closes the input; a stream abandoned without
     * [close] is closed by a [java.lang.ref.Cleaner] once it becomes unreachable, so its parser thread cannot stay
     * blocked forever.
     */
    internal class JenaTripleStream(
        internal val resources: StreamResources,
        private val format: String,
        registerCleanup: (Any, Runnable) -> java.lang.ref.Cleaner.Cleanable,
    ) : TripleStream {
        private val cleanable = registerCleanup(this, resources)
        private val knownIris = HashSet<String>()
        private val rows = Sequence {
            object : Iterator<RdfTriple> {
                override fun hasNext(): Boolean {
                    check(!resources.closed) { "Triple stream is closed" }
                    return JenaParsing.parseWithFormatErrors(format) { resources.parser.hasNext() }
                }
                override fun next(): RdfTriple {
                    check(!resources.closed) { "Triple stream is closed" }
                    return JenaTerms.fromJenaTriple(JenaParsing.parseWithFormatErrors(format) { resources.parser.next().also { JenaParsing.validateTriple(it, knownIris) } })
                }
            }
        }.constrainOnce()

        override fun iterator(): Iterator<RdfTriple> {
            check(!resources.closed) { "Triple stream is closed" }
            return rows.iterator()
        }

        override fun close() = cleanable.clean()
    }

    /**
     * Parses a dataset into [repository].
     *
     * - Jena repositories: streamed straight into one write transaction on the store (joining an enclosing transaction).
     * - Other repositories that support transactions: streamed in batches of [DATASET_BATCH_SIZE] triples per graph
     *   into one `transaction { }` of the target, so memory stays bounded and a parse failure rolls the load back.
     * - Repositories without transactions: parsed completely first, so a syntax error never leaves partial data.
     *
     * Every path skolemizes blank-node graph names the same way (see the class documentation).
     */
    public override fun parseDataset(repository: RdfRepository, inputStream: java.io.InputStream, format: String, baseIri: String?) {
        val lang = RDFLanguages.nameToLang(JenaBridge.normalizeJenaLang(format))
            ?: throw RdfFormatException.UnsupportedFormat(format, JenaParsing.FORMATS)
        val jena = repository as? JenaRepository
        if (jena != null) {
            // Stream straight into one write transaction on the store (joining an enclosing transaction):
            // no intermediate copy of the dataset, and a parse failure rolls the whole load back.
            // (withWrite, not transaction: the parser writes to the store directly, to whatever graphs the input names.)
            jena.withWrite {
                JenaParsing.parseWithFormatErrors(format) {
                    JenaParsing.parseStream(
                        inputStream,
                        lang,
                        baseIri,
                        JenaParsing.validatingDataset(org.apache.jena.riot.system.StreamRDFLib.dataset(jena.getJenaDataset().asDatasetGraph())),
                    )
                }
            }
            return
        }
        if (repository.getCapabilities().supportsTransactions) {
            repository.transaction {
                val sink = BatchingDatasetSink(this)
                JenaParsing.parseWithFormatErrors(format) { JenaParsing.parseStream(inputStream, lang, baseIri, JenaParsing.validatingDataset(sink)) }
                sink.flushAll()
            }
            return
        }
        // Repositories without transactions: parse fully first, so a syntax error never leaves partial data behind.
        val parsed = org.apache.jena.query.DatasetFactory.create()
        try {
            JenaParsing.parseWithFormatErrors(format) { JenaParsing.parseStream(inputStream, lang, baseIri, JenaParsing.validatingDataset(org.apache.jena.riot.system.StreamRDFLib.dataset(parsed.asDatasetGraph()))) }
            val defaultTriples = JenaGraph(parsed.defaultModel).getTriples()
            if (defaultTriples.isNotEmpty()) repository.editDefaultGraph().addTriples(defaultTriples)
            parsed.listNames().forEachRemaining {
                val namedTriples = JenaGraph(parsed.getNamedModel(it)).getTriples()
                if (namedTriples.isNotEmpty()) repository.editGraph(Iri(it)).addTriples(namedTriples)
            }
        } finally { parsed.close() }
    }
    public override fun parseDataset(repository: RdfRepository, inputStream: java.io.InputStream, format: String): Unit =
        parseDataset(repository, inputStream, format, null)

    /**
     * Parser sink that converts quads as they are parsed and adds them to [target] (inside its transaction) in
     * batches of up to [DATASET_BATCH_SIZE] triples per graph, so a load never buffers a copy of the whole dataset.
     * At most [DATASET_BUFFER_LIMIT] triples are buffered across all graphs: input spread over many small graphs
     * (e.g. N-Quads with one graph per statement) flushes every buffer when that limit is reached.
     */
    private class BatchingDatasetSink(private val target: RdfRepository) : org.apache.jena.riot.system.StreamRDFBase() {
        private val pending = LinkedHashMap<String?, MutableList<RdfTriple>>()
        private var buffered = 0

        override fun triple(triple: org.apache.jena.graph.Triple) = add(null, triple)

        // Blank-node graph names were skolemized by JenaParsing.validatingDataset before reaching this sink.
        override fun quad(quad: org.apache.jena.sparql.core.Quad) =
            add(if (quad.isDefaultGraph) null else quad.graph.uri, quad.asTriple())

        private fun add(graph: String?, triple: org.apache.jena.graph.Triple) {
            val batch = pending.getOrPut(graph) { ArrayList() }
            batch.add(JenaTerms.fromJenaTriple(triple))
            buffered++
            if (batch.size >= DATASET_BATCH_SIZE) flush(graph)
            if (buffered >= DATASET_BUFFER_LIMIT) flushAll()
        }

        private fun flush(graph: String?) {
            val batch = pending.remove(graph) ?: return
            buffered -= batch.size
            if (graph == null) target.editDefaultGraph().addTriples(batch) else target.editGraph(Iri(graph)).addTriples(batch)
        }

        fun flushAll() = pending.keys.toList().forEach(::flush)
    }

    internal companion object {
        /** Triples per batch handed from Jena's background parser to the consumer. */
        const val STREAM_CHUNK_SIZE = 1_000

        /** Batches buffered ahead of the consumer. */
        const val STREAM_QUEUE_SIZE = 4

        /** Triples per graph added to a foreign repository at a time by [parseDataset]. */
        const val DATASET_BATCH_SIZE = 1_000

        /** Triples buffered across all graphs by [parseDataset] before every buffer is flushed. */
        const val DATASET_BUFFER_LIMIT = 10_000

        /** Closes triple streams that were abandoned without `close()`. */
        val STREAM_CLEANER: java.lang.ref.Cleaner = java.lang.ref.Cleaner.create()
    }
}

/**
 * Recognises and decodes the name of a **skolem graph**: the IRI that replaces a blank-node graph name when a dataset
 * is loaded into a repository (see [JenaProvider] and `parseDataset`).
 *
 * Returns the id of the blank node the graph name stands for, that is the [BlankNode.id] of that node's occurrences
 * as a term in the triples of the same load, or `null` when [graphName] is not a skolem graph name.
 *
 * A skolem graph name has exactly this form (the RDF4J provider produces the same one, so this function decodes its
 * graph names too):
 *
 * ```
 * urn:kastor:skolem:<load>:<id>
 * ```
 * - `<load>`: 32 lowercase hexadecimal digits, a random 128-bit id drawn once per load;
 * - `<id>`: the blank node id as UTF-8, where every byte other than `A-Z a-z 0-9 . _ -` is written as `%` and two
 *   uppercase hexadecimal digits; never empty.
 *
 * ```kotlin
 * for (graph in repository.listGraphs()) {
 *     val blankNodeId = blankNodeIdOfSkolemGraph(graph) ?: continue   // an ordinary named graph
 *     // BlankNode(blankNodeId) is the node that named this graph in the loaded document
 * }
 * ```
 */
@JvmName("blankNodeIdOfSkolemGraph")
public fun blankNodeIdOfSkolemGraph(graphName: Iri): String? = com.geoknoesis.kastor.rdf.blankNodeIdOfSkolemGraph(graphName)

/** Shared Jena parsing helpers: format resolution, base-IRI policy and error mapping. */
internal object JenaParsing {
        val FORMATS = listOf(
            "TURTLE", "TTL", "TURTLE-1.2", "TURTLESTAR",
            "JSON-LD", "JSONLD", "JSON-LD-1.2",
            "RDF/XML", "RDFXML", "XML",
            "N-TRIPLES", "NT", "NTRIPLES", "N-TRIPLES-1.2",
            "TRIG", "TRI-G", "TRIG-1.2", "TRIGSTAR",
            "N-QUADS", "NQUADS", "NQ", "N-QUADS-1.2",
        )

        /** Resolves a graph (triple) format; quad formats are rejected instead of being silently flattened. */
        fun graphLang(format: String): Lang {
            val lang = RDFLanguages.nameToLang(JenaBridge.normalizeJenaLang(format))
                ?: throw RdfFormatException.UnsupportedFormat(format, JenaParsing.FORMATS)
            if (lang == Lang.TRIG || lang == Lang.NQUADS) {
                throw RdfFormatException.Generic(
                    "Format '$format' is a quad (dataset) format; parsing it as a single graph would drop or merge " +
                        "named graphs. Use parseDataset(...) instead.",
                    RdfErrorCode.FORMAT_PARSE_ERROR,
                )
            }
            return lang
        }

        /**
         * Parses [inputStream] in format [lang] into [sink]. JSON-LD uses single-pass Titanium expansion
         * ([JenaJsonLd.parseToStream]); other formats delegate to Jena's [parser].
         */
        fun parseStream(inputStream: java.io.InputStream, lang: Lang, baseIri: String?, sink: org.apache.jena.riot.system.StreamRDF) {
            if (lang == Lang.JSONLD) {
                JenaJsonLd.parseToStream(inputStream, baseIri, sink)
            } else {
                parser(inputStream, lang, baseIri).parse(sink)
            }
        }

        /**
         * Builds a spec-strict parser with the shared base-IRI policy: without a base, relative IRIs are errors.
         * (Jena's default non-strict mode accepts e.g. a missing final DOT or bare collections.)
         * JSON-LD never loads a remote or local document ([noRemoteDocuments]).
         */
        fun parser(inputStream: java.io.InputStream, lang: Lang, baseIri: String?): RDFParserBuilder {
            val input = if (JenaRdfXml.isRdfXml(lang)) JenaRdfXml.disallowDoctype(inputStream) else inputStream
            val builder = JenaLiteralBounds.bounded(noRemoteDocuments(RDFParser.source(input).lang(lang).strict(true)))
            return if (baseIri != null) builder.base(baseIri)
            else builder.resolver(IRIxResolver.create().noBase().allowRelative(false).build())
        }

        /**
         * Makes the JSON-LD reader of [builder] refuse every document it would load: a context named by URL
         * (`"@context": "https://..."`), an `@import`, whatever the scheme (`http`, `https`, `file`, ...). Jena's
         * default (Titanium's default loader) fetches them with no Kastor limit applied - no scheme allowlist, no
         * address policy, no size cap, no deadline - also when the document itself came from a URL load with
         * [UrlLoadOptions]. A document that names a context by URL fails with [RdfFormatException]; contexts must be
         * inline. The RDF4J provider applies the same rule.
         */
        fun noRemoteDocuments(builder: RDFParserBuilder): RDFParserBuilder =
            builder.set(org.apache.jena.riot.system.jsonld.TitaniumJsonLdOptions.JSONLD_OPTIONS, JenaJsonLd.options(null))

        /**
         * Rejects terms that Jena's parser tolerates but that are not valid RDF (and cannot be represented
         * by Kastor terms): IRIs Kastor's [Iri] rejects, malformed language tags, and `rdf:langString` /
         * `rdf:dirLangString` literals without a language tag, and triple terms nested deeper than
         * [MAX_TRIPLE_TERM_NESTING] (the RDF4J provider's limit). Throws [RiotException].
         */
        fun validateTriple(triple: org.apache.jena.graph.Triple, knownIris: MutableSet<String>, depth: Int = 0) {
            validateNode(triple.subject, knownIris, depth)
            validateNode(triple.predicate, knownIris, depth)
            validateNode(triple.`object`, knownIris, depth)
        }

        /** The deepest nesting of triple terms a parse accepts, as on the RDF4J provider. */
        const val MAX_TRIPLE_TERM_NESTING = 64

        private fun validateNode(node: org.apache.jena.graph.Node, knownIris: MutableSet<String>, depth: Int) {
            when {
                node.isURI -> validateIri(node.uri, knownIris)
                node.isTripleTerm -> if (depth >= MAX_TRIPLE_TERM_NESTING) throw RiotException("a triple term is nested more than $MAX_TRIPLE_TERM_NESTING deep")
                    else validateTriple(node.triple, knownIris, depth + 1)
                node.isLiteral -> {
                    val language = node.literalLanguage
                    LiteralValidation.problem(node.literalDatatypeURI, language, node.literalBaseDirection != null)
                        ?.let { throw RiotException(it) }
                    if (language.isNullOrEmpty()) node.literalDatatypeURI?.let { validateIri(it, knownIris) }
                }
            }
        }

        private fun validateIri(iri: String, knownIris: MutableSet<String>) {
            if (iri in knownIris) return
            try {
                Iri(iri)
            } catch (e: IllegalArgumentException) {
                throw RiotException(e.message ?: "Invalid IRI: $iri")
            }
            if (knownIris.size > 100_000) knownIris.clear()
            knownIris.add(iri)
        }

        /** Prefix of the IRIs that replace blank-node graph names when a dataset is loaded into a repository. */
        const val SKOLEM_GRAPH_PREFIX = SkolemGraphs.SKOLEM_GRAPH_PREFIX

        /**
         * The id of the blank node that the skolem graph name [graphIri] stands for (the [BlankNode.id] of its
         * occurrences as a term in the same load), or null when [graphIri] is not a skolem graph name.
         */
        fun blankNodeIdOfSkolemGraph(graphIri: String): String? = SkolemGraphs.blankNodeIdOfSkolemGraph(graphIri)

        /**
         * [validating] for loads into a Kastor repository: additionally skolemizes blank-node graph names, which
         * repositories (graphs named by [Iri]) cannot represent. A blank graph name becomes
         * `urn:kastor:skolem:<load>:<blank node id>`, with one random `<load>` id per call of this function (that is,
         * per load). The mapping is stateless: no table of the graph names seen so far is kept.
         */
        fun validatingDataset(target: org.apache.jena.riot.system.StreamRDF): org.apache.jena.riot.system.StreamRDF =
            validating(object : org.apache.jena.riot.system.StreamRDFWrapper(target) {
                private val load = java.util.UUID.randomUUID().toString().replace("-", "")
                override fun quad(quad: org.apache.jena.sparql.core.Quad) {
                    if (!quad.graph.isBlank) return super.quad(quad)
                    val name = org.apache.jena.graph.NodeFactory.createURI(skolemGraphName(load, quad.graph.blankNodeLabel))
                    super.quad(org.apache.jena.sparql.core.Quad.create(name, quad.asTriple()))
                }
            })

        /** `urn:kastor:skolem:<load>:<label>`, with every byte of [label] outside `[A-Za-z0-9._-]` percent-encoded. */
        fun skolemGraphName(load: String, label: String): String = SkolemGraphs.skolemGraphName(load, label)

        /** Wraps a parser sink so every triple/quad is validated before it is stored. */
        fun validating(target: org.apache.jena.riot.system.StreamRDF): org.apache.jena.riot.system.StreamRDF =
            object : org.apache.jena.riot.system.StreamRDFWrapper(target) {
                private val knownIris = HashSet<String>()
                override fun triple(triple: org.apache.jena.graph.Triple) {
                    validateTriple(triple, knownIris)
                    super.triple(triple)
                }
                override fun quad(quad: org.apache.jena.sparql.core.Quad) {
                    if (!quad.isDefaultGraph) validateNode(quad.graph, knownIris, 0)
                    validateTriple(quad.asTriple(), knownIris)
                    super.quad(quad)
                }
            }

        inline fun <T> parseWithFormatErrors(format: String, block: () -> T): T = try {
            block()
        } catch (e: RiotException) {
            throw RdfFormatException.Generic("Failed to parse $format data: ${e.message}", RdfErrorCode.FORMAT_PARSE_ERROR, e)
        } catch (e: org.apache.jena.atlas.RuntimeIOException) {
            throw RdfFormatException.Generic("Failed to read $format data: ${e.message}", RdfErrorCode.FORMAT_PARSE_ERROR, e)
        } catch (e: NumberFormatException) {
            val error = JenaLiteralBounds.formatErrorOf(e)!!
            throw RdfFormatException.Generic("Failed to parse $format data: ${error.message}", RdfErrorCode.FORMAT_PARSE_ERROR, e)
        } catch (e: StackOverflowError) {
            // Jena's parsers recurse once per level of nesting (triple terms, `[ ]`, collections): the stack has unwound.
            throw RdfFormatException.Generic("Failed to parse $format data: it is nested too deeply for the parser", RdfErrorCode.FORMAT_PARSE_ERROR, e)
        }
    }
