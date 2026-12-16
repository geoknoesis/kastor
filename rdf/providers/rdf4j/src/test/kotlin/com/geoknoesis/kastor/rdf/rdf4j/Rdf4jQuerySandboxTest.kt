// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdf4j

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.LiteralValidation
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfConfig
import com.geoknoesis.kastor.rdf.RdfFormat
import com.geoknoesis.kastor.rdf.RdfQueryException
import com.geoknoesis.kastor.rdf.RdfRepository
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.SandboxedAskQuery
import com.geoknoesis.kastor.rdf.SandboxedConstructQuery
import com.geoknoesis.kastor.rdf.SandboxedDescribeQuery
import com.geoknoesis.kastor.rdf.SandboxedSelectQuery
import com.geoknoesis.kastor.rdf.SparqlAskQuery
import com.geoknoesis.kastor.rdf.SparqlConstructQuery
import com.geoknoesis.kastor.rdf.SparqlDescribeQuery
import com.geoknoesis.kastor.rdf.SparqlSelectQuery
import com.geoknoesis.kastor.rdf.sparql.internal.SandboxLimitException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.Duration

/**
 * A [SandboxedSelectQuery] is parsed by RDF4J's own SPARQL parser before it is prepared, and refused with
 * [IllegalArgumentException] when it contains SERVICE anywhere, so no request is sent. The unreachable endpoint
 * 127.0.0.1:1 would fail differently if a query were evaluated.
 */
class Rdf4jQuerySandboxTest {

    private val repository: RdfRepository = Rdf4jProvider().createRepository("memory", RdfConfig()).apply {
        editDefaultGraph().addTriples(Rdf.parse("<urn:a> <urn:p> 1 .", RdfFormat.TURTLE).getTriples())
    }

    @AfterEach fun close() = repository.close()

    private fun bound(sparql: String) =
        repository.withSelectRows(SandboxedSelectQuery(sparql), emptyMap(), Duration.ofSeconds(10)) { it.toList() }

    private fun plain(sparql: String) = repository.withSelectRows(SandboxedSelectQuery(sparql)) { it.toList() }

    @ParameterizedTest
    @ValueSource(strings = [
        "SELECT * WHERE { SERVICE <http://127.0.0.1:1/s> { ?a ?p ?o } }",
        "SELECT * WHERE { SERVICE SILENT <http://127.0.0.1:1/s> { ?a ?p ?o } }",
        "SELECT * WHERE { ?a ?p ?o OPTIONAL { SERVICE <http://127.0.0.1:1/s> { ?a ?q ?r } } }",
        "SELECT * WHERE { ?a ?p ?o FILTER EXISTS { SERVICE <http://127.0.0.1:1/s> { ?a ?q ?r } } }",
        "SELECT * WHERE { ?a ?p ?o BIND (NOT EXISTS { SERVICE <http://127.0.0.1:1/s> { ?a ?q ?r } } AS ?x) }",
        "SELECT * WHERE { { SELECT ?a WHERE { SERVICE <http://127.0.0.1:1/s> { ?a ?p ?o } } } }",
        // Escapes are decoded by RDF4J's parser itself, so the check sees what is prepared.
        "SELECT * WHERE { # x\\u000A SERVICE <http://127.0.0.1:1/s> { ?a ?p ?o } }",
    ])
    fun `service is refused before evaluation`(sparql: String) {
        assertThrows(IllegalArgumentException::class.java) { bound(sparql) }
        assertThrows(IllegalArgumentException::class.java) { plain(sparql) }
    }

    /**
     * RDF4J resolves a call of an IRI that its global `CustomAggregateFunctionRegistry` holds as an aggregate (filled
     * by `ServiceLoader`; RDF4J registers its own `stdev` and `variance` there) and runs whatever was registered. As on
     * Jena, a sandboxed query may use no custom aggregate: it is refused before evaluation, wherever it occurs.
     */
    @ParameterizedTest
    @ValueSource(strings = [
        "SELECT (<http://rdf4j.org/aggregate#stdev>(?o) AS ?x) WHERE { ?a ?p ?o }",
        "SELECT ?a WHERE { ?a ?p ?o } GROUP BY ?a HAVING (<http://rdf4j.org/aggregate#stdev>(?o) >= 0)",
        "SELECT * WHERE { { SELECT (<http://rdf4j.org/aggregate#variance>(?o) AS ?x) WHERE { ?a ?p ?o } } }",
        "SELECT ?a WHERE { ?a ?p ?o FILTER EXISTS { SELECT (<http://rdf4j.org/aggregate#stdev>(?q) AS ?x) WHERE { ?b ?r ?q } } }",
    ])
    fun `custom aggregates are refused before evaluation`(sparql: String) {
        assertThrows(IllegalArgumentException::class.java) { bound(sparql) }
        assertThrows(IllegalArgumentException::class.java) { plain(sparql) }
        // Outside the sandbox the aggregate runs: the check is what refuses it.
        repository.withSelectRows(com.geoknoesis.kastor.rdf.SparqlSelectQuery(sparql)) { it.toList() }
    }

    @Test
    fun `an ordinary sandboxed query is evaluated`() {
        assertEquals(1, bound("SELECT ?o WHERE { <urn:a> <urn:p> ?o }").size)
        assertEquals(1, plain("SELECT ?o WHERE { <urn:a> <urn:p> ?o }").size)
    }

