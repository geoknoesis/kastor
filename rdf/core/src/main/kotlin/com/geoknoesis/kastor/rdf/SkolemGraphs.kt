// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

/**
 * Recognises and decodes the name of a **skolem graph**: the IRI that replaces a blank-node graph name when a dataset
 * is loaded into a repository (`parseDataset`) or created by a SPARQL `UPDATE` (`LOAD` / `INSERT { GRAPH ?g ... }`).
 *
 * Returns the id of the blank node the graph name stands for (the [BlankNode.id] of that node's occurrences as a term
 * in the same load), or `null` when [graphName] is not a skolem graph name.
 *
 * A skolem graph name has the exact form:
 * ```
 * urn:kastor:skolem:<load>:<id>
 * ```
 * - `<load>`: 32 lowercase hexadecimal digits, a random 128-bit id drawn once per load;
 * - `<id>`: the blank node id as UTF-8, where every byte other than `A-Z a-z 0-9 . _ -` is written as `%` and two
 *   uppercase hexadecimal digits; never empty.
 */
@JvmName("blankNodeIdOfSkolemGraph")
public fun blankNodeIdOfSkolemGraph(graphName: Iri): String? = SkolemGraphs.blankNodeIdOfSkolemGraph(graphName.value)

/** Shared skolem graph naming and decoding helpers used by providers and `:rdf:holon`. */
@InternalKastorApi
public object SkolemGraphs {
    /** Prefix of the IRIs that replace blank-node graph names when a dataset is loaded into a repository. */
    public const val SKOLEM_GRAPH_PREFIX: String = "urn:kastor:skolem:"

    /** Matches exactly what [skolemGraphName] produces: unreserved characters, or `%` and two uppercase hex digits. */
    private val SKOLEM_GRAPH_NAME =
        Regex(Regex.escape(SKOLEM_GRAPH_PREFIX) + "[0-9a-f]{32}:((?:[A-Za-z0-9._-]|%[0-9A-F]{2})+)")

    /** `urn:kastor:skolem:<load>:<label>`, with every byte of [label] outside `[A-Za-z0-9._-]` percent-encoded. */
    public fun skolemGraphName(load: String, label: String): String {
        val name = StringBuilder(SKOLEM_GRAPH_PREFIX.length + load.length + 1 + label.length)
            .append(SKOLEM_GRAPH_PREFIX).append(load).append(':')
        for (byte in label.toByteArray(Charsets.UTF_8)) {
            val c = byte.toInt().toChar()
            if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '.' || c == '_' || c == '-') {
                name.append(c)
            } else {
                name.append('%').append("%02X".format(byte.toInt() and 0xFF))
            }
        }
        return name.toString()
    }

    /** Decodes [graphIri] if it is a skolem graph name, or returns `null` otherwise. */
    public fun blankNodeIdOfSkolemGraph(graphIri: String): String? =
        SKOLEM_GRAPH_NAME.matchEntire(graphIri)?.let { java.net.URLDecoder.decode(it.groupValues[1], Charsets.UTF_8) }
}
