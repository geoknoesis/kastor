// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.decimal
import com.geoknoesis.kastor.rdf.jena.JenaBridge
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.XSD
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Reads labels from an ontology, computes embeddings, and materializes similarity triples.
 *
 * Pairwise similarity uses a [SimilarityIndex] with explicit resource limits. By default the search is exact and
 * its limits scale with the number of labelled entities ([SimilarityLimitsPolicy.scaled]); a
 * [SimilaritySearchMode.ApproximateLsh] mode is available for large vocabularies. The mode used is recorded on the
 * enrichment node. Exhausted limits raise [SimilaritySearchBudgetExceededException].
 * Constructor-supplied models remain caller-owned. [default] creates an owned model;
 * close that enricher with `use` to release its native resources.
 */
public class SemanticEnricher(
    private val model: EmbeddingModel,
    private val threshold: Double = 0.85,
) : AutoCloseable {
    private val closed = AtomicBoolean()
    private var ownedModel: AutoCloseable? = null
    private var limitsPolicy: SimilarityLimitsPolicy = SimilarityLimitsPolicy.scaled()
    private var searchMode: SimilaritySearchMode = SimilaritySearchMode.Exact
    private var labelLanguage: String? = null
    private var clock: Clock = Clock.systemUTC()
    private var enrichmentIdProvider: () -> String = { UUID.randomUUID().toString() }
    init { require(threshold.isFinite() && threshold in -1.0..1.0) }

    /** Exact search with the same fixed [limits] for every ontology. */
    public constructor(model: EmbeddingModel, threshold: Double, limits: SimilaritySearchLimits) : this(model, threshold) {
        limitsPolicy = SimilarityLimitsPolicy.fixed(limits)
    }

    public constructor(
        model: EmbeddingModel,
        threshold: Double,
        limitsPolicy: SimilarityLimitsPolicy,
        mode: SimilaritySearchMode,
    ) : this(model, threshold) {
        this.limitsPolicy = limitsPolicy
        searchMode = mode
    }

    /**
     * As the four-argument constructor, embedding labels in [labelLanguage] (for example `"fr"`) where an entity has
     * one; null uses the ontology's dominant label language (see [LabelExtractor]).
     */
    public constructor(
        model: EmbeddingModel,
        threshold: Double,
        limitsPolicy: SimilarityLimitsPolicy,
        mode: SimilaritySearchMode,
        labelLanguage: String?,
    ) : this(model, threshold, limitsPolicy, mode) {
        this.labelLanguage = labelLanguage?.let(LabelExtractor::normalizeLanguage)
    }

    /**
     * Deterministic enrichment constructor allowing callers to inject [clock] and [enrichmentIdProvider]
     * (for reproducible provenance IRIs and timestamps in CI / snapshot tests).
     */
    public constructor(
        model: EmbeddingModel,
        threshold: Double,
        limitsPolicy: SimilarityLimitsPolicy,
        mode: SimilaritySearchMode,
        labelLanguage: String?,
        clock: Clock,
        enrichmentIdProvider: () -> String = { UUID.randomUUID().toString() },
    ) : this(model, threshold, limitsPolicy, mode, labelLanguage) {
        this.clock = clock
        this.enrichmentIdProvider = enrichmentIdProvider
    }

    /** Convenience deterministic constructor using default scaled exact limits. */
    public constructor(
        model: EmbeddingModel,
        threshold: Double,
        clock: Clock,
        enrichmentIdProvider: () -> String = { UUID.randomUUID().toString() },
    ) : this(model, threshold) {
        this.clock = clock
        this.enrichmentIdProvider = enrichmentIdProvider
    }
    /**
     * Reads labels from [ontology], embeds them, and returns a NEW [RdfGraph] containing the
     * original triples plus `oqsh:semanticallyCloseTo` triples and enrichment provenance.
     */
    public fun enrich(ontology: RdfGraph): RdfGraph {
        check(!closed.get()) { "Semantic enricher is closed" }
        val out = JenaBridge.createEmptyModel()
        // Streamed: no list copy of the input graph next to the enriched one.
        out.addTriples(ontology.getTriplesSequence())
        out.addTriples(enrichmentOnly(ontology).getTriples())
        return out
    }

    /**
     * Like [enrich] but contains only enrichment triples (similarity, drift scores, provenance).
     */
    public fun enrichmentOnly(ontology: RdfGraph): RdfGraph {
        check(!closed.get()) { "Semantic enricher is closed" }
        val labelMap = LabelExtractor.extractLabelTexts(ontology, language = labelLanguage)
        if (labelMap.isEmpty()) {
            return provenanceGraph(
                modelHash = modelHash(),
                entitiesProcessed = 0,
                pairsAboveThreshold = 0,
                labelDriftTriples = emptyList(),
                similarityTriples = emptyList(),
            )
        }

        val sortedEntries = labelMap.entries.sortedBy { it.key.toString() }
        val texts = sortedEntries.map { it.value }
        val vectors = model.embed(texts)
        check(vectors.size == texts.size) { "Embedding model returned ${vectors.size} vectors for ${texts.size} inputs" }
        val embeddings = sortedEntries.map { it.key }.zip(vectors).toMap()

        val index = SimilarityIndex(embeddings)
        val similarityTriples =
            index.pairsAboveThreshold(threshold, limitsPolicy.limitsFor(labelMap.size), searchMode).map { (a, b) ->
                RdfTriple(a, EnrichmentVocabulary.semanticallyCloseTo, b)
            }.toList()

        val labelDriftTriples = computeLabelDefinitionDrift(ontology, embeddings)

        return provenanceGraph(
            modelHash = modelHash(),
            entitiesProcessed = labelMap.size,
            pairsAboveThreshold = similarityTriples.size,
            labelDriftTriples = labelDriftTriples,
            similarityTriples = similarityTriples,
        )
    }

    /**
     * Label vectors already computed for the similarity index are reused (label strings are built by the same
     * [LabelExtractor] join); only definitions, and labels not present in [labelVectors], are embedded here.
     */
    private fun computeLabelDefinitionDrift(
        ontology: RdfGraph,
        labelVectors: Map<out RdfResource, FloatArray>,
    ): List<RdfTriple> {
        val pairs = LabelExtractor.extractLabelAndDefinitionTexts(ontology, language = labelLanguage)
        if (pairs.isEmpty()) return emptyList()
        val missingLabels = pairs.filter { (iri, _) -> iri !in labelVectors }
        val freshLabels =
            if (missingLabels.isEmpty()) {
                emptyMap()
            } else {
                val freshVectors = model.embed(missingLabels.map { it.second.first })
                check(freshVectors.size == missingLabels.size) {
                    "Embedding model returned ${freshVectors.size} vectors for ${missingLabels.size} label inputs"
                }
                freshVectors.forEach(::validateUnitVector)
                missingLabels.map { it.first }.zip(freshVectors).toMap()
            }
        val labelEmb = pairs.map { (iri, _) -> labelVectors[iri] ?: freshLabels.getValue(iri) }
        val defEmb = model.embed(pairs.map { it.second.second })
        check(defEmb.size == pairs.size) {
            "Embedding model returned ${defEmb.size} vectors for ${pairs.size} definition inputs"
        }
        return pairs.indices.map { i ->
            val labelVec = labelEmb[i]
            val defVec = defEmb[i]
            validateUnitVector(defVec, expectedDimension = labelVec.size)
            val cosine = dotProduct(labelVec, defVec).coerceIn(-1.0, 1.0)
            val driftScore = (1.0 - cosine).coerceIn(0.0, 2.0)
            val bd = BigDecimal.valueOf(driftScore).setScale(6, RoundingMode.HALF_UP)
            RdfTriple(
                pairs[i].first,
                EnrichmentVocabulary.labelDefinitionDriftScore,
                decimal(bd),
            )
        }
    }

    /** Hash of the ONNX model; computed once per model instance by [OnnxEmbeddingModel.modelSha256]. */
    private fun modelHash(): String = (model as? OnnxEmbeddingModel)?.modelSha256 ?: "unknown"

    private fun provenanceGraph(
        modelHash: String,
        entitiesProcessed: Int,
        pairsAboveThreshold: Int,
        labelDriftTriples: List<RdfTriple>,
        similarityTriples: List<RdfTriple>,
    ): RdfGraph {
        val g = JenaBridge.createEmptyModel()
        val enrichmentId = enrichmentIdProvider().trim()
        require(enrichmentId.isNotEmpty()) { "enrichmentIdProvider must return a non-blank id" }
        val root = Iri("urn:onto-quality:enrichment:$enrichmentId")
        val hash = modelHash

        fun stringLit(s: String) = Literal(s, XSD.string)

        g.addTriple(RdfTriple(root, RDF.type, EnrichmentVocabulary.Enrichment))
        g.addTriple(RdfTriple(root, EnrichmentVocabulary.model, stringLit(model.name)))
        g.addTriple(RdfTriple(root, EnrichmentVocabulary.modelHash, stringLit(hash)))
        g.addTriple(RdfTriple(root, EnrichmentVocabulary.threshold, decimal(BigDecimal.valueOf(threshold))))
        g.addTriple(RdfTriple(root, EnrichmentVocabulary.tokenizer, stringLit(model.tokenizerDescription)))
        g.addTriple(RdfTriple(root, EnrichmentVocabulary.similaritySearchMode, stringLit(searchMode.label)))
        g.addTriple(
            RdfTriple(
                root,
                EnrichmentVocabulary.timestamp,
                Literal(Instant.now(clock).toString(), XSD.dateTime),
            ),
        )
        g.addTriple(
            RdfTriple(
                root,
                EnrichmentVocabulary.entitiesProcessed,
                Literal(entitiesProcessed.toString(), XSD.integer),
            ),
        )
        g.addTriple(
            RdfTriple(
                root,
                EnrichmentVocabulary.pairsAboveThreshold,
                Literal(pairsAboveThreshold.toString(), XSD.integer),
            ),
        )
        g.addTriples(similarityTriples)
        g.addTriples(labelDriftTriples)
        return g
    }

    /** Closes this enricher and any model it owns; caller-supplied models remain open. */
    override fun close() {
        if (closed.compareAndSet(false, true)) ownedModel?.close()
    }

    public companion object {
        /** Creates an enricher that owns its native model. Close the result with `use`. */
        public fun default(): SemanticEnricher {
            val model = OnnxEmbeddingModel.fromMiniLm()
            return try {
                SemanticEnricher(model).apply { ownedModel = model }
            } catch (failure: Throwable) {
                model.close()
                throw failure
            }
        }

        /** [default] under a name Java can call (`default` is a Java keyword). */
        @JvmStatic
        public fun withMiniLm(): SemanticEnricher = default()

        private fun validateUnitVector(vector: FloatArray, expectedDimension: Int? = null) {
            require(vector.isNotEmpty() && (expectedDimension == null || vector.size == expectedDimension) && vector.all { it.isFinite() }) {
                "Embedding dimensions must agree and values must be finite"
            }
            val normSq = vector.sumOf { it.toDouble() * it.toDouble() }
            require(kotlin.math.abs(normSq - 1.0) < 0.001) { "Drift embeddings must be L2 normalized" }
        }

        private fun dotProduct(a: FloatArray, b: FloatArray): Double {
            var s = 0.0
            for (i in a.indices) s += a[i].toDouble() * b[i].toDouble()
            return s
        }
    }
}
