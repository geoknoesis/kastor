// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import com.geoknoesis.kastor.rdf.Iri

/**
 * SHACL (Shapes Constraint Language) vocabulary.
 * A vocabulary for defining data validation constraints.
 * 
 * @see <a href="https://www.w3.org/TR/shacl/">SHACL Specification</a>
 */
public object SHACL : Vocabulary {
    public override val namespace: String = "http://www.w3.org/ns/shacl#"
    public override val prefix: String = "sh"
    
    // Core classes
    public val NodeShape: Iri by lazy { term("NodeShape") }
    public val PropertyShape: Iri by lazy { term("PropertyShape") }
    public val Shape: Iri by lazy { term("Shape") }
    public val ShapeClass: Iri by lazy { term("ShapeClass") }
    public val ValidationReport: Iri by lazy { term("ValidationReport") }
    public val ValidationResult: Iri by lazy { term("ValidationResult") }
    public val ConstraintComponent: Iri by lazy { term("ConstraintComponent") }
    public val Function: Iri by lazy { term("Function") }
    public val Parameter: Iri by lazy { term("Parameter") }
    public val SPARQLConstraint: Iri by lazy { term("SPARQLConstraint") }
    public val SPARQLConstraintComponent: Iri by lazy { term("SPARQLConstraintComponent") }
    public val SPARQLFunction: Iri by lazy { term("SPARQLFunction") }
    public val SPARQLTarget: Iri by lazy { term("SPARQLTarget") }
    public val SPARQLTargetType: Iri by lazy { term("SPARQLTargetType") }
    public val Target: Iri by lazy { term("Target") }
    public val TargetType: Iri by lazy { term("TargetType") }
    
    // Core properties
    public val targetClass: Iri by lazy { term("targetClass") }
    public val targetNode: Iri by lazy { term("targetNode") }
    public val targetObjectsOf: Iri by lazy { term("targetObjectsOf") }
    public val targetSubjectsOf: Iri by lazy { term("targetSubjectsOf") }
    /** Declares which named graph contains shapes for the subject resource (SHACL 1.2 / dataset validation). */
    public val shapesGraph: Iri by lazy { term("shapesGraph") }
    public val deactivated: Iri by lazy { term("deactivated") }
    public val closed: Iri by lazy { term("closed") }
    /** Used with `sh:closed` for class-closure semantics (SHACL 1.2). */
    public val ByTypes: Iri by lazy { term("ByTypes") }
    public val ignoredProperties: Iri by lazy { term("ignoredProperties") }
    public val property: Iri by lazy { term("property") }
    public val path: Iri by lazy { term("path") }
    public val node: Iri by lazy { term("node") }
    /** SHACL 1.2: node constraint via node expression (often references another shape IRI). */
    public val nodeByExpression: Iri by lazy { term("nodeByExpression") }
    public val not: Iri by lazy { term("not") }
    public val and: Iri by lazy { term("and") }
    public val or: Iri by lazy { term("or") }
    public val xone: Iri by lazy { term("xone") }
    public val minCount: Iri by lazy { term("minCount") }
    public val maxCount: Iri by lazy { term("maxCount") }
    public val uniqueLang: Iri by lazy { term("uniqueLang") }
    public val languageIn: Iri by lazy { term("languageIn") }
    public val equals: Iri by lazy { term("equals") }
    public val disjoint: Iri by lazy { term("disjoint") }
    public val lessThan: Iri by lazy { term("lessThan") }
    public val lessThanOrEquals: Iri by lazy { term("lessThanOrEquals") }
    public val pattern: Iri by lazy { term("pattern") }
    public val flags: Iri by lazy { term("flags") }
    public val hasValue: Iri by lazy { term("hasValue") }
    public val `in`: Iri by lazy { term("in") }
    public val hasShape: Iri by lazy { term("hasShape") }
    public val datatype: Iri by lazy { term("datatype") }
    public val qualifiedValueShape: Iri by lazy { term("qualifiedValueShape") }
    public val qualifiedMinCount: Iri by lazy { term("qualifiedMinCount") }
    public val qualifiedMaxCount: Iri by lazy { term("qualifiedMaxCount") }
    public val qualifiedValueShapesDisjoint: Iri by lazy { term("qualifiedValueShapesDisjoint") }
    public val severity: Iri by lazy { term("severity") }
    public val message: Iri by lazy { term("message") }
    public val resultPath: Iri by lazy { term("resultPath") }
    public val resultSeverity: Iri by lazy { term("resultSeverity") }
    public val resultMessage: Iri by lazy { term("resultMessage") }
    public val resultFocusNode: Iri by lazy { term("resultFocusNode") }
    public val resultValue: Iri by lazy { term("resultValue") }
    public val conforms: Iri by lazy { term("conforms") }
    /** Links a `sh:ValidationReport` to individual `sh:ValidationResult` rows. */
    public val result: Iri by lazy { term("result") }
    public val detail: Iri by lazy { term("detail") }
    public val focusNode: Iri by lazy { term("focusNode") }
    public val sourceConstraint: Iri by lazy { term("sourceConstraint") }
    public val sourceConstraintComponent: Iri by lazy { term("sourceConstraintComponent") }
    public val sourceShape: Iri by lazy { term("sourceShape") }
    public val value: Iri by lazy { term("value") }
    
