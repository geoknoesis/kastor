// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.internal

import com.geoknoesis.kastor.rdf.sparql.internal.SparqlBindingsLexer.Kind
import com.geoknoesis.kastor.rdf.sparql.internal.SparqlBindingsLexer.Token
import com.geoknoesis.kastor.rdf.sparql.internal.SparqlBindingsLexer.decodeCodepointEscapes
import com.geoknoesis.kastor.rdf.sparql.internal.SparqlBindingsLexer.tokenize

/**
 * **Not public API.** Applies initial bindings to a SPARQL SELECT query by syntactic substitution,
 * following the same rules as Jena's `QueryExecution...substitution(...)` (`QueryTransformOps`),
 * which is what the Jena provider uses for `SparqlQueryable.withSelectRows` with bindings. It lives
 * here so every provider that has to emulate initial bindings over query text (the SPARQL HTTP
 * endpoint adapter, or any provider that wants Jena-identical semantics) shares one implementation.
 * It is public only because Kotlin `internal` cannot be shared across modules; it may change
 * without notice.
 *
 * Substitution rules:
 * - Every occurrence of a bound variable in the WHERE clause (including FILTER, BIND expressions,
 *   OPTIONAL, MINUS, EXISTS/NOT EXISTS, sub-selects), GROUP BY, HAVING and ORDER BY is replaced by
 *   the constant, so the binding restricts the query *before* aggregation, LIMIT and filtering.
 *   A bare `ORDER BY ?var` becomes `ORDER BY (constant)`.
 * - A bound variable listed in a projection is returned as `(constant AS ?var)`, so it is bound in
 *   every row. `GROUP BY ?var` becomes `GROUP BY (constant AS ?var)` and the projection keeps `?var`.
 * - `(constant AS ?var)` is only legal when `?var` is not already in scope, so when a sub-select
 *   also projects the variable, the sub-select's copy is renamed to a fresh, unused variable. That
 *   copy only ever held the constant (or nothing), so joins are unchanged.
 * - `BOUND(?var)` becomes `(true)`: `BOUND(constant)` is not legal SPARQL text, and Jena evaluates its
 *   substituted `BOUND` to true.
 * - `SELECT *` does not return bound variables (as in Jena).
 * - Because variables are replaced, a `MINUS` whose only shared variable is bound no longer shares
 *   a variable and removes nothing (identical to the Jena provider).
 *
 * Rejected with [IllegalArgumentException], where substitution cannot produce a valid query with
 * the same meaning:
 * - the query is not a SELECT query;
 * - the variable is assigned by the query (`BIND(... AS ?var)`, `(expr AS ?var)`, `VALUES ?var`);
 * - the variable is used inside a sub-select that does not project it. Such a variable is local to
 *   the sub-select, so an outer binding must not apply to it (Jena substitutes it anyway);
 * - the variable is bound to a literal or a triple term and is used as the predicate of a triple
 *   pattern, or as the name of a GRAPH or SERVICE. Only an IRI is legal there, so the substituted
 *   text would not parse (Jena's own substitution silently matches nothing). This covers RDF 1.2
 *   syntax too: the predicate inside a reified triple (`<< s p o >>`) or a triple term
 *   (`<<( s p o )>>`, also in expressions), the predicates of an annotation block (`{| p o |}`),
 *   a reifier (`~ r`), which is an IRI or a blank node, and the subject of a triple term written
 *   in an expression (a triple term in a triple pattern may have a literal subject, as any triple
 *   pattern may).
 *
 * Lexical handling:
 * - SPARQL 1.1 codepoint escapes (backslash-u plus 4 hex digits, backslash-U plus 8 hex digits;
 *   SPARQL 1.1 section 19.2) are decoded over the whole text before tokenizing, as a SPARQL 1.1
 *   parser does. As in Java and Jena's SPARQL 1.1 parser, a backslash preceded by an odd number of
 *   raw backslashes does not start an escape. Text outside the replaced tokens is kept exactly as
 *   written. Literals rendered by [SparqlLexical.escapeString] read the same with or without this
 *   pre-pass, so they tokenize identically either way.
 * - Comments, string literals and IRIs are skipped, so text inside them is never rewritten.
 *   Escaped characters in prefixed local names (`ex:a\#b`) belong to the name.
 * - A number ends where its digits end, as in the SPARQL grammar: `(1AS ?x)` is the number `1`
 *   followed by the keyword `AS`.
 * - A constant that starts with `<` or ends with `>` is separated by a space from a `<` or `>`
 *   written directly next to the variable it replaces (`?a<?v` becomes `?a< <urn:x>`), because
 *   `<<` and `>>` are tokens of their own in SPARQL 1.2.
 */
