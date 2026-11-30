// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.gradle

import com.geoknoesis.kastor.gen.gradle.tasks.OntologyGenerationTask
import org.gradle.api.GradleException
import org.gradle.api.Named
import org.gradle.api.NamedDomainObjectCollection
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.file.SourceDirectorySet
import org.gradle.api.provider.Provider

/**
 * Gradle plugin for Kastor Gen ontology generation.
 *
 * This plugin provides tasks to generate domain interfaces and wrappers
 * from SHACL and JSON-LD context files without requiring annotations.
 * Supports both single and multiple ontology configurations.
 *
 * Generated sources are added to the `main` Kotlin source set of `org.jetbrains.kotlin.jvm` projects and to the
 * `main` compilation of every JVM target of `org.jetbrains.kotlin.multiplatform` projects (e.g. `jvm()` or
 * `jvm("desktop")`; the generated code is JVM-only). Other project types (including Android) are not supported: a
 * project that configures ontologies without one of those plugins fails at configuration time. The
 * `generateOntology<Name>` tasks still work there; add their `outputDirectory` to a source set manually.
 */
public class OntoMapperPlugin : Plugin<Project> {

    override fun apply(project: Project) {
        // The extension and its Gradle-managed container of ontology configurations.
        val extension = project.extensions.create("kastorGen", OntoMapperExtension::class.java)
        val ontologyContainer = extension.ontologies

        val mainTask = project.tasks.register("generateOntology") {
            it.group = "kastor-gen"
            it.description = "Generate interfaces and wrappers for all configured ontologies"
        }
        val seenNames = HashMap<String, String>()
        ontologyContainer.configureEach { config ->
            require(config.name.matches(Regex("[A-Za-z][A-Za-z0-9_-]*"))) { "Invalid ontology name: ${config.name}" }
            val existing = seenNames.putIfAbsent(config.name.lowercase(), config.name)
            require(existing == null || existing == config.name) {
                "Duplicate ontology names '$existing' and '${config.name}' differ only in case; " +
                    "their task names or output directories would collide on case-insensitive file systems."
            }
            val taskName = "generateOntology${config.name.replaceFirstChar { it.uppercaseChar() }}"
            val defaultOutput = project.layout.buildDirectory.dir("generated/sources/kastor-gen/${config.name}")
            val generation = project.tasks.register(taskName, OntologyGenerationTask::class.java) { task ->
                task.group = "kastor-gen"
                task.description = "Generate ontology ${config.name}"
                task.ontologyName.set(config.name)
                // Lazy wiring: the task reads each setting when it needs it, so a value assigned after the task was
                // realized is used. An unassigned setting has no value and the task's documented default applies.
                task.shaclPath.set(config.shaclPath)
                task.contextPath.set(config.contextPath.filter { it.isNotBlank() }) // optional
                task.interfacePackage.set(config.interfacePackage)
                task.wrapperPackage.set(config.wrapperPackage)
                task.vocabularyPackage.set(config.vocabularyPackage)
                task.generateInterfaces.set(config.generateInterfaces)
                task.generateWrappers.set(config.generateWrappers)
                task.generateVocabulary.set(config.generateVocabulary)
                task.vocabularyName.set(config.vocabularyName)
                task.vocabularyNamespace.set(config.vocabularyNamespace)
                task.vocabularyPrefix.set(config.vocabularyPrefix)
                task.generateDsl.set(config.generateDsl)
                task.dslPackage.set(config.dslPackage)
                task.dslName.set(config.dslName)
                task.generateDataClass.set(config.generateDataClass)
                task.dataClassSuffix.set(config.dataClassSuffix)
                task.dataClassImplementsInterface.set(config.dataClassImplementsInterface)
                task.nestedMode.set(config.nestedMode)
                task.generateWriteSupport.set(config.generateWriteSupport)
                task.validationMode.set(config.validationMode)
                task.externalValidatorClass.set(config.externalValidatorClass.filter { it.isNotBlank() })
                task.validationAnnotations.set(config.validationAnnotations)
                task.outputDirectory.set(config.outputDirectory.dir(config.name).orElse(defaultOutput))
            }
            mainTask.configure { it.dependsOn(generation) }
            KotlinSourceSetWiring.wire(project, generation.flatMap { it.outputDirectory })
        }

        // Register missing-Kotlin-plugin guard at plugin apply time (outside configureEach) so Gradle's
        // lazy-configuration mutation guard is never tripped when ontologies are added later.
        project.afterEvaluate {
            if (ontologyContainer.isNotEmpty() && !KotlinSourceSetWiring.hasSupportedKotlinPlugin(project)) {
                throw GradleException(
                    "kastor-gen: ${project.path} configures kastorGen ontologies but applies neither " +
                        "org.jetbrains.kotlin.jvm nor org.jetbrains.kotlin.multiplatform, so the generated sources " +
                        "would not be compiled. Apply one of them (Android projects are not supported; add the " +
                        "outputDirectory of the generateOntology<Name> tasks to a source set yourself).",
                )
            }
        }
    }
}

