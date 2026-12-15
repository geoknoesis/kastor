// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.geoknoesis.kastor.ontoquality.catalog.BundledCatalogs;
import com.geoknoesis.kastor.ontoquality.embed.SimilarityIndex;
import com.geoknoesis.kastor.ontoquality.embed.SimilaritySearchLimits;
import com.geoknoesis.kastor.ontoquality.embed.SimilaritySearchMode;
import com.geoknoesis.kastor.ontoquality.explanation.ExplainedQualityReport;
import com.geoknoesis.kastor.ontoquality.explanation.ExplanationOptions;
import com.geoknoesis.kastor.ontoquality.explanation.FindingRef;
import com.geoknoesis.kastor.ontoquality.explanation.QualityExplanationEnricher;
import com.geoknoesis.kastor.ontoquality.metrics.MetricsConfig;
import com.geoknoesis.kastor.ontoquality.reasoning.OntoQualityReasoning;
import com.geoknoesis.kastor.ontoquality.reasoning.OntoQualityReasoningProfile;
import com.geoknoesis.kastor.rdf.Iri;
import com.geoknoesis.kastor.rdf.Rdf;
import com.geoknoesis.kastor.rdf.RdfFormat;
import com.geoknoesis.kastor.rdf.RdfGraph;
import com.geoknoesis.kastor.rdf.RdfResource;
import com.geoknoesis.kastor.rdf.RdfTriple;
import com.geoknoesis.kastor.rdf.shacl.ShaclValidation;
import com.geoknoesis.kastor.rdf.shacl.ShaclValidator;
import com.geoknoesis.kastor.rdf.shacl.ViolationSeverity;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import kotlin.Pair;
import org.junit.jupiter.api.Test;

/** The library's factory entry points are static from Java (no {@code Companion}); objects are reached through {@code INSTANCE}. */
class JavaInteropTest {
  private static final String TURTLE =
      "@prefix ex: <http://example.org/j#> . @prefix owl: <http://www.w3.org/2002/07/owl#> . ex:A a owl:Class .";

  @Test
  void entryPointsAreStatic() {
    ShaclValidator validator = ShaclValidation.INSTANCE.validator();
    RdfGraph graph = Rdf.INSTANCE.parse(TURTLE, RdfFormat.TURTLE);
    QualityChecker checker = QualityChecker.builder(validator).addCatalog(BundledCatalogs.INSTANCE.getOWL_QUALITY()).build();
    QualityReport report = checker.check(graph, OntoQualityReasoningProfile.NONE, Duration.ofMinutes(1));
    assertFalse(report.getFindings().isEmpty());
    assertFalse(report.getTruncated());
    assertFalse(QualityChecker.allBundled(validator).check(graph).getFindings().isEmpty());
    assertTrue(OntoQualityReasoning.INSTANCE.supports(OntoQualityReasoningProfile.NONE));
    assertFalse(BundledCatalogs.INSTANCE.getAllWithOopsRegistry().isEmpty());
    QualityReport rebuilt = QualityReport.from(report.getUnderlying(), BundledCatalogs.INSTANCE.getAll());
    assertTrue(rebuilt.getFindings().size() == report.getFindings().size());
  }

  @Test
  void aNonPositiveReasonerTimeoutIsRejected() {
    QualityChecker checker = QualityChecker.allBundled(ShaclValidation.INSTANCE.validator());
    RdfGraph graph = Rdf.INSTANCE.parse(TURTLE, RdfFormat.TURTLE);
    assertThrows(IllegalArgumentException.class, () -> checker.check(graph, OntoQualityReasoningProfile.RDFS, Duration.ZERO));
  }

