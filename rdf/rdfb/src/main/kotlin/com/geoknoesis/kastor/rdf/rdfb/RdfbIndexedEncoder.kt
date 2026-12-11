// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdfb

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Direction
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.LangString
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.TripleTerm
import com.geoknoesis.kastor.rdf.vocab.XSD
import java.util.TreeMap

private data class LangBucketKey(val lang: String, val dirByte: Int) : Comparable<LangBucketKey> {
    override fun compareTo(other: LangBucketKey): Int {
        val c = compareUtf8(lang, other.lang)
        return if (c != 0) c else dirByte - other.dirByte
    }
}

private class IndexedTermCollector(val preset: RdfbPreset, val canonical: Boolean) {
    val sIris: HashSet<String> = HashSet()
    val oIris: HashSet<String> = HashSet()
    val pFreq: HashMap<String, Long> = HashMap()
    val bnodes: HashSet<BlankNode> = HashSet()
    val ints: HashSet<Long> = HashSet()
    val dbls: HashSet<Long> = HashSet()
    var boolMask: Int = 0
    val hexs: HashSet<ByteKey> = HashSet()
    val plainStrs: HashSet<String> = HashSet()
    val langBuckets: TreeMap<LangBucketKey, HashSet<String>> = TreeMap()
    val typedBuckets: TreeMap<String, HashSet<String>> = TreeMap(UTF8_STRING_COMPARATOR)
    val ttSet: LinkedHashSet<RdfTriple> = LinkedHashSet()
    var hasTripleTerms: Boolean = false
    var hasDirLang: Boolean = false

    fun scanResourceAsSubject(res: RdfResource) {
        when (res) {
            is Iri -> if (preset.lookup(res) == null) sIris.add(res.value)
            is BlankNode -> bnodes.add(res)
        }
    }

    fun scanObject(term: RdfTerm) {
        when (term) {
            is Iri -> if (preset.lookup(term) == null) oIris.add(term.value)
            is BlankNode -> bnodes.add(term)
            is Literal -> scanLiteral(term)
            is TripleTerm -> scanTripleTerm(term.triple)
            else -> throw RdfbException(RdfbErrorCode.SYNTAX_TERM_POSITION, 0, "Unsupported RDF term in object position")
        }
    }

    private fun scanTripleTerm(tt: RdfTriple) {
        hasTripleTerms = true
        if (ttSet.add(tt)) {
            scanResourceAsSubject(tt.subject)
            pFreq[tt.predicate.value] = (pFreq[tt.predicate.value] ?: 0L) + 1L
            scanObject(tt.obj)
        }
    }

    private fun scanLiteral(raw: Literal) {
        val nl = RdfbComparators.normalizeLiteral(raw, canonical)
        if (nl is LangString) {
            val db = when (nl.direction) {
                null -> 0
                Direction.LTR -> { hasDirLang = true; 1 }
                Direction.RTL -> { hasDirLang = true; 2 }
            }
            langBuckets.getOrPut(LangBucketKey(nl.lang, db)) { HashSet() }.add(nl.lexical)
            return
        }
        val dt = nl.datatype
        val lex = nl.lexical
        when (dt) {
            XSD.string -> plainStrs.add(lex)
            XSD.integer -> {
                val iv = parseCanonicalLong(lex)
                if (iv != null) ints.add(iv) else addTypedFallback(dt, lex)
            }
            XSD.double -> {
                val fv = parseCanonicalDouble(lex)
                if (fv != null) dbls.add(doubleToSortableLong(fv)) else addTypedFallback(dt, lex)
            }
            XSD.boolean -> when (lex) {
                "false" -> boolMask = boolMask or 1
                "true" -> boolMask = boolMask or 2
                else -> addTypedFallback(dt, lex)
            }
            XSD.hexBinary -> {
                val b = parseCanonicalHexUpper(lex)
                if (b != null) hexs.add(ByteKey(b)) else addTypedFallback(dt, lex)
            }
            else -> addTypedFallback(dt, lex)
        }
    }

