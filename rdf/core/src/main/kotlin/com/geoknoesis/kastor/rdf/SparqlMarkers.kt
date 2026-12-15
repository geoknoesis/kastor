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

public class SparqlSelectQuery(public override val sparql: String) : SparqlSelect {
    public override fun equals(other: Any?): Boolean = this === other || (other is SparqlSelectQuery && sparql == other.sparql)
    public override fun hashCode(): Int = sparql.hashCode()
    public override fun toString(): String = "SparqlSelectQuery(sparql=$sparql)"
}

public class SparqlAskQuery(public override val sparql: String) : SparqlAsk {
    public override fun equals(other: Any?): Boolean = this === other || (other is SparqlAskQuery && sparql == other.sparql)
    public override fun hashCode(): Int = sparql.hashCode()
    public override fun toString(): String = "SparqlAskQuery(sparql=$sparql)"
}

public class SparqlConstructQuery(public override val sparql: String) : SparqlConstruct {
    public override fun equals(other: Any?): Boolean = this === other || (other is SparqlConstructQuery && sparql == other.sparql)
    public override fun hashCode(): Int = sparql.hashCode()
    public override fun toString(): String = "SparqlConstructQuery(sparql=$sparql)"
}

public class SparqlDescribeQuery(public override val sparql: String) : SparqlDescribe {
    public override fun equals(other: Any?): Boolean = this === other || (other is SparqlDescribeQuery && sparql == other.sparql)
    public override fun hashCode(): Int = sparql.hashCode()
    public override fun toString(): String = "SparqlDescribeQuery(sparql=$sparql)"
}

public class UpdateQuery(public val sparql: String) {
    public override fun equals(other: Any?): Boolean = this === other || (other is UpdateQuery && sparql == other.sparql)
    public override fun hashCode(): Int = sparql.hashCode()
    public override fun toString(): String = "UpdateQuery(sparql=$sparql)"
}
