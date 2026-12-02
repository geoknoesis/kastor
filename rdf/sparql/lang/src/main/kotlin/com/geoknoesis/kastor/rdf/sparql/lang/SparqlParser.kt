// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.LangString
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.PrefixDeclaration
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.Var
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.XSD
import java.net.URI
import java.util.Locale

/**
 * Pure-Kotlin, zero-dependency W3C SPARQL 1.1/1.2 recursive-descent parser targeting Kastor's [SparqlQueryAst].
 *
 * Parses `SELECT`, `ASK`, `CONSTRUCT`, and `DESCRIBE` queries (including property paths, subqueries,
 * `OPTIONAL`, `UNION`, `MINUS`, `GRAPH`, `SERVICE`, `VALUES`, `BIND`, `FILTER [NOT] EXISTS`,
 * `GROUP BY`, `HAVING`, `ORDER BY`, `LIMIT`, `OFFSET`, blank-node property lists, and RDF collections)
 * with exact 1-based line and column [SparqlParseException] diagnostics.
 */
public object SparqlParser {
    @JvmStatic
    public fun parse(sparql: String): SparqlQueryAst {
        val tokens = SparqlLexer(sparql).tokenize()
        return ParserState(tokens).parseQuery()
    }

    @JvmStatic
    public fun parseSelect(sparql: String): SelectQueryAst =
        parse(sparql) as? SelectQueryAst
            ?: throw SparqlParseException(1, 1, "Expected a SELECT query")

    @JvmStatic
    public fun parseAsk(sparql: String): AskQueryAst =
        parse(sparql) as? AskQueryAst
            ?: throw SparqlParseException(1, 1, "Expected an ASK query")

    private class ParserState(private val tokens: List<SparqlToken>) {
        private var index: Int = 0
        private var version: String? = null
        private var baseUri: URI? = null
        private val prefixes = linkedMapOf<String, String>()
        private val prefixDecls = mutableListOf<PrefixDeclaration>()
        private var bnodeCounter: Int = 0

        private fun cur(): SparqlToken = tokens[index]
        private fun peek(offset: Int = 1): SparqlToken =
            tokens[(index + offset).coerceAtMost(tokens.lastIndex)]

        private fun advance(): SparqlToken = tokens[index++]

        private fun at(kind: SparqlTokenKind): Boolean = cur().kind == kind
        private fun atKeyword(kw: String): Boolean =
            cur().kind == SparqlTokenKind.IDENT && cur().text.equals(kw, ignoreCase = true)

        private fun match(kind: SparqlTokenKind): Boolean {
            if (at(kind)) {
                advance()
                return true
            }
            return false
        }

        private fun matchKeyword(kw: String): Boolean {
            if (atKeyword(kw)) {
                advance()
                return true
            }
            return false
        }

        private fun expect(kind: SparqlTokenKind, desc: String = kind.name): SparqlToken {
            val t = cur()
            if (t.kind != kind) {
                throw SparqlParseException(t.line, t.column, "Expected $desc, found '${t.text.ifEmpty { "EOF" }}'")
            }
            return advance()
        }

        private fun expectKeyword(kw: String): SparqlToken {
            val t = cur()
            if (!atKeyword(kw)) {
                throw SparqlParseException(t.line, t.column, "Expected keyword '$kw', found '${t.text.ifEmpty { "EOF" }}'")
            }
            return advance()
        }

        private fun fail(msg: String): Nothing {
            val t = cur()
            throw SparqlParseException(t.line, t.column, msg)
        }

        private fun nextBlankNode(): BlankNode = BlankNode("_b${bnodeCounter++}")

        private fun resolveIri(raw: String, tok: SparqlToken): Iri {
            val b = baseUri
            if (b == null || raw.contains("://") || raw.startsWith("urn:")) return Iri(raw)
            return try {
                Iri(b.resolve(raw).toString())
            } catch (_: Exception) {
                throw SparqlParseException(tok.line, tok.column, "Cannot resolve relative IRI <$raw> against BASE <$b>")
            }
        }

