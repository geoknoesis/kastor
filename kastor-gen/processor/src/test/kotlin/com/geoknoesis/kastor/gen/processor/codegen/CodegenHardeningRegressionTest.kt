// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.codegen

import com.geoknoesis.kastor.gen.annotations.NestedMode
import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
import com.geoknoesis.kastor.gen.annotations.ValidationMode
import com.geoknoesis.kastor.gen.processor.api.model.DslGenerationOptions
import com.geoknoesis.kastor.gen.processor.api.model.InstanceDslRequest
import com.geoknoesis.kastor.gen.processor.api.model.JsonLdContext
import com.geoknoesis.kastor.gen.processor.api.model.OntologyModel
import com.geoknoesis.kastor.gen.processor.api.model.ShaclInValue
import com.geoknoesis.kastor.gen.processor.api.model.ShaclProperty
import com.geoknoesis.kastor.gen.processor.api.model.ShaclShape
import com.geoknoesis.kastor.gen.processor.internal.codegen.DataClassFactoryGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.DataClassGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.DataClassWriterGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.InstanceDslGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.InterfaceGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.OntologyWrapperGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.enums.EnumGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.enums.ShaclEnumExtractor
import com.geoknoesis.kastor.gen.processor.internal.parsers.ShaclParser
import com.geoknoesis.kastor.gen.processor.internal.utils.NamingUtils
import com.geoknoesis.kastor.gen.processor.testing.EX
import com.geoknoesis.kastor.gen.processor.testing.KotlinSourceCompiler
import com.geoknoesis.kastor.gen.processor.testing.RecordingLogger
import com.geoknoesis.kastor.gen.processor.testing.XSD_NS
import com.geoknoesis.kastor.gen.processor.testing.prop
import com.geoknoesis.kastor.rdf.Direction
import com.squareup.kotlinpoet.FileSpec
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Regression suite compiling and executing generated code for audited codegen, validation and DSL fixes:
 * - P1-GEN-8: embedded validation enforces `sh:hasValue` and fails numeric bounds on non-numeric values;
 * - P1-GEN-9: `sh:deactivated` node and property shapes drop DSL constraints and required checks;
 * - P1-GEN-10: shapes and enums named like RDF/runtime types (`Iri`, `ValidationResult`, `MemoryGraph`, ...) compile;
 * - P2-GEN-11: strict FQN validation on `externalValidatorClass` and file comment sanitization;
 * - P2-GEN-12: subtype constraints flow to `DataClassGenerator` Bean Validation and `componentN` names are reserved;
 * - P2-GEN-13: `DataClassWriterGenerator.replaceInGraph` skips `rdf:type` in `mergeRecord` fields;
 * - P2-GEN-15: RDF 1.2 base direction in `sh:in` is preserved end-to-end;
 * - P2-GEN-20: `IriStrategy` immediate validation, `BlankNode`/`BlankNodeOrIRI` setters, and deduplicated `instances()`.
 */
class CodegenHardeningRegressionTest {

    private val sh = "http://www.w3.org/ns/shacl#"
    private val emptyContext = JsonLdContext(prefixes = emptyMap(), typeMappings = emptyMap(), propertyMappings = emptyMap())

