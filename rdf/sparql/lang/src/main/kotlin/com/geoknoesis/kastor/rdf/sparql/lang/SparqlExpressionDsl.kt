// SPDX-License-Identifier: Apache-2.0
@file:JvmName("SparqlDslKt")
@file:JvmMultifileClass

package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.*

// ============================================================================
// PROPERTY PATH BUILDERS
// ============================================================================

public fun path(term: RdfTerm): PropertyPathAst = BasicPathAst(term)

public fun PropertyPathAst.oneOrMore(): PropertyPathAst = OneOrMorePathAst(this)
public fun PropertyPathAst.zeroOrMore(): PropertyPathAst = ZeroOrMorePathAst(this)
public fun PropertyPathAst.zeroOrOne(): PropertyPathAst = ZeroOrOnePathAst(this)
public fun PropertyPathAst.inverse(): PropertyPathAst = InversePathAst(this)
public fun PropertyPathAst.negation(): PropertyPathAst = NegationPathAst(this)

public infix fun PropertyPathAst.alternative(other: PropertyPathAst): PropertyPathAst =
    AlternativePathAst(this, other)

public infix fun PropertyPathAst.sequence(other: PropertyPathAst): PropertyPathAst =
    SequencePathAst(this, other)

/**
 * Exactly [n] steps of this path. SPARQL has no `{n}` quantifier, so the query spells the
 * repetition out (`p/p/p` for `exactly(3)`); see [RangePathAst] for the limits. [n] must be 1 to
 * [MAX_PATH_REPETITION].
 */
public fun PropertyPathAst.exactly(n: Int): PropertyPathAst = repetition(n, n)

/** [n] or more steps of this path: `p/p+` for `atLeast(2)`, `p+` for `atLeast(1)`, `p*` for `atLeast(0)`. */
public fun PropertyPathAst.atLeast(n: Int): PropertyPathAst = repetition(n, null)

/** Zero to [m] steps of this path: `p?/p?` for `atMost(2)`. A subject is always reached from itself by zero steps. */
public fun PropertyPathAst.atMost(m: Int): PropertyPathAst = repetition(0, m)

/** [n] to [m] steps of this path: `p/p?/p?` for `between(1, 3)`. */
public fun PropertyPathAst.between(n: Int, m: Int): PropertyPathAst = repetition(n, m)

private fun PropertyPathAst.repetition(min: Int, max: Int?): PropertyPathAst {
    requirePathRepetition(min, max)
    return RangePathAst(this, min, max)
}

// ============================================================================
// EXPRESSION BUILDERS
// ============================================================================

// Comparison operators (infix)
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

// Convenience overloads for common types
public infix fun Var.eq(value: String): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.EQ, TermExpressionAst(string(value)))

public infix fun Var.eq(value: Int): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.EQ, TermExpressionAst(value.toLiteral()))

public infix fun Var.eq(value: Long): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.EQ, TermExpressionAst(value.toLiteral()))

public infix fun Var.eq(value: Double): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.EQ, TermExpressionAst(value.toLiteral()))

public infix fun Var.eq(value: Boolean): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.EQ, TermExpressionAst(boolean(value)))

// Convenience: eq with Literal
public infix fun Var.eq(literal: Literal): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.EQ, TermExpressionAst(literal))

public infix fun Var.gt(value: Int): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.GT, TermExpressionAst(value.toLiteral()))

public infix fun Var.gt(value: Long): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.GT, TermExpressionAst(value.toLiteral()))

public infix fun Var.gt(value: Double): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.GT, TermExpressionAst(value.toLiteral()))

public infix fun Var.lt(value: Int): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.LT, TermExpressionAst(value.toLiteral()))

public infix fun Var.lt(value: Long): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.LT, TermExpressionAst(value.toLiteral()))

public infix fun Var.lt(value: Double): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.LT, TermExpressionAst(value.toLiteral()))

public infix fun Var.gte(value: Int): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.GTE, TermExpressionAst(value.toLiteral()))

