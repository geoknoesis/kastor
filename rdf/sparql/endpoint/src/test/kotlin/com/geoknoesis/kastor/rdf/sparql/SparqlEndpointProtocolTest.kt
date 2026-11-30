// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.jena.JenaRepository
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpHeaders
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Optional
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.SSLSession

/**
 * Header wait, redirects and Content-Type handling of the SPARQL HTTP adapter. Timing
 * assertions follow the rules in `EndpointTestSupport.kt`: the exception says which limit fired, a
 * lower bound shows it did not fire early, and upper bounds are generous.
 */
class SparqlEndpointProtocolTest {

    private val selectAll = SparqlSelectQuery("SELECT * WHERE { ?s ?p ?o }")
    private val askAny = SparqlAskQuery("ASK { ?s ?p ?o }")

    /** A canned response for [HttpTransport] fakes. */
    private class CannedResponse(
        private val request: HttpRequest,
        private val status: Int,
        headers: Map<String, String>,
        body: String = "",
    ) : HttpResponse<InputStream> {
        private val headers = HttpHeaders.of(headers.mapValues { listOf(it.value) }) { _, _ -> true }
        private val body = body.byteInputStream()
        override fun statusCode(): Int = status
        override fun request(): HttpRequest = request
        override fun previousResponse(): Optional<HttpResponse<InputStream>> = Optional.empty()
        override fun headers(): HttpHeaders = headers
        override fun body(): InputStream = body
        override fun sslSession(): Optional<SSLSession> = Optional.empty()
        override fun uri(): URI = request.uri()
        override fun version(): HttpClient.Version = HttpClient.Version.HTTP_1_1
    }

    // ------------------------------------------------------------------ header wait

    @Test
    @Timeout(value = 120, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `no timer is set on the HTTP request so a header limit never covers the response body`() {
        // Every limit below is 4 s and every body lasts a little longer, while the server writes a byte
        // every 25 ms: a call whose limit covered the body would always fail, and no single read waits
        // for longer than the server (or the host) pauses. The 400 ms pauses this test used to have
        // between rows left a read timeout only 1.6 s of slack.
        val limit = Duration.ofSeconds(4)
        val body = limit.plusMillis(300)
        LocalEndpoint { exchange, _ -> exchange.spreadRows(rows = 6, duration = body) }.use { endpoint ->
            val sent = CopyOnWriteArrayList<HttpRequest>()
            val client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()
            val transport = HttpTransport { request ->
                sent += request
                client.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream())
            }
            try {
                // Streamed rows: requestTimeout only limits the wait for the response headers.
                SparqlRepository(SparqlEndpointConfig(endpoint.url, requestTimeout = limit), transport).use { repo ->
                    val start = System.nanoTime()
                    assertEquals(6, repo.withSelectRows(selectAll) { it.count() })
                    assertTrue(elapsedMillisSince(start) >= limit.toMillis(), "the body was expected to outlast the header limit")
                }
                // Without a request deadline the read timeout bounds the header wait and each read, not the whole body.
                SparqlRepository(SparqlEndpointConfig(endpoint.url, requestTimeout = null, readTimeout = limit), transport).use { repo ->
                    val start = System.nanoTime()
                    assertEquals(6, repo.withSelectRows(selectAll) { it.count() })
                    assertEquals(6, repo.select(selectAll).count())
                    assertTrue(elapsedMillisSince(start) >= 2 * limit.toMillis(), "the bodies were expected to outlast the read timeout")
                }
                assertEquals(3, sent.size)
                // From JDK 26 a request timeout also covers reading the body (JDK-8208693), so none may be set.
                sent.forEach { request -> assertTrue(request.timeout().isEmpty, "request timer set: ${request.timeout()}") }
            } finally {
                client.shutdownNow()
            }
        }
    }