    @Test
    fun `embedded validation enforces sh hasValue and fails numeric bounds on non-numeric values`() {
        val shacl = """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            @prefix ex: <https://example.test/> .
            ex:AuditShape a sh:NodeShape ; sh:targetClass ex:Audit ;
                sh:property [ sh:path ex:marker ; sh:name "marker" ; sh:nodeKind sh:IRIOrLiteral ;
                    sh:hasValue ex:Verified, "ok"@en, "salam"@ar--rtl, "01"^^xsd:integer ] ;
                sh:property [ sh:path ex:rank ; sh:name "rank" ; sh:nodeKind sh:IRI ; sh:minInclusive 1 ] ;
                sh:property [ sh:path ex:score ; sh:name "score" ; sh:nodeKind sh:IRIOrLiteral ;
                    sh:minInclusive 0 ; sh:maxInclusive 10 ] .
        """.trimIndent()
        val logger = RecordingLogger()
        val legacyShape = ShaclShape(
            EX + "LegacyShape",
            EX + "Legacy",
            listOf(prop("tag", datatype = "${XSD_NS}string").copy(hasValue = "required-tag")),
        )
        val model = OntologyModel(ShaclParser(logger).parseShaclContent(shacl) + legacyShape, emptyContext)
        val files = InterfaceGenerator(logger, ValidationAnnotations.NONE).generateInterfaces(model, "gen.p1gen8").values +
            OntologyWrapperGenerator(logger, ValidationMode.EMBEDDED).generateWrappers(model, "gen.p1gen8").values
        val probe = """
            package gen.p1gen8

            import com.geoknoesis.kastor.gen.runtime.*
            import com.geoknoesis.kastor.rdf.*
            import com.geoknoesis.kastor.rdf.provider.MemoryGraph
            import com.geoknoesis.kastor.rdf.vocab.XSD

            private fun p(local: String) = Iri("https://example.test/" + local)

            private fun format(r: ValidationResult): String = when (r) {
                ValidationResult.Ok -> "ok"
                is ValidationResult.Violations -> r.items
                    .map { it.constraintIri.value.substringAfter('#') + ":" + it.path!!.value.substringAfterLast('/') }
                    .sorted().joinToString(",")
            }

            fun probe(): String {
                val g1 = MemoryGraph()
                val good = Iri("urn:good")
                g1.addTriple(RdfTriple(good, p("marker"), p("Verified")))
                g1.addTriple(RdfTriple(good, p("marker"), LangString("ok", "en")))
                g1.addTriple(RdfTriple(good, p("marker"), LangString("salam", "ar", Direction.RTL)))
                g1.addTriple(RdfTriple(good, p("marker"), TypedLiteral("01", XSD.integer)))
                g1.addTriple(RdfTriple(good, p("score"), TypedLiteral("5", XSD.integer)))
                val goodRes = format((OntoMapper.materialize(RdfRef(good, g1), Audit::class.java) as AuditWrapper).validate())

                val g2 = MemoryGraph()
                val bad = Iri("urn:bad")
                g2.addTriple(RdfTriple(bad, p("marker"), LangString("salam", "ar", Direction.LTR)))
                g2.addTriple(RdfTriple(bad, p("marker"), TypedLiteral("1", XSD.integer)))
                g2.addTriple(RdfTriple(bad, p("rank"), Iri("urn:not-numeric")))
                g2.addTriple(RdfTriple(bad, p("score"), Iri("urn:bad")))
                g2.addTriple(RdfTriple(bad, p("score"), Literal("text")))
                val badRes = format((OntoMapper.materialize(RdfRef(bad, g2), Audit::class.java) as AuditWrapper).validate())

                val g3 = MemoryGraph()
                val legMiss = Iri("urn:legMiss")
                val legHit = Iri("urn:legHit")
                g3.addTriple(RdfTriple(legHit, p("tag"), Literal("required-tag")))
                val missRes = format((OntoMapper.materialize(RdfRef(legMiss, g3), Legacy::class.java) as LegacyWrapper).validate())
                val hitRes = format((OntoMapper.materialize(RdfRef(legHit, g3), Legacy::class.java) as LegacyWrapper).validate())
                return listOf(goodRes, badRes, missRes, hitRes).joinToString("|")
            }
        """.trimIndent()
        val compiled = KotlinSourceCompiler.compile(files, mapOf("gen/p1gen8/Probe.kt" to probe))
        compiled.assertOk()
        assertEquals(
            "ok|" +
                "hasValue:marker,hasValue:marker,hasValue:marker,hasValue:marker," +
                "maxInclusive:score,maxInclusive:score,minInclusive:rank,minInclusive:score,minInclusive:score|" +
                "hasValue:tag|ok",
            compiled.classLoader().loadClass("gen.p1gen8.ProbeKt").getMethod("probe").invoke(null),
        )
    }

