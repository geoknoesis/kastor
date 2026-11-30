// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.sparql.internal.SparqlLexical
import com.geoknoesis.kastor.rdf.vocab.XSD

/**
 * Grammar-checked lexical helpers used by [SparqlRenderer] and
 * [SparqlServiceDescriptionGenerator].
 *
 * Every piece of caller-supplied text that ends up inside a SPARQL (or Turtle)
 * document goes through one of these functions, so a value can never terminate
 * the token it is embedded in and inject trailing syntax. The lexical rules live
 * in [SparqlLexical] (`:rdf:sparql-contract`), shared with the HTTP endpoint
 * adapter; this object only maps the core term types onto them.
 */
internal object SparqlSyntax {

    fun iriRef(value: String): String = SparqlLexical.iriRef(value)

    fun escapeString(s: String): String = SparqlLexical.escapeString(s)

    fun quoted(s: String): String = SparqlLexical.quoted(s)

    /** Render any literal (typed, boolean, language-tagged, directional) with escaping. */
    fun literal(term: Literal): String = when (term) {
        is LangString -> SparqlLexical.langLiteral(term.lexical, term.lang, term.direction?.token)
        is TrueLiteral -> "\"true\"^^${iriRef(XSD.boolean.value)}"
        is FalseLiteral -> "\"false\"^^${iriRef(XSD.boolean.value)}"
        is TypedLiteral -> SparqlLexical.typedLiteral(term.lexical, term.datatype.value)
    }

    fun langTag(lang: String): String = SparqlLexical.langTag(lang)

    /**
     * The `_:label` of [node], by core's rule ([BlankNode.toString]): every id is accepted (an id that is not a valid
     * label, such as Virtuoso's `nodeID://b1`, is encoded), and distinct ids always get distinct labels, so `_:a` and
     * `a` are never joined in one pattern. The same rule writes blank nodes in N-Triples, Turtle and query results.
     */
    fun blankNode(node: BlankNode): String = node.toString()

    fun varName(name: String): String = SparqlLexical.varName(name)

    fun variable(v: Var): String = "?${varName(v.name)}"

    fun prefixLabel(prefix: String): String = SparqlLexical.prefixLabel(prefix)

    /**
     * Render `PREFIX label: <namespace>` with both parts validated. The empty prefix (`PREFIX : <ns>`)
     * is declared with the label [EMPTY_PREFIX], because [PrefixDeclaration] refuses a blank one.
     */
    fun prefixDecl(decl: PrefixDeclaration): String =
        "PREFIX ${prefixLabel(if (decl.prefix == EMPTY_PREFIX) "" else decl.prefix)}: ${iriRef(decl.namespace)}"

    /** How the empty prefix is held in a [PrefixDeclaration]: a colon, which no prefix label can contain. */
    const val EMPTY_PREFIX = ":"

    /** The declaration of [prefix] for [namespace]; `""` (or `":"`) declares the empty prefix. */
    fun prefixDeclaration(prefix: String, namespace: String): PrefixDeclaration =
        PrefixDeclaration(if (prefix.isEmpty()) EMPTY_PREFIX else prefix, namespace)

    fun versionDecl(version: String): String = SparqlLexical.versionDecl(version)

    fun functionName(name: String): String = SparqlLexical.functionName(name)
}
