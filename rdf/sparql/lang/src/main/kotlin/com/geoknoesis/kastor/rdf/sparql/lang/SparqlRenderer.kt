// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.RDF

/**
 * SPARQL renderer that converts AST nodes to SPARQL query strings.
 *
 * The renderer produces SPARQL 1.1/1.2 syntax. Every caller-supplied value
 * (literals, IRIs, variable names, aliases, prefixes, function names, language
 * tags) is escaped or validated against the SPARQL grammar, so no input can
 * change the structure of the rendered query. Constructs that have no valid
 * SPARQL rendering are rejected with [IllegalArgumentException] instead of
 * being silently dropped or emitted as invalid text.
 */
public object SparqlRenderer {

    public fun render(query: SparqlQueryAst): String = buildString {
        SparqlBlankNodeScopes().checkQuery(query)
        when (query) {
            is SelectQueryAst -> renderSelect(query, subQuery = false)
            is AskQueryAst -> renderAsk(query)
            is ConstructQueryAst -> renderConstruct(query)
            is DescribeQueryAst -> renderDescribe(query)
        }
    }

    public fun render(update: UpdateRequestAst): String = buildString {
        SparqlBlankNodeScopes().checkUpdate(update)
        renderPrologue(update.version, update.prefixes)
        append(update.operations.joinToString(" ;\n") { renderUpdateOperation(it) })
        if (update.operations.isNotEmpty()) append("\n")
    }

    // ============================================================================
    // QUERY FORMS
    // ============================================================================

    private fun StringBuilder.renderSelect(query: SelectQueryAst, subQuery: Boolean) {
        if (subQuery) {
            require(query.version == null && query.prefixes.isEmpty() && query.from.isEmpty() && query.fromNamed.isEmpty()) {
                "A sub-select cannot declare VERSION, PREFIX, FROM or FROM NAMED; declare them on the outer query"
            }
        } else {
            renderPrologue(query.version, query.prefixes)
        }
        require(!(query.distinct && query.reduced)) { "SELECT cannot be both DISTINCT and REDUCED" }

        append("SELECT")
        if (query.distinct) append(" DISTINCT")
        if (query.reduced) append(" REDUCED")
        append(" ")
        if (query.selectItems.isEmpty()) {
            append("*")
        } else {
            append(query.selectItems.joinToString(" ") { renderSelectItem(it) })
        }
        append("\n")
        if (!subQuery) renderFromClauses(query.from, query.fromNamed)

        append("WHERE ")
        append(renderGroup(query.where ?: EMPTY_GROUP, 0))
        append("\n")

        if (query.groupBy.isNotEmpty() || query.groupByExpressions.isNotEmpty()) {
            append("GROUP BY ")
            append((query.groupBy.map { SparqlSyntax.variable(it) } + query.groupByExpressions.map { renderGroupCondition(it) }).joinToString(" "))
            append("\n")
        }
        if (query.having.isNotEmpty()) {
            append("HAVING ")
            append(query.having.joinToString(" ") { "(${SparqlExpressionRenderer.renderExpression(it)})" })
            append("\n")
        }
        if (query.orderBy.isNotEmpty()) {
            append("ORDER BY ")
            append(query.orderBy.joinToString(" ") { SparqlExpressionRenderer.renderOrderClause(it) })
            append("\n")
        }
        query.limit?.let { require(it >= 0) { "LIMIT must not be negative: $it" }; append("LIMIT $it\n") }
        query.offset?.let { require(it >= 0) { "OFFSET must not be negative: $it" }; append("OFFSET $it\n") }
    }

    private fun StringBuilder.renderAsk(query: AskQueryAst) {
        renderPrologue(query.version, query.prefixes)
        append("ASK\n")
        renderFromClauses(query.from, query.fromNamed)
        append("WHERE ")
        append(renderGroup(query.where ?: EMPTY_GROUP, 0))
        append("\n")
    }

