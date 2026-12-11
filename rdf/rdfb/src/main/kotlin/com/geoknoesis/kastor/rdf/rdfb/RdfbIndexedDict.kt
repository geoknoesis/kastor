// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdfb

import com.geoknoesis.kastor.rdf.Direction
import com.geoknoesis.kastor.rdf.Iri
import java.nio.charset.StandardCharsets
import java.util.TreeMap

internal const val SEC_IDX_SPO: Int = 0x0101
internal const val SEC_IDX_POS: Int = 0x0102
internal const val SEC_IDX_OSP: Int = 0x0103
internal const val SEC_DICT_STATS: Int = 0x0106

internal const val PERM_FLAG_DENSE_A: Int = 0x0001
internal const val DEFAULT_GRAPH_TERM_SENTINEL: Int = -1
internal const val NO_SECTION_SENTINEL: Int = -1

/**
 * Blocked front-coded string dictionary (64-entry blocks, optional per-block Zlib).
 * Matches `rdfast::rdfb::indexed::BlockedStringTable` bit-for-bit.
 */
internal class BlockedStringTable private constructor(
    val count: Int,
    private val blockSize: Int,
    private val codec: RdfbCodec,
    private val blockHeads: Array<String>,
    private val blockOffsets: IntArray,
    private val blockUncompLens: IntArray,
    private val arena: ByteArray,
    private val limits: RdfbLimits
) {
    fun get(idx: Int): String {
        if (idx < 0 || idx >= count) {
            throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, 0, "BlockedStringTable index $idx out of bounds")
        }
        val b = idx / blockSize
        val slot = idx % blockSize
        val head = blockHeads[b]
        if (slot == 0) return head
        val blockBytes = decodeBlockBytes(b)
        val cur = ByteCursor(blockBytes, 0, blockBytes.size, canonical = false)
        var acc = head.toByteArray(StandardCharsets.UTF_8)
        for (s in 1..slot) {
            acc = applyFrontCodeStep(cur, acc)
        }
        return decodeStrictUtf8(acc, 0, acc.size, 0)
    }

    fun lookup(target: String): Int {
        if (count == 0) return -1
        val b = findBlockFor(target)
        if (b < 0) return -1
        if (blockHeads[b] == target) return b * blockSize
        val blockStartIdx = b * blockSize
        val blockLen = minOf(count - blockStartIdx, blockSize)
        val blockBytes = decodeBlockBytes(b)
        val cur = ByteCursor(blockBytes, 0, blockBytes.size, canonical = false)
        var acc = blockHeads[b].toByteArray(StandardCharsets.UTF_8)
        for (slot in 1 until blockLen) {
            acc = applyFrontCodeStep(cur, acc)
            val s = decodeStrictUtf8(acc, 0, acc.size, 0)
            val cmp = compareUtf8(s, target)
            if (cmp == 0) return blockStartIdx + slot
            if (cmp > 0) return -1
        }
        return -1
    }

    private fun findBlockFor(target: String): Int {
        var lo = 0
        var hi = blockHeads.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = compareUtf8(blockHeads[mid], target)
            when {
                cmp == 0 -> return mid
                cmp < 0 -> lo = mid + 1
                else -> hi = mid - 1
            }
        }
        return lo - 1
    }

    private fun decodeBlockBytes(b: Int): ByteArray {
        val start = blockOffsets[b]
        val end = blockOffsets[b + 1]
        if (codec == RdfbCodec.NONE || start == end) {
            return arena.copyOfRange(start, end)
        }
        return decompressPayload(arena, start, end - start, blockUncompLens[b], codec, limits)
    }

    private fun applyFrontCodeStep(cur: ByteCursor, prev: ByteArray): ByteArray {
        val lcp = cur.readVarUIntInt()
        if (lcp > prev.size || (lcp < prev.size && (prev[lcp].toInt() and 0xC0) == 0x80)) {
            throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Invalid front-coding lcp in block")
        }
        val sufLen = cur.readVarUIntInt()
        val suf = cur.readBytes(sufLen)
        val next = ByteArray(lcp + sufLen)
        System.arraycopy(prev, 0, next, 0, lcp)
        System.arraycopy(suf, 0, next, lcp, sufLen)
        return next
    }

    fun writeTo(out: ByteBufferWriter) {
        out.writeVarUInt(count)
        out.writeVarUInt(blockHeads.size)
        for (h in blockHeads) out.writeUtf8(h)
        for (off in blockOffsets) out.writeU32Le(off)
        if (codec != RdfbCodec.NONE) {
            for (ul in blockUncompLens) out.writeU32Le(ul)
        }
        out.writeVarUInt(arena.size)
        out.writeBytes(arena)
    }

    companion object {
        fun build(sortedStrings: List<String>, blockSize: Int, codec: RdfbCodec): BlockedStringTable {
            val count = sortedStrings.size
            if (count == 0) {
                return BlockedStringTable(0, blockSize, codec, emptyArray(), intArrayOf(0), IntArray(0), ByteArray(0), RdfbLimits.DEFAULT)
            }
            val numBlocks = (count + blockSize - 1) / blockSize
            val heads = Array(numBlocks) { "" }
            val offsets = IntArray(numBlocks + 1)
            val uncompLens = IntArray(numBlocks)
            val arena = ByteBufferWriter(count * 8 + 32)
            for (b in 0 until numBlocks) {
                val start = b * blockSize
                val end = minOf(start + blockSize, count)
                heads[b] = sortedStrings[start]
                offsets[b] = arena.size
                val raw = ByteBufferWriter(256)
                var prev = sortedStrings[start].toByteArray(StandardCharsets.UTF_8)
                for (i in start + 1 until end) {
                    val cur = sortedStrings[i].toByteArray(StandardCharsets.UTF_8)
                    val lcp = lcpLen(prev, cur)
                    val sufLen = cur.size - lcp
                    raw.writeVarUInt(lcp)
                    raw.writeVarUInt(sufLen)
                    raw.writeBytes(cur, lcp, sufLen)
                    prev = cur
                }
                val rawBytes = raw.toByteArray()
                uncompLens[b] = rawBytes.size
                val encoded = if (rawBytes.isEmpty() || codec == RdfbCodec.NONE) rawBytes else compressPayload(rawBytes, codec)
                arena.writeBytes(encoded)
            }
            offsets[numBlocks] = arena.size
            return BlockedStringTable(count, blockSize, codec, heads, offsets, uncompLens, arena.toByteArray(), RdfbLimits.DEFAULT)
        }

        fun readFrom(cur: ByteCursor, blockSize: Int, codec: RdfbCodec, limits: RdfbLimits): BlockedStringTable {
            val count = cur.readVarUIntInt()
            val nb = cur.requireCount(cur.readVarUIntInt(), 1, "string table blocks")
            // One block per blockSize entries: get() and lookup() index the blocks by entry number.
            if (nb.toLong() != (count.toLong() + blockSize - 1) / blockSize) {
                throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "String table has $nb blocks for $count entries")
            }
            val heads = Array(nb) { cur.readUtf8() }
            cur.requireCount(nb + 1, 4, "string table block offsets")
            val offsets = IntArray(nb + 1) { cur.readU32Le() }
            val uncompLens = if (codec != RdfbCodec.NONE) {
                cur.requireCount(nb, 4, "string table block lengths")
                IntArray(nb) { cur.readU32Le() }
            } else {
                IntArray(nb) { i -> maxOf(offsets[i + 1] - offsets[i], 0) }
            }
            for (len in uncompLens) {
                // A block holds at most blockSize entries, so this is a per-block bound, not a table bound.
                if (len < 0 || len > limits.maxUncompressedBytes) {
                    throw RdfbException(
                        RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED,
                        cur.pos,
                        "String table block of $len bytes exceeds limit ${limits.maxUncompressedBytes}"
                    )
                }
            }
            val arenaLen = cur.readVarUIntInt()
            val arena = cur.readBytes(arenaLen)
            for (i in offsets.indices) {
                if (offsets[i] < 0 || offsets[i] > arena.size || (i > 0 && offsets[i] < offsets[i - 1])) {
                    throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Block offsets are not ordered within the arena")
                }
            }
            return BlockedStringTable(count, blockSize, codec, heads, offsets, uncompLens, arena, limits)
        }
    }
}

