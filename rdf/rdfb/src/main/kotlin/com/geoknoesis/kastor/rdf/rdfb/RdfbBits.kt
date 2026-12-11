// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdfb

/**
 * LSB-first 64-bit word bit buffer matching `rdfast::rdfb::bits::BitWriter` bit-for-bit.
 */
internal class BitWriter(bitCapacity: Int = 64) {
    private var words: LongArray = LongArray(maxOf((bitCapacity + 63) / 64, 1))
    private var wordCount: Int = 0
    var bitLen: Int = 0
        private set

    private fun ensureWord(index: Int) {
        if (index >= words.size) {
            var next = words.size * 2
            while (next <= index) next *= 2
            words = words.copyOf(next)
        }
        if (index >= wordCount) wordCount = index + 1
    }

    fun pushBits(value: Long, width: Int) {
        if (width == 0) return
        val masked = if (width == 64) value else value and ((1L shl width) - 1L)
        val w = bitLen ushr 6
        val b = bitLen and 63
        ensureWord(w)
        words[w] = words[w] or (masked shl b)
        if (b + width > 64) {
            ensureWord(w + 1)
            words[w + 1] = words[w + 1] or (masked ushr (64 - b))
        }
        bitLen += width
    }

    fun setBitAt(idx: Int) {
        val w = idx ushr 6
        val b = idx and 63
        ensureWord(w)
        words[w] = words[w] or (1L shl b)
        if (idx + 1 > bitLen) bitLen = idx + 1
    }

    fun resizeBits(totalBits: Int) {
        bitLen = totalBits
        val needed = (totalBits + 63) / 64
        if (needed > words.size) words = words.copyOf(needed)
        if (needed > wordCount) wordCount = needed
    }

    fun toWordArray(): LongArray = words.copyOf(wordCount)
}

internal fun readBits(words: LongArray, wordBase: Int, bitPos: Int, width: Int): Long {
    if (width == 0) return 0L
    val w = wordBase + (bitPos ushr 6)
    val b = bitPos and 63
    var v = words[w] ushr b
    if (b + width > 64) {
        v = v or (words[w + 1] shl (64 - b))
    }
    return if (width == 64) v else v and ((1L shl width) - 1L)
}

internal fun selectInWord(word: Long, rank: Int): Int {
    var w = word
    var k = rank
    while (true) {
        val tz = java.lang.Long.numberOfTrailingZeros(w)
        if (k == 0) return tz
        w = w and (w - 1L)
        k--
    }
}

/** Bit-width needed to represent values in `0..universe` (unsigned 64-bit `universe`). */
internal fun bitsForUniverse(universe: Long): Int =
    if (universe == 0L || universe == 1L) 0 else 64 - java.lang.Long.numberOfLeadingZeros(universe - 1L)

/**
 * Poppy 2-level Rank1/Select1 bitmap (512-bit basic blocks, 65536-bit superblocks).
 */
