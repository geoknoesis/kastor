// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdfb

import com.geoknoesis.kastor.rdf.Iri
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32C
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

internal val RDFB_MAGIC: ByteArray = byteArrayOf(0x52, 0x44, 0x46, 0x42, 0x12, 0x01, 0x0D, 0x0A)
internal const val COMMON_HEADER_LEN: Int = 32
internal const val INDEXED_HEADER_LEN: Int = 64
internal const val SECTION_ALIGN: Int = 64

internal val IRI_RDF_FIRST: Iri = Iri("http://www.w3.org/1999/02/22-rdf-syntax-ns#first")
internal val IRI_RDF_REST: Iri = Iri("http://www.w3.org/1999/02/22-rdf-syntax-ns#rest")
internal val IRI_RDF_NIL: Iri = Iri("http://www.w3.org/1999/02/22-rdf-syntax-ns#nil")

internal fun crc32c(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
    val crc = CRC32C()
    crc.update(data, offset, length)
    return crc.value.toInt()
}

internal class ByteBufferWriter(initialCapacity: Int = 256) {
    private var buf: ByteArray = ByteArray(maxOf(initialCapacity, 16))
    var size: Int = 0
        private set

    private fun ensure(extra: Int) {
        val needed = size + extra
        if (needed <= buf.size) return
        var next = buf.size * 2
        while (next < needed) next *= 2
        buf = buf.copyOf(next)
    }

    fun writeByte(b: Int) {
        ensure(1)
        buf[size++] = b.toByte()
    }

    fun writeBytes(src: ByteArray, offset: Int = 0, length: Int = src.size - offset) {
        if (length == 0) return
        ensure(length)
        System.arraycopy(src, offset, buf, size, length)
        size += length
    }

    fun writeU16Le(v: Int) {
        ensure(2)
        buf[size++] = (v and 0xFF).toByte()
        buf[size++] = ((v ushr 8) and 0xFF).toByte()
    }

    fun writeU32Le(v: Int) {
        ensure(4)
        buf[size++] = (v and 0xFF).toByte()
        buf[size++] = ((v ushr 8) and 0xFF).toByte()
        buf[size++] = ((v ushr 16) and 0xFF).toByte()
        buf[size++] = ((v ushr 24) and 0xFF).toByte()
    }

    fun writeU64Le(v: Long) {
        ensure(8)
        for (shift in 0..56 step 8) {
            buf[size++] = ((v ushr shift) and 0xFFL).toByte()
        }
    }

    fun writeVarUInt(v: Long) {
        var x = v
        while (java.lang.Long.compareUnsigned(x, 0x80L) >= 0) {
            writeByte((x.toInt() and 0x7F) or 0x80)
            x = x ushr 7
        }
        writeByte(x.toInt())
    }

    fun writeVarUInt(v: Int) {
        writeVarUInt(v.toLong() and 0xFFFF_FFFFL)
    }

    fun writeVarInt(v: Long) {
        writeVarUInt((v shl 1) xor (v shr 63))
    }

    fun writeUtf8(s: String) {
        val bytes = s.toByteArray(StandardCharsets.UTF_8)
        writeVarUInt(bytes.size)
        writeBytes(bytes)
    }

    fun padTo(targetSize: Int) {
        if (targetSize <= size) return
        ensure(targetSize - size)
        buf.fill(0, size, targetSize)
        size = targetSize
    }

    fun rawBacking(): ByteArray = buf

    fun toByteArray(): ByteArray = buf.copyOf(size)
}

