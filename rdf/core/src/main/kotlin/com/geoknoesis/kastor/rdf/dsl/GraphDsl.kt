// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.dsl

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.provider.MemoryGraph

/**
 * DSL for creating standalone RDF graphs.
 * Provides all the same syntax options as [TripleDsl] (see [TripleBuilderDsl]) but builds a complete RdfGraph.
 */
@RdfDslMarker
public class GraphDsl : TripleBuilderDsl<GraphDsl>() {

    // === GRAPH BUILDING ===

    /**
     * Build the final RdfGraph from the collected triples.
     */
    public fun build(): MutableRdfGraph {
        return MemoryGraph(triples.toList())
    }
}
