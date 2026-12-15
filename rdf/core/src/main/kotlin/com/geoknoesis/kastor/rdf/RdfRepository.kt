// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

/**
 * Main interface for RDF repository operations.
 * Provides a unified API for all RDF operations including graph management and SPARQL queries.
 * 
 * **Relationship with [Dataset], [SparqlQueryable], and [SparqlMutable]:**
 * - [SparqlQueryable] is the minimal interface providing read-only SPARQL query operations
 * - [SparqlMutable] extends [SparqlQueryable] and adds [update] for SPARQL UPDATE operations
 * - [Dataset] extends [SparqlQueryable] and represents a SPARQL dataset (read-only, multiple default/named graphs)
 * - [RdfRepository] extends [Dataset] and [SparqlMutable], adding graph management operations (create/remove graphs, editing, etc.)
 * 
 * A repository is essentially a mutable dataset. All [RdfRepository] implementations also implement [Dataset],
 * [SparqlMutable], and [SparqlQueryable], so you can use any interface depending on your needs.
 */
public interface RdfRepository : Dataset, SparqlMutable {
    
    // === GRAPH OPERATIONS ===
    
    /**
     * Get the default graph for this repository.
     */
    public override val defaultGraph: RdfGraph
    
    /**
     * Get a named graph by IRI.
     */
    public fun getGraph(name: Iri): RdfGraph

    /**
     * Minimal core API graph access.
     */
    public override fun graph(name: Iri): RdfGraph = getGraph(name)
    
    /**
     * Check if a named graph exists.
     */
    public fun hasGraph(name: Iri): Boolean
    
    /**
     * List all named graphs in the repository.
     */
    public fun listGraphs(): List<Iri>
    
    // === DATASET INTERFACE IMPLEMENTATION ===
    
    /**
     * List of graphs whose union forms the default graph.
     * For a repository, this is just the single default graph.
     */
    public override val defaultGraphs: List<RdfGraph>
        get() = listOf(defaultGraph)
    
    /**
     * Map of graph names to graphs for named graph access.
     * For a repository, this includes all named graphs.
     * 
     * The default implementation recomputes the map on every access (one [getGraph] per name); an implementation
     * for which that is expensive should override it and cache.
     */
    public override val namedGraphs: Map<Iri, RdfGraph>
        get() = listGraphs().associateWith { getGraph(it) }
    
    /**
     * Get a named graph by IRI (Dataset interface method).
     */
    public override fun getNamedGraph(name: Iri): RdfGraph? {
        return if (hasGraph(name)) getGraph(name) else null
    }
    
    /**
     * Check if a named graph exists (Dataset interface method).
     */
    public override fun hasNamedGraph(name: Iri): Boolean = hasGraph(name)
    
    /**
     * List all named graph IRIs (Dataset interface method).
     */
    public override fun listNamedGraphs(): List<Iri> = listGraphs()
    
    /**
     * Create a new named graph.
     *
     * Creating a graph is a write, even when the graph stays empty: it needs write access, so call it outside
     * transactions or inside [transaction]. Inside [readTransaction] it is rejected (the bundled in-memory provider
     * throws), and inside [transaction] it is undone on rollback.
     */
    public fun createGraph(name: Iri): RdfGraph
    
    /**
     * Remove a named graph and all its triples.
     */
    public fun removeGraph(name: Iri): Boolean

    /**
     * Get a mutable graph for the default graph.
     */
    public fun editDefaultGraph(): MutableRdfGraph

    /**
     * Get a mutable graph for a named graph.
     */
    public fun editGraph(name: Iri): MutableRdfGraph
    
    // === QUERY OPERATIONS ===
    
    /**
     * Execute a SPARQL SELECT query.
     * 
     * **Error Handling:**
     * - Throws [RdfQueryException] if the query fails to parse or execute
     * - The exception includes the query string for debugging
     * - Use [com.geoknoesis.kastor.rdf.selectOrNull] or [com.geoknoesis.kastor.rdf.selectResult] for functional error handling
     * 
     * **Error Handling Pattern:**
     * - **Technical failures** (parsing, execution) → [RdfQueryException]
     * - **Semantic failures** (validation) → `ValidationResult` sealed class
     * - **Operations that should never fail** → Direct return types
     * 
     * @param query The SPARQL SELECT query to execute
     * @return SparqlQueryResult containing the query results
     * @throws RdfQueryException if the query fails to parse or execute
     */
    @Throws(RdfException::class)
    public override fun select(query: SparqlSelect): SparqlQueryResult
    
    /**
     * Execute a SPARQL ASK query.
     */
    @Throws(RdfException::class)
    public override fun ask(query: SparqlAsk): Boolean
    
    /**
     * Execute a SPARQL CONSTRUCT query.
     */
    @Throws(RdfException::class)
    public override fun construct(query: SparqlConstruct): Sequence<RdfTriple>
    
    /**
     * Execute a SPARQL DESCRIBE query.
     */
    @Throws(RdfException::class)
    public override fun describe(query: SparqlDescribe): Sequence<RdfTriple>
    
    /**
     * Execute a SPARQL UPDATE operation.
     */
    @Throws(RdfException::class)
    public override fun update(query: UpdateQuery): Unit
    
    // === TRANSACTION OPERATIONS ===
    
    /**
     * Execute operations within a transaction.
     * 
     * **Resource Management:**
     * - Transaction is automatically rolled back on exception
     * - Transaction is committed on successful completion
     * - Resources are cleaned up even if exception occurs
     * 
     * **Example:**
     * ```kotlin
     * repo.transaction {
     *     editDefaultGraph().addTriple(triple1)
     *     editDefaultGraph().addTriple(triple2)
     *     // If any operation throws, all changes are rolled back
     * }
     * ```
     * 
     * @param operations The operations to execute in the transaction
     * @throws RdfTransactionException if the provider fails to begin, commit or roll back the transaction. A failure
     *   thrown by [operations] itself propagates unchanged: the bundled in-memory provider rolls back and rethrows it
     *   (an exception from the rollback is attached to it as suppressed), without wrapping it.
     */
    @Throws(RdfException::class)
    public fun transaction(operations: RdfRepository.() -> Unit): Unit
    
    /**
     * Execute read-only operations within a transaction.
     * 
     * **Resource Management:**
     * - Read transaction provides consistent view of data
     * - No changes are committed (read-only)
     * - Resources are cleaned up on completion
     * 
     * @param operations The read-only operations to execute
     * @throws RdfTransactionException if the provider fails to begin or end the transaction; a failure thrown by
     *   [operations] itself propagates unchanged
     */
    @Throws(RdfException::class)
    public fun readTransaction(operations: RdfRepository.() -> Unit): Unit
    
    // === UTILITY OPERATIONS ===
    
    /**
     * Clear all data from the repository.
     */
    public fun clear(): Boolean
    
    /**
     * Check if the repository is closed.
     */
    public fun isClosed(): Boolean
    
    /**
     * Get the capabilities of this repository.
     */
    public fun getCapabilities(): ProviderCapabilities
}
