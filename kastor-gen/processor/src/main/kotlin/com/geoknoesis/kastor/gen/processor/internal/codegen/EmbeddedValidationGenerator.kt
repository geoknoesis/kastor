// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.internal.codegen

import com.geoknoesis.kastor.gen.processor.api.exceptions.InvalidConfigurationException
import com.geoknoesis.kastor.gen.processor.api.model.OntologyModel
import com.geoknoesis.kastor.gen.processor.api.model.ShaclProperty
import com.geoknoesis.kastor.gen.processor.api.model.ShaclShape
import com.geoknoesis.kastor.gen.processor.internal.utils.CodegenConstants
import com.geoknoesis.kastor.gen.processor.internal.utils.EffectiveMember
import com.geoknoesis.kastor.gen.processor.internal.utils.KotlinPoetUtils
import com.geoknoesis.kastor.gen.processor.internal.utils.NamingUtils
import com.geoknoesis.kastor.gen.processor.internal.utils.ShaclPatterns
import com.geoknoesis.kastor.gen.processor.internal.utils.TypeMapper
import com.geoknoesis.kastor.gen.processor.internal.utils.ValueKind
import com.google.devtools.ksp.processing.KSPLogger
import com.squareup.kotlinpoet.AnnotationSpec
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.FunSpec
import com.squareup.kotlinpoet.KModifier
import com.squareup.kotlinpoet.ParameterSpec
import com.squareup.kotlinpoet.TypeSpec
import com.squareup.kotlinpoet.asTypeName
import com.squareup.kotlinpoet.joinToCode

/**
 * Generates embedded SHACL Core validation (`validate()` and companion `validateNode(graph, focus)`)
 * for RDF-backed wrappers produced by [OntologyWrapperGenerator].
 */
