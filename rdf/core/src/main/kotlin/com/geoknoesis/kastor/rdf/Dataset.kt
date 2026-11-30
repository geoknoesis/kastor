// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

/**
 * Represents a Dataset as defined in SPARQL 1.1 specification.
 * 
 * A dataset consists of:
 * - **Default Graph**: The union of one or more graphs (specified via FROM clauses)
 * - **Named Graphs**: Graphs accessible via GRAPH patterns (specified via FROM NAMED clauses)
 * 
 * This interface follows the industry standard pattern used by Apache Jena and RDF4J,
 * where datasets are separate from repositories and can reference graphs from multiple sources.
 * 
 * **Key Design Principles:**
 * - **Read-only**: Datasets are immutable views for query execution
 * - **Multi-source**: Graphs can come from different repositories
 * - **Blank-node scope**: independent sources receive distinct blank-node namespaces. Use the repository
 *   builder overloads or [GraphRef] source tracking to preserve shared blank nodes across one repository's graphs.
 *   A graph without source tracking is an independent source (reusing the same graph instance shares its scope).
 * - **Optimized**: Uses FROM clauses when graphs share a repository
 * - **SPARQL-compliant**: Follows SPARQL 1.1 dataset semantics exactly
 * 
 * **Example:**
 * ```kotlin
 * val usersRepo = Rdf.memory()
 * val productsRepo = Rdf.memory()
 * 
 * val dataset = Dataset {
 *     // Default graph: union of these graphs
 *     defaultGraph(usersRepo.defaultGraph)
 *     defaultGraph(productsRepo.getGraph(iri("http://example.org/products")))
 *     
 *     // Named graphs accessible via GRAPH <name> { ... }
 *     namedGraph(iri("http://example.org/users"), usersRepo.getGraph(iri("http://example.org/users")))
 *     namedGraph(iri("http://example.org/products"), productsRepo.getGraph(iri("http://example.org/products")))
 * }
 * 
 * // Execute query against dataset
 * val result = dataset.select(query)
 * ```
 * 
 * @see RdfRepository for mutable dataset operations
 * @see SparqlQueryable for minimal read-only query interface
 * @see SparqlMutable for mutable query operations
 * @see <a href="https://www.w3.org/TR/sparql11-query/#datasets">SPARQL 1.1 Dataset Specification</a>
 */
public interface Dataset : SparqlQueryable {
    
    /**
     * List of graphs whose union forms the default graph.
     * 
     * According to SPARQL 1.1, when multiple FROM clauses are specified,
     * the default graph is the union of all those graphs.
     * 
     * @return List of graphs that form the default graph (union)
     */
    public val defaultGraphs: List<RdfGraph>
    
    /**
     * Map of graph names to graphs for named graph access.
     * 
     * These graphs are accessible via `GRAPH <name> { ... }` patterns in SPARQL queries.
     * 
     * @return Map of graph IRIs to their corresponding graphs
     */
    public val namedGraphs: Map<Iri, RdfGraph>
    
    /**
     * Get the union of all default graphs as a single graph view.
     * 
     * This is what queries use when no FROM clause is specified in the query.
     * The implementation may optimize this by using FROM clauses when possible.
     * 
     * @return A graph representing the union of all default graphs
     */
    public override val defaultGraph: RdfGraph
    
    /**
     * Get a named graph by IRI.
     * 
     * @param name The IRI of the named graph
     * @return The named graph, or null if it doesn't exist in this dataset
     */
    public fun getNamedGraph(name: Iri): RdfGraph?
    
    /**
     * Check if a named graph exists in this dataset.
     * 
     * @param name The IRI of the named graph
     * @return true if the named graph exists, false otherwise
     */
    public fun hasNamedGraph(name: Iri): Boolean
    
    /**
     * List all named graph IRIs in this dataset.
     * 
     * @return List of IRIs for all named graphs in this dataset
     */
    public fun listNamedGraphs(): List<Iri>
    
    /**
     * The named graph [name] of this dataset, or an empty graph if the dataset has no graph of that name - as
     * `GRAPH <name> { ... }` matches nothing for such a name, and as [RdfRepository.getGraph] returns an empty
     * graph for a name the repository does not have. It never falls back to the default graph: a caller that asks
     * for one graph must not be handed the content of another. Use [getNamedGraph] or [hasNamedGraph] to tell a
     * missing graph from an empty one, and [defaultGraph] for the default graph.
     *
     * @param name The IRI of the named graph
     * @return The named graph, or an immutable empty graph
     */
    public override fun graph(name: Iri): RdfGraph = getNamedGraph(name) ?: AbsentNamedGraph
}

/** What [Dataset.graph] returns for a name the dataset does not have: a graph without triples. */
private object AbsentNamedGraph : RdfGraph {
    override fun hasTriple(triple: RdfTriple): Boolean = false
    override fun find(subject: RdfResource?, predicate: Iri?, obj: RdfTerm?): List<RdfTriple> = emptyList()
    override fun getTriples(): List<RdfTriple> = emptyList()
    override fun getTriplesSequence(): Sequence<RdfTriple> = emptySequence()
    override fun size(): Int = 0
    override fun toString(): String = "EmptyGraph"
}

