// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdfb

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfErrorCode
import com.geoknoesis.kastor.rdf.RdfExtensionException
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTriple
import java.nio.file.Path

/**
 * Physical RDF-B 1.2 profile identifier (`profile_id` at byte offset 8).
 */
public enum class RdfbProfile(public val code: Int) {
    /** Compact Profile (`0x01`): high-compression wire interchange & transport format. */
    COMPACT(0x01),

    /** Indexed Profile (`0x02`): 64-byte-aligned directly queryable RDF 1.2 binary database. */
    INDEXED(0x02);

    public companion object {
        /** Resolves a wire `profile_id` byte to an [RdfbProfile]. */
        public fun fromByte(byteValue: Int): RdfbProfile = when (byteValue) {
            0x01 -> COMPACT
            0x02 -> INDEXED
            else -> throw RdfbException(
                RdfbErrorCode.UNSUPPORTED_PROFILE,
                8,
                "Unsupported RDF-B profile_id 0x%02X".format(byteValue)
            )
        }
    }
}

/**
 * Payload / dictionary block compression codec identifier (`codec_id` at byte offset 9).
 */
public enum class RdfbCodec(public val code: Int) {
    /** No secondary compression (`0x00`). Fastest decode and deterministic cross-implementation bytes. */
    NONE(0x00),

    /** Standard RFC 1950 Zlib DEFLATE compression (`0x01`). Zero third-party JVM dependencies. */
    ZLIB(0x01);

    public companion object {
        /** Resolves a wire `codec_id` byte to an [RdfbCodec]. */
        public fun fromByte(byteValue: Int): RdfbCodec = when (byteValue) {
            0x00 -> NONE
            0x01 -> ZLIB
            else -> throw RdfbException(
                RdfbErrorCode.UNSUPPORTED_CODEC,
                9,
                "Unsupported RDF-B codec_id 0x%02X".format(byteValue)
            )
        }
    }
}

/** Header flag bit constants (`flags` uint16 at byte offset 10..12). */
public object RdfbFlags {
    public const val CANONICAL: Int = 0x0001
    public const val DATASET: Int = 0x0002
    public const val TRIPLE_TERMS: Int = 0x0004
    public const val DIR_LANG: Int = 0x0008
    public const val LIST_SUGAR: Int = 0x0010
    public const val IDS_64BIT: Int = 0x0020
    public const val HAS_METADATA: Int = 0x0040
    public const val GENERALIZED: Int = 0x0080
    public const val KNOWN_MASK: Int = 0x00FF
}

/** Standard uncompressed Metadata TLV tags (RDF-B 1.2 §3.3). */
public object RdfbMetaTag {
    public const val DATASET_IRI: Int = 0x0001
    public const val BASE_IRI: Int = 0x0002
    public const val PRESET_DESCRIPTOR: Int = 0x0003
    public const val HEADER_RDF_COMPACT: Int = 0x0004
    public const val CONTENT_SHA256: Int = 0x0005
    public const val SIGNATURE_ENVELOPE: Int = 0x0006
    public const val MAX_TRIPLE_DEPTH: Int = 0x0007
    public const val INDEX_MASK: Int = 0x0008
}

/** Embedded permutation bitmask for Indexed Profile (`index_mask`). */
public object RdfbIndexMask {
    public const val SPO: Int = 0x0001
    public const val POS: Int = 0x0002
    public const val OSP: Int = 0x0004
    public const val TT_FWD: Int = 0x0010
    public const val DICT_STATS: Int = 0x0020
    public const val FULL_COVER: Int = SPO or POS or OSP or DICT_STATS
}

/** Structured RDF-B 1.2 error categories (spec §9.1). */
public enum class RdfbErrorCode {
    INVALID_MAGIC_OR_VERSION,
    CHECKSUM_MISMATCH,
    UNSUPPORTED_PROFILE,
    UNSUPPORTED_CODEC,
    UNSUPPORTED_PRESET,
    UNSUPPORTED_FEATURE,
    RESOURCE_LIMIT_EXCEEDED,
    MALFORMED_SYNTAX,
    SYNTAX_TERM_POSITION
}

