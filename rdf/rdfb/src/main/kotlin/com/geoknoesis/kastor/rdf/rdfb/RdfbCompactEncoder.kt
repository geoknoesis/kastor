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
import java.nio.charset.StandardCharsets
import java.util.TreeMap
import java.util.TreeSet

internal const val TAG_PRESET_IRI: Int = 0x00
internal const val TAG_LOCAL_IRI: Int = 0x01
internal const val TAG_BNODE: Int = 0x02
internal const val TAG_PLAIN_STR: Int = 0x03
internal const val TAG_LANG_STR: Int = 0x04
internal const val TAG_DIR_LANG_STR: Int = 0x05
internal const val TAG_CANON_INT: Int = 0x06
internal const val TAG_CANON_BOOL: Int = 0x07
internal const val TAG_CANON_F64: Int = 0x08
internal const val TAG_CANON_HEX_UPPER: Int = 0x09
internal const val TAG_TYPED_LIT: Int = 0x0B
internal const val TAG_SHARED_LIT_REF: Int = 0x0C
internal const val TAG_TRIPLE_TERM_REF: Int = 0x0D
internal const val TAG_RDF_LIST: Int = 0x0E
internal const val TAG_INLINE_BNODE: Int = 0x0F

internal const val GRAPH_DEFAULT: Int = 0x00
internal const val GRAPH_PRESET_IRI: Int = 0x01
internal const val GRAPH_LOCAL_IRI: Int = 0x02
internal const val GRAPH_BNODE: Int = 0x03

private data class GraphBNodeKey(val graph: RdfResource?, val bnode: BlankNode)

private class CompactEncodeState(
    val options: RdfbCompactOptions,
    val graphs: Map<RdfResource?, List<RdfTriple>>,
    val listHeads: Map<GraphBNodeKey, List<RdfTerm>>,
    val listCells: Set<GraphBNodeKey>
) {
    val preset: RdfbPreset = options.preset
    val localIris: TreeSet<String> = TreeSet(UTF8_STRING_COMPARATOR)
    val langs: TreeSet<String> = TreeSet(UTF8_STRING_COMPARATOR)
    val litCounts: HashMap<Literal, Int> = HashMap()
    val tripleTerms: LinkedHashSet<RdfTriple> = LinkedHashSet()
    var hasDirLang: Boolean = false
    var hasTripleTerms: Boolean = false

    val localIriId: HashMap<String, Int> = HashMap()
    val langId: HashMap<String, Int> = HashMap()
    val sharedLitId: HashMap<Literal, Int> = HashMap()
    val bnodeId: HashMap<BlankNode, Int> = HashMap()
    val ttId: HashMap<RdfTriple, Int> = HashMap()
}

internal fun encodeCompactQuads(quads: List<RdfbQuad>, options: RdfbCompactOptions): ByteArray {
    val (graphs, hasNamedGraphs, totalQuadCount) = deduplicateQuadsByGraph(quads)
    val (listHeads, listCells, listSugarUsed) = if (options.listSugar) {
        detectRdfLists(graphs)
    } else {
        Triple(emptyMap(), emptySet(), false)
    }

    val state = CompactEncodeState(options, graphs, listHeads, listCells)
    collectDictionaryTerms(state)

    val initialCapacity = (totalQuadCount.coerceAtMost(1_000_000L).toInt() * 16 + 64)
    val body = ByteBufferWriter(initialCapacity)
    writeLocalIriTable(body, state)
    writeLangAndLiteralPool(body, state)
    assignBlankNodeIds(state)
    writeTripleTermTable(body, state)
    writeGraphBlocks(body, state)

    return assembleCompactFrame(body.toByteArray(), state, hasNamedGraphs, listSugarUsed, totalQuadCount)
}

