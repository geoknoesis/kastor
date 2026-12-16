// SPDX-License-Identifier: Apache-2.0
@file:JvmName("QueryTerms")

package com.geoknoesis.kastor.rdf

/**
 * SPARQL Query Terms API - Core types and DSL entry points.
 * 
 * This module provides:
 * - Core SPARQL types (Var, PrefixDeclaration, VersionDeclaration)
 * - Query DSL entry points that delegate to the new AST-based DSL
 * 
 * The new DSL is located in the `sparql` package and provides a more robust,
 * Kotlin-idiomatic way to build SPARQL queries inspired by Jena SSE.
 */

// ============================================================================
// CORE TYPES (kept for backward compatibility with existing code)
// ============================================================================

/**
 * Represents a SPARQL prefix declaration.
 */
public data class PrefixDeclaration(public val prefix: String, public val namespace: String) {
    init {
        require(prefix.isNotBlank()) { "Prefix must not be blank" }
        require(namespace.isNotBlank()) { "Namespace must not be blank" }
    }
    
    public override fun toString(): String = "PREFIX $prefix: <$namespace>"
}

/**
 * Represents a SPARQL 1.2 VERSION declaration.
 */
public data class VersionDeclaration(public val version: String) {
    init {
        require(version.isNotBlank()) { "Version must not be blank" }
        require(version.matches(Regex("\\d+\\.\\d+"))) { "Version must be in format X.Y" }
    }
    
    public override fun toString(): String = "VERSION $version"
}

/**
 * Represents a SPARQL variable.
 */
public data class Var(public val name: String) : RdfTerm {
    init { 
        require(name.isNotBlank()) { "Variable name must not be blank" }
        require(name[0].isLetterOrDigit() || name[0] == '_') { "Variable name must start with letter, digit, or underscore" }
    }
    public override fun toString(): String = "?$name"
}

/**
 * Common SPARQL prefixes for popular vocabularies.
 */
public object CommonPrefixes {
    public const val FOAF: String = "http://xmlns.com/foaf/0.1/"
    public const val RDF: String = "http://www.w3.org/1999/02/22-rdf-syntax-ns#"
    public const val RDFS: String = "http://www.w3.org/2000/01/rdf-schema#"
    public const val OWL: String = "http://www.w3.org/2002/07/owl#"
    public const val XSD: String = "http://www.w3.org/2001/XMLSchema#"
    public const val DC: String = "http://purl.org/dc/elements/1.1/"
    public const val DCTERMS: String = "http://purl.org/dc/terms/"
    public const val SCHEMA: String = "https://schema.org/"
    public const val DBPEDIA: String = "http://dbpedia.org/ontology/"
    public const val WIKIDATA: String = "http://www.wikidata.org/entity/"
    public const val SKOS: String = "http://www.w3.org/2004/02/skos/core#"
    public const val PROV: String = "http://www.w3.org/ns/prov#"
    public const val DCAT: String = "http://www.w3.org/ns/dcat#"
    public const val VOID: String = "http://rdfs.org/ns/void#"
    public const val GEO: String = "http://www.opengis.net/ont/geosparql#"
    public const val TIME: String = "http://www.w3.org/2006/time#"
}

// ============================================================================
// VARIABLE CREATION FUNCTIONS
// ============================================================================

/**
 * Creates a SPARQL variable.
 */
public fun var_(name: String): Var = Var(name)

/**
 * Creates a SPARQL variable (shorter alias).
 */
public fun `var`(name: String): Var = Var(name)

// SPARQL query DSL lives in `:rdf:sparql-lang` (`com.geoknoesis.kastor.rdf.sparql.lang`).
// `addCommonPrefixes` for SelectBuilder lives in that module next to SelectBuilder.
