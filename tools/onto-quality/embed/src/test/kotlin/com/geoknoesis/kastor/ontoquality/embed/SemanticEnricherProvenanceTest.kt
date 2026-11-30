// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.XSD
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SemanticEnricherProvenanceTest {
    private val ontology =
        Rdf.parse(
            """
            @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
            @prefix ex: <http://example.org/prov#> .
            ex:Car rdfs:label "car" .
            ex:Automobile rdfs:label "automobile" .
            ex:Banana rdfs:label "banana" .
            """.trimIndent(),
            "TURTLE",
        )

    /** "car" and "automobile" get the same direction; "banana" is orthogonal. */
    private val model =
        PrecomputedEmbeddingModel(name = "fixture-model", dimension = 2) { text ->
            if (text.contains("banana")) floatArrayOf(0f, 1f) else floatArrayOf(1f, 0f)
        }

    private fun modeOf(mode: SimilaritySearchMode): List<Literal> {
        val enriched = SemanticEnricher(model, 0.9, SimilarityLimitsPolicy.scaled(), mode).enrich(ontology)
        val triples = enriched.getTriples()
        val roots = triples.filter { it.predicate == RDF.type && it.obj == EnrichmentVocabulary.Enrichment }.map { it.subject }
        assertEquals(1, roots.size, triples.toString())
        val closeTo =
            RdfTriple(Iri("http://example.org/prov#Automobile"), EnrichmentVocabulary.semanticallyCloseTo, Iri("http://example.org/prov#Car"))
        assertTrue(closeTo in triples, triples.toString())
        return triples.filter { it.subject == roots.single() && it.predicate == EnrichmentVocabulary.similaritySearchMode }.map { it.obj as Literal }
    }

    /**
     * The terms the enrichment adds (predicates and classes) are all in the tool's own namespace, which the bundled
     * catalogues exempt from the undeclared-term detectors (P34, P35): an enriched ontology gets no finding for them.
     * The CLI's pipeline test uses a fixed enrichment output with these terms.
     */
    @Test
    fun `the enrichment adds only terms of its own vocabulary`() {
        val added = SemanticEnricher(model, 0.9, SimilarityLimitsPolicy.scaled(), SimilaritySearchMode.Exact).enrichmentOnly(ontology).getTriples()
        val terms = added.map { it.predicate }.toSet() - RDF.type + added.filter { it.predicate == RDF.type }.map { it.obj as Iri }
        assertTrue(terms.isNotEmpty())
        assertTrue(terms.all { it.value.startsWith(EnrichmentVocabulary.NS) }, terms.toString())
    }

    @Test
    fun `enrichment provenance records the similarity search mode`() {
        assertEquals(listOf(Literal("exact", XSD.string)), modeOf(SimilaritySearchMode.Exact))
        assertEquals(
            listOf(Literal("approximate-lsh(tables=20,bitsPerTable=10,seed=42)", XSD.string)),
            modeOf(SimilaritySearchMode.ApproximateLsh()),
        )
    }

    @Test
    fun `label-definition drift preserves range 0 to 2 and covers rdfs Class and skos Concept`() {
        val g =
            Rdf.parse(
                """
                @prefix owl: <http://www.w3.org/2002/07/owl#> .
                @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
                @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
                @prefix ex: <http://example.org/drift#> .
                ex:Opposite a owl:Class ; rdfs:label "hot" ; rdfs:comment "cold" .
                ex:RdfsCls a rdfs:Class ; rdfs:label "same" ; rdfs:comment "same" .
                ex:SkosConcept a skos:Concept ; skos:prefLabel "north" ; skos:definition "east" .
                """.trimIndent(),
                "TURTLE",
            )
        // Custom external-style EmbeddingModel implementation (unsealed interface).
        val customModel =
            object : EmbeddingModel {
                override val name = "custom-test"
                override val dimension = 2
                override val maxTokens = 64
                override val tokenizerDescription = "custom"
                override fun embed(texts: List<String>): List<FloatArray> =
                    texts.map {
                        when (it) {
                            "hot" -> floatArrayOf(1f, 0f)
                            "cold" -> floatArrayOf(-1f, 0f)
                            "same" -> floatArrayOf(1f, 0f)
                            "north" -> floatArrayOf(1f, 0f)
                            "east" -> floatArrayOf(0f, 1f)
                            else -> floatArrayOf(1f, 0f)
                        }
                    }
            }
        val triples = SemanticEnricher(customModel, 0.99).enrichmentOnly(g).getTriples()
        val driftBySubject =
            triples
                .filter { it.predicate == EnrichmentVocabulary.labelDefinitionDriftScore }
                .associate { (it.subject as Iri).value.substringAfter('#') to BigDecimal((it.obj as Literal).lexical) }
        assertEquals(0, BigDecimal("2").compareTo(driftBySubject["Opposite"]))
        assertEquals(0, BigDecimal("0").compareTo(driftBySubject["RdfsCls"]))
        assertEquals(0, BigDecimal("1").compareTo(driftBySubject["SkosConcept"]))
    }

    @Test
    fun `label-definition drift validates definition embedding count and unit norm`() {
        val g =
            Rdf.parse(
                """
                @prefix owl: <http://www.w3.org/2002/07/owl#> .
                @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
                @prefix ex: <http://example.org/bad#> .
                ex:A a owl:Class ; rdfs:label "a" ; rdfs:comment "def" .
                """.trimIndent(),
                "TURTLE",
            )
        val shortReturnModel =
            object : EmbeddingModel {
                override val name = "bad-count"
                override val dimension = 2
                override val maxTokens = 64
                override val tokenizerDescription = "bad"
                var call = 0
                override fun embed(texts: List<String>): List<FloatArray> =
                    if (call++ == 0) texts.map { floatArrayOf(1f, 0f) } else emptyList()
            }
        assertFailsWith<IllegalStateException> { SemanticEnricher(shortReturnModel, 0.9).enrichmentOnly(g) }

        val nonUnitDefModel =
            object : EmbeddingModel {
                override val name = "bad-norm"
                override val dimension = 2
                override val maxTokens = 64
                override val tokenizerDescription = "bad"
                var call = 0
                override fun embed(texts: List<String>): List<FloatArray> =
                    if (call++ == 0) texts.map { floatArrayOf(1f, 0f) } else texts.map { floatArrayOf(5f, 0f) }
            }
        assertFailsWith<IllegalArgumentException> { SemanticEnricher(nonUnitDefModel, 0.9).enrichmentOnly(g) }
    }

    @Test
    fun `deterministic clock and id provider produce identical provenance graphs and list index helper works`() {
        val fixedClock = java.time.Clock.fixed(java.time.Instant.parse("2026-01-15T12:00:00Z"), java.time.ZoneOffset.UTC)
        val first = SemanticEnricher(model, 0.9, fixedClock) { "deterministic-run-1" }.enrichmentOnly(ontology).getTriples().toSet()
        val second = SemanticEnricher(model, 0.9, fixedClock) { "deterministic-run-1" }.enrichmentOnly(ontology).getTriples().toSet()
        assertEquals(first, second)
        assertTrue(first.any { it.subject == Iri("urn:onto-quality:enrichment:deterministic-run-1") && it.predicate == EnrichmentVocabulary.timestamp && (it.obj as Literal).lexical == "2026-01-15T12:00:00Z" })

        val index = SimilarityIndex(
            mapOf(
                Iri("http://example.org/prov#Car") to floatArrayOf(1f, 0f),
                Iri("http://example.org/prov#Automobile") to floatArrayOf(1f, 0f),
                Iri("http://example.org/prov#Banana") to floatArrayOf(0f, 1f),
            ),
        )
        val pairs = index.pairsAboveThresholdList(0.9)
        assertEquals(listOf(Iri("http://example.org/prov#Automobile") to Iri("http://example.org/prov#Car")), pairs)
        assertEquals(pairs, index.pairsAboveThresholdList(0.9, SimilaritySearchLimits()))
        assertEquals(pairs, index.pairsAboveThresholdList(0.9, SimilaritySearchLimits(), SimilaritySearchMode.Exact))
    }
}