    private fun addTypedFallback(dt: Iri, lex: String) {
        if (preset.lookup(dt) == null) oIris.add(dt.value)
        typedBuckets.getOrPut(dt.value) { HashSet() }.add(lex)
    }
}

private class BuiltDict(
    val bands: DictBands,
    val dictBytes: ByteArray,
    val iriToId: HashMap<String, Int>,
    val bnodeToId: HashMap<BlankNode, Int>,
    val iriToPred: HashMap<String, Int>,
    val ttToId: HashMap<RdfTriple, Int>,
    val intToId: HashMap<Long, Int>,
    val dblToId: HashMap<Long, Int>,
    val hexToId: HashMap<ByteKey, Int>,
    val plainToId: HashMap<String, Int>,
    val langToId: HashMap<Triple<String, Int, String>, Int>,
    val typedToId: HashMap<Pair<String, String>, Int>,
    val boolMask: Int,
    val l5bEnd: Int,
    val canonical: Boolean
) {
    fun resolveSubject(s: RdfResource): Int = when (s) {
        is Iri -> iriToId[s.value]!!
        is BlankNode -> bnodeToId[s]!!
    }

    fun resolveObject(term: RdfTerm): Int = when (term) {
        is Iri -> iriToId[term.value]!!
        is BlankNode -> bnodeToId[term]!!
        is Literal -> resolveLiteral(term)
        is TripleTerm -> ttToId[term.triple]!!
        else -> throw RdfbException(RdfbErrorCode.SYNTAX_TERM_POSITION, 0, "Unsupported RDF term in object position")
    }

    fun resolveLiteral(raw: Literal): Int {
        val nl = RdfbComparators.normalizeLiteral(raw, canonical)
        if (nl is LangString) {
            val db = when (nl.direction) {
                null -> 0
                Direction.LTR -> 1
                Direction.RTL -> 2
            }
            return langToId[Triple(nl.lang, db, nl.lexical)]!!
        }
        val dt = nl.datatype
        val lex = nl.lexical
        return when (dt) {
            XSD.string -> plainToId[lex]!!
            XSD.integer -> parseCanonicalLong(lex)?.let { intToId[it] } ?: typedToId[dt.value to lex]!!
            XSD.double -> parseCanonicalDouble(lex)?.let { dblToId[doubleToSortableLong(it)] } ?: typedToId[dt.value to lex]!!
            XSD.boolean -> when (lex) {
                "false" -> l5bEnd
                "true" -> if ((boolMask and 1) != 0) l5bEnd + 1 else l5bEnd
                else -> typedToId[dt.value to lex]!!
            }
            XSD.hexBinary -> parseCanonicalHexUpper(lex)?.let { hexToId[ByteKey(it)] } ?: typedToId[dt.value to lex]!!
            else -> typedToId[dt.value to lex]!!
        }
    }
}

private class BuiltSection(val secType: Int, val graphIdx: Int, val elemCount: Long, val bytes: ByteArray)

private class BuiltGraphDir(
    val graphTermId: Int,
    val tripleCount: Long,
    val spoSec: Int,
    val posSec: Int,
    val ospSec: Int,
    val statsSec: Int
)