private fun detectRdfLists(
    graphs: Map<RdfResource?, List<RdfTriple>>
): Triple<Map<GraphBNodeKey, List<RdfTerm>>, Set<GraphBNodeKey>, Boolean> {
    val indeg = HashMap<BlankNode, Int>()
    val bnodeGraphs = HashMap<BlankNode, HashSet<RdfResource?>>()
    countBlankNodeUsage(graphs, indeg, bnodeGraphs)

    val listHeads = HashMap<GraphBNodeKey, List<RdfTerm>>()
    val listCells = HashSet<GraphBNodeKey>()
    var used = false
    for ((g, triples) in graphs) {
        val bySubj = indexBlankSubjects(triples)
        for (t in triples) {
            if (t.predicate == IRI_RDF_REST || t.obj !is BlankNode) continue
            val headKey = GraphBNodeKey(g, t.obj as BlankNode)
            if (headKey in listCells) continue
            val extracted = extractValidListChain(t.obj, indeg, bnodeGraphs, bySubj) ?: continue
            used = true
            listHeads[headKey] = extracted.first
            for (cell in extracted.second) listCells.add(GraphBNodeKey(g, cell))
        }
    }
    return Triple(listHeads, listCells, used)
}

private fun countBlankNodeUsage(
    graphs: Map<RdfResource?, List<RdfTriple>>,
    indeg: HashMap<BlankNode, Int>,
    bnodeGraphs: HashMap<BlankNode, HashSet<RdfResource?>>
) {
    fun countRefs(term: RdfTerm, g: RdfResource?) {
        when (term) {
            is BlankNode -> {
                indeg[term] = (indeg[term] ?: 0) + 1
                bnodeGraphs.getOrPut(term) { HashSet() }.add(g)
            }
            is TripleTerm -> {
                val s = term.triple.subject
                if (s is BlankNode) {
                    indeg[s] = (indeg[s] ?: 0) + 1
                    bnodeGraphs.getOrPut(s) { HashSet() }.add(g)
                }
                countRefs(term.triple.obj, g)
            }
            else -> {}
        }
    }
    for ((g, triples) in graphs) {
        if (g is BlankNode) indeg[g] = (indeg[g] ?: 0) + 2
        for (t in triples) {
            if (t.subject is BlankNode) {
                bnodeGraphs.getOrPut(t.subject as BlankNode) { HashSet() }.add(g)
            }
            countRefs(t.obj, g)
        }
    }
}

private fun indexBlankSubjects(triples: List<RdfTriple>): HashMap<BlankNode, ArrayList<Pair<Iri, RdfTerm>>> {
    val map = HashMap<BlankNode, ArrayList<Pair<Iri, RdfTerm>>>()
    for (t in triples) {
        if (t.subject is BlankNode) {
            map.getOrPut(t.subject as BlankNode) { ArrayList(2) }.add(t.predicate to t.obj)
        }
    }
    return map
}

private fun extractValidListChain(
    start: RdfTerm,
    indeg: Map<BlankNode, Int>,
    bnodeGraphs: Map<BlankNode, Set<RdfResource?>>,
    bySubj: Map<BlankNode, List<Pair<Iri, RdfTerm>>>
): Pair<List<RdfTerm>, List<BlankNode>>? {
    val elems = ArrayList<RdfTerm>()
    val cells = ArrayList<BlankNode>()
    val seen = HashSet<BlankNode>()
    var cur: RdfTerm = start
    while (cur != IRI_RDF_NIL) {
        val cb = cur as? BlankNode ?: return null
        if (!seen.add(cb)) return null
        if (indeg[cb] != 1 || bnodeGraphs[cb]?.size != 1) return null
        val ps = bySubj[cb] ?: return null
        if (ps.size != 2) return null
        var firstVal: RdfTerm? = null
        var restVal: RdfTerm? = null
        for ((p, o) in ps) {
            if (p == IRI_RDF_FIRST) firstVal = o
            else if (p == IRI_RDF_REST) restVal = o
        }
        if (firstVal == null || restVal == null) return null
        cells.add(cb)
        elems.add(firstVal)
        if (elems.size > 65_536) return null
        cur = restVal
    }
    return if (elems.isEmpty()) null else Pair(elems, cells)
}

