// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdfb

internal const val PEF_CHUNK_SIZE: Int = 128

internal sealed class PefChunkData {
    class EliasFanoData(val ef: EliasFano) : PefChunkData()
    class BpDeltaData(val bitWidth: Int, val words: LongArray) : PefChunkData()
    class BitmapData(val bitmap: PoppyBitmap) : PefChunkData()
    data object ContiguousData : PefChunkData()
}

internal class PefChunk(
    val len: Int,
    val min: Int,
    val max: Int,
    val data: PefChunkData
)

/**
 * Partitioned Elias-Fano (`PEF-128`) posting array matching `rdfast::rdfb::bits::PefArray`.
 */
internal class PefArray private constructor(
    val totalLen: Int,
    private val chunkStarts: IntArray,
    private val chunks: Array<PefChunk>
) {
    private fun chunkIndexFor(idx: Int): Int {
        var lo = 0
        var hi = chunks.size
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (chunkStarts[mid] <= idx) lo = mid else hi = mid
        }
        return lo
    }

    fun get(idx: Int): Int {
        val ci = chunkIndexFor(idx)
        return chunkGet(chunks[ci], idx - chunkStarts[ci])
    }

    fun decodeRange(lo: Int, hi: Int, out: IntList) {
        if (lo >= hi) return
        var ci = chunkIndexFor(lo)
        var local = lo - chunkStarts[ci]
        var rem = hi - lo
        while (rem > 0) {
            val ch = chunks[ci]
            val take = minOf(rem, ch.len - local)
            chunkDecodeSlice(ch, local, take, out)
            rem -= take
            ci++
            local = 0
        }
    }

    fun nextGeqInRun(lo: Int, hi: Int, target: Int): Int {
        if (lo >= hi) return -1
        var ci = chunkIndexFor(lo)
        var local = lo - chunkStarts[ci]
        while (chunkStarts[ci] + local < hi) {
            val ch = chunks[ci]
            val chStart = chunkStarts[ci]
            val chEnd = minOf(chStart + ch.len, hi)
            if (Integer.compareUnsigned(ch.max, target) < 0) {
                ci++
                local = 0
                continue
            }
            var l = local
            var r = chEnd - chStart
            while (l < r) {
                val mid = (l + r) ushr 1
                if (Integer.compareUnsigned(chunkGet(ch, mid), target) < 0) l = mid + 1 else r = mid
            }
            return if (l < chEnd - chStart) chStart + l else -1
        }
        return -1
    }

    fun lookupInRun(lo: Int, hi: Int, target: Int): Int {
        val idx = nextGeqInRun(lo, hi, target)
        return if (idx >= 0 && get(idx) == target) idx else -1
    }

    fun writeTo(out: ByteBufferWriter) {
        out.writeVarUInt(totalLen)
        out.writeVarUInt(chunks.size)
        for (ch in chunks) {
            val tag = when (ch.data) {
                is PefChunkData.EliasFanoData -> 0
                is PefChunkData.BpDeltaData -> 1
                is PefChunkData.BitmapData -> 2
                PefChunkData.ContiguousData -> 3
            }
            val headerVal = (tag.toLong() shl 14) or (ch.len - 1).toLong()
            out.writeVarUInt(headerVal)
            out.writeVarUInt(ch.min)
            if (ch.len > 1) {
                out.writeVarUInt((ch.max - ch.min).toLong() and 0xFFFF_FFFFL)
            }
            when (val d = ch.data) {
                PefChunkData.ContiguousData -> {}
                is PefChunkData.EliasFanoData -> d.ef.writeTo(out)
                is PefChunkData.BpDeltaData -> {
                    out.writeByte(d.bitWidth)
                    out.writeVarUInt(d.words.size)
                    for (w in d.words) out.writeU64Le(w)
                }
                is PefChunkData.BitmapData -> d.bitmap.writeTo(out)
            }
        }
    }

    companion object {
        fun encodeRuns(values: IntArray, boundaries: RunBoundaries): PefArray {
            val chunkList = ArrayList<PefChunk>()
            val starts = IntList()
            var cursor = 0
            for (r in 0 until boundaries.runCount) {
                val lo = boundaries.rangeStart(r)
                val hi = boundaries.rangeEnd(r)
                var pos = lo
                while (pos < hi) {
                    val end = minOf(pos + PEF_CHUNK_SIZE, hi)
                    starts.add(cursor)
                    chunkList.add(encodeChunk(values, pos, end))
                    cursor += end - pos
                    pos = end
                }
            }
            starts.add(cursor)
            return PefArray(values.size, starts.toArray(), chunkList.toTypedArray())
        }

        fun readFrom(cur: ByteCursor): PefArray {
            val totalLen = cur.readVarUIntInt()
            val chunkCount = cur.readVarUIntInt()
            val cap = cur.safeCap(chunkCount, 2)
            val chunks = ArrayList<PefChunk>(cap)
            val starts = IntList(cap + 1)
            var cursor = 0
            for (i in 0 until chunkCount) {
                val hv = cur.readVarUInt()
                val tag = (hv ushr 14).toInt()
                val len = ((hv and 0x3FFFL) + 1L).toInt()
                val min = cur.readVarUInt().toInt()
                val span = if (len > 1) cur.readVarUInt().toInt() else 0
                val max = min + span
                val data = readChunkData(cur, tag)
                starts.add(cursor)
                cursor += len
                chunks.add(PefChunk(len, min, max, data))
            }
            starts.add(cursor)
            if (cursor != totalLen) {
                throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "PEF total_len mismatch")
            }
            return PefArray(totalLen, starts.toArray(), chunks.toTypedArray())
        }

        private fun readChunkData(cur: ByteCursor, tag: Int): PefChunkData = when (tag) {
            0 -> PefChunkData.EliasFanoData(EliasFano.readFrom(cur))
            1 -> {
                val bw = cur.readU8()
                if (bw > 32) throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "BPDelta bit_width > 32")
                val wc = cur.requireCount(cur.readVarUIntInt(), 8, "BPDelta words")
                val words = LongArray(wc) { cur.readU64Le() }
                PefChunkData.BpDeltaData(bw, words)
            }
            2 -> PefChunkData.BitmapData(PoppyBitmap.readFrom(cur))
            3 -> PefChunkData.ContiguousData
            else -> throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Invalid PEF chunk tag $tag")
        }

        private fun encodeChunk(values: IntArray, from: Int, to: Int): PefChunk {
            val len = to - from
            val min = values[from]
            val max = values[to - 1]
            val span = (max - min).toLong() and 0xFFFF_FFFFL
            if (len == 1 || span + 1L == len.toLong()) {
                return PefChunk(len, min, max, PefChunkData.ContiguousData)
            }
            var maxDelta = 0L
            for (i in from + 1 until to) {
                val d = ((values[i] - values[i - 1] - 1).toLong()) and 0xFFFF_FFFFL
                if (d > maxDelta) maxDelta = d
            }
            val bpBw = bitsForUniverse(maxDelta + 1L)
            val bpWords = ((len - 1) * bpBw + 63) / 64
            val bpBytes = 2 + bpWords * 8
            val bmBits = (span + 1L).toInt()
            val bmBytes = if (span + 1L <= 512L) 4 + ((bmBits + 63) / 64) * 8 else Int.MAX_VALUE
            val efL = if (span + 1L <= len.toLong()) {
                0
            } else {
                63 - java.lang.Long.numberOfLeadingZeros((span + 1L) / len.toLong())
            }
            val efLowWords = (len * efL + 63) / 64
            val efHighBits = len + (span ushr efL).toInt() + 1
            val efHighWords = (efHighBits + 63) / 64
            val efBytes = 12 + (efLowWords + efHighWords) * 8

            return when {
                bmBytes <= bpBytes && bmBytes <= efBytes -> {
                    val bw = BitWriter(bmBits)
                    bw.resizeBits(bmBits)
                    for (i in from until to) bw.setBitAt(values[i] - min)
                    PefChunk(len, min, max, PefChunkData.BitmapData(PoppyBitmap.fromWords(bw.toWordArray(), bmBits)))
                }
                bpBytes <= efBytes -> {
                    val bw = BitWriter((len - 1) * bpBw)
                    for (i in from + 1 until to) {
                        val d = ((values[i] - values[i - 1] - 1).toLong()) and 0xFFFF_FFFFL
                        bw.pushBits(d, bpBw)
                    }
                    PefChunk(len, min, max, PefChunkData.BpDeltaData(bpBw, bw.toWordArray()))
                }
                else -> {
                    val rel = LongArray(len) { idx -> ((values[from + idx] - min).toLong()) and 0xFFFF_FFFFL }
                    PefChunk(len, min, max, PefChunkData.EliasFanoData(EliasFano.encode(rel, span + 1L)))
                }
            }
        }

        private fun chunkGet(ch: PefChunk, local: Int): Int = when (val d = ch.data) {
            PefChunkData.ContiguousData -> ch.min + local
            is PefChunkData.EliasFanoData -> ch.min + d.ef.access(local).toInt()
            is PefChunkData.BitmapData -> ch.min + d.bitmap.select1(local.toLong())
            is PefChunkData.BpDeltaData -> {
                var v = ch.min
                for (i in 0 until local) {
                    v += readBits(d.words, 0, i * d.bitWidth, d.bitWidth).toInt() + 1
                }
                v
            }
        }

        private fun chunkDecodeSlice(ch: PefChunk, start: Int, take: Int, out: IntList) {
            when (val d = ch.data) {
                PefChunkData.ContiguousData -> {
                    for (i in start until start + take) out.add(ch.min + i)
                }
                is PefChunkData.EliasFanoData -> {
                    for (i in start until start + take) out.add(ch.min + d.ef.access(i).toInt())
                }
                is PefChunkData.BitmapData -> {
                    var pos = d.bitmap.select1(start.toLong())
                    out.add(ch.min + pos)
                    for (k in 1 until take) {
                        pos = d.bitmap.nextOneFrom(pos + 1)
                        out.add(ch.min + pos)
                    }
                }
                is PefChunkData.BpDeltaData -> {
                    var v = ch.min
                    for (i in 0 until start + take) {
                        if (i > 0) v += readBits(d.words, 0, (i - 1) * d.bitWidth, d.bitWidth).toInt() + 1
                        if (i >= start) out.add(v)
                    }
                }
            }
        }
    }
}

/** Allocation-free primitive Int list used by CSR scans & PEF decoders. */
internal class IntList(initialCapacity: Int = 16) {
    private var data: IntArray = IntArray(maxOf(initialCapacity, 4))
    var size: Int = 0
        private set

    fun add(v: Int) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = v
    }

    operator fun get(i: Int): Int = data[i]

    fun clear() {
        size = 0
    }

    fun toArray(): IntArray = data.copyOf(size)
}