@InternalSparqlContractApi
public object SparqlInitialBindings {

    /**
     * Rewrite [sparql] with [bindings], which maps variable names (without `?`) to SPARQL constant
     * terms already rendered with [SparqlLexical] (IRIs, literals). The constants are inserted as
     * given. A constant that is not an IRI (it starts like a string, a number, a boolean or a triple
     * term `<<`) is rejected where only an IRI is legal; a constant written as a variable (a
     * placeholder the caller binds natively) is not checked.
     */
    public fun apply(sparql: String, bindings: Map<String, String>): String = apply(sparql, bindings, emptyMap())

    /**
     * Like [apply], for constants whose syntax the target parser accepts in triple patterns and `BIND` but not in
     * other expressions (RDF4J's `<< s p o >>`). A bound variable `v` in [expressionVariables] is written as its
     * constant in triple patterns, and as the variable `?x` (`x = expressionVariables[v]`, a name the query does not
     * use) in expression positions: the projection, `GROUP BY`, `HAVING`, `ORDER BY`, and anything inside parentheses
     * in a WHERE group (FILTER, BIND, function calls; also RDF collections). Every group that uses `?x` starts with
     * `BIND(constant AS ?x)`, so `?x` holds the constant wherever it is read and the query means the same.
     */
    public fun apply(sparql: String, bindings: Map<String, String>, expressionVariables: Map<String, String>): String {
        if (bindings.isEmpty()) return sparql
        require(bindings.keys.containsAll(expressionVariables.keys)) { "expressionVariables must only name bound variables" }
        expressionVariables.values.forEach { SparqlLexical.varName(it) }
        bindings.keys.forEach { SparqlLexical.varName(it) }
        val decoded = decodeCodepointEscapes(sparql)
        val tokens = tokenize(decoded.text)
        requireBoundedNesting(tokens)
        val form = tokens.indexOfFirst { token -> QUERY_FORMS.any { token.isKeyword(it) } }
        require(form >= 0 && tokens[form].isKeyword("SELECT")) { "Initial bindings can only be applied to a SELECT query" }
        val replacements = HashMap<Int, String>()
        require(tokens.none { it.kind == Kind.VAR && it.name in expressionVariables.values }) {
            "expressionVariables must be variables the query does not use"
        }
        val nonIris = bindings.filterValues(::isNotAnIri).keys
        val iriOnly = if (nonIris.isEmpty()) emptySet() else IriOnlyPositions(tokens).scan()
        SparqlInitialBindingsRewriter(tokens, bindings, expressionVariables, replacements, nonIris, iriOnly).query(form, tokens.size)
        return buildString(sparql.length + 64) {
            var last = 0
            tokens.forEachIndexed { index, token ->
                val replacement = replacements[index] ?: return@forEachIndexed
                append(sparql, last, decoded.originalOffset(token.start))
                // `?a<?v` must not become `?a<<urn:x>`: `<<` and `>>` are tokens of their own in SPARQL 1.2.
                if (replacement.startsWith("<") && isNotEmpty() && this[length - 1] == '<') append(' ')
                append(replacement)
                last = decoded.originalOffset(token.end)
                if (replacement.endsWith(">") && last < sparql.length && sparql[last] == '>') append(' ')
            }
            append(sparql, last, sparql.length)
        }
    }

    /**
     * Checks that initial bindings for [variables] (names without `?`) can be applied to [sparql] under the rules
     * above, without rewriting it: throws [IllegalArgumentException] exactly when [apply] would. Providers that bind
     * natively (Jena's `substitution`) call this first so that every provider accepts and rejects the same queries.
     */
    public fun validate(sparql: String, variables: Set<String>): Unit = validate(sparql, variables, emptySet())

