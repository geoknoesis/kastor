// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

import com.geoknoesis.kastor.rdf.dsl.GraphDsl
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor

/**
 * Kastor RDF entry point for creating repositories, building graphs, and parsing RDF data.
 *
 * **API Stability:** The factory methods (`memory()`, `persistent()`, `repository()`)
 * and `graph()` DSL are stable and part of the public API.
 *
 * **Java.** Every function is `@JvmStatic`, so Java calls `Rdf.parse(text)` rather than `Rdf.INSTANCE.parse(text)`,
 * and functions with default arguments are `@JvmOverloads`. Each function lists what it can throw (`@Throws`):
 * [RdfException] (unchecked) for parse, format and provider failures, and checked [IOException] for functions
 * that read a stream, a file or a URL. URL refusals, HTTP errors, timeouts and size limits
 * ([RdfAddressRefusedException], [RdfHttpStatusException], [RdfLoadTimeoutException], [RdfInputTooLargeException])
 * are [IOException]s: `catch (RdfException e)` misses them.
 *
 * The provider dispatch behind the parse functions is in [RdfParsing], the URL loads in [RdfUrlParsing].
 */
public object Rdf {
    /**
     * Default location for persistent repositories.
     * Used when no location is specified in repository configuration.
     */
    internal const val DEFAULT_PERSISTENT_LOCATION: String = "data"

    // === FACTORY METHODS ===

    /**
     * Create an in-memory repository backed by a real SPARQL-capable provider.
     *
     * Requires a SPARQL-capable provider exposing a `memory` variant (such as `:rdf:jena` or `:rdf:rdf4j`).
     * The bundled graph-only `MemoryRepositoryProvider` is intentionally skipped; opt in via
     * `Rdf.repository { providerId = "memory" }`.
     *
     * @throws RdfProviderException if no SPARQL-capable provider with a `memory` variant is registered.
     */
    @JvmStatic
    @Throws(RdfException::class)
    public fun memory(): RdfRepository = RdfFactorySupport.memory()

    /**
     * Create an in-memory repository with RDFS inference using the highest-priority inference-capable provider.
     *
     * @throws RdfProviderException if no inference-capable provider is registered.
     */
    @JvmStatic
    @Throws(RdfException::class)
    public fun memoryWithInference(): RdfRepository = RdfFactorySupport.memoryWithInference()

    /**
     * Create a persistent repository backed by the highest-priority persistent-capable provider.
     *
     * @throws RdfProviderException if no persistent-capable provider is registered.
     */
    @JvmStatic
    @JvmOverloads
    @Throws(RdfException::class)
    public fun persistent(location: String = DEFAULT_PERSISTENT_LOCATION): RdfRepository =
        RdfFactorySupport.persistent(location)

    /**
     * Create a repository with full configuration control via [RdfRepositoryBuilder].
     *
     * @throws RdfProviderException if no registered provider matches the configuration
     */
    @JvmStatic
    @Throws(RdfException::class)
    public fun repository(
        configure: RdfRepositoryBuilder.() -> Unit
    ): RdfRepository = repository(RdfProviderRegistry, configure)

    /**
     * Create a repository using a specific provider [registry].
     *
     * @throws RdfProviderException if no provider of [registry] matches the configuration
     */
    @JvmStatic
    @Throws(RdfException::class)
    public fun repository(
        registry: ProviderRegistry,
        configure: RdfRepositoryBuilder.() -> Unit
    ): RdfRepository {
        val builder = RdfRepositoryBuilder(registry).apply(configure)
        return builder.build()
    }

    /**
     * Create a standalone RDF graph using [GraphDsl].
     */
    @JvmStatic
    public fun graph(configure: GraphDsl.() -> Unit): MutableRdfGraph {
        val dsl = GraphDsl().apply(configure)
        return dsl.build()
    }

    // === PARSING FACTORY METHODS ===

    /**
     * Parse RDF data from a string into a graph.
     *
     * @param data The RDF data as a string
     * @param format The RDF format name or alias (default: "TURTLE")
     * @throws RdfFormatException if parsing fails or format is not supported
     */
    @JvmStatic
    @JvmOverloads
    @Throws(RdfException::class)
    public fun parse(data: String, format: String = "TURTLE"): MutableRdfGraph =
        RdfParsing.graph(data.byteInputStream(), format, null)

