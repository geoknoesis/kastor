// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.dsl

/**
 * Scope marker for Kastor RDF graph/triple builders ([TripleBuilderDsl], [GraphDsl], [TripleDsl]).
 * Prevents accidental implicit receiver leakage across nested DSL lambdas.
 */
@DslMarker
@Target(AnnotationTarget.CLASS, AnnotationTarget.TYPE)
@MustBeDocumented
public annotation class RdfDslMarker
