// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.internal.codegen

import com.geoknoesis.kastor.gen.processor.api.model.DslGenerationOptions
import com.geoknoesis.kastor.gen.processor.api.model.EnumMemberKind
import com.geoknoesis.kastor.gen.processor.api.model.PropertyBuilderModel
import com.geoknoesis.kastor.gen.processor.internal.utils.CodegenConstants
import com.geoknoesis.kastor.gen.processor.internal.utils.ShaclPatterns
import com.geoknoesis.kastor.gen.processor.internal.utils.kdocText
import com.google.devtools.ksp.processing.KSPLogger
import com.squareup.kotlinpoet.*
import com.squareup.kotlinpoet.KModifier.*

/**
 * Generator for property setter methods in builder classes using KotlinPoet.
 * Uses strategy pattern for type-specific method generation.
 */
internal class PropertyMethodGenerator(
    private val logger: KSPLogger
) {

    /**
     * Generates property methods for a builder class.
     */
    fun generatePropertyMethods(
        property: PropertyBuilderModel,
        options: DslGenerationOptions
    ): List<FunSpec> {
        val propertyIri = CodegenConstants.iriConstant(property.propertyIri)
        // Enum-typed properties take a dedicated type-safe path before the generic strategy dispatch.
        if (property.enumName != null && property.enumMemberKind != null) {
            return PropertyTypeStrategy.EnumStrategy.generateMethods(property, propertyIri, options)
        }
        if (property.isIriValued) {
            return PropertyTypeStrategy.IriStrategy.generateMethods(property, propertyIri, options)
        }
        val strategy = PropertyTypeStrategy.from(property.kotlinType)
        return strategy.generateMethods(property, propertyIri, options)
    }
}

private val LITERAL = ClassName(CodegenConstants.RDF_PACKAGE, "Literal")
private val IRI = ClassName(CodegenConstants.RDF_PACKAGE, "Iri")
private val BLANK_NODE = ClassName(CodegenConstants.RDF_PACKAGE, "BlankNode")
private val RDF_RESOURCE = ClassName(CodegenConstants.RDF_PACKAGE, "RdfResource")
private val RDF_TERM = ClassName(CodegenConstants.RDF_PACKAGE, "RdfTerm")
private val XSD = ClassName(CodegenConstants.VOCAB_PACKAGE, "XSD")
private val XSD_LITERALS = ClassName(CodegenConstants.RUNTIME_PACKAGE, "XsdLiterals")
private const val SH_BLANK_NODE = "http://www.w3.org/ns/shacl#BlankNode"
private const val SH_BLANK_NODE_OR_IRI = "http://www.w3.org/ns/shacl#BlankNodeOrIRI"

/**
 * Strategy for generating property methods based on type.
 *
 * `sh:pattern` checks reference a file-level lazily compiled constant named by the pattern; the enclosing DSL
 * file (see [InstanceDslGenerator]) declares it.
 */
public sealed class PropertyTypeStrategy {
    public abstract fun generateMethods(
        property: PropertyBuilderModel,
        propertyIri: CodeBlock,
        options: DslGenerationOptions
    ): List<FunSpec>

    public object StringStrategy : PropertyTypeStrategy() {
        override fun generateMethods(
            property: PropertyBuilderModel,
            propertyIri: CodeBlock,
            options: DslGenerationOptions
        ): List<FunSpec> {
            val methods = mutableListOf<FunSpec>()
            val langTags = options.output.supportLanguageTags

            val termExpr = buildStringTerm(property, langTags)
            val functionBuilder = FunSpec.builder(property.propertyName)
                .addKdoc("%L", buildKdoc(property))
                .addParameter("value", String::class)
            if (langTags) addLanguageParameters(functionBuilder)
            functionBuilder.addStatement("val literal: %T = %L", RDF_TERM, termExpr)
            addImmediateValidation(functionBuilder, property, "value", STRING, "literal")
            replaceIfSingle(functionBuilder, property, propertyIri)
            functionBuilder.addStatement("graph.addTriple(resource, %L, literal)", propertyIri)
            methods.add(functionBuilder.build())

            // Add list variant if property is a list
            if (property.isList) {
                val listBuilder = FunSpec.builder(property.propertyName)
                    .addKdoc("%L", buildKdoc(property))
                    .addParameter("values", String::class, VARARG)
                if (langTags) addLanguageParameters(listBuilder)
                listBuilder.beginControlFlow("values.forEach { value ->")
                listBuilder.addStatement("val literal: %T = %L", RDF_TERM, termExpr)
                addImmediateValidation(listBuilder, property, "value", STRING, "literal")
                listBuilder.addStatement("graph.addTriple(resource, %L, literal)", propertyIri)
                listBuilder.endControlFlow()
                methods.add(listBuilder.build())
            }

            return methods
        }