private fun collectDictionaryTerms(state: CompactEncodeState) {
    fun addIri(iri: Iri) {
        if (state.preset.lookup(iri) == null) state.localIris.add(iri.value)
    }

    fun scanTerm(term: RdfTerm, g: RdfResource?) {
        when (term) {
            is Iri -> addIri(term)
            is BlankNode -> {
                val elems = state.listHeads[GraphBNodeKey(g, term)]
                if (elems != null) {
                    for (e in elems) scanTerm(e, g)
                }
            }
            is Literal -> scanLiteral(term, state)
            is TripleTerm -> {
                state.hasTripleTerms = true
                if (state.tripleTerms.add(term.triple)) {
                    if (term.triple.subject is Iri) addIri(term.triple.subject as Iri)
                    addIri(term.triple.predicate)
                    scanTerm(term.triple.obj, g)
                }
            }
            else -> {}
        }
    }

    for ((g, triples) in state.graphs) {
        if (g is Iri) addIri(g)
        for (t in triples) {
            if (t.subject is BlankNode && GraphBNodeKey(g, t.subject as BlankNode) in state.listCells) continue
            if (t.subject is Iri) addIri(t.subject as Iri)
            addIri(t.predicate)
            scanTerm(t.obj, g)
        }
    }
}

private fun scanLiteral(lit: Literal, state: CompactEncodeState) {
    val nl = RdfbComparators.normalizeLiteral(lit, state.options.canonical)
    state.litCounts[nl] = (state.litCounts[nl] ?: 0) + 1
    when (nl) {
        is LangString -> {
            if (nl.direction != null) state.hasDirLang = true
            state.langs.add(nl.lang)
        }
        else -> {
            if (!isInlineScalarLiteral(nl) && nl.datatype != XSD.string && state.preset.lookup(nl.datatype) == null) {
                state.localIris.add(nl.datatype.value)
            }
        }
    }
}

private fun writeLocalIriTable(body: ByteBufferWriter, state: CompactEncodeState) {
    val byPrefix = TreeMap<String, ArrayList<String>>(UTF8_STRING_COMPARATOR)
    for (u in state.localIris) {
        val (pre, loc) = splitIri(u)
        byPrefix.getOrPut(pre) { ArrayList() }.add(loc)
    }
    body.writeVarUInt(byPrefix.size)
    var nextId = 0
    for ((pre, locs) in byPrefix) {
        locs.sortWith(UTF8_STRING_COMPARATOR)
        body.writeUtf8(pre)
        body.writeVarUInt(locs.size)
        var prevBytes = ByteArray(0)
        for (loc in locs) {
            val full = if (pre.isEmpty()) loc else pre + loc
            state.localIriId[full] = nextId++
            val locBytes = loc.toByteArray(StandardCharsets.UTF_8)
            val lcp = lcpLen(prevBytes, locBytes)
            val sufLen = locBytes.size - lcp
            body.writeVarUInt(lcp)
            body.writeVarUInt(sufLen)
            body.writeBytes(locBytes, lcp, sufLen)
            prevBytes = locBytes
        }
    }
}

private fun writeLangAndLiteralPool(body: ByteBufferWriter, state: CompactEncodeState) {
    val langsSorted = state.langs.toList()
    body.writeVarUInt(langsSorted.size)
    for (i in langsSorted.indices) {
        state.langId[langsSorted[i]] = i
        body.writeUtf8(langsSorted[i])
    }
    val shared = ArrayList<Literal>()
    for ((lit, cnt) in state.litCounts) {
        if (cnt >= 2 && shouldPoolLiteral(lit)) shared.add(lit)
    }
    shared.sortWith { a, b -> RdfbComparators.compareLiteral(a, b) }
    body.writeVarUInt(shared.size)
    for (i in shared.indices) {
        state.sharedLitId[shared[i]] = i
        writeLiteralDirect(body, shared[i], state)
    }
}

private fun shouldPoolLiteral(lit: Literal): Boolean {
    if (lit !is LangString) {
        if (lit.datatype == XSD.boolean) return false
        if (lit.datatype == XSD.integer && parseCanonicalLong(lit.lexical) != null) return false
    }
    return lit.lexical.toByteArray(StandardCharsets.UTF_8).size >= 4
}

