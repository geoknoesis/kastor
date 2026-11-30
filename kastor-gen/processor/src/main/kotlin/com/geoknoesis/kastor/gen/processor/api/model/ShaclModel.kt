// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.api.model

import com.geoknoesis.kastor.rdf.Iri as RdfIri
import com.geoknoesis.kastor.rdf.RdfTerm

/**
 * Model representing a SHACL NodeShape.
 *
 * A SHACL shape defines the structure and constraints for instances of a particular class.
 * This model captures the essential information needed for code generation.
 *
 * @param shapeIri The IRI of the SHACL shape
 * @param targetClass The IRI of the target class this shape applies to
 * @param properties List of property constraints defined in this shape
 *
 */
public data class ShaclShape(
    val shapeIri: String,
    val targetClass: String,
    val properties: List<ShaclProperty>,
    /** Target classes of shapes this shape inherits from (via `sh:node` on the node shape or `rdfs:subClassOf`). */
    val parentClasses: List<String> = emptyList(),
    /** `sh:deactivated true`: the shape's constraints are not validated (types are still generated). */
    val deactivated: Boolean = false,
    /** `sh:closed true`: reject predicates not declared directly on this shape or in [ignoredProperties]. */
    val closed: Boolean = false,
    /** Predicates permitted alongside direct properties when [closed] is true (`sh:ignoredProperties`). */
    val ignoredProperties: List<String> = emptyList(),
    /** All direct IRI property paths declared via `sh:property` on this shape (used by `sh:closed`). */
    val directPropertyPaths: List<String> = emptyList(),
    /** Non-inherited `sh:node` constraints on this node shape (inline shapes or helper shapes without a targetClass). */
    val nodeShapes: List<ShaclShapeConstraint> = emptyList(),
    /** Node-level `sh:and` shape constraints. */
    val andShapes: List<ShaclShapeConstraint> = emptyList(),
    /** Node-level `sh:or` shape constraints. */
    val orShapes: List<ShaclShapeConstraint> = emptyList(),
    /** Node-level `sh:not` shape constraints. */
    val notShapes: List<ShaclShapeConstraint> = emptyList(),
    /** Node-level `sh:xone` shape constraints. */
    val xoneShapes: List<ShaclShapeConstraint> = emptyList(),
    /** Diagnostic notes for SHACL constructs on this shape that embedded validation cannot check inline. */
    val unsupportedConstraints: List<String> = emptyList(),
)

/**
 * Model representing a SHACL property constraint.
 *
 * This model captures all SHACL constraints that can be applied to a property,
 * including cardinality, datatype, value constraints, and more.
 *
 * @param path The IRI of the property path
 * @param name Human-readable name for the property
 * @param description Description of the property
 * @param datatype The datatype constraint (e.g., xsd:string, xsd:integer)
 * @param targetClass The class constraint for object properties
 * @param minCount Minimum cardinality (sh:minCount)
 * @param maxCount Maximum cardinality (sh:maxCount)
 * @param minLength Minimum string length (sh:minLength)
 * @param maxLength Maximum string length (sh:maxLength)
 * @param pattern Regular expression pattern (sh:pattern)
 * @param minInclusive Minimum inclusive numeric value (sh:minInclusive)
 * @param maxInclusive Maximum inclusive numeric value (sh:maxInclusive)
 * @param minExclusive Minimum exclusive numeric value (sh:minExclusive)
 * @param maxExclusive Maximum exclusive numeric value (sh:maxExclusive)
 * @param inValues List of allowed values (sh:in)
 * @param hasValue Required value (sh:hasValue)
 * @param nodeKind Node kind constraint (sh:nodeKind)
 * @param qualifiedValueShape Qualified value shape (sh:qualifiedValueShape)
 * @param qualifiedMinCount Qualified minimum count (sh:qualifiedMinCount)
 * @param qualifiedMaxCount Qualified maximum count (sh:qualifiedMaxCount)
 */
