// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.jena

import com.geoknoesis.kastor.rdf.*
import org.apache.jena.rdf.model.Model
import org.apache.jena.rdf.model.ModelFactory
import org.apache.jena.graph.Graph
import org.apache.jena.graph.impl.WrappedGraph
import org.apache.jena.query.Dataset
import org.apache.jena.query.DatasetFactory
import org.apache.jena.reasoner.ReasonerRegistry
import org.apache.jena.riot.Lang
import org.apache.jena.riot.RDFWriter
import org.apache.jena.riot.system.PrefixMap
import org.apache.jena.riot.system.PrefixMapFactory
import org.apache.jena.shared.PrefixMapping
import org.apache.jena.shared.impl.PrefixMappingImpl
import org.apache.jena.sparql.core.DatasetGraphWrapper
import org.apache.jena.riot.RDFFormat as JenaRDFFormat

/**
 * Bridge utilities for converting between Jena and Kastor RDF APIs.
 *
 * This class provides convenient methods to convert Jena Model/Graph objects
 * to Kastor RdfGraph objects and vice versa, enabling seamless interoperability
 * between the two RDF libraries.
 */
public object JenaBridge {

    /**
     * Converts a Jena Model to a Kastor RdfGraph with **strict** reads.
     *
     * A read that meets a statement Kastor cannot represent (e.g. `xml:lang="en_US"` or an IRI that RFC 3987
     * rejects) fails with [IllegalArgumentException] instead of silently dropping data. Use
     * `fromJenaModel(model, strictRead = false)` to skip such statements.
     *
     * @param model The Jena Model to convert
     * @return A Kastor RdfGraph that wraps the Jena Model
     */
    @JvmStatic
    public fun fromJenaModel(model: Model): MutableRdfGraph = fromJenaModel(model, strictRead = true)

    /**
     * Wraps a Jena Model as a Kastor RdfGraph with an explicit read policy.
     *
     * A wrapped model may contain statements Kastor cannot represent (e.g. `xml:lang="en_US"` or an IRI that
     * RFC 3987 rejects). With [strictRead] `true` (the default of [fromJenaModel]) a read fails with
     * [IllegalArgumentException]. With `false` (opt-in lenient mode) reads skip such statements and log one warning
     * per read, and [RdfGraph.size] counts only the statements reads return, so it always agrees with
     * [RdfGraph.getTriples] (which makes `size()` a full scan in lenient mode).
     */
    @JvmStatic
    public fun fromJenaModel(model: Model, strictRead: Boolean): MutableRdfGraph = JenaGraph(model, lenientRead = !strictRead)

    /**
     * Converts a Jena Graph to a Kastor RdfGraph with strict reads (see [fromJenaModel]).
     *
     * @param graph The Jena Graph to convert
     * @return A Kastor RdfGraph that wraps the Jena Graph
     */
    @JvmStatic
    public fun fromJenaGraph(graph: Graph): MutableRdfGraph = fromJenaGraph(graph, strictRead = true)

    /** Wraps a Jena Graph with an explicit read policy (see `fromJenaModel(model, strictRead)`). */
    @JvmStatic
    public fun fromJenaGraph(graph: Graph, strictRead: Boolean): MutableRdfGraph =
        JenaGraph(ModelFactory.createModelForGraph(graph), lenientRead = !strictRead)

    /**
     * Converts a Kastor RdfGraph to a Jena Model.
     *
     * - A standalone Jena-backed graph (created by [fromJenaModel] / [fromJenaGraph] or a Jena parser)
     *   returns its wrapped model itself (no copy).
     * - A graph that belongs to a [JenaRepository] returns a **detached copy** of what the graph's
     *   reads expose (including inferences for inference variants). Use [getJenaModel] for a live
     *   model of the asserted graph whose writes go through the repository.
     * - Any other graph is copied into a new default model.
     *
     * Use [copyToJenaModel] when an independent copy is always required.
     *
     * @param rdfGraph The Kastor RdfGraph to convert
     * @return A Jena Model containing the same triples
     */
    @JvmStatic
    public fun toJenaModel(rdfGraph: RdfGraph): Model {
        return if (rdfGraph is JenaGraph && !rdfGraph.isRepositoryBacked) rdfGraph.model else copyToJenaModel(rdfGraph)
    }