    private fun StringBuilder.renderConstruct(query: ConstructQueryAst) {
        renderPrologue(query.version, query.prefixes)
        append("CONSTRUCT {\n")
        query.template.forEach { triple ->
            append(INDENT)
            append(renderTemplateTriple(triple, allowVariables = true, allowBlankNodes = true, context = "CONSTRUCT template"))
            append(" .\n")
        }
        append("}\n")
        renderFromClauses(query.from, query.fromNamed)
        append("WHERE ")
        append(renderGroup(query.where ?: EMPTY_GROUP, 0))
        append("\n")
        if (query.groupBy.isNotEmpty() || query.groupByExpressions.isNotEmpty()) {
            append("GROUP BY ")
            append((query.groupBy.map { SparqlSyntax.variable(it) } + query.groupByExpressions.map { renderGroupCondition(it) }).joinToString(" "))
            append("\n")
        }
        if (query.having.isNotEmpty()) {
            append("HAVING ")
            append(query.having.joinToString(" ") { "(${SparqlExpressionRenderer.renderExpression(it)})" })
            append("\n")
        }
        if (query.orderBy.isNotEmpty()) {
            append("ORDER BY ")
            append(query.orderBy.joinToString(" ") { SparqlExpressionRenderer.renderOrderClause(it) })
            append("\n")
        }
        query.limit?.let { require(it >= 0) { "LIMIT must not be negative: $it" }; append("LIMIT $it\n") }
        query.offset?.let { require(it >= 0) { "OFFSET must not be negative: $it" }; append("OFFSET $it\n") }
    }

    private fun StringBuilder.renderDescribe(query: DescribeQueryAst) {
        renderPrologue(query.version, query.prefixes)
        append("DESCRIBE ")
        if (query.describeTerms.isEmpty()) {
            append("*")
        } else {
            append(query.describeTerms.joinToString(" ") { term ->
                require(term is Var || term is Iri) { "DESCRIBE accepts only variables and IRIs, got ${term::class.simpleName}" }
                SparqlExpressionRenderer.renderTerm(term)
            })
        }
        append("\n")
        renderFromClauses(query.from, query.fromNamed)
        query.where?.let {
            append("WHERE ")
            append(renderGroup(it, 0))
            append("\n")
        }
    }

    /**
     * `GroupCondition ::= BuiltInCall | FunctionCall | '(' Expression ( 'AS' Var )? ')' | Var`: the
     * bracketed form holds any expression, so it is the one that is written.
     */
    private fun renderGroupCondition(condition: GroupConditionAst): String {
        val alias = condition.alias?.let { " AS ${SparqlSyntax.variable(it)}" }.orEmpty()
        return "(${SparqlExpressionRenderer.renderExpression(condition.expression)}$alias)"
    }

    // ============================================================================
    // SELECT ITEMS
    // ============================================================================

    private fun renderSelectItem(item: SelectItemAst): String = when (item) {
        is VariableSelectItemAst -> SparqlSyntax.variable(item.variable)
        is AliasedSelectItemAst -> "(${SparqlExpressionRenderer.renderExpression(item.expression)} AS ?${SparqlSyntax.varName(item.alias)})"
        is WildcardSelectItemAst -> "*"
    }

    // ============================================================================
    // GRAPH PATTERNS
    // ============================================================================

    /** Render [pattern] as a `GroupGraphPattern` (`{ ... }`), wrapping non-group patterns. */
    internal fun renderGroup(pattern: GraphPatternAst, depth: Int): String {
        val elements = if (pattern is GroupPatternAst) pattern.patterns else listOf(pattern)
        if (elements.isEmpty()) return "{}"
        val inner = INDENT.repeat(depth + 1)
        return buildString {
            append("{\n")
            elements.forEach { element ->
                append(inner)
                append(renderElement(element, depth + 1))
                append("\n")
            }
            append(INDENT.repeat(depth))
            append("}")
        }
    }