private fun assignBlankNodeIds(state: CompactEncodeState) {
    val all = TreeSet<BlankNode> { a, b -> compareUtf8(a.id, b.id) }
    fun collectTerm(t: RdfTerm, g: RdfResource?) {
        when (t) {
            is BlankNode -> {
                val elems = state.listHeads[GraphBNodeKey(g, t)]
                if (elems != null) {
                    for (e in elems) collectTerm(e, g)
                } else {
                    all.add(t)
                }
            }
            is TripleTerm -> {
                if (t.triple.subject is BlankNode) all.add(t.triple.subject as BlankNode)
                collectTerm(t.triple.obj, g)
            }
            else -> {}
        }
    }
    for ((g, triples) in state.graphs) {
        if (g is BlankNode) all.add(g)
        for (t in triples) {
            if (t.subject is BlankNode) {
                val bn = t.subject as BlankNode
                if (GraphBNodeKey(g, bn) in state.listCells) continue
                all.add(bn)
            }
            collectTerm(t.obj, g)
        }
    }
    for (tt in state.tripleTerms) {
        if (tt.subject is BlankNode) all.add(tt.subject as BlankNode)
        collectTerm(tt.obj, null)
    }
    var idx = 0
    for (bn in all) state.bnodeId[bn] = idx++
}

private const val MAX_ENCODE_TRIPLE_TERM_DEPTH: Int = 64

private fun tripleTermDepth(tt: RdfTriple): Int {
    var depth = 0
    var cur: RdfTerm = tt.obj
    while (cur is TripleTerm) {
        depth++
        if (depth > MAX_ENCODE_TRIPLE_TERM_DEPTH) {
            throw RdfbException(
                RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED,
                0,
                "Triple-term nesting depth exceeds maximum ($MAX_ENCODE_TRIPLE_TERM_DEPTH)"
            )
        }
        cur = cur.triple.obj
    }
    return depth
}

private fun writeTripleTermTable(body: ByteBufferWriter, state: CompactEncodeState) {
    val ttList = state.tripleTerms.map { tripleTermDepth(it) to it }.sortedWith { (da, ta), (db, tb) ->
        var c = da.compareTo(db)
        if (c == 0) c = compareUtf8(ta.predicate.value, tb.predicate.value)
        if (c == 0) c = RdfbComparators.compareResource(ta.subject, tb.subject)
        if (c == 0) c = RdfbComparators.compareTerm(ta.obj, tb.obj)
        c
    }
    for (i in ttList.indices) state.ttId[ttList[i].second] = i
    body.writeVarUInt(ttList.size)
    for ((_, tt) in ttList) {
        writeSubject(body, tt.subject, state)
        writeIriRef(body, tt.predicate, state)
        writeObject(body, tt.obj, null, state)
    }
}

private fun writeGraphBlocks(body: ByteBufferWriter, state: CompactEncodeState) {
    val sortedGraphs = state.graphs.entries.sortedWith { (ga, _), (gb, _) -> cmpGraphKey(ga, gb, state.bnodeId) }
    body.writeVarUInt(sortedGraphs.size)
    for ((g, triples) in sortedGraphs) {
        writeGraphTag(body, g, state)
        val bySubj = HashMap<RdfResource, HashMap<Iri, ArrayList<RdfTerm>>>()
        for (t in triples) {
            if (t.subject is BlankNode && GraphBNodeKey(g, t.subject as BlankNode) in state.listCells) continue
            bySubj.getOrPut(t.subject) { HashMap() }.getOrPut(t.predicate) { ArrayList() }.add(t.obj)
        }
        val subjects = bySubj.keys.sortedWith { a, b -> cmpSubject(a, b, state) }
        body.writeVarUInt(subjects.size)
        for (s in subjects) {
            writeSubject(body, s, state)
            val pMap = bySubj[s]!!
            val preds = pMap.keys.sortedWith { a, b -> cmpIri(a, b, state) }
            body.writeVarUInt(preds.size)
            for (p in preds) {
                writeIriRef(body, p, state)
                val objs = pMap[p]!!
                objs.sortWith { a, b -> RdfbComparators.compareTerm(a, b) }
                body.writeVarUInt(objs.size)
                for (o in objs) writeObject(body, o, g, state)
            }
        }
    }
}

