// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdf4j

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
import com.apicatalog.rdf.RdfResource
import com.apicatalog.rdf.RdfValue
import com.geoknoesis.kastor.rdf.InternalKastorApi
import com.geoknoesis.kastor.rdf.JsonLdExpandedCheck
import com.geoknoesis.kastor.rdf.ParseErrorDetails
import com.geoknoesis.kastor.rdf.RdfFormatException
import org.eclipse.rdf4j.model.Resource
import org.eclipse.rdf4j.model.Statement
import org.eclipse.rdf4j.model.Value
import org.eclipse.rdf4j.model.ValueFactory
import org.eclipse.rdf4j.model.impl.SimpleValueFactory
import org.eclipse.rdf4j.rio.RDFParseException
import java.io.InputStream

/**
 * How Kastor's RDF4J parses read JSON-LD in a **single expansion pass**:
 *
 * 1. The input stream is read up to [MAX_DOCUMENT_BYTES] (64 MiB).
 * 2. Titanium expands the JSON-LD document **once** with a refusing document loader (no remote or local context
 *    fetching) and `undefinedTermsPolicy = Fail` (matching the Jena provider).
 * 3. [JsonLdExpandedCheck] validates the expanded form so no statement with a relative/malformed IRI or ill-formed
 *    language tag is silently dropped.
 * 4. The already-expanded `JsonArray` is converted directly to RDF quads via Titanium's [NodeMapBuilder] and
 *    [JsonLdToRdf] (without a second context-expansion pass) and mapped directly into document-scoped RDF4J
 *    [Statement]s.
 */
@OptIn(InternalKastorApi::class)
internal object Rdf4jJsonLd {
    private const val XSD_STRING = "http://www.w3.org/2001/XMLSchema#string"

    /** Titanium's own tests: toRdf keeps a term only when they pass. */
    private object Titanium : JsonLdExpandedCheck.Processor {
        private val validation = JsonLdOptions().uriValidation
        override fun isAbsoluteIri(iri: String) = com.apicatalog.jsonld.uri.UriUtils.isAbsoluteUri(iri, validation)
        override fun isWellFormedLanguageTag(tag: String) = com.apicatalog.jsonld.lang.LanguageTag.isWellFormed(tag)
    }

    /** Defense-in-depth refusing loader configured on Rio parsers (see [Rdf4jFormatSupport]). */
    val REFUSING_DOCUMENT_LOADER = no.hasmac.jsonld.loader.DocumentLoader { url, _ ->
        throw no.hasmac.jsonld.JsonLdError(
            no.hasmac.jsonld.JsonLdErrorCode.LOADING_REMOTE_CONTEXT_FAILED,
            "JSON-LD context <$url> was not loaded: Kastor never loads remote or local JSON-LD documents; " +
                "put the context inline",
        )
    }

    /** Default maximum JSON-LD document size buffered in memory (64 MiB). */
    internal const val MAX_DOCUMENT_BYTES: Long = 64L * 1024L * 1024L

