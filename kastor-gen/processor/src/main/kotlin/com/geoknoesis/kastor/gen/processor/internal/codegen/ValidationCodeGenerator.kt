// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.internal.codegen

import com.geoknoesis.kastor.gen.processor.api.model.ClassBuilderModel
import com.geoknoesis.kastor.gen.processor.api.model.PropertyBuilderModel
import com.geoknoesis.kastor.gen.processor.internal.utils.CodegenConstants
import com.geoknoesis.kastor.gen.processor.internal.utils.ShaclPatterns
import com.geoknoesis.kastor.gen.processor.internal.utils.kdocText
import com.google.devtools.ksp.processing.KSPLogger
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.FunSpec

/**
 * Generator for validation methods in builder classes using KotlinPoet.
 *
 * Every ontology-derived value (IRIs, patterns, `sh:in` members, names in messages) is passed as a
 * KotlinPoet argument (`%S`, `%N`) so quotes, `$` and `%` can never break or inject into generated code.
 * Emits structured [com.geoknoesis.kastor.gen.runtime.ShaclViolation] instances inside `ValidationException`.
 */
internal class ValidationCodeGenerator(
    @Suppress("UNUSED_PARAMETER") private val logger: KSPLogger,
) {

    private val literalClass = ClassName(CodegenConstants.RDF_PACKAGE, "Literal")
    private val iriClass = ClassName(CodegenConstants.RDF_PACKAGE, "Iri")
    private val tripleClass = ClassName(CodegenConstants.RDF_PACKAGE, "RdfTriple")
    private val xsdLiterals = ClassName(CodegenConstants.RUNTIME_PACKAGE, "XsdLiterals")
    private val graphOps = ClassName(CodegenConstants.RUNTIME_PACKAGE, "KastorGraphOps")
    private val violationClass = ClassName(CodegenConstants.RUNTIME_PACKAGE, "ShaclViolation")
    private val validationExceptionClass = ClassName(CodegenConstants.RUNTIME_PACKAGE, "ValidationException")
    private val shaclVocab = ClassName(CodegenConstants.VOCAB_PACKAGE, "SHACL")

    /** Generates a `validate()` method for a builder class. */
    fun generateValidationMethod(classBuilder: ClassBuilderModel): FunSpec {
        val shapeIri = classBuilder.shapeIri ?: classBuilder.classIri
        val functionBuilder = FunSpec.builder("validate")
            .addKdoc("%L", kdocText("Validate the ${classBuilder.className.lowercase()} against SHACL constraints."))
            .addStatement("val violations = mutableListOf<%T>()", violationClass)

        val sortedProps = classBuilder.properties.sortedBy { it.propertyIri }
        sortedProps.forEach { property -> addCountChecks(functionBuilder, shapeIri, property) }
        sortedProps.forEach { property ->
            addHasValueChecks(functionBuilder, shapeIri, property)
            addTypeAndNodeKindChecks(functionBuilder, shapeIri, property)
            addStringChecks(functionBuilder, shapeIri, property)
            addInAndNumericChecks(functionBuilder, shapeIri, property)
        }

        functionBuilder.beginControlFlow("if (violations.isNotEmpty())")
        functionBuilder.addStatement(
            "throw %T(%S + resource + %S + violations.joinToString(%S) { it.message }, violations.toList())",
            validationExceptionClass,
            "${classBuilder.className} ",
            " validation failed: ",
            ", ",
        )
        functionBuilder.endControlFlow()

        return functionBuilder.build()
    }

    private fun addViolation(
        fn: FunSpec.Builder,
        shapeIri: String,
        constraintTerm: String,
        propertyIri: String,
        message: String,
        actualValue: CodeBlock? = null,
    ) {
        val block = CodeBlock.builder()
            .add("violations.add(%T(\n", violationClass).indent()
            .add("focusNode = resource,\n")
            .add("shapeIri = %T(%S),\n", iriClass, shapeIri)
            .add("constraintIri = %T.%N,\n", shaclVocab, constraintTerm)
            .add("path = %T(%S),\n", iriClass, propertyIri)
            .apply { if (actualValue != null) add("actualValue = %L,\n", actualValue) }
            .add("message = %S,\n", message)
            .unindent().add("))")
            .build()
        fn.addStatement("%L", block)
    }

    /** `sh:minCount` (or "required" when the model has no count) and `sh:maxCount` of [property]. */
    private fun addCountChecks(fn: FunSpec.Builder, shapeIri: String, property: PropertyBuilderModel) {
        val c = property.constraints
        val min = c.minCount?.takeIf { it > 0 } ?: if (property.isRequired) 1 else null
        val max = c.maxCount
        if (min == null && max == null) return
        val name = property.propertyName
        val count = "${name}Count"
        fn.addComment("Check %L cardinality", name)
        fn.addStatement("val %N = graph.find(resource, %L).size", count, CodegenConstants.iriConstant(property.propertyIri))
        if (min != null) {
            fn.beginControlFlow("if (%N < %L)", count, min)
            val message = if (min == 1) "$name is required (minCount=1)" else "$name requires at least $min values (minCount=$min)"
            addViolation(fn, shapeIri, "minCount", property.propertyIri, message)
            fn.endControlFlow()
        }
        if (max != null) {
            fn.beginControlFlow("if (%N > %L)", count, max)
            val plural = if (max == 1) "value" else "values"
            addViolation(fn, shapeIri, "maxCount", property.propertyIri, "$name allows at most $max $plural (maxCount=$max)")
            fn.endControlFlow()
        }
    }

    private fun addHasValueChecks(fn: FunSpec.Builder, shapeIri: String, property: PropertyBuilderModel) {
        val iri = CodegenConstants.iriConstant(property.propertyIri)
        val c = property.constraints
        val name = property.propertyName
        val exactTerms = c.hasValueTerms
        exactTerms.forEach { required ->
            val term = ShaclHasValueCode.requiredTerm(required, property.propertyIri)
            fn.beginControlFlow("if (!graph.hasTriple(%T(resource, %L, %L)))", tripleClass, iri, term)
            addViolation(fn, shapeIri, "hasValue", property.propertyIri, "$name must have the value: ${ShaclHasValueCode.requiredText(required)} (RDF term $required)")
            fn.endControlFlow()
        }
        val exactText = exactTerms.map(ShaclHasValueCode::requiredText).toSet()
        c.hasValues.filterNot { it in exactText }.forEach { required ->
            fn.addComment("Check %L sh:hasValue", name)
            fn.beginControlFlow(
                "if (graph.find(resource, %L).none { triple -> when (val obj = triple.obj) { is %T -> obj.lexical == %S; is %T -> obj.value == %S; else -> false } })",
                iri, literalClass, required, iriClass, required,
            )
            addViolation(fn, shapeIri, "hasValue", property.propertyIri, "$name must have the value: $required")
            fn.endControlFlow()
        }
    }

    private fun addTypeAndNodeKindChecks(fn: FunSpec.Builder, shapeIri: String, property: PropertyBuilderModel) {
        val iri = CodegenConstants.iriConstant(property.propertyIri)
        val c = property.constraints
        val name = property.propertyName

        c.datatype?.let { datatype ->
            fn.addComment("Validate %L sh:datatype", name)
            fn.beginControlFlow("graph.find(resource, %L).forEach { triple ->", iri)
            fn.beginControlFlow("if (!%T.hasDatatype(triple.obj, %T(%S)))", xsdLiterals, iriClass, datatype)
            addViolation(fn, shapeIri, "datatype", property.propertyIri, "$name must have datatype <$datatype>", CodeBlock.of("triple.obj"))
            fn.endControlFlow()
            fn.endControlFlow()
        }

        if (c.nodeKindUnsatisfiable) {
            fn.addComment("%L: the sh:nodeKind constraints that apply have no node kind in common", name)
            fn.beginControlFlow("graph.find(resource, %L).forEach { triple ->", iri)
            addViolation(fn, shapeIri, "nodeKind", property.propertyIri, "$name: no value satisfies the sh:nodeKind constraints that apply", CodeBlock.of("triple.obj"))
            fn.endControlFlow()
        } else {
            c.nodeKind?.let { nodeKind ->
                fn.addComment("Validate %L sh:nodeKind", name)
                fn.beginControlFlow("graph.find(resource, %L).forEach { triple ->", iri)
                fn.beginControlFlow("if (!%T.hasNodeKind(triple.obj, %T(%S)))", graphOps, iriClass, nodeKind)
                addViolation(fn, shapeIri, "nodeKind", property.propertyIri, "$name must have nodeKind <$nodeKind>", CodeBlock.of("triple.obj"))
                fn.endControlFlow()
                fn.endControlFlow()
            }
        }
    }

    private fun addStringChecks(fn: FunSpec.Builder, shapeIri: String, property: PropertyBuilderModel) {
        val c = property.constraints
        if (c.minLength == null && c.maxLength == null && c.patterns.isEmpty()) return
        val iri = CodegenConstants.iriConstant(property.propertyIri)
        val name = property.propertyName
        fn.addComment("Validate %L constraints", name)
        fn.beginControlFlow("graph.find(resource, %L).forEach { triple ->", iri)
        fn.addStatement(
            "val value: String? = when (val obj = triple.obj) { is %T -> obj.lexical; is %T -> obj.value; else -> null }",
            literalClass, iriClass,
        )
        c.minLength?.let {
            fn.beginControlFlow("if (value == null || value.codePointCount(0, value.length) < %L)", it)
            addViolation(fn, shapeIri, "minLength", property.propertyIri, "$name must have minLength >= $it", CodeBlock.of("triple.obj"))
            fn.endControlFlow()
        }
        c.maxLength?.let {
            fn.beginControlFlow("if (value == null || value.codePointCount(0, value.length) > %L)", it)
            addViolation(fn, shapeIri, "maxLength", property.propertyIri, "$name must have maxLength <= $it", CodeBlock.of("triple.obj"))
            fn.endControlFlow()
        }
        c.patterns.forEach { (pattern, flags) ->
            fn.beginControlFlow("if (value == null || !%N.containsMatchIn(value))", ShaclPatterns.constantName(pattern, flags))
            addViolation(fn, shapeIri, "pattern", property.propertyIri, "$name must match pattern: $pattern", CodeBlock.of("triple.obj"))
            fn.endControlFlow()
        }
        fn.endControlFlow()
    }

    private fun addInAndNumericChecks(fn: FunSpec.Builder, shapeIri: String, property: PropertyBuilderModel) {
        val iri = CodegenConstants.iriConstant(property.propertyIri)
        val c = property.constraints
        val name = property.propertyName

        val inMembers = ShaclInCode.members(c.inValuesTyped, c.inValues, iriValued = property.isIriValued)
        inMembers?.let { members ->
            fn.addComment("Validate %L sh:in", name)
            fn.beginControlFlow("graph.find(resource, %L).forEach { triple ->", iri)
            fn.addStatement("val value = triple.obj")
            fn.beginControlFlow("if (!(%L))", ShaclInCode.isMember("value", members, property.datatype))
            addViolation(
                fn, shapeIri, "in", property.propertyIri,
                if (members.isEmpty()) "$name has an sh:in without members: no value is allowed"
                else "$name must be one of: ${members.joinToString { it.value }}",
                CodeBlock.of("triple.obj"),
            )
            fn.endControlFlow()
            fn.endControlFlow()
        }

        if (c.numericBounds.isNotEmpty()) {
            fn.addComment("Validate %L numeric constraints", name)
            fn.beginControlFlow("graph.find(resource, %L).forEach { triple ->", iri)
            c.numericBounds.forEach { bound ->
                val lexical = bound.value.toPlainString()
                fn.beginControlFlow(
                    "if (%T.compareNumeric(triple.obj, %S, %T(%S)).let { it == null || it %L 0 })",
                    xsdLiterals, lexical, iriClass, bound.datatype, bound.kind.violationOperator,
                )
                addViolation(fn, shapeIri, bound.kind.shaclName, property.propertyIri, "$name must be ${bound.kind.operator} $lexical", CodeBlock.of("triple.obj"))
                fn.endControlFlow()
            }
            fn.endControlFlow()
        }
    }
}
