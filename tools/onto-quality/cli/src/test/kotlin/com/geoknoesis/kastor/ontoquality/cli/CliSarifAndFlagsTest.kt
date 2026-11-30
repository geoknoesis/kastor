// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.cli

import com.geoknoesis.kastor.ontoquality.QualityReport
import com.geoknoesis.kastor.ontoquality.explanation.ExplainedQualityReport
import com.geoknoesis.kastor.ontoquality.explanation.ExplanationFailure
import com.geoknoesis.kastor.ontoquality.explanation.FindingExplanation
import com.geoknoesis.kastor.ontoquality.explanation.FindingRef
import com.geoknoesis.kastor.ontoquality.explanation.QualityExplanationEnricher
import com.geoknoesis.kastor.ontoquality.explanation.TokenUsage
import com.geoknoesis.kastor.ontoquality.llm.LlmExplanationConfig
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.shacl.ConstraintType
import com.geoknoesis.kastor.rdf.shacl.ShaclConstraint
import com.geoknoesis.kastor.rdf.shacl.ValidationReport
import com.geoknoesis.kastor.rdf.shacl.ValidationStatistics
import com.geoknoesis.kastor.rdf.shacl.ValidationViolation
import com.geoknoesis.kastor.rdf.shacl.ViolationSeverity
import com.github.ajalt.clikt.testing.test
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.time.Duration
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Regression tests for SARIF 2.1.0 output, JSON schema additions, and new CLI flags. */
class CliSarifAndFlagsTest {
    @TempDir lateinit var dir: Path

    private val violationTtl =
        """
        @prefix : <http://example.org/sym#> .
        @prefix owl: <http://www.w3.org/2002/07/owl#> .
        @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
        :knows a owl:ObjectProperty ; rdfs:subPropertyOf :knownBy .
        :knownBy a owl:ObjectProperty ; rdfs:subPropertyOf :knows .
        """.trimIndent()

    private val simpleTtl =
        """
        @prefix : <http://example.org/custom#> .
        @prefix owl: <http://www.w3.org/2002/07/owl#> .
        @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
        :Widget a owl:Class ; rdfs:label "Widget"@en .
        """.trimIndent()

    private val customShapeTtl =
        """
        @prefix sh: <http://www.w3.org/ns/shacl#> .
        @prefix owl: <http://www.w3.org/2002/07/owl#> .
        @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
        @prefix ex: <http://example.org/custom-shapes#> .
        ex:RequireCommentShape a sh:NodeShape ;
            sh:targetClass owl:Class ;
            sh:property [
                sh:path rdfs:comment ;
                sh:minCount 1 ;
                sh:severity sh:Violation ;
                sh:message "Custom rule: class must have rdfs:comment" ;
            ] .
        """.trimIndent()

    private val llmEnv = { name: String ->
        when (name) {
            LLM_EXPLAIN_ENV -> "true"
            LlmExplanationConfig.OPENAI_API_KEY -> "sk-test-0123456789abcdef"
            LlmExplanationConfig.ANTHROPIC_API_KEY -> "sk-ant-test-0123456789abcdef"
            else -> null
        }
    }

    private fun ontology(name: String = "onto.ttl", content: String = violationTtl): Path =
        dir.resolve(name).also { it.writeText(content) }

    private fun run(argv: List<String>, environment: CliEnvironment = CliEnvironment()): Pair<Int, String> {
        val err = StringBuilder()
        val status = runOntoQa(argv, environment) { err.appendLine(it) }
        return status to err.toString()
    }

    @Test
    fun `--version and -V print the CLI version and exit 0`() {
        for (flag in listOf("--version", "-V")) {
            val res = ontoQualityApp().test(listOf(flag))
            assertEquals(EXIT_OK, res.statusCode, res.stderr)
            assertEquals("onto-qa ${resolvedCliVersion()}", res.stdout.trim())
            assertEquals("", res.stderr.trim())
        }
    }

