// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.runtime

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.MutableRdfGraph
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple

/**
 * Replaces all **literal** objects for ([RdfBacked.rdf]'s subject, [predicate]) with [literal].
 * Requires an atomic mutable backing graph (same instance used for reads and writes).
 */
public fun RdfBacked.replacePredicateLiterals(predicate: Iri, literal: Literal) {
  val subj = rdf.node as? RdfResource ?: error("RDF subject must be an IRI or blank node")
  val editor = rdf.graph as? MutableRdfGraph ?: error(
    "Graph is not mutable; use a mutable graph/repository to assign literal-backed properties.",
  )
  editor.atomicEdit {
    val stale =
      rdf.graph
        .find(subj, predicate)
        .filter { it.obj is Literal }
        .toList()
    if (stale.isNotEmpty()) {
      editor.removeTriples(stale)
    }
    editor.addTriple(RdfTriple(subj, predicate, literal))
  }
}

/**
 * Removes all **literal** objects for ([RdfBacked.rdf]'s subject, [predicate]); used when a nullable
 * literal-backed property is set to `null`. Requires an atomic mutable backing store.
 */
public fun RdfBacked.clearPredicateLiterals(predicate: Iri) {
  val subj = rdf.node as? RdfResource ?: error("RDF subject must be an IRI or blank node")
  val editor = rdf.graph as? MutableRdfGraph ?: error(
    "Graph is not mutable; use a mutable graph/repository to assign literal-backed properties.",
  )
  editor.atomicEdit {
    val stale = rdf.graph.find(subj, predicate).filter { it.obj is Literal }.toList()
    if (stale.isNotEmpty()) editor.removeTriples(stale)
  }
}

/**
 * Removes all **non-literal** (IRI or blank node) objects for ([RdfBacked.rdf]'s subject, [predicate]); used when
 * a nullable object-backed property is set to `null`. Requires an atomic mutable backing store.
 */
public fun RdfBacked.clearPredicateObjects(predicate: Iri) {
  val subj = rdf.node as? RdfResource ?: error("RDF subject must be an IRI or blank node")
  val editor = rdf.graph as? MutableRdfGraph ?: error(
    "Graph is not mutable; use a mutable graph/repository to assign object-backed properties.",
  )
  editor.atomicEdit {
    val stale = rdf.graph.find(subj, predicate).filter { it.obj is Iri || it.obj is BlankNode }.toList()
    if (stale.isNotEmpty()) editor.removeTriples(stale)
  }
}

/**
 * Replaces all **non-literal** (IRI or blank node) objects for ([RdfBacked.rdf]'s subject, [predicate]) with [obj].
 * Requires an atomic mutable backing store.
 */
public fun RdfBacked.replacePredicateObjectTerm(predicate: Iri, obj: RdfTerm) {
  require(obj is RdfResource) { "Object-backed properties require an IRI or blank node" }
  val subj = rdf.node as? RdfResource ?: error("RDF subject must be an IRI or blank node")
  val editor = rdf.graph as? MutableRdfGraph ?: error(
    "Graph is not mutable; use a mutable graph/repository to assign object-backed properties.",
  )
  editor.atomicEdit {
    val stale =
      rdf.graph
        .find(subj, predicate)
        .filter { it.obj is Iri || it.obj is BlankNode }
        .toList()
    if (stale.isNotEmpty()) {
      editor.removeTriples(stale)
    }
    editor.addTriple(RdfTriple(subj, predicate, obj))
  }
}
