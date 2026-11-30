// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.gradle

import com.geoknoesis.kastor.gen.annotations.NestedMode
import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
import com.geoknoesis.kastor.gen.annotations.ValidationMode
import org.gradle.api.Named
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import javax.inject.Inject

/**
 * Configuration for a single ontology generation: one SHACL file and an optional JSON-LD context file.
 *
 * Every setting is a lazy Gradle property, forwarded to the `generateOntology<Name>` task as a provider: a value
 * assigned (or derived from another provider) after the task was realized is used, and the configuration is
 * configuration-cache safe. In the Kotlin DSL assign with `=` (Gradle's property assignment):
 *
 * ```kotlin
 * kastorGen {
 *     ontologies {
 *         create("dcat") {
 *             shaclPath = "src/main/resources/dcat-us-shacl.ttl"
 *             interfacePackage = "com.example.dcat"
 *             generateDsl = true
 *             outputDirectory = layout.projectDirectory.dir("generated")
 *         }
 *     }
 * }
 * ```
 *
 * A setting that is not assigned has no value, and the task applies its documented default
 * (see [com.geoknoesis.kastor.gen.gradle.tasks.OntologyGenerationTask]).
 *
 * @param configName the name the configuration was created with in `kastorGen.ontologies`; it names the
 *   `generateOntology<Name>` task and the output directory
 */
public abstract class OntologyConfig @Inject public constructor(private val configName: String) : Named {

    /** Name of this ontology configuration (fixed at creation). */
    override fun getName(): String = configName

    /** Path to the SHACL file, relative to the project directory or `src/main/resources` (required). */
    public abstract val shaclPath: Property<String>

    /** Path to the JSON-LD context file, relative to the project directory or `src/main/resources` (optional). */
    public abstract val contextPath: Property<String>

    /** Package name for generated interfaces (required). */
    public abstract val interfacePackage: Property<String>

    /** Package name for generated wrappers (default: [interfacePackage]). */
    public abstract val wrapperPackage: Property<String>

    /** Package name for generated vocabulary (default: [interfacePackage]). */
    public abstract val vocabularyPackage: Property<String>

    /** Whether to generate domain interfaces (default: true). */
    public abstract val generateInterfaces: Property<Boolean>

    /** Whether to generate wrapper implementations (default: true). */
    public abstract val generateWrappers: Property<Boolean>

    /**
     * Base output directory; the ontology name is appended (default: `<buildDir>/generated/sources/kastor-gen`).
     */
    public abstract val outputDirectory: DirectoryProperty

    /**
     * Whether to generate a vocabulary file (default: true when [vocabularyName], [vocabularyNamespace] and
     * [vocabularyPrefix] are all set, otherwise false).
     */
    public abstract val generateVocabulary: Property<Boolean>

    /** Name of the vocabulary (e.g., "DCAT"). */
    public abstract val vocabularyName: Property<String>

    /** Namespace URI for the vocabulary. */
    public abstract val vocabularyNamespace: Property<String>

    /** Prefix for the vocabulary (e.g., "dcat"). */
    public abstract val vocabularyPrefix: Property<String>

    /** Whether to generate domain-specific DSL builders (default: false). */
    public abstract val generateDsl: Property<Boolean>

    /** Package name for generated DSL code (default: `<interfacePackage>.dsl`). */
    public abstract val dslPackage: Property<String>

    /**
     * Name of the DSL (e.g., "dcat", "skos"), used as the top-level DSL function name. If not specified, derived
     * from the JSON-LD context file name.
     */
    public abstract val dslName: Property<String>

    /** Whether to generate immutable data-class snapshots alongside (or instead of) interfaces and wrappers (default: false). */
    public abstract val generateDataClass: Property<Boolean>

    /** Suffix appended to the shape name for generated data classes (default: `"Record"`). */
    public abstract val dataClassSuffix: Property<String>

    /** Whether generated data classes implement the corresponding generated interfaces (default: false). */
    public abstract val dataClassImplementsInterface: Property<Boolean>

    /** Controls how `sh:class` object properties are typed in generated data classes (default: [NestedMode.INTERFACE]). */
    public abstract val nestedMode: Property<NestedMode>

    /** Whether generated data-class factories also emit `toTriples` and `replaceInGraph` write support (default: false). */
    public abstract val generateWriteSupport: Property<Boolean>

    /** How generated wrappers validate their resource (default: [ValidationMode.EMBEDDED]). */
    public abstract val validationMode: Property<ValidationMode>

    /** Qualified name of the validator class used with [ValidationMode.EXTERNAL]. */
    public abstract val externalValidatorClass: Property<String>

    /**
     * Bean Validation annotations emitted on generated interfaces and data classes
     * (default: [ValidationAnnotations.NONE]).
     */
    public abstract val validationAnnotations: Property<ValidationAnnotations>
}
