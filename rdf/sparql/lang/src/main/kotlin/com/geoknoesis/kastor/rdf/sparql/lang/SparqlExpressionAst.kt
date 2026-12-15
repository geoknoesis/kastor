// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.RdfTerm

// ============================================================================
// PROPERTY PATHS
// ============================================================================

/**
 * Base interface for SPARQL property paths.
 */
public sealed interface PropertyPathAst

/**
 * Basic property path (IRI or variable).
 */
public data class BasicPathAst(public val term: RdfTerm) : PropertyPathAst

/**
 * One or more: path+
 */
public data class OneOrMorePathAst(public val path: PropertyPathAst) : PropertyPathAst

/**
 * Zero or more: path*
 */
public data class ZeroOrMorePathAst(public val path: PropertyPathAst) : PropertyPathAst

/**
 * Zero or one: path?
 */
public data class ZeroOrOnePathAst(public val path: PropertyPathAst) : PropertyPathAst

/**
 * Inverse: ^path
 */
public data class InversePathAst(public val path: PropertyPathAst) : PropertyPathAst

/**
 * Negation: !path
 */
public data class NegationPathAst(public val path: PropertyPathAst) : PropertyPathAst

/**
 * Alternative: path1 | path2
 */
public data class AlternativePathAst(
    public val left: PropertyPathAst,
    public val right: PropertyPathAst,
) : PropertyPathAst

/**
 * Sequence: path1 / path2
 */
public data class SequencePathAst(
    public val left: PropertyPathAst,
    public val right: PropertyPathAst,
) : PropertyPathAst

/**
 * Bounded repetition of a path: [min] to [max] steps, or [min] and more when [max] is `null`.
 *
 * SPARQL 1.1/1.2 has no `{n,m}` quantifier (it was dropped from the final grammar), so the renderer
 * writes the repetition out as the sequence it stands for: `p{3}` as `p/p/p`, `p{1,3}` as
 * `p/p?/p?`, `p{0,2}` as `p?/p?`, `p{2,}` as `p/p+`, `p{1,}` as `p+` and `p{0,}` as `p*`.
 *
 * Because every step is written, a repetition is limited to [MAX_PATH_REPETITION] steps (and nested
 * repetitions to [MAX_EXPANDED_PATH_STEPS] steps in all). `p{0}` and `p{0,0}`, the empty path, have
 * no SPARQL form and are rejected, as are a negative [min] and a [max] below [min]. The bounds are
 * checked by the path builders (`exactly`, `atLeast`, `atMost`, `between`) and again when a query is
 * rendered.
 */
public data class RangePathAst(
    public val path: PropertyPathAst,
    public val min: Int,
    public val max: Int?,
) : PropertyPathAst

/** The most steps one bounded path repetition ([RangePathAst]) may be written out to. */
public const val MAX_PATH_REPETITION: Int = 64

/** The most steps all bounded repetitions of one property path may be written out to together. */
public const val MAX_EXPANDED_PATH_STEPS: Int = 1024

/** Checks the bounds of a [RangePathAst]; every message says "repetition". */
internal fun requirePathRepetition(min: Int, max: Int?) {
    require(min >= 0) { "A path repetition cannot have a negative lower bound: $min" }
    require(max == null || max >= min) { "The upper bound of a path repetition must not be below its lower bound: {$min,$max}" }
    require(max == null || max >= 1) {
        "A path repetition of at most zero steps is the empty path, which SPARQL cannot express: {$min,$max}"
    }
    require((max ?: min) <= MAX_PATH_REPETITION) {
        "A path repetition is written out step by step and is limited to $MAX_PATH_REPETITION steps: {$min,${max ?: ""}}"
    }
}

// ============================================================================
// EXPRESSIONS
// ============================================================================

/**
 * Base interface for all SPARQL expressions (used in SELECT, BIND, FILTER).
 */
public sealed interface ExpressionAst

/**
 * Base interface for filter expressions (boolean-valued).
 */
public sealed interface FilterExpressionAst : ExpressionAst

/**
 * RDF term as expression (variable, IRI, literal).
 */
public data class TermExpressionAst(public val term: RdfTerm) : ExpressionAst

/**
 * Comparison operators: =, !=, <, <=, >, >=
 */
public data class ComparisonExpressionAst(
    public val left: ExpressionAst,
    public val operator: ComparisonOperator,
    public val right: ExpressionAst,
) : FilterExpressionAst

public enum class ComparisonOperator(public val symbol: String) {
    EQ("="),
    NE("!="),
    LT("<"),
    LTE("<="),
    GT(">"),
    GTE(">="),
}