    /**
     * Like [validate], also saying which of the [variables] are bound to a literal or a triple term
     * ([literalVariables]): those are rejected where only an IRI is legal (a predicate, the name of a GRAPH or
     * SERVICE), exactly as [apply] rejects a constant that is not an IRI there.
     */
    public fun validate(sparql: String, variables: Set<String>, literalVariables: Set<String>): Unit {
        require(variables.containsAll(literalVariables)) { "literalVariables must only name bound variables" }
        if (variables.isEmpty()) return
        apply(sparql, variables.associateWith { if (it in literalVariables) VALIDATION_LITERAL else VALIDATION_CONSTANT })
    }

    /**
     * Deepest nesting of `{` groups (sub-selects included) a query may have. The rewriter recurses per sub-select and
     * reads each one again, so a deeper query is rejected with [IllegalArgumentException] instead of overflowing the
     * stack or costing time quadratic in its length; real queries nest a handful of groups.
     */
    internal const val MAX_NESTING = 128

    private fun requireBoundedNesting(tokens: List<Token>) {
        var depth = 0
        // An unbalanced '}' is refused: leading ones would lower the count and let deeper nesting through.
        for (token in tokens) {
            if (token.isPunct('{')) require(++depth <= MAX_NESTING) { "Initial bindings cannot be applied: the query nests groups deeper than $MAX_NESTING" }
            else if (token.isPunct('}')) require(--depth >= 0) { "Initial bindings cannot be applied: the query closes a group it never opened" }
        }
    }

    private const val VALIDATION_CONSTANT = "<urn:kastor:initial-binding>"
    private const val VALIDATION_LITERAL = "\"kastor:initial-binding\""

    private val QUERY_FORMS = listOf("SELECT", "ASK", "CONSTRUCT", "DESCRIBE")

    // ------------------------------------------------------------------ IRI-only positions

    /** A constant that is certainly not an IRI: a literal (quoted, numeric or boolean) or a triple term. */
    private fun isNotAnIri(constant: String): Boolean {
        val first = constant.firstOrNull() ?: return false
        return first == '"' || first == '\'' || first in '0'..'9' || first == '+' || first == '-' || first == '.' ||
            constant.startsWith("<<") || constant.equals("true", ignoreCase = true) || constant.equals("false", ignoreCase = true)
    }

    private val PATTERN_KEYWORDS = setOf("OPTIONAL", "MINUS", "UNION", "LATERAL", "GRAPH", "SERVICE", "SILENT", "FILTER", "BIND", "VALUES", "NOT", "EXISTS")

    /**
     * Finds the variable tokens that stand where the grammar allows an IRI but no other constant: the verb of a
     * triple pattern, and the name of a GRAPH or SERVICE.
     *
     * It follows the triple-pattern grammar on tokens (subject, verb or property path, object lists, blank node
     * property lists, collections, and the keywords that start other patterns) only as far as needed to tell which
     * term is the verb. That includes RDF 1.2 syntax: a reified triple `<< s p o >>` and a triple term
     * `<<( s p o )>>` (wherever they occur: as a subject or object, nested in one another, in a collection, or, for
     * triple terms, in an expression of a FILTER, BIND, projection or solution modifier) have a verb of their own; an
     * annotation block `{| p o ; p o |}` is a property list; and the reifier after `~` is an IRI, a blank node or a
     * variable, so it is reported too, as is the subject of a triple term in an expression (an IRI or a variable;
     * in a triple pattern the grammar also allows a literal). Where it meets syntax it does not know it reports nothing until the next `.`,
     * `;`, brace or pattern keyword, so it never reports a position where a literal is legal.
     */
    private class IriOnlyPositions(private val tokens: List<Token>) {
        private enum class Scope {
            QUERY, GROUP, DATA, PROPERTY_LIST, COLLECTION, EXPRESSION, PATH,

            /** Inside `{| ... |}`: a property list. */
            ANNOTATION,

            /** Inside `<< ... >>`: subject, verb, object and an optional reifier. */
            REIFIED_TRIPLE,

