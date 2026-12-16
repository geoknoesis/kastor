// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreBuildersJava21InteropTest {

    @Test
    void rdfConfigAndProviderRequirementsBuildersRoundTripFromJava() {
        ProviderRequirements req = ProviderRequirements.builder()
            .providerCategory(ProviderCategory.RDF_STORE)
            .supportsInference(true)
            .supportsTransactions(true)
            .supportsNamedGraphs(true)
            .supportsUpdates(true)
            .supportsRdfStar(true)
            .supportsFederation(false)
            .supportsServiceDescription(false)
            .build();
        ProviderRequirements updatedReq = req.toBuilder().supportsFederation(true).build();
        assertEquals(Boolean.TRUE, updatedReq.getSupportsFederation());
        assertEquals(Boolean.TRUE, updatedReq.getSupportsTransactions());

        RdfConfig cfg = RdfConfig.builder()
            .providerId(ProviderId.of("jena"))
            .variantId(VariantId.of("memory"))
            .option("timeout", "5000")
            .requirements(req)
            .build();
        RdfConfig updatedCfg = cfg.toBuilder()
            .providerId("rdf4j")
            .variantId("native")
            .options(Map.of("location", "/tmp/store"))
            .build();

        assertEquals("rdf4j", updatedCfg.getProviderId());
        assertEquals("native", updatedCfg.getVariantId());
        assertEquals(Map.of("location", "/tmp/store"), updatedCfg.getOptions());
        assertEquals(req, updatedCfg.getRequirements());
    }

    @Test
    void urlLoadOptionsBuilderAndFourFormSandboxedQueriesWorkFromJava() {
        UrlLoadOptions opts = UrlLoadOptions.builder()
            .allowedSchemes(Set.of("https"))
            .maxBytes(1024L * 1024L)
            .connectTimeoutMillis(5_000)
            .readTimeoutMillis(10_000)
            .totalTimeoutMillis(30_000L)
            .redirectPolicy(UrlRedirectPolicy.SAME_HOST)
            .addressPolicy(UrlAddressPolicy.PUBLIC_ADDRESSES)
            .build();
        UrlLoadOptions updated = opts.toBuilder().maxBytes(2048L).build();
        assertEquals(Set.of("https"), updated.getAllowedSchemes());
        assertEquals(2048L, updated.getMaxBytes());
        assertEquals(5_000, updated.getConnectTimeoutMillis());

        Set<String> allow = Set.of("https://trusted.example/sparql");
        SandboxedSelectQuery select = RdfJava.sandboxedSelectQuery("SELECT * WHERE { ?s ?p ?o }", allow);
        SandboxedAskQuery ask = RdfJava.sandboxedAskQuery("ASK { ?s ?p ?o }", allow);
        SandboxedConstructQuery construct = RdfJava.sandboxedConstructQuery("CONSTRUCT { ?s ?p ?o } WHERE { ?s ?p ?o }", allow);
        SandboxedDescribeQuery describe = RdfJava.sandboxedDescribeQuery("DESCRIBE <https://example.org/a>", allow);

        assertEquals(allow, select.getAllowedServiceEndpoints());
        assertEquals(allow, ask.getAllowedServiceEndpoints());
        assertEquals(allow, construct.getAllowedServiceEndpoints());
        assertEquals(allow, describe.getAllowedServiceEndpoints());
        assertTrue(select instanceof SandboxedSparqlQuery);
        assertTrue(ask instanceof SandboxedSparqlQuery);
        assertTrue(construct instanceof SandboxedSparqlQuery);
        assertTrue(describe instanceof SandboxedSparqlQuery);
    }
}
