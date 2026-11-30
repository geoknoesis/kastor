// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.LangString
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfErrorCode
import com.geoknoesis.kastor.rdf.RdfException
import com.geoknoesis.kastor.rdf.RdfExtensionException
import com.geoknoesis.kastor.rdf.RdfFormat
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.shacl.providers.NativeShaclValidator
import java.time.Duration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * [ValidationConfig] switches say what they do: `includeWarnings` controls [ValidationReport.warnings], dead no-op
 * switches have been removed, and non-data value classes preserve equality/hashCode/toString/copy contracts.
 */
class ValidationConfigOptionsTest {

    private val prefixes = "@prefix sh: <http://www.w3.org/ns/shacl#> . @prefix ex: <http://example.org/> .\n"
    private fun graph(turtle: String) = Rdf.parse(prefixes + turtle, RdfFormat.TURTLE)

    private val data = graph("ex:a ex:p 1 . ex:b ex:q 1 .")

    /** One failing shape, one construct the engine skips with a warning, one deactivated shape that would fail. */
    private val shapes = graph(
        """
        ex:S a sh:NodeShape ; sh:targetNode ex:a , ex:b ;
          sh:property [ sh:path ex:p ; sh:minCount 1 ] ;
          sh:property [ sh:path ex:q ; sh:values [ sh:path ex:p ] ] .
        ex:Off a sh:NodeShape ; sh:targetNode ex:a ; sh:deactivated true ; sh:property [ sh:path ex:missing ; sh:minCount 1 ] .
        """,
    )

    private fun validate(config: ValidationConfig) =
        NativeShaclValidator(config.copy(unsupportedFeatures = UnsupportedFeatureHandling.IGNORE_WITH_WARNING)).validate(data, shapes)

    @Test
    fun `includeWarnings controls the report-level warnings and nothing else`() {
        val with = validate(ValidationConfig())
        assertEquals(1, with.warnings.size, with.warnings.toString())
        assertTrue(with.toShaclValidationReportRdf().getTriples().any { it.predicate == KastorShaclVocabulary.warning })

        val without = validate(ValidationConfig(includeWarnings = false))
        assertTrue(without.warnings.isEmpty(), without.warnings.toString())
        assertTrue(without.toShaclValidationReportRdf().getTriples().none { it.predicate == KastorShaclVocabulary.warning })
        // Results (of any severity) and conformance are the same.
        assertEquals(with.violations, without.violations)
        assertEquals(with.isValid, without.isValid)
        assertFalse(without.isValid)
        assertTrue(ValidationConfig().includeWarnings, "warnings are reported by default")
    }

    @Test
    fun `includeWarnings false does not drop results of severity sh Warning`() {
        val warningShape = graph("ex:S a sh:NodeShape ; sh:targetNode ex:b ; sh:property [ sh:path ex:p ; sh:minCount 1 ; sh:severity sh:Warning ] .")
        val report = NativeShaclValidator(ValidationConfig(includeWarnings = false)).validate(data, warningShape)
        assertEquals(listOf(ViolationSeverity.WARNING), report.violations.map { it.severity })
        assertFalse(report.isValid)
    }

    @Test
    fun `deactivated shapes are skipped and dead no-op config options are absent`() {
        val baseline = validate(ValidationConfig())
        assertEquals(1, baseline.violations.size, "the deactivated shape is not validated")
        assertTrue(baseline.violations.all { it.explanation == null && it.suggestedFix == null })

        val getters = ValidationConfig::class.java.declaredMethods.map { it.name }.toSet()
        for (removed in listOf("batchSize", "enableExplanations", "enableSuggestions", "validateInactiveShapes", "customParameters", "streaming")) {
            val getter = "get${removed.replaceFirstChar { it.uppercase() }}"
            assertFalse(getter in getters, "$removed should have been removed from ValidationConfig")
        }
    }

    @Test
    fun `ShaclValidationException extends RdfExtensionException`() {
        val cause = IllegalStateException("root")
        val ex = ShaclValidationException("failed", cause)
        assertTrue(ex is RdfExtensionException)
        assertTrue(ex is RdfException)
        assertEquals(RdfErrorCode.VALIDATION_FAILED, ex.errorCode)
        assertEquals(cause, ex.cause)

        val custom = ShaclValidationException("bad shape", null, RdfErrorCode.VALIDATION_INVALID_SHAPE)
        assertEquals(RdfErrorCode.VALIDATION_INVALID_SHAPE, custom.errorCode)
        assertTrue(ProviderNotFoundException("missing") is RdfExtensionException)
    }

