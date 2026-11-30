// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.codegen

import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
import com.geoknoesis.kastor.gen.annotations.ValidationMode
import com.geoknoesis.kastor.gen.processor.api.exceptions.InvalidConfigurationException
import com.geoknoesis.kastor.gen.processor.api.model.DslGenerationOptions
import com.geoknoesis.kastor.gen.processor.api.model.InstanceDslRequest
import com.geoknoesis.kastor.gen.processor.api.model.JsonLdContext
import com.geoknoesis.kastor.gen.processor.api.model.OntologyModel
import com.geoknoesis.kastor.gen.processor.internal.codegen.InstanceDslGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.InterfaceGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.OntologyWrapperGenerator
import com.geoknoesis.kastor.gen.processor.internal.parsers.ShaclParser
import com.geoknoesis.kastor.gen.processor.testing.KotlinSourceCompiler
import com.geoknoesis.kastor.gen.processor.testing.RecordingLogger
import com.squareup.kotlinpoet.FileSpec
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * End-to-end compile+run verification for SHACL Core embedded validation and structured DSL validation:
 * - `sh:qualifiedValueShape` + `sh:qualifiedMinCount` / `sh:qualifiedMaxCount` / `sh:qualifiedValueShapesDisjoint`
 * - `sh:uniqueLang`, `sh:languageIn`
 * - `sh:closed` / `sh:ignoredProperties`
 * - `sh:node`, `sh:and`, `sh:or`, `sh:not`, `sh:xone` (property-level and node-level)
 * - Property-pair comparisons (`sh:equals`, `sh:disjoint`, `sh:lessThan`, `sh:lessThanOrEquals`)
 * - Loud warning / strict fail-fast for unrepresentable SHACL constructs (`sh:sparql`)
 * - Structured `ShaclViolation`s and `sh:datatype` / `sh:nodeKind` checks in DSL `validate()`
 */
class ShaclCoreEmbeddedValidationTest {

    private val emptyContext = JsonLdContext(prefixes = emptyMap(), typeMappings = emptyMap(), propertyMappings = emptyMap())