    @Suppress("DEPRECATION") // QuotedTriplePatternAst / RdfStarTriplePatternAst are kept for back-compat
    private fun renderElement(pattern: GraphPatternAst, depth: Int): String = when (pattern) {
        is TriplePatternAst -> "${renderTriplePattern(pattern.subject, pattern.predicate, pattern.obj)} ."
        is GroupPatternAst -> renderGroup(pattern, depth)
        is OptionalPatternAst -> "OPTIONAL ${renderGroup(pattern.pattern, depth)}"
        is UnionPatternAst -> unionOperands(pattern).joinToString(" UNION ") { renderGroup(it, depth) }
        is MinusPatternAst -> {
            val minus = "MINUS ${renderGroup(pattern.right, depth)}"
            val left = pattern.left
            if (left is GroupPatternAst && left.patterns.isEmpty()) {
                minus
            } else {
                // `{ left MINUS { right } }`: rendered inline, MINUS would also subtract from every
                // pattern that precedes it in the enclosing group.
                val leftElements = if (left is GroupPatternAst) left.patterns else listOf(left)
                renderGroup(GroupPatternAst(leftElements + MinusPatternAst(EMPTY_GROUP, pattern.right)), depth)
            }
        }
        is GraphPatternAstImpl -> "GRAPH ${renderGraphName(pattern.graphName, "GRAPH")} ${renderGroup(pattern.pattern, depth)}"
        is ServicePatternAst ->
            "SERVICE ${if (pattern.silent) "SILENT " else ""}${renderGraphName(pattern.endpoint, "SERVICE")} ${renderGroup(pattern.pattern, depth)}"
        is ValuesPatternAst -> renderValues(pattern, depth)
        is PropertyPathPatternAst -> {
            requireSubject(pattern.subject)
            val steps = SparqlExpressionRenderer.expandedSteps(pattern.path)
            require(steps <= MAX_EXPANDED_PATH_STEPS) {
                "The bounded repetitions of a property path are written out step by step, which takes $steps steps here; " +
                    "at most $MAX_EXPANDED_PATH_STEPS are supported. Use `+` or `*` where the upper bound does not matter"
            }
            "${SparqlExpressionRenderer.renderTerm(pattern.subject)} " +
                "${SparqlExpressionRenderer.renderPropertyPath(pattern.path)} ${SparqlExpressionRenderer.renderTerm(pattern.obj)} ."
        }
        is TripleTermPatternAst -> throw IllegalArgumentException(
            "A triple term <<( s p o )>> cannot be used as a standalone graph pattern; " +
                "use TripleTermObjectPatternAst or ReifierPatternAst to place it in object position"
        )
        is TripleTermObjectPatternAst ->
            "${renderTriplePattern(pattern.subject, pattern.predicate, null)} ${renderTripleTerm(pattern.tripleTerm)} ."
        is ReifierPatternAst -> {
            require(pattern.reifier is Var || pattern.reifier is Iri || pattern.reifier is BlankNode) {
                "A reifier must be a variable, IRI or blank node"
            }
            "${SparqlExpressionRenderer.renderTerm(pattern.reifier)} ${SparqlSyntax.iriRef(RDF.reifies.value)} ${renderTripleTerm(pattern.tripleTerm)} ."
        }
        // SPARQL 1.2 reified-triple block: matches any reifier of the triple (the triple itself is not asserted).
        is QuotedTriplePatternAst -> "${renderReifiedTriple(pattern.subject, pattern.predicate, pattern.obj)} ."
        is RdfStarTriplePatternAst -> {
            val quoted = pattern.quotedTriple
            val reified = renderReifiedTriple(quoted.subject, quoted.predicate, quoted.obj)
            "$reified ${renderPredicate(pattern.predicate)} ${SparqlExpressionRenderer.renderTerm(pattern.obj)} ."
        }
        is BindPatternAst -> "BIND(${SparqlExpressionRenderer.renderExpression(pattern.expression)} AS ${SparqlSyntax.variable(pattern.variable)})"
        is FilterPatternAst -> "FILTER(${SparqlExpressionRenderer.renderExpression(pattern.expression)})"
        is SubSelectPatternAst -> buildString {
            append("{\n")
            renderSelect(pattern.query, subQuery = true)
            append(INDENT.repeat(depth))
            append("}")
        }
    }

