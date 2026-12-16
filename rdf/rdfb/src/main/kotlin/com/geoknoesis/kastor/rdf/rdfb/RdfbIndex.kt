// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdfb

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Direction
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.LangString
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.TripleTerm
import com.geoknoesis.kastor.rdf.vocab.XSD
import java.nio.file.Files
import java.nio.file.Path

/**
 * Directly queryable **RDF-B 1.2 Indexed Profile (`0x02`)** database.
 *
 * Provides 1-hop `{SPO, POS, OSP}` pattern matching across all 8 triple patterns, O(1) exact
 * `COUNT(*)`, O(1) term-kind checks, O(1) language-tag checks without string decode, O(log N)
 * numeric range pushdowns (`xsd:integer`, `xsd:double`), O(1) triple-term decomposition, and
 * direct [RdfGraph] views over the default and named graphs.
 */
public class RdfbIndex private constructor(private val s: LoadedIndexState) : AutoCloseable {
    /** Releases resources held by this index (no-op for in-memory buffers; safe to call via `use`/try-with-resources). */
    public override fun close(): Unit = Unit
    /** Parsed 32-byte Common Header and Metadata TLVs. */
    public val header: RdfbHeader get() = s.header

    /** Total number of quads across all graphs in this index. */
    public val totalQuads: Long get() = s.header.quadCount

    /** Directly indexed [RdfGraph] view over the default graph. */
    public val defaultGraph: RdfGraph = s.defaultGraphIdx?.let { RdfbGraphView(this, s.graphs[it]) } ?: EmptyRdfbGraph

    /** Directly indexed [RdfGraph] view over the named graph identified by [name], or an empty graph if absent. */
    public fun graph(name: RdfResource): RdfGraph {
        val tid = lookup(name) ?: return EmptyRdfbGraph
        val gi = s.namedGraphMap[tid] ?: return EmptyRdfbGraph
        return RdfbGraphView(this, s.graphs[gi])
    }

    /** Returns the [RdfResource] names of all named graphs stored in this index. */
    public fun namedGraphNames(): List<RdfResource> = s.graphs.mapNotNull { g ->
        g.graphTermId?.let { decodeTerm(it) as RdfResource }
    }

    /** Materializes all quads in this index. */
    public fun allQuads(): List<RdfbQuad> {
        // The loader checked that the graphs hold exactly the header's quad count; this holds the scan to it
        // (and to the caller's limit), so an index whose structure says more than its counts cannot grow the list.
        val budget = minOf(s.header.quadCount, s.limits.maxQuads)
        val out = ArrayList<RdfbQuad>(minOf(budget, 1L shl 20).toInt())
        var emitted = 0L
        for (g in s.graphs) {
            val gRes = g.graphTermId?.let { decodeTerm(it) as RdfResource }
            g.spo.scan(null, null, null) { sv, pid, ov ->
                if (++emitted > budget) {
                    throw RdfbException(RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED, 0, "Index holds more quads than its header declares or maxQuads allows")
                }
                out.add(RdfbQuad(decodeTripleIds(sv, pid, ov), gRes))
            }
        }
        return out
    }

    // ---- O(1) Term-Kind Classification (REQ-DICT-1) ----

    /** True iff [id] is an IRI (Bands 0, 1, 2, 4, or 7) in O(1) integer comparisons. */
    public fun isIri(id: Int): Boolean =
        (id >= 0 && id < s.bands.b2SOnlyEnd) ||
            (id >= s.bands.b3BnodeEnd && id < s.bands.b4OOnlyEnd) ||
            (id >= s.bands.b6TtEnd && id < s.bands.b7POnlyEnd)

    /** True iff [id] is a BlankNode (Band 3) in O(1) integer comparisons. */
    public fun isBlank(id: Int): Boolean = id >= s.bands.b2SOnlyEnd && id < s.bands.b3BnodeEnd

    /** True iff [id] is a Literal (Band 5) in O(1) integer comparisons. */
    public fun isLiteral(id: Int): Boolean = id >= s.bands.b4OOnlyEnd && id < s.bands.b5LitEnd

    /** True iff [id] is an RDF 1.2 TripleTerm (Band 6) in O(1) integer comparisons. */
    public fun isTripleTerm(id: Int): Boolean = id >= s.bands.b5LitEnd && id < s.bands.b6TtEnd

