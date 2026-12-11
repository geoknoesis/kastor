// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdfb

import com.geoknoesis.kastor.rdf.Direction
import java.util.concurrent.atomic.AtomicLong

private val INDEX_SCOPE_SEQ: AtomicLong = AtomicLong(0L)

private class SectionDesc(val secType: Int, val byteOffset: Int, val byteLength: Int)

internal class LoadedIndexState(
    val header: RdfbHeader,
    val preset: RdfbPreset,
    val bands: DictBands,
    val predToTerm: IntArray,
    val termToPredKeys: IntArray,
    val termToPredVals: IntArray,
    val band1So: PrefixIriBand,
    val band2SOnly: PrefixIriBand,
    val band4OOnly: PrefixIriBand,
    val band7POnly: PrefixIriBand,
    val col5aInt: IntColumn,
    val col5bDbl: LongArray,
    val col5cBoolMask: Int,
    val col5eHexOffsets: IntArray,
    val col5eHexBytes: ByteArray,
    val col5fStr: BlockedStringTable,
    val col5gLang: List<LangBucket>,
    val col5hTyped: List<DatatypeBucket>,
    val band6Tt: TripleTermTable,
    val bnodePrefix: String,
    val graphs: List<IndexedGraph>,
    val namedGraphMap: Map<Int, Int>,
    val defaultGraphIdx: Int?
)

internal fun loadIndexedState(
    bytes: ByteArray,
    limits: RdfbLimits,
    customPresets: List<RdfbPreset>
): LoadedIndexState {
    val (hdr, _) = peekHeaderInternal(bytes)
    if (hdr.profile != RdfbProfile.INDEXED) {
        throw RdfbException(RdfbErrorCode.UNSUPPORTED_PROFILE, 8, "Expected Indexed profile (0x02), got ${hdr.profile}")
    }
    if (bytes.size < INDEXED_HEADER_LEN + 4) {
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, 0, "Truncated Indexed RDF-B file")
    }
    val bodyEnd = bytes.size - 4
    val storedCrc = readU32LeAt(bytes, bodyEnd)
    val actualCrc = crc32c(bytes, 0, bodyEnd)
    if (storedCrc != actualCrc) {
        throw RdfbException(
            RdfbErrorCode.CHECKSUM_MISMATCH,
            bodyEnd,
            "Indexed file CRC-32C mismatch: stored 0x%08X, computed 0x%08X".format(storedCrc, actualCrc)
        )
    }
    if (hdr.quadCount > limits.maxQuads) {
        throw RdfbException(RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED, 16, "quad_count exceeds maxQuads")
    }
    val preset = resolvePreset(hdr, customPresets)

    val ext = ByteCursor(bytes, COMMON_HEADER_LEN, INDEXED_HEADER_LEN, canonical = false)
    val sectionCount = ext.readU32Le()
    ext.readU16Le() // index_mask
    val fanoutLog2 = ext.readU8()
    ext.readU8() // pef_log2
    if (fanoutLog2 !in 4..10) {
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, 38, "Invalid block_fanout_log2 $fanoutLog2")
    }
    val blockSize = 1 shl fanoutLog2
    val dirOffset = ext.readU64Le().toInt()
    val dictOffset = ext.readU64Le().toInt()
    val graphDirOffset = ext.readU64Le().toInt()
    if (dirOffset % SECTION_ALIGN != 0 || dictOffset % SECTION_ALIGN != 0 || graphDirOffset % SECTION_ALIGN != 0) {
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, 40, "Indexed section offsets must be 64-byte aligned")
    }

    val secDescs = readSectionDirectory(bytes, dirOffset, sectionCount, bodyEnd)
    val dictState = readDictionarySection(bytes, dictOffset, bodyEnd, blockSize, hdr.codec, preset)
    val (graphs, namedMap, defIdx) = readGraphDirectory(bytes, graphDirOffset, bodyEnd, secDescs, dictState.bands.predCount)
    val bnodePrefix = "rdfbi${INDEX_SCOPE_SEQ.incrementAndGet()}_"

    return LoadedIndexState(
        header = hdr,
        preset = preset,
        bands = dictState.bands,
        predToTerm = dictState.predToTerm,
        termToPredKeys = dictState.termToPredKeys,
        termToPredVals = dictState.termToPredVals,
        band1So = dictState.band1So,
        band2SOnly = dictState.band2SOnly,
        band4OOnly = dictState.band4OOnly,
        band7POnly = dictState.band7POnly,
        col5aInt = dictState.col5aInt,
        col5bDbl = dictState.col5bDbl,
        col5cBoolMask = dictState.col5cBoolMask,
        col5eHexOffsets = dictState.col5eHexOffsets,
        col5eHexBytes = dictState.col5eHexBytes,
        col5fStr = dictState.col5fStr,
        col5gLang = dictState.col5gLang,
        col5hTyped = dictState.col5hTyped,
        band6Tt = dictState.band6Tt,
        bnodePrefix = bnodePrefix,
        graphs = graphs,
        namedGraphMap = namedMap,
        defaultGraphIdx = defIdx
    )
}

