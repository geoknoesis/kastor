// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.jena

import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.LiteralValidation
import com.geoknoesis.kastor.rdf.RdfConfig
import com.geoknoesis.kastor.rdf.RdfQueryException
import com.geoknoesis.kastor.rdf.RdfRepository
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfFormat
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.SandboxedAskQuery
import com.geoknoesis.kastor.rdf.SandboxedConstructQuery
import com.geoknoesis.kastor.rdf.SandboxedDescribeQuery
import com.geoknoesis.kastor.rdf.SandboxedSelectQuery
import com.geoknoesis.kastor.rdf.SparqlSelectQuery
import com.geoknoesis.kastor.rdf.sparql.internal.SandboxLimitException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Timeout
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.SparqlFunctionLibrary
import com.geoknoesis.kastor.rdf.TrueLiteral
import com.geoknoesis.kastor.rdf.TypedLiteral
import com.geoknoesis.kastor.rdf.vocab.XSD
import org.apache.jena.query.QueryExecution
import org.apache.jena.query.QueryFactory
import org.apache.jena.query.Syntax
import org.apache.jena.sparql.expr.NodeValue
import org.apache.jena.sparql.expr.aggregate.Accumulator
import org.apache.jena.sparql.expr.aggregate.AggregateRegistry
import org.apache.jena.sparql.function.FunctionBase1
import org.apache.jena.sparql.function.FunctionRegistry
import java.time.Duration