/**
 * Two-level Prefix-Grouped Blocked IRI Dictionary (Bands 1, 2, 4, 7).
 */
internal class PrefixIriBand private constructor(
    val count: Int,
    private val prefixes: Array<String>,
    private val cumCounts: IntArray,
    private val locals: Array<BlockedStringTable>
) {
    fun orderedIris(): List<String> {
        val out = ArrayList<String>(count)
        for (pi in prefixes.indices) {
            val pre = prefixes[pi]
            val tbl = locals[pi]
            for (li in 0 until tbl.count) {
                val loc = tbl.get(li)
                out.add(if (pre.isEmpty()) loc else pre + loc)
            }
        }
        return out
    }

    fun get(localId: Int): Iri {
        if (localId < 0 || localId >= count) {
            throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, 0, "PrefixIriBand ID $localId out of bounds")
        }
        var lo = 0
        var hi = cumCounts.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cumCounts[mid] <= localId) lo = mid + 1 else hi = mid
        }
        val pi = lo
        val base = if (pi == 0) 0 else cumCounts[pi - 1]
        val loc = locals[pi].get(localId - base)
        val pre = prefixes[pi]
        return parseIriOrThrow(if (pre.isEmpty()) loc else pre + loc, 0)
    }

    fun lookup(iri: String): Int {
        if (count == 0) return -1
        val (pre, loc) = splitIri(iri)
        var lo = 0
        var hi = prefixes.size - 1
        var pi = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = compareUtf8(prefixes[mid], pre)
            when {
                cmp == 0 -> { pi = mid; break }
                cmp < 0 -> lo = mid + 1
                else -> hi = mid - 1
            }
        }
        if (pi < 0) return -1
        val li = locals[pi].lookup(loc)
        if (li < 0) return -1
        val base = if (pi == 0) 0 else cumCounts[pi - 1]
        return base + li
    }

    fun writeTo(out: ByteBufferWriter) {
        out.writeVarUInt(count)
        out.writeVarUInt(prefixes.size)
        for (pi in prefixes.indices) {
            out.writeUtf8(prefixes[pi])
            out.writeU32Le(cumCounts[pi])
            locals[pi].writeTo(out)
        }
    }

    companion object {
        fun build(iris: Collection<String>, blockSize: Int, codec: RdfbCodec): PrefixIriBand {
            val byPre = TreeMap<String, ArrayList<String>>(UTF8_STRING_COMPARATOR)
            for (u in iris) {
                val (pre, loc) = splitIri(u)
                byPre.getOrPut(pre) { ArrayList() }.add(loc)
            }
            val n = byPre.size
            val prefixes = Array(n) { "" }
            val cumCounts = IntArray(n)
            val locals = ArrayList<BlockedStringTable>(n)
            var total = 0
            var idx = 0
            for ((pre, list) in byPre) {
                list.sortWith(UTF8_STRING_COMPARATOR)
                val dedup = ArrayList<String>(list.size)
                var prev: String? = null
                for (s in list) {
                    if (s != prev) { dedup.add(s); prev = s }
                }
                total += dedup.size
                prefixes[idx] = pre
                cumCounts[idx] = total
                locals.add(BlockedStringTable.build(dedup, blockSize, codec))
                idx++
            }
            return PrefixIriBand(total, prefixes, cumCounts, locals.toTypedArray())
        }

        fun readFrom(cur: ByteCursor, blockSize: Int, codec: RdfbCodec, limits: RdfbLimits): PrefixIriBand {
            val count = cur.readVarUIntInt()
            // Each prefix is at least a length byte, a cumulative count and an (empty) string table.
            val pCount = cur.requireCount(cur.readVarUIntInt(), 7, "IRI prefixes")
            val prefixes = Array(pCount) { "" }
            val cumCounts = IntArray(pCount)
            val locals = ArrayList<BlockedStringTable>(pCount)
            var previous = 0
            for (i in 0 until pCount) {
                prefixes[i] = cur.readUtf8()
                cumCounts[i] = cur.readU32Le()
                locals.add(BlockedStringTable.readFrom(cur, blockSize, codec, limits))
                // get() finds the prefix of an ID by the running totals, and indexes its table by the difference.
                if (cumCounts[i] < previous || locals[i].count != cumCounts[i] - previous) {
                    throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "IRI prefix group $i has inconsistent counts")
                }
                previous = cumCounts[i]
            }
            if (previous != count) {
                throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "IRI band declares $count entries, its groups hold $previous")
            }
            return PrefixIriBand(count, prefixes, cumCounts, locals.toTypedArray())
        }
    }
}

