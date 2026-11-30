// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfConfig
import com.geoknoesis.kastor.rdf.RdfFormat
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.TypedLiteral
import com.geoknoesis.kastor.rdf.jena.JenaProvider
import com.geoknoesis.kastor.rdf.rdf4j.Rdf4jProvider
import com.geoknoesis.kastor.rdf.shacl.native.ValidationBudget
import com.geoknoesis.kastor.rdf.shacl.providers.NativeShaclValidator
import com.geoknoesis.kastor.rdf.shacl.providers.NodeExprOutcome
import com.geoknoesis.kastor.rdf.shacl.providers.evaluateNodeExpression
import com.geoknoesis.kastor.rdf.sparql.internal.SandboxLimitException
import com.geoknoesis.kastor.rdf.vocab.XSD
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.Duration
import java.util.ServiceConfigurationError
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class ShaclHardeningRegressionTest {

    @Test
    fun `ValidationBudget handles negative nanoTime, wraparound, and extreme Duration without overflow`() {
        // Extreme Duration (200,000 days overflows Duration.toNanos()).
        var now = -5_000_000_000L
        val extreme = ValidationBudget(Duration.ofDays(200_000)) { now }
        extreme.check("extreme")
        assertTrue(extreme.remainingNanos() > 0L)

        // Negative start clock + normal timeout.
        val negBudget = ValidationBudget(Duration.ofSeconds(10)) { now }
        negBudget.check("negative-start")
        now += Duration.ofSeconds(5).toNanos()
        negBudget.check("negative-halfway")
        now += Duration.ofSeconds(6).toNanos()
        assertThrows(ShaclValidationException::class.java) { negBudget.check("negative-expired") }

        // Wraparound across Long.MAX_VALUE -> Long.MIN_VALUE.
        var wrapNow = Long.MAX_VALUE - 500L
        val wrapBudget = ValidationBudget(Duration.ofNanos(1_000L)) { wrapNow }
        wrapBudget.check("pre-wrap")
        wrapNow += 700L // wrapped to negative Long
        wrapBudget.check("post-wrap-not-expired")
        wrapNow += 500L // elapsed == 1200 >= 1000
        assertThrows(ShaclValidationException::class.java) { wrapBudget.check("post-wrap-expired") }
    }

    @ParameterizedTest
    @ValueSource(strings = ["jena", "rdf4j"])
    fun `COALESCE does not absorb SandboxLimitException from provider sandbox`(provider: String) {
        val prefixes = """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            @prefix shnex: <http://www.w3.org/ns/shacl-node-expr#> .
            @prefix sparql: <http://www.w3.org/ns/sparql#> .
            @prefix ex: <http://example.com/ns#> .
        """.trimIndent()
        val shapes = Rdf.parse(
            """
            $prefixes
            ex:S a sh:NodeShape ; sh:targetNode ex:a ;
              sh:expression [ sparql:coalesce ( [ sparql:strdt ( [ shnex:pathValues ex:big ] xsd:integer ) ] true ) ] .
            """.trimIndent(),
            RdfFormat.TURTLE,
        )
        val repoFactory = {
            if (provider == "jena") JenaProvider().createRepository("memory", RdfConfig())
            else Rdf4jProvider().createRepository("memory", RdfConfig())
        }
        // Test BOTH all-digit ("9".repeat(40_000)) and non-digit ("a".repeat(40_000)) plain strings:
        // token-aware SparqlNumberText lets the plain xsd:string pass, and the provider sandbox's STRDT
        // check raises SandboxLimitException which COALESCE must not absorb on either provider.
        for (bigLexical in listOf("9".repeat(40_000), "a".repeat(40_000))) {
            val data = Rdf.parse("$prefixes\nex:a ex:big \"$bigLexical\" .", RdfFormat.TURTLE)
            val error = assertThrows(ShaclValidationException::class.java) {
                NativeShaclValidator(ValidationConfig.default(), repoFactory).validate(data, shapes)
            }
            assertTrue(
                generateSequence<Throwable>(error) { it.cause }.any { it is SandboxLimitException },
                "expected SandboxLimitException in cause chain on $provider for lexical starting '${bigLexical.take(4)}', got: $error",
            )
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["jena", "rdf4j"])
    fun `sparql strlen evaluates plain 40000-digit string literal on both providers`(provider: String) {
        val prefixes = """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            @prefix shnex: <http://www.w3.org/ns/shacl-node-expr#> .
            @prefix sparql: <http://www.w3.org/ns/sparql#> .
            @prefix ex: <http://example.com/ns#> .
        """.trimIndent()
        val bigDigits = "9".repeat(40_000)
        val graph = Rdf.parse(
            """
            $prefixes
            ex:a ex:big "$bigDigits" .
            ex:holder ex:expr [ sparql:strlen ( [ shnex:pathValues ex:big ] ) ] .
            """.trimIndent(),
            RdfFormat.TURTLE,
        )
        val exprNode = graph.find(Iri("http://example.com/ns#holder"), Iri("http://example.com/ns#expr"), null).single().obj
        val repoFactory = {
            if (provider == "jena") JenaProvider().createRepository("memory", RdfConfig())
            else Rdf4jProvider().createRepository("memory", RdfConfig())
        }
        val outcome = NativeShaclValidator(ValidationConfig.default(), repoFactory)
            .evaluateNodeExpression(graph, exprNode, Iri("http://example.com/ns#a"), emptyMap())
        assertTrue(outcome is NodeExprOutcome.Nodes, "expected Nodes on $provider, got: $outcome")
        assertEquals(listOf(TypedLiteral("40000", XSD.integer)), (outcome as NodeExprOutcome.Nodes).nodes)
    }

    @Test
    fun `ValidatorRegistry continues discovering remaining providers after ServiceConfigurationError`() {
        val goodProvider = object : ShaclValidatorProvider {
            override fun getType(): String = "test-surviving-shacl-provider"
            override val name: String = "Surviving"
            override val version: String = "1.0"
            override fun createValidator(config: ValidationConfig): ShaclValidator = throw UnsupportedOperationException()
            override fun getCapabilities(): ValidatorCapabilities = ValidatorCapabilities(
                supportsShaclCore = true,
                supportsShaclSparql = false,
                supportsShaclJs = false,
                supportsShaclPy = false,
                supportsShaclDash = false,
                supportsCustomConstraints = false,
                supportsParallelValidation = false,
                supportsStreamingValidation = false,
                supportsIncrementalValidation = false,
            )
            override fun getSupportedProfiles(): List<ValidationProfile> = listOf(ValidationProfile.SHACL_CORE)
            override fun isSupported(profile: ValidationProfile): Boolean = profile == ValidationProfile.SHACL_CORE
        }
        val failingThenGood = object : Iterator<ShaclValidatorProvider> {
            private var step = 0
            override fun hasNext(): Boolean = step < 2
            override fun next(): ShaclValidatorProvider = when (step++) {
                0 -> throw ServiceConfigurationError("simulated broken META-INF/services entry")
                else -> goodProvider
            }
        }
        val discovered = ValidatorRegistry.discoverFrom(failingThenGood)
        try {
            assertEquals(listOf(goodProvider), discovered)
            assertTrue(ValidatorRegistry.getProviders().any { it.getType() == goodProvider.getType() })
        } finally {
            ValidatorRegistry.clear()
            ValidatorRegistry.discoverProviders()
        }
    }

    @Test
    fun `validateViolationsFlow dispatches off caller thread and honours coroutine cancellation`() = runBlocking {
        val empty = Rdf.graph { }
        val executedThread = AtomicReference<String?>()
        val sampleViolations = (1..5).map { i ->
            ValidationViolation(
                severity = ViolationSeverity.VIOLATION,
                constraint = ShaclConstraint(ConstraintType.MIN_COUNT),
                focusNode = Iri("http://example.org/n$i"),
                message = "violation $i",
                shapeUri = "http://example.org/S",
            )
        }
        val baseValidator = object : ShaclValidator {
            override fun validate(graph: RdfGraph, shapes: RdfGraph): ValidationReport {
                executedThread.set(Thread.currentThread().name)
                return ValidationReport(
                    isValid = false,
                    violations = sampleViolations,
                    warnings = emptyList(),
                    statistics = ValidationStatistics(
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
            }
            override fun validate(graph: RdfGraph, shapes: List<ShaclShape>) = throw UnsupportedOperationException()
            override fun validateResource(graph: RdfGraph, shapes: RdfGraph, resource: RdfResource) = throw UnsupportedOperationException()
            override fun validateConstraints(graph: RdfGraph, constraints: List<ShaclConstraint>) = throw UnsupportedOperationException()
            override fun conforms(graph: RdfGraph, shapes: RdfGraph) = false
            override fun getValidationStatistics(graph: RdfGraph, shapes: RdfGraph) = throw UnsupportedOperationException()
        }

        // Custom dispatcher overload runs validate on that dispatcher and supports cancellation mid-stream.
        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "shacl-flow-test-worker").apply { isDaemon = true } }
        try {
            val dispatcher = executor.asCoroutineDispatcher()
            val firstTwo = baseValidator.validateViolationsFlow(empty, empty, dispatcher).take(2).toList()
            assertEquals(2, firstTwo.size)
            assertTrue(executedThread.get().orEmpty().startsWith("shacl-flow-test-worker"), "got: ${executedThread.get()}")
        } finally {
            executor.shutdownNow()
        }

        // Cancelling while validate() is blocked interrupts the blocking call via runInterruptible.
        val started = CountDownLatch(1)
        val interrupted = AtomicBoolean(false)
        val blockingValidator = object : ShaclValidator {
            override fun validate(graph: RdfGraph, shapes: RdfGraph): ValidationReport {
                started.countDown()
                try {
                    Thread.sleep(10_000)
                } catch (e: InterruptedException) {
                    interrupted.set(true)
                    throw e
                }
                return baseValidator.validate(graph, shapes)
            }
            override fun validate(graph: RdfGraph, shapes: List<ShaclShape>) = baseValidator.validate(graph, shapes)
            override fun validateResource(graph: RdfGraph, shapes: RdfGraph, resource: RdfResource) = baseValidator.validateResource(graph, shapes, resource)
            override fun validateConstraints(graph: RdfGraph, constraints: List<ShaclConstraint>) = baseValidator.validateConstraints(graph, constraints)
            override fun conforms(graph: RdfGraph, shapes: RdfGraph) = baseValidator.conforms(graph, shapes)
            override fun getValidationStatistics(graph: RdfGraph, shapes: RdfGraph) = baseValidator.getValidationStatistics(graph, shapes)
        }
        val job = launch(Dispatchers.Default) {
            blockingValidator.validateViolationsFlow(empty, empty).toList()
        }
        assertTrue(started.await(5, TimeUnit.SECONDS), "validate() should start on Dispatchers.Default")
        job.cancelAndJoin()
        assertTrue(interrupted.get(), "cancelling flow must interrupt blocking validate() via runInterruptible")
    }
}
