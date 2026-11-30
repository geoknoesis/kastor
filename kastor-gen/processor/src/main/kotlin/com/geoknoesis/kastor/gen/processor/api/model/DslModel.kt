// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.api.model

import com.geoknoesis.kastor.gen.annotations.ValidationMode
import com.squareup.kotlinpoet.TypeName

/**
 * Model representing a class to generate a builder DSL for.
 *
 * This model encapsulates all information needed to generate a builder class
 * for creating instances of a particular RDF class.
 *
 * @param className The Kotlin class name (e.g., "Concept", "ConceptScheme")
 * @param classIri The full IRI of the RDF class
 * @param builderName The name for the builder function (e.g., "concept", "conceptScheme")
 * @param properties List of properties that can be set in the builder
 * @param shapeIri Optional IRI of the associated SHACL shape
 *
 */
public data class ClassBuilderModel(
    val className: String,            // e.g., "Concept", "ConceptScheme"
    val classIri: String,             // Full IRI
    val builderName: String,           // e.g., "concept", "conceptScheme"
    val properties: List<PropertyBuilderModel>,
    val shapeIri: String? = null      // Associated SHACL shape IRI
)

/**
 * Model representing a property in a builder DSL.
 *
 * This model contains all information needed to generate setter methods
 * for a property in a builder class.
 *
 * @param propertyName The Kotlin property name (camelCase)
 * @param propertyIri The full IRI of the RDF property
 * @param kotlinType The Kotlin type representation (e.g., String, List<String>, String?)
 * @param isRequired Whether the property is required (from sh:minCount >= 1)
 * @param isList Whether the property accepts multiple values (from sh:maxCount > 1)
 * @param constraints SHACL constraints for the property
 * @param enumName Kotlin enum type name when this property is enum-typed (sh:in with enumName set)
 * @param enumMemberKind Whether enum members are IRIs or literal codes; non-null iff enumName is non-null
 */
public data class PropertyBuilderModel(
    val propertyName: String,         // Kotlin property name (camelCase)
    val propertyIri: String,          // Full IRI
    val kotlinType: TypeName,         // Kotlin type (e.g., String, List<String>, String?)
    val isRequired: Boolean,           // From sh:minCount >= 1
    val isList: Boolean,               // From sh:maxCount > 1 or null
    val constraints: PropertyConstraints,
    val enumName: String? = null,      // Kotlin enum type name, non-null when property is enum-typed
    val enumMemberKind: EnumMemberKind? = null, // IRI vs LITERAL; non-null iff enumName != null
    val datatype: String? = null,      // Declared sh:datatype; setters write literals with this datatype
    val isIriValued: Boolean = false,  // sh:class / sh:nodeKind sh:IRI: setters take the IRI string and write an IRI
)

/**
 * All SHACL constraint values for a property.
 *
 * This data class encapsulates all SHACL constraint types that can be applied
 * to a property, including string, numeric, and value constraints.
 *
 * @param minLength Minimum string length (sh:minLength)
 * @param maxLength Maximum string length (sh:maxLength)
 * @param pattern Regular expression pattern (sh:pattern)
 * @param minInclusive Minimum inclusive value (sh:minInclusive)
 * @param maxInclusive Maximum inclusive value (sh:maxInclusive)
 * @param minExclusive Minimum exclusive value (sh:minExclusive)
 * @param maxExclusive Maximum exclusive value (sh:maxExclusive)
 * @param inValues List of allowed values (sh:in)
 * @param hasValue Required value (sh:hasValue)
 * @param nodeKind Node kind constraint (sh:nodeKind)
 * @param qualifiedValueShape Qualified value shape (sh:qualifiedValueShape)
 * @param qualifiedMinCount Qualified minimum count (sh:qualifiedMinCount)
 * @param qualifiedMaxCount Qualified maximum count (sh:qualifiedMaxCount)
 */
