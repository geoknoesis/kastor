// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

import com.geoknoesis.kastor.rdf.dsl.TripleDsl

/**
 * DSL entrypoint for adding triples to a repository's default graph.
 */
public fun RdfRepository.add(configure: TripleDsl.() -> Unit): Unit {
    val dsl = TripleDsl().apply(configure)
    editDefaultGraph().addTriples(dsl.triples)
}

public fun RdfRepository.addTriple(triple: RdfTriple): Unit {
    editDefaultGraph().addTriple(triple)
}

public fun RdfRepository.addTriple(subject: RdfResource, predicate: Iri, obj: RdfTerm): Unit {
    editDefaultGraph().addTriple(RdfTriple(subject, predicate, obj))
}

public fun RdfRepository.addTriple(graphName: Iri?, triple: RdfTriple): Unit {
    if (graphName == null) {
        editDefaultGraph().addTriple(triple)
    } else {
        if (!hasGraph(graphName)) {
            createGraph(graphName)
        }
        editGraph(graphName).addTriple(triple)
    }
}

public fun RdfRepository.addTriples(graphName: Iri?, triples: Collection<RdfTriple>): Unit {
    if (graphName == null) {
        editDefaultGraph().addTriples(triples)
    } else {
        if (!hasGraph(graphName)) {
            createGraph(graphName)
        }
        editGraph(graphName).addTriples(triples)
    }
}

public fun RdfRepository.addTriples(triples: Collection<RdfTriple>): Unit {
    editDefaultGraph().addTriples(triples)
}

public fun RdfRepository.removeTriple(triple: RdfTriple): Boolean {
    return editDefaultGraph().removeTriple(triple)
}

public fun RdfRepository.removeTriples(triples: Collection<RdfTriple>): Boolean {
    return editDefaultGraph().removeTriples(triples)
}

public fun RdfRepository.hasTriple(triple: RdfTriple): Boolean = defaultGraph.hasTriple(triple)

public fun RdfRepository.addToGraph(name: Iri, configure: TripleDsl.() -> Unit): Unit {
    val dsl = TripleDsl().apply(configure)
    if (!hasGraph(name)) {
        createGraph(name)
    }
    editGraph(name).addTriples(dsl.triples)
}

public fun RdfRepository.getTriples(): List<RdfTriple> = defaultGraph.getTriples()

/**
 * DSL entrypoint for adding triples via a mutable graph.
 */
public fun MutableRdfGraph.add(configure: TripleDsl.() -> Unit): Unit {
    val dsl = TripleDsl().apply(configure)
    addTriples(dsl.triples)
}

