// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.api.model

import com.geoknoesis.kastor.rdf.RdfTerm

/**
 * Recursive representation of an inline or referenced SHACL shape constraint used by
 * `sh:node`, `sh:qualifiedValueShape`, `sh:and`, `sh:or`, `sh:not`, and `sh:xone`.
 */
public data class ShaclShapeConstraint(
    public val shapeIri: String? = null,
    public val targetClass: String? = null,
    public val datatype: String? = null,
    public val nodeKind: String? = null,
    public val classIri: String? = null,
    public val minLength: Int? = null,
    public val maxLength: Int? = null,
    public val patterns: List<ShaclPattern> = emptyList(),
    public val numericBounds: List<ShaclNumericBound> = emptyList(),
    public val inValuesTyped: List<ShaclInValue>? = null,
    public val hasValueTerms: List<RdfTerm> = emptyList(),
    public val languageIn: List<String>? = null,
    public val uniqueLang: Boolean = false,
    public val closed: Boolean = false,
    public val ignoredProperties: List<String> = emptyList(),
    public val directPropertyPaths: List<String> = emptyList(),
    public val properties: List<ShaclProperty> = emptyList(),
    public val nodeShapes: List<ShaclShapeConstraint> = emptyList(),
    public val andShapes: List<ShaclShapeConstraint> = emptyList(),
    public val orShapes: List<ShaclShapeConstraint> = emptyList(),
    public val notShapes: List<ShaclShapeConstraint> = emptyList(),
    public val xoneShapes: List<ShaclShapeConstraint> = emptyList(),
    public val deactivated: Boolean = false,
    public val unsupportedConstraints: List<String> = emptyList(),
)

/**
 * One qualified value shape constraint (`sh:qualifiedValueShape` + `sh:qualifiedMinCount` /
 * `sh:qualifiedMaxCount` + `sh:qualifiedValueShapesDisjoint`) on a property path.
 */
public data class ShaclQualifiedConstraint(
    public val shape: ShaclShapeConstraint,
    public val minCount: Int? = null,
    public val maxCount: Int? = null,
    public val disjoint: Boolean = false,
    public val siblingShapes: List<ShaclShapeConstraint> = emptyList(),
    public val severity: String? = null,
    public val message: String? = null,
)
