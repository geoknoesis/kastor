// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Assertions.assertTrue
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * How late a timeout may fire before a test calls it "not enforced". Scheduling delays on a loaded
 * host only ever make a timeout fire late, so this is deliberately large; tests make every other
 * way for the call to end (another limit, the server giving up) take much longer than this.
 */
internal const val SLOW_HOST_SLACK_MILLIS = 15_000L

/** How long a test server stalls; closing the server interrupts the stall. */
internal const val STALL_MILLIS = 120_000L

internal fun elapsedMillisSince(startNanos: Long): Long = (System.nanoTime() - startNanos) / 1_000_000

/**
 * Asserts that a call which started at [startNanos] ended because its [limit] fired: not before
 * the limit, and within [SLOW_HOST_SLACK_MILLIS] after it. Which limit fired is asserted by the
 * caller on the exception message.
 */
internal fun assertEndedAtLimit(limit: Duration, startNanos: Long, what: String) {
    val elapsed = elapsedMillisSince(startNanos)
    // Timers never fire early; 10% covers the difference between the caller's and the adapter's clock readings.
    assertTrue(elapsed >= limit.toMillis() * 9 / 10, "$what: ended after $elapsed ms, before its ${limit.toMillis()} ms limit")
    assertTrue(
        elapsed <= limit.toMillis() + SLOW_HOST_SLACK_MILLIS,
        "$what: ended after $elapsed ms, long after its ${limit.toMillis()} ms limit",
    )
}

internal class RecordedRequest(
    val method: String,
    val path: String,
    val contentType: String?,
    val headers: Map<String, String>,
    val rawQuery: String?,
    val body: String,
    /** The client's port: requests over one kept-alive connection share it. */
    val remotePort: Int = -1,
)

/** Local HTTP endpoint recording every request. */
internal class LocalEndpoint(private val handler: (HttpExchange, RecordedRequest) -> Unit) : AutoCloseable {
    val requests = CopyOnWriteArrayList<RecordedRequest>()
    private val pool = Executors.newFixedThreadPool(4)
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = pool
        createContext("/") { exchange ->
            try {
                val recorded = RecordedRequest(
                    method = exchange.requestMethod,
                    path = exchange.requestURI.rawPath,
                    contentType = exchange.requestHeaders.getFirst("Content-Type"),
                    headers = exchange.requestHeaders.entries.associate { it.key.lowercase() to it.value.first() },
                    rawQuery = exchange.requestURI.rawQuery,
                    body = exchange.requestBody.readBytes().toString(Charsets.UTF_8),
                    remotePort = exchange.remoteAddress.port,
                )
                requests += recorded
                handler(exchange, recorded)
            } catch (_: Exception) {
                // Client disconnects and the interrupt that ends a stall surface here.
            } finally {
                exchange.close()
            }
        }
        start()
    }
    val port: Int get() = server.address.port
    val base: String get() = "http://127.0.0.1:$port"
    val url: String get() = "$base/sparql"
    override fun close() {
        server.stop(0)
        pool.shutdownNow()
    }
}

/** SPARQL 1.1 Protocol handler backed by a Jena dataset (POST, POST form and GET; queries and updates). */
internal fun jenaProtocolHandler(dataset: org.apache.jena.query.Dataset): (HttpExchange, RecordedRequest) -> Unit = { exchange, request ->
    try {
        val form = if (request.contentType == "application/x-www-form-urlencoded") request.body else request.rawQuery.orEmpty()
        val params = form.split('&').filter { '=' in it }
            .associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8) }
        val update = if (request.contentType == "application/sparql-update") request.body else params["update"]
        if (update != null) {
            org.apache.jena.update.UpdateAction.parseExecute(update, dataset)
            exchange.respond(200, "")
        } else {
            val query = if (request.contentType == "application/sparql-query") request.body else params.getValue("query")
            org.apache.jena.query.QueryExecutionFactory.create(query, dataset).use { execution ->
                val out = java.io.ByteArrayOutputStream()
                if (execution.query.isAskType) org.apache.jena.query.ResultSetFormatter.outputAsJSON(out, execution.execAsk())
                else org.apache.jena.query.ResultSetFormatter.outputAsJSON(out, execution.execSelect())
                exchange.respond(200, out.toString(Charsets.UTF_8))
            }
        }
    } catch (e: Exception) {
        exchange.respond(400, e.toString(), "text/plain")
    }
}

