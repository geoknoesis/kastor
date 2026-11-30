// SPDX-License-Identifier: Apache-2.0
@file:JvmName("SparqlDslKt")
@file:JvmMultifileClass

package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.*

/**
 * Kotlin-idiomatic SPARQL DSL inspired by Jena SSE.
 *
 * This DSL provides a type-safe, composable way to build SPARQL queries and updates.
 * It uses Kotlin's DSL features (lambda receivers, infix functions) while maintaining
 * an explicit AST structure similar to Jena SSE.
 *
 * ## Design Principles
 * - **Type Safety**: @DslMarker prevents scope leaks
 * - **Composability**: Build complex queries from simple components
 * - **Explicit Structure**: Every construct maps to an AST node
 * - **Kotlin Idioms**: Use infix functions, extension functions, and lambda receivers
 */

// ============================================================================
// DSL MARKER
// ============================================================================

@DslMarker
public annotation class SparqlDslMarker

// ============================================================================
// QUERY BUILDERS
// ============================================================================

/**
 * Creates a SELECT query (returns SparqlSelect for compatibility).
 */
public fun select(vararg variables: String, block: SelectBuilder.() -> Unit = {}): SparqlSelect {
    val builder = SelectBuilder(variables.map { VariableSelectItemAst(`var`(it)) })
    builder.apply(block)
    return builder.build().toSparqlSelect()
}

/**
 * Creates a SELECT query with Var objects (returns SparqlSelect for compatibility).
 */
public fun select(vararg variables: Var, block: SelectBuilder.() -> Unit = {}): SparqlSelect {
    val builder = SelectBuilder(variables.map { VariableSelectItemAst(it) })
    builder.apply(block)
    return builder.build().toSparqlSelect()
}

/**
 * Creates a SELECT query with no initial variables (returns SparqlSelect for compatibility).
 */
public fun select(block: SelectBuilder.() -> Unit): SparqlSelect {
    val builder = SelectBuilder(emptyList())
    builder.apply(block)
    return builder.build().toSparqlSelect()
}

/**
 * Creates an ASK query (returns SparqlAsk for compatibility).
 */
public fun ask(block: AskBuilder.() -> Unit = {}): SparqlAsk {
    val builder = AskBuilder()
    builder.apply(block)
    return builder.build().toSparqlAsk()
}

/**
 * Creates a CONSTRUCT query (returns SparqlConstruct for compatibility).
 */
public fun construct(block: ConstructBuilder.() -> Unit): SparqlConstruct {
    val builder = ConstructBuilder()
    builder.apply(block)
    return builder.build().toSparqlConstruct()
}

/**
 * Creates a DESCRIBE query (returns SparqlDescribe for compatibility).
 */
public fun describe(vararg terms: RdfTerm, block: DescribeBuilder.() -> Unit = {}): SparqlDescribe {
    val builder = DescribeBuilder(terms.toList())
    builder.apply(block)
    return builder.build().toSparqlDescribe()
}

/**
 * Creates a DESCRIBE * query (returns SparqlDescribe for compatibility).
 */
public fun describeAll(block: DescribeBuilder.() -> Unit = {}): SparqlDescribe {
    val builder = DescribeBuilder(emptyList())
    builder.apply(block)
    return builder.build().toSparqlDescribe()
}

// ============================================================================
// SELECT BUILDER
// ============================================================================

@SparqlDslMarker
public class SelectBuilder(initialItems: List<SelectItemAst>) {
    private val items = initialItems.toMutableList()
    private var version: String? = null
    private val prefixes = mutableListOf<PrefixDeclaration>()
    private var where: GraphPatternAst? = null
    private val from = mutableListOf<Iri>()
    private val fromNamed = mutableListOf<Iri>()
    private val groupBy = mutableListOf<Var>()
    private val groupByExpressions = mutableListOf<GroupConditionAst>()
    private val having = mutableListOf<FilterExpressionAst>()
    private val orderBy = mutableListOf<OrderClauseAst>()
    private var limit: Int? = null
    private var offset: Int? = null
    private var distinct = false
    private var reduced = false