internal class EmbeddedValidationGenerator(
    private val logger: KSPLogger,
    private val model: OntologyModel,
    private val wrapperPackage: String,
    private val knownTypes: Set<String>?,
    private val strictEmbeddedValidation: Boolean = false,
) {
    private val runtime = CodegenConstants.RUNTIME_PACKAGE
    private val rdfPkg = CodegenConstants.RDF_PACKAGE
    private val iriClass = ClassName(rdfPkg, "Iri")
    private val rdfResourceClass = ClassName(rdfPkg, "RdfResource")
    private val rdfGraphClass = ClassName(rdfPkg, "RdfGraph")
    private val rdfTermClass = ClassName(rdfPkg, "RdfTerm")
    private val literalClass = ClassName(rdfPkg, "Literal")
    private val graphOps = ClassName(runtime, "KastorGraphOps")
    private val xsdLiterals = ClassName(runtime, "XsdLiterals")
    private val shaclCoreChecks = ClassName(runtime, "ShaclCoreChecks")
    private val violationClass = ClassName(runtime, "ShaclViolation")
    private val severityClass = ClassName(runtime, "ShaclSeverity")
    private val shaclCn = ClassName(CodegenConstants.VOCAB_PACKAGE, "SHACL")
    private val validationResultClass = ClassName(runtime, "ValidationResult")
    private val validationResultOk = ClassName(runtime, "ValidationResult", "Ok")
    private val validationResultViolations = ClassName(runtime, "ValidationResult", "Violations")

    private val wrappersByShapeIri: Map<String, ClassName> = model.shapes.associate { shape ->
        val wrapperName = "${NamingUtils.domainName(shape.targetClass, model.context)}Wrapper"
        shape.shapeIri to ClassName(wrapperPackage, wrapperName)
    }

    /** Adds `validateNode` (plus conformance helpers and lazy pattern constants) to [companion] and returns `validate()`. */
    fun generate(
        shape: ShaclShape,
        members: List<EffectiveMember>,
        companion: TypeSpec.Builder,
    ): FunSpec {
        val patternConstants = LinkedHashMap<Pair<String, String?>, String>()
        var patternIndex = 0
        fun patternConstant(pattern: String, flags: String?): String =
            patternConstants.getOrPut(pattern to flags) {
                val constant = "PATTERN_${patternIndex++}"
                companion.addProperty(ShaclPatterns.lazyProperty(pattern, flags, constant))
                constant
            }

        val conformance = EmbeddedShapeConformanceGenerator(companion, wrappersByShapeIri, ::patternConstant)
        reportUnsupportedConstructs(shape, members, conformance)

        val activeMembers = members.filterNot { shape.deactivated || it.constraints.deactivated }
        val hasNodeChecks = !shape.deactivated && (
            shape.closed ||
                shape.nodeShapes.isNotEmpty() ||
                shape.andShapes.isNotEmpty() ||
                shape.orShapes.isNotEmpty() ||
                shape.notShapes.isNotEmpty() ||
                shape.xoneShapes.isNotEmpty()
            )

        companion.addFunction(buildValidateNode(shape, activeMembers, hasNodeChecks, conformance, ::patternConstant))

        return FunSpec.builder("validate")
            .returns(validationResultClass)
            .addStatement("val violations = validateNode(rdf.graph, rdf.node)")
            .addStatement("return if (violations.isEmpty()) %T else %T(violations)", validationResultOk, validationResultViolations)
            .build()
    }

    private fun reportUnsupportedConstructs(
        shape: ShaclShape,
        members: List<EffectiveMember>,
        conformance: EmbeddedShapeConformanceGenerator,
    ) {
        if (shape.deactivated) return
        val notes = mutableListOf<String>()
        notes += shape.unsupportedConstraints
        shape.nodeShapes.forEach { conformance.collectUnsupported(it, notes) }
        shape.andShapes.forEach { conformance.collectUnsupported(it, notes) }
        shape.orShapes.forEach { conformance.collectUnsupported(it, notes) }
        shape.notShapes.forEach { conformance.collectUnsupported(it, notes) }
        shape.xoneShapes.forEach { conformance.collectUnsupported(it, notes) }
        members.filterNot { it.constraints.deactivated }.forEach { member ->
            val p = member.constraints
            notes += p.unsupportedConstraints
            p.nodeShapes.forEach { conformance.collectUnsupported(it, notes) }
            p.andShapes.forEach { conformance.collectUnsupported(it, notes) }
            p.orShapes.forEach { conformance.collectUnsupported(it, notes) }
            p.notShapes.forEach { conformance.collectUnsupported(it, notes) }
            p.xoneShapes.forEach { conformance.collectUnsupported(it, notes) }
            p.qualifiedConstraints.forEach { conformance.collectUnsupported(it.shape, notes) }
        }
        val unique = notes.distinct()
        if (unique.isEmpty()) return
        val diagnostic = "Embedded validation for shape <${shape.shapeIri}> cannot inline: ${unique.joinToString("; ")}. " +
            "Use ValidationMode.EXTERNAL (JenaValidation or Rdf4jValidation) for complete SHACL conformance."
        logger.warn(diagnostic)
        if (strictEmbeddedValidation) {
            throw InvalidConfigurationException(config = "validationMode", reason = diagnostic)
        }
    }

    private fun buildValidateNode(
        shape: ShaclShape,
        activeMembers: List<EffectiveMember>,
        hasNodeChecks: Boolean,
        conformance: EmbeddedShapeConformanceGenerator,
        patternConstant: (String, String?) -> String,
    ): FunSpec {
        val fn = FunSpec.builder("validateNode")
            .addModifiers(KModifier.INTERNAL)
            .addParameter(ParameterSpec.builder("graph", rdfGraphClass).build())
            .addParameter(ParameterSpec.builder("focus", rdfTermClass).build())
            .returns(KotlinPoetUtils.listOf(violationClass))

        if (activeMembers.isEmpty() && !hasNodeChecks) {
            fn.addAnnotation(AnnotationSpec.builder(Suppress::class).addMember("%S", "UNUSED_PARAMETER").build())
            fn.addStatement("return emptyList()")
            return fn.build()
        }

        fn.addStatement("val violations = mutableListOf<%T>()", violationClass)
        fn.addStatement("val focusNode = focus as? %T ?: %T(%S)", rdfResourceClass, iriClass, "urn:kastor:non-resource")

        activeMembers.forEach { member ->
            emitPropertyChecks(fn, shape, member, conformance, patternConstant)
        }
        if (hasNodeChecks) {
            emitNodeLevelChecks(fn, shape, conformance)
        }
        fn.addStatement("return violations")
        return fn.build()
    }

    private fun violationBlock(
        shapeIri: String,
        constraintTerm: String,
        pathPred: String?,
        message: String,
        value: CodeBlock?,
        customMessage: String? = null,
        severity: String? = null,
        pathExpr: CodeBlock? = null,
    ): CodeBlock = CodeBlock.builder()
        .add("%T(\n", violationClass).indent()
        .add("focusNode = focusNode,\n")
        .add("shapeIri = %T(%S),\n", iriClass, shapeIri)
        .apply {
            if (constraintTerm == "class") add("constraintIri = %T(%S),\n", iriClass, "http://www.w3.org/ns/shacl#class")
            else add("constraintIri = %T.%N,\n", shaclCn, constraintTerm)
        }
        .apply {
            if (pathExpr != null) add("path = %L,\n", pathExpr)
            else if (pathPred != null) add("path = %T(%S),\n", iriClass, pathPred)
        }
        .apply { if (value != null) add("actualValue = %L,\n", value) }
        .add("message = %S,\n", customMessage ?: message)
        .apply {
            when (severity) {
                "http://www.w3.org/ns/shacl#Warning" -> add("severity = %T.Warning,\n", severityClass)
                "http://www.w3.org/ns/shacl#Info" -> add("severity = %T.Info,\n", severityClass)
            }
        }
        .unindent().add(")")
        .build()

    private fun emitPropertyChecks(
        fn: FunSpec.Builder,
        shape: ShaclShape,
        member: EffectiveMember,
        conformance: EmbeddedShapeConformanceGenerator,
        patternConstant: (String, String?) -> String,
    ) {
        val property = member.constraints
        val pred = property.path
        val values = CodeBlock.of("%T.getValues(graph, focus, %T(%S))", graphOps, iriClass, pred)
        fun addCheck(condition: CodeBlock, term: String, msg: String, actual: CodeBlock?) {
            fn.beginControlFlow("if (%L)", condition)
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, term, pred, msg, actual, property.message, property.severity))
            fn.endControlFlow()
        }

        if (property.minCount != null || property.maxCount != null) {
            fn.beginControlFlow("run")
            fn.addStatement("val count = %L.size", values)
            property.minCount?.let { addCheck(CodeBlock.of("count < %L", it), "minCount", "minCount $it violated for $pred", null) }
            property.maxCount?.let { addCheck(CodeBlock.of("count > %L", it), "maxCount", "maxCount $it violated for $pred", null) }
            fn.endControlFlow()
        }

        emitHasValueChecks(property, pred, values, ::addCheck)
        emitTypeAndStringChecks(fn, shape, member, values, patternConstant, ::addCheck)
        emitNumericAndInChecks(fn, member, values, ::addCheck)
        emitLanguageAndPairChecks(fn, shape, property, values)
        emitLogicalPropertyChecks(fn, shape, property, values, conformance)
        emitQualifiedChecks(fn, shape, property, values, conformance)
    }

    private fun emitHasValueChecks(
        property: ShaclProperty,
        pred: String,
        values: CodeBlock,
        addCheck: (CodeBlock, String, String, CodeBlock?) -> Unit,
    ) {
        val exactTerms = property.hasValueTerms
        exactTerms.forEach { required ->
            val term = ShaclHasValueCode.requiredTerm(required, pred)
            addCheck(
                CodeBlock.of("%L.none { it == %L }", values, term),
                "hasValue",
                "sh:hasValue ${ShaclHasValueCode.requiredText(required)} violated for $pred",
                null,
            )
        }
        val exactText = exactTerms.map(ShaclHasValueCode::requiredText).toSet()
        property.hasValues.filterNot { it in exactText }.forEach { required ->
            addCheck(
                CodeBlock.of(
                    "%L.none { value -> when (value) { is %T -> value.lexical == %S; is %T -> value.value == %S; else -> false } }",
                    values, literalClass, required, iriClass, required,
                ),
                "hasValue",
                "sh:hasValue $required violated for $pred",
                null,
            )
        }
    }

    private fun emitTypeAndStringChecks(
        fn: FunSpec.Builder,
        shape: ShaclShape,
        member: EffectiveMember,
        values: CodeBlock,
        patternConstant: (String, String?) -> String,
        addCheck: (CodeBlock, String, String, CodeBlock?) -> Unit,
    ) {
        val property = member.constraints
        val pred = property.path
        if (!property.typeInferredFromLogical) {
            property.datatype?.let { datatype ->
                fn.beginControlFlow("%L.forEach { value ->", values)
                addCheck(CodeBlock.of("!%T.hasDatatype(value, %T(%S))", xsdLiterals, iriClass, datatype), "datatype", "sh:datatype <$datatype> violated for $pred", CodeBlock.of("value"))
                fn.endControlFlow()
            }
        }
        if (property.nodeKindUnsatisfiable) {
            fn.beginControlFlow("%L.forEach { value ->", values)
            fn.addStatement(
                "violations += %L",
                violationBlock(shape.shapeIri, "nodeKind", pred, "the sh:nodeKind constraints that apply to $pred have no node kind in common", CodeBlock.of("value"), property.message, property.severity),
            )
            fn.endControlFlow()
        } else if (!property.typeInferredFromLogical) {
            property.nodeKind?.let { nodeKind ->
                fn.beginControlFlow("%L.forEach { value ->", values)
                addCheck(CodeBlock.of("!%T.hasNodeKind(value, %T(%S))", graphOps, iriClass, nodeKind), "nodeKind", "sh:nodeKind <$nodeKind> violated for $pred", CodeBlock.of("value"))
                fn.endControlFlow()
            }
        }
        if (!property.typeInferredFromLogical && !property.targetClassInferredFromNode) {
            property.targetClass?.let { cls ->
                fn.beginControlFlow("%L.forEach { value ->", values)
                addCheck(CodeBlock.of("!%T.isInstanceOf(graph, value, %T(%S))", graphOps, iriClass, cls), "class", "sh:class <$cls> violated for $pred", CodeBlock.of("value"))
                fn.endControlFlow()
            }
        }
        if (property.patterns.isNotEmpty() || property.minLength != null || property.maxLength != null) {
            fn.beginControlFlow("%L.forEach { value ->", values)
            fn.addStatement(
                "val str: %T? = when (value) { is %T -> value.lexical; is %T -> value.value; else -> null }",
                String::class.asTypeName(), literalClass, iriClass,
            )
            property.patterns.forEach { (pat, flags) ->
                val constant = patternConstant(pat, flags)
                addCheck(CodeBlock.of("str == null || !%N.containsMatchIn(str)", constant), "pattern", "pattern $pat violated for $pred", CodeBlock.of("value"))
            }
            property.minLength?.let {
                addCheck(CodeBlock.of("str == null || str.codePointCount(0, str.length) < %L", it), "minLength", "minLength $it violated for $pred", CodeBlock.of("value"))
            }
            property.maxLength?.let {
                addCheck(CodeBlock.of("str == null || str.codePointCount(0, str.length) > %L", it), "maxLength", "maxLength $it violated for $pred", CodeBlock.of("value"))
            }
            fn.endControlFlow()
        }
    }

    private fun emitNumericAndInChecks(
        fn: FunSpec.Builder,
        member: EffectiveMember,
        values: CodeBlock,
        addCheck: (CodeBlock, String, String, CodeBlock?) -> Unit,
    ) {
        val property = member.constraints
        val pred = property.path
        val kind = TypeMapper.valueKind(member.typing, model.context, knownTypes)
        val literalKind = kind == ValueKind.LITERAL || (kind == ValueKind.ENUM && property.inValuesTyped?.none { it.isIri } != false)

        if (property.numericBounds.isNotEmpty()) {
            fn.beginControlFlow("%L.forEach { value ->", values)
            property.numericBounds.forEach { bound ->
                val lexical = bound.value.toPlainString()
                val term = bound.kind.shaclName
                addCheck(
                    CodeBlock.of("%T.compareNumeric(value, %S, %T(%S)).let { it == null || it %L 0 }", xsdLiterals, lexical, iriClass, bound.datatype, bound.kind.violationOperator),
                    term, "$term $lexical violated for $pred", CodeBlock.of("value"),
                )
            }
            fn.endControlFlow()
        }
        val inMembers = ShaclInCode.members(property.inValuesTyped, property.inValues?.takeIf { literalKind }, iriValued = false)
        inMembers?.let { members ->
            fn.beginControlFlow("%L.forEach { value ->", values)
            addCheck(CodeBlock.of("!(%L)", ShaclInCode.isMember("value", members, property.datatype)), "in", "sh:in violated for $pred", CodeBlock.of("value"))
            fn.endControlFlow()
        }
    }

    private fun emitLanguageAndPairChecks(
        fn: FunSpec.Builder,
        shape: ShaclShape,
        property: ShaclProperty,
        values: CodeBlock,
    ) {
        val pred = property.path
        if (property.uniqueLang) {
            fn.beginControlFlow("%T.duplicateLangTags(%L).forEach { _ ->", shaclCoreChecks, values)
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "uniqueLang", pred, "sh:uniqueLang violated for $pred", null, property.message, property.severity))
            fn.endControlFlow()
        }
        property.languageIn?.let { tags ->
            val tagList = tags.map { CodeBlock.of("%S", it) }.joinToCode(", ")
            fn.beginControlFlow("%L.forEach { value ->", values)
            fn.beginControlFlow("if (!%T.matchesLanguageIn(value, listOf(%L)))", shaclCoreChecks, tagList)
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "languageIn", pred, "sh:languageIn $tags violated for $pred", CodeBlock.of("value"), property.message, property.severity))
            fn.endControlFlow()
            fn.endControlFlow()
        }
        property.equalsPaths.forEach { other ->
            fn.beginControlFlow("%T.equalsViolations(%L, %T.getValues(graph, focus, %T(%S))).forEach { value ->", shaclCoreChecks, values, graphOps, iriClass, other)
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "equals", pred, "sh:equals <$other> violated for $pred", CodeBlock.of("value"), property.message, property.severity))
            fn.endControlFlow()
        }
        property.disjointPaths.forEach { other ->
            fn.beginControlFlow("%T.disjointViolations(%L, %T.getValues(graph, focus, %T(%S))).forEach { value ->", shaclCoreChecks, values, graphOps, iriClass, other)
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "disjoint", pred, "sh:disjoint <$other> violated for $pred", CodeBlock.of("value"), property.message, property.severity))
            fn.endControlFlow()
        }
        property.lessThanPaths.forEach { other ->
            fn.beginControlFlow("%T.lessThanViolations(%L, %T.getValues(graph, focus, %T(%S)), false).forEach { value ->", shaclCoreChecks, values, graphOps, iriClass, other)
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "lessThan", pred, "sh:lessThan <$other> violated for $pred", CodeBlock.of("value"), property.message, property.severity))
            fn.endControlFlow()
        }
        property.lessThanOrEqualsPaths.forEach { other ->
            fn.beginControlFlow("%T.lessThanViolations(%L, %T.getValues(graph, focus, %T(%S)), true).forEach { value ->", shaclCoreChecks, values, graphOps, iriClass, other)
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "lessThanOrEquals", pred, "sh:lessThanOrEquals <$other> violated for $pred", CodeBlock.of("value"), property.message, property.severity))
            fn.endControlFlow()
        }
    }

    private fun emitLogicalPropertyChecks(
        fn: FunSpec.Builder,
        shape: ShaclShape,
        property: ShaclProperty,
        values: CodeBlock,
        conformance: EmbeddedShapeConformanceGenerator,
    ) {
        val pred = property.path
        property.nodeShapes.forEach { ns ->
            fn.beginControlFlow("%L.forEach { value ->", values)
            fn.beginControlFlow("if (!(%L))", conformance.conformsExpression(ns, "value"))
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "node", pred, "sh:node violated for $pred", CodeBlock.of("value"), property.message, property.severity))
            fn.endControlFlow()
            fn.endControlFlow()
        }
        if (property.andShapes.isNotEmpty()) {
            val expr = property.andShapes.map { conformance.conformsExpression(it, "value") }.joinToCode(" && ")
            fn.beginControlFlow("%L.forEach { value ->", values)
            fn.beginControlFlow("if (!(%L))", expr)
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "and", pred, "sh:and violated for $pred", CodeBlock.of("value"), property.message, property.severity))
            fn.endControlFlow()
            fn.endControlFlow()
        }
        if (property.orShapes.isNotEmpty()) {
            val expr = property.orShapes.map { conformance.conformsExpression(it, "value") }.joinToCode(" || ")
            fn.beginControlFlow("%L.forEach { value ->", values)
            fn.beginControlFlow("if (!(%L))", expr)
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "or", pred, "sh:or violated for $pred", CodeBlock.of("value"), property.message, property.severity))
            fn.endControlFlow()
            fn.endControlFlow()
        }
        property.notShapes.forEach { ns ->
            fn.beginControlFlow("%L.forEach { value ->", values)
            fn.beginControlFlow("if (%L)", conformance.conformsExpression(ns, "value"))
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "not", pred, "sh:not violated for $pred", CodeBlock.of("value"), property.message, property.severity))
            fn.endControlFlow()
            fn.endControlFlow()
        }
        if (property.xoneShapes.isNotEmpty()) {
            val exprs = property.xoneShapes.map { conformance.conformsExpression(it, "value") }.joinToCode(", ")
            fn.beginControlFlow("%L.forEach { value ->", values)
            fn.beginControlFlow("if (listOf(%L).count { it } != 1)", exprs)
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "xone", pred, "sh:xone violated for $pred", CodeBlock.of("value"), property.message, property.severity))
            fn.endControlFlow()
            fn.endControlFlow()
        }
    }

    private fun emitQualifiedChecks(
        fn: FunSpec.Builder,
        shape: ShaclShape,
        property: ShaclProperty,
        values: CodeBlock,
        conformance: EmbeddedShapeConformanceGenerator,
    ) {
        val pred = property.path
        property.qualifiedConstraints.forEach { qvs ->
            val min = qvs.minCount
            val max = qvs.maxCount
            if (min == null && max == null) return@forEach
            val matchExpr = conformance.conformsExpression(qvs.shape, "value")
            val predicate = if (qvs.disjoint && qvs.siblingShapes.isNotEmpty()) {
                val sibNone = qvs.siblingShapes.map { CodeBlock.of("!(%L)", conformance.conformsExpression(it, "value")) }.joinToCode(" && ")
                CodeBlock.of("(%L) && (%L)", matchExpr, sibNone)
            } else matchExpr

            fn.beginControlFlow("run")
            fn.addStatement("val qualifiedCount = %L.count { value -> %L }", values, predicate)
            if (min != null) {
                fn.beginControlFlow("if (qualifiedCount < %L)", min)
                fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "qualifiedMinCount", pred, "sh:qualifiedMinCount $min violated for $pred", null, qvs.message ?: property.message, qvs.severity ?: property.severity))
                fn.endControlFlow()
            }
            if (max != null) {
                fn.beginControlFlow("if (qualifiedCount > %L)", max)
                fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "qualifiedMaxCount", pred, "sh:qualifiedMaxCount $max violated for $pred", null, qvs.message ?: property.message, qvs.severity ?: property.severity))
                fn.endControlFlow()
            }
            fn.endControlFlow()
        }
    }

    private fun emitNodeLevelChecks(
        fn: FunSpec.Builder,
        shape: ShaclShape,
        conformance: EmbeddedShapeConformanceGenerator,
    ) {
        if (shape.closed) {
            val allowed = (shape.directPropertyPaths + shape.properties.map { it.path } + shape.ignoredProperties)
                .distinct().sorted()
                .map { CodeBlock.of("%T(%S)", iriClass, it) }
                .joinToCode(", ")
            fn.beginControlFlow("%T.closedViolations(graph, focus, setOf(%L)).forEach { (pred, value) ->", shaclCoreChecks, allowed)
            fn.addStatement(
                "violations += %L",
                violationBlock(shape.shapeIri, "closed", null, "sh:closed violated: unexpected predicate on focus node", CodeBlock.of("value"), pathExpr = CodeBlock.of("pred")),
            )
            fn.endControlFlow()
        }
        shape.nodeShapes.forEach { ns ->
            fn.beginControlFlow("if (!(%L))", conformance.conformsExpression(ns, "focus"))
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "node", null, "sh:node violated on focus node", CodeBlock.of("focus")))
            fn.endControlFlow()
        }
        if (shape.andShapes.isNotEmpty()) {
            val expr = shape.andShapes.map { conformance.conformsExpression(it, "focus") }.joinToCode(" && ")
            fn.beginControlFlow("if (!(%L))", expr)
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "and", null, "sh:and violated on focus node", CodeBlock.of("focus")))
            fn.endControlFlow()
        }
        if (shape.orShapes.isNotEmpty()) {
            val expr = shape.orShapes.map { conformance.conformsExpression(it, "focus") }.joinToCode(" || ")
            fn.beginControlFlow("if (!(%L))", expr)
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "or", null, "sh:or violated on focus node", CodeBlock.of("focus")))
            fn.endControlFlow()
        }
        shape.notShapes.forEach { ns ->
            fn.beginControlFlow("if (%L)", conformance.conformsExpression(ns, "focus"))
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "not", null, "sh:not violated on focus node", CodeBlock.of("focus")))
            fn.endControlFlow()
        }
        if (shape.xoneShapes.isNotEmpty()) {
            val exprs = shape.xoneShapes.map { conformance.conformsExpression(it, "focus") }.joinToCode(", ")
            fn.beginControlFlow("if (listOf(%L).count { it } != 1)", exprs)
            fn.addStatement("violations += %L", violationBlock(shape.shapeIri, "xone", null, "sh:xone violated on focus node", CodeBlock.of("focus")))
            fn.endControlFlow()
        }
    }
}
