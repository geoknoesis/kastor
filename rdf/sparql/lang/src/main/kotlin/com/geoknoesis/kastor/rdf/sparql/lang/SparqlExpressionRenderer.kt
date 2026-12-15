// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.*

/**
 * Internal expression, property-path, term, and blank-node scope rendering helpers for [SparqlRenderer].
 */
internal object SparqlExpressionRenderer {

    // ============================================================================
    // PROPERTY PATHS
    // ============================================================================

    /** Binding strength of path operators, from loosest to tightest (SPARQL 1.1 §18.4 grammar rules 88-95). */
    private enum class PathPrecedence { ALTERNATIVE, SEQUENCE, INVERSE, MODIFIED, PRIMARY }

    fun renderPropertyPath(path: PropertyPathAst): String = renderPath(path, PathPrecedence.ALTERNATIVE)

    private fun renderPath(path: PropertyPathAst, required: PathPrecedence): String {
        val (text, precedence) = renderPathWithPrecedence(path)
        return if (precedence < required) "($text)" else text
    }

    private fun renderPathWithPrecedence(path: PropertyPathAst): Pair<String, PathPrecedence> = when (path) {
        is BasicPathAst -> {
            require(path.term is Iri) { "Property path steps must be IRIs, got ${path.term::class.simpleName}" }
            renderTerm(path.term) to PathPrecedence.PRIMARY
        }
        is OneOrMorePathAst -> "${renderPath(path.path, PathPrecedence.PRIMARY)}+" to PathPrecedence.MODIFIED
        is ZeroOrMorePathAst -> "${renderPath(path.path, PathPrecedence.PRIMARY)}*" to PathPrecedence.MODIFIED
        is ZeroOrOnePathAst -> "${renderPath(path.path, PathPrecedence.PRIMARY)}?" to PathPrecedence.MODIFIED
        is InversePathAst -> "^${renderPath(path.path, PathPrecedence.MODIFIED)}" to PathPrecedence.INVERSE
        is SequencePathAst ->
            "${renderPath(path.left, PathPrecedence.SEQUENCE)}/${renderPath(path.right, PathPrecedence.SEQUENCE)}" to PathPrecedence.SEQUENCE
        is AlternativePathAst ->
            "${renderPath(path.left, PathPrecedence.ALTERNATIVE)}|${renderPath(path.right, PathPrecedence.ALTERNATIVE)}" to PathPrecedence.ALTERNATIVE
        is NegationPathAst -> renderNegatedPropertySet(path.path) to PathPrecedence.PRIMARY
        // SPARQL has no `{n,m}` quantifier: the repetition is written as the sequence it stands for.
        is RangePathAst -> renderPathWithPrecedence(expandRange(path))
    }

    /**
     * [range] without a quantifier: `min` steps, followed by `max - min` optional steps, or by a
     * repeated step when there is no upper bound (`p{2,}` is `p/p+`, `p{0,}` is `p*`).
     */
    private fun expandRange(range: RangePathAst): PropertyPathAst {
        requirePathRepetition(range.min, range.max)
        val step = range.path
        val max = range.max
        if (max == null && range.min == 0) return ZeroOrMorePathAst(step)
        val steps = ArrayList<PropertyPathAst>()
        if (max == null) {
            repeat(range.min - 1) { steps += step }
            steps += OneOrMorePathAst(step)
        } else {
            repeat(range.min) { steps += step }
            repeat(max - range.min) { steps += ZeroOrOnePathAst(step) }
        }
        return steps.reduce { left, right -> SequencePathAst(left, right) }
    }

    /** How many steps [path] is once its bounded repetitions are written out; saturates instead of overflowing. */
    fun expandedSteps(path: PropertyPathAst): Long = when (path) {
        is BasicPathAst -> 1
        is OneOrMorePathAst -> expandedSteps(path.path)
        is ZeroOrMorePathAst -> expandedSteps(path.path)
        is ZeroOrOnePathAst -> expandedSteps(path.path)
        is InversePathAst -> expandedSteps(path.path)
        is NegationPathAst -> expandedSteps(path.path)
        is SequencePathAst -> saturated(expandedSteps(path.left) + expandedSteps(path.right))
        is AlternativePathAst -> saturated(expandedSteps(path.left) + expandedSteps(path.right))
        is RangePathAst -> saturated(expandedSteps(path.path) * maxOf(1, (path.max ?: path.min).toLong().coerceIn(0, Int.MAX_VALUE.toLong())))
    }

    private fun saturated(steps: Long): Long = minOf(steps, Int.MAX_VALUE.toLong())

