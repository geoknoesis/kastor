// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Direction
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.LangString
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.PrefixDeclaration
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.TripleTerm
import com.geoknoesis.kastor.rdf.Var
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.XSD
import java.net.URI
import java.util.Locale

/**
 * Shared cursor, depth guard, and expression/path/term parser backing [SparqlParser].
 */
internal abstract class SparqlParserBase(
    protected val source: String,
    private val tokens: List<SparqlToken>,
) {
    private var index: Int = 0
    private var depth: Int = 0
    protected var version: String? = null
    protected var baseUri: URI? = null
    protected val prefixes: LinkedHashMap<String, String> = linkedMapOf()
    protected val prefixDecls: MutableList<PrefixDeclaration> = mutableListOf()
    private var bnodeCounter: Int = 0

    protected fun cur(): SparqlToken = tokens[index]
    protected fun peek(offset: Int = 1): SparqlToken =
        tokens[(index + offset).coerceAtMost(tokens.lastIndex)]
    protected fun advance(): SparqlToken = tokens[index++]
    protected fun at(kind: SparqlTokenKind): Boolean = cur().kind == kind
    protected fun atKeyword(kw: String): Boolean =
        cur().kind == SparqlTokenKind.IDENT && cur().text.equals(kw, ignoreCase = true)

    protected fun match(kind: SparqlTokenKind): Boolean {
        if (at(kind)) { advance(); return true }
        return false
    }

    protected fun matchKeyword(kw: String): Boolean {
        if (atKeyword(kw)) { advance(); return true }
        return false
    }

    protected fun expect(kind: SparqlTokenKind, desc: String = kind.name): SparqlToken {
        val t = cur()
        if (t.kind != kind) {
            throw SparqlParseException(t.line, t.column, "Expected $desc, found '${t.text.ifEmpty { "EOF" }}'", source)
        }
        return advance()
    }

    protected fun expectKeyword(kw: String): SparqlToken {
        val t = cur()
        if (!atKeyword(kw)) {
            throw SparqlParseException(t.line, t.column, "Expected keyword '$kw', found '${t.text.ifEmpty { "EOF" }}'", source)
        }
        return advance()
    }

    protected fun fail(msg: String): Nothing {
        val t = cur()
        throw SparqlParseException(t.line, t.column, msg, source)
    }

    protected inline fun <T> withDepthGuard(block: () -> T): T {
        if (++depth > MAX_PARSE_DEPTH) {
            fail("Maximum SPARQL nesting depth ($MAX_PARSE_DEPTH) exceeded")
        }
        return try {
            block()
        } finally {
            depth--
        }
    }

    protected fun nextBlankNode(): BlankNode = BlankNode("_b${bnodeCounter++}")

    protected fun resolveIri(raw: String, tok: SparqlToken): Iri {
        val b = baseUri
        if (b == null || raw.contains("://") || raw.startsWith("urn:")) {
            return try {
                Iri(raw)
            } catch (e: IllegalArgumentException) {
                throw SparqlParseException(tok.line, tok.column, e.message ?: "Invalid IRI <$raw>", source)
            }
        }
        return try {
            Iri(b.resolve(raw).toString())
        } catch (_: Exception) {
            throw SparqlParseException(tok.line, tok.column, "Cannot resolve relative IRI <$raw> against BASE <$b>", source)
        }
    }

    protected fun resolvePrefixedName(tok: SparqlToken): Iri {
        val colon = tok.text.indexOf(':')
        val pfx = tok.text.substring(0, colon)
        val local = tok.text.substring(colon + 1)
        val ns = prefixes[pfx]
            ?: throw SparqlParseException(tok.line, tok.column, "Undeclared prefix '$pfx:' in '${tok.text}'", source)
        return try {
            Iri(ns + local)
        } catch (e: IllegalArgumentException) {
            throw SparqlParseException(tok.line, tok.column, e.message ?: "Invalid prefixed IRI '${tok.text}'", source)
        }
    }

    protected abstract fun parseGroupGraphPattern(): GraphPatternAst

    // ---- Property Paths (| -> / -> ^ -> ?/*/+ -> primary) ----

    protected fun parsePathAlternative(): PropertyPathAst = withDepthGuard {
        var left = parsePathSequence()
        while (match(SparqlTokenKind.PIPE)) left = AlternativePathAst(left, parsePathSequence())
        left
    }

    private fun parsePathSequence(): PropertyPathAst {
        var left = parsePathEltOrInverse()
        while (match(SparqlTokenKind.SLASH)) left = SequencePathAst(left, parsePathEltOrInverse())
        return left
    }

    private fun parsePathEltOrInverse(): PropertyPathAst =
        if (match(SparqlTokenKind.CARET)) InversePathAst(parsePathElt()) else parsePathElt()

    private fun parsePathElt(): PropertyPathAst {
        val primary = parsePathPrimary()
        return when {
            match(SparqlTokenKind.QMARK) -> ZeroOrOnePathAst(primary)
            match(SparqlTokenKind.STAR) -> ZeroOrMorePathAst(primary)
            match(SparqlTokenKind.PLUS) -> OneOrMorePathAst(primary)
            else -> primary
        }
    }

    private fun parsePathPrimary(): PropertyPathAst = when {
        matchKeyword("a") -> BasicPathAst(RDF.type)
        at(SparqlTokenKind.IRI_REF) || at(SparqlTokenKind.PREFIXED_NAME) -> BasicPathAst(parseIri())
        match(SparqlTokenKind.BANG) -> parsePathNegatedPropertySet()
        match(SparqlTokenKind.LPAREN) -> {
            val inner = parsePathAlternative()
            expect(SparqlTokenKind.RPAREN, "')'")
            inner
        }
        else -> fail("Expected predicate IRI or property path, found '${cur().text}'")
    }

    private fun parsePathNegatedPropertySet(): PropertyPathAst {
        if (!match(SparqlTokenKind.LPAREN)) return NegationPathAst(parsePathOneInPropertySet())
        var acc = parsePathOneInPropertySet()
        while (match(SparqlTokenKind.PIPE)) acc = AlternativePathAst(acc, parsePathOneInPropertySet())
        expect(SparqlTokenKind.RPAREN, "')'")
        return NegationPathAst(acc)
    }

    private fun parsePathOneInPropertySet(): PropertyPathAst {
        val inverse = match(SparqlTokenKind.CARET)
        val iri = if (matchKeyword("a")) RDF.type else parseIri()
        val basic = BasicPathAst(iri)
        return if (inverse) InversePathAst(basic) else basic
    }

    // ---- Expressions (Pratt / precedence climbing) ----

    protected fun parseConstraint(): ExpressionAst = when {
        at(SparqlTokenKind.LPAREN) -> {
            expect(SparqlTokenKind.LPAREN, "'('")
            val e = parseExpression()
            expect(SparqlTokenKind.RPAREN, "')'")
            e
        }
        else -> parsePrimaryExpression()
    }

    protected fun parseExpression(): ExpressionAst = withDepthGuard { parseConditionalOr() }

    private fun parseConditionalOr(): ExpressionAst {
        var left = parseConditionalAnd()
        while (match(SparqlTokenKind.OR_OR)) {
            left = OrExpressionAst(toFilterExpression(left), toFilterExpression(parseConditionalAnd()))
        }
        return left
    }

    private fun parseConditionalAnd(): ExpressionAst {
        var left = parseRelational()
        while (match(SparqlTokenKind.AND_AND)) {
            left = AndExpressionAst(toFilterExpression(left), toFilterExpression(parseRelational()))
        }
        return left
    }

    private fun parseRelational(): ExpressionAst {
        val left = parseAdditive()
        return when {
            match(SparqlTokenKind.EQ) -> ComparisonExpressionAst(left, ComparisonOperator.EQ, parseAdditive())
            match(SparqlTokenKind.NE) -> ComparisonExpressionAst(left, ComparisonOperator.NE, parseAdditive())
            match(SparqlTokenKind.LT) -> ComparisonExpressionAst(left, ComparisonOperator.LT, parseAdditive())
            match(SparqlTokenKind.LTE) -> ComparisonExpressionAst(left, ComparisonOperator.LTE, parseAdditive())
            match(SparqlTokenKind.GT) -> ComparisonExpressionAst(left, ComparisonOperator.GT, parseAdditive())
            match(SparqlTokenKind.GTE) -> ComparisonExpressionAst(left, ComparisonOperator.GTE, parseAdditive())
            matchKeyword("IN") -> InExpressionAst(left, parseExpressionList(), negated = false)
            atKeyword("NOT") && peek(1).kind == SparqlTokenKind.IDENT && peek(1).text.equals("IN", ignoreCase = true) -> {
                advance(); advance()
                InExpressionAst(left, parseExpressionList(), negated = true)
            }
            else -> left
        }
    }

    private fun parseAdditive(): ExpressionAst {
        var left = parseMultiplicative()
        while (true) {
            left = when {
                match(SparqlTokenKind.PLUS) -> ArithmeticExpressionAst(left, ArithmeticOperator.ADD, parseMultiplicative())
                match(SparqlTokenKind.MINUS) -> ArithmeticExpressionAst(left, ArithmeticOperator.SUBTRACT, parseMultiplicative())
                else -> return left
            }
        }
    }

    private fun parseMultiplicative(): ExpressionAst {
        var left = parseUnary()
        while (true) {
            left = when {
                match(SparqlTokenKind.STAR) -> ArithmeticExpressionAst(left, ArithmeticOperator.MULTIPLY, parseUnary())
                match(SparqlTokenKind.SLASH) -> ArithmeticExpressionAst(left, ArithmeticOperator.DIVIDE, parseUnary())
                else -> return left
            }
        }
    }

    private fun parseUnary(): ExpressionAst = when {
        match(SparqlTokenKind.BANG) -> NotExpressionAst(toFilterExpression(parseUnary()))
        match(SparqlTokenKind.PLUS) -> parseUnary()
        match(SparqlTokenKind.MINUS) -> UnaryMinusExpressionAst(parseUnary())
        else -> parsePrimaryExpression()
    }

    protected fun parsePrimaryExpression(): ExpressionAst = withDepthGuard {
        val t = cur()
        when {
            match(SparqlTokenKind.LPAREN) -> {
                val inner = parseExpression()
                expect(SparqlTokenKind.RPAREN, "')'")
                inner
            }
            matchKeyword("EXISTS") -> ExistsExpressionAst(parseGroupGraphPattern(), negated = false)
            atKeyword("NOT") && peek(1).kind == SparqlTokenKind.IDENT && peek(1).text.equals("EXISTS", ignoreCase = true) -> {
                advance(); advance()
                ExistsExpressionAst(parseGroupGraphPattern(), negated = true)
            }
            atKeyword("IF") && peek(1).kind == SparqlTokenKind.LPAREN -> parseConditionalIf()
            t.kind == SparqlTokenKind.IDENT && peek(1).kind == SparqlTokenKind.LPAREN -> parseNamedOrAggregateCall()
            (t.kind == SparqlTokenKind.IRI_REF || t.kind == SparqlTokenKind.PREFIXED_NAME) && peek(1).kind == SparqlTokenKind.LPAREN -> {
                val fnIri = parseIri()
                FunctionCallAst("<${fnIri.value}>", parseExpressionList())
            }
            at(SparqlTokenKind.VAR) -> TermExpressionAst(Var(advance().text))
            at(SparqlTokenKind.IRI_REF) || at(SparqlTokenKind.PREFIXED_NAME) -> TermExpressionAst(parseIri())
            at(SparqlTokenKind.TRIPLE_TERM_START) -> TermExpressionAst(parseGroundTripleTerm())
            else -> TermExpressionAst(parseLiteral())
        }
    }

    private fun parseConditionalIf(): ConditionalExpressionAst {
        advance()
        expect(SparqlTokenKind.LPAREN, "'('")
        val cond = toFilterExpression(parseExpression())
        expect(SparqlTokenKind.COMMA, "','")
        val thenVal = parseExpression()
        expect(SparqlTokenKind.COMMA, "','")
        val elseVal = parseExpression()
        expect(SparqlTokenKind.RPAREN, "')'")
        return ConditionalExpressionAst(cond, thenVal, elseVal)
    }

    private fun parseNamedOrAggregateCall(): ExpressionAst {
        val fnName = advance().text.uppercase(Locale.ROOT)
        val aggFn = AGGREGATE_KEYWORDS[fnName]
        return if (aggFn != null) parseAggregateArgs(aggFn) else FunctionCallAst(fnName, parseExpressionList())
    }

    private fun parseAggregateArgs(fn: AggregateFunction): AggregateExpressionAst {
        expect(SparqlTokenKind.LPAREN, "'('")
        val distinct = matchKeyword("DISTINCT")
        val expr: ExpressionAst? = if (fn == AggregateFunction.COUNT && match(SparqlTokenKind.STAR)) null else parseExpression()
        var separator: String? = null
        if (fn == AggregateFunction.GROUP_CONCAT && match(SparqlTokenKind.SEMICOLON)) {
            expectKeyword("SEPARATOR")
            expect(SparqlTokenKind.EQ, "'='")
            separator = expect(SparqlTokenKind.STRING, "separator string").text
        }
        expect(SparqlTokenKind.RPAREN, "')'")
        return AggregateExpressionAst(fn, expr, distinct, separator)
    }

    private fun parseExpressionList(): List<ExpressionAst> {
        expect(SparqlTokenKind.LPAREN, "'('")
        val args = mutableListOf<ExpressionAst>()
        if (!at(SparqlTokenKind.RPAREN)) {
            do { args += parseExpression() } while (match(SparqlTokenKind.COMMA))
        }
        expect(SparqlTokenKind.RPAREN, "')'")
        return args
    }

    protected fun isFunctionCallStart(): Boolean {
        if (peek(1).kind != SparqlTokenKind.LPAREN) return false
        if (at(SparqlTokenKind.IRI_REF) || at(SparqlTokenKind.PREFIXED_NAME)) return true
        return at(SparqlTokenKind.IDENT) && cur().text.uppercase(Locale.ROOT) !in CLAUSE_KEYWORDS
    }

    protected fun toFilterExpression(expr: ExpressionAst): FilterExpressionAst =
        expr as? FilterExpressionAst ?: BooleanFilterAst(expr)

    // ---- Terms & Literals (SPARQL 1.1 & RDF 1.2) ----

    protected fun parseVarOrIri(): RdfTerm =
        if (at(SparqlTokenKind.VAR)) Var(advance().text) else parseIri()

    protected fun parseTripleTermPattern(): TripleTermPatternAst = withDepthGuard {
        expect(SparqlTokenKind.TRIPLE_TERM_START, "'<<('")
        val s = parseVarOrTerm()
        val p: RdfTerm = when {
            at(SparqlTokenKind.VAR) -> Var(advance().text)
            matchKeyword("a") -> RDF.type
            else -> parseIri()
        }
        val o = parseVarOrTerm()
        expect(SparqlTokenKind.TRIPLE_TERM_END, "')>>'")
        TripleTermPatternAst(s, p, o)
    }

    protected fun parseGroundTripleTerm(): TripleTerm = withDepthGuard {
        val pat = parseTripleTermPattern()
        val subj = pat.subject as? RdfResource
            ?: fail("RDF 1.2 ground triple term subject must be an IRI or blank node")
        val pred = pat.predicate as? Iri
            ?: fail("RDF 1.2 ground triple term predicate must be an IRI")
        if (pat.obj is Var) fail("RDF 1.2 ground triple term object cannot be a variable")
        TripleTerm(RdfTriple(subj, pred, pat.obj))
    }

    protected fun parseVarOrTerm(): RdfTerm = when {
        at(SparqlTokenKind.VAR) -> Var(advance().text)
        at(SparqlTokenKind.IRI_REF) || at(SparqlTokenKind.PREFIXED_NAME) -> parseIri()
        at(SparqlTokenKind.BNODE_LABEL) -> BlankNode(advance().text)
        at(SparqlTokenKind.TRIPLE_TERM_START) -> parseGroundTripleTerm()
        else -> parseLiteral()
    }

    protected fun parseIri(): Iri {
        val t = cur()
        return when (t.kind) {
            SparqlTokenKind.IRI_REF -> { advance(); resolveIri(t.text, t) }
            SparqlTokenKind.PREFIXED_NAME -> { advance(); resolvePrefixedName(t) }
            else -> fail("Expected IRI or prefixed name, found '${t.text.ifEmpty { "EOF" }}'")
        }
    }

    protected fun parseLiteral(): Literal {
        val t = cur()
        return when (t.kind) {
            SparqlTokenKind.STRING -> parseStringLiteral(advance())
            SparqlTokenKind.INTEGER -> { advance(); Literal(t.text, XSD.integer) }
            SparqlTokenKind.DECIMAL -> { advance(); Literal(t.text, XSD.decimal) }
            SparqlTokenKind.DOUBLE -> { advance(); Literal(t.text, XSD.double) }
            SparqlTokenKind.PLUS, SparqlTokenKind.MINUS -> parseSignedNumberLiteral()
            SparqlTokenKind.IDENT -> when {
                t.text.equals("true", ignoreCase = true) -> { advance(); Literal("true", XSD.boolean) }
                t.text.equals("false", ignoreCase = true) -> { advance(); Literal("false", XSD.boolean) }
                else -> fail("Expected term or literal, found '${t.text}'")
            }
            else -> fail("Expected term or literal, found '${t.text.ifEmpty { "EOF" }}'")
        }
    }

    private fun parseStringLiteral(t: SparqlToken): Literal = when {
        at(SparqlTokenKind.LANG_TAG) -> parseLangLiteral(t.text, advance())
        match(SparqlTokenKind.CARET_CARET) -> Literal(t.text, parseIri())
        else -> Literal(t.text, XSD.string)
    }

    private fun parseLangLiteral(lexical: String, tagTok: SparqlToken): LangString {
        val raw = tagTok.text
        val dirSep = raw.indexOf("--")
        return try {
            if (dirSep >= 0) {
                val lang = raw.substring(0, dirSep)
                val dirStr = raw.substring(dirSep + 2)
                val dir = when (dirStr.lowercase(Locale.ROOT)) {
                    "ltr" -> Direction.LTR
                    "rtl" -> Direction.RTL
                    else -> throw SparqlParseException(
                        tagTok.line, tagTok.column, "Invalid RDF 1.2 base direction '--$dirStr' (expected '--ltr' or '--rtl')", source,
                    )
                }
                LangString(lexical, lang, dir)
            } else {
                LangString(lexical, raw)
            }
        } catch (e: IllegalArgumentException) {
            throw SparqlParseException(tagTok.line, tagTok.column, e.message ?: "Invalid language tag '@$raw'", source)
        }
    }

    private fun parseSignedNumberLiteral(): Literal {
        val sign = advance().text
        val num = cur()
        return when (num.kind) {
            SparqlTokenKind.INTEGER -> { advance(); Literal(sign + num.text, XSD.integer) }
            SparqlTokenKind.DECIMAL -> { advance(); Literal(sign + num.text, XSD.decimal) }
            SparqlTokenKind.DOUBLE -> { advance(); Literal(sign + num.text, XSD.double) }
            else -> fail("Expected numeric literal after '$sign', found '${num.text}'")
        }
    }

    protected companion object {
        const val MAX_PARSE_DEPTH: Int = 128

        val CLAUSE_KEYWORDS: Set<String> = setOf(
            "SELECT", "ASK", "CONSTRUCT", "DESCRIBE", "WHERE", "FROM", "GROUP", "HAVING",
            "ORDER", "ASC", "DESC", "LIMIT", "OFFSET", "VALUES", "OPTIONAL", "UNION",
            "MINUS", "FILTER", "BIND", "GRAPH", "SERVICE", "AS", "BY",
        )

        val AGGREGATE_KEYWORDS: Map<String, AggregateFunction> = mapOf(
            "COUNT" to AggregateFunction.COUNT,
            "SUM" to AggregateFunction.SUM,
            "AVG" to AggregateFunction.AVG,
            "MIN" to AggregateFunction.MIN,
            "MAX" to AggregateFunction.MAX,
            "GROUP_CONCAT" to AggregateFunction.GROUP_CONCAT,
            "SAMPLE" to AggregateFunction.SAMPLE,
        )
    }
}