    /**
     * Copies the triples visible through [rdfGraph] into a new, independent default Jena Model.
     * The caller owns (and should close) the returned model.
     */
    @JvmStatic
    public fun copyToJenaModel(rdfGraph: RdfGraph): Model {
        val model = ModelFactory.createDefaultModel()
        try {
            if (rdfGraph is JenaGraph) {
                rdfGraph.read { view -> model.add(view) }
            } else {
                val target = model.graph
                rdfGraph.getTriples().forEach { target.add(JenaTerms.toJenaTriple(it)) }
            }
            return model
        } catch (failure: Throwable) {
            model.close()
            throw failure
        }
    }

    /**
     * Converts a Kastor RdfGraph to a Jena Graph.
     *
     * @param rdfGraph The Kastor RdfGraph to convert
     * @return A Jena Graph containing the same triples
     */
    @JvmStatic
    public fun toJenaGraph(rdfGraph: RdfGraph): Graph {
        return toJenaModel(rdfGraph).graph
    }

    /**
     * Creates a new empty Jena Model and converts it to a Kastor RdfGraph.
     *
     * @return A new empty Kastor RdfGraph backed by a Jena Model
     */
    @JvmStatic
    public fun createEmptyModel(): MutableRdfGraph {
        return fromJenaModel(ModelFactory.createDefaultModel())
    }

    /**
     * Creates a new empty Jena Graph and converts it to a Kastor RdfGraph.
     *
     * @return A new empty Kastor RdfGraph backed by a Jena Graph
     */
    @JvmStatic
    public fun createEmptyGraph(): MutableRdfGraph {
        val model = ModelFactory.createDefaultModel()
        return fromJenaGraph(model.graph)
    }

    /**
     * Creates a Jena Model with RDFS inference and converts it to a Kastor RdfGraph.
     *
     * @return A Kastor RdfGraph backed by a Jena Model with RDFS inference
     */
    @JvmStatic
    public fun createInferenceModel(): MutableRdfGraph {
        val model = ModelFactory.createRDFSModel(ModelFactory.createDefaultModel())
        return fromJenaModel(model)
    }

    /**
     * Creates a Jena Model with OWL inference and converts it to a Kastor RdfGraph.
     *
     * @return A Kastor RdfGraph backed by a Jena Model with OWL inference
     */
    @JvmStatic
    public fun createOwlInferenceModel(): MutableRdfGraph {
        val baseModel = ModelFactory.createDefaultModel()
        val infModel = ModelFactory.createInfModel(ReasonerRegistry.getOWLReasoner(), baseModel)
        return fromJenaModel(infModel)
    }

    /**
     * Loads RDF data from a string into a Jena Model and converts it to a Kastor RdfGraph.
     *
     * @param rdfData The RDF data as a string
     * @param format The RDF format (e.g., "TURTLE", "RDF/XML", "JSON-LD")
     * @return A Kastor RdfGraph containing the loaded data
     */
    @JvmStatic
    @JvmOverloads
    public fun fromString(rdfData: String, format: String = "TURTLE"): MutableRdfGraph {
        return JenaProvider().parseGraph(rdfData.byteInputStream(), format)
    }