    @Test
    fun `GROUP_CONCAT with a huge separator is bounded by sandbox limits`() {
        val separator = "x".repeat(100_000)
        val values = (1..200).joinToString(" ") { "\"$it\"" }
        val sparql = "SELECT (GROUP_CONCAT(?x; SEPARATOR=\"$separator\") AS ?out) WHERE { VALUES ?x { $values } }"
        for (run in listOf({ bound(sparql) }, { plain(sparql) })) {
            val error = assertThrows(RdfQueryException::class.java) { run() }
            assertTrue(
                generateSequence<Throwable>(error) { it.cause }.any { it is SandboxLimitException },
                "expected SandboxLimitException in cause chain, got: $error",
            )
        }
    }

    @Test
    fun `huge numeric literals fail closed in sandboxed queries and fail parse in regular queries`() {
        val huge = "9".repeat(LiteralValidation.MAX_NUMERIC_LEXICAL_LENGTH + 1)
        val sandboxedSparql = "SELECT ?o WHERE { <urn:a> <urn:p> ?o FILTER($huge + 1 > 0) }"
        for (run in listOf({ bound(sandboxedSparql) }, { plain(sandboxedSparql) })) {
            val error = assertThrows(RdfQueryException::class.java) { run() }
            assertTrue(
                generateSequence<Throwable>(error) { it.cause }.any { it is SandboxLimitException },
                "expected SandboxLimitException in cause chain, got: $error",
            )
        }
        // Regular SELECT/ASK/CONSTRUCT/DESCRIBE reject huge numeric literals too.
        for (run in listOf(
            { repository.select(SparqlSelectQuery("SELECT * WHERE { ?s ?p $huge }")) },
            { repository.ask(SparqlAskQuery("ASK { ?s ?p $huge }")) },
            { repository.construct(SparqlConstructQuery("CONSTRUCT { ?s ?p $huge } WHERE { ?s ?p ?o }")) },
            { repository.describe(SparqlDescribeQuery("DESCRIBE ?s WHERE { ?s ?p $huge }")) },
        )) {
            val error = assertThrows(RdfQueryException::class.java) { run() }
            assertTrue(error.message.orEmpty().contains("${LiteralValidation.MAX_NUMERIC_LEXICAL_LENGTH}"), error.message)
        }
        // Plain long digit string literal is still allowed.
        val bigString = "9".repeat(40_000)
        val rows = plain("SELECT (STRLEN(\"$bigString\") AS ?n) WHERE {}")
        assertEquals("40000", rows.single().getString("n"))
    }

    @Test
    fun `allowlisted SERVICE passes static check while unallowlisted SERVICE and variable SERVICE remain blocked`() {
        val allowed = "https://sparql.example.org/allowed"
        val evil = "https://sparql.example.org/evil"

        val parsedAllowed = org.eclipse.rdf4j.query.parser.sparql.SPARQLParser().parseQuery(
            "SELECT ?x WHERE { SERVICE SILENT <$allowed> { ?x <urn:p> ?o } }",
            null,
        )
        Rdf4jQuerySandbox.check(parsedAllowed, setOf(allowed))

        assertThrows(IllegalArgumentException::class.java) {
            repository.select(
                SandboxedSelectQuery.withAllowedServiceEndpoints(
                    "SELECT ?x WHERE { SERVICE <$evil> { ?x <urn:p> ?o } }",
                    setOf(allowed),
                ),
            )
        }

        assertThrows(IllegalArgumentException::class.java) {
            repository.select(
                SandboxedSelectQuery.withAllowedServiceEndpoints(
                    "SELECT ?x WHERE { BIND(<$allowed> AS ?ep) SERVICE ?ep { ?x <urn:p> ?o } }",
                    setOf(allowed),
                ),
            )
        }
    }

    @Test
    fun `sandboxed ASK, CONSTRUCT, and DESCRIBE enforce SERVICE refusal uniformly`() {
        repository.editDefaultGraph().addTriple(RdfTriple(Iri("urn:sbx"), Iri("urn:sandboxCheck"), Literal("ok")))

        assertTrue(repository.ask(SandboxedAskQuery("ASK { <urn:sbx> <urn:sandboxCheck> \"ok\" }")))
        assertEquals(
            1,
            repository.construct(SandboxedConstructQuery("CONSTRUCT { ?s <urn:out> ?o } WHERE { ?s <urn:sandboxCheck> ?o }")).toList().size,
        )
        assertTrue(
            repository.describe(SandboxedDescribeQuery("DESCRIBE ?s WHERE { ?s <urn:sandboxCheck> ?o }")).toList().isNotEmpty(),
        )

        assertThrows(IllegalArgumentException::class.java) {
            repository.ask(SandboxedAskQuery("ASK { SERVICE <http://evil.invalid/sparql> { ?s ?p ?o } }"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.construct(SandboxedConstructQuery("CONSTRUCT { ?s ?p ?o } WHERE { SERVICE <http://evil.invalid/sparql> { ?s ?p ?o } }")).toList()
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.describe(SandboxedDescribeQuery("DESCRIBE ?s WHERE { SERVICE <http://evil.invalid/sparql> { ?s ?p ?o } }")).toList()
        }
    }
}