    // ---- Dictionary Lookups & Materialization ----

    /** Looks up an [Iri] in the dictionary, returning its dense TermID or `null`. */
    public fun lookupIri(iri: Iri): Int? = lookupIriString(iri.value)

    /** Looks up any [RdfTerm] in the dictionary, returning its dense TermID or `null`. */
    public fun lookup(term: RdfTerm): Int? = when (term) {
        is Iri -> lookupIriString(term.value)
        is BlankNode -> lookupBlankNode(term)
        is Literal -> lookupLiteral(term)
        is TripleTerm -> {
            val sid = lookup(term.triple.subject)
            val ptid = lookupIriString(term.triple.predicate.value)
            val oid = lookup(term.triple.obj)
            if (sid != null && ptid != null && oid != null) lookupTripleTermIds(sid, ptid, oid) else null
        }
        else -> null
    }

    /** Materializes the [RdfTerm] for a dense TermID [id]. */
    public fun term(id: Int): RdfTerm = decodeTerm(id)

    /** O(1) language tag lookup from Sub-band 5g without decoding string buffers, or `null` if not lang-tagged. */
    public fun langOf(id: Int): String? {
        if (id < s.bands.l5fStrEnd || id >= s.bands.l5gLangEnd) return null
        return s.col5gLang[findLangBucket(id)].lang
    }

    /** O(1) RDF 1.2 base direction lookup from Sub-band 5g without decoding strings, or `null`. */
    public fun directionOf(id: Int): Direction? {
        if (id < s.bands.l5fStrEnd || id >= s.bands.l5gLangEnd) return null
        return s.col5gLang[findLangBucket(id)].direction
    }

    /** O(log N) inclusive TermID range `[lo..hi]` for canonical `xsd:integer` values in `[minVal, maxVal]`. */
    public fun intRangeIds(minVal: Long, maxVal: Long): IntRange? {
        val local = s.col5aInt.range(minVal, maxVal) ?: return null
        val base = s.bands.b4OOnlyEnd
        return (base + local.first)..(base + local.last)
    }

    /** O(log N) inclusive TermID range `[lo..hi]` for canonical `xsd:double` values in `[minVal, maxVal]`. */
    public fun doubleRangeIds(minVal: Double, maxVal: Double): IntRange? {
        if (s.col5bDbl.isEmpty() || minVal.isNaN() || maxVal.isNaN() || minVal > maxVal) return null
        val loKey = doubleToSortableLong(minVal)
        val hiKey = doubleToSortableLong(maxVal)
        val lo = lowerBoundUnsigned(s.col5bDbl, loKey)
        if (lo >= s.col5bDbl.size || java.lang.Long.compareUnsigned(s.col5bDbl[lo], hiKey) > 0) return null
        val hiExcl = upperBoundUnsigned(s.col5bDbl, hiKey)
        val base = s.bands.l5aIntEnd
        return (base + lo)..(base + hiExcl - 1)
    }

    /** O(1) SPARQL 1.2 triple-term decomposition `(subjectId, predicateTermId, objectId)`. */
    public fun tripleTermParts(id: Int): Triple<Int, Int, Int>? {
        if (!isTripleTerm(id)) return null
        val i = id - s.bands.b5LitEnd
        return Triple(s.band6Tt.ts[i], s.predToTerm[s.band6Tt.tp[i]], s.band6Tt.to[i])
    }

    /** O(log |TT|) SPARQL 1.2 `TRIPLE(s, p, o)` lookup in TermID space. */
    public fun lookupTripleTermIds(subjectId: Int, predicateTermId: Int, objectId: Int): Int? {
        val pid = termIdToPredId(predicateTermId)
        if (pid < 0) return null
        val local = s.band6Tt.lookup(subjectId, pid, objectId, s.bands.b5LitEnd)
        return if (local >= 0) s.bands.b5LitEnd + local else null
    }

