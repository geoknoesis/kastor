// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import kotlin.Unit;
import org.junit.jupiter.api.Test;

/**
 * The core entry points are usable from Java: this file must compile. {@code RdfException} is unchecked, so Java calls
 * them without a {@code catch} and can still catch each exception by type; {@code IOException} (stream, file and URL
 * loads) is checked and declared. The static calls compile because {@code Rdf} exposes {@code @JvmStatic} members
 * with {@code @JvmOverloads} defaults.
 */
class CoreJavaApiTest {
    private static final String TURTLE = "<http://example.org/s> <http://example.org/p> \"o\" .";

    @Test
    void entryPointsNeedNoCatchForRdfExceptions() {
        assertEquals(1, Rdf.parse(TURTLE).size());
        assertEquals(1, Rdf.parse(TURTLE, RdfFormat.TURTLE).size());
        try (RdfRepository repository = Rdf.memory()) {
            repository.transaction(repo -> Unit.INSTANCE);
            assertFalse(repository.select(new SandboxedSelectQuery("SELECT * WHERE { ?s ?p ?o }")).iterator().hasNext());
        }
        assertTrue(RuntimeException.class.isAssignableFrom(RdfException.class));
        assertTrue(RuntimeException.class.isAssignableFrom(RdfExtensionException.class));
    }

    @Test
    void parseIsStaticWithDefaultFormatAndFailuresAreCaughtByType() {
        try {
            assertEquals(1, Rdf.parse(TURTLE).size());
            Rdf.parse("<http://example.org/s> <http://example.org/p> .");
            fail("A malformed document must not parse");
        } catch (RdfFormatException e) {
            assertEquals(RdfErrorCode.FORMAT_PARSE_ERROR, e.getErrorCode());
        }
    }

    @Test
    void anUnknownFormatIsAnRdfException() {
        try {
            Rdf.parse(TURTLE, "no-such-format");
            fail("An unknown format must be rejected");
        } catch (RdfException e) {
            assertTrue(e instanceof RdfFormatException);
        }
    }

    @Test
    void streamParsingDeclaresBothRdfAndIoFailures() {
        try {
            ByteArrayInputStream input = new ByteArrayInputStream(TURTLE.getBytes(StandardCharsets.UTF_8));
            assertEquals(1, Rdf.parseFromInputStream(input, "TURTLE").size());
        } catch (RdfException | IOException e) {
            fail(e);
        }
    }

    @Test
    void aRefusedUrlIsCaughtByTypeWithoutNetworkAccess() {
        String url = "http://127.0.0.1:9/data.ttl";
        try {
            Rdf.parseFromUrl(url);
            fail("The default address policy must refuse loopback");
        } catch (RdfAddressRefusedException e) {
            assertEquals(url, e.getUrl());
        } catch (RdfException | IOException e) {
            fail(e);
        }
    }

    @Test
    void anAsyncUrlLoadCompletesWithTheSameException() throws InterruptedException {
        CompletableFuture<MutableRdfGraph> future = Rdf.parseFromUrlAsync("http://127.0.0.1:9/data.ttl");
        try {
            future.get();
            fail("The default address policy must refuse loopback");
        } catch (ExecutionException e) {
            assertTrue(e.getCause() instanceof RdfAddressRefusedException, String.valueOf(e.getCause()));
        }
    }

    @Test
    void urlLoadOptionsHaveJavaConstructorsAndWithers() {
        UrlLoadOptions https = new UrlLoadOptions(Collections.singleton("https"));
        assertEquals(UrlLoadOptions.DEFAULT_MAX_BYTES, https.getMaxBytes());
        assertSame(UrlAddressPolicy.PUBLIC_ADDRESSES, https.getAddressPolicy());
        UrlLoadOptions small = UrlLoadOptions.DEFAULT.withMaxBytes(1024L).withTotalTimeoutMillis(2_000L);
        assertEquals(1024L, small.getMaxBytes());
        assertEquals(2_000L, small.getTotalTimeoutMillis());
        assertEquals(UrlLoadOptions.DEFAULT.getAllowedSchemes(), small.getAllowedSchemes());
        UrlLoadOptions local = UrlLoadOptions.DEFAULT.withAddressPolicy(UrlAddressPolicy.ALLOW_ALL)
            .withRedirectPolicy(UrlRedirectPolicy.SAME_HOST)
            .withAllowedSchemes(Collections.singleton("file"))
            .withConnectTimeoutMillis(10)
            .withReadTimeoutMillis(20);
        assertEquals(UrlLoadOptions.ALLOW_ALL_ADDRESSES.getAddressPolicy(), local.getAddressPolicy());
        assertEquals(UrlRedirectPolicy.SAME_HOST, local.getRedirectPolicy());
        assertEquals(10, local.getConnectTimeoutMillis());
        assertEquals(20, local.getReadTimeoutMillis());
    }

