// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.metrics.compute

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.LangString
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.TripleTerm

/**
 * VoID distinct-object key construction for literals and RDF 1.2 terms.
 *
 * [objectKey] traverses nested [TripleTerm]s iteratively with a depth cap so arbitrarily deep triple-term
 * chains cannot exhaust the JVM call stack or cause quadratic string growth.
 */
internal object TermKeys {
    internal const val MAX_TRIPLE_TERM_DEPTH = 64

    /**
     * VoID distinct-object key for a literal: lexical form (length-prefixed), datatype IRI, normalized
     * language tag, and base direction.
     */
    fun literalKey(o: Literal): String {
        val lang = (o as? LangString)?.let { "@${it.normalizedLang}${it.direction?.let { d -> "--$d" } ?: ""}" } ?: ""
        return "L${o.lexical.length}:${o.lexical}^^${o.datatype.value}$lang"
    }

    /**
     * VoID distinct-object key for any object term. RDF 1.2 triple terms are keyed by their components, so
     * `<<( :a :b :c )>>` occurring twice is one distinct object and differs from `<<( :a :b "c" )>>`.
     */
    fun objectKey(o: RdfTerm): String? {
        if (o !is TripleTerm) {
            return when (o) {
                is Iri -> o.value
                is Literal -> literalKey(o)
                is BlankNode -> o.toString()
                else -> null
            }
        }
        val out = StringBuilder()
        val stack = ArrayDeque<Any>()
        val depths = ArrayDeque<Int>()
        stack.addLast(o)
        depths.addLast(0)
        while (stack.isNotEmpty()) {
            val item = stack.removeLast()
            val depth = depths.removeLast()
            when (item) {
                is String -> out.append(item)
                is Iri -> out.append(item.value)
                is Literal -> out.append(literalKey(item))
                is BlankNode -> out.append(item.toString())
                is TripleTerm -> {
                    if (depth >= MAX_TRIPLE_TERM_DEPTH) {
                        out.append("T(<depth-limit>)")
                    } else {
                        stack.addLast(")"); depths.addLast(depth)
                        stack.addLast(item.triple.obj); depths.addLast(depth + 1)
                        stack.addLast(" ${item.triple.predicate.value} "); depths.addLast(depth)
                        stack.addLast(item.triple.subject); depths.addLast(depth + 1)
                        stack.addLast("T("); depths.addLast(depth)
                    }
                }
                else -> out.append("null")
            }
        }
        return out.toString()
    }
}