        private fun resolvePrefixedName(tok: SparqlToken): Iri {
            val colon = tok.text.indexOf(':')
            val pfx = tok.text.substring(0, colon)
            val local = tok.text.substring(colon + 1)
            val ns = prefixes[pfx]
                ?: throw SparqlParseException(tok.line, tok.column, "Undeclared prefix '$pfx:' in '${tok.text}'")
            return Iri(ns + local)
        }

        fun parseQuery(): SparqlQueryAst {
            parsePrologue()
            val query = when {
                atKeyword("SELECT") -> parseSelectQuery(isSubSelect = false)
                atKeyword("ASK") -> parseAskQuery()
                atKeyword("CONSTRUCT") -> parseConstructQuery()
                atKeyword("DESCRIBE") -> parseDescribeQuery()
                else -> fail("Expected SELECT, ASK, CONSTRUCT, or DESCRIBE, found '${cur().text.ifEmpty { "EOF" }}'")
            }
            if (!at(SparqlTokenKind.EOF)) {
                fail("Unexpected trailing token '${cur().text}'")
            }
            return query
        }

        private fun parsePrologue() {
            while (true) {
                when {
                    matchKeyword("VERSION") -> {
                        val vTok = expect(SparqlTokenKind.STRING, "version string")
                        version = vTok.text
                    }
                    matchKeyword("BASE") -> {
                        val iriTok = expect(SparqlTokenKind.IRI_REF, "BASE IRI")
                        baseUri = try {
                            URI.create(iriTok.text)
                        } catch (_: Exception) {
                            throw SparqlParseException(iriTok.line, iriTok.column, "Invalid BASE IRI <${iriTok.text}>")
                        }
                    }
                    matchKeyword("PREFIX") -> {
                        val pfxTok = expect(SparqlTokenKind.PREFIXED_NAME, "prefix label ending with ':'")
                        if (!pfxTok.text.endsWith(':')) {
                            throw SparqlParseException(pfxTok.line, pfxTok.column, "PREFIX label must end with ':', found '${pfxTok.text}'")
                        }
                        val label = pfxTok.text.dropLast(1)
                        val iriTok = expect(SparqlTokenKind.IRI_REF, "namespace IRI")
                        val resolved = resolveIri(iriTok.text, iriTok).value
                        prefixes[label] = resolved
                        prefixDecls += SparqlSyntax.prefixDeclaration(label, resolved)
                    }
                    else -> return
                }
            }
        }

        private fun parseDatasetClauses(): Pair<List<Iri>, List<Iri>> {
            val from = mutableListOf<Iri>()
            val fromNamed = mutableListOf<Iri>()
            while (matchKeyword("FROM")) {
                if (matchKeyword("NAMED")) {
                    fromNamed += parseIri()
                } else {
                    from += parseIri()
                }
            }
            return from to fromNamed
        }

        private fun parseSelectQuery(isSubSelect: Boolean): SelectQueryAst {
            expectKeyword("SELECT")
            var distinct = false
            var reduced = false
            when {
                matchKeyword("DISTINCT") -> distinct = true
                matchKeyword("REDUCED") -> reduced = true
            }
            val items = mutableListOf<SelectItemAst>()
            if (match(SparqlTokenKind.STAR)) {
                items += WildcardSelectItemAst
            } else {
                while (at(SparqlTokenKind.VAR) || at(SparqlTokenKind.LPAREN)) {
                    if (at(SparqlTokenKind.VAR)) {
                        items += VariableSelectItemAst(Var(advance().text))
                    } else {
                        expect(SparqlTokenKind.LPAREN, "'('")
                        val expr = parseExpression()
                        expectKeyword("AS")
                        val alias = expect(SparqlTokenKind.VAR, "alias variable").text
                        expect(SparqlTokenKind.RPAREN, "')'")
                        items += AliasedSelectItemAst(expr, alias)
                    }
                }
                if (items.isEmpty()) fail("Expected projection variable, '(expr AS ?var)', or '*' after SELECT")
            }

            val (from, fromNamed) = if (!isSubSelect) parseDatasetClauses() else emptyList<Iri>() to emptyList()
            matchKeyword("WHERE") // WHERE is optional in SPARQL 1.1 SELECT
            val wherePattern = parseGroupGraphPattern()
            val mods = parseSolutionModifiers()
            val trailingValues = if (atKeyword("VALUES")) parseValuesClause() else null
            val finalWhere = if (trailingValues != null) {
                combinePatterns(wherePattern, trailingValues)
            } else {
                wherePattern
            }

            return SelectQueryAst(
                selectItems = items,
                version = if (isSubSelect) null else version,
                prefixes = if (isSubSelect) emptyList() else prefixDecls.toList(),
                where = finalWhere,
                from = from,
                fromNamed = fromNamed,
                groupBy = mods.groupByVars,
                having = mods.having,
                orderBy = mods.orderBy,
                limit = mods.limit,
                offset = mods.offset,
                distinct = distinct,
                reduced = reduced,
                groupByExpressions = mods.groupByExprs,
            )
        }

