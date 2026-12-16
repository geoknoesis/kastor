// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.*

/**
 * SPARQL Abstract Syntax Tree (AST) model.
 *
 * This module provides a complete AST representation of SPARQL queries and updates,
 * inspired by Jena SSE but designed to be Kotlin-idiomatic. The AST is separate
 * from rendering logic, allowing for multiple renderers or query optimizations.
 *
 * ## Design Principles
 * - **Explicit Structure**: Every SPARQL construct has a corresponding AST node
 * - **Type Safety**: Sealed interfaces ensure exhaustive pattern matching
 * - **Composability**: Complex queries built from simple components
 * - **Separation of Concerns**: AST separate from rendering/execution
 */

// ============================================================================
// QUERY FORMS
// ============================================================================

/**
 * Base interface for all SPARQL query forms.
 */
public sealed interface SparqlQueryAst {
    public val version: String?
    public val prefixes: List<PrefixDeclaration>
}

/**
 * SELECT query AST.
 *
 * `GROUP BY` lists the variables of [groupBy] followed by the conditions of [groupByExpressions]
 * (expressions, optionally named with `AS`).
 */
public data class SelectQueryAst(
    public val selectItems: List<SelectItemAst>,
    public override val version: String? = null,
    public override val prefixes: List<PrefixDeclaration> = emptyList(),
    public val where: GraphPatternAst? = null,
    public val from: List<Iri> = emptyList(),
    public val fromNamed: List<Iri> = emptyList(),
    public val groupBy: List<Var> = emptyList(),
    public val having: List<FilterExpressionAst> = emptyList(),
    public val orderBy: List<OrderClauseAst> = emptyList(),
    public val limit: Int? = null,
    public val offset: Int? = null,
    public val distinct: Boolean = false,
    public val reduced: Boolean = false,
    public val groupByExpressions: List<GroupConditionAst> = emptyList(),
) : SparqlQueryAst {
    init {
        require(limit == null || limit >= 0) { "LIMIT must not be negative: $limit" }
        require(offset == null || offset >= 0) { "OFFSET must not be negative: $offset" }
        require(WildcardSelectItemAst !in selectItems || selectItems.size == 1) {
            "SELECT * cannot be combined with other projection items"
        }
        val grouped = groupBy.isNotEmpty() || groupByExpressions.isNotEmpty() || having.isNotEmpty()
        require(!grouped || (selectItems.isNotEmpty() && WildcardSelectItemAst !in selectItems)) {
            "SELECT * (or an empty projection) is not legal with GROUP BY or HAVING; project the grouped variables and aggregates explicitly"
        }
    }

    @Deprecated(BINARY_COMPATIBILITY, level = DeprecationLevel.HIDDEN)
    public constructor(
        selectItems: List<SelectItemAst>,
        version: String? = null,
        prefixes: List<PrefixDeclaration> = emptyList(),
        where: GraphPatternAst? = null,
        from: List<Iri> = emptyList(),
        fromNamed: List<Iri> = emptyList(),
        groupBy: List<Var> = emptyList(),
        having: List<FilterExpressionAst> = emptyList(),
        orderBy: List<OrderClauseAst> = emptyList(),
        limit: Int? = null,
        offset: Int? = null,
        distinct: Boolean = false,
        reduced: Boolean = false,
    ) : this(selectItems, version, prefixes, where, from, fromNamed, groupBy, having, orderBy, limit, offset, distinct, reduced, emptyList())

    @Deprecated(BINARY_COMPATIBILITY, level = DeprecationLevel.HIDDEN)
    @JvmName("copy")
    public fun copyWithoutGroupConditions(
        selectItems: List<SelectItemAst> = this.selectItems,
        version: String? = this.version,
        prefixes: List<PrefixDeclaration> = this.prefixes,
        where: GraphPatternAst? = this.where,
        from: List<Iri> = this.from,
        fromNamed: List<Iri> = this.fromNamed,
        groupBy: List<Var> = this.groupBy,
        having: List<FilterExpressionAst> = this.having,
        orderBy: List<OrderClauseAst> = this.orderBy,
        limit: Int? = this.limit,
        offset: Int? = this.offset,
        distinct: Boolean = this.distinct,
        reduced: Boolean = this.reduced,
    ): SelectQueryAst = SelectQueryAst(
        selectItems, version, prefixes, where, from, fromNamed, groupBy, having, orderBy, limit, offset, distinct, reduced, groupByExpressions,
    )
}

/**
 * One condition of `GROUP BY` that is not a plain variable: `(expression)` or, with an [alias],
 * `(expression AS ?alias)`, which makes the value available to the projection, HAVING and ORDER BY.
 */
public data class GroupConditionAst(
    public val expression: ExpressionAst,
    public val alias: Var? = null,
)

/**
 * ASK query AST.
 */
public data class AskQueryAst(
    public override val version: String? = null,
    public override val prefixes: List<PrefixDeclaration> = emptyList(),
    public val where: GraphPatternAst? = null,
    public val from: List<Iri> = emptyList(),
    public val fromNamed: List<Iri> = emptyList(),
) : SparqlQueryAst

