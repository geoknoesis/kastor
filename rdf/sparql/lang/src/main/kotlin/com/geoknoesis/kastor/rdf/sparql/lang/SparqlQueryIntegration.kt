// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.*

/**
 * Integration layer that converts AST queries to existing query interfaces.
 *
 * This allows the new DSL to work seamlessly with existing repository APIs.
 */
public object SparqlQueryIntegration {

    /**
     * Converts a SelectQueryAst to SparqlSelect.
     */
    public fun toSparqlSelect(query: SelectQueryAst): SparqlSelect {
        val sparql = SparqlRenderer.render(query)
        return SparqlSelectQuery(sparql)
    }

    /**
     * Converts an AskQueryAst to SparqlAsk.
     */
    public fun toSparqlAsk(query: AskQueryAst): SparqlAsk {
        val sparql = SparqlRenderer.render(query)
        return SparqlAskQuery(sparql)
    }

    /**
     * Converts a ConstructQueryAst to SparqlConstruct.
     */
    public fun toSparqlConstruct(query: ConstructQueryAst): SparqlConstruct {
        val sparql = SparqlRenderer.render(query)
        return SparqlConstructQuery(sparql)
    }

    /**
     * Converts a DescribeQueryAst to SparqlDescribe.
     */
    public fun toSparqlDescribe(query: DescribeQueryAst): SparqlDescribe {
        val sparql = SparqlRenderer.render(query)
        return SparqlDescribeQuery(sparql)
    }

    /**
     * Converts an UpdateRequestAst to UpdateQuery.
     */
    public fun toUpdateQuery(update: UpdateRequestAst): UpdateQuery {
        val sparql = SparqlRenderer.render(update)
        return UpdateQuery(sparql)
    }
}

/**
 * Extension functions for seamless integration.
 */
public fun SelectQueryAst.toSparqlSelect(): SparqlSelect = SparqlQueryIntegration.toSparqlSelect(this)
public fun AskQueryAst.toSparqlAsk(): SparqlAsk = SparqlQueryIntegration.toSparqlAsk(this)
public fun ConstructQueryAst.toSparqlConstruct(): SparqlConstruct = SparqlQueryIntegration.toSparqlConstruct(this)
public fun DescribeQueryAst.toSparqlDescribe(): SparqlDescribe = SparqlQueryIntegration.toSparqlDescribe(this)
public fun UpdateRequestAst.toUpdateQuery(): UpdateQuery = SparqlQueryIntegration.toUpdateQuery(this)