            /** Inside `<<( ... )>>` in a triple pattern: subject, verb, object. */
            TRIPLE_TERM,

            /** Inside `<<( ... )>>` in an expression: the same, but the subject is no literal either. */
            EXPRESSION_TRIPLE_TERM,
        }

        private enum class Expect {
            /** A subject, or a keyword starting another pattern. */
            SUBJECT,
            /** A verb: a variable, or the start (or next element) of a property path. */
            VERB,
            /** A path element was read: a path operator, or the object. */
            PATH_OR_OBJECT,
            OBJECT,
            /** An object was read: `,`, `;`, `.`, or the end of the triples. */
            SEPARATOR,
            /** The name after GRAPH or SERVICE. */
            NAME,
            /** After FILTER or BIND: a bracketed expression, a call, or `[NOT] EXISTS { }`. */
            CONSTRAINT,
            /** After VALUES: the variable (list) and the data block. */
            VALUES,
            /** After `~`: the reifier (optional), or what may follow an object. */
            REIFIER,
            /** Unknown syntax: nothing is reported until the next reset. */
            LOST,
        }

        private class Frame(val scope: Scope, var expect: Expect)

        private val frames = ArrayDeque<Frame>().apply { addLast(Frame(Scope.QUERY, Expect.LOST)) }
        private val found = HashSet<Int>()

        /** The state after a complete term (variable, IRI, literal, blank node, collection) in state [expect]. */
        private fun afterTerm(expect: Expect): Expect = when (expect) {
            Expect.SUBJECT -> Expect.VERB
            Expect.PATH_OR_OBJECT, Expect.OBJECT, Expect.REIFIER -> Expect.SEPARATOR
            Expect.NAME -> Expect.SUBJECT
            Expect.CONSTRAINT, Expect.VALUES -> expect
            Expect.VERB, Expect.SEPARATOR, Expect.LOST -> Expect.LOST
        }

        private fun push(scope: Scope, expect: Expect = Expect.LOST) = frames.addLast(Frame(scope, expect))

        /** Leaves the innermost scope of one of [scopes], closing unbalanced inner scopes with it; never the outermost query. */
        private fun pop(vararg scopes: Scope) {
            val depth = frames.indexOfLast { it.scope in scopes }
            if (depth <= 0) return
            while (frames.size > depth) frames.removeLast()
        }

        /** The number of tokens of the `<<` (2) or `<<(` (3) that starts at [index], or 0. */
        private fun tripleOpening(index: Int): Int {
            if (!adjacentWord(index, "<") || !adjacentWord(index + 1, "<", after = index)) return 0
            val paren = tokens.getOrNull(index + 2)
            return if (paren != null && paren.isPunct('(') && paren.start == tokens[index + 1].end) 3 else 2
        }

        /** Whether the token at [index] is the word [text], directly after the token at [after] when given. */
        private fun adjacentWord(index: Int, text: String, after: Int = -1): Boolean {
            val token = tokens.getOrNull(index) ?: return false
            return token.kind == Kind.WORD && token.text == text && (after < 0 || token.start == tokens[after].end)
        }

        private fun isPattern(scope: Scope) =
            scope == Scope.GROUP || scope == Scope.PROPERTY_LIST || scope == Scope.ANNOTATION || isTriple(scope)

        private fun isTriple(scope: Scope) =
            scope == Scope.REIFIED_TRIPLE || scope == Scope.TRIPLE_TERM || scope == Scope.EXPRESSION_TRIPLE_TERM

        /** Whether a triple term opened in [scope] is part of an expression (and not of a triple pattern). */
        private fun isExpression(scope: Scope) =
            scope == Scope.EXPRESSION || scope == Scope.QUERY || scope == Scope.EXPRESSION_TRIPLE_TERM