    private fun unionOperands(pattern: GraphPatternAst): List<GraphPatternAst> =
        if (pattern is UnionPatternAst) unionOperands(pattern.left) + unionOperands(pattern.right) else listOf(pattern)

    private fun renderValues(pattern: ValuesPatternAst, depth: Int): String = buildString {
        val single = pattern.variables.size == 1
        append("VALUES ")
        if (single) {
            append(SparqlSyntax.variable(pattern.variables.first()))
        } else {
            append("(")
            append(pattern.variables.joinToString(" ") { SparqlSyntax.variable(it) })
            append(")")
        }
        append(" {\n")
        pattern.values.forEach { row ->
            require(row.size == pattern.variables.size) {
                "VALUES row has ${row.size} values but ${pattern.variables.size} variables are declared"
            }
            append(INDENT.repeat(depth + 1))
            val rendered = row.map { renderDataBlockValue(it) }
            append(if (single) rendered.first() else rendered.joinToString(" ", "(", ")"))
            append("\n")
        }
        append(INDENT.repeat(depth))
        append("}")
    }

    private fun renderDataBlockValue(term: RdfTerm?): String = when (term) {
        null -> "UNDEF"
        is Iri, is Literal -> SparqlExpressionRenderer.renderTerm(term)
        is TripleTerm -> {
            require(!SparqlExpressionRenderer.containsBlankNodeOrVariable(term)) {
                "A triple term in VALUES may not contain blank nodes or variables: blank nodes are not allowed in data blocks"
            }
            SparqlExpressionRenderer.renderTerm(term)
        }
        is Var, is BlankNode -> throw IllegalArgumentException("VALUES may only contain IRIs, literals, triple terms or UNDEF")
    }

    private fun renderGraphName(term: RdfTerm, keyword: String): String {
        require(term is Iri || term is Var) { "$keyword name must be an IRI or variable, got ${term::class.simpleName}" }
        return SparqlExpressionRenderer.renderTerm(term)
    }

    private fun requireSubject(term: RdfTerm) {
        require(term !is TripleTerm) {
            "A triple term cannot be used in subject position (RDF 1.2); use a reifier instead"
        }
    }

    private fun renderPredicate(term: RdfTerm): String {
        require(term is Iri || term is Var) { "Predicate must be an IRI or variable, got ${term::class.simpleName}" }
        return SparqlExpressionRenderer.renderTerm(term)
    }

    /** Render `s p o` (without the trailing dot). A null [obj] renders only `s p`. */
    private fun renderTriplePattern(subject: RdfTerm, predicate: RdfTerm, obj: RdfTerm?): String {
        requireSubject(subject)
        val sp = "${SparqlExpressionRenderer.renderTerm(subject)} ${renderPredicate(predicate)}"
        return if (obj == null) sp else "$sp ${SparqlExpressionRenderer.renderTerm(obj)}"
    }

    private fun renderReifiedTriple(subject: RdfTerm, predicate: RdfTerm, obj: RdfTerm): String =
        "<< ${renderTriplePattern(subject, predicate, obj)} >>"

    private fun renderTripleTerm(term: TripleTermPatternAst): String =
        "<<( ${renderTriplePattern(term.subject, term.predicate, term.obj)} )>>"

    // ============================================================================
    // UPDATE OPERATIONS
    // ============================================================================