private fun writeGraphTag(body: ByteBufferWriter, g: RdfResource?, state: CompactEncodeState) {
    when (g) {
        null -> body.writeByte(GRAPH_DEFAULT)
        is Iri -> {
            val pid = state.preset.lookup(g)
            if (pid != null) {
                body.writeByte(GRAPH_PRESET_IRI)
                body.writeVarUInt(pid)
            } else {
                body.writeByte(GRAPH_LOCAL_IRI)
                body.writeVarUInt(state.localIriId[g.value]!!)
            }
        }
        is BlankNode -> {
            body.writeByte(GRAPH_BNODE)
            body.writeVarUInt(state.bnodeId[g]!!)
        }
    }
}

private fun cmpIri(a: Iri, b: Iri, state: CompactEncodeState): Int {
    val pa = state.preset.lookup(a)
    val pb = state.preset.lookup(b)
    val ka0 = if (pa != null) 0 else 1
    val kb0 = if (pb != null) 0 else 1
    if (ka0 != kb0) return ka0 - kb0
    val ka1 = pa ?: state.localIriId[a.value]!!
    val kb1 = pb ?: state.localIriId[b.value]!!
    return ka1.compareTo(kb1)
}

private fun cmpSubject(a: RdfResource, b: RdfResource, state: CompactEncodeState): Int {
    val ra = subjectSortGroup(a, state)
    val rb = subjectSortGroup(b, state)
    if (ra != rb) return ra - rb
    return subjectSortId(a, state).compareTo(subjectSortId(b, state))
}

private fun subjectSortGroup(s: RdfResource, state: CompactEncodeState): Int = when (s) {
    is Iri -> if (state.preset.lookup(s) != null) 0 else 1
    is BlankNode -> 2
}

private fun subjectSortId(s: RdfResource, state: CompactEncodeState): Int = when (s) {
    is Iri -> state.preset.lookup(s) ?: state.localIriId[s.value]!!
    is BlankNode -> state.bnodeId[s]!!
}

private fun cmpGraphKey(a: RdfResource?, b: RdfResource?, bnodeId: Map<BlankNode, Int>): Int = when {
    a == null && b == null -> 0
    a == null -> -1
    b == null -> 1
    a is Iri && b is Iri -> compareUtf8(a.value, b.value)
    a is Iri -> -1
    b is Iri -> 1
    else -> bnodeId[a as BlankNode]!!.compareTo(bnodeId[b as BlankNode]!!)
}

private fun writeIriRef(out: ByteBufferWriter, iri: Iri, state: CompactEncodeState) {
    val pid = state.preset.lookup(iri)
    if (pid != null) {
        out.writeByte(TAG_PRESET_IRI)
        out.writeVarUInt(pid)
    } else {
        out.writeByte(TAG_LOCAL_IRI)
        out.writeVarUInt(state.localIriId[iri.value]!!)
    }
}

private fun writeSubject(out: ByteBufferWriter, subj: RdfResource, state: CompactEncodeState) {
    when (subj) {
        is Iri -> writeIriRef(out, subj, state)
        is BlankNode -> {
            out.writeByte(TAG_BNODE)
            out.writeVarUInt(state.bnodeId[subj]!!)
        }
    }
}

private fun writeLiteralDirect(out: ByteBufferWriter, lit: Literal, state: CompactEncodeState) {
    if (lit is LangString) {
        if (lit.direction == null) {
            out.writeByte(TAG_LANG_STR)
            out.writeVarUInt(state.langId[lit.lang]!!)
            out.writeUtf8(lit.lexical)
        } else {
            out.writeByte(TAG_DIR_LANG_STR)
            out.writeVarUInt(state.langId[lit.lang]!!)
            out.writeByte(if (lit.direction == Direction.LTR) 0 else 1)
            out.writeUtf8(lit.lexical)
        }
        return
    }
    val lex = lit.lexical
    when (lit.datatype) {
        XSD.string -> {
            out.writeByte(TAG_PLAIN_STR)
            out.writeUtf8(lex)
        }
        XSD.integer -> {
            val iv = parseCanonicalLong(lex)
            if (iv != null) {
                out.writeByte(TAG_CANON_INT)
                out.writeVarInt(iv)
            } else {
                writeTypedLiteralFallback(out, lit.datatype, lex, state)
            }
        }
        XSD.boolean -> if (lex == "true" || lex == "false") {
            out.writeByte(TAG_CANON_BOOL)
            out.writeByte(if (lex == "true") 1 else 0)
        } else {
            writeTypedLiteralFallback(out, lit.datatype, lex, state)
        }
        XSD.double -> {
            val fv = parseCanonicalDouble(lex)
            if (fv != null) {
                out.writeByte(TAG_CANON_F64)
                out.writeU64Le(java.lang.Double.doubleToRawLongBits(fv))
            } else {
                writeTypedLiteralFallback(out, lit.datatype, lex, state)
            }
        }
        XSD.hexBinary -> {
            val raw = parseCanonicalHexUpper(lex)
            if (raw != null) {
                out.writeByte(TAG_CANON_HEX_UPPER)
                out.writeVarUInt(raw.size)
                out.writeBytes(raw)
            } else {
                writeTypedLiteralFallback(out, lit.datatype, lex, state)
            }
        }
        else -> writeTypedLiteralFallback(out, lit.datatype, lex, state)
    }
}