/** Sends [body] with [type] as Content-Type; `null` sends no Content-Type header at all. */
internal fun HttpExchange.respond(status: Int, body: String, type: String? = "application/sparql-results+json") {
    val bytes = body.toByteArray(Charsets.UTF_8)
    if (type != null) responseHeaders.add("Content-Type", type)
    sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
    if (bytes.isNotEmpty()) responseBody.use { it.write(bytes) }
}

internal fun HttpExchange.redirect(status: Int, location: String?) {
    if (location != null) responseHeaders.add("Location", location)
    sendResponseHeaders(status, -1)
}

internal fun rowsJson(n: Int, value: (Int) -> String = { "row-$it" }): String = buildString {
    append("{\"head\":{\"vars\":[\"x\"]},\"results\":{\"bindings\":[")
    repeat(n) {
        if (it > 0) append(',')
        append("{\"x\":{\"type\":\"literal\",\"value\":\"${value(it)}\"}}")
    }
    append("]}}")
}

/** Sends the response headers at once and then [rows] rows, pausing [gapMillis] after each. */
internal fun HttpExchange.trickleRows(rows: Int, gapMillis: Long) {
    responseHeaders.add("Content-Type", "application/sparql-results+json")
    sendResponseHeaders(200, 0)
    responseBody.use { out ->
        out.write("{\"head\":{\"vars\":[\"x\"]},\"results\":{\"bindings\":[".toByteArray())
        repeat(rows) {
            if (it > 0) out.write(",".toByteArray())
            out.write("{\"x\":{\"type\":\"literal\",\"value\":\"$it\"}}".toByteArray())
            out.flush()
            Thread.sleep(gapMillis)
        }
        out.write("]}}".toByteArray())
    }
}

/**
 * Sends the response headers at once and then [rows] rows spread evenly over [duration]. Between
 * the rows a space (white space the decoder skips) is written every [beatMillis], so that the body
 * lasts as long as asked while no read of the client waits for more than a beat. The sleep only
 * lets time pass; nothing waits for it.
 */
internal fun HttpExchange.spreadRows(rows: Int, duration: Duration, beatMillis: Long = 25) {
    responseHeaders.add("Content-Type", "application/sparql-results+json")
    sendResponseHeaders(200, 0)
    val start = System.nanoTime()
    responseBody.use { out ->
        out.write("{\"head\":{\"vars\":[\"x\"]},\"results\":{\"bindings\":[".toByteArray())
        repeat(rows) { row ->
            if (row > 0) out.write(",".toByteArray())
            out.write("{\"x\":{\"type\":\"literal\",\"value\":\"$row\"}}".toByteArray())
            out.flush()
            val due = duration.toNanos() / rows * (row + 1)
            while (System.nanoTime() - start < due) {
                Thread.sleep(beatMillis)
                out.write(' '.code)
                out.flush()
            }
        }
        out.write("]}}".toByteArray())
    }
}

/** A server that accepts connections but never sends a response; [accepted] holds its connections. */
internal class SilentServer : AutoCloseable {
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val accepted = CopyOnWriteArrayList<Socket>()
    private val arrivals = java.util.concurrent.Semaphore(0)
    val url: String get() = "http://127.0.0.1:${server.localPort}/sparql"

    init {
        Thread {
            try {
                while (true) {
                    accepted += server.accept()
                    arrivals.release()
                }
            } catch (_: IOException) {
                // server closed
            }
        }.apply { isDaemon = true }.start()
    }

    /**
     * Waits until [count] connections (more than those waited for before) are in [accepted]: they are
     * accepted by another thread, which may lag behind the client that connected.
     */
    fun awaitAccepted(count: Int, timeoutMillis: Long = SLOW_HOST_SLACK_MILLIS): Boolean =
        arrivals.tryAcquire(count, timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS)

    override fun close() {
        server.close()
        accepted.forEach { it.close() }
    }
}

