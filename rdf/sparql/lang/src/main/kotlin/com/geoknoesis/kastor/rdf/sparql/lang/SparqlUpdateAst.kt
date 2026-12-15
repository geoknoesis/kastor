// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.PrefixDeclaration
import com.geoknoesis.kastor.rdf.RdfTerm

// ============================================================================
// UPDATE OPERATIONS
// ============================================================================

/**
 * A `GRAPH <g> { triples }` block inside INSERT DATA / DELETE DATA or a
 * DELETE/INSERT template. In DATA blocks [graph] must be an IRI; in templates it
 * may also be a variable.
 */
public data class QuadBlockAst(
    public val graph: RdfTerm,
    public val triples: List<TriplePatternAst>,
)

/**
 * Base interface for SPARQL UPDATE operations.
 *
 * [using], [usingNamed] and [with] are only meaningful for [ModifyOperationAst];
 * every other operation rejects them at construction.
 */
public sealed interface UpdateOperationAst {
    public val using: List<Iri>
    public val usingNamed: List<Iri>
    public val with: Iri?
}

/**
 * INSERT DATA operation.
 */
public data class InsertDataOperationAst(
    public val data: List<TriplePatternAst>,
    public override val using: List<Iri> = emptyList(),
    public override val usingNamed: List<Iri> = emptyList(),
    public override val with: Iri? = null,
    /** Named-graph data: `GRAPH <g> { ... }` blocks. */
    public val graphData: List<QuadBlockAst> = emptyList(),
) : UpdateOperationAst {
    init { requireNoDatasetClauses(using, usingNamed, with) }
}

/**
 * DELETE DATA operation.
 */
public data class DeleteDataOperationAst(
    public val data: List<TriplePatternAst>,
    public override val using: List<Iri> = emptyList(),
    public override val usingNamed: List<Iri> = emptyList(),
    public override val with: Iri? = null,
    /** Named-graph data: `GRAPH <g> { ... }` blocks. */
    public val graphData: List<QuadBlockAst> = emptyList(),
) : UpdateOperationAst {
    init { requireNoDatasetClauses(using, usingNamed, with) }
}

/**
 * DELETE/INSERT operation (MODIFY).
 */
public data class ModifyOperationAst(
    public val delete: List<TriplePatternAst> = emptyList(),
    public val insert: List<TriplePatternAst> = emptyList(),
    /** WHERE clause; `null` renders `WHERE {}`. */
    public val where: GraphPatternAst? = null,
    public override val using: List<Iri> = emptyList(),
    public override val usingNamed: List<Iri> = emptyList(),
    public override val with: Iri? = null,
    /** `GRAPH ?g { ... }` blocks of the DELETE template. */
    public val deleteGraphs: List<QuadBlockAst> = emptyList(),
    /** `GRAPH ?g { ... }` blocks of the INSERT template. */
    public val insertGraphs: List<QuadBlockAst> = emptyList(),
) : UpdateOperationAst

/**
 * DELETE WHERE operation.
 */
public data class DeleteWhereOperationAst(
    public val where: GraphPatternAst,
    public override val using: List<Iri> = emptyList(),
    public override val usingNamed: List<Iri> = emptyList(),
    public override val with: Iri? = null,
) : UpdateOperationAst {
    init { requireNoDatasetClauses(using, usingNamed, with) }
}

/**
 * LOAD operation.
 */
public data class LoadOperationAst(
    public val source: Iri,
    public val into: Iri? = null,
    public val silent: Boolean = false,
    public override val using: List<Iri> = emptyList(),
    public override val usingNamed: List<Iri> = emptyList(),
    public override val with: Iri? = null,
) : UpdateOperationAst {
    init { requireNoDatasetClauses(using, usingNamed, with) }
}

/**
 * CLEAR operation: `CLEAR GRAPH <g>` when [graph] is set, otherwise `CLEAR DEFAULT`, `CLEAR NAMED`
 * or `CLEAR ALL` according to [scope].
 */
public data class ClearOperationAst(
    public val graph: Iri? = null,
    public val silent: Boolean = false,
    public override val using: List<Iri> = emptyList(),
    public override val usingNamed: List<Iri> = emptyList(),
    public override val with: Iri? = null,
    public val scope: GraphScope = GraphScope.DEFAULT,
) : UpdateOperationAst {
    init {
        requireNoDatasetClauses(using, usingNamed, with)
        require(graph == null || scope == GraphScope.DEFAULT) { "CLEAR takes either a graph IRI or a scope, not both" }
    }
}

