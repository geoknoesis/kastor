// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.internal.codegen

import com.geoknoesis.kastor.gen.processor.api.model.ShaclProperty
import com.geoknoesis.kastor.gen.processor.api.model.ShaclShapeConstraint
import com.geoknoesis.kastor.gen.processor.internal.utils.CodegenConstants
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.FunSpec
import com.squareup.kotlinpoet.KModifier
import com.squareup.kotlinpoet.TypeSpec
import com.squareup.kotlinpoet.asTypeName
import com.squareup.kotlinpoet.joinToCode

/**
 * Generates private companion conformance helpers (`conformsShapeN(graph, node): Boolean`) for inline and
 * referenced SHACL shapes used by `sh:node`, `sh:qualifiedValueShape`, `sh:and`, `sh:or`, `sh:not`, and `sh:xone`.
 */
internal class EmbeddedShapeConformanceGenerator(
    private val companion: TypeSpec.Builder,
    private val wrappersByShapeIri: Map<String, ClassName>,
    private val nextPatternConstant: (String, String?) -> String,
) {
    private val runtime = CodegenConstants.RUNTIME_PACKAGE
    private val rdfPkg = CodegenConstants.RDF_PACKAGE
    private val iriClass = ClassName(rdfPkg, "Iri")
    private val literalClass = ClassName(rdfPkg, "Literal")
    private val rdfGraphClass = ClassName(rdfPkg, "RdfGraph")
    private val rdfTermClass = ClassName(rdfPkg, "RdfTerm")
    private val graphOps = ClassName(runtime, "KastorGraphOps")
    private val xsdLiterals = ClassName(runtime, "XsdLiterals")
    private val shaclCoreChecks = ClassName(runtime, "ShaclCoreChecks")

    private val generatedHelpers = LinkedHashMap<ShaclShapeConstraint, String>()
    private var helperIndex = 0

    /** Returns a Boolean expression evaluating whether [nodeExpr] conforms to [constraint] in `graph`. */
    fun conformsExpression(constraint: ShaclShapeConstraint, nodeExpr: String): CodeBlock {
        if (constraint.deactivated) return CodeBlock.of("true")
        val targetWrapper = constraint.shapeIri?.let { wrappersByShapeIri[it] }
        if (targetWrapper != null) {
            return CodeBlock.of(
                "%T.withCycleGuard(%S, %L) { %T.validateNode(graph, %L).isEmpty() }",
                shaclCoreChecks, constraint.shapeIri, nodeExpr, targetWrapper, nodeExpr,
            )
        }
        val helperName = generatedHelpers[constraint] ?: run {
            val name = "conformsShape${helperIndex++}"
            // Reserve name before recursing so nested identical shapes reuse it.
            generatedHelpers[constraint] = name
            companion.addFunction(buildConformsFunction(name, constraint))
            name
        }
        val guardKey = constraint.shapeIri ?: "inline:$helperName"
        return CodeBlock.of(
            "%T.withCycleGuard(%S, %L) { %N(graph, %L) }",
            shaclCoreChecks, guardKey, nodeExpr, helperName, nodeExpr,
        )
    }

    fun collectUnsupported(constraint: ShaclShapeConstraint, into: MutableList<String>) {
        into += constraint.unsupportedConstraints
        constraint.properties.forEach { prop ->
            into += prop.unsupportedConstraints
            prop.nodeShapes.forEach { collectUnsupported(it, into) }
            prop.andShapes.forEach { collectUnsupported(it, into) }
            prop.orShapes.forEach { collectUnsupported(it, into) }
            prop.notShapes.forEach { collectUnsupported(it, into) }
            prop.xoneShapes.forEach { collectUnsupported(it, into) }
            prop.qualifiedConstraints.forEach { collectUnsupported(it.shape, into) }
        }
        constraint.nodeShapes.forEach { collectUnsupported(it, into) }
        constraint.andShapes.forEach { collectUnsupported(it, into) }
        constraint.orShapes.forEach { collectUnsupported(it, into) }
        constraint.notShapes.forEach { collectUnsupported(it, into) }
        constraint.xoneShapes.forEach { collectUnsupported(it, into) }
    }

    private fun buildConformsFunction(name: String, constraint: ShaclShapeConstraint): FunSpec {
        val fn = FunSpec.builder(name)
            .addModifiers(KModifier.PRIVATE)
            .addParameter("graph", rdfGraphClass)
            .addParameter("node", rdfTermClass)
            .returns(Boolean::class.asTypeName())

        emitNodeTermChecks(fn, constraint)
        emitNodeLogicalChecks(fn, constraint)
        if (constraint.closed) {
            val allowed = (constraint.directPropertyPaths + constraint.properties.map { it.path } + constraint.ignoredProperties)
                .distinct().sorted()
                .map { CodeBlock.of("%T(%S)", iriClass, it) }
                .joinToCode(", ")
            fn.addStatement("if (%T.closedViolations(graph, node, setOf(%L)).isNotEmpty()) return false", shaclCoreChecks, allowed)
        }
        constraint.properties.filterNot { it.deactivated }.forEach { prop ->
            emitNestedPropertyChecks(fn, prop)
        }
        fn.addStatement("return true")
        return fn.build()
    }

    private fun emitNodeTermChecks(fn: FunSpec.Builder, c: ShaclShapeConstraint) {
        c.datatype?.let { dt ->
            fn.addStatement("if (!%T.hasDatatype(node, %T(%S))) return false", xsdLiterals, iriClass, dt)
        }
        c.nodeKind?.let { nk ->
            fn.addStatement("if (!%T.hasNodeKind(node, %T(%S))) return false", graphOps, iriClass, nk)
        }
        c.classIri?.let { cls ->
            fn.addStatement("if (!%T.isInstanceOf(graph, node, %T(%S))) return false", graphOps, iriClass, cls)
        }
        if (c.minLength != null || c.maxLength != null || c.patterns.isNotEmpty()) {
            fn.addStatement(
                "val str: %T? = when (node) { is %T -> node.lexical; is %T -> node.value; else -> null }",
                String::class.asTypeName(), literalClass, iriClass,
            )
            c.minLength?.let { fn.addStatement("if (str == null || str.codePointCount(0, str.length) < %L) return false", it) }
            c.maxLength?.let { fn.addStatement("if (str == null || str.codePointCount(0, str.length) > %L) return false", it) }
            c.patterns.forEach { (pat, flags) ->
                val constant = nextPatternConstant(pat, flags)
                fn.addStatement("if (str == null || !%N.containsMatchIn(str)) return false", constant)
            }
        }
        c.numericBounds.forEach { bound ->
            fn.addStatement(
                "if (%T.compareNumeric(node, %S, %T(%S)).let { it == null || it %L 0 }) return false",
                xsdLiterals, bound.value.toPlainString(), iriClass, bound.datatype, bound.kind.violationOperator,
            )
        }
        c.inValuesTyped?.let { members ->
            fn.addStatement("if (!(%L)) return false", ShaclInCode.isMember("node", members, c.datatype))
        }
        c.hasValueTerms.forEach { required ->
            fn.addStatement("if (node != %L) return false", ShaclHasValueCode.requiredTerm(required, c.shapeIri ?: "inline"))
        }
        c.languageIn?.let { tags ->
            val tagList = tags.map { CodeBlock.of("%S", it) }.joinToCode(", ")
            fn.addStatement("if (!%T.matchesLanguageIn(node, listOf(%L))) return false", shaclCoreChecks, tagList)
        }
    }

    private fun emitNodeLogicalChecks(fn: FunSpec.Builder, c: ShaclShapeConstraint) {
        c.nodeShapes.forEach { ns ->
            fn.addStatement("if (!(%L)) return false", conformsExpression(ns, "node"))
        }
        if (c.andShapes.isNotEmpty()) {
            val expr = c.andShapes.map { conformsExpression(it, "node") }.joinToCode(" && ")
            fn.addStatement("if (!(%L)) return false", expr)
        }
        if (c.orShapes.isNotEmpty()) {
            val expr = c.orShapes.map { conformsExpression(it, "node") }.joinToCode(" || ")
            fn.addStatement("if (!(%L)) return false", expr)
        }
        c.notShapes.forEach { ns ->
            fn.addStatement("if (%L) return false", conformsExpression(ns, "node"))
        }
        if (c.xoneShapes.isNotEmpty()) {
            val exprs = c.xoneShapes.map { conformsExpression(it, "node") }.joinToCode(", ")
            fn.addStatement("if (listOf(%L).count { it } != 1) return false", exprs)
        }
    }

    private fun emitNestedPropertyChecks(fn: FunSpec.Builder, prop: ShaclProperty) {
        val pred = prop.path
        fn.beginControlFlow("run")
        fn.addStatement("val values = %T.getValues(graph, node, %T(%S))", graphOps, iriClass, pred)
        prop.minCount?.let { fn.addStatement("if (values.size < %L) return false", it) }
        prop.maxCount?.let { fn.addStatement("if (values.size > %L) return false", it) }
        prop.hasValueTerms.forEach { req ->
            fn.addStatement("if (values.none { it == %L }) return false", ShaclHasValueCode.requiredTerm(req, pred))
        }
        if (prop.uniqueLang) {
            fn.addStatement("if (%T.duplicateLangTags(values).isNotEmpty()) return false", shaclCoreChecks)
        }
        emitNestedPropertyValueChecks(fn, prop)
        emitNestedPropertyPairChecks(fn, prop)
        emitNestedPropertyLogicalChecks(fn, prop)
        fn.endControlFlow()
    }

    private fun emitNestedPropertyValueChecks(fn: FunSpec.Builder, prop: ShaclProperty) {
        if (!prop.typeInferredFromLogical) {
            prop.datatype?.let { dt ->
                fn.addStatement("if (values.any { !%T.hasDatatype(it, %T(%S)) }) return false", xsdLiterals, iriClass, dt)
            }
            prop.nodeKind?.let { nk ->
                fn.addStatement("if (values.any { !%T.hasNodeKind(it, %T(%S)) }) return false", graphOps, iriClass, nk)
            }
            if (!prop.targetClassInferredFromNode) {
                prop.targetClass?.let { cls ->
                    fn.addStatement("if (values.any { !%T.isInstanceOf(graph, it, %T(%S)) }) return false", graphOps, iriClass, cls)
                }
            }
        }
        if (prop.minLength != null || prop.maxLength != null || prop.patterns.isNotEmpty()) {
            fn.beginControlFlow("values.forEach { value ->")
            fn.addStatement(
                "val str: %T? = when (value) { is %T -> value.lexical; is %T -> value.value; else -> null }",
                String::class.asTypeName(), literalClass, iriClass,
            )
            prop.minLength?.let { fn.addStatement("if (str == null || str.codePointCount(0, str.length) < %L) return false", it) }
            prop.maxLength?.let { fn.addStatement("if (str == null || str.codePointCount(0, str.length) > %L) return false", it) }
            prop.patterns.forEach { (pat, flags) ->
                val constant = nextPatternConstant(pat, flags)
                fn.addStatement("if (str == null || !%N.containsMatchIn(str)) return false", constant)
            }
            fn.endControlFlow()
        }
        prop.numericBounds.forEach { bound ->
            fn.addStatement(
                "if (values.any { v -> %T.compareNumeric(v, %S, %T(%S)).let { it == null || it %L 0 } }) return false",
                xsdLiterals, bound.value.toPlainString(), iriClass, bound.datatype, bound.kind.violationOperator,
            )
        }
        prop.inValuesTyped?.let { members ->
            fn.addStatement("if (values.any { value -> !(%L) }) return false", ShaclInCode.isMember("value", members, prop.datatype))
        }
        prop.languageIn?.let { tags ->
            val tagList = tags.map { CodeBlock.of("%S", it) }.joinToCode(", ")
            fn.addStatement("if (values.any { !%T.matchesLanguageIn(it, listOf(%L)) }) return false", shaclCoreChecks, tagList)
        }
    }

    private fun emitNestedPropertyPairChecks(fn: FunSpec.Builder, prop: ShaclProperty) {
        prop.equalsPaths.forEach { other ->
            fn.addStatement(
                "if (%T.equalsViolations(values, %T.getValues(graph, node, %T(%S))).isNotEmpty()) return false",
                shaclCoreChecks, graphOps, iriClass, other,
            )
        }
        prop.disjointPaths.forEach { other ->
            fn.addStatement(
                "if (%T.disjointViolations(values, %T.getValues(graph, node, %T(%S))).isNotEmpty()) return false",
                shaclCoreChecks, graphOps, iriClass, other,
            )
        }
        prop.lessThanPaths.forEach { other ->
            fn.addStatement(
                "if (%T.lessThanViolations(values, %T.getValues(graph, node, %T(%S)), false).isNotEmpty()) return false",
                shaclCoreChecks, graphOps, iriClass, other,
            )
        }
        prop.lessThanOrEqualsPaths.forEach { other ->
            fn.addStatement(
                "if (%T.lessThanViolations(values, %T.getValues(graph, node, %T(%S)), true).isNotEmpty()) return false",
                shaclCoreChecks, graphOps, iriClass, other,
            )
        }
    }

    private fun emitNestedPropertyLogicalChecks(fn: FunSpec.Builder, prop: ShaclProperty) {
        prop.nodeShapes.forEach { ns ->
            fn.addStatement("if (values.any { value -> !(%L) }) return false", conformsExpression(ns, "value"))
        }
        if (prop.andShapes.isNotEmpty()) {
            val expr = prop.andShapes.map { conformsExpression(it, "value") }.joinToCode(" && ")
            fn.addStatement("if (values.any { value -> !(%L) }) return false", expr)
        }
        if (prop.orShapes.isNotEmpty()) {
            val expr = prop.orShapes.map { conformsExpression(it, "value") }.joinToCode(" || ")
            fn.addStatement("if (values.any { value -> !(%L) }) return false", expr)
        }
        prop.notShapes.forEach { ns ->
            fn.addStatement("if (values.any { value -> %L }) return false", conformsExpression(ns, "value"))
        }
        if (prop.xoneShapes.isNotEmpty()) {
            val exprs = prop.xoneShapes.map { conformsExpression(it, "value") }.joinToCode(", ")
            fn.addStatement("if (values.any { value -> listOf(%L).count { it } != 1 }) return false", exprs)
        }
        prop.qualifiedConstraints.forEachIndexed { idx, qvs ->
            val matchExpr = conformsExpression(qvs.shape, "value")
            val predicate = if (qvs.disjoint && qvs.siblingShapes.isNotEmpty()) {
                val sibNone = qvs.siblingShapes.map { CodeBlock.of("!(%L)", conformsExpression(it, "value")) }.joinToCode(" && ")
                CodeBlock.of("(%L) && (%L)", matchExpr, sibNone)
            } else matchExpr
            val countVar = "qCount$idx"
            fn.addStatement("val %N = values.count { value -> %L }", countVar, predicate)
            qvs.minCount?.let { fn.addStatement("if (%N < %L) return false", countVar, it) }
            qvs.maxCount?.let { fn.addStatement("if (%N > %L) return false", countVar, it) }
        }
    }
}
