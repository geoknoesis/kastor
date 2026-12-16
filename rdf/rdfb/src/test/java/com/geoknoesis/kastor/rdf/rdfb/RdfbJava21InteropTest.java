// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdfb;

import com.geoknoesis.kastor.rdf.Iri;
import com.geoknoesis.kastor.rdf.MutableRdfGraph;
import com.geoknoesis.kastor.rdf.Rdf;
import com.geoknoesis.kastor.rdf.RdfJava;
import com.geoknoesis.kastor.rdf.vocab.FOAF;
import com.geoknoesis.kastor.rdf.vocab.RDF;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RdfbJava21InteropTest {

    @Test
    void rdfbStaticEntrypointsAndBuildersWorkErgonomicallyFromJava() {
        MutableRdfGraph graph = Rdf.graph(dsl -> {
            Iri alice = RdfJava.iri("https://example.org/alice");
            dsl.triple(alice, RDF.INSTANCE.getType(), FOAF.INSTANCE.getPerson());
            dsl.triple(alice, FOAF.INSTANCE.getName(), RdfJava.literal("Alice"));
            dsl.triple(alice, FOAF.INSTANCE.getAge(), RdfJava.literal(32));
            return kotlin.Unit.INSTANCE;
        });

        RdfbLimits limits = RdfbLimits.builder()
            .maxUncompressedBytes(16 * 1024 * 1024)
            .maxDecompressionRatio(32)
            .maxQuads(10_000L)
            .maxListLength(1_024)
            .maxNestingDepth(16)
            .strictValidation(true)
            .build()
            .toBuilder()
            .maxQuads(20_000L)
            .build();
        assertEquals(20_000L, limits.getMaxQuads());

        RdfbCompactOptions compactOpts = RdfbCompactOptions.builder()
            .codec(RdfbCodec.ZLIB)
            .canonical(true)
            .listSugar(true)
            .preset(RdfbPreset.Companion.getW3C_CORE_V1())
            .metadata(List.of(new RdfbMetadataRecord(RdfbMetaTag.BASE_IRI, "https://example.org/".getBytes(StandardCharsets.UTF_8))))
            .build()
            .toBuilder()
            .codec(RdfbCodec.NONE)
            .build();

        byte[] compactBytes = Rdfb.encodeCompact(graph, compactOpts);
        RdfbHeader header = Rdfb.peekHeader(compactBytes);
        assertEquals(RdfbProfile.COMPACT, header.getProfile());
        assertEquals(3L, header.getQuadCount());
        assertEquals(3, Rdfb.decodeCompactQuads(compactBytes, limits).size());
        assertEquals(3, Rdfb.decodeAnyDataset(compactBytes).getDefaultGraph().size());

        RdfbIndexOptions indexOpts = RdfbIndexOptions.builder()
            .codec(RdfbCodec.NONE)
            .indexMask(RdfbIndexMask.FULL_COVER)
            .blockFanoutLog2(6)
            .canonical(true)
            .preset(RdfbPreset.Companion.getW3C_CORE_V1())
            .metadata(List.of())
            .build()
            .toBuilder()
            .blockFanoutLog2(5)
            .build();

        byte[] indexedBytes = Rdfb.encodeIndexed(graph, indexOpts);
        try (RdfbIndex index = RdfbIndex.fromBytes(indexedBytes, limits)) {
            assertEquals(3L, index.count());
            assertEquals(1L, index.count(RdfJava.iri("https://example.org/alice"), FOAF.INSTANCE.getName()));
            assertEquals(1, index.find(null, FOAF.INSTANCE.getName()).size());
            RdfbPredicateStats stats = index.predicateStats(FOAF.INSTANCE.getName());
            assertNotNull(stats);
            assertEquals(1L, stats.getTriples());
            assertTrue(index.getDefaultGraph().size() == 3);
        }
    }
}
