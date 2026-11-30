// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.internal.utils

import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock

/**
 * Centralized constants for code generation.
 * Eliminates magic strings throughout the codebase.
 */
internal object CodegenConstants {
    const val RDF_PACKAGE = "com.geoknoesis.kastor.rdf"
    const val RDF_PROVIDER_PACKAGE = "com.geoknoesis.kastor.rdf.provider"
    const val RUNTIME_PACKAGE = "com.geoknoesis.kastor.gen.runtime"
    const val VOCAB_PACKAGE = "com.geoknoesis.kastor.rdf.vocab"

    private val IRI_CLASS = ClassName(RDF_PACKAGE, "Iri")

    /**
     * Creates a CodeBlock for an IRI constant.
     * Uses vocabulary constant via `%T` if available, otherwise creates `%T(%S)` for `Iri`.
     */
    fun iriConstant(iri: String): CodeBlock {
        val constant = VocabularyMapper.getVocabularyConstant(iri)
        return if (constant != null) {
            val vocabName = constant.substringBefore('.')
            val memberName = constant.substringAfter('.').removeSurrounding("`")
            CodeBlock.of("%T.%N", ClassName(VOCAB_PACKAGE, vocabName), memberName)
        } else {
            CodeBlock.of("%T(%S)", IRI_CLASS, iri)
        }
    }
}


