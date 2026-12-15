// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.annotations

/**
 * Unified RDF code-generation marker. The processor distinguishes usage by
 * target and populated fields:
 *
 * - **Domain interface** ([kotlin.annotation.AnnotationTarget.CLASS]): set [iri]
 *   (and optional [prefixes] for QName resolution on that type). QNames in [iri]
 *   also resolve using `@file:Rdf(prefixes = …)` on the same source file when present.
 * - **Domain property** ([kotlin.annotation.AnnotationTarget.PROPERTY], or getter/setter):
 *   put `@Rdf(iri = …)` on the property line (preferred). Use `val` for read-only and `var` for
 *   read/write wrappers on scalar literals (`String`, `Int`, `Double`, `Boolean`) or a single object
 *   reference; `List<…>` mapped properties stay read-only even with `var`. QNames resolve using
 *   file-level then type-level [prefixes], same as the class.
 * - **Ontology / DSL source** ([kotlin.annotation.AnnotationTarget.CLASS] or
 *   [kotlin.annotation.AnnotationTarget.FILE]): set [shacl]; optional [context],
 *   [generateInterfaces], [generateWrappers], [generateDsl], [dslName], etc.
 */
@Target(
  AnnotationTarget.CLASS,
  AnnotationTarget.PROPERTY,
  AnnotationTarget.PROPERTY_GETTER,
  AnnotationTarget.PROPERTY_SETTER,
  AnnotationTarget.FILE,
)
@Retention(AnnotationRetention.SOURCE)
public annotation class Rdf(
  /** IRI or QName for the RDF class (domain) or property predicate. */
  public val iri: String = "",
  /**
   * Prefix bindings for expanding QNames in [iri] on this declaration.
   * Merged after (and therefore overriding) any `@file:Rdf(prefixes = …)` on the same source file.
   */
  public val prefixes: Array<Prefix> = [],
  /** Path to SHACL shapes under `src/main/resources`. */
  public val shacl: String = "",
  /** Path to JSON-LD `@context` under `src/main/resources` (optional). */
  public val context: String = "",
  /** Target package for ontology-driven output; defaults to the declaration's package. */
  public val packageName: String = "",
  public val generateInterfaces: Boolean = true,
  public val generateWrappers: Boolean = true,
  public val generateDsl: Boolean = false,
  public val dslName: String = "",
  /** Optional OWL/RDFS path for instance-DSL generation. */
  public val ontologyPath: String = "",
  /** How generated wrappers validate their resource: see [ValidationMode]. */
  public val validationMode: ValidationMode = ValidationMode.EMBEDDED,
  /**
   * Bean Validation annotations put on generated interfaces and data classes for SHACL constraints
   * (`@NotNull`, `@NotEmpty`, `@Size`, `@Pattern`, `@DecimalMin`/`@DecimalMax`, `@Valid`):
   * see [ValidationAnnotations]. The default, `JAKARTA`, needs `jakarta.validation-api` at compile time, which
   * kastor-gen-runtime provides (`compileOnlyApi`); `JAVAX` needs `javax.validation:validation-api` declared by
   * the consumer. When the API is missing the processor reports an error at this annotation.
   */
  public val validationAnnotations: ValidationAnnotations = ValidationAnnotations.JAKARTA,
  /** Qualified name of the validator class used with [ValidationMode.EXTERNAL]. */
  public val externalValidatorClass: String = "",
  /** Generate an immutable data-class snapshot alongside (or instead of) interfaces + wrappers. */
  public val generateDataClass: Boolean = false,
  /** Suffix appended to the shape name for the generated data class (e.g. "Record" → PersonRecord). */
  public val dataClassSuffix: String = "Record",
  /** When true the data class implements the corresponding generated interface. */
  public val dataClassImplementsInterface: Boolean = false,
  /** Controls how sh:class object properties are typed in the generated data class. */
  public val nestedMode: NestedMode = NestedMode.INTERFACE,
  /**
   * When true (and [generateDataClass] is also true), the generated factory object also emits
   * `toTriples(record, subject)`, which serializes a data-class snapshot to RDF triples, and
   * `replaceInGraph(graph, record, subject)`, the recommended write path: one atomic, lossless edit of the
   * predicates the record models (see `mergeRecord`).
   */
  public val generateWriteSupport: Boolean = false,
)

/**
 * Declares that instances of the annotated type are materialized by a factory the application registers itself
 * (`OntoMapper.register(Type::class.java) { handle -> ... }`), under whatever class name it likes.
 *
 * A member of an `@Rdf` interface whose type is neither a literal, an enum, an RDF term nor an `@Rdf` type is read
 * through `OntoMapper`, which needs a factory for it. The processor accepts such a member only when it can see where
 * the factory comes from: the type is `@Rdf`-annotated, a `<Type>Wrapper` / `<Type>Factory` class exists, or the type
 * carries this annotation. Without one of these the member is a compile-time error (instead of a "No wrapper factory
 * registered" failure at the first read). With this annotation the processor trusts the declaration: registering the
 * factory before the first read is the application's responsibility.
 *
 * For a type that cannot be annotated (a library type), list its qualified name in the KSP option
 * `kastor.gen.materializableTypes` (comma separated) instead.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.BINARY)
@MustBeDocumented
public annotation class RdfMaterializable

@Target()
@Retention(AnnotationRetention.SOURCE)
public annotation class Prefix(
  public val name: String,
  public val namespace: String,
)

/**
 * Focused non-colliding annotation for RDF domain interfaces (eliminates the Kotlin symbol clash
 * between `com.geoknoesis.kastor.rdf.Rdf` and `@Rdf`).
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FILE)
@Retention(AnnotationRetention.SOURCE)
@MustBeDocumented
public annotation class RdfEntity(
  /** IRI or QName for the RDF class (omit on `@file:RdfEntity(prefixes = [...])` for file-wide prefix bindings). */
  public val iri: String = "",
  /** Prefix bindings for expanding QNames on this declaration or file. */
  public val prefixes: Array<Prefix> = [],
)

