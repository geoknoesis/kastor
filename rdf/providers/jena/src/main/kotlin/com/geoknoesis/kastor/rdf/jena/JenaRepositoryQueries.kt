// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.jena

import com.geoknoesis.kastor.rdf.BindingSet
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.MapBindingSet
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.SandboxedSparqlQuery
import com.geoknoesis.kastor.rdf.SparqlAsk
import com.geoknoesis.kastor.rdf.SparqlConstruct
import com.geoknoesis.kastor.rdf.SparqlDescribe
import com.geoknoesis.kastor.rdf.SparqlSelect
import com.geoknoesis.kastor.rdf.TripleTerm
import com.geoknoesis.kastor.rdf.UpdateQuery
import com.geoknoesis.kastor.rdf.sparql.internal.SparqlInitialBindings
import org.apache.jena.query.Query
import org.apache.jena.query.QueryExecution
import org.apache.jena.query.QueryExecutionDatasetBuilder
import org.apache.jena.query.QueryExecutionFactory
import org.apache.jena.query.QueryFactory
import org.apache.jena.query.QuerySolutionMap
import org.apache.jena.rdf.model.ModelFactory
import org.apache.jena.update.UpdateAction
import org.apache.jena.update.UpdateFactory
import java.time.Duration
import java.util.concurrent.TimeUnit

internal fun <T> JenaRepository.executeSelectRows(query: SparqlSelect, consume: (Sequence<BindingSet>) -> T): T = withRead {
    val parsed = parseSelect(query)
    val exec = jenaQueryOperation(query.sparql, null) { selectExecution(query, parsed, Long.MAX_VALUE).build() }
    exec.use { consumeRows(it, query.sparql, null, consume) }
}

internal fun <T> JenaRepository.executeSelectRowsWithBindings(
    query: SparqlSelect,
    bindings: Map<String, RdfTerm>,
    timeout: Duration,
    consume: (Sequence<BindingSet>) -> T,
): T {
    // Outside queryOperation: a query the contract rejects is the caller's error (IllegalArgumentException).
    SparqlInitialBindings.validate(
        query.sparql,
        bindings.keys,
        bindings.filterValues { it is Literal || it is TripleTerm }.keys,
    )
    return withRead {
        val parsed = parseSelect(query)
        // The deadline also stops inference work that Jena's own timeout cannot interrupt (see InferenceCancellation),
        // and the nested queries of custom functions.
        // A timeout too long for a nanosecond deadline (about 292 years) is no deadline.
        val deadline = JenaQuerySandbox.deadlineAfter(hooks.clock(), timeout)
        val exec = jenaQueryOperation(query.sparql, null) {
            val initial = QuerySolutionMap()
            bindings.forEach { (name, term) ->
                initial.add(name, ModelFactory.createDefaultModel().asRDFNode(JenaTerms.toJenaNode(term)))
            }
            val builder = selectExecution(query, parsed, deadline).substitution(initial)
            if (deadline != Long.MAX_VALUE) builder.timeout(timeout.toMillis().coerceAtLeast(1), TimeUnit.MILLISECONDS)
            builder.build()
        }
        val timeLimit = if (deadline == Long.MAX_VALUE) null else JenaTimeLimit(timeout, deadline) { hooks.clock() }
        exec.use { consumeRows(it, query.sparql, timeLimit, consume) }
    }
}

internal fun JenaRepository.executeAsk(query: SparqlAsk): Boolean = withRead {
    val sandbox = query as? SandboxedSparqlQuery
    val parsed = parseOther(query.sparql, sandbox)
    val exec = jenaQueryOperation(query.sparql, null) {
        val builder = QueryExecution.dataset(queryDataset()).query(parsed)
        if (sandbox != null) {
            JenaQuerySandbox.restrict(
                builder, sandbox.functions, 0, Long.MAX_VALUE, { hooks.clock() },
                allowedServiceEndpoints = sandbox.allowedServiceEndpoints,
            ).build()
        } else {
            builder.build()
        }
    }
    exec.use {
        val answer = jenaQueryOperation(query.sparql, null) { it.execAsk() }
        if (sandbox != null) JenaQuerySandbox.requireBounded(it)
        answer
    }
}