internal class ByteCursor(
    private val data: ByteArray,
    private val startOffset: Int = 0,
    private val endOffset: Int = data.size,
    private val canonical: Boolean = false
) {
    var pos: Int = startOffset
        private set

    val remaining: Int get() = endOffset - pos

    fun readU8(): Int {
        if (pos >= endOffset) {
            throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, pos, "Unexpected end of input reading u8")
        }
        return data[pos++].toInt() and 0xFF
    }

    fun readU16Le(): Int {
        ensureRemaining(2)
        val v = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
        pos += 2
        return v
    }

    fun readU32Le(): Int {
        ensureRemaining(4)
        val v = (data[pos].toInt() and 0xFF) or
            ((data[pos + 1].toInt() and 0xFF) shl 8) or
            ((data[pos + 2].toInt() and 0xFF) shl 16) or
            ((data[pos + 3].toInt() and 0xFF) shl 24)
        pos += 4
        return v
    }

    fun readU64Le(): Long {
        ensureRemaining(8)
        var v = 0L
        for (i in 0 until 8) {
            v = v or ((data[pos + i].toLong() and 0xFFL) shl (i * 8))
        }
        pos += 8
        return v
    }

    fun readBytes(len: Int): ByteArray {
        if (len < 0) throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, pos, "Negative byte length")
        ensureRemaining(len)
        val out = data.copyOfRange(pos, pos + len)
        pos += len
        return out
    }

    fun readVarUInt(): Long {
        val start = pos
        var out = 0L
        var shift = 0
        for (i in 0 until 10) {
            val b = readU8()
            if (i == 9 && b > 0x01) {
                throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, start, "varuint overflows u64")
            }
            if (canonical && i > 0 && b == 0) {
                throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, start, "Non-minimal overlong varuint")
            }
            out = out or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return out
            shift += 7
        }
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, start, "varuint exceeded 10 bytes")
    }

    fun readVarUIntInt(): Int {
        val start = pos
        val v = readVarUInt()
        if (java.lang.Long.compareUnsigned(v, Int.MAX_VALUE.toLong()) > 0) {
            throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, start, "varuint exceeds signed Int")
        }
        return v.toInt()
    }

    fun readVarInt(): Long {
        val z = readVarUInt()
        return (z ushr 1) xor -(z and 1L)
    }

    fun readUtf8(): String {
        val start = pos
        val len = readVarUIntInt()
        ensureRemaining(len)
        val decoded = decodeStrictUtf8(data, pos, len, start)
        pos += len
        return decoded
    }

    /**
     * [count], after checking that [count] entries of at least [entryBytes] bytes each fit in what is left.
     * Every count read from a document goes through this (or [safeCap]) before it sizes an allocation, so a
     * few crafted bytes cannot ask for gigabytes.
     */
    fun requireCount(count: Int, entryBytes: Int, what: String): Int {
        if (count < 0 || count.toLong() * entryBytes > remaining) {
            throw RdfbException(
                RdfbErrorCode.MALFORMED_SYNTAX,
                pos,
                "$what: declared count ${count.toLong() and 0xFFFF_FFFFL} does not fit in the $remaining bytes left"
            )
        }
        return count
    }

    fun safeCap(declared: Int, minEntryBytes: Int): Int {
        val maxPossible = if (minEntryBytes <= 0) remaining else remaining / minEntryBytes
        return minOf(maxOf(declared, 0), maxPossible, 1 shl 20)
    }

    private fun ensureRemaining(needed: Int) {
        if (needed < 0 || needed > remaining) {
            throw RdfbException(
                RdfbErrorCode.MALFORMED_SYNTAX,
                pos,
                "Unexpected end of input: needed $needed bytes, $remaining remaining"
            )
        }
    }
}

internal fun decodeStrictUtf8(bytes: ByteArray, offset: Int, length: Int, errPos: Int): String {
    if (length == 0) return ""
    val decoder = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
    return try {
        decoder.decode(ByteBuffer.wrap(bytes, offset, length)).toString()
    } catch (e: CharacterCodingException) {
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, errPos, "Invalid UTF-8 byte sequence", e)
    }
}

