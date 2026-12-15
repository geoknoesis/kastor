// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.gradle.tasks

import com.geoknoesis.kastor.gen.annotations.NestedMode
import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
import com.geoknoesis.kastor.gen.annotations.ValidationMode
import com.geoknoesis.kastor.gen.gradle.GradleKspLogger
import com.geoknoesis.kastor.gen.processor.api.exceptions.GenerationException
import com.geoknoesis.kastor.gen.processor.api.model.JsonLdContext
import com.geoknoesis.kastor.gen.processor.internal.core.GenerationCoordinator
import com.geoknoesis.kastor.gen.processor.internal.parsers.JsonLdContextParser
import com.geoknoesis.kastor.gen.processor.internal.parsers.ShaclParser
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileCollection
import org.gradle.api.file.ProjectLayout
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.ProviderFactory
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.LocalState
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import javax.inject.Inject

/**
 * Gradle task for generating domain interfaces, wrappers, data classes, vocabularies, and DSLs from SHACL and
 * JSON-LD context files.
 *
 * Defaults: [wrapperPackage] and [vocabularyPackage] default to [interfacePackage] (which is required),
 * [dslPackage] to `<interfacePackage>.dsl`, [generateInterfaces]/[generateWrappers] to true,
 * [generateVocabulary] to true exactly when vocabulary name, namespace and prefix are all set,
 * [generateDsl] and [generateDataClass] to false, [dataClassSuffix] to `"Record"`,
 * [dataClassImplementsInterface] to false, [nestedMode] to [NestedMode.INTERFACE],
 * [generateWriteSupport] to false, [validationMode] to [ValidationMode.EMBEDDED], and
 * [validationAnnotations] to [ValidationAnnotations.NONE].
 *
 * The task is all-or-nothing: every file is generated in memory first; parse errors, name collisions or
 * invalid configuration fail the task *before* the output directory is touched. Only then are the files
 * written by the previous run (recorded in a manifest) deleted and the new ones written, so renames —
 * including case-only renames on case-insensitive file systems — never leave stale or missing files.
 */
@CacheableTask
public abstract class OntologyGenerationTask : DefaultTask() {

    @get:Inject
    protected abstract val layout: ProjectLayout

    @get:Inject
    protected abstract val providers: ProviderFactory

    /** Name of the ontology configuration (used in diagnostics). */
    @get:Internal
    public abstract val ontologyName: Property<String>

    @get:Internal
    public abstract val shaclPath: Property<String>

    @get:Internal
    public abstract val contextPath: Property<String>