internal fun <T> JenaRepository.executeConstructTriples(query: SparqlConstruct, consume: (Sequence<RdfTriple>) -> T): T = withRead {
    val sandbox = query as? SandboxedSparqlQuery
    val parsed = parseOther(query.sparql, sandbox)
    val exec = jenaQueryOperation(query.sparql, null) {
        val builder = QueryExecution.dataset(queryDataset()).query(parsed)
        if (sandbox != null) {
            JenaQuerySandbox.restrict(
                builder, sandbox.functions, 0, Long.MAX_VALUE, { hooks.clock() },
                allowedServiceEndpoints = sandbox.allowedServiceEndpoints,
            ).build()
        } else {
            builder.build()
        }
    }
    exec.use {
        val triples = jenaQueryOperation(query.sparql, null) { it.execConstructTriples() }
        if (sandbox != null) JenaQuerySandbox.requireBounded(it)
        consume(triples.asSequence().map(JenaTerms::fromJenaTriple).guardedBy(query.sparql, null) { hooks.clock() })
    }
}

internal fun JenaRepository.executeDescribe(query: SparqlDescribe): Sequence<RdfTriple> = withRead {
    val sandbox = query as? SandboxedSparqlQuery
    if (sandbox != null) {
        // Validate sandbox statically outside jenaQueryOperation so IllegalArgumentException propagates directly.
        val parsed = parseOther(query.sparql, sandbox)
        if (!parsed.isDescribeType) throw IllegalArgumentException("Not a DESCRIBE query")
    }
    jenaQueryOperation(query.sparql, null) {
        JenaDescribe.describe(query.sparql, queryDataset(), sandbox) { hooks.clock() }
    }
}

private fun parseOther(sparql: String, sandbox: SandboxedSparqlQuery?): Query {
    val parsed = jenaQueryOperation(sparql, null) {
        QueryFactory.create(JenaLiteralBounds.requireBoundedQuery(sparql, sandboxed = sandbox != null))
    }
    if (sandbox != null) JenaQuerySandbox.check(parsed, sandbox.allowedServiceEndpoints)
    return parsed
}

internal fun JenaRepository.executeUpdate(query: UpdateQuery): Unit = withWrite {
    val dataset = getJenaDataset()
    jenaQueryOperation(query.sparql, null) {
        val text = JenaLiteralBounds.requireBoundedQuery(query.sparql)
        if (!JenaBlankGraphs.textMayCreateBlankGraph(text) && !JenaUpdateBounds.mayCompute(text)) {
            UpdateAction.parseExecute(text, JenaLiteralBounds.boundedWrites(dataset))
        } else {
            val request = UpdateFactory.create(text)
            JenaBlankGraphs.executeSkolemizing(request, dataset) { JenaUpdateBounds.execute(request, dataset, updateLoadOptions) }
        }
    }
}

private fun parseSelect(query: SparqlSelect): Query =
    JenaQuerySandbox.parseSelect(query) { jenaQueryOperation(query.sparql, null) { JenaQueryTemplates.parse(query) } }

private fun JenaRepository.selectExecution(query: SparqlSelect, parsed: Query, deadline: Long): QueryExecutionDatasetBuilder =
    JenaQuerySandbox.execution(queryDataset(), query, parsed, deadline) { hooks.clock() }

private fun <T> JenaRepository.consumeRows(
    exec: QueryExecution,
    sparql: String,
    timeLimit: JenaTimeLimit?,
    consume: (Sequence<BindingSet>) -> T,
): T {
    val results = jenaQueryOperation(sparql, timeLimit) { withDeadline(timeLimit?.deadline) { exec.execSelect() } }
    JenaQuerySandbox.requireBounded(exec)
    val rows = results.asSequence().map { row ->
        MapBindingSet(JenaTerms.rowValues(row)) as BindingSet
    }
    return consume(rows.guardedBy(sparql, timeLimit) { hooks.clock() })
}

private inline fun <T> JenaRepository.withDeadline(deadline: Long?, crossinline block: () -> T): T =
    if (deadline == null) block() else InferenceCancellation.withDeadline(deadline, { hooks.clock() }) { block() }
