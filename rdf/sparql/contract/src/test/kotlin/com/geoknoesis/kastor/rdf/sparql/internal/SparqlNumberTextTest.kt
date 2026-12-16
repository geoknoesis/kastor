// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.internal

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class SparqlNumberTextTest {

    @Test
    fun `finds the first number longer than the limit, counting escapes, points and exponents`() {
        assertEquals(-1, SparqlNumberText.numberLongerThan("SELECT * { ?s ?p 12345 }", 5))
        assertEquals(17, SparqlNumberText.numberLongerThan("SELECT * { ?s ?p 123456 }", 5))
        assertEquals(1, SparqlNumberText.numberLongerThan("\"123.456\"^^xsd:decimal", 5))
        assertEquals(0, SparqlNumberText.numberLongerThan("12e+3456", 5))
        assertEquals(0, SparqlNumberText.numberLongerThan(".123456", 5))
        assertEquals(1, SparqlNumberText.numberLongerThan("\"\\u0037\\u0037\\U00000037777\"^^<http://www.w3.org/2001/XMLSchema#integer>", 5))
        assertEquals(-1, SparqlNumberText.numberLongerThan("\"777\\u0020777\"^^xsd:integer", 5))
        assertEquals(-1, SparqlNumberText.numberLongerThan("1.2.3.4.5.6", 5))
        assertEquals(3, SparqlNumberText.numberLongerThan("\"\"\"123456\"\"\"^^xsd:integer", 5))
        assertEquals(3, SparqlNumberText.numberLongerThan("'''123456'''^^:decimal", 5))
        assertEquals(3, SparqlNumberText.numberLongerThan("\"\"\"123456\"\"\"\"^^xsd:integer", 5))
        assertEquals(1, SparqlNumberText.numberLongerThan("\"123456\" # comment\n ^^ xsd:integer", 5))
        assertEquals(12, SparqlNumberText.numberLongerThan("FILTER(?x < 123456 && ?y > 0)", 5))
        assertEquals(12, SparqlNumberText.numberLongerThan("FILTER(true-123456)", 5))
    }

    @Test
    fun `allows plain strings, safe string datatypes, comments, IRIs, variables, and prefixed names`() {
        assertEquals(-1, SparqlNumberText.numberLongerThan("\"123456\"", 5))
        assertEquals(-1, SparqlNumberText.numberLongerThan("'123456'", 5))
        assertEquals(-1, SparqlNumberText.numberLongerThan("\"\"\"123456\"\"\"", 5))
        assertEquals(-1, SparqlNumberText.numberLongerThan("\"123456\"@en", 5))
        assertEquals(-1, SparqlNumberText.numberLongerThan("\"123456\"^^<http://www.w3.org/2001/XMLSchema#string>", 5))
        assertEquals(-1, SparqlNumberText.numberLongerThan("\"123456\"^^<http://www.w3.org/2001/XMLSchema#double>", 5))
        assertEquals(-1, SparqlNumberText.numberLongerThan("SELECT (STRLEN(\"${"9".repeat(40_000)}\") AS ?n) WHERE {}", 10_000))
        assertEquals(-1, SparqlNumberText.numberLongerThan("SELECT (STRLEN(\"${"9".repeat(40_000)}\"^^<http://www.w3.org/2001/XMLSchema#string>) AS ?n) WHERE {}", 10_000))
        assertEquals(-1, SparqlNumberText.numberLongerThan("SELECT ?v123456 WHERE { <http://example.org/123456> ex:123456 _:123456 . # 123456\n }", 5))
        assertEquals(-1, SparqlNumberText.numberLongerThan("SELECT * { ?s my-ns:123456 :123456 }", 5))
        assertEquals(-1, SparqlNumberText.numberLongerThan("\"\\\"123456\\\"\"", 5))
    }

    @Test
    fun `counts every Unicode decimal digit, as BigInteger accepts them`() {
        // Arabic-Indic, fullwidth and Devanagari digits, and a mix with ASCII ones.
        for (digit in listOf("١", "１", "१")) {
            assertEquals(1, SparqlNumberText.numberLongerThan("\"${digit.repeat(6)}\"^^xsd:integer", 5), digit)
            assertEquals(-1, SparqlNumberText.numberLongerThan("\"${digit.repeat(5)}\"^^xsd:integer", 5), digit)
            assertEquals(-1, SparqlNumberText.numberLongerThan("\"${digit.repeat(6)}\"", 5), digit)
        }
        assertEquals(1, SparqlNumberText.numberLongerThan("\"12٣４१56\"^^<http://www.w3.org/2001/XMLSchema#integer>", 5))
        // A supplementary-plane digit (MATHEMATICAL BOLD DIGIT ONE) counts once, as one code point.
        assertEquals(-1, SparqlNumberText.numberLongerThan("\"${"𝟏".repeat(5)}\"^^xsd:integer", 5))
        assertEquals(1, SparqlNumberText.numberLongerThan("\"${"𝟏".repeat(6)}\"^^xsd:integer", 5))
    }

    @Test
    fun `scans long hyphenated and dotted non-prefixed tokens in strictly linear time`() {
        val longHyphenated = "a-".repeat(50_000) + "a"
        val longDotted = "a.".repeat(50_000) + "a"
        val startNanos = System.nanoTime()
        assertEquals(-1, SparqlNumberText.numberLongerThan("SELECT * WHERE { FILTER($longHyphenated) }", 10))
        assertEquals(-1, SparqlNumberText.numberLongerThan("SELECT * WHERE { FILTER($longDotted) }", 10))
        val numberIdx = SparqlNumberText.numberLongerThan("$longHyphenated 12345678901", 10)
        assertEquals(longHyphenated.length + 1, numberIdx)
        val elapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L
        kotlin.test.assertTrue(elapsedMillis < 2_000L, "Expected strictly linear scan (<2s), took ${elapsedMillis}ms")
    }
}
