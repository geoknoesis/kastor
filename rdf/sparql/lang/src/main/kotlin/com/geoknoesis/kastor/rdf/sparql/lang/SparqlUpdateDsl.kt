// SPDX-License-Identifier: Apache-2.0
@file:JvmName("SparqlDslKt")
@file:JvmMultifileClass

package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.*

// ============================================================================
// UPDATE BUILDERS
// ============================================================================

/**
 * Creates a SPARQL UPDATE request (returns UpdateQuery for compatibility).
 */
public fun update(block: UpdateBuilder.() -> Unit): UpdateQuery {
    val builder = UpdateBuilder()
    builder.apply(block)
    return builder.build().toUpdateQuery()
}

@SparqlDslMarker
public class UpdateBuilder {
    private var version: String? = null
    private val prefixes = mutableListOf<PrefixDeclaration>()
    private val operations = mutableListOf<UpdateOperationAst>()

    public fun version(version: String): Unit {
        this.version = VersionDeclaration(version).version
    }

    public fun prefix(prefix: String, namespace: String): Unit {
        prefixes.add(SparqlSyntax.prefixDeclaration(prefix, namespace))
    }

    public fun insertData(block: InsertDataBuilder.() -> Unit): Unit {
        val builder = InsertDataBuilder()
        builder.apply(block)
        operations.add(builder.build())
    }

    public fun deleteData(block: DeleteDataBuilder.() -> Unit): Unit {
        val builder = DeleteDataBuilder()
        builder.apply(block)
        operations.add(builder.build())
    }

    public fun modify(block: ModifyBuilder.() -> Unit): Unit {
        val builder = ModifyBuilder()
        builder.apply(block)
        operations.add(builder.build())
    }

    public fun deleteWhere(block: DeleteWhereBuilder.() -> Unit): Unit {
        val builder = DeleteWhereBuilder()
        builder.apply(block)
        operations.add(builder.build())
    }

    public fun load(source: Iri, into: Iri? = null, silent: Boolean = false): Unit {
        operations.add(LoadOperationAst(source, into, silent, emptyList(), emptyList(), null))
    }

    public fun clear(graph: Iri? = null, silent: Boolean = false): Unit {
        operations.add(ClearOperationAst(graph, silent, emptyList(), emptyList(), null))
    }

    /** `CLEAR DEFAULT`, `CLEAR NAMED` or `CLEAR ALL`. */
    public fun clear(scope: GraphScope, silent: Boolean = false): Unit {
        operations.add(ClearOperationAst(graph = null, silent = silent, scope = scope))
    }

    public fun create(graph: Iri, silent: Boolean = false): Unit {
        operations.add(CreateOperationAst(graph, silent, emptyList(), emptyList(), null))
    }

    public fun drop(graph: Iri? = null, silent: Boolean = false): Unit {
        operations.add(DropOperationAst(graph, silent, emptyList(), emptyList(), null))
    }

    /** `DROP DEFAULT`, `DROP NAMED` or `DROP ALL`. */
    public fun drop(scope: GraphScope, silent: Boolean = false): Unit {
        operations.add(DropOperationAst(graph = null, silent = silent, scope = scope))
    }

    /** `COPY source TO destination`; `null` means the default graph. */
    public fun copy(source: Iri?, destination: Iri?, silent: Boolean = false): Unit {
        operations.add(CopyOperationAst(source, destination, silent, emptyList(), emptyList(), null))
    }

    /** `MOVE source TO destination`; `null` means the default graph. */
    public fun move(source: Iri?, destination: Iri?, silent: Boolean = false): Unit {
        operations.add(MoveOperationAst(source, destination, silent, emptyList(), emptyList(), null))
    }

    /** `ADD source TO destination`; `null` means the default graph. */
    public fun add(source: Iri?, destination: Iri?, silent: Boolean = false): Unit {
        operations.add(AddOperationAst(source, destination, silent, emptyList(), emptyList(), null))
    }

    @Deprecated(BINARY_COMPATIBILITY, level = DeprecationLevel.HIDDEN)
    @JvmName("copy-JZ4Kbmc")
    public fun copyNotNull(source: Iri, destination: Iri, silent: Boolean = false): Unit = copy(source, destination, silent)

