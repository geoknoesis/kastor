// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdf4j

import com.geoknoesis.kastor.rdf.BindingSet
import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.MapBindingSet
import com.geoknoesis.kastor.rdf.RdfDebug
import com.geoknoesis.kastor.rdf.RdfException
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.SandboxedSelectQuery
import com.geoknoesis.kastor.rdf.SandboxedSparqlQuery
import com.geoknoesis.kastor.rdf.SparqlAsk
import com.geoknoesis.kastor.rdf.SparqlConstruct
import com.geoknoesis.kastor.rdf.SparqlDescribe
import com.geoknoesis.kastor.rdf.SparqlQuery
import com.geoknoesis.kastor.rdf.SparqlSelect
import org.eclipse.rdf4j.model.BNode
import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Triple
import org.eclipse.rdf4j.model.vocabulary.RDF4J
import org.eclipse.rdf4j.model.vocabulary.SESAME
import org.eclipse.rdf4j.query.Dataset
import org.eclipse.rdf4j.query.GraphQuery
import org.eclipse.rdf4j.query.Query
import org.eclipse.rdf4j.query.QueryLanguage
import org.eclipse.rdf4j.query.TupleQueryResult
import org.eclipse.rdf4j.query.algebra.DescribeOperator
import org.eclipse.rdf4j.query.algebra.Extension
import org.eclipse.rdf4j.query.algebra.Projection
import org.eclipse.rdf4j.query.algebra.ValueConstant
import org.eclipse.rdf4j.query.algebra.helpers.AbstractQueryModelVisitor
import org.eclipse.rdf4j.query.parser.ParsedQuery
import org.eclipse.rdf4j.query.parser.sparql.SPARQLParser
import org.eclipse.rdf4j.repository.RepositoryConnection
import org.eclipse.rdf4j.repository.sail.SailQuery
import java.time.Duration

internal fun <T> Rdf4jRepository.executeSelectRows(query: SparqlSelect, consume: (Sequence<BindingSet>) -> T): T =
    refusingUnsandboxable(query).withConnection { conn ->
        val sandboxed = query is SandboxedSelectQuery
        val prepared = rdf4jQueryOperation(query.sparql) {
            conn.prepareTupleQuery(QueryLanguage.SPARQL, Rdf4jLiteralChecks.requireBoundedQuery(query.sparql, sandboxed))
        }
        val declared = if (query is SandboxedSelectQuery) checkSandboxed(prepared, query.sparql, query.allowedServiceEndpoints).dataset else null
        val result = withFunctions(query, Long.MAX_VALUE, declared, conn) {
            rdf4jQueryOperation(query.sparql) { applyKastorDataset(prepared, conn).evaluate() }
        }
        result.use { consume(it.rows(query.sparql)) }
    }

internal fun <T> Rdf4jRepository.executeSelectRowsWithBindings(
    query: SparqlSelect,
    bindings: Map<String, RdfTerm>,
    timeout: Duration,
    consume: (Sequence<BindingSet>) -> T,
): T {
    refusingUnsandboxable(query)
    val bound = Rdf4jInitialBindings.bind(query.sparql, bindings)
    val sparql = bound.sparql
    return withConnection { conn ->
        val sandboxed = query is SandboxedSelectQuery
        val prepared = rdf4jQueryOperation(sparql) {
            conn.prepareTupleQuery(QueryLanguage.SPARQL, Rdf4jLiteralChecks.requireBoundedQuery(sparql, sandboxed))
        }
        val declared = if (query is SandboxedSelectQuery) checkSandboxed(prepared, sparql, query.allowedServiceEndpoints).dataset else null
        val deadline = Rdf4jQuerySandbox.deadlineAfter(clock(), timeout)
        val timeLimit = if (deadline == Long.MAX_VALUE) null else Rdf4jTimeLimit(timeout, deadline, clock)
        val result = withFunctions(query, deadline, declared, conn) {
            rdf4jQueryOperation(sparql, timeLimit = timeLimit) {
                applyKastorDataset(prepared, conn)
                bound.placeholders.forEach { (name, value) -> prepared.setBinding(name, value) }
                if (deadline != Long.MAX_VALUE) {
                    prepared.maxExecutionTime = ((timeout.toMillis() + 999) / 1000).coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
                }
                prepared.evaluate()
            }
        }
        result.use { consume(it.rows(sparql, bound.hidden, timeLimit)) }
    }
}

internal fun <T> Rdf4jRepository.executeConstructTriples(query: SparqlConstruct, consume: (Sequence<RdfTriple>) -> T): T =
    refusingUnsandboxable(query).withConnection { conn ->
        val sandbox = query as? SandboxedSparqlQuery
        val prepared = rdf4jQueryOperation(query.sparql) {
            conn.prepareGraphQuery(QueryLanguage.SPARQL, Rdf4jLiteralChecks.requireBoundedQuery(query.sparql, sandbox != null))
        }
        val declared = if (sandbox != null) checkSandboxed(prepared, query.sparql, sandbox.allowedServiceEndpoints).dataset else null
        val result = withFunctions(query, Long.MAX_VALUE, declared, conn) {
            rdf4jQueryOperation(query.sparql) { applyKastorDataset(prepared, conn).evaluate() }
        }
        result.use { consume(it.viewTriples(hashedReifiersRead, constructReifiesWindow).guardedBy(query.sparql)) }
    }