    /**
     * The SHACL file. Set it to name the file directly; by **convention** it is the file [shaclPath] resolves to: the
     * first of [shaclCandidates] that exists (no value when none does, or when no path is configured). Build scripts
     * can read `shaclFile.get()`.
     */
    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.RELATIVE)
    public abstract val shaclFile: RegularFileProperty

    /**
     * The JSON-LD context; optional (without a context, type and property names come from IRIs and `sh:name`). Set
     * it to name the file directly; by convention it is the file [contextPath] resolves to (see [shaclFile]), and it
     * has no value when no context is configured or the file is missing.
     */
    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.RELATIVE)
    public abstract val contextFile: RegularFileProperty

    /**
     * The locations a relative [shaclPath] may resolve to, in order of precedence: the project directory, then
     * `src/main/resources`. All candidates are confined to the project root.
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    public abstract val shaclCandidates: ConfigurableFileCollection

    /** The locations [contextPath] may resolve to; see [shaclCandidates]. Empty when no context is configured. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    public abstract val contextCandidates: ConfigurableFileCollection

    /** The SHACL file the task reads: [shaclFile] when set, otherwise the first existing [shaclCandidates] entry. */
    @get:Internal
    public val shaclInput: File
        get() = resolveInput("SHACL file", "shaclPath", shaclFile, shaclCandidates)
            ?: throw GradleException("kastorGen ontology '${ontologyName.getOrElse(name)}': shaclPath must be set")

    /** The context file the task reads; throws when no context is configured (see [contextFile]). */
    @get:Internal
    public val contextInput: File
        get() = resolveInput("JSON-LD context", "contextPath", contextFile, contextCandidates)
            ?: throw GradleException("kastorGen ontology '${ontologyName.getOrElse(name)}': no JSON-LD context is configured")

    /**
     * Test hook: called before each generated file is written to the staging directory. Transient, like
     * [fileReplacement]: the configuration cache never serializes the lambda, and a task restored from the cache
     * runs without it.
     */
    @get:Internal
    @Transient
    internal var beforeFileWritten: ((File) -> Unit)? = null

    /**
     * Deletes and moves generated files, retrying transient locks (test hook; null uses the default). Transient so
     * the configuration cache never serializes the lambdas.
     */
    @get:Internal
    @Transient
    internal var fileReplacement: FileReplacement? = null

    init {
        val root = layout.projectDirectory.asFile
        shaclCandidates.from(shaclPath.map { ontologyInputCandidates(root, it) }.orElse(emptyList()))
        contextCandidates.from(contextPath.map { ontologyInputCandidates(root, it) }.orElse(emptyList()))
        shaclFile.convention(firstExisting(shaclPath, root))
        contextFile.convention(firstExisting(contextPath, root))
        manifestFile.convention(
            layout.buildDirectory.file(
                ontologyName.orElse(name).map { "kastor-gen/manifests/$it.manifest" },
            ),
        )
    }

    /**
     * The first existing candidate of [path], as a provider that looks at the file system only when asked for its
     * value (a `ValueSource`: Gradle does not evaluate it to store the configuration cache).
     */
    private fun firstExisting(path: Property<String>, root: File): Provider<RegularFile> {
        val candidates = path.map { value -> ontologyInputCandidates(root, value).map { it.absolutePath } }.orElse(emptyList())
        val found = providers.of(FirstExistingFile::class.java) { spec ->
            spec.parameters.candidates.set(candidates)
            spec.parameters.projectRoot.set(root.absolutePath)
        }
        return layout.file(found.map { File(it) })
    }

    /**
     * The file configured through [explicit], else the first existing file of [candidates]; null when nothing is
     * configured. Called at execution time only.
     */
    private fun resolveInput(what: String, pathProperty: String, explicit: RegularFileProperty, candidates: FileCollection): File? {
        explicit.orNull?.asFile?.let { return it }
        val files = candidates.files
        if (files.isEmpty()) return null
        val root = layout.projectDirectory.asFile
        val found = files.firstOrNull { it.isFile } ?: throw GradleException(
            "kastorGen ontology '${ontologyName.getOrElse(name)}': $what not found for $pathProperty; looked for " +
                files.joinToString(", then ") { it.invariantSeparatorsPath },
        )
        return ensureFileConfinedToRoot(found, root, found.path)
    }

    @get:Input
    @get:Optional
    public abstract val interfacePackage: Property<String>

    @get:Input
    @get:Optional
    public abstract val wrapperPackage: Property<String>

    @get:Input
    @get:Optional
    public abstract val vocabularyPackage: Property<String>

    @get:Input
    @get:Optional
    public abstract val generateInterfaces: Property<Boolean>

    @get:Input
    @get:Optional
    public abstract val generateWrappers: Property<Boolean>

    @get:Input
    @get:Optional
    public abstract val generateVocabulary: Property<Boolean>

    @get:Input
    @get:Optional
    public abstract val vocabularyName: Property<String>

    @get:Input
    @get:Optional
    public abstract val vocabularyNamespace: Property<String>

    @get:Input
    @get:Optional
    public abstract val vocabularyPrefix: Property<String>

    @get:Input
    @get:Optional
    public abstract val generateDsl: Property<Boolean>

    @get:Input
    @get:Optional
    public abstract val dslPackage: Property<String>

    @get:Input
    @get:Optional
    public abstract val dslName: Property<String>

    @get:Input
    @get:Optional
    public abstract val generateDataClass: Property<Boolean>

    @get:Input
    @get:Optional
    public abstract val dataClassSuffix: Property<String>

    @get:Input
    @get:Optional
    public abstract val dataClassImplementsInterface: Property<Boolean>

    @get:Input
    @get:Optional
    public abstract val nestedMode: Property<NestedMode>

    @get:Input
    @get:Optional
    public abstract val generateWriteSupport: Property<Boolean>

    @get:Input
    @get:Optional
    public abstract val validationMode: Property<ValidationMode>

    @get:Input
    @get:Optional
    public abstract val externalValidatorClass: Property<String>

    @get:Input
    @get:Optional
    public abstract val validationAnnotations: Property<ValidationAnnotations>

    @get:OutputDirectory
    public abstract val outputDirectory: DirectoryProperty

    /**
     * Local state file tracking generated relative paths for atomic stale-file cleanup across runs.
     * Kept outside [outputDirectory] so the generated source tree contains only Kotlin sources and
     * remains clean for Gradle's build cache.
     */
    @get:LocalState
    public abstract val manifestFile: RegularFileProperty

    @TaskAction
    public fun generateOntology() {
        val label = ontologyName.getOrElse(name)
        fun fail(message: String, cause: Throwable? = null): Nothing =
            throw GradleException("kastorGen ontology '$label': $message", cause)

        val shaclFile = try {
            resolveInput("SHACL file", "shaclPath", this.shaclFile, shaclCandidates) ?: fail("shaclPath must be set")
        } catch (e: IllegalArgumentException) {
            fail(e.message ?: e.toString(), e)
        }
        val contextFile = try {
            resolveInput("JSON-LD context", "contextPath", this.contextFile, contextCandidates)
        } catch (e: IllegalArgumentException) {
            fail(e.message ?: e.toString(), e)
        }
        val kspLogger = GradleKspLogger(logger)
        fun failOnRecordedErrors() {
            if (kspLogger.errors.isNotEmpty()) fail("generation reported errors:\n  " + kspLogger.errors.joinToString("\n  "))
        }

        val options = resolveOptions { fail(it) }
        logger.info("SHACL file: ${shaclFile.absolutePath}")
        logger.info("Context file: ${contextFile?.absolutePath ?: "(none)"}")
        logger.info("Interface package: ${options.interfacePackage}, wrapper package: ${options.wrapperPackage}")

        val shaclShapes = try {
            shaclFile.inputStream().use(ShaclParser(kspLogger)::parseShacl)
        } catch (e: Exception) {
            fail("cannot read SHACL file ${shaclFile.path}: ${e.message}", e)
        }
        val jsonLdContext = if (contextFile == null) {
            JsonLdContext(prefixes = emptyMap(), typeMappings = emptyMap(), propertyMappings = emptyMap())
        } else {
            try {
                contextFile.inputStream().use(JsonLdContextParser(kspLogger)::parseContext)
            } catch (e: Exception) {
                fail("cannot read JSON-LD context ${contextFile.path}: ${e.message}", e)
            }
        }
        failOnRecordedErrors()
        logger.info("Parsed ${shaclShapes.size} SHACL shapes")

        val files = try {
            generateOntologyFiles(shaclShapes, jsonLdContext, shaclFile, contextFile, options, kspLogger) { fail(it) }
        } catch (e: GenerationException) {
            fail(e.message ?: e.toString(), e)
        } catch (e: IllegalArgumentException) {
            fail(e.message ?: e.toString(), e)
        } catch (e: IllegalStateException) {
            fail(e.message ?: e.toString(), e)
        }
        failOnRecordedErrors()

        val generated = writeOutputAtomically(
            outputDir = outputDirectory.get().asFile,
            manifestFile = manifestFile.get().asFile,
            temporaryDir = temporaryDir,
            files = files,
            beforeFileWritten = beforeFileWritten,
            replacement = fileReplacement ?: FileReplacement(),
            fail = ::fail,
        )
        logger.info("Ontology generation completed: ${generated.size} files")
    }

    private fun resolveOptions(fail: (String) -> Nothing): ResolvedOntologyOptions {
        val ifacePkg = interfacePackage.orNull?.takeIf { it.isNotBlank() } ?: fail("interfacePackage must be set")
        val wrapPkg = wrapperPackage.orNull?.takeIf { it.isNotBlank() } ?: ifacePkg
        val vocabPkg = vocabularyPackage.orNull?.takeIf { it.isNotBlank() } ?: ifacePkg
        val dslPkg = dslPackage.orNull?.takeIf { it.isNotBlank() } ?: "$ifacePkg.dsl"
        val vocabName = vocabularyName.getOrElse("")
        val vocabNamespace = vocabularyNamespace.getOrElse("")
        val vocabPrefix = vocabularyPrefix.getOrElse("")
        val genVocab = generateVocabulary.getOrElse(
            vocabName.isNotBlank() && vocabNamespace.isNotBlank() && vocabPrefix.isNotBlank(),
        )
        val genDsl = generateDsl.getOrElse(false)

        listOf("interfacePackage" to ifacePkg, "wrapperPackage" to wrapPkg).forEach { (key, value) ->
            validatePackageName(key, value)?.let(fail)
        }
        if (genVocab) validatePackageName("vocabularyPackage", vocabPkg)?.let(fail)
        if (genDsl) validatePackageName("dslPackage", dslPkg)?.let(fail)

        return ResolvedOntologyOptions(
            interfacePackage = ifacePkg,
            wrapperPackage = wrapPkg,
            vocabularyPackage = vocabPkg,
            dslPackage = dslPkg,
            generateInterfaces = generateInterfaces.getOrElse(true),
            generateWrappers = generateWrappers.getOrElse(true),
            generateVocabulary = genVocab,
            vocabularyName = vocabName,
            vocabularyNamespace = vocabNamespace,
            vocabularyPrefix = vocabPrefix,
            generateDsl = genDsl,
            dslName = dslName.orNull?.takeIf { it.isNotBlank() },
            generateDataClass = generateDataClass.getOrElse(false),
            dataClassSuffix = dataClassSuffix.getOrElse(GenerationCoordinator.DEFAULT_DATA_CLASS_SUFFIX),
            dataClassImplementsInterface = dataClassImplementsInterface.getOrElse(false),
            nestedMode = nestedMode.getOrElse(NestedMode.INTERFACE),
            generateWriteSupport = generateWriteSupport.getOrElse(false),
            validationMode = validationMode.getOrElse(ValidationMode.EMBEDDED),
            externalValidatorClass = externalValidatorClass.orNull?.takeIf { it.isNotBlank() },
            validationAnnotations = validationAnnotations.getOrElse(ValidationAnnotations.NONE),
        )
    }
}

/** The first of the candidate paths that is an existing confined file; no value when none is. */
internal abstract class FirstExistingFile : ValueSource<String, FirstExistingFile.Parameters> {
    interface Parameters : ValueSourceParameters {
        val candidates: ListProperty<String>
        val projectRoot: Property<String>
    }

    override fun obtain(): String? {
        val root = File(parameters.projectRoot.get())
        return parameters.candidates.get().firstOrNull { candidatePath ->
            val file = File(candidatePath)
            if (!file.isFile) {
                false
            } else {
                ensureFileConfinedToRoot(file, root, candidatePath)
                true
            }
        }
    }
}