    @Test
    fun `deactivated shapes and property shapes disable DSL constraints and required checks`() {
        val shacl = """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            @prefix ex: <https://example.test/> .
            ex:FrozenShape a sh:NodeShape ; sh:targetClass ex:Frozen ; sh:deactivated true ;
                sh:property [ sh:path ex:code ; sh:name "code" ; sh:datatype xsd:string ;
                    sh:minCount 1 ; sh:maxCount 1 ; sh:minLength 5 ; sh:pattern "^[A-Z]+$" ;
                    sh:in ( "ALPHA" ) ; sh:hasValue "ALPHA" ] ;
                sh:property [ sh:path ex:count ; sh:name "count" ; sh:datatype xsd:int ;
                    sh:minCount 1 ; sh:maxCount 1 ; sh:minInclusive 10 ] .
            ex:PartialShape a sh:NodeShape ; sh:targetClass ex:Partial ;
                sh:property [ sh:path ex:active ; sh:name "active" ; sh:datatype xsd:string ;
                    sh:minCount 1 ; sh:maxCount 1 ] ;
                sh:property [ sh:path ex:legacy ; sh:name "legacy" ; sh:datatype xsd:string ; sh:deactivated true ;
                    sh:minCount 1 ; sh:maxCount 1 ; sh:minLength 5 ; sh:pattern "^[A-Z]+$" ; sh:in ( "OLD" ) ] .
        """.trimIndent()
        val logger = RecordingLogger()
        val model = OntologyModel(ShaclParser(logger).parseShaclContent(shacl), emptyContext)
        val dslFile = InstanceDslGenerator(logger).generate(
            InstanceDslRequest(dslName = "deact", ontologyModel = model, packageName = "gen.p1gen9", options = DslGenerationOptions()),
        )
        val probe = """
            package gen.p1gen9

            import com.geoknoesis.kastor.gen.runtime.ValidationException

            private fun attempt(block: () -> Unit): String = try {
                block()
                "ok"
            } catch (e: ValidationException) {
                "invalid"
            } catch (e: IllegalArgumentException) {
                "rejected"
            }

            fun probe(): String = listOf(
                attempt { deact { frozen("urn:f1") {} } },
                attempt { deact { frozen("urn:f2") { code("x"); count(-5) } } },
                attempt { deact { partial("urn:p1") { active("ok") } } },
                attempt { deact { partial("urn:p2") { active("ok"); legacy("x") } } },
                attempt { deact { partial("urn:p3") {} } },
            ).joinToString("|")
        """.trimIndent()
        val compiled = KotlinSourceCompiler.compile(listOf(dslFile), mapOf("gen/p1gen9/Probe.kt" to probe))
        compiled.assertOk()
        assertEquals("ok|ok|ok|ok|invalid", compiled.classLoader().loadClass("gen.p1gen9.ProbeKt").getMethod("probe").invoke(null))
    }