    @Test
    fun `embedded validation enforces qualified shapes, language, closed, logical, node, and pair constraints`() {
        val shacl = """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            @prefix ex: <https://example.test/> .

            ex:AddressShape a sh:NodeShape ; sh:targetClass ex:Address ;
                sh:property [ sh:path ex:city ; sh:name "city" ; sh:datatype xsd:string ; sh:minCount 1 ; sh:maxCount 1 ] .

            ex:HandShape a sh:NodeShape ; sh:targetClass ex:Hand ;
                sh:property [
                    sh:path ex:digit ; sh:name "digit" ;
                    sh:qualifiedValueShape [ sh:class ex:Thumb ] ;
                    sh:qualifiedValueShapesDisjoint true ;
                    sh:qualifiedMinCount 1 ; sh:qualifiedMaxCount 1 ;
                ] ;
                sh:property [
                    sh:path ex:digit ; sh:name "digit" ;
                    sh:qualifiedValueShape [ sh:class ex:Finger ] ;
                    sh:qualifiedValueShapesDisjoint true ;
                    sh:qualifiedMinCount 4 ; sh:qualifiedMaxCount 4 ;
                ] .

            ex:RecordShape a sh:NodeShape ; sh:targetClass ex:Record ;
                sh:closed true ;
                sh:ignoredProperties ( rdf:type ) ;
                sh:not [ sh:property [ sh:path ex:status ; sh:datatype xsd:string ; sh:hasValue "BANNED" ] ] ;
                sh:property [ sh:path ex:label ; sh:name "label" ; sh:uniqueLang true ; sh:languageIn ( "en" "fr" ) ] ;
                sh:property [ sh:path ex:status ; sh:name "status" ; sh:datatype xsd:string ; sh:maxCount 1 ] ;
                sh:property [ sh:path ex:address ; sh:name "address" ; sh:node ex:AddressShape ; sh:maxCount 1 ] ;
                sh:property [ sh:path ex:start ; sh:name "start" ; sh:datatype xsd:integer ; sh:maxCount 1 ;
                    sh:lessThan ex:end ; sh:lessThanOrEquals ex:limit ] ;
                sh:property [ sh:path ex:end ; sh:name "end" ; sh:datatype xsd:integer ; sh:maxCount 1 ] ;
                sh:property [ sh:path ex:limit ; sh:name "limit" ; sh:datatype xsd:integer ; sh:maxCount 1 ] ;
                sh:property [ sh:path ex:code ; sh:name "code" ; sh:datatype xsd:string ; sh:maxCount 1 ;
                    sh:equals ex:codeCopy ; sh:disjoint ex:blockedCode ] ;
                sh:property [ sh:path ex:codeCopy ; sh:name "codeCopy" ; sh:datatype xsd:string ; sh:maxCount 1 ] ;
                sh:property [ sh:path ex:blockedCode ; sh:name "blockedCode" ; sh:datatype xsd:string ; sh:maxCount 1 ] ;
                sh:property [ sh:path ex:token ; sh:name "token" ;
                    sh:and ( [ sh:datatype xsd:string ; sh:minLength 3 ] [ sh:pattern "^[A-Z]+$" ] ) ] ;
                sh:property [ sh:path ex:contact ; sh:name "contact" ;
                    sh:or ( [ sh:datatype xsd:string ] [ sh:nodeKind sh:IRI ] ) ] ;
                sh:property [ sh:path ex:choice ; sh:name "choice" ;
                    sh:xone ( [ sh:datatype xsd:integer ; sh:maxInclusive 10 ] [ sh:datatype xsd:integer ; sh:minInclusive 10 ] ) ] ;
                sh:property [ sh:path ex:forbid ; sh:name "forbid" ; sh:datatype xsd:string ;
                    sh:not [ sh:hasValue "secret" ] ] .
        """.trimIndent()

        val logger = RecordingLogger()
        val shapes = ShaclParser(logger).parseShaclContent(shacl)
        val model = OntologyModel(shapes, emptyContext)
        val pkg = "gen.shaclcore"
        val files = mutableListOf<FileSpec>()
        files += InterfaceGenerator(logger, ValidationAnnotations.NONE).generateInterfaces(model, pkg).values
        files += OntologyWrapperGenerator(logger, ValidationMode.EMBEDDED).generateWrappers(model, pkg).values

        val probe = """
            package gen.shaclcore

            import com.geoknoesis.kastor.gen.runtime.*
            import com.geoknoesis.kastor.rdf.*
            import com.geoknoesis.kastor.rdf.provider.MemoryGraph
            import com.geoknoesis.kastor.rdf.vocab.RDF
            import com.geoknoesis.kastor.rdf.vocab.XSD

            private fun p(local: String) = Iri("https://example.test/" + local)

            private fun constraints(r: ValidationResult): String = when (r) {
                ValidationResult.Ok -> "ok"
                is ValidationResult.Violations -> r.items
                    .map { it.constraintIri.value.substringAfter('#') + ":" + (it.path?.value?.substringAfterLast('/') ?: "node") }
                    .sorted().joinToString(",")
            }

            fun probeHand(): String {
                val g = MemoryGraph()
                val good = Iri("urn:handGood")
                val t = Iri("urn:thumb"); g.addTriple(RdfTriple(t, RDF.type, p("Thumb")))
                g.addTriple(RdfTriple(good, p("digit"), t))
                for (i in 1..4) {
                    val f = Iri("urn:f" + i); g.addTriple(RdfTriple(f, RDF.type, p("Finger")))
                    g.addTriple(RdfTriple(good, p("digit"), f))
                }
                val okRes = constraints((OntoMapper.materialize(RdfRef(good, g), Hand::class.java) as HandWrapper).validate())

                // A digit typed as BOTH Thumb and Finger fails disjointness for both qualified shapes!
                val bad = Iri("urn:handBad")
                val hybrid = Iri("urn:hybrid")
                g.addTriple(RdfTriple(hybrid, RDF.type, p("Thumb")))
                g.addTriple(RdfTriple(hybrid, RDF.type, p("Finger")))
                g.addTriple(RdfTriple(bad, p("digit"), hybrid))
                val badRes = constraints((OntoMapper.materialize(RdfRef(bad, g), Hand::class.java) as HandWrapper).validate())
                return okRes + "|" + badRes
            }

            fun probeRecord(): String {
                val g = MemoryGraph()
                val good = Iri("urn:recGood")
                val addrOk = Iri("urn:addrOk")
                g.addTriple(RdfTriple(addrOk, p("city"), Literal("Montreal")))
                g.addTriple(RdfTriple(good, RDF.type, p("Record")))
                g.addTriple(RdfTriple(good, p("label"), LangString("Hello", "en-CA")))
                g.addTriple(RdfTriple(good, p("label"), LangString("Bonjour", "fr")))
                g.addTriple(RdfTriple(good, p("status"), Literal("ACTIVE")))
                g.addTriple(RdfTriple(good, p("address"), addrOk))
                g.addTriple(RdfTriple(good, p("start"), TypedLiteral("5", XSD.integer)))
                g.addTriple(RdfTriple(good, p("end"), TypedLiteral("10", XSD.integer)))
                g.addTriple(RdfTriple(good, p("limit"), TypedLiteral("5", XSD.integer)))
                g.addTriple(RdfTriple(good, p("code"), Literal("C1")))
                g.addTriple(RdfTriple(good, p("codeCopy"), Literal("C1")))
                g.addTriple(RdfTriple(good, p("blockedCode"), Literal("C2")))
                g.addTriple(RdfTriple(good, p("token"), Literal("ABC")))
                g.addTriple(RdfTriple(good, p("contact"), Iri("mailto:a@b.test")))
                g.addTriple(RdfTriple(good, p("choice"), TypedLiteral("5", XSD.integer)))
                g.addTriple(RdfTriple(good, p("forbid"), Literal("public")))
                val okRes = constraints((OntoMapper.materialize(RdfRef(good, g), RecordType::class.java) as RecordTypeWrapper).validate())

                val bad = Iri("urn:recBad")
                val addrBad = Iri("urn:addrBad") // missing ex:city
                g.addTriple(RdfTriple(bad, p("extraUndef"), Literal("boom"))) // sh:closed
                g.addTriple(RdfTriple(bad, p("status"), Literal("BANNED"))) // node-level sh:not
                g.addTriple(RdfTriple(bad, p("label"), LangString("Hi", "en")))
                g.addTriple(RdfTriple(bad, p("label"), LangString("Hey", "EN"))) // sh:uniqueLang
                g.addTriple(RdfTriple(bad, p("label"), LangString("Hola", "es"))) // sh:languageIn
                g.addTriple(RdfTriple(bad, p("address"), addrBad)) // sh:node
                g.addTriple(RdfTriple(bad, p("start"), TypedLiteral("10", XSD.integer)))
                g.addTriple(RdfTriple(bad, p("end"), TypedLiteral("10", XSD.integer))) // sh:lessThan fails on equal
                g.addTriple(RdfTriple(bad, p("limit"), TypedLiteral("9", XSD.integer))) // sh:lessThanOrEquals fails on 10 > 9
                g.addTriple(RdfTriple(bad, p("code"), Literal("X")))
                g.addTriple(RdfTriple(bad, p("codeCopy"), Literal("Y"))) // sh:equals fails
                g.addTriple(RdfTriple(bad, p("blockedCode"), Literal("X"))) // sh:disjoint fails
                g.addTriple(RdfTriple(bad, p("token"), Literal("ab"))) // sh:and fails
                g.addTriple(RdfTriple(bad, p("contact"), BlankNode("b1"))) // sh:or fails
                g.addTriple(RdfTriple(bad, p("choice"), TypedLiteral("10", XSD.integer))) // sh:xone matches BOTH (count=2)
                g.addTriple(RdfTriple(bad, p("forbid"), Literal("secret"))) // sh:not fails
                val badRes = constraints((OntoMapper.materialize(RdfRef(bad, g), RecordType::class.java) as RecordTypeWrapper).validate())
                return okRes + "|" + badRes
            }
        """.trimIndent()

        val compiled = KotlinSourceCompiler.compile(files, mapOf("gen/shaclcore/Probe.kt" to probe))
        compiled.assertOk()
        val loader = compiled.classLoader()
        val probeClass = loader.loadClass("gen.shaclcore.ProbeKt")

        assertEquals(
            "ok|qualifiedMinCount:digit,qualifiedMinCount:digit",
            probeClass.getMethod("probeHand").invoke(null),
        )
        assertEquals(
            "ok|" + listOf(
                "and:token",
                "closed:extraUndef",
                "disjoint:code",
                "equals:code",
                "equals:code",
                "languageIn:label",
                "lessThan:start",
                "lessThanOrEquals:start",
                "node:address",
                "not:forbid",
                "not:node",
                "or:contact",
                "uniqueLang:label",
                "xone:choice",
            ).sorted().joinToString(","),
            probeClass.getMethod("probeRecord").invoke(null),
        )
    }