public data class PropertyConstraints(
    val minLength: Int? = null,
    val maxLength: Int? = null,
    val pattern: String? = null,
    val patternFlags: String? = null,
    val minInclusive: java.math.BigDecimal? = null,
    val maxInclusive: java.math.BigDecimal? = null,
    val minExclusive: java.math.BigDecimal? = null,
    val maxExclusive: java.math.BigDecimal? = null,
    val inValues: List<String>? = null,
    val hasValue: String? = null,
    val nodeKind: String? = null,
    val qualifiedValueShape: String? = null,
    val qualifiedMinCount: Int? = null,
    val qualifiedMaxCount: Int? = null,
    /** The `sh:in` members as RDF terms (IRI, or literal with datatype and language tag); see [inValues]. */
    val inValuesTyped: List<ShaclInValue>? = null,
    /** Further `sh:pattern`s of the path (other property shapes, inherited): each must match, like [pattern]. */
    val additionalPatterns: List<ShaclPattern> = emptyList(),
    /** Further `sh:hasValue`s of the path: each must be among the values, like [hasValue]. */
    val additionalHasValues: List<String> = emptyList(),
    /** The `sh:nodeKind`s that apply to the path have no kind in common: every value is rejected. */
    val nodeKindUnsatisfiable: Boolean = false,
    /** Typed bounds override the decimal-only fields for each supplied kind. */
    val numericBoundsTyped: List<ShaclNumericBound> = emptyList(),
    /** `sh:minCount` (null when absent or the property shape is `sh:deactivated`): `validate()` checks it. */
    val minCount: Int? = null,
    /** `sh:maxCount` (null when absent or the property shape is `sh:deactivated`): `validate()` checks it. */
    val maxCount: Int? = null,
    /** Exact RDF terms for `sh:hasValue`. */
    val hasValueTerms: List<com.geoknoesis.kastor.rdf.RdfTerm> = emptyList(),
    /** Declared `sh:datatype` (null when absent, deactivated, or inferred solely from a logical constraint). */
    val datatype: String? = null,
) {
    /** All applicable bounds, including inherited constraints. */
    public val numericBounds: List<ShaclNumericBound>
        get() = numericBounds(numericBoundsTyped, minInclusive, maxInclusive, minExclusive, maxExclusive)

    /** Every `sh:pattern` that applies: [pattern] (with [patternFlags]) and [additionalPatterns]. */
    public val patterns: List<ShaclPattern>
        get() = listOfNotNull(pattern?.let { ShaclPattern(it, patternFlags) }) + additionalPatterns

    /** Every `sh:hasValue` that applies: [hasValue] and [additionalHasValues]. */
    public val hasValues: List<String>
        get() = listOfNotNull(hasValue) + additionalHasValues

    public companion object {
        /**
         * Creates PropertyConstraints from a ShaclProperty.
         * Returns empty constraints when the property shape is `sh:deactivated`.
         */
        public fun from(property: ShaclProperty): PropertyConstraints {
            if (property.deactivated) return PropertyConstraints()
            return PropertyConstraints(
                minLength = property.minLength,
                maxLength = property.maxLength,
                pattern = property.pattern,
                patternFlags = property.patternFlags,
                minInclusive = property.minInclusive,
                maxInclusive = property.maxInclusive,
                minExclusive = property.minExclusive,
                maxExclusive = property.maxExclusive,
                inValues = property.inValues,
                inValuesTyped = property.inValuesTyped,
                hasValue = property.hasValue,
                nodeKind = if (property.typeInferredFromLogical) null else property.nodeKind,
                qualifiedValueShape = property.qualifiedValueShape,
                qualifiedMinCount = property.qualifiedMinCount,
                qualifiedMaxCount = property.qualifiedMaxCount,
                additionalPatterns = property.additionalPatterns,
                additionalHasValues = property.additionalHasValues,
                nodeKindUnsatisfiable = property.nodeKindUnsatisfiable,
                numericBoundsTyped = property.numericBoundsTyped,
                minCount = property.minCount,
                maxCount = property.maxCount,
                hasValueTerms = property.hasValueTerms,
                datatype = if (property.typeInferredFromLogical) null else property.datatype,
            )
        }
    }
}

