// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.runtime.delegates

import com.geoknoesis.kastor.gen.runtime.KastorGraphOps
import com.geoknoesis.kastor.gen.runtime.MaterializationPolicy
import com.geoknoesis.kastor.gen.runtime.RdfBacked
import com.geoknoesis.kastor.rdf.Iri
import kotlin.properties.ReadOnlyProperty

public fun rdfIri(predicate: Iri): ReadOnlyProperty<RdfBacked, Iri> =
  rdfLazy { ref ->
    KastorGraphOps.getObjectValues(ref.rdf.graph, ref.rdf.node, predicate) { it }
      .filterIsInstance<Iri>()
      .firstOrNull() ?: MaterializationPolicy.missingRequired("IRI <${predicate.value}>")
  }

public fun rdfIriOrNull(predicate: Iri): ReadOnlyProperty<RdfBacked, Iri?> =
  rdfLazy { ref ->
    KastorGraphOps.getObjectValues(ref.rdf.graph, ref.rdf.node, predicate) { it }
      .filterIsInstance<Iri>()
      .firstOrNull()
  }

public fun rdfIris(predicate: Iri): ReadOnlyProperty<RdfBacked, List<Iri>> =
  rdfLazy { ref ->
    KastorGraphOps.getObjectValues(ref.rdf.graph, ref.rdf.node, predicate) { it }
      .filterIsInstance<Iri>()
  }