        fun scan(): Set<Int> {
            var i = 0
            while (i < tokens.size) {
                val token = tokens[i]
                val frame = frames.last()
                // A reified triple or a triple term is a term wherever it stands, and has a verb of its own.
                val opening = if (frame.scope == Scope.DATA) 0 else tripleOpening(i)
                if (opening > 0) {
                    if (isPattern(frame.scope)) frame.expect = afterTerm(frame.expect)
                    push(
                        when {
                            opening == 2 -> Scope.REIFIED_TRIPLE
                            isExpression(frame.scope) -> Scope.EXPRESSION_TRIPLE_TERM
                            else -> Scope.TRIPLE_TERM
                        },
                        Expect.SUBJECT,
                    )
                    i += opening
                    continue
                }
                when (frame.scope) {
                    Scope.DATA -> if (token.isPunct('}')) pop(Scope.DATA)
                    Scope.QUERY -> when {
                        token.isKeyword("VALUES") -> frame.expect = Expect.VALUES
                        token.isPunct('{') && frame.expect == Expect.VALUES -> {
                            frame.expect = Expect.LOST
                            push(Scope.DATA)
                        }
                        token.isPunct('{') -> open(i)
                        token.isPunct('}') -> pop(Scope.QUERY)
                    }
                    Scope.PATH -> when {
                        token.isPunct('(') -> push(Scope.PATH)
                        token.isPunct(')') -> pop(Scope.PATH)
                        token.isPunct('}') -> closeBrace()
                    }
                    Scope.EXPRESSION -> when {
                        token.isPunct('(') -> push(Scope.EXPRESSION)
                        token.isPunct(')') -> pop(Scope.EXPRESSION)
                        token.isPunct('{') -> open(i)
                        token.isPunct('}') -> closeBrace()
                    }
                    Scope.COLLECTION -> when {
                        token.isPunct('(') -> push(Scope.COLLECTION)
                        token.isPunct(')') -> pop(Scope.COLLECTION)
                        token.isPunct('[') -> push(Scope.PROPERTY_LIST, Expect.VERB)
                        token.isPunct('{') -> open(i)
                        token.isPunct('}') -> closeBrace()
                    }
                    Scope.GROUP, Scope.PROPERTY_LIST, Scope.ANNOTATION, Scope.REIFIED_TRIPLE, Scope.TRIPLE_TERM, Scope.EXPRESSION_TRIPLE_TERM ->
                        i = pattern(i, frame)
                }
                i++
            }
            return found
        }

        /** Opens the group or sub-select whose `{` is at [index]. */
        private fun open(index: Int) {
            if (index + 1 < tokens.size && tokens[index + 1].isKeyword("SELECT")) push(Scope.QUERY) else push(Scope.GROUP, Expect.SUBJECT)
        }

        /** Leaves the innermost scope that a brace opened (the `}` of `|}` included). */
        private fun closeBrace() = pop(Scope.GROUP, Scope.QUERY, Scope.ANNOTATION)

        /** Handles the token at [index] in a group or blank node property list; returns the index of the last token consumed. */
        private fun pattern(index: Int, frame: Frame): Int {
            val token = tokens[index]
            if (token.isPunct('{') && opensAnnotation(tokens, index)) {
                // An annotation block follows an object (and its reifier), and more objects or verbs may follow it.
                frame.expect = Expect.SEPARATOR
                val annotation = Frame(Scope.ANNOTATION, Expect.VERB)
                frames.addLast(annotation)
                // The `|` may be glued to the first verb (`{|ex:p`).
                val bar = tokens[index + 1].text
                if (bar.length > 1) word(bar.substring(1), annotation)
                return index + 1
            }
            when (token.kind) {
                Kind.PUNCT -> punctuation(token.text[0], index, frame)
                Kind.VAR -> {
                    val iriOnly = frame.expect == Expect.VERB || frame.expect == Expect.NAME || frame.expect == Expect.REIFIER ||
                        (frame.expect == Expect.SUBJECT && frame.scope == Scope.EXPRESSION_TRIPLE_TERM)
                    if (iriOnly) found.add(index)
                    frame.expect = if (frame.expect == Expect.VERB) Expect.OBJECT else afterTerm(frame.expect)
                }
                Kind.IRI -> frame.expect = if (frame.expect == Expect.VERB) Expect.PATH_OR_OBJECT else afterTerm(frame.expect)
                Kind.STRING -> {
                    frame.expect = afterTerm(frame.expect)
                    return literalEnd(index, frame)
                }
                Kind.WORD -> word(token.text, frame)
            }
            return index
        }