        private fun parseAskQuery(): AskQueryAst {
            expectKeyword("ASK")
            val (from, fromNamed) = parseDatasetClauses()
            matchKeyword("WHERE")
            val wherePattern = parseGroupGraphPattern()
            val trailingValues = if (atKeyword("VALUES")) parseValuesClause() else null
            return AskQueryAst(
                version = version,
                prefixes = prefixDecls.toList(),
                where = if (trailingValues != null) combinePatterns(wherePattern, trailingValues) else wherePattern,
                from = from,
                fromNamed = fromNamed,
            )
        }

        private fun parseConstructQuery(): ConstructQueryAst {
            expectKeyword("CONSTRUCT")
            if (matchKeyword("WHERE")) {
                val wherePattern = parseGroupGraphPattern()
                parseSolutionModifiers()
                val template = extractTriplesFrom(wherePattern)
                return ConstructQueryAst(
                    template = template,
                    version = version,
                    prefixes = prefixDecls.toList(),
                    where = wherePattern,
                )
            }
            expect(SparqlTokenKind.LBRACE, "'{' for CONSTRUCT template")
            val template = mutableListOf<TriplePatternAst>()
            while (!at(SparqlTokenKind.RBRACE) && !at(SparqlTokenKind.EOF)) {
                val pats = mutableListOf<GraphPatternAst>()
                parseTriplesSameSubject(pats, allowPaths = false)
                pats.filterIsInstance<TriplePatternAst>().forEach { template += it }
                match(SparqlTokenKind.DOT)
            }
            expect(SparqlTokenKind.RBRACE, "'}'")
            val (from, fromNamed) = parseDatasetClauses()
            expectKeyword("WHERE")
            val wherePattern = parseGroupGraphPattern()
            parseSolutionModifiers()
            return ConstructQueryAst(
                template = template,
                version = version,
                prefixes = prefixDecls.toList(),
                where = wherePattern,
                from = from,
                fromNamed = fromNamed,
            )
        }

        private fun parseDescribeQuery(): DescribeQueryAst {
            expectKeyword("DESCRIBE")
            val terms = mutableListOf<RdfTerm>()
            if (!match(SparqlTokenKind.STAR)) {
                while (at(SparqlTokenKind.VAR) || at(SparqlTokenKind.IRI_REF) || at(SparqlTokenKind.PREFIXED_NAME)) {
                    terms += if (at(SparqlTokenKind.VAR)) Var(advance().text) else parseIri()
                }
            }
            val (from, fromNamed) = parseDatasetClauses()
            val wherePattern = if (matchKeyword("WHERE") || at(SparqlTokenKind.LBRACE)) {
                parseGroupGraphPattern()
            } else {
                null
            }
            parseSolutionModifiers()
            return DescribeQueryAst(
                describeTerms = terms,
                version = version,
                prefixes = prefixDecls.toList(),
                where = wherePattern,
                from = from,
                fromNamed = fromNamed,
            )
        }

        private data class SolutionModifiers(
            val groupByVars: List<Var>,
            val groupByExprs: List<GroupConditionAst>,
            val having: List<FilterExpressionAst>,
            val orderBy: List<OrderClauseAst>,
            val limit: Int?,
            val offset: Int?,
        )