/**
 * Exception raised when encoding, decoding, or validating an RDF-B 1.2 document fails.
 *
 * @property code Structured error category.
 * @property offset Byte offset where the failure was detected (or 0 when not offset-specific).
 */
public class RdfbException(
    public val code: RdfbErrorCode,
    public val offset: Int,
    message: String,
    cause: Throwable? = null
) : RdfExtensionException("RDF-B $code at byte $offset: $message", RdfErrorCode.FORMAT_PARSE_ERROR, cause)

/**
 * Resource limits enforced on untrusted RDF-B 1.2 inputs (spec §10.1).
 */
public data class RdfbLimits(
    public val maxUncompressedBytes: Int = 256 * 1024 * 1024,
    public val maxDecompressionRatio: Int = 64,
    public val maxQuads: Long = 50_000_000L,
    public val maxListLength: Int = 65_536,
    public val maxNestingDepth: Int = 64,
    public val strictValidation: Boolean = true
) {
    /** Returns a mutable [Builder] initialized from these limits. */
    public fun toBuilder(): Builder = Builder(this)

    /** ABI-safe fluent builder for [RdfbLimits]. */
    public class Builder public constructor(source: RdfbLimits = DEFAULT) {
        private var maxUncompressedBytes: Int = source.maxUncompressedBytes
        private var maxDecompressionRatio: Int = source.maxDecompressionRatio
        private var maxQuads: Long = source.maxQuads
        private var maxListLength: Int = source.maxListLength
        private var maxNestingDepth: Int = source.maxNestingDepth
        private var strictValidation: Boolean = source.strictValidation

        /** Sets the maximum uncompressed payload size in bytes. */
        public fun maxUncompressedBytes(value: Int): Builder = apply { maxUncompressedBytes = value }

        /** Sets the maximum allowed decompression expansion ratio. */
        public fun maxDecompressionRatio(value: Int): Builder = apply { maxDecompressionRatio = value }

        /** Sets the maximum quad count accepted from an input document. */
        public fun maxQuads(value: Long): Builder = apply { maxQuads = value }

        /** Sets the maximum RDF collection list length. */
        public fun maxListLength(value: Int): Builder = apply { maxListLength = value }

        /** Sets the maximum RDF 1.2 triple-term nesting depth. */
        public fun maxNestingDepth(value: Int): Builder = apply { maxNestingDepth = value }

        /** Sets whether strict structural validation is enabled. */
        public fun strictValidation(value: Boolean): Builder = apply { strictValidation = value }

        /** Builds an immutable [RdfbLimits]. */
        public fun build(): RdfbLimits = RdfbLimits(
            maxUncompressedBytes = maxUncompressedBytes,
            maxDecompressionRatio = maxDecompressionRatio,
            maxQuads = maxQuads,
            maxListLength = maxListLength,
            maxNestingDepth = maxNestingDepth,
            strictValidation = strictValidation,
        )
    }

    public companion object {
        /** Default production-safe decoding limits. */
        public val DEFAULT: RdfbLimits = RdfbLimits()

        /** Returns a fresh [Builder] initialized with [DEFAULT]. */
        @JvmStatic
        public fun builder(): Builder = Builder()
    }
}

/**
 * One uncompressed Metadata TLV record stored immediately after the header.
 */
public class RdfbMetadataRecord(
    public val tag: Int,
    value: ByteArray
) {
    public val value: ByteArray = value.copyOf()

    public override fun equals(other: Any?): Boolean =
        other is RdfbMetadataRecord && tag == other.tag && value.contentEquals(other.value)

    public override fun hashCode(): Int = 31 * tag + value.contentHashCode()

    public override fun toString(): String = "RdfbMetadataRecord(tag=0x%04X, bytes=%d)".format(tag, value.size)
}

/**
 * Parsed 32-byte Common RDF-B 1.2 Header plus optional uncompressed Metadata TLV records.
 */
