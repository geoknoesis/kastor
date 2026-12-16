// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.reasoning;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReasonerConfigJava21InteropTest {

    @Test
    void reasonerConfigStaticFactoriesAndBuilderWorkFromJavaWithoutCompanion() {
        assertEquals(ReasonerType.RDFS, ReasonerConfig.defaults().getReasonerType());
        assertEquals(ReasonerType.RDFS, ReasonerConfig.rdfs().getReasonerType());
        assertEquals(ReasonerType.OWL_EL, ReasonerConfig.owlEl().getReasonerType());
        assertEquals(ReasonerType.OWL_DL, ReasonerConfig.owlDl().getReasonerType());
        assertEquals(ReasonerType.HERMIT, ReasonerConfig.hermit().getReasonerType());
        assertEquals(ReasonerType.OWL_DL, ReasonerConfig.forType(ReasonerType.OWL_DL).getReasonerType());
        assertTrue(ReasonerConfig.forLargeGraphs().getCacheResults());
        assertFalse(ReasonerConfig.forMemoryConstrained().getCacheResults());

        ReasonerConfig custom = ReasonerConfig.builder(ReasonerType.OWL_RL)
            .enabledRules(Set.of(ReasoningRule.RDFS_SUBCLASS, ReasoningRule.OWL_TRANSITIVE_PROPERTY))
            .timeout(Duration.ofSeconds(45))
            .includeAxioms(false)
            .customRules(List.of(new CustomRule("r1", "?s a ?c", "?s a <urn:Thing>", "demo")))
            .parameter("strict", Boolean.TRUE)
            .streamingMode(true)
            .batchSize(2_000L)
            .maxMemoryUsage(512L * 1024L * 1024L)
            .enableIncrementalReasoning(true)
            .cacheResults(true)
            .materializationThreshold(50_000L)
            .build();

        ReasonerConfig updated = custom.toBuilder()
            .reasonerType(ReasonerType.RDFS)
            .parameters(Map.of("strict", Boolean.FALSE))
            .build();

        assertEquals(ReasonerType.RDFS, updated.getReasonerType());
        assertEquals(Duration.ofSeconds(45), updated.getTimeout());
        assertEquals(Map.of("strict", Boolean.FALSE), updated.getParameters());
        assertFalse(updated.getIncludeAxioms());
    }
}
