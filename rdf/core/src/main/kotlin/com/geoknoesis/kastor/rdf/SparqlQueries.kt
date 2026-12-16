// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

/**
 * Copies of a query with new text. A [Dataset] view rewrites the text of a query it runs in place (dataset clauses,
 * `GRAPH` patterns); the copy must keep everything else the query carries, above all the sandbox and the function
 * library of a [SandboxedSelectQuery], or untrusted text would reach the provider as a trusted query.
 */
internal object SparqlQueries {
    /** [query] itself when [sparql] is its text; otherwise a query of the same kind with [sparql] as its text. */
    fun retarget(query: SparqlSelect, sparql: String): SparqlSelect = when {
        sparql == query.sparql -> query
        query is SandboxedSelectQuery -> SandboxedSelectQuery(sparql, query.functions, null, query.allowedServiceEndpoints)
        else -> SparqlSelectQuery(sparql)
    }

    fun retarget(query: SparqlAsk, sparql: String): SparqlAsk = when {
        sparql == query.sparql -> query
        query is SandboxedAskQuery -> SandboxedAskQuery(sparql, query.functions, query.allowedServiceEndpoints)
        else -> SparqlAskQuery(sparql)
    }

    fun retarget(query: SparqlConstruct, sparql: String): SparqlConstruct = when {
        sparql == query.sparql -> query
        query is SandboxedConstructQuery -> SandboxedConstructQuery(sparql, query.functions, query.allowedServiceEndpoints)
        else -> SparqlConstructQuery(sparql)
    }

    fun retarget(query: SparqlDescribe, sparql: String): SparqlDescribe = when {
        sparql == query.sparql -> query
        query is SandboxedDescribeQuery -> SandboxedDescribeQuery(sparql, query.functions, query.allowedServiceEndpoints)
        else -> SparqlDescribeQuery(sparql)
    }
}
