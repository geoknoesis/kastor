// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.internal.codegen

import com.geoknoesis.kastor.gen.annotations.NestedMode
import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
import com.geoknoesis.kastor.gen.processor.api.model.JsonLdContext
import com.geoknoesis.kastor.gen.processor.api.model.NumericBoundKind
import com.geoknoesis.kastor.gen.processor.api.model.ShaclNumericBound
import com.geoknoesis.kastor.gen.processor.api.model.ShaclPattern
import com.geoknoesis.kastor.gen.processor.internal.utils.Cardinality
import com.geoknoesis.kastor.gen.processor.internal.utils.EffectiveMember
import com.geoknoesis.kastor.gen.processor.internal.utils.TypeMapper
import com.geoknoesis.kastor.gen.processor.internal.utils.ValueKind
import com.squareup.kotlinpoet.AnnotationSpec
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.joinToCode

/**
 * Bean Validation annotations for a generated member's SHACL constraints, shared by the interface and data-class
 * generators so both name the same annotation classes.
 *
 * Emits:
 * - `@NotNull` on a required single value, `@NotEmpty` and `@Size(min, max)` on bounded/required lists;
 * - `@Size(min, max)` on single-valued strings with `sh:minLength` / `sh:maxLength`;
 * - `@Pattern(regexp = ...)` (or `@Pattern.List(...)` when multiple patterns apply) on single-valued strings;
 * - `@DecimalMin` / `@DecimalMax` on single-valued numeric properties with numeric bounds;
 * - `@Valid` on nested object or list-of-object properties.
 */
internal object ValidationAnnotationSpecs {

    /** The root validation package for [flavour] (where `@Valid` lives), or null for [ValidationAnnotations.NONE]. */
    fun basePackage(flavour: ValidationAnnotations): String? = when (flavour) {
        ValidationAnnotations.JAKARTA -> "jakarta.validation"
        ValidationAnnotations.JAVAX -> "javax.validation"
        ValidationAnnotations.NONE -> null
    }

    /** The constraints package for [flavour], or null for [ValidationAnnotations.NONE]. */
    fun constraintsPackage(flavour: ValidationAnnotations): String? =
        basePackage(flavour)?.let { "$it.constraints" }

    fun forCardinality(
        flavour: ValidationAnnotations,
        isList: Boolean,
        minCount: Int?,
        maxCount: Int?,
        target: AnnotationSpec.UseSiteTarget,
    ): List<AnnotationSpec> {
        val pkg = constraintsPackage(flavour) ?: return emptyList()
        fun annotation(simpleName: String) = AnnotationSpec.builder(ClassName(pkg, simpleName)).useSiteTarget(target)
        val required = minCount != null && minCount > 0
        if (!isList) return if (required) listOf(annotation("NotNull").build()) else emptyList()
        return buildList {
            if (required) add(annotation("NotEmpty").build())
            if (minCount != null || maxCount != null) {
                val size = annotation("Size")
                minCount?.let { size.addMember("min = %L", it) }
                maxCount?.let { size.addMember("max = %L", it) }
                add(size.build())
            }
        }
    }

    fun forMember(
        flavour: ValidationAnnotations,
        member: EffectiveMember,
        context: JsonLdContext,
        knownTypes: Set<String>?,
        nestedMode: NestedMode = NestedMode.INTERFACE,
        target: AnnotationSpec.UseSiteTarget,
    ): List<AnnotationSpec> {
        val basePkg = basePackage(flavour) ?: return emptyList()
        val pkg = "$basePkg.constraints"
        val c = member.constraints
        if (c.deactivated) return emptyList()

        val isList = Cardinality.isList(member.typing)
        val kind = TypeMapper.valueKind(member.typing, context, knownTypes, nestedMode)
        val isString = (kind == ValueKind.LITERAL && TypeMapper.literalMapping(member.typing.datatype).isString) ||
            (kind == ValueKind.IRI && !TypeMapper.isResourceReference(member.typing))
        val isNumeric = kind == ValueKind.LITERAL && TypeMapper.literalMapping(member.typing.datatype).isNumeric

        return buildList {
            addAll(forCardinality(flavour, isList, c.minCount, c.maxCount, target))
            if (!isList && isString) {
                addStringConstraints(pkg, c.minLength, c.maxLength, c.patterns, target)
            }
            if (!isList && isNumeric && c.numericBounds.isNotEmpty()) {
                addNumericBounds(pkg, c.numericBounds, target)
            }
            if (kind == ValueKind.OBJECT) {
                add(AnnotationSpec.builder(ClassName(basePkg, "Valid")).useSiteTarget(target).build())
            }
        }
    }