/**
 * Adds generated directories to Kotlin source sets without linking against the Kotlin Gradle plugin, so this
 * plugin never ships (or clashes with) its own copy of KGP classes. The JVM extension is reached through
 * `getSourceSets()` / `getKotlin()`, the multiplatform extension through `getTargets()`, each target's
 * `getPlatformType()` and `getCompilations()`, and each compilation's `getDefaultSourceSet()`.
 */
internal object KotlinSourceSetWiring {

    private const val KOTLIN_JVM = "org.jetbrains.kotlin.jvm"
    private const val KOTLIN_MULTIPLATFORM = "org.jetbrains.kotlin.multiplatform"

    fun hasSupportedKotlinPlugin(project: Project): Boolean =
        project.pluginManager.hasPlugin(KOTLIN_JVM) || project.pluginManager.hasPlugin(KOTLIN_MULTIPLATFORM)

    fun wire(project: Project, generated: Provider<Directory>) {
        project.pluginManager.withPlugin(KOTLIN_JVM) {
            wireJvm(project, project.extensions.getByName("kotlin"), generated)
        }
        project.pluginManager.withPlugin(KOTLIN_MULTIPLATFORM) {
            wireMultiplatform(project, project.extensions.getByName("kotlin"), generated)
        }
    }

    internal fun wireJvm(project: Project, kotlin: Any, generated: Provider<Directory>) {
        var wired = false
        sourceSets(kotlin).configureEach { sourceSet ->
            if ((sourceSet as Named).name == "main") {
                kotlinDirectories(sourceSet).srcDir(generated)
                wired = true
            }
        }
        failIfNotWired(project, { wired }, "Kotlin source set 'main' not found in ${project.path}.")
    }

    /**
     * Adds [generated] to the default source set of the `main` compilation of every JVM target (platform type
     * `jvm`) of the multiplatform extension [kotlin], including targets added later. Fails at the end of
     * configuration when the project declares no JVM target.
     */
    fun wireMultiplatform(project: Project, kotlin: Any, generated: Provider<Directory>) {
        var wired = false
        targets(kotlin).configureEach { target ->
            if (platformTypeName(target) == "jvm") {
                compilations(target).configureEach { compilation ->
                    if ((compilation as Named).name == "main") {
                        kotlinDirectories(invoke(compilation, "getDefaultSourceSet")).srcDir(generated)
                        wired = true
                    }
                }
            }
        }
        failIfNotWired(
            project, { wired },
            "no JVM target found in ${project.path}. Generated code is JVM-only; Kotlin Multiplatform projects must " +
                "declare a JVM target (jvm() or jvm(\"name\")).",
        )
    }

    private fun failIfNotWired(project: Project, wired: () -> Boolean, message: String) {
        if (wired() || project.state.executed) return
        project.afterEvaluate {
            if (!wired()) throw GradleException("kastor-gen: $message")
        }
    }

    private fun invoke(target: Any, getter: String): Any = target.javaClass.getMethod(getter).invoke(target)

    @Suppress("UNCHECKED_CAST")
    private fun sourceSets(kotlin: Any): NamedDomainObjectContainer<Any> =
        invoke(kotlin, "getSourceSets") as NamedDomainObjectContainer<Any>

    @Suppress("UNCHECKED_CAST")
    private fun targets(kotlin: Any): NamedDomainObjectCollection<Any> =
        invoke(kotlin, "getTargets") as NamedDomainObjectCollection<Any>

    @Suppress("UNCHECKED_CAST")
    private fun compilations(target: Any): NamedDomainObjectCollection<Any> =
        invoke(target, "getCompilations") as NamedDomainObjectCollection<Any>

    private fun platformTypeName(target: Any): String = (invoke(target, "getPlatformType") as Enum<*>).name

    private fun kotlinDirectories(sourceSet: Any): SourceDirectorySet = invoke(sourceSet, "getKotlin") as SourceDirectorySet
}
