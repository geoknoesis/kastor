// SPDX-License-Identifier: Apache-2.0
@file:JvmName("RdfTerms")
@file:JvmMultifileClass

package com.geoknoesis.kastor.rdf

import com.geoknoesis.kastor.rdf.vocab.RDF

/**
 * Core RDF term model providing idiomatic Kotlin interfaces for RDF data structures.
 *
 * This module defines the fundamental building blocks of the RDF data model using a sealed type hierarchy.
 * All term classes are standard JVM final classes (no `@JvmInline` name mangling) so both Kotlin and Java 21
 * callers get clean, predictable signatures and value-based equality.
 *
 * ## Key Features
 * - **Type Safety**: Sealed interfaces ensure exhaustive pattern matching
 * - **Java 21 & Kotlin Interop**: Unmangled final classes with value equality and `@JvmStatic` factories
 * - **Validation**: Centralized literal creation with proper XSD datatype validation
 * - **Simplicity**: Clean, focused API without overwhelming complexity
 *
 * @see [RdfCore] for the main RDF API interfaces
 * @see [QueryTerms] for SPARQL variable definitions
 */

// ---- RDF Term Type System ----

/**
 * The sealed RDF/query term hierarchy includes:
 * - [RdfResource]: Values that can be subjects (IRIs and blank nodes)
 * - [Literal] and [TripleTerm]: Object-position values
 * - [Var]: Query variables, which are not stored RDF values
 *
 * All implementations are known at compile time, enabling exhaustive when expressions.
 */
public sealed interface RdfTerm

/**
 * A sub-interface of [RdfTerm] for values that can appear as subjects in RDF triples.
 *
 * In RDF 1.2 only IRIs and blank nodes can occupy the subject position:
 * - [Iri]: Internationalised Resource Identifiers
 * - [BlankNode]: Anonymous resources
 *
 * Triple terms ([TripleTerm]) and literals ([Literal]) are *not* resources and
 * therefore cannot be subjects. Triple terms are object-position only; to
 * attach metadata to a triple, use the [`rdf:reifies`][RDF.reifies] pattern
 * with an IRI or blank node as the reifier.
 */
public sealed interface RdfResource : RdfTerm

/**
 * Represents an Internationalized Resource Identifier (IRI).
 *
 * IRIs are the primary way to identify resources in RDF. They can appear as subjects,
 * predicates, or objects in RDF triples.
 *
 * IRIs are validated according to RFC 3987. Invalid IRIs will throw [IllegalArgumentException].
 *
 * @property value The string representation of the IRI
 * @note toString() returns the `<iri>` form suitable for SPARQL/N-Triples serialization.
 * @throws IllegalArgumentException if the IRI is invalid according to RFC 3987
 * @see [RdfResource]
 */
public class Iri private constructor(
    public val value: String,
    @Suppress("UNUSED_PARAMETER") trusted: Boolean,
) : RdfResource {
    public constructor(value: String) : this(value, validate(value))

    public companion object {
        private fun validate(value: String): Boolean {
            require(isValidIri(value)) {
                "Invalid IRI: '$value'. IRIs must be valid according to RFC 3987."
            }
            return true
        }

        /**
         * Creates an IRI with validation (explicit factory method).
         *
         * @param value The IRI string to validate and create
         * @return A validated Iri instance
         * @throws IllegalArgumentException if the IRI is invalid
         */
        @JvmStatic
        public fun of(value: String): Iri = Iri(value)

        /**
         * Creates an IRI without validation (use only for trusted, already-validated sources).
         */
        internal fun unsafe(value: String): Iri = Iri(value, trusted = true)
    }

    public override fun equals(other: Any?): Boolean = this === other || (other is Iri && value == other.value)

    public override fun hashCode(): Int = value.hashCode()

    public override fun toString(): String = "<$value>"
}