    @Test
    @Timeout(value = 300, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `a stalled wait for response headers times out and abandons the exchange`() {
        val limit = Duration.ofMillis(500)
        val long = Duration.ofSeconds(60)
        SilentServer().use { server ->
            val byDeadline = SparqlEndpointConfig(server.url, readTimeout = long, requestTimeout = limit)
            val byReadTimeout = SparqlEndpointConfig(server.url, readTimeout = limit, requestTimeout = null)
            for ((config, expected) in listOf(
                byDeadline to "exceeded its 500 ms deadline waiting for the response",
                byReadTimeout to "timed out after 500 ms waiting for the response",
            )) {
                SparqlRepository(config).use { repo ->
                    listOf<Pair<String, () -> Any>>(
                        "select" to { repo.select(selectAll) },
                        "stream" to { repo.withSelectRows(selectAll) { it.count() } },
                        "ask" to { repo.ask(askAny) },
                        "update" to { repo.update(UpdateQuery("CLEAR DEFAULT")) },
                    ).forEach { (name, call) ->
                        // On a loaded host the client may not even have connected when the 500 ms are up: the
                        // exchange is then cancelled before it reaches the server, and there is no connection whose
                        // closing could be checked. Such an attempt proves nothing either way, so it is repeated
                        // until one connection per call shape has reached the server (accepted by the server's
                        // own thread, so it is waited for).
                        var attempts = 0
                        var reached: Boolean
                        do {
                            attempts++
                            val start = System.nanoTime()
                            val e = assertThrows(RdfQueryException::class.java, { call() }, name)
                            assertTrue(e.message!!.contains(expected), "$name: ${e.message}")
                            assertEndedAtLimit(limit, start, name)
                            reached = server.awaitAccepted(1, CONNECTION_ARRIVAL_MILLIS)
                        } while (!reached && attempts < MAX_ATTEMPTS)
                        assertTrue(reached, "$name: none of $attempts attempts reached the server")
                    }
                }
            }
            // Every timed-out exchange that reached the server was cancelled: the server sees its connection closed,
            // not left waiting.
            for (socket in server.accepted) {
                socket.soTimeout = SLOW_HOST_SLACK_MILLIS.toInt()
                try {
                    val input = socket.getInputStream()
                    while (input.read() >= 0) {
                        // the request, then end of stream
                    }
                } catch (e: SocketTimeoutException) {
                    fail<Unit>("the client left a timed-out connection open")
                } catch (_: java.io.IOException) {
                    // a reset is a closed connection too
                }
            }
        }
    }

    @Test
    fun `the header wait is one budget for all redirect hops`() {
        // Three hops that each take 700 ms of the header budget's clock, then the result: 2.1 s of header waits in
        // total. The clock is the test's own and moves only when a hop answers, so no timing on the host matters.
        val clock = java.util.concurrent.atomic.AtomicLong()
        val requested = CopyOnWriteArrayList<String>()
        val transport = HttpTransport { request ->
            val path = request.uri().path
            requested += path
            val response = when (path) {
                "/hop0", "/hop1", "/hop2" -> {
                    clock.addAndGet(Duration.ofMillis(700).toNanos())
                    CannedResponse(request, 307, mapOf("Location" to "/hop${path.last().digitToInt() + 1}".replace("/hop3", "/result")))
                }
                else -> CannedResponse(request, 200, mapOf("Content-Type" to "application/sparql-results+json"), rowsJson(1))
            }
            CompletableFuture.completedFuture(response)
        }
        val start = "https://hops.example/hop0"
        val limit = Duration.ofMillis(1_500)
        fun repository(config: SparqlEndpointConfig) = SparqlRepository(config, transport, nanoTime = clock::get)

        // Each hop is faster than the read timeout, all of them together are not.
        repository(SparqlEndpointConfig(start, readTimeout = limit, requestTimeout = null)).use { repo ->
            listOf<Pair<String, () -> Any>>(
                "select" to { repo.select(selectAll) },
                "stream" to { repo.withSelectRows(selectAll) { it.count() } },
            ).forEach { (name, call) ->
                requested.clear()
                val e = assertThrows(RdfQueryException::class.java, { call() }, name)
                assertTrue(e.message!!.contains("timed out after 1500 ms waiting for the response"), "$name: ${e.message}")
                // 0.7 s and 1.4 s are within the budget, so the third hop is sent; 2.1 s is not, so the fourth is not.
                assertEquals(listOf("/hop0", "/hop1", "/hop2"), requested.toList(), name)
            }
        }
        // The same budget rule as with a request deadline.
        repository(SparqlEndpointConfig(start, readTimeout = Duration.ofSeconds(60), requestTimeout = limit)).use { repo ->
            requested.clear()
            val e = assertThrows(RdfQueryException::class.java) { repo.withSelectRows(selectAll) { it.count() } }
            assertTrue(e.message!!.contains("1500 ms deadline"), e.message)
            assertEquals(listOf("/hop0", "/hop1", "/hop2"), requested.toList())
        }
        // With enough budget the chain is followed to the end.
        repository(SparqlEndpointConfig(start, readTimeout = Duration.ofSeconds(60), requestTimeout = null)).use { repo ->
            requested.clear()
            assertEquals(1, repo.select(selectAll).count())
            assertEquals(listOf("/hop0", "/hop1", "/hop2", "/result"), requested.toList())
        }
    }

    // ------------------------------------------------------------------ redirects

    @Test
    fun `301 and 303 are followed for GET queries and refused for POST`() {
        LocalEndpoint { exchange, request ->
            when (request.path) {
                "/moved-permanently" -> exchange.redirect(301, "/result")
                "/see-other" -> exchange.redirect(303, "result")
                else -> exchange.respond(200, rowsJson(2))
            }
        }.use { endpoint ->
            for (path in listOf("/moved-permanently", "/see-other")) {
                endpoint.requests.clear()
                SparqlRepository(SparqlEndpointConfig(endpoint.base + path, queryMethod = SparqlQueryMethod.GET)).use { repo ->
                    assertEquals(2, repo.select(selectAll).count(), path)
                }
                assertEquals(listOf(path, "/result"), endpoint.requests.map { it.path })
                assertEquals("GET", endpoint.requests.last().method)

                endpoint.requests.clear()
                SparqlRepository(endpoint.base + path).use { repo ->
                    for (call in listOf<() -> Any>({ repo.select(selectAll) }, { repo.update(UpdateQuery("CLEAR DEFAULT")) })) {
                        val e = assertThrows(RdfQueryException::class.java) { call() }
                        assertTrue(e.message!!.contains("answered a POST with HTTP"), e.message)
                    }
                }
                assertEquals(listOf(path, path), endpoint.requests.map { it.path }, "a redirected POST must not be re-sent")
            }
        }
    }

    @Test
    fun `a redirect Location with credentials or without a usable target is refused`() {
        LocalEndpoint { exchange, request ->
            val self = "127.0.0.1:${exchange.localAddress.port}"
            when (request.path) {
                "/userinfo" -> exchange.redirect(307, "http://alice:s3cret@$self/result")
                "/no-location" -> exchange.redirect(307, null)
                "/blank-location" -> exchange.redirect(307, " ")
                "/ftp" -> exchange.redirect(307, "ftp://$self/result")
                "/invalid" -> exchange.redirect(307, "http://$self/a b")
                else -> exchange.respond(200, rowsJson(1))
            }
        }.use { endpoint ->
            fun failure(path: String): String {
                endpoint.requests.clear()
                val message = SparqlRepository(SparqlEndpointConfig(endpoint.base + path, followCrossOriginRedirects = true)).use { repo ->
                    assertThrows(RdfQueryException::class.java, { repo.select(selectAll) }, path).message!!
                }
                assertEquals(listOf(path), endpoint.requests.map { it.path }, "the redirect must not be followed")
                return message
            }
            val userInfo = failure("/userinfo")
            assertTrue(userInfo.contains("unsupported URL"), userInfo)
            assertFalse(userInfo.contains("s3cret") || userInfo.contains("alice"), userInfo)
            assertTrue(failure("/no-location").contains("without a Location header"))
            assertTrue(failure("/blank-location").contains("without a Location header"))
            assertTrue(failure("/ftp").contains("unsupported URL"))
            assertTrue(failure("/invalid").contains("invalid redirect Location"))
        }
    }

    @Test
    fun `the redirect loop refuses to go from https to plain http`() {
        val sent = CopyOnWriteArrayList<HttpRequest>()
        // Plays an https origin without TLS: the adapter only sees requests and responses.
        val transport = HttpTransport { request ->
            sent += request
            val uri = request.uri()
            val response = when {
                uri.scheme == "https" && uri.host == "secure.example" && uri.path == "/downgrade" ->
                    CannedResponse(request, 307, mapOf("Location" to "http://secure.example/sparql"))
                uri.scheme == "https" && uri.host == "secure.example" && uri.path == "/elsewhere" ->
                    CannedResponse(request, 308, mapOf("Location" to "https://other.example/sparql"))
                uri.scheme == "https" ->
                    CannedResponse(request, 200, mapOf("Content-Type" to "application/sparql-results+json"), rowsJson(1))
                else -> CannedResponse(request, 500, emptyMap(), "plain http must never be requested")
            }
            CompletableFuture.completedFuture(response)
        }
        val downgrade = SparqlEndpointConfig("https://secure.example/downgrade", headers = mapOf("X-Api-Key" to "k"))
        for (config in listOf(downgrade, downgrade.copy(followCrossOriginRedirects = true, redirectAddressPolicy = UrlAddressPolicy.ALLOW_ALL))) {
            sent.clear()
            SparqlRepository(config, transport).use { repo ->
                for (call in listOf<() -> Any>(
                    { repo.select(selectAll) },
                    { repo.withSelectRows(selectAll) { it.count() } },
                    { repo.ask(askAny) },
                    { repo.update(UpdateQuery("CLEAR DEFAULT")) },
                )) {
                    val e = assertThrows(RdfQueryException::class.java) { call() }
                    assertTrue(e.message!!.contains("from https to plain http"), e.message)
                }
            }
            assertEquals(4, sent.size)
            assertTrue(sent.all { it.uri().scheme == "https" }, "a request was sent over plain http: ${sent.map { it.uri() }}")
        }
        // An https redirect to another origin is followed when allowed, without the custom header.
        sent.clear()
        SparqlRepository(downgrade.copy(endpoint = "https://secure.example/elsewhere", followCrossOriginRedirects = true, redirectAddressPolicy = UrlAddressPolicy.ALLOW_ALL), transport).use { repo ->
            assertEquals(1, repo.select(selectAll).count())
        }
        assertEquals(listOf("https://secure.example/elsewhere", "https://other.example/sparql"), sent.map { it.uri().toString() })
        assertEquals("k", sent[0].headers().firstValue("X-Api-Key").orElse(null))
        assertFalse(sent[1].headers().firstValue("X-Api-Key").isPresent)
    }

    // ------------------------------------------------------------------ Content-Type

    @Test
    fun `a response without a Content-Type is parsed as SPARQL JSON results`() {
        LocalEndpoint { exchange, request ->
            when (request.path) {
                "/ask" -> exchange.respond(200, "{\"head\":{},\"boolean\":true}", type = null)
                "/html" -> exchange.respond(200, "<html><body>login</body></html>", type = null)
                else -> exchange.respond(200, rowsJson(3), type = null)
            }
        }.use { endpoint ->
            SparqlRepository(endpoint.url).use { repo ->
                assertEquals(3, repo.select(selectAll).count())
                assertEquals(3, repo.withSelectRows(selectAll) { it.count() })
            }
            SparqlRepository("${endpoint.base}/ask").use { repo -> assertTrue(repo.ask(askAny)) }
            // Not JSON after all: a result-format error, never an empty result.
            SparqlRepository("${endpoint.base}/html").use { repo ->
                assertThrows(RdfQueryException::class.java) { repo.select(selectAll) }
                assertThrows(RdfQueryException::class.java) { repo.ask(askAny) }
            }
        }
    }

    @Test
    fun `the Content-Type check can be switched off for legacy servers`() {
        LocalEndpoint { exchange, request ->
            when (request.path) {
                "/text-json" -> exchange.respond(200, rowsJson(2), "text/json; charset=utf-8")
                "/javascript" -> exchange.respond(200, rowsJson(2), "application/javascript")
                "/ask" -> exchange.respond(200, "{\"head\":{},\"boolean\":true}", "text/json")
                else -> exchange.respond(200, "<html><body>login</body></html>", "text/html")
            }
        }.use { endpoint ->
            for (path in listOf("/text-json", "/javascript")) {
                val strict = SparqlEndpointConfig(endpoint.base + path)
                assertTrue(strict.strictContentType)
                SparqlRepository(strict).use { repo ->
                    val e = assertThrows(RdfQueryException::class.java, { repo.select(selectAll) }, path)
                    assertTrue(e.message!!.contains("Content-Type '"), e.message)
                    assertTrue(e.message!!.contains("strictContentType"), e.message)
                }
                SparqlRepository(strict.copy(strictContentType = false)).use { repo ->
                    assertEquals(2, repo.select(selectAll).count(), path)
                    assertEquals(2, repo.withSelectRows(selectAll) { it.count() }, path)
                }
            }
            val ask = SparqlEndpointConfig("${endpoint.base}/ask")
            SparqlRepository(ask).use { repo -> assertThrows(RdfQueryException::class.java) { repo.ask(askAny) } }
            SparqlRepository(ask.copy(strictContentType = false)).use { repo -> assertTrue(repo.ask(askAny)) }
            // Switching the check off does not turn a non-JSON body into an empty result.
            SparqlRepository(SparqlEndpointConfig("${endpoint.base}/html", strictContentType = false)).use { repo ->
                val e = assertThrows(RdfQueryException::class.java) { repo.select(selectAll) }
                assertFalse(e.message!!.contains("Content-Type"), e.message)
                assertThrows(RdfQueryException::class.java) { repo.withSelectRows(selectAll) { it.count() } }
                assertThrows(RdfQueryException::class.java) { repo.ask(askAny) }
            }

            val options = mapOf("location" to endpoint.url)
            assertTrue(SparqlEndpointConfig.fromOptions(options).strictContentType)
            assertFalse(SparqlEndpointConfig.fromOptions(options + ("strictContentType" to "false")).strictContentType)
            assertThrows(IllegalArgumentException::class.java) { SparqlEndpointConfig.fromOptions(options + ("strictContentType" to "no")) }
            assertTrue(SparqlEndpointConfig(endpoint.url, strictContentType = false).toString().contains("strictContentType=false"))
        }
    }

    // ------------------------------------------------------------------ initial bindings

    @Test
    fun `a literal bound to a predicate or graph variable is rejected by the endpoint adapter and the Jena provider alike`() {
        val queries = listOf(
            "SELECT ?s ?o WHERE { ?s ?v ?o }",
            "SELECT ?s ?o WHERE { ?s <urn:p> ?o ; ?v ?z }",
            "SELECT ?s ?o WHERE { GRAPH ?v { ?s <urn:p> ?o } }",
        )
        val timeout = Duration.ofSeconds(30)
        LocalEndpoint { exchange, _ -> exchange.respond(200, rowsJson(0)) }.use { endpoint ->
            SparqlRepository(endpoint.url).use { http ->
                JenaRepository.MemoryRepository().use { jena ->
                    jena.editDefaultGraph().addTriple(RdfTriple(Iri("urn:a"), Iri("urn:p"), Literal("x")))
                    for (repo in listOf<RdfRepository>(http, jena)) {
                        val name = repo.javaClass.simpleName
                        for (query in queries) {
                            for (term in listOf<RdfTerm>(Literal("x"), LangString("x", "en"), Literal("1", Iri("http://www.w3.org/2001/XMLSchema#integer")))) {
                                val e = assertThrows(IllegalArgumentException::class.java, {
                                    repo.withSelectRows(SparqlSelectQuery(query), mapOf("v" to term), timeout) { it.count() }
                                }, "$name: $query with $term")
                                assertTrue(e.message!!.contains("only an IRI"), e.message)
                            }
                        }
                        // The same literal is fine as a subject or object.
                        repo.withSelectRows(SparqlSelectQuery("SELECT ?s WHERE { ?s <urn:p> ?v }"), mapOf("v" to Literal("x")), timeout) { it.count() }
                    }
                    assertEquals(
                        1,
                        jena.withSelectRows(SparqlSelectQuery(queries[0]), mapOf("v" to Iri("urn:p")), timeout) { it.count() },
                        "an IRI is still accepted as a predicate",
                    )
                }
                assertEquals(1, endpoint.requests.size, "rejected queries must not be sent")
                http.withSelectRows(SparqlSelectQuery(queries[0]), mapOf("v" to Iri("urn:p")), timeout) { it.count() }
                assertTrue(endpoint.requests.last().body.contains("?s <urn:p> ?o"), endpoint.requests.last().body)
            }
        }
    }

    private companion object {
        /** How long a connection the client made may take to be accepted by the server's thread. */
        const val CONNECTION_ARRIVAL_MILLIS = 2_000L

        /** Attempts per call shape to get one exchange to the server before it times out. */
        const val MAX_ATTEMPTS = 5
    }
}
