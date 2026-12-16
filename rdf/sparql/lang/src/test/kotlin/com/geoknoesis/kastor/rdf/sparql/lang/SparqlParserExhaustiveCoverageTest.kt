// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.Direction
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.LangString
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.TripleTerm
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.XSD
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class SparqlParserExhaustiveCoverageTest {

    @Test
    fun `lexer handles comments, BOM, escapes, long strings, numbers, prefixed names, blank nodes, and RDF 1_2 tokens`() {
        val tq = "\"\"\""
        val query = """
            |${'\uFEFF'}# Leading comment
            |VERSION "1.2"
            |BASE <https://example.org/base/>
            |PREFIX ex: <https://example.org/ns/>
            |PREFIX a.b: <https://example.org/dot/>
            |PREFIX : <https://example.org/default/>
            |SELECT DISTINCT ?s ${'$'}v1 WHERE {
            |  _:b1.2 ex:escaped\.local%20 "a\tb\bc\nd\re\f\"\'\\\u0041\U00000042" ;
            |         a.b:c.d 'single\'quote' ;
            |         :long1 ${tq}line1 "q" ""qq"" line2${tq}@en--ltr ;
            |         :long2 '''single 'q' ''qq'' line2'''@ar--rtl ;
            |         :lang "plain"@en-US ;
            |         :typed "42"^^ex:Custom ;
            |         :nums 123, 12.34, .5, 1e5, 1.2E+3, 1.2e-3, +1, -2, +1.5, -2.5, +1e2, -1e2, true, false ;
            |         :iri <rel/\u0061\U00000062>, <urn:direct> ;
            |         :tt <<( <urn:s> a "v" )>> .
            |  ?s<https://example.org/a+b-c.d>"ok" .
            |  FILTER(?s<10&&?v1>5 || ?s<=10 && ?v1>=5 && ?s!=0 && ?s=1)
            |  FILTER(?s = <https://example.org/limit> || ?s < <http://example.org/a+b-c.d>)
            |}
        """.trimMargin()

        val ast = SparqlParser.parseSelect(query)
        assertTrue(ast.distinct)
        assertEquals("1.2", ast.version)
        val rendered = SparqlRenderer.render(ast)
        assertTrue(rendered.contains("SELECT DISTINCT"))
    }

    @Test
    fun `lexer and parser reject malformed tokens and syntax with line and column diagnostics`() {
        val invalidInputs = listOf(
            "SELECT ?s WHERE { ?s ?p `bad` }",
            "SELECT ?s WHERE { ?s ?p \"hi\"@ }",
            "SELECT ?s WHERE { _: ?p ?o }",
            "SELECT ?s WHERE { ?s ?p \"unterminated }",
            "SELECT ?s WHERE { ?s ?p \"line\nbreak\" }",
            "SELECT ?s WHERE { ?s ?p \"bad\\",
            "SELECT ?s WHERE { ?s ?p \"bad\\q\" }",
            "SELECT ?s WHERE { ?s ?p <https://ex.org/\\x> }",
            "SELECT ?s WHERE { ?s ?p <https://ex.org/\\u12> }",
            "SELECT ?s WHERE { ?s ?p <https://ex.org/\\uZZZZ> }",
            "SELECT ?s WHERE { ?s ?p 1e+ }",
            "BASE <http://exa mple> SELECT ?s WHERE { ?s ?p ?o }",
            "PREFIX bad:extra <urn:x> SELECT ?s WHERE { ?s ?p ?o }",
            "SELECT ?s WHERE { ?s undeclared:p ?o }",
            "SELECT ?s WHERE { ?s ?p \"hi\"@en--up }",
            "SELECT ?s WHERE { ?s ?p \"hi\"@123 }",
            "SELECT ?s WHERE { VALUES ?x { +bad } }",
            "SELECT ?s WHERE { ?s ?p ?o } EXTRA",
            "UPDATE ?s WHERE { ?s ?p ?o }",
            "SELECT WHERE { ?s ?p ?o }",
            "SELECT ?s WHERE { ?s ?p ?o } GROUP BY LIMIT 1",
            "SELECT ?s WHERE { ?s ?p ?o } HAVING LIMIT 1",
            "SELECT ?s WHERE { ?s ?p ?o } ORDER BY LIMIT 1",
            "SELECT ?s WHERE { ?s ?p ?o } LIMIT 99999999999999999999",
            "SELECT ?s WHERE { ?s ?p ?o } OFFSET 99999999999999999999",
            "SELECT ?s WHERE { VALUES (?a ?b) { (1) } }",
            "SELECT ?s WHERE { FILTER(<<( ?v <urn:p> <urn:o> )>> = ?s) }",
            "SELECT ?s WHERE { FILTER(<<( <urn:s> ?v <urn:o> )>> = ?s) }",
            "SELECT ?s WHERE { FILTER(<<( <urn:s> <urn:p> ?v )>> = ?s) }",
            "SELECT ?s WHERE { ?s 123 ?o }",
        )
        for (bad in invalidInputs) {
            val ex = assertThrows(SparqlParseException::class.java, { SparqlParser.parse(bad) }, "Expected failure for: $bad")
            assertTrue(ex.line >= 1)
            assertTrue(ex.column >= 1)
        }
        assertThrows(SparqlParseException::class.java) { SparqlParser.parseSelect("ASK { ?s ?p ?o }") }
        assertThrows(SparqlParseException::class.java) { SparqlParser.parseAsk("SELECT ?s WHERE { ?s ?p ?o }") }
        assertThrows(SparqlParseException::class.java) { SparqlParser.parsePropertyPath("<urn:a> <urn:b>") }

        // Nesting depth guard (> 128)
        val deeplyNested = "SELECT ?s WHERE { FILTER(" + "(".repeat(140) + "?s" + ")".repeat(140) + ") }"
        assertThrows(SparqlParseException::class.java) { SparqlParser.parse(deeplyNested) }
    }

    @Test
    fun `parser covers all property path forms, operators, aggregates, functions, and expressions`() {
        val prefixes = mapOf("ex" to "https://example.org/")
        val path = SparqlParser.parsePropertyPath("(^a | ex:p/ex:q? | (ex:r* / ex:s+) | !ex:x | !(^a | ex:y))", prefixes)
        assertNotNull(path)

        val query = """
            PREFIX ex: <https://example.org/>
            SELECT REDUCED ?s
                   (COUNT(*) AS ?cntAll)
                   (COUNT(DISTINCT ?o) AS ?cntDist)
                   (SUM(?n) AS ?sumN)
                   (AVG(?n) AS ?avgN)
                   (MIN(?n) AS ?minN)
                   (MAX(?n) AS ?maxN)
                   (SAMPLE(?o) AS ?sampleO)
                   (GROUP_CONCAT(DISTINCT ?o; SEPARATOR=", ") AS ?joined)
            FROM <https://example.org/g1>
            FROM NAMED <https://example.org/g2>
            WHERE {
              ?s (^ex:inv / ex:next? / ex:more* / ex:plus+ | !a | !(ex:bad | ^ex:rev)) ?o .
              OPTIONAL { ?s ex:num ?n }
              MINUS { ?s ex:blocked true }
              GRAPH ?g { ?s ex:inGraph ?o }
              SERVICE <https://sparql.example.org/ep> { ?s ex:remote ?o }
              SERVICE SILENT ?ep { ?s ex:optRemote ?o }
              { ?s ex:a ?o } UNION { ?s ex:b ?o }
              { SELECT ?s WHERE { ?s a ex:Item } LIMIT 10 }
              BIND(IF(?n > 0, (+?n * 2 - -?n / 2), 0) AS ?calc)
              FILTER(!BOUND(?x) && EXISTS { ?s ex:ok true } && NOT EXISTS { ?s ex:nope true })
              FILTER(?o IN (1, 2, 3) && ?o NOT IN ("a", "b"))
              FILTER(<https://example.org/fn>(?s) && ex:custom(?o) && NOW() != ?s)
              FILTER BOUND(?s)
              VALUES ?v1 { <https://example.org/a> ex:b UNDEF <<( <urn:s> <urn:p> 1 )>> "lit" }
              VALUES (?k ?v) { (1 "one") (UNDEF 2) }
            }
            GROUP BY ?s (STR(?o) AS ?oStr) (LCASE(?o)) STRLEN(?s)
            HAVING (COUNT(?o) > 1) BOUND(?s)
            ORDER BY ASC(?s) DESC(?cntAll) ?oStr (?cntAll + 1) STRLEN(?s)
            OFFSET 2
            LIMIT 25
            VALUES ?tail { 1 }
        """.trimIndent()

        val ast = SparqlParser.parseSelect(query)
        assertTrue(ast.reduced)
        assertEquals(listOf(Iri("https://example.org/g1")), ast.from)
        assertEquals(listOf(Iri("https://example.org/g2")), ast.fromNamed)
        assertEquals(25, ast.limit)
        assertEquals(2, ast.offset)
        val rendered = SparqlRenderer.render(ast)
        assertTrue(rendered.contains("GROUP_CONCAT"))
        assertTrue(rendered.contains("SERVICE SILENT"))
    }

    @Test
    fun `parser covers ASK, CONSTRUCT shorthand and template with GROUP BY and HAVING, DESCRIBE, collections, blank nodes, and RDF 1_2 reification`() {
        val ask = SparqlParser.parseAsk(
            """
            PREFIX ex: <https://example.org/>
            ASK FROM <urn:g> FROM NAMED <urn:gn> {
              << ?s a ex:Person ~ ?r >> ex:source "doc" ; ; .
              << ?s ex:knows ?o >> .
              ?r2 <${RDF.reifies.value}> <<( ?s ?p ?o )>> .
              ?r3 ex:about <<( ?s a ?t )>> .
              [] ex:empty () ; ex:list (1 2 [ ex:k "v" ]) .
            }
            VALUES ?v { 1 }
            """.trimIndent(),
        )
        assertEquals(listOf(Iri("urn:g")), ask.from)
        assertTrue(SparqlRenderer.render(ask).startsWith("PREFIX"))

        val constructShort = SparqlParser.parse(
            """
            CONSTRUCT WHERE { ?s <urn:p> ?o }
            GROUP BY ?s
            HAVING (COUNT(?o) > 0)
            ORDER BY ?s
            LIMIT 5
            OFFSET 1
            VALUES ?o { 1 }
            """.trimIndent(),
        ) as ConstructQueryAst
        assertEquals(1, constructShort.template.size)
        assertEquals(1, constructShort.groupBy.size)
        assertEquals(1, constructShort.having.size)
        assertEquals(5, constructShort.limit)
        assertEquals(1, constructShort.offset)
        assertTrue(SparqlRenderer.render(constructShort).contains("GROUP BY"))
        assertTrue(SparqlRenderer.render(constructShort).contains("HAVING"))

        val constructFull = SparqlParser.parse(
            """
            PREFIX ex: <https://example.org/>
            CONSTRUCT { ?s a ex:Node ; ex:val ?o . }
            FROM <urn:g1>
            FROM NAMED <urn:g2>
            WHERE { ?s ex:p ?o . }
            GROUP BY ?s (STR(?o) AS ?k)
            HAVING (COUNT(?o) >= 1)
            ORDER BY DESC(?s)
            LIMIT 10
            OFFSET 0
            VALUES ?o { "a" }
            """.trimIndent(),
        ) as ConstructQueryAst
        assertEquals(2, constructFull.template.size)
        assertEquals(1, constructFull.groupByExpressions.size)
        assertEquals(constructFull, constructFull.copy(limit = 10))
        val legacyCopy = constructFull.copy(
            template = constructFull.template,
            version = constructFull.version,
            prefixes = constructFull.prefixes,
            where = constructFull.where,
            from = constructFull.from,
            fromNamed = constructFull.fromNamed,
            orderBy = constructFull.orderBy,
            limit = constructFull.limit,
            offset = constructFull.offset,
        )
        assertEquals(constructFull.template, legacyCopy.template)

        val describeStar = SparqlParser.parse("DESCRIBE * WHERE { ?s ?p ?o } LIMIT 3") as DescribeQueryAst
        assertTrue(describeStar.describeTerms.isEmpty())
        assertNotNull(describeStar.where)

        val describeExplicit = SparqlParser.parse("PREFIX ex: <urn:ex:> DESCRIBE ?s <urn:a> ex:b FROM <urn:g>") as DescribeQueryAst
        assertEquals(3, describeExplicit.describeTerms.size)
        assertTrue(SparqlRenderer.render(describeExplicit).contains("DESCRIBE"))

        // Verify parsed RDF 1.2 directional lang strings and ground triple terms
        val rdf12 = SparqlParser.parseSelect("""SELECT ?s WHERE { ?s <urn:l> "hi"@en--ltr, "سلام"@ar--rtl ; <urn:t> <<( <urn:a> <urn:b> "c" )>> . FILTER(?s = <<( <urn:a> <urn:b> "c" )>>) }""")
        val patterns = (rdf12.where as GroupPatternAst).patterns
        val ltr = (patterns[0] as TriplePatternAst).obj as LangString
        val rtl = (patterns[1] as TriplePatternAst).obj as LangString
        assertEquals(Direction.LTR, ltr.direction)
        assertEquals(Direction.RTL, rtl.direction)
        val ttPat = (patterns[2] as TripleTermObjectPatternAst).tripleTerm
        assertEquals(Iri("urn:a"), ttPat.subject)
        assertEquals(Iri("urn:b"), ttPat.predicate)
        val filterCmp = (patterns[3] as FilterPatternAst).expression as ComparisonExpressionAst
        assertEquals(TripleTerm(com.geoknoesis.kastor.rdf.RdfTriple(Iri("urn:a"), Iri("urn:b"), Literal("c", XSD.string))), (filterCmp.right as TermExpressionAst).term)
    }
}