    /**
     * Normalises a Kastor format alias (including the RDF 1.2 spellings such as
     * `TURTLE-1.2`) to the language string Jena expects in `Model.read(...)`.
     */
    internal fun normalizeJenaLang(format: String): String = when (format.uppercase().trim()) {
        "TURTLE", "TTL", "TURTLE-1.2", "TURTLE12", "TURTLESTAR" -> "TURTLE"
        "RDF/XML", "RDFXML", "XML" -> "RDF/XML"
        "N-TRIPLES", "NT", "NTRIPLES", "N-TRIPLES-1.2", "NTRIPLES12" -> "N-TRIPLES"
        "JSON-LD", "JSONLD", "JSON-LD-1.2", "JSONLD12" -> "JSON-LD"
        "TRIG", "TRI-G", "TRIG-1.2", "TRIG12", "TRIGSTAR" -> "TRIG"
        "N-QUADS", "NQUADS", "NQ", "N-QUADS-1.2", "NQUADS12" -> "N-QUADS"
        else -> format
    }

    /**
     * Loads RDF data from a file into a Jena Model and converts it to a Kastor RdfGraph.
     *
     * @param filePath The path to the RDF file
     * @param format The RDF format (e.g., "TURTLE", "RDF/XML", "JSON-LD")
     * @return A Kastor RdfGraph containing the loaded data
     */
    @JvmStatic
    @JvmOverloads
    public fun fromFile(filePath: String, format: String = "TURTLE"): MutableRdfGraph {
        // Same strict, validating parser and error mapping as JenaProvider.parseGraph; relative IRIs resolve
        // against the file's URI.
        val path = java.nio.file.Path.of(filePath).toAbsolutePath()
        return java.nio.file.Files.newInputStream(path).use { JenaProvider().parseGraph(it, format, path.toUri().toString()) }
    }

    /**
     * Loads RDF data from a URL into a Jena Model and converts it to a Kastor RdfGraph.
     *
     * Network loading enforces [options] (default [UrlLoadOptions.DEFAULT]: `http`/`https` only, public IP
     * addresses only, 64 MiB body limit, and connect/read/total timeouts). Parsing is spec-strict and validated
     * like [JenaProvider.parseGraph]: syntax errors and terms that are not valid RDF surface as
     * [RdfFormatException]. Relative IRIs resolve against the final URL (after redirects).
     *
     * @param url The URL to load RDF data from
     * @param format The RDF format (e.g., "TURTLE", "RDF/XML", "JSON-LD")
     * @param options Scheme allowlist, address policy, size limit, and timeouts (default: [UrlLoadOptions.DEFAULT])
     * @return A Kastor RdfGraph containing the loaded data
     */
    @JvmStatic
    @JvmOverloads
    public fun fromUrl(
        url: String,
        format: String = "TURTLE",
        options: UrlLoadOptions = UrlLoadOptions.DEFAULT,
    ): MutableRdfGraph {
        // Validate format before opening any network connection.
        JenaParsing.graphLang(format)
        return readRdfUrl(url, RdfFormat.fromString(format), options) { stream, baseIri ->
            JenaProvider().parseGraph(stream, format, baseIri)
        }
    }

