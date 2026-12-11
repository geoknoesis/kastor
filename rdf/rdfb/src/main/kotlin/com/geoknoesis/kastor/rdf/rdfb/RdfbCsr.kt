// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdfb

internal data class IntTriple(val a: Int, val b: Int, val c: Int) : Comparable<IntTriple> {
    override fun compareTo(other: IntTriple): Int = compareTripleIds(a, b, c, other.a, other.b, other.c)
}

internal class ByteKey(val bytes: ByteArray) : Comparable<ByteKey> {
    override fun compareTo(other: ByteKey): Int = compareUnsignedBytes(bytes, other.bytes)
    override fun equals(other: Any?): Boolean = other is ByteKey && bytes.contentEquals(other.bytes)
    override fun hashCode(): Int = bytes.contentHashCode()
}

internal class IndexedGraph(
    val graphTermId: Int?,
    val tripleCount: Long,
    val spo: CsrPermutation,
    val pos: CsrPermutation?,
    val osp: CsrPermutation?,
    val predStats: List<RdfbPredicateStats>
)

/**
 * 3-level Adaptive PEF-CSR Permutation (`SPO`, `POS`, `OSP`) matching `rdfast::rdfb::indexed::CsrPermutation`.
 */
internal class CsrPermutation private constructor(
    val tripleCount: Long,
    val aCount: Int,
    val abCount: Long,
    private val denseA: Boolean,
    private val aKeys: EliasFano?,
    private val bOffsets: RunBoundaries,
    private val bPef: PefArray,
    private val cOffsets: RunBoundaries,
    private val cPef: PefArray
) {
    private fun findA(a: Int): Int = if (denseA) {
        if (a in 0 until aCount) a else -1
    } else {
        aKeys?.lookup(a.toLong() and 0xFFFF_FFFFL) ?: -1
    }

    private fun aValue(ai: Int): Int = if (denseA) ai else aKeys!!.access(ai).toInt()

    fun count(a: Int?, b: Int?, c: Int?): Long = when {
        a == null -> tripleCount
        b == null -> {
            val ai = findA(a)
            if (ai < 0) 0L else {
                val bLo = bOffsets.rangeStart(ai)
                val bHi = bOffsets.rangeEnd(ai)
                if (bLo >= bHi) 0L else (cOffsets.rangeEnd(bHi - 1) - cOffsets.rangeStart(bLo)).toLong()
            }
        }
        c == null -> {
            val ai = findA(a)
            if (ai < 0) 0L else {
                val bi = bPef.lookupInRun(bOffsets.rangeStart(ai), bOffsets.rangeEnd(ai), b)
                if (bi < 0) 0L else (cOffsets.rangeEnd(bi) - cOffsets.rangeStart(bi)).toLong()
            }
        }
        else -> {
            val ai = findA(a)
            if (ai < 0) 0L else {
                val bi = bPef.lookupInRun(bOffsets.rangeStart(ai), bOffsets.rangeEnd(ai), b)
                if (bi < 0) 0L else {
                    val found = cPef.lookupInRun(cOffsets.rangeStart(bi), cOffsets.rangeEnd(bi), c)
                    if (found >= 0) 1L else 0L
                }
            }
        }
    }

    fun scan(a: Int?, b: Int?, c: Int?, sink: (Int, Int, Int) -> Unit) {
        when {
            a == null -> scanAll(sink)
            b == null -> scanByA(a, sink)
            c == null -> scanByAB(a, b, sink)
            else -> if (count(a, b, c) == 1L) sink(a, b, c)
        }
    }

    private fun scanAll(sink: (Int, Int, Int) -> Unit) {
        val bBuf = IntList()
        val cBuf = IntList()
        for (ai in 0 until aCount) {
            val av = aValue(ai)
            val bLo = bOffsets.rangeStart(ai)
            val bHi = bOffsets.rangeEnd(ai)
            bBuf.clear()
            bPef.decodeRange(bLo, bHi, bBuf)
            for (offset in 0 until bBuf.size) {
                val bv = bBuf[offset]
                val cLo = cOffsets.rangeStart(bLo + offset)
                val cHi = cOffsets.rangeEnd(bLo + offset)
                cBuf.clear()
                cPef.decodeRange(cLo, cHi, cBuf)
                for (ci in 0 until cBuf.size) sink(av, bv, cBuf[ci])
            }
        }
    }

    private fun scanByA(av: Int, sink: (Int, Int, Int) -> Unit) {
        val ai = findA(av)
        if (ai < 0) return
        val bLo = bOffsets.rangeStart(ai)
        val bHi = bOffsets.rangeEnd(ai)
        val bBuf = IntList()
        val cBuf = IntList()
        bPef.decodeRange(bLo, bHi, bBuf)
        for (offset in 0 until bBuf.size) {
            val bv = bBuf[offset]
            val cLo = cOffsets.rangeStart(bLo + offset)
            val cHi = cOffsets.rangeEnd(bLo + offset)
            cBuf.clear()
            cPef.decodeRange(cLo, cHi, cBuf)
            for (ci in 0 until cBuf.size) sink(av, bv, cBuf[ci])
        }
    }

    private fun scanByAB(av: Int, bv: Int, sink: (Int, Int, Int) -> Unit) {
        val ai = findA(av)
        if (ai < 0) return
        val bi = bPef.lookupInRun(bOffsets.rangeStart(ai), bOffsets.rangeEnd(ai), bv)
        if (bi < 0) return
        val cBuf = IntList()
        cPef.decodeRange(cOffsets.rangeStart(bi), cOffsets.rangeEnd(bi), cBuf)
        for (ci in 0 until cBuf.size) sink(av, bv, cBuf[ci])
    }

    fun writeTo(out: ByteBufferWriter) {
        out.writeU64Le(tripleCount)
        out.writeU32Le(aCount)
        out.writeU64Le(abCount)
        out.writeU32Le(if (denseA) PERM_FLAG_DENSE_A else 0)
        aKeys?.writeTo(out)
        bOffsets.writeTo(out)
        bPef.writeTo(out)
        cOffsets.writeTo(out)
        cPef.writeTo(out)
    }

    companion object {
        fun build(sortedTriples: List<IntTriple>, aUniverse: Int, denseAIfPossible: Boolean): CsrPermutation {
            val tCount = sortedTriples.size
            if (tCount == 0) {
                val emptyBounds = RunBoundaries.OneToOne(0)
                val emptyPef = PefArray.encodeRuns(IntArray(0), emptyBounds)
                return CsrPermutation(0L, 0, 0L, true, null, emptyBounds, emptyPef, emptyBounds, emptyPef)
            }
            val aVals = ArrayList<Long>()
            val bRunEnds = ArrayList<Long>()
            val bVals = IntList()
            val cRunEnds = ArrayList<Long>()
            val cVals = IntList(tCount)
            var i = 0
            while (i < tCount) {
                val a = sortedTriples[i].a
                aVals.add(a.toLong() and 0xFFFF_FFFFL)
                while (i < tCount && sortedTriples[i].a == a) {
                    val b = sortedTriples[i].b
                    bVals.add(b)
                    while (i < tCount && sortedTriples[i].a == a && sortedTriples[i].b == b) {
                        cVals.add(sortedTriples[i].c)
                        i++
                    }
                    cRunEnds.add(cVals.size.toLong())
                }
                bRunEnds.add(bVals.size.toLong())
            }
            var denseA = denseAIfPossible
            if (denseA) {
                for (idx in aVals.indices) {
                    if (aVals[idx] != idx.toLong()) { denseA = false; break }
                }
            }
            val aKeys = if (denseA) null else EliasFano.encode(aVals.toLongArray(), aUniverse.toLong() and 0xFFFF_FFFFL)
            val bBounds = RunBoundaries.encode(bRunEnds.toLongArray(), bVals.size)
            val bPef = PefArray.encodeRuns(bVals.toArray(), bBounds)
            val cBounds = RunBoundaries.encode(cRunEnds.toLongArray(), cVals.size)
            val cPef = PefArray.encodeRuns(cVals.toArray(), cBounds)
            return CsrPermutation(
                tripleCount = tCount.toLong(),
                aCount = aVals.size,
                abCount = bVals.size.toLong(),
                denseA = denseA,
                aKeys = aKeys,
                bOffsets = bBounds,
                bPef = bPef,
                cOffsets = cBounds,
                cPef = cPef
            )
        }

        fun readFrom(cur: ByteCursor): CsrPermutation {
            val tripleCount = cur.readU64Le()
            val aCount = cur.readU32Le()
            val abCount = cur.readU64Le()
            val pFlags = cur.readU32Le()
            val denseA = (pFlags and PERM_FLAG_DENSE_A) != 0
            val aKeys = if (denseA) null else EliasFano.readFrom(cur)
            val bOffsets = RunBoundaries.readFrom(cur)
            val bPef = PefArray.readFrom(cur)
            val cOffsets = RunBoundaries.readFrom(cur)
            val cPef = PefArray.readFrom(cur)
            return CsrPermutation(tripleCount, aCount, abCount, denseA, aKeys, bOffsets, bPef, cOffsets, cPef)
        }
    }
}