internal fun encodeIndexedQuads(quads: List<RdfbQuad>, options: RdfbIndexOptions): ByteArray {
    val fanoutLog2 = options.blockFanoutLog2.coerceIn(4, 8)
    val blockSize = 1 shl fanoutLog2
    val idxMask = options.indexMask or RdfbIndexMask.SPO
    val preset = options.preset

    val (graphsMap, hasNamedGraphs, totalQuads) = deduplicateQuadsByGraph(quads)
    val collector = IndexedTermCollector(preset, options.canonical)
    for ((g, triples) in graphsMap) {
        if (g != null) collector.scanResourceAsSubject(g)
        for (t in triples) {
            collector.scanResourceAsSubject(t.subject)
            collector.pFreq[t.predicate.value] = (collector.pFreq[t.predicate.value] ?: 0L) + 1L
            collector.scanObject(t.obj)
        }
    }

    val dict = buildIndexedDictionary(collector, blockSize, options.codec)
    val (sections, graphDirs) = buildGraphSections(graphsMap, dict, idxMask)

    return assembleIndexedFile(
        options = options,
        fanoutLog2 = fanoutLog2,
        idxMask = idxMask,
        totalQuads = totalQuads,
        hasNamedGraphs = hasNamedGraphs,
        hasTripleTerms = collector.hasTripleTerms,
        hasDirLang = collector.hasDirLang,
        dictBytes = dict.dictBytes,
        sections = sections,
        graphDirs = graphDirs
    )
}

