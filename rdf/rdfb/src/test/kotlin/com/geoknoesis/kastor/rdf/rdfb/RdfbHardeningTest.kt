// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdfb

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Reading documents that lie about their own sizes, structure or layout: the reader refuses them with an
 * [RdfbException], quickly and without allocating what the document claims.
 */
class RdfbHardeningTest {

    private fun fixture(name: String): ByteArray {
        val stream = javaClass.getResourceAsStream("/parity/$name")
        assertNotNull(stream, "Missing fixture /parity/$name")
        return stream.use { it.readBytes() }
    }

    private fun u32(bytes: ByteArray, at: Int): Int = readU32LeAt(bytes, at)

    private fun putU32(bytes: ByteArray, at: Int, v: Int) {
        for (i in 0 until 4) bytes[at + i] = (v ushr (8 * i)).toByte()
    }

    private fun putU64(bytes: ByteArray, at: Int, v: Long) {
        for (i in 0 until 8) bytes[at + i] = (v ushr (8 * i)).toByte()
    }

    /** Recomputes the header CRC-32C (bytes 28..31) and, for an Indexed file, the whole-file CRC-32C. */
    private fun reseal(bytes: ByteArray, indexed: Boolean) {
        putU32(bytes, 28, crc32c(bytes, 0, 28))
        if (indexed) putU32(bytes, bytes.size - 4, crc32c(bytes, 0, bytes.size - 4))
    }

    private fun assertRefused(code: RdfbErrorCode, limits: RdfbLimits = RdfbLimits.DEFAULT, bytes: () -> ByteArray): RdfbException {
        val e = assertFailsWith<RdfbException> { Rdfb.decodeAnyQuads(bytes(), limits) }
        assertEquals(code, e.code, e.message)
        return e
    }

    // ---- layout ----

    @Test
    fun `paged Indexed file is refused instead of misread`() {
        val e = assertRefused(RdfbErrorCode.UNSUPPORTED_FEATURE) { fixture("paged-indexed-demo.rdfb") }
        assertTrue(e.message!!.contains("paged"), e.message)
    }

    // ---- counts that do not fit ----

    private val dictOffset = 48
    private val graphDirOffset = 56

    @Test
    fun `predicate count larger than the document is refused before it sizes an array`() {
        assertRefused(RdfbErrorCode.MALFORMED_SYNTAX) {
            fixture("parity-indexed-none.rdfb").also { bytes ->
                val dict = u32(bytes, dictOffset)
                putU32(bytes, dict + 32, 0x7FFF_FFF0) // DictBands.predCount
                reseal(bytes, indexed = true)
            }
        }.also { assertTrue(it.message!!.contains("does not fit"), it.message) }
    }

    @Test
    fun `graph count larger than the document is refused`() {
        assertRefused(RdfbErrorCode.MALFORMED_SYNTAX) {
            fixture("parity-indexed-none.rdfb").also { bytes ->
                putU32(bytes, u32(bytes, graphDirOffset), -1) // 4,294,967,295 graphs
                reseal(bytes, indexed = true)
            }
        }.also { assertTrue(it.message!!.contains("does not fit"), it.message) }
    }

    @Test
    fun `section count larger than the document is refused`() {
        assertRefused(RdfbErrorCode.MALFORMED_SYNTAX) {
            fixture("parity-indexed-none.rdfb").also { bytes ->
                putU32(bytes, 32, -1) // section_count 4,294,967,295; 32 * count must not wrap
                reseal(bytes, indexed = true)
            }
        }
    }

    // ---- header counts ----

    @Test
    fun `quad count that disagrees with the graphs is refused`() {
        assertRefused(RdfbErrorCode.MALFORMED_SYNTAX) {
            fixture("parity-indexed-none.rdfb").also { bytes ->
                putU64(bytes, 16, 3)
                reseal(bytes, indexed = true)
            }
        }.also { assertTrue(it.message!!.contains("quad_count"), it.message) }
    }

    @Test
    fun `quad count above 2^63 is refused`() {
        assertRefused(RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED) {
            fixture("parity-indexed-none.rdfb").also { bytes ->
                putU64(bytes, 16, Long.MIN_VALUE)
                reseal(bytes, indexed = true)
            }
        }
    }

    @Test
    fun `caller's limits reach the compressed dictionary blocks`() {
        // Every string block of this file is more than 4 bytes once decoded.
        assertRefused(RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED, RdfbLimits(maxUncompressedBytes = 4)) { fixture("parity-indexed-zlib.rdfb") }
    }

    // ---- triple terms ----