/**
 * Sub-band 5a: Sorted 64-bit signed integer column in 64-entry Frame-of-Reference blocks.
 */
internal class IntColumn private constructor(
    val count: Int,
    private val blockMins: LongArray,
    private val blockWidths: ByteArray,
    private val blockWordOffsets: IntArray,
    private val words: LongArray
) {
    fun get(idx: Int): Long {
        val b = idx / BLOCK
        val slot = idx % BLOCK
        val min = blockMins[b]
        val bw = blockWidths[b].toInt() and 0xFF
        if (slot == 0 || bw == 0) return min
        val wOff = blockWordOffsets[b]
        val delta = readBits(words, wOff, (slot - 1) * bw, bw)
        return min + delta
    }

    fun lookup(target: Long): Int {
        if (count == 0) return -1
        var lo = 0
        var hi = blockMins.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val mv = blockMins[mid]
            when {
                mv == target -> return mid * BLOCK
                mv < target -> lo = mid + 1
                else -> hi = mid - 1
            }
        }
        val b = lo - 1
        if (b < 0) return -1
        val base = b * BLOCK
        val len = minOf(count - base, BLOCK)
        var l = 1
        var r = len
        while (l < r) {
            val mid = (l + r) ushr 1
            val v = get(base + mid)
            when {
                v == target -> return base + mid
                v < target -> l = mid + 1
                else -> r = mid
            }
        }
        return -1
    }

    fun range(minVal: Long, maxVal: Long): IntRange? {
        if (count == 0 || minVal > maxVal) return null
        var l = 0
        var r = count
        while (l < r) {
            val mid = (l + r) ushr 1
            if (get(mid) < minVal) l = mid + 1 else r = mid
        }
        val lo = l
        if (lo >= count || get(lo) > maxVal) return null
        var l2 = lo
        var r2 = count
        while (l2 < r2) {
            val mid = (l2 + r2) ushr 1
            if (get(mid) <= maxVal) l2 = mid + 1 else r2 = mid
        }
        return lo..(l2 - 1)
    }

    fun writeTo(out: ByteBufferWriter) {
        out.writeVarUInt(count)
        out.writeVarUInt(blockMins.size)
        for (m in blockMins) out.writeU64Le(m)
        out.writeBytes(blockWidths)
        for (wo in blockWordOffsets) out.writeU32Le(wo)
        out.writeVarUInt(words.size)
        for (w in words) out.writeU64Le(w)
    }

    companion object {
        const val BLOCK: Int = 64

        fun build(sorted: LongArray): IntColumn {
            val count = sorted.size
            if (count == 0) {
                return IntColumn(0, LongArray(0), ByteArray(0), intArrayOf(0), LongArray(0))
            }
            val nb = (count + BLOCK - 1) / BLOCK
            val mins = LongArray(nb)
            val widths = ByteArray(nb)
            val wordOffsets = IntArray(nb + 1)
            val allWords = ArrayList<Long>()
            for (b in 0 until nb) {
                val start = b * BLOCK
                val end = minOf(start + BLOCK, count)
                val min = sorted[start]
                val max = sorted[end - 1]
                val span = max - min
                val bw = when (span) {
                    0L -> 0
                    -1L -> 64
                    else -> bitsForUniverse(span + 1L)
                }
                mins[b] = min
                widths[b] = bw.toByte()
                wordOffsets[b] = allWords.size
                if (bw > 0 && end - start > 1) {
                    val bitw = BitWriter((end - start - 1) * bw)
                    for (i in start + 1 until end) bitw.pushBits(sorted[i] - min, bw)
                    for (w in bitw.toWordArray()) allWords.add(w)
                }
            }
            wordOffsets[nb] = allWords.size
            val wordArr = LongArray(allWords.size) { allWords[it] }
            return IntColumn(count, mins, widths, wordOffsets, wordArr)
        }

        fun readFrom(cur: ByteCursor): IntColumn {
            val count = cur.readVarUIntInt()
            val nb = cur.requireCount(cur.readVarUIntInt(), 13, "integer column blocks")
            if (nb.toLong() != (count.toLong() + 63) / 64) {
                throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Integer column has $nb blocks for $count entries")
            }
            val mins = LongArray(nb) { cur.readU64Le() }
            val widths = cur.readBytes(nb)
            cur.requireCount(nb + 1, 4, "integer column word offsets")
            val wordOffsets = IntArray(nb + 1) { cur.readU32Le() }
            val wc = cur.requireCount(cur.readVarUIntInt(), 8, "integer column words")
            val words = LongArray(wc) { cur.readU64Le() }
            for (i in wordOffsets.indices) {
                if (wordOffsets[i] < 0 || wordOffsets[i] > wc || (i > 0 && wordOffsets[i] < wordOffsets[i - 1])) {
                    throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Integer column word offsets are not ordered")
                }
            }
            return IntColumn(count, mins, widths, wordOffsets, words)
        }
    }
}