        private fun parseSolutionModifiers(): SolutionModifiers {
            val groupByVars = mutableListOf<Var>()
            val groupByExprs = mutableListOf<GroupConditionAst>()
            if (matchKeyword("GROUP")) {
                expectKeyword("BY")
                var count = 0
                while (at(SparqlTokenKind.VAR) || at(SparqlTokenKind.LPAREN) || isFunctionCallStart()) {
                    count++
                    when {
                        at(SparqlTokenKind.VAR) -> groupByVars += Var(advance().text)
                        at(SparqlTokenKind.LPAREN) -> {
                            expect(SparqlTokenKind.LPAREN, "'('")
                            val expr = parseExpression()
                            val alias = if (matchKeyword("AS")) Var(expect(SparqlTokenKind.VAR, "alias variable").text) else null
                            expect(SparqlTokenKind.RPAREN, "')'")
                            groupByExprs += GroupConditionAst(expr, alias)
                        }
                        else -> groupByExprs += GroupConditionAst(parsePrimaryExpression(), null)
                    }
                }
                if (count == 0) fail("Expected at least one GROUP BY condition")
            }

            val having = mutableListOf<FilterExpressionAst>()
            if (matchKeyword("HAVING")) {
                var count = 0
                while (at(SparqlTokenKind.LPAREN) || isFunctionCallStart()) {
                    count++
                    having += toFilterExpression(parseConstraint())
                }
                if (count == 0) fail("Expected at least one HAVING condition")
            }

            val orderBy = mutableListOf<OrderClauseAst>()
            if (matchKeyword("ORDER")) {
                expectKeyword("BY")
                var count = 0
                while (atKeyword("ASC") || atKeyword("DESC") || at(SparqlTokenKind.VAR) || at(SparqlTokenKind.LPAREN) || isFunctionCallStart()) {
                    count++
                    when {
                        matchKeyword("ASC") -> {
                            expect(SparqlTokenKind.LPAREN, "'('")
                            val expr = parseExpression()
                            expect(SparqlTokenKind.RPAREN, "')'")
                            orderBy += OrderClauseAst(expr, OrderDirection.ASC)
                        }
                        matchKeyword("DESC") -> {
                            expect(SparqlTokenKind.LPAREN, "'('")
                            val expr = parseExpression()
                            expect(SparqlTokenKind.RPAREN, "')'")
                            orderBy += OrderClauseAst(expr, OrderDirection.DESC)
                        }
                        at(SparqlTokenKind.VAR) -> orderBy += OrderClauseAst(TermExpressionAst(Var(advance().text)), OrderDirection.ASC)
                        at(SparqlTokenKind.LPAREN) -> {
                            expect(SparqlTokenKind.LPAREN, "'('")
                            val expr = parseExpression()
                            expect(SparqlTokenKind.RPAREN, "')'")
                            orderBy += OrderClauseAst(expr, OrderDirection.ASC)
                        }
                        else -> orderBy += OrderClauseAst(parsePrimaryExpression(), OrderDirection.ASC)
                    }
                }
                if (count == 0) fail("Expected at least one ORDER BY condition")
            }

            var limit: Int? = null
            var offset: Int? = null
            repeat(2) {
                when {
                    limit == null && matchKeyword("LIMIT") -> {
                        val tok = expect(SparqlTokenKind.INTEGER, "non-negative integer after LIMIT")
                        limit = tok.text.toIntOrNull()
                            ?: throw SparqlParseException(tok.line, tok.column, "Invalid LIMIT value '${tok.text}'")
                    }
                    offset == null && matchKeyword("OFFSET") -> {
                        val tok = expect(SparqlTokenKind.INTEGER, "non-negative integer after OFFSET")
                        offset = tok.text.toIntOrNull()
                            ?: throw SparqlParseException(tok.line, tok.column, "Invalid OFFSET value '${tok.text}'")
                    }
                }
            }
            return SolutionModifiers(groupByVars, groupByExprs, having, orderBy, limit, offset)
        }

