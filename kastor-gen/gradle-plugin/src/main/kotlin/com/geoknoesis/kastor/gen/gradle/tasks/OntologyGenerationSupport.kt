// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.gradle.tasks

import com.geoknoesis.kastor.gen.annotations.NestedMode
import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
import com.geoknoesis.kastor.gen.annotations.ValidationMode
import com.geoknoesis.kastor.gen.gradle.GradleKspLogger
import com.geoknoesis.kastor.gen.gradle.VocabularyGenerator
import com.geoknoesis.kastor.gen.processor.api.model.DslGenerationOptions
import com.geoknoesis.kastor.gen.processor.api.model.InstanceDslRequest
import com.geoknoesis.kastor.gen.processor.api.model.JsonLdContext
import com.geoknoesis.kastor.gen.processor.api.model.OntologyModel
import com.geoknoesis.kastor.gen.processor.api.model.ShaclShape
import com.geoknoesis.kastor.gen.processor.internal.codegen.DataClassFactoryGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.DataClassGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.DataClassWriterGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.InstanceDslGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.InterfaceGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.OntologyWrapperGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.enums.EnumGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.enums.ShaclEnumExtractor
import com.geoknoesis.kastor.gen.processor.internal.core.GenerationCoordinator
import com.geoknoesis.kastor.gen.processor.internal.utils.GenerationNames
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.FileSpec
import com.squareup.kotlinpoet.KModifier
import com.squareup.kotlinpoet.TypeSpec
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.Paths

internal const val GENERATED_MANIFEST = ".kastor-generated-files"
private val DSL_NAME_REGEX = Regex("[a-zA-Z][a-zA-Z0-9]*")
private val PACKAGE_SEGMENT_REGEX = Regex("[A-Za-z_][A-Za-z0-9_]*")

internal data class ResolvedOntologyOptions(
    val interfacePackage: String,
    val wrapperPackage: String,
    val vocabularyPackage: String,
    val dslPackage: String,
    val generateInterfaces: Boolean,
    val generateWrappers: Boolean,
    val generateVocabulary: Boolean,
    val vocabularyName: String,
    val vocabularyNamespace: String,
    val vocabularyPrefix: String,
    val generateDsl: Boolean,
    val dslName: String?,
    val generateDataClass: Boolean,
    val dataClassSuffix: String,
    val dataClassImplementsInterface: Boolean,
    val nestedMode: NestedMode,
    val generateWriteSupport: Boolean,
    val validationMode: ValidationMode,
    val externalValidatorClass: String?,
    val validationAnnotations: ValidationAnnotations,
)

internal fun validatePackageName(key: String, value: String): String? {
    val bad = value.split('.').filter { !it.matches(PACKAGE_SEGMENT_REGEX) || GenerationNames.isKeyword(it) }
    return if (bad.isEmpty()) null
    else "$key '$value' is not a valid Kotlin package name (invalid segment(s): ${bad.joinToString { "'$it'" }})"
}

/** `dcat-us_3.0_context` -> `dcatUs30Context`. */
internal fun deriveOntologyDslName(fileName: String): String {
    val identifier = GenerationNames.memberIdentifier(fileName)
        .filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
    return when {
        identifier.isEmpty() -> "ontology"
        identifier.first().isLetter() -> identifier
        else -> "dsl$identifier"
    }
}

internal fun validateDslName(dslName: String): String? =
    if (dslName.matches(DSL_NAME_REGEX)) null
    else "dslName '$dslName' must match ${DSL_NAME_REGEX.pattern}"

/**
 * Where an ontology input [path] may be: itself when absolute (confined to [root]), otherwise the project directory
 * and then `src/main/resources`. A blank path has no candidates.
 *
 * Rejects `..` traversal, rooted paths outside [root], and symbolic links resolving outside [root], matching
 * `OntologyFileReader` in `:kastor-gen:processor`.
 */
