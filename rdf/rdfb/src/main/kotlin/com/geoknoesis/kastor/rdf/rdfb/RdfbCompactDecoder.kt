// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdfb

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Direction
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.LiteralValidation
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.TripleTerm
import com.geoknoesis.kastor.rdf.vocab.XSD
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicLong

private val COMPACT_SCOPE_SEQ: AtomicLong = AtomicLong(0L)

private class CompactDecodeCtx(
    val cur: ByteCursor,
    val preset: RdfbPreset,
    val localIris: List<Iri>,
    val langs: List<String>,
    val sharedLits: List<Literal>,
    val limits: RdfbLimits
) {
    private val scopePrefix: String = "rdfb${COMPACT_SCOPE_SEQ.incrementAndGet()}_"
    private val bnodes: HashMap<Int, BlankNode> = HashMap()
    private var freshSeq: Long = 0L
    val tripleTerms: ArrayList<RdfTriple> = ArrayList()
    var emittedCount: Long = 0L

    fun getBNode(id: Int): BlankNode = bnodes.getOrPut(id) { BlankNode("${scopePrefix}b$id") }
    fun freshBNode(): BlankNode = BlankNode("${scopePrefix}f${freshSeq++}")
}

internal fun decodeCompactBytes(
    bytes: ByteArray,
    limits: RdfbLimits,
    customPresets: List<RdfbPreset>
): List<RdfbQuad> {
    val (hdr, frameOff) = peekHeaderInternal(bytes)
    if (hdr.profile != RdfbProfile.COMPACT) {
        throw RdfbException(RdfbErrorCode.UNSUPPORTED_PROFILE, 8, "Expected Compact profile (0x01), got ${hdr.profile}")
    }
    if (hdr.quadCount > limits.maxQuads) {
        throw RdfbException(RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED, 16, "Declared quad_count ${hdr.quadCount} exceeds ${limits.maxQuads}")
    }
    val preset = resolvePreset(hdr, customPresets)
    val raw = decompressCompactFrame(bytes, frameOff, hdr, limits)
    val cur = ByteCursor(raw, 0, raw.size, hdr.isCanonical)

    val localIris = readLocalIriTable(cur, limits)
    val langs = readLangTable(cur, limits)
    val sharedLits = readSharedLiteralPool(cur, preset, localIris, langs)

    val ctx = CompactDecodeCtx(cur, preset, localIris, langs, sharedLits, limits)
    readTripleTermTable(ctx)
    val quads = readGraphBlocks(ctx, hdr.quadCount)

    if (cur.remaining != 0) {
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Trailing ${cur.remaining} bytes in CompactBody")
    }
    if (hdr.quadCount != ctx.emittedCount) {
        throw RdfbException(
            RdfbErrorCode.MALFORMED_SYNTAX,
            16,
            "quad_count header mismatch: declared ${hdr.quadCount}, decoded ${ctx.emittedCount}"
        )
    }
    return quads
}

private fun decompressCompactFrame(
    bytes: ByteArray,
    frameOff: Int,
    hdr: RdfbHeader,
    limits: RdfbLimits
): ByteArray {
    if (frameOff + 12 > bytes.size) {
        throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, frameOff, "Truncated Compact payload frame header")
    }
    val compLen = readU32LeAt(bytes, frameOff)
    val uncompLen = readU32LeAt(bytes, frameOff + 4)
    val storedCrc = readU32LeAt(bytes, frameOff + 8)
    val payloadStart = frameOff + 12
    val payloadEnd = payloadStart + compLen
    if (compLen < 0 || payloadEnd != bytes.size) {
        throw RdfbException(
            RdfbErrorCode.MALFORMED_SYNTAX,
            payloadStart,
            "Payload length mismatch or trailing bytes: expected total $payloadEnd, actual ${bytes.size}"
        )
    }
    val raw = decompressPayload(bytes, payloadStart, compLen, uncompLen, hdr.codec, limits)
    val actualCrc = crc32c(raw)
    if (actualCrc != storedCrc) {
        throw RdfbException(
            RdfbErrorCode.CHECKSUM_MISMATCH,
            frameOff + 8,
            "Payload CRC-32C mismatch: stored 0x%08X, computed 0x%08X".format(storedCrc, actualCrc)
        )
    }
    return raw
}