internal class LangBucket(
    val lang: String,
    val direction: Direction?,
    val cumEnd: Int,
    val strings: BlockedStringTable
)

internal class DatatypeBucket(
    val dtTermId: Int,
    val cumEnd: Int,
    val strings: BlockedStringTable
)

internal class TripleTermTable(
    val maxDepth: Int,
    val depthOffsets: IntArray,
    val ts: IntArray,
    val tp: IntArray,
    val to: IntArray
) {
    fun lookup(s: Int, pId: Int, o: Int, ttBandStart: Int): Int {
        if (ts.isEmpty()) return -1
        val depth = if (o >= ttBandStart && (o - ttBandStart) < ts.size) {
            val innerD = depthOf(o - ttBandStart)
            if (innerD < 0) return -1 else innerD + 1
        } else {
            0
        }
        if (depth > maxDepth) return -1
        var l = depthOffsets[depth]
        var r = depthOffsets[depth + 1]
        while (l < r) {
            val mid = (l + r) ushr 1
            val cmp = compareTripleIds(tp[mid], ts[mid], to[mid], pId, s, o)
            when {
                cmp == 0 -> return mid
                cmp < 0 -> l = mid + 1
                else -> r = mid
            }
        }
        return -1
    }

    private fun depthOf(ttLocal: Int): Int {
        for (d in 0..maxDepth) {
            if (ttLocal < depthOffsets[d + 1]) return d
        }
        return -1
    }

    fun writeTo(out: ByteBufferWriter) {
        out.writeVarUInt(ts.size)
        out.writeU16Le(maxDepth)
        for (off in depthOffsets) out.writeU32Le(off)
        for (v in ts) out.writeU32Le(v)
        for (v in tp) out.writeU32Le(v)
        for (v in to) out.writeU32Le(v)
    }

    companion object {
        /**
         * Reads Band 6. Every ID is checked against the bands of [bands] here, so that decoding a term never
         * meets a literal as a subject or a triple term that refers to itself or to a later one: such a
         * table could otherwise recurse without end.
         */
        fun readFrom(cur: ByteCursor, bands: DictBands): TripleTermTable {
            val ttBandStart = bands.b5LitEnd
            val count = cur.requireCount(cur.readVarUIntInt(), 12, "triple terms")
            val maxDepth = cur.readU16Le()
            cur.requireCount(maxDepth + 2, 4, "triple term depth offsets")
            val depthOffsets = IntArray(maxDepth + 2) { cur.readU32Le() }
            var previous = 0
            for (off in depthOffsets) {
                if (off < previous || off > count) {
                    throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Triple term depth offsets are not ordered")
                }
                previous = off
            }
            val ts = IntArray(count) { cur.readU32Le() }
            val tp = IntArray(count) { cur.readU32Le() }
            val to = IntArray(count)
            val idLimit = bands.b7POnlyEnd
            for (i in 0 until count) {
                // Subjects are IRIs or blank nodes: Bands 0-4. Predicates are term IDs of an IRI.
                if (ts[i] < 0 || ts[i] >= bands.b4OOnlyEnd) {
                    throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Triple term $i has a subject that is not an IRI or blank node")
                }
                if (tp[i] < 0 || tp[i] >= idLimit) {
                    throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Triple term $i has a predicate ID out of range")
                }
                val o = cur.readU32Le()
                if (o < 0 || o >= idLimit) {
                    throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Triple term $i has an object ID out of range")
                }
                // An object that is itself a triple term must be an earlier one.
                if (o >= ttBandStart && o < ttBandStart + count && o >= ttBandStart + i) {
                    throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Cyclic or forward triple-term ref in Band 6")
                }
                to[i] = o
            }
            return TripleTermTable(maxDepth, depthOffsets, ts, tp, to)
        }
    }
}

