// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdfb

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Direction
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.LangString
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.TripleTerm
import com.geoknoesis.kastor.rdf.WeisfeilerLehmanIsomorphism
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.RDFS
import com.geoknoesis.kastor.rdf.vocab.XSD
import java.nio.file.Files
import java.nio.file.Paths
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Cross-repository byte-for-byte parity tests verifying that **rdfast** (Rust) and
 * **kastor** (`:rdf:rdfb`, Kotlin) produce and consume 100% identical RDF-B 1.2 binary documents
 * for both Compact Profile (`0x01`) and Indexed Profile (`0x02`).
 */
class RdfbCrossRepoParityTest {
    private fun ex(name: String): Iri = Iri("https://example.org/$name")

    private fun loadFixture(name: String): ByteArray {
        val stream = javaClass.getResourceAsStream("/parity/$name")
        assertNotNull(stream, "Missing Rust parity fixture /parity/$name")
        return stream.use { it.readBytes() }
    }

    private fun exactParityQuads(): List<RdfbQuad> {
        val tt = RdfTriple(ex("alice"), ex("knows"), ex("bob"))
        val g1 = ex("g1")
        return listOf(
            RdfbQuad(RdfTriple(ex("alice"), RDFS.label, LangString("مرحبا", "ar", Direction.RTL))),
            RdfbQuad(RdfTriple(ex("alice"), RDFS.label, LangString("Alice", "en"))),
            RdfbQuad(RdfTriple(ex("alice"), ex("age"), Literal("42", XSD.integer))),
            RdfbQuad(RdfTriple(ex("alice"), ex("padded"), Literal("007", XSD.integer))),
            RdfbQuad(RdfTriple(ex("alice"), ex("active"), Literal("true", XSD.boolean))),
            RdfbQuad(RdfTriple(ex("alice"), ex("score"), Literal("3.14", XSD.double))),
            RdfbQuad(RdfTriple(ex("alice"), ex("hex"), Literal("CAFEBABE", XSD.hexBinary))),
            RdfbQuad(RdfTriple(ex("alice"), ex("note"), Literal("shared literal value", XSD.string))),
            RdfbQuad(RdfTriple(ex("bob"), ex("note"), Literal("shared literal value", XSD.string))),
            RdfbQuad(RdfTriple(ex("claim"), RDF.reifies, TripleTerm(tt))),
            RdfbQuad(RdfTriple(ex("bob"), ex("age"), Literal("30", XSD.integer)), g1)
        )
    }

    @Test
    fun appendixBMatchesRustBytesBitForBit() {
        val rustBytes = loadFixture("appendix-b.rdfb")
        val list0 = BlankNode("l0")
        val tt = RdfTriple(ex("alice"), ex("knows"), ex("bob"))
        val appB = listOf(
            RdfbQuad(RdfTriple(ex("alice"), RDFS.label, LangString("مرحبا", "ar", Direction.RTL))),
            RdfbQuad(RdfTriple(ex("alice"), ex("age"), Literal("42", XSD.integer))),
            RdfbQuad(RdfTriple(ex("alice"), ex("tags"), list0)),
            RdfbQuad(RdfTriple(list0, IRI_RDF_FIRST, ex("rdf12"))),
            RdfbQuad(RdfTriple(list0, IRI_RDF_REST, IRI_RDF_NIL)),
            RdfbQuad(RdfTriple(ex("claim"), RDF.reifies, TripleTerm(tt)))
        )
        val kotlinBytes = Rdfb.encodeCompact(appB)
        assertEquals(165, kotlinBytes.size)
        assertContentEquals(rustBytes, kotlinBytes, "Appendix B bytes must match Rust byte-for-byte!")

        val decoded = Rdfb.decodeCompactDataset(rustBytes)
        assertTrue(WeisfeilerLehmanIsomorphism().areIsomorphic(quadsToDataset(appB).defaultGraph, decoded.defaultGraph))
    }

    @Test
    fun compactNoneMatchesRustBytesBitForBitAndZlibInteroperates() {
        val expected = exactParityQuads()
        val rustNone = loadFixture("parity-compact-none.rdfb")
        val rustZlib = loadFixture("parity-compact-zlib.rdfb")

        // 1. Kotlin decodes Rust Compact None & Zlib
        assertEquals(expected.toSet(), Rdfb.decodeCompactQuads(rustNone).toSet())
        assertEquals(expected.toSet(), Rdfb.decodeCompactQuads(rustZlib).toSet())

        // 2. Kotlin encodes EXACT SAME byte sequence as Rust for Compact None!
        val kotlinNone = Rdfb.encodeCompact(expected, RdfbCompactOptions(codec = RdfbCodec.NONE))
        assertContentEquals(rustNone, kotlinNone, "Compact NONE bytes must match Rust byte-for-byte!")

        // 3. Kotlin Zlib round-trips cleanly
        val kotlinZlib = Rdfb.encodeCompact(expected, RdfbCompactOptions(codec = RdfbCodec.ZLIB))
        assertEquals(expected.toSet(), Rdfb.decodeCompactQuads(kotlinZlib).toSet())
    }

    @Test
    fun indexedNoneMatchesRustBytesBitForBitAndZlibInteroperates() {
        val expected = exactParityQuads()
        val rustNone = loadFixture("parity-indexed-none.rdfb")
        val rustZlib = loadFixture("parity-indexed-zlib.rdfb")

        // 1. Kotlin opens & queries Rust Indexed None & Zlib directly!
        for (rustBytes in listOf(rustNone, rustZlib)) {
            val idx = Rdfb.openIndex(rustBytes)
            assertEquals(expected.size.toLong(), idx.totalQuads)
            assertEquals(expected.toSet(), idx.allQuads().toSet())
            assertEquals(1L, idx.count(subject = ex("alice"), predicate = ex("age"), obj = Literal("42", XSD.integer)))
            assertEquals(1L, idx.count(subject = ex("bob"), predicate = ex("age"), graph = ex("g1")))
            assertEquals(2L, idx.count(predicate = ex("note"), obj = Literal("shared literal value", XSD.string)))
            val arId = assertNotNull(idx.lookup(LangString("مرحبا", "ar", Direction.RTL)))
            assertEquals("ar", idx.langOf(arId))
            assertEquals(Direction.RTL, idx.directionOf(arId))
        }

        // 2. Kotlin encodes EXACT SAME 64-byte-aligned Indexed file as Rust bit-for-bit!
        val kotlinNone = Rdfb.encodeIndexed(expected, RdfbIndexOptions(codec = RdfbCodec.NONE))
        assertContentEquals(rustNone, kotlinNone, "Indexed NONE bytes must match Rust byte-for-byte!")

        // 3. Kotlin Zlib Indexed round-trips cleanly
        val kotlinZlib = Rdfb.encodeIndexed(expected, RdfbIndexOptions(codec = RdfbCodec.ZLIB))
        assertEquals(expected.toSet(), Rdfb.openIndex(kotlinZlib).allQuads().toSet())

        // Optional reverse-direction export so Rust can decode Kotlin's Zlib outputs too
        val outDir = System.getenv("KASTOR_WRITE_PARITY_DIR")
        if (!outDir.isNullOrBlank()) {
            val dir = Paths.get(outDir)
            Files.createDirectories(dir)
            Files.write(dir.resolve("kotlin-compact-zlib.rdfb"), Rdfb.encodeCompact(expected, RdfbCompactOptions(codec = RdfbCodec.ZLIB)))
            Files.write(dir.resolve("kotlin-indexed-zlib.rdfb"), kotlinZlib)
        }
    }
}