private fun readLocalIriTable(cur: ByteCursor, limits: RdfbLimits): List<Iri> {
    val prefixCount = cur.readVarUIntInt()
    val localIris = ArrayList<Iri>(cur.safeCap(prefixCount, 2))
    // Front coding lets an entry of two bytes repeat a long IRI, so the bytes of the IRIs actually built are
    // counted, not the bytes read: the table may not expand past what the whole payload may.
    var builtBytes = 0L
    for (p in 0 until prefixCount) {
        val pre = cur.readUtf8()
        val preBytes = pre.toByteArray(StandardCharsets.UTF_8)
        val localCount = cur.readVarUIntInt()
        var prevLoc = ByteArray(0)
        for (i in 0 until localCount) {
            val lcp = cur.readVarUIntInt()
            if (i == 0 && lcp != 0) {
                throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "First local IRI in group must have lcp = 0")
            }
            if (lcp > prevLoc.size || (lcp < prevLoc.size && (prevLoc[lcp].toInt() and 0xC0) == 0x80)) {
                throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Invalid front-coding lcp boundary")
            }
            val sufLen = cur.readVarUIntInt()
            // The group is sorted and without duplicates: an entry with no suffix that keeps the whole previous
            // local name would repeat it.
            if (i > 0 && sufLen == 0 && lcp == prevLoc.size) {
                throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Duplicate local IRI in group")
            }
            builtBytes += preBytes.size.toLong() + lcp + sufLen
            if (builtBytes > limits.maxUncompressedBytes) {
                throw RdfbException(
                    RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED,
                    cur.pos,
                    "IRI table expands past ${limits.maxUncompressedBytes} bytes"
                )
            }
            val sufBytes = cur.readBytes(sufLen)
            val curLoc = ByteArray(lcp + sufLen)
            System.arraycopy(prevLoc, 0, curLoc, 0, lcp)
            System.arraycopy(sufBytes, 0, curLoc, lcp, sufLen)
            prevLoc = curLoc
            val fullBytes = ByteArray(preBytes.size + curLoc.size)
            System.arraycopy(preBytes, 0, fullBytes, 0, preBytes.size)
            System.arraycopy(curLoc, 0, fullBytes, preBytes.size, curLoc.size)
            val fullStr = decodeStrictUtf8(fullBytes, 0, fullBytes.size, cur.pos)
            localIris.add(parseIriOrThrow(fullStr, cur.pos))
        }
    }
    return localIris
}

private fun readLangTable(cur: ByteCursor, limits: RdfbLimits): List<String> {
    val count = cur.readVarUIntInt()
    val langs = ArrayList<String>(cur.safeCap(count, 2))
    for (i in 0 until count) {
        val lang = cur.readUtf8()
        if (limits.strictValidation && !LiteralValidation.isWellFormedLanguageTag(lang)) {
            throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Invalid BCP 47 language tag: $lang")
        }
        langs.add(lang)
    }
    return langs
}

private fun readSharedLiteralPool(
    cur: ByteCursor,
    preset: RdfbPreset,
    localIris: List<Iri>,
    langs: List<String>
): List<Literal> {
    val count = cur.readVarUIntInt()
    val out = ArrayList<Literal>(cur.safeCap(count, 2))
    for (i in 0 until count) {
        val tag = cur.readU8()
        out.add(readLiteralByTag(cur, tag, preset, localIris, langs))
    }
    return out
}

private fun readTripleTermTable(ctx: CompactDecodeCtx) {
    val count = ctx.cur.readVarUIntInt()
    ctx.tripleTerms.ensureCapacity(ctx.cur.safeCap(count, 6))
    for (curId in 0 until count) {
        val ts = readSubject(ctx)
        val tp = readIriRef(ctx.cur, ctx.preset, ctx.localIris)
        val to = readObjectInTripleTerm(ctx, curId)
        ctx.tripleTerms.add(RdfTriple(ts, tp, to))
    }
}

private fun readGraphBlocks(ctx: CompactDecodeCtx, declaredQuads: Long): List<RdfbQuad> {
    val graphCount = ctx.cur.readVarUIntInt()
    val cap = minOf(declaredQuads, ctx.limits.maxQuads, (1L shl 20)).toInt()
    val out = ArrayList<RdfbQuad>(maxOf(cap, 0))
    val extra = ArrayList<RdfTriple>()
    for (g in 0 until graphCount) {
        val graphName = readGraphName(ctx)
        val subjCount = ctx.cur.readVarUIntInt()
        for (s in 0 until subjCount) {
            val subj = readSubject(ctx)
            val predCount = ctx.cur.readVarUIntInt()
            for (p in 0 until predCount) {
                val pred = readIriRef(ctx.cur, ctx.preset, ctx.localIris)
                val objCount = ctx.cur.readVarUIntInt()
                for (o in 0 until objCount) {
                    extra.clear()
                    val obj = readObjectExpand(ctx, extra, 0)
                    ctx.emittedCount++
                    if (ctx.emittedCount > ctx.limits.maxQuads) {
                        throw RdfbException(RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED, ctx.cur.pos, "Decoded quad count exceeds maxQuads")
                    }
                    out.add(RdfbQuad(RdfTriple(subj, pred, obj), graphName))
                    for (et in extra) out.add(RdfbQuad(et, graphName))
                }
            }
        }
    }
    return out
}