    /** `!iri`, `!^iri` or `!(iri|^iri|...)` — the only forms the grammar allows after `!`. */
    private fun renderNegatedPropertySet(path: PropertyPathAst): String {
        val members = alternativeMembers(path).map { member ->
            val inverseBasic = (member as? InversePathAst)?.path as? BasicPathAst
            when {
                member is BasicPathAst && member.term is Iri -> renderTerm(member.term)
                inverseBasic != null && inverseBasic.term is Iri -> "^${renderTerm(inverseBasic.term)}"
                else -> throw IllegalArgumentException(
                    "A negated property set may only contain IRIs and inverse IRIs (e.g. !(a|^b))"
                )
            }
        }
        return if (members.size == 1) "!${members.first()}" else "!(${members.joinToString("|")})"
    }

    private fun alternativeMembers(path: PropertyPathAst): List<PropertyPathAst> =
        if (path is AlternativePathAst) alternativeMembers(path.left) + alternativeMembers(path.right) else listOf(path)

    // ============================================================================
    // EXPRESSIONS
    // ============================================================================

    fun renderExpression(expr: ExpressionAst): String = when (expr) {
        is TermExpressionAst -> {
            require(!containsBlankNode(expr.term)) {
                "Blank nodes cannot be used in SPARQL expressions (FILTER, BIND, SELECT, ORDER BY, HAVING); " +
                    "use a variable or the BNODE() function instead"
            }
            renderTerm(expr.term)
        }
        // Relational expressions do not chain in the grammar (`?a = ?b = ?c` is not legal), so an operand
        // must bind tighter than a comparison.
        is ComparisonExpressionAst ->
            "${renderOperand(expr.left, Precedence.ADDITIVE)} ${expr.operator.symbol} ${renderOperand(expr.right, Precedence.ADDITIVE)}"
        is AndExpressionAst ->
            "(${renderOperand(expr.left, Precedence.RELATIONAL)} && ${renderOperand(expr.right, Precedence.RELATIONAL)})"
        is OrExpressionAst ->
            "(${renderOperand(expr.left, Precedence.RELATIONAL)} || ${renderOperand(expr.right, Precedence.RELATIONAL)})"
        is NotExpressionAst -> "!(${renderExpression(expr.expression)})"
        // `'-' PrimaryExpression`: anything that is not primary is bracketed, a nested minus included (`-(-?a)`).
        is UnaryMinusExpressionAst -> "-${renderOperand(expr.expression, Precedence.PRIMARY)}"
        // `NumericExpression ('NOT')? 'IN' ExpressionList`: relational like a comparison, with complete expressions in the list.
        is InExpressionAst ->
            "${renderOperand(expr.expression, Precedence.ADDITIVE)} ${if (expr.negated) "NOT IN" else "IN"} " +
                "(${expr.values.joinToString(", ") { renderExpression(it) }})"
        is ExistsExpressionAst -> "${if (expr.negated) "NOT EXISTS" else "EXISTS"} ${SparqlRenderer.renderGroup(expr.pattern, 0)}"
        is BooleanFilterAst -> renderExpression(expr.expression)
        is FunctionCallAst ->
            "${SparqlSyntax.functionName(expr.name)}(${expr.arguments.joinToString(", ") { renderExpression(it) }})"
        is ConditionalExpressionAst ->
            "IF(${renderExpression(expr.condition)}, ${renderExpression(expr.thenValue)}, ${renderExpression(expr.elseValue)})"
        is AggregateExpressionAst -> renderAggregate(expr)
        // `?a = ?b + ?c` is `?a = (?b + ?c)`: a comparison that is an operand needs its own brackets.
        is ArithmeticExpressionAst ->
            "(${renderOperand(expr.left, Precedence.UNARY)} ${expr.operator.symbol} ${renderOperand(expr.right, Precedence.UNARY)})"
    }

    /**
     * How tightly the text [renderExpression] writes for an expression holds together, in the order
     * of the SPARQL grammar (ConditionalOrExpression ... PrimaryExpression). Only what the renderer
     * writes without enclosing brackets can be less than [PRIMARY].
     */
    private enum class Precedence { RELATIONAL, ADDITIVE, UNARY, PRIMARY }

    private fun precedence(expr: ExpressionAst): Precedence = when (expr) {
        // Written bare: `left op right`, `left IN (...)`.
        is ComparisonExpressionAst, is InExpressionAst -> Precedence.RELATIONAL
        // Written `!(...)` and `-operand`.
        is NotExpressionAst, is UnaryMinusExpressionAst -> Precedence.UNARY
        // `EXISTS { ... }` and `NOT EXISTS { ... }` are built-in calls.
        is ExistsExpressionAst -> Precedence.PRIMARY
        // Written in their own brackets, so they are bracketed expressions.
        is AndExpressionAst, is OrExpressionAst, is ArithmeticExpressionAst -> Precedence.PRIMARY
        // Terms, calls, IF and aggregates are primary expressions; their arguments are complete expressions.
        is TermExpressionAst, is FunctionCallAst, is ConditionalExpressionAst, is AggregateExpressionAst -> Precedence.PRIMARY
        is BooleanFilterAst -> precedence(expr.expression)
    }