  @Test
  void findingRefAndEnricherHelpersAreCallableFromJava() throws Exception {
    String hex = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    FindingRef ref = FindingRef.of(hex.toUpperCase());
    assertEquals(hex, ref.getHexSha256());
    assertThrows(IllegalArgumentException.class, () -> FindingRef.of("not-hex"));

    QualityChecker checker = QualityChecker.builder(ShaclValidation.INSTANCE.validator())
        .addCatalog(BundledCatalogs.INSTANCE.getOWL_QUALITY()).build();
    QualityReport report = checker.check(Rdf.INSTANCE.parse(TURTLE, RdfFormat.TURTLE));
    FindingRef fromFinding = FindingRef.from(report.getFindings().get(0));
    assertEquals(64, fromFinding.getHexSha256().length());

    QualityExplanationEnricher stub = (r, opts, cont) -> new ExplainedQualityReport(r, Collections.emptyList());
    ExplainedQualityReport blocking = QualityExplanationEnricher.enrichBlocking(stub, report, new ExplanationOptions());
    assertFalse(blocking.getHasLlmExplanations());
    assertFalse(stub.enrichBlocking(report).getHasLlmExplanations());
    assertFalse(stub.enrichBlocking(report, ExplanationOptions.builder().maxFindings(10).build()).getHasLlmExplanations());

    CompletableFuture<ExplainedQualityReport> async = QualityExplanationEnricher.enrichAsync(stub, report);
    assertFalse(async.get().getHasLlmExplanations());
    assertFalse(stub.enrichAsync(report).get().getHasLlmExplanations());
  }

  @Test
  void completableFutureCheckAndConfigBuildersAndSimilarityListAreCallableFromJava() throws Exception {
    QualityChecker checker = QualityChecker.builder(ShaclValidation.INSTANCE.validator())
        .addCatalog(BundledCatalogs.INSTANCE.getOWL_QUALITY()).build();
    RdfGraph graph = Rdf.INSTANCE.parse(TURTLE, RdfFormat.TURTLE);

    QualityReport futureReport = checker.checkCompletableFuture(graph).get();
    assertFalse(futureReport.getFindings().isEmpty());
    QualityReport reasonedFutureReport =
        checker.checkCompletableFuture(graph, OntoQualityReasoningProfile.NONE, Duration.ofMinutes(1)).get();
    assertEquals(futureReport.getFindings().size(), reasonedFutureReport.getFindings().size());

    ExplanationOptions explanationOptions = ExplanationOptions.builder()
        .maxFindings(25)
        .minSeverity(ViolationSeverity.VIOLATION)
        .batchSize(5)
        .build();
    assertEquals(new ExplanationOptions(25, ViolationSeverity.VIOLATION, 5), explanationOptions);

    MarkdownReportOptions markdownOptions = MarkdownReportOptions.builder()
        .maxTopFindings(5)
        .useAsciiSeverityMarkers(true)
        .build();
    assertEquals(new MarkdownReportOptions(5, true), markdownOptions);
    assertTrue(futureReport.describeMarkdown(markdownOptions).contains("# "));

    MetricsConfig metricsConfig = MetricsConfig.builder()
        .emitOQuaREScores(false)
        .maxDepthCap(25)
        .topNHotSpots(10)
        .build();
    assertFalse(metricsConfig.getEmitOQuaREScores());
    assertEquals(25, metricsConfig.getMaxDepthCap());
    assertEquals(new MetricsConfig(), MetricsConfig.builder().build());

    RdfGraph twoResources = Rdf.INSTANCE.parse(
        "@prefix ex: <http://example.org/j#> . @prefix owl: <http://www.w3.org/2002/07/owl#> . "
            + "ex:A a owl:Class . ex:B a owl:Class .",
        RdfFormat.TURTLE);
    Map<RdfResource, float[]> embeddings = new LinkedHashMap<>();
    for (RdfTriple triple : twoResources.getTriples()) {
      embeddings.put(triple.getSubject(), new float[] {1.0f, 0.0f});
    }
    SimilarityIndex index = new SimilarityIndex(embeddings);
    List<Pair<Iri, Iri>> pairs = index.pairsAboveThresholdList(0.9);
    assertEquals(1, pairs.size());
    assertEquals("http://example.org/j#A", pairs.get(0).getFirst().getValue());
    assertEquals("http://example.org/j#B", pairs.get(0).getSecond().getValue());
    List<Pair<Iri, Iri>> boundedPairs = index.pairsAboveThresholdList(
        0.9,
        new SimilaritySearchLimits(10_000L, 100, Duration.ofSeconds(5)),
        SimilaritySearchMode.Exact.INSTANCE);
    assertEquals(1, boundedPairs.size());
  }
}
