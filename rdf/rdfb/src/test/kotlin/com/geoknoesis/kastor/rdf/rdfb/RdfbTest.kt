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
import com.geoknoesis.kastor.rdf.WeisfeilerLehmanIsomorphism
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.RDFS
import com.geoknoesis.kastor.rdf.vocab.XSD
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RdfbTest {
    private val iso = WeisfeilerLehmanIsomorphism()
    private fun ex(name: String): Iri = Iri("https://example.org/$name")

    private fun makeRichRdf12Quads(): List<RdfbQuad> {
        val alice = ex("alice")
        val bob = ex("bob")
        val claim = ex("claim")
        val meta = ex("meta")
        val b1 = BlankNode("n1")
        val b2 = BlankNode("n2")
        val list0 = BlankNode("list0")
        val list1 = BlankNode("list1")
        val sharedList = BlankNode("shared0")
        val innerTt = RdfTriple(alice, ex("knows"), bob)
        val nestedTt = RdfTriple(claim, RDF.reifies, TripleTerm(innerTt))
        val g1 = ex("graph1")

        return listOf(
            RdfbQuad(RdfTriple(alice, RDFS.label, LangString("مرحبا", "ar", Direction.RTL))),
            RdfbQuad(RdfTriple(alice, RDFS.label, LangString("Hello", "en-US", Direction.LTR))),
            RdfbQuad(RdfTriple(alice, RDFS.comment, LangString("Bonjour", "fr"))),
            RdfbQuad(RdfTriple(alice, ex("bio"), Literal("Repeated bio string for pool", XSD.string))),
            RdfbQuad(RdfTriple(bob, ex("bio"), Literal("Repeated bio string for pool", XSD.string))),
            RdfbQuad(RdfTriple(alice, ex("age"), Literal("42", XSD.integer))),
            RdfbQuad(RdfTriple(alice, ex("neg"), Literal("-999999", XSD.integer))),
            RdfbQuad(RdfTriple(alice, ex("paddedInt"), Literal("007", XSD.integer))),
            RdfbQuad(RdfTriple(alice, ex("plusInt"), Literal("+1", XSD.integer))),
            RdfbQuad(RdfTriple(alice, ex("bigInt"), Literal("99999999999999999999999999999", XSD.integer))),
            RdfbQuad(RdfTriple(alice, ex("active"), Literal("true", XSD.boolean))),
            RdfbQuad(RdfTriple(alice, ex("inactive"), Literal("false", XSD.boolean))),
            RdfbQuad(RdfTriple(alice, ex("boolOne"), Literal("1", XSD.boolean))),
            RdfbQuad(RdfTriple(alice, ex("score"), Literal("3.14", XSD.double))),
            RdfbQuad(RdfTriple(alice, ex("scoreRaw"), Literal("3.1400", XSD.double))),
            RdfbQuad(RdfTriple(alice, ex("hexUpper"), Literal("DEADBEEF", XSD.hexBinary))),
            RdfbQuad(RdfTriple(alice, ex("hexLower"), Literal("deadbeef", XSD.hexBinary))),
            RdfbQuad(RdfTriple(alice, ex("custom"), Literal("x > 0", Iri("https://hexplain.io/ns/bddo#HelExpression")))),
            // Well-formed collapsible rdf:List
            RdfbQuad(RdfTriple(alice, ex("tags"), list0)),
            RdfbQuad(RdfTriple(list0, IRI_RDF_FIRST, ex("rdf12"))),
            RdfbQuad(RdfTriple(list0, IRI_RDF_REST, list1)),
            RdfbQuad(RdfTriple(list1, IRI_RDF_FIRST, Literal("99", XSD.integer))),
            RdfbQuad(RdfTriple(list1, IRI_RDF_REST, IRI_RDF_NIL)),
            // Shared list node (in-degree 2 -> MUST NOT collapse)
            RdfbQuad(RdfTriple(alice, ex("sharedA"), sharedList)),
            RdfbQuad(RdfTriple(bob, ex("sharedB"), sharedList)),
            RdfbQuad(RdfTriple(sharedList, IRI_RDF_FIRST, ex("keep"))),
            RdfbQuad(RdfTriple(sharedList, IRI_RDF_REST, IRI_RDF_NIL)),
            // Nested RDF 1.2 triple terms
            RdfbQuad(RdfTriple(claim, RDF.reifies, TripleTerm(innerTt))),
            RdfbQuad(RdfTriple(meta, RDF.reifies, TripleTerm(nestedTt))),
            // Standalone blank node
            RdfbQuad(RdfTriple(b1, RDF.type, ex("Node"))),
            RdfbQuad(RdfTriple(alice, ex("ref"), b1)),
            // Named graphs (IRI and BlankNode graph names)
            RdfbQuad(RdfTriple(bob, RDF.type, ex("Person")), g1),
            RdfbQuad(RdfTriple(bob, ex("age"), Literal("30", XSD.integer)), g1),
            RdfbQuad(RdfTriple(bob, ex("note"), Literal("in bnode graph", XSD.string)), b2)
        )
    }

    private fun assertDatasetsIsomorphic(expected: List<RdfbQuad>, actual: List<RdfbQuad>) {
        assertEquals(expected.size, actual.size, "quad count mismatch")
        val expDs = quadsToDataset(expected)
        val actDs = quadsToDataset(actual)
        assertTrue(iso.areIsomorphic(expDs.defaultGraph, actDs.defaultGraph), "default graph not isomorphic")
        assertEquals(expDs.namedGraphs.size, actDs.namedGraphs.size, "named graph count mismatch")
        for ((g, eg) in expDs.namedGraphs) {
            if (g is Iri) {
                val ag = actDs.namedGraphs[g]
                assertNotNull(ag, "missing named graph $g")
                assertTrue(iso.areIsomorphic(eg, ag), "named graph $g not isomorphic")
            } else {
                val actBnGraphs = actDs.namedGraphs.entries.filter { it.key is BlankNode }.map { it.value }
                assertTrue(actBnGraphs.any { iso.areIsomorphic(eg, it) }, "missing isomorphic bnode graph")
            }
        }
    }

    @Test
    fun appendixBWorkedVectorMatchesSpecExactBytes() {
        val list0 = BlankNode("l0")
        val tt = RdfTriple(ex("alice"), ex("knows"), ex("bob"))
        val quads = listOf(
            RdfbQuad(RdfTriple(ex("alice"), RDFS.label, LangString("مرحبا", "ar", Direction.RTL))),
            RdfbQuad(RdfTriple(ex("alice"), ex("age"), Literal("42", XSD.integer))),
            RdfbQuad(RdfTriple(ex("alice"), ex("tags"), list0)),
            RdfbQuad(RdfTriple(list0, IRI_RDF_FIRST, ex("rdf12"))),
            RdfbQuad(RdfTriple(list0, IRI_RDF_REST, IRI_RDF_NIL)),
            RdfbQuad(RdfTriple(ex("claim"), RDF.reifies, TripleTerm(tt)))
        )

        val bytes = Rdfb.encodeCompact(quads)
        assertEquals(165, bytes.size, "exact Appendix B byte length")
        val hdr = Rdfb.peekHeader(bytes)
        assertEquals(RdfbProfile.COMPACT, hdr.profile)
        assertEquals(6L, hdr.quadCount)
        assertEquals(RdfbPreset.PRESET_W3C_CORE_V1, hdr.presetId)
        assertEquals(0xAA64A81B.toInt(), hdr.headerCrc32c, "exact Appendix B header CRC-32C")
        assertEquals(0x601504AD.toInt(), readU32LeAt(bytes, 40), "exact Appendix B payload CRC-32C")

        val decoded = Rdfb.decodeCompactQuads(bytes)
        assertDatasetsIsomorphic(quads, decoded)
    }

    @Test
    fun compactRoundTripAllRdf12FeaturesAndPresets() {
        val quads = makeRichRdf12Quads()
        val custom = RdfbPreset.of(
            0x8001,
            "https://example.org/presets/test-v1",
            listOf(ex("alice"), ex("bob"), ex("age"), Iri("https://hexplain.io/ns/bddo#HelExpression"))
        )

        val configs = listOf(
            RdfbCodec.NONE to RdfbPreset.NONE,
            RdfbCodec.NONE to RdfbPreset.W3C_CORE_V1,
            RdfbCodec.ZLIB to RdfbPreset.W3C_CORE_V1,
            RdfbCodec.ZLIB to custom
        )
        for ((codec, preset) in configs) {
            val opts = RdfbCompactOptions(
                codec = codec,
                canonical = true,
                listSugar = true,
                preset = preset,
                metadata = listOf(RdfbMetadataRecord(0x8001, "https://example.org/Root".toByteArray(StandardCharsets.UTF_8)))
            )
            val bytes = Rdfb.encodeCompact(quads, opts)
            val hdr = Rdfb.peekHeader(bytes)
            assertEquals(quads.size.toLong(), hdr.quadCount)
            assertContentEquals("https://example.org/Root".toByteArray(StandardCharsets.UTF_8), hdr.metadataValue(0x8001))

            if (preset.id >= RdfbPreset.PRESET_DOMAIN_START) {
                val err = assertFailsWith<RdfbException> { Rdfb.decodeCompactQuads(bytes) }
                assertEquals(RdfbErrorCode.UNSUPPORTED_PRESET, err.code)
            }

            val decoded = Rdfb.decodeCompactQuads(bytes, customPresets = listOf(custom))
            assertDatasetsIsomorphic(quads, decoded)
        }
    }

    @Test
    fun canonicalDeterminismIndependentOfInputOrder() {
        val quads = makeRichRdf12Quads()
        val c1 = Rdfb.encodeCompact(quads)
        val c2 = Rdfb.encodeCompact(quads.reversed())
        assertContentEquals(c1, c2, "Canonical Compact must be deterministic")

        val i1 = Rdfb.encodeIndexed(quads)
        val i2 = Rdfb.encodeIndexed(quads.reversed())
        assertContentEquals(i1, i2, "Canonical Indexed must be deterministic")
    }

    @Test
    fun indexedRoundTripAll8PatternsRangePushdownAndOpenPath() {
        val quads = makeRichRdf12Quads()
        val configs = listOf(
            RdfbCodec.NONE to RdfbIndexMask.FULL_COVER,
            RdfbCodec.ZLIB to RdfbIndexMask.FULL_COVER,
            RdfbCodec.NONE to RdfbIndexMask.SPO
        )
        for ((codec, mask) in configs) {
            val opts = RdfbIndexOptions(
                codec = codec,
                indexMask = mask,
                blockFanoutLog2 = 4,
                canonical = true,
                preset = RdfbPreset.W3C_CORE_V1,
                metadata = listOf(RdfbMetadataRecord(RdfbMetaTag.DATASET_IRI, "https://example.org/ds".toByteArray()))
            )
            val bytes = Rdfb.encodeIndexed(quads, opts)
            val idx = Rdfb.openIndex(bytes)
            assertEquals(quads.size.toLong(), idx.totalQuads)
            assertDatasetsIsomorphic(quads, idx.allQuads())

            // Exercise all 8 triple patterns on default graph + RdfbGraphView
            val alice = ex("alice")
            val age = ex("age")
            val lit42 = Literal("42", XSD.integer)
            val patterns = listOf(
                Triple<RdfResource?, Iri?, RdfTerm?>(null, null, null),
                Triple(alice, null, null),
                Triple(alice, age, null),
                Triple(alice, age, lit42),
                Triple(null, age, null),
                Triple(null, age, lit42),
                Triple(null, null, lit42),
                Triple(alice, null, lit42)
            )
            for ((s, p, o) in patterns) {
                val found = idx.find(s, p, o)
                val viaGraph = idx.defaultGraph.find(s, p, o)
                assertEquals(found, viaGraph)
                assertEquals(found.size.toLong(), idx.count(s, p, o))
            }
            assertTrue(idx.defaultGraph.hasTriple(RdfTriple(alice, age, lit42)))
            assertFalse(idx.defaultGraph.hasTriple(RdfTriple(alice, age, Literal("999", XSD.integer))))

            // Named graph view
            val g1 = idx.graph(ex("graph1"))
            assertEquals(2, g1.size())
            assertTrue(g1.hasTriple(RdfTriple(ex("bob"), age, Literal("30", XSD.integer))))
            assertEquals(0, idx.graph(ex("doesNotExist")).size())
            assertEquals(2, idx.namedGraphNames().size)

            // O(1) kind checks, lang/dir, triple terms, numeric range pushdowns
            val aliceId = assertNotNull(idx.lookupIri(alice))
            val lit42Id = assertNotNull(idx.lookup(lit42))
            assertTrue(idx.isIri(aliceId))
            assertFalse(idx.isLiteral(aliceId))
            assertTrue(idx.isLiteral(lit42Id))

            val arId = assertNotNull(idx.lookup(LangString("مرحبا", "ar", Direction.RTL)))
            assertEquals("ar", idx.langOf(arId))
            assertEquals(Direction.RTL, idx.directionOf(arId))
            assertNull(idx.langOf(aliceId))

            val intRange = assertNotNull(idx.intRangeIds(0L, 100L))
            assertTrue(lit42Id in intRange)
            val piId = assertNotNull(idx.lookup(Literal("3.14", XSD.double)))
            val dblRange = assertNotNull(idx.doubleRangeIds(3.0, 4.0))
            assertTrue(piId in dblRange)

            val ttId = assertNotNull(idx.lookup(TripleTerm(RdfTriple(alice, ex("knows"), ex("bob")))))
            assertTrue(idx.isTripleTerm(ttId))
            val parts = assertNotNull(idx.tripleTermParts(ttId))
            assertEquals(aliceId, parts.first)
            assertEquals(ttId, idx.lookupTripleTermIds(parts.first, parts.second, parts.third))

            if ((mask and RdfbIndexMask.DICT_STATS) != 0) {
                val stats = assertNotNull(idx.predicateStats(age))
                assertEquals(1L, stats.triples)
                assertEquals(1L, stats.distinctSubjects)
                assertEquals(1L, stats.distinctObjects)
            }
        }

        // Open from Path
        val tmp = Files.createTempFile("kastor-rdfb-", ".rdfb")
        try {
            Files.write(tmp, Rdfb.encodeIndexed(quads))
            val opened = Rdfb.openIndex(tmp)
            assertEquals(quads.size.toLong(), opened.totalQuads)
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    @Test
    fun largeMultiBlockDatasetExercisesAllPefAndRunModes() {
        val quads = ArrayList<RdfbQuad>()
        val pVal = ex("value")
        val pScore = ex("score")
        val pNext = ex("next")
        val pTag = ex("tag")
        val hub = ex("hub")
        for (i in 0 until 260) {
            val s = ex("item%04d".format(i))
            quads.add(RdfbQuad(RdfTriple(s, RDF.type, ex("Item"))))
            quads.add(RdfbQuad(RdfTriple(s, pVal, Literal((i * 7 - 500).toString(), XSD.integer))))
            quads.add(RdfbQuad(RdfTriple(s, pScore, Literal("${i}.25", XSD.double))))
            // Dense contiguous fan-out from hub -> exercises Contiguous + Bitmap + BpDelta + EliasFano PEF chunks
            quads.add(RdfbQuad(RdfTriple(hub, pTag, s)))
            if (i % 3 == 0) {
                quads.add(RdfbQuad(RdfTriple(s, pNext, ex("item%04d".format((i + 1) % 260)))))
            }
        }
        // Also sparse huge gap for EliasFano PEF chunk
        val sparse = ex("sparseHub")
        for (i in listOf(0, 5, 19, 100, 250)) {
            quads.add(RdfbQuad(RdfTriple(sparse, pTag, ex("item%04d".format(i)))))
        }

        val cBytes = Rdfb.encodeCompact(quads, RdfbCompactOptions(codec = RdfbCodec.ZLIB))
        val cDec = Rdfb.decodeAnyDataset(cBytes)
        assertEquals(quads.size, cDec.defaultGraph.size())

        val iBytes = Rdfb.encodeIndexed(quads, RdfbIndexOptions(codec = RdfbCodec.NONE, blockFanoutLog2 = 4))
        val idx = Rdfb.openIndex(iBytes)
        assertEquals(quads.size.toLong(), idx.totalQuads)
        assertEquals(260L, idx.count(subject = hub, predicate = pTag))
        assertEquals(260L, idx.count(predicate = RDF.type, obj = ex("Item")))
        assertEquals(260, idx.find(subject = hub, predicate = pTag).size)
        val intRange = assertNotNull(idx.intRangeIds(-100L, 100L))
        assertTrue(intRange.last >= intRange.first)
        assertEquals(quads.size, Rdfb.decodeAnyQuads(iBytes).size)
    }

    @Test
    fun hostileInputDefensesRejectCorruptionAndLimits() {
        val quads = makeRichRdf12Quads()
        val clean = Rdfb.encodeCompact(quads)

        // 1. Corrupt magic
        val badMagic = clean.copyOf().also { it[0] = 'X'.code.toByte() }
        assertEquals(RdfbErrorCode.INVALID_MAGIC_OR_VERSION, assertFailsWith<RdfbException> { Rdfb.peekHeader(badMagic) }.code)

        // 2. Corrupt header byte -> CRC mismatch
        val badHdr = clean.copyOf().also { it[16] = (it[16].toInt() xor 0xFF).toByte() }
        assertEquals(RdfbErrorCode.CHECKSUM_MISMATCH, assertFailsWith<RdfbException> { Rdfb.peekHeader(badHdr) }.code)

        // 3. Corrupt payload byte -> payload CRC mismatch
        val badBody = clean.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0x01).toByte() }
        assertEquals(RdfbErrorCode.CHECKSUM_MISMATCH, assertFailsWith<RdfbException> { Rdfb.decodeCompactQuads(badBody) }.code)

        // 4. Trailing garbage rejected
        val trailing = clean + byteArrayOf(0x00)
        assertEquals(RdfbErrorCode.MALFORMED_SYNTAX, assertFailsWith<RdfbException> { Rdfb.decodeCompactQuads(trailing) }.code)

        // 5. Resource limit enforced upfront
        val tight = RdfbLimits(maxQuads = 5)
        assertEquals(RdfbErrorCode.RESOURCE_LIMIT_EXCEEDED, assertFailsWith<RdfbException> { Rdfb.decodeCompactQuads(clean, tight) }.code)

        // 6. Indexed file CRC corruption detected
        val idxBytes = Rdfb.encodeIndexed(quads)
        val badIdx = idxBytes.copyOf().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 0x80).toByte() }
        assertEquals(RdfbErrorCode.CHECKSUM_MISMATCH, assertFailsWith<RdfbException> { Rdfb.openIndex(badIdx) }.code)

        // 7. Empty graph round-trip
        val emptyCompact = Rdfb.encodeCompact(emptyList<RdfbQuad>())
        assertEquals(0, Rdfb.decodeCompactQuads(emptyCompact).size)
        val emptyIndexed = Rdfb.encodeIndexed(emptyList<RdfbQuad>())
        assertEquals(0L, Rdfb.openIndex(emptyIndexed).totalQuads)
    }

    @Test
    fun canonicalDoubleAndCrc32cKnownVectors() {
        assertEquals(0xE3069283.toInt(), crc32c("123456789".toByteArray(StandardCharsets.US_ASCII)))
        for (s in listOf("0.0", "-0.0", "1.0", "3.14", "-0.001", "1.5E10", "-2.5E-5")) {
            val v = assertNotNull(parseCanonicalDouble(s), "expected canonical double: $s")
            assertEquals(s, formatCanonicalDouble(v))
        }
        assertNull(parseCanonicalDouble("3.1400"))
        assertNull(parseCanonicalDouble("NaN"))
        assertNull(parseCanonicalDouble("Infinity"))
    }
}