    private fun MutableList<AnnotationSpec>.addStringConstraints(
        pkg: String,
        minLength: Int?,
        maxLength: Int?,
        patterns: List<ShaclPattern>,
        target: AnnotationSpec.UseSiteTarget,
    ) {
        if (minLength != null || maxLength != null) {
            val size = AnnotationSpec.builder(ClassName(pkg, "Size")).useSiteTarget(target)
            minLength?.let { size.addMember("min = %L", it) }
            maxLength?.let { size.addMember("max = %L", it) }
            add(size.build())
        }
        if (patterns.size == 1) {
            add(patternAnnotation(pkg, patterns.single(), target))
        } else if (patterns.size > 1) {
            val listClass = ClassName(pkg, "Pattern", "List")
            val listSpec = AnnotationSpec.builder(listClass).useSiteTarget(target)
            patterns.forEach { entry -> listSpec.addMember("%L", nestedPatternCall(pkg, entry)) }
            add(listSpec.build())
        }
    }

    private fun patternFlags(pkg: String, rawFlags: String?): List<CodeBlock> {
        val flagClass = ClassName(pkg, "Pattern", "Flag")
        return rawFlags.orEmpty().mapNotNull { ch ->
            when (ch) {
                'i' -> CodeBlock.of("%T.CASE_INSENSITIVE", flagClass)
                'm' -> CodeBlock.of("%T.MULTILINE", flagClass)
                's' -> CodeBlock.of("%T.DOTALL", flagClass)
                else -> null
            }
        }.distinct()
    }

    private fun patternAnnotation(
        pkg: String,
        shaclPattern: ShaclPattern,
        target: AnnotationSpec.UseSiteTarget,
    ): AnnotationSpec {
        val builder = AnnotationSpec.builder(ClassName(pkg, "Pattern"))
            .useSiteTarget(target)
            .addMember("regexp = %S", shaclPattern.pattern)
        val mappedFlags = patternFlags(pkg, shaclPattern.flags)
        if (mappedFlags.isNotEmpty()) {
            builder.addMember("flags = [%L]", mappedFlags.joinToCode(", "))
        }
        return builder.build()
    }

    private fun nestedPatternCall(pkg: String, shaclPattern: ShaclPattern): CodeBlock {
        val patternClass = ClassName(pkg, "Pattern")
        val mappedFlags = patternFlags(pkg, shaclPattern.flags)
        return if (mappedFlags.isEmpty()) {
            CodeBlock.of("%T(regexp = %S)", patternClass, shaclPattern.pattern)
        } else {
            CodeBlock.of("%T(regexp = %S, flags = [%L])", patternClass, shaclPattern.pattern, mappedFlags.joinToCode(", "))
        }
    }

    private fun MutableList<AnnotationSpec>.addNumericBounds(
        pkg: String,
        bounds: List<ShaclNumericBound>,
        target: AnnotationSpec.UseSiteTarget,
    ) {
        val lower = tightestLower(bounds)
        if (lower != null) {
            val spec = AnnotationSpec.builder(ClassName(pkg, "DecimalMin"))
                .useSiteTarget(target)
                .addMember("value = %S", lower.value.toPlainString())
            if (lower.kind == NumericBoundKind.MIN_EXCLUSIVE) {
                spec.addMember("inclusive = false")
            }
            add(spec.build())
        }
        val upper = tightestUpper(bounds)
        if (upper != null) {
            val spec = AnnotationSpec.builder(ClassName(pkg, "DecimalMax"))
                .useSiteTarget(target)
                .addMember("value = %S", upper.value.toPlainString())
            if (upper.kind == NumericBoundKind.MAX_EXCLUSIVE) {
                spec.addMember("inclusive = false")
            }
            add(spec.build())
        }
    }

    private fun tightestLower(bounds: List<ShaclNumericBound>): ShaclNumericBound? =
        bounds.filter { it.kind == NumericBoundKind.MIN_INCLUSIVE || it.kind == NumericBoundKind.MIN_EXCLUSIVE }
            .reduceOrNull { a, b ->
                val cmp = a.value.compareTo(b.value)
                when {
                    cmp > 0 -> a
                    cmp < 0 -> b
                    a.kind == NumericBoundKind.MIN_EXCLUSIVE -> a
                    else -> b
                }
            }

    private fun tightestUpper(bounds: List<ShaclNumericBound>): ShaclNumericBound? =
        bounds.filter { it.kind == NumericBoundKind.MAX_INCLUSIVE || it.kind == NumericBoundKind.MAX_EXCLUSIVE }
            .reduceOrNull { a, b ->
                val cmp = a.value.compareTo(b.value)
                when {
                    cmp < 0 -> a
                    cmp > 0 -> b
                    a.kind == NumericBoundKind.MAX_EXCLUSIVE -> a
                    else -> b
                }
            }
}