internal fun Rdf4jRepository.executeAsk(query: SparqlAsk): Boolean = refusingUnsandboxable(query).withConnection { conn ->
    val startTime = System.currentTimeMillis()
    val sandbox = query as? SandboxedSparqlQuery
    val prepared = rdf4jQueryOperation(query.sparql, "Failed to prepare SPARQL ASK query", "ASK") {
        conn.prepareBooleanQuery(QueryLanguage.SPARQL, Rdf4jLiteralChecks.requireBoundedQuery(query.sparql, sandbox != null))
    }
    val declared = if (sandbox != null) checkSandboxed(prepared, query.sparql, sandbox.allowedServiceEndpoints).dataset else null
    val result = withFunctions(query, Long.MAX_VALUE, declared, conn) {
        rdf4jQueryOperation(query.sparql, "Failed to execute SPARQL ASK query", "ASK") {
            applyKastorDataset(prepared, conn).evaluate()
        }
    }
    RdfDebug.logQueryTrace("ASK", query.sparql, null, System.currentTimeMillis() - startTime, if (result) 1 else 0)
    result
}

internal fun Rdf4jRepository.executeConstruct(query: SparqlConstruct): Sequence<RdfTriple> =
    refusingUnsandboxable(query).withConnection { conn ->
        val sparql = query.sparql
        val startTime = System.currentTimeMillis()
        val sandbox = query as? SandboxedSparqlQuery
        val prepared = rdf4jQueryOperation(sparql, "Failed to prepare SPARQL CONSTRUCT query", "CONSTRUCT") {
            conn.prepareGraphQuery(QueryLanguage.SPARQL, Rdf4jLiteralChecks.requireBoundedQuery(sparql, sandbox != null))
        }
        val declared = if (sandbox != null) checkSandboxed(prepared, sparql, sandbox.allowedServiceEndpoints).dataset else null
        val triples = withFunctions(query, Long.MAX_VALUE, declared, conn) {
            rdf4jQueryOperation(sparql, "Failed to execute SPARQL CONSTRUCT query", "CONSTRUCT") {
                applyKastorDataset(prepared, conn).evaluate().use { it.viewTriples(hashedReifiersRead).toList() }
            }
        }
        RdfDebug.logQueryTrace("CONSTRUCT", sparql, null, System.currentTimeMillis() - startTime, triples.size)
        triples.asSequence()
    }

internal fun Rdf4jRepository.executeDescribe(query: SparqlDescribe): Sequence<RdfTriple> =
    refusingUnsandboxable(query).withConnection { conn ->
        val sparql = query.sparql
        val startTime = System.currentTimeMillis()
        val sandbox = query as? SandboxedSparqlQuery
        val prepared = rdf4jQueryOperation(sparql, "Failed to prepare SPARQL DESCRIBE query", "DESCRIBE") {
            conn.prepareGraphQuery(QueryLanguage.SPARQL, Rdf4jLiteralChecks.requireBoundedQuery(sparql, sandbox != null))
        }
        val declared = if (sandbox != null) checkSandboxed(prepared, sparql, sandbox.allowedServiceEndpoints).dataset else null
        val triples = withFunctions(query, Long.MAX_VALUE, declared, conn) {
            rdf4jQueryOperation(sparql, "Failed to execute SPARQL DESCRIBE query", "DESCRIBE") {
                boundedDescription(conn, sparql, prepared)
                    ?: applyKastorDataset(prepared, conn).evaluate().use { it.viewTriples(hashedReifiersRead).toList() }
            }
        }
        RdfDebug.logQueryTrace("DESCRIBE", sparql, null, System.currentTimeMillis() - startTime, triples.size)
        triples.asSequence()
    }

