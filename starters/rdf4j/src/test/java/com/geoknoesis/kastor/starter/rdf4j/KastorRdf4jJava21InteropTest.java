// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.starter.rdf4j;

import com.geoknoesis.kastor.rdf.Iri;
import com.geoknoesis.kastor.rdf.MutableRdfGraph;
import com.geoknoesis.kastor.rdf.Rdf;
import com.geoknoesis.kastor.rdf.RdfFormat;
import com.geoknoesis.kastor.rdf.RdfJava;
import com.geoknoesis.kastor.rdf.RdfRepository;
import com.geoknoesis.kastor.rdf.RdfTriple;
import com.geoknoesis.kastor.rdf.vocab.FOAF;
import com.geoknoesis.kastor.rdf.vocab.RDF;
import com.geoknoesis.kastor.rdf.vocab.RDFS;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KastorRdf4jJava21InteropTest {

    @Test
    void rdf4jStarterSupportsAllFourSandboxedQueryFormsAndJavaStreams() {
        try (RdfRepository repo = KastorRdf4j.memory()) {
            Iri bob = RdfJava.iri("https://example.org/bob");
            RdfJava.transaction(repo, tx -> {
                RdfJava.addTriple(tx, bob, RDF.INSTANCE.getType(), FOAF.INSTANCE.getPerson());
                RdfJava.addTriple(tx, bob, FOAF.INSTANCE.getName(), RdfJava.literal("Bob"));
            });

            List<String> names = RdfJava.withSelectStream(
                repo,
                RdfJava.sandboxedSelectQuery("PREFIX foaf: <http://xmlns.com/foaf/0.1/> SELECT ?n WHERE { ?s foaf:name ?n }"),
                stream -> stream.map(row -> row.getString("n")).toList()
            );
            assertEquals(List.of("Bob"), names);

            assertTrue(repo.ask(RdfJava.sandboxedAskQuery(
                "PREFIX foaf: <http://xmlns.com/foaf/0.1/> ASK { <https://example.org/bob> foaf:name \"Bob\" }"
            )));

            List<RdfTriple> constructed = RdfJava.withConstructStream(
                repo,
                RdfJava.sandboxedConstructQuery(
                    "PREFIX foaf: <http://xmlns.com/foaf/0.1/> CONSTRUCT { ?s foaf:name ?n } WHERE { ?s foaf:name ?n }"
                ),
                stream -> stream.toList()
            );
            assertEquals(1, constructed.size());

            assertFalse(RdfJava.describe(repo, RdfJava.sandboxedDescribeQuery(
                "DESCRIBE <https://example.org/bob>"
            )).isEmpty());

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
    void rdf4jStarterInferencePersistenceAndShaclWorkFromJava(@TempDir Path tempDir) {
        try (RdfRepository inferred = KastorRdf4j.memoryWithRdfs()) {
            RdfJava.addTriple(inferred, RdfJava.iri("https://example.org/Cat"), RDFS.INSTANCE.getSubClassOf(), RdfJava.iri("https://example.org/Animal"));
            RdfJava.addTriple(inferred, RdfJava.iri("https://example.org/whiskers"), RDF.INSTANCE.getType(), RdfJava.iri("https://example.org/Cat"));
            assertTrue(inferred.ask(RdfJava.askQuery("ASK { <https://example.org/whiskers> a <https://example.org/Animal> }")));
        }

        Path storeDir = tempDir.resolve("java-native");
        try (RdfRepository persistent = KastorRdf4j.persistent(storeDir)) {
            RdfJava.transaction(persistent, tx -> {
                RdfJava.addTriple(tx, RdfJava.iri("https://example.org/s"), FOAF.INSTANCE.getName(), RdfJava.literal("NativePersisted"));
            });
        }
        try (RdfRepository reopened = KastorRdf4j.persistent(storeDir)) {
            assertEquals(Integer.valueOf(1), RdfJava.readTransactionResult(reopened, tx -> tx.getDefaultGraph().size()));
        }

        MutableRdfGraph shapes = Rdf.parse("""
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix foaf: <http://xmlns.com/foaf/0.1/> .
            <https://example.org/Shape> a sh:NodeShape ;
              sh:targetClass foaf:Person ;
              sh:property [ sh:path foaf:name ; sh:minCount 1 ] .
            """, RdfFormat.TURTLE);
        MutableRdfGraph invalid = Rdf.parse(
            "@prefix foaf: <http://xmlns.com/foaf/0.1/> . <https://example.org/a> a foaf:Person .",
            RdfFormat.TURTLE
        );
        assertFalse(KastorRdf4j.validate(invalid, shapes).isValid());
    }
}
