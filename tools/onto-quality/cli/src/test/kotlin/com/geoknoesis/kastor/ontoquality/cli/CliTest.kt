// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.cli

import com.geoknoesis.kastor.ontoquality.QualityReport
import com.geoknoesis.kastor.ontoquality.embed.SimilaritySearchBudgetExceededException
import com.geoknoesis.kastor.ontoquality.embed.SimilaritySearchMode
import com.geoknoesis.kastor.ontoquality.explanation.ExplainedQualityReport
import com.geoknoesis.kastor.ontoquality.explanation.ExplanationFailure
import com.geoknoesis.kastor.ontoquality.explanation.FindingExplanation
import com.geoknoesis.kastor.ontoquality.explanation.FindingRef
import com.geoknoesis.kastor.ontoquality.explanation.QualityExplanationEnricher
import com.geoknoesis.kastor.ontoquality.llm.LlmExplanationConfig
import com.geoknoesis.kastor.ontoquality.reasoning.OntoQualityReasoningProfile
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfFormat
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.shacl.ConstraintType
import com.geoknoesis.kastor.rdf.shacl.ShaclConstraint
import com.geoknoesis.kastor.rdf.shacl.ValidationReport
import com.geoknoesis.kastor.rdf.shacl.ValidationStatistics
import com.geoknoesis.kastor.rdf.shacl.ValidationViolation
import com.geoknoesis.kastor.rdf.shacl.ViolationSeverity
import com.geoknoesis.kastor.rdf.vocab.OWL
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.RDFS
import com.github.ajalt.clikt.testing.test
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CliTest {
    @TempDir lateinit var dir: Path

    private val ontologyTtl =
        """
        @prefix : <http://example.org/cli#> .
        @prefix owl: <http://www.w3.org/2002/07/owl#> .
        @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
        :Animal a owl:Class .
        :Dog a owl:Class ; rdfs:subClassOf :Animal .
        :owns a owl:ObjectProperty .
        """.trimIndent()

    /** OOPS P06: a property in an rdfs:subPropertyOf cycle violates a `sh:Violation` shape of owl-quality. */
    private val violationTtl =
        """
        @prefix : <http://example.org/sym#> .
        @prefix owl: <http://www.w3.org/2002/07/owl#> .
        @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
        :knows a owl:ObjectProperty ; rdfs:subPropertyOf :knownBy .
        :knownBy a owl:ObjectProperty ; rdfs:subPropertyOf :knows .
        """.trimIndent()

    /** No triples at all: no SHACL focus nodes, hence no findings in any catalog. */
    private val emptyTtl = "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"

    private fun ontology(name: String = "onto.ttl", content: String = ontologyTtl): Path =
        dir.resolve(name).also { it.writeText(content) }

    /** Fake enrichment step: records lifecycle, returns the graph unchanged (no ONNX model). */
    private class FakeEnricherFactory(val failure: Throwable? = null, val openFailure: Throwable? = null) : PipelineEnricherFactory {
        var opened = 0
        var closed = 0

        override fun open(options: EmbeddingCliOptions): PipelineEnricher {
            openFailure?.let { throw it }
            opened++
            return object : PipelineEnricher {
                override fun enrich(ontology: RdfGraph): RdfGraph {
                    failure?.let { throw it }
                    return ontology
                }

                override fun close() {
                    closed++
                }
            }
        }
    }

    /** LLM opt-in plus a (fake) OpenAI key: explanation prerequisites are met; enrichers are always fakes. */
    private val llmEnv = { name: String ->
        when (name) {
            LLM_EXPLAIN_ENV -> "true"
            LlmExplanationConfig.OPENAI_API_KEY -> "sk-test-not-a-real-key"
            else -> null
        }
    }

    private class Run(val status: Int, val err: String)

    private fun run(argv: List<String>, environment: CliEnvironment = CliEnvironment()): Run {
        val err = StringBuilder()
        val status = runOntoQa(argv, environment) { err.appendLine(it) }
        return Run(status, err.toString())
    }

    private fun tempIntermediates(): Set<Path> =
        Path.of(System.getProperty("java.io.tmpdir")).listDirectoryEntries("onto-qa-*.enriched.ttl").toSet()

    private fun findingSeverities(json: String): List<String> =
        Json.parseToJsonElement(json).jsonObject.getValue("findings").jsonArray.map {
            it.jsonObject.getValue("severity").jsonPrimitive.content
        }

    // ---- P1: relative IRIs ------------------------------------------------------------------------------------

    @Test
    fun `Turtle with relative IRIs is parsed against a path-independent base IRI`() {
        val file =
            ontology(
                "relative.ttl",
                """
                @prefix owl: <http://www.w3.org/2002/07/owl#> .
                @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
                <> a owl:Ontology ; rdfs:label "Relative" .
                <#Foo> a owl:Class .
                <#Bar> a owl:Class ; rdfs:subClassOf <#Foo> .
                <Sub> a owl:Class ; rdfs:subClassOf <#Bar> .
                """.trimIndent(),
            )
        assertEquals("urn:onto-qa:input/relative.ttl", defaultBaseIri(file))
        val base = "urn:onto-qa:input/relative.ttl"
        val triples = parseOntology(file, RdfFormat.TURTLE).getTriples()
        assertTrue(RdfTriple(Iri(base), RDF.type, OWL.Ontology) in triples, triples.toString())
        assertTrue(RdfTriple(Iri("$base#Bar"), RDFS.subClassOf, Iri("$base#Foo")) in triples, triples.toString())
        assertTrue(RdfTriple(Iri("urn:onto-qa:input/Sub"), RDFS.subClassOf, Iri("$base#Bar")) in triples, triples.toString())

        val out = dir.resolve("relative-metrics.json")
        val result = run(listOf("metrics", file.toString(), "--format", "json", "--output", out.toString()))
        assertEquals(EXIT_OK, result.status, result.err)
        assertTrue(Regex("\"totalNamedClasses\"\\s*:\\s*3").containsMatchIn(out.readText()), out.readText())
        assertFalse(out.readText().contains("file:"), out.readText())
    }

    @Test
    fun `--base-iri overrides the default and must be absolute`() {
        val file = ontology("named.ttl", "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n<#Foo> a owl:Class .\n")
        val triples = parseOntology(file, RdfFormat.TURTLE, "https://example.org/onto").getTriples()
        assertEquals(listOf(RdfTriple(Iri("https://example.org/onto#Foo"), RDF.type, OWL.Class)), triples.toList())
        assertEquals("urn:onto-qa:input/my%20onto%C3%A9.ttl", defaultBaseIri(Path.of("some", "dir", "my onto\u00E9.ttl")))

        val out = dir.resolve("named.json")
        val ok = run(listOf("metrics", file.toString(), "--base-iri", "https://example.org/onto", "--format", "json", "--output", out.toString()))
        assertEquals(EXIT_OK, ok.status, ok.err)
        val bad = run(listOf("check", file.toString(), "--base-iri", "relative/path"))
        assertEquals(EXIT_USAGE, bad.status, bad.err)
        assertTrue(bad.err.contains("--base-iri must be an absolute IRI such as https://example.org/onto (got 'relative/path')"), bad.err)
    }

    @Test
    fun `finding refs and IRIs are identical for the same file in two directories`() {
        val content = "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n<#Undocumented> a owl:Class .\n<#Other> a owl:Class .\n"
        fun check(sub: String): String {
            val folder = Files.createDirectories(dir.resolve(sub).resolve("nested-$sub"))
            val file = folder.resolve("onto.ttl").also { it.writeText(content) }
            val out = dir.resolve("$sub.json")
            val result = run(listOf("check", file.toString(), "--catalog", "owl-quality", "--severity", "info", "--format", "json", "--output", out.toString()))
            assertEquals(EXIT_FINDINGS, result.status, result.err)
            return out.readText()
        }
        val first = check("alice")
        val second = check("bob")
        fun refs(json: String) =
            Json.parseToJsonElement(json).jsonObject.getValue("findings").jsonArray.map { it.jsonObject.getValue("findingRef").jsonPrimitive.content }
        assertTrue(refs(first).isNotEmpty(), first)
        assertEquals(refs(first), refs(second))
        assertEquals(first, second)
        assertTrue(first.contains("urn:onto-qa:input/onto.ttl#Undocumented"), first)
        assertFalse(first.contains("alice") || first.contains("file:"), first)
    }

    @Test
    fun `RDF-XML with relative about attributes is parsed against the file URI`() {
        val file =
            ontology(
                "relative.owl",
                """
                <?xml version="1.0"?>
                <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"
                         xmlns:owl="http://www.w3.org/2002/07/owl#"
                         xmlns:rdfs="http://www.w3.org/2000/01/rdf-schema#">
                  <owl:Ontology rdf:about=""/>
                  <owl:Class rdf:about="#Foo"/>
                  <owl:Class rdf:about="#Bar">
                    <rdfs:subClassOf rdf:resource="#Foo"/>
                  </owl:Class>
                </rdf:RDF>
                """.trimIndent(),
            )
        val base = "urn:onto-qa:input/relative.owl"
        val triples = parseOntology(file, RdfFormat.RDF_XML).getTriples()
        assertTrue(RdfTriple(Iri(base), RDF.type, OWL.Ontology) in triples, triples.toString())
        assertTrue(RdfTriple(Iri("$base#Bar"), RDFS.subClassOf, Iri("$base#Foo")) in triples, triples.toString())

        val result = run(listOf("check", file.toString(), "--catalog", "rdf12-quality", "--severity", "violation", "--output", dir.resolve("x.txt").toString()))
        // No RDF 1.2 constructs, so the rdf12-quality catalog reports nothing.
        assertEquals(EXIT_OK, result.status, result.err)
    }

    // ---- P2: exit codes ---------------------------------------------------------------------------------------

    @Test
    fun `exit 0 when no findings reach the threshold`() {
        val out = dir.resolve("empty.json")
        val result = run(listOf("check", ontology("empty.ttl", emptyTtl).toString(), "--catalog", "all", "--severity", "info", "--format", "json", "--output", out.toString()))
        assertEquals(emptyList(), findingSeverities(out.readText()))
        assertEquals(EXIT_OK, result.status, result.err)
    }

    @Test
    fun `exit 1 when findings reach --severity, including info`() {
        val out = dir.resolve("report.json")
        // P26 is a sh:Violation shape: the default --severity violation fails.
        val strict = run(listOf("check", ontology("violation.ttl", violationTtl).toString(), "--catalog", "owl-quality", "--format", "json", "--output", out.toString()))
        assertEquals(EXIT_FINDINGS, strict.status, strict.err)
        assertTrue("VIOLATION" in findingSeverities(out.readText()), out.readText())

        // --severity info fails on any finding at or above INFO (unlabelled classes in the default fixture).
        val lenient = run(listOf("check", ontology().toString(), "--catalog", "owl-quality", "--severity", "info", "--output", dir.resolve("r.txt").toString()))
        assertEquals(EXIT_FINDINGS, lenient.status, lenient.err)
    }

    @Test
    fun `--explain without the LLM opt-in warns, and fails with --fail-on-explain-error`() {
        val env = { _: String -> null }
        val argv = listOf("check", ontology("empty.ttl", emptyTtl).toString(), "--catalog", "owl-quality", "--explain", "--output", dir.resolve("o.txt").toString())

        val lenient = ontoQualityApp(CliEnvironment(env = env)).test(argv)
        assertEquals(EXIT_OK, lenient.statusCode, lenient.stderr)
        assertEquals(
            listOf("onto-qa: warning: LLM explanations skipped: KASTOR_ONTO_QUALITY_LLM is not set to true (required by --explain)."),
            lenient.stderr.lines().filter { it.isNotEmpty() },
        )

        val strict = ontoQualityApp(CliEnvironment(env = env)).test(argv + "--fail-on-explain-error")
        assertEquals(EXIT_EXPLAIN_ERROR, strict.statusCode, strict.stderr)
        assertEquals(
            listOf(
                "onto-qa: error: LLM explanations skipped: KASTOR_ONTO_QUALITY_LLM is not set to true (required by --explain); " +
                    "failing because of --fail-on-explain-error.",
            ),
            strict.stderr.lines().filter { it.isNotEmpty() },
        )
        assertEquals(EXIT_EXPLAIN_ERROR, run(argv + "--fail-on-explain-error", CliEnvironment(env = env)).status)
    }

    @Test
    fun `--debug prints the stack trace of an LLM explanation failure, sanitised`() {
        val hostile = "down\u001B[2J\u202Eevil"
        val throwing = QualityExplanationEnricher { _, _ -> throw IllegalStateException(hostile) }
        val argv = listOf("check", ontology("empty.ttl", emptyTtl).toString(), "--catalog", "owl-quality", "--explain", "--output", dir.resolve("o.txt").toString())

        val quiet = ontoQualityApp(CliEnvironment(explanationEnricherFactory = { throwing }, env = llmEnv)).test(argv)
        val stackFrame = Regex("""(?m)^\s+at \S+\([^()\r\n]+:\d+\)""")
        assertFalse(stackFrame.containsMatchIn(quiet.stderr), quiet.stderr)

        for (debugArgv in listOf(argv + "--debug", listOf("--debug") + argv)) {
            val debug = ontoQualityApp(CliEnvironment(explanationEnricherFactory = { throwing }, env = llmEnv)).test(debugArgv)
            assertEquals(EXIT_OK, debug.statusCode, debug.stderr)
            assertTrue(debug.stderr.contains("java.lang.IllegalStateException: down\\u001B[2J\\u202Eevil"), debug.stderr)
            assertTrue(stackFrame.containsMatchIn(debug.stderr), debug.stderr)
            assertNoRawControls(debug.stderr)
        }
    }

    @Test
    fun `LLM prerequisites are validated before the model is loaded`() {
        val onto = ontology("empty.ttl", emptyTtl).toString()
        val out = dir.resolve("o.txt").toString()
        val optInOnly = { name: String -> if (name == LLM_EXPLAIN_ENV) "true" else null }
        var explainerCalls = 0
        val enricher = QualityExplanationEnricher { report, _ -> ExplainedQualityReport(report, emptyList()) }
        fun environment(factory: FakeEnricherFactory, env: (String) -> String?) =
            CliEnvironment(enricherFactory = factory, explanationEnricherFactory = { explainerCalls++; enricher }, env = env)

        val cases =
            listOf(
                { _: String -> null } to LLM_EXPLAIN_ENV,
                optInOnly to LlmExplanationConfig.OPENAI_API_KEY,
            )
        for ((env, missing) in cases) {
            // Strict: fail with exit 3 before anything expensive runs.
            val factory = FakeEnricherFactory()
            val strict = ontoQualityApp(environment(factory, env)).test(listOf("pipeline", onto, "--catalog", "owl-quality", "--explain", "--fail-on-explain-error", "--output", out))
            assertEquals(EXIT_EXPLAIN_ERROR, strict.statusCode, strict.stderr)
            assertTrue(strict.stderr.startsWith("onto-qa: error: LLM explanations skipped: $missing"), strict.stderr)
            assertEquals(0, factory.opened, "model must not be loaded when LLM prerequisites are missing")

            // Lenient: the warning comes first, then the pipeline runs without explanations.
            val lenientFactory = FakeEnricherFactory()
            val lenient = ontoQualityApp(environment(lenientFactory, env)).test(listOf("pipeline", onto, "--catalog", "owl-quality", "--explain", "--output", out))
            assertEquals(EXIT_OK, lenient.statusCode, lenient.stderr)
            val lines = lenient.stderr.lines()
            val warning = lines.indexOfFirst { it.startsWith("onto-qa: warning: LLM explanations skipped") && it.contains(missing) }
            assertTrue(warning >= 0 && warning < lines.indexOfFirst { it.startsWith("Pipeline: enriching") }, lenient.stderr)
            assertEquals(1, lenientFactory.opened)
        }
        assertEquals(0, explainerCalls)

        // Anthropic needs its own key; Ollama needs none.
        val anthropic = ontoQualityApp(environment(FakeEnricherFactory(), llmEnv)).test(listOf("check", onto, "--catalog", "owl-quality", "--explain", "--fail-on-explain-error", "--llm-provider", "anthropic", "--output", out))
        assertEquals(EXIT_EXPLAIN_ERROR, anthropic.statusCode, anthropic.stderr)
        assertTrue(anthropic.stderr.contains(LlmExplanationConfig.ANTHROPIC_API_KEY), anthropic.stderr)
        val ollama = run(listOf("check", onto, "--catalog", "owl-quality", "--explain", "--fail-on-explain-error", "--llm-provider", "ollama", "--output", out), environment(FakeEnricherFactory(), optInOnly))
        assertEquals(EXIT_OK, ollama.status, ollama.err)
        assertEquals(1, explainerCalls)
    }

    @Test
    fun `--explain-dry-run needs no opt-in or key, and requires --explain`() {
        val onto = ontology("empty.ttl", emptyTtl).toString()
        val out = dir.resolve("o.txt").toString()
        var explainerCalls = 0
        val environment = CliEnvironment(explanationEnricherFactory = { explainerCalls++; error("no LLM in a dry run") }, env = { null })

        val dry = ontoQualityApp(environment).test(listOf("check", onto, "--catalog", "owl-quality", "--explain", "--explain-dry-run", "--fail-on-explain-error", "--output", out))
        assertEquals(EXIT_OK, dry.statusCode, dry.stderr)
        assertTrue(dry.stderr.contains("LLM explain dry-run: would send up to 0 findings"), dry.stderr)
        assertFalse(dry.stderr.contains("skipped"), dry.stderr)
        assertEquals(0, explainerCalls)

        for (command in listOf("check", "pipeline")) {
            val factory = FakeEnricherFactory()
            val result = run(listOf(command, onto, "--explain-dry-run", "--output", out), CliEnvironment(enricherFactory = factory))
            assertEquals(EXIT_USAGE, result.status, result.err)
            assertTrue(result.err.contains("--explain-dry-run requires --explain"), result.err)
            assertEquals(0, factory.opened)
        }
    }

    @Test
    fun `LLM failure messages on stderr are sanitised`() {
        val hostile = "down\u001B[2J\u202Eevil\u0007"
        val visible = "down\\u001B[2J\\u202Eevil\\u0007"
        val env = llmEnv
        val argv = listOf("check", ontology("empty.ttl", emptyTtl).toString(), "--catalog", "owl-quality", "--severity", "info", "--explain", "--output", dir.resolve("o.txt").toString())

        val incomplete = QualityExplanationEnricher { report, _ -> ExplainedQualityReport(report, emptyList(), listOf(ExplanationFailure(emptyList(), hostile))) }
        val partial = ontoQualityApp(CliEnvironment(explanationEnricherFactory = { incomplete }, env = env)).test(argv)
        assertEquals(EXIT_OK, partial.statusCode, partial.stderr)
        assertEquals(
            listOf(
                "LLM explanations incomplete: 0 finding(s) not explained ($visible)",
                "  The exit status does not reflect this; pass --fail-on-explain-error to exit with status $EXIT_EXPLAIN_ERROR.",
            ),
            partial.stderr.lines().filter { it.isNotEmpty() },
        )

        val throwing = QualityExplanationEnricher { _, _ -> throw IllegalStateException(hostile) }
        val failed = ontoQualityApp(CliEnvironment(explanationEnricherFactory = { throwing }, env = env)).test(argv)
        assertEquals(EXIT_OK, failed.statusCode, failed.stderr)
        assertEquals(listOf("LLM explanations failed: IllegalStateException: $visible"), failed.stderr.lines().filter { it.isNotEmpty() })
        assertNoRawControls(partial.stderr + failed.stderr)
    }

    @Test
    fun `parse errors on stderr are sanitised`() {
        val file = ontology("evil\u202Eltt.owl", ontologyTtl)
        val result = run(listOf("metrics", file.toString()))
        assertEquals(EXIT_INPUT_ERROR, result.status, result.err)
        assertTrue(result.err.contains("Failed to parse ${file.toString().replace("\u202E", "\\u202E")} as RDF/XML: "), result.err)
        assertNoRawControls(result.err)
    }

    @Test
    fun `embedding catalog without enrichment triples prints a visible warning`() {
        val onto = ontology("empty.ttl", emptyTtl).toString()
        val all = ontoQualityApp().test(listOf("check", onto, "--catalog", "all", "--output", dir.resolve("a.txt").toString()))
        assertEquals(EXIT_OK, all.statusCode, all.stderr)
        assertEquals(
            listOf(
                "onto-qa: warning: --catalog all includes embedding-quality shapes, but the ontology has no oqsh:semanticallyCloseTo " +
                    "triples; run onto-qa enrich or onto-qa pipeline first, or those shapes produce no findings.",
            ),
            all.stderr.lines().filter { it.isNotEmpty() },
        )
        val owlOnly = ontoQualityApp().test(listOf("check", onto, "--catalog", "owl-quality", "--output", dir.resolve("b.txt").toString()))
        assertEquals("", owlOnly.stderr)
    }

    @Test
    fun `an SLF4J binding prints library warnings to stderr at WARN level`() {
        assertEquals("org.slf4j.simple.SimpleLoggerFactory", org.slf4j.LoggerFactory.getILoggerFactory().javaClass.name)
        val log = org.slf4j.LoggerFactory.getLogger("com.geoknoesis.kastor.ontoquality.embed.ModelDownloader")
        assertTrue(log.isWarnEnabled)
        assertFalse(log.isInfoEnabled)
    }

    private fun assertNoRawControls(text: String) {
        val bad = text.filter { (it.isISOControl() && it != '\n' && it != '\r' && it != '\t') || it.code in 0x202A..0x202E || it.code in 0x2066..0x2069 }
        assertEquals("", bad, "raw control or bidi characters on stderr")
    }

    @Test
    fun `exit 2 when the input cannot be parsed`() {
        val turtleInOwl = ontology("turtle.owl")
        val result = run(listOf("metrics", turtleInOwl.toString()))
        assertEquals(EXIT_INPUT_ERROR, result.status)
        assertTrue(result.err.contains("Failed to parse"), result.err)
        assertEquals(EXIT_INPUT_ERROR, ontoQualityApp().test(listOf("metrics", turtleInOwl.toString())).statusCode)
    }

    @Test
    fun `--fail-on-explain-error turns LLM failures into exit status 3`() {
        val failing = QualityExplanationEnricher { report, _ -> ExplainedQualityReport(report, emptyList(), listOf(ExplanationFailure(emptyList(), "down"))) }
        val throwing = QualityExplanationEnricher { _, _ -> throw IllegalStateException("no key") }
        val env = llmEnv
        val argv = listOf("check", ontology("empty.ttl", emptyTtl).toString(), "--catalog", "all", "--severity", "info", "--explain", "--output", dir.resolve("o.txt").toString())

        for (enricher in listOf(failing, throwing)) {
            val lenient = ontoQualityApp(CliEnvironment(explanationEnricherFactory = { enricher }, env = env)).test(argv)
            assertEquals(EXIT_OK, lenient.statusCode, lenient.stderr)
            assertTrue(lenient.stderr.contains("LLM explanations"), lenient.stderr)
            val strict = run(argv + "--fail-on-explain-error", CliEnvironment(explanationEnricherFactory = { enricher }, env = env))
            assertEquals(EXIT_EXPLAIN_ERROR, strict.status, strict.err)
        }
    }

    @Test
    fun `exit 4 for usage and configuration errors, raised before any model is loaded`() {
        val onto = ontology().toString()
        val cases =
            listOf(
                listOf("pipeline", onto, "--format", "bogus"),
                listOf("pipeline", onto, "--severity", "fatal"),
                listOf("pipeline", onto, "--threshold", "2.5"),
                listOf("pipeline", onto, "--threshold", "abc"),
                listOf("pipeline", onto, "--explain-batch", "0"),
                listOf("pipeline", onto, "--explain-max", "${MAX_EXPLAIN_FINDINGS + 1}"),
                listOf("pipeline", onto, "--similarity-max-work", "0"),
                listOf("pipeline", onto, "--llm-max-duration", "0"),
                listOf("check", onto, "--reasoner", "magic"),
                listOf("check", onto, "--no-such-option"),
                listOf("check"),
                listOf("check", dir.resolve("missing.ttl").toString()),
                listOf("check", dir.toString()),
                listOf("pipeline", dir.toString()),
                listOf("metrics", dir.toString()),
                listOf("check", onto, "--base-iri", "no-scheme"),
                listOf("pipeline", onto, "--base-iri", "not absolute"),
                listOf("pipeline", onto, "--similarity-max-pairs", "0"),
                listOf("enrich", onto, "--max-tokens", "0"),
                listOf("enrich", onto, "--model", "custom"),
                listOf("enrich", onto, "--max-tokens", "600"),
                listOf("frobnicate"),
                listOf("metrics", onto, "--format", "json", "--include", "owl"),
                listOf("metrics", onto, "--format", "turtle", "--include", "skos"),
            )
        for (argv in cases) {
            val factory = FakeEnricherFactory()
            val result = run(argv, CliEnvironment(enricherFactory = factory))
            assertEquals(EXIT_USAGE, result.status, "expected usage error for $argv: ${result.err}")
            assertEquals(0, factory.opened, "model must not be loaded for $argv")
            assertFalse(result.err.contains("Exception"), "no stack trace for $argv: ${result.err}")
        }
    }

    @Test
    fun `exit 5 for runtime failures with a concise message and no usage help`() {
        val onto = ontology().toString()
        val cases =
            listOf(
                FakeEnricherFactory(openFailure = java.io.IOException("HTTP 503 downloading model.onnx")) to "HTTP 503 downloading model.onnx",
                FakeEnricherFactory(openFailure = IllegalArgumentException("SHA-256 mismatch downloading model.onnx")) to "SHA-256 mismatch downloading model.onnx",
                FakeEnricherFactory(failure = IllegalStateException("enrichment exploded")) to "enrichment exploded",
            )
        for ((factory, message) in cases) {
            val before = tempIntermediates()
            val result = run(listOf("pipeline", onto, "--catalog", "owl-quality"), CliEnvironment(enricherFactory = factory))
            assertEquals(EXIT_RUNTIME_ERROR, result.status, result.err)
            assertTrue(result.err.contains(message), result.err)
            assertFalse(result.err.contains("Usage:"), result.err)
            assertFalse(result.err.contains("\tat "), "no stack trace without --debug: ${result.err}")
            assertEquals(factory.opened, factory.closed)
            assertEquals(before, tempIntermediates())
        }

        // Clikt's test harness sees the same status for runtime failures.
        val harness = ontoQualityApp(CliEnvironment(enricherFactory = FakeEnricherFactory(failure = IllegalStateException("boom")))).test(listOf("pipeline", onto))
        assertEquals(EXIT_RUNTIME_ERROR, harness.statusCode)

        // --debug adds the stack trace, before or after the command name.
        for (argv in listOf(listOf("--debug", "pipeline", onto), listOf("pipeline", onto, "--debug"), listOf("pipeline", "--debug", onto))) {
            val debug = run(argv, CliEnvironment(enricherFactory = FakeEnricherFactory(failure = IllegalStateException("boom"))))
            assertEquals(EXIT_RUNTIME_ERROR, debug.status, "$argv: ${debug.err}")
            assertTrue(debug.err.contains("\tat "), debug.err)
        }
        assertEquals(EXIT_OK, run(listOf("check", ontology("empty.ttl", emptyTtl).toString(), "--catalog", "owl-quality", "--debug")).status)

        // Output that cannot be written is a runtime (IO) failure, raised before a model is loaded.
        val writeFailure = FakeEnricherFactory()
        val unwritable = Files.createDirectory(dir.resolve("is-a-directory"))
        val io = run(listOf("pipeline", onto, "--catalog", "owl-quality", "--output", unwritable.toString()), CliEnvironment(enricherFactory = writeFailure))
        assertEquals(EXIT_RUNTIME_ERROR, io.status, io.err)
        assertTrue(io.err.contains("Cannot write --output"), io.err)
        assertEquals(0, writeFailure.opened)
    }

    @Test
    fun `similarity budget exhaustion is exit 5 with a hint about the similarity options`() {
        val factory = FakeEnricherFactory(failure = SimilaritySearchBudgetExceededException("Similarity distance-evaluation limit exceeded"))
        val result = run(listOf("enrich", ontology().toString()), CliEnvironment(enricherFactory = factory))
        assertEquals(EXIT_RUNTIME_ERROR, result.status, result.err)
        assertTrue(result.err.contains("Similarity distance-evaluation limit exceeded"), result.err)
        assertTrue(result.err.contains("--similarity-max-work") && result.err.contains("--similarity-timeout") && result.err.contains("--similarity-mode approximate"), result.err)
        assertFalse(result.err.contains("\tat "), result.err)
    }

    @Test
    fun `result-pair limit exhaustion suggests a higher threshold or --similarity-max-pairs`() {
        val failure =
            SimilaritySearchBudgetExceededException("Similarity result limit exceeded (5 pairs)", SimilaritySearchBudgetExceededException.Limit.RESULT_PAIRS)
        val result = run(listOf("enrich", ontology().toString()), CliEnvironment(enricherFactory = FakeEnricherFactory(failure = failure)))
        assertEquals(EXIT_RUNTIME_ERROR, result.status, result.err)
        assertTrue(
            result.err.contains(
                "Semantic enrichment failed: Similarity result limit exceeded (5 pairs). " +
                    "Too many similar pairs: re-run with a higher --threshold or a larger --similarity-max-pairs.",
            ),
            result.err,
        )
        assertFalse(result.err.contains("--similarity-mode approximate"), result.err)

        val deadline =
            SimilaritySearchBudgetExceededException("Similarity search deadline exceeded", SimilaritySearchBudgetExceededException.Limit.DEADLINE)
        assertEquals(
            "Re-run with a larger --similarity-timeout <seconds> (1 to 86400; the scaled default is 30 to 600), " +
                "or use --similarity-mode approximate for large vocabularies.",
            similarityBudgetHint(deadline),
        )
        val work =
            SimilaritySearchBudgetExceededException("x", SimilaritySearchBudgetExceededException.Limit.DISTANCE_EVALUATIONS)
        assertEquals(
            "Re-run with a larger --similarity-max-work <evaluations> (the scaled default is 50000000 to 3000000000), " +
                "or use --similarity-mode approximate for large vocabularies.",
            similarityBudgetHint(work),
        )
        assertEquals(
            "Re-run with a larger --similarity-max-work <evaluations> (the scaled default is 50000000 to 3000000000) " +
                "or --similarity-timeout <seconds> (1 to 86400; the scaled default is 30 to 600), " +
                "or use --similarity-mode approximate for large vocabularies.",
            similarityBudgetHint(SimilaritySearchBudgetExceededException("x")),
        )
    }

    @Test
    fun `--reasoner hermit without HermiT on the classpath is a usage error with guidance`() {
        val onto = ontology().toString()
        val environment = CliEnvironment(enricherFactory = FakeEnricherFactory(), reasonerAvailable = { it != OntoQualityReasoningProfile.HERMIT })
        for (command in listOf("check", "pipeline")) {
            val factory = FakeEnricherFactory()
            val result = run(listOf(command, onto, "--reasoner", "hermit"), CliEnvironment(enricherFactory = factory, reasonerAvailable = environment.reasonerAvailable))
            assertEquals(EXIT_USAGE, result.status, result.err)
            assertTrue(
                result.err.contains(
                    "--reasoner hermit is not available: HermiT (:rdf:reasoning-hermit with the OWL API) is not on the classpath. " +
                        "Add it to the classpath, or use --reasoner owl-rl, owl-micro or rdfs.",
                ),
                result.err,
            )
            assertEquals(0, factory.opened)
        }
        assertEquals(EXIT_OK, run(listOf("check", ontology("empty.ttl", emptyTtl).toString(), "--catalog", "owl-quality", "--reasoner", "rdfs"), environment).status)
    }

    @Test
    fun `similarity options map to scaled limits with overrides`() {
        fun options(maxWork: Long? = null, timeout: Duration? = null, mode: SimilaritySearchMode = SimilaritySearchMode.Exact) =
            EmbeddingCliOptions(
                modelId = "all-MiniLM-L6-v2", cacheDir = null, onnx = null, tokenizer = null, embeddingDim = null, maxTokens = 512,
                displayName = null, tokenizerNote = null, threshold = 0.85,
                similarityMaxWork = maxWork, similarityTimeout = timeout, similarityMode = mode,
            )
        val scaled = options().similarityLimitsPolicy().limitsFor(20_000)
        assertEquals(400_300_000L, scaled.maxDistanceEvaluations)
        assertEquals(Duration.ofMillis(80_060), scaled.timeout)
        assertEquals(1_000_000, scaled.maxPairs)
        val overridden = options(maxWork = 10, timeout = Duration.ofSeconds(3)).similarityLimitsPolicy().limitsFor(20_000)
        assertEquals(10L, overridden.maxDistanceEvaluations)
        assertEquals(Duration.ofSeconds(3), overridden.timeout)
        assertEquals(42, options().copy(similarityMaxPairs = 42).similarityLimitsPolicy().limitsFor(20_000).maxPairs)

        val captured = mutableListOf<EmbeddingCliOptions>()
        val capture = PipelineEnricherFactory { opts -> captured += opts; FakeEnricherFactory().open(opts) }
        val result =
            run(
                listOf("enrich", ontology().toString(), "--similarity-max-work", "1234", "--similarity-timeout", "7", "--similarity-mode", "approximate", "--similarity-max-pairs", "99", "--output", dir.resolve("e.ttl").toString()),
                CliEnvironment(enricherFactory = capture),
            )
        assertEquals(EXIT_OK, result.status, result.err)
        assertEquals(1234L, captured.single().similarityMaxWork)
        assertEquals(Duration.ofSeconds(7), captured.single().similarityTimeout)
        assertEquals(SimilaritySearchMode.ApproximateLsh(), captured.single().similarityMode)
        assertEquals(99, captured.single().similarityMaxPairs)
        assertEquals(null, captured.single().labelLanguage)
    }

    @Test
    fun `a validation out of time is exit 5 with a hint about --validation-timeout`() {
        // About 25,000 triples under every catalogue: many seconds of validation, far beyond a 1-second budget.
        val body = buildString {
            appendLine("@prefix ex: <http://example.org/slow#> .")
            appendLine("@prefix owl: <http://www.w3.org/2002/07/owl#> .")
            appendLine("@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .")
            for (i in 0 until 3_000) appendLine("ex:C$i a owl:Class ; rdfs:label \"c $i\" ; rdfs:comment \"c\" ; rdfs:subClassOf ex:C${i / 2} .")
        }
        val onto = ontology("slow.ttl", body).toString()
        val result = run(listOf("check", onto, "--validation-timeout", "1", "--output", dir.resolve("slow.txt").toString()))
        assertEquals(EXIT_RUNTIME_ERROR, result.status, result.err)
        assertTrue(result.err.contains("SHACL validation failed") && result.err.contains("--validation-timeout"), result.err)
        assertEquals(EXIT_USAGE, run(listOf("check", onto, "--validation-timeout", "0")).status)
    }

    @Test
    fun `--reasoner-timeout bounds the reasoner run and must be positive`() {
        val onto = ontology().toString()
        assertEquals(EXIT_USAGE, run(listOf("check", onto, "--reasoner", "rdfs", "--reasoner-timeout", "0")).status)
        val out = dir.resolve("timed.json").toString()
        val ok = run(listOf("check", onto, "--catalog", "owl-quality", "--reasoner", "rdfs", "--reasoner-timeout", "60", "--format", "json", "--output", out))
        assertEquals(EXIT_OK, ok.status, ok.err)
    }

    @Test
    fun `--label-language reaches the enricher and is validated before any model is loaded`() {
        val captured = mutableListOf<EmbeddingCliOptions>()
        val capture = PipelineEnricherFactory { opts -> captured += opts; FakeEnricherFactory().open(opts) }
        val out = dir.resolve("lang.ttl").toString()
        val ok = run(listOf("enrich", ontology().toString(), "--label-language", "fr", "--output", out), CliEnvironment(enricherFactory = capture))
        assertEquals(EXIT_OK, ok.status, ok.err)
        assertEquals("fr", captured.single().labelLanguage)
        val factory = FakeEnricherFactory()
        val bad = run(listOf("enrich", ontology().toString(), "--label-language", "not a tag"), CliEnvironment(enricherFactory = factory))
        assertEquals(EXIT_USAGE, bad.status, bad.err)
        assertTrue(bad.err.contains("--label-language"), bad.err)
        // The error is attributed to the subcommand, not to the root command.
        assertTrue(bad.err.contains("Usage: onto-qa enrich"), bad.err)
        assertEquals(0, factory.opened)

        // `none` (or an empty value) asks for the untagged labels, as LabelExtractor documents for "".
        for (untagged in listOf("none", "NONE", "")) {
            captured.clear()
            val result = run(listOf("enrich", ontology().toString(), "--label-language", untagged, "--output", out), CliEnvironment(enricherFactory = capture))
            assertEquals(EXIT_OK, result.status, result.err)
            assertEquals("", captured.single().labelLanguage, "--label-language '$untagged'")
        }
    }

    @Test
    fun `--llm-max-duration bounds the whole explanation run`() {
        val configs = mutableListOf<LlmExplanationConfig>()
        val enricher = QualityExplanationEnricher { report, _ -> ExplainedQualityReport(report, emptyList()) }
        val env = llmEnv
        val environment = CliEnvironment(explanationEnricherFactory = { configs += it; enricher }, env = env)
        val argv = listOf("check", ontology("empty.ttl", emptyTtl).toString(), "--catalog", "all", "--explain", "--output", dir.resolve("o.txt").toString())
        assertEquals(EXIT_OK, run(argv, environment).status)
        assertEquals(EXIT_OK, run(argv + listOf("--llm-max-duration", "90"), environment).status)
        assertEquals(listOf(Duration.ofMinutes(10), Duration.ofSeconds(90)), configs.map { it.maxTotalDuration })
    }

    // ---- other CLI behaviour ----------------------------------------------------------------------------------

    @Test
    fun `owl-rl and owl-micro reasoners are both accepted without warnings`() {
        // Materialisation only adds triples, so the asserted P26 violation is still reported: status 1 for both.
        val onto = ontology("violation.ttl", violationTtl).toString()
        val rl = ontoQualityApp().test(listOf("check", onto, "--catalog", "owl-quality", "--reasoner", "owl-rl", "--output", dir.resolve("rl.txt").toString()))
        assertEquals(EXIT_FINDINGS, rl.statusCode, rl.stderr)
        assertFalse(rl.stderr.contains("deprecated"), rl.stderr)

        val micro = ontoQualityApp().test(listOf("check", onto, "--catalog", "owl-quality", "--reasoner", "owl-micro", "--output", dir.resolve("micro.txt").toString()))
        assertEquals(EXIT_FINDINGS, micro.statusCode, micro.stderr)
        // owl-micro is a first-class profile (Jena OWL Micro), no longer a deprecated alias of owl-rl.
        assertFalse(micro.stderr.contains("deprecated"), micro.stderr)
    }

    @Test
    fun `JSON findings carry the result path and value, as the text report does`() {
        val onto =
            ontology(
                "paths.ttl",
                """
                @prefix : <http://example.org/p#> .
                @prefix owl: <http://www.w3.org/2002/07/owl#> .
                @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
                :A a owl:Class . :B a owl:Class . :Lonely a owl:Class .
                :p a owl:ObjectProperty ; rdfs:domain :A , :B .
                """.trimIndent(),
            ).toString()
        val out = dir.resolve("paths.json")
        run(listOf("check", onto, "--catalog", "owl-quality", "--format", "json", "--output", out.toString()))
        val findings = Json.parseToJsonElement(out.readText()).jsonObject.getValue("findings").jsonArray.map { it.jsonObject }
        val multiple = findings.single { it.getValue("message").jsonPrimitive.content.startsWith("Property has multiple rdfs:domain") }
        assertEquals("http://www.w3.org/2000/01/rdf-schema#domain", multiple.getValue("resultPath").jsonPrimitive.content)
        val orphan = findings.first { it.getValue("message").jsonPrimitive.content.startsWith("Class is unconnected") }
        assertEquals(orphan.getValue("focusNode").jsonPrimitive.content, orphan.getValue("value").jsonPrimitive.content)
    }

    @Test
    fun `JSON report escapes every control character including C1 and BiDi controls and includes conforms`() {
        val nasty = "bell\u0007 formfeed\u000C nul\u0000 quote\" backslash\\ newline\n tab\t unit\u001F c1\u009B nel\u0085 alm\u061C bidi\u202E lrm\u200E iso\u2066"
        val report = report(nasty)
        val ref = FindingRef.from(report.findings.single())
        val explained =
            ExplainedQualityReport(
                report,
                listOf(FindingExplanation(ref, nasty, nasty, listOf(nasty), nasty, "m\u0001", "p", "r")),
                listOf(ExplanationFailure(listOf(ref), nasty)),
            )
        val json = findingsToJson(report, explained)
        assertFalse(json.any { it.code < 0x20 && it != '\n' && it != ' ' }, "raw C0 control characters in JSON output")
        assertFalse(
            json.any { it.code in 0x0080..0x009F || it.code == 0x061C || it.code == 0x200E || it.code == 0x200F || it.code in 0x202A..0x202E || it.code in 0x2066..0x2069 },
            "raw C1 or BiDi control characters in JSON output: $json",
        )
        assertTrue(json.contains("\\u009b") && json.contains("\\u061c") && json.contains("\\u202e") && json.contains("\\u200e") && json.contains("\\u2066"), json)
        val root = Json.parseToJsonElement(json).jsonObject
        assertEquals("1", root.getValue("schemaVersion").jsonPrimitive.content)
        assertFalse(root.getValue("conforms").jsonPrimitive.boolean)
        assertEquals(nasty, root.getValue("findings").jsonArray.single().jsonObject.getValue("message").jsonPrimitive.content)
        val expl = root.getValue("llmExplanations").jsonArray.single().jsonObject
        assertEquals(nasty, expl.getValue("suggestedActions").jsonArray.single().jsonPrimitive.content)
        assertEquals(nasty, root.getValue("llmExplanationFailures").jsonArray.single().jsonObject.getValue("reason").jsonPrimitive.content)
    }

    @Test
    fun `pipeline supports --with-metrics and --no-metrics`() {
        val outWith = dir.resolve("pipeline-metrics.md")
        val withResult =
            ontoQualityApp(CliEnvironment(enricherFactory = FakeEnricherFactory())).test(
                listOf("pipeline", ontology().toString(), "--catalog", "owl-quality", "--format", "markdown", "--with-metrics", "--output", outWith.toString()),
            )
        assertEquals(EXIT_OK, withResult.statusCode, withResult.stderr)
        assertTrue(outWith.readText().contains("## Metrics summary"), outWith.readText())

        val outWithout = dir.resolve("pipeline-nometrics.md")
        val withoutResult =
            ontoQualityApp(CliEnvironment(enricherFactory = FakeEnricherFactory())).test(
                listOf("pipeline", ontology().toString(), "--catalog", "owl-quality", "--format", "markdown", "--with-metrics", "--no-metrics", "--output", outWithout.toString()),
            )
        assertEquals(EXIT_OK, withoutResult.statusCode, withoutResult.stderr)
        assertFalse(outWithout.readText().contains("## Metrics summary"), outWithout.readText())
    }

    @Test
    fun `pipeline closes the enricher, writes no intermediate file and reports status after cleanup`() {
        val factory = FakeEnricherFactory()
        val before = tempIntermediates()
        val out = dir.resolve("pipeline.json")
        val result =
            ontoQualityApp(CliEnvironment(enricherFactory = factory)).test(
                listOf("pipeline", ontology("violation.ttl", violationTtl).toString(), "--catalog", "owl-quality", "--format", "json", "--output", out.toString(), "--severity", "warning"),
            )
        assertEquals(1, factory.opened)
        assertEquals(1, factory.closed)
        assertEquals(before, tempIntermediates())
        // The P26 violation is at or above --severity warning.
        assertEquals(EXIT_FINDINGS, result.statusCode, result.stderr)
    }

    @Test
    fun `keep-intermediate writes the enriched graph`() {
        val factory = FakeEnricherFactory()
        val before = tempIntermediates()
        val result =
            ontoQualityApp(CliEnvironment(enricherFactory = factory)).test(
                listOf("pipeline", ontology("empty.ttl", emptyTtl).toString(), "--catalog", "all", "--severity", "info", "--keep-intermediate", "--output", dir.resolve("r.txt").toString()),
            )
        assertEquals(EXIT_OK, result.statusCode, result.stderr)
        val created = tempIntermediates() - before
        try {
            assertEquals(1, created.size, result.stderr)
            assertTrue(result.stderr.contains(created.single().toString()))
        } finally {
            created.forEach(Files::deleteIfExists)
        }
    }

    @Test
    fun `input format is detected from the extension and can be overridden`() {
        val rdfXml =
            """
            <?xml version="1.0"?>
            <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"
                     xmlns:owl="http://www.w3.org/2002/07/owl#"
                     xmlns:rdfs="http://www.w3.org/2000/01/rdf-schema#">
              <owl:Class rdf:about="http://example.org/x#A"/>
              <owl:Class rdf:about="http://example.org/x#B">
                <rdfs:subClassOf rdf:resource="http://example.org/x#A"/>
              </owl:Class>
            </rdf:RDF>
            """.trimIndent()
        val owl = ontology("onto.owl", rdfXml)
        assertEquals(RdfFormat.RDF_XML, resolveInputFormat(owl, null))
        assertEquals(RdfFormat.N_TRIPLES, resolveInputFormat(Path.of("a.nt"), null))
        assertEquals(RdfFormat.JSON_LD, resolveInputFormat(Path.of("a.jsonld"), null))
        assertEquals(RdfFormat.TURTLE, resolveInputFormat(Path.of("a.ttl"), null))
        assertEquals(RdfFormat.TURTLE, resolveInputFormat(Path.of("a.owl"), "turtle"))
        // Known formats that are not readable here are refused by name, not sent to the Turtle parser.
        for (name in listOf("a.trig", "a.nq", "a.n3", "a.ttl.gz", "A.NQUADS")) {
            val e = assertFailsWith<com.github.ajalt.clikt.core.UsageError> { resolveInputFormat(Path.of(name), null) }
            assertTrue(e.message!!.contains("Unsupported input extension") && e.message!!.contains("--input-format"), "$name: ${e.message}")
        }
        assertEquals(RdfFormat.TURTLE, resolveInputFormat(Path.of("a.trig"), "turtle"))
        assertEquals(RdfFormat.TURTLE, resolveInputFormat(Path.of("a.ontology"), null))

        val out = dir.resolve("metrics.json")
        val result = ontoQualityApp().test(listOf("metrics", owl.toString(), "--format", "json", "--output", out.toString()))
        assertEquals(EXIT_OK, result.statusCode, result.stderr)
        assertTrue(Regex("\"totalNamedClasses\"\\s*:\\s*2").containsMatchIn(out.readText()), out.readText())

        val turtleInOwl = ontology("turtle.owl")
        val overridden = ontoQualityApp().test(listOf("metrics", turtleInOwl.toString(), "--input-format", "turtle", "--output", dir.resolve("m.txt").toString()))
        assertEquals(EXIT_OK, overridden.statusCode, overridden.stderr)
        assertEquals(EXIT_USAGE, run(listOf("metrics", turtleInOwl.toString(), "--input-format", "yaml")).status)
    }

    @Test
    fun `metrics include slices render for text and markdown`() {
        val onto = ontology().toString()
        for (format in listOf("text", "markdown")) {
            for (include in listOf("graph", "owl", "skos")) {
                val result = ontoQualityApp().test(listOf("metrics", onto, "--format", format, "--include", include))
                assertEquals(EXIT_OK, result.statusCode, "$format/$include: ${result.output}")
                assertTrue(result.stdout.isNotBlank())
            }
        }
        val out = dir.resolve("never.json")
        assertEquals(EXIT_USAGE, run(listOf("metrics", onto, "--format", "json", "--include", "owl", "--output", out.toString())).status)
        assertFalse(out.exists(), "usage errors are raised before any output is written")
        assertEquals(EXIT_OK, run(listOf("metrics", onto, "--format", "json", "--include", "all", "--output", out.toString())).status)
    }

    private fun report(message: String): QualityReport {
        val violation =
            ValidationViolation(
                severity = ViolationSeverity.WARNING,
                constraint = ShaclConstraint(ConstraintType.MIN_COUNT, severity = ViolationSeverity.WARNING),
                focusNode = Iri("http://example.org/A"),
                message = message,
            )
        val raw =
            ValidationReport(
                isValid = false,
                violations = listOf(violation),
                warnings = emptyList(),
                statistics =
                    ValidationStatistics(
                        totalResources = 1,
                        validatedResources = 1,
                        totalConstraints = 1,
                        validatedConstraints = 1,
                        shapesProcessed = 1,
                        constraintsByType = emptyMap(),
                        violationsByType = emptyMap(),
                        warningsByType = emptyMap(),
                        averageValidationTimePerResource = Duration.ZERO,
                    ),
                validationTime = Duration.ZERO,
                validatedResources = 1,
                validatedConstraints = 1,
            )
        return QualityReport.from(raw, emptyList())
    }
}