    public fun version(version: String): Unit {
        this.version = VersionDeclaration(version).version
    }

    public fun prefix(prefix: String, namespace: String): Unit {
        prefixes.add(SparqlSyntax.prefixDeclaration(prefix, namespace))
    }

    public fun from(graph: Iri): Unit {
        from.add(graph)
    }

    public fun fromNamed(graph: Iri): Unit {
        fromNamed.add(graph)
    }

    public fun variable(name: String): Unit {
        items.add(VariableSelectItemAst(`var`(name)))
    }

    public fun variable(variable: Var): Unit {
        items.add(VariableSelectItemAst(variable))
    }

    public fun expression(expr: ExpressionAst, alias: String): Unit {
        items.add(AliasedSelectItemAst(expr, alias))
    }

    public fun aggregate(function: AggregateFunction, expr: ExpressionAst, alias: String, distinct: Boolean = false): Unit {
        items.add(AliasedSelectItemAst(AggregateExpressionAst(function, expr, distinct), alias))
    }

    public fun distinct(): Unit {
        distinct = true
    }

    public fun reduced(): Unit {
        reduced = true
    }

    public fun where(block: PatternBuilder.() -> Unit): Unit {
        val builder = PatternBuilder()
        builder.apply(block)
        where = builder.build()
    }

    public fun groupBy(vararg variables: Var): Unit {
        groupBy.addAll(variables)
    }

    /**
     * `GROUP BY (expression)` or, with an [alias], `GROUP BY (expression AS ?alias)`; the alias can
     * then be projected. Conditions are written after the variables of `groupBy(vararg)`, in the
     * order they were added.
     */
    public fun groupBy(expression: ExpressionAst, alias: Var? = null): Unit {
        groupByExpressions.add(GroupConditionAst(expression, alias))
    }

    public fun having(block: HavingBuilder.() -> Unit): Unit {
        val builder = HavingBuilder()
        builder.apply(block)
        having.addAll(builder.filters)
    }

    public fun orderBy(expr: ExpressionAst, direction: OrderDirection = OrderDirection.ASC): Unit {
        orderBy.add(OrderClauseAst(expr, direction))
    }

    public fun orderBy(variable: Var, direction: OrderDirection = OrderDirection.ASC): Unit {
        orderBy.add(OrderClauseAst(TermExpressionAst(variable), direction))
    }

    public fun limit(value: Int): Unit {
        require(value >= 0) { "LIMIT must not be negative: $value" }
        limit = value
    }

    public fun offset(value: Int): Unit {
        require(value >= 0) { "OFFSET must not be negative: $value" }
        offset = value
    }

    /** The query as built so far; later calls on this builder do not change it. */
    public fun build(): SelectQueryAst = SelectQueryAst(
        selectItems = items.toList(),
        version = version,
        prefixes = prefixes.toList(),
        where = where,
        from = from.toList(),
        fromNamed = fromNamed.toList(),
        groupBy = groupBy.toList(),
        having = having.toList(),
        orderBy = orderBy.toList(),
        limit = limit,
        offset = offset,
        distinct = distinct,
        reduced = reduced,
        groupByExpressions = groupByExpressions.toList(),
    )
}

// ============================================================================
// ASK BUILDER
// ============================================================================

@SparqlDslMarker
public class AskBuilder {
    private var version: String? = null
    private val prefixes = mutableListOf<PrefixDeclaration>()
    private var where: GraphPatternAst? = null
    private val from = mutableListOf<Iri>()
    private val fromNamed = mutableListOf<Iri>()

    public fun version(version: String): Unit {
        this.version = VersionDeclaration(version).version
    }

    public fun prefix(prefix: String, namespace: String): Unit {
        prefixes.add(SparqlSyntax.prefixDeclaration(prefix, namespace))
    }

    public fun from(graph: Iri): Unit {
        from.add(graph)
    }