    @Test
    fun `shapes and enums named like RDF or runtime types compile and run without import shadowing`() {
        val logger = RecordingLogger()
        val shapesShacl = """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            @prefix ex: <https://example.test/> .
            ex:IriShape a sh:NodeShape ; sh:targetClass ex:Iri ;
                sh:property [ sh:path ex:label ; sh:name "label" ; sh:datatype xsd:string ; sh:minCount 1 ; sh:maxCount 1 ] ;
                sh:property [ sh:path ex:next ; sh:name "next" ; sh:class ex:Iri ; sh:maxCount 1 ] .
            ex:ValidationResultShape a sh:NodeShape ; sh:targetClass ex:ValidationResult ;
                sh:property [ sh:path ex:note ; sh:name "note" ; sh:datatype xsd:string ; sh:maxCount 1 ] .
            ex:MemoryGraphShape a sh:NodeShape ; sh:targetClass ex:MemoryGraph ;
                sh:property [ sh:path ex:ref ; sh:name "ref" ; sh:nodeKind sh:BlankNodeOrIRI ; sh:maxCount 1 ] .
            ex:OntoMapperShape a sh:NodeShape ; sh:targetClass ex:OntoMapper ;
                sh:property [ sh:path ex:target ; sh:name "target" ; sh:class ex:Iri ; sh:maxCount 1 ] .
            ex:RdfResourceShape a sh:NodeShape ; sh:targetClass ex:RdfResource ;
                sh:property [ sh:path ex:title ; sh:name "title" ; sh:datatype xsd:string ; sh:maxCount 1 ] .
        """.trimIndent()
        val model = OntologyModel(ShaclParser(logger).parseShaclContent(shapesShacl), emptyContext)
        val pkg = "gen.shadow"
        val files = mutableListOf<FileSpec>()
        files += InterfaceGenerator(logger, ValidationAnnotations.NONE).generateInterfaces(model, pkg).values
        files += OntologyWrapperGenerator(logger, ValidationMode.EMBEDDED).generateWrappers(model, pkg).values
        files += DataClassGenerator(logger, "Record", NestedMode.INTERFACE, true, ValidationAnnotations.NONE).generateDataClasses(model, pkg).values
        files += DataClassFactoryGenerator(logger, "Record", NestedMode.INTERFACE, DataClassWriterGenerator(logger, "Record", NestedMode.INTERFACE))
            .generateFactories(model, pkg).values
        files += InstanceDslGenerator(logger).generate(
            InstanceDslRequest(dslName = "shadow", ontologyModel = model, packageName = pkg, options = DslGenerationOptions()),
        )
        val shadowProbe = """
            package gen.shadow

            import com.geoknoesis.kastor.gen.runtime.OntoMapper as RuntimeOntoMapper
            import com.geoknoesis.kastor.gen.runtime.RdfRef
            import com.geoknoesis.kastor.gen.runtime.ValidationResult as RuntimeValidationResult
            import com.geoknoesis.kastor.rdf.Iri as RdfIri

            fun probe(): String {
                val g = shadow {
                    iri("urn:i1") { label("first") }
                    validationResult("urn:vr") { note("ok") }
                    memoryGraph("urn:mg") { ref("urn:target") }
                    ontoMapper("urn:om") { target("urn:i1") }
                    rdfResource("urn:rr") { title("res") }
                }.build()
                val iriObj = RuntimeOntoMapper.materialize(RdfRef(RdfIri("urn:i1"), g), Iri::class.java)
                val vrObj = RuntimeOntoMapper.materialize(RdfRef(RdfIri("urn:vr"), g), ValidationResult::class.java)
                val valid = (iriObj as IriWrapper).validate() == RuntimeValidationResult.Ok &&
                    (vrObj as ValidationResultWrapper).validate() == RuntimeValidationResult.Ok
                val rec = RuntimeOntoMapper.materialize(RdfRef(RdfIri("urn:i1"), g), IriRecord::class.java)
                IriRecordFactory.replaceInGraph(g, rec.copy(label = "updated"), RdfIri("urn:i1"))
                val reread = RuntimeOntoMapper.materialize(RdfRef(RdfIri("urn:i1"), g), Iri::class.java)
                return listOf(valid, vrObj.note, reread.label).joinToString("|")
            }
        """.trimIndent()
        val compiledShapes = KotlinSourceCompiler.compile(files, mapOf("gen/shadow/Probe.kt" to shadowProbe))
        compiledShapes.assertOk()
        assertEquals("true|ok|updated", compiledShapes.classLoader().loadClass("gen.shadow.ProbeKt").getMethod("probe").invoke(null))

        // Also test an IRI enum literally named `Iri` generated into the same package as wrappers and DSL.
        val enumShacl = """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix ex: <https://example.test/> .
            ex:EnvelopeShape a sh:NodeShape ; sh:targetClass ex:Envelope ;
                sh:property [ sh:path ex:kind ; sh:name "kind" ; sh:class ex:Iri ; sh:maxCount 1 ;
                    sh:in ( ex:Alpha ex:Beta ) ] .
        """.trimIndent()
        val enumModel = ShaclEnumExtractor(logger).enrich(OntologyModel(ShaclParser(logger).parseShaclContent(enumShacl), emptyContext))
        val enumPkg = "gen.shadowenum"
        val enumFiles = mutableListOf<FileSpec>()
        enumFiles += EnumGenerator(logger).generateEnums(enumModel, enumPkg).values
        enumFiles += InterfaceGenerator(logger, ValidationAnnotations.NONE).generateInterfaces(enumModel, enumPkg).values
        enumFiles += OntologyWrapperGenerator(logger, ValidationMode.EMBEDDED).generateWrappers(enumModel, enumPkg).values
        enumFiles += InstanceDslGenerator(logger).generate(
            InstanceDslRequest(dslName = "env", ontologyModel = enumModel, packageName = enumPkg, enumPackage = enumPkg, options = DslGenerationOptions()),
        )
        val enumProbe = """
            package gen.shadowenum

            import com.geoknoesis.kastor.gen.runtime.OntoMapper
            import com.geoknoesis.kastor.gen.runtime.RdfRef
            import com.geoknoesis.kastor.gen.runtime.ValidationResult
            import com.geoknoesis.kastor.rdf.Iri as RdfIri
            import com.geoknoesis.kastor.rdf.RdfTriple
            import com.geoknoesis.kastor.rdf.vocab.RDF

            fun probe(): String {
                val g = env { envelope("urn:e") { kind(Iri.Known.ALPHA) } }.build()
                g.addTriple(RdfTriple(RdfIri("https://example.test/Alpha"), RDF.type, RdfIri("https://example.test/Iri")))
                val e = OntoMapper.materialize(RdfRef(RdfIri("urn:e"), g), Envelope::class.java)
                val ok = (e as EnvelopeWrapper).validate() == ValidationResult.Ok
                return "" + ok + "|" + e.kind?.iri?.value
            }
        """.trimIndent()
        val compiledEnums = KotlinSourceCompiler.compile(enumFiles, mapOf("gen/shadowenum/Probe.kt" to enumProbe))
        compiledEnums.assertOk()
        assertEquals("true|https://example.test/Alpha", compiledEnums.classLoader().loadClass("gen.shadowenum.ProbeKt").getMethod("probe").invoke(null))
    }

