// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql;

import com.geoknoesis.kastor.rdf.UrlAddressPolicy;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SparqlEndpointJava21InteropTest {

    @Test
    void builderAndToBuilderRoundTripAllEndpointConfigOptionsFromJava() {
        SparqlEndpointConfig config = new SparqlEndpointConfigBuilder("https://initial.example/sparql")
            .endpoint("https://query.example/sparql")
            .updateEndpoint("https://query.example/update")
            .maxResponseBytes(4_000_000L)
            .maxStreamedResponseBytes(20_000_000L)
            .connectTimeout(Duration.ofSeconds(8))
            .readTimeout(Duration.ofSeconds(15))
            .requestTimeout(Duration.ofSeconds(45))
            .header("X-Tenant", "alpha")
            .headers(Map.of("X-Region", "eu-west"))
            .basicAuth("svc", "s3cr3t")
            .queryMethod(SparqlQueryMethod.GET)
            .updateMethod(SparqlUpdateMethod.POST_FORM)
            .insertBatchSize(250)
            .streamingRequestTimeout(Duration.ofMinutes(2))
            .followCrossOriginRedirects(true)
            .maxRedirects(3)
            .maxGetUrlLength(4096)
            .maxBlankNodeComponentTriples(500)
            .maxResultRowChars(16_384)
            .strictContentType(false)
            .malformedTerms(MalformedTermPolicy.SKIP_ROW)
            .maxBufferedResultBytes(2_000_000L)
            .redirectAddressPolicy(UrlAddressPolicy.ALLOW_ALL)
            .build();

        assertEquals("https://query.example/sparql", config.getEndpoint());
        assertEquals("https://query.example/update", config.getUpdateEndpoint());
        assertEquals(4_000_000L, config.getMaxResponseBytes());
        assertEquals(20_000_000L, config.getMaxStreamedResponseBytes());
        assertEquals(Duration.ofSeconds(8), config.getConnectTimeout());
        assertEquals(Duration.ofSeconds(15), config.getReadTimeout());
        assertEquals(Duration.ofSeconds(45), config.getRequestTimeout());
        assertEquals(Map.of("X-Tenant", "alpha", "X-Region", "eu-west"), config.getHeaders());
        assertEquals("svc", config.getUsername());
        assertEquals("s3cr3t", config.getPassword());
        assertEquals(SparqlQueryMethod.GET, config.getQueryMethod());
        assertEquals(SparqlUpdateMethod.POST_FORM, config.getUpdateMethod());
        assertEquals(250, config.getInsertBatchSize());
        assertEquals(Duration.ofMinutes(2), config.getStreamingRequestTimeout());
        assertTrue(config.getFollowCrossOriginRedirects());
        assertEquals(3, config.getMaxRedirects());
        assertEquals(4096, config.getMaxGetUrlLength());
        assertEquals(500, config.getMaxBlankNodeComponentTriples());
        assertEquals(16_384, config.getMaxResultRowChars());
        assertFalse(config.getStrictContentType());
        assertEquals(MalformedTermPolicy.SKIP_ROW, config.getMalformedTerms());
        assertEquals(2_000_000L, config.getMaxBufferedResultBytes());
        assertEquals(UrlAddressPolicy.ALLOW_ALL, config.getRedirectAddressPolicy());

        SparqlEndpointConfig edited = SparqlEndpointConfigBuilderKt.toBuilder(config)
            .endpoint("https://query2.example/sparql")
            .strictContentType(true)
            .build();

        assertEquals("https://query2.example/sparql", edited.getEndpoint());
        assertTrue(edited.getStrictContentType());
        assertEquals("svc", edited.getUsername());
        assertEquals(config.getHeaders(), edited.getHeaders());
    }
}
