// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.metrics

import com.geoknoesis.kastor.ontoquality.metrics.compute.TermKeys
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.TripleTerm
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.apache.jena.rdf.model.ModelFactory
import java.io.StringReader
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VocabularyMetricsTest {
    private fun loadFixture(name: String): String =
        javaClass.getResourceAsStream("/fixtures/$name")!!.bufferedReader().readText()

    private fun parse(ttl: String) = Rdf.parse(ttl, "TURTLE")

    private fun wideTreeTtl(children: Int = 50): String =
        buildString {
            appendLine("@prefix : <http://example.org/w/> .")
            appendLine("@prefix owl: <http://www.w3.org/2002/07/owl#> .")
            appendLine("@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .")
            appendLine(":A a owl:Class .")
            for (i in 1..children) {
                appendLine(":C$i a owl:Class .")
                appendLine(":C$i rdfs:subClassOf :A .")
            }
        }

    @Test
    fun `empty graph - all OQuaRE metrics not computable`() {
        val g = Rdf.graph {}
        val r = VocabularyMetrics.compute(g)
        for (m in r.owl.oquare.toList() + r.owl.kastorAdapted.toList()) {
            assertFalse(m.computable, m.metricIri)
        }
    }

    @Test
    fun `single class - NOC and CBO not computable, CBOOntoKastor zero, depth one below owl Thing`() {
        val r = VocabularyMetrics.compute(parse(loadFixture("single-class.ttl")))
        // Published NOCOnto / CBOOnto divide by |C| - |Root| = 0.
        assertFalse(r.owl.oquare.numberOfChildren.computable)
        assertFalse(r.owl.oquare.couplingBetweenObjects.computable)
        assertEquals("no non-root classes", r.owl.oquare.couplingBetweenObjects.notes)
        assertFalse(r.owl.kastorAdapted.numberOfChildren.computable)
        assertTrue(r.owl.kastorAdapted.couplingBetweenObjects.computable)
        assertEquals(0.0, r.owl.kastorAdapted.couplingBetweenObjects.rawValue, EPS)
        assertEquals(0.0, r.owl.oquare.tangledness.rawValue, EPS)
        assertTrue(r.owl.oquare.depthOfInheritanceTree.computable)
        // An isolated class is a direct child of owl:Thing: depth 1, one path of length 1.
        assertEquals(1.0, r.owl.oquare.depthOfInheritanceTree.rawValue, EPS)
        assertEquals(1.0, r.owl.oquare.lackOfCohesionInMethods.rawValue, EPS)
    }

    @Test
    fun `linear chain A to D - DIT and NAC`() {
        val r = VocabularyMetrics.compute(parse(loadFixture("linear-chain.ttl")))
        val oq = r.owl.oquare
        // Thing -> A (1) -> B (2) -> C (3) -> D (4).
        assertEquals(4.0, oq.depthOfInheritanceTree.rawValue, EPS)
        assertEquals(1.0, oq.numberOfAncestorClasses.rawValue, EPS)
        // 3 subclass edges over |C| - |Root| = 3 non-root classes.
        assertEquals(1.0, oq.numberOfChildren.rawValue, EPS)
        assertEquals(1.0, oq.couplingBetweenObjects.rawValue, EPS)
        // Kastor couplings: A 0, B {A}, C {B}, D {C} = 3 / 4 classes.
        assertEquals(0.75, r.owl.kastorAdapted.couplingBetweenObjects.rawValue, EPS)
        // No multiple inheritance: TMOnto is 0 (best band) in both definitions.
        assertEquals(0.0, oq.tangledness.rawValue, EPS)
        assertEquals(5, oq.tangledness.score)
        assertEquals(0.0, r.owl.kastorAdapted.tangledness.rawValue, EPS)
        assertEquals(5, r.owl.kastorAdapted.tangledness.score)
        // One path Thing-A-B-C-D of length 4.
        assertEquals(4.0, oq.lackOfCohesionInMethods.rawValue, EPS)
    }

    @Test
    fun `wide tree fan-out - NOC and DIT`() {
        val r = VocabularyMetrics.compute(parse(wideTreeTtl(50)))
        val oq = r.owl.oquare
        assertEquals(2.0, oq.depthOfInheritanceTree.rawValue, EPS)
        // Published: 50 subclass / superclass links over 51 - 1 non-root classes.
        assertEquals(1.0, oq.numberOfChildren.rawValue, EPS)
        assertEquals(1.0, oq.couplingBetweenObjects.rawValue, EPS)
        // Kastor-adapted: A is the only class with subclasses and has 50 of them; 50 couplings over 51 classes.
        assertEquals(50.0, r.owl.kastorAdapted.numberOfChildren.rawValue, EPS)
        assertEquals(1, r.owl.kastorAdapted.numberOfChildren.score)
        assertEquals(50.0 / 51.0, r.owl.kastorAdapted.couplingBetweenObjects.rawValue, EPS)
        assertEquals(1.0, oq.numberOfAncestorClasses.rawValue, EPS)
    }

    @Test
    fun `diamond - NAC mean direct supers on leaf`() {
        val r = VocabularyMetrics.compute(parse(loadFixture("diamond.ttl")))
        assertEquals(2.0, r.owl.oquare.numberOfAncestorClasses.rawValue, EPS)
        assertEquals(3.0, r.owl.oquare.depthOfInheritanceTree.rawValue, EPS)
        // Published TMOnto: |{D}| / 4 classes.
        assertEquals(0.25, r.owl.oquare.tangledness.rawValue, EPS)
        assertEquals(5, r.owl.oquare.tangledness.score)
        assertEquals(2.0, r.owl.kastorAdapted.tangledness.rawValue, EPS)
        assertEquals(4, r.owl.kastorAdapted.tangledness.score)
    }

    @Test
    fun `TMOntoKastor bands distinguish two-parent tangling from no tangling`() {
        val scoring = com.geoknoesis.kastor.ontoquality.metrics.compute.OquareScoring
        assertEquals(listOf(5, 4, 3, 3, 2, 1), listOf(0.0, 2.0, 3.0, 4.0, 8.0, 8.5).map { scoring.scoreTMKastor(it) })
    }

    @Test
    fun `published TMOnto band - at most 2 scores 5`() {
        val scoring = com.geoknoesis.kastor.ontoquality.metrics.compute.OquareScoring
        assertEquals(listOf(5, 5, 4, 4, 3, 2, 1), listOf(0.0, 2.0, 3.0, 4.0, 6.0, 8.0, 8.5).map { scoring.scoreTM(it) })
    }

    @Test
    fun `distinct object count includes RDF 1_2 triple terms`() {
        val ttl =
            """
            @prefix : <http://example.org/tt#> .
            :s :p <<( :a :b :c )>> , :o .
            :t :p <<( :a :b :c )>> , <<( :a :b :d )>> , <<( :a :b "c" )>> .
            """.trimIndent()
        val r = VocabularyMetrics.compute(parse(ttl))
        assertEquals(5L, r.graph.tripleCount)
        // <<( :a :b :c )>> (twice), <<( :a :b :d )>>, <<( :a :b "c" )>> and :o.
        assertEquals(4L, r.graph.distinctObjectCount)
    }

    @Test
    fun `deeply nested RDF 1_2 triple terms do not overflow the stack`() {
        val s = Iri("http://example.org/tt#s")
        val p = Iri("http://example.org/tt#p")
        var current: RdfTerm = Iri("http://example.org/tt#leaf")
        repeat(5_000) {
            current = TripleTerm(RdfTriple(s, p, current))
        }
        val key = TermKeys.objectKey(current)
        assertTrue(key != null && key.contains("T(<depth-limit>)"), "expected depth-capped key, got: $key")
    }

    @Test
    fun `SKOS hasTopConcept prevents false orphans, prefLabelsPerLanguage normalizes tags, and blank-node collections are counted`() {
        val ttl =
            """
            @prefix : <http://example.org/skos#> .
            @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
            :Scheme a skos:ConceptScheme ; skos:hasTopConcept :Top .
            :Top a skos:Concept ; skos:prefLabel "Top"@EN , "Top-US"@en-US .
            :Child a skos:Concept ; skos:inScheme :Scheme ; skos:prefLabel "Child"@en , "Child-US"@en-us .
            :Orphan a skos:Concept ; skos:prefLabel "Orphan"@fr .
            :NamedCol a skos:Collection ; skos:member :Top .
            [ a skos:Collection ; skos:member :Child ] .
            [ a skos:OrderedCollection ; skos:memberList ( :Top :Child ) ] .
            """.trimIndent()
        val sk = VocabularyMetrics.compute(parse(ttl)).skos
        assertEquals(3L, sk.conceptCount.rawValue.toLong())
        // :Top is linked via :Scheme skos:hasTopConcept :Top, :Child via skos:inScheme, only :Orphan is orphaned.
        assertEquals(1L, sk.orphanConceptCount.rawValue.toLong())
        assertEquals(mapOf("en" to 2L, "en-us" to 2L, "fr" to 1L), sk.prefLabelsPerLanguage)
        assertEquals(2L, sk.collectionCount)
        assertEquals(1L, sk.orderedCollectionCount)
    }

    @Test
    fun `Kastor-adapted variants are serialised under their own names`() {
        val r = VocabularyMetrics.compute(parse(loadFixture("diamond.ttl")))
        val json = Json.parseToJsonElement(r.toJson()).jsonObject.getValue("owl").jsonObject
        val adapted = json.getValue("kastorAdapted").jsonObject
        assertEquals(setOf("couplingBetweenObjectsKastor", "numberOfChildrenKastor", "tanglednessKastor"), adapted.keys)
        assertEquals("TMOntoKastor", adapted.getValue("tanglednessKastor").jsonObject.getValue("oquareName").jsonPrimitive.content)
        assertEquals("2.0", adapted.getValue("tanglednessKastor").jsonObject.getValue("rawValue").jsonPrimitive.content)
        assertEquals("0.25", json.getValue("oquare").jsonObject.getValue("tanglednessOquare").jsonObject.getValue("rawValue").jsonPrimitive.content)

        val m = ModelFactory.createDefaultModel()
        m.read(StringReader(r.toTurtle()), null, "TTL")
        val ns = "https://w3id.org/kastor/metrics#"
        val report = m.listSubjectsWithProperty(m.createProperty("${ns}tanglednessKastor")).toList().single()
        assertEquals(2L, report.getProperty(m.createProperty("${ns}tanglednessKastor")).long)
        val schemes =
            m.listStatements(null, m.createProperty("${ns}onMetric"), m.createResource("${ns}tanglednessKastor")).toList()
                .map { it.subject.getProperty(m.createProperty("${ns}scoringScheme")).resource.uri }
        assertEquals(listOf("${ns}KastorAdaptedScoring"), schemes)

        assertTrue(r.describeText().contains("[Kastor-adapted (not OQuaRE)]"), r.describeText())
        assertTrue(r.describeMarkdown().contains("### Kastor-adapted (not OQuaRE)"), r.describeMarkdown())
    }

    @Test
    fun `text and Markdown reports use LF line ends throughout, on every platform`() {
        val r = VocabularyMetrics.compute(parse(loadFixture("diamond.ttl")))
        for (rendered in listOf(r.describeText(), r.describeMarkdown())) {
            assertFalse(rendered.contains('\r'), "mixed line ends: ${rendered.replace("\r", "<CR>")}")
            assertTrue(rendered.contains("\n\n"), rendered)
        }
        assertTrue(r.describeMarkdown().endsWith("\n"))
    }

    @Test
    fun `distinct object count keys literals by lexical form, datatype and language`() {
        val ttl =
            """
            @prefix : <http://example.org/void#> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            :s :p "1", "1"^^xsd:integer, "1"@en, "1"@fr, :o .
            :t :p "1" .
            """.trimIndent()
        val r = VocabularyMetrics.compute(parse(ttl))
        assertEquals(6L, r.graph.tripleCount)
        // "1" (xsd:string), "1"^^xsd:integer, "1"@en, "1"@fr and :o; the second plain "1" is the same term.
        assertEquals(5L, r.graph.distinctObjectCount)
    }

    @Test
    fun `SKOS definition coverage counts skos definition only`() {
        val ttl =
            """
            @prefix : <http://example.org/skosdef#> .
            @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
            @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
            :c1 a skos:Concept ; skos:definition "Defined." .
            :c2 a skos:Concept ; rdfs:comment "Only a comment." .
            """.trimIndent()
        val r = VocabularyMetrics.compute(parse(ttl))
        assertEquals(0.5, r.skos.definitionCoverage.rawValue, EPS)
    }

    @Test
    fun `cycle A B A - cycle participants counted and DITOnto is not computable`() {
        val r = VocabularyMetrics.compute(parse(loadFixture("cycle.ttl")))
        assertEquals(2L, r.owl.extensions.classHierarchyDepth.cyclesDetected)
        assertEquals(2, r.owl.extensions.classHierarchyDepth.cycleParticipants.size)
        assertFalse(r.owl.oquare.depthOfInheritanceTree.computable)
        assertEquals(null, r.owl.oquare.depthOfInheritanceTree.score)
    }

    @Test
    fun `ANOnto counts skos, dcterms, and custom annotation properties and ontologyHeaders detects alternate metadata`() {
        val ttl =
            """
            @prefix : <http://example.org/ann#> .
            @prefix owl: <http://www.w3.org/2002/07/owl#> .
            @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
            @prefix dct: <http://purl.org/dc/terms/> .
            @prefix cc: <http://creativecommons.org/ns#> .
            @prefix schema: <https://schema.org/> .
            <http://example.org/ann> a owl:Ontology ;
                dct:title "My Ontology" ;
                dct:description "Description" ;
                owl:versionInfo "1.2.3" ;
                cc:license <https://creativecommons.org/licenses/by/4.0/> .
            <http://example.org/ann2> a owl:Ontology ;
                schema:license <https://spdx.org/licenses/Apache-2.0> .
            :editorialNote a owl:AnnotationProperty .
            :A a owl:Class ;
                skos:prefLabel "A" ;
                skos:altLabel "Alpha" ;
                dct:title "Title A" ;
                dct:description "Desc A" ;
                :editorialNote "Note A" .
            """.trimIndent()
        val r = VocabularyMetrics.compute(parse(ttl))
        assertEquals(5.0, r.owl.oquare.annotationRichness.rawValue, EPS)
        val headers = r.owl.extensions.ontologyHeaders.associateBy { it.ontologyIri }
        val h1 = headers.getValue("http://example.org/ann")
        assertTrue(h1.hasLabel && h1.hasComment && h1.hasVersionIri && h1.hasLicense)
        assertTrue(headers.getValue("http://example.org/ann2").hasLicense)
    }

    @Test
    fun `JSON topNByFanOut stays sorted descending by directChildCount and deterministic clock plus turtle IRI work`() {
        val ttl =
            """
            @prefix : <http://example.org/fan#> .
            @prefix owl: <http://www.w3.org/2002/07/owl#> .
            @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
            :Alpha a owl:Class .
            :Zeta a owl:Class .
            :A1 rdfs:subClassOf :Alpha .
            :Z1 rdfs:subClassOf :Zeta .
            :Z2 rdfs:subClassOf :Zeta .
            :Z3 rdfs:subClassOf :Zeta .
            """.trimIndent()
        val fixedClock = java.time.Clock.fixed(java.time.Instant.parse("2026-06-01T00:00:00Z"), java.time.ZoneOffset.UTC)
        val r1 = VocabularyMetrics.compute(parse(ttl), MetricsConfig.default(), fixedClock)
        val r2 = VocabularyMetrics.compute(parse(ttl), MetricsConfig.default(), fixedClock)
        assertEquals(r1, r2)
        assertEquals(r1.toTurtle("urn:kastor:metrics:fixed"), r2.toTurtle("urn:kastor:metrics:fixed"))
        assertEquals(VocabularyMetricsReport.resolvedModuleVersion(), r1.moduleVersion)

        val topN =
            Json.parseToJsonElement(r1.toJson())
                .jsonObject.getValue("owl")
                .jsonObject.getValue("extensions")
                .jsonObject.getValue("subClassFanOut")
                .jsonObject.getValue("topNByFanOut")
        val array = topN as kotlinx.serialization.json.JsonArray
        assertEquals("http://example.org/fan#Zeta", array[0].jsonObject.getValue("parent").jsonPrimitive.content)
        assertEquals("3", array[0].jsonObject.getValue("directChildCount").jsonPrimitive.content)
        assertEquals("http://example.org/fan#Alpha", array[1].jsonObject.getValue("parent").jsonPrimitive.content)

        // Guard non-finite doubles in JSON serialization.
        val nanReport = r1.copy(
            owl = r1.owl.copy(
                oquare = r1.owl.oquare.copy(
                    annotationRichness = r1.owl.oquare.annotationRichness.copy(rawValue = Double.NaN),
                ),
            ),
        )
        Json.parseToJsonElement(nanReport.toJson())
    }

    @Test
    fun `SKOS sibling cohorts fixture`() {
        val r = VocabularyMetrics.compute(parse(loadFixture("skos-sibling-cohorts.ttl")))
        val sk = r.skos
        assertEquals(9L, sk.conceptCount.rawValue.toLong())
        assertEquals(3.0, sk.siblingCohorts.cohortCount.rawValue, EPS)
        assertEquals(2.0, sk.siblingCohorts.maxCohortSize.rawValue, EPS)
        assertEquals(2L, sk.structuralEdgeCounts.relatedEdges)
    }

    @Test
    fun `empty SKOS section counts zero concepts`() {
        val r = VocabularyMetrics.compute(parse(loadFixture("linear-chain.ttl")))
        assertEquals(0.0, r.skos.conceptCount.rawValue, EPS)
        assertFalse(r.skos.prefLabelCoverage.computable)
        assertFalse(r.skos.definitionCoverage.computable)
    }

    @Test
    fun `determinism - same graph yields equal reports aside from timestamp`() {
        val g = parse(loadFixture("small-synthetic.ttl"))
        val r1 = VocabularyMetrics.compute(g)
        val r2 = VocabularyMetrics.compute(g)
        assertEquals(r1.copy(computedAt = r2.computedAt), r2)
    }

    @Test
    fun `JSON output parses`() {
        val r = VocabularyMetrics.compute(parse(loadFixture("linear-chain.ttl")))
        Json.parseToJsonElement(r.toJson())
    }

    @Test
    fun `Turtle output parses with Jena`() {
        val r = VocabularyMetrics.compute(parse(loadFixture("linear-chain.ttl")))
        val m = ModelFactory.createDefaultModel()
        m.read(StringReader(r.toTurtle()), null, "TTL")
    }

    @Test
    fun `Markdown output non-empty`() {
        val r = VocabularyMetrics.compute(parse(loadFixture("linear-chain.ttl")))
        assertTrue(r.describeMarkdown().contains("OQuaRE"))
    }

    @Test
    fun `sections are sliced from the structured report, header kept, whole report equals all sections`() {
        val r = VocabularyMetrics.compute(parse(loadFixture("linear-chain.ttl")))
        val text = { s: Set<MetricsSection> -> r.describeText(s) }
        assertEquals(r.describeText(), text(MetricsSection.ALL))
        assertEquals(r.describeMarkdown(), r.describeMarkdown(MetricsSection.ALL))
        for (render in listOf(text) + listOf { s: Set<MetricsSection> -> r.describeMarkdown(s) }) {
            for (section in MetricsSection.entries) {
                assertTrue(render(setOf(section)).contains("Computed at"), "$section keeps the header")
            }
        }
        val graph = text(setOf(MetricsSection.GRAPH))
        assertTrue(graph.contains("[Graph]") && !graph.contains("[OQuaRE]") && !graph.contains("[SKOS]"), graph)
        val owl = text(setOf(MetricsSection.OWL))
        assertTrue(owl.contains("[OQuaRE]") && owl.contains("[Kastor-adapted") && !owl.contains("[Graph]") && !owl.contains("[SKOS]"), owl)
        val skos = text(setOf(MetricsSection.SKOS))
        assertTrue(skos.contains("[SKOS]") && !skos.contains("[OQuaRE]") && !skos.contains("[Graph]"), skos)
        val md = r.describeMarkdown(setOf(MetricsSection.OWL))
        assertTrue(md.contains("### Structural") && !md.contains("## SKOS extensions") && !md.contains("VoID-style"), md)
    }

    @Test
    fun `MetricsConfig validates maxDepthCap and topNHotSpots bounds`() {
        val minValid = MetricsConfig(maxDepthCap = 1, topNHotSpots = 0)
        assertEquals(1, minValid.maxDepthCap)
        assertEquals(0, minValid.topNHotSpots)

        assertFailsWith<IllegalArgumentException> { MetricsConfig(maxDepthCap = 0) }
        assertFailsWith<IllegalArgumentException> { MetricsConfig(maxDepthCap = -5) }
        assertFailsWith<IllegalArgumentException> { MetricsConfig(topNHotSpots = -1) }
        assertFailsWith<IllegalArgumentException> { MetricsConfig.builder().maxDepthCap(0).build() }
        assertFailsWith<IllegalArgumentException> { MetricsConfig.builder().topNHotSpots(-2).build() }
    }

    companion object {
        private const val EPS = 1e-9
    }
}
