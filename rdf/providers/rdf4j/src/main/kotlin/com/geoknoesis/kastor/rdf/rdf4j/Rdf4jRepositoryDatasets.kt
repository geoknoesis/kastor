// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdf4j

import com.geoknoesis.kastor.rdf.RdfDebug
import com.geoknoesis.kastor.rdf.UpdateQuery
import org.eclipse.rdf4j.model.BNode
import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Statement
import org.eclipse.rdf4j.model.vocabulary.RDF4J
import org.eclipse.rdf4j.query.Dataset
import org.eclipse.rdf4j.query.Query
import org.eclipse.rdf4j.query.QueryLanguage
import org.eclipse.rdf4j.query.Update
import org.eclipse.rdf4j.query.algebra.DeleteData
import org.eclipse.rdf4j.query.algebra.Load
import org.eclipse.rdf4j.query.algebra.Modify
import org.eclipse.rdf4j.query.algebra.TupleExpr
import org.eclipse.rdf4j.query.impl.SimpleDataset
import org.eclipse.rdf4j.repository.RepositoryConnection
import org.eclipse.rdf4j.repository.sail.SailQuery
import org.eclipse.rdf4j.repository.sail.SailUpdate

/** Update text that may introduce RDF-star triple values without them already being stored. */
private val MAY_CREATE_TRIPLE_VALUES: Regex = Regex("<<|(?i)\\btriple\\s*\\(|\\bload\\b|\\bservice\\b")

/**
 * Gives a prepared query Kastor's dataset: outside `GRAPH`, patterns read the repository's default graph only
 * (statements without a context), and inside `GRAPH` they read the IRI-named graphs.
 */
internal fun <Q : Query> Rdf4jRepository.applyKastorDataset(query: Q, conn: RepositoryConnection): Q {
    val parsed = (query as? SailQuery)?.parsedQuery ?: return query
    if (parsed.dataset != null) return query
    kastorDataset(parsed.tupleExpr, conn)?.let(query::setDataset)
    return query
}

/**
 * Kastor's dataset for a query without dataset clauses whose algebra is [expr]; null when the query runs without a
 * dataset.
 */
internal fun Rdf4jRepository.kastorDataset(expr: TupleExpr, conn: RepositoryConnection): Dataset? {
    val reads = GraphReads.of(expr)
    if (reads.named && !reads.default && holdsNoBlankContexts) return null
    val dataset = SimpleDataset()
    dataset.addDefaultGraph(RDF4J.NIL)
    if (reads.named) iriContexts(conn).forEach(dataset::addNamedGraph)
    return dataset
}

/**
 * Gives every operation of a prepared SPARQL `UPDATE` Kastor's dataset: outside `GRAPH`, `WHERE` matches the default
 * graph only, and default template additions/removals target the default graph (or the `WITH` graph).
 */
internal fun Rdf4jRepository.applyKastorUpdateDataset(update: Update, conn: RepositoryConnection, sparql: String): Update {
    val parsed = (update as? SailUpdate)?.parsedUpdate ?: return update
    val nil = RDF4J.NIL
    fun storeGraphs(index: Int): () -> Set<IRI> = { iriContexts(conn, reuse = index == 0) }
    val using: List<Boolean> by lazy { usingClauses(sparql).takeIf { it.size == parsed.updateExprs.size }.orEmpty() }
    for ((index, expr) in parsed.updateExprs.withIndex()) {
        val declared = parsed.datasetMapping[expr]
        val dataset: Dataset? = when (expr) {
            is DeleteData ->
                if (declared == null) UpdateDataset(removeGraphs = java.util.Collections.singleton<IRI?>(null)) else null
            is Modify -> modifyDataset(expr, declared, index, using, nil, ::storeGraphs)
            else -> null
        }
        if (dataset != null) parsed.map(expr, dataset)
    }
    return update
}

private fun Rdf4jRepository.modifyDataset(
    expr: Modify,
    declared: Dataset?,
    index: Int,
    using: List<Boolean>,
    nil: IRI,
    storeGraphs: (Int) -> () -> Set<IRI>,
): Dataset? {
    val reads = GraphReads.of(expr.whereExpr)
    if (declared == null && reads.named && !reads.default && holdsNoBlankContexts) {
        return UpdateDataset(removeGraphs = setOf(nil))
    }
    if (declared == null) {
        return UpdateDataset(
            defaultGraphs = setOf(nil),
            removeGraphs = setOf(nil),
            storeGraphs = if (reads.named) storeGraphs(index) else null,
        )
    }
    val withGraphOnly = declared.defaultInsertGraph != null && declared.namedGraphs.isEmpty() &&
        declared.defaultGraphs == setOf(declared.defaultInsertGraph)
    val needsNamed = withGraphOnly && reads.named && !using.getOrElse(index) { true }
    val needsRemove = declared.defaultRemoveGraphs.isEmpty()
    if (!needsNamed && !needsRemove) return null
    return UpdateDataset(
        defaultGraphs = declared.defaultGraphs,
        removeGraphs = if (needsRemove) setOf(nil) else declared.defaultRemoveGraphs,
        insertGraph = declared.defaultInsertGraph,
        storeGraphs = if (needsNamed) storeGraphs(index) else null,
        declaredNamedGraphs = declared.namedGraphs,
    )
}