private fun buildIndexedDictionary(
    c: IndexedTermCollector,
    blockSize: Int,
    codec: RdfbCodec
): BuiltDict {
    val soList = c.sIris.filter { it in c.oIris }
    val sOnlyList = c.sIris.filter { it !in c.oIris }
    val oOnlyList = c.oIris.filter { it !in c.sIris }
    val pOnlyList = c.pFreq.keys.filter { c.preset.lookup(it) == null && it !in c.sIris && it !in c.oIris }

    val band1So = PrefixIriBand.build(soList, blockSize, codec)
    val band2SOnly = PrefixIriBand.build(sOnlyList, blockSize, codec)
    val band4OOnly = PrefixIriBand.build(oOnlyList, blockSize, codec)
    val band7POnly = PrefixIriBand.build(pOnlyList, blockSize, codec)

    val b0 = c.preset.size
    val b1 = b0 + band1So.count
    val b2 = b1 + band2SOnly.count
    val bnodesSorted = c.bnodes.sortedWith { a, b -> compareUtf8(a.id, b.id) }
    val b3 = b2 + bnodesSorted.size
    val b4 = b3 + band4OOnly.count

    val iriToId = HashMap<String, Int>()
    for (i in c.preset.entries.indices) iriToId[c.preset.entries[i].value] = i
    band1So.orderedIris().forEachIndexed { i, u -> iriToId[u] = b0 + i }
    band2SOnly.orderedIris().forEachIndexed { i, u -> iriToId[u] = b1 + i }
    band4OOnly.orderedIris().forEachIndexed { i, u -> iriToId[u] = b3 + i }
    val bnodeToId = HashMap<BlankNode, Int>()
    bnodesSorted.forEachIndexed { i, bn -> bnodeToId[bn] = b2 + i }

    val intsSorted = c.ints.toLongArray().also { it.sort() }
    val col5aInt = IntColumn.build(intsSorted)
    val intToId = HashMap<Long, Int>(intsSorted.size * 2)
    intsSorted.forEachIndexed { i, v -> intToId[v] = b4 + i }
    val l5aEnd = b4 + col5aInt.count

    val dblsSorted = c.dbls.toTypedArray().also { arr ->
        arr.sortWith { x, y -> java.lang.Long.compareUnsigned(x, y) }
    }.toLongArray()
    val dblToId = HashMap<Long, Int>(dblsSorted.size * 2)
    dblsSorted.forEachIndexed { i, v -> dblToId[v] = l5aEnd + i }
    val l5bEnd = l5aEnd + dblsSorted.size
    val l5cEnd = l5bEnd + Integer.bitCount(c.boolMask)

    val hexsSorted = c.hexs.sorted()
    val hexOffsets = IntArray(hexsSorted.size + 1)
    val hexWriter = ByteBufferWriter(64)
    val hexToId = HashMap<ByteKey, Int>(hexsSorted.size * 2)
    hexsSorted.forEachIndexed { i, bk ->
        hexToId[bk] = l5cEnd + i
        hexOffsets[i] = hexWriter.size
        hexWriter.writeBytes(bk.bytes)
    }
    hexOffsets[hexsSorted.size] = hexWriter.size
    val hexBytes = hexWriter.toByteArray()
    val l5eEnd = l5cEnd + hexsSorted.size

    val plainSorted = c.plainStrs.sortedWith(UTF8_STRING_COMPARATOR)
    val col5fStr = BlockedStringTable.build(plainSorted, blockSize, codec)
    val plainToId = HashMap<String, Int>(plainSorted.size * 2)
    plainSorted.forEachIndexed { i, s -> plainToId[s] = l5eEnd + i }
    val l5fEnd = l5eEnd + col5fStr.count

    val langToId = HashMap<Triple<String, Int, String>, Int>()
    val col5gLang = ArrayList<LangBucket>(c.langBuckets.size)
    var curId = l5fEnd
    for ((key, set) in c.langBuckets) {
        val sorted = set.sortedWith(UTF8_STRING_COMPARATOR)
        val tbl = BlockedStringTable.build(sorted, blockSize, codec)
        sorted.forEachIndexed { i, s -> langToId[Triple(key.lang, key.dirByte, s)] = curId + i }
        curId += tbl.count
        val dir = when (key.dirByte) { 1 -> Direction.LTR; 2 -> Direction.RTL; else -> null }
        col5gLang.add(LangBucket(key.lang, dir, curId, tbl))
    }
    val l5gEnd = curId

    val typedToId = HashMap<Pair<String, String>, Int>()
    val col5hTyped = ArrayList<DatatypeBucket>(c.typedBuckets.size)
    curId = l5gEnd
    for ((dtIri, set) in c.typedBuckets) {
        val dtTid = iriToId[dtIri]!!
        val sorted = set.sortedWith(UTF8_STRING_COMPARATOR)
        val tbl = BlockedStringTable.build(sorted, blockSize, codec)
        sorted.forEachIndexed { i, s -> typedToId[dtIri to s] = curId + i }
        curId += tbl.count
        col5hTyped.add(DatatypeBucket(dtTid, curId, tbl))
    }
    val l5hEnd = curId
    val b5 = l5hEnd
    val b6 = b5 + c.ttSet.size
    val b7 = b6 + band7POnly.count
    band7POnly.orderedIris().forEachIndexed { i, u -> iriToId[u] = b6 + i }

    val pSorted = c.pFreq.entries.sortedWith { a, b ->
        val fc = b.value.compareTo(a.value)
        if (fc != 0) fc else compareUtf8(a.key, b.key)
    }
    val predCount = pSorted.size
    val predToTerm = IntArray(predCount)
    val iriToPred = HashMap<String, Int>(predCount * 2)
    val termToPred = ArrayList<Pair<Int, Int>>(predCount)
    pSorted.forEachIndexed { pid, (u, _) ->
        val tid = iriToId[u]!!
        predToTerm[pid] = tid
        iriToPred[u] = pid
        termToPred.add(tid to pid)
    }
    termToPred.sortWith { a, b -> Integer.compareUnsigned(a.first, b.first) }

    val ttToId = HashMap<RdfTriple, Int>(c.ttSet.size * 2)
    val bands = DictBands(
        b0, b1, b2, b3, b4, b5, b6, b7, predCount,
        l5aEnd, l5bEnd, l5cEnd, l5eEnd, l5fEnd, l5gEnd, l5hEnd
    )
    val draft = BuiltDict(
        bands, ByteArray(0), iriToId, bnodeToId, iriToPred, ttToId,
        intToId, dblToId, hexToId, plainToId, langToId, typedToId,
        c.boolMask, l5bEnd, c.canonical
    )
    val band6Tt = buildTripleTermBand(c.ttSet, b5, draft)

    val dictOut = ByteBufferWriter(1024)
    serializeDictSection(
        dictOut, bands, predToTerm, termToPred, band1So, band2SOnly, band4OOnly, band7POnly,
        col5aInt, dblsSorted, c.boolMask, hexOffsets, hexBytes, col5fStr, col5gLang, col5hTyped, band6Tt
    )
    return BuiltDict(
        bands, dictOut.toByteArray(), iriToId, bnodeToId, iriToPred, ttToId,
        intToId, dblToId, hexToId, plainToId, langToId, typedToId,
        c.boolMask, l5bEnd, c.canonical
    )
}