    /**
     * Parse RDF data from a string into a graph (type-safe [RdfFormat] overload).
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     */
    @JvmStatic
    @Throws(RdfException::class)
    public fun parse(data: String, format: RdfFormat): MutableRdfGraph = parse(data, format.formatName)

    /**
     * Parse RDF data from a string, resolving relative IRIs against [baseIri].
     *
     * @param baseIri Absolute IRI for relative references; null keeps the provider's default
     * @throws RdfFormatException if parsing fails or format is not supported
     */
    @JvmStatic
    @Throws(RdfException::class)
    public fun parse(data: String, format: RdfFormat, baseIri: String?): MutableRdfGraph =
        parse(data, format.formatName, baseIri)

    /**
     * Parse RDF data from a string, resolving relative IRIs against [baseIri].
     *
     * @param format The RDF format name or alias (for example `"TURTLE"` or `"ttl"`)
     * @param baseIri Absolute IRI for relative references; null keeps the provider's default
     * @throws RdfFormatException if parsing fails or format is not supported
     */
    @JvmStatic
    @Throws(RdfException::class)
    public fun parse(data: String, format: String, baseIri: String?): MutableRdfGraph =
        RdfParsing.graph(data.byteInputStream(), format, baseIri)

    /**
     * Parse RDF data from a file into a graph. Relative IRIs resolve against the file's absolute `file:` URI.
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     * @throws java.io.FileNotFoundException if the file does not exist
     * @throws IOException if reading the file fails
     */
    @JvmStatic
    @JvmOverloads
    @Throws(RdfException::class, IOException::class)
    public fun parseFromFile(filePath: String, format: String = "TURTLE"): MutableRdfGraph =
        RdfFactorySupport.parseFromFile(filePath, format)

    /**
     * Parse RDF data from a file into a graph (type-safe [RdfFormat] overload).
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     * @throws java.io.FileNotFoundException if the file does not exist
     */
    @JvmStatic
    @Throws(RdfException::class, IOException::class)
    public fun parseFromFile(filePath: String, format: RdfFormat): MutableRdfGraph =
        parseFromFile(filePath, format.formatName)

    /**
     * Parse RDF data from a URL into a graph.
     *
     * The request asks for the format's media type (`Accept`), and relative IRIs resolve against the final URL.
     *
     * @param url The URL to load RDF data from
     * @param format The RDF format (default: "TURTLE")
     * @param options Scheme allowlist, body size limit and timeouts (default: [UrlLoadOptions.DEFAULT])
     * @throws RdfFormatException if parsing fails or format is not supported
     * @throws IllegalArgumentException if the URL is malformed or its scheme is not allowed
     * @throws RdfAddressRefusedException if [UrlLoadOptions.addressPolicy] refuses the URL or a redirect target
     * @throws RdfInputTooLargeException if the body exceeds [UrlLoadOptions.maxBytes]
     * @throws RdfHttpStatusException if the server answers with a non-2xx status
     * @throws RdfLoadTimeoutException if loading exceeds [UrlLoadOptions.totalTimeoutMillis]
     * @throws IOException if network access fails
     */
    @JvmStatic
    @JvmOverloads
    @Throws(RdfException::class, IOException::class)
    public fun parseFromUrl(
        url: String,
        format: String = "TURTLE",
        options: UrlLoadOptions = UrlLoadOptions.DEFAULT,
    ): MutableRdfGraph = RdfUrlParsing.graph(url, format, options)

    /**
     * Parse RDF data from a URL into a graph (type-safe [RdfFormat] overload).
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     * @throws IOException if network access fails or [options] refuse the load (see [UrlLoadOptions])
     */
    @JvmStatic
    @JvmOverloads
    @Throws(RdfException::class, IOException::class)
    public fun parseFromUrl(
        url: String,
        format: RdfFormat,
        options: UrlLoadOptions = UrlLoadOptions.DEFAULT
    ): MutableRdfGraph = parseFromUrl(url, format.formatName, options)

