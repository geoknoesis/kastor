// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl.dsl

/**
 * Scope marker for Kastor SHACL DSL builders ([ShaclDsl], [NodeShapeDsl], [PropertyShapeDsl], [ShapeListDsl],
 * [SparqlConstraintDsl]). Prevents accidental implicit receiver leakage across nested shape/property blocks.
 */
@DslMarker
@Target(AnnotationTarget.CLASS, AnnotationTarget.TYPE)
@MustBeDocumented
public annotation class ShaclDslMarker
