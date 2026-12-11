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
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.XSD
import java.util.Locale
import kotlin.math.abs

// ---- Canonical Scalar Guards (REQ-DM-3) ----

internal fun parseCanonicalLong(lex: String): Long? {
    if (lex.isEmpty()) return null
    val c0 = lex[0]
    if (c0 == '+') return null
    if (c0 == '-') {
        if (lex.length < 2 || lex[1] == '0') return null
    } else if (lex.length > 1 && c0 == '0') {
        return null
    }
    return lex.toLongOrNull()
}

internal fun formatCanonicalDouble(v: Double): String? {
    if (!v.isFinite()) return null
    if (v == 0.0) {
        return if (java.lang.Double.doubleToRawLongBits(v) < 0L) "-0.0" else "0.0"
    }
    val absVal = abs(v)
    val raw = java.lang.Double.toString(v)
    return if (absVal >= 1e-3 && absVal < 1e7) {
        if ('.' in raw) raw else "$raw.0"
    } else {
        val eIdx = raw.indexOf('E')
        if (eIdx < 0) return raw
        val mant = raw.substring(0, eIdx)
        val exp = raw.substring(eIdx + 1)
        if ('.' in mant) "${mant}E$exp" else "${mant}.0E$exp"
    }
}

internal fun parseCanonicalDouble(lex: String): Double? {
    val v = lex.toDoubleOrNull() ?: return null
    if (!v.isFinite()) return null
    val formatted = formatCanonicalDouble(v) ?: return null
    return if (formatted == lex) v else null
}

internal fun doubleToSortableLong(v: Double): Long {
    val bits = java.lang.Double.doubleToRawLongBits(v)
    val mask = (bits shr 63) or Long.MIN_VALUE
    return bits xor mask
}

internal fun sortableLongToDouble(u: Long): Double {
    val mask = ((u ushr 63) - 1L) or Long.MIN_VALUE
    return java.lang.Double.longBitsToDouble(u xor mask)
}

internal fun parseCanonicalHexUpper(lex: String): ByteArray? {
    if ((lex.length and 1) != 0) return null
    val out = ByteArray(lex.length / 2)
    for (i in out.indices) {
        val hi = hexNibbleUpper(lex[i * 2]) ?: return null
        val lo = hexNibbleUpper(lex[i * 2 + 1]) ?: return null
        out[i] = ((hi shl 4) or lo).toByte()
    }
    return out
}

private fun hexNibbleUpper(c: Char): Int? = when (c) {
    in '0'..'9' -> c.code - '0'.code
    in 'A'..'F' -> c.code - 'A'.code + 10
    else -> null
}

internal fun formatHexUpper(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): String {
    val hex = "0123456789ABCDEF"
    val sb = StringBuilder(length * 2)
    for (i in offset until offset + length) {
        val b = bytes[i].toInt() and 0xFF
        sb.append(hex[b ushr 4])
        sb.append(hex[b and 0x0F])
    }
    return sb.toString()
}

internal fun splitIri(iri: String): Pair<String, String> {
    var i = iri.length
    while (i > 0) {
        i--
        val c = iri[i]
        if (c == '#' || c == '/') {
            return Pair(iri.substring(0, i + 1), iri.substring(i + 1))
        }
    }
    return Pair("", iri)
}

internal fun lcpLen(a: ByteArray, b: ByteArray): Int {
    val lim = minOf(a.size, b.size)
    var i = 0
    while (i < lim && a[i] == b[i]) i++
    return i
}

internal fun alignUp(offset: Int, align: Int): Int = (offset + align - 1) and (align - 1).inv()

/** Exact UTF-8 byte-order comparison matching Rust `str::cmp` across all Unicode scalar values. */
internal fun compareUtf8(a: String, b: String): Int {
    val lenA = a.length
    val lenB = b.length
    var i = 0
    while (i < lenA && i < lenB) {
        val ca = a[i]
        val cb = b[i]
        if (ca != cb) {
            if (!ca.isSurrogate() && !cb.isSurrogate()) {
                return ca.code - cb.code
            }
            val cpA = a.codePointAt(if (ca.isLowSurrogate() && i > 0) i - 1 else i)
            val cpB = b.codePointAt(if (cb.isLowSurrogate() && i > 0) i - 1 else i)
            return cpA.compareTo(cpB)
        }
        i++
    }
    return lenA - lenB
}

internal val UTF8_STRING_COMPARATOR: Comparator<String> = Comparator { a, b -> compareUtf8(a, b) }

internal fun compareUnsignedBytes(a: ByteArray, b: ByteArray): Int {
    val lim = minOf(a.size, b.size)
    for (i in 0 until lim) {
        val d = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
        if (d != 0) return d
    }
    return a.size - b.size
}

/** Exact structural comparators matching `rdfast::term::Ord` for bit-exact Rust <-> Kotlin parity. */
internal object RdfbComparators {
    fun normalizeLiteral(lit: Literal, canonical: Boolean): Literal {
        if (!canonical || lit !is LangString) return lit
        val lower = lit.lang.lowercase(Locale.ROOT)
        return if (lower == lit.lang) lit else LangString(lit.lexical, lower, lit.direction)
    }

    fun compareLiteral(a: Literal, b: Literal): Int {
        val lex = compareUtf8(a.lexical, b.lexical)
        if (lex != 0) return lex
        val ra = literalRank(a)
        val rb = literalRank(b)
        if (ra != rb) return ra - rb
        return when (a) {
            is LangString -> {
                val bl = b as LangString
                val lc = compareUtf8(a.normalizedLang, bl.normalizedLang)
                if (lc != 0) lc else (a.direction?.ordinal ?: -1) - (bl.direction?.ordinal ?: -1)
            }
            else -> compareUtf8(a.datatype.value, b.datatype.value)
        }
    }

