// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

/**
 * Lightweight SPARQL query markers (string payloads and sealed variants).
 *
 * Kept in `:rdf:core` so core and providers can share types
 * without pulling in the SPARQL AST/DSL (`:rdf:sparql-lang`).
 */
public interface SparqlQuery {
    public val sparql: String
}

public interface SparqlSelect : SparqlQuery
public interface SparqlAsk : SparqlQuery
public interface SparqlConstruct : SparqlQuery
public interface SparqlDescribe : SparqlQuery

@JvmInline
public value class SparqlSelectQuery(public override val sparql: String) : SparqlSelect

@JvmInline
public value class SparqlAskQuery(public override val sparql: String) : SparqlAsk

@JvmInline
public value class SparqlConstructQuery(public override val sparql: String) : SparqlConstruct

@JvmInline
public value class SparqlDescribeQuery(public override val sparql: String) : SparqlDescribe

@JvmInline
public value class UpdateQuery(public val sparql: String)