        private fun addLanguageParameters(builder: FunSpec.Builder) {
            builder.addParameter(
                ParameterSpec.builder("lang", String::class.asTypeName().copy(nullable = true))
                    .defaultValue(CodeBlock.of("null"))
                    .build()
            )
            // RDF 1.2: an optional base direction. When supplied, the
            // resulting literal carries the rdf:dirLangString datatype.
            builder.addParameter(
                ParameterSpec.builder("direction", ClassName(CodegenConstants.RDF_PACKAGE, "Direction").copy(nullable = true))
                    .defaultValue(CodeBlock.of("null"))
                    .build()
            )
        }

        private fun buildStringTerm(property: PropertyBuilderModel, langTags: Boolean): CodeBlock {
            val typed = typedLiteral(property, CodeBlock.of("value")) ?: CodeBlock.of("%T(value, %T.string)", LITERAL, XSD)
            return if (langTags) {
                CodeBlock.of(
                    "if (lang != null) %T(value, lang, direction) else %L",
                    ClassName(CodegenConstants.RDF_PACKAGE, "LangString"), typed,
                )
            } else {
                typed
            }
        }
    }

    public object IntStrategy : PropertyTypeStrategy() {
        override fun generateMethods(property: PropertyBuilderModel, propertyIri: CodeBlock, options: DslGenerationOptions): List<FunSpec> =
            valueMethods(property, propertyIri, Int::class.asTypeName(), CodeBlock.of("%T(value.toString(), %T.integer)", LITERAL, XSD))
    }

    public object DoubleStrategy : PropertyTypeStrategy() {
        override fun generateMethods(property: PropertyBuilderModel, propertyIri: CodeBlock, options: DslGenerationOptions): List<FunSpec> =
            valueMethods(property, propertyIri, Double::class.asTypeName(), CodeBlock.of("%T.encode(value, %T.double)", XSD_LITERALS, XSD))
    }

    public object BooleanStrategy : PropertyTypeStrategy() {
        override fun generateMethods(property: PropertyBuilderModel, propertyIri: CodeBlock, options: DslGenerationOptions): List<FunSpec> =
            valueMethods(property, propertyIri, Boolean::class.asTypeName(), CodeBlock.of("%T(value.toString(), %T.boolean)", LITERAL, XSD))
    }

    /**
     * Strategy for any other literal type (Long, Float, BigInteger, BigDecimal, LocalDate, LangString, …):
     * the setter takes the Kotlin type and writes it with the property's declared datatype.
     */
    public object TypedLiteralStrategy : PropertyTypeStrategy() {
        override fun generateMethods(property: PropertyBuilderModel, propertyIri: CodeBlock, options: DslGenerationOptions): List<FunSpec> {
            val element = elementType(property.kotlinType)
            val fallback = CodeBlock.of("%T.encode(value, %T.string)", XSD_LITERALS, XSD)
            return valueMethods(property, propertyIri, element, fallback)
        }
    }

    /**
     * Strategy for IRI/resource-valued properties (`sh:class`, `sh:nodeKind sh:IRI`, `sh:BlankNodeOrIRI`, `sh:BlankNode`).
     * `sh:BlankNode` / `sh:BlankNodeOrIRI` expose `RdfResource` setters (with a scalar `String` overload for
     * `BlankNodeOrIRI`), and all setters run immediate constraint validation.
     */
    public object IriStrategy : PropertyTypeStrategy() {
        override fun generateMethods(property: PropertyBuilderModel, propertyIri: CodeBlock, options: DslGenerationOptions): List<FunSpec> {
            val methods = mutableListOf<FunSpec>()
            val isBlankNodeOnly = property.constraints.nodeKind == SH_BLANK_NODE
            val isResource = elementType(property.kotlinType) == RDF_RESOURCE ||
                isBlankNodeOnly ||
                property.constraints.nodeKind == SH_BLANK_NODE_OR_IRI
            if (isResource) {
                methods += resourceScalarSetter(property, propertyIri, isBlankNodeOnly)
                if (property.isList) methods += resourceListSetter(property, propertyIri, isBlankNodeOnly)
                if (!isBlankNodeOnly) methods += iriScalarSetter(property, propertyIri)
            } else {
                methods += iriScalarSetter(property, propertyIri)
                if (property.isList) methods += iriListSetter(property, propertyIri)
            }
            return methods
        }