    @Test
    fun `--format sarif emits valid SARIF 2_1_0 with rules, levels, fingerprints, metricsSummary and LLM explanations`() {
        val onto = ontology()
        val out = dir.resolve("report.sarif")
        val explainer =
            QualityExplanationEnricher { report, _ ->
                val firstRef = FindingRef.from(report.findings.first())
                val secondRef = FindingRef.from(report.findings.last())
                ExplainedQualityReport(
                    report = report,
                    explanations =
                        listOf(
                            FindingExplanation(
                                findingRef = firstRef,
                                summary = "Cycle detected\u061C",
                                whyItMatters = "Breaks property hierarchy",
                                suggestedActions = listOf("Remove one rdfs:subPropertyOf edge"),
                                confidenceNote = "high",
                                modelId = "gpt-4o-mini",
                                providerKind = "OPENAI",
                                promptRunId = "run-1",
                            ),
                        ),
                    failures = listOf(ExplanationFailure(listOf(secondRef), "budget reached")),
                    tokenUsage = TokenUsage(inputTokens = 120, outputTokens = 80, totalTokens = 200, requestCount = 1),
                )
            }
        val env = CliEnvironment(explanationEnricherFactory = { explainer }, env = llmEnv)
        val (status, err) =
            run(
                listOf("check", onto.toString(), "--catalog", "owl-quality", "--with-metrics", "--explain", "--format", "sarif", "--output", out.toString()),
                env,
            )
        assertEquals(EXIT_FINDINGS, status, err)
        val raw = out.readText()
        assertFalse(raw.contains('\u061C'), "raw U+061C must be escaped in SARIF output")
        assertTrue(raw.contains("\\u061c"), "U+061C must be escaped as \\u061c in SARIF output")

        val root = Json.parseToJsonElement(raw).jsonObject
        assertEquals(SARIF_SCHEMA_URI, root.getValue("\$schema").jsonPrimitive.content)
        assertEquals(SARIF_VERSION, root.getValue("version").jsonPrimitive.content)
        val run = root.getValue("runs").jsonArray.single().jsonObject
        val driver = run.getValue("tool").jsonObject.getValue("driver").jsonObject
        assertEquals("onto-qa", driver.getValue("name").jsonPrimitive.content)
        assertEquals(resolvedCliVersion(), driver.getValue("version").jsonPrimitive.content)
        assertEquals("https://w3id.org/kastor/onto-quality#", driver.getValue("informationUri").jsonPrimitive.content)

        val rules = driver.getValue("rules").jsonArray
        val results = run.getValue("results").jsonArray
        assertTrue(rules.isNotEmpty())
        assertTrue(results.isNotEmpty())
        val ruleIds = rules.map { it.jsonObject.getValue("id").jsonPrimitive.content }.toSet()
        for (res in results) {
            val obj = res.jsonObject
            val ruleId = obj.getValue("ruleId").jsonPrimitive.content
            assertTrue(ruleId in ruleIds, "result ruleId '$ruleId' must be declared in tool.driver.rules")
            assertFalse(ruleId.startsWith("_:"), "anonymous blank-node ruleId leaked: $ruleId")
            val level = obj.getValue("level").jsonPrimitive.content
            assertTrue(level in setOf("error", "warning", "note"), "unexpected SARIF level: $level")
            val fp = obj.getValue("fingerprints").jsonObject.getValue("findingRef/v2").jsonPrimitive.content
            assertEquals(64, fp.length)
            val loc =
                obj.getValue("locations").jsonArray.single().jsonObject
                    .getValue("logicalLocations").jsonArray.single().jsonObject
            assertTrue(loc.getValue("fullyQualifiedName").jsonPrimitive.content.isNotBlank())
        }
        assertTrue(results.any { it.jsonObject.getValue("level").jsonPrimitive.content == "error" })
        val explainedResult = results.first { it.jsonObject.getValue("properties").jsonObject.containsKey("llmExplanation") }
        assertEquals(
            "Cycle detected\u061C",
            explainedResult.jsonObject.getValue("properties").jsonObject
                .getValue("llmExplanation").jsonObject
                .getValue("summary").jsonPrimitive.content,
        )
        val runProps = run.getValue("properties").jsonObject
        assertEquals(1, runProps.getValue("schemaVersion").jsonPrimitive.int)
        assertFalse(runProps.getValue("conforms").jsonPrimitive.boolean)
        assertNotNull(runProps["metricsSummary"]?.jsonPrimitive?.content)
        assertEquals(200, runProps.getValue("tokenUsage").jsonObject.getValue("totalTokens").jsonPrimitive.int)
        assertEquals(
            "budget reached",
            runProps.getValue("llmExplanationFailures").jsonArray.single().jsonObject.getValue("reason").jsonPrimitive.content,
        )
    }