/**
 * A [SandboxedSelectQuery] is checked on Jena's own algebra before evaluation: SERVICE, ARQ's `CALL`, `java:` and
 * Jena (`afn:` / `apf:`) functions or property functions and custom aggregates are refused with
 * [IllegalArgumentException] wherever they occur, so no request is sent and no class is loaded. The unreachable
 * endpoint 127.0.0.1:1 would fail differently if a query were evaluated. At run time only standard and custom
 * functions are found ([RunTimeRegistries]).
 */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class JenaQuerySandboxTest {

    private val repository: RdfRepository = JenaProvider().createRepository("memory", RdfConfig()).apply {
        editDefaultGraph().addTriples(Rdf.parse("<urn:a> <urn:p> 1 .", RdfFormat.TURTLE).getTriples())
    }

    @AfterEach fun close() = repository.close()

    private fun bound(sparql: String) =
        repository.withSelectRows(SandboxedSelectQuery(sparql), emptyMap(), Duration.ofSeconds(10)) { it.toList() }

    private fun plain(sparql: String) = repository.withSelectRows(SandboxedSelectQuery(sparql)) { it.toList() }

    @ParameterizedTest
    @ValueSource(strings = [
        "SELECT * WHERE { SERVICE <http://127.0.0.1:1/s> { ?s ?p ?o } }",
        "SELECT * WHERE { SERVICE SILENT <http://127.0.0.1:1/s> { ?s ?p ?o } }",
        "SELECT * WHERE { ?s ?p ?o OPTIONAL { SERVICE <http://127.0.0.1:1/s> { ?s ?q ?r } } }",
        "SELECT * WHERE { ?s ?p ?o FILTER EXISTS { SERVICE <http://127.0.0.1:1/s> { ?s ?q ?r } } }",
        "SELECT * WHERE { ?s ?p ?o BIND (NOT EXISTS { SERVICE <http://127.0.0.1:1/s> { ?s ?q ?r } } AS ?x) }",
        "SELECT * WHERE { { SELECT ?s WHERE { SERVICE <http://127.0.0.1:1/s> { ?s ?p ?o } } } }",
        "SELECT * WHERE { BIND (<http://127.0.0.1:1/s> AS ?e) SERVICE ?e { ?s ?p ?o } }",
        "SELECT * WHERE { ?s ?p ?o FILTER (<java:org.example.F>(?o)) }",
        "SELECT * WHERE { ?s ?p ?o BIND (<java:org.example.F>(?o) AS ?x) }",
        "SELECT (<java:org.example.F>(?o) AS ?x) WHERE { ?s ?p ?o }",
        "SELECT * WHERE { ?s ?p ?o } ORDER BY <java:org.example.F>(?o)",
        "SELECT (SUM(<java:org.example.F>(?o)) AS ?x) WHERE { ?s ?p ?o }",
        "SELECT ?s WHERE { ?s ?p ?o } GROUP BY ?s HAVING (<java:org.example.F>(?s))",
        "SELECT * WHERE { ?s <java:org.example.P> ?o }",
        "SELECT ?g WHERE { ?s ?p ?o } GROUP BY (<java:org.example.F>(?s) AS ?g)",
        "SELECT (COUNT(DISTINCT <java:org.example.F>(?o)) AS ?x) WHERE { ?s ?p ?o }",
        "SELECT * WHERE { ?s ?p ?o OPTIONAL { ?s ?q ?r FILTER (<java:org.example.F>(?r)) } }",
        "SELECT * WHERE { { SELECT ?s WHERE { ?s ?p ?o } ORDER BY <java:org.example.F>(?o) LIMIT 1 } }",
    ])
    fun `service and java code are refused before evaluation`(sparql: String) {
        assertThrows(IllegalArgumentException::class.java) { bound(sparql) }
        assertThrows(IllegalArgumentException::class.java) { plain(sparql) }
    }

    @ParameterizedTest
    @ValueSource(strings = [
        "SELECT * WHERE { ?s ?p ?o FILTER (<http://jena.apache.org/ARQ/function#wait>(2147483647)) }",
        "SELECT * WHERE { ?s ?p ?o BIND (<http://jena.apache.org/ARQ/function#print>(?o) AS ?x) }",
        "SELECT (<http://jena.apache.org/ARQ/function#context>(\"x\") AS ?x) WHERE { ?s ?p ?o }",
        "SELECT * WHERE { ?s ?p ?o FILTER (<http://jena.hpl.hp.com/ARQ/function#wait>(1)) }",
        "SELECT * WHERE { ?s ?p ?o } ORDER BY <http://jena.apache.org/ARQ/function#wait>(1)",
        "SELECT * WHERE { <urn:a> <http://jena.apache.org/ARQ/property#splitIRI> (?ns ?local) }",
        "SELECT * WHERE { <urn:a> <http://jena.hpl.hp.com/ARQ/property#splitIRI> (?ns ?local) }",
    ])
    fun `jena extension functions and property functions are refused before evaluation`(sparql: String) {
        assertThrows(IllegalArgumentException::class.java) { bound(sparql) }
        assertThrows(IllegalArgumentException::class.java) { plain(sparql) }
    }

    @ParameterizedTest
    @ValueSource(strings = [
        "SELECT ?x WHERE { <urn:a> <urn:p> ?o BIND (CALL(<http://www.w3.org/2005/xpath-functions#upper-case>, \"a\") AS ?x) }",
        "SELECT ?x WHERE { <urn:a> <urn:p> ?o BIND (CALL(IRI(CONCAT(\"http://jena.apache.org/ARQ/\", \"function#wait\")), 60000) AS ?x) }",
        "SELECT ?x WHERE { <urn:a> <urn:p> ?o FILTER (CALL(IRI(STR(?o)))) }",
    ])
    fun `CALL, which computes a function IRI at run time, is refused`(sparql: String) {
        assertThrows(IllegalArgumentException::class.java) { bound(sparql) }
        assertThrows(IllegalArgumentException::class.java) { plain(sparql) }
        // The same text is a valid query outside the sandbox.
        repository.withSelectRows(SparqlSelectQuery(sparql.replace("60000", "1"))) { it.toList() }
    }

    /**
     * Jena runs `http://jena.apache.org/ARQ/<language>Function#name` as a script function without asking any
     * registry. A sandboxed query that names one is refused before evaluation, with the same error whether
     * `jena:scripting` is on or off (before, it failed at run time with Jena's `ScriptDenyException` when off, and
     * reached the script engine when on).
     */
    @ParameterizedTest
    @ValueSource(strings = ["false", "true"])
    fun `script functions are refused whether scripting is on or off`(scripting: String) {
        val previous = System.getProperty(org.apache.jena.query.ARQ.systemPropertyScripting)
        System.setProperty(org.apache.jena.query.ARQ.systemPropertyScripting, scripting)
        try {
            for (iri in listOf("http://jena.apache.org/ARQ/jsFunction#f", "http://jena.apache.org/ARQ/pythonFunction#f")) {
                for (sparql in listOf(
                    "SELECT ?x WHERE { BIND (<$iri>(1) AS ?x) }",
                    "SELECT * WHERE { ?s ?p ?o FILTER (<$iri>(?o)) }",
                )) {
                    val error = assertThrows(IllegalArgumentException::class.java) { bound(sparql) }
                    assertTrue(error.message!!.contains(iri), error.message)
                    assertThrows(IllegalArgumentException::class.java) { plain(sparql) }
                }
            }
        } finally {
            if (previous == null) System.clearProperty(org.apache.jena.query.ARQ.systemPropertyScripting)
            else System.setProperty(org.apache.jena.query.ARQ.systemPropertyScripting, previous)
        }
    }

    /** ARQ's path extensions run without checking the timeout; standard SPARQL has none of them. */
    @ParameterizedTest
    @ValueSource(strings = [
        "SELECT * WHERE { <urn:a> <urn:p>{1000000} ?o }",
        "SELECT * WHERE { <urn:a> <urn:p>{0,100000000} ?o }",
        "SELECT * WHERE { <urn:a> (^<urn:p>/<urn:p>{2,})* ?o }",
        "SELECT * WHERE { <urn:a> distinct(<urn:p>*) ?o }",
        "SELECT * WHERE { <urn:a> ?q ?r FILTER EXISTS { ?r multi(<urn:p>+) ?o } }",
    ])
    fun `ARQ path extensions are refused`(sparql: String) {
        assertThrows(IllegalArgumentException::class.java) { bound(sparql) }
        assertThrows(IllegalArgumentException::class.java) { plain(sparql) }
    }

    @Test
    fun `standard property paths still evaluate`() {
        assertEquals(2, bound("SELECT * WHERE { <urn:a> (<urn:p>|^<urn:p>)+ ?o }").size)
        assertEquals(2, bound("SELECT * WHERE { <urn:a> <urn:p>* ?o }").size)
    }

    @Test
    fun `fn apply, which calls a function by a computed IRI, is refused`() {
        val sparql = "SELECT ?x WHERE { BIND (<http://www.w3.org/2005/xpath-functions#apply>(<http://www.w3.org/2005/xpath-functions/math#pow>, 7, 3000000) AS ?x) }"
        assertThrows(IllegalArgumentException::class.java) { bound(sparql) }
        assertThrows(IllegalArgumentException::class.java) { plain(sparql) }
    }

    @Test
    fun `a custom aggregate is refused`() {
        val iri = "urn:kastor:test:aggregate:" + java.util.UUID.randomUUID()
        AggregateRegistry.register(iri, { _, _ ->
            object : Accumulator {
                override fun accumulate(binding: org.apache.jena.sparql.engine.binding.Binding, env: org.apache.jena.sparql.function.FunctionEnv) {}
                override fun getValue(): NodeValue = NodeValue.nvZERO
            }
        }, NodeValue.nvZERO.asNode())
        val sparql = "SELECT (<$iri>(?o) AS ?x) WHERE { ?s ?p ?o }"
        // Outside the sandbox the aggregate runs: the check is what refuses it.
        assertEquals(1, repository.withSelectRows(SparqlSelectQuery(sparql)) { it.toList() }.size)
        try {
            assertThrows(IllegalArgumentException::class.java) { bound(sparql) }
        } finally {
            AggregateRegistry.unregister(iri)
        }
    }

    @Test
    fun `standard functions still evaluate in the sandbox`() {
        val sparql = """
            PREFIX xsd: <http://www.w3.org/2001/XMLSchema#>
            PREFIX fn: <http://www.w3.org/2005/xpath-functions#>
            PREFIX math: <http://www.w3.org/2005/xpath-functions/math#>
            SELECT ?i ?u ?pi ?len WHERE {
              <urn:a> <urn:p> ?o
              BIND (xsd:integer("7") AS ?i) BIND (fn:upper-case("ab") AS ?u) BIND (math:pi() > 3 AS ?pi)
              BIND (STRLEN(CONCAT("a", STR(?o))) AS ?len)
            }
        """.trimIndent()
        val row = bound(sparql).single()
        assertEquals(TypedLiteral("7", XSD.integer), row.get("i"))
        assertEquals(TypedLiteral("AB", XSD.string), row.get("u"))
        assertEquals(TrueLiteral, row.get("pi"))
        assertEquals(TypedLiteral("2", XSD.integer), row.get("len"))
    }

    @Test
    fun `rdfs member is matched as data, not run as a property function`() {
        repository.editDefaultGraph().addTriples(Rdf.parse(
            "<urn:bag> <http://www.w3.org/1999/02/22-rdf-syntax-ns#_1> <urn:x> . " +
                "<urn:set> <http://www.w3.org/2000/01/rdf-schema#member> <urn:y> .",
            RdfFormat.TURTLE,
        ).getTriples())
        val sparql = "SELECT ?c ?m WHERE { ?c <http://www.w3.org/2000/01/rdf-schema#member> ?m }"
        assertEquals(listOf(Iri("urn:y")), plain(sparql).map { it.get("m") })
    }

    /**
     * The run-time registries alone, on queries that the static check would refuse (`CALL`): whatever function
     * IRI the query computes, only standard and custom functions are found, nothing is loaded and nothing is
     * registered globally.
     */
    @Nested
    inner class RunTimeRegistries {
        private val dataset = org.apache.jena.query.DatasetFactory.create().apply {
            defaultModel.add(defaultModel.createResource("urn:a"), defaultModel.createProperty("urn:p"), "1")
        }

        private fun restricted(sparql: String): List<org.apache.jena.rdf.model.RDFNode?> {
            val query = QueryFactory.create(sparql, Syntax.syntaxARQ)
            val builder = JenaQuerySandbox.restrict(
                QueryExecution.dataset(dataset).query(query), SparqlFunctionLibrary.EMPTY, 0, Long.MAX_VALUE, System::nanoTime,
            )
            // The full sandbox refuses CALL while it plans the query, as the static check does before.
            assertThrows(IllegalArgumentException::class.java) { builder.build().use { it.execSelect().forEachRemaining { } } }
            // The registries alone: Jena's standard optimizer in place of the bounds.
            builder.set(org.apache.jena.sparql.ARQConstants.sysOptimizerFactory, org.apache.jena.sparql.algebra.optimize.Optimize.stdOptimizationFactory)
            return builder.build().use { exec -> exec.execSelect().asSequence().map { it.get("x") }.toList() }
        }

        private fun called(iri: String, argument: String = "?o") =
            "SELECT ?x WHERE { <urn:a> <urn:p> ?o BIND (CALL(IRI(CONCAT(${split(iri)})), $argument) AS ?x) }"

        /** [iri] as two string literals, so no constant IRI appears in the query. */
        private fun split(iri: String) = "\"${iri.substring(0, 5)}\", \"${iri.substring(5)}\""

        @Test
        fun `a computed java IRI cannot load a class`() {
            val probe = "java:" + SandboxProbeFunction::class.java.name
            val before = SandboxProbeFunction.instances.get()
            assertEquals(listOf(null), restricted(called(probe)))
            assertEquals(before, SandboxProbeFunction.instances.get())
            // The same query outside the sandbox does load the class: the probe would detect a regression.
            QueryExecution.dataset(dataset).query(QueryFactory.create(called(probe), Syntax.syntaxARQ)).build()
                .use { it.execSelect().forEachRemaining { } }
            assertTrue(SandboxProbeFunction.instances.get() > before)
        }

        @Test
        fun `a computed afn wait does not run, so the query ends at once`() {
            val wait = "http://jena.apache.org/ARQ/function#wait"
            val registered = FunctionRegistry.get().isRegistered(wait)
            val started = System.nanoTime()
            assertEquals(listOf(null), restricted(called(wait, "60000")))
            assertTrue(Duration.ofNanos(System.nanoTime() - started) < Duration.ofSeconds(30), "afn:wait ran")
            assertEquals(registered, FunctionRegistry.get().isRegistered(wait), "the sandbox registered afn:wait globally")
        }

        @Test
        fun `jena extensions and globally registered functions are not found`() {
            val global = "urn:kastor:test:global:" + java.util.UUID.randomUUID()
            FunctionRegistry.get().put(global) { _ -> Identity() }
            try {
                assertEquals(listOf(null), restricted(called(global)))
                assertEquals(listOf(null), restricted(called("http://jena.apache.org/ARQ/function#print")))
                assertEquals(listOf(null), restricted(called("http://jena.apache.org/ARQ/function#localname", "<urn:a>")))
            } finally {
                FunctionRegistry.get().remove(global)
            }
        }

        @Test
        fun `computed standard functions are found`() {
            assertEquals("A", restricted(called("http://www.w3.org/2005/xpath-functions#upper-case", "\"a\"")).single()?.asLiteral()?.string)
            assertEquals(7, restricted(called("http://www.w3.org/2001/XMLSchema#integer", "\"7\"")).single()?.asLiteral()?.int)
        }
    }

    private class Identity : FunctionBase1() {
        override fun exec(v: NodeValue): NodeValue = v
    }

    @Test
    fun `an ordinary sandboxed query is evaluated`() {
        assertEquals(1, bound("SELECT ?o WHERE { <urn:a> <urn:p> ?o }").size)
        // A java: IRI as data, rather than as a function or property function, is harmless.
        assertEquals(1, plain("SELECT ?o WHERE { <urn:a> <urn:p> ?o BIND (<java:org.example.F> AS ?iri) }").size)
    }

    @Test
    fun `huge numeric literals fail closed with SandboxLimitException in sandboxed queries while plain long digit strings pass`() {
        val huge = "9".repeat(LiteralValidation.MAX_NUMERIC_LEXICAL_LENGTH + 1)
        val sparql = "SELECT ?o WHERE { <urn:a> <urn:p> ?o FILTER($huge + 1 > 0) }"
        for (run in listOf({ bound(sparql) }, { plain(sparql) })) {
            val error = assertThrows(RdfQueryException::class.java) { run() }
            assertTrue(
                generateSequence<Throwable>(error) { it.cause }.any { it is SandboxLimitException },
                "expected SandboxLimitException in cause chain, got: $error",
            )
        }
        val bigString = "9".repeat(40_000)
        val rows = plain("SELECT (STRLEN(\"$bigString\") AS ?n) WHERE {}")
        assertEquals("40000", rows.single().getString("n"))
    }

    @Test
    fun `allowlisted SERVICE passes static check while unallowlisted SERVICE and java functions remain blocked`() {
        val allowed = "https://sparql.example.org/allowed"
        val evil = "https://sparql.example.org/evil"

        // Static check permits concrete allowlisted SERVICE
        JenaQuerySandbox.parseChecked(
            "SELECT ?x WHERE { SERVICE SILENT <$allowed> { ?x <urn:p> ?o } }",
            setOf(allowed),
        )

        // Unallowlisted SERVICE is still refused even when another endpoint is allowlisted
        assertThrows(IllegalArgumentException::class.java) {
            repository.select(
                SandboxedSelectQuery.withAllowedServiceEndpoints(
                    "SELECT ?x WHERE { SERVICE <$evil> { ?x <urn:p> ?o } }",
                    setOf(allowed),
                ),
            )
        }

        // Variable SERVICE is still refused even when endpoints are allowlisted
        assertThrows(IllegalArgumentException::class.java) {
            repository.select(
                SandboxedSelectQuery.withAllowedServiceEndpoints(
                    "SELECT ?x WHERE { BIND(<$allowed> AS ?ep) SERVICE ?ep { ?x <urn:p> ?o } }",
                    setOf(allowed),
                ),
            )
        }

        // java: extension function alongside allowlisted SERVICE is STILL blocked by the sandbox!
        val probe = "java:" + SandboxProbeFunction::class.java.name
        assertThrows(IllegalArgumentException::class.java) {
            repository.select(
                SandboxedSelectQuery.withAllowedServiceEndpoints(
                    "SELECT ?x WHERE { SERVICE SILENT <$allowed> { ?x <urn:p> ?o } BIND(<$probe>(?x) AS ?y) }",
                    setOf(allowed),
                ),
            )
        }
    }

    @Test
    fun `sandboxed ASK, CONSTRUCT, and DESCRIBE enforce SERVICE and java function blocks uniformly`() {
        repository.editDefaultGraph().addTriple(RdfTriple(Iri("urn:sbx"), Iri("urn:sandboxCheck"), Literal("ok")))
        val probe = "java:" + SandboxProbeFunction::class.java.name

        assertTrue(repository.ask(SandboxedAskQuery("ASK { <urn:sbx> <urn:sandboxCheck> \"ok\" }")))
        assertEquals(
            1,
            repository.construct(SandboxedConstructQuery("CONSTRUCT { ?s <urn:out> ?o } WHERE { ?s <urn:sandboxCheck> ?o }")).toList().size,
        )
        assertTrue(
            repository.describe(SandboxedDescribeQuery("DESCRIBE ?s WHERE { ?s <urn:sandboxCheck> ?o }")).toList().isNotEmpty(),
        )

        // Unallowlisted SERVICE refused on ASK, CONSTRUCT, and DESCRIBE
        assertThrows(IllegalArgumentException::class.java) {
            repository.ask(SandboxedAskQuery("ASK { SERVICE <http://evil.invalid/sparql> { ?s ?p ?o } }"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.construct(SandboxedConstructQuery("CONSTRUCT { ?s ?p ?o } WHERE { SERVICE <http://evil.invalid/sparql> { ?s ?p ?o } }")).toList()
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.describe(SandboxedDescribeQuery("DESCRIBE ?s WHERE { SERVICE <http://evil.invalid/sparql> { ?s ?p ?o } }")).toList()
        }

        // java: extension function refused on ASK, CONSTRUCT, and DESCRIBE
        assertThrows(IllegalArgumentException::class.java) {
            repository.ask(SandboxedAskQuery("ASK { <urn:a> <urn:p> ?o FILTER(<$probe>(?o) != \"\") }"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.construct(SandboxedConstructQuery("CONSTRUCT { ?s <urn:out> ?y } WHERE { ?s <urn:p> ?o BIND(<$probe>(?o) AS ?y) }")).toList()
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.describe(SandboxedDescribeQuery("DESCRIBE ?s WHERE { ?s <urn:p> ?o FILTER(<$probe>(?o) != \"\") }")).toList()
        }
    }
}