        private fun iriScalarSetter(property: PropertyBuilderModel, propertyIri: CodeBlock): FunSpec {
            val builder = FunSpec.builder(property.propertyName)
                .addKdoc("%L", buildKdoc(property))
                .addParameter("value", String::class)
                .addStatement("val term: %T = %T(value)", RDF_TERM, IRI)
            addImmediateValidation(builder, property, "value", STRING, "term")
            replaceIfSingle(builder, property, propertyIri)
            builder.addStatement("graph.addTriple(resource, %L, term)", propertyIri)
            return builder.build()
        }

        private fun iriListSetter(property: PropertyBuilderModel, propertyIri: CodeBlock): FunSpec {
            val builder = FunSpec.builder(property.propertyName)
                .addKdoc("%L", buildKdoc(property))
                .addParameter("values", String::class, VARARG)
                .beginControlFlow("values.forEach { value ->")
                .addStatement("val term: %T = %T(value)", RDF_TERM, IRI)
            addImmediateValidation(builder, property, "value", STRING, "term")
            builder.addStatement("graph.addTriple(resource, %L, term)", propertyIri)
                .endControlFlow()
            return builder.build()
        }

        private fun resourceScalarSetter(property: PropertyBuilderModel, propertyIri: CodeBlock, isBlankNodeOnly: Boolean): FunSpec {
            val builder = FunSpec.builder(property.propertyName)
                .addKdoc("%L", buildKdoc(property))
                .addParameter("value", RDF_RESOURCE)
            if (isBlankNodeOnly) {
                builder.addStatement("require(value is %T) { %S }", BLANK_NODE, "${property.propertyName} must be a BlankNode")
            }
            builder.addStatement("val term: %T = value", RDF_TERM)
            addImmediateValidation(builder, property, "value", RDF_RESOURCE, "term")
            replaceIfSingle(builder, property, propertyIri)
            builder.addStatement("graph.addTriple(resource, %L, term)", propertyIri)
            return builder.build()
        }

        private fun resourceListSetter(property: PropertyBuilderModel, propertyIri: CodeBlock, isBlankNodeOnly: Boolean): FunSpec {
            val builder = FunSpec.builder(property.propertyName)
                .addKdoc("%L", buildKdoc(property))
                .addParameter("values", RDF_RESOURCE, VARARG)
                .beginControlFlow("values.forEach { value ->")
            if (isBlankNodeOnly) {
                builder.addStatement("require(value is %T) { %S }", BLANK_NODE, "${property.propertyName} must be a BlankNode")
            }
            builder.addStatement("val term: %T = value", RDF_TERM)
            addImmediateValidation(builder, property, "value", RDF_RESOURCE, "term")
            builder.addStatement("graph.addTriple(resource, %L, term)", propertyIri)
                .endControlFlow()
            return builder.build()
        }
    }

    /**
     * Strategy for enum-typed properties.
     *
     * IRI-membered enums: setter writes `graph.addTriple(resource, pred, value.iri)`.
     * LITERAL-membered enums: setter writes `graph.addTriple(resource, pred, Literal(value.code, XSD.string))`.
     * List variants use vararg + forEach.
     *
     * The property's [PropertyBuilderModel.enumName] supplies the Kotlin parameter type and
     * [PropertyBuilderModel.enumMemberKind] selects between .iri and .code.
     */
    public object EnumStrategy : PropertyTypeStrategy() {
        override fun generateMethods(
            property: PropertyBuilderModel,
            propertyIri: CodeBlock,
            options: DslGenerationOptions
        ): List<FunSpec> {
            val enumName = requireNotNull(property.enumName) { "EnumStrategy requires enumName" }
            val memberKind = requireNotNull(property.enumMemberKind) { "EnumStrategy requires enumMemberKind" }
            // InstanceDslGenerator passes "<package>.<EnumName>" for a top-level generated enum; a simple name is taken
            // as-is. Split at the last dot rather than ClassName.bestGuess, which reads a package segment that starts
            // with an upper-case letter (e.g. `com.Acme.model`) as a class name.
            val enumType = if ('.' in enumName) {
                ClassName(enumName.substringBeforeLast('.'), enumName.substringAfterLast('.'))
            } else {
                ClassName("", enumName)
            }
            val methods = mutableListOf<FunSpec>()

            fun term(v: String) = when (memberKind) {
                EnumMemberKind.IRI -> CodeBlock.of("%L.iri", v)
                EnumMemberKind.LITERAL ->
                    typedLiteral(property, CodeBlock.of("%L.code", v)) ?: CodeBlock.of("%T(%L.code, %T.string)", LITERAL, v, XSD)
            }

            // Scalar setter
            methods.add(
                FunSpec.builder(property.propertyName)
                    .addKdoc("%L", buildKdoc(property))
                    .addParameter("value", enumType)
                    .also { replaceIfSingle(it, property, propertyIri) }
                    .addStatement("graph.addTriple(resource, %L, %L)", propertyIri, term("value"))
                    .build()
            )

            // List (vararg) setter when the property can hold multiple values
            if (property.isList) {
                methods.add(
                    FunSpec.builder(property.propertyName)
                        .addKdoc("%L", buildKdoc(property))
                        .addParameter("values", enumType, VARARG)
                        .beginControlFlow("values.forEach")
                        .addStatement("graph.addTriple(resource, %L, %L)", propertyIri, term("it"))
                        .endControlFlow()
                        .build()
                )
            }

            return methods
        }
    }