/**
 * CREATE operation.
 */
public data class CreateOperationAst(
    public val graph: Iri,
    public val silent: Boolean = false,
    public override val using: List<Iri> = emptyList(),
    public override val usingNamed: List<Iri> = emptyList(),
    public override val with: Iri? = null,
) : UpdateOperationAst {
    init { requireNoDatasetClauses(using, usingNamed, with) }
}

/**
 * DROP operation: `DROP GRAPH <g>` when [graph] is set, otherwise `DROP DEFAULT`, `DROP NAMED`
 * or `DROP ALL` according to [scope].
 */
public data class DropOperationAst(
    public val graph: Iri? = null,
    public val silent: Boolean = false,
    public override val using: List<Iri> = emptyList(),
    public override val usingNamed: List<Iri> = emptyList(),
    public override val with: Iri? = null,
    public val scope: GraphScope = GraphScope.DEFAULT,
) : UpdateOperationAst {
    init {
        requireNoDatasetClauses(using, usingNamed, with)
        require(graph == null || scope == GraphScope.DEFAULT) { "DROP takes either a graph IRI or a scope, not both" }
    }
}

/**
 * COPY operation. A `null` [source] or [destination] means the default graph (`DEFAULT`).
 */
public data class CopyOperationAst(
    public val source: Iri?,
    public val destination: Iri?,
    public val silent: Boolean = false,
    public override val using: List<Iri> = emptyList(),
    public override val usingNamed: List<Iri> = emptyList(),
    public override val with: Iri? = null,
) : UpdateOperationAst {
    init { requireNoDatasetClauses(using, usingNamed, with) }
}

/**
 * MOVE operation. A `null` [source] or [destination] means the default graph (`DEFAULT`).
 */
public data class MoveOperationAst(
    public val source: Iri?,
    public val destination: Iri?,
    public val silent: Boolean = false,
    public override val using: List<Iri> = emptyList(),
    public override val usingNamed: List<Iri> = emptyList(),
    public override val with: Iri? = null,
) : UpdateOperationAst {
    init { requireNoDatasetClauses(using, usingNamed, with) }
}

/**
 * ADD operation. A `null` [source] or [destination] means the default graph (`DEFAULT`).
 */
public data class AddOperationAst(
    public val source: Iri?,
    public val destination: Iri?,
    public val silent: Boolean = false,
    public override val using: List<Iri> = emptyList(),
    public override val usingNamed: List<Iri> = emptyList(),
    public override val with: Iri? = null,
) : UpdateOperationAst {
    init { requireNoDatasetClauses(using, usingNamed, with) }
}

/**
 * Message of the hidden bridges that keep the JVM signatures published in Kastor 0.2.1 (non-null
 * COPY/MOVE/ADD graphs, constructors without scope, graph blocks or separator) linkable.
 */
internal const val BINARY_COMPATIBILITY = "Binary compatibility with Kastor 0.2.1 only"

/** Value for a 0.2.1 bridge that cannot represent the default graph or `COUNT(*)`. */
internal fun <T : Any> compatNotNull(value: T?, name: String): T =
    value ?: throw IllegalStateException("$name is null (DEFAULT graph or '*'), which the 0.2.1 API cannot represent")

/** Target of `CLEAR`/`DROP` without a graph IRI (SPARQL 1.1 Update `GraphRefAll`). */
public enum class GraphScope(public val keyword: String) {
    DEFAULT("DEFAULT"),
    NAMED("NAMED"),
    ALL("ALL"),
}

/**
 * Complete UPDATE request (can contain multiple operations).
 */
public data class UpdateRequestAst(
    public val version: String? = null,
    public val prefixes: List<PrefixDeclaration> = emptyList(),
    public val operations: List<UpdateOperationAst>,
)

private fun requireNoDatasetClauses(using: List<Iri>, usingNamed: List<Iri>, with: Iri?) {
    require(using.isEmpty() && usingNamed.isEmpty() && with == null) {
        "USING/USING NAMED/WITH are only valid on DELETE/INSERT ... WHERE operations"
    }
}