        private fun parseGroupGraphPattern(): GraphPatternAst {
            expect(SparqlTokenKind.LBRACE, "'{'")
            if (atKeyword("SELECT")) {
                val sub = parseSelectQuery(isSubSelect = true)
                expect(SparqlTokenKind.RBRACE, "'}'")
                return SubSelectPatternAst(sub)
            }
            val patterns = mutableListOf<GraphPatternAst>()
            while (!at(SparqlTokenKind.RBRACE) && !at(SparqlTokenKind.EOF)) {
                if (match(SparqlTokenKind.DOT)) continue
                when {
                    atKeyword("OPTIONAL") -> {
                        advance()
                        patterns += OptionalPatternAst(parseGroupGraphPattern())
                    }
                    atKeyword("MINUS") -> {
                        advance()
                        val right = parseGroupGraphPattern()
                        patterns += MinusPatternAst(GroupPatternAst(emptyList()), right)
                    }
                    atKeyword("GRAPH") -> {
                        advance()
                        val gTerm = parseVarOrIri()
                        patterns += GraphPatternAstImpl(gTerm, parseGroupGraphPattern())
                    }
                    atKeyword("SERVICE") -> {
                        advance()
                        val silent = matchKeyword("SILENT")
                        val ep = parseVarOrIri()
                        patterns += ServicePatternAst(ep, parseGroupGraphPattern(), silent)
                    }
                    atKeyword("FILTER") -> {
                        advance()
                        patterns += FilterPatternAst(toFilterExpression(parseConstraint()))
                    }
                    atKeyword("BIND") -> {
                        advance()
                        expect(SparqlTokenKind.LPAREN, "'(' after BIND")
                        val expr = parseExpression()
                        expectKeyword("AS")
                        val v = Var(expect(SparqlTokenKind.VAR, "variable after AS").text)
                        expect(SparqlTokenKind.RPAREN, "')'")
                        patterns += BindPatternAst(v, expr)
                    }
                    atKeyword("VALUES") -> {
                        patterns += parseValuesClause()
                    }
                    at(SparqlTokenKind.LBRACE) -> {
                        var group: GraphPatternAst = parseGroupGraphPattern()
                        while (matchKeyword("UNION")) {
                            val rhs = parseGroupGraphPattern()
                            group = UnionPatternAst(group, rhs)
                        }
                        patterns += group
                    }
                    else -> {
                        parseTriplesSameSubject(patterns, allowPaths = true)
                    }
                }
                match(SparqlTokenKind.DOT)
            }
            expect(SparqlTokenKind.RBRACE, "'}'")
            return if (patterns.size == 1) patterns.first() else GroupPatternAst(patterns)
        }

        private fun parseValuesClause(): ValuesPatternAst {
            expectKeyword("VALUES")
            val vars = mutableListOf<Var>()
            val rows = mutableListOf<List<RdfTerm?>>()
            if (at(SparqlTokenKind.VAR)) {
                vars += Var(advance().text)
                expect(SparqlTokenKind.LBRACE, "'{'")
                while (!at(SparqlTokenKind.RBRACE) && !at(SparqlTokenKind.EOF)) {
                    rows += listOf(parseDataBlockValue())
                }
                expect(SparqlTokenKind.RBRACE, "'}'")
            } else {
                expect(SparqlTokenKind.LPAREN, "'('")
                while (at(SparqlTokenKind.VAR)) vars += Var(advance().text)
                expect(SparqlTokenKind.RPAREN, "')'")
                expect(SparqlTokenKind.LBRACE, "'{'")
                while (!at(SparqlTokenKind.RBRACE) && !at(SparqlTokenKind.EOF)) {
                    expect(SparqlTokenKind.LPAREN, "'(' for VALUES row")
                    val row = mutableListOf<RdfTerm?>()
                    while (!at(SparqlTokenKind.RPAREN) && !at(SparqlTokenKind.EOF)) {
                        row += parseDataBlockValue()
                    }
                    expect(SparqlTokenKind.RPAREN, "')'")
                    if (row.size != vars.size) {
                        fail("VALUES row has ${row.size} entries but ${vars.size} variables were declared")
                    }
                    rows += row
                }
                expect(SparqlTokenKind.RBRACE, "'}'")
            }
            return ValuesPatternAst(vars, rows)
        }

        private fun parseDataBlockValue(): RdfTerm? = when {
            matchKeyword("UNDEF") -> null
            at(SparqlTokenKind.IRI_REF) || at(SparqlTokenKind.PREFIXED_NAME) -> parseIri()
            else -> parseLiteral()
        }