        private fun punctuation(c: Char, index: Int, frame: Frame) {
            when (c) {
                '{' -> if (frame.expect == Expect.VALUES) {
                    frame.expect = Expect.SUBJECT
                    push(Scope.DATA)
                } else {
                    // Whatever the braces hold (a group, a sub-select, the pattern of EXISTS), a new pattern follows them.
                    frame.expect = Expect.SUBJECT
                    open(index)
                }
                '}' -> closeBrace()
                '[' -> {
                    frame.expect = afterTerm(frame.expect)
                    push(Scope.PROPERTY_LIST, Expect.VERB)
                }
                ']' -> pop(Scope.PROPERTY_LIST)
                '(' -> when (frame.expect) {
                    Expect.CONSTRAINT -> {
                        frame.expect = Expect.SUBJECT
                        push(Scope.EXPRESSION)
                    }
                    Expect.VALUES -> push(Scope.EXPRESSION)
                    Expect.VERB -> {
                        frame.expect = Expect.PATH_OR_OBJECT
                        push(Scope.PATH)
                    }
                    Expect.SUBJECT, Expect.OBJECT, Expect.PATH_OR_OBJECT -> {
                        frame.expect = afterTerm(frame.expect)
                        push(Scope.COLLECTION)
                    }
                    Expect.SEPARATOR, Expect.NAME, Expect.REIFIER, Expect.LOST -> {
                        frame.expect = Expect.LOST
                        push(Scope.EXPRESSION)
                    }
                }
                ')' -> Unit
                // A reifier may be left out (`~ ,`): the separator then follows the `~` itself.
                ',' -> frame.expect = if (frame.expect == Expect.SEPARATOR || frame.expect == Expect.REIFIER) Expect.OBJECT else Expect.LOST
                ';' -> frame.expect = when (frame.expect) {
                    // `;` may be repeated, and may end the property list.
                    Expect.SEPARATOR, Expect.REIFIER, Expect.VERB, Expect.LOST -> Expect.VERB
                    else -> Expect.LOST
                }
            }
        }

        /** Skips the language tag or datatype of the string literal at [index]; returns the index of its last token. */
        private fun literalEnd(index: Int, frame: Frame): Int {
            val suffix = tokens.getOrNull(index + 1)?.takeIf { it.kind == Kind.WORD } ?: return index
            // `"x"@en>>` or `"1"^^ex:dt>>`: the word also closes the triple, which [word] sees to.
            if (closesTriple(suffix.text, frame)) return index
            if (suffix.text.startsWith("@")) {
                if (endsTriples(suffix.text)) dot(frame)
                return index + 1
            }
            if (suffix.text == "^^") return if (tokens.getOrNull(index + 2)?.kind == Kind.IRI) index + 2 else index + 1
            if (suffix.text.startsWith("^^")) {
                if (endsTriples(suffix.text)) dot(frame)
                return index + 1
            }
            return index
        }

        /** Whether [word] ends with the `.` that ends a triples block (names and numbers never end with a dot). */
        private fun endsTriples(word: String): Boolean =
            word.length > 1 && word.endsWith(".") && word[word.length - 2] != '\\'

        private fun dot(frame: Frame) {
            frame.expect = if (frame.scope == Scope.GROUP) Expect.SUBJECT else Expect.LOST
        }

        private fun closesTriple(word: String, frame: Frame) =
            isTriple(frame.scope) && ">>" in word

        private fun word(text: String, frame: Frame) {
            if (closesTriple(text, frame)) {
                // `>>`, possibly glued to the last term before it (`ex:o>>`) and to what follows (`>>.`).
                val close = text.indexOf(">>")
                if (close > 0) word(text.substring(0, close), frame)
                pop(frame.scope)
                val rest = text.substring(close + 2)
                val outer = frames.last()
                if (rest.isNotEmpty() && isPattern(outer.scope)) word(rest, outer)
                return
            }
            var core = text
            // A dot written without white space before the next term (`. ex:s`) or after a term (`ex:o.`).
            if (core.startsWith(".") && (core.length == 1 || core[1] !in '0'..'9')) {
                dot(frame)
                core = core.substring(1)
                if (core.isEmpty()) return
            }
            val dotAfter = endsTriples(core)
            if (dotAfter) core = core.dropLast(1)
            element(core, frame)
            if (dotAfter) dot(frame)
        }