/**
 * CONSTRUCT query AST.
 *
 * Supports optional `GROUP BY` ([groupBy] and [groupByExpressions]), `HAVING` ([having]),
 * `ORDER BY`, `LIMIT`, and `OFFSET` solution modifiers per SPARQL 1.1/1.2.
 */
public data class ConstructQueryAst(
    public val template: List<TriplePatternAst>,
    public override val version: String? = null,
    public override val prefixes: List<PrefixDeclaration> = emptyList(),
    public val where: GraphPatternAst? = null,
    public val from: List<Iri> = emptyList(),
    public val fromNamed: List<Iri> = emptyList(),
    public val orderBy: List<OrderClauseAst> = emptyList(),
    public val limit: Int? = null,
    public val offset: Int? = null,
    public val groupBy: List<Var> = emptyList(),
    public val having: List<FilterExpressionAst> = emptyList(),
    public val groupByExpressions: List<GroupConditionAst> = emptyList(),
) : SparqlQueryAst {
    @Deprecated(BINARY_COMPATIBILITY, level = DeprecationLevel.HIDDEN)
    public constructor(
        template: List<TriplePatternAst>,
        version: String? = null,
        prefixes: List<PrefixDeclaration> = emptyList(),
        where: GraphPatternAst? = null,
        from: List<Iri> = emptyList(),
        fromNamed: List<Iri> = emptyList(),
        orderBy: List<OrderClauseAst> = emptyList(),
        limit: Int? = null,
        offset: Int? = null,
    ) : this(template, version, prefixes, where, from, fromNamed, orderBy, limit, offset, emptyList(), emptyList(), emptyList())

    @Deprecated(BINARY_COMPATIBILITY, level = DeprecationLevel.HIDDEN)
    @JvmName("copy")
    public fun copyWithoutGrouping(
        template: List<TriplePatternAst> = this.template,
        version: String? = this.version,
        prefixes: List<PrefixDeclaration> = this.prefixes,
        where: GraphPatternAst? = this.where,
        from: List<Iri> = this.from,
        fromNamed: List<Iri> = this.fromNamed,
        orderBy: List<OrderClauseAst> = this.orderBy,
        limit: Int? = this.limit,
        offset: Int? = this.offset,
    ): ConstructQueryAst = ConstructQueryAst(
        template, version, prefixes, where, from, fromNamed, orderBy, limit, offset, groupBy, having, groupByExpressions,
    )
}

/**
 * DESCRIBE query AST.
 */
public data class DescribeQueryAst(
    public val describeTerms: List<RdfTerm>,
    public override val version: String? = null,
    public override val prefixes: List<PrefixDeclaration> = emptyList(),
    public val where: GraphPatternAst? = null,
    public val from: List<Iri> = emptyList(),
    public val fromNamed: List<Iri> = emptyList(),
) : SparqlQueryAst

// ============================================================================
// SELECT ITEMS
// ============================================================================

/**
 * Represents an item in a SELECT clause.
 */
public sealed interface SelectItemAst

/**
 * Simple variable in SELECT.
 */
public data class VariableSelectItemAst(public val variable: Var) : SelectItemAst

/**
 * Expression with alias in SELECT.
 */
public data class AliasedSelectItemAst(
    public val expression: ExpressionAst,
    public val alias: String,
) : SelectItemAst

/**
 * Wildcard SELECT *.
 */
public object WildcardSelectItemAst : SelectItemAst

// ============================================================================
// GRAPH PATTERNS
// ============================================================================

/**
 * Base interface for all SPARQL graph patterns.
 */
public sealed interface GraphPatternAst

/**
 * Triple pattern: subject predicate object .
 */
public data class TriplePatternAst(
    public val subject: RdfTerm,
    public val predicate: RdfTerm,
    public val obj: RdfTerm,
) : GraphPatternAst

/**
 * Group of graph patterns: { pattern1 . pattern2 . ... }
 */
public data class GroupPatternAst(
    public val patterns: List<GraphPatternAst>,
) : GraphPatternAst

/**
 * OPTIONAL pattern: OPTIONAL { pattern }
 */
public data class OptionalPatternAst(
    public val pattern: GraphPatternAst,
) : GraphPatternAst

/**
 * UNION pattern: { pattern1 } UNION { pattern2 }
 */
public data class UnionPatternAst(
    public val left: GraphPatternAst,
    public val right: GraphPatternAst,
) : GraphPatternAst

/**
 * MINUS pattern: `{ left MINUS { right } }`.
 *
 * [right] is subtracted from [left] only. A non-empty [left] is rendered as its own group so the
 * MINUS never applies to patterns that precede it in the enclosing group; an empty [left] renders a
 * bare `MINUS { right }`, which (as in SPARQL) applies to everything before it in the current group.
 */
public data class MinusPatternAst(
    public val left: GraphPatternAst,
    public val right: GraphPatternAst,
) : GraphPatternAst

/**
 * GRAPH pattern: GRAPH graphName { pattern }
 */
public data class GraphPatternAstImpl(
    public val graphName: RdfTerm,
    public val pattern: GraphPatternAst,
) : GraphPatternAst