    private fun bands(): DictBands = DictBands(
        b0PresetEnd = 0, b1SoEnd = 1, b2SOnlyEnd = 1, b3BnodeEnd = 1, b4OOnlyEnd = 2,
        b5LitEnd = 2, b6TtEnd = 4, b7POnlyEnd = 5, predCount = 1,
        l5aIntEnd = 2, l5bDblEnd = 2, l5cBoolEnd = 2, l5eHexEnd = 2, l5fStrEnd = 2, l5gLangEnd = 2, l5hTypedEnd = 2
    )

    /** Band 6 with two triple terms: ids 2 and 3. [objects] are their object IDs, [subjects] their subjects. */
    private fun tripleTerms(subjects: IntArray, objects: IntArray): ByteCursor {
        val w = ByteBufferWriter()
        w.writeVarUInt(2)
        w.writeU16Le(1)
        for (off in intArrayOf(0, 1, 2)) w.writeU32Le(off)
        for (v in subjects) w.writeU32Le(v)
        for (v in intArrayOf(4, 4)) w.writeU32Le(v) // predicate IDs
        for (v in objects) w.writeU32Le(v)
        val b = w.toByteArray()
        return ByteCursor(b, 0, b.size, canonical = false)
    }

    @Test
    fun `well-formed triple term table is read`() {
        val t = TripleTermTable.readFrom(tripleTerms(intArrayOf(0, 1), intArrayOf(1, 2)), bands()) // 3 -> 2: earlier
        assertEquals(2, t.ts.size)
    }

    @Test
    fun `triple term that refers to itself is refused`() {
        val e = assertFailsWith<RdfbException> { TripleTermTable.readFrom(tripleTerms(intArrayOf(0, 1), intArrayOf(1, 3)), bands()) }
        assertTrue(e.message!!.contains("Cyclic"), e.message)
    }

    @Test
    fun `triple term that refers to a later one is refused`() {
        assertFailsWith<RdfbException> { TripleTermTable.readFrom(tripleTerms(intArrayOf(0, 1), intArrayOf(3, 1)), bands()) }
    }

    @Test
    fun `triple term with a triple term as subject is refused`() {
        val e = assertFailsWith<RdfbException> { TripleTermTable.readFrom(tripleTerms(intArrayOf(0, 2), intArrayOf(1, 1)), bands()) }
        assertTrue(e.message!!.contains("subject"), e.message)
    }

    @Test
    fun `triple term with an object beyond the dictionary is refused`() {
        assertFailsWith<RdfbException> { TripleTermTable.readFrom(tripleTerms(intArrayOf(0, 1), intArrayOf(1, -2)), bands()) }
    }

    // ---- Compact IRI table ----

    /** A Compact document whose payload is [payload], with an empty quad set. */
    private fun compact(payload: ByteArray): ByteArray {
        val w = ByteBufferWriter()
        writeCommonHeader(w, RdfbProfile.COMPACT, RdfbCodec.NONE, 0, RdfbPreset.PRESET_NONE, 0, 0L, 0)
        w.writeU32Le(payload.size)
        w.writeU32Le(payload.size)
        w.writeU32Le(crc32c(payload))
        w.writeBytes(payload)
        return w.toByteArray()
    }

    private fun iriTable(prefix: String, entries: List<Pair<Int, ByteArray>>): ByteArray {
        val p = ByteBufferWriter()
        p.writeVarUInt(1)
        p.writeUtf8(prefix)
        p.writeVarUInt(entries.size)
        for ((lcp, suffix) in entries) {
            p.writeVarUInt(lcp)
            p.writeVarUInt(suffix.size)
            p.writeBytes(suffix)
        }
        return p.toByteArray()
    }

    @Test
    fun `duplicate local IRI in a prefix group is refused`() {
        val table = iriTable("http://e/", listOf(0 to "a".toByteArray(), 1 to ByteArray(0)))
        val e = assertRefused(RdfbErrorCode.MALFORMED_SYNTAX) { compact(table) }
        assertTrue(e.message!!.contains("Duplicate"), e.message)
    }

    @Test
    fun `IRI table that expands far beyond its size is refused`() {
        // A 1000-byte local name, then entries of three bytes each that extend it by one byte: ascending and
        // distinct, yet each rebuilds the whole name.
        val entries = ArrayList<Pair<Int, ByteArray>>()
        entries.add(0 to ByteArray(1000) { 'x'.code.toByte() })
        var length = 1000
        repeat(5000) { entries.add(length to byteArrayOf('a'.code.toByte())); length++ }
        val table = iriTable("http://e/", entries)
        assertTrue(table.size < 40_000, "the payload itself is small: ${table.size} bytes")
        val e = assertRefused(RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED, RdfbLimits(maxUncompressedBytes = 200_000)) { compact(table) }
        assertTrue(e.message!!.contains("expands"), e.message)
    }
}
