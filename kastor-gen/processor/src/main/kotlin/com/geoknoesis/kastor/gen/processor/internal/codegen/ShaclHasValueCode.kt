// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.internal.codegen

import com.geoknoesis.kastor.gen.processor.api.exceptions.InvalidConfigurationException
import com.geoknoesis.kastor.gen.processor.internal.utils.CodegenConstants
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.LangString
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.RdfTerm
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock

/** Shared KotlinPoet helpers for `sh:hasValue` checks in DSL validation and embedded wrapper validation. */
internal object ShaclHasValueCode {
    private val iriClass = ClassName(CodegenConstants.RDF_PACKAGE, "Iri")
    private val literalClass = ClassName(CodegenConstants.RDF_PACKAGE, "Literal")
    private val langStringClass = ClassName(CodegenConstants.RDF_PACKAGE, "LangString")
    private val directionClass = ClassName(CodegenConstants.RDF_PACKAGE, "Direction")

    fun requiredText(term: RdfTerm): String = when (term) {
        is Iri -> term.value
        is Literal -> term.lexical
        else -> term.toString()
    }

    fun requiredTerm(term: RdfTerm, path: String): CodeBlock = when (term) {
        is Iri -> CodeBlock.of("%T(%S)", iriClass, term.value)
        is LangString -> {
            val direction = term.direction
            if (direction == null) CodeBlock.of("%T(%S, %S)", langStringClass, term.lexical, term.lang)
            else CodeBlock.of("%T(%S, %S, %T.%N)", langStringClass, term.lexical, term.lang, directionClass, direction.name)
        }
        is Literal -> CodeBlock.of("%T(%S, %T(%S))", literalClass, term.lexical, iriClass, term.datatype.value)
        else -> throw InvalidConfigurationException(
            config = "sh:hasValue",
            reason = "<$path> requires an IRI or literal constant for generated validation",
        )
    }
}
