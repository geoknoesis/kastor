// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.internal.codegen

import com.geoknoesis.kastor.gen.annotations.ValidationMode
import com.geoknoesis.kastor.gen.processor.api.model.EnumMemberKind
import com.geoknoesis.kastor.gen.processor.api.model.EnumModel
import com.geoknoesis.kastor.gen.processor.api.model.OntologyModel
import com.geoknoesis.kastor.gen.processor.api.model.ShaclProperty
import com.geoknoesis.kastor.gen.processor.api.model.ShaclShape
import com.geoknoesis.kastor.gen.processor.internal.utils.Cardinality
import com.geoknoesis.kastor.gen.processor.internal.utils.CodegenConstants
import com.geoknoesis.kastor.gen.processor.internal.utils.EffectiveMember
import com.geoknoesis.kastor.gen.processor.internal.utils.GenerationNames
import com.geoknoesis.kastor.gen.processor.internal.utils.KotlinPoetUtils
import com.geoknoesis.kastor.gen.processor.internal.utils.NamingUtils
import com.geoknoesis.kastor.gen.processor.internal.utils.TypeMapper
import com.geoknoesis.kastor.gen.processor.internal.utils.ValueKind
import com.geoknoesis.kastor.gen.processor.internal.utils.fileCommentText
import com.geoknoesis.kastor.gen.processor.internal.utils.kdocText
import com.google.devtools.ksp.processing.KSPLogger
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.FileSpec
import com.squareup.kotlinpoet.FunSpec
import com.squareup.kotlinpoet.KModifier.INTERNAL
import com.squareup.kotlinpoet.KModifier.OVERRIDE
import com.squareup.kotlinpoet.KModifier.PRIVATE
import com.squareup.kotlinpoet.MemberName
import com.squareup.kotlinpoet.ParameterSpec
import com.squareup.kotlinpoet.PropertySpec
import com.squareup.kotlinpoet.TypeSpec
import com.squareup.kotlinpoet.asTypeName
import com.squareup.kotlinpoet.joinToCode

/** Alias under which generated wrappers import the runtime `writeToGraph` extension (their member shadows the name). */
private const val WRITE_TO_GRAPH_ALIAS = "kastorWriteToGraph"

/**
 * Generator for Kotlin wrapper classes from SHACL shapes and JSON-LD context using KotlinPoet.
 * Creates RDF-backed wrapper implementations.
 *
 * The generator is stateless: all per-call information travels in an immutable context, so one instance
 * can be reused (also concurrently) for different models and packages.
 */