    private fun renderUpdateOperation(op: UpdateOperationAst): String = buildString {
        if (op !is ModifyOperationAst) {
            require(op.using.isEmpty() && op.usingNamed.isEmpty() && op.with == null) {
                "USING/USING NAMED/WITH are only valid on DELETE/INSERT ... WHERE operations"
            }
        }
        when (op) {
            is InsertDataOperationAst -> {
                append("INSERT DATA ")
                append(renderQuads(op.data, op.graphData, allowVariables = false, allowBlankNodes = true, context = "INSERT DATA"))
            }
            is DeleteDataOperationAst -> {
                append("DELETE DATA ")
                append(renderQuads(op.data, op.graphData, allowVariables = false, allowBlankNodes = false, context = "DELETE DATA"))
            }
            is ModifyOperationAst -> {
                require(op.delete.isNotEmpty() || op.insert.isNotEmpty() || op.deleteGraphs.isNotEmpty() || op.insertGraphs.isNotEmpty()) {
                    "A DELETE/INSERT operation needs a non-empty DELETE or INSERT template"
                }
                op.with?.let { append("WITH ${SparqlExpressionRenderer.renderTerm(it)}\n") }
                if (op.delete.isNotEmpty() || op.deleteGraphs.isNotEmpty()) {
                    append("DELETE ")
                    append(renderQuads(op.delete, op.deleteGraphs, allowVariables = true, allowBlankNodes = false, context = "DELETE template"))
                    append("\n")
                }
                if (op.insert.isNotEmpty() || op.insertGraphs.isNotEmpty()) {
                    append("INSERT ")
                    append(renderQuads(op.insert, op.insertGraphs, allowVariables = true, allowBlankNodes = true, context = "INSERT template"))
                    append("\n")
                }
                op.using.forEach { append("USING ${SparqlExpressionRenderer.renderTerm(it)}\n") }
                op.usingNamed.forEach { append("USING NAMED ${SparqlExpressionRenderer.renderTerm(it)}\n") }
                append("WHERE ")
                append(renderGroup(op.where ?: EMPTY_GROUP, 0))
            }
            is DeleteWhereOperationAst -> {
                val (triples, graphs) = splitQuadPattern(op.where, "DELETE WHERE")
                append("DELETE WHERE ")
                append(renderQuads(triples, graphs, allowVariables = true, allowBlankNodes = false, context = "DELETE WHERE"))
            }
            is LoadOperationAst -> {
                append("LOAD")
                if (op.silent) append(" SILENT")
                append(" ${SparqlExpressionRenderer.renderTerm(op.source)}")
                op.into?.let { append(" INTO GRAPH ${SparqlExpressionRenderer.renderTerm(it)}") }
            }
            is ClearOperationAst -> {
                append("CLEAR")
                if (op.silent) append(" SILENT")
                append(op.graph?.let { " GRAPH ${SparqlExpressionRenderer.renderTerm(it)}" } ?: " ${op.scope.keyword}")
            }
            is CreateOperationAst -> {
                append("CREATE")
                if (op.silent) append(" SILENT")
                append(" GRAPH ${SparqlExpressionRenderer.renderTerm(op.graph)}")
            }
            is DropOperationAst -> {
                append("DROP")
                if (op.silent) append(" SILENT")
                append(op.graph?.let { " GRAPH ${SparqlExpressionRenderer.renderTerm(it)}" } ?: " ${op.scope.keyword}")
            }
            is CopyOperationAst -> {
                append("COPY")
                if (op.silent) append(" SILENT")
                append(" ${graphOrDefault(op.source)} TO ${graphOrDefault(op.destination)}")
            }
            is MoveOperationAst -> {
                append("MOVE")
                if (op.silent) append(" SILENT")
                append(" ${graphOrDefault(op.source)} TO ${graphOrDefault(op.destination)}")
            }
            is AddOperationAst -> {
                append("ADD")
                if (op.silent) append(" SILENT")
                append(" ${graphOrDefault(op.source)} TO ${graphOrDefault(op.destination)}")
            }
        }
    }