public data class RdfbHeader(
    public val profile: RdfbProfile,
    public val codec: RdfbCodec,
    public val flags: Int,
    public val presetId: Int,
    public val headerExtLen: Int,
    public val quadCount: Long,
    public val metadataLen: Int,
    public val headerCrc32c: Int,
    public val metadata: List<RdfbMetadataRecord>
) {
    public val isCanonical: Boolean get() = (flags and RdfbFlags.CANONICAL) != 0
    public val isDataset: Boolean get() = (flags and RdfbFlags.DATASET) != 0
    public val hasTripleTerms: Boolean get() = (flags and RdfbFlags.TRIPLE_TERMS) != 0

    /** Returns a copy of the payload of the first Metadata TLV record matching [tag], or null. */
    public fun metadataValue(tag: Int): ByteArray? =
        metadata.firstOrNull { it.tag == tag }?.value?.copyOf()
}

/**
 * An RDF 1.2 quad: a [triple] belonging either to the default graph (`graph == null`)
 * or a named graph identified by an [Iri] or [com.geoknoesis.kastor.rdf.BlankNode].
 */
public data class RdfbQuad(
    public val triple: RdfTriple,
    public val graph: RdfResource? = null
)

/**
 * In-memory decoded RDF 1.2 dataset preserving default graph triples and named graphs
 * (including blank-node named graphs).
 */
public data class RdfbDataset(
    public val defaultGraph: RdfGraph,
    public val namedGraphs: Map<RdfResource, RdfGraph>
) {
    /** Returns all quads across the default graph and every named graph. */
    public fun allQuads(): List<RdfbQuad> {
        val out = ArrayList<RdfbQuad>()
        for (t in defaultGraph.getTriples()) out.add(RdfbQuad(t, null))
        for ((g, gr) in namedGraphs) {
            for (t in gr.getTriples()) out.add(RdfbQuad(t, g))
        }
        return out
    }
}

/** Per-predicate cardinality statistics embedded in Indexed Profile `DICT_STATS`. */
public data class RdfbPredicateStats(
    public val triples: Long,
    public val distinctSubjects: Long,
    public val distinctObjects: Long
)

/** Encoding options for **Compact Profile (`0x01`)**. */
public data class RdfbCompactOptions(
    public val codec: RdfbCodec = RdfbCodec.NONE,
    public val canonical: Boolean = true,
    public val listSugar: Boolean = true,
    public val preset: RdfbPreset = RdfbPreset.W3C_CORE_V1,
    public val metadata: List<RdfbMetadataRecord> = emptyList()
) {
    /** Returns a mutable [Builder] initialized from these options. */
    public fun toBuilder(): Builder = Builder(this)

    /** ABI-safe fluent builder for [RdfbCompactOptions]. */
    public class Builder public constructor(source: RdfbCompactOptions = DEFAULT) {
        private var codec: RdfbCodec = source.codec
        private var canonical: Boolean = source.canonical
        private var listSugar: Boolean = source.listSugar
        private var preset: RdfbPreset = source.preset
        private var metadata: List<RdfbMetadataRecord> = source.metadata.toList()

        /** Sets the compression codec. */
        public fun codec(value: RdfbCodec): Builder = apply { codec = value }

        /** Sets whether canonical deterministic encoding is enabled. */
        public fun canonical(value: Boolean): Builder = apply { canonical = value }

        /** Sets whether RDF list sugar compression is enabled. */
        public fun listSugar(value: Boolean): Builder = apply { listSugar = value }

        /** Sets the vocabulary dictionary preset. */
        public fun preset(value: RdfbPreset): Builder = apply { preset = value }

        /** Sets the uncompressed header metadata records. */
        public fun metadata(value: List<RdfbMetadataRecord>): Builder = apply { metadata = value.toList() }

        /** Builds an immutable [RdfbCompactOptions]. */
        public fun build(): RdfbCompactOptions = RdfbCompactOptions(
            codec = codec,
            canonical = canonical,
            listSugar = listSugar,
            preset = preset,
            metadata = metadata,
        )
    }

    public companion object {
        /** Canonical uncompressed Compact Profile with W3C Core Preset v1. */
        public val DEFAULT: RdfbCompactOptions = RdfbCompactOptions()

        /** Returns a fresh [Builder] initialized with [DEFAULT]. */
        @JvmStatic
        public fun builder(): Builder = Builder()
    }
}