    @Test
    fun `externalValidatorClass validation and file comment sanitization harden codegen`() {
        val logger = RecordingLogger()
        val simpleModel = OntologyModel(listOf(ShaclShape(EX + "DocShape", EX + "Doc", listOf(prop("title")))), emptyContext)
        for (bad in listOf("SimpleName", "com.acme.Foo(); evil()", "123.Bad", "com.acme.", "com..Bad")) {
            val e = assertFailsWith<IllegalArgumentException>(bad) {
                OntologyWrapperGenerator(logger, ValidationMode.EXTERNAL, bad).generateWrappers(simpleModel, "gen.badext")
            }
            assertTrue("Invalid externalValidatorClass" in e.message!!, e.message)
        }

        val nastyShape = ShaclShape(
            shapeIri = "https://example.test/Shape%20One\nfun injected() {}\r\n// tail",
            targetClass = EX + "Safe",
            properties = listOf(prop("title")),
        )
        val nastyModel = OntologyModel(listOf(nastyShape), emptyContext)
        val pkg = "gen.comments"
        val files = InterfaceGenerator(logger, ValidationAnnotations.NONE).generateInterfaces(nastyModel, pkg).values +
            OntologyWrapperGenerator(logger, ValidationMode.EMBEDDED).generateWrappers(nastyModel, pkg).values +
            DataClassGenerator(logger, "Record", NestedMode.INTERFACE, true, ValidationAnnotations.NONE).generateDataClasses(nastyModel, pkg).values +
            DataClassFactoryGenerator(logger, "Record", NestedMode.INTERFACE, DataClassWriterGenerator(logger, "Record", NestedMode.INTERFACE))
                .generateFactories(nastyModel, pkg).values
        files.forEach { spec ->
            val code = spec.toString()
            assertFalse(code.lines().any { it.trimStart().startsWith("fun injected") }, "newline broke out of comment:\n$code")
        }
        KotlinSourceCompiler.compile(files).assertOk()
    }

