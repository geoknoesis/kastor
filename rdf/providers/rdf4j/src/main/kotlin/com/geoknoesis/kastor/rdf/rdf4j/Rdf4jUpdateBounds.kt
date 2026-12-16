// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdf4j

import com.geoknoesis.kastor.rdf.RdfAddressRefusedException
import com.geoknoesis.kastor.rdf.SparqlFunctionLibrary
import com.geoknoesis.kastor.rdf.UrlLoadOptions
import com.geoknoesis.kastor.rdf.UrlLoadSupport
import org.eclipse.rdf4j.common.exception.RDF4JException
import org.eclipse.rdf4j.model.Resource
import org.eclipse.rdf4j.model.Triple
import org.eclipse.rdf4j.query.Dataset
import org.eclipse.rdf4j.query.Update
import org.eclipse.rdf4j.query.UpdateExecutionException
import org.eclipse.rdf4j.query.algebra.Load
import org.eclipse.rdf4j.query.algebra.Modify
import org.eclipse.rdf4j.query.algebra.UpdateExpr
import org.eclipse.rdf4j.query.impl.SimpleDataset
import org.eclipse.rdf4j.repository.RepositoryConnection
import org.eclipse.rdf4j.repository.base.RepositoryConnectionWrapper
import org.eclipse.rdf4j.repository.sail.SailRepositoryConnection
import org.eclipse.rdf4j.repository.sail.SailUpdate
import org.eclipse.rdf4j.repository.sail.helpers.SailUpdateExecutor
import org.eclipse.rdf4j.rio.Rio
import java.io.IOException

/**
 * Runs a SPARQL `UPDATE` on RDF4J with the bounds of Kastor's sandboxed queries on every `Modify` `WHERE` clause and
 * through Kastor's URL policy + safe parser on every `LOAD` operation (parity with Jena's `JenaUpdateBounds`).
 *
 * - **`LOAD`**: validates and fetches the source through [UrlLoadSupport.read] under `options` (blocking `file:`,
 *   loopback, private/link-local/metadata addresses, enforcing byte/time caps), parses through
 *   [Rdf4jFormatSupport.parser] (XXE/DOCTYPE hardening, no remote JSON-LD contexts, bounded numeric literals, RDF 1.2
 *   validation), and inserts statements into the target graph (or default/statement context) inside the active
 *   transaction. Honors `SILENT` identically to Jena.
 * - **`Modify` (`DELETE`/`INSERT ... WHERE`)**: statically refuses `SERVICE`, `SERVICE SILENT`, custom aggregates,
 *   excessive property-path closures, and excessive triple terms via [Rdf4jQuerySandbox.refusal]. On Kastor-created
 *   stores (`sandboxCapable`), evaluates `WHERE` inside [Rdf4jFunctionScope.with] so [KastorEvaluationStrategy]
 *   enforces [Rdf4jSandboxFunctions] and [Rdf4jEvaluationBounds].
 */
internal object Rdf4jUpdateBounds {

    fun execute(
        conn: RepositoryConnection,
        prepared: Update,
        repo: Rdf4jRepository,
        options: UrlLoadOptions,
    ) {
        val sailUpdate = prepared as? SailUpdate
        val sailConn = unwrapSailConnection(conn)
        if (sailUpdate == null || sailConn == null) {
            // Non-Sail wrapped RDF4J repository (e.g. HTTPRepository): refuse LOAD updates rather than
            // silently bypassing UrlLoadOptions SSRF validation.
            val rawQuery = prepared.toString()
            if (Regex("""(?i)\bLOAD\b""").containsMatchIn(rawQuery)) {
                throw UpdateExecutionException(
                    "SPARQL LOAD is not permitted on wrapped non-Sail RDF4J repositories because UrlLoadOptions SSRF bounds cannot be enforced"
                )
            }
            prepared.execute()
            return
        }
        val parsed = sailUpdate.parsedUpdate
        val datasetMapping = parsed.datasetMapping
        val executor = SailUpdateExecutor(sailConn.sailConnection, sailConn.valueFactory, sailConn.parserConfig)
        for (expr in parsed.updateExprs) {
            val dataset = mergeDataset(sailUpdate.dataset, datasetMapping[expr])
            when (expr) {
                is Load -> executeLoad(expr, conn, repo, options)
                is Modify -> executeModify(expr, dataset, sailUpdate, executor, repo)
                else -> executeOther(expr, dataset, sailUpdate, executor)
            }
        }
    }