    @Deprecated(BINARY_COMPATIBILITY, level = DeprecationLevel.HIDDEN)
    @JvmName("move-JZ4Kbmc")
    public fun moveNotNull(source: Iri, destination: Iri, silent: Boolean = false): Unit = move(source, destination, silent)

    @Deprecated(BINARY_COMPATIBILITY, level = DeprecationLevel.HIDDEN)
    @JvmName("add-JZ4Kbmc")
    public fun addNotNull(source: Iri, destination: Iri, silent: Boolean = false): Unit = add(source, destination, silent)

    public fun build(): UpdateRequestAst = UpdateRequestAst(
        version = version,
        prefixes = prefixes.toList(),
        operations = operations.toList(),
    )
}

/** Triples of one `GRAPH <g> { ... }` block in INSERT DATA / DELETE DATA. */
@SparqlDslMarker
public class GraphDataBuilder {
    internal val triples = mutableListOf<TriplePatternAst>()

    public fun triple(subject: RdfTerm, predicate: RdfTerm, obj: RdfTerm): Unit {
        triples.add(TriplePatternAst(subject, predicate, obj))
    }
}

@SparqlDslMarker
public class InsertDataBuilder {
    private val data = mutableListOf<TriplePatternAst>()
    private val graphData = mutableListOf<QuadBlockAst>()

    @Deprecated("USING/USING NAMED/WITH are only valid on modify { } (DELETE/INSERT ... WHERE)", level = DeprecationLevel.ERROR)
    public fun using(graph: Iri): Unit = throw UnsupportedOperationException("USING is not valid here")

    @Deprecated("USING/USING NAMED/WITH are only valid on modify { } (DELETE/INSERT ... WHERE)", level = DeprecationLevel.ERROR)
    public fun usingNamed(graph: Iri): Unit = throw UnsupportedOperationException("USING NAMED is not valid here")

    @Deprecated("USING/USING NAMED/WITH are only valid on modify { } (DELETE/INSERT ... WHERE)", level = DeprecationLevel.ERROR)
    public fun with(graph: Iri): Unit = throw UnsupportedOperationException("WITH is not valid here")

    public fun triple(subject: RdfTerm, predicate: RdfTerm, obj: RdfTerm): Unit {
        data.add(TriplePatternAst(subject, predicate, obj))
    }

    /** Data in a named graph: `GRAPH <graph> { ... }`. */
    public fun graph(graph: Iri, block: GraphDataBuilder.() -> Unit): Unit {
        graphData.add(QuadBlockAst(graph, GraphDataBuilder().apply(block).triples.toList()))
    }

    public fun build(): InsertDataOperationAst = InsertDataOperationAst(
        data = data.toList(),
        graphData = graphData.toList(),
    )
}

@SparqlDslMarker
public class DeleteDataBuilder {
    private val data = mutableListOf<TriplePatternAst>()
    private val graphData = mutableListOf<QuadBlockAst>()

    @Deprecated("USING/USING NAMED/WITH are only valid on modify { } (DELETE/INSERT ... WHERE)", level = DeprecationLevel.ERROR)
    public fun using(graph: Iri): Unit = throw UnsupportedOperationException("USING is not valid here")

    @Deprecated("USING/USING NAMED/WITH are only valid on modify { } (DELETE/INSERT ... WHERE)", level = DeprecationLevel.ERROR)
    public fun usingNamed(graph: Iri): Unit = throw UnsupportedOperationException("USING NAMED is not valid here")

    @Deprecated("USING/USING NAMED/WITH are only valid on modify { } (DELETE/INSERT ... WHERE)", level = DeprecationLevel.ERROR)
    public fun with(graph: Iri): Unit = throw UnsupportedOperationException("WITH is not valid here")

    public fun triple(subject: RdfTerm, predicate: RdfTerm, obj: RdfTerm): Unit {
        data.add(TriplePatternAst(subject, predicate, obj))
    }

    /** Data in a named graph: `GRAPH <graph> { ... }`. */
    public fun graph(graph: Iri, block: GraphDataBuilder.() -> Unit): Unit {
        graphData.add(QuadBlockAst(graph, GraphDataBuilder().apply(block).triples.toList()))
    }

    public fun build(): DeleteDataOperationAst = DeleteDataOperationAst(
        data = data.toList(),
        graphData = graphData.toList(),
    )
}

