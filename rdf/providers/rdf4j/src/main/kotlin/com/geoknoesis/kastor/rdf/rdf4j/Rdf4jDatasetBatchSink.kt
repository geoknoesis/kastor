// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdf4j

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfRepository
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.SkolemGraphs
import org.eclipse.rdf4j.model.BNode
import org.eclipse.rdf4j.model.Statement
import org.eclipse.rdf4j.model.Triple
import org.eclipse.rdf4j.rio.ParserConfig
import org.eclipse.rdf4j.rio.RDFFormat
import org.eclipse.rdf4j.rio.helpers.XMLParserSettings
import java.io.InputStream
import java.util.UUID

/**
 * XML parser hardening and batched foreign-repository dataset parsing helpers for [Rdf4jFormatSupport].
 * Kept in a dedicated file so [Rdf4jFormatSupport] stays within the complexity baseline.
 */
internal object Rdf4jParsingHelpers {

    /** Triples per graph added to a foreign repository at a time by [parseForeignDataset]. */
    private const val DATASET_BATCH_SIZE = 1_000

    /** Triples buffered across all graphs before every buffer is flushed. */
    private const val DATASET_BUFFER_LIMIT = 10_000

    /** Explicitly disables DOCTYPE declarations and external XML entities on every Rio parser. */
    fun hardenXmlParser(config: ParserConfig) {
        config.set(XMLParserSettings.DISALLOW_DOCTYPE_DECL, true)
        config.set(XMLParserSettings.LOAD_EXTERNAL_DTD, false)
        config.set(XMLParserSettings.EXTERNAL_GENERAL_ENTITIES, false)
        config.set(XMLParserSettings.EXTERNAL_PARAMETER_ENTITIES, false)
        config.set(XMLParserSettings.SECURE_PROCESSING, true)
    }

    /**
     * Parses a dataset into a non-[Rdf4jRepository] target using transactional batched writes (matching Jena's
     * `BatchingDatasetSink`), or full buffering before write when the target does not support transactions.
     */
    fun parseForeignDataset(
        repository: RdfRepository,
        inputStream: InputStream,
        format: String,
        rdf4jFormat: RDFFormat,
        baseIri: String,
    ) {
        val load = UUID.randomUUID().toString().replace("-", "")
        if (repository.getCapabilities().supportsTransactions) {
            repository.transaction {
                val sink = BatchingDatasetSink(this, load)
                Rdf4jFormatSupport.parseStatements(format, rdf4jFormat, inputStream, baseIri, sink::accept)
                sink.flushAll()
            }
            return
        }
        // Repositories without transactions: parse fully first so a syntax error never leaves partial data.
        val buffered = LinkedHashMap<Iri?, MutableList<RdfTriple>>()
        val seen = HashMap<Iri?, HashSet<Triple>>()
        Rdf4jFormatSupport.parseStatements(format, rdf4jFormat, inputStream, baseIri) { statement ->
            val graph = graphOf(statement, load)
            val triples = Rdf4jFormatSupport.checkedTriples(statement, seen.getOrPut(graph) { HashSet() })
            buffered.getOrPut(graph) { ArrayList() }.addAll(triples)
        }
        buffered.forEach { (graph, triples) ->
            if (graph == null) repository.editDefaultGraph().addTriples(triples) else repository.editGraph(graph).addTriples(triples)
        }
    }

    private fun graphOf(statement: Statement, load: String): Iri? = when (val ctx = statement.context) {
        null -> null
        is BNode -> Iri(SkolemGraphs.skolemGraphName(load, ctx.id))
        else -> Iri(ctx.stringValue())
    }

    private class BatchingDatasetSink(
        private val target: RdfRepository,
        private val load: String,
    ) {
        private val pending = LinkedHashMap<Iri?, MutableList<RdfTriple>>()
        private val seen = HashMap<Iri?, HashSet<Triple>>()
        private var buffered = 0

        fun accept(statement: Statement) {
            val graph = graphOf(statement, load)
            val triples = Rdf4jFormatSupport.checkedTriples(statement, seen.getOrPut(graph) { HashSet() })
            val batch = pending.getOrPut(graph) { ArrayList() }
            batch.addAll(triples)
            buffered += triples.size
            if (batch.size >= DATASET_BATCH_SIZE) flush(graph)
            if (buffered >= DATASET_BUFFER_LIMIT) flushAll()
        }

        private fun flush(graph: Iri?) {
            val batch = pending.remove(graph) ?: return
            buffered -= batch.size
            if (graph == null) target.editDefaultGraph().addTriples(batch) else target.editGraph(graph).addTriples(batch)
        }

        fun flushAll() = pending.keys.toList().forEach(::flush)
    }
}