public class OntologyWrapperGenerator(
    private val logger: KSPLogger,
    private val validationMode: ValidationMode = ValidationMode.EMBEDDED,
    private val externalValidatorClass: String? = null,
    private val strictEmbeddedValidation: Boolean = false,
) {

    private class Ctx(
        val model: OntologyModel,
        val packageName: String,
        val domainPackage: String,
        val knownTypes: Set<String>?,
        val enumsByName: Map<String, EnumModel>,
        val members: Map<String, List<EffectiveMember>>,
        val embeddedValidation: EmbeddedValidationGenerator?,
    )

    private val runtime = CodegenConstants.RUNTIME_PACKAGE
    private val iriClass = ClassName(CodegenConstants.RDF_PACKAGE, "Iri")
    private val mutableGraphClass = ClassName(CodegenConstants.RDF_PACKAGE, "MutableRdfGraph")
    private val rdfResourceClass = ClassName(CodegenConstants.RDF_PACKAGE, "RdfResource")
    private val rdfBackedClass = ClassName(runtime, "RdfBacked")
    private val graphOps = ClassName(runtime, "KastorGraphOps")
    private val materializationPolicy = ClassName(runtime, "MaterializationPolicy")
    private val ontoMapperClass = ClassName(runtime, "OntoMapper")
    private val rdfRefClass = ClassName(runtime, "RdfRef")
    private val defaultRdfHandleClass = ClassName(runtime, "DefaultRdfHandle")
    private val lazyThreadSafetyMode = ClassName("kotlin", "LazyThreadSafetyMode")

    /**
     * Generates Kotlin wrapper code from SHACL shapes.
     *
     * @param ontologyModel The combined SHACL + JSON-LD model
     * @param packageName The target package name
     * @param interfacePackage package of the generated domain interfaces and enums
     * @param fallbackUnshapedToIri when true, `sh:class` targets without a shape are exposed as IRI strings
     * @return Map of wrapper class names to generated FileSpec
     */
    public fun generateWrappers(
        ontologyModel: OntologyModel,
        packageName: String,
        interfacePackage: String = packageName,
        fallbackUnshapedToIri: Boolean = false,
    ): Map<String, FileSpec> {
        GenerationNames.checkCollisions(ontologyModel)
        val knownTypes = if (fallbackUnshapedToIri) GenerationNames.knownTypes(ontologyModel) else null
        val embedded = if (validationMode == ValidationMode.EMBEDDED) {
            EmbeddedValidationGenerator(logger, ontologyModel, packageName, knownTypes, strictEmbeddedValidation)
        } else null
        val ctx = Ctx(
            model = ontologyModel,
            packageName = packageName,
            domainPackage = interfacePackage,
            knownTypes = knownTypes,
            enumsByName = ontologyModel.enums.associateBy { it.name },
            members = GenerationNames.effectiveMembers(ontologyModel, GenerationNames.superTypes(ontologyModel)),
            embeddedValidation = embedded,
        )
        val wrappers = sortedMapOf<String, FileSpec>()

        ontologyModel.shapes.sortedBy { it.targetClass }.forEach { shape ->
            val wrapperName = "${NamingUtils.domainName(shape.targetClass, ontologyModel.context)}Wrapper"
            wrappers[wrapperName] = generateWrapper(shape, ctx)
            logger.info("Generated wrapper: $wrapperName")
        }

        return wrappers
    }

    private fun generateWrapper(shape: ShaclShape, ctx: Ctx): FileSpec {
        val context = ctx.model.context
        val interfaceName = NamingUtils.domainName(shape.targetClass, context)
        val wrapperName = "${interfaceName}Wrapper"
        val members = ctx.members[shape.targetClass].orEmpty()

        val fileBuilder = FileSpec.builder(ctx.packageName, wrapperName)
            .addFileComment("GENERATED FILE - DO NOT EDIT\nGenerated from SHACL shape: %L", fileCommentText(shape.shapeIri))

        // The member writeToGraph delegates to the runtime extension of the same name, imported under an alias.
        fileBuilder.addAliasedImport(MemberName(CodegenConstants.RUNTIME_PACKAGE, "writeToGraph"), WRITE_TO_GRAPH_ALIAS)

        val classBuilder = TypeSpec.classBuilder(wrapperName)
            .addModifiers(INTERNAL)
            .addKdoc("%L", kdocText("RDF-backed wrapper for $interfaceName\nGenerated from SHACL shape: ${shape.shapeIri}"))
            .primaryConstructor(
                FunSpec.constructorBuilder()
                    .addParameter("input", ClassName(runtime, "RdfHandle"))
                    .addModifiers(PRIVATE)
                    .build(),
            )
            .addSuperinterface(ClassName(ctx.domainPackage, interfaceName))
            .addSuperinterface(rdfBackedClass)

        val companionBuilder = TypeSpec.companionObjectBuilder()

        // Known predicates set, shared by all instances - sorted by path IRI for deterministic output
        companionBuilder.addProperty(
            PropertySpec.builder("KNOWN", KotlinPoetUtils.setOf(iriClass))
                .addModifiers(PRIVATE)
                .initializer("setOf(%L)", members.map { it.path }.distinct().map { CodeBlock.of("%T(%S)", iriClass, it) }.joinToCode(", "))
                .build(),
        )

        val validationContextClass = ClassName(runtime, "ValidationContext")
        val rdfInitBlock = when (validationMode) {
            ValidationMode.NONE -> CodeBlock.of(
                "lazy(%T.PUBLICATION) {\n" +
                    "  if (input is %T) input.withKnownPredicates(KNOWN) else input\n" +
                    "}",
                lazyThreadSafetyMode,
                defaultRdfHandleClass,
            )
            ValidationMode.EMBEDDED, ValidationMode.EXTERNAL -> CodeBlock.of(
                "lazy(%T.PUBLICATION) {\n" +
                    "  val generatedValidation = object : %T {\n" +
                    "    override fun validate(data: %T, focus: %T): %T = this@%N.validate()\n" +
                    "    override fun close() = Unit\n" +
                    "  }\n" +
                    "  if (input is %T) input.withKnownPredicatesAndValidation(KNOWN, generatedValidation) else input\n" +
                    "}",
                lazyThreadSafetyMode,
                validationContextClass,
                ClassName("com.geoknoesis.kastor.rdf", "RdfGraph"),
                ClassName("com.geoknoesis.kastor.rdf", "RdfTerm"),
                ClassName(runtime, "ValidationResult"),
                wrapperName,
                defaultRdfHandleClass,
            )
        }

        classBuilder.addProperty(
            PropertySpec.builder("rdf", ClassName(runtime, "RdfHandle"))
                .addModifiers(OVERRIDE)
                .delegate(rdfInitBlock)
                .build(),
        )

        members.forEach { member ->
            classBuilder.addProperty(generatePropertyImplementation(member.typing, ctx, shape.shapeIri))
        }

        when (validationMode) {
            ValidationMode.NONE -> Unit
            ValidationMode.EXTERNAL -> {
                require(externalValidatorClass != null) {
                    "EXTERNAL validation mode requires externalValidatorClass to be specified"
                }
                classBuilder.addFunction(generateExternalValidation())
            }
            ValidationMode.EMBEDDED -> {
                classBuilder.addFunction(
                    ctx.embeddedValidation!!.generate(shape, members.filter { it.primaryForPath }, companionBuilder),
                )
            }
        }

        generateWriteToGraphFunctions().forEach { classBuilder.addFunction(it) }

        val mappingEntries = members.map { it.typing }.map { property ->
            val jsonLdName = context.propertyMappings.entries
                .filter { it.value.id.value == property.path }
                .minByOrNull { it.key }
                ?.key
                ?: property.name
            CodeBlock.of("%S to %T(%S)", jsonLdName, iriClass, property.path)
        }
        companionBuilder.addProperty(
            PropertySpec.builder("propertyMappings", KotlinPoetUtils.mapOf(String::class.asTypeName(), iriClass))
                .addKdoc("Mapping metadata: JSON-LD property names → RDF predicate IRIs")
                .initializer("mapOf(%L)", mappingEntries.joinToCode(", "))
                .build(),
        )

        companionBuilder.addInitializerBlock(
            CodeBlock.builder().addStatement(
                "%T.register(%T::class.java) { handle -> %T(handle) }",
                ontoMapperClass,
                ClassName(ctx.domainPackage, interfaceName),
                ClassName(ctx.packageName, wrapperName),
            ).build(),
        )

        classBuilder.addType(companionBuilder.build())
        fileBuilder.addType(classBuilder.build())

        return fileBuilder.build()
    }

    private fun generateExternalValidation(): FunSpec {
        val validatorRef = externalValidatorClass?.takeIf { it.isNotBlank() }
        val functionBuilder = FunSpec.builder("validate")
            .returns(ClassName(runtime, "ValidationResult"))

        if (validatorRef != null) {
            require(EXTERNAL_VALIDATOR_FQN.matches(validatorRef)) {
                "Invalid externalValidatorClass '$validatorRef': must be a fully-qualified class name (e.g. com.example.MyValidator)"
            }
            val validatorType = ClassName.bestGuess(validatorRef)
            functionBuilder.addStatement(
                "return %T.validate(%T::class.java, rdf.graph, rdf.node) { %T() }",
                ClassName(runtime, "SharedValidators"), validatorType, validatorType,
            )
        } else {
            functionBuilder.addStatement("return rdf.validate()")
        }

        return functionBuilder.build()
    }

    private fun generatePropertyImplementation(property: ShaclProperty, ctx: Ctx, shapeIri: String): PropertySpec {
        val context = ctx.model.context
        val propertyName = NamingUtils.propertyName(property)
        val kotlinType = TypeMapper.toKotlinType(property, context, objectPackage = ctx.domainPackage, knownTypes = ctx.knownTypes)

        val propertyBuilder = PropertySpec.builder(propertyName, kotlinType)
            .addModifiers(OVERRIDE)
            .addKdoc("%L", kdocText("${property.description}\nPath: ${property.path}"))

        val initializer = valuesInitializer(property, ctx, shapeIri)

        propertyBuilder.delegate(
            CodeBlock.builder()
                .add("%T.lazyWithCurrentPolicy {\n", materializationPolicy).indent()
                .add(initializer)
                .unindent().add("\n}")
                .build(),
        )

        return propertyBuilder.build()
    }

    private fun valuesInitializer(property: ShaclProperty, ctx: Ctx, shapeIri: String): CodeBlock {
        val context = ctx.model.context
        val path = property.path
        val label = "${NamingUtils.propertyName(property)} <$path> of shape <$shapeIri>"
        return when (TypeMapper.valueKind(property, context, ctx.knownTypes)) {
            ValueKind.ENUM -> {
                val enum = ctx.enumsByName.getValue(property.enumName!!)
                val enumType = ClassName(ctx.domainPackage, enum.name)
                val base = if (enum.memberKind == EnumMemberKind.IRI) {
                    CodeBlock.of("%T.getIriValues(rdf.graph, rdf.node, %T(%S), %S).map { %T.from(it) }", graphOps, iriClass, path, label, enumType)
                } else {
                    CodeBlock.of("%T.getLiteralValues(rdf.graph, rdf.node, %T(%S), %S).map { %T.from(it.lexical) }", graphOps, iriClass, path, label, enumType)
                }
                cardinalityWrap(base, property, label)
            }
            ValueKind.IRI -> cardinalityWrap(
                if (TypeMapper.isResourceReference(property)) {
                    CodeBlock.of("%T.getResourceValues(rdf.graph, rdf.node, %T(%S), %S)", graphOps, iriClass, path, label)
                } else {
                    CodeBlock.of("%T.getIriValues(rdf.graph, rdf.node, %T(%S), %S).map { it.value }", graphOps, iriClass, path, label)
                },
                property, label,
            )
            ValueKind.OBJECT -> {
                val target = ClassName(ctx.domainPackage, NamingUtils.domainName(property.targetClass!!, context))
                cardinalityWrap(
                    CodeBlock.of(
                        "%T.getObjectValues(rdf.graph, rdf.node, %T(%S), %S) { child ->\n⇥%T.materialize(%T(child, rdf.graph), %T::class.java)\n⇤}",
                        graphOps, iriClass, path, label, ontoMapperClass, rdfRefClass, target,
                    ),
                    property, label,
                )
            }
            ValueKind.LITERAL -> {
                val mapping = TypeMapper.literalMapping(property.datatype)
                val values = CodeBlock.of("%T.getLiteralValues(rdf.graph, rdf.node, %T(%S), %S)", graphOps, iriClass, path, label)
                val base = if (mapping.isString) CodeBlock.of("%L.map { it.lexical }", values)
                else CodeBlock.of(
                    "%L.mapNotNull { lit -> %L ?: %T.illTyped(lit, %S, %S) }",
                    values, mapping.decode(CodeBlock.of("lit")), materializationPolicy, label, mapping.expectedDescription(),
                )
                cardinalityWrap(base, property, label)
            }
        }
    }

    private fun cardinalityWrap(base: CodeBlock, property: ShaclProperty, label: String): CodeBlock =
        when {
            Cardinality.isList(property) && Cardinality.isRequired(property) ->
                CodeBlock.of("%L.ifEmpty { %T.missingRequired(%S) }", base, materializationPolicy, label)
            Cardinality.isList(property) -> base
            Cardinality.isRequiredSingle(property) ->
                CodeBlock.of("%L.firstOrNull() ?: %T.missingRequired(%S)", base, materializationPolicy, label)
            else -> CodeBlock.of("%L.firstOrNull()", base)
        }

    /**
     * Emits Kotlin and Java-callable `writeToGraph` overloads. The 1-arg and `subjectIri: String` overloads avoid
     * Kotlin inline-value-class JVM name mangling on `Iri?` so Java callers can invoke them directly.
     */
    private fun generateWriteToGraphFunctions(): List<FunSpec> {
        val noSubject = FunSpec.builder("writeToGraph")
            .addKdoc(
                "Writes the CBD (Concise Bounded Description) closure of this instance to [targetGraph], " +
                    "using `rdf.node` as subject (Java-callable overload without inline `Iri` mangling).",
            )
            .addParameter("targetGraph", mutableGraphClass)
            .returns(rdfResourceClass)
            .addStatement("val backed: %T = this", rdfBackedClass)
            .addStatement("return backed.%N(targetGraph, null)", WRITE_TO_GRAPH_ALIAS)
            .build()

        val withIri = FunSpec.builder("writeToGraph")
            .addKdoc(
                "Writes the CBD (Concise Bounded Description) closure of this instance to [targetGraph].\n\n" +
                    "@param targetGraph The mutable graph to write triples to\n" +
                    "@param subject Optional subject IRI. If null, uses rdf.node (a fresh blank node when it is one)\n" +
                    "@return the subject the description was written for\n" +
                    "@throws IllegalArgumentException if subject is required but not available",
            )
            .addParameter(ParameterSpec.builder("targetGraph", mutableGraphClass).build())
            .addParameter(ParameterSpec.builder("subject", iriClass.copy(nullable = true)).build())
            .returns(rdfResourceClass)
            .addStatement("val backed: %T = this", rdfBackedClass)
            .addStatement("return backed.%N(targetGraph, subject)", WRITE_TO_GRAPH_ALIAS)
            .build()

        val withSubjectIri = FunSpec.builder("writeToGraph")
            .addKdoc(
                "Writes the CBD (Concise Bounded Description) closure of this instance to [targetGraph] under " +
                    "[subjectIri] (Java-callable overload without inline `Iri` mangling).",
            )
            .addParameter("targetGraph", mutableGraphClass)
            .addParameter("subjectIri", String::class)
            .returns(rdfResourceClass)
            .addStatement("val backed: %T = this", rdfBackedClass)
            .addStatement("return backed.%N(targetGraph, %T(subjectIri))", WRITE_TO_GRAPH_ALIAS, iriClass)
            .build()

        return listOf(noSubject, withIri, withSubjectIri)
    }

    private companion object {
        val EXTERNAL_VALIDATOR_FQN = Regex("^[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+$")
    }
}
