// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.examples.helloworld;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.geoknoesis.kastor.rdf.BindingSet;
import com.geoknoesis.kastor.rdf.Direction;
import com.geoknoesis.kastor.rdf.Literal;
import com.geoknoesis.kastor.rdf.MutableRdfGraph;
import com.geoknoesis.kastor.rdf.Rdf;
import com.geoknoesis.kastor.rdf.RdfFormat;
import com.geoknoesis.kastor.rdf.RdfJava;
import com.geoknoesis.kastor.rdf.RdfRepository;
import com.geoknoesis.kastor.rdf.RdfResource;
import com.geoknoesis.kastor.rdf.SandboxedSelectQuery;
import com.geoknoesis.kastor.rdf.SerializationOptions;
import com.geoknoesis.kastor.rdf.SparqlQueryResult;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Runnable Java 21 verification of the {@code RdfJava} quickstart:
 * graph & named-graph construction, Turtle/JSON-LD parse & serialize round-trip,
 * and trusted + sandboxed SPARQL query execution.
 */
class JavaQuickstartTest {
    private static final String RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";
    private static final String DCAT_DATASET = "http://www.w3.org/ns/dcat#Dataset";
    private static final String DCT_TITLE = "http://purl.org/dc/terms/title";
    private static final String EX_RECORDS = "urn:kastor:demo:recordCount";
    private static final String XSD_INTEGER = "http://www.w3.org/2001/XMLSchema#integer";

    @Test
    void buildsGraphsAndNamedGraphsWithRdfJava() {
        Rdf.RdfRepositoryBuilder builder = new Rdf.RdfRepositoryBuilder();
        builder.setProviderId("jena");
        builder.setVariantId("memory");

        try (RdfRepository repository = builder.build()) {
            RdfResource dataset = RdfJava.iri("urn:kastor:demo:dataset:hydrology");
            Literal title = RdfJava.langLiteral("Watershed Observations", "en", Direction.LTR);
            Literal count = RdfJava.literal("4200", XSD_INTEGER);
            String auditGraph = "urn:kastor:demo:graph:audit";

            RdfJava.transaction(repository, repo -> {
                RdfJava.addTriple(repo.editDefaultGraph(), dataset, RDF_TYPE, RdfJava.iri(DCAT_DATASET));
                RdfJava.addTriple(repo.editDefaultGraph(), dataset, DCT_TITLE, title);
                RdfJava.addTriple(repo.editDefaultGraph(), dataset, EX_RECORDS, count);

                RdfJava.createGraph(repo, auditGraph);
                RdfJava.addTriple(
                    RdfJava.editGraph(repo, auditGraph),
                    dataset,
                    "urn:kastor:demo:status",
                    RdfJava.literal("verified")
                );
            });

            assertEquals(3, repository.getDefaultGraph().size());
            assertEquals(1, RdfJava.find(repository.getDefaultGraph(), dataset, DCT_TITLE, title).size());
            assertTrue(RdfJava.hasGraph(repository, auditGraph));
            assertEquals(List.of(auditGraph), RdfJava.listGraphIris(repository));
            assertEquals(
                1,
                RdfJava.find(RdfJava.getGraph(repository, auditGraph), dataset, "urn:kastor:demo:status", null).size()
            );
        }
    }

    @Test
    void roundTripsTurtleAndJsonLd() {
        String inputTurtle = """
            @prefix dcat: <http://www.w3.org/ns/dcat#> .
            @prefix dcterms: <http://purl.org/dc/terms/> .
            <urn:kastor:demo:dataset:hydrology> a dcat:Dataset ;
                dcterms:title "Watershed Observations" .
            """;

        MutableRdfGraph parsed = Rdf.parse(inputTurtle, RdfFormat.TURTLE);
        assertEquals(2, parsed.size());

        SerializationOptions.Builder options = new SerializationOptions.Builder();
        options.prefix("dcat", "http://www.w3.org/ns/dcat#");
        options.prefix("dcterms", "http://purl.org/dc/terms/");
        options.setPrettyPrint(true);

        String serializedTurtle = RdfJava.serialize(parsed, RdfFormat.TURTLE, options.build());
        MutableRdfGraph reparsedTurtle = Rdf.parse(serializedTurtle, RdfFormat.TURTLE);
        assertEquals(2, reparsedTurtle.size());
        assertEquals(
            1,
            RdfJava.find(
                reparsedTurtle,
                RdfJava.iri("urn:kastor:demo:dataset:hydrology"),
                DCT_TITLE,
                RdfJava.literal("Watershed Observations")
            ).size()
        );

        String serializedJsonLd = RdfJava.serialize(parsed, RdfFormat.JSON_LD);
        MutableRdfGraph reparsedJsonLd = Rdf.parse(serializedJsonLd, RdfFormat.JSON_LD);
        assertEquals(2, reparsedJsonLd.size());
        assertEquals(
            1,
            RdfJava.find(
                reparsedJsonLd,
                RdfJava.iri("urn:kastor:demo:dataset:hydrology"),
                DCT_TITLE,
                RdfJava.literal("Watershed Observations")
            ).size()
        );
    }