    /**
     * Serializes a Kastor RdfGraph to a string in the specified format.
     *
     * [SerializationOptions.prefixMappings] are applied through a writer-local prefix mapping and
     * never modify the graph's own prefixes (omitted for Turtle when [SerializationOptions.useAbbreviatedSyntax]
     * is false). [SerializationOptions.prettyPrint] selects pretty vs flat/plain Jena formats.
     * [SerializationOptions.baseUri] is emitted as the document base (`BASE`) for Turtle; formats without a
     * base declaration ignore it so their output never contains unresolvable relative IRIs. Repository-backed
     * graphs are read inside a repository read transaction, through the same view as [RdfGraph.getTriples].
     *
     * @param rdfGraph The Kastor RdfGraph to serialize
     * @param format The output format (e.g., "TURTLE", "RDF/XML", "JSON-LD")
     * @param options Serialization options (optional)
     * @return The serialized RDF data as a string
     */
    @JvmStatic
    @JvmOverloads
    public fun toString(rdfGraph: RdfGraph, format: String = "TURTLE", options: SerializationOptions = SerializationOptions.DEFAULT): String {
        val lang = when (format.uppercase().trim()) {
            "TURTLE", "TTL", "TURTLE-1.2", "TURTLE12", "TURTLESTAR" -> Lang.TURTLE
            "RDF/XML", "RDFXML", "XML" -> Lang.RDFXML
            "N-TRIPLES", "NT", "NTRIPLES", "N-TRIPLES-1.2", "NTRIPLES12" -> Lang.NTRIPLES
            "JSON-LD", "JSONLD", "JSON-LD-1.2", "JSONLD12" -> Lang.JSONLD
            // A graph is a dataset with only a default graph: quad formats write it as such.
            "TRIG", "TRI-G", "TRIG-1.2", "TRIG12", "TRIGSTAR", "N-QUADS", "NQUADS", "NQ", "N-QUADS-1.2", "NQUADS12" ->
                return withGraphView(rdfGraph) { graph ->
                    serializeDataset(DatasetFactory.wrap(org.apache.jena.sparql.core.DatasetGraphFactory.wrap(graph)), format, options)
                }
            else -> throw RdfFormatException.UnsupportedFormat(format, JenaParsing.FORMATS)
        }
        return withGraphView(rdfGraph) { graph ->
            // JSON-LD 1.1 has no syntax for an RDF 1.2 triple term; Jena's writer fails with a bare JenaException.
            if (lang == Lang.JSONLD && hasTripleTerm(graph)) {
                throw RdfFormatException.Generic(
                    "JSON-LD cannot hold an RDF 1.2 triple term: JSON-LD 1.1 has no syntax for triple terms. " +
                        "Serialize as Turtle, TriG, N-Triples, N-Quads or RDF/XML.",
                    RdfErrorCode.FORMAT_SERIALIZATION_ERROR,
                )
            }
            val prefixes: PrefixMapping = if (lang == Lang.TURTLE && !options.useAbbreviatedSyntax) {
                PrefixMappingImpl()
            } else {
                PrefixMappingImpl()
                    .setNsPrefixes(graph.prefixMapping)
                    .setNsPrefixes(options.prefixMappings)
            }
            val writerGraph = object : WrappedGraph(graph) {
                override fun getPrefixMapping(): PrefixMapping = prefixes
            }
            val jenaFormat = jenaGraphFormat(lang, options)
            val writer = RDFWriter.source(writerGraph).format(jenaFormat)
            if (lang == Lang.TURTLE) options.baseUri?.let { writer.base(it) }
            writer.asString()
        }
    }

    private fun jenaGraphFormat(lang: Lang, options: SerializationOptions): JenaRDFFormat = when (lang) {
        Lang.TURTLE -> if (options.prettyPrint) JenaRDFFormat.TURTLE_PRETTY else JenaRDFFormat.TURTLE_FLAT
        Lang.RDFXML -> if (options.prettyPrint && options.useAbbreviatedSyntax) JenaRDFFormat.RDFXML_PRETTY else JenaRDFFormat.RDFXML_PLAIN
        Lang.JSONLD -> if (options.prettyPrint) JenaRDFFormat.JSONLD_PRETTY else JenaRDFFormat.JSONLD_FLAT
        else -> JenaRDFFormat.NTRIPLES
    }

    /** Whether a triple of [graph] has a triple term as its object (the only place RDF 1.2 allows one). */
    private fun hasTripleTerm(graph: Graph): Boolean {
        val triples = graph.find()
        try {
            return triples.asSequence().any { it.`object`.isTripleTerm }
        } finally {
            triples.close()
        }
    }

    /** Runs [block] on a Jena view of [rdfGraph] without mutating or leaking store models. */
    private fun <T> withGraphView(rdfGraph: RdfGraph, block: (Graph) -> T): T = when {
        rdfGraph is JenaGraph -> rdfGraph.read { view -> block(view.graph) }
        else -> copyToJenaModel(rdfGraph).let { copy -> try { block(copy.graph) } finally { copy.close() } }
    }