    @Test
    fun `DataClassGenerator preserves subtype Bean Validation constraints and reserves componentN names`() {
        assertEquals("component1Value", NamingUtils.toMemberIdentifier("component1"))
        assertEquals("component12Value", NamingUtils.toMemberIdentifier("component12"))
        assertEquals("component0", NamingUtils.toMemberIdentifier("component0"))

        val logger = RecordingLogger()
        val parent = ShaclShape(
            EX + "BaseShape",
            EX + "Base",
            listOf(
                prop("label", minCount = 0, maxCount = 1),
                prop("tags", minCount = 0, maxCount = null),
            ),
        )
        val child = ShaclShape(
            EX + "SubShape",
            EX + "Sub",
            listOf(
                prop("label", minCount = 1, maxCount = 1),
                // Inherited list tightened to maxCount = 1: typing stays List<String> (maxCount = null),
                // while constraints carries maxCount = 1, which DataClassGenerator must preserve in @field:Size.
                prop("tags", minCount = 1, maxCount = 1),
                prop("component1", name = "component1", minCount = 0, maxCount = 1),
            ),
            parentClasses = listOf(EX + "Base"),
        )
        val model = OntologyModel(listOf(parent, child), emptyContext)
        val pkg = "gen.subbv"
        val interfaces = InterfaceGenerator(logger, ValidationAnnotations.JAKARTA).generateInterfaces(model, pkg)
        val implementingRecords = DataClassGenerator(logger, "Record", NestedMode.INTERFACE, true, ValidationAnnotations.JAKARTA)
            .generateDataClasses(model, pkg)
        val standaloneRecords = DataClassGenerator(logger, "Dto", NestedMode.INTERFACE, false, ValidationAnnotations.JAKARTA)
            .generateDataClasses(model, pkg)

        // When dataClassImplementsInterface = true, constraints live on the interface (@get:) and are NOT duplicated as @field:.
        val subIfaceCode = interfaces.getValue("Sub").toString()
        assertTrue("@get:NotNull" in subIfaceCode, subIfaceCode)
        assertTrue("@get:Size(" in subIfaceCode && "min = 1" in subIfaceCode && "max = 1" in subIfaceCode, subIfaceCode)
        val subRecordCode = implementingRecords.getValue("SubRecord").toString()
        assertFalse("@field:NotNull" in subRecordCode, "must not duplicate @field: when implementing interface:\n$subRecordCode")
        assertFalse("@field:Size(" in subRecordCode, "must not duplicate @field:Size when implementing interface:\n$subRecordCode")
        assertTrue("val component1Value: String?" in subRecordCode, subRecordCode)

        // When dataClassImplementsInterface = false, subtype constraints flow directly to @field: on the data class.
        val subDtoCode = standaloneRecords.getValue("SubDto").toString()
        assertTrue("@field:NotNull" in subDtoCode, subDtoCode)
        assertTrue("@field:Size(" in subDtoCode && "min = 1" in subDtoCode && "max = 1" in subDtoCode, subDtoCode)
        KotlinSourceCompiler.compile(interfaces.values + implementingRecords.values + standaloneRecords.values).assertOk()
    }