/** Encoding options for **Indexed Profile (`0x02`)**. */
public data class RdfbIndexOptions(
    public val codec: RdfbCodec = RdfbCodec.NONE,
    public val indexMask: Int = RdfbIndexMask.FULL_COVER,
    public val blockFanoutLog2: Int = 6,
    public val canonical: Boolean = true,
    public val preset: RdfbPreset = RdfbPreset.W3C_CORE_V1,
    public val metadata: List<RdfbMetadataRecord> = emptyList()
) {
    /** Returns a mutable [Builder] initialized from these options. */
    public fun toBuilder(): Builder = Builder(this)

    /** ABI-safe fluent builder for [RdfbIndexOptions]. */
    public class Builder public constructor(source: RdfbIndexOptions = DEFAULT) {
        private var codec: RdfbCodec = source.codec
        private var indexMask: Int = source.indexMask
        private var blockFanoutLog2: Int = source.blockFanoutLog2
        private var canonical: Boolean = source.canonical
        private var preset: RdfbPreset = source.preset
        private var metadata: List<RdfbMetadataRecord> = source.metadata.toList()

        /** Sets the compression codec. */
        public fun codec(value: RdfbCodec): Builder = apply { codec = value }

        /** Sets the permutation bitmask (see [RdfbIndexMask]). */
        public fun indexMask(value: Int): Builder = apply { indexMask = value }

        /** Sets the log2 block fanout for index pages. */
        public fun blockFanoutLog2(value: Int): Builder = apply { blockFanoutLog2 = value }

        /** Sets whether canonical deterministic encoding is enabled. */
        public fun canonical(value: Boolean): Builder = apply { canonical = value }

        /** Sets the vocabulary dictionary preset. */
        public fun preset(value: RdfbPreset): Builder = apply { preset = value }

        /** Sets the uncompressed header metadata records. */
        public fun metadata(value: List<RdfbMetadataRecord>): Builder = apply { metadata = value.toList() }

        /** Builds an immutable [RdfbIndexOptions]. */
        public fun build(): RdfbIndexOptions = RdfbIndexOptions(
            codec = codec,
            indexMask = indexMask,
            blockFanoutLog2 = blockFanoutLog2,
            canonical = canonical,
            preset = preset,
            metadata = metadata,
        )
    }

    public companion object {
        /** Canonical full-cover `{SPO, POS, OSP, DICT_STATS}` Indexed Profile with W3C Core Preset v1. */
        public val DEFAULT: RdfbIndexOptions = RdfbIndexOptions()

        /** Returns a fresh [Builder] initialized with [DEFAULT]. */
        @JvmStatic
        public fun builder(): Builder = Builder()
    }
}

/**
 * Top-level entry point for encoding, decoding, inspecting, and querying **RDF-B 1.2**
 * Compact (`0x01`) and Indexed (`0x02`) binary documents.
 */
public object Rdfb {
    /** Peeks the 32-byte Common Header and uncompressed Metadata TLVs in O(1) time. */
    @JvmStatic
    public fun peekHeader(bytes: ByteArray): RdfbHeader = peekHeaderInternal(bytes).first

    /** Encodes an [RdfGraph] into **Compact Profile (`0x01`)** bytes. */
    @JvmStatic
    @JvmOverloads
    public fun encodeCompact(
        graph: RdfGraph,
        options: RdfbCompactOptions = RdfbCompactOptions.DEFAULT
    ): ByteArray = encodeCompactQuads(graph.getTriples().map { RdfbQuad(it, null) }, options)

