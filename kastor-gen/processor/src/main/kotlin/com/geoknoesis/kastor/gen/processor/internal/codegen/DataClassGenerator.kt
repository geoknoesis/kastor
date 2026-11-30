// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.internal.codegen

import com.geoknoesis.kastor.gen.annotations.NestedMode
import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
import com.geoknoesis.kastor.gen.processor.api.exceptions.InvalidConfigurationException
import com.geoknoesis.kastor.gen.processor.api.model.JsonLdContext
import com.geoknoesis.kastor.gen.processor.api.model.OntologyModel
import com.geoknoesis.kastor.gen.processor.api.model.ShaclShape
import com.geoknoesis.kastor.gen.processor.internal.utils.Cardinality
import com.geoknoesis.kastor.gen.processor.internal.utils.EffectiveMember
import com.geoknoesis.kastor.gen.processor.internal.utils.GenerationNames
import com.geoknoesis.kastor.gen.processor.internal.utils.NamingUtils
import com.geoknoesis.kastor.gen.processor.internal.utils.TypeMapper
import com.geoknoesis.kastor.gen.processor.internal.utils.ValueKind
import com.geoknoesis.kastor.gen.processor.internal.utils.fileCommentText
import com.geoknoesis.kastor.gen.processor.internal.utils.kdocText
import com.google.devtools.ksp.processing.KSPLogger
import com.squareup.kotlinpoet.AnnotationSpec
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.FileSpec
import com.squareup.kotlinpoet.FunSpec
import com.squareup.kotlinpoet.KModifier
import com.squareup.kotlinpoet.KModifier.DATA
import com.squareup.kotlinpoet.ParameterSpec
import com.squareup.kotlinpoet.PropertySpec
import com.squareup.kotlinpoet.TypeSpec

/**
 * Generates immutable Kotlin snapshot classes from SHACL shapes.
 *
 * The produced snapshot class is a pure domain value:
 * - No RDF types in the class body or constructor
 * - All properties are eagerly typed (no delegates)
 * - Structural equality, `hashCode`, `toString`, and `copy()` (or `toBuilder()` + `Builder` when JVM parameter slots exceed 255)
 * - `@JvmOverloads` on regular data classes with default parameters for ergonomic Java construction
 * - Optional implementation of the corresponding generated interface (avoiding duplicate Bean Validation `@field:` annotations)
 *
 * A companion [DataClassFactoryGenerator] produces a separate factory file
 * that performs the eager RDF load and registers the factory in OntoMapper.
 */