/**
 * Dataset of one update operation. [storeGraphs], when given, supplies the named graphs and is asked once, the
 * first time the operation's `WHERE` clause needs them.
 */
private class UpdateDataset(
    private val defaultGraphs: Set<IRI> = emptySet(),
    private val removeGraphs: Set<IRI?> = emptySet(),
    private val insertGraph: IRI? = null,
    storeGraphs: (() -> Set<IRI>)? = null,
    declaredNamedGraphs: Set<IRI> = emptySet(),
) : Dataset {
    private val named: Lazy<Set<IRI>> = if (storeGraphs != null) lazy(storeGraphs) else lazyOf(declaredNamedGraphs)
    override fun getDefaultGraphs(): Set<IRI> = defaultGraphs
    override fun getNamedGraphs(): Set<IRI> = named.value
    @Suppress("UNCHECKED_CAST")
    override fun getDefaultRemoveGraphs(): Set<IRI> = removeGraphs as Set<IRI>
    override fun getDefaultInsertGraph(): IRI? = insertGraph
    override fun toString(): String =
        "UpdateDataset(default=$defaultGraphs, named=${if (named.isInitialized()) named.value else "<store graphs>"}, " +
            "remove=$removeGraphs, insert=$insertGraph)"
}

internal fun Rdf4jRepository.executeUpdate(query: UpdateQuery) {
    withWriteConnection { conn ->
        val startTime = System.currentTimeMillis()
        noteUnvalidatedUpdate()
        val quotedSyntax = MAY_CREATE_TRIPLE_VALUES.containsMatchIn(query.sparql)
        if (quotedSyntax) noteQuotedWrite(QuotedLevel.UNKNOWN)
        rdf4jQueryOperation(query.sparql, "Failed to execute SPARQL UPDATE", "UPDATE") {
            val prepared = applyKastorUpdateDataset(
                conn.prepareUpdate(QueryLanguage.SPARQL, Rdf4jLiteralChecks.requireBoundedUpdate(query.sparql)),
                conn,
                query.sparql,
            )
            val existing = blankContextsToKeep(conn, prepared)
            var failure: Throwable? = null
            try {
                Rdf4jUpdateBounds.execute(conn, prepared, this, updateLoadOptions)
            } catch (e: Throwable) {
                failure = e
                throw e
            } finally {
                if (existing != null && (failure == null || conn.isActive)) {
                    try {
                        skolemizeBlankContexts(conn, existing)
                    } catch (e: Exception) {
                        failure?.addSuppressed(e) ?: throw e
                    }
                }
            }
        }
        if (!quotedSyntax && hasTripleValuesWritten) noteQuotedWrite(QuotedLevel.UNKNOWN)
        RdfDebug.logQueryTrace("UPDATE", query.sparql, null, System.currentTimeMillis() - startTime, null)
    }
}

private fun Rdf4jRepository.blankContextsToKeep(conn: RepositoryConnection, update: Update): Set<BNode>? {
    val parsed = (update as? SailUpdate)?.parsedUpdate ?: return null
    val mayCreate = parsed.updateExprs.any { expr ->
        when (expr) {
            is Load -> expr.graph == null
            is Modify -> expr.insertExpr?.let(::hasVariableContext) ?: false
            else -> false
        }
    }
    if (!mayCreate) return null
    return if (holdsNoBlankContexts) emptySet() else blankContextsOf(conn)
}

internal fun blankContextsOf(conn: RepositoryConnection): Set<BNode> {
    val out = LinkedHashSet<BNode>()
    conn.contextIDs.use { contexts -> while (contexts.hasNext()) (contexts.next() as? BNode)?.let(out::add) }
    return out
}

internal fun enumerateIriContextsOf(conn: RepositoryConnection): Set<IRI> {
    val out = LinkedHashSet<IRI>()
    conn.contextIDs.use { contexts -> while (contexts.hasNext()) (contexts.next() as? IRI)?.let(out::add) }
    return out
}

private fun skolemizeBlankContexts(conn: RepositoryConnection, keep: Set<BNode>) {
    val created = blankContextsOf(conn).filterNot { it in keep }
    if (created.isEmpty()) return
    val load = java.util.UUID.randomUUID().toString().replace("-", "")
    for (blank in created) {
        val name = conn.valueFactory.createIRI(Rdf4jFormatSupport.skolemGraphName(load, blank.id))
        val statements = ArrayList<Statement>()
        conn.getStatements(null, null, null, false, blank).use { result -> result.forEach { statements.add(it) } }
        statements.forEach { conn.add(it.subject, it.predicate, it.`object`, name) }
        conn.clear(blank)
    }
}