public infix fun Var.gte(value: Long): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.GTE, TermExpressionAst(value.toLiteral()))

public infix fun Var.gte(value: Double): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.GTE, TermExpressionAst(value.toLiteral()))

public infix fun Var.lte(value: Int): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.LTE, TermExpressionAst(value.toLiteral()))

public infix fun Var.lte(value: Long): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.LTE, TermExpressionAst(value.toLiteral()))

public infix fun Var.lte(value: Double): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.LTE, TermExpressionAst(value.toLiteral()))

public infix fun Var.ne(value: String): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.NE, TermExpressionAst(string(value)))

public infix fun Var.ne(value: Int): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.NE, TermExpressionAst(value.toLiteral()))

public infix fun Var.ne(value: Long): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.NE, TermExpressionAst(value.toLiteral()))

public infix fun Var.ne(value: Double): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.NE, TermExpressionAst(value.toLiteral()))

public infix fun Var.ne(value: Boolean): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.NE, TermExpressionAst(boolean(value)))

public infix fun Var.ne(literal: Literal): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.NE, TermExpressionAst(literal))

public infix fun Var.eq(resource: RdfResource): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.EQ, TermExpressionAst(resource))

public infix fun Var.ne(resource: RdfResource): FilterExpressionAst =
    ComparisonExpressionAst(TermExpressionAst(this), ComparisonOperator.NE, TermExpressionAst(resource))

// Logical operators
public infix fun FilterExpressionAst.and(other: FilterExpressionAst): FilterExpressionAst =
    AndExpressionAst(this, other)

public infix fun FilterExpressionAst.or(other: FilterExpressionAst): FilterExpressionAst =
    OrExpressionAst(this, other)

public fun not(expr: FilterExpressionAst): FilterExpressionAst = NotExpressionAst(expr)

/** `!condition`, the same as [not]. */
@JvmName("negated")
public operator fun FilterExpressionAst.not(): FilterExpressionAst = NotExpressionAst(this)

/** Arithmetic negation: `-expression`. */
public operator fun ExpressionAst.unaryMinus(): ExpressionAst = UnaryMinusExpressionAst(this)

/** `EXISTS { block }`: true for a solution when the pattern, with that solution's bindings, has a match. */
public fun exists(block: PatternBuilder.() -> Unit): FilterExpressionAst = ExistsExpressionAst(PatternBuilder().apply(block).build())

/** `NOT EXISTS { block }`: true for a solution when the pattern, with that solution's bindings, has no match. */
public fun notExists(block: PatternBuilder.() -> Unit): FilterExpressionAst =
    ExistsExpressionAst(PatternBuilder().apply(block).build(), negated = true)

/** `this IN (values)`; with no value it is false. */
public fun ExpressionAst.isIn(vararg values: ExpressionAst): FilterExpressionAst = InExpressionAst(this, values.toList())

/** `this IN (values)`; with no value it is false. */
public infix fun ExpressionAst.isIn(values: Collection<ExpressionAst>): FilterExpressionAst = InExpressionAst(this, values.toList())

/** `this NOT IN (values)`; with no value it is true. */
public fun ExpressionAst.isNotIn(vararg values: ExpressionAst): FilterExpressionAst = InExpressionAst(this, values.toList(), negated = true)

/** `this NOT IN (values)`; with no value it is true. */
public infix fun ExpressionAst.isNotIn(values: Collection<ExpressionAst>): FilterExpressionAst =
    InExpressionAst(this, values.toList(), negated = true)

/** `?this IN (terms)` for IRIs and literals. */
public fun Var.isIn(vararg terms: RdfTerm): FilterExpressionAst = InExpressionAst(TermExpressionAst(this), terms.map(::TermExpressionAst))

/** `?this NOT IN (terms)` for IRIs and literals. */
public fun Var.isNotIn(vararg terms: RdfTerm): FilterExpressionAst =
    InExpressionAst(TermExpressionAst(this), terms.map(::TermExpressionAst), negated = true)