    /** [expr] as an operand of an operator that needs at least [required]: bracketed when it binds less tightly. */
    private fun renderOperand(expr: ExpressionAst, required: Precedence): String =
        if (precedence(expr) < required) "(${renderExpression(expr)})" else renderExpression(expr)

    private fun renderAggregate(expr: AggregateExpressionAst): String = buildString {
        append(expr.function.functionName)
        append("(")
        if (expr.distinct) append("DISTINCT ")
        val argument = expr.expression
        if (argument == null) {
            require(expr.function == AggregateFunction.COUNT) { "Only COUNT accepts '*'" }
            append("*")
        } else {
            append(renderExpression(argument))
        }
        expr.separator?.let {
            require(expr.function == AggregateFunction.GROUP_CONCAT) { "SEPARATOR is only valid for GROUP_CONCAT" }
            append(" ; SEPARATOR=")
            append(SparqlSyntax.quoted(it))
        }
        append(")")
    }

    // ============================================================================
    // ORDER BY & TERMS
    // ============================================================================

    fun renderOrderClause(clause: OrderClauseAst): String {
        val expr = renderExpression(clause.expression)
        // SPARQL 1.1 grammar (OrderCondition):
        //   ( ('ASC' | 'DESC') BrackettedExpression ) | ( Constraint | Var )
        // Ascending is the default, so a bare variable, call or bracketed expression is emitted for
        // ASC (`ORDER BY ?x`); anything else, and DESC, must be bracketed.
        return when (clause.direction) {
            OrderDirection.ASC -> if (isOrderConstraintOrVar(clause.expression)) expr else "ASC($expr)"
            OrderDirection.DESC -> "DESC($expr)"
        }
    }

    /**
     * Whether [renderExpression] writes [expression] as a `Var` or a `Constraint` (a call, or an
     * expression enclosed in one pair of brackets). Decided by the node type: a comparison whose left
     * operand is bracketed, `(?a = ?b) = ?c`, starts with a bracket without being a bracketed
     * expression.
     */
    private fun isOrderConstraintOrVar(expression: ExpressionAst): Boolean = when (expression) {
        is TermExpressionAst -> expression.term is Var
        is FunctionCallAst, is AggregateExpressionAst, is ExistsExpressionAst -> true
        // Rendered as `(left op right)`.
        is AndExpressionAst, is OrExpressionAst, is ArithmeticExpressionAst -> true
        is ComparisonExpressionAst, is NotExpressionAst, is ConditionalExpressionAst, is InExpressionAst, is UnaryMinusExpressionAst -> false
        is BooleanFilterAst -> isOrderConstraintOrVar(expression.expression)
    }

    fun containsVariable(term: RdfTerm): Boolean = when (term) {
        is Var -> true
        is TripleTerm -> containsVariable(term.triple.obj)
        else -> false
    }

    fun containsBlankNode(term: RdfTerm): Boolean = when (term) {
        is BlankNode -> true
        is TripleTerm -> term.triple.subject is BlankNode || containsBlankNode(term.triple.obj)
        else -> false
    }

    fun containsBlankNodeOrVariable(term: RdfTerm): Boolean = containsBlankNode(term) || containsVariable(term)

    fun renderTerm(term: RdfTerm): String = when (term) {
        is Var -> SparqlSyntax.variable(term)
        is Iri -> SparqlSyntax.iriRef(term.value)
        is BlankNode -> SparqlSyntax.blankNode(term)
        is Literal -> SparqlSyntax.literal(term)
        is TripleTerm -> {
            val t = term.triple
            "<<( ${renderTerm(t.subject)} ${renderTerm(t.predicate)} ${renderTerm(t.obj)} )>>"
        }
    }
}

/**
 * Enforces SPARQL 1.1 §4.1.4 / Update §3.1.1: a blank node label may not be used in two different
 * basic graph patterns of one query, nor in two operations of one update request. As in ARQ,
 * FILTER, BIND and VALUES do not end a basic graph pattern; any other non-triple element does.
 */
internal class SparqlBlankNodeScopes {
    private val owner = HashMap<String, Int>()
    private var nextScope = 0

    private fun newScope(): Int = nextScope++

    fun checkQuery(query: SparqlQueryAst) {
        query.whereClause()?.let { walk(it) }
        if (query is SelectQueryAst) walkClauses(query)
    }

    /** The patterns of `EXISTS` in the projection, GROUP BY, HAVING and ORDER BY: each is a group of its own. */
    private fun walkClauses(query: SelectQueryAst) {
        val expressions = query.selectItems.filterIsInstance<AliasedSelectItemAst>().map { it.expression } +
            query.groupByExpressions.map { it.expression } + query.having + query.orderBy.map { it.expression }
        expressions.forEach(::walkExists)
    }