internal class PoppyBitmap private constructor(
    val bitLen: Int,
    val ones: Long,
    private val words: LongArray,
    private val superblocks: LongArray,
    private val basicBlocks: IntArray
) {
    fun select1(k: Long): Int {
        var lo = 0
        var hi = superblocks.size - 1
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (superblocks[mid] <= k) lo = mid else hi = mid
        }
        val remSb = (k - superblocks[lo]).toInt()
        val bbStart = lo shl 7
        val bbEnd = minOf((lo + 1) shl 7, basicBlocks.size)
        var blo = bbStart
        var bhi = bbEnd
        while (blo + 1 < bhi) {
            val mid = (blo + bhi) ushr 1
            if (basicBlocks[mid] <= remSb) blo = mid else bhi = mid
        }
        var rem = remSb - basicBlocks[blo]
        val wStart = blo shl 3
        val wEnd = minOf(wStart + 8, words.size)
        for (wi in wStart until wEnd) {
            val w = words[wi]
            val c = java.lang.Long.bitCount(w)
            if (rem < c) return (wi shl 6) + selectInWord(w, rem)
            rem -= c
        }
        return bitLen
    }

    fun nextOneFrom(pos: Int): Int {
        if (pos >= bitLen) return -1
        var wi = pos ushr 6
        val bi = pos and 63
        val first = words[wi] and (-1L shl bi)
        if (first != 0L) {
            val idx = (wi shl 6) + java.lang.Long.numberOfTrailingZeros(first)
            return if (idx < bitLen) idx else -1
        }
        wi++
        while (wi < words.size) {
            val w = words[wi]
            if (w != 0L) {
                val idx = (wi shl 6) + java.lang.Long.numberOfTrailingZeros(w)
                return if (idx < bitLen) idx else -1
            }
            wi++
        }
        return -1
    }

    fun writeTo(out: ByteBufferWriter) {
        out.writeVarUInt(bitLen)
        out.writeVarUInt(words.size)
        for (w in words) out.writeU64Le(w)
    }

    companion object {
        fun fromWords(rawWords: LongArray, bitLen: Int): PoppyBitmap {
            val numWords = (bitLen + 63) / 64
            val words = if (rawWords.size == numWords) rawWords else rawWords.copyOf(numWords)
            val numBasic = (numWords + 7) / 8
            val numSuper = (numWords + 1023) / 1024
            val superblocks = LongArray(numSuper + 1)
            val basicBlocks = IntArray(numBasic)
            var totalOnes = 0L
            var sbBase = 0L
            var sbIdx = 0
            var bbIdx = 0
            for (wi in words.indices) {
                if ((wi and 1023) == 0) {
                    sbBase = totalOnes
                    superblocks[sbIdx++] = sbBase
                }
                if ((wi and 7) == 0) {
                    basicBlocks[bbIdx++] = (totalOnes - sbBase).toInt()
                }
                totalOnes += java.lang.Long.bitCount(words[wi]).toLong()
            }
            superblocks[sbIdx] = totalOnes
            return PoppyBitmap(bitLen, totalOnes, words, superblocks, basicBlocks)
        }

        fun readFrom(cur: ByteCursor): PoppyBitmap {
            val bitLen = cur.readVarUIntInt()
            val wordCount = cur.readVarUIntInt()
            val expectedWords = (bitLen + 63) / 64
            if (wordCount != expectedWords) {
                throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "PoppyBitmap word_count mismatch")
            }
            cur.requireCount(wordCount, 8, "PoppyBitmap words")
            val words = LongArray(wordCount)
            for (i in 0 until wordCount) words[i] = cur.readU64Le()
            return fromWords(words, bitLen)
        }
    }
}

/**
 * Elias-Fano monotone sequence matching `rdfast::rdfb::bits::EliasFano`.
 */
internal class EliasFano private constructor(
    val size: Int,
    private val universe: Long,
    private val lowBits: Int,
    private val lowWords: LongArray,
    private val highBits: PoppyBitmap
) {
    fun access(idx: Int): Long {
        val hPos = highBits.select1(idx.toLong())
        val high = (hPos - idx).toLong()
        val low = if (lowBits == 0) 0L else readBits(lowWords, 0, idx * lowBits, lowBits)
        return (high shl lowBits) or low
    }

    fun nextGeq(start: Int, target: Long): Int {
        if (start >= size || java.lang.Long.compareUnsigned(target, universe) >= 0) return -1
        if (java.lang.Long.compareUnsigned(access(start), target) >= 0) return start
        var lo = start + 1
        var hi = size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (java.lang.Long.compareUnsigned(access(mid), target) < 0) lo = mid + 1 else hi = mid
        }
        return if (lo < size) lo else -1
    }

    fun lookup(target: Long): Int {
        val idx = nextGeq(0, target)
        return if (idx >= 0 && access(idx) == target) idx else -1
    }

    fun writeTo(out: ByteBufferWriter) {
        out.writeVarUInt(size)
        out.writeVarUInt(universe)
        out.writeByte(lowBits)
        out.writeVarUInt(lowWords.size)
        for (w in lowWords) out.writeU64Le(w)
        highBits.writeTo(out)
    }

    companion object {
        fun encode(values: LongArray, universe: Long): EliasFano {
            val n = values.size
            if (n == 0) {
                return EliasFano(0, universe, 0, LongArray(0), PoppyBitmap.fromWords(LongArray(0), 0))
            }
            val lastPlusOne = values[n - 1] + 1L
            val u = if (java.lang.Long.compareUnsigned(universe, lastPlusOne) >= 0) universe else lastPlusOne
            val l = if (java.lang.Long.compareUnsigned(u, n.toLong()) <= 0) {
                0
            } else {
                63 - java.lang.Long.numberOfLeadingZeros(java.lang.Long.divideUnsigned(u, n.toLong()))
            }
            val low = BitWriter(n * l)
            val maxHigh = (values[n - 1] ushr l).toInt()
            val highBitLen = n + maxHigh + 1
            val high = BitWriter(highBitLen)
            high.resizeBits(highBitLen)
            for (i in 0 until n) {
                val v = values[i]
                if (l > 0) low.pushBits(v, l)
                high.setBitAt((v ushr l).toInt() + i)
            }
            return EliasFano(n, u, l, low.toWordArray(), PoppyBitmap.fromWords(high.toWordArray(), highBitLen))
        }

        fun readFrom(cur: ByteCursor): EliasFano {
            val len = cur.readVarUIntInt()
            val universe = cur.readVarUInt()
            val lowBits = cur.readU8()
            if (lowBits > 64) {
                throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "EliasFano low_bits > 64")
            }
            val lowWordCount = cur.readVarUIntInt()
            val expectedLowWords = ((len.toLong() * lowBits.toLong() + 63L) / 64L).toInt()
            if (lowWordCount != expectedLowWords) {
                throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "EliasFano low_word_count mismatch")
            }
            cur.requireCount(lowWordCount, 8, "EliasFano low words")
            val lowWords = LongArray(lowWordCount)
            for (i in 0 until lowWordCount) lowWords[i] = cur.readU64Le()
            val highBits = PoppyBitmap.readFrom(cur)
            if (highBits.ones != len.toLong()) {
                throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "EliasFano high_bits ones != len")
            }
            return EliasFano(len, universe, lowBits, lowWords, highBits)
        }
    }
}

