// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdfb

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