    // Additional constraint properties
    public val minLength: Iri by lazy { term("minLength") }
    public val maxLength: Iri by lazy { term("maxLength") }
    public val minInclusive: Iri by lazy { term("minInclusive") }
    public val maxInclusive: Iri by lazy { term("maxInclusive") }
    public val minExclusive: Iri by lazy { term("minExclusive") }
    public val maxExclusive: Iri by lazy { term("maxExclusive") }
    public val totalDigits: Iri by lazy { term("totalDigits") }
    public val fractionDigits: Iri by lazy { term("fractionDigits") }
    public val `class`: Iri by lazy { term("class") }
    public val nodeKind: Iri by lazy { term("nodeKind") }
    public val name: Iri by lazy { term("name") }
    public val description: Iri by lazy { term("description") }
    public val order: Iri by lazy { term("order") }
    public val group: Iri by lazy { term("group") }
    
    // Path properties
    public val alternativePath: Iri by lazy { term("alternativePath") }
    public val sequencePath: Iri by lazy { term("sequencePath") }
    public val inversePath: Iri by lazy { term("inversePath") }
    public val zeroOrMorePath: Iri by lazy { term("zeroOrMorePath") }
    public val oneOrMorePath: Iri by lazy { term("oneOrMorePath") }
    public val zeroOrOnePath: Iri by lazy { term("zeroOrOnePath") }
    
    // Node kind values
    public val IRI: Iri by lazy { term("IRI") }
    public val BlankNode: Iri by lazy { term("BlankNode") }
    public val Literal: Iri by lazy { term("Literal") }
    public val BlankNodeOrIRI: Iri by lazy { term("BlankNodeOrIRI") }
    public val BlankNodeOrLiteral: Iri by lazy { term("BlankNodeOrLiteral") }
    public val IRIOrLiteral: Iri by lazy { term("IRIOrLiteral") }
    /** RDF 1.2 / SHACL 1.2 quoted triple term node kind. */
    public val TripleTerm: Iri by lazy { term("TripleTerm") }
    
    // Severity values
    public val Violation: Iri by lazy { term("Violation") }
    public val Warning: Iri by lazy { term("Warning") }
    public val Info: Iri by lazy { term("Info") }
    public val Debug: Iri by lazy { term("Debug") }
    public val Trace: Iri by lazy { term("Trace") }
    
    // SHACL 1.2 features
    public val targetWhere: Iri by lazy { term("targetWhere") }
    @get:JvmName("shapeProperty")
    public val shape: Iri by lazy { term("shape") }
    public val singleLine: Iri by lazy { term("singleLine") }
    public val reifierShape: Iri by lazy { term("reifierShape") }
    public val reificationRequired: Iri by lazy { term("reificationRequired") }
    public val conformanceDisallows: Iri by lazy { term("conformanceDisallows") }
    public val minListLength: Iri by lazy { term("minListLength") }
    public val maxListLength: Iri by lazy { term("maxListLength") }
    public val memberShape: Iri by lazy { term("memberShape") }
    public val uniqueMembers: Iri by lazy { term("uniqueMembers") }
    public val subsetOf: Iri by lazy { term("subsetOf") }
    public val someValue: Iri by lazy { term("someValue") }
    public val rootClass: Iri by lazy { term("rootClass") }
    public val uniqueValuesFor: Iri by lazy { term("uniqueValuesFor") }
    
    // SHACL 1.2 SPARQL Extensions
    public val sparql: Iri by lazy { term("sparql") }
    public val select: Iri by lazy { term("select") }
    public val ask: Iri by lazy { term("ask") }
    public val prefixes: Iri by lazy { term("prefixes") }
    /** `sh:declare` — links a `sh:prefixes` holder to a prefix declaration node. */
    public val declare: Iri by lazy { term("declare") }
    /**
     * `sh:prefix` — the prefix of a prefix declaration.
     * Named `prefixProperty` because [prefix] is the vocabulary's own prefix string.
     */
    public val prefixProperty: Iri by lazy { term("prefix") }
    /**
     * `sh:namespace` — the namespace IRI (as `xsd:anyURI` literal) of a prefix declaration.
     * Named `namespaceProperty` because [namespace] is the vocabulary's own namespace string.
     */
    public val namespaceProperty: Iri by lazy { term("namespace") }
    @get:JvmName("parameterProperty")
    public val parameter: Iri by lazy { term("parameter") }
    public val labelTemplate: Iri by lazy { term("labelTemplate") }
    public val SelectExpression: Iri by lazy { term("SelectExpression") }
    public val SPARQLExprExpression: Iri by lazy { term("SPARQLExprExpression") }
    @get:JvmName("selectExpressionProperty")
    public val selectExpression: Iri by lazy { term("selectExpression") }
    public val exprExpression: Iri by lazy { term("exprExpression") }
}