    public fun fromNamed(graph: Iri): Unit {
        fromNamed.add(graph)
    }

    public fun where(block: PatternBuilder.() -> Unit): Unit {
        val builder = PatternBuilder()
        builder.apply(block)
        where = builder.build()
    }

    public fun build(): AskQueryAst = AskQueryAst(
        version = version,
        prefixes = prefixes.toList(),
        where = where,
        from = from.toList(),
        fromNamed = fromNamed.toList(),
    )
}

// ============================================================================
// CONSTRUCT BUILDER
// ============================================================================

@SparqlDslMarker
public class ConstructBuilder {
    private var version: String? = null
    private val prefixes = mutableListOf<PrefixDeclaration>()
    private val template = mutableListOf<TriplePatternAst>()
    private var where: GraphPatternAst? = null
    private val from = mutableListOf<Iri>()
    private val fromNamed = mutableListOf<Iri>()

    public fun version(version: String): Unit {
        this.version = VersionDeclaration(version).version
    }

    public fun prefix(prefix: String, namespace: String): Unit {
        prefixes.add(SparqlSyntax.prefixDeclaration(prefix, namespace))
    }

    public fun from(graph: Iri): Unit {
        from.add(graph)
    }

    public fun fromNamed(graph: Iri): Unit {
        fromNamed.add(graph)
    }

    /**
     * CONSTRUCT templates are triples-only (SPARQL has no quad CONSTRUCT); any other
     * pattern, including GRAPH blocks, is rejected rather than silently dropped.
     */
    public fun template(block: PatternBuilder.() -> Unit): Unit {
        val builder = PatternBuilder()
        builder.apply(block)
        extractTriplePatterns(builder.build(), template)
    }

    public fun where(block: PatternBuilder.() -> Unit): Unit {
        val builder = PatternBuilder()
        builder.apply(block)
        where = builder.build()
    }

    private fun extractTriplePatterns(pattern: GraphPatternAst, result: MutableList<TriplePatternAst>) {
        when (pattern) {
            is TriplePatternAst -> result.add(pattern)
            is GroupPatternAst -> pattern.patterns.forEach { extractTriplePatterns(it, result) }
            else -> throw IllegalArgumentException(
                "CONSTRUCT templates may only contain triple patterns; ${pattern::class.simpleName} is not allowed"
            )
        }
    }

    public fun build(): ConstructQueryAst = ConstructQueryAst(
        template = template.toList(),
        version = version,
        prefixes = prefixes.toList(),
        where = where,
        from = from.toList(),
        fromNamed = fromNamed.toList(),
    )
}

// ============================================================================
// DESCRIBE BUILDER
// ============================================================================

@SparqlDslMarker
public class DescribeBuilder(private val initialTerms: List<RdfTerm>) {
    private var version: String? = null
    private val prefixes = mutableListOf<PrefixDeclaration>()
    private var where: GraphPatternAst? = null
    private val from = mutableListOf<Iri>()
    private val fromNamed = mutableListOf<Iri>()

    public fun version(version: String): Unit {
        this.version = VersionDeclaration(version).version
    }

    public fun prefix(prefix: String, namespace: String): Unit {
        prefixes.add(SparqlSyntax.prefixDeclaration(prefix, namespace))
    }

    public fun from(graph: Iri): Unit {
        from.add(graph)
    }

    public fun fromNamed(graph: Iri): Unit {
        fromNamed.add(graph)
    }

    public fun where(block: PatternBuilder.() -> Unit): Unit {
        val builder = PatternBuilder()
        builder.apply(block)
        where = builder.build()
    }

    public fun build(): DescribeQueryAst = DescribeQueryAst(
        describeTerms = initialTerms.toList(),
        version = version,
        prefixes = prefixes.toList(),
        where = where,
        from = from.toList(),
        fromNamed = fromNamed.toList(),
    )
}

// ============================================================================
// PATTERN BUILDER
// ============================================================================

@SparqlDslMarker
public class PatternBuilder {
    private val patterns = mutableListOf<GraphPatternAst>()