/**
 * Adaptive Run-Boundary Array (`0x00 ONE_TO_ONE`, `0x01 BITMAP_RS`, `0x02 ELIAS_FANO`).
 */
internal sealed class RunBoundaries {
    abstract val runCount: Int
    abstract fun rangeStart(i: Int): Int
    abstract fun rangeEnd(i: Int): Int
    abstract fun writeTo(out: ByteBufferWriter)

    class OneToOne(override val runCount: Int) : RunBoundaries() {
        override fun rangeStart(i: Int): Int = i
        override fun rangeEnd(i: Int): Int = i + 1
        override fun writeTo(out: ByteBufferWriter) {
            out.writeByte(0x00)
            out.writeVarUInt(runCount)
        }
    }

    class BitmapRs(override val runCount: Int, private val bitmap: PoppyBitmap) : RunBoundaries() {
        override fun rangeStart(i: Int): Int = if (i == 0) 0 else bitmap.select1((i - 1).toLong()) + 1
        override fun rangeEnd(i: Int): Int = bitmap.select1(i.toLong()) + 1
        override fun writeTo(out: ByteBufferWriter) {
            out.writeByte(0x01)
            out.writeVarUInt(runCount)
            bitmap.writeTo(out)
        }
    }

    class EliasFanoRuns(private val ends: EliasFano) : RunBoundaries() {
        override val runCount: Int get() = ends.size
        override fun rangeStart(i: Int): Int = if (i == 0) 0 else ends.access(i - 1).toInt()
        override fun rangeEnd(i: Int): Int = ends.access(i).toInt()
        override fun writeTo(out: ByteBufferWriter) {
            out.writeByte(0x02)
            ends.writeTo(out)
        }
    }

    companion object {
        fun encode(runEnds: LongArray, total: Int): RunBoundaries {
            val k = runEnds.size
            if (k == total) {
                var allOne = true
                for (i in 0 until k) {
                    if (runEnds[i] != (i + 1).toLong()) {
                        allOne = false
                        break
                    }
                }
                if (allOne) return OneToOne(total)
            }
            return if (k * 4 > total) {
                val bw = BitWriter(total)
                bw.resizeBits(total)
                for (end in runEnds) {
                    if (end > 0L) bw.setBitAt(end.toInt() - 1)
                }
                BitmapRs(k, PoppyBitmap.fromWords(bw.toWordArray(), total))
            } else {
                EliasFanoRuns(EliasFano.encode(runEnds, total.toLong() + 1L))
            }
        }

        fun readFrom(cur: ByteCursor): RunBoundaries = when (val mode = cur.readU8()) {
            0x00 -> OneToOne(cur.readVarUIntInt())
            0x01 -> {
                val count = cur.readVarUIntInt()
                BitmapRs(count, PoppyBitmap.readFrom(cur))
            }
            0x02 -> EliasFanoRuns(EliasFano.readFrom(cur))
            else -> throw RdfbException(
                RdfbErrorCode.MALFORMED_SYNTAX,
                cur.pos,
                "Unknown RunBoundaries mode 0x%02X".format(mode)
            )
        }
    }
}