private fun readSectionDirectory(
    bytes: ByteArray,
    dirOffset: Int,
    sectionCount: Int,
    bodyEnd: Int
): List<SectionDesc> {
    val dirEnd = dirOffset + sectionCount * 32
    if (sectionCount < 0 || dirEnd < dirOffset || dirEnd > bodyEnd) {
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, dirOffset, "Truncated Section Directory")
    }
    val cur = ByteCursor(bytes, dirOffset, dirEnd, canonical = false)
    val out = ArrayList<SectionDesc>(sectionCount)
    for (i in 0 until sectionCount) {
        val secType = cur.readU16Le()
        cur.readU16Le() // flags
        cur.readU32Le() // graph_idx
        val bo = cur.readU64Le().toInt()
        val bl = cur.readU64Le().toInt()
        cur.readU64Le() // elem_count
        if (bo < 0 || bl < 0 || bo % SECTION_ALIGN != 0 || bo + bl > bodyEnd) {
            throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, dirOffset, "Invalid section offset/length")
        }
        out.add(SectionDesc(secType, bo, bl))
    }
    return out
}

private class LoadedDictSection(
    val bands: DictBands,
    val predToTerm: IntArray,
    val termToPredKeys: IntArray,
    val termToPredVals: IntArray,
    val band1So: PrefixIriBand,
    val band2SOnly: PrefixIriBand,
    val band4OOnly: PrefixIriBand,
    val band7POnly: PrefixIriBand,
    val col5aInt: IntColumn,
    val col5bDbl: LongArray,
    val col5cBoolMask: Int,
    val col5eHexOffsets: IntArray,
    val col5eHexBytes: ByteArray,
    val col5fStr: BlockedStringTable,
    val col5gLang: List<LangBucket>,
    val col5hTyped: List<DatatypeBucket>,
    val band6Tt: TripleTermTable
)

private fun readDictionarySection(
    bytes: ByteArray,
    dictOffset: Int,
    bodyEnd: Int,
    blockSize: Int,
    codec: RdfbCodec,
    preset: RdfbPreset
): LoadedDictSection {
    if (dictOffset < 0 || dictOffset >= bodyEnd) {
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, 48, "dict_offset out of bounds")
    }
    val cur = ByteCursor(bytes, dictOffset, bodyEnd, canonical = false)
    val bands = DictBands.readFrom(cur)
    if (bands.b0PresetEnd != preset.size) {
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, dictOffset, "Dictionary preset band length mismatch")
    }
    val predToTerm = IntArray(bands.predCount) { cur.readU32Le() }
    val termToPredKeys = IntArray(bands.predCount)
    val termToPredVals = IntArray(bands.predCount)
    for (i in 0 until bands.predCount) {
        termToPredKeys[i] = cur.readU32Le()
        termToPredVals[i] = cur.readU32Le()
    }
    val band1So = PrefixIriBand.readFrom(cur, blockSize, codec)
    val band2SOnly = PrefixIriBand.readFrom(cur, blockSize, codec)
    val band4OOnly = PrefixIriBand.readFrom(cur, blockSize, codec)
    val band7POnly = PrefixIriBand.readFrom(cur, blockSize, codec)
    val col5aInt = IntColumn.readFrom(cur)
    val dblCnt = cur.readVarUIntInt()
    val col5bDbl = LongArray(dblCnt) { cur.readU64Le() }
    val col5cBoolMask = cur.readU8()
    val hexCnt = cur.readVarUIntInt()
    val col5eHexOffsets = IntArray(hexCnt + 1) { cur.readU32Le() }
    val hexLen = cur.readVarUIntInt()
    val col5eHexBytes = cur.readBytes(hexLen)
    val col5fStr = BlockedStringTable.readFrom(cur, blockSize, codec)
    val langCnt = cur.readVarUIntInt()
    val col5gLang = ArrayList<LangBucket>(cur.safeCap(langCnt, 8))
    for (i in 0 until langCnt) {
        val lang = cur.readUtf8()
        val dir = when (val d = cur.readU8()) {
            0 -> null
            1 -> Direction.LTR
            2 -> Direction.RTL
            else -> throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Invalid lang direction byte $d")
        }
        val cumEnd = cur.readU32Le()
        col5gLang.add(LangBucket(lang, dir, cumEnd, BlockedStringTable.readFrom(cur, blockSize, codec)))
    }
    val dtCnt = cur.readVarUIntInt()
    val col5hTyped = ArrayList<DatatypeBucket>(cur.safeCap(dtCnt, 8))
    for (i in 0 until dtCnt) {
        val dtTid = cur.readU32Le()
        val cumEnd = cur.readU32Le()
        col5hTyped.add(DatatypeBucket(dtTid, cumEnd, BlockedStringTable.readFrom(cur, blockSize, codec)))
    }
    val band6Tt = TripleTermTable.readFrom(cur, bands.b5LitEnd)
    return LoadedDictSection(
        bands, predToTerm, termToPredKeys, termToPredVals, band1So, band2SOnly, band4OOnly, band7POnly,
        col5aInt, col5bDbl, col5cBoolMask, col5eHexOffsets, col5eHexBytes, col5fStr, col5gLang, col5hTyped, band6Tt
    )
}