internal fun ontologyInputCandidates(root: File, path: String): List<File> {
    if (path.isBlank()) return emptyList()
    val requestedFile = File(path)
    val requestedPath = try {
        Paths.get(path)
    } catch (e: InvalidPathException) {
        throw IllegalArgumentException("Invalid ontology path '$path': ${e.message}", e)
    }
    if (isAbsoluteOrRooted(path, requestedFile, requestedPath)) {
        return listOf(resolveContainedAbsolute(root, requestedPath, path))
    }
    val normalizedRelative = requestedPath.normalize()
    require(normalizedRelative.nameCount == 0 || normalizedRelative.getName(0).toString() != "..") {
        "Ontology path '$path' escapes project root '${root.path}'."
    }
    return listOf(root, File(root, "src/main/resources")).map { base ->
        resolveContainedRelative(root, base, normalizedRelative, path)
    }
}

/**
 * Lexically verifies that [file] lies within [projectRoot] without touching the filesystem, so it is safe to call
 * during Gradle configuration without creating configuration-cache file-system inputs.
 */
internal fun ensurePathLexicallyConfinedToRoot(file: File, projectRoot: File, rawPath: String): File {
    val normalizedRoot = projectRoot.toPath().toAbsolutePath().normalize()
    val normalizedCandidate = file.toPath().toAbsolutePath().normalize()
    require(normalizedCandidate.startsWith(normalizedRoot)) {
        "Ontology path '$rawPath' escapes project root '${projectRoot.path}'."
    }
    return file
}

internal fun ensureFileConfinedToRoot(file: File, projectRoot: File, rawPath: String): File {
    ensurePathLexicallyConfinedToRoot(file, projectRoot, rawPath)
    val normalizedRoot = projectRoot.toPath().toAbsolutePath().normalize()
    val normalizedCandidate = file.toPath().toAbsolutePath().normalize()
    if (Files.isSymbolicLink(normalizedCandidate)) {
        val linkTarget = normalizedCandidate.parent.resolve(Files.readSymbolicLink(normalizedCandidate)).normalize()
        require(linkTarget.startsWith(normalizedRoot)) {
            "Ontology path '$rawPath' resolves outside project root '${projectRoot.path}'."
        }
    }
    if (Files.exists(normalizedRoot) && Files.exists(normalizedCandidate)) {
        val realRoot = normalizedRoot.toRealPath()
        val realCandidate = normalizedCandidate.toRealPath()
        require(realCandidate.startsWith(realRoot)) {
            "Ontology path '$rawPath' resolves outside project root '${projectRoot.path}'."
        }
    }
    return file
}

private fun isAbsoluteOrRooted(path: String, file: File, nioPath: Path): Boolean =
    file.isAbsolute ||
        nioPath.isAbsolute ||
        nioPath.root != null ||
        path.startsWith("/") ||
        path.startsWith("\\") ||
        (path.length >= 2 && path[0].isLetter() && path[1] == ':')

private fun resolveContainedAbsolute(projectRoot: File, requestedPath: Path, rawPath: String): File {
    val normalizedCandidate = requestedPath.toAbsolutePath().normalize().toFile()
    return ensurePathLexicallyConfinedToRoot(normalizedCandidate, projectRoot, rawPath)
}

private fun resolveContainedRelative(
    projectRoot: File,
    base: File,
    normalizedRelative: Path,
    rawPath: String,
): File {
    val normalizedBase = base.toPath().toAbsolutePath().normalize()
    val resolved = normalizedBase.resolve(normalizedRelative).normalize()
    require(resolved.startsWith(normalizedBase)) {
        "Ontology path '$rawPath' escapes allowed root '${base.path}'."
    }
    return ensurePathLexicallyConfinedToRoot(resolved.toFile(), projectRoot, rawPath)
}