    private fun unwrapSailConnection(conn: RepositoryConnection): SailRepositoryConnection? =
        generateSequence(conn) { (it as? RepositoryConnectionWrapper)?.delegate }
            .filterIsInstance<SailRepositoryConnection>()
            .firstOrNull()

    private fun mergeDataset(override: Dataset?, declared: Dataset?): Dataset? {
        if (override == null) return declared
        if (declared == null) return override
        return SimpleDataset().apply {
            override.defaultGraphs.forEach(::addDefaultGraph)
            override.namedGraphs.forEach(::addNamedGraph)
            override.defaultRemoveGraphs.forEach(::addDefaultRemoveGraph)
            override.defaultInsertGraph?.let { defaultInsertGraph = it }
        }
    }

    private fun executeModify(
        expr: Modify,
        dataset: Dataset?,
        update: SailUpdate,
        executor: SailUpdateExecutor,
        repo: Rdf4jRepository,
    ) {
        Rdf4jQuerySandbox.refusal(expr.whereExpr)?.let { throw UpdateExecutionException(it) }
        val run = {
            try {
                executor.executeUpdate(expr, dataset, update.bindings, update.includeInferred, update.maxExecutionTime)
            } catch (e: RDF4JException) {
                throw UpdateExecutionException(e)
            } catch (e: IOException) {
                throw UpdateExecutionException(e)
            }
        }
        if (repo.sandboxCapable) {
            Rdf4jFunctionScope.with(
                SparqlFunctionLibrary.EMPTY,
                0,
                Long.MAX_VALUE,
                repo.clock,
                { _, _, _ -> throw IllegalStateException("SPARQL UPDATE has no custom functions") },
                dataset,
                emptySet(),
                run,
            )
        } else {
            run()
        }
    }

    private fun executeOther(
        expr: UpdateExpr,
        dataset: Dataset?,
        update: SailUpdate,
        executor: SailUpdateExecutor,
    ) {
        try {
            executor.executeUpdate(expr, dataset, update.bindings, update.includeInferred, update.maxExecutionTime)
        } catch (e: RDF4JException) {
            if (!expr.isSilent) throw UpdateExecutionException(e)
        } catch (e: IOException) {
            if (!expr.isSilent) throw UpdateExecutionException(e)
        }
    }

    private fun executeLoad(
        expr: Load,
        conn: RepositoryConnection,
        repo: Rdf4jRepository,
        options: UrlLoadOptions,
    ) {
        val source = expr.source.value.stringValue()
        val dest = expr.graph?.value as? Resource
        try {
            UrlLoadSupport.read(source, options) { body, finalUrl, contentType ->
                val declared = contentType?.substringBefore(';')?.trim()
                    ?.takeUnless { finalUrl.startsWith("file:", ignoreCase = true) }
                val format = declared?.let { Rio.getParserFormatForMIMEType(it).orElse(null) }
                    ?: Rio.getParserFormatForFileName(finalUrl).orElse(null)
                    ?: throw UpdateExecutionException("LOAD <$source>: the syntax of the document is not known")
                Rdf4jFormatSupport.parseInput(format, body, finalUrl) { statement ->
                    Rdf4jFormatSupport.checkedTriples(statement, null)
                    repo.noteQuotedWrite(Rdf4jTerms.quotedLevel(statement.subject, statement.`object`))
                    if (statement.`object` is Triple) repo.noteTripleValue()
                    repo.noteWrittenValue(statement.subject)
                    repo.noteWrittenValue(statement.`object`)
                    val context = dest ?: statement.context
                    if (context != null) {
                        conn.add(statement.subject, statement.predicate, statement.`object`, context)
                    } else {
                        conn.add(statement.subject, statement.predicate, statement.`object`)
                    }
                }
            }
        } catch (e: RdfAddressRefusedException) {
            if (!expr.isSilent) throw UpdateExecutionException(e.message, e)
        } catch (e: IOException) {
            // Do not leak whether a host answered or a local file exists.
            if (!expr.isSilent) throw UpdateExecutionException("LOAD <$source>: the document could not be loaded")
        } catch (e: UpdateExecutionException) {
            if (!expr.isSilent) throw e
        } catch (e: Exception) {
            if (!expr.isSilent) throw UpdateExecutionException(e.message, e)
        }
    }
}