private fun readGraphDirectory(
    bytes: ByteArray,
    graphDirOffset: Int,
    bodyEnd: Int,
    secDescs: List<SectionDesc>,
    predCount: Int
): Triple<List<IndexedGraph>, Map<Int, Int>, Int?> {
    if (graphDirOffset < 0 || graphDirOffset >= bodyEnd) {
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, 56, "graph_dir_offset out of bounds")
    }
    val cur = ByteCursor(bytes, graphDirOffset, bodyEnd, canonical = false)
    val graphCount = cur.readU32Le()
    val graphs = ArrayList<IndexedGraph>(graphCount)
    val namedMap = HashMap<Int, Int>()
    var defIdx: Int? = null
    for (gi in 0 until graphCount) {
        val rawGid = cur.readU32Le()
        val graphTid = if (rawGid == DEFAULT_GRAPH_TERM_SENTINEL) null else rawGid
        val tc = cur.readU64Le()
        val spoSec = cur.readU32Le()
        val posSec = cur.readU32Le()
        val ospSec = cur.readU32Le()
        val statsSec = cur.readU32Le()
        val spo = readPerm(bytes, secDescs, spoSec, SEC_IDX_SPO, graphDirOffset)
            ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, graphDirOffset, "Missing mandatory SPO index")
        val pos = readPerm(bytes, secDescs, posSec, SEC_IDX_POS, graphDirOffset)
        val osp = readPerm(bytes, secDescs, ospSec, SEC_IDX_OSP, graphDirOffset)
        val stats = readStats(bytes, secDescs, statsSec, predCount, graphDirOffset)
        if (graphTid != null) namedMap[graphTid] = gi else defIdx = gi
        graphs.add(IndexedGraph(graphTid, tc, spo, pos, osp, stats))
    }
    return Triple(graphs, namedMap, defIdx)
}

private fun readPerm(
    bytes: ByteArray,
    secDescs: List<SectionDesc>,
    secIdx: Int,
    expectedType: Int,
    errOff: Int
): CsrPermutation? {
    if (secIdx == NO_SECTION_SENTINEL) return null
    val sd = secDescs.getOrNull(secIdx)
        ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, errOff, "Graph section index $secIdx out of bounds")
    if (sd.secType != expectedType) {
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, sd.byteOffset, "Section type mismatch")
    }
    return CsrPermutation.readFrom(ByteCursor(bytes, sd.byteOffset, sd.byteOffset + sd.byteLength, canonical = false))
}

private fun readStats(
    bytes: ByteArray,
    secDescs: List<SectionDesc>,
    statsSec: Int,
    predCount: Int,
    errOff: Int
): List<RdfbPredicateStats> {
    if (statsSec == NO_SECTION_SENTINEL) return emptyList()
    val sd = secDescs.getOrNull(statsSec)
        ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, errOff, "Stats section index $statsSec out of bounds")
    val cur = ByteCursor(bytes, sd.byteOffset, sd.byteOffset + sd.byteLength, canonical = false)
    val out = ArrayList<RdfbPredicateStats>(predCount)
    for (p in 0 until predCount) {
        out.add(RdfbPredicateStats(cur.readU64Le(), cur.readU64Le(), cur.readU64Le()))
    }
    return out
}