private fun buildTripleTermBand(
    ttSet: Set<RdfTriple>,
    b5: Int,
    dict: BuiltDict
): TripleTermTable {
    fun depthOf(tt: RdfTriple): Int = when (val o = tt.obj) {
        is TripleTerm -> depthOf(o.triple) + 1
        else -> 0
    }
    val byDepth = TreeMap<Int, ArrayList<RdfTriple>>()
    for (tt in ttSet) byDepth.getOrPut(depthOf(tt)) { ArrayList() }.add(tt)
    val maxDepth = if (byDepth.isEmpty()) 0 else byDepth.lastKey()
    val depthOffsets = IntArray(maxDepth + 2)
    val ts = IntList(ttSet.size)
    val tp = IntList(ttSet.size)
    val to = IntList(ttSet.size)
    for (d in 0..maxDepth) {
        depthOffsets[d] = ts.size
        val layer = byDepth[d] ?: continue
        val resolved = layer.map { tt ->
            val s = dict.resolveSubject(tt.subject)
            val p = dict.iriToPred[tt.predicate.value]!!
            val o = dict.resolveObject(tt.obj)
            Pair(IntTriple(p, s, o), tt)
        }.sortedBy { it.first }
        for ((ids, tt) in resolved) {
            dict.ttToId[tt] = b5 + ts.size
            ts.add(ids.b)
            tp.add(ids.a)
            to.add(ids.c)
        }
    }
    depthOffsets[maxDepth + 1] = ts.size
    return TripleTermTable(maxDepth, depthOffsets, ts.toArray(), tp.toArray(), to.toArray())
}

@Suppress("LongParameterList")
private fun serializeDictSection(
    out: ByteBufferWriter,
    bands: DictBands,
    predToTerm: IntArray,
    termToPred: List<Pair<Int, Int>>,
    band1So: PrefixIriBand,
    band2SOnly: PrefixIriBand,
    band4OOnly: PrefixIriBand,
    band7POnly: PrefixIriBand,
    col5aInt: IntColumn,
    dblsSorted: LongArray,
    boolMask: Int,
    hexOffsets: IntArray,
    hexBytes: ByteArray,
    col5fStr: BlockedStringTable,
    col5gLang: List<LangBucket>,
    col5hTyped: List<DatatypeBucket>,
    band6Tt: TripleTermTable
) {
    bands.writeTo(out)
    for (t in predToTerm) out.writeU32Le(t)
    for ((t, p) in termToPred) { out.writeU32Le(t); out.writeU32Le(p) }
    band1So.writeTo(out)
    band2SOnly.writeTo(out)
    band4OOnly.writeTo(out)
    band7POnly.writeTo(out)
    col5aInt.writeTo(out)
    out.writeVarUInt(dblsSorted.size)
    for (u in dblsSorted) out.writeU64Le(u)
    out.writeByte(boolMask)
    out.writeVarUInt(hexOffsets.size - 1)
    for (off in hexOffsets) out.writeU32Le(off)
    out.writeVarUInt(hexBytes.size)
    out.writeBytes(hexBytes)
    col5fStr.writeTo(out)
    out.writeVarUInt(col5gLang.size)
    for (bkt in col5gLang) {
        out.writeUtf8(bkt.lang)
        out.writeByte(when (bkt.direction) { null -> 0; Direction.LTR -> 1; Direction.RTL -> 2 })
        out.writeU32Le(bkt.cumEnd)
        bkt.strings.writeTo(out)
    }
    out.writeVarUInt(col5hTyped.size)
    for (bkt in col5hTyped) {
        out.writeU32Le(bkt.dtTermId)
        out.writeU32Le(bkt.cumEnd)
        bkt.strings.writeTo(out)
    }
    band6Tt.writeTo(out)
}