/**
 * Focused non-colliding annotation mapping a Kotlin domain property to an RDF predicate IRI or QName.
 */
@Target(AnnotationTarget.PROPERTY, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER)
@Retention(AnnotationRetention.SOURCE)
@MustBeDocumented
public annotation class RdfProperty(
  /** Predicate IRI or QName (e.g. `"foaf:name"` or `"http://xmlns.com/foaf/0.1/name"`). */
  public val iri: String,
)

/**
 * Focused non-colliding annotation triggering SHACL/OWL/JSON-LD code generation for domain interfaces,
 * wrappers, and immutable data-class records.
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FILE)
@Retention(AnnotationRetention.SOURCE)
@MustBeDocumented
public annotation class RdfOntology(
  /** Path to SHACL shapes under `src/main/resources`. */
  public val shacl: String,
  /** Optional path to JSON-LD `@context` under `src/main/resources`. */
  public val context: String = "",
  /** Optional path to OWL/RDFS ontology under `src/main/resources` for `rdfs:subClassOf` enrichment. */
  public val ontologyPath: String = "",
  /** Target package for generated code; defaults to the annotated declaration's package. */
  public val packageName: String = "",
  public val generateInterfaces: Boolean = true,
  public val generateWrappers: Boolean = true,
  public val validationMode: ValidationMode = ValidationMode.EMBEDDED,
  public val validationAnnotations: ValidationAnnotations = ValidationAnnotations.JAKARTA,
  public val externalValidatorClass: String = "",
  public val generateDataClass: Boolean = false,
  public val dataClassSuffix: String = "Record",
  public val dataClassImplementsInterface: Boolean = false,
  public val nestedMode: NestedMode = NestedMode.INTERFACE,
  public val generateWriteSupport: Boolean = false,
)

/**
 * Focused non-colliding annotation triggering type-safe instance-builder DSL generation from SHACL/OWL.
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FILE)
@Retention(AnnotationRetention.SOURCE)
@MustBeDocumented
public annotation class RdfDsl(
  /** Path to SHACL shapes under `src/main/resources`. */
  public val shacl: String,
  /** Top-level Kotlin DSL builder function name (e.g. `"dcat"`, `"skos"`). */
  public val dslName: String,
  /** Optional path to OWL/RDFS ontology under `src/main/resources`. */
  public val ontologyPath: String = "",
  /** Optional path to JSON-LD `@context` under `src/main/resources`. */
  public val context: String = "",
  /** Target package for the generated DSL; defaults to the annotated declaration's package. */
  public val packageName: String = "",
  public val validationMode: ValidationMode = ValidationMode.EMBEDDED,
)

/** How validation is wired into generated wrappers. */
public enum class ValidationMode {
  EMBEDDED,
  EXTERNAL,
  NONE;

  public companion object {
    public val DEFAULT: ValidationMode = EMBEDDED

    public fun ValidationMode.isEnabled(): Boolean = this != NONE

    public fun ValidationMode.requiresExternalValidator(): Boolean = this == EXTERNAL
  }
}

/**
 * Which Bean Validation annotations generated interfaces (`@get:`) and data classes (`@field:`) carry: `@NotNull`
 * on a required single value, `@NotEmpty` on a required list and `@Size(min, max)` on a list with declared bounds.
 */
public enum class ValidationAnnotations {
  /** `jakarta.validation.constraints` (Jakarta Bean Validation 3), provided at compile time by kastor-gen-runtime. */
  JAKARTA,
  /** `javax.validation.constraints` (Bean Validation 2); the consumer declares `javax.validation:validation-api`. */
  JAVAX,
  /** No annotations. */
  NONE,
}

/**
 * Controls how `sh:class` object properties are typed inside a generated data class.
 * Has no effect on interface or wrapper generation.
 */
public enum class NestedMode {
  /** Property type is the generated *interface* for the referenced shape (default). */
  INTERFACE,
  /** Property type is the generated *data class* for the referenced shape (fully recursive snapshot). */
  DATA_CLASS,
  /** Property type is `String` containing the object's IRI value. No sub-object materialisation. */
  IRI_ONLY,
}

/** Stable qualified name for KSP lookup. */
public const val RDF_ANNOTATION_FQN: String = "com.geoknoesis.kastor.gen.annotations.Rdf"

/** Stable qualified name of [RdfEntity] for KSP lookup. */
public const val RDF_ENTITY_ANNOTATION_FQN: String = "com.geoknoesis.kastor.gen.annotations.RdfEntity"

/** Stable qualified name of [RdfProperty] for KSP lookup. */
public const val RDF_PROPERTY_ANNOTATION_FQN: String = "com.geoknoesis.kastor.gen.annotations.RdfProperty"

/** Stable qualified name of [RdfOntology] for KSP lookup. */
public const val RDF_ONTOLOGY_ANNOTATION_FQN: String = "com.geoknoesis.kastor.gen.annotations.RdfOntology"

/** Stable qualified name of [RdfDsl] for KSP lookup. */
public const val RDF_DSL_ANNOTATION_FQN: String = "com.geoknoesis.kastor.gen.annotations.RdfDsl"

/** Stable qualified name of [RdfMaterializable] for KSP lookup. */
public const val RDF_MATERIALIZABLE_ANNOTATION_FQN: String = "com.geoknoesis.kastor.gen.annotations.RdfMaterializable"