    /** Split a DELETE WHERE pattern into default-graph triples and GRAPH blocks; anything else is rejected. */
    private fun splitQuadPattern(pattern: GraphPatternAst, context: String): Pair<List<TriplePatternAst>, List<QuadBlockAst>> {
        val triples = mutableListOf<TriplePatternAst>()
        val graphs = mutableListOf<QuadBlockAst>()
        fun visit(p: GraphPatternAst) {
            when (p) {
                is TriplePatternAst -> triples.add(p)
                is GroupPatternAst -> p.patterns.forEach(::visit)
                is GraphPatternAstImpl -> graphs.add(QuadBlockAst(p.graphName, collectTriples(p.pattern, context)))
                else -> throw IllegalArgumentException("$context may only contain triple patterns and GRAPH blocks, got ${p::class.simpleName}")
            }
        }
        visit(pattern)
        return triples to graphs
    }

    private fun collectTriples(pattern: GraphPatternAst, context: String): List<TriplePatternAst> = when (pattern) {
        is TriplePatternAst -> listOf(pattern)
        is GroupPatternAst -> pattern.patterns.flatMap { collectTriples(it, context) }
        else -> throw IllegalArgumentException("$context GRAPH blocks may only contain triple patterns, got ${pattern::class.simpleName}")
    }

    private fun renderQuads(
        triples: List<TriplePatternAst>,
        graphs: List<QuadBlockAst>,
        allowVariables: Boolean,
        allowBlankNodes: Boolean,
        context: String,
    ): String {
        if (triples.isEmpty() && graphs.isEmpty()) return "{}"
        return buildString {
            append("{\n")
            triples.forEach {
                append(INDENT)
                append(renderTemplateTriple(it, allowVariables, allowBlankNodes, context))
                append(" .\n")
            }
            graphs.forEach { block ->
                require(block.graph is Iri || (allowVariables && block.graph is Var)) {
                    "$context GRAPH name must be an IRI${if (allowVariables) " or variable" else ""}"
                }
                append(INDENT)
                append("GRAPH ${SparqlExpressionRenderer.renderTerm(block.graph)} {\n")
                block.triples.forEach {
                    append(INDENT.repeat(2))
                    append(renderTemplateTriple(it, allowVariables, allowBlankNodes, context))
                    append(" .\n")
                }
                append(INDENT)
                append("}\n")
            }
            append("}")
        }
    }

    private fun renderTemplateTriple(
        triple: TriplePatternAst,
        allowVariables: Boolean,
        allowBlankNodes: Boolean,
        context: String,
    ): String {
        listOf(triple.subject, triple.predicate, triple.obj).forEach { term ->
            require(allowVariables || !SparqlExpressionRenderer.containsVariable(term)) { "$context must not contain variables" }
            require(allowBlankNodes || !SparqlExpressionRenderer.containsBlankNode(term)) { "$context must not contain blank nodes" }
        }
        return renderTriplePattern(triple.subject, triple.predicate, triple.obj)
    }

    /** `GraphOrDefault`: `DEFAULT` for `null`, otherwise the graph IRI. */
    private fun graphOrDefault(graph: Iri?): String = graph?.let { SparqlExpressionRenderer.renderTerm(it) } ?: "DEFAULT"

    // ============================================================================
    // HELPERS
    // ============================================================================

    private fun StringBuilder.renderPrologue(version: String?, prefixes: List<PrefixDeclaration>) {
        version?.let { append(SparqlSyntax.versionDecl(it)).append("\n") }
        prefixes.forEach { append(SparqlSyntax.prefixDecl(it)).append("\n") }
        if (version != null || prefixes.isNotEmpty()) append("\n")
    }

    private fun StringBuilder.renderFromClauses(from: List<Iri>, fromNamed: List<Iri>) {
        from.forEach { append("FROM ${SparqlExpressionRenderer.renderTerm(it)}\n") }
        fromNamed.forEach { append("FROM NAMED ${SparqlExpressionRenderer.renderTerm(it)}\n") }
    }

    private const val INDENT = "  "
    private val EMPTY_GROUP = GroupPatternAst(emptyList())
}