internal fun compressPayload(raw: ByteArray, codec: RdfbCodec): ByteArray = when (codec) {
    RdfbCodec.NONE -> raw.copyOf()
    RdfbCodec.ZLIB -> {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION)
        try {
            deflater.setInput(raw)
            deflater.finish()
            val out = ByteArrayOutputStream(raw.size / 2 + 16)
            val tmp = ByteArray(8192)
            while (!deflater.finished()) {
                val n = deflater.deflate(tmp)
                if (n > 0) out.write(tmp, 0, n)
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }
}

internal fun decompressPayload(
    compressed: ByteArray,
    offset: Int,
    length: Int,
    expectedUncompressed: Int,
    codec: RdfbCodec,
    limits: RdfbLimits
): ByteArray {
    if (expectedUncompressed < 0 || expectedUncompressed > limits.maxUncompressedBytes) {
        throw RdfbException(
            RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED,
            offset,
            "Declared uncompressed size $expectedUncompressed exceeds limit ${limits.maxUncompressedBytes}"
        )
    }
    if (codec == RdfbCodec.NONE) {
        if (length != expectedUncompressed) {
            throw RdfbException(
                RdfbErrorCode.MALFORMED_SYNTAX,
                offset,
                "Uncompressed payload length mismatch: declared $expectedUncompressed, actual $length"
            )
        }
        return compressed.copyOfRange(offset, offset + length)
    }
    val denom = maxOf(length, 1).toLong()
    if (expectedUncompressed > 4096 && expectedUncompressed.toLong() > denom * limits.maxDecompressionRatio.toLong()) {
        throw RdfbException(
            RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED,
            offset,
            "Decompression ratio exceeds limit ${limits.maxDecompressionRatio}x ($expectedUncompressed / $denom)"
        )
    }
    val inflater = Inflater()
    try {
        inflater.setInput(compressed, offset, length)
        val out = ByteArray(expectedUncompressed)
        var total = 0
        while (!inflater.finished()) {
            if (total == expectedUncompressed) {
                val extra = ByteArray(1)
                val probe = inflater.inflate(extra)
                if (probe > 0) {
                    throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, offset, "Decompressed size exceeds declared length")
                }
                if (inflater.needsInput() || inflater.needsDictionary()) break
            } else {
                val n = inflater.inflate(out, total, expectedUncompressed - total)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                total += n
            }
        }
        if (!inflater.finished() || total != expectedUncompressed) {
            throw RdfbException(
                RdfbErrorCode.MALFORMED_SYNTAX,
                offset,
                "Decompressed size mismatch: expected $expectedUncompressed, got $total"
            )
        }
        return out
    } catch (e: DataFormatException) {
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, offset, "Zlib decode failed: ${e.message}", e)
    } finally {
        inflater.end()
    }
}

internal fun peekHeaderInternal(bytes: ByteArray): Pair<RdfbHeader, Int> {
    if (bytes.size < COMMON_HEADER_LEN) {
        throw RdfbException(RdfbErrorCode.INVALID_MAGIC_OR_VERSION, 0, "Input too short for 32-byte header")
    }
    for (i in 0 until 8) {
        if (bytes[i] != RDFB_MAGIC[i]) {
            throw RdfbException(RdfbErrorCode.INVALID_MAGIC_OR_VERSION, 0, "Invalid RDF-B 1.2 magic/version signature")
        }
    }
    val cur = ByteCursor(bytes, 8, COMMON_HEADER_LEN, canonical = false)
    val storedCrc = readU32LeAt(bytes, 28)
    val actualCrc = crc32c(bytes, 0, 28)
    if (storedCrc != actualCrc) {
        throw RdfbException(
            RdfbErrorCode.CHECKSUM_MISMATCH,
            28,
            "Header CRC-32C mismatch: stored 0x%08X, computed 0x%08X".format(storedCrc, actualCrc)
        )
    }
    val profile = RdfbProfile.fromByte(cur.readU8())
    val codec = RdfbCodec.fromByte(cur.readU8())
    val flagBits = cur.readU16Le()
    validateHeaderFlags(flagBits)
    val presetId = cur.readU16Le()
    val headerExtLen = cur.readU16Le()
    val quadCount = cur.readU64Le()
    if (quadCount < 0) {
        throw RdfbException(RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED, 16, "quad_count exceeds 2^63 - 1")
    }
    val metadataLen = cur.readU32Le()
    val expectedExt = if (profile == RdfbProfile.COMPACT) 0 else 32
    if (headerExtLen != expectedExt) {
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, 14, "Unexpected header_ext_len $headerExtLen")
    }
    if ((flagBits and RdfbFlags.HAS_METADATA) == 0 && metadataLen != 0) {
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, 24, "metadata_len > 0 without FLAG_HAS_METADATA")
    }
    val metaStart = COMMON_HEADER_LEN + headerExtLen
    val metaEndLong = metaStart.toLong() + metadataLen.toLong()
    if (metadataLen < 0 || metaEndLong > bytes.size.toLong()) {
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, metaStart, "Truncated Metadata TLV section")
    }
    val metaEnd = metaEndLong.toInt()
    val metadata = if (metadataLen > 0) {
        parseMetadataTlv(bytes, metaStart, metaEnd, (flagBits and RdfbFlags.CANONICAL) != 0)
    } else {
        emptyList()
    }
    return Pair(
        RdfbHeader(profile, codec, flagBits, presetId, headerExtLen, quadCount, metadataLen, storedCrc, metadata),
        metaEnd
    )
}

