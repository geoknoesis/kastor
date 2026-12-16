// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.starter.jena;

import com.geoknoesis.kastor.rdf.Iri;
import com.geoknoesis.kastor.rdf.MutableRdfGraph;
import com.geoknoesis.kastor.rdf.Rdf;
import com.geoknoesis.kastor.rdf.RdfFormat;
import com.geoknoesis.kastor.rdf.RdfJava;
import com.geoknoesis.kastor.rdf.RdfRepository;
import com.geoknoesis.kastor.rdf.RdfTriple;
import com.geoknoesis.kastor.rdf.shacl.CacheConfig;
import com.geoknoesis.kastor.rdf.shacl.DatasetValidationConfig;
import com.geoknoesis.kastor.rdf.shacl.ValidationConfig;
import com.geoknoesis.kastor.rdf.shacl.ValidationProfile;
import com.geoknoesis.kastor.rdf.shacl.ValidationReport;
import com.geoknoesis.kastor.rdf.vocab.FOAF;
import com.geoknoesis.kastor.rdf.vocab.RDF;
import com.geoknoesis.kastor.rdf.vocab.RDFS;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KastorJenaJava21InteropTest {

    @Test
    void jenaStarterSupportsAllFourSandboxedQueryFormsAndJavaStreams() {
        try (RdfRepository repo = KastorJena.memory()) {
            Iri alice = RdfJava.iri("https://example.org/alice");
            RdfJava.transaction(repo, tx -> {
                RdfJava.addTriple(tx, alice, RDF.INSTANCE.getType(), FOAF.INSTANCE.getPerson());
                RdfJava.addTriple(tx, alice, FOAF.INSTANCE.getName(), RdfJava.literal("Alice"));
            });

            List<String> names = RdfJava.withSelectStream(
                repo,
                RdfJava.sandboxedSelectQuery("PREFIX foaf: <http://xmlns.com/foaf/0.1/> SELECT ?n WHERE { ?p foaf:name ?n }"),
                Map.of("p", alice),
                Duration.ofSeconds(5),
                stream -> stream.map(row -> row.getString("n")).toList()
            );
            assertEquals(List.of("Alice"), names);

            assertTrue(repo.ask(RdfJava.sandboxedAskQuery(
                "PREFIX foaf: <http://xmlns.com/foaf/0.1/> ASK { <https://example.org/alice> foaf:name \"Alice\" }"
            )));

            List<RdfTriple> constructed = RdfJava.withConstructStream(
                repo,
                RdfJava.sandboxedConstructQuery(
                    "PREFIX foaf: <http://xmlns.com/foaf/0.1/> CONSTRUCT { ?s foaf:name ?n } WHERE { ?s foaf:name ?n }"
                ),
                stream -> stream.toList()
            );
            assertEquals(1, constructed.size());
            assertEquals(1, RdfJava.construct(repo, RdfJava.sandboxedConstructQuery(
                "PREFIX foaf: <http://xmlns.com/foaf/0.1/> CONSTRUCT { ?s foaf:name ?n } WHERE { ?s foaf:name ?n }"
            )).size());

            assertFalse(RdfJava.describe(repo, RdfJava.sandboxedDescribeQuery(
                "DESCRIBE <https://example.org/alice>"
            )).isEmpty());
            assertTrue(RdfJava.withDescribeStream(repo, RdfJava.sandboxedDescribeQuery(
                "DESCRIBE <https://example.org/alice>"
            ), stream -> stream.count()) >= 1L);
            assertEquals(Integer.valueOf(2), RdfJava.transactionResult(repo, tx -> tx.getDefaultGraph().size()));

            // All 4 query forms refuse SERVICE federation when sandboxed
            assertThrows(IllegalArgumentException.class, () ->
                repo.select(RdfJava.sandboxedSelectQuery("SELECT ?s WHERE { SERVICE <https://evil.example/sparql> { ?s ?p ?o } }"))
            );
            assertThrows(IllegalArgumentException.class, () ->
                repo.ask(RdfJava.sandboxedAskQuery("ASK { SERVICE <https://evil.example/sparql> { ?s ?p ?o } }"))
            );
            assertThrows(IllegalArgumentException.class, () ->
                repo.construct(RdfJava.sandboxedConstructQuery("CONSTRUCT { ?s ?p ?o } WHERE { SERVICE <https://evil.example/sparql> { ?s ?p ?o } }"))
            );
            assertThrows(IllegalArgumentException.class, () ->
                repo.describe(RdfJava.sandboxedDescribeQuery("DESCRIBE ?s WHERE { SERVICE <https://evil.example/sparql> { ?s ?p ?o } }"))
            );
        }
    }

    @Test
    void jenaStarterInferencePersistenceAndShaclBuildersWorkFromJava() throws Exception {
        try (RdfRepository inferred = KastorJena.memoryWithRdfs()) {
            RdfJava.addTriple(inferred, RdfJava.iri("https://example.org/Dog"), RDFS.INSTANCE.getSubClassOf(), RdfJava.iri("https://example.org/Animal"));
            RdfJava.addTriple(inferred, RdfJava.iri("https://example.org/fido"), RDF.INSTANCE.getType(), RdfJava.iri("https://example.org/Dog"));
            assertTrue(inferred.ask(RdfJava.askQuery("ASK { <https://example.org/fido> a <https://example.org/Animal> }")));
        }

        Path storeDir = Files.createTempDirectory("kastor-java-tdb2-");
        try (RdfRepository persistent = KastorJena.persistent(storeDir)) {
            RdfJava.transaction(persistent, tx -> {
                RdfJava.addTriple(tx, RdfJava.iri("https://example.org/s"), FOAF.INSTANCE.getName(), RdfJava.literal("Persisted"));
            });
        }
        try (RdfRepository reopened = KastorJena.persistent(storeDir)) {
            assertEquals(Integer.valueOf(1), RdfJava.readTransactionResult(reopened, tx -> tx.getDefaultGraph().size()));
        }

        ValidationConfig config = ValidationConfig.builder()
            .profile(ValidationProfile.SHACL_CORE)
            .strictMode(true)
            .maxViolations(50)
            .cache(CacheConfig.builder().shapesGraphVersion("v1").build())
            .dataset(DatasetValidationConfig.builder().discoverShapesGraphFromData(false).build())
            .build();
        assertEquals(ValidationProfile.SHACL_CORE, config.getProfile());
        assertEquals(ValidationConfig.defaults().getProfile(), ValidationProfile.SHACL_CORE);
        assertTrue(ValidationConfig.strict().getStrictMode());

        MutableRdfGraph shapes = Rdf.parse("""
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix foaf: <http://xmlns.com/foaf/0.1/> .
            <https://example.org/Shape> a sh:NodeShape ;
              sh:targetClass foaf:Person ;
              sh:property [ sh:path foaf:name ; sh:minCount 1 ] .
            """, RdfFormat.TURTLE);
        MutableRdfGraph data = Rdf.parse(
            "@prefix foaf: <http://xmlns.com/foaf/0.1/> . <https://example.org/a> a foaf:Person ; foaf:name \"Alice\" .",
            RdfFormat.TURTLE
        );
        ValidationReport report = KastorJena.validate(data, shapes, config);
        assertTrue(report.isValid());
    }
}