    /** Exact O(1) / 1-hop `COUNT(*)` for any of the 8 triple patterns in [graph] (`null` = default graph). */
    @JvmOverloads
    public fun count(
        subject: RdfResource? = null,
        predicate: Iri? = null,
        obj: RdfTerm? = null,
        graph: RdfResource? = null
    ): Long {
        val g = resolveIndexedGraph(graph) ?: return 0L
        val sid = if (subject != null) lookup(subject) ?: return 0L else null
        val pid = if (predicate != null) {
            val ptid = lookupIriString(predicate.value) ?: return 0L
            val p = termIdToPredId(ptid)
            if (p < 0) return 0L else p
        } else null
        val oid = if (obj != null) lookup(obj) ?: return 0L else null
        return countIdsInGraph(g, sid, pid, oid)
    }

    /** Direct 1-hop `{SPO, POS, OSP}` pattern query in [graph] (`null` = default graph). */
    @JvmOverloads
    public fun find(
        subject: RdfResource? = null,
        predicate: Iri? = null,
        obj: RdfTerm? = null,
        graph: RdfResource? = null
    ): List<RdfTriple> {
        val g = resolveIndexedGraph(graph) ?: return emptyList()
        return findInGraph(g, subject, predicate, obj)
    }

    /** Returns embedded per-predicate cardinality statistics (`DICT_STATS`), or `null` if unavailable. */
    @JvmOverloads
    public fun predicateStats(predicate: Iri, graph: RdfResource? = null): RdfbPredicateStats? {
        val g = resolveIndexedGraph(graph) ?: return null
        val ptid = lookupIriString(predicate.value) ?: return null
        val pid = termIdToPredId(ptid)
        return if (pid >= 0) g.predStats.getOrNull(pid) else null
    }

    // ---- Internal Graph Query Engine ----

    internal fun findInGraph(
        g: IndexedGraph,
        subject: RdfResource?,
        predicate: Iri?,
        obj: RdfTerm?
    ): List<RdfTriple> {
        val sid = if (subject != null) lookup(subject) ?: return emptyList() else null
        val pid = if (predicate != null) {
            val ptid = lookupIriString(predicate.value) ?: return emptyList()
            val p = termIdToPredId(ptid)
            if (p < 0) return emptyList() else p
        } else null
        val oid = if (obj != null) lookup(obj) ?: return emptyList() else null
        val out = ArrayList<RdfTriple>()
        scanIdsInGraph(g, sid, pid, oid) { sv, pv, ov -> out.add(decodeTripleIds(sv, pv, ov)) }
        return out
    }

    internal fun hasTripleInGraph(g: IndexedGraph, triple: RdfTriple): Boolean {
        val sid = lookup(triple.subject) ?: return false
        val ptid = lookupIriString(triple.predicate.value) ?: return false
        val pid = termIdToPredId(ptid)
        if (pid < 0) return false
        val oid = lookup(triple.obj) ?: return false
        return g.spo.count(sid, pid, oid) == 1L
    }

    private fun resolveIndexedGraph(graph: RdfResource?): IndexedGraph? = if (graph == null) {
        s.defaultGraphIdx?.let { s.graphs[it] }
    } else {
        val tid = lookup(graph) ?: return null
        s.namedGraphMap[tid]?.let { s.graphs[it] }
    }

    private fun countIdsInGraph(g: IndexedGraph, sId: Int?, pId: Int?, oId: Int?): Long = when {
        sId == null && pId == null && oId == null -> g.tripleCount
        sId != null && (pId != null || oId == null) -> g.spo.count(sId, pId, oId)
        sId == null && pId != null -> when {
            g.pos != null -> g.pos.count(pId, oId, null)
            oId == null && g.predStats.isNotEmpty() -> g.predStats[pId].triples
            else -> {
                var c = 0L
                g.spo.scan(null, null, null) { _, pi, oi -> if (pi == pId && (oId == null || oi == oId)) c++ }
                c
            }
        }
        else -> if (g.osp != null) {
            g.osp.count(oId!!, sId, null)
        } else {
            var c = 0L
            g.spo.scan(sId, null, null) { _, _, oi -> if (oi == oId) c++ }
            c
        }
    }