internal fun generateOntologyFiles(
    shaclShapes: List<ShaclShape>,
    jsonLdContext: JsonLdContext,
    shaclFile: File,
    contextFile: File?,
    options: ResolvedOntologyOptions,
    kspLogger: GradleKspLogger,
    fail: (String) -> Nothing,
): List<FileSpec> {
    if (options.generateDataClass && options.dataClassSuffix.isBlank() &&
        (options.generateInterfaces || options.generateWrappers || options.dataClassImplementsInterface)
    ) {
        fail(
            "dataClassSuffix must not be empty when data classes are generated together with interfaces/wrappers " +
                "in package '${options.interfacePackage}'; use e.g. \"${GenerationCoordinator.DEFAULT_DATA_CLASS_SUFFIX}\"",
        )
    }
    if (options.dataClassImplementsInterface && !options.generateInterfaces) {
        kspLogger.warn(
            "dataClassImplementsInterface = true but generateInterfaces = false; " +
                "the interfaces must exist in '${options.interfacePackage}'",
        )
    }

    val fullModel = OntologyModel(shaclShapes, jsonLdContext)
    GenerationNames.renamedTypeWarnings(fullModel).forEach { kspLogger.warn(it) }
    val enriched = ShaclEnumExtractor(kspLogger).enrich(fullModel)
    val files = mutableListOf<FileSpec>()

    if (options.generateInterfaces || options.generateWrappers || options.generateDataClass) {
        GenerationNames.checkCollisions(enriched)
        files += EnumGenerator(kspLogger).generateEnums(enriched, options.interfacePackage).values
    }
    if (options.generateInterfaces) {
        files += InterfaceGenerator(kspLogger, options.validationAnnotations)
            .generateInterfaces(enriched, options.interfacePackage, fallbackUnshapedToIri = true).values
    }
    if (options.generateWrappers) {
        files += generateWrappersWithStubs(enriched, options, kspLogger)
    }
    if (options.generateDataClass) {
        files += generateDataClassesAndFactories(enriched, options, kspLogger)
    }
    if (options.generateVocabulary) {
        if (options.vocabularyName.isBlank()) fail("vocabularyName is required when generateVocabulary is true")
        if (options.vocabularyNamespace.isBlank()) fail("vocabularyNamespace is required when generateVocabulary is true")
        if (options.vocabularyPrefix.isBlank()) fail("vocabularyPrefix is required when generateVocabulary is true")
        files += VocabularyGenerator(kspLogger).generateVocabularyFile(
            shaclShapes, jsonLdContext,
            options.vocabularyName, options.vocabularyNamespace, options.vocabularyPrefix, options.vocabularyPackage,
        )
    }
    if (options.generateDsl) {
        val actualDslName = options.dslName?.takeIf { it.isNotBlank() }
            ?.also { validateDslName(it)?.let(fail) }
            ?: deriveOntologyDslName((contextFile ?: shaclFile).nameWithoutExtension)
        files += InstanceDslGenerator(kspLogger).generate(
            InstanceDslRequest(
                dslName = actualDslName,
                ontologyModel = enriched,
                packageName = options.dslPackage,
                options = DslGenerationOptions(
                    validation = DslGenerationOptions.ValidationConfig(
                        enabled = options.validationMode != ValidationMode.NONE,
                        mode = options.validationMode,
                    ),
                ),
            ),
        )
    }
    GenerationNames.checkUniqueFiles(files)
    return files
}

private fun generateWrappersWithStubs(
    enriched: OntologyModel,
    options: ResolvedOntologyOptions,
    kspLogger: GradleKspLogger,
): List<FileSpec> {
    val wrappers = OntologyWrapperGenerator(kspLogger, options.validationMode, options.externalValidatorClass)
        .generateWrappers(enriched, options.wrapperPackage, options.interfacePackage, fallbackUnshapedToIri = true)
    val result = mutableListOf<FileSpec>()
    result += wrappers.values
    if (options.wrapperPackage != options.interfacePackage) {
        // OntoMapper looks for <Interface>Wrapper / <Interface>Factory next to the interface; this stub
        // loads the wrapper from its own package so it registers itself.
        wrappers.keys.forEach { wrapper ->
            val factoryName = wrapper.removeSuffix("Wrapper") + "Factory"
            result += FileSpec.builder(options.interfacePackage, factoryName)
                .addFileComment("GENERATED FILE - DO NOT EDIT")
                .addType(
                    TypeSpec.objectBuilder(factoryName)
                        .addModifiers(KModifier.INTERNAL)
                        .addInitializerBlock(
                            CodeBlock.builder().addStatement("Class.forName(%S)", "${options.wrapperPackage}.$wrapper").build(),
                        )
                        .build(),
                )
                .build()
        }
    }
    return result
}

