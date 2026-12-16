// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.io.InputStream

/**
 * Lazily emits triples from a scoped parser inside a [Flow], so downstream operators
 * (for example `take` / `buffer` / `map` on the Flow) can apply backpressure and cancel cleanly.
 *
 * Collection owns and closes [inputStream]. Because an [InputStream] is single-use, prefer the
 * `openStream` supplier overload when the returned [Flow] may be collected more than once.
 */
public fun Rdf.parseStreamingFlow(inputStream: InputStream, format: RdfFormat): Flow<RdfTriple> =
    parseStreamingFlow(format) { inputStream }

/**
 * Reusable cold [Flow] that opens a fresh [InputStream] from [openStream] on every collection and closes
 * it deterministically on completion, error, or downstream cancellation (e.g. `take(N)`).
 */
public fun Rdf.parseStreamingFlow(format: RdfFormat, openStream: () -> InputStream): Flow<RdfTriple> = channelFlow {
    withContext(Dispatchers.IO) {
        openTripleStream(openStream(), format).use { rows ->
            for (triple in rows) {
                ensureActive()
                send(triple)
            }
        }
    }
}

public fun Rdf.parseStreamingFlow(inputStream: InputStream, format: String = "TURTLE"): Flow<RdfTriple> =
    parseStreamingFlow(inputStream, RdfFormat.fromStringOrThrow(format))

public fun Sequence<RdfTriple>.asRdfTriplesFlow(): Flow<RdfTriple> = flow {
    forEach { emit(it) }
}

public fun Iterable<RdfTriple>.asRdfTriplesFlow(): Flow<RdfTriple> = asSequence().asRdfTriplesFlow()