    public fun triple(subject: RdfTerm, predicate: RdfTerm, obj: RdfTerm): Unit {
        patterns.add(TriplePatternAst(subject, predicate, obj))
    }

    public fun optional(block: PatternBuilder.() -> Unit): Unit {
        val builder = PatternBuilder()
        builder.apply(block)
        patterns.add(OptionalPatternAst(builder.build()))
    }

    /**
     * `{ previous } UNION { block }`: only the single pattern added immediately before this call
     * becomes the left operand, so in `triple(a); filter(f); union { b }` the filter, not the
     * triple, is unioned and stops constraining `a`.
     */
    @Deprecated(
        "union { } captures only the immediately preceding pattern. Declare every branch explicitly: " +
            "union({ ... }, { ... }) or unionOf { branch { ... }; branch { ... } }",
        level = DeprecationLevel.WARNING,
    )
    public fun union(block: PatternBuilder.() -> Unit): Unit {
        if (patterns.isEmpty()) {
            val builder = PatternBuilder()
            builder.apply(block)
            patterns.add(builder.build())
        } else {
            val builder = PatternBuilder()
            builder.apply(block)
            val last = patterns.removeAt(patterns.size - 1)
            patterns.add(UnionPatternAst(last, builder.build()))
        }
    }

    /** `{ first } UNION { second } UNION { ... }` with every branch given explicitly. */
    public fun union(
        first: PatternBuilder.() -> Unit,
        second: PatternBuilder.() -> Unit,
        vararg more: PatternBuilder.() -> Unit,
    ): Unit {
        patterns.add(unionPattern(listOf(first, second) + more))
    }

    /** `{ b1 } UNION { b2 } UNION { ... }` built from `branch { ... }` calls (at least two). */
    public fun unionOf(block: UnionBuilder.() -> Unit): Unit {
        val branches = UnionBuilder().apply(block).branches
        require(branches.size >= 2) { "unionOf { } needs at least two branch { } blocks, got ${branches.size}" }
        patterns.add(unionPattern(branches))
    }

    private fun unionPattern(branches: List<PatternBuilder.() -> Unit>): GraphPatternAst =
        branches.map { PatternBuilder().apply(it).build() }.reduce { left, right -> UnionPatternAst(left, right) }

    /**
     * `MINUS { block }`, applied (as in SPARQL) to everything that precedes it in the
     * current group. It is never turned into a plain group/join.
     */
    public fun minus(block: PatternBuilder.() -> Unit): Unit {
        val builder = PatternBuilder()
        builder.apply(block)
        patterns.add(MinusPatternAst(GroupPatternAst(emptyList()), builder.build()))
    }

    public fun graph(graphName: RdfTerm, block: PatternBuilder.() -> Unit): Unit {
        val builder = PatternBuilder()
        builder.apply(block)
        patterns.add(GraphPatternAstImpl(graphName, builder.build()))
    }

    public fun service(endpoint: RdfTerm, block: PatternBuilder.() -> Unit): Unit {
        service(endpoint, silent = false, block = block)
    }

    /**
     * `SERVICE endpoint { block }`, or `SERVICE SILENT endpoint { block }` when [silent]: a remote
     * service that fails then contributes one solution without bindings instead of failing the query.
     */
    public fun service(endpoint: RdfTerm, silent: Boolean, block: PatternBuilder.() -> Unit): Unit {
        val builder = PatternBuilder()
        builder.apply(block)
        patterns.add(ServicePatternAst(endpoint, builder.build(), silent))
    }

    public fun values(variable: Var, vararg values: RdfTerm): Unit {
        patterns.add(ValuesPatternAst(listOf(variable), values.map { listOf(it) }))
    }

    /** Multi-variable VALUES; a `null` entry renders as `UNDEF`. */
    public fun values(variables: List<Var>, values: List<List<RdfTerm?>>): Unit {
        patterns.add(ValuesPatternAst(variables, values))
    }