    /**
     * Parse RDF data from a URL asynchronously into a graph on [executor].
     *
     * The default executor has 4 threads and queues up to 256 loads; beyond that this call returns at once
     * with a future completed exceptionally with [java.util.concurrent.RejectedExecutionException].
     */
    @JvmStatic
    @JvmOverloads
    public fun parseFromUrlAsync(
        url: String,
        format: String = "TURTLE",
        executor: Executor = RdfUrlParsing.defaultExecutor,
        options: UrlLoadOptions = UrlLoadOptions.DEFAULT,
    ): CompletableFuture<MutableRdfGraph> = RdfUrlParsing.graphAsync(url, format, executor, options)

    /**
     * Parse RDF data from a URL asynchronously into a graph (type-safe [RdfFormat] overload).
     */
    @JvmStatic
    @JvmOverloads
    public fun parseFromUrlAsync(
        url: String,
        format: RdfFormat,
        executor: Executor = RdfUrlParsing.defaultExecutor,
        options: UrlLoadOptions = UrlLoadOptions.DEFAULT,
    ): CompletableFuture<MutableRdfGraph> = parseFromUrlAsync(url, format.formatName, executor, options)

    /**
     * Parse RDF data from an input stream into a graph.
     *
     * **The caller owns [inputStream]:** it is read (to its end, or up to the error) but never closed, whichever
     * provider parses it and whether parsing succeeds or fails. Only the scoped [openTripleStream] (and
     * `parseStreamingFlow`, which is built on it) takes ownership of the stream it is given.
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     * @throws IOException if reading [inputStream] fails
     */
    @JvmStatic
    @Throws(RdfException::class, IOException::class)
    public fun parseFromInputStream(inputStream: InputStream, format: String): MutableRdfGraph =
        parseFromInputStream(inputStream, format, null)

    /**
     * Parse RDF data from an input stream into a graph, resolving relative IRIs against [baseIri].
     * The caller owns [inputStream]: it is read but never closed.
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     * @throws IOException if reading [inputStream] fails
     */
    @JvmStatic
    @Throws(RdfException::class, IOException::class)
    public fun parseFromInputStream(inputStream: InputStream, format: String, baseIri: String?): MutableRdfGraph =
        RdfParsing.graph(inputStream, format, baseIri)

    /**
     * Parse RDF data from an input stream into a graph (type-safe [RdfFormat] overload).
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     * @throws IOException if reading [inputStream] fails
     */
    @JvmStatic
    @Throws(RdfException::class, IOException::class)
    public fun parseFromInputStream(inputStream: InputStream, format: RdfFormat): MutableRdfGraph =
        parseFromInputStream(inputStream, format.formatName)

    /** Type-safe [parseFromInputStream] with a base IRI for relative references. */
    @JvmStatic
    @Throws(RdfException::class, IOException::class)
    public fun parseFromInputStream(inputStream: InputStream, format: RdfFormat, baseIri: String?): MutableRdfGraph =
        parseFromInputStream(inputStream, format.formatName, baseIri)

    /**
     * Legacy sequence convenience API. Bundled providers materialize the input before returning.
     * Use [openTripleStream] for bounded, scoped consumption and deterministic early-stop cleanup.
     * The caller owns [inputStream]; it is not closed.
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     * @throws IOException if reading [inputStream] fails
     */
    @JvmStatic
    @Throws(RdfException::class, IOException::class)
    public fun parseStreaming(inputStream: InputStream, format: String): Sequence<RdfTriple> =
        parseStreaming(inputStream, format, null)

    /**
     * [parseStreaming] resolving relative IRIs against [baseIri] (see [RdfProvider.parseStreaming]).
     */
    @JvmStatic
    @Throws(RdfException::class, IOException::class)
    public fun parseStreaming(inputStream: InputStream, format: String, baseIri: String?): Sequence<RdfTriple> =
        RdfParsing.streaming(inputStream, format, baseIri)

    /**
     * Type-safe legacy sequence API; use [openTripleStream] for scoped streaming.
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     */
    @JvmStatic
    @Throws(RdfException::class, IOException::class)
    public fun parseStreaming(inputStream: InputStream, format: RdfFormat): Sequence<RdfTriple> =
        parseStreaming(inputStream, format.formatName)

    /** Type-safe [parseStreaming] with a base IRI for relative references. */
    @JvmStatic
    @Throws(RdfException::class, IOException::class)
    public fun parseStreaming(inputStream: InputStream, format: RdfFormat, baseIri: String?): Sequence<RdfTriple> =
        parseStreaming(inputStream, format.formatName, baseIri)