    @Test
    void executesTrustedAndSandboxedSparqlQueries() {
        try (RdfRepository repository = Rdf.memory()) {
            RdfResource dataset = RdfJava.iri("urn:kastor:demo:dataset:hydrology");
            RdfJava.transaction(repository, repo -> {
                RdfJava.addTriple(repo.editDefaultGraph(), dataset, RDF_TYPE, RdfJava.iri(DCAT_DATASET));
                RdfJava.addTriple(repo.editDefaultGraph(), dataset, DCT_TITLE, RdfJava.literal("Watershed Observations"));
                RdfJava.addTriple(repo.editDefaultGraph(), dataset, EX_RECORDS, RdfJava.literal("4200", XSD_INTEGER));
            });

            RdfJava.readTransaction(repository, repo -> {
                assertTrue(repo.ask(RdfJava.askQuery(
                    "ASK { <urn:kastor:demo:dataset:hydrology> <http://purl.org/dc/terms/title> \"Watershed Observations\" }"
                )));

                SparqlQueryResult result = repo.select(RdfJava.selectQuery("""
                    PREFIX dcterms: <http://purl.org/dc/terms/>
                    SELECT ?title ?count WHERE {
                        ?ds dcterms:title ?title ;
                            <urn:kastor:demo:recordCount> ?count .
                    }
                    """));
                assertEquals(1, result.count());
                BindingSet first = result.first();
                assertNotNull(first);
                assertEquals("Watershed Observations", first.getString("title"));
                assertEquals(Integer.valueOf(4200), first.getInt("count"));
            });

            SandboxedSelectQuery safeQuery = RdfJava.sandboxedSelectQuery("""
                PREFIX dcterms: <http://purl.org/dc/terms/>
                SELECT ?title WHERE { ?target dcterms:title ?title }
                """);
            List<String> titles = RdfJava.withSelectStream(
                repository,
                safeQuery,
                Map.of("target", dataset),
                Duration.ofSeconds(5),
                stream -> stream.map(row -> row.getString("title")).toList()
            );
            assertEquals(List.of("Watershed Observations"), titles);

            assertTrue(repository.ask(RdfJava.sandboxedAskQuery(
                "ASK { <urn:kastor:demo:dataset:hydrology> <http://purl.org/dc/terms/title> \"Watershed Observations\" }"
            )));
            assertEquals(1, RdfJava.withConstructStream(
                repository,
                RdfJava.sandboxedConstructQuery(
                    "PREFIX dcterms: <http://purl.org/dc/terms/> CONSTRUCT { ?s dcterms:title ?t } WHERE { ?s dcterms:title ?t }"
                ),
                stream -> stream.toList()
            ).size());

            SandboxedSelectQuery unsafeFederation = RdfJava.sandboxedSelectQuery(
                "SELECT * WHERE { SERVICE <http://example.org/sparql> { ?s ?p ?o } }"
            );
            assertThrows(IllegalArgumentException.class, () -> repository.select(unsafeFederation));
            assertThrows(IllegalArgumentException.class, () -> repository.ask(RdfJava.sandboxedAskQuery(
                "ASK { SERVICE <http://example.org/sparql> { ?s ?p ?o } }"
            )));

            RdfJava.update(
                repository,
                "DELETE DATA { <urn:kastor:demo:dataset:hydrology> <urn:kastor:demo:recordCount> 4200 }"
            );
            assertFalse(repository.ask(RdfJava.askQuery(
                "ASK { <urn:kastor:demo:dataset:hydrology> <urn:kastor:demo:recordCount> ?c }"
            )));
        }
    }
}