// Built-in functions
/**
 * A call of the function [name]: a built-in (`STRLEN`), a prefixed name (`ex:fn`, or `:fn` with the
 * empty prefix) or an IRI. The result is an expression and a filter condition alike, so the call
 * can stand in `bind`, in a projection and directly in `filter { ... }`.
 */
public fun function(name: String, vararg args: ExpressionAst): FunctionCallAst =
    FunctionCallAst(name, args.toList())

@Deprecated(BINARY_COMPATIBILITY, level = DeprecationLevel.HIDDEN)
@JvmName("function")
public fun functionAsExpression(name: String, vararg args: ExpressionAst): ExpressionAst = function(name, *args)

// Common SPARQL functions
public fun bound(variable: Var): FilterExpressionAst = FunctionCallAst("BOUND", listOf(TermExpressionAst(variable)))
public fun isIRI(expr: ExpressionAst): FilterExpressionAst = FunctionCallAst("isIRI", listOf(expr))
public fun isBlank(expr: ExpressionAst): FilterExpressionAst = FunctionCallAst("isBLANK", listOf(expr))
public fun isLiteral(expr: ExpressionAst): FilterExpressionAst = FunctionCallAst("isLITERAL", listOf(expr))
public fun isNumeric(expr: ExpressionAst): FilterExpressionAst = FunctionCallAst("isNUMERIC", listOf(expr))
public fun regex(variable: Var, pattern: String, flags: String? = null): FilterExpressionAst {
    val args = mutableListOf<ExpressionAst>(TermExpressionAst(variable), TermExpressionAst(string(pattern)))
    flags?.let { args.add(TermExpressionAst(string(it))) }
    return FunctionCallAst("REGEX", args)
}

public fun concat(vararg terms: ExpressionAst): ExpressionAst = FunctionCallAst("CONCAT", terms.toList())
public fun strlen(expr: ExpressionAst): ExpressionAst = FunctionCallAst("STRLEN", listOf(expr))
public fun ucase(expr: ExpressionAst): ExpressionAst = FunctionCallAst("UCASE", listOf(expr))
public fun lcase(expr: ExpressionAst): ExpressionAst = FunctionCallAst("LCASE", listOf(expr))
public fun substr(expr: ExpressionAst, start: Int, length: Int? = null): ExpressionAst {
    val args = mutableListOf<ExpressionAst>(expr, TermExpressionAst(start.toLiteral()))
    length?.let { args.add(TermExpressionAst(it.toLiteral())) }
    return FunctionCallAst("SUBSTR", args)
}

// SPARQL 1.2 functions
public fun triple(s: RdfTerm, p: RdfTerm, o: RdfTerm): ExpressionAst =
    FunctionCallAst("TRIPLE", listOf(TermExpressionAst(s), TermExpressionAst(p), TermExpressionAst(o)))

public fun isTriple(expr: ExpressionAst): FilterExpressionAst = FunctionCallAst("isTRIPLE", listOf(expr))
public fun subject(expr: ExpressionAst): ExpressionAst = FunctionCallAst("SUBJECT", listOf(expr))
public fun predicate(expr: ExpressionAst): ExpressionAst = FunctionCallAst("PREDICATE", listOf(expr))
public fun `object`(expr: ExpressionAst): ExpressionAst = FunctionCallAst("OBJECT", listOf(expr))

public fun langdir(expr: ExpressionAst): ExpressionAst = FunctionCallAst("LANGDIR", listOf(expr))

/** SPARQL 1.2 `hasLANG(expr)`: true if [expr] is a language-tagged literal. */
public fun hasLang(expr: ExpressionAst): FilterExpressionAst = FunctionCallAst("hasLANG", listOf(expr))

/**
 * `LANGMATCHES(LANG(expr), "lang")`: true if the language tag of [expr] matches the language
 * range [lang] (RFC 4647 basic filtering, so `"en"` also matches `en-GB`; `"*"` matches any tag).
 */
public fun hasLang(expr: ExpressionAst, lang: String): FilterExpressionAst =
    FunctionCallAst("LANGMATCHES", listOf(FunctionCallAst("LANG", listOf(expr)), TermExpressionAst(string(lang))))