    private fun scanIdsInGraph(g: IndexedGraph, sId: Int?, pId: Int?, oId: Int?, sink: (Int, Int, Int) -> Unit) {
        when {
            sId == null && pId == null && oId == null -> g.spo.scan(null, null, null, sink)
            sId != null && (pId != null || oId == null) -> g.spo.scan(sId, pId, oId, sink)
            sId == null && pId != null -> if (g.pos != null) {
                g.pos.scan(pId, oId, null) { _, ov, sv -> sink(sv, pId, ov) }
            } else {
                g.spo.scan(null, null, null) { sv, pi, ov -> if (pi == pId && (oId == null || ov == oId)) sink(sv, pi, ov) }
            }
            else -> if (g.osp != null) {
                g.osp.scan(oId!!, sId, null) { _, sv, pid -> sink(sv, pid, oId) }
            } else {
                g.spo.scan(sId, null, null) { sv, pid, ov -> if (ov == oId) sink(sv, pid, ov) }
            }
        }
    }

    private fun decodeTripleIds(sId: Int, pId: Int, oId: Int): RdfTriple =
        RdfTriple(decodeTerm(sId) as RdfResource, decodeIri(s.predToTerm[pId]), decodeTerm(oId))

    private fun termIdToPredId(termId: Int): Int {
        var lo = 0
        var hi = s.termToPredKeys.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = Integer.compareUnsigned(s.termToPredKeys[mid], termId)
            when {
                cmp == 0 -> return s.termToPredVals[mid]
                cmp < 0 -> lo = mid + 1
                else -> hi = mid - 1
            }
        }
        return -1
    }

    private fun decodeIri(id: Int): Iri = when {
        id < s.bands.b0PresetEnd -> s.preset.getOrNull(id)
            ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, 0, "Preset ID $id out of bounds")
        id < s.bands.b1SoEnd -> s.band1So.get(id - s.bands.b0PresetEnd)
        id < s.bands.b2SOnlyEnd -> s.band2SOnly.get(id - s.bands.b1SoEnd)
        id >= s.bands.b3BnodeEnd && id < s.bands.b4OOnlyEnd -> s.band4OOnly.get(id - s.bands.b3BnodeEnd)
        id >= s.bands.b6TtEnd && id < s.bands.b7POnlyEnd -> s.band7POnly.get(id - s.bands.b6TtEnd)
        else -> throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, 0, "TermID $id is not an IRI")
    }

    private fun decodeTerm(id: Int, depth: Int = 0): RdfTerm = when {
        isIri(id) -> decodeIri(id)
        isBlank(id) -> BlankNode("${s.bnodePrefix}b${id - s.bands.b2SOnlyEnd}")
        isLiteral(id) -> decodeLiteral(id)
        isTripleTerm(id) -> {
            if (depth >= s.limits.maxNestingDepth) {
                throw RdfbException(RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED, 0, "Triple terms nested deeper than ${s.limits.maxNestingDepth}")
            }
            val (sid, ptid, oid) = tripleTermParts(id)!!
            TripleTerm(RdfTriple(decodeTerm(sid, depth + 1) as RdfResource, decodeIri(ptid), decodeTerm(oid, depth + 1)))
        }
        else -> throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, 0, "TermID $id out of bounds")
    }

    private fun decodeLiteral(id: Int): Literal = when {
        id < s.bands.l5aIntEnd -> Literal(s.col5aInt.get(id - s.bands.b4OOnlyEnd).toString(), XSD.integer)
        id < s.bands.l5bDblEnd -> {
            val fv = sortableLongToDouble(s.col5bDbl[id - s.bands.l5aIntEnd])
            val str = formatCanonicalDouble(fv)
                ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, 0, "Invalid double in Band 5b")
            Literal(str, XSD.double)
        }
        id < s.bands.l5cBoolEnd -> {
            val off = id - s.bands.l5bDblEnd
            val isTrue = if ((s.col5cBoolMask and 1) != 0) off == 1 else true
            Literal(if (isTrue) "true" else "false", XSD.boolean)
        }
        id < s.bands.l5eHexEnd -> {
            val hi = id - s.bands.l5cBoolEnd
            val st = s.col5eHexOffsets[hi]
            val en = s.col5eHexOffsets[hi + 1]
            Literal(formatHexUpper(s.col5eHexBytes, st, en - st), XSD.hexBinary)
        }
        id < s.bands.l5fStrEnd -> Literal(s.col5fStr.get(id - s.bands.l5eHexEnd), XSD.string)
        id < s.bands.l5gLangEnd -> {
            val bi = findLangBucket(id)
            val bkt = s.col5gLang[bi]
            val base = if (bi == 0) s.bands.l5fStrEnd else s.col5gLang[bi - 1].cumEnd
            parseLangLiteralOrThrow(bkt.strings.get(id - base), bkt.lang, bkt.direction, 0)
        }
        else -> {
            val bi = findTypedBucket(id)
            val bkt = s.col5hTyped[bi]
            val base = if (bi == 0) s.bands.l5gLangEnd else s.col5hTyped[bi - 1].cumEnd
            parseTypedLiteralOrThrow(bkt.strings.get(id - base), decodeIri(bkt.dtTermId), 0)
        }
    }

    private fun findLangBucket(id: Int): Int {
        var lo = 0
        var hi = s.col5gLang.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (s.col5gLang[mid].cumEnd <= id) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun findTypedBucket(id: Int): Int {
        var lo = 0
        var hi = s.col5hTyped.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (s.col5hTyped[mid].cumEnd <= id) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun lookupIriString(iri: String): Int? {
        s.preset.lookup(iri)?.let { return it }
        s.band1So.lookup(iri).takeIf { it >= 0 }?.let { return s.bands.b0PresetEnd + it }
        s.band2SOnly.lookup(iri).takeIf { it >= 0 }?.let { return s.bands.b1SoEnd + it }
        s.band4OOnly.lookup(iri).takeIf { it >= 0 }?.let { return s.bands.b3BnodeEnd + it }
        s.band7POnly.lookup(iri).takeIf { it >= 0 }?.let { return s.bands.b6TtEnd + it }
        return null
    }

    private fun lookupBlankNode(b: BlankNode): Int? {
        if (!b.id.startsWith(s.bnodePrefix)) return null
        val rest = b.id.substring(s.bnodePrefix.length)
        if (!rest.startsWith("b")) return null
        val local = rest.substring(1).toIntOrNull() ?: return null
        val id = s.bands.b2SOnlyEnd + local
        return if (local >= 0 && id < s.bands.b3BnodeEnd) id else null
    }

    private fun lookupLiteral(lit: Literal): Int? {
        if (lit is LangString) return lookupLangLiteral(lit)
        return when (lit.datatype) {
            XSD.string -> s.col5fStr.lookup(lit.lexical).takeIf { it >= 0 }?.let { s.bands.l5eHexEnd + it }
            XSD.integer -> parseCanonicalLong(lit.lexical)?.let { iv ->
                s.col5aInt.lookup(iv).takeIf { it >= 0 }?.let { s.bands.b4OOnlyEnd + it }
            } ?: lookupTypedBucket(lit)
            XSD.double -> parseCanonicalDouble(lit.lexical)?.let { fv ->
                val idx = binarySearchUnsigned(s.col5bDbl, doubleToSortableLong(fv))
                if (idx >= 0) s.bands.l5aIntEnd + idx else null
            } ?: lookupTypedBucket(lit)
            XSD.boolean -> when (lit.lexical) {
                "false" -> if ((s.col5cBoolMask and 1) != 0) s.bands.l5bDblEnd else null
                "true" -> if ((s.col5cBoolMask and 2) != 0) {
                    s.bands.l5bDblEnd + if ((s.col5cBoolMask and 1) != 0) 1 else 0
                } else null
                else -> lookupTypedBucket(lit)
            }
            XSD.hexBinary -> parseCanonicalHexUpper(lit.lexical)?.let { lookupHex(it) } ?: lookupTypedBucket(lit)
            else -> lookupTypedBucket(lit)
        }
    }

    private fun lookupLangLiteral(lit: LangString): Int? {
        for (bi in s.col5gLang.indices) {
            val bkt = s.col5gLang[bi]
            if (bkt.direction == lit.direction && bkt.lang.equals(lit.lang, ignoreCase = true)) {
                val off = bkt.strings.lookup(lit.lexical)
                if (off >= 0) {
                    val base = if (bi == 0) s.bands.l5fStrEnd else s.col5gLang[bi - 1].cumEnd
                    return base + off
                }
            }
        }
        return null
    }

    private fun lookupHex(raw: ByteArray): Int? {
        val n = s.col5eHexOffsets.size - 1
        var lo = 0
        var hi = n
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            val st = s.col5eHexOffsets[mid]
            val en = s.col5eHexOffsets[mid + 1]
            val cmp = compareUnsignedSlice(s.col5eHexBytes, st, en - st, raw)
            when {
                cmp == 0 -> return s.bands.l5cBoolEnd + mid
                cmp < 0 -> lo = mid + 1
                else -> hi = mid
            }
        }
        return null
    }

    private fun lookupTypedBucket(lit: Literal): Int? {
        val dtTid = lookupIriString(lit.datatype.value) ?: return null
        for (bi in s.col5hTyped.indices) {
            val bkt = s.col5hTyped[bi]
            if (bkt.dtTermId == dtTid) {
                val off = bkt.strings.lookup(lit.lexical)
                if (off >= 0) {
                    val base = if (bi == 0) s.bands.l5gLangEnd else s.col5hTyped[bi - 1].cumEnd
                    return base + off
                }
                return null
            }
        }
        return null
    }

    public companion object {
        /** Opens an **Indexed Profile (`0x02`)** RDF-B 1.2 binary document from a [ByteArray]. */
        @JvmStatic
        @JvmOverloads
        public fun fromBytes(
            bytes: ByteArray,
            limits: RdfbLimits = RdfbLimits.DEFAULT,
            customPresets: List<RdfbPreset> = emptyList()
        ): RdfbIndex = RdfbIndex(loadIndexedState(bytes, limits, customPresets))

        /** Opens an **Indexed Profile (`0x02`)** RDF-B 1.2 binary file from a filesystem [Path]. */
        @JvmStatic
        @JvmOverloads
        public fun open(
            path: Path,
            limits: RdfbLimits = RdfbLimits.DEFAULT,
            customPresets: List<RdfbPreset> = emptyList()
        ): RdfbIndex {
            val fileSize = Files.size(path)
            if (fileSize > limits.maxUncompressedBytes) {
                throw RdfbException(
                    RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED,
                    0,
                    "RDF-B file size ($fileSize bytes) exceeds maxUncompressedBytes (${limits.maxUncompressedBytes})"
                )
            }
            return fromBytes(Files.readAllBytes(path), limits, customPresets)
        }
    }
}