public class DataClassGenerator(
    private val logger: KSPLogger,
    private val suffix: String,
    private val nestedMode: NestedMode,
    private val implementsInterface: Boolean,
    private val validationAnnotations: ValidationAnnotations,
) {

    /**
     * @param fallbackUnshapedToIri when true, `sh:class` targets without a shape in [model] are typed as IRI strings
     */
    public fun generateDataClasses(model: OntologyModel, packageName: String, fallbackUnshapedToIri: Boolean = false): Map<String, FileSpec> {
        GenerationNames.checkCollisions(model)
        val knownTypes = if (fallbackUnshapedToIri) GenerationNames.knownTypes(model) else null
        val members = GenerationNames.effectiveMembers(model, GenerationNames.superTypes(model))
        checkIriOnlyImplementsInterface(model, members)
        return model.shapes
            .sortedBy { it.targetClass }
            .associateTo(sortedMapOf()) { shape ->
                val name = dataClassName(shape.targetClass, model.context)
                val shapeMembers = members[shape.targetClass].orEmpty()
                name to generateDataClass(shape, shapeMembers, model.context, packageName, knownTypes)
            }
    }

    internal fun dataClassName(classIri: String, context: JsonLdContext): String =
        NamingUtils.domainName(classIri, context) + suffix

    /**
     * [NestedMode.IRI_ONLY] types object references as IRI strings, while the generated interfaces type them with
     * the referenced interface; a data class cannot override such a member, so the combination with
     * [implementsInterface] is rejected (naming the members) instead of generating code that does not compile.
     */
    private fun checkIriOnlyImplementsInterface(
        model: OntologyModel,
        members: Map<String, List<EffectiveMember>>,
    ) {
        if (!implementsInterface || nestedMode != NestedMode.IRI_ONLY) return
        val knownTypes = GenerationNames.knownTypes(model)
        val conflicts = model.shapes.flatMap { shape ->
            members[shape.targetClass].orEmpty().map { it.typing }
                .filter { TypeMapper.valueKind(it, model.context, knownTypes) == ValueKind.OBJECT }
                .map { "${NamingUtils.domainName(shape.targetClass, model.context)}.${NamingUtils.propertyName(it)}" }
        }.distinct().sorted()
        if (conflicts.isEmpty()) return
        throw InvalidConfigurationException(
            config = "nestedMode",
            reason = "NestedMode.IRI_ONLY types object references as IRI strings, but dataClassImplementsInterface = true " +
                "requires the data classes to override interface members typed with the referenced interfaces " +
                "(${conflicts.joinToString()}); use NestedMode.INTERFACE (or DATA_CLASS) with dataClassImplementsInterface, " +
                "or set dataClassImplementsInterface = false to keep IRI_ONLY",
        )
    }

    // ── Per-shape generation ──────────────────────────────────────────────────

    private fun generateDataClass(
        shape: ShaclShape,
        members: List<EffectiveMember>,
        context: JsonLdContext,
        packageName: String,
        knownTypes: Set<String>?,
    ): FileSpec {
        val className = dataClassName(shape.targetClass, context)
        val classType = ClassName(packageName, className)
        val interfaceName = NamingUtils.domainName(shape.targetClass, context)

        val file = FileSpec.builder(packageName, className)
            .addFileComment("GENERATED FILE - DO NOT EDIT\nGenerated from SHACL shape: %L", fileCommentText(shape.shapeIri))

        val classBuilder = TypeSpec.classBuilder(className)
            .addKdoc(
                "%L",
                kdocText(
                    "Immutable record snapshot for [$interfaceName].\n" +
                        "All fields are loaded eagerly from the RDF graph by the companion factory.\n" +
                        "Generated from SHACL shape: ${shape.shapeIri}",
                ),
            )

        if (implementsInterface) {
            classBuilder.addSuperinterface(ClassName(packageName, interfaceName))
        }
        classBuilder.addSuperinterface(ClassName("com.geoknoesis.kastor.gen.runtime", "RdfProjection"))

        if (members.isEmpty()) {
            BuilderDataClassSupport.addEmptyValueMethods(classBuilder, classType)
        } else {
            val descriptors = members.mapIndexed { idx, member ->
                val type = TypeMapper.toKotlinType(member.typing, context, nestedMode, suffix, objectPackage = packageName, knownTypes = knownTypes)
                val annotations = validationAnnotationsForProperty(member, context, knownTypes)
                BuilderDataClassSupport.FieldDescriptor(idx, member, type, annotations)
            }
            val types = descriptors.map { it.type }
            if (BuilderDataClassSupport.needsBuilderFallback(types)) {
                val slots = BuilderDataClassSupport.jvmSlotCount(types)
                logger.info(
                    "Shape <${shape.shapeIri}> requires $slots JVM parameter slots (> ${BuilderDataClassSupport.MAX_JVM_PARAMETER_SLOTS}); " +
                        "emitting immutable builder-backed class $className",
                )
                BuilderDataClassSupport.populateBuilderBackedClass(classBuilder, classType, descriptors, implementsInterface)
            } else {
                populateRegularDataClass(classBuilder, descriptors)
            }
        }

        file.addType(classBuilder.build())
        logger.info("Generated data class: $className")
        return file.build()
    }

    private fun populateRegularDataClass(
        classBuilder: TypeSpec.Builder,
        descriptors: List<BuilderDataClassSupport.FieldDescriptor>,
    ) {
        val constructor = FunSpec.constructorBuilder()
        val fields = descriptors.map { buildConstructorParam(it) }
        if (fields.any { it.first.defaultValue != null }) {
            constructor.addAnnotation(JvmOverloads::class)
        }
        classBuilder.addModifiers(DATA)
        fields.forEach { (param, prop) ->
            constructor.addParameter(param)
            classBuilder.addProperty(prop)
        }
        classBuilder.primaryConstructor(constructor.build())
    }

    private fun buildConstructorParam(
        descriptor: BuilderDataClassSupport.FieldDescriptor,
    ): Pair<ParameterSpec, PropertySpec> {
        val member = descriptor.member
        val property = member.typing
        val name = member.name
        val type = descriptor.type

        val paramBuilder = ParameterSpec.builder(name, type)
        if (Cardinality.isList(property)) paramBuilder.defaultValue("emptyList()")
        else if (!Cardinality.isRequiredSingle(property)) paramBuilder.defaultValue("null")

        descriptor.annotations.forEach { paramBuilder.addAnnotation(it) }

        val description = member.constraints.description.ifBlank { property.description }
        val propBuilder = PropertySpec.builder(name, type)
            .initializer("%N", name)
            .addKdoc("%L", kdocText("$description\nPath: ${member.path}"))

        if (implementsInterface) propBuilder.addModifiers(KModifier.OVERRIDE)

        return paramBuilder.build() to propBuilder.build()
    }

    // ── Validation annotations ────────────────────────────────────────────────

    private fun validationAnnotationsForProperty(
        member: EffectiveMember,
        context: JsonLdContext,
        knownTypes: Set<String>?,
    ): List<AnnotationSpec> {
        // When implementing the generated interface, @get: constraints already live on the interface;
        // omitting @field: avoids double Bean Validation firing on both getter and field.
        if (implementsInterface) return emptyList()
        return ValidationAnnotationSpecs.forMember(
            flavour = validationAnnotations,
            member = member,
            context = context,
            knownTypes = knownTypes,
            nestedMode = nestedMode,
            target = AnnotationSpec.UseSiteTarget.FIELD,
        )
    }
}