    @Test
    fun `JSON and SARIF strip anonymous blank-node shapeUri and include metricsSummary when enabled`() {
        val anonViolation =
            ValidationViolation(
                severity = ViolationSeverity.WARNING,
                constraint = ShaclConstraint(ConstraintType.MIN_COUNT, severity = ViolationSeverity.WARNING),
                focusNode = Iri("http://example.org/A"),
                message = "missing comment",
                shapeUri = "_:b12345",
            )
        val rawReport =
            ValidationReport(
                isValid = false,
                violations = listOf(anonViolation),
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
        val report = QualityReport.from(rawReport, emptyList())

        val jsonRoot = Json.parseToJsonElement(findingsToJson(report, null)).jsonObject
        assertEquals(1, jsonRoot.getValue("schemaVersion").jsonPrimitive.int)
        assertEquals(JsonNull, jsonRoot.getValue("metricsSummary"))
        val jsonFinding = jsonRoot.getValue("findings").jsonArray.single().jsonObject
        assertEquals(JsonNull, jsonFinding.getValue("shapeUri"))

        val sarifRoot = Json.parseToJsonElement(findingsToSarif(report, null)).jsonObject
        val sarifResult = sarifRoot.getValue("runs").jsonArray.single().jsonObject.getValue("results").jsonArray.single().jsonObject
        assertFalse(sarifResult.getValue("ruleId").jsonPrimitive.content.startsWith("_:"))
        assertNull(sarifResult.getValue("properties").jsonObject["shapeUri"])

        // End-to-end JSON report with --with-metrics carries a non-null metricsSummary.
        val out = dir.resolve("with-metrics.json")
        val (status, err) =
            run(listOf("check", ontology().toString(), "--catalog", "owl-quality", "--with-metrics", "--format", "json", "--output", out.toString()))
        assertEquals(EXIT_FINDINGS, status, err)
        val parsed = Json.parseToJsonElement(out.readText()).jsonObject
        assertEquals(1, parsed.getValue("schemaVersion").jsonPrimitive.int)
        val summary = parsed.getValue("metricsSummary").jsonPrimitive.content
        assertTrue(summary.isNotBlank(), "metricsSummary must be populated when --with-metrics is enabled")
    }

    @Test
    fun `--shapes loads custom SHACL files with bundled catalogs or --catalog none`() {
        val onto = ontology("widget.ttl", simpleTtl)
        val shapes = ontology("custom-shapes.ttl", customShapeTtl)
        val out = dir.resolve("custom.json")

        val (status, err) =
            run(listOf("check", onto.toString(), "--catalog", "none", "--shapes", shapes.toString(), "--format", "json", "--output", out.toString()))
        assertEquals(EXIT_FINDINGS, status, err)
        val findings = Json.parseToJsonElement(out.readText()).jsonObject.getValue("findings").jsonArray
        assertEquals(1, findings.size, out.readText())
        assertEquals("Custom rule: class must have rdfs:comment", findings.single().jsonObject.getValue("message").jsonPrimitive.content)
        // Anonymous nested property shape blank-node URI is stripped in JSON output.
        assertEquals(JsonNull, findings.single().jsonObject.getValue("shapeUri"))

        // --catalog none without --shapes is a usage error.
        val (noShapesStatus, noShapesErr) = run(listOf("check", onto.toString(), "--catalog", "none"))
        assertEquals(EXIT_USAGE, noShapesStatus, noShapesErr)
        assertTrue(noShapesErr.contains("--catalog none requires at least one --shapes"), noShapesErr)

        // Missing --shapes file is a usage error.
        val (missingStatus, _) = run(listOf("check", onto.toString(), "--shapes", dir.resolve("missing.ttl").toString()))
        assertEquals(EXIT_USAGE, missingStatus)

        // Malformed --shapes file is an input error.
        val badShapes = ontology("bad-shapes.ttl", "<http://e/s> <http://e/p> .")
        val (badStatus, _) = run(listOf("check", onto.toString(), "--catalog", "none", "--shapes", badShapes.toString()))
        assertEquals(EXIT_INPUT_ERROR, badStatus)
    }

    @Test
    fun `--llm-base-url and --llm-max-total-tokens configure any provider and validate URLs`() {
        val onto = ontology("empty.ttl", "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n")
        val configs = mutableListOf<LlmExplanationConfig>()
        val enricher = QualityExplanationEnricher { report, _ -> ExplainedQualityReport(report, emptyList()) }
        val env = CliEnvironment(explanationEnricherFactory = { configs += it; enricher }, env = llmEnv)

        val (okStatus, okErr) =
            run(
                listOf(
                    "check", onto.toString(), "--catalog", "owl-quality", "--explain",
                    "--llm-provider", "openai", "--llm-base-url", "https://gateway.example.com/v1",
                    "--llm-max-total-tokens", "5000", "--output", dir.resolve("llm.txt").toString(),
                ),
                env,
            )
        assertEquals(EXIT_OK, okStatus, okErr)
        assertEquals("https://gateway.example.com/v1", configs.single().baseUrl)
        assertEquals(5000, configs.single().maxTotalTokens)
        assertFalse(configs.single().allowInsecureBaseUrl)

        // Both --llm-base-url and --ollama-base together is a usage error.
        val (bothStatus, bothErr) =
            run(
                listOf(
                    "check", onto.toString(), "--catalog", "owl-quality", "--explain", "--explain-dry-run",
                    "--llm-provider", "ollama", "--llm-base-url", "http://localhost:11434", "--ollama-base", "http://localhost:11434",
                ),
                env,
            )
        assertEquals(EXIT_USAGE, bothStatus, bothErr)
        assertTrue(bothErr.contains("not both"), bothErr)

        // Non-loopback plaintext HTTP rejected without --llm-allow-insecure-base-url.
        val (httpStatus, httpErr) =
            run(
                listOf(
                    "check", onto.toString(), "--catalog", "owl-quality", "--explain", "--explain-dry-run",
                    "--llm-base-url", "http://gateway.internal:8080",
                ),
                env,
            )
        assertEquals(EXIT_USAGE, httpStatus, httpErr)
        assertTrue(httpErr.contains("must use https"), httpErr)

        // Allowed with explicit --llm-allow-insecure-base-url.
        val (allowedStatus, allowedErr) =
            run(
                listOf(
                    "check", onto.toString(), "--catalog", "owl-quality", "--explain",
                    "--llm-base-url", "http://gateway.internal:8080", "--llm-allow-insecure-base-url",
                    "--output", dir.resolve("llm2.txt").toString(),
                ),
                env,
            )
        assertEquals(EXIT_OK, allowedStatus, allowedErr)
        assertEquals("http://gateway.internal:8080", configs.last().baseUrl)
        assertTrue(configs.last().allowInsecureBaseUrl)
    }

    @Test
    fun `--onnx-sha256 and --tokenizer-sha256 are validated and forwarded for custom models`() {
        val onto = ontology("simple.ttl", simpleTtl)
        val fakeOnnx = dir.resolve("model.onnx").also { it.writeText("onnx") }
        val fakeTok = dir.resolve("tokenizer.json").also { it.writeText("{}") }
        val modelSha = "a".repeat(64)
        val tokSha = "b".repeat(64)

        val captured = mutableListOf<EmbeddingCliOptions>()
        val factory =
            PipelineEnricherFactory { opts ->
                captured += opts
                object : PipelineEnricher {
                    override fun enrich(ontology: RdfGraph): RdfGraph = ontology
                    override fun close() = Unit
                }
            }

        val (okStatus, okErr) =
            run(
                listOf(
                    "enrich", onto.toString(), "--model", "custom",
                    "--onnx", fakeOnnx.toString(), "--tokenizer", fakeTok.toString(), "--embedding-dim", "384",
                    "--onnx-sha256", modelSha, "--tokenizer-sha256", tokSha,
                    "--output", dir.resolve("e.ttl").toString(),
                ),
                CliEnvironment(enricherFactory = factory),
            )
        assertEquals(EXIT_OK, okStatus, okErr)
        assertEquals(modelSha, captured.single().onnxSha256)
        assertEquals(tokSha, captured.single().tokenizerSha256)

        // Invalid hex rejected before model loading.
        val (badHexStatus, badHexErr) =
            run(
                listOf(
                    "enrich", onto.toString(), "--model", "custom",
                    "--onnx", fakeOnnx.toString(), "--tokenizer", fakeTok.toString(), "--embedding-dim", "384",
                    "--onnx-sha256", "not-hex",
                ),
                CliEnvironment(enricherFactory = factory),
            )
        assertEquals(EXIT_USAGE, badHexStatus, badHexErr)
        assertTrue(badHexErr.contains("--onnx-sha256"), badHexErr)

        // Disallowed with bundled MiniLM (digests are already pinned).
        val (miniLmStatus, miniLmErr) =
            run(
                listOf("enrich", onto.toString(), "--onnx-sha256", modelSha),
                CliEnvironment(enricherFactory = factory),
            )
        assertEquals(EXIT_USAGE, miniLmStatus, miniLmErr)
        assertTrue(miniLmErr.contains("--onnx-sha256"), miniLmErr)
        assertEquals(1, captured.size, "invalid options must fail before opening enricher")
    }
}
