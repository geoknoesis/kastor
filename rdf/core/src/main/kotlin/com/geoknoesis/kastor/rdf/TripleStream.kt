// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

/** A single-use triple sequence. Always close with `use`, including after take/first or an exception. */
public interface TripleStream : Sequence<RdfTriple>, java.io.Closeable

/**
 * Reports providers that do not override the base-IRI streaming overloads of [RdfProvider] and therefore parse the
 * whole input eagerly when a base IRI is given. [warn] receives one message per provider class; [DEFAULT] logs it
 * as an SLF4J warning.
 */
internal class EagerBaseIriFallback(private val warn: (String) -> Unit) {
    private val warned = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun record(provider: RdfProvider) {
        val key = provider.javaClass.name
        if (!warned.add(key)) return
        warn(
            "RDF provider '${provider.id}' ($key) does not override the base-IRI streaming overloads of RdfProvider; " +
                "parsing with a base IRI reads the whole input into memory before returning. This warning is logged " +
                "once per provider.",
        )
    }

    private val warnedIgnored = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Reports, once per provider class, that [RdfProvider.parseDataset] dropped a base IRI it was given. */
    fun recordIgnoredDatasetBase(provider: RdfProvider) = recordIgnoredBase(provider, "parseDataset", "the dataset")

    /** Reports, once per provider class, that [RdfProvider.parseGraph] dropped a base IRI it was given. */
    fun recordIgnoredGraphBase(provider: RdfProvider) = recordIgnoredBase(provider, "parseGraph", "the graph")

    /** True once a dropped base IRI of [method] (`parseGraph` / `parseDataset`) was reported for [provider]'s class. */
    fun reportedIgnoredBase(provider: RdfProvider, method: String): Boolean = "$method:${provider.javaClass.name}" in warnedIgnored

    private fun recordIgnoredBase(provider: RdfProvider, method: String, input: String) {
        val key = provider.javaClass.name
        if (!warnedIgnored.add("$method:$key")) return
        warn(
            "RDF provider '${provider.id}' ($key) does not override $method with a base IRI; the base IRI is " +
                "ignored and relative IRIs in $input are resolved (or rejected) by the provider's own default. " +
                "This warning is logged once per provider.",
        )
    }

    companion object {
        private val logger = org.slf4j.LoggerFactory.getLogger(RdfProvider::class.java)

        /** The instance used by [RdfProvider]'s default methods. */
        val DEFAULT = EagerBaseIriFallback { logger.warn(it) }
    }
}

/**
 * Opens a scoped parser that owns [input]. Closing the stream closes both input and parser; [input] is
 * also closed if no parser can be opened.
 *
 * @throws RdfFormatException.UnsupportedFormat if no registered provider can parse [format]
 */
@JvmOverloads
@Throws(RdfException::class, java.io.IOException::class)
public fun Rdf.openTripleStream(input: java.io.InputStream, format: String = "TURTLE"): TripleStream =
    openTripleStream(input, format, null)

/**
 * [openTripleStream] resolving relative IRIs against [baseIri] (see [RdfProvider.openTripleStream]); null keeps
 * the provider's default (relative IRIs are then errors with the bundled providers).
 */
@Throws(RdfException::class, java.io.IOException::class)
public fun Rdf.openTripleStream(input: java.io.InputStream, format: String, baseIri: String?): TripleStream {
    val tracked = OwnedCountingInputStream(input)
    return try {
        val normalized = RdfFormat.fromStringOrThrow(format).formatName
        val providers = RdfProviderRegistry.discoverProviders()
        for (provider in providers) {
            if (!provider.supportsInputFormat(normalized)) continue
            try {
                return provider.openTripleStream(tracked, normalized, baseIri)
            } catch (e: UnsupportedOperationException) {
                if (tracked.count > 0L || tracked.closed) throw e
            }
        }
        throw RdfFormatException.UnsupportedFormat(
            normalized,
            providers.flatMap { it.getCapabilities().supportedInputFormats }.distinct(),
        )
    } catch (e: Throwable) {
        if (!tracked.closed) {
            try {
                input.close()
            } catch (closeFailure: Throwable) {
                if (closeFailure !== e) e.addSuppressed(closeFailure)
            }
        }
        throw e
    }
}

private class OwnedCountingInputStream(input: java.io.InputStream) : java.io.FilterInputStream(input) {
    @Volatile var count: Long = 0L
        private set

    @Volatile var closed: Boolean = false
        private set

    override fun read(): Int {
        val b = super.read()
        if (b >= 0) count++
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = super.read(b, off, len)
        if (n > 0) count += n
        return n
    }

    override fun skip(n: Long): Long {
        val skipped = super.skip(n)
        if (skipped > 0L) count += skipped
        return skipped
    }

    override fun close() {
        closed = true
        super.close()
    }
}
@Throws(RdfException::class, java.io.IOException::class)
public fun Rdf.openTripleStream(input: java.io.InputStream, format: RdfFormat): TripleStream = openTripleStream(input, format.formatName, null)
@Throws(RdfException::class, java.io.IOException::class)
public fun Rdf.openTripleStream(input: java.io.InputStream, format: RdfFormat, baseIri: String?): TripleStream =
    openTripleStream(input, format.formatName, baseIri)
