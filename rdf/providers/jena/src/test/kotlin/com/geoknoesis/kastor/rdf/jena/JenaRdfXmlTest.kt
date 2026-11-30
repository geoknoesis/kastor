// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.jena

import org.apache.jena.riot.Lang
import org.apache.jena.riot.RiotException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.nio.charset.Charset

class JenaRdfXmlTest {

    @Test
    fun `isRdfXml detects RDFXML and rejects Turtle`() {
        assertTrue(JenaRdfXml.isRdfXml(Lang.RDFXML))
        assertFalse(JenaRdfXml.isRdfXml(Lang.TURTLE))
    }

    @Test
    fun `disallowDoctype handles encodings, BOMs, comments, PIs, and single-byte reads`() {
        val validXml = "<?xml version=\"1.0\"?><?pi a??b?><!-- c-1 --x---><rdf:RDF/>"
        val doctypeXml = "<?xml version=\"1.0\"?><!DOCTYPE x><rdf:RDF/>"

        // Empty stream & zero-length read & markSupported
        JenaRdfXml.disallowDoctype(ByteArrayInputStream(ByteArray(0))).use { s ->
            assertFalse(s.markSupported())
            assertEquals(0, s.read(ByteArray(4), 0, 0))
            assertEquals(-1, s.read())
        }

        // Single-byte read across prolog and into pass-through body
        val singleBytes = validXml.toByteArray(Charsets.UTF_8)
        JenaRdfXml.disallowDoctype(ByteArrayInputStream(singleBytes)).use { s ->
            val out = mutableListOf<Byte>()
            while (true) {
                val b = s.read()
                if (b < 0) break
                out.add(b.toByte())
            }
            assertEquals(validXml, String(out.toByteArray(), Charsets.UTF_8))
        }

        // Non-XML leading text transitions immediately to DONE
        JenaRdfXml.disallowDoctype(ByteArrayInputStream("plain".toByteArray())).use { s ->
            assertEquals("plain", String(s.readAllBytes(), Charsets.UTF_8))
        }

        // UTF-8 BOM
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        JenaRdfXml.disallowDoctype(ByteArrayInputStream(utf8Bom + validXml.toByteArray(Charsets.UTF_8))).use { s ->
            assertTrue(s.readAllBytes().size > validXml.length)
        }
        assertThrows(RiotException::class.java) {
            JenaRdfXml.disallowDoctype(ByteArrayInputStream(utf8Bom + doctypeXml.toByteArray(Charsets.UTF_8))).readAllBytes()
        }

        // Malformed <!-x> rejected as non-comment declaration
        assertThrows(RiotException::class.java) {
            JenaRdfXml.disallowDoctype(ByteArrayInputStream("<!-x><r/>".toByteArray())).readAllBytes()
        }

        // UTF-16BE/LE with and without BOM, UTF-32BE/LE with and without BOM
        val encodings = listOf(
            "UTF-16BE" to byteArrayOf(0xFE.toByte(), 0xFF.toByte()),
            "UTF-16LE" to byteArrayOf(0xFF.toByte(), 0xFE.toByte()),
            "UTF-32BE" to byteArrayOf(0x00, 0x00, 0xFE.toByte(), 0xFF.toByte()),
            "UTF-32LE" to byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0x00),
        )
        for ((charsetName, bom) in encodings) {
            val cs = Charset.forName(charsetName)
            JenaRdfXml.disallowDoctype(ByteArrayInputStream(bom + validXml.toByteArray(cs))).use { s ->
                assertTrue(s.readAllBytes().isNotEmpty())
            }
            JenaRdfXml.disallowDoctype(ByteArrayInputStream(validXml.toByteArray(cs))).use { s ->
                assertTrue(s.readAllBytes().isNotEmpty())
            }
            assertThrows(RiotException::class.java) {
                JenaRdfXml.disallowDoctype(ByteArrayInputStream(bom + doctypeXml.toByteArray(cs))).readAllBytes()
            }
            assertThrows(RiotException::class.java) {
                JenaRdfXml.disallowDoctype(ByteArrayInputStream(doctypeXml.toByteArray(cs))).readAllBytes()
            }
        }

        // EBCDIC (IBM037)
        val ebcdic = runCatching { Charset.forName("IBM037") }.getOrNull()
        if (ebcdic != null) {
            JenaRdfXml.disallowDoctype(ByteArrayInputStream(validXml.toByteArray(ebcdic))).use { s ->
                assertTrue(s.readAllBytes().isNotEmpty())
            }
            assertThrows(RiotException::class.java) {
                JenaRdfXml.disallowDoctype(ByteArrayInputStream(doctypeXml.toByteArray(ebcdic))).readAllBytes()
            }
        }
    }
}