    // === DATASET PARSING (QUAD FORMATS) ===

    /**
     * Parse RDF dataset (with named graphs) from a string into a new in-memory [Dataset].
     *
     * @param format The RDF dataset format: TRIG (default), N-QUADS or JSON-LD
     * @throws RdfFormatException if parsing fails or format is not supported
     * @throws RdfProviderException if no SPARQL-capable in-memory provider is registered ([memory])
     * @throws IllegalArgumentException if the format is not a quad format
     */
    @JvmStatic
    @JvmOverloads
    @Throws(RdfException::class)
    public fun parseDataset(data: String, format: String = "TRIG"): Dataset {
        RdfParsing.quadFormat(format, "parse()")
        return RdfParsing.newDataset { repository -> RdfParsing.dataset(repository, data.byteInputStream(), format, null) }
    }

    /**
     * Parse RDF dataset from a string (type-safe [RdfFormat] overload).
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     */
    @JvmStatic
    @Throws(RdfException::class)
    public fun parseDataset(data: String, format: RdfFormat): Dataset = parseDataset(data, format.formatName)

    /**
     * Parse RDF dataset (with named graphs) from a file.
     * Relative IRIs resolve against the file's absolute `file:` URI. The repository is closed if parsing fails.
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     * @throws java.io.FileNotFoundException if the file does not exist
     * @throws IOException if reading the file fails
     */
    @JvmStatic
    @JvmOverloads
    @Throws(RdfException::class, IOException::class)
    public fun parseDatasetFromFile(filePath: String, format: String = "TRIG"): Dataset =
        RdfFactorySupport.parseDatasetFromFile(filePath, format)

    /**
     * Parse RDF dataset from a file (type-safe [RdfFormat] overload).
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     * @throws IOException if the file does not exist or cannot be read
     */
    @JvmStatic
    @Throws(RdfException::class, IOException::class)
    public fun parseDatasetFromFile(filePath: String, format: RdfFormat): Dataset =
        parseDatasetFromFile(filePath, format.formatName)

    /**
     * Parse RDF dataset (with named graphs) from a URL.
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     * @throws IllegalArgumentException if the URL is malformed, its scheme is not allowed or the format is not a quad format
     * @throws RdfAddressRefusedException if [UrlLoadOptions.addressPolicy] refuses the URL or a redirect target
     * @throws RdfInputTooLargeException if the body exceeds [UrlLoadOptions.maxBytes]
     * @throws RdfHttpStatusException if the server answers with a non-2xx status
     * @throws RdfLoadTimeoutException if loading exceeds [UrlLoadOptions.totalTimeoutMillis]
     * @throws IOException if network access fails
     */
    @JvmStatic
    @JvmOverloads
    @Throws(RdfException::class, IOException::class)
    public fun parseDatasetFromUrl(
        url: String,
        format: String = "TRIG",
        options: UrlLoadOptions = UrlLoadOptions.DEFAULT,
    ): Dataset = RdfUrlParsing.dataset(url, format, options)

    /**
     * Parse RDF dataset from a URL (type-safe [RdfFormat] overload).
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     * @throws IOException if network access fails or [options] refuse the load (see [UrlLoadOptions])
     */
    @JvmStatic
    @JvmOverloads
    @Throws(RdfException::class, IOException::class)
    public fun parseDatasetFromUrl(
        url: String,
        format: RdfFormat,
        options: UrlLoadOptions = UrlLoadOptions.DEFAULT
    ): Dataset = parseDatasetFromUrl(url, format.formatName, options)

    /**
     * Parse RDF dataset (with named graphs) from an input stream into [repository].
     * The caller owns [inputStream]: it is read but not closed.
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     * @throws IOException if reading [inputStream] fails
     */
    @JvmStatic
    @Throws(RdfException::class, IOException::class)
    public fun parseDataset(repository: RdfRepository, inputStream: InputStream, format: String): Unit {
        parseDataset(repository, inputStream, format, null)
    }