private fun writeTypedLiteralFallback(out: ByteBufferWriter, dt: Iri, lex: String, state: CompactEncodeState) {
    out.writeByte(TAG_TYPED_LIT)
    writeIriRef(out, dt, state)
    out.writeUtf8(lex)
}

private fun writeObject(out: ByteBufferWriter, term: RdfTerm, g: RdfResource?, state: CompactEncodeState) {
    when (term) {
        is Iri -> writeIriRef(out, term, state)
        is BlankNode -> {
            val elems = state.listHeads[GraphBNodeKey(g, term)]
            if (elems != null) {
                out.writeByte(TAG_RDF_LIST)
                out.writeVarUInt(elems.size)
                for (e in elems) writeObject(out, e, g, state)
            } else {
                out.writeByte(TAG_BNODE)
                out.writeVarUInt(state.bnodeId[term]!!)
            }
        }
        is Literal -> {
            val nl = RdfbComparators.normalizeLiteral(term, state.options.canonical)
            val pid = state.sharedLitId[nl]
            if (pid != null) {
                out.writeByte(TAG_SHARED_LIT_REF)
                out.writeVarUInt(pid)
            } else {
                writeLiteralDirect(out, nl, state)
            }
        }
        is TripleTerm -> {
            out.writeByte(TAG_TRIPLE_TERM_REF)
            out.writeVarUInt(state.ttId[term.triple]!!)
        }
        else -> throw RdfbException(RdfbErrorCode.SYNTAX_TERM_POSITION, 0, "Unsupported RDF term in object position")
    }
}

private fun assembleCompactFrame(
    bodyBytes: ByteArray,
    state: CompactEncodeState,
    hasNamedGraphs: Boolean,
    listSugarUsed: Boolean,
    totalQuadCount: Long
): ByteArray {
    val metaBytes = encodeMetadataWithPreset(state.options.metadata, state.preset, state.options.canonical)
    val payloadCrc = crc32c(bodyBytes)
    val compressed = compressPayload(bodyBytes, state.options.codec)

    var flagBits = 0
    if (state.options.canonical) flagBits = flagBits or RdfbFlags.CANONICAL
    if (hasNamedGraphs) flagBits = flagBits or RdfbFlags.DATASET
    if (state.hasTripleTerms) flagBits = flagBits or RdfbFlags.TRIPLE_TERMS
    if (state.hasDirLang) flagBits = flagBits or RdfbFlags.DIR_LANG
    if (listSugarUsed) flagBits = flagBits or RdfbFlags.LIST_SUGAR
    if (metaBytes.isNotEmpty()) flagBits = flagBits or RdfbFlags.HAS_METADATA

    val out = ByteBufferWriter(COMMON_HEADER_LEN + metaBytes.size + 12 + compressed.size)
    writeCommonHeader(out, RdfbProfile.COMPACT, state.options.codec, flagBits, state.preset.id, 0, totalQuadCount, metaBytes.size)
    out.writeBytes(metaBytes)
    out.writeU32Le(compressed.size)
    out.writeU32Le(bodyBytes.size)
    out.writeU32Le(payloadCrc)
    out.writeBytes(compressed)
    return out.toByteArray()
}