        /** One word without leading or trailing dot: a keyword, a term, or a piece of a property path. */
        private fun element(core: String, frame: Frame) {
            if (core[0] == '~') {
                // A reifier follows an object: `~` alone (the reifier, if any, is the next token) or `~ex:r`.
                val afterObject = frame.expect == Expect.SEPARATOR || frame.expect == Expect.REIFIER
                frame.expect = if (!afterObject) Expect.LOST else if (core.length == 1) Expect.REIFIER else Expect.SEPARATOR
                return
            }
            val keyword = core.uppercase().takeIf { it in PATTERN_KEYWORDS && frame.scope == Scope.GROUP }
            frame.expect = when {
                keyword == "OPTIONAL" || keyword == "MINUS" || keyword == "UNION" || keyword == "LATERAL" -> Expect.SUBJECT
                keyword == "GRAPH" || keyword == "SERVICE" -> Expect.NAME
                keyword == "FILTER" || keyword == "BIND" -> Expect.CONSTRAINT
                keyword == "VALUES" -> Expect.VALUES
                keyword == "SILENT" -> if (frame.expect == Expect.NAME) Expect.NAME else Expect.LOST
                // NOT, EXISTS and function names belong to the constraint being read.
                frame.expect == Expect.CONSTRAINT || frame.expect == Expect.VALUES -> frame.expect
                keyword != null -> Expect.LOST
                // The reifier was left out; the word is whatever follows an object (nothing this scan knows).
                frame.expect == Expect.REIFIER -> if (isTerm(core)) Expect.SEPARATOR else Expect.LOST
                frame.expect == Expect.VERB -> verb(core)
                frame.expect == Expect.PATH_OR_OBJECT && continuesPath(core) -> afterPathPiece(core)
                isTerm(core) -> afterTerm(frame.expect)
                else -> Expect.LOST
            }
        }

        /** A constant term written as a word: a prefixed name, blank node label, number or boolean. */
        private fun isTerm(core: String): Boolean {
            val first = core[0]
            return when {
                first in '0'..'9' -> true
                first == '+' || first == '-' || first == '.' -> core.length > 1 && (core[1] in '0'..'9' || core[1] == '.')
                core.equals("true", ignoreCase = true) || core.equals("false", ignoreCase = true) -> true
                else -> (first == ':' || first == '_' || first.isLetter() || Character.isSurrogate(first)) && ':' in core
            }
        }

        /** The state after the word [core] in verb position: `a`, a prefixed name, or path operators around them. */
        private fun verb(core: String): Expect {
            val name = core.trimStart('^', '!')
            return when {
                // `^` or `!` on its own: the element they apply to follows.
                name.isEmpty() -> Expect.VERB
                name == "a" || ((name[0] == ':' || name[0].isLetter() || Character.isSurrogate(name[0])) && ':' in name) || name[0] == 'a' && name.length > 1 && name[1] in PATH_OPERATORS ->
                    afterPathPiece(name)
                else -> Expect.LOST
            }
        }

        /** Whether [core], read after a path element, continues the path instead of being the object. */
        private fun continuesPath(core: String): Boolean = when (core[0]) {
            '/', '|', '*', '?' -> true
            // `+` is a path modifier, `+1` a number.
            '+' -> core.length == 1 || (core[1] !in '0'..'9' && core[1] != '.')
            else -> false
        }

        /** After a piece of a path: another element is due when it ends with an operator that takes one. */
        private fun afterPathPiece(core: String): Expect {
            val last = core.last()
            val escaped = core.length > 1 && core[core.length - 2] == '\\'
            return if (!escaped && (last == '/' || last == '|' || last == '^' || last == '!')) Expect.VERB else Expect.PATH_OR_OBJECT
        }

        private companion object {
            const val PATH_OPERATORS = "/|*+?"
        }
    }
}
