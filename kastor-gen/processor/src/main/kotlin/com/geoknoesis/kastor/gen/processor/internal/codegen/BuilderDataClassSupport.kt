// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.internal.codegen

import com.geoknoesis.kastor.gen.processor.internal.utils.Cardinality
import com.geoknoesis.kastor.gen.processor.internal.utils.EffectiveMember
import com.geoknoesis.kastor.gen.processor.internal.utils.kdocText
import com.squareup.kotlinpoet.AnnotationSpec
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.DOUBLE
import com.squareup.kotlinpoet.FunSpec
import com.squareup.kotlinpoet.KModifier
import com.squareup.kotlinpoet.LONG
import com.squareup.kotlinpoet.PropertySpec
import com.squareup.kotlinpoet.TypeName
import com.squareup.kotlinpoet.TypeSpec
import com.squareup.kotlinpoet.asTypeName

/**
 * JVM parameter-slot calculations and code emission for immutable snapshot classes that either have
 * 0 members (needing explicit value-based `equals`/`hashCode`/`toString`) or exceed the 255-slot
 * JVM parameter limit (falling back from `data class` to a `Builder`-backed immutable class).
 */
internal object BuilderDataClassSupport {

    const val MAX_JVM_PARAMETER_SLOTS: Int = 255

    internal data class FieldDescriptor(
        val index: Int,
        val member: EffectiveMember,
        val type: TypeName,
        val annotations: List<AnnotationSpec>,
    )

    fun jvmSlotCount(types: List<TypeName>): Int {
        val valueSlots = types.size + types.count { it == LONG || it == DOUBLE }
        // copy$default has receiver (1) + valueSlots + default mask ints ((N + 31) / 32) + marker (1).
        return valueSlots + (types.size + 31) / 32 + 2
    }

    fun needsBuilderFallback(types: List<TypeName>): Boolean =
        types.isNotEmpty() && jvmSlotCount(types) > MAX_JVM_PARAMETER_SLOTS

    /** Adds value-based `equals`, `hashCode`, and `toString` to a 0-member snapshot class. */
    fun addEmptyValueMethods(classBuilder: TypeSpec.Builder, className: ClassName) {
        classBuilder.addFunction(
            FunSpec.builder("equals")
                .addModifiers(KModifier.OVERRIDE)
                .addParameter("other", Any::class.asTypeName().copy(nullable = true))
                .returns(Boolean::class)
                .addStatement("return other is %T", className)
                .build(),
        )
        classBuilder.addFunction(
            FunSpec.builder("hashCode")
                .addModifiers(KModifier.OVERRIDE)
                .returns(Int::class)
                .addStatement("return %L", className.canonicalName.hashCode())
                .build(),
        )
        classBuilder.addFunction(
            FunSpec.builder("toString")
                .addModifiers(KModifier.OVERRIDE)
                .returns(String::class)
                .addStatement("return %S", "${className.simpleName}()")
                .build(),
        )
    }

    /**
     * Populates [classBuilder] as an immutable non-`data` class with a private `Builder`-taking constructor,
     * `toBuilder()`, `equals`, `hashCode`, `toString`, nested `Builder`, and `@JvmStatic companion fun builder()`.
     */
    fun populateBuilderBackedClass(
        classBuilder: TypeSpec.Builder,
        className: ClassName,
        fields: List<FieldDescriptor>,
        implementsInterface: Boolean,
    ) {
        val builderClass = className.nestedClass("Builder")
        classBuilder.primaryConstructor(
            FunSpec.constructorBuilder()
                .addModifiers(KModifier.PRIVATE)
                .addParameter("builder", builderClass)
                .build(),
        )

        fields.forEach { field ->
            val property = field.member.typing
            val description = field.member.constraints.description.ifBlank { property.description }
            val propBuilder = PropertySpec.builder(field.member.name, field.type)
                .addKdoc("%L", kdocText("$description\nPath: ${field.member.path}"))
            if (implementsInterface) propBuilder.addModifiers(KModifier.OVERRIDE)
            field.annotations.forEach { propBuilder.addAnnotation(it) }

            val slotName = "_p${field.index}"
            if (Cardinality.isRequiredSingle(property)) {
                propBuilder.initializer(
                    "requireNotNull(builder.%N) { %S }",
                    slotName,
                    "Missing required property '${field.member.name}' on ${className.simpleName}.Builder",
                )
            } else {
                propBuilder.initializer("builder.%N", slotName)
            }
            classBuilder.addProperty(propBuilder.build())
        }

        classBuilder.addFunction(buildToBuilder(builderClass, fields))
        classBuilder.addFunction(buildEquals(className, fields))
        classBuilder.addFunction(buildHashCode(fields))
        classBuilder.addFunction(buildToString(className, fields))
        classBuilder.addType(buildNestedBuilder(className, builderClass, fields))
        classBuilder.addType(
            TypeSpec.companionObjectBuilder()
                .addFunction(
                    FunSpec.builder("builder")
                        .addAnnotation(JvmStatic::class)
                        .returns(builderClass)
                        .addStatement("return %T()", builderClass)
                        .build(),
                )
                .build(),
        )
    }