public data class ShaclProperty(
    val path: String,
    val name: String,
    val description: String,
    val datatype: String?,
    val targetClass: String?,
    val minCount: Int?,
    val maxCount: Int?,
    // String constraints
    val minLength: Int? = null,
    val maxLength: Int? = null,
    val pattern: String? = null,
    /** `sh:flags` for [pattern] (e.g. "i"). */
    val patternFlags: String? = null,
    // Numeric constraints: exact decimal values (a Double would round bounds such as 9223372036854775807)
    val minInclusive: java.math.BigDecimal? = null,
    val maxInclusive: java.math.BigDecimal? = null,
    val minExclusive: java.math.BigDecimal? = null,
    val maxExclusive: java.math.BigDecimal? = null,
    // Value constraints
    val inValues: List<String>? = null,
    val inValuesTyped: List<ShaclInValue>? = null,
    val enumName: String? = null,
    val hasValue: String? = null,
    // Node constraints
    val nodeKind: String? = null,
    val qualifiedValueShape: String? = null,
    val qualifiedMinCount: Int? = null,
    val qualifiedMaxCount: Int? = null,
    // Shape-level parameters of the property shape
    /** `sh:severity` IRI (e.g. `sh:Warning`); `null` means `sh:Violation`. */
    val severity: String? = null,
    /** `sh:message` used for this property shape's validation results instead of the generated message. */
    val message: String? = null,
    /** `sh:deactivated true`: the property shape's constraints are not validated and do not make the member required. */
    val deactivated: Boolean = false,
    /**
     * Further `sh:pattern`s that apply to the same path (declared by another property shape of the node shape, or
     * inherited): SHACL constraints are a conjunction, so a value must match [pattern] **and** each of these.
     */
    val additionalPatterns: List<ShaclPattern> = emptyList(),
    /** Further `sh:hasValue`s that apply to the same path: each must be among the values, like [hasValue]. */
    val additionalHasValues: List<String> = emptyList(),
    /**
     * True when the `sh:nodeKind`s that apply to the path (its own and the inherited ones) have no kind in common:
     * no value satisfies them, so validation rejects every value. [nodeKind] then keeps the first declaration's kind.
     */
    val nodeKindUnsatisfiable: Boolean = false,
    /** Typed bounds, including inherited constraints. Override the decimal-only fields for each supplied kind. */
    val numericBoundsTyped: List<ShaclNumericBound> = emptyList(),
    /** Exact RDF terms for `sh:hasValue`. Text-only values from programmatic models remain supported. */
    val hasValueTerms: List<RdfTerm> = emptyList(),
    /** Parsed inline or referenced `sh:qualifiedValueShape` constraint. */
    val qualifiedValueShapeConstraint: ShaclShapeConstraint? = null,
    /** `sh:qualifiedValueShapesDisjoint true`: values matching sibling qualified shapes do not count toward this one. */
    val qualifiedValueShapesDisjoint: Boolean = false,
    /** Sibling `sh:qualifiedValueShape` constraints from other property shapes of the same node shape. */
    val siblingQualifiedValueShapes: List<ShaclShapeConstraint> = emptyList(),
    /** Additional qualified value shape constraints merged onto this path (e.g. multiple QVS property shapes). */
    val additionalQualifiedConstraints: List<ShaclQualifiedConstraint> = emptyList(),
    /** `sh:uniqueLang true`: no two values may share the same language tag (case-insensitive). */
    val uniqueLang: Boolean = false,
    /** `sh:languageIn ( ... )`: allowed BCP 47 language tag ranges. */
    val languageIn: List<String>? = null,
    /** Property-pair `sh:equals` target predicate IRIs. */
    val equalsPaths: List<String> = emptyList(),
    /** Property-pair `sh:disjoint` target predicate IRIs. */
    val disjointPaths: List<String> = emptyList(),
    /** Property-pair `sh:lessThan` target predicate IRIs. */
    val lessThanPaths: List<String> = emptyList(),
    /** Property-pair `sh:lessThanOrEquals` target predicate IRIs. */
    val lessThanOrEqualsPaths: List<String> = emptyList(),
    /** Property-level `sh:node` shape constraints. */
    val nodeShapes: List<ShaclShapeConstraint> = emptyList(),
    /** Property-level `sh:and` shape constraints. */
    val andShapes: List<ShaclShapeConstraint> = emptyList(),
    /** Property-level `sh:or` shape constraints. */
    val orShapes: List<ShaclShapeConstraint> = emptyList(),
    /** Property-level `sh:not` shape constraints. */
    val notShapes: List<ShaclShapeConstraint> = emptyList(),
    /** Property-level `sh:xone` shape constraints. */
    val xoneShapes: List<ShaclShapeConstraint> = emptyList(),
    /** True when [targetClass] was inferred purely from `sh:node` for Kotlin typing (not an explicit `sh:class`). */
    val targetClassInferredFromNode: Boolean = false,
    /** True when [datatype]/[targetClass]/[nodeKind] was inferred from logical/qualified/lang constraints for Kotlin typing. */
    val typeInferredFromLogical: Boolean = false,
    /** Diagnostic notes for SHACL constructs on this property that embedded validation cannot check inline. */
    val unsupportedConstraints: List<String> = emptyList(),
) {
    /** All applicable bounds, preserving each bound's numeric promotion semantics. */
    public val numericBounds: List<ShaclNumericBound>
        get() = numericBounds(numericBoundsTyped, minInclusive, maxInclusive, minExclusive, maxExclusive)

    /** Every `sh:pattern` that applies to the path: [pattern] (with [patternFlags]) and [additionalPatterns]. */
    public val patterns: List<ShaclPattern>
        get() = listOfNotNull(pattern?.let { ShaclPattern(it, patternFlags) }) + additionalPatterns

    /** Every `sh:hasValue` that applies to the path: [hasValue] and [additionalHasValues]. */
    public val hasValues: List<String>
        get() = listOfNotNull(hasValue) + additionalHasValues

    /** Every qualified value shape constraint that applies to this property path. */
    public val qualifiedConstraints: List<ShaclQualifiedConstraint>
        get() {
            val primaryShape = qualifiedValueShapeConstraint
                ?: qualifiedValueShape?.let { ShaclShapeConstraint(shapeIri = it) }
            val primary = primaryShape?.let {
                ShaclQualifiedConstraint(
                    shape = it,
                    minCount = qualifiedMinCount,
                    maxCount = qualifiedMaxCount,
                    disjoint = qualifiedValueShapesDisjoint,
                    siblingShapes = siblingQualifiedValueShapes,
                    severity = severity,
                    message = message,
                )
            }
            return listOfNotNull(primary) + additionalQualifiedConstraints
        }
}