    @Test
    fun `ValidationConfig equals hashCode toString and copy cover all fields`() {
        val base = ValidationConfig()
        assertEquals(base, base)
        assertEquals(base, base.copy())
        assertEquals(base.hashCode(), base.copy().hashCode())
        assertFalse(base.equals(null))
        assertFalse(base.equals("other"))
        assertTrue(base.toString().startsWith("ValidationConfig("))

        val variants = listOf(
            base.copy(profile = ValidationProfile.SHACL_SPARQL),
            base.copy(strictMode = true),
            base.copy(includeWarnings = false),
            base.copy(maxViolations = 42),
            base.copy(timeout = Duration.ofSeconds(10)),
            base.copy(parallelValidation = true),
            base.copy(streamingMode = true),
            base.copy(validateClosedShapes = false),
            base.copy(providerId = "kastor"),
            base.copy(enginePreference = EnginePreference.BRIDGE_FIRST),
            base.copy(maxRecursionDepth = 12),
            base.copy(cache = CacheConfig(shapesGraphVersion = "v2")),
            base.copy(imports = ImportConfig(resolveOwlImports = true)),
            base.copy(dataset = DatasetValidationConfig(discoverShapesGraphFromData = false)),
            base.copy(allowTripleTermsInShapeParameters = true),
            base.copy(maxCombinedGraphTriples = 100L),
            base.copy(unsupportedFeatures = UnsupportedFeatureHandling.IGNORE_WITH_WARNING),
            base.copy(maxPathValueNodes = 500),
            base.copy(conformanceDisallows = setOf(Iri("http://example.org/sev"))),
            base.copy(patternTimeout = Duration.ofSeconds(2)),
        )
        for (variant in variants) {
            assertNotEquals(base, variant)
        }
    }

    @Test
    fun `ValidationReport and ValidationViolation equals hashCode toString and copy cover all fields`() {
        val focus = Iri("http://example.org/a")
        val pred = Iri("http://example.org/p")
        val constraint = ShaclConstraint(ConstraintType.MIN_COUNT, path = pred.value)
        val vBase = ValidationViolation(
            severity = ViolationSeverity.VIOLATION,
            constraint = constraint,
            focusNode = focus,
            message = "missing",
        )
        assertEquals(vBase, vBase)
        assertEquals(vBase, vBase.copy())
        assertEquals(vBase.hashCode(), vBase.copy().hashCode())
        assertFalse(vBase.equals(null))
        assertFalse(vBase.equals("other"))
        assertTrue(vBase.toString().startsWith("ValidationViolation("))

        val vVariants = listOf(
            vBase.copy(severity = ViolationSeverity.WARNING),
            vBase.copy(constraint = ShaclConstraint(ConstraintType.MAX_COUNT)),
            vBase.copy(focusNode = Iri("http://example.org/b")),
            vBase.copy(message = "other"),
            vBase.copy(path = listOf(pred)),
            vBase.copy(value = pred),
            vBase.copy(explanation = "exp"),
            vBase.copy(suggestedFix = "fix"),
            vBase.copy(shapeUri = "http://example.org/S"),
            vBase.copy(violationCode = ValidationViolation.PATTERN_TIMEOUT_CODE),
            vBase.copy(context = mapOf("k" to "v")),
            vBase.copy(resultSeverityIri = "http://example.org/sev"),
            vBase.copy(resultPathNode = pred),
            vBase.copy(resultPathTriples = listOf(RdfTriple(focus, pred, focus))),
            vBase.copy(resultMessages = listOf(LangString("hi", "en"))),
            vBase.copy(sourceConstraint = focus),
            vBase.copy(sourceConstraintComponent = "http://example.org/cc"),
            vBase.copy(resultAnnotations = mapOf(pred to listOf(focus))),
        )
        for (variant in vVariants) {
            assertNotEquals(vBase, variant)
        }

        val stats = ValidationStatistics(1, 1, 1, 1, 1, emptyMap(), emptyMap(), emptyMap(), Duration.ZERO)
        val rBase = ValidationReport(
            isValid = false,
            violations = listOf(vBase),
            warnings = emptyList(),
            statistics = stats,
            validationTime = Duration.ofMillis(5),
            validatedResources = 1,
            validatedConstraints = 1,
        )
        assertEquals(rBase, rBase)
        assertEquals(rBase, rBase.copy())
        assertEquals(rBase.hashCode(), rBase.copy().hashCode())
        assertFalse(rBase.equals(null))
        assertFalse(rBase.equals("other"))
        assertTrue(rBase.toString().startsWith("ValidationReport("))

        val rVariants = listOf(
            rBase.copy(isValid = true),
            rBase.copy(violations = emptyList()),
            rBase.copy(warnings = listOf(ValidationWarning("warn"))),
            rBase.copy(statistics = stats.copy(totalResources = 2)),
            rBase.copy(validationTime = Duration.ofMillis(9)),
            rBase.copy(validatedResources = 2),
            rBase.copy(validatedConstraints = 2),
            rBase.copy(shapeViolations = mapOf("s" to listOf(vBase))),
            rBase.copy(constraintViolations = mapOf("c" to listOf(vBase))),
            rBase.copy(violationsTruncated = true),
        )
        for (variant in rVariants) {
            assertNotEquals(rBase, variant)
        }
    }
}
