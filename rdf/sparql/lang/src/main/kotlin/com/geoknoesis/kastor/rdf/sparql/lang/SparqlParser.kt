// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.Var
import com.geoknoesis.kastor.rdf.vocab.RDF
import java.net.URI

/**
 * Pure-Kotlin, zero-dependency W3C SPARQL 1.1/1.2 recursive-descent parser targeting Kastor's [SparqlQueryAst].
 *
 * Parses `SELECT`, `ASK`, `CONSTRUCT`, and `DESCRIBE` queries (including property paths, subqueries,
 * `OPTIONAL`, `UNION`, `MINUS`, `GRAPH`, `SERVICE`, `VALUES`, `BIND`, `FILTER [NOT] EXISTS`,
 * `GROUP BY`, `HAVING`, `ORDER BY`, `LIMIT`, `OFFSET`, blank-node property lists, RDF collections,
 * RDF 1.2 directional language strings `@lang--ltr`/`@lang--rtl`, and RDF 1.2 triple terms `<<( s p o )>>`)
 * with exact 1-based line and column [SparqlParseException] diagnostics and bounded nesting depth.
 */
public object SparqlParser {
    @JvmStatic
    public fun parse(sparql: String): SparqlQueryAst {
        val tokens = SparqlLexer(sparql).tokenize()
        return QueryParserState(sparql, tokens).parseQuery()
    }

    @JvmStatic
    public fun parseSelect(sparql: String): SelectQueryAst =
        parse(sparql) as? SelectQueryAst
            ?: throw SparqlParseException(1, 1, "Expected a SELECT query", sparql)

    @JvmStatic
    public fun parseAsk(sparql: String): AskQueryAst =
        parse(sparql) as? AskQueryAst
            ?: throw SparqlParseException(1, 1, "Expected an ASK query", sparql)

    /**
     * Parses a standalone SPARQL 1.1/1.2 property path expression (e.g. `<urn:a>/<urn:b>`, `^<urn:p>`,
     * `<urn:a>|<urn:b>`, `rdf:type+`) with optional [prefixes] for prefixed names.
     */
    @JvmStatic
    @JvmOverloads
    public fun parsePropertyPath(path: String, prefixes: Map<String, String> = emptyMap()): PropertyPathAst {
        val tokens = SparqlLexer(path).tokenize()
        return QueryParserState(path, tokens, prefixes).parseStandalonePropertyPath()
    }

