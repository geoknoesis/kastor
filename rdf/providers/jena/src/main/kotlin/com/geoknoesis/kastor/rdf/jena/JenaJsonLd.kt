// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.jena

import com.apicatalog.jsonld.JsonLd
import com.apicatalog.jsonld.JsonLdError
import com.apicatalog.jsonld.JsonLdErrorCode
import com.apicatalog.jsonld.JsonLdOptions
import com.apicatalog.jsonld.deseralization.JsonLdToRdf
import com.apicatalog.jsonld.document.JsonDocument
import com.apicatalog.jsonld.flattening.NodeMap
import com.apicatalog.jsonld.flattening.NodeMapBuilder
import com.apicatalog.rdf.Rdf as TitaniumRdf
import com.apicatalog.rdf.RdfDataset
import com.apicatalog.rdf.RdfValue
import com.geoknoesis.kastor.rdf.InternalKastorApi
import com.geoknoesis.kastor.rdf.JsonLdExpandedCheck
import com.geoknoesis.kastor.rdf.ParseErrorDetails
import com.geoknoesis.kastor.rdf.RdfFormatException
import org.apache.jena.graph.Node
import org.apache.jena.graph.NodeFactory
import org.apache.jena.graph.Triple
import org.apache.jena.riot.RiotException
import org.apache.jena.riot.system.StreamRDF
import org.apache.jena.sparql.core.Quad

/**
 * How Kastor's Jena parses read JSON-LD in a **single expansion pass**:
 *
 * 1. The input stream is read up to [MAX_DOCUMENT_BYTES] (64 MiB).
 * 2. Titanium expands the JSON-LD document **once** with a refusing document loader (no remote or local context
 *    fetching) and `undefinedTermsPolicy = Fail`.
 * 3. [JsonLdExpandedCheck] validates the expanded form so no statement with a relative/malformed IRI or ill-formed
 *    language tag is silently dropped.
 * 4. The already-expanded `JsonArray` is converted directly to RDF quads via Titanium's [NodeMapBuilder] and
 *    [JsonLdToRdf] (without a second context-expansion pass) and emitted straight into Jena's [StreamRDF] sink using
 *    [JenaLiteralBounds.BoundedFactory].
 */
@OptIn(InternalKastorApi::class)
internal object JenaJsonLd {
    private const val XSD_STRING = "http://www.w3.org/2001/XMLSchema#string"

    /** Titanium's own tests: toRdf keeps a term only when they pass (with the options of [options]). */
    private object Titanium : JsonLdExpandedCheck.Processor {
        private val validation = JsonLdOptions().uriValidation
        override fun isAbsoluteIri(iri: String) = com.apicatalog.jsonld.uri.UriUtils.isAbsoluteUri(iri, validation)
        override fun isWellFormedLanguageTag(tag: String) = com.apicatalog.jsonld.lang.LanguageTag.isWellFormed(tag)
    }

    /** Default maximum JSON-LD document size buffered in memory (64 MiB). */
    internal const val MAX_DOCUMENT_BYTES: Long = 64L * 1024L * 1024L

    /**
     * Titanium's options for one parse: a document loader that refuses everything (see [JenaParsing.noRemoteDocuments]),
     * undefined terms as errors and, when [baseIri] is given, that base.
     */
    fun options(baseIri: String?): JsonLdOptions = JsonLdOptions(REFUSING_DOCUMENT_LOADER).also { options ->
        // A key that expands to no IRI fails the expansion instead of being dropped (JsonLdExpandedCheck).
        options.undefinedTermsPolicy = JsonLdOptions.ProcessingPolicy.Fail
        if (baseIri != null) options.base = parseBaseUri(baseIri)
    }

    private fun parseBaseUri(baseIri: String): java.net.URI = try {
        java.net.URI(baseIri)
    } catch (e: java.net.URISyntaxException) {
        throw RdfFormatException.ParseError(
            ParseErrorDetails(message = "Invalid JSON-LD base IRI '$baseIri': ${e.message}", format = "JSON-LD", cause = e),
        )
    } catch (e: IllegalArgumentException) {
        throw RdfFormatException.ParseError(
            ParseErrorDetails(message = "Invalid JSON-LD base IRI '$baseIri': ${e.message}", format = "JSON-LD", cause = e),
        )
    }