/**
 * Configuration options for DSL generation.
 *
 * This class provides a structured way to configure all aspects of DSL generation,
 * including validation, naming, and output options. Uses nested configuration classes
 * for better organization and type safety.
 *
 * @param validation Validation configuration (enabled, mode, strictness)
 * @param naming Naming configuration (strategy, property name usage)
 * @param output Output configuration (comments, language tags, etc.)
 *
 */
public data class DslGenerationOptions(
    val validation: ValidationConfig = ValidationConfig(),
    val naming: NamingConfig = NamingConfig(),
    val output: OutputConfig = OutputConfig()
) {
    /**
     * Validation configuration for generated DSL.
     *
     * @param enabled Whether validation is enabled
     * @param mode Validation mode (EMBEDDED, EXTERNAL, NONE)
     * @param strict Whether to use strict validation
     * @param validateOnBuild Whether to validate when building instances
     */
    public data class ValidationConfig(
        val enabled: Boolean = true,
        val mode: ValidationMode = ValidationMode.EMBEDDED,
        val strict: Boolean = false,
        val validateOnBuild: Boolean = true
    )
    
    /**
     * Naming configuration for generated code.
     *
     * @param strategy Naming strategy (CAMEL_CASE, SNAKE_CASE, PASCAL_CASE)
     * @param usePropertyNames Whether to use property names from SHACL shapes
     */
    public data class NamingConfig(
        val strategy: NamingStrategy = NamingStrategy.CAMEL_CASE,
        val usePropertyNames: Boolean = true
    )
    
    /**
     * Output configuration for generated code.
     *
     * @param includeComments Whether to include comments in generated code
     * @param includeKdoc Whether to include KDoc documentation
     * @param supportLanguageTags Whether to support language tags for string properties
     * @param defaultLanguage Default language tag to use (if null, no default)
     */
    public data class OutputConfig(
        val includeComments: Boolean = true,
        val includeKdoc: Boolean = true,
        val supportLanguageTags: Boolean = true,
        val defaultLanguage: String? = null
    )
}

/**
 * Naming strategy for property and class names.
 */
public enum class NamingStrategy {
    CAMEL_CASE,
    SNAKE_CASE,
    PASCAL_CASE
}

/**
 * What the DSL should return.
 */
public enum class ReturnType {
    GRAPH,          // Returns MutableRdfGraph
    RESOURCE,       // Returns RdfResource (last created)
    LIST,           // Returns List<RdfResource> (all created)
    DSL             // Returns DSL instance for chaining
}

/**
 * Model representing an ontology class extracted from OWL/RDFS.
 */
public data class OntologyClass(
    val classIri: String,
    val className: String,            // Local name
    val superClasses: List<String> = emptyList()  // rdfs:subClassOf
)

/**
 * Request object for instance DSL generation.
 *
 * This class encapsulates all parameters needed to generate a DSL for creating
 * RDF instances. It combines the ontology model (SHACL shapes + JSON-LD context)
 * with generation options and target package information.
 *
 * @param dslName Name of the DSL to generate (must be a valid Kotlin identifier)
 * @param ontologyModel Combined SHACL shapes and JSON-LD context
 * @param packageName Target package name for generated code
 * @param options Generation configuration options
 * @param enumPackage package of the enums generated for `sh:in` value sets (see `ShaclEnumExtractor`) when the
 *   model carries them; defaults to [packageName]. Models without enums get `String` setters.
 *
 * @throws IllegalArgumentException if dslName or packageName are invalid
 *
 */
public data class InstanceDslRequest(
    val dslName: String,
    val ontologyModel: OntologyModel,
    val packageName: String,
    val options: DslGenerationOptions = DslGenerationOptions(),
    val enumPackage: String? = null,
) {
    init {
        require(dslName.isNotBlank()) { "dslName cannot be blank" }
        require(dslName.matches(Regex("[a-zA-Z][a-zA-Z0-9]*"))) { 
            "dslName must be a valid identifier" 
        }
        require(packageName.isNotBlank()) { "packageName cannot be blank" }
    }
}

