// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql

import com.geoknoesis.kastor.rdf.Direction
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.TripleTerm

/** Decoded components of a SPARQL 1.2 JSON `{"subject":...,"predicate":...,"object":...}` triple value. */
internal class DecodedTriple(
    val hasSubject: Boolean,
    val hasPredicate: Boolean,
    val hasObject: Boolean,
    val subject: RdfTerm?,
    val predicate: RdfTerm?,
    val obj: RdfTerm?,
)

/** Validation and assembly helpers for SPARQL 1.1/1.2 JSON result binding terms. */
internal object JsonBindingTerms {
    const val MAX_TRIPLE_DEPTH = 60
    const val TRIPLE_TYPE = "triple"
    const val LANG_STRING = "http://www.w3.org/1999/02/22-rdf-syntax-ns#langString"
    const val DIR_LANG_STRING = "http://www.w3.org/1999/02/22-rdf-syntax-ns#dirLangString"
    const val EXCERPT_CHARS = 80
    const val VARIABLE_EXCERPT_CHARS = 40

    /** At most [chars] characters of [text], with anything that is not printable ASCII replaced. */
    fun excerpt(text: String, chars: Int = EXCERPT_CHARS): String {
        val shown = text.take(chars).map { if (it in ' '..'~') it else '?' }.joinToString("")
        return if (text.length > chars) "$shown..." else shown
    }

    /** Validates `xml:lang`, `datatype`, and SPARQL 1.2 `its:dir` combinations on a literal binding. */
    fun validateLiteralMetadata(tag: String?, datatypeIri: String?, dir: String?): Direction? {
        if (dir != null) {
            val direction = when (dir) {
                "ltr" -> Direction.LTR
                "rtl" -> Direction.RTL
                else -> error(
                    "Malformed SPARQL JSON: invalid base direction '${excerpt(dir)}' in 'its:dir' (expected 'ltr' or 'rtl')",
                )
            }
            check(tag != null) {
                "Malformed SPARQL JSON: 'its:dir' requires a non-empty 'xml:lang'"
            }
            check(datatypeIri == null || datatypeIri == DIR_LANG_STRING) {
                "Malformed SPARQL JSON: a directional literal has 'its:dir' and 'datatype' " +
                    "'${excerpt(datatypeIri.orEmpty())}'; a directional literal only goes with rdf:dirLangString"
            }
            return direction
        }
        check(tag == null || datatypeIri == null || datatypeIri == LANG_STRING) {
            "Malformed SPARQL JSON: a literal has the 'xml:lang' '${excerpt(tag.orEmpty())}' and the 'datatype' " +
                "'${excerpt(datatypeIri.orEmpty())}'; a language tag only goes with rdf:langString"
        }
        return null
    }

    /** Builds a SPARQL 1.2 [TripleTerm] from decoded triple components, reporting model violations via [onTermFault]. */
    fun buildTripleTerm(
        decoded: DecodedTriple,
        hasDefect: Boolean,
        onTermFault: (IllegalArgumentException) -> RdfTerm?,
    ): RdfTerm? {
        check(decoded.hasSubject && decoded.hasPredicate && decoded.hasObject) {
            "Malformed SPARQL JSON: a triple binding value must have 'subject', 'predicate', and 'object'"
        }
        if (hasDefect) return null
        val subject = decoded.subject
        val predicate = decoded.predicate
        val obj = decoded.obj
        if (subject !is RdfResource || predicate !is Iri || obj == null) {
            val fault = when {
                subject !is RdfResource -> "triple term subject must be an IRI or blank node"
                predicate !is Iri -> "triple term predicate must be an IRI"
                else -> "triple term object is missing"
            }
            return onTermFault(IllegalArgumentException(fault))
        }
        return TripleTerm(RdfTriple(subject, predicate, obj))
    }
}