    internal fun readBoundedBytes(input: java.io.InputStream, maxBytes: Long = MAX_DOCUMENT_BYTES): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) {
                throw RdfFormatException.ParseError(
                    ParseErrorDetails(
                        message = "JSON-LD document exceeds the maximum buffered size of $maxBytes bytes",
                        format = "JSON-LD",
                    ),
                )
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private val REFUSING_DOCUMENT_LOADER = com.apicatalog.jsonld.loader.DocumentLoader { url, _ ->
        throw JsonLdError(
            JsonLdErrorCode.LOADING_REMOTE_CONTEXT_FAILED,
            "JSON-LD context <$url> was not loaded: Kastor never loads remote or local JSON-LD documents; " +
                "put the context inline",
        )
    }

    /**
     * Parses a JSON-LD document in a single expansion pass and emits all resulting triples/quads to [output].
     */
    @Suppress("DEPRECATION") // Titanium 1.x marks com.apicatalog.rdf.* deprecated without a 1.x replacement on JsonLdToRdf.
    fun parseToStream(
        input: java.io.InputStream,
        baseIri: String?,
        output: StreamRDF,
        maxBytes: Long = MAX_DOCUMENT_BYTES,
    ) {
        val opts = options(baseIri)
        val bytes = try {
            readBoundedBytes(input, maxBytes)
        } catch (e: java.io.IOException) {
            throw org.apache.jena.atlas.RuntimeIOException(e)
        }
        val expanded = try {
            JsonLd.expand(JsonDocument.of(java.io.ByteArrayInputStream(bytes))).options(opts).get()
        } catch (e: JsonLdError) {
            val undefined = e.code == JsonLdErrorCode.UNDEFINED_TERM
            throw RiotException(if (undefined) JsonLdExpandedCheck.undefinedTermProblem(e.message) else e.message, e)
        }
        JsonLdExpandedCheck.problem(expanded, Titanium)?.let { throw RiotException(it) }
        val dataset: RdfDataset = try {
            val nodeMap = NodeMapBuilder.with(expanded, NodeMap()).build()
            JsonLdToRdf.with(nodeMap, TitaniumRdf.createDataset())
                .produceGeneralizedRdf(opts.isProduceGeneralizedRdf)
                .rdfDirection(opts.rdfDirection)
                .uriValidation(opts.uriValidation)
                .build()
        } catch (e: JsonLdError) {
            throw RiotException(e.message, e)
        }
        emitDataset(dataset, output)
    }

    @Suppress("DEPRECATION")
    private fun emitDataset(dataset: RdfDataset, output: StreamRDF) {
        val factory = JenaLiteralBounds.BoundedFactory()
        output.start()
        for (quad in dataset.toList()) {
            val s = toJenaNode(quad.subject, factory)
            val p = toJenaNode(quad.predicate, factory)
            val o = toJenaNode(quad.`object`, factory)
            val graphOpt = quad.graphName
            if (graphOpt.isPresent) {
                output.quad(Quad.create(toJenaNode(graphOpt.get(), factory), s, p, o))
            } else {
                output.triple(Triple.create(s, p, o))
            }
        }
        output.finish()
    }

    @Suppress("DEPRECATION")
    private fun toJenaNode(value: RdfValue, factory: JenaLiteralBounds.BoundedFactory): Node = when {
        value.isIRI -> factory.createURI(value.value)
        value.isBlankNode -> factory.createBlankNode(value.value.removePrefix("_:"))
        value.isLiteral -> {
            val lit = value.asLiteral()
            val lang = lit.language.orElse(null)
            val datatype = lit.datatype
            when {
                !lang.isNullOrEmpty() -> factory.createLangLiteral(lit.value, lang)
                !datatype.isNullOrEmpty() && datatype != XSD_STRING ->
                    factory.createTypedLiteral(lit.value, NodeFactory.getType(datatype))
                else -> factory.createStringLiteral(lit.value)
            }
        }
        else -> throw RiotException("Unsupported JSON-LD RDF term: $value")
    }
}