        private fun parseTriplesSameSubject(out: MutableList<GraphPatternAst>, allowPaths: Boolean) {
            val subject = parseGraphNode(out, allowPaths)
            // Standalone blank node property list `[ p o ] .` has optional propertyList
            if (at(SparqlTokenKind.DOT) || at(SparqlTokenKind.RBRACE) || at(SparqlTokenKind.SEMICOLON)) {
                return
            }
            parsePropertyListNotEmpty(subject, out, allowPaths)
        }

        private fun parsePropertyListNotEmpty(subject: RdfTerm, out: MutableList<GraphPatternAst>, allowPaths: Boolean) {
            while (true) {
                val (verbTerm, verbPath) = parseVerb(allowPaths)
                parseObjectList(subject, verbTerm, verbPath, out, allowPaths)
                if (!match(SparqlTokenKind.SEMICOLON)) break
                while (match(SparqlTokenKind.SEMICOLON)) { /* extra semicolons legal in SPARQL */ }
                if (at(SparqlTokenKind.DOT) || at(SparqlTokenKind.RBRACE) || at(SparqlTokenKind.RBRACKET)) break
            }
        }

        private fun parseVerb(allowPaths: Boolean): Pair<RdfTerm?, PropertyPathAst?> {
            if (at(SparqlTokenKind.VAR)) {
                return Var(advance().text) to null
            }
            if (!allowPaths) {
                return if (matchKeyword("a")) RDF.type to null else parseIri() to null
            }
            val path = parsePathAlternative()
            return if (path is BasicPathAst) path.term to null else null to path
        }

        private fun parseObjectList(
            subject: RdfTerm,
            verbTerm: RdfTerm?,
            verbPath: PropertyPathAst?,
            out: MutableList<GraphPatternAst>,
            allowPaths: Boolean,
        ) {
            do {
                val obj = parseGraphNode(out, allowPaths)
                if (verbPath != null) {
                    out += PropertyPathPatternAst(subject, verbPath, obj)
                } else {
                    out += TriplePatternAst(subject, requireNotNull(verbTerm), obj)
                }
            } while (match(SparqlTokenKind.COMMA))
        }

        private fun parseGraphNode(out: MutableList<GraphPatternAst>, allowPaths: Boolean): RdfTerm = when {
            at(SparqlTokenKind.LBRACKET) -> {
                advance()
                val bn = nextBlankNode()
                if (!at(SparqlTokenKind.RBRACKET)) {
                    parsePropertyListNotEmpty(bn, out, allowPaths)
                }
                expect(SparqlTokenKind.RBRACKET, "']'")
                bn
            }
            at(SparqlTokenKind.LPAREN) -> {
                advance()
                if (match(SparqlTokenKind.RPAREN)) {
                    RDF.nil
                } else {
                    val head = nextBlankNode()
                    var current = head
                    val items = mutableListOf<RdfTerm>()
                    while (!at(SparqlTokenKind.RPAREN) && !at(SparqlTokenKind.EOF)) {
                        items += parseGraphNode(out, allowPaths)
                    }
                    expect(SparqlTokenKind.RPAREN, "')'")
                    for ((i, item) in items.withIndex()) {
                        out += TriplePatternAst(current, RDF.first, item)
                        val next: RdfTerm = if (i == items.lastIndex) RDF.nil else nextBlankNode()
                        out += TriplePatternAst(current, RDF.rest, next)
                        if (next is BlankNode) current = next
                    }
                    head
                }
            }
            else -> parseVarOrTerm()
        }

        // ---- Property Paths (| -> / -> ^ -> ?/*/+ -> primary) ----

        private fun parsePathAlternative(): PropertyPathAst {
            var left = parsePathSequence()
            while (match(SparqlTokenKind.PIPE)) {
                left = AlternativePathAst(left, parsePathSequence())
            }
            return left
        }

        private fun parsePathSequence(): PropertyPathAst {
            var left = parsePathEltOrInverse()
            while (match(SparqlTokenKind.SLASH)) {
                left = SequencePathAst(left, parsePathEltOrInverse())
            }
            return left
        }

        private fun parsePathEltOrInverse(): PropertyPathAst =
            if (match(SparqlTokenKind.CARET)) InversePathAst(parsePathElt()) else parsePathElt()

