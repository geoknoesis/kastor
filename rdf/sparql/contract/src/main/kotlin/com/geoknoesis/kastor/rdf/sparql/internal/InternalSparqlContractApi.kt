// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.internal

/**
 * Marks declarations of `:rdf:sparql-contract` (`com.geoknoesis.kastor.rdf.sparql.internal.*`) that are public only
 * because other Kastor modules (the providers, SPARQL adapter, SHACL validator, Kastor Gen) share them; Kotlin
 * `internal` cannot cross module boundaries. They are **not** part of the supported API: they may change or disappear
 * in any release without deprecation, and are excluded from the binary compatibility dump. Code outside Kastor must
 * not use them.
 */
@RequiresOptIn(
    level = RequiresOptIn.Level.ERROR,
    message = "This is internal Kastor SPARQL contract API, shared between Kastor modules only. It may change without notice.",
)
@Retention(AnnotationRetention.BINARY)
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY,
    AnnotationTarget.CONSTRUCTOR,
    AnnotationTarget.TYPEALIAS,
)
@MustBeDocumented
public annotation class InternalSparqlContractApi