@SparqlDslMarker
public class ModifyBuilder {
    private val delete = mutableListOf<TriplePatternAst>()
    private val insert = mutableListOf<TriplePatternAst>()
    private val deleteGraphs = mutableListOf<QuadBlockAst>()
    private val insertGraphs = mutableListOf<QuadBlockAst>()
    private var where: GraphPatternAst? = null
    private val using = mutableListOf<Iri>()
    private val usingNamed = mutableListOf<Iri>()
    private var with: Iri? = null

    public fun using(graph: Iri): Unit {
        using.add(graph)
    }

    public fun usingNamed(graph: Iri): Unit {
        usingNamed.add(graph)
    }

    public fun with(graph: Iri): Unit {
        with = graph
    }

    /** DELETE template: triple patterns and `graph(g) { ... }` blocks of triple patterns. */
    public fun delete(block: PatternBuilder.() -> Unit): Unit {
        val builder = PatternBuilder()
        builder.apply(block)
        extractQuadPatterns(builder.build(), delete, deleteGraphs)
    }

    /** INSERT template: triple patterns and `graph(g) { ... }` blocks of triple patterns. */
    public fun insert(block: PatternBuilder.() -> Unit): Unit {
        val builder = PatternBuilder()
        builder.apply(block)
        extractQuadPatterns(builder.build(), insert, insertGraphs)
    }

    public fun where(block: PatternBuilder.() -> Unit): Unit {
        val builder = PatternBuilder()
        builder.apply(block)
        where = builder.build()
    }

    private fun extractQuadPatterns(
        pattern: GraphPatternAst,
        triples: MutableList<TriplePatternAst>,
        graphs: MutableList<QuadBlockAst>,
    ) {
        when (pattern) {
            is TriplePatternAst -> triples.add(pattern)
            is GroupPatternAst -> pattern.patterns.forEach { extractQuadPatterns(it, triples, graphs) }
            is GraphPatternAstImpl -> {
                val inner = mutableListOf<TriplePatternAst>()
                val nested = mutableListOf<QuadBlockAst>()
                extractQuadPatterns(pattern.pattern, inner, nested)
                require(nested.isEmpty()) { "GRAPH blocks cannot be nested in a DELETE/INSERT template" }
                graphs.add(QuadBlockAst(pattern.graphName, inner.toList()))
            }
            else -> throw IllegalArgumentException(
                "DELETE/INSERT templates may only contain triple patterns and GRAPH blocks; " +
                    "${pattern::class.simpleName} is not allowed"
            )
        }
    }

    public fun build(): ModifyOperationAst = ModifyOperationAst(
        delete = delete.toList(),
        insert = insert.toList(),
        where = where,
        using = using.toList(),
        usingNamed = usingNamed.toList(),
        with = with,
        deleteGraphs = deleteGraphs.toList(),
        insertGraphs = insertGraphs.toList(),
    )
}

@SparqlDslMarker
public class DeleteWhereBuilder {
    private var where: GraphPatternAst? = null

    @Deprecated("USING/USING NAMED/WITH are only valid on modify { } (DELETE/INSERT ... WHERE)", level = DeprecationLevel.ERROR)
    public fun using(graph: Iri): Unit = throw UnsupportedOperationException("USING is not valid in DELETE WHERE")

    @Deprecated("USING/USING NAMED/WITH are only valid on modify { } (DELETE/INSERT ... WHERE)", level = DeprecationLevel.ERROR)
    public fun usingNamed(graph: Iri): Unit = throw UnsupportedOperationException("USING NAMED is not valid in DELETE WHERE")

    @Deprecated("USING/USING NAMED/WITH are only valid on modify { } (DELETE/INSERT ... WHERE)", level = DeprecationLevel.ERROR)
    public fun with(graph: Iri): Unit = throw UnsupportedOperationException("WITH is not valid in DELETE WHERE")

    /** DELETE WHERE quad pattern: triple patterns and `graph(g) { ... }` blocks only. */
    public fun where(block: PatternBuilder.() -> Unit): Unit {
        val builder = PatternBuilder()
        builder.apply(block)
        where = builder.build()
    }

    public fun build(): DeleteWhereOperationAst = DeleteWhereOperationAst(
        where = where ?: GroupPatternAst(emptyList()),
    )
}