private fun Rdf4jRepository.boundedDescription(conn: RepositoryConnection, sparql: String, prepared: GraphQuery): List<RdfTriple>? {
    val parsed = (prepared as? SailQuery)?.parsedQuery ?: return null
    var operator: DescribeOperator? = null
    parsed.tupleExpr.visit(object : AbstractQueryModelVisitor<RuntimeException>() {
        override fun meet(node: DescribeOperator) { operator = node }
    })
    val selection = operator?.arg ?: return null
    val select = conn.prepareTupleQuery(QueryLanguage.SPARQL, "SELECT * {}")
    val selectParsed = (select as? SailQuery)?.parsedQuery ?: return null

    val resources = LinkedHashSet<RdfResource>()
    val quotedSubjects = LinkedHashSet<Triple>()
    ((selection as? Projection)?.arg as? Extension)?.elements?.forEach { element ->
        val constant = (element.expr as? ValueConstant)?.value
        if (constant is IRI && element.name.startsWith("_describe_") && !sparql.contains(element.name)) {
            resources.add(Iri(constant.stringValue()))
        }
    }
    selectParsed.tupleExpr = selection.clone()
    val declared = parsed.dataset
    if (declared != null) select.dataset = declared else applyKastorDataset(select, conn)
    select.evaluate().use { rows ->
        for (row in rows) {
            for (binding in row) {
                when (val value = binding.value) {
                    is IRI -> resources.add(Iri(value.stringValue()))
                    is BNode -> resources.add(Rdf4jTerms.fromRdf4jResource(value))
                    is Triple -> quotedSubjects.add(value)
                    else -> Unit
                }
            }
        }
    }

    @Suppress("DEPRECATION") val nil = setOf<IRI>(RDF4J.NIL, SESAME.NIL)
    val sources: List<Rdf4jGraph> =
        if (declared == null) listOf(graphHandle(null)) else declared.defaultGraphs.map { graphHandle(if (it in nil) null else it) }
    for (quoted in quotedSubjects) {
        if (sources.any { it.hasQuotedSubject(conn, quoted) }) resources.add(Rdf4jTerms.reifierFor(quoted))
    }
    val description = LinkedHashSet<RdfTriple>()
    val visited = HashSet<RdfResource>()
    val pending = ArrayDeque<RdfResource>(resources)
    while (pending.isNotEmpty()) {
        val node = pending.removeFirst()
        if (!visited.add(node)) continue
        for (source in sources) {
            for (triple in source.outgoing(conn, node)) {
                description.add(triple)
                val obj = triple.obj
                if (obj is BlankNode && obj !in visited) pending.addLast(obj)
            }
        }
    }
    return description.toList()
}

private fun <T> Rdf4jRepository.withFunctions(
    query: SparqlQuery,
    deadline: Long,
    declared: Dataset?,
    conn: RepositoryConnection,
    block: () -> T,
): T =
    if (query !is SandboxedSparqlQuery) block()
    else Rdf4jQuerySandbox.NestedParses({ checkSandboxed(it) }).let { parses ->
        Rdf4jFunctionScope.with(
            query.functions, 0, deadline, clock,
            { nested, bindings, caller -> Rdf4jQuerySandbox.prepareNested(nested, bindings, caller, parses::get) { kastorDataset(it, conn) } },
            declared,
            query.allowedServiceEndpoints,
            block,
        )
    }

private fun Rdf4jRepository.refusingUnsandboxable(query: SparqlQuery): Rdf4jRepository = also {
    if (query is SandboxedSparqlQuery && !sandboxCapable) throw UnsupportedOperationException(Rdf4jQuerySandbox.FOREIGN_STORE)
}

private fun checkSandboxed(sparql: String, allowedServiceEndpoints: Set<String> = emptySet()): ParsedQuery =
    Rdf4jQuerySandbox.check(
        rdf4jQueryOperation(sparql) {
            SPARQLParser().parseQuery(Rdf4jLiteralChecks.requireBoundedQuery(sparql, sandboxed = true), null)
        },
        allowedServiceEndpoints,
    )

private fun checkSandboxed(
    prepared: Query,
    sparql: String,
    allowedServiceEndpoints: Set<String> = emptySet(),
): ParsedQuery =
    (prepared as? SailQuery)?.parsedQuery?.let { Rdf4jQuerySandbox.check(it, allowedServiceEndpoints) }
        ?: checkSandboxed(sparql, allowedServiceEndpoints)

private fun TupleQueryResult.rows(
    sparql: String,
    hidden: Set<String> = emptySet(),
    timeLimit: Rdf4jTimeLimit? = null,
): Sequence<BindingSet> =
    iterator().asSequence().map { row ->
        val names = if (hidden.isEmpty()) row.bindingNames else row.bindingNames.filterNot { it in hidden }
        MapBindingSet(names.associateWith { Rdf4jTerms.fromRdf4jValue(row.getValue(it)) }) as BindingSet
    }.guardedBy(sparql, timeLimit)

internal inline fun <T> rdf4jQueryOperation(
    query: String,
    what: String = "SPARQL execution failed",
    kind: String? = null,
    timeLimit: Rdf4jTimeLimit? = null,
    operation: () -> T,
): T = try {
    operation()
} catch (e: RdfException) {
    throw e
} catch (e: Exception) {
    throw Rdf4jQueryFailures.failure(what, kind, query, e, timeLimit)
} catch (e: AssertionError) {
    throw Rdf4jQueryFailures.failure("$what (RDF4J internal assertion)", kind, query, e, timeLimit)
}

private fun <T> Sequence<T>.guardedBy(query: String, timeLimit: Rdf4jTimeLimit? = null): Sequence<T> {
    val source = this
    return Sequence {
        val iterator = rdf4jQueryOperation(query, timeLimit = timeLimit) { source.iterator() }
        object : Iterator<T> {
            override fun hasNext(): Boolean = rdf4jQueryOperation(query, timeLimit = timeLimit) { iterator.hasNext() }
            override fun next(): T = rdf4jQueryOperation(query, timeLimit = timeLimit) { iterator.next() }
        }
    }.constrainOnce()
}