/**
 * Marker for a repository whose `DESCRIBE` reads only the graphs of the query's dataset: with `FROM` /
 * `FROM NAMED` clauses, nothing outside the graphs they name; without them, nothing outside the store's default
 * graph when the store has no union default graph.
 *
 * What `DESCRIBE` returns is implementation-defined, so a [Dataset] that runs a `DESCRIBE` in place restricts the
 * result to triples found in its own graphs, with lookups into those graphs. A repository that implements this
 * interface promises the restriction itself, and its results are returned as they are: no lookups, and nothing lost
 * on a store that labels blank nodes anew for every request (where a lookup of a described blank node cannot
 * succeed). Do not implement it for a store that describes resources from every graph it holds.
 */
public interface DescribesQueryDataset

/**
 * Builder for constructing datasets.
 * 
 * Follows the builder pattern used throughout the Kastor SDK for fluent,
 * type-safe construction of complex objects.
 * 
 * **Example:**
 * ```kotlin
 * val dataset = Dataset {
 *     defaultGraph(repo1.defaultGraph)
 *     defaultGraph(repo2.getGraph(iri("http://example.org/graph2")))
 *     namedGraph(iri("http://example.org/named1"), repo1.getGraph(iri("http://example.org/named1")))
 *     namedGraph(iri("http://example.org/named2"), repo2.defaultGraph)
 * }
 * ```
 */
public class DatasetBuilder {
    private val defaultGraphs = mutableListOf<RdfGraph>()
    private val namedGraphs = mutableMapOf<Iri, RdfGraph>()
    
    /**
     * Add a graph to the default graphs (union).
     * 
     * @param graph The graph to add to the default graph union
     * @return This builder for method chaining
     */
    public fun defaultGraph(graph: RdfGraph): DatasetBuilder {
        defaultGraphs.add(graph)
        return this
    }
    
    /**
     * Add a repository's default graph to the default graphs.
     * 
     * @param repository The repository whose default graph to add
     * @return This builder for method chaining
     */
    public fun defaultGraph(repository: RdfRepository): DatasetBuilder {
        return defaultGraph(repository.defaultGraph.asGraphRef(repository, null))
    }
    
    /**
     * Add a named graph to the dataset.
     * 
     * @param name The IRI name for this graph in the dataset
     * @param graph The graph to add
     * @return This builder for method chaining
     * @throws IllegalArgumentException when [name] was already added
     */
    public fun namedGraph(name: Iri, graph: RdfGraph): DatasetBuilder {
        require(name !in namedGraphs) { "Duplicate named graph name: ${name.value}" }
        namedGraphs[name] = graph
        return this
    }
    
    /**
     * Add a named graph from a repository.
     * 
     * @param name The IRI name for this graph in the dataset
     * @param repository The repository containing the graph
     * @param sourceGraphName The name of the graph in the source repository (null for default graph)
     * @return This builder for method chaining
     * @throws IllegalArgumentException if a named graph called [name] was already added
     */
    public fun namedGraph(name: Iri, repository: RdfRepository, sourceGraphName: Iri? = null): DatasetBuilder {
        val graph = sourceGraphName?.let { repository.getGraph(it) } ?: repository.defaultGraph
        return namedGraph(name, graph.asGraphRef(repository, sourceGraphName))
    }
    
    /**
     * Add multiple default graphs at once.
     * 
     * @param graphs The graphs to add to the default graph union
     * @return This builder for method chaining
     */
    public fun defaultGraphs(vararg graphs: RdfGraph): DatasetBuilder {
        graphs.forEach { defaultGraph(it) }
        return this
    }
    
    /**
     * Add multiple named graphs at once.
     * 
     * @param pairs Pairs of (graph name, graph) to add
     * @return This builder for method chaining
     * @throws IllegalArgumentException if a name occurs twice, or was already added
     */
    public fun namedGraphs(vararg pairs: Pair<Iri, RdfGraph>): DatasetBuilder {
        pairs.forEach { (name, graph) -> namedGraph(name, graph) }
        return this
    }
    
    /**
     * Build the dataset.
     * 
     * @return A new Dataset instance
     * @throws IllegalArgumentException if no default graph was added
     */
    public fun build(): Dataset {
        require(defaultGraphs.isNotEmpty()) { 
            "At least one default graph is required for a dataset" 
        }
        return DatasetImpl(
            defaultGraphs.map { it.asGraphRef() },
            namedGraphs.mapValues { it.value.asGraphRef() }
        )
    }
}

/**
 * Factory function for building datasets.
 * 
 * **Example:**
 * ```kotlin
 * val dataset = Dataset {
 *     defaultGraph(repo.defaultGraph)
 *     namedGraph(iri("http://example.org/graph"), repo.getGraph(iri("http://example.org/graph")))
 * }
 * ```
 * 
 * @param configure Lambda to configure the dataset builder
 * @return A new Dataset instance
 */
public fun Dataset(configure: DatasetBuilder.() -> Unit): Dataset {
    return DatasetBuilder().apply(configure).build()
}

