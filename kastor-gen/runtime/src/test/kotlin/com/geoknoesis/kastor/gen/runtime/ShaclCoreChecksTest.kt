// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.runtime

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.LangString
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.TypedLiteral
import com.geoknoesis.kastor.rdf.provider.MemoryGraph
import com.geoknoesis.kastor.rdf.vocab.XSD
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ShaclCoreChecksTest {

    @Test
    fun `duplicateLangTags detects case-insensitive duplicate language tags and ignores non-lang terms`() {
        val values = listOf(
            LangString("Hello", "en"),
            LangString("Hi", "EN"),
            LangString("Bonjour", "fr"),
            Literal("plain"),
            Iri("urn:a"),
        )
        assertEquals(listOf("en"), ShaclCoreChecks.duplicateLangTags(values))
        assertEquals(emptyList<String>(), ShaclCoreChecks.duplicateLangTags(listOf(LangString("Hello", "en"), LangString("Salut", "fr"))))
    }

    @Test
    fun `matchesLanguageIn supports BCP 47 basic filtering and rejects non-LangString`() {
        assertTrue(ShaclCoreChecks.matchesLanguageIn(LangString("Hello", "en"), listOf("en", "fr")))
        assertTrue(ShaclCoreChecks.matchesLanguageIn(LangString("Colour", "en-GB"), listOf("en")))
        assertTrue(ShaclCoreChecks.matchesLanguageIn(LangString("Hallo", "de"), listOf("*")))
        assertFalse(ShaclCoreChecks.matchesLanguageIn(LangString("Hola", "es"), listOf("en", "fr")))
        assertFalse(ShaclCoreChecks.matchesLanguageIn(Literal("plain"), listOf("en")))
        assertFalse(ShaclCoreChecks.matchesLanguageIn(Iri("urn:en"), listOf("en")))
    }

    @Test
    fun `closedViolations reports triples outside allowed predicates`() {
        val g = MemoryGraph()
        val s = Iri("urn:s")
        val pAllowed = Iri("https://example.test/allowed")
        val pIgnored = Iri("https://example.test/ignored")
        val pExtra = Iri("https://example.test/extra")
        g.addTriple(RdfTriple(s, pAllowed, Literal("ok")))
        g.addTriple(RdfTriple(s, pIgnored, Literal("ok")))
        g.addTriple(RdfTriple(s, pExtra, Literal("bad")))

        val violations = ShaclCoreChecks.closedViolations(g, s, setOf(pAllowed, pIgnored))
        assertEquals(listOf(pExtra to Literal("bad")), violations)
        assertEquals(emptyList<Pair<Iri, Any>>(), ShaclCoreChecks.closedViolations(g, Literal("not-a-resource"), setOf(pAllowed)))
    }

    @Test
    fun `equals and disjoint property-pair checks follow SHACL Core`() {
        val a = listOf(Literal("1"), Literal("2"))
        val b = listOf(Literal("2"), Literal("3"))
        assertEquals(listOf(Literal("1"), Literal("3")), ShaclCoreChecks.equalsViolations(a, b))
        assertEquals(emptyList<Any>(), ShaclCoreChecks.equalsViolations(a, listOf(Literal("2"), Literal("1"))))
        assertEquals(listOf(Literal("2")), ShaclCoreChecks.disjointViolations(a, b))
        assertEquals(emptyList<Any>(), ShaclCoreChecks.disjointViolations(listOf(Literal("1")), listOf(Literal("3"))))
    }

    @Test
    fun `lessThan and lessThanOrEquals compare numbers, strings, booleans, dates, dateTimes, times and reject incomparables`() {
        val int1 = TypedLiteral("1", XSD.integer)
        val dec2 = TypedLiteral("2.0", XSD.decimal)
        assertTrue(ShaclCoreChecks.lessThanViolations(listOf(int1), listOf(dec2), orEquals = false).isEmpty())
        assertEquals(listOf(dec2), ShaclCoreChecks.lessThanViolations(listOf(dec2), listOf(dec2), orEquals = false))
        assertTrue(ShaclCoreChecks.lessThanViolations(listOf(dec2), listOf(dec2), orEquals = true).isEmpty())
        assertEquals(listOf(dec2), ShaclCoreChecks.lessThanViolations(listOf(dec2), listOf(int1), orEquals = true))

        // Strings, booleans, dates, dateTimes, times
        assertTrue(ShaclCoreChecks.compareTerms(Literal("a"), Literal("b"))!! < 0)
        assertTrue(ShaclCoreChecks.compareTerms(TypedLiteral("false", XSD.boolean), TypedLiteral("true", XSD.boolean))!! < 0)
        assertTrue(ShaclCoreChecks.compareTerms(TypedLiteral("2024-01-01", XSD.date), TypedLiteral("2025-01-01", XSD.date))!! < 0)
        assertTrue(
            ShaclCoreChecks.compareTerms(
                TypedLiteral("2024-01-01T10:00:00Z", XSD.dateTime),
                TypedLiteral("2024-01-01T12:00:00+01:00", XSD.dateTime),
            )!! < 0,
        )
        assertTrue(
            ShaclCoreChecks.compareTerms(
                TypedLiteral("2024-01-01T10:00:00", XSD.dateTime),
                TypedLiteral("2024-01-01T11:00:00", XSD.dateTime),
            )!! < 0,
        )
        assertTrue(
            ShaclCoreChecks.compareTerms(
                TypedLiteral("08:00:00", XSD.time),
                TypedLiteral("09:00:00", XSD.time),
            )!! < 0,
        )
        // Incomparable pairs return null and fail lessThan / lessThanOrEquals
        assertNull(ShaclCoreChecks.compareTerms(int1, Literal("2")))
        assertNull(ShaclCoreChecks.compareTerms(Iri("urn:a"), Iri("urn:b")))
        assertNull(ShaclCoreChecks.compareTerms(BlankNode("b1"), int1))
        assertNull(
            ShaclCoreChecks.compareTerms(
                TypedLiteral("2024-01-01T10:00:00Z", XSD.dateTime),
                TypedLiteral("2024-01-01T10:00:00", XSD.dateTime),
            ),
        )
        assertEquals(listOf(int1), ShaclCoreChecks.lessThanViolations(listOf(int1), listOf(Literal("2")), orEquals = true))
    }

    @Test
    fun `withCycleGuard breaks cycles coinductively and cleans up thread local`() {
        val node = Iri("urn:loop")
        var innerCalled = 0
        val result = ShaclCoreChecks.withCycleGuard("urn:shape", node) {
            innerCalled++
            val nested = ShaclCoreChecks.withCycleGuard("urn:shape", node) {
                error("cycle guard should short-circuit re-entry")
            }
            assertTrue(nested)
            true
        }
        assertTrue(result)
        assertEquals(1, innerCalled)
        // Subsequent independent check runs normally
        assertFalse(ShaclCoreChecks.withCycleGuard("urn:shape", node) { false })
    }
}