    /**
     * Checks if a Kastor RdfGraph is backed by a Jena Model.
     *
     * @param rdfGraph The Kastor RdfGraph to check
     * @return true if the graph is backed by Jena, false otherwise
     */
    @JvmStatic
    public fun isJenaBacked(rdfGraph: RdfGraph): Boolean {
        return rdfGraph is JenaGraph
    }

    /**
     * Gets a live Jena Model of a Kastor RdfGraph, or null if the graph is not Jena-backed.
     *
     * - A standalone Jena-backed graph returns the model it wraps.
     * - A graph of a [JenaRepository] returns a model over the **asserted** store graph (no inferences) whose every
     *   mutation is a write of the repository: `add`, `remove`, `removeAll`, bulk operations and statement mutators
     *   each run in a repository write transaction (their own one outside `repository.transaction { }`, the enclosing
     *   one inside it), so modification stamps, inference views and other readers see them like any Kastor write.
     *   `Model.executeInTxn { }` / `calculateInTxn { }` run in a repository write transaction; `Model.begin()`,
     *   `commit()` and `abort()` are refused (use `repository.transaction { }`), iterators do not support `remove()`,
     *   and `close()` does not close the store. Reads follow the store's rules: a TDB2 graph can only be read inside
     *   a repository transaction. The store's own model, graph and dataset objects are never handed out.
     *
     * @param rdfGraph The Kastor RdfGraph
     * @return A live Jena Model of the graph, or null if not Jena-backed
     */
    @JvmStatic
    public fun getJenaModel(rdfGraph: RdfGraph): Model? {
        return if (rdfGraph is JenaGraph) rdfGraph.nativeModel else null
    }

    /**
     * Gets a live Jena Graph of a Kastor RdfGraph, or null if the graph is not Jena-backed: the graph of
     * [getJenaModel] (see there for what a repository graph's Jena view does with writes).
     *
     * @param rdfGraph The Kastor RdfGraph
     * @return A live Jena Graph of the graph, or null if not Jena-backed
     */
    @JvmStatic
    public fun getJenaGraph(rdfGraph: RdfGraph): Graph? {
        return if (rdfGraph is JenaGraph) rdfGraph.nativeModel.graph else null
    }

    /**
     * Serializes a Jena Dataset to a string in the specified quad format.
     *
     * Prefixes and base are applied to a writer-local view; the dataset's own prefixes are not modified.
     *
     * @param dataset The Jena Dataset to serialize
     * @param format The output format (e.g., "TRIG", "N-QUADS")
     * @param options Serialization options (optional)
     * @return The serialized RDF dataset as a string
     */
    @JvmStatic
    @JvmOverloads
    public fun serializeDataset(dataset: Dataset, format: String = "TRIG", options: SerializationOptions = SerializationOptions.DEFAULT): String {
        val isTrig = when (format.uppercase().trim()) {
            "TRIG", "TRI-G", "TRIG-1.2", "TRIG12", "TRIGSTAR" -> true
            "N-QUADS", "NQUADS", "NQ", "N-QUADS-1.2", "NQUADS12" -> false
            else -> throw RdfFormatException.UnsupportedFormat(format, QUAD_FORMATS)
        }
        val jenaFormat = when {
            !isTrig -> JenaRDFFormat.NQUADS
            options.prettyPrint -> JenaRDFFormat.TRIG_PRETTY
            else -> JenaRDFFormat.TRIG_FLAT
        }
        val source = dataset.asDatasetGraph()
        val prefixes: PrefixMap = if (isTrig && !options.useAbbreviatedSyntax) {
            PrefixMapFactory.emptyPrefixMap()
        } else {
            PrefixMapFactory.create(source.prefixes()).also { map ->
                options.prefixMappings.forEach { (prefix, uri) -> map.add(prefix, uri) }
            }
        }
        val view = object : DatasetGraphWrapper(source) {
            override fun prefixes(): PrefixMap = prefixes
        }
        val writer = RDFWriter.source(view).format(jenaFormat)
        if (isTrig) options.baseUri?.let { writer.base(it) }
        return writer.asString()
    }