    /**
     * Parses a JSON-LD document in a single expansion pass and delivers document-scoped RDF4J [Statement]s to [handle].
     */
    @Suppress("DEPRECATION") // Titanium 1.x marks com.apicatalog.rdf.* deprecated without a 1.x replacement on JsonLdToRdf.
    fun parseToHandler(
        input: InputStream,
        baseIri: String,
        handle: (Statement) -> Unit,
        maxBytes: Long = MAX_DOCUMENT_BYTES,
    ) {
        val baseUri = if (baseIri.isNotEmpty()) parseBaseUri(baseIri) else null
        val bytes = readBoundedBytes(input, maxBytes)
        val options = JsonLdOptions(TITANIUM_REFUSING_LOADER).also { opts ->
            opts.undefinedTermsPolicy = JsonLdOptions.ProcessingPolicy.Fail
            if (baseUri != null) opts.base = baseUri
        }
        val expanded = try {
            JsonLd.expand(JsonDocument.of(java.io.ByteArrayInputStream(bytes))).options(options).get()
        } catch (e: JsonLdError) {
            val undefined = e.code == JsonLdErrorCode.UNDEFINED_TERM
            throw RDFParseException(
                if (undefined) JsonLdExpandedCheck.undefinedTermProblem(e.message) else "Could not parse JSONLD: ${e.message}",
                e,
            )
        }
        JsonLdExpandedCheck.problem(expanded, Titanium)?.let { throw RDFParseException(it) }
        val dataset: RdfDataset = try {
            val nodeMap = NodeMapBuilder.with(expanded, NodeMap()).build()
            JsonLdToRdf.with(nodeMap, TitaniumRdf.createDataset())
                .produceGeneralizedRdf(options.isProduceGeneralizedRdf)
                .rdfDirection(options.rdfDirection)
                .uriValidation(options.uriValidation)
                .build()
        } catch (e: JsonLdError) {
            throw RDFParseException("Could not parse JSONLD: ${e.message}", e)
        }
        emitStatements(dataset, handle)
    }

    @Suppress("DEPRECATION")
    private fun emitStatements(dataset: RdfDataset, handle: (Statement) -> Unit) {
        val vf = SimpleValueFactory.getInstance()
        val nodes = DocumentBlankNodes()
        for (quad in dataset.toList()) {
            val stmt = toRdf4jStatement(quad, vf)
            try {
                handle(nodes.statement(stmt))
            } catch (e: RDFParseException) {
                throw e
            } catch (e: RuntimeException) {
                throw Rdf4jFormatSupport.wrapHandlerFailure(e)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun toRdf4jStatement(quad: com.apicatalog.rdf.RdfNQuad, vf: ValueFactory): Statement = try {
        val subject = toRdf4jResource(quad.subject, vf)
        val predicate = vf.createIRI(quad.predicate.value)
        val obj = toRdf4jValue(quad.`object`, vf)
        val graph = quad.graphName.orElse(null)?.let { toRdf4jResource(it, vf) }
        if (graph != null) vf.createStatement(subject, predicate, obj, graph) else vf.createStatement(subject, predicate, obj)
    } catch (e: IllegalArgumentException) {
        throw RDFParseException("Invalid RDF term in JSON-LD: ${e.message}", e)
    }

    @Suppress("DEPRECATION")
    private fun toRdf4jResource(resource: RdfResource, vf: ValueFactory): Resource = when {
        resource.isBlankNode -> vf.createBNode(resource.value.removePrefix("_:"))
        resource.isIRI -> vf.createIRI(resource.value)
        else -> throw RDFParseException("Unsupported JSON-LD resource term: $resource")
    }

    @Suppress("DEPRECATION")
    private fun toRdf4jValue(value: RdfValue, vf: ValueFactory): Value = when {
        value.isBlankNode -> vf.createBNode(value.value.removePrefix("_:"))
        value.isIRI -> vf.createIRI(value.value)
        value.isLiteral -> {
            val lit = value.asLiteral()
            val lang = lit.language.orElse(null)
            val datatype = lit.datatype
            when {
                !lang.isNullOrEmpty() -> vf.createLiteral(lit.value, lang)
                !datatype.isNullOrEmpty() && datatype != XSD_STRING -> vf.createLiteral(lit.value, vf.createIRI(datatype))
                else -> vf.createLiteral(lit.value)
            }
        }
        else -> throw RDFParseException("Unsupported JSON-LD RDF term: $value")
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

    internal fun readBoundedBytes(input: InputStream, maxBytes: Long = MAX_DOCUMENT_BYTES): ByteArray {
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

    private val TITANIUM_REFUSING_LOADER = com.apicatalog.jsonld.loader.DocumentLoader { url, _ ->
        throw JsonLdError(
            JsonLdErrorCode.LOADING_REMOTE_CONTEXT_FAILED,
            "JSON-LD context <$url> was not loaded: Kastor never loads remote or local JSON-LD documents; " +
                "put the context inline",
        )
    }
}