private fun buildGraphSections(
    graphsMap: Map<RdfResource?, List<RdfTriple>>,
    dict: BuiltDict,
    idxMask: Int
): Pair<List<BuiltSection>, List<BuiltGraphDir>> {
    val entries = graphsMap.entries.map { (g, triples) ->
        val gid = g?.let { dict.resolveSubject(it) }
        val spo = triples.map { t ->
            IntTriple(dict.resolveSubject(t.subject), dict.iriToPred[t.predicate.value]!!, dict.resolveObject(t.obj))
        }.sorted().distinct()
        Pair(gid, spo)
    }.sortedWith { (ga, _), (gb, _) ->
        when {
            ga == null && gb == null -> 0
            ga == null -> -1
            gb == null -> 1
            else -> Integer.compareUnsigned(ga, gb)
        }
    }
    val sections = ArrayList<BuiltSection>()
    val dirs = ArrayList<BuiltGraphDir>(entries.size)
    for ((gIdx, pair) in entries.withIndex()) {
        val (gid, spoIds) = pair
        val tc = spoIds.size.toLong()
        val spoSec = addPermSection(sections, SEC_IDX_SPO, gIdx, tc, spoIds, maxOf(dict.bands.b3BnodeEnd, 1), false)
        val posSec = if ((idxMask and RdfbIndexMask.POS) != 0) {
            val posIds = spoIds.map { IntTriple(it.b, it.c, it.a) }.sorted()
            addPermSection(sections, SEC_IDX_POS, gIdx, tc, posIds, maxOf(dict.bands.predCount, 1), true)
        } else NO_SECTION_SENTINEL
        val ospSec = if ((idxMask and RdfbIndexMask.OSP) != 0) {
            val ospIds = spoIds.map { IntTriple(it.c, it.a, it.b) }.sorted()
            addPermSection(sections, SEC_IDX_OSP, gIdx, tc, ospIds, maxOf(dict.bands.b6TtEnd, 1), false)
        } else NO_SECTION_SENTINEL
        val statsSec = if ((idxMask and RdfbIndexMask.DICT_STATS) != 0) {
            addStatsSection(sections, gIdx, spoIds, dict.bands.predCount)
        } else NO_SECTION_SENTINEL
        dirs.add(BuiltGraphDir(gid ?: DEFAULT_GRAPH_TERM_SENTINEL, tc, spoSec, posSec, ospSec, statsSec))
    }
    return Pair(sections, dirs)
}

private fun addPermSection(
    sections: ArrayList<BuiltSection>,
    secType: Int,
    gIdx: Int,
    tc: Long,
    triples: List<IntTriple>,
    aUniverse: Int,
    denseA: Boolean
): Int {
    val perm = CsrPermutation.build(triples, aUniverse, denseA)
    val buf = ByteBufferWriter(128)
    perm.writeTo(buf)
    val idx = sections.size
    sections.add(BuiltSection(secType, gIdx, tc, buf.toByteArray()))
    return idx
}

private fun addStatsSection(
    sections: ArrayList<BuiltSection>,
    gIdx: Int,
    spoIds: List<IntTriple>,
    predCount: Int
): Int {
    val counts = LongArray(predCount)
    val byS = Array(predCount) { HashSet<Int>() }
    val byO = Array(predCount) { HashSet<Int>() }
    for (t in spoIds) {
        counts[t.b]++
        byS[t.b].add(t.a)
        byO[t.b].add(t.c)
    }
    val buf = ByteBufferWriter(predCount * 24 + 8)
    for (p in 0 until predCount) {
        buf.writeU64Le(counts[p])
        buf.writeU64Le(byS[p].size.toLong())
        buf.writeU64Le(byO[p].size.toLong())
    }
    val idx = sections.size
    sections.add(BuiltSection(SEC_DICT_STATS, gIdx, predCount.toLong(), buf.toByteArray()))
    return idx
}