    /**
     * Parses RDF dataset data from an input stream into a Jena Dataset.
     *
     * Uses the same spec-strict, validating parser as [JenaProvider.parseDataset] (no base IRI: relative IRIs
     * are errors); syntax errors and terms that are not valid RDF surface as [RdfFormatException].
     *
     * @param inputStream The input stream containing RDF dataset data
     * @param format The RDF format (e.g., "TRIG", "N-QUADS")
     * @return A Jena Dataset containing the loaded data
     * @throws RdfFormatException.UnsupportedFormat for formats other than TriG and N-Quads
     */
    @JvmStatic
    @JvmOverloads
    public fun parseDatasetFromStream(inputStream: java.io.InputStream, format: String = "TRIG"): Dataset {
        val lang = when (format.uppercase().trim()) {
            "TRIG", "TRI-G", "TRIG-1.2", "TRIG12", "TRIGSTAR" -> org.apache.jena.riot.Lang.TRIG
            "N-QUADS", "NQUADS", "NQ", "N-QUADS-1.2", "NQUADS12" -> org.apache.jena.riot.Lang.NQUADS
            else -> throw RdfFormatException.UnsupportedFormat(format, QUAD_FORMATS)
        }
        val dataset = DatasetFactory.create()
        try {
            JenaParsing.parseWithFormatErrors(format) {
                JenaParsing.parser(inputStream, lang, null)
                    .parse(JenaParsing.validating(org.apache.jena.riot.system.StreamRDFLib.dataset(dataset.asDatasetGraph())))
            }
        } catch (failure: Throwable) {
            dataset.close()
            throw failure
        }
        return dataset
    }

    private val QUAD_FORMATS = listOf("TRIG", "N-QUADS")
}

/**
 * Extension functions for convenient Jena-Kastor interoperability.
 */

/**
 * Converts a Jena Model to a Kastor RdfGraph.
 */
public fun Model.toKastorGraph(): MutableRdfGraph = JenaBridge.fromJenaModel(this)

/**
 * Converts a Jena Graph to a Kastor RdfGraph.
 */
public fun Graph.toKastorGraph(): MutableRdfGraph = JenaBridge.fromJenaGraph(this)

/**
 * Converts a Kastor RdfGraph to a Jena Model.
 */
public fun RdfGraph.toJenaModel(): Model = JenaBridge.toJenaModel(this)

/**
 * Converts a Kastor RdfGraph to a Jena Graph.
 */
public fun RdfGraph.toJenaGraph(): Graph = JenaBridge.toJenaGraph(this)

/**
 * Checks if a Kastor RdfGraph is backed by Jena.
 */
public fun RdfGraph.isJenaBacked(): Boolean = JenaBridge.isJenaBacked(this)

/**
 * Gets the underlying Jena Model from a Kastor RdfGraph.
 */
public fun RdfGraph.getJenaModel(): Model? = JenaBridge.getJenaModel(this)

/**
 * Gets the underlying Jena Graph from a Kastor RdfGraph.
 */
public fun RdfGraph.getJenaGraph(): Graph? = JenaBridge.getJenaGraph(this)

/**
 * @deprecated Use the unified serialization API: `graph.serialize(RdfFormat.TURTLE)` instead.
 * This Jena-specific extension is kept for backward compatibility but may be removed in future versions.
 * The unified API in `rdf-core` automatically uses the best available provider.
 */
@Deprecated(
    message = "Use the unified serialization API: graph.serialize(RdfFormat.TURTLE)",
    replaceWith = ReplaceWith("serialize(RdfFormat.fromStringOrThrow(format))"),
    level = DeprecationLevel.WARNING
)
public fun RdfGraph.serialize(format: String = "TURTLE"): String = JenaBridge.toString(this, format)