/** A response for [HttpTransport] fakes; [onHeaders] runs when the adapter asks for the headers. */
internal class FakeResponse(
    private val request: java.net.http.HttpRequest,
    private val status: Int,
    private val body: java.io.InputStream,
    headers: Map<String, String> = mapOf("Content-Type" to "application/sparql-results+json"),
    private val onHeaders: () -> Unit = {},
) : java.net.http.HttpResponse<java.io.InputStream> {
    private val headers = java.net.http.HttpHeaders.of(headers.mapValues { listOf(it.value) }) { _, _ -> true }
    override fun statusCode(): Int = status
    override fun request(): java.net.http.HttpRequest = request
    override fun previousResponse(): java.util.Optional<java.net.http.HttpResponse<java.io.InputStream>> = java.util.Optional.empty()
    override fun headers(): java.net.http.HttpHeaders {
        onHeaders()
        return headers
    }
    override fun body(): java.io.InputStream = body
    override fun sslSession(): java.util.Optional<javax.net.ssl.SSLSession> = java.util.Optional.empty()
    override fun uri(): java.net.URI = request.uri()
    override fun version(): java.net.http.HttpClient.Version = java.net.http.HttpClient.Version.HTTP_1_1
}

/** A response body that records whether it was closed. */
internal class TrackedBody(bytes: ByteArray) : java.io.ByteArrayInputStream(bytes) {
    @Volatile var closed = false
        private set

    override fun close() {
        closed = true
    }
}

/**
 * A response body whose read blocks until the stream is closed (or [giveUpMillis] pass, after which
 * it reports the end of the body); [onClose] runs after the reader was released.
 */
internal class BlockingBody(private val giveUpMillis: Long, private val onClose: () -> Unit = {}) : java.io.InputStream() {
    private val released = java.util.concurrent.CountDownLatch(1)

    override fun read(): Int {
        if (released.await(giveUpMillis, java.util.concurrent.TimeUnit.MILLISECONDS)) throw IOException("closed")
        return -1
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int = read()

    override fun close() {
        released.countDown()
        onClose()
    }
}

/** The terms of a row by variable name. */
internal fun com.geoknoesis.kastor.rdf.BindingSet.asMap(): Map<String, com.geoknoesis.kastor.rdf.RdfTerm> =
    getVariableNames().associateWith { get(it)!! }

/**
 * What a general-purpose JSON parser (kotlinx.serialization) and a plain reading of the SPARQL 1.1
 * JSON results format make of a document: the reference the streaming decoder is compared with.
 * It throws (anything) for a document it does not accept.
 *
 * The parser is more lenient than JSON in two ways, which are checked here on the text and on the
 * parsed tree: control characters must be escaped inside strings, and no string may hold an
 * unpaired surrogate. It keeps the last of repeated members, which the decoder rejects where it
 * reads members; a document the decoder accepts has none of those, so both read it alike.
 */
internal object ReferenceJsonResults {
    private const val LANG_STRING = "http://www.w3.org/1999/02/22-rdf-syntax-ns#langString"

    fun rows(json: String): List<Map<String, com.geoknoesis.kastor.rdf.RdfTerm>> {
        val root = parse(json)
        val results = root.getValue("results") as kotlinx.serialization.json.JsonObject
        val bindings = results.getValue("bindings") as kotlinx.serialization.json.JsonArray
        val head = root["head"]?.let { it as kotlinx.serialization.json.JsonObject }
        val vars = head?.get("vars")?.let { vars -> (vars as kotlinx.serialization.json.JsonArray).map(::string) }
        // Only a `head` that precedes the rows can be held against them.
        val declared = if (root.keys.indexOf("head") < root.keys.indexOf("results")) vars else null
        return bindings.map { row ->
            (row as kotlinx.serialization.json.JsonObject).mapValues { (variable, binding) ->
                check(declared == null || variable in declared) { "undeclared variable" }
                term(binding as kotlinx.serialization.json.JsonObject)
            }
        }
    }

    fun ask(json: String): Boolean {
        val value = parse(json).getValue("boolean") as kotlinx.serialization.json.JsonPrimitive
        return when (value.content) {
            "true" -> true
            "false" -> false
            else -> error("not a boolean")
        }
    }

    private fun parse(json: String): kotlinx.serialization.json.JsonObject {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(json)
        escapedControlCharacters(json)
        pairedSurrogates(root)
        return root as kotlinx.serialization.json.JsonObject
    }