    /** Encodes a list of RDF 1.2 quads into **Compact Profile (`0x01`)** bytes. */
    @JvmStatic
    @JvmOverloads
    public fun encodeCompact(
        quads: List<RdfbQuad>,
        options: RdfbCompactOptions = RdfbCompactOptions.DEFAULT
    ): ByteArray = encodeCompactQuads(quads, options)

    /** Decodes a **Compact Profile (`0x01`)** document into RDF 1.2 quads. */
    @JvmStatic
    @JvmOverloads
    public fun decodeCompactQuads(
        bytes: ByteArray,
        limits: RdfbLimits = RdfbLimits.DEFAULT,
        customPresets: List<RdfbPreset> = emptyList()
    ): List<RdfbQuad> = decodeCompactBytes(bytes, limits, customPresets)

    /** Decodes a **Compact Profile (`0x01`)** document into an [RdfbDataset]. */
    @JvmStatic
    @JvmOverloads
    public fun decodeCompactDataset(
        bytes: ByteArray,
        limits: RdfbLimits = RdfbLimits.DEFAULT,
        customPresets: List<RdfbPreset> = emptyList()
    ): RdfbDataset = quadsToDataset(decodeCompactBytes(bytes, limits, customPresets))

    /** Encodes an [RdfGraph] into a 64-byte-aligned **Indexed Profile (`0x02`)** binary database. */
    @JvmStatic
    @JvmOverloads
    public fun encodeIndexed(
        graph: RdfGraph,
        options: RdfbIndexOptions = RdfbIndexOptions.DEFAULT
    ): ByteArray = encodeIndexedQuads(graph.getTriples().map { RdfbQuad(it, null) }, options)

    /** Encodes RDF 1.2 quads into a 64-byte-aligned **Indexed Profile (`0x02`)** binary database. */
    @JvmStatic
    @JvmOverloads
    public fun encodeIndexed(
        quads: List<RdfbQuad>,
        options: RdfbIndexOptions = RdfbIndexOptions.DEFAULT
    ): ByteArray = encodeIndexedQuads(quads, options)

    /** Opens an **Indexed Profile (`0x02`)** binary database from bytes for direct querying. */
    @JvmStatic
    @JvmOverloads
    public fun openIndex(
        bytes: ByteArray,
        limits: RdfbLimits = RdfbLimits.DEFAULT,
        customPresets: List<RdfbPreset> = emptyList()
    ): RdfbIndex = RdfbIndex.fromBytes(bytes, limits, customPresets)

    /** Opens an **Indexed Profile (`0x02`)** binary database from a filesystem [Path]. */
    @JvmStatic
    @JvmOverloads
    public fun openIndex(
        path: Path,
        limits: RdfbLimits = RdfbLimits.DEFAULT,
        customPresets: List<RdfbPreset> = emptyList()
    ): RdfbIndex = RdfbIndex.open(path, limits, customPresets)

    /** Decodes any RDF-B 1.2 document (Compact or Indexed) into RDF 1.2 quads. */
    @JvmStatic
    @JvmOverloads
    public fun decodeAnyQuads(
        bytes: ByteArray,
        limits: RdfbLimits = RdfbLimits.DEFAULT,
        customPresets: List<RdfbPreset> = emptyList()
    ): List<RdfbQuad> {
        val header = peekHeader(bytes)
        return when (header.profile) {
            RdfbProfile.COMPACT -> decodeCompactBytes(bytes, limits, customPresets)
            RdfbProfile.INDEXED -> RdfbIndex.fromBytes(bytes, limits, customPresets).allQuads()
        }
    }

    /** Decodes any RDF-B 1.2 document (Compact or Indexed) into an [RdfbDataset]. */
    @JvmStatic
    @JvmOverloads
    public fun decodeAnyDataset(
        bytes: ByteArray,
        limits: RdfbLimits = RdfbLimits.DEFAULT,
        customPresets: List<RdfbPreset> = emptyList()
    ): RdfbDataset = quadsToDataset(decodeAnyQuads(bytes, limits, customPresets))
}