    public companion object {
        public fun from(type: TypeName): PropertyTypeStrategy {
            return when (elementType(type)) {
                STRING -> StringStrategy
                Int::class.asTypeName() -> IntStrategy
                Double::class.asTypeName() -> DoubleStrategy
                Boolean::class.asTypeName() -> BooleanStrategy
                else -> if (elementType(type) is ClassName) TypedLiteralStrategy else StringStrategy
            }
        }
    }
}

private val STRING = String::class.asTypeName()

/** Element type of `T`, `T?` or `List<T>` (non-null). */
private fun elementType(type: TypeName): TypeName {
    val base = if (type is ParameterizedTypeName && type.rawType.simpleName == "List") type.typeArguments.first() else type
    return base.copy(nullable = false)
}

/** `XsdLiterals.encode(value, Iri("<datatype>"))` when the property declares a datatype. */
private fun typedLiteral(property: PropertyBuilderModel, valueExpr: CodeBlock): CodeBlock? =
    property.datatype?.let { CodeBlock.of("%T.encode(%L, %T(%S))", XSD_LITERALS, valueExpr, IRI, it) }

/** Scalar setter (+ vararg setter for lists) for a non-String literal type. */
private fun valueMethods(
    property: PropertyBuilderModel,
    propertyIri: CodeBlock,
    valueType: TypeName,
    untypedWrite: CodeBlock,
): List<FunSpec> {
    val write = typedLiteral(property, CodeBlock.of("value")) ?: untypedWrite
    return if (property.isList) {
        val builder = FunSpec.builder(property.propertyName)
            .addKdoc("%L", buildKdoc(property))
            .addParameter("values", valueType, VARARG)
            .beginControlFlow("values.forEach { value ->")
            .addStatement("val term: %T = %L", RDF_TERM, write)
        addImmediateValidation(builder, property, "value", valueType, "term")
        builder.addStatement("graph.addTriple(resource, %L, term)", propertyIri)
        builder.endControlFlow()
        listOf(builder.build())
    } else {
        val builder = FunSpec.builder(property.propertyName)
            .addKdoc("%L", buildKdoc(property))
            .addParameter("value", valueType)
            .addStatement("val term: %T = %L", RDF_TERM, write)
        addImmediateValidation(builder, property, "value", valueType, "term")
        replaceIfSingle(builder, property, propertyIri)
        builder.addStatement("graph.addTriple(resource, %L, term)", propertyIri)
        listOf(builder.build())
    }
}

/**
 * The setter of a single-valued property (`sh:maxCount` 0 or 1) replaces its value: it removes the values the
 * resource already has before it writes the new one. A multi-valued property's setters add values.
 */
private fun replaceIfSingle(builder: FunSpec.Builder, property: PropertyBuilderModel, propertyIri: CodeBlock) {
    if (!property.isList) builder.addStatement("graph.removeTriples(graph.find(resource, %L))", propertyIri)
}

// Shared helper functions
private fun buildKdoc(property: PropertyBuilderModel): String {
    return kdocText(buildString {
        append(if (property.isList) "Add values to ${property.propertyName}." else "Set ${property.propertyName}, replacing its value.")
        if (property.isRequired) {
            append("\nRequired property.")
        }
        if (property.constraints.minLength != null) {
            append("\nMin length: ${property.constraints.minLength}")
        }
        property.constraints.patterns.forEach { append("\nPattern: ${it.pattern}") }
    })
}