/** One `sh:pattern` with its `sh:flags`. */
public data class ShaclPattern(val pattern: String, val flags: String? = null)

/**
 * Model representing a JSON-LD context.
 *
 * A JSON-LD context provides mappings between compact terms and full IRIs,
 * type information, and container specifications.
 *
 * @param prefixes Map of prefix names to namespace IRIs
 * @param baseIri Base IRI for resolving relative IRIs
 * @param vocabIri Vocabulary IRI for default vocabulary terms
 * @param typeMappings Map of type names to their IRIs
 * @param propertyMappings Map of property names to their definitions
 * @param keywordAliases Terms that stand for a JSON-LD keyword (`"id": "@id"`, `"type": "@type"`), with the keyword
 */
public data class JsonLdContext(
    val prefixes: Map<String, String>,
    val baseIri: RdfIri? = null,
    val vocabIri: RdfIri? = null,
    val typeMappings: Map<String, RdfIri>,
    val propertyMappings: Map<String, JsonLdProperty>,
    val keywordAliases: Map<String, String> = emptyMap(),
)

/**
 * Model representing a JSON-LD property definition (an expanded term definition).
 *
 * @param id the IRI of the property; for a [reverse] property the IRI named by `@reverse`
 * @param type the type coercion (`@type`), if any
 * @param container the container that shapes the values: the first of [containers] that is not `@set` (`@set` only
 *   says "always an array"), else `@set`, else null
 * @param containers every `@container` value, in the order written (`["@set", "@language"]`)
 * @param reverse true for a reverse property (`@reverse`): the values are the subjects, the node is the object
 * @param scopedContext the context that applies to the values of this term (`@context` in the term definition),
 *   resolved against the context it is declared in
 */
public data class JsonLdProperty(
    val id: RdfIri,
    val type: JsonLdType?,
    val container: JsonLdContainer? = null,
    val containers: kotlin.collections.List<JsonLdContainer> = listOfNotNull(container),
    val reverse: Boolean = false,
    val scopedContext: JsonLdContext? = null,
)

public sealed interface JsonLdType {
    /** `"@type": "@id"`: the values are IRIs, resolved against the document base. */
    public data object Id : JsonLdType
    /** `"@type": "@vocab"`: the values are IRIs, resolved against the vocabulary mapping (terms first). */
    public data object Vocab : JsonLdType
    /** `"@type": "@json"`: the values are JSON literals (`rdf:JSON`). */
    public data object Json : JsonLdType
    /** `"@type": "@none"`: the values are not coerced. */
    public data object None : JsonLdType
    public data class Iri(val iri: RdfIri) : JsonLdType
}

public sealed interface JsonLdContainer {
    public data object List : JsonLdContainer
    public data object Set : JsonLdContainer
    public data object Index : JsonLdContainer
    public data object Language : JsonLdContainer
    public data object Id : JsonLdContainer
    public data object Type : JsonLdContainer
    public data object Graph : JsonLdContainer
    public data class Unknown(val value: String) : JsonLdContainer
}

/**
 * Combined model for code generation from SHACL + JSON-LD.
 *
 * This model combines SHACL shapes (structure and constraints) with JSON-LD context
 * (type mappings and property definitions) to provide all information needed for
 * code generation.
 *
 * @param shapes List of SHACL shapes defining class structures
 * @param context JSON-LD context providing type and property mappings
 * @param enums List of generated enum types derived from sh:in constraints
 *
 */
public data class OntologyModel(
    val shapes: List<ShaclShape>,
    val context: JsonLdContext,
    val enums: List<EnumModel> = emptyList(),
    val ontologyClasses: List<OntologyClass> = emptyList(),
)