private class RdfbGraphView(
    private val index: RdfbIndex,
    private val graph: IndexedGraph
) : RdfGraph {
    override fun find(subject: RdfResource?, predicate: Iri?, obj: RdfTerm?): List<RdfTriple> =
        index.findInGraph(graph, subject, predicate, obj)

    override fun hasTriple(triple: RdfTriple): Boolean = index.hasTripleInGraph(graph, triple)

    override fun getTriples(): List<RdfTriple> = index.findInGraph(graph, null, null, null)

    override fun getTriplesSequence(): Sequence<RdfTriple> = getTriples().asSequence()

    override fun size(): Int = graph.tripleCount.toInt()
}

private object EmptyRdfbGraph : RdfGraph {
    override fun find(subject: RdfResource?, predicate: Iri?, obj: RdfTerm?): List<RdfTriple> = emptyList()
    override fun hasTriple(triple: RdfTriple): Boolean = false
    override fun getTriples(): List<RdfTriple> = emptyList()
    override fun getTriplesSequence(): Sequence<RdfTriple> = emptySequence()
    override fun size(): Int = 0
}

private fun lowerBoundUnsigned(arr: LongArray, key: Long): Int {
    var lo = 0
    var hi = arr.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (java.lang.Long.compareUnsigned(arr[mid], key) < 0) lo = mid + 1 else hi = mid
    }
    return lo
}

private fun upperBoundUnsigned(arr: LongArray, key: Long): Int {
    var lo = 0
    var hi = arr.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (java.lang.Long.compareUnsigned(arr[mid], key) <= 0) lo = mid + 1 else hi = mid
    }
    return lo
}

private fun binarySearchUnsigned(arr: LongArray, key: Long): Int {
    val idx = lowerBoundUnsigned(arr, key)
    return if (idx < arr.size && arr[idx] == key) idx else -1
}

private fun compareUnsignedSlice(a: ByteArray, aOff: Int, aLen: Int, b: ByteArray): Int {
    val lim = minOf(aLen, b.size)
    for (i in 0 until lim) {
        val d = (a[aOff + i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
        if (d != 0) return d
    }
    return aLen - b.size
}
