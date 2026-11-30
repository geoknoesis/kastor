// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl.dsl

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.Var
import com.geoknoesis.kastor.rdf.sparql.lang.AskBuilder
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.SHACL
import com.geoknoesis.kastor.rdf.vocab.XSD
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.BigInteger

class ShaclDslCoverageTest {

    private val ex = "http://example.org/"
    private fun iri(local: String) = Iri(ex + local)

    @Test
    fun `Rdf shacl covers nodeShape targets, logical combinators, closed, sparql, and propertyShape constraints`() {
        val shapes = Rdf.shacl {
            prefix("ex", ex)
            prefixes { put("org", "http://org.example/") }

            nodeShape("ex:PersonShape") {
                targetClass(iri("Person"))
                targetClass("ex:Agent")
                targetNode(iri("alice"))
                targetNode("ex:bob")
                targetObjectsOf(iri("knows"))
                targetObjectsOf("ex:likes")
                targetSubjectsOf(iri("name"))
                targetSubjectsOf("ex:age")
                targetWhere { property("ex:active") { hasValue(true.toString()) } }
                targetWhere(iri("ActiveTarget"))
                targetWhere("ex:OtherTarget")
                shape(iri("BaseShape"))
                shape("ex:ExtraShape")
                closed(true)
                ignoredProperties(listOf(RDF.type))
                ignoredProperties("ex:meta")
                deactivated(false)
                node(iri("NestedRef"))
                node("ex:NestedStrRef")
                node { message("nested") }
                and { property("ex:a") { minCount = 1 } }
                and(listOf(iri("S1"), iri("S2")))
                and("ex:S1", "ex:S2")
                andShapes { shape(iri("S1")); shape("ex:S2"); shape { message("inline") } }
                or { property("ex:b") { minCount = 1 } }
                or(listOf(iri("S1")))
                or("ex:S1")
                orShapes { shape("ex:S1"); shape("ex:S2") }
                xone { property("ex:c") { minCount = 1 } }
                xone(listOf(iri("S1")))
                xone("ex:S1")
                xoneShapes { shape("ex:S1") }
                not { property("ex:banned") { minCount = 1 } }
                not(iri("BannedShape"))
                not("ex:BannedShape2")
                message("Invalid person")
                message("Personne invalide", "fr")
                severity(Severity.Warning)

                sparql(
                    configureQuery = {
                        variable(Var("this"))
                        where { triple(Var("this"), iri("flag"), Var("v")) }
                    },
                    configureConstraint = {
                        prefixes { put("ex", ex) }
                        prefixes { }
                        parameter(iri("param1"))
                        parameter("ex:param2")
                        labelTemplate("Check {?this}")
                        labelTemplate("Verifier {?this}", "fr")
                        message("SPARQL failure")
                        message("Echec SPARQL", "fr")
                        severity(Severity.Info)
                        deactivated(false)
                    },
                )

                property("ex:score") {
                    path("ex:score")
                    minCount = 1
                    maxCount = 3
                    assertEquals(1, minCount)
                    assertEquals(3, maxCount)
                    datatype("ex:CustomType")
                    datatype = XSD.decimal
                    assertEquals(XSD.decimal, datatype)
                    `class` = iri("Score")
                    assertEquals(iri("Score"), `class`)
                    `class`("ex:Metric")
                    nodeKind = NodeKind.Literal
                    assertEquals(NodeKind.Literal, nodeKind)
                    minLength = 1
                    maxLength = 10
                    pattern = "^[0-9]+$"
                    flags = "i"
                    assertEquals(1, minLength)
                    assertEquals(10, maxLength)
                    assertEquals("^[0-9]+$", pattern)
                    assertEquals("i", flags)
                    languageIn = listOf("en", "fr")
                    assertEquals(listOf("en", "fr"), languageIn)
                    uniqueLang = true
                    assertEquals(true, uniqueLang)
                    singleLine = true
                    assertEquals(true, singleLine)

                    minInclusive = 0
                    minInclusive = BigInteger.ONE
                    minInclusive = BigDecimal("1.5")
                    minInclusive = 1.5
                    minInclusive = 1.5f
                    assertNotNull(minInclusive)
                    maxInclusive = 100L
                    minExclusive = 0.toShort()
                    maxExclusive = 99.toByte()
                    assertNotNull(maxInclusive)
                    assertNotNull(minExclusive)
                    assertNotNull(maxExclusive)
                    minInclusive(Literal("2020-01-01", XSD.date))
                    maxInclusive(Literal("2030-01-01", XSD.date))
                    minExclusive(Literal("2019-12-31", XSD.date))
                    maxExclusive(Literal("2030-01-02", XSD.date))
                    assertNull(minInclusive)

                    hasValue = iri("v0")
                    assertEquals(iri("v0"), hasValue)
                    hasValue("str")
                    hasValue(42)
                    hasValue(3.14)
                    hasValue(iri("v1"))
                    `in`("a", "b")
                    `in`(1, 2)
                    `in`(1.0, 2.0)
                    `in`(listOf(iri("x"), iri("y")))
                    assertEquals(2, `in`?.size)

                    equals(iri("p1"))
                    equals("ex:p2")
                    disjoint(iri("p3"))
                    disjoint("ex:p4")
                    lessThan(iri("p5"))
                    lessThan("ex:p6")
                    lessThanOrEquals(iri("p7"))
                    lessThanOrEquals("ex:p8")

                    qualifiedValueShape { property("ex:q") { minCount = 1 } }
                    qualifiedValueShape(iri("QShape"))
                    qualifiedValueShape("ex:QShape2")
                    qualifiedMinCount = 1
                    qualifiedMaxCount = 2
                    qualifiedValueShapesDisjoint = true
                    assertEquals(1, qualifiedMinCount)
                    assertEquals(2, qualifiedMaxCount)
                    assertEquals(true, qualifiedValueShapesDisjoint)

                    node(iri("N1"))
                    node("ex:N2")
                    node { message("prop-node") }
                    name("Score")
                    name("Note", "fr")
                    description("Numeric score")
                    description("Note numerique", "fr")
                    order(1)
                    group(iri("ScoreGroup"))
                    group("ex:ScoreGroup2")
                    message("Bad score")
                    message("Mauvaise note", "fr")
                    severity(Severity.Violation)
                    deactivated(false)

                    reifierShape(iri("R1"))
                    reifierShape("ex:R2")
                    reifierShape { property("ex:source") { minCount = 1 } }
                    reificationRequired = true
                    assertEquals(true, reificationRequired)
                    sparql(
                        configureQuery = {
                            variable(Var("this"))
                            where { triple(Var("this"), iri("score"), Var("s")) }
                        },
                    )
                }

                property(iri("dirLabel")) {
                    directionalLangString()
                    assertEquals(RDF.dirLangString, datatype)
                }

                property(sequence(iri("parent"), iri("name"))) {
                    path(inverse(iri("child")))
                    assertNotNull(propertyPath)
                    assertNull(path)
                }
            }

            propertyShape("ex:StandaloneProp") {
                path = iri("standalone")
                minCount = 1
            }
        }

        assertTrue(shapes.hasTriple(RdfTriple(iri("PersonShape"), RDF.type, SHACL.NodeShape)))
        assertTrue(shapes.hasTriple(RdfTriple(iri("StandaloneProp"), RDF.type, SHACL.PropertyShape)))
        assertTrue(shapes.hasTriple(RdfTriple(iri("PersonShape"), SHACL.closed, Literal("true", XSD.boolean))))
        assertEquals(6, NodeKind.values().size)
        assertEquals(3, Severity.values().size)
    }

    @Test
    fun `ShaclDsl rejects non-SELECT SPARQL constraints and unsupported Number bounds`() {
        val askAst = AskBuilder().apply {
            where { triple(Var("s"), Var("p"), Var("o")) }
        }.build()
        assertThrows(IllegalArgumentException::class.java) {
            shacl { nodeShape("http://example.org/S") { sparql(askAst) } }
        }
        val weirdNumber = object : Number() {
            override fun toByte(): Byte = 0
            override fun toDouble(): Double = 0.0
            override fun toFloat(): Float = 0f
            override fun toInt(): Int = 0
            override fun toLong(): Long = 0L
            override fun toShort(): Short = 0
        }
        assertThrows(IllegalArgumentException::class.java) {
            shacl {
                nodeShape("http://example.org/S") {
                    property(iri("p")) { minInclusive = weirdNumber }
                }
            }
        }
    }
}
