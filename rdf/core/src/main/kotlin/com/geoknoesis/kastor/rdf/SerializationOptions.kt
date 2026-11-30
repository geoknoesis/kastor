// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

/**
 * Options for RDF serialization.
 *
 * Provides control over how RDF data is serialized, including formatting,
 * prefix handling, and format-specific options.
 *
 * Provider support:
 * - [prettyPrint] is honoured by both Jena (`TURTLE_PRETTY`/`TURTLE_FLAT`, `TRIG_PRETTY`/`TRIG_FLAT`,
 *   `RDFXML_PRETTY`/`RDFXML_PLAIN`, `JSONLD_PRETTY`/`JSONLD_FLAT`) and RDF4J (`BasicWriterSettings.PRETTY_PRINT`).
 * - [useAbbreviatedSyntax] is honoured by both Jena and RDF4J for Turtle/TriG prefix abbreviation (and RDF/XML in Jena).
 * - [baseUri] and [prefixMappings] are honoured across Turtle/TriG/RDF/XML writers without mutating the source graph.
 * - [lineWidth], [jsonLdContext], [jsonLdCompact], and [jsonLdFrame] are advisory / format-specific hints.
 *
 * @param prettyPrint Whether to use pretty-printed output (indentation, line breaks)
 * @param baseUri Base URI for resolving relative IRIs
 * @param prefixMappings Custom prefix mappings (e.g., "ex" -> "http://example.org/")
 * @param useAbbreviatedSyntax Whether to use abbreviated syntax when possible (Turtle: `ex:name` vs `<http://example.org/name>`)
 * @param lineWidth Maximum line width for pretty-printed output (0 = no limit)
 * @param jsonLdContext JSON-LD context for compaction (JSON-LD format only)
 * @param jsonLdCompact Whether to compact JSON-LD output (JSON-LD format only)
 * @param jsonLdFrame JSON-LD frame for framing (JSON-LD format only)
 */
public class SerializationOptions(
    /**
     * Whether to use pretty-printed output with indentation and line breaks.
     * Default: true for most formats
     */
    public val prettyPrint: Boolean = true,

    /**
     * Base URI for resolving relative IRIs in the output.
     * If null, no base URI is set.
     */
    public val baseUri: String? = null,

    /**
     * Custom prefix mappings for the output.
     * Map of prefix name to namespace URI (e.g., "ex" -> "http://example.org/").
     * These are in addition to any prefixes already defined in the graph.
     */
    public val prefixMappings: Map<String, String> = emptyMap(),

    /**
     * Whether to use abbreviated syntax when possible.
     * For Turtle: use `ex:name` instead of `<http://example.org/name>`.
     * Default: true
     */
    public val useAbbreviatedSyntax: Boolean = true,

    /**
     * Maximum line width for pretty-printed output.
     * 0 means no limit.
     * Default: 80
     */
    public val lineWidth: Int = 80,

    /**
     * JSON-LD context for compaction (JSON-LD format only).
     * Can be a URI string or a JSON object/array.
     * If null, no context is applied.
     */
    public val jsonLdContext: String? = null,

    /**
     * Whether to compact JSON-LD output (JSON-LD format only).
     * If true, uses the provided or default context to compact the output.
     * Default: false
     */
    public val jsonLdCompact: Boolean = false,

    /**
     * JSON-LD frame for framing (JSON-LD format only).
     * Can be a URI string or a JSON object.
     * If null, no framing is applied.
     */
    public val jsonLdFrame: String? = null,
) {
    public fun copy(
        prettyPrint: Boolean = this.prettyPrint,
        baseUri: String? = this.baseUri,
        prefixMappings: Map<String, String> = this.prefixMappings,
        useAbbreviatedSyntax: Boolean = this.useAbbreviatedSyntax,
        lineWidth: Int = this.lineWidth,
        jsonLdContext: String? = this.jsonLdContext,
        jsonLdCompact: Boolean = this.jsonLdCompact,
        jsonLdFrame: String? = this.jsonLdFrame,
    ): SerializationOptions = SerializationOptions(
        prettyPrint = prettyPrint,
        baseUri = baseUri,
        prefixMappings = prefixMappings,
        useAbbreviatedSyntax = useAbbreviatedSyntax,
        lineWidth = lineWidth,
        jsonLdContext = jsonLdContext,
        jsonLdCompact = jsonLdCompact,
        jsonLdFrame = jsonLdFrame,
    )

    public override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SerializationOptions) return false
        return prettyPrint == other.prettyPrint &&
            baseUri == other.baseUri &&
            prefixMappings == other.prefixMappings &&
            useAbbreviatedSyntax == other.useAbbreviatedSyntax &&
            lineWidth == other.lineWidth &&
            jsonLdContext == other.jsonLdContext &&
            jsonLdCompact == other.jsonLdCompact &&
            jsonLdFrame == other.jsonLdFrame
    }

    public override fun hashCode(): Int {
        var result = prettyPrint.hashCode()
        result = 31 * result + (baseUri?.hashCode() ?: 0)
        result = 31 * result + prefixMappings.hashCode()
        result = 31 * result + useAbbreviatedSyntax.hashCode()
        result = 31 * result + lineWidth
        result = 31 * result + (jsonLdContext?.hashCode() ?: 0)
        result = 31 * result + jsonLdCompact.hashCode()
        result = 31 * result + (jsonLdFrame?.hashCode() ?: 0)
        return result
    }

    public override fun toString(): String =
        "SerializationOptions(prettyPrint=$prettyPrint, baseUri=$baseUri, prefixMappings=$prefixMappings, " +
            "useAbbreviatedSyntax=$useAbbreviatedSyntax, lineWidth=$lineWidth, jsonLdContext=$jsonLdContext, " +
            "jsonLdCompact=$jsonLdCompact, jsonLdFrame=$jsonLdFrame)"

    public companion object {
        /**
         * Default serialization options with pretty printing enabled.
         */
        public val DEFAULT: SerializationOptions = SerializationOptions()

        /**
         * Compact serialization options (no pretty printing, minimal output).
         */
        public val COMPACT: SerializationOptions = SerializationOptions(
            prettyPrint = false,
            useAbbreviatedSyntax = false,
            lineWidth = 0,
        )

        /**
         * Pretty-printed serialization options with wide lines.
         */
        public val PRETTY: SerializationOptions = SerializationOptions(
            prettyPrint = true,
            lineWidth = 120,
        )
    }

    /**
     * Builder for creating [SerializationOptions] with a fluent API.
     */
    public class Builder {
        public var prettyPrint: Boolean = true
        public var baseUri: String? = null
        public var prefixMappings: MutableMap<String, String> = mutableMapOf()
        public var useAbbreviatedSyntax: Boolean = true
        public var lineWidth: Int = 80
        public var jsonLdContext: String? = null
        public var jsonLdCompact: Boolean = false
        public var jsonLdFrame: String? = null

        /**
         * Add a prefix mapping.
         */
        public fun prefix(name: String, uri: String): Unit {
            prefixMappings[name] = uri
        }

        /**
         * Build the [SerializationOptions] instance.
         */
        public fun build(): SerializationOptions {
            return SerializationOptions(
                prettyPrint = prettyPrint,
                baseUri = baseUri,
                prefixMappings = prefixMappings.toMap(),
                useAbbreviatedSyntax = useAbbreviatedSyntax,
                lineWidth = lineWidth,
                jsonLdContext = jsonLdContext,
                jsonLdCompact = jsonLdCompact,
                jsonLdFrame = jsonLdFrame,
            )
        }
    }
}