/** SPARQL 1.2 `hasLANGDIR(expr)`: true if [expr] is a literal with a base direction. */
public fun hasLangdir(expr: ExpressionAst): FilterExpressionAst = FunctionCallAst("hasLANGDIR", listOf(expr))

/** `LANGDIR(expr) = "dir"`: true if [expr] has base direction [dir] (`ltr` or `rtl`). */
public fun hasLangdir(expr: ExpressionAst, dir: String): FilterExpressionAst {
    require(dir == "ltr" || dir == "rtl") { "Base direction must be 'ltr' or 'rtl', got '$dir'" }
    return ComparisonExpressionAst(FunctionCallAst("LANGDIR", listOf(expr)), ComparisonOperator.EQ, TermExpressionAst(string(dir)))
}

public fun strlangdir(expr: ExpressionAst, lang: String, dir: String): ExpressionAst =
    FunctionCallAst("STRLANGDIR", listOf(expr, TermExpressionAst(string(lang)), TermExpressionAst(string(dir))))

public fun replace(expr: ExpressionAst, pattern: String, replacement: String): ExpressionAst =
    FunctionCallAst("REPLACE", listOf(expr, TermExpressionAst(string(pattern)), TermExpressionAst(string(replacement))))

/** SPARQL `REPLACE` already replaces every match; kept as an alias that renders `REPLACE`. */
@Deprecated("SPARQL REPLACE replaces all matches", ReplaceWith("replace(expr, pattern, replacement)"))
public fun replaceAll(expr: ExpressionAst, pattern: String, replacement: String): ExpressionAst =
    FunctionCallAst("REPLACE", listOf(expr, TermExpressionAst(string(pattern)), TermExpressionAst(string(replacement))))

public fun encodeForUri(expr: ExpressionAst): ExpressionAst = FunctionCallAst("ENCODE_FOR_URI", listOf(expr))

@Deprecated("SPARQL has no DECODE_FOR_URI function", level = DeprecationLevel.ERROR)
public fun decodeForUri(expr: ExpressionAst): ExpressionAst =
    throw UnsupportedOperationException("SPARQL has no DECODE_FOR_URI function")

public fun contains(expr: ExpressionAst, substring: String): FilterExpressionAst =
    FunctionCallAst("CONTAINS", listOf(expr, TermExpressionAst(string(substring))))

public fun startsWith(expr: ExpressionAst, prefix: String): FilterExpressionAst =
    FunctionCallAst("STRSTARTS", listOf(expr, TermExpressionAst(string(prefix))))

public fun endsWith(expr: ExpressionAst, suffix: String): FilterExpressionAst =
    FunctionCallAst("STRENDS", listOf(expr, TermExpressionAst(string(suffix))))

public fun strBefore(expr: ExpressionAst, substring: String): ExpressionAst =
    FunctionCallAst("STRBEFORE", listOf(expr, TermExpressionAst(string(substring))))

public fun strAfter(expr: ExpressionAst, substring: String): ExpressionAst =
    FunctionCallAst("STRAFTER", listOf(expr, TermExpressionAst(string(substring))))

public fun rand(): ExpressionAst = FunctionCallAst("RAND", emptyList())

@Deprecated("SPARQL has no RANDOM(); use rand() (xsd:double in [0, 1))", ReplaceWith("rand()"), level = DeprecationLevel.ERROR)
public fun random(): ExpressionAst = throw UnsupportedOperationException("SPARQL has no RANDOM(); use rand()")

public fun now(): ExpressionAst = FunctionCallAst("NOW", emptyList())

@Deprecated("TIMEZONE takes a dateTime argument", ReplaceWith("timezone(expr)"), level = DeprecationLevel.ERROR)
public fun timezone(): ExpressionAst = throw UnsupportedOperationException("TIMEZONE takes a dateTime argument; use timezone(expr)")