    /**
     * Parse an RDF dataset from an input stream into [repository], resolving relative IRIs against [baseIri].
     * The caller owns [inputStream]: it is read but not closed.
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     * @throws IOException if reading [inputStream] fails
     */
    @JvmStatic
    @Throws(RdfException::class, IOException::class)
    public fun parseDataset(
        repository: RdfRepository,
        inputStream: InputStream,
        format: String,
        baseIri: String?
    ): Unit {
        RdfParsing.dataset(repository, inputStream, format, baseIri)
    }

    /**
     * Parse RDF dataset from an input stream into [repository] (type-safe [RdfFormat] overload).
     *
     * @throws RdfFormatException if parsing fails or format is not supported
     * @throws IOException if reading [inputStream] fails
     */
    @JvmStatic
    @Throws(RdfException::class, IOException::class)
    public fun parseDataset(repository: RdfRepository, inputStream: InputStream, format: RdfFormat): Unit {
        parseDataset(repository, inputStream, format.formatName)
    }

    /** Type-safe [parseDataset] into a repository with a base IRI for relative references. */
    @JvmStatic
    @Throws(RdfException::class, IOException::class)
    public fun parseDataset(
        repository: RdfRepository,
        inputStream: InputStream,
        format: RdfFormat,
        baseIri: String?
    ): Unit {
        parseDataset(repository, inputStream, format.formatName, baseIri)
    }

    // === DEFAULT PROVIDER MANAGEMENT ===

    /**
     * Set the default RDF provider for factory methods.
     */
    @JvmStatic
    public fun setDefaultProvider(provider: String): Unit {
        DefaultRdfProvider.set(provider)
    }

    /**
     * Get the current default RDF provider.
     */
    @JvmStatic
    public fun getDefaultProvider(): String = DefaultRdfProvider.get()

    // === BUILDER CLASSES ===

    /**
     * Builder for configuring individual RDF repositories.
     *
     * Supports arbitrary provider-specific [option] and [secret] entries so remote and custom providers
     * (such as `sparql` or `grit`) can be configured cleanly without encoding credentials in URI query strings.
     */
    public class RdfRepositoryBuilder(
        defaultRegistry: ProviderRegistry = RdfProviderRegistry
    ) {
        /** Explicit provider identifier (e.g. `"jena"`, `"rdf4j"`, `"grit"`, `"sparql"`). */
        public var providerId: String? = null
        /** Explicit provider variant identifier (e.g. `"memory"`, `"tdb2"`, `"native"`). */
        public var variantId: String? = null
        /** Capability requirements used when selecting a provider automatically. */
        public var requirements: ProviderRequirements = ProviderRequirements()
        /** Storage path or endpoint location passed as the `"location"` option when non-null. */
        public var location: String? = null
        /** Whether to request inference support (passed as the `"inference"` option). */
        public var inference: Boolean = false
        /** Provider registry used to resolve and instantiate the repository. */
        public var registry: ProviderRegistry = defaultRegistry

        private val customOptions: MutableMap<String, String> = LinkedHashMap()

        /** Set [providerId] using a typed [ProviderId]. */
        public fun provider(id: ProviderId): RdfRepositoryBuilder = apply {
            providerId = id.value
        }

        /** Set [variantId] using a typed [VariantId]. */
        public fun variant(id: VariantId): RdfRepositoryBuilder = apply {
            variantId = id.value
        }

        /** Add a single provider-specific option. */
        public fun option(key: String, value: String): RdfRepositoryBuilder = apply {
            require(key.isNotBlank()) { "Option key must not be blank" }
            customOptions[key] = value
        }

        /** Add multiple provider-specific options. */
        public fun options(values: Map<String, String>): RdfRepositoryBuilder = apply {
            values.forEach { (k, v) -> option(k, v) }
        }

        /**
         * Supply a sensitive provider option (such as a bearer token or API key) via [supplier],
         * keeping credentials out of URLs and log output.
         */
        public fun secret(key: String, supplier: () -> String): RdfRepositoryBuilder = apply {
            option(key, supplier())
        }

        internal fun snapshotOptions(): Map<String, String> = LinkedHashMap(customOptions)

        /** The repository this builder describes. @throws RdfProviderException if no registered provider matches. */
        @Throws(RdfException::class)
        public fun build(): RdfRepository = RdfFactorySupport.buildRepository(this)
    }
}