    @Test
    fun `DataClassWriterGenerator replaceInGraph excludes rdf type from mergeRecord fields`() {
        val logger = RecordingLogger()
        val shape = ShaclShape(
            EX + "TypedShape",
            EX + "Typed",
            listOf(
                ShaclProperty(
                    path = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type",
                    name = "rdfType",
                    description = "RDF type",
                    datatype = null,
                    targetClass = null,
                    minCount = 0,
                    maxCount = null,
                    nodeKind = "${sh}IRI",
                ),
                prop("label", minCount = 0, maxCount = 1),
            ),
        )
        val model = OntologyModel(listOf(shape), emptyContext)
        val pkg = "gen.rdftype"
        val files = DataClassGenerator(logger, "Record", NestedMode.IRI_ONLY, false, ValidationAnnotations.NONE).generateDataClasses(model, pkg).values +
            DataClassFactoryGenerator(logger, "Record", NestedMode.IRI_ONLY, DataClassWriterGenerator(logger, "Record", NestedMode.IRI_ONLY))
                .generateFactories(model, pkg).values
        val probe = """
            package gen.rdftype

            import com.geoknoesis.kastor.gen.runtime.DefaultRdfHandle
            import com.geoknoesis.kastor.rdf.*
            import com.geoknoesis.kastor.rdf.provider.MemoryGraph
            import com.geoknoesis.kastor.rdf.vocab.RDF

            fun probe(): String {
                val g = MemoryGraph()
                val n = Iri("urn:t")
                val typed = Iri("https://example.test/Typed")
                val label = Iri("https://example.test/label")
                g.addTriple(RdfTriple(n, RDF.type, typed))
                g.addTriple(RdfTriple(n, label, Literal("old")))
                val rec = TypedRecordFactory.from(DefaultRdfHandle(n, g, emptySet()))
                TypedRecordFactory.replaceInGraph(g, rec.copy(label = "new"), n)
                val reread = TypedRecordFactory.from(DefaultRdfHandle(n, g, emptySet()))
                return reread.label + "|" + g.hasTriple(RdfTriple(n, RDF.type, typed))
            }
        """.trimIndent()
        val compiled = KotlinSourceCompiler.compile(files, mapOf("gen/rdftype/Probe.kt" to probe))
        compiled.assertOk()
        assertEquals("new|true", compiled.classLoader().loadClass("gen.rdftype.ProbeKt").getMethod("probe").invoke(null))
    }

    @Test
    fun `RDF 1_2 base direction in sh in is preserved across parser, embedded validation and DSL`() {
        val shacl = """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix ex: <https://example.test/> .
            ex:GreetingShape a sh:NodeShape ; sh:targetClass ex:Greeting ;
                sh:property [ sh:path ex:text ; sh:name "text" ; sh:nodeKind sh:Literal ;
                    sh:in ( "salam"@ar--rtl "hello"@en ) ] .
        """.trimIndent()
        val logger = RecordingLogger()
        val shapes = ShaclParser(logger).parseShaclContent(shacl)
        val parsed = shapes.single().properties.single().inValuesTyped
        assertEquals(
            listOf(
                ShaclInValue("salam", isIri = false, datatype = "http://www.w3.org/1999/02/22-rdf-syntax-ns#dirLangString", language = "ar", direction = Direction.RTL),
                ShaclInValue("hello", isIri = false, datatype = "http://www.w3.org/1999/02/22-rdf-syntax-ns#langString", language = "en", direction = null),
            ),
            parsed,
        )

        val model = OntologyModel(shapes, emptyContext)
        val pkg = "gen.dirin"
        val files = InterfaceGenerator(logger, ValidationAnnotations.NONE).generateInterfaces(model, pkg).values +
            OntologyWrapperGenerator(logger, ValidationMode.EMBEDDED).generateWrappers(model, pkg).values +
            InstanceDslGenerator(logger).generate(
                InstanceDslRequest(dslName = "greet", ontologyModel = model, packageName = pkg, options = DslGenerationOptions()),
            )
        val probe = """
            package gen.dirin

            import com.geoknoesis.kastor.gen.runtime.*
            import com.geoknoesis.kastor.rdf.*
            import com.geoknoesis.kastor.rdf.provider.MemoryGraph

            private val pred = Iri("https://example.test/text")

            private fun checkWrapper(term: RdfTerm): String {
                val g = MemoryGraph()
                val n = Iri("urn:g")
                g.addTriple(RdfTriple(n, pred, term))
                val r = (OntoMapper.materialize(RdfRef(n, g), Greeting::class.java) as GreetingWrapper).validate()
                return if (r == ValidationResult.Ok) "ok" else "in"
            }

            private fun checkDsl(text: String, lang: String?, dir: Direction?): String = try {
                greet { greeting("urn:g") { text(text, lang, dir) } }
                "ok"
            } catch (e: IllegalArgumentException) {
                "rejected"
            }

            fun probe(): String {
                val w = listOf(
                    checkWrapper(LangString("salam", "ar", Direction.RTL)),
                    checkWrapper(LangString("salam", "ar", Direction.LTR)),
                    checkWrapper(LangString("salam", "ar")),
                    checkWrapper(LangString("hello", "en")),
                ).joinToString(",")
                val d = listOf(
                    checkDsl("salam", "ar", Direction.RTL),
                    checkDsl("salam", "ar", Direction.LTR),
                    checkDsl("salam", "ar", null),
                    checkDsl("hello", "en", null),
                ).joinToString(",")
                return w + "|" + d
            }
        """.trimIndent()
        val compiled = KotlinSourceCompiler.compile(files, mapOf("gen/dirin/Probe.kt" to probe))
        compiled.assertOk()
        assertEquals("ok,in,in,ok|ok,rejected,rejected,ok", compiled.classLoader().loadClass("gen.dirin.ProbeKt").getMethod("probe").invoke(null))
    }