/** `TIMEZONE(expr)`: the timezone of an xsd:dateTime as xsd:dayTimeDuration. */
public fun timezone(expr: ExpressionAst): ExpressionAst = FunctionCallAst("TIMEZONE", listOf(expr))
public fun tz(expr: ExpressionAst): ExpressionAst = FunctionCallAst("TZ", listOf(expr))

/** XSD cast `xsd:dateTime(expr)`. */
public fun dateTime(expr: ExpressionAst): ExpressionAst =
    FunctionCallAst(com.geoknoesis.kastor.rdf.vocab.XSD.dateTime.value, listOf(expr))

/** XSD cast `xsd:date(expr)` (e.g. the date part of an xsd:dateTime). */
public fun date(expr: ExpressionAst): ExpressionAst =
    FunctionCallAst(com.geoknoesis.kastor.rdf.vocab.XSD.date.value, listOf(expr))

/** XSD cast `xsd:time(expr)` (e.g. the time part of an xsd:dateTime). */
public fun time(expr: ExpressionAst): ExpressionAst =
    FunctionCallAst(com.geoknoesis.kastor.rdf.vocab.XSD.time.value, listOf(expr))

// Conditional expression
public fun if_(condition: FilterExpressionAst, thenValue: ExpressionAst, elseValue: ExpressionAst): ExpressionAst =
    ConditionalExpressionAst(condition, thenValue, elseValue)

// Aggregate functions
public fun count(expr: ExpressionAst, distinct: Boolean = false): AggregateExpressionAst =
    AggregateExpressionAst(AggregateFunction.COUNT, expr, distinct)

/** `COUNT(*)` / `COUNT(DISTINCT *)`. */
public fun countAll(distinct: Boolean = false): AggregateExpressionAst =
    AggregateExpressionAst(AggregateFunction.COUNT, null, distinct)

public fun sum(expr: ExpressionAst, distinct: Boolean = false): AggregateExpressionAst =
    AggregateExpressionAst(AggregateFunction.SUM, expr, distinct)

public fun avg(expr: ExpressionAst, distinct: Boolean = false): AggregateExpressionAst =
    AggregateExpressionAst(AggregateFunction.AVG, expr, distinct)

public fun min(expr: ExpressionAst): AggregateExpressionAst =
    AggregateExpressionAst(AggregateFunction.MIN, expr, false)

public fun max(expr: ExpressionAst): AggregateExpressionAst =
    AggregateExpressionAst(AggregateFunction.MAX, expr, false)

public fun groupConcat(expr: ExpressionAst, distinct: Boolean = false): AggregateExpressionAst =
    AggregateExpressionAst(AggregateFunction.GROUP_CONCAT, expr, distinct)

/** `GROUP_CONCAT(expr ; SEPARATOR="separator")`. */
public fun groupConcat(expr: ExpressionAst, separator: String, distinct: Boolean = false): AggregateExpressionAst =
    AggregateExpressionAst(AggregateFunction.GROUP_CONCAT, expr, distinct, separator)

public fun sample(expr: ExpressionAst): AggregateExpressionAst =
    AggregateExpressionAst(AggregateFunction.SAMPLE, expr, false)

// Arithmetic operators
public infix fun ExpressionAst.plus(other: ExpressionAst): ExpressionAst =
    ArithmeticExpressionAst(this, ArithmeticOperator.ADD, other)

public infix fun ExpressionAst.minus(other: ExpressionAst): ExpressionAst =
    ArithmeticExpressionAst(this, ArithmeticOperator.SUBTRACT, other)

public infix fun ExpressionAst.times(other: ExpressionAst): ExpressionAst =
    ArithmeticExpressionAst(this, ArithmeticOperator.MULTIPLY, other)

public infix fun ExpressionAst.div(other: ExpressionAst): ExpressionAst =
    ArithmeticExpressionAst(this, ArithmeticOperator.DIVIDE, other)

// Convenience: Var as ExpressionAst
public fun Var.expr(): ExpressionAst = TermExpressionAst(this)

// Convenience: RdfTerm as ExpressionAst
public fun RdfTerm.expr(): ExpressionAst = TermExpressionAst(this)