    private fun literalRank(l: Literal): Int = when {
        l !is LangString -> 0
        l.direction == null -> 1
        else -> 2
    }

    fun compareResource(a: RdfResource, b: RdfResource): Int = when {
        a is Iri && b is Iri -> compareUtf8(a.value, b.value)
        a is Iri && b is BlankNode -> -1
        a is BlankNode && b is Iri -> 1
        else -> compareUtf8((a as BlankNode).id, (b as BlankNode).id)
    }

    fun compareTerm(a: RdfTerm, b: RdfTerm): Int {
        val ra = termRank(a)
        val rb = termRank(b)
        if (ra != rb) return ra - rb
        return when (a) {
            is Iri -> compareUtf8(a.value, (b as Iri).value)
            is BlankNode -> compareUtf8(a.id, (b as BlankNode).id)
            is Literal -> compareLiteral(a, b as Literal)
            is TripleTerm -> compareTriple(a.triple, (b as TripleTerm).triple)
            else -> 0
        }
    }

    private fun termRank(t: RdfTerm): Int = when (t) {
        is Iri -> 0
        is BlankNode -> 1
        is Literal -> 2
        is TripleTerm -> 3
        else -> 4
    }

    fun compareTriple(a: RdfTriple, b: RdfTriple): Int {
        val s = compareResource(a.subject, b.subject)
        if (s != 0) return s
        val p = compareUtf8(a.predicate.value, b.predicate.value)
        if (p != 0) return p
        return compareTerm(a.obj, b.obj)
    }
}

internal fun parseIriOrThrow(raw: String, offset: Int): Iri = try {
    Iri(raw)
} catch (e: IllegalArgumentException) {
    throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, offset, "Invalid RFC 3987 IRI: $raw", e)
}

internal fun parseLangLiteralOrThrow(
    lexical: String,
    lang: String,
    dir: Direction?,
    offset: Int
): Literal = try {
    LangString(lexical, lang, dir)
} catch (e: IllegalArgumentException) {
    throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, offset, "Invalid language literal: ${e.message}", e)
}

internal fun parseTypedLiteralOrThrow(lexical: String, dt: Iri, offset: Int): Literal {
    if (dt == RDF.langString || dt == RDF.dirLangString) {
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, offset, "Datatype ${dt.value} requires a language tag")
    }
    return Literal(lexical, dt)
}

internal fun deduplicateQuadsByGraph(
    quads: List<RdfbQuad>
): Triple<Map<RdfResource?, List<RdfTriple>>, Boolean, Long> {
    val raw = LinkedHashMap<RdfResource?, ArrayList<RdfTriple>>()
    var hasNamed = false
    for (q in quads) {
        if (q.graph != null) hasNamed = true
        raw.getOrPut(q.graph) { ArrayList() }.add(q.triple)
    }
    if (raw.isEmpty()) raw[null] = ArrayList()
    var total = 0L
    val deduped = LinkedHashMap<RdfResource?, List<RdfTriple>>(raw.size)
    for ((g, list) in raw) {
        list.sortWith { a, b -> RdfbComparators.compareTriple(a, b) }
        val unique = ArrayList<RdfTriple>(list.size)
        var prev: RdfTriple? = null
        for (t in list) {
            if (t != prev) {
                unique.add(t)
                prev = t
            }
        }
        deduped[g] = unique
        total += unique.size.toLong()
    }
    return Triple(deduped, hasNamed, total)
}

internal fun encodeMetadataWithPreset(
    records: List<RdfbMetadataRecord>,
    preset: RdfbPreset,
    canonical: Boolean
): ByteArray {
    val metadata = ArrayList(records)
    if (preset.id >= RdfbPreset.PRESET_DOMAIN_START &&
        metadata.none { it.tag == RdfbMetaTag.PRESET_DESCRIPTOR }
    ) {
        metadata.add(makePresetDescriptorTlv(preset))
    }
    return encodeMetadataTlv(metadata, canonical)
}

internal fun quadsToDataset(quads: List<RdfbQuad>): RdfbDataset {
    val def = ArrayList<RdfTriple>()
    val named = LinkedHashMap<RdfResource, ArrayList<RdfTriple>>()
    for (q in quads) {
        if (q.graph == null) def.add(q.triple)
        else named.getOrPut(q.graph) { ArrayList() }.add(q.triple)
    }
    return RdfbDataset(
        defaultGraph = ImmutableRdfGraph(def),
        namedGraphs = named.mapValues { ImmutableRdfGraph(it.value) }
    )
}

internal class ImmutableRdfGraph(triples: List<RdfTriple>) : RdfGraph {
    private val list: List<RdfTriple> = triples.distinct()
    private val set: HashSet<RdfTriple> = HashSet(list)

    override fun hasTriple(triple: RdfTriple): Boolean = triple in set
    override fun getTriples(): List<RdfTriple> = list.toList()
    override fun getTriplesSequence(): Sequence<RdfTriple> = list.asSequence()
    override fun size(): Int = list.size
}

internal fun isInlineScalarLiteral(lit: Literal): Boolean {
    if (lit is LangString) return false
    return when (lit.datatype) {
        XSD.integer -> parseCanonicalLong(lit.lexical) != null
        XSD.boolean -> lit.lexical == "true" || lit.lexical == "false"
        XSD.double -> parseCanonicalDouble(lit.lexical) != null
        XSD.hexBinary -> parseCanonicalHexUpper(lit.lexical) != null
        else -> false
    }
}