/**
 * Represents a Blank Node (anonymous resource) in RDF.
 *
 * Blank nodes are used to represent resources that don't have a specific IRI.
 * They can appear as subjects or objects in RDF triples.
 * The ID must be non-blank and is used for internal identification only.
 *
 * @property id The internal identifier for the blank node
 * @throws IllegalArgumentException if the id is blank
 * @see [RdfResource]
 */
public class BlankNode(public val id: String) : RdfResource {
    init { require(id.isNotBlank()) { "Blank node id must not be blank" } }

    public companion object {
        /**
         * Creates a blank node with the given non-blank [id].
         *
         * @throws IllegalArgumentException if [id] is blank
         */
        @JvmStatic
        public fun of(id: String): BlankNode = BlankNode(id)
    }

    public override fun equals(other: Any?): Boolean = this === other || (other is BlankNode && id == other.id)

    public override fun hashCode(): Int = id.hashCode()

    /**
     * The N-Triples/Turtle/SPARQL form `_:label`.
     *
     * Ids are not restricted (stores such as Virtuoso report ids like `nodeID://b1`), so an id that is not a
     * valid `BLANK_NODE_LABEL` is written as `ux_` followed by four lower-case hex digits per UTF-16 code unit.
     * The encoding covers unpaired surrogates, so distinct invalid ids always get distinct labels.
     *
     * Other valid ids are written unchanged, except those that start with `ux_`: they get one extra `_` after the
     * prefix (`ux_00610020` is written `ux__00610020`), so they can never equal an encoded label (hex digits never
     * include `_`). The mapping is therefore injective: distinct ids always get distinct labels, so two blank nodes
     * are never merged when written. The price is that a label starting with `ux_`, once parsed back as an id,
     * is written one character longer on the next serialization (blank node labels are document-scoped, so this
     * does not change the meaning of the data).
     *
     * Use this (not `"_:" + id`) whenever a blank node is written as N-Triples, Turtle or SPARQL text.
     */
    public override fun toString(): String = "_:${blankNodeLabel(id)}"
}

/**
 * Represents an RDF triple (statement) with type-safe components.
 *
 * An RDF triple consists of three components:
 * - [subject]: The resource being described (must be an [RdfResource])
 * - [predicate]: The property/relationship (must be an [Iri])
 * - [obj]: The value of the property (can be any [RdfTerm] except [Var])
 *
 * @property subject The resource being described
 * @property predicate The property/relationship
 * @property obj The value of the property
 * @see [RdfResource]
 * @see [Iri]
 * @see [RdfTerm]
 */
public data class RdfTriple(
    public val subject: RdfResource,
    public val predicate: Iri,
    public val obj: RdfTerm
) {
    init { require(obj !is Var) { "RdfTriple object cannot be a SPARQL variable: $obj" } }
    public override fun toString(): String = "$subject $predicate $obj ."
}

/**
 * An RDF 1.2 triple term (`<<( s p o )>>`).
 *
 * In RDF 1.2 a triple term is a *kind of RDF term* that names a triple without
 * asserting it. It can appear only as the **object** of another triple - it is
 * not a resource, so it cannot occupy subject or predicate position. To attach
 * metadata to a triple, use the [`rdf:reifies`][RDF.reifies] pattern: an IRI or
 * blank node (the *reifier*) names the triple term, and metadata properties hang
 * off the reifier.
 *
 * @property triple The RDF triple this triple term names. The triple is *not*
 *   asserted; it is merely referenced.
 * @see [RDF.reifies]
 * @see [RdfTriple]
 * @see [RdfTerm]
 */
public data class TripleTerm(public val triple: RdfTriple) : RdfTerm {
    public override fun toString(): String = "<<( ${triple.subject} ${triple.predicate} ${triple.obj} )>>"
}

// ---- Community Interoperability Aliases ----

/**
 * Type alias for [Iri] to support community naming conventions.
 *
 * @see [Iri]
 */
public typealias IRI = Iri

/**
 * Type alias for [BlankNode] to support community naming conventions.
 *
 * @see [BlankNode]
 */
public typealias BNode = BlankNode