    /** [json] is known to be what the parser accepts; inside its strings every control character must be escaped. */
    private fun escapedControlCharacters(json: String) {
        var inString = false
        var i = 0
        while (i < json.length) {
            val c = json[i]
            when {
                !inString -> inString = c == '"'
                c.code == 92 -> i++
                c == '"' -> inString = false
                else -> check(c >= ' ') { "a raw control character in a string" }
            }
            i++
        }
    }

    private fun pairedSurrogates(element: kotlinx.serialization.json.JsonElement) {
        when (element) {
            is kotlinx.serialization.json.JsonObject -> element.forEach { (name, value) ->
                pairedSurrogates(name)
                pairedSurrogates(value)
            }
            is kotlinx.serialization.json.JsonArray -> element.forEach(::pairedSurrogates)
            is kotlinx.serialization.json.JsonPrimitive -> if (element.isString) pairedSurrogates(element.content)
        }
    }

    private fun pairedSurrogates(text: String) {
        var i = 0
        while (i < text.length) {
            if (Character.isHighSurrogate(text[i])) {
                check(i + 1 < text.length && Character.isLowSurrogate(text[i + 1])) { "an unpaired surrogate" }
                i += 2
            } else {
                check(!Character.isLowSurrogate(text[i])) { "an unpaired surrogate" }
                i++
            }
        }
    }

    private fun string(value: kotlinx.serialization.json.JsonElement): String {
        val primitive = value as kotlinx.serialization.json.JsonPrimitive
        check(primitive.isString) { "not a string" }
        return primitive.content
    }

    private fun text(binding: kotlinx.serialization.json.JsonObject, member: String): String? = binding[member]?.let(::string)

    private fun term(binding: kotlinx.serialization.json.JsonObject): com.geoknoesis.kastor.rdf.RdfTerm {
        val type = text(binding, "type") ?: error("no type")
        val lang = text(binding, "xml:lang")
        val datatype = text(binding, "datatype")
        val dir = text(binding, "its:dir")
        if (type == "triple") {
            check(lang == null && datatype == null && dir == null) { "triple metadata" }
            val value = binding["value"] as? kotlinx.serialization.json.JsonObject ?: error("triple value not object")
            val subject = term(value["subject"] as? kotlinx.serialization.json.JsonObject ?: error("no subject"))
            val predicate = term(value["predicate"] as? kotlinx.serialization.json.JsonObject ?: error("no predicate"))
            val obj = term(value["object"] as? kotlinx.serialization.json.JsonObject ?: error("no object"))
            require(subject is com.geoknoesis.kastor.rdf.RdfResource) { "subject not resource" }
            require(predicate is com.geoknoesis.kastor.rdf.Iri) { "predicate not iri" }
            return com.geoknoesis.kastor.rdf.TripleTerm(com.geoknoesis.kastor.rdf.RdfTriple(subject, predicate, obj))
        }
        val value = text(binding, "value") ?: error("no value")
        return when (type) {
            "uri" -> {
                check(dir == null) { "dir on uri" }
                com.geoknoesis.kastor.rdf.Iri(value)
            }
            "bnode" -> {
                check(dir == null) { "dir on bnode" }
                com.geoknoesis.kastor.rdf.BlankNode(value)
            }
            "literal", "typed-literal" -> {
                val direction = dir?.let {
                    when (it) {
                        "ltr" -> com.geoknoesis.kastor.rdf.Direction.LTR
                        "rtl" -> com.geoknoesis.kastor.rdf.Direction.RTL
                        else -> error("invalid direction")
                    }
                }
                when {
                    direction != null -> {
                        check(!lang.isNullOrEmpty()) { "direction without lang" }
                        check(datatype == null || datatype == JsonBindingTerms.DIR_LANG_STRING) { "dir with wrong datatype" }
                        com.geoknoesis.kastor.rdf.LangString(value, lang, direction)
                    }
                    !lang.isNullOrEmpty() -> {
                        check(datatype == null || datatype == LANG_STRING) { "a language tag and another datatype" }
                        com.geoknoesis.kastor.rdf.LangString(value, lang)
                    }
                    datatype != null -> com.geoknoesis.kastor.rdf.Literal(value, com.geoknoesis.kastor.rdf.Iri(datatype))
                    else -> com.geoknoesis.kastor.rdf.Literal(value, com.geoknoesis.kastor.rdf.vocab.XSD.string)
                }
            }
            else -> error("unsupported type")
        }
    }
}