    private fun walkExists(expression: ExpressionAst) {
        when (expression) {
            is ExistsExpressionAst -> walk(expression.pattern)
            is TermExpressionAst -> Unit
            is ComparisonExpressionAst -> { walkExists(expression.left); walkExists(expression.right) }
            is AndExpressionAst -> { walkExists(expression.left); walkExists(expression.right) }
            is OrExpressionAst -> { walkExists(expression.left); walkExists(expression.right) }
            is NotExpressionAst -> walkExists(expression.expression)
            is UnaryMinusExpressionAst -> walkExists(expression.expression)
            is InExpressionAst -> { walkExists(expression.expression); expression.values.forEach(::walkExists) }
            is FunctionCallAst -> expression.arguments.forEach(::walkExists)
            is ConditionalExpressionAst -> {
                walkExists(expression.condition); walkExists(expression.thenValue); walkExists(expression.elseValue)
            }
            is AggregateExpressionAst -> expression.expression?.let(::walkExists)
            is ArithmeticExpressionAst -> { walkExists(expression.left); walkExists(expression.right) }
            is BooleanFilterAst -> walkExists(expression.expression)
        }
    }

    fun checkUpdate(update: UpdateRequestAst) {
        update.operations.forEach { op ->
            val scope = newScope()
            when (op) {
                is InsertDataOperationAst -> (op.data + op.graphData.flatMap { it.triples }).forEach { record(it, scope) }
                is ModifyOperationAst -> {
                    (op.insert + op.insertGraphs.flatMap { it.triples }).forEach { record(it, scope) }
                    op.where?.let { walk(it) }
                }
                else -> Unit
            }
        }
    }

    private fun SparqlQueryAst.whereClause(): GraphPatternAst? = when (this) {
        is SelectQueryAst -> where
        is AskQueryAst -> where
        is ConstructQueryAst -> where
        is DescribeQueryAst -> where
    }

    private fun walk(pattern: GraphPatternAst) {
        if (pattern is GroupPatternAst) walkGroup(pattern.patterns) else walkGroup(listOf(pattern))
    }

    @Suppress("DEPRECATION")
    private fun walkGroup(elements: List<GraphPatternAst>) {
        var scope = newScope()
        for (element in elements) {
            when (element) {
                is TriplePatternAst -> record(element, scope)
                is PropertyPathPatternAst -> { term(element.subject, scope); term(element.obj, scope) }
                is TripleTermObjectPatternAst -> { term(element.subject, scope); tripleTerm(element.tripleTerm, scope) }
                is ReifierPatternAst -> { term(element.reifier, scope); tripleTerm(element.tripleTerm, scope) }
                is QuotedTriplePatternAst -> { term(element.subject, scope); term(element.obj, scope) }
                is RdfStarTriplePatternAst -> {
                    term(element.quotedTriple.subject, scope); term(element.quotedTriple.obj, scope); term(element.obj, scope)
                }
                is TripleTermPatternAst -> tripleTerm(element, scope)
                // They do not end the basic graph pattern; a pattern inside EXISTS is a group of its own.
                is FilterPatternAst -> walkExists(element.expression)
                is BindPatternAst -> walkExists(element.expression)
                is ValuesPatternAst -> Unit
                else -> {
                    nested(element)
                    scope = newScope()
                }
            }
        }
    }

    private fun nested(element: GraphPatternAst) {
        when (element) {
            is GroupPatternAst -> walkGroup(element.patterns)
            is OptionalPatternAst -> walk(element.pattern)
            is UnionPatternAst -> { walk(element.left); walk(element.right) }
            is MinusPatternAst -> { walk(element.left); walk(element.right) }
            is GraphPatternAstImpl -> walk(element.pattern)
            is ServicePatternAst -> walk(element.pattern)
            is SubSelectPatternAst -> {
                element.query.where?.let { walk(it) }
                walkClauses(element.query)
            }
            else -> Unit
        }
    }

    private fun record(triple: TriplePatternAst, scope: Int) {
        term(triple.subject, scope)
        term(triple.obj, scope)
    }

    private fun tripleTerm(t: TripleTermPatternAst, scope: Int) {
        term(t.subject, scope)
        term(t.obj, scope)
    }

    private fun term(term: RdfTerm, scope: Int) {
        when (term) {
            is BlankNode -> {
                val label = SparqlSyntax.blankNode(term)
                val first = owner.getOrPut(label) { scope }
                require(first == scope) {
                    "Blank node label '$label' is used in more than one basic graph pattern (or update operation); " +
                        "SPARQL scopes blank node labels to a single basic graph pattern. Use a variable to join across patterns"
                }
            }
            is TripleTerm -> { term(term.triple.subject, scope); term(term.triple.obj, scope) }
            else -> Unit
        }
    }
}
