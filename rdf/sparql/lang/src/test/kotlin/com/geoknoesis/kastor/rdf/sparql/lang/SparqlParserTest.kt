// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Var
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

internal class SparqlParserTest {

    @Test
    fun `parses complex CK26 style SELECT with OPTIONAL, FILTER NOT EXISTS, blank node, property path, and ORDER BY`() {
        val sparql = """
            PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
            PREFIX pv: <http://ld.company.org/prod-vocab/>

            SELECT DISTINCT ?empl ?name ?email ?phone
            WHERE {
              ?emplClass rdfs:subClassOf* pv:Employee .
              ?empl a ?emplClass ;
                  pv:name ?name ;
                  pv:email ?email .
              OPTIONAL { ?empl pv:phone ?phone }
              FILTER NOT EXISTS { [] pv:hasManager ?empl . }
            }
            ORDER BY ASC(?name)
            LIMIT 100
            OFFSET 5
        """.trimIndent()

        val query = assertIs<SelectQueryAst>(SparqlParser.parse(sparql))
        assertTrue(query.distinct)
        assertEquals(4, query.selectItems.size)
        assertEquals(100, query.limit)
        assertEquals(5, query.offset)
        assertEquals(1, query.orderBy.size)
        assertEquals(OrderDirection.ASC, query.orderBy.first().direction)

        val group = assertIs<GroupPatternAst>(query.where)
        assertTrue(group.patterns.any { it is PropertyPathPatternAst })
        assertTrue(group.patterns.any { it is OptionalPatternAst })
        assertTrue(group.patterns.any { it is FilterPatternAst && it.expression is ExistsExpressionAst && it.expression.negated })
    }

    @Test
    fun `parses subqueries, aggregates, arithmetic expressions, GROUP BY, HAVING, BIND, and VALUES`() {
        val sparql = """
            PREFIX xsd: <http://www.w3.org/2001/XMLSchema#>
            PREFIX pv: <http://ld.company.org/prod-vocab/>

            SELECT ?bom (ROUND(AVG(?spst / ?sq) * 100) / 100 AS ?avgUnitCost)
            WHERE {
              VALUES ?cur { "EUR" }
              {
                SELECT ?bom (SUM(?partSubTotal) AS ?spst) (SUM(xsd:int(?quant)) AS ?sq)
                WHERE {
                  ?bom a pv:BillOfMaterial ;
                    pv:hasBomPart ?part .
                  ?part pv:quantity ?quant .
                  ?part pv:hasPart/pv:price/pv:amount ?amount .
                  ?part pv:hasPart/pv:price/pv:currency ?cur .
                  BIND(xsd:int(?quant) * ?amount AS ?partSubTotal)
                }
                GROUP BY ?bom
                HAVING (SUM(xsd:int(?quant)) > 0)
              }
            }
            GROUP BY ?bom
            ORDER BY DESC(?avgUnitCost)
            LIMIT 1
        """.trimIndent()

        val query = assertIs<SelectQueryAst>(SparqlParser.parse(sparql))
        assertEquals(2, query.selectItems.size)
        val aliased = assertIs<AliasedSelectItemAst>(query.selectItems[1])
        assertEquals("avgUnitCost", aliased.alias)
        assertEquals(listOf(Var("bom")), query.groupBy)
        assertEquals(1, query.limit)

        val group = assertIs<GroupPatternAst>(query.where)
        assertTrue(group.patterns.any { it is ValuesPatternAst })
        val sub = assertIs<SubSelectPatternAst>(group.patterns.first { it is SubSelectPatternAst })
        assertEquals(3, sub.query.selectItems.size)
        assertEquals(1, sub.query.having.size)
    }