    @Test
    fun `unsupported SHACL constructs emit loud warning and can fail fast in strict mode`() {
        val shacl = """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            @prefix ex: <https://example.test/> .
            ex:SparqlShape a sh:NodeShape ; sh:targetClass ex:SparqlItem ;
                sh:sparql [ sh:select "SELECT ${'$'}this WHERE { }" ] ;
                sh:property [ sh:path ex:name ; sh:datatype xsd:string ; sh:maxCount 1 ] .
        """.trimIndent()
        val logger = RecordingLogger()
        val model = OntologyModel(ShaclParser(logger).parseShaclContent(shacl), emptyContext)
        OntologyWrapperGenerator(logger, ValidationMode.EMBEDDED).generateWrappers(model, "gen.warn")
        assertTrue(logger.warnings.any { "sh:sparql" in it && "ValidationMode.EXTERNAL" in it }, logger.warnings.toString())

        assertFailsWith<InvalidConfigurationException> {
            OntologyWrapperGenerator(RecordingLogger(), ValidationMode.EMBEDDED, strictEmbeddedValidation = true)
                .generateWrappers(model, "gen.strict")
        }
    }

    @Test
    fun `DSL validate populates structured ShaclViolations and enforces sh datatype and sh nodeKind`() {
        val shacl = """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            @prefix ex: <https://example.test/> .
            ex:ItemShape a sh:NodeShape ; sh:targetClass ex:Item ;
                sh:property [ sh:path ex:count ; sh:name "count" ; sh:datatype xsd:integer ; sh:minCount 1 ; sh:maxCount 1 ] ;
                sh:property [ sh:path ex:homepage ; sh:name "homepage" ; sh:nodeKind sh:IRI ; sh:maxCount 1 ] .
        """.trimIndent()
        val logger = RecordingLogger()
        val model = OntologyModel(ShaclParser(logger).parseShaclContent(shacl), emptyContext)
        val dslFile = InstanceDslGenerator(logger).generate(
            InstanceDslRequest("items", model, "gen.dslstruct", DslGenerationOptions()),
        )
        val probe = """
            package gen.dslstruct

            import com.geoknoesis.kastor.gen.runtime.ValidationException
            import com.geoknoesis.kastor.rdf.*
            import com.geoknoesis.kastor.rdf.provider.MemoryGraph

            fun probe(): String {
                val g = MemoryGraph()
                val n = Iri("urn:bad")
                g.addTriple(RdfTriple(n, Iri("https://example.test/count"), Literal("not-an-int")))
                g.addTriple(RdfTriple(n, Iri("https://example.test/homepage"), Literal("not-an-iri")))
                return try {
                    ItemBuilder(n, g).validate()
                    "ok"
                } catch (e: ValidationException) {
                    e.violations.map {
                        it.constraintIri.value.substringAfter('#') + ":" + it.path!!.value.substringAfterLast('/')
                    }.sorted().joinToString(",")
                }
            }
        """.trimIndent()
        val compiled = KotlinSourceCompiler.compile(listOf(dslFile), mapOf("gen/dslstruct/Probe.kt" to probe))
        compiled.assertOk()
        assertEquals(
            "datatype:count,nodeKind:homepage",
            compiled.classLoader().loadClass("gen.dslstruct.ProbeKt").getMethod("probe").invoke(null),
        )
    }
}