internal data class DictBands(
    val b0PresetEnd: Int,
    val b1SoEnd: Int,
    val b2SOnlyEnd: Int,
    val b3BnodeEnd: Int,
    val b4OOnlyEnd: Int,
    val b5LitEnd: Int,
    val b6TtEnd: Int,
    val b7POnlyEnd: Int,
    val predCount: Int,
    val l5aIntEnd: Int,
    val l5bDblEnd: Int,
    val l5cBoolEnd: Int,
    val l5eHexEnd: Int,
    val l5fStrEnd: Int,
    val l5gLangEnd: Int,
    val l5hTypedEnd: Int
) {
    fun writeTo(out: ByteBufferWriter) {
        out.writeU32Le(b0PresetEnd)
        out.writeU32Le(b1SoEnd)
        out.writeU32Le(b2SOnlyEnd)
        out.writeU32Le(b3BnodeEnd)
        out.writeU32Le(b4OOnlyEnd)
        out.writeU32Le(b5LitEnd)
        out.writeU32Le(b6TtEnd)
        out.writeU32Le(b7POnlyEnd)
        out.writeU32Le(predCount)
        out.writeU32Le(l5aIntEnd)
        out.writeU32Le(l5bDblEnd)
        out.writeU32Le(l5cBoolEnd)
        out.writeU32Le(l5eHexEnd)
        out.writeU32Le(l5fStrEnd)
        out.writeU32Le(l5gLangEnd)
        out.writeU32Le(l5hTypedEnd)
    }

    companion object {
        fun readFrom(cur: ByteCursor): DictBands = DictBands(
            b0PresetEnd = cur.readU32Le(),
            b1SoEnd = cur.readU32Le(),
            b2SOnlyEnd = cur.readU32Le(),
            b3BnodeEnd = cur.readU32Le(),
            b4OOnlyEnd = cur.readU32Le(),
            b5LitEnd = cur.readU32Le(),
            b6TtEnd = cur.readU32Le(),
            b7POnlyEnd = cur.readU32Le(),
            predCount = cur.readU32Le(),
            l5aIntEnd = cur.readU32Le(),
            l5bDblEnd = cur.readU32Le(),
            l5cBoolEnd = cur.readU32Le(),
            l5eHexEnd = cur.readU32Le(),
            l5fStrEnd = cur.readU32Le(),
            l5gLangEnd = cur.readU32Le(),
            l5hTypedEnd = cur.readU32Le()
        )
    }
}

internal fun compareTripleIds(a1: Int, b1: Int, c1: Int, a2: Int, b2: Int, c2: Int): Int {
    var d = Integer.compareUnsigned(a1, a2)
    if (d != 0) return d
    d = Integer.compareUnsigned(b1, b2)
    if (d != 0) return d
    return Integer.compareUnsigned(c1, c2)
}