/**
 * SERVICE pattern: `SERVICE endpoint { pattern }`, or `SERVICE SILENT endpoint { pattern }` when
 * [silent]: a failure of the remote service then yields one solution without bindings instead of
 * failing the query.
 */
public data class ServicePatternAst(
    public val endpoint: RdfTerm,
    public val pattern: GraphPatternAst,
    public val silent: Boolean = false,
) : GraphPatternAst {
    @Deprecated(BINARY_COMPATIBILITY, level = DeprecationLevel.HIDDEN)
    public constructor(endpoint: RdfTerm, pattern: GraphPatternAst) : this(endpoint, pattern, false)

    @Deprecated(BINARY_COMPATIBILITY, level = DeprecationLevel.HIDDEN)
    @JvmName("copy")
    public fun copyWithoutSilent(endpoint: RdfTerm = this.endpoint, pattern: GraphPatternAst = this.pattern): ServicePatternAst =
        ServicePatternAst(endpoint, pattern, silent)
}

/**
 * VALUES clause: VALUES ?var { value1 value2 ... }
 *
 * Each row must have one entry per variable. A `null` entry renders as `UNDEF`.
 */
public data class ValuesPatternAst(
    public val variables: List<Var>,
    public val values: List<List<RdfTerm?>>,
) : GraphPatternAst {
    init {
        require(values.all { it.size == variables.size }) {
            "Every VALUES row must have exactly ${variables.size} entries"
        }
    }
}

/**
 * Property path pattern: subject path object
 */
public data class PropertyPathPatternAst(
    public val subject: RdfTerm,
    public val path: PropertyPathAst,
    public val obj: RdfTerm,
) : GraphPatternAst

/**
 * RDF 1.2 triple-term pattern: `<<( subject predicate object )>>`.
 *
 * Triple terms in RDF 1.2 are object-position only. This AST node is consumed
 * by [TripleTermObjectPatternAst] and [ReifierPatternAst] which place it in a
 * legal position; the renderer rejects it when used as a standalone pattern.
 */
public data class TripleTermPatternAst(
    public val subject: RdfTerm,
    public val predicate: RdfTerm,
    public val obj: RdfTerm,
) : GraphPatternAst

/**
 * Triple pattern with a triple term in the object position:
 * `subject predicate <<( s p o )>>` (RDF 1.2).
 */
public data class TripleTermObjectPatternAst(
    public val subject: RdfTerm,
    public val predicate: RdfTerm,
    public val tripleTerm: TripleTermPatternAst,
) : GraphPatternAst

/**
 * RDF 1.2 reifier pattern: `subject rdf:reifies <<( s p o )>>` (rendered with the
 * full `rdf:reifies` IRI, so no prefix declaration is needed).
 *
 * `subject` is the reifier (an IRI, blank node, or variable) and the triple
 * term is the triple it names. Other graph patterns can attach metadata to the
 * same reifier alongside this one.
 */
public data class ReifierPatternAst(
    public val reifier: RdfTerm,
    public val tripleTerm: TripleTermPatternAst,
) : GraphPatternAst

/**
 * Legacy RDF-star quoted triple pattern: `<< subject predicate object >>`.
 * Renders as the SPARQL 1.2 reified-triple block `<< s p o >> .`, which matches
 * any reifier of the triple. New code should use [ReifierPatternAst] or
 * [TripleTermObjectPatternAst].
 */
@Deprecated(
    message = "Use TripleTermPatternAst (RDF 1.2). The renderer still emits valid RDF 1.2 syntax.",
    replaceWith = ReplaceWith("TripleTermPatternAst(subject, predicate, obj)"),
)
public data class QuotedTriplePatternAst(
    public val subject: RdfTerm,
    public val predicate: RdfTerm,
    public val obj: RdfTerm,
) : GraphPatternAst

/**
 * Legacy RDF-star triple pattern with a quoted triple as subject. Deprecated
 * because RDF 1.2 forbids subject-position triple terms; use
 * [ReifierPatternAst] (with `rdf:reifies`) instead.
 */
@Deprecated(
    message = "Subject-position triple terms are forbidden in RDF 1.2. Use ReifierPatternAst.",
    replaceWith = ReplaceWith("ReifierPatternAst(reifier, tripleTerm)"),
)
@Suppress("DEPRECATION")
public data class RdfStarTriplePatternAst(
    public val quotedTriple: QuotedTriplePatternAst,
    public val predicate: RdfTerm,
    public val obj: RdfTerm,
) : GraphPatternAst

/**
 * BIND clause: BIND(expression AS ?var)
 */
public data class BindPatternAst(
    public val variable: Var,
    public val expression: ExpressionAst,
) : GraphPatternAst

/**
 * FILTER clause: FILTER(expression)
 */
public data class FilterPatternAst(
    public val expression: FilterExpressionAst,
) : GraphPatternAst

/**
 * Sub-select pattern: { SELECT ... WHERE ... }
 */
public data class SubSelectPatternAst(
    public val query: SelectQueryAst,
) : GraphPatternAst