    private class QueryParserState(
        source: String,
        tokens: List<SparqlToken>,
        initialPrefixes: Map<String, String> = emptyMap(),
    ) : SparqlParserBase(source, tokens) {
        init {
            prefixes.putAll(initialPrefixes)
        }

        fun parseStandalonePropertyPath(): PropertyPathAst {
            val result = parsePathAlternative()
            if (!at(SparqlTokenKind.EOF)) fail("Unexpected trailing token '${cur().text}' in property path")
            return result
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
            if (!at(SparqlTokenKind.EOF)) fail("Unexpected trailing token '${cur().text}'")
            return query
        }

        private fun parsePrologue() {
            while (true) {
                when {
                    matchKeyword("VERSION") -> version = expect(SparqlTokenKind.STRING, "version string").text
                    matchKeyword("BASE") -> {
                        val iriTok = expect(SparqlTokenKind.IRI_REF, "BASE IRI")
                        baseUri = try {
                            URI.create(iriTok.text)
                        } catch (_: Exception) {
                            throw SparqlParseException(iriTok.line, iriTok.column, "Invalid BASE IRI <${iriTok.text}>", source)
                        }
                    }
                    matchKeyword("PREFIX") -> {
                        val pfxTok = expect(SparqlTokenKind.PREFIXED_NAME, "prefix label ending with ':'")
                        if (!pfxTok.text.endsWith(':')) {
                            throw SparqlParseException(pfxTok.line, pfxTok.column, "PREFIX label must end with ':', found '${pfxTok.text}'", source)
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
                if (matchKeyword("NAMED")) fromNamed += parseIri() else from += parseIri()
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
            val items = parseSelectProjection()
            val (from, fromNamed) = if (!isSubSelect) parseDatasetClauses() else emptyList<Iri>() to emptyList()
            matchKeyword("WHERE")
            val wherePattern = parseGroupGraphPattern()
            val mods = parseSolutionModifiers()
            val trailingValues = if (atKeyword("VALUES")) parseValuesClause() else null
            val finalWhere = if (trailingValues != null) combinePatterns(wherePattern, trailingValues) else wherePattern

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

        private fun parseSelectProjection(): List<SelectItemAst> {
            val items = mutableListOf<SelectItemAst>()
            if (match(SparqlTokenKind.STAR)) return listOf(WildcardSelectItemAst)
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
            return items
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
                val (from, fromNamed) = parseDatasetClauses()
                val wherePattern = parseGroupGraphPattern()
                val mods = parseSolutionModifiers()
                val trailingValues = if (atKeyword("VALUES")) parseValuesClause() else null
                val finalWhere = if (trailingValues != null) combinePatterns(wherePattern, trailingValues) else wherePattern
                return ConstructQueryAst(
                    template = extractTriplesFrom(wherePattern),
                    version = version,
                    prefixes = prefixDecls.toList(),
                    where = finalWhere,
                    from = from,
                    fromNamed = fromNamed,
                    orderBy = mods.orderBy,
                    limit = mods.limit,
                    offset = mods.offset,
                    groupBy = mods.groupByVars,
                    having = mods.having,
                    groupByExpressions = mods.groupByExprs,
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
            val mods = parseSolutionModifiers()
            val trailingValues = if (atKeyword("VALUES")) parseValuesClause() else null
            val finalWhere = if (trailingValues != null) combinePatterns(wherePattern, trailingValues) else wherePattern
            return ConstructQueryAst(
                template = template,
                version = version,
                prefixes = prefixDecls.toList(),
                where = finalWhere,
                from = from,
                fromNamed = fromNamed,
                orderBy = mods.orderBy,
                limit = mods.limit,
                offset = mods.offset,
                groupBy = mods.groupByVars,
                having = mods.having,
                groupByExpressions = mods.groupByExprs,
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
            val wherePattern = if (matchKeyword("WHERE") || at(SparqlTokenKind.LBRACE)) parseGroupGraphPattern() else null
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
            val (groupByVars, groupByExprs) = parseGroupByClause()
            val having = parseHavingClause()
            val orderBy = parseOrderByClause()
            val (limit, offset) = parseLimitOffset()
            return SolutionModifiers(groupByVars, groupByExprs, having, orderBy, limit, offset)
        }

        private fun parseGroupByClause(): Pair<List<Var>, List<GroupConditionAst>> {
            val vars = mutableListOf<Var>()
            val exprs = mutableListOf<GroupConditionAst>()
            if (!matchKeyword("GROUP")) return vars to exprs
            expectKeyword("BY")
            while (at(SparqlTokenKind.VAR) || at(SparqlTokenKind.LPAREN) || isFunctionCallStart()) {
                when {
                    at(SparqlTokenKind.VAR) -> vars += Var(advance().text)
                    at(SparqlTokenKind.LPAREN) -> {
                        expect(SparqlTokenKind.LPAREN, "'('")
                        val expr = parseExpression()
                        val alias = if (matchKeyword("AS")) Var(expect(SparqlTokenKind.VAR, "alias variable").text) else null
                        expect(SparqlTokenKind.RPAREN, "')'")
                        exprs += GroupConditionAst(expr, alias)
                    }
                    else -> exprs += GroupConditionAst(parsePrimaryExpression(), null)
                }
            }
            if (vars.isEmpty() && exprs.isEmpty()) fail("Expected at least one GROUP BY condition")
            return vars to exprs
        }

        private fun parseHavingClause(): List<FilterExpressionAst> {
            val having = mutableListOf<FilterExpressionAst>()
            if (!matchKeyword("HAVING")) return having
            while (at(SparqlTokenKind.LPAREN) || isFunctionCallStart()) {
                having += toFilterExpression(parseConstraint())
            }
            if (having.isEmpty()) fail("Expected at least one HAVING condition")
            return having
        }

        private fun parseOrderByClause(): List<OrderClauseAst> {
            val orderBy = mutableListOf<OrderClauseAst>()
            if (!matchKeyword("ORDER")) return orderBy
            expectKeyword("BY")
            while (atKeyword("ASC") || atKeyword("DESC") || at(SparqlTokenKind.VAR) || at(SparqlTokenKind.LPAREN) || isFunctionCallStart()) {
                orderBy += parseSingleOrderCondition()
            }
            if (orderBy.isEmpty()) fail("Expected at least one ORDER BY condition")
            return orderBy
        }

        private fun parseSingleOrderCondition(): OrderClauseAst = when {
            matchKeyword("ASC") -> {
                expect(SparqlTokenKind.LPAREN, "'('")
                val expr = parseExpression()
                expect(SparqlTokenKind.RPAREN, "')'")
                OrderClauseAst(expr, OrderDirection.ASC)
            }
            matchKeyword("DESC") -> {
                expect(SparqlTokenKind.LPAREN, "'('")
                val expr = parseExpression()
                expect(SparqlTokenKind.RPAREN, "')'")
                OrderClauseAst(expr, OrderDirection.DESC)
            }
            at(SparqlTokenKind.VAR) -> OrderClauseAst(TermExpressionAst(Var(advance().text)), OrderDirection.ASC)
            at(SparqlTokenKind.LPAREN) -> {
                expect(SparqlTokenKind.LPAREN, "'('")
                val expr = parseExpression()
                expect(SparqlTokenKind.RPAREN, "')'")
                OrderClauseAst(expr, OrderDirection.ASC)
            }
            else -> OrderClauseAst(parsePrimaryExpression(), OrderDirection.ASC)
        }

        private fun parseLimitOffset(): Pair<Int?, Int?> {
            var limit: Int? = null
            var offset: Int? = null
            repeat(2) {
                when {
                    limit == null && matchKeyword("LIMIT") -> {
                        val tok = expect(SparqlTokenKind.INTEGER, "non-negative integer after LIMIT")
                        limit = tok.text.toIntOrNull()
                            ?: throw SparqlParseException(tok.line, tok.column, "Invalid LIMIT value '${tok.text}'", source)
                    }
                    offset == null && matchKeyword("OFFSET") -> {
                        val tok = expect(SparqlTokenKind.INTEGER, "non-negative integer after OFFSET")
                        offset = tok.text.toIntOrNull()
                            ?: throw SparqlParseException(tok.line, tok.column, "Invalid OFFSET value '${tok.text}'", source)
                    }
                }
            }
            return limit to offset
        }

        override fun parseGroupGraphPattern(): GraphPatternAst = withDepthGuard {
            expect(SparqlTokenKind.LBRACE, "'{'")
            if (atKeyword("SELECT")) {
                val sub = parseSelectQuery(isSubSelect = true)
                expect(SparqlTokenKind.RBRACE, "'}'")
                return SubSelectPatternAst(sub)
            }
            val patterns = mutableListOf<GraphPatternAst>()
            while (!at(SparqlTokenKind.RBRACE) && !at(SparqlTokenKind.EOF)) {
                if (match(SparqlTokenKind.DOT)) continue
                parseGroupElement(patterns)
                match(SparqlTokenKind.DOT)
            }
            expect(SparqlTokenKind.RBRACE, "'}'")
            if (patterns.size == 1) patterns.first() else GroupPatternAst(patterns)
        }

        private fun parseGroupElement(patterns: MutableList<GraphPatternAst>) {
            when {
                matchKeyword("OPTIONAL") -> patterns += OptionalPatternAst(parseGroupGraphPattern())
                matchKeyword("MINUS") -> patterns += MinusPatternAst(GroupPatternAst(emptyList()), parseGroupGraphPattern())
                matchKeyword("GRAPH") -> patterns += GraphPatternAstImpl(parseVarOrIri(), parseGroupGraphPattern())
                matchKeyword("SERVICE") -> {
                    val silent = matchKeyword("SILENT")
                    patterns += ServicePatternAst(parseVarOrIri(), parseGroupGraphPattern(), silent)
                }
                matchKeyword("FILTER") -> patterns += FilterPatternAst(toFilterExpression(parseConstraint()))
                matchKeyword("BIND") -> {
                    expect(SparqlTokenKind.LPAREN, "'(' after BIND")
                    val expr = parseExpression()
                    expectKeyword("AS")
                    val v = Var(expect(SparqlTokenKind.VAR, "variable after AS").text)
                    expect(SparqlTokenKind.RPAREN, "')'")
                    patterns += BindPatternAst(v, expr)
                }
                atKeyword("VALUES") -> patterns += parseValuesClause()
                at(SparqlTokenKind.LBRACE) -> {
                    var group: GraphPatternAst = parseGroupGraphPattern()
                    while (matchKeyword("UNION")) group = UnionPatternAst(group, parseGroupGraphPattern())
                    patterns += group
                }
                else -> parseTriplesSameSubject(patterns, allowPaths = true)
            }
        }

        private fun parseValuesClause(): ValuesPatternAst {
            expectKeyword("VALUES")
            val vars = mutableListOf<Var>()
            val rows = mutableListOf<List<RdfTerm?>>()
            if (at(SparqlTokenKind.VAR)) {
                vars += Var(advance().text)
                expect(SparqlTokenKind.LBRACE, "'{'")
                while (!at(SparqlTokenKind.RBRACE) && !at(SparqlTokenKind.EOF)) rows += listOf(parseDataBlockValue())
                expect(SparqlTokenKind.RBRACE, "'}'")
            } else {
                expect(SparqlTokenKind.LPAREN, "'('")
                while (at(SparqlTokenKind.VAR)) vars += Var(advance().text)
                expect(SparqlTokenKind.RPAREN, "')'")
                expect(SparqlTokenKind.LBRACE, "'{'")
                while (!at(SparqlTokenKind.RBRACE) && !at(SparqlTokenKind.EOF)) {
                    expect(SparqlTokenKind.LPAREN, "'(' for VALUES row")
                    val row = mutableListOf<RdfTerm?>()
                    while (!at(SparqlTokenKind.RPAREN) && !at(SparqlTokenKind.EOF)) row += parseDataBlockValue()
                    expect(SparqlTokenKind.RPAREN, "')'")
                    if (row.size != vars.size) fail("VALUES row has ${row.size} entries but ${vars.size} variables were declared")
                    rows += row
                }
                expect(SparqlTokenKind.RBRACE, "'}'")
            }
            return ValuesPatternAst(vars, rows)
        }

        private fun parseDataBlockValue(): RdfTerm? = when {
            matchKeyword("UNDEF") -> null
            at(SparqlTokenKind.IRI_REF) || at(SparqlTokenKind.PREFIXED_NAME) -> parseIri()
            at(SparqlTokenKind.TRIPLE_TERM_START) -> parseGroundTripleTerm()
            else -> parseLiteral()
        }

        private fun parseTriplesSameSubject(out: MutableList<GraphPatternAst>, allowPaths: Boolean) {
            if (at(SparqlTokenKind.REIFIED_START)) {
                val reifier = parseReifiedTriple(out)
                if (at(SparqlTokenKind.DOT) || at(SparqlTokenKind.RBRACE) || at(SparqlTokenKind.SEMICOLON)) return
                parsePropertyListNotEmpty(reifier, out, allowPaths)
                return
            }
            val subject = parseGraphNode(out, allowPaths)
            if (at(SparqlTokenKind.DOT) || at(SparqlTokenKind.RBRACE) || at(SparqlTokenKind.SEMICOLON)) return
            parsePropertyListNotEmpty(subject, out, allowPaths)
        }

        private fun parseReifiedTriple(out: MutableList<GraphPatternAst>): RdfTerm = withDepthGuard {
            expect(SparqlTokenKind.REIFIED_START, "'<<'")
            val s = parseVarOrTerm()
            val p: RdfTerm = when {
                at(SparqlTokenKind.VAR) -> Var(advance().text)
                matchKeyword("a") -> RDF.type
                else -> parseIri()
            }
            val o = parseVarOrTerm()
            val reifier: RdfTerm = if (match(SparqlTokenKind.TILDE)) parseVarOrTerm() else nextBlankNode()
            expect(SparqlTokenKind.REIFIED_END, "'>>'")
            out += ReifierPatternAst(reifier, TripleTermPatternAst(s, p, o))
            reifier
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
            if (at(SparqlTokenKind.VAR)) return Var(advance().text) to null
            if (!allowPaths) return if (matchKeyword("a")) RDF.type to null else parseIri() to null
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
                if (at(SparqlTokenKind.TRIPLE_TERM_START) && verbPath == null && verbTerm != null) {
                    val tt = parseTripleTermPattern()
                    out += if (verbTerm == RDF.reifies) {
                        ReifierPatternAst(subject, tt)
                    } else {
                        TripleTermObjectPatternAst(subject, verbTerm, tt)
                    }
                } else {
                    val obj = parseGraphNode(out, allowPaths)
                    out += if (verbPath != null) {
                        PropertyPathPatternAst(subject, verbPath, obj)
                    } else {
                        TriplePatternAst(subject, requireNotNull(verbTerm), obj)
                    }
                }
            } while (match(SparqlTokenKind.COMMA))
        }

        private fun parseGraphNode(out: MutableList<GraphPatternAst>, allowPaths: Boolean): RdfTerm = withDepthGuard {
            when {
                at(SparqlTokenKind.LBRACKET) -> {
                    advance()
                    val bn = nextBlankNode()
                    if (!at(SparqlTokenKind.RBRACKET)) parsePropertyListNotEmpty(bn, out, allowPaths)
                    expect(SparqlTokenKind.RBRACKET, "']'")
                    bn
                }
                at(SparqlTokenKind.LPAREN) -> parseCollection(out, allowPaths)
                at(SparqlTokenKind.REIFIED_START) -> parseReifiedTriple(out)
                else -> parseVarOrTerm()
            }
        }

        private fun parseCollection(out: MutableList<GraphPatternAst>, allowPaths: Boolean): RdfTerm {
            advance()
            if (match(SparqlTokenKind.RPAREN)) return RDF.nil
            val head = nextBlankNode()
            var current = head
            val items = mutableListOf<RdfTerm>()
            while (!at(SparqlTokenKind.RPAREN) && !at(SparqlTokenKind.EOF)) items += parseGraphNode(out, allowPaths)
            expect(SparqlTokenKind.RPAREN, "')'")
            for ((i, item) in items.withIndex()) {
                out += TriplePatternAst(current, RDF.first, item)
                val next: RdfTerm = if (i == items.lastIndex) RDF.nil else nextBlankNode()
                out += TriplePatternAst(current, RDF.rest, next)
                if (next is BlankNode) current = next
            }
            return head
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
}