private fun generateDataClassesAndFactories(
    enriched: OntologyModel,
    options: ResolvedOntologyOptions,
    kspLogger: GradleKspLogger,
): List<FileSpec> {
    val dcGenerator = DataClassGenerator(
        logger = kspLogger,
        suffix = options.dataClassSuffix,
        nestedMode = options.nestedMode,
        implementsInterface = options.dataClassImplementsInterface,
        validationAnnotations = options.validationAnnotations,
    )
    val writerGen = if (options.generateWriteSupport) {
        DataClassWriterGenerator(kspLogger, options.dataClassSuffix, options.nestedMode)
    } else null
    val factoryGenerator = DataClassFactoryGenerator(
        logger = kspLogger,
        suffix = options.dataClassSuffix,
        nestedMode = options.nestedMode,
        writerGenerator = writerGen,
    )
    return dcGenerator.generateDataClasses(enriched, options.interfacePackage, fallbackUnshapedToIri = true).values.toList() +
        factoryGenerator.generateFactories(enriched, options.interfacePackage, fallbackUnshapedToIri = true).values.toList()
}

internal fun validateManifestEntries(
    outputRoot: Path,
    entries: List<String>,
    fail: (String) -> Nothing,
): List<Path> {
    val realRoot = if (Files.exists(outputRoot)) outputRoot.toRealPath() else outputRoot
    return entries.map { relative ->
        val candidate = outputRoot.resolve(relative).normalize()
        if (!candidate.startsWith(outputRoot) || candidate == outputRoot) {
            fail("generated-files manifest escapes the output directory: $relative")
        }
        if (Files.isSymbolicLink(candidate)) {
            fail("generated-files manifest entry is a symbolic link and will not be deleted: $relative")
        }
        if (Files.exists(candidate)) {
            val realCandidate = candidate.toRealPath()
            if (!realCandidate.startsWith(realRoot) || realCandidate == realRoot) {
                fail("generated-files manifest escapes the output directory via symbolic link: $relative")
            }
        }
        candidate
    }
}

internal fun writeOutputAtomically(
    outputDir: File,
    manifestFile: File,
    temporaryDir: File,
    files: List<FileSpec>,
    beforeFileWritten: ((File) -> Unit)?,
    replacement: FileReplacement,
    fail: (String, Throwable?) -> Nothing,
): List<String> {
    val root = outputDir.toPath().toAbsolutePath().normalize()
    val legacyManifest = File(outputDir, GENERATED_MANIFEST)
    val manifest = manifestFile

    // 1. Validate every entry of the previous manifest (and any legacy dotfile inside outputDir) before deleting anything.
    val previousEntries = buildList {
        if (manifest.exists()) addAll(manifest.readLines().filter { it.isNotBlank() })
        if (legacyManifest.exists()) addAll(legacyManifest.readLines().filter { it.isNotBlank() })
    }.distinct()
    val previous = validateManifestEntries(root, previousEntries) { fail(it, null) }

    // 2. Write the complete new output to a staging directory: an IO failure leaves previous output untouched.
    val staging = File(temporaryDir, "staging")
    val generated = try {
        staging.deleteRecursively()
        staging.mkdirs()
        files.map { spec ->
            val relative = spec.packageName.replace('.', '/') + "/" + spec.name + ".kt"
            beforeFileWritten?.invoke(File(staging, relative))
            spec.writeTo(staging)
            relative
        }.sorted()
    } catch (e: Exception) {
        staging.deleteRecursively()
        fail("cannot write generated files: ${e.message}", e)
    }

    // 3. Atomic tracked replacement.
    try {
        outputDir.mkdirs()
        manifest.parentFile?.mkdirs()
        manifest.writeText((previousEntries + generated).distinct().sorted().joinToString("\n"))
        previous.forEach { replacement.delete(it) }
        generated.forEach { relative ->
            val target = File(outputDir, relative).toPath()
            Files.createDirectories(target.parent)
            replacement.move(File(staging, relative).toPath(), target)
        }
        manifest.writeText(generated.joinToString("\n"))
        if (legacyManifest.exists()) legacyManifest.delete()
    } catch (e: IOException) {
        fail(
            "cannot replace the generated files in ${outputDir.path} (${e.javaClass.simpleName}: ${e.message}); " +
                "the output may be incomplete. Close programs holding the files and re-run the task: every file " +
                "written so far is tracked and will be replaced.",
            e,
        )
    } finally {
        staging.deleteRecursively()
    }
    return generated
}