    private fun buildToBuilder(builderClass: ClassName, fields: List<FieldDescriptor>): FunSpec {
        val fn = FunSpec.builder("toBuilder")
            .returns(builderClass)
            .addStatement("val b = %T()", builderClass)
        fields.forEach { field ->
            fn.addStatement("b.%N = this.%N", "_p${field.index}", field.member.name)
        }
        fn.addStatement("return b")
        return fn.build()
    }

    private fun buildEquals(className: ClassName, fields: List<FieldDescriptor>): FunSpec {
        val fn = FunSpec.builder("equals")
            .addModifiers(KModifier.OVERRIDE)
            .addParameter("other", Any::class.asTypeName().copy(nullable = true))
            .returns(Boolean::class)
            .addStatement("if (this === other) return true")
            .addStatement("if (other !is %T) return false", className)
        fields.forEach { field ->
            fn.addStatement("if (this.%N != other.%N) return false", field.member.name, field.member.name)
        }
        fn.addStatement("return true")
        return fn.build()
    }

    private fun buildHashCode(fields: List<FieldDescriptor>): FunSpec {
        val fn = FunSpec.builder("hashCode")
            .addModifiers(KModifier.OVERRIDE)
            .returns(Int::class)
            .addStatement("var result = 1")
        fields.forEach { field ->
            if (field.type.isNullable) {
                fn.addStatement("result = 31 * result + (this.%N?.hashCode() ?: 0)", field.member.name)
            } else {
                fn.addStatement("result = 31 * result + this.%N.hashCode()", field.member.name)
            }
        }
        fn.addStatement("return result")
        return fn.build()
    }

    private fun buildToString(className: ClassName, fields: List<FieldDescriptor>): FunSpec {
        val fn = FunSpec.builder("toString")
            .addModifiers(KModifier.OVERRIDE)
            .returns(String::class)
            .beginControlFlow("return buildString")
            .addStatement("append(%S)", "${className.simpleName}(")
        fields.forEachIndexed { idx, field ->
            val prefix = if (idx == 0) "${field.member.name}=" else ", ${field.member.name}="
            fn.addStatement("append(%S).append(this@%T.%N)", prefix, className, field.member.name)
        }
        fn.addStatement("append(')')")
            .endControlFlow()
        return fn.build()
    }

    private fun buildNestedBuilder(
        className: ClassName,
        builderClass: ClassName,
        fields: List<FieldDescriptor>,
    ): TypeSpec {
        val builder = TypeSpec.classBuilder("Builder")
        fields.forEach { field ->
            val property = field.member.typing
            val slotName = "_p${field.index}"
            val storageType = if (Cardinality.isRequiredSingle(property)) field.type.copy(nullable = true) else field.type
            val defaultValue = if (Cardinality.isList(property)) CodeBlock.of("emptyList()") else CodeBlock.of("null")
            builder.addProperty(
                PropertySpec.builder(slotName, storageType)
                    .mutable(true)
                    .addModifiers(KModifier.INTERNAL)
                    .initializer(defaultValue)
                    .build(),
            )
            builder.addFunction(
                FunSpec.builder(field.member.name)
                    .addParameter("value", field.type)
                    .returns(builderClass)
                    .addStatement("this.%N = value", slotName)
                    .addStatement("return this")
                    .build(),
            )
        }
        builder.addFunction(
            FunSpec.builder("build")
                .returns(className)
                .addStatement("return %T(this)", className)
                .build(),
        )
        return builder.build()
    }
}