/**
 * Emits `require(...)` checks for the SHACL constraints that can be evaluated on the setter argument.
 * Checks are datatype-aware: length/pattern checks for text and IRI strings (blank nodes fail per SHACL 4.4),
 * numeric bounds for numeric types (BigInteger/BigDecimal compare exactly), and `sh:in` via [ShaclInCode] on the
 * constructed RDF term [termVar]. Constraints that do not apply to [valueType] are left to `validate()` / SHACL
 * validation, and so is `sh:hasValue`: it requires a value to be **among** the values of the property, which says
 * nothing about any single value handed to a setter.
 */
private fun addImmediateValidation(
    functionBuilder: FunSpec.Builder,
    property: PropertyBuilderModel,
    valueVar: String,
    valueType: TypeName,
    termVar: String,
) {
    val c = property.constraints
    val name = property.propertyName
    emitImmediateTextChecks(functionBuilder, c, name, valueVar, valueType)

    val inMembers = ShaclInCode.members(c.inValuesTyped, c.inValues, iriValued = property.isIriValued)
    inMembers?.let { members ->
        if (members.isEmpty()) {
            // sh:in without members (e.g. inherited and restated lists without a common member): nothing is allowed.
            functionBuilder.addStatement("require(false) { %S }", "$name has an sh:in without members: no value is allowed")
        } else {
            functionBuilder.addStatement(
                "require(%L) { %S }",
                ShaclInCode.isMember(termVar, members, property.datatype),
                "$name must be one of: ${members.joinToString { it.value }}",
            )
        }
    }

    // Encode the value and retain the bound's datatype so both operands determine numeric promotion.
    val numericDatatype: String? = when (valueType) {
        Int::class.asTypeName(), Long::class.asTypeName(), ClassName("java.math", "BigInteger") -> "integer"
        ClassName("java.math", "BigDecimal") -> "decimal"
        Float::class.asTypeName() -> "float"
        Double::class.asTypeName() -> "double"
        else -> null
    }
    if (numericDatatype != null) {
        c.numericBounds.forEach { bound ->
            val lexical = bound.value.toPlainString()
            functionBuilder.addStatement(
                "require(%T.compareNumeric(%T.encode(%L, %T(%S)), %S, %T(%S)).let { it != null && it %L 0 }) { %S }",
                XSD_LITERALS, XSD_LITERALS, valueVar, IRI, "http://www.w3.org/2001/XMLSchema#$numericDatatype",
                lexical, IRI, bound.datatype, bound.kind.operator,
                "$name must be ${bound.kind.operator} $lexical",
            )
        }
    }
}

private fun emitImmediateTextChecks(
    functionBuilder: FunSpec.Builder,
    c: com.geoknoesis.kastor.gen.processor.api.model.PropertyConstraints,
    name: String,
    valueVar: String,
    valueType: TypeName,
) {
    if (c.minLength == null && c.maxLength == null && c.patterns.isEmpty()) return
    if (valueType == RDF_RESOURCE) {
        c.minLength?.let {
            functionBuilder.addStatement(
                "require(%L is %T && %L.value.codePointCount(0, %L.value.length) >= %L) { %S }",
                valueVar, IRI, valueVar, valueVar, it, "$name must have minLength >= $it",
            )
        }
        c.maxLength?.let {
            functionBuilder.addStatement(
                "require(%L is %T && %L.value.codePointCount(0, %L.value.length) <= %L) { %S }",
                valueVar, IRI, valueVar, valueVar, it, "$name must have maxLength <= $it",
            )
        }
        c.patterns.forEach { (pattern, flags) ->
            functionBuilder.addStatement(
                "require(%L is %T && %N.containsMatchIn(%L.value)) { %S }",
                valueVar, IRI, ShaclPatterns.constantName(pattern, flags), valueVar, "$name must match pattern: $pattern",
            )
        }
        return
    }
    val langString = ClassName(CodegenConstants.RDF_PACKAGE, "LangString")
    val text: CodeBlock = when (valueType) {
        STRING -> CodeBlock.of("%L", valueVar)
        langString -> CodeBlock.of("%L.lexical", valueVar)
        else -> return
    }
    c.minLength?.let {
        functionBuilder.addStatement("require(%L.let { it.codePointCount(0, it.length) } >= %L) { %S }", text, it, "$name must have minLength >= $it")
    }
    c.maxLength?.let {
        functionBuilder.addStatement("require(%L.let { it.codePointCount(0, it.length) } <= %L) { %S }", text, it, "$name must have maxLength <= $it")
    }
    c.patterns.forEach { (pattern, flags) ->
        functionBuilder.addStatement(
            "require(%N.containsMatchIn(%L)) { %S }", ShaclPatterns.constantName(pattern, flags), text, "$name must match pattern: $pattern"
        )
    }
}