@Suppress("LongParameterList")
private fun assembleIndexedFile(
    options: RdfbIndexOptions,
    fanoutLog2: Int,
    idxMask: Int,
    totalQuads: Long,
    hasNamedGraphs: Boolean,
    hasTripleTerms: Boolean,
    hasDirLang: Boolean,
    dictBytes: ByteArray,
    sections: List<BuiltSection>,
    graphDirs: List<BuiltGraphDir>
): ByteArray {
    val metaBytes = encodeMetadataWithPreset(options.metadata, options.preset, options.canonical)

    val dirOffset = alignUp(INDEXED_HEADER_LEN + metaBytes.size, SECTION_ALIGN)
    val dictOffset = alignUp(dirOffset + sections.size * 32, SECTION_ALIGN)
    val graphDirOffset = alignUp(dictOffset + dictBytes.size, SECTION_ALIGN)
    var curOff = alignUp(graphDirOffset + 4 + graphDirs.size * 28, SECTION_ALIGN)
    val secOffsets = IntArray(sections.size)
    for (i in sections.indices) {
        secOffsets[i] = curOff
        curOff = alignUp(curOff + sections[i].bytes.size, SECTION_ALIGN)
    }

    var flagBits = 0
    if (options.canonical) flagBits = flagBits or RdfbFlags.CANONICAL
    if (hasNamedGraphs) flagBits = flagBits or RdfbFlags.DATASET
    if (hasTripleTerms) flagBits = flagBits or RdfbFlags.TRIPLE_TERMS
    if (hasDirLang) flagBits = flagBits or RdfbFlags.DIR_LANG
    if (metaBytes.isNotEmpty()) flagBits = flagBits or RdfbFlags.HAS_METADATA

    val out = ByteBufferWriter(curOff + 4)
    writeCommonHeader(out, RdfbProfile.INDEXED, options.codec, flagBits, options.preset.id, 32, totalQuads, metaBytes.size)
    out.writeU32Le(sections.size)
    out.writeU16Le(idxMask)
    out.writeByte(fanoutLog2)
    out.writeByte(7)
    out.writeU64Le(dirOffset.toLong())
    out.writeU64Le(dictOffset.toLong())
    out.writeU64Le(graphDirOffset.toLong())
    out.writeBytes(metaBytes)
    out.padTo(dirOffset)
    for (i in sections.indices) {
        val s = sections[i]
        out.writeU16Le(s.secType)
        out.writeU16Le(0)
        out.writeU32Le(s.graphIdx)
        out.writeU64Le(secOffsets[i].toLong())
        out.writeU64Le(s.bytes.size.toLong())
        out.writeU64Le(s.elemCount)
    }
    out.padTo(dictOffset)
    out.writeBytes(dictBytes)
    out.padTo(graphDirOffset)
    out.writeU32Le(graphDirs.size)
    for (gd in graphDirs) {
        out.writeU32Le(gd.graphTermId)
        out.writeU64Le(gd.tripleCount)
        out.writeU32Le(gd.spoSec)
        out.writeU32Le(gd.posSec)
        out.writeU32Le(gd.ospSec)
        out.writeU32Le(gd.statsSec)
    }
    for (i in sections.indices) {
        out.padTo(secOffsets[i])
        out.writeBytes(sections[i].bytes)
    }
    out.padTo(curOff)
    val fileCrc = crc32c(out.rawBacking(), 0, out.size)
    out.writeU32Le(fileCrc)
    return out.toByteArray()
}