    @Test
    void repositoryQueriesAndTransactionsDeclareRdfException() {
        try (RdfRepository repository = Rdf.memory()) {
            repository.transaction(repo -> Unit.INSTANCE);
            assertFalse(repository.select(new SandboxedSelectQuery("SELECT * WHERE { ?s ?p ?o }")).iterator().hasNext());
            repository.select(new SandboxedSelectQuery("SELECT * WHERE { ?s ?p"));
            fail("A malformed query must not run");
        } catch (RdfException e) {
            assertNotNull(e.getErrorCode());
        }
    }

    @Test
    void rdfJavaInteropCoversTermsGraphsUpdatesAndTransactions() {
        RdfResource subject = RdfJava.iri("http://example.org/alice");
        RdfResource blank = RdfJava.blankNode("b1");
        Literal name = RdfJava.literal("Alice");
        Literal age = RdfJava.literal("30", "http://www.w3.org/2001/XMLSchema#integer");
        Literal label = RdfJava.langLiteral("مرحبا", "ar", Direction.RTL);
        RdfTriple claim = RdfJava.triple(subject, "http://example.org/age", age);
        TripleTerm term = RdfJava.tripleTerm(claim);

        assertEquals("http://example.org/alice", RdfJava.iriValue(subject));
        assertEquals("b1", RdfJava.blankNodeId(blank));
        assertEquals("http://example.org/age", RdfJava.predicateIri(claim));
        assertEquals(claim, term.getTriple());
        assertEquals("ar", ((LangString) label).getLang());
        assertEquals(Direction.RTL, ((LangString) label).getDirection());

        String graphIri = "http://example.org/g1";
        try (RdfRepository repository = Rdf.memory()) {
            RdfJava.transaction(repository, repo -> {
                RdfJava.addTriple(repo.editDefaultGraph(), subject, "http://example.org/name", name);
                RdfJava.addTriple(repo.editDefaultGraph(), blank, "http://www.w3.org/1999/02/22-rdf-syntax-ns#reifies", term);
                RdfJava.createGraph(repo, graphIri);
                RdfJava.addTriple(RdfJava.editGraph(repo, graphIri), "http://example.org/bob", "http://example.org/label", label);
            });

            assertTrue(RdfJava.hasGraph(repository, graphIri));
            assertEquals(Collections.singletonList(graphIri), RdfJava.listGraphIris(repository));
            assertEquals(1, RdfJava.find(repository.getDefaultGraph(), subject, "http://example.org/name", null).size());
            assertEquals(1, RdfJava.find(RdfJava.getGraph(repository, graphIri), null, "http://example.org/label", label).size());

            RdfJava.readTransaction(repository, repo -> {
                assertTrue(repo.ask(RdfJava.askQuery("ASK { <http://example.org/alice> <http://example.org/name> \"Alice\" }")));
                assertEquals(1, repo.select(RdfJava.selectQuery("SELECT ?o WHERE { <http://example.org/alice> <http://example.org/name> ?o }")).count());
                assertFalse(RdfJava.construct(repo, RdfJava.constructQuery("CONSTRUCT { ?s ?p ?o } WHERE { ?s ?p ?o }")).isEmpty());
                assertFalse(RdfJava.describe(repo, RdfJava.describeQuery("DESCRIBE <http://example.org/alice>")).isEmpty());
                assertTrue(RdfJava.withDescribeStream(repo, RdfJava.describeQuery("DESCRIBE <http://example.org/alice>"), s -> s.count()) >= 1L);
            });
            assertEquals(Integer.valueOf(2), RdfJava.readTransactionResult(repository, repo -> repo.getDefaultGraph().size()));
            assertEquals(Integer.valueOf(2), RdfJava.transactionResult(repository, repo -> repo.getDefaultGraph().size()));

            RdfJava.update(repository, "INSERT DATA { <http://example.org/alice> <http://example.org/age> 30 }");
            assertEquals(1, RdfJava.find(repository.getDefaultGraph(), subject, "http://example.org/age", age).size());

            assertTrue(RdfJava.removeGraph(repository, graphIri));
            assertFalse(RdfJava.hasGraph(repository, graphIri));
        }

        String skolem = "urn:kastor:skolem:0123456789abcdef0123456789abcdef:b_1";
        assertEquals("b_1", RdfJava.blankNodeIdOfSkolemGraph(skolem));
    }
}