        private fun parsePathElt(): PropertyPathAst {
            var primary = parsePathPrimary()
            primary = when {
                match(SparqlTokenKind.QMARK) -> ZeroOrOnePathAst(primary)
                match(SparqlTokenKind.STAR) -> ZeroOrMorePathAst(primary)
                match(SparqlTokenKind.PLUS) -> OneOrMorePathAst(primary)
                else -> primary
            }
            return primary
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
            if (!match(SparqlTokenKind.LPAREN)) {
                val one = parsePathOneInPropertySet()
                return NegationPathAst(one)
            }
            var acc = parsePathOneInPropertySet()
            while (match(SparqlTokenKind.PIPE)) {
                acc = AlternativePathAst(acc, parsePathOneInPropertySet())
            }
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

        private fun parseConstraint(): ExpressionAst = when {
            at(SparqlTokenKind.LPAREN) -> {
                expect(SparqlTokenKind.LPAREN, "'('")
                val e = parseExpression()
                expect(SparqlTokenKind.RPAREN, "')'")
                e
            }
            atKeyword("EXISTS") || atKeyword("NOT") -> parsePrimaryExpression()
            else -> parsePrimaryExpression()
        }

        private fun parseExpression(): ExpressionAst = parseConditionalOr()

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

        private fun parsePrimaryExpression(): ExpressionAst {
            val t = cur()
            return when {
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
                atKeyword("IF") && peek(1).kind == SparqlTokenKind.LPAREN -> {
                    advance()
                    expect(SparqlTokenKind.LPAREN, "'('")
                    val cond = toFilterExpression(parseExpression())
                    expect(SparqlTokenKind.COMMA, "','")
                    val thenVal = parseExpression()
                    expect(SparqlTokenKind.COMMA, "','")
                    val elseVal = parseExpression()
                    expect(SparqlTokenKind.RPAREN, "')'")
                    ConditionalExpressionAst(cond, thenVal, elseVal)
                }
                t.kind == SparqlTokenKind.IDENT && peek(1).kind == SparqlTokenKind.LPAREN -> {
                    val fnName = advance().text.uppercase(Locale.ROOT)
                    val aggFn = AGGREGATE_KEYWORDS[fnName]
                    if (aggFn != null) {
                        parseAggregateArgs(aggFn)
                    } else {
                        FunctionCallAst(fnName, parseExpressionList())
                    }
                }
                (t.kind == SparqlTokenKind.IRI_REF || t.kind == SparqlTokenKind.PREFIXED_NAME) && peek(1).kind == SparqlTokenKind.LPAREN -> {
                    val fnIri = parseIri()
                    FunctionCallAst("<${fnIri.value}>", parseExpressionList())
                }
                at(SparqlTokenKind.VAR) -> TermExpressionAst(Var(advance().text))
                at(SparqlTokenKind.IRI_REF) || at(SparqlTokenKind.PREFIXED_NAME) -> TermExpressionAst(parseIri())
                else -> TermExpressionAst(parseLiteral())
            }
        }

        private fun parseAggregateArgs(fn: AggregateFunction): AggregateExpressionAst {
            expect(SparqlTokenKind.LPAREN, "'('")
            val distinct = matchKeyword("DISTINCT")
            val expr: ExpressionAst? = if (fn == AggregateFunction.COUNT && match(SparqlTokenKind.STAR)) {
                null
            } else {
                parseExpression()
            }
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
                do {
                    args += parseExpression()
                } while (match(SparqlTokenKind.COMMA))
            }
            expect(SparqlTokenKind.RPAREN, "')'")
            return args
        }

        private fun isFunctionCallStart(): Boolean {
            if (peek(1).kind != SparqlTokenKind.LPAREN) return false
            if (at(SparqlTokenKind.IRI_REF) || at(SparqlTokenKind.PREFIXED_NAME)) return true
            return at(SparqlTokenKind.IDENT) && cur().text.uppercase(Locale.ROOT) !in CLAUSE_KEYWORDS
        }

        private fun toFilterExpression(expr: ExpressionAst): FilterExpressionAst =
            expr as? FilterExpressionAst ?: FunctionCallAst("BOOLEAN", listOf(expr))

        // ---- Terms & Literals ----

        private fun parseVarOrIri(): RdfTerm =
            if (at(SparqlTokenKind.VAR)) Var(advance().text) else parseIri()

