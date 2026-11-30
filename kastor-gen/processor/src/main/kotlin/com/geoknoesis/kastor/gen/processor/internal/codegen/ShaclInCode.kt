// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.internal.codegen

import com.geoknoesis.kastor.gen.processor.api.model.ShaclInValue
import com.geoknoesis.kastor.gen.processor.internal.utils.CodegenConstants
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.joinToCode

/**
 * Generated `sh:in` membership tests. SHACL compares value nodes with the members as RDF terms, so a member matches
 * only a value of the same term kind: an IRI the same IRI, a language-tagged literal the same lexical form and
 * language tag (ignoring case, as RDF does), any other literal the same lexical form and datatype.
 */
internal object ShaclInCode {
    private const val RDF_LANG_STRING = "http://www.w3.org/1999/02/22-rdf-syntax-ns#langString"
    private const val RDF_DIR_LANG_STRING = "http://www.w3.org/1999/02/22-rdf-syntax-ns#dirLangString"
    private val literalClass = ClassName(CodegenConstants.RDF_PACKAGE, "Literal")
    private val langStringClass = ClassName(CodegenConstants.RDF_PACKAGE, "LangString")
    private val directionClass = ClassName(CodegenConstants.RDF_PACKAGE, "Direction")
    private val iriClass = ClassName(CodegenConstants.RDF_PACKAGE, "Iri")

    /**
     * The members to compare with: the typed members when the model has them, otherwise the plain [values] read as
     * IRIs ([iriValued]) or as literals without a type of their own; null when there is no `sh:in`.
     *
     * An **empty** list is not "no `sh:in`": it is an `sh:in` that no value satisfies (`sh:in ()`, or the conjunction
     * of an inherited and a restated list without a common member), and it is returned as an empty list so that the
     * generated check rejects every value.
     */
    fun members(typed: List<ShaclInValue>?, values: List<String>?, iriValued: Boolean): List<ShaclInValue>? = when {
        !typed.isNullOrEmpty() -> typed
        !values.isNullOrEmpty() -> values.map { ShaclInValue(value = it, isIri = iriValued) }
        typed != null || values != null -> emptyList()
        else -> null
    }

    /**
     * Boolean expression that is true when the RDF term expression [value] is one of [members]; `false` when there
     * are no members.
     *
     * @param propertyDatatype the property's `sh:datatype`: the datatype of literal members that carry none. A
     *   literal member without any datatype information is compared by lexical form only.
     */
    fun isMember(value: String, members: List<ShaclInValue>, propertyDatatype: String?): CodeBlock =
        if (members.isEmpty()) CodeBlock.of("false") else members.map { matches(value, it, propertyDatatype) }.joinToCode(" || ")

    /** Whether [a] and [b] are the same RDF term: language tags are compared ignoring case (BCP 47). */
    fun sameMember(a: ShaclInValue, b: ShaclInValue): Boolean =
        a.value == b.value &&
            a.isIri == b.isIri &&
            a.datatype == b.datatype &&
            a.language.equals(b.language, ignoreCase = true) &&
            a.direction == b.direction

    private fun matches(value: String, member: ShaclInValue, propertyDatatype: String?): CodeBlock {
        if (member.isIri) return CodeBlock.of("%L == %T(%S)", value, iriClass, member.value)
        if (member.language != null) {
            val dir = member.direction
            return if (dir == null) {
                CodeBlock.of("%L == %T(%S, %S)", value, langStringClass, member.value, member.language)
            } else {
                CodeBlock.of("%L == %T(%S, %S, %T.%N)", value, langStringClass, member.value, member.language, directionClass, dir.name)
            }
        }
        val datatype = (member.datatype ?: propertyDatatype)?.takeIf { it != RDF_LANG_STRING && it != RDF_DIR_LANG_STRING }
        return if (datatype != null) {
            // A language-tagged literal has the datatype rdf:langString / rdf:dirLangString, so it never equals a typed member.
            CodeBlock.of("(%L is %T && %L.lexical == %S && %L.datatype.value == %S)", value, literalClass, value, member.value, value, datatype)
        } else {
            CodeBlock.of("(%L is %T && %L.lexical == %S)", value, literalClass, value, member.value)
        }
    }
}