private fun validateHeaderFlags(flagBits: Int) {
    if ((flagBits and RdfbFlags.KNOWN_MASK.inv()) != 0) {
        throw RdfbException(RdfbErrorCode.UNSUPPORTED_FEATURE, 10, "Reserved header flag bits set: 0x%04X".format(flagBits))
    }
    if ((flagBits and RdfbFlags.GENERALIZED) != 0) {
        throw RdfbException(RdfbErrorCode.UNSUPPORTED_FEATURE, 10, "Generalized RDF-B mode is not supported")
    }
    if ((flagBits and RdfbFlags.IDS_64BIT) != 0) {
        throw RdfbException(RdfbErrorCode.UNSUPPORTED_FEATURE, 10, "64-bit TermID Indexed Profile is not supported in v1")
    }
}

internal fun writeCommonHeader(
    out: ByteBufferWriter,
    profile: RdfbProfile,
    codec: RdfbCodec,
    flagBits: Int,
    presetId: Int,
    headerExtLen: Int,
    quadCount: Long,
    metadataLen: Int
) {
    val start = out.size
    out.writeBytes(RDFB_MAGIC)
    out.writeByte(profile.code)
    out.writeByte(codec.code)
    out.writeU16Le(flagBits)
    out.writeU16Le(presetId)
    out.writeU16Le(headerExtLen)
    out.writeU64Le(quadCount)
    out.writeU32Le(metadataLen)
    val crc = crc32c(out.rawBacking(), start, 28)
    out.writeU32Le(crc)
}

internal fun encodeMetadataTlv(records: List<RdfbMetadataRecord>, canonical: Boolean): ByteArray {
    if (records.isEmpty()) return ByteArray(0)
    val ordered = if (canonical) records.sortedBy { it.tag } else records
    val out = ByteBufferWriter(64)
    for (r in ordered) {
        out.writeU16Le(r.tag)
        out.writeVarUInt(r.value.size)
        out.writeBytes(r.value)
    }
    return out.toByteArray()
}

private fun parseMetadataTlv(bytes: ByteArray, start: Int, end: Int, canonical: Boolean): List<RdfbMetadataRecord> {
    val cur = ByteCursor(bytes, start, end, canonical)
    val out = ArrayList<RdfbMetadataRecord>()
    var prevTag = -1
    while (cur.remaining > 0) {
        val tag = cur.readU16Le()
        if (canonical && prevTag >= 0 && tag < prevTag) {
            throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Metadata TLV tags not sorted in canonical mode")
        }
        prevTag = tag
        val len = cur.readVarUIntInt()
        out.add(RdfbMetadataRecord(tag, cur.readBytes(len)))
    }
    return out
}

internal fun resolvePreset(header: RdfbHeader, customPresets: List<RdfbPreset>): RdfbPreset = when {
    header.presetId == RdfbPreset.PRESET_NONE -> RdfbPreset.NONE
    header.presetId == RdfbPreset.PRESET_W3C_CORE_V1 -> RdfbPreset.W3C_CORE_V1
    header.presetId >= RdfbPreset.PRESET_DOMAIN_START -> {
        val desc = header.metadataValue(RdfbMetaTag.PRESET_DESCRIPTOR)
            ?: throw RdfbException(
                RdfbErrorCode.UNSUPPORTED_PRESET,
                12,
                "Domain preset 0x%04X missing Metadata TLV 0x0003".format(header.presetId)
            )
        val cur = ByteCursor(desc, 0, desc.size, canonical = false)
        val iri = cur.readUtf8()
        val sha = cur.readBytes(32)
        customPresets.firstOrNull { it.id == header.presetId && it.iri == iri && it.sha256Equals(sha) }
            ?: throw RdfbException(
                RdfbErrorCode.UNSUPPORTED_PRESET,
                12,
                "Unrecognized or mismatched offline domain preset 0x%04X ($iri)".format(header.presetId)
            )
    }
    else -> throw RdfbException(
        RdfbErrorCode.UNSUPPORTED_PRESET,
        12,
        "Unknown preset_id 0x%04X".format(header.presetId)
    )
}

internal fun makePresetDescriptorTlv(preset: RdfbPreset): RdfbMetadataRecord {
    val w = ByteBufferWriter(preset.iri.length + 36)
    w.writeUtf8(preset.iri)
    w.writeBytes(preset.sha256)
    return RdfbMetadataRecord(RdfbMetaTag.PRESET_DESCRIPTOR, w.toByteArray())
}

internal fun readU32LeAt(bytes: ByteArray, offset: Int): Int =
    (bytes[offset].toInt() and 0xFF) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
        ((bytes[offset + 3].toInt() and 0xFF) shl 24)
