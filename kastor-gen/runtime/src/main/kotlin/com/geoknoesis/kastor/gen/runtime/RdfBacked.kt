// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.runtime

import com.geoknoesis.kastor.rdf.*

/** Marker: domain instances backed by an RDF node in a graph. */
public interface RdfBacked {
  public val rdf: RdfHandle
}

/**
 * Marker: immutable data-class snapshots produced by a generated factory from an RDF graph.
 * Distinguishes eagerly-loaded projections from live [RdfBacked] wrappers at the type level.
 */
public interface RdfProjection

/** Side-channel handle for RDF power without polluting domain API. */
public interface RdfHandle {
  public val node: RdfTerm          // Iri or BlankNode
  public val graph: RdfGraph        // Kastor Graph (Jena/RDF4J under the hood)
  public val extras: PropertyBag    // Unmapped triples (lazy & memoized)

  /**
   * Whether [validate] has a rules engine attached.
   * When false, [validate] / [validateOrThrow] will error (see [DefaultRdfHandle]).
   */
  public val isValidationConfigured: Boolean get() = false

  /**
   * Validate the focus node against configured SHACL shapes.
   *
   * Implementations should throw if no validation context is configured.
   */
  public fun validate(): ValidationResult

  /** Validate and throw on failure. */
  public fun validateOrThrow(): Unit = validate().orThrow()
}

/** Strongly typed property bag; no Any/Strings for RDF terms. */
public interface PropertyBag {
  public fun predicates(): Set<Iri>

  public fun values(pred: Iri): List<RdfTerm>
  public fun literals(pred: Iri): List<Literal>
  public fun strings(pred: Iri): List<String>
  public fun iris(pred: Iri): List<Iri>

  /** Materialize object values as domain types via registry. */
  public fun <T : Any> objects(pred: Iri, asType: Class<T>): List<T>
}












