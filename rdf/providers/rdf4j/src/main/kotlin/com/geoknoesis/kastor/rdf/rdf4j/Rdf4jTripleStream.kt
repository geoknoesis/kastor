// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdf4j

import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.TripleStream
import org.eclipse.rdf4j.rio.RDFFormat
import java.io.InputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Background-parser triple stream for [Rdf4jFormatSupport].
 *
 * Lifecycle guarantees:
 * - [close] (from any thread) stops the parser, closes the input and wakes a consumer blocked waiting for
 *   the next triple; that consumer then fails with [IllegalStateException].
 * - The producer always delivers a terminal item (end, failure, or a pre-allocated failure marker when even
 *   the failure cannot be allocated), so a consumer never waits forever for a dead producer.
 * - A stream abandoned without [close] is closed by a [java.lang.ref.Cleaner] once it becomes unreachable,
 *   which stops its producer thread (the producer holds no reference to the stream itself).
 */
internal class Rdf4jTripleStream(
    input: InputStream,
    rdf4jFormat: RDFFormat,
    private val formatName: String,
    baseIri: String,
    registerCleanup: (Any, Runnable) -> java.lang.ref.Cleaner.Cleanable,
    hooks: Rdf4jFormatSupport.StreamHooks,
) : TripleStream {
    private class Failure(val error: Throwable)
    private class Cancelled : RuntimeException(null, null, false, false)

    /** State shared with the producer thread; it must not reference the stream so an abandoned stream is collectable. */
    private class State(val input: InputStream) : Runnable {
        val queue = ArrayBlockingQueue<Any>(QUEUE_CAPACITY)
        @Volatile var closed = false

        /** Close action (also run by the cleaner): stop the producer and wake a waiting consumer. */
        override fun run() {
            if (closed) return
            closed = true
            try {
                input.close()
            } catch (_: Exception) {
                // closing is best effort
            } finally {
                do { queue.clear() } while (!queue.offer(CLOSED))
            }
        }
    }

    private val state = State(input)
    private val cleanable = registerCleanup(this, state)
    private var next: Any? = null
    private var finished = false
    private var iterated = false

    init {
        val shared = state
        Thread({ produce(shared, rdf4jFormat, baseIri, hooks) }, PRODUCER_THREAD)
            .apply { isDaemon = true }
            .also(hooks.producerCreated)
            .start()
    }

    private fun advance(): Boolean {
        check(!state.closed) { "Triple stream is closed" }
        if (finished) return false
        if (next == null) next = state.queue.take()
        val item = next
        return when {
            item === CLOSED -> {
                finished = true
                throw IllegalStateException("Triple stream is closed")
            }
            item === END -> {
                finished = true
                false
            }
            item is Failure -> {
                finished = true
                val error = item.error
                Rdf4jFormatSupport.formatErrors("$formatName data") { throw error }
            }
            else -> true
        }
    }

    override fun iterator(): Iterator<RdfTriple> {
        check(!state.closed) { "Triple stream is closed" }
        check(!iterated) { "Triple stream can only be iterated once" }
        iterated = true
        return object : Iterator<RdfTriple> {
            override fun hasNext(): Boolean = advance()
            override fun next(): RdfTriple {
                if (!advance()) throw NoSuchElementException()
                return (next as RdfTriple).also { next = null }
            }
        }
    }

    override fun close() = cleanable.clean()

    companion object {
        const val PRODUCER_THREAD = "kastor-rdf4j-stream-parser"
        const val QUEUE_CAPACITY = 1024
        const val POLL_MILLIS = 50L
        val CLEANER: java.lang.ref.Cleaner = java.lang.ref.Cleaner.create()
        val END = Any()
        val CLOSED = Any()

        /** Delivered when the producer died and not even a [Failure] could be allocated (e.g. out of memory). */
        private val PRODUCER_DIED = Failure(IllegalStateException("RDF4J stream parser thread terminated abnormally"))

        private fun produce(state: State, format: RDFFormat, baseIri: String, hooks: Rdf4jFormatSupport.StreamHooks) {
            var terminal: Any = PRODUCER_DIED
            try {
                val seen = HashSet<org.eclipse.rdf4j.model.Triple>()
                Rdf4jFormatSupport.parseInput(format, state.input, baseIri) { statement ->
                    Rdf4jFormatSupport.checkedTriples(Rdf4jFormatSupport.graphStatement(format.name, statement), seen)
                        .forEach { offer(state, it, hooks) }
                }
                terminal = END
            } catch (_: Cancelled) {
                // closed: the close action already woke the consumer
            } catch (e: Throwable) {
                // Cancelled is thrown by the statement handler, so it comes back wrapped (HandlerFailure).
                if (generateSequence(e) { it.cause }.take(16).none { it is Cancelled }) {
                    terminal = try { Failure(e) } catch (_: Throwable) { PRODUCER_DIED }
                }
            } finally {
                while (!state.closed) {
                    if (try { state.queue.offer(terminal, POLL_MILLIS, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { false }) break
                }
            }
        }

        private fun offer(state: State, item: Any, hooks: Rdf4jFormatSupport.StreamHooks) {
            var full = false
            while (!state.queue.offer(item, POLL_MILLIS, TimeUnit.MILLISECONDS)) {
                if (state.closed) throw Cancelled()
                if (!full) {
                    full = true
                    hooks.queueFull()
                }
            }
            if (state.closed) throw Cancelled()
        }
    }
}