    @Test
    fun `parses ASK, CONSTRUCT, DESCRIBE, UNION, MINUS, SERVICE, GRAPH, and GROUP_CONCAT`() {
        val ask = assertIs<AskQueryAst>(
            SparqlParser.parse("PREFIX ex: <http://example.org/> ASK { ex:a ex:p ex:b . }"),
        )
        assertNotNull(ask.where)

        val construct = assertIs<ConstructQueryAst>(
            SparqlParser.parse("PREFIX ex: <http://example.org/> CONSTRUCT { ?s ex:label ?n } WHERE { ?s ex:name ?n }"),
        )
        assertEquals(1, construct.template.size)

        val describe = assertIs<DescribeQueryAst>(
            SparqlParser.parse("PREFIX ex: <http://example.org/> DESCRIBE ex:alice ?x WHERE { ex:alice ex:knows ?x }"),
        )
        assertEquals(2, describe.describeTerms.size)

        val unionMinusService = assertIs<SelectQueryAst>(
            SparqlParser.parse(
                """
                PREFIX ex: <http://example.org/>
                SELECT ?x (GROUP_CONCAT(DISTINCT ?n; SEPARATOR=", ") AS ?names)
                WHERE {
                  { ?x ex:p ?n } UNION { GRAPH ex:g1 { ?x ex:q ?n } }
                  MINUS { ?x ex:excluded true }
                  SERVICE SILENT <http://remote.example/sparql> { ?x ex:r ?y }
                  FILTER (?n IN ("a", "b") && !CONTAINS(LCASE(STR(?n)), "z"))
                }
                GROUP BY ?x
                """.trimIndent(),
            ),
        )
        val aggItem = assertIs<AliasedSelectItemAst>(unionMinusService.selectItems[1])
        val agg = assertIs<AggregateExpressionAst>(aggItem.expression)
        assertEquals(AggregateFunction.GROUP_CONCAT, agg.function)
        assertEquals(", ", agg.separator)
        assertTrue(agg.distinct)

        val group = assertIs<GroupPatternAst>(unionMinusService.where)
        assertTrue(group.patterns.any { it is UnionPatternAst })
        assertTrue(group.patterns.any { it is MinusPatternAst })
        val svc = assertIs<ServicePatternAst>(group.patterns.first { it is ServicePatternAst })
        assertTrue(svc.silent)
        assertEquals(Iri("http://remote.example/sparql"), svc.endpoint)
    }

    @Test
    fun `reports exact line and column on syntax errors and undeclared prefixes`() {
        val missingBrace = assertFailsWith<SparqlParseException> {
            SparqlParser.parse("PREFIX ex: <http://example.org/>\nSELECT ?x WHERE {\n  ?x ex:name ?n")
        }
        assertEquals(3, missingBrace.line)
        assertTrue(missingBrace.message!!.contains("Expected '}'"), missingBrace.message)

        val badPrefix = assertFailsWith<SparqlParseException> {
            SparqlParser.parse("SELECT ?x WHERE { ?x unknown:p ?y }")
        }
        assertEquals(1, badPrefix.line)
        assertTrue(badPrefix.message!!.contains("Undeclared prefix 'unknown:'"), badPrefix.message)
    }

    @Test
    fun `parses and renders CONSTRUCT with GROUP BY and HAVING plus standalone property paths`() {
        val sparql = """
            PREFIX ex: <http://example.org/>
            CONSTRUCT { ?s ex:seen true }
            WHERE { ?s ex:p ?o }
            GROUP BY ?s
            HAVING (COUNT(?o) > 1)
            ORDER BY ?s
            LIMIT 10
        """.trimIndent()
        val construct = assertIs<ConstructQueryAst>(SparqlParser.parse(sparql))
        assertEquals(listOf(Var("s")), construct.groupBy)
        assertEquals(1, construct.having.size)
        assertEquals(10, construct.limit)
        val rendered = SparqlRenderer.render(construct)
        assertTrue(rendered.contains("GROUP BY ?s"), rendered)
        assertTrue(rendered.contains("HAVING"), rendered)
        assertEquals(construct, SparqlParser.parse(rendered))

        val seq = assertIs<SequencePathAst>(SparqlParser.parsePropertyPath("<urn:a>/<urn:b>"))
        assertEquals(BasicPathAst(Iri("urn:a")), seq.left)
        assertEquals(BasicPathAst(Iri("urn:b")), seq.right)

        val inv = assertIs<InversePathAst>(SparqlParser.parsePropertyPath("^ex:p", mapOf("ex" to "http://example.org/")))
        assertEquals(BasicPathAst(Iri("http://example.org/p")), inv.path)

        val alt = assertIs<AlternativePathAst>(SparqlParser.parsePropertyPath("<urn:a>|<urn:b>"))
        assertEquals(BasicPathAst(Iri("urn:a")), alt.left)
        assertEquals(BasicPathAst(Iri("urn:b")), alt.right)

        assertFailsWith<SparqlParseException> {
            SparqlParser.parsePropertyPath("<urn:a> trailing")
        }
    }
}
