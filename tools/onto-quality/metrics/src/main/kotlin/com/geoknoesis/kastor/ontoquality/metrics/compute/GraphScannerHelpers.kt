// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.metrics.compute

import com.geoknoesis.kastor.ontoquality.metrics.GraphMetricsSection
import com.geoknoesis.kastor.ontoquality.metrics.ImportsMetrics
import com.geoknoesis.kastor.ontoquality.metrics.OntologyHeader
import com.geoknoesis.kastor.ontoquality.metrics.OwlEntityCounts
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.vocab.DCTERMS
import com.geoknoesis.kastor.rdf.vocab.OWL
import com.geoknoesis.kastor.rdf.vocab.RDFS
import com.geoknoesis.kastor.rdf.vocab.SKOS

internal data class ScanBundle(
    val graphMetrics: GraphMetricsSection,
    val owlEntityCounts: OwlEntityCounts,
    val intermediate: IntermediateQuantities,
    val skosScratch: SkosScratch,
    val imports: ImportsMetrics,
    val ontologyHeaders: List<OntologyHeader>,
)

internal data class SkosScratch(
    val concepts: MutableSet<String> = mutableSetOf(),
    val schemes: MutableSet<String> = mutableSetOf(),
    val collections: MutableSet<String> = mutableSetOf(),
    val orderedCollections: MutableSet<String> = mutableSetOf(),
    var broaderEdges: Long = 0,
    var narrowerEdges: Long = 0,
    var relatedEdges: Long = 0,
    var broaderTransitiveEdges: Long = 0,
    var narrowerTransitiveEdges: Long = 0,
    var exactMatchEdges: Long = 0,
    var closeMatchEdges: Long = 0,
    var broadMatchEdges: Long = 0,
    var narrowMatchEdges: Long = 0,
    var relatedMatchEdges: Long = 0,
    val parentToNarrowers: MutableMap<String, MutableSet<String>> = mutableMapOf(),
    /** `skos:related` IRI pairs, collected once so sibling-cohort metrics need no further graph scans. */
    val relatedPairs: MutableList<Pair<String, String>> = mutableListOf(),
) {
    val collectionCount: Long get() = collections.size.toLong()
    val orderedCollectionCount: Long get() = orderedCollections.size.toLong()

    fun recordCollectionType(subjectKey: String, objIri: String, isExcluded: Boolean) {
        if (isExcluded) return
        when (objIri) {
            SKOS.Collection.value -> collections.add(subjectKey)
            SKOS.OrderedCollection.value -> orderedCollections.add(subjectKey)
        }
    }
}

internal class ScanState {
    var tripleCount: Long = 0L
    val distinctSubjects: MutableSet<String> = mutableSetOf()
    val distinctPredicates: MutableSet<String> = mutableSetOf()
    val distinctObjects: MutableSet<String> = mutableSetOf()
    var blankNodeSubjects: Long = 0L
    var literalObjects: Long = 0L
    var iriObjects: Long = 0L
    val distinctClassesUsed: MutableSet<String> = mutableSetOf()

    val subclassPairs: MutableList<Pair<String, String>> = mutableListOf()
    val domainPairs: MutableList<Pair<String, String>> = mutableListOf()
    val rangePairs: MutableList<Pair<String, String>> = mutableListOf()
    val typeAssertions: MutableList<Pair<String, String>> = mutableListOf() // subject key -> type iri

    val owlClassSubjects: MutableSet<String> = mutableSetOf()
    val rdfsClassSubjects: MutableSet<String> = mutableSetOf()
    val objectPropSubjects: MutableSet<String> = mutableSetOf()
    val datatypePropSubjects: MutableSet<String> = mutableSetOf()
    val annotationPropSubjects: MutableSet<String> = mutableSetOf()
    val ontologySubjects: MutableSet<String> = mutableSetOf()
    val individualSubjects: MutableSet<String> = mutableSetOf()
    val restrictionSubjects: MutableSet<String> = mutableSetOf()

    val annotationCounts: MutableMap<String, Long> = mutableMapOf()

    /** Class IRI -> anonymous class-expression node attached via rdfs:subClassOf / owl:equivalentClass. */
    val classExpressionLinks: MutableList<Pair<String, String>> = mutableListOf()

    /** Restriction node key -> owl:onProperty IRIs. */
    val onPropertyOf: MutableMap<String, MutableSet<String>> = mutableMapOf()

    /** Restriction node key -> class fillers (owl:someValuesFrom / owl:allValuesFrom / owl:onClass IRIs). */
    val restrictionFillers: MutableMap<String, MutableSet<String>> = mutableMapOf()

