// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import com.geoknoesis.kastor.rdf.Iri

/**
 * Dublin Core Terms vocabulary.
 * A vocabulary for describing digital and physical resources.
 * 
 * @see <a href="https://www.dublincore.org/specifications/dublin-core/dcmi-terms/">Dublin Core Terms</a>
 */
public object DCTERMS : Vocabulary {
    public override val namespace: String = "http://purl.org/dc/terms/"
    public override val prefix: String = "dcterms"
    
    // Core classes
    public val Agent: Iri by lazy { term("Agent") }
    public val AgentClass: Iri by lazy { term("AgentClass") }
    public val BibliographicResource: Iri by lazy { term("BibliographicResource") }
    public val FileFormat: Iri by lazy { term("FileFormat") }
    public val Frequency: Iri by lazy { term("Frequency") }
    public val Jurisdiction: Iri by lazy { term("Jurisdiction") }
    public val LicenseDocument: Iri by lazy { term("LicenseDocument") }
    public val LinguisticSystem: Iri by lazy { term("LinguisticSystem") }
    public val Location: Iri by lazy { term("Location") }
    public val LocationPeriodOrJurisdiction: Iri by lazy { term("LocationPeriodOrJurisdiction") }
    public val MediaType: Iri by lazy { term("MediaType") }
    public val MediaTypeOrExtent: Iri by lazy { term("MediaTypeOrExtent") }
    public val MethodOfAccrual: Iri by lazy { term("MethodOfAccrual") }
    public val MethodOfInstruction: Iri by lazy { term("MethodOfInstruction") }
    public val PeriodOfTime: Iri by lazy { term("PeriodOfTime") }
    public val PhysicalMedium: Iri by lazy { term("PhysicalMedium") }
    public val PhysicalResource: Iri by lazy { term("PhysicalResource") }
    public val Policy: Iri by lazy { term("Policy") }
    public val ProvenanceStatement: Iri by lazy { term("ProvenanceStatement") }
    public val RightsStatement: Iri by lazy { term("RightsStatement") }
    public val SizeOrDuration: Iri by lazy { term("SizeOrDuration") }
    public val Standard: Iri by lazy { term("Standard") }
    
    // Core properties
    public val abstract: Iri by lazy { term("abstract") }
    public val accessRights: Iri by lazy { term("accessRights") }
    public val accrualMethod: Iri by lazy { term("accrualMethod") }
    public val accrualPeriodicity: Iri by lazy { term("accrualPeriodicity") }
    public val accrualPolicy: Iri by lazy { term("accrualPolicy") }
    public val alternative: Iri by lazy { term("alternative") }
    public val audience: Iri by lazy { term("audience") }
    public val available: Iri by lazy { term("available") }
    public val bibliographicCitation: Iri by lazy { term("bibliographicCitation") }
    public val conformsTo: Iri by lazy { term("conformsTo") }
    public val contributor: Iri by lazy { term("contributor") }
    public val coverage: Iri by lazy { term("coverage") }
    public val created: Iri by lazy { term("created") }
    public val creator: Iri by lazy { term("creator") }
    public val date: Iri by lazy { term("date") }
    public val dateAccepted: Iri by lazy { term("dateAccepted") }
    public val dateCopyrighted: Iri by lazy { term("dateCopyrighted") }
    public val dateSubmitted: Iri by lazy { term("dateSubmitted") }
    public val description: Iri by lazy { term("description") }
    public val educationLevel: Iri by lazy { term("educationLevel") }
    public val extent: Iri by lazy { term("extent") }
    public val format: Iri by lazy { term("format") }
    public val hasFormat: Iri by lazy { term("hasFormat") }
    public val hasPart: Iri by lazy { term("hasPart") }
    public val hasVersion: Iri by lazy { term("hasVersion") }
    public val identifier: Iri by lazy { term("identifier") }
    public val instructionalMethod: Iri by lazy { term("instructionalMethod") }
    public val isFormatOf: Iri by lazy { term("isFormatOf") }
    public val isPartOf: Iri by lazy { term("isPartOf") }
    public val isReferencedBy: Iri by lazy { term("isReferencedBy") }
    public val isReplacedBy: Iri by lazy { term("isReplacedBy") }
    public val isRequiredBy: Iri by lazy { term("isRequiredBy") }
    public val issued: Iri by lazy { term("issued") }
    public val isVersionOf: Iri by lazy { term("isVersionOf") }
    public val language: Iri by lazy { term("language") }
    public val license: Iri by lazy { term("license") }
    public val mediator: Iri by lazy { term("mediator") }
    public val medium: Iri by lazy { term("medium") }
    public val modified: Iri by lazy { term("modified") }
    public val provenance: Iri by lazy { term("provenance") }
    public val publisher: Iri by lazy { term("publisher") }
    public val references: Iri by lazy { term("references") }
    public val relation: Iri by lazy { term("relation") }
    public val replaces: Iri by lazy { term("replaces") }
    public val requires: Iri by lazy { term("requires") }
    public val rights: Iri by lazy { term("rights") }
    public val rightsHolder: Iri by lazy { term("rightsHolder") }
    public val source: Iri by lazy { term("source") }
    public val spatial: Iri by lazy { term("spatial") }
    public val subject: Iri by lazy { term("subject") }
    public val tableOfContents: Iri by lazy { term("tableOfContents") }
    public val temporal: Iri by lazy { term("temporal") }
    public val title: Iri by lazy { term("title") }
    public val type: Iri by lazy { term("type") }
    public val valid: Iri by lazy { term("valid") }
}









