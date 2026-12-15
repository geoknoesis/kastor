// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.catalog

import com.geoknoesis.kastor.ontoquality.PitfallReference
import com.geoknoesis.kastor.ontoquality.QualityCategory
import com.geoknoesis.kastor.ontoquality.QualityFinding
import com.geoknoesis.kastor.ontoquality.QualityTier
import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfFormat
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.shacl.ValidationViolation
import com.geoknoesis.kastor.rdf.vocab.RDF

public class ResourceCatalog(
    override val id: String,
    override val name: String,
    override val version: String,
    private val resourcePath: String,
) : ShapeCatalog {

    private val parsedShapes: RdfGraph by lazy {
        val stream =
            ResourceCatalog::class.java.getResourceAsStream(resourcePath)
                ?: error("Bundled shape catalog not found on classpath: $resourcePath")
        stream.use { Rdf.parseFromInputStream(it, RdfFormat.TURTLE) }
    }

    override val shapeMetadata: Map<String, ShapeMetadata> by lazy {
        extractMetadataFromGraph(parsedShapes)
    }

    override fun loadShapesGraph(): RdfGraph = parsedShapes

    private fun extractMetadataFromGraph(g: RdfGraph): Map<String, ShapeMetadata> {
        val out = mutableMapOf<String, ShapeMetadata>()
        when (id) {
            "data-quality" -> {
                val components =
                    g.find(null, RDF.type, SH_CONSTRAINT_COMPONENT)
                        .map { it.subject }
                        .filterIsInstance<Iri>()
                        .toSet()
                for (shape in components) {
                    for (triple in g.find(shape, DQCSH_CATEGORY, null)) {
                        val category = parseCategoryTerm(id, triple.obj)
                        out[shape.value] = ShapeMetadata(category = category, pitfall = null, tier = QualityTier.STRUCTURAL)
                    }
                }
            }
            "skos-validation" -> {
                for (triple in g.find(null, SKVSH_CATEGORY, null)) {
                    val shape = triple.subject as? Iri ?: continue
                    val category = parseCategoryTerm(id, triple.obj)
                    val codeStr = firstLiteralObject(g, shape, SKVSH_RULE)
                    val pitfall = codeStr?.let { parsePitfallCode(it, id) }
                    out[shape.value] = ShapeMetadata(category = category, pitfall = pitfall, tier = QualityTier.STRUCTURAL)
                }
            }
            else -> {
                for (triple in g.find(null, OQSH_CATEGORY, null)) {
                    val shape = triple.subject as? Iri ?: continue
                    val category = parseCategoryTerm(id, triple.obj)
                    val codeStr = firstLiteralObject(g, shape, OQSH_PITFALL)
                    val pitfall = codeStr?.let { parsePitfallCode(it, id) }
                    val tierUri = firstIriObject(g, shape, OQSH_TIER)
                    val tier = mapQualityTier(tierUri)
                    out[shape.value] = ShapeMetadata(category = category, pitfall = pitfall, tier = tier)
                }
            }
        }
        expandNestedShaclShapeMetadata(g, out)
        return out
    }

    private fun parseCategoryTerm(catalogId: String, term: RdfTerm): QualityCategory =
        when (term) {
            is Literal -> parseCategoryFromEnumName(term.lexical)
            is Iri -> mapCategoryIri(catalogId, term.value)
            else -> QualityCategory.UNCATEGORIZED
        }

    private fun firstLiteralObject(g: RdfGraph, subject: RdfResource, predicate: Iri): String? =
        g.find(subject, predicate, null).firstNotNullOfOrNull { (it.obj as? Literal)?.lexical }

    private fun firstIriObject(g: RdfGraph, subject: RdfResource, predicate: Iri): String? =
        g.find(subject, predicate, null).firstNotNullOfOrNull { (it.obj as? Iri)?.value }

    /**
     * SHACL validators report violations on nested PropertyShape blank nodes, while catalogue
     * metadata (OOPS code, category) is attached to the parent NodeShape IRI. Copy metadata along
     * structural shape links so [QualityFinding] can resolve [ValidationViolation.shapeUri].
     */
    private fun expandNestedShaclShapeMetadata(g: RdfGraph, metadata: MutableMap<String, ShapeMetadata>) {
        if (metadata.isEmpty()) return
        fun resourceKey(r: RdfResource): String =
            when (r) {
                is Iri -> r.value
                is BlankNode -> r.toString()
            }
        fun rdfListMembers(head: RdfResource): List<RdfResource> {
            val acc = mutableListOf<RdfResource>()
            var cur: RdfResource? = head
            val path = mutableSetOf<RdfResource>()
            while (cur != null && cur != RDF.nil && path.add(cur)) {
                val first = g.find(cur, RDF.first, null).firstOrNull()?.obj
                if (first is RdfResource) acc.add(first)
                val rest = g.find(cur, RDF.rest, null).firstOrNull()?.obj
                cur =
                    when {
                        rest !is RdfResource || rest == RDF.nil -> null
                        else -> rest
                    }
            }
            return acc
        }
        fun structuralChildren(node: RdfResource): Sequence<RdfResource> =
            sequence {
                for (p in SHACLNestedShapeLink.nonListPredicates) {
                    for (t in g.find(node, p, null)) {
                        val o = t.obj
                        if (o is RdfResource) yield(o)
                    }
                }
                for (p in SHACLNestedShapeLink.listPredicates) {
                    for (t in g.find(node, p, null)) {
                        val o = t.obj
                        if (o is RdfResource) {
                            for (m in rdfListMembers(o)) {
                                yield(m)
                            }
                        }
                    }
                }
            }
        val queue = ArrayDeque<Pair<RdfResource, ShapeMetadata>>()
        val expanded = mutableSetOf<String>()
        for ((uri, sm) in metadata) {
            if (!uri.startsWith("_:")) queue.add(Iri(uri) to sm)
        }
        while (queue.isNotEmpty()) {
            val (node, inherited) = queue.removeFirst()
            val nk = resourceKey(node)
            if (!expanded.add(nk)) continue
            if (node is BlankNode && metadata[nk] == null) metadata[nk] = inherited
            for (child in structuralChildren(node)) {
                val ck = resourceKey(child)
                if (child is BlankNode && metadata[ck] == null) metadata[ck] = inherited
                queue.add(child to inherited)
            }
        }
    }

    private object SHACLNestedShapeLink {
        private const val NS = "http://www.w3.org/ns/shacl#"
        val nonListPredicates =
            listOf(
                Iri("${NS}property"),
                Iri("${NS}node"),
                Iri("${NS}not"),
                Iri("${NS}sparql"),
                Iri("${NS}qualifiedValueShape"),
            )
        val listPredicates = listOf(Iri("${NS}and"), Iri("${NS}or"), Iri("${NS}xone"))
    }

    private fun parseCategoryFromEnumName(raw: String): QualityCategory =
        try {
            QualityCategory.valueOf(raw.trim())
        } catch (_: IllegalArgumentException) {
            QualityCategory.UNCATEGORIZED
        }

    /** Map catalogue-specific category IRIs (SKOS / DQ / onto-quality) to [QualityCategory]. */
    private fun mapCategoryIri(catalogId: String, iri: String): QualityCategory {
        val table =
            when (catalogId) {
                "skos-validation" -> SKOS_CATEGORIES
                "data-quality" -> DATA_QUALITY_CATEGORIES
                in OQSH_CATALOG_IDS -> OQSH_CATEGORIES
                else -> return QualityCategory.UNCATEGORIZED
            }
        return table[iri] ?: QualityCategory.UNCATEGORIZED
    }

    private companion object {
        private const val SKOS_NS = "https://w3id.org/kastor/skos-validation#"
        private const val DQ_NS = "http://semwebquality.org/ontologies/dq-constraints#"
        private const val DQCSH_NS = "http://semwebquality.org/ontologies/dq-constraints-shacl#"
        private const val OQSH_NS = "https://w3id.org/kastor/onto-quality#"
        private val SH_CONSTRAINT_COMPONENT = Iri("http://www.w3.org/ns/shacl#ConstraintComponent")
        private val DQCSH_CATEGORY = Iri("${DQCSH_NS}category")
        private val SKVSH_CATEGORY = Iri("${SKOS_NS}category")
        private val SKVSH_RULE = Iri("${SKOS_NS}rule")
        private val OQSH_CATEGORY = Iri("${OQSH_NS}category")
        private val OQSH_PITFALL = Iri("${OQSH_NS}pitfall")
        private val OQSH_TIER = Iri("${OQSH_NS}tier")

        private val OQSH_CATALOG_IDS: Set<String> =
            setOf(
                "owl-quality",
                "embedding-quality",
                "modern-engineering",
                "rdf12-quality",
                "oops-pitfall-registry",
            )

        private val SKOS_CATEGORIES: Map<String, QualityCategory> =
            mapOf(
                "${SKOS_NS}ClassStructure" to QualityCategory.SKOS_CLASS_STRUCTURE,
                "${SKOS_NS}Labels" to QualityCategory.SKOS_LABELS,
                "${SKOS_NS}SemanticRelations" to QualityCategory.SKOS_SEMANTIC_RELATIONS,
                "${SKOS_NS}ConceptSchemes" to QualityCategory.SKOS_CONCEPT_SCHEMES,
                "${SKOS_NS}Mapping" to QualityCategory.SKOS_MAPPING,
                "${SKOS_NS}Collections" to QualityCategory.SKOS_COLLECTIONS,
                "${SKOS_NS}Notations" to QualityCategory.SKOS_NOTATIONS,
            )

        private val DATA_QUALITY_CATEGORIES: Map<String, QualityCategory> =
            mapOf(
                "${DQ_NS}SyntaxConstraints" to QualityCategory.DQ_INTEGRITY,
                "${DQ_NS}UniquenessConstraints" to QualityCategory.DQ_UNIQUENESS,
                "${DQ_NS}LegalValueConstraints" to QualityCategory.DQ_LISTED_VALUES,
                "${DQ_NS}FunctionalDependencyConstraints" to QualityCategory.DQ_FUNCTIONAL_DEPENDENCY,
            )

        private val OQSH_CATEGORIES: Map<String, QualityCategory> =
            mapOf(
                "${OQSH_NS}Metadata" to QualityCategory.OWL_METADATA,
                "${OQSH_NS}Annotations" to QualityCategory.OWL_ANNOTATIONS,
                "${OQSH_NS}PropertyDeclarations" to QualityCategory.OWL_PROPERTY_DECLARATIONS,
                "${OQSH_NS}Hierarchy" to QualityCategory.OWL_HIERARCHY,
                "${OQSH_NS}VocabularyIntegrity" to QualityCategory.OWL_VOCABULARY_INTEGRITY,
                "${OQSH_NS}Inverses" to QualityCategory.OWL_INVERSES,
                "${OQSH_NS}Deprecation" to QualityCategory.OWL_DEPRECATION,
                "${OQSH_NS}Naming" to QualityCategory.OWL_NAMING,
                "${OQSH_NS}Semantics" to QualityCategory.OWL_SEMANTICS,
                "${OQSH_NS}FairCompliance" to QualityCategory.FAIR_COMPLIANCE,
                "${OQSH_NS}UriHygiene" to QualityCategory.URI_HYGIENE,
                "${OQSH_NS}LlmConsumability" to QualityCategory.LLM_CONSUMABILITY,
                "${OQSH_NS}OwlAntiPatterns" to QualityCategory.OWL_ANTI_PATTERNS,
                "${OQSH_NS}Multilingual" to QualityCategory.MULTILINGUAL,
                "${OQSH_NS}Reuse" to QualityCategory.VOCABULARY_REUSE,
                "${OQSH_NS}Maintainability" to QualityCategory.MAINTAINABILITY,
                "${OQSH_NS}Rdf12Conformance" to QualityCategory.RDF12_CONFORMANCE,
            )
    }

    private fun mapQualityTier(tierIri: String?): QualityTier =
        when (tierIri) {
            "https://w3id.org/kastor/onto-quality#tier_Semantic" -> QualityTier.SEMANTIC
            "https://w3id.org/kastor/onto-quality#tier_Reasoning" -> QualityTier.REASONING
            else -> QualityTier.STRUCTURAL
        }

    private fun parsePitfallCode(code: String, catalogId: String): PitfallReference? {
        val trimmed = code.trim()
        val lc = trimmed.lowercase()
        if (lc == "convention") return PitfallReference.Convention
        if (catalogId == "data-quality") return null
        if (catalogId == "skos-validation") return PitfallReference.Skos(trimmed)
        val upper = trimmed.uppercase()
        if (Regex("^N\\d+$", RegexOption.IGNORE_CASE).matches(trimmed)) {
            return PitfallReference.OntoQuality(upper)
        }
        if (Regex("^K\\d+$", RegexOption.IGNORE_CASE).matches(trimmed)) {
            return PitfallReference.KastorExtension(upper)
        }
        if (Regex("^S\\d+$", RegexOption.IGNORE_CASE).matches(trimmed)) {
            return PitfallReference.Skos(upper)
        }
        return PitfallReference.Oops(upper)
    }
}