    /** Class-expression node key -> heads of its owl:intersectionOf / owl:unionOf lists; list cells (blank operands only). */
    val operandLists: MutableMap<String, MutableList<String>> = mutableMapOf()
    val listFirst: MutableMap<String, String> = mutableMapOf()
    val listRest: MutableMap<String, String> = mutableMapOf()

    val importsList: MutableList<String> = mutableListOf()
    val skos: SkosScratch = SkosScratch()

    fun bumpAnnotation(subjIri: String) {
        annotationCounts[subjIri] = annotationCounts.getOrDefault(subjIri, 0L) + 1L
    }
}

internal class ClassHierarchy(
    val subClassChildrenOf: Map<String, Set<String>>,
    val superClassesOf: Map<String, Set<String>>,
    val cycleParticipants: Set<String>,
    val roots: Set<String>,
    val leaves: Set<String>,
)

internal class PropertyAssociations(
    val propertiesOfClass: Map<String, Set<String>>,
    val couplingsOf: Map<String, Set<String>>,
    val datatypePropertyDomainAssertions: Long,
    val propertyUsageCount: Long,
)

/** Annotation and ontology-header helpers extracted from [GraphScanner] to keep scan complexity bounded. */
internal object GraphScannerHelpers {
    private const val CC_LICENSE = "http://creativecommons.org/ns#license"
    private const val SCHEMA_LICENSE_HTTP = "http://schema.org/license"
    private const val SCHEMA_LICENSE_HTTPS = "https://schema.org/license"
    private val OWL_VERSION_INFO = "${OWL.namespace}versionInfo"

    /** Built-in annotation predicates counted toward `ANOnto` on named classes. */
    val STANDARD_ANNOTATION_PREDICATES: Set<String> =
        setOf(
            RDFS.label.value,
            RDFS.comment.value,
            SKOS.definition.value,
            SKOS.prefLabel.value,
            SKOS.altLabel.value,
            DCTERMS.title.value,
            DCTERMS.description.value,
        )

    private val HEADER_LABEL_PREDICATES: Set<String> = setOf(RDFS.label.value, DCTERMS.title.value)
    private val HEADER_COMMENT_PREDICATES: Set<String> = setOf(RDFS.comment.value, DCTERMS.description.value)
    private val HEADER_VERSION_PREDICATES: Set<String> = setOf(OWL.versionIRI.value, OWL_VERSION_INFO)
    private val HEADER_LICENSE_PREDICATES: Set<String> =
        setOf(DCTERMS.license.value, CC_LICENSE, SCHEMA_LICENSE_HTTP, SCHEMA_LICENSE_HTTPS)

    /**
     * Counts annotation assertions on [namedClasses] using custom `owl:AnnotationProperty` predicates
     * (excluding [STANDARD_ANNOTATION_PREDICATES], which are already counted during the main scan).
     */
    fun countCustomAnnotationAssertions(
        graph: RdfGraph,
        namedClasses: Set<String>,
        annotationProperties: Set<String>,
    ): Long {
        if (namedClasses.isEmpty() || annotationProperties.isEmpty()) return 0L
        val customProps = annotationProperties - STANDARD_ANNOTATION_PREDICATES
        if (customProps.isEmpty()) return 0L
        var count = 0L
        for (t in graph.getTriplesSequence()) {
            if (t.predicate.value !in customProps) continue
            val subj = (t.subject as? Iri)?.value ?: continue
            if (subj in namedClasses) count++
        }
        return count
    }

    /** Builds [OntologyHeader] presence flags across RDFS, OWL, DCTERMS, Creative Commons, and schema.org metadata. */
    fun buildOntologyHeaders(graph: RdfGraph, ontologyIris: Set<String>): List<OntologyHeader> {
        if (ontologyIris.isEmpty()) return emptyList()
        val kinds = ontologyIris.associateWith { mutableSetOf<String>() }
        for (t in graph.getTriplesSequence()) {
            val s = (t.subject as? Iri)?.value ?: continue
            val set = kinds[s] ?: continue
            val p = t.predicate.value
            when {
                p in HEADER_LABEL_PREDICATES -> set.add("label")
                p in HEADER_COMMENT_PREDICATES -> set.add("comment")
                p in HEADER_VERSION_PREDICATES -> set.add("version")
                p == DCTERMS.creator.value -> set.add("creator")
                p in HEADER_LICENSE_PREDICATES -> set.add("license")
            }
        }
        return ontologyIris.sorted().map { iri ->
            val ks = kinds[iri].orEmpty()
            OntologyHeader(
                ontologyIri = iri,
                hasLabel = "label" in ks,
                hasComment = "comment" in ks,
                hasVersionIri = "version" in ks,
                hasCreator = "creator" in ks,
                hasLicense = "license" in ks,
            )
        }
    }
}