        private fun parseVarOrTerm(): RdfTerm = when {
            at(SparqlTokenKind.VAR) -> Var(advance().text)
            at(SparqlTokenKind.IRI_REF) || at(SparqlTokenKind.PREFIXED_NAME) -> parseIri()
            at(SparqlTokenKind.BNODE_LABEL) -> BlankNode(advance().text)
            else -> parseLiteral()
        }

        private fun parseIri(): Iri {
            val t = cur()
            return when (t.kind) {
                SparqlTokenKind.IRI_REF -> {
                    advance()
                    resolveIri(t.text, t)
                }
                SparqlTokenKind.PREFIXED_NAME -> {
                    advance()
                    resolvePrefixedName(t)
                }
                else -> fail("Expected IRI or prefixed name, found '${t.text.ifEmpty { "EOF" }}'")
            }
        }

        private fun parseLiteral(): Literal {
            val t = cur()
            return when (t.kind) {
                SparqlTokenKind.STRING -> {
                    advance()
                    when {
                        at(SparqlTokenKind.LANG_TAG) -> {
                            val tag = advance().text
                            LangString(t.text, tag)
                        }
                        match(SparqlTokenKind.CARET_CARET) -> {
                            val dt = parseIri()
                            Literal(t.text, dt)
                        }
                        else -> Literal(t.text, XSD.string)
                    }
                }
                SparqlTokenKind.INTEGER -> {
                    advance()
                    Literal(t.text, XSD.integer)
                }
                SparqlTokenKind.DECIMAL -> {
                    advance()
                    Literal(t.text, XSD.decimal)
                }
                SparqlTokenKind.DOUBLE -> {
                    advance()
                    Literal(t.text, XSD.double)
                }
                SparqlTokenKind.PLUS, SparqlTokenKind.MINUS -> {
                    val sign = advance().text
                    val num = cur()
                    when (num.kind) {
                        SparqlTokenKind.INTEGER -> { advance(); Literal(sign + num.text, XSD.integer) }
                        SparqlTokenKind.DECIMAL -> { advance(); Literal(sign + num.text, XSD.decimal) }
                        SparqlTokenKind.DOUBLE -> { advance(); Literal(sign + num.text, XSD.double) }
                        else -> fail("Expected numeric literal after '$sign', found '${num.text}'")
                    }
                }
                SparqlTokenKind.IDENT -> when {
                    t.text.equals("true", ignoreCase = true) -> { advance(); Literal("true", XSD.boolean) }
                    t.text.equals("false", ignoreCase = true) -> { advance(); Literal("false", XSD.boolean) }
                    else -> fail("Expected term or literal, found '${t.text}'")
                }
                else -> fail("Expected term or literal, found '${t.text.ifEmpty { "EOF" }}'")
            }
        }

        private fun combinePatterns(a: GraphPatternAst, b: GraphPatternAst): GraphPatternAst = when (a) {
            is GroupPatternAst -> GroupPatternAst(a.patterns + b)
            else -> GroupPatternAst(listOf(a, b))
        }

        private fun extractTriplesFrom(p: GraphPatternAst): List<TriplePatternAst> = when (p) {
            is TriplePatternAst -> listOf(p)
            is GroupPatternAst -> p.patterns.flatMap(::extractTriplesFrom)
            else -> emptyList()
        }
    }

    private val CLAUSE_KEYWORDS: Set<String> = setOf(
        "SELECT", "ASK", "CONSTRUCT", "DESCRIBE", "WHERE", "FROM", "GROUP", "HAVING",
        "ORDER", "ASC", "DESC", "LIMIT", "OFFSET", "VALUES", "OPTIONAL", "UNION",
        "MINUS", "FILTER", "BIND", "GRAPH", "SERVICE", "AS", "BY",
    )

    private val AGGREGATE_KEYWORDS: Map<String, AggregateFunction> = mapOf(
        "COUNT" to AggregateFunction.COUNT,
        "SUM" to AggregateFunction.SUM,
        "AVG" to AggregateFunction.AVG,
        "MIN" to AggregateFunction.MIN,
        "MAX" to AggregateFunction.MAX,
        "GROUP_CONCAT" to AggregateFunction.GROUP_CONCAT,
        "SAMPLE" to AggregateFunction.SAMPLE,
    )
}