    public fun propertyPath(subject: RdfTerm, path: PropertyPathAst, obj: RdfTerm): Unit {
        patterns.add(PropertyPathPatternAst(subject, path, obj))
    }

    @Suppress("DEPRECATION")
    public fun quotedTriple(subject: RdfTerm, predicate: RdfTerm, obj: RdfTerm): Unit {
        patterns.add(QuotedTriplePatternAst(subject, predicate, obj))
    }

    public fun bind(variable: Var, expression: ExpressionAst): Unit {
        patterns.add(BindPatternAst(variable, expression))
    }

    // Convenience: bind with RdfTerm (converts to ExpressionAst)
    public fun bind(variable: Var, term: RdfTerm): Unit {
        patterns.add(BindPatternAst(variable, TermExpressionAst(term)))
    }

    public fun filter(block: FilterBuilder.() -> FilterExpressionAst): Unit {
        val builder = FilterBuilder()
        patterns.add(FilterPatternAst(builder.block()))
    }

    public fun filter(expression: FilterExpressionAst): Unit {
        patterns.add(FilterPatternAst(expression))
    }

    // Hidden: it made `filter { ... }` ambiguous with the FilterBuilder overload.
    // Kept (hidden) for binary compatibility only.
    @Deprecated("Use filter { ... } (FilterBuilder receiver) or filter(expression)", level = DeprecationLevel.HIDDEN)
    public fun filter(expr: () -> FilterExpressionAst): Unit {
        patterns.add(FilterPatternAst(expr()))
    }

    public fun subSelect(block: SelectBuilder.() -> Unit): Unit {
        val builder = SelectBuilder(emptyList())
        builder.apply(block)
        patterns.add(SubSelectPatternAst(builder.build()))
    }

    public fun build(): GraphPatternAst = GroupPatternAst(patterns.toList())
}

/** Collects the branches of [PatternBuilder.unionOf]. */
@SparqlDslMarker
public class UnionBuilder {
    internal val branches = mutableListOf<PatternBuilder.() -> Unit>()

    public fun branch(block: PatternBuilder.() -> Unit): Unit {
        branches.add(block)
    }
}

// ============================================================================
// FILTER BUILDER
// ============================================================================

@SparqlDslMarker
public class FilterBuilder {
    public infix fun ExpressionAst.eq(other: ExpressionAst): FilterExpressionAst =
        ComparisonExpressionAst(this, ComparisonOperator.EQ, other)

    public infix fun ExpressionAst.ne(other: ExpressionAst): FilterExpressionAst =
        ComparisonExpressionAst(this, ComparisonOperator.NE, other)

    public infix fun ExpressionAst.lt(other: ExpressionAst): FilterExpressionAst =
        ComparisonExpressionAst(this, ComparisonOperator.LT, other)

    public infix fun ExpressionAst.lte(other: ExpressionAst): FilterExpressionAst =
        ComparisonExpressionAst(this, ComparisonOperator.LTE, other)

    public infix fun ExpressionAst.gt(other: ExpressionAst): FilterExpressionAst =
        ComparisonExpressionAst(this, ComparisonOperator.GT, other)

    public infix fun ExpressionAst.gte(other: ExpressionAst): FilterExpressionAst =
        ComparisonExpressionAst(this, ComparisonOperator.GTE, other)

    public infix fun FilterExpressionAst.and(other: FilterExpressionAst): FilterExpressionAst =
        AndExpressionAst(this, other)

    public infix fun FilterExpressionAst.or(other: FilterExpressionAst): FilterExpressionAst =
        OrExpressionAst(this, other)

    public fun not(expr: FilterExpressionAst): FilterExpressionAst = NotExpressionAst(expr)
}

// ============================================================================
// HAVING BUILDER
// ============================================================================

@SparqlDslMarker
public class HavingBuilder {
    public val filters: MutableList<FilterExpressionAst> = mutableListOf()

    public fun filter(expression: FilterExpressionAst): Unit {
        filters.add(expression)
    }
}