/**
 * Logical operators: &&, ||, !
 */
public data class AndExpressionAst(
    public val left: FilterExpressionAst,
    public val right: FilterExpressionAst,
) : FilterExpressionAst

public data class OrExpressionAst(
    public val left: FilterExpressionAst,
    public val right: FilterExpressionAst,
) : FilterExpressionAst

public data class NotExpressionAst(
    public val expression: FilterExpressionAst,
) : FilterExpressionAst

/**
 * `EXISTS { pattern }`, or `NOT EXISTS { pattern }` when [negated]: whether [pattern] has a
 * solution given the bindings of the solution the expression is evaluated for.
 */
public data class ExistsExpressionAst(
    public val pattern: GraphPatternAst,
    public val negated: Boolean = false,
) : FilterExpressionAst

/**
 * `expression IN (values)`, or `expression NOT IN (values)` when [negated]. An empty list is legal:
 * `IN ()` is false and `NOT IN ()` true.
 */
public data class InExpressionAst(
    public val expression: ExpressionAst,
    public val values: List<ExpressionAst>,
    public val negated: Boolean = false,
) : FilterExpressionAst

/** Arithmetic negation: `-expression`. */
public data class UnaryMinusExpressionAst(
    public val expression: ExpressionAst,
) : ExpressionAst

/**
 * Effective Boolean Value (EBV) wrapper turning any [ExpressionAst] (such as a variable or literal)
 * into a [FilterExpressionAst] without emitting synthetic functions.
 */
public data class BooleanFilterAst(
    public val expression: ExpressionAst,
) : FilterExpressionAst

/**
 * Built-in function call.
 */
public data class FunctionCallAst(
    public val name: String,
    public val arguments: List<ExpressionAst>,
) : ExpressionAst, FilterExpressionAst

/**
 * Conditional expression: IF(condition, thenValue, elseValue)
 */
public data class ConditionalExpressionAst(
    public val condition: FilterExpressionAst,
    public val thenValue: ExpressionAst,
    public val elseValue: ExpressionAst,
) : ExpressionAst

/**
 * Aggregate function: COUNT(?var), SUM(?var), etc.
 *
 * A `null` [expression] renders `*` and is only valid for `COUNT`. [separator]
 * renders `; SEPARATOR="..."` and is only valid for `GROUP_CONCAT`.
 */
public data class AggregateExpressionAst(
    public val function: AggregateFunction,
    public val expression: ExpressionAst?,
    public val distinct: Boolean = false,
    public val separator: String? = null,
) : ExpressionAst {
    init {
        require(expression != null || function == AggregateFunction.COUNT) { "Only COUNT accepts '*'" }
        require(separator == null || function == AggregateFunction.GROUP_CONCAT) { "SEPARATOR is only valid for GROUP_CONCAT" }
    }

    @Deprecated(BINARY_COMPATIBILITY, level = DeprecationLevel.HIDDEN)
    public constructor(function: AggregateFunction, expression: ExpressionAst, distinct: Boolean = false) :
        this(function, expression, distinct, null)

    @Deprecated(BINARY_COMPATIBILITY, level = DeprecationLevel.HIDDEN)
    @JvmName("copy")
    public fun copyWithoutSeparator(
        function: AggregateFunction = this.function,
        expression: ExpressionAst = compatNotNull(this.expression, "expression"),
        distinct: Boolean = this.distinct,
    ): AggregateExpressionAst =
        AggregateExpressionAst(function, expression, distinct, separator.takeIf { function == AggregateFunction.GROUP_CONCAT })
}

public enum class AggregateFunction(public val functionName: String) {
    COUNT("COUNT"),
    SUM("SUM"),
    AVG("AVG"),
    MIN("MIN"),
    MAX("MAX"),
    GROUP_CONCAT("GROUP_CONCAT"),
    SAMPLE("SAMPLE"),
}

/**
 * Arithmetic operators: +, -, *, /
 */
public data class ArithmeticExpressionAst(
    public val left: ExpressionAst,
    public val operator: ArithmeticOperator,
    public val right: ExpressionAst,
) : ExpressionAst

public enum class ArithmeticOperator(public val symbol: String) {
    ADD("+"),
    SUBTRACT("-"),
    MULTIPLY("*"),
    DIVIDE("/"),
}

// ============================================================================
// ORDER BY
// ============================================================================

/**
 * ORDER BY clause item.
 */
public data class OrderClauseAst(
    public val expression: ExpressionAst,
    public val direction: OrderDirection = OrderDirection.ASC,
)

public enum class OrderDirection {
    ASC,
    DESC,
}