    @Test
    fun `InstanceDslGenerator IriStrategy validates immediately, supports BlankNode and BlankNodeOrIRI, and deduplicates instances`() {
        val shacl = """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix ex: <https://example.test/> .
            ex:LinkShape a sh:NodeShape ; sh:targetClass ex:Link ;
                sh:property [ sh:path ex:target ; sh:name "target" ; sh:nodeKind sh:IRI ; sh:maxCount 1 ;
                    sh:pattern "^https://ok\\." ; sh:in ( <https://ok.test/a> <https://ok.test/b> ) ] ;
                sh:property [ sh:path ex:anon ; sh:name "anon" ; sh:nodeKind sh:BlankNode ; sh:maxCount 1 ] ;
                sh:property [ sh:path ex:either ; sh:name "either" ; sh:nodeKind sh:BlankNodeOrIRI ; sh:maxCount 1 ] .
        """.trimIndent()
        val logger = RecordingLogger()
        val model = OntologyModel(ShaclParser(logger).parseShaclContent(shacl), emptyContext)
        val dslFile = InstanceDslGenerator(logger).generate(
            InstanceDslRequest(dslName = "links", ontologyModel = model, packageName = "gen.p2gen20", options = DslGenerationOptions()),
        )
        val probe = """
            package gen.p2gen20

            import com.geoknoesis.kastor.rdf.BlankNode
            import com.geoknoesis.kastor.rdf.Iri

            private fun attempt(block: () -> Unit): String = try {
                block()
                "ok"
            } catch (e: IllegalArgumentException) {
                "rejected"
            }

            fun probe(): String {
                val checks = listOf(
                    attempt { links { link("urn:1") { target("https://ok.test/a") } } },
                    attempt { links { link("urn:2") { target("https://bad.test/a") } } },
                    attempt { links { link("urn:3") { target("https://ok.test/c") } } },
                    attempt { links { link("urn:4") { anon(BlankNode("b1")) } } },
                    attempt { links { link("urn:5") { anon(Iri("urn:not-blank")) } } },
                    attempt { links { link("urn:6") { either(BlankNode("b2")) } } },
                    attempt { links { link("urn:7") { either("urn:iri") } } },
                    attempt { links { link("urn:8") { either(Iri("urn:iri2")) } } },
                ).joinToString(",")
                val dsl = links {
                    link("urn:dup") { target("https://ok.test/a") }
                    link("urn:other") { target("https://ok.test/b") }
                    link("urn:dup") { target("https://ok.test/b") }
                }
                val ids = dsl.instances().joinToString(",") { (it as Iri).value }
                return checks + "|" + ids
            }
        """.trimIndent()
        val compiled = KotlinSourceCompiler.compile(listOf(dslFile), mapOf("gen/p2gen20/Probe.kt" to probe))
        compiled.assertOk()
        assertEquals(
            "ok,rejected,rejected,ok,rejected,ok,ok,ok|urn:dup,urn:other",
            compiled.classLoader().loadClass("gen.p2gen20.ProbeKt").getMethod("probe").invoke(null),
        )
    }
}