private fun readGraphName(ctx: CompactDecodeCtx): RdfResource? = when (val tag = ctx.cur.readU8()) {
    GRAPH_DEFAULT -> null
    GRAPH_PRESET_IRI -> ctx.preset.getOrNull(ctx.cur.readVarUIntInt())
        ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, ctx.cur.pos, "Graph preset_iri out of bounds")
    GRAPH_LOCAL_IRI -> ctx.localIris.getOrNull(ctx.cur.readVarUIntInt())
        ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, ctx.cur.pos, "Graph local_iri out of bounds")
    GRAPH_BNODE -> ctx.getBNode(ctx.cur.readVarUIntInt())
    else -> throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, ctx.cur.pos, "Invalid graph_name tag 0x%02X".format(tag))
}

private fun readIriRef(cur: ByteCursor, preset: RdfbPreset, localIris: List<Iri>): Iri = when (val tag = cur.readU8()) {
    TAG_PRESET_IRI -> preset.getOrNull(cur.readVarUIntInt())
        ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "preset_iri out of bounds")
    TAG_LOCAL_IRI -> localIris.getOrNull(cur.readVarUIntInt())
        ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "local_iri out of bounds")
    else -> throw RdfbException(RdfbErrorCode.SYNTAX_TERM_POSITION, cur.pos, "Expected IRI tag (0x00|0x01), got 0x%02X".format(tag))
}

private fun readSubject(ctx: CompactDecodeCtx): RdfResource = when (val tag = ctx.cur.readU8()) {
    TAG_PRESET_IRI -> ctx.preset.getOrNull(ctx.cur.readVarUIntInt())
        ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, ctx.cur.pos, "Subject preset_iri out of bounds")
    TAG_LOCAL_IRI -> ctx.localIris.getOrNull(ctx.cur.readVarUIntInt())
        ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, ctx.cur.pos, "Subject local_iri out of bounds")
    TAG_BNODE -> ctx.getBNode(ctx.cur.readVarUIntInt())
    else -> throw RdfbException(RdfbErrorCode.SYNTAX_TERM_POSITION, ctx.cur.pos, "Invalid subject tag 0x%02X".format(tag))
}

private fun readLiteralByTag(
    cur: ByteCursor,
    tag: Int,
    preset: RdfbPreset,
    localIris: List<Iri>,
    langs: List<String>
): Literal = when (tag) {
    TAG_PLAIN_STR -> Literal(cur.readUtf8(), XSD.string)
    TAG_LANG_STR -> {
        val lang = langs.getOrNull(cur.readVarUIntInt())
            ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "lang_id out of bounds")
        parseLangLiteralOrThrow(cur.readUtf8(), lang, null, cur.pos)
    }
    TAG_DIR_LANG_STR -> {
        val lang = langs.getOrNull(cur.readVarUIntInt())
            ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "lang_id out of bounds")
        val dir = when (val d = cur.readU8()) {
            0 -> Direction.LTR
            1 -> Direction.RTL
            else -> throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Invalid dirLangString direction byte $d")
        }
        parseLangLiteralOrThrow(cur.readUtf8(), lang, dir, cur.pos)
    }
    TAG_CANON_INT -> Literal(cur.readVarInt().toString(), XSD.integer)
    TAG_CANON_BOOL -> when (val b = cur.readU8()) {
        0 -> Literal("false", XSD.boolean)
        1 -> Literal("true", XSD.boolean)
        else -> throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Invalid CANON_BOOL byte $b")
    }
    TAG_CANON_F64 -> {
        val fv = java.lang.Double.longBitsToDouble(cur.readU64Le())
        val s = formatCanonicalDouble(fv)
            ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Non-finite CANON_F64")
        Literal(s, XSD.double)
    }
    TAG_CANON_HEX_UPPER -> {
        val raw = cur.readBytes(cur.readVarUIntInt())
        Literal(formatHexUpper(raw), XSD.hexBinary)
    }
    TAG_TYPED_LIT -> {
        val dt = readIriRef(cur, preset, localIris)
        parseTypedLiteralOrThrow(cur.readUtf8(), dt, cur.pos)
    }
    else -> throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, cur.pos, "Invalid literal tag 0x%02X".format(tag))
}

private fun readObjectInTripleTerm(ctx: CompactDecodeCtx, curTtId: Int): RdfTerm = when (val tag = ctx.cur.readU8()) {
    TAG_PRESET_IRI -> ctx.preset.getOrNull(ctx.cur.readVarUIntInt())
        ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, ctx.cur.pos, "preset_iri out of bounds")
    TAG_LOCAL_IRI -> ctx.localIris.getOrNull(ctx.cur.readVarUIntInt())
        ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, ctx.cur.pos, "local_iri out of bounds")
    TAG_BNODE -> ctx.getBNode(ctx.cur.readVarUIntInt())
    TAG_SHARED_LIT_REF -> ctx.sharedLits.getOrNull(ctx.cur.readVarUIntInt())
        ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, ctx.cur.pos, "shared_lit id out of bounds")
    TAG_TRIPLE_TERM_REF -> {
        val id = ctx.cur.readVarUIntInt()
        if (id >= curTtId) {
            throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, ctx.cur.pos, "Forward or cyclic triple term ref $id >= $curTtId")
        }
        TripleTerm(ctx.tripleTerms[id])
    }
    else -> readLiteralByTag(ctx.cur, tag, ctx.preset, ctx.localIris, ctx.langs)
}

private fun readObjectExpand(ctx: CompactDecodeCtx, extra: ArrayList<RdfTriple>, depth: Int): RdfTerm {
    if (depth > ctx.limits.maxNestingDepth) {
        throw RdfbException(RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED, ctx.cur.pos, "Object nesting depth exceeded")
    }
    return when (val tag = ctx.cur.readU8()) {
        TAG_PRESET_IRI -> ctx.preset.getOrNull(ctx.cur.readVarUIntInt())
            ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, ctx.cur.pos, "preset_iri out of bounds")
        TAG_LOCAL_IRI -> ctx.localIris.getOrNull(ctx.cur.readVarUIntInt())
            ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, ctx.cur.pos, "local_iri out of bounds")
        TAG_BNODE -> ctx.getBNode(ctx.cur.readVarUIntInt())
        TAG_SHARED_LIT_REF -> ctx.sharedLits.getOrNull(ctx.cur.readVarUIntInt())
            ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, ctx.cur.pos, "shared_lit id out of bounds")
        TAG_TRIPLE_TERM_REF -> {
            val tt = ctx.tripleTerms.getOrNull(ctx.cur.readVarUIntInt())
                ?: throw RdfbException(RdfbErrorCode.MALFORMED_SYNTAX, ctx.cur.pos, "triple_term id out of bounds")
            TripleTerm(tt)
        }
        TAG_RDF_LIST -> expandRdfList(ctx, extra, depth)
        TAG_INLINE_BNODE -> expandInlineBNode(ctx, extra, depth)
        else -> readLiteralByTag(ctx.cur, tag, ctx.preset, ctx.localIris, ctx.langs)
    }
}

private fun expandRdfList(ctx: CompactDecodeCtx, extra: ArrayList<RdfTriple>, depth: Int): RdfTerm {
    val count = ctx.cur.readVarUIntInt()
    if (count == 0) return IRI_RDF_NIL
    if (count > ctx.limits.maxListLength) {
        throw RdfbException(RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED, ctx.cur.pos, "RDF_LIST length $count exceeds limit")
    }
    val listTriples = count.toLong() * 2L
    if (ctx.emittedCount + listTriples > ctx.limits.maxQuads) {
        throw RdfbException(RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED, ctx.cur.pos, "RDF_LIST expansion exceeds maxQuads")
    }
    ctx.emittedCount += listTriples
    val nodes = Array(count) { ctx.freshBNode() }
    for (i in 0 until count) {
        val elem = readObjectExpand(ctx, extra, depth + 1)
        val rest: RdfTerm = if (i + 1 < count) nodes[i + 1] else IRI_RDF_NIL
        extra.add(RdfTriple(nodes[i], IRI_RDF_FIRST, elem))
        extra.add(RdfTriple(nodes[i], IRI_RDF_REST, rest))
    }
    return nodes[0]
}

private fun expandInlineBNode(ctx: CompactDecodeCtx, extra: ArrayList<RdfTriple>, depth: Int): RdfTerm {
    val bn = ctx.freshBNode()
    val predCount = ctx.cur.readVarUIntInt()
    for (p in 0 until predCount) {
        val pred = readIriRef(ctx.cur, ctx.preset, ctx.localIris)
        val objCount = ctx.cur.readVarUIntInt()
        for (o in 0 until objCount) {
            val obj = readObjectExpand(ctx, extra, depth + 1)
            ctx.emittedCount++
            if (ctx.emittedCount > ctx.limits.maxQuads) {
                throw RdfbException(RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED, ctx.cur.pos, "INLINE_BNODE exceeds maxQuads")
            }
            extra.add(RdfTriple(bn, pred, obj))
        }
    }
    return bn
}
