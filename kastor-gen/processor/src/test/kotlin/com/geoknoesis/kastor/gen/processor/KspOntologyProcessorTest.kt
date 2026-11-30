// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor

import com.geoknoesis.kastor.gen.processor.internal.core.OntoMapperProcessorProvider
import com.geoknoesis.kastor.gen.processor.internal.core.OntologyProcessor
import com.geoknoesis.kastor.gen.processor.internal.core.OntologyProcessorProvider
import com.geoknoesis.kastor.gen.processor.testing.KotlinSourceCompiler
import com.geoknoesis.kastor.gen.processor.testing.KspRunner
import com.google.devtools.ksp.impl.KotlinSymbolProcessing
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Runs the real processors under KSP (no hand-built models or mocked symbols): SHACL-driven generation by
 * `OntologyProcessor`, its interplay over several rounds with `OntoMapperProcessor` (which sees the generated `@Rdf`
 * interfaces in the next round), and prefix arrays for QName resolution. The output is compiled and executed.
 */
class KspOntologyProcessorTest {

    @TempDir
    lateinit var resources: File

    private val shapes = """
        @prefix sh: <http://www.w3.org/ns/shacl#> .
        @prefix ex: <https://example.test/> .
        @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
        ex:PersonShape a sh:NodeShape ; sh:targetClass ex:Person ;
            sh:property [ sh:path ex:name ; sh:name "name" ; sh:datatype xsd:string ; sh:minCount 1 ; sh:maxCount 1 ] ;
            sh:property [ sh:path ex:age ; sh:name "age" ; sh:datatype xsd:integer ; sh:maxCount 1 ; sh:minInclusive 0 ] ;
            sh:property [ sh:path ex:knows ; sh:name "knows" ; sh:class ex:Person ] .
    """.trimIndent()

    private fun options(): Map<String, String> {
        File(resources, "people.shacl.ttl").writeText(shapes)
        return mapOf(
            OntologyProcessor.RESOURCES_OPTION to resources.absolutePath,
            OntologyProcessor.RESOURCES_TRACKED_OPTION to "true",
        )
    }

    private val marker = """
        @file:Rdf(shacl = "people.shacl.ttl", validationAnnotations = ValidationAnnotations.NONE)

        package gen.people

        import com.geoknoesis.kastor.gen.annotations.Rdf
        import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
    """.trimIndent()

    /** A hand-written `@Rdf` interface that refers to a type generated in the first round. */
    private val team = """
        package gen.people

        import com.geoknoesis.kastor.gen.annotations.Rdf

        @Rdf(iri = "https://example.test/Team")
        interface Team {
            @Rdf(iri = "https://example.test/member")
            val members: List<Person>
            @Rdf(iri = "https://example.test/lead")
            val lead: Person?
        }
    """.trimIndent()

    private val probe = """
        package gen.people

        import com.geoknoesis.kastor.gen.runtime.*
        import com.geoknoesis.kastor.rdf.*
        import com.geoknoesis.kastor.rdf.provider.MemoryGraph
        import com.geoknoesis.kastor.rdf.vocab.XSD

        fun probe(): String {
            fun p(local: String) = Iri("https://example.test/" + local)
            val g = MemoryGraph()
            val team = Iri("urn:team")
            val ann = Iri("urn:ann")
            val bob = Iri("urn:bob")
            g.addTriple(RdfTriple(team, p("member"), ann))
            g.addTriple(RdfTriple(team, p("member"), bob))
            g.addTriple(RdfTriple(team, p("lead"), ann))
            g.addTriple(RdfTriple(ann, p("name"), Literal("Ann")))
            g.addTriple(RdfTriple(ann, p("age"), TypedLiteral("41", XSD.integer)))
            g.addTriple(RdfTriple(ann, p("knows"), bob))
            g.addTriple(RdfTriple(bob, Iri("http://www.w3.org/1999/02/22-rdf-syntax-ns#type"), p("Person")))
            g.addTriple(RdfTriple(bob, p("age"), TypedLiteral("-1", XSD.integer)))
            val t = OntoMapper.materialize(RdfRef(team, g), Team::class.java)
            val lead = t.lead!!
            val bobResult = (g.materialize<Person>(bob) as PersonWrapper).validate()
            val components = (bobResult as ValidationResult.Violations).items
                .map { it.constraintIri.value.substringAfter('#') }.sorted()
            return listOf(
                t.members.size, lead.name, lead.age, lead.knows.size,
                (lead as PersonWrapper).validate() == ValidationResult.Ok, components,
            ).joinToString("|")
        }
    """.trimIndent()

    @Test
    fun `SHACL-driven generation and hand-written interfaces work together over several rounds`() {
        val result = KspRunner.run(
            listOf(OntologyProcessorProvider(), OntoMapperProcessorProvider()),
            mapOf("gen/people/Marker.kt" to marker, "gen/people/Team.kt" to team),
            options(),
        )
        assertEquals(emptyList(), result.errors)
        assertEquals(KotlinSymbolProcessing.ExitCode.OK, result.exitCode)
        val generated = result.generated.keys.map { it.substringAfterLast('/') }.sorted()
        // The ontology processor generated Person and its wrapper once; the @Rdf processor generated only Team's
        // wrapper, in the round after Person existed, and left the generated Person interface alone.
        assertEquals(listOf("Person.kt", "PersonWrapper.kt", "TeamWrapper.kt"), generated)
        assertFalse(result.warnings.any { "PersonWrapper" in it }, result.warnings.toString())
        assertFalse(result.warnings.any { "does not track changes" in it }, "tracked option silences: " + result.warnings)

        val compiled = KotlinSourceCompiler.compile(emptyList(), result.sources + ("gen/people/Probe.kt" to probe))
        compiled.assertOk()
        val output = compiled.classLoader().loadClass("gen.people.ProbeKt").getMethod("probe").invoke(null)
        assertEquals("2|Ann|41|1|true|[minCount, minInclusive]", output)
    }

    private fun request(annotationArgs: String, pkg: String) = """
        @file:Rdf(shacl = "people.shacl.ttl", generateDataClass = true$annotationArgs)

        package $pkg

        import com.geoknoesis.kastor.gen.annotations.Rdf
        import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
    """.trimIndent()

    @Test
    fun `the default JAKARTA annotations compile against the real jakarta validation API`() {
        val result = KspRunner.run(OntologyProcessorProvider(), mapOf("gen/jakarta/Marker.kt" to request("", "gen.jakarta")), options())
        assertEquals(emptyList(), result.errors)
        val person = result.generated.entries.single { it.key.endsWith("gen/jakarta/Person.kt") }.value
        assertTrue("import jakarta.validation.constraints.NotNull" in person, person)
        val record = result.generated.entries.single { it.key.endsWith("gen/jakarta/PersonRecord.kt") }.value
        assertTrue("@field:NotNull" in record, record)
        // No stubs: the class path holds the real API jar, as a consumer's does through kastor-gen-runtime.
        assertTrue(javaClass.classLoader.getResource("jakarta/validation/constraints/NotNull.class")!!.toString().contains("jakarta.validation-api"))
        KotlinSourceCompiler.compile(emptyList(), result.sources).assertOk()
    }

    @Test
    fun `annotations of an API missing from the class path are one error with the dependency to add`() {
        val result = KspRunner.run(
            OntologyProcessorProvider(),
            mapOf(
                "gen/javax/Marker.kt" to request(", validationAnnotations = ValidationAnnotations.JAVAX", "gen.javax"),
                "gen/people/Marker.kt" to marker,
            ),
            options(),
        )
        assertEquals(1, result.errors.size, result.errors.toString())
        val error = result.errors.single()
        assertTrue("javax.validation:validation-api" in error && "ValidationAnnotations.NONE" in error, error)
        assertEquals(emptyList(), result.unlocatedErrors)
        assertFalse(result.generated.keys.any { "gen/javax" in it }, result.generated.keys.toString())
        assertTrue(result.generated.keys.any { it.endsWith("gen/people/Person.kt") }, result.generated.keys.toString())
    }

    @Test
    fun `a second annotation for the same shapes is skipped when identical and reported when its options differ`() {
        val same = KspRunner.run(
            OntologyProcessorProvider(),
            mapOf("gen/people/Marker.kt" to marker, "gen/people/Again.kt" to marker),
            options(),
        )
        assertEquals(emptyList(), same.errors)

        val differing = marker.replace("ValidationAnnotations.NONE", "ValidationAnnotations.NONE, generateDataClass = true")
        val result = KspRunner.run(
            OntologyProcessorProvider(),
            mapOf("gen/people/Marker.kt" to marker, "gen/people/Other.kt" to differing),
            options(),
        )
        assertTrue(
            result.errors.any { "differs from the first" in it && "generateDataClass=true" in it },
            result.errors.toString(),
        )
    }

    @Test
    fun `two requests generating a file of the same name into one package are reported naming both`() {
        val opts = options()
        File(resources, "staff.shacl.ttl").writeText(
            """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix ex: <https://example.test/> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            ex:PersonShape a sh:NodeShape ; sh:targetClass ex:Person ;
                sh:property [ sh:path ex:badge ; sh:name "badge" ; sh:datatype xsd:string ; sh:maxCount 1 ] .
            """.trimIndent(),
        )
        val staff = marker.replace("people.shacl.ttl", "staff.shacl.ttl")
        val result = KspRunner.run(
            OntologyProcessorProvider(),
            mapOf("gen/people/Marker.kt" to marker, "gen/people/Staff.kt" to staff),
            options = opts,
        )
        val error = result.errors.singleOrNull { "already generated" in it }
        assertTrue(error != null, result.errors.toString())
        assertTrue("people.shacl.ttl" in error && "staff.shacl.ttl" in error && "gen.people.Person.kt" in error, error)
        assertFalse(result.errors.any { "FileAlreadyExists" in it || "Failed to write" in it }, result.errors.toString())
        // The first request's files are intact; nothing of the second one was written.
        val person = result.generated.filterKeys { it.endsWith("/Person.kt") }.values.single()
        assertTrue(("badge" in person) != ("knows" in person), person)
        val firstIsStaff = "badge" in person
        assertEquals(firstIsStaff, result.generated.values.any { "badge" in it })
        assertEquals(!firstIsStaff, result.generated.values.any { "knows" in it })
    }

    @Test
    fun `an ontology file that is not declared as tracked produces the staleness warning and a missing one an error`() {
        File(resources, "people.shacl.ttl").writeText(shapes)
        val untracked = KspRunner.run(
            OntologyProcessorProvider(),
            mapOf("gen/people/Marker.kt" to marker),
            mapOf(OntologyProcessor.RESOURCES_OPTION to resources.absolutePath),
        )
        assertEquals(emptyList(), untracked.errors)
        assertTrue(untracked.warnings.any { "does not track changes" in it && "people.shacl.ttl" in it }, untracked.warnings.toString())

        // A missing ontology file is one error (naming the file and the locations tried), with no stack trace and no
        // processor crash; nothing is generated from a file that was not read.
        val missing = KspRunner.run(
            OntologyProcessorProvider(),
            mapOf("gen/people/Marker.kt" to marker.replace("people.shacl.ttl", "absent.shacl.ttl")),
            mapOf(OntologyProcessor.RESOURCES_OPTION to resources.absolutePath),
        )
        assertEquals(1, missing.errors.size, missing.errors.toString())
        assertTrue("absent.shacl.ttl" in missing.errors.single() && "tried" in missing.errors.single(), missing.errors.toString())
        assertEquals(emptyList(), missing.unlocatedErrors, "the error is reported at the annotated file")
        assertTrue(missing.generated.isEmpty(), missing.generated.keys.toString())
    }

    @Test
    fun `an invalid JSON-LD context is one error at the annotated file and the other requests are still generated`() {
        File(resources, "people.shacl.ttl").writeText(shapes)
        File(resources, "bad.context.jsonld").writeText("""{ "@context": { "Person": "nope:Person" } }""")
        val broken = """
            @file:Rdf(shacl = "people.shacl.ttl", context = "bad.context.jsonld", packageName = "gen.broken", validationAnnotations = ValidationAnnotations.NONE)

            package gen.broken

            import com.geoknoesis.kastor.gen.annotations.Rdf
            import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
        """.trimIndent()
        val result = KspRunner.run(
            OntologyProcessorProvider(),
            mapOf("gen/broken/Marker.kt" to broken, "gen/people/Marker.kt" to marker),
            mapOf(OntologyProcessor.RESOURCES_OPTION to resources.absolutePath, OntologyProcessor.RESOURCES_TRACKED_OPTION to "true"),
        )
        assertEquals(1, result.errors.size, result.errors.toString())
        val error = result.errors.single()
        assertTrue("Unknown prefix: nope" in error && "package gen.broken" in error, error)
        assertFalse(result.generated.keys.any { "gen/broken" in it }, result.generated.keys.toString())
        assertTrue(result.generated.keys.any { it.endsWith("gen/people/Person.kt") }, result.generated.keys.toString())
    }

    private fun brokenRequest(shacl: String) = """
        @file:Rdf(shacl = "$shacl", packageName = "gen.broken", validationAnnotations = ValidationAnnotations.NONE)

        package gen.broken

        import com.geoknoesis.kastor.gen.annotations.Rdf
        import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
    """.trimIndent()

    @Test
    fun `an invalid SHACL Turtle file is one error at the annotated file and the other requests are still generated`() {
        File(resources, "people.shacl.ttl").writeText(shapes)
        File(resources, "bad.shacl.ttl").writeText("@prefix sh: <http://www.w3.org/ns/shacl#> .\n<urn:S> a sh:NodeShape ; sh:property [ sh:path ")
        val result = KspRunner.run(
            OntologyProcessorProvider(),
            mapOf("gen/broken/Marker.kt" to brokenRequest("bad.shacl.ttl"), "gen/people/Marker.kt" to marker),
            mapOf(OntologyProcessor.RESOURCES_OPTION to resources.absolutePath, OntologyProcessor.RESOURCES_TRACKED_OPTION to "true"),
        )
        assertEquals(1, result.errors.size, result.errors.toString())
        val error = result.errors.single()
        assertTrue("invalid SHACL Turtle" in error && "package gen.broken" in error, error)
        assertEquals(emptyList(), result.unlocatedErrors)
        assertFalse(result.generated.keys.any { "gen/broken" in it }, result.generated.keys.toString())
        assertTrue(result.generated.keys.any { it.endsWith("gen/people/Person.kt") }, result.generated.keys.toString())
    }

    @Test
    fun `shapes that cannot be generated are one error at the annotated file and the other requests are still generated`() {
        File(resources, "people.shacl.ttl").writeText(shapes)
        File(resources, "cyclic.shacl.ttl").writeText(
            """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
            @prefix ex: <https://example.test/> .
            ex:AShape a sh:NodeShape ; sh:targetClass ex:A .
            ex:BShape a sh:NodeShape ; sh:targetClass ex:B .
            ex:A rdfs:subClassOf ex:B .
            ex:B rdfs:subClassOf ex:A .
            """.trimIndent(),
        )
        val result = KspRunner.run(
            OntologyProcessorProvider(),
            mapOf("gen/broken/Marker.kt" to brokenRequest("cyclic.shacl.ttl"), "gen/people/Marker.kt" to marker),
            mapOf(OntologyProcessor.RESOURCES_OPTION to resources.absolutePath, OntologyProcessor.RESOURCES_TRACKED_OPTION to "true"),
        )
        assertEquals(1, result.errors.size, result.errors.toString())
        assertTrue("cyclic" in result.errors.single(), result.errors.toString())
        assertEquals(emptyList(), result.unlocatedErrors)
        assertTrue(result.generated.keys.any { it.endsWith("gen/people/Person.kt") }, result.generated.keys.toString())
    }

    private val prefixed = """
        @file:Rdf(
            prefixes = [
                Prefix(name = "ex", namespace = "https://example.test/"),
                Prefix(name = "foaf", namespace = "http://xmlns.com/foaf/0.1/"),
            ],
        )

        package gen.prefixes

        import com.geoknoesis.kastor.gen.annotations.Prefix
        import com.geoknoesis.kastor.gen.annotations.Rdf

        /** Uses the file-level prefixes only. */
        @Rdf(iri = "ex:Person")
        interface Person {
            @Rdf(iri = "foaf:name")
            val name: String
            @get:Rdf(iri = "ex:nick")
            val nick: String?
        }

        /** A type-level prefix overrides the file-level one with the same name and adds a new one. */
        @Rdf(
            iri = "ex:Robot",
            prefixes = [
                Prefix(name = "foaf", namespace = "https://override.test/"),
                Prefix(name = "bot", namespace = "https://robots.test/"),
            ],
        )
        interface Robot {
            @Rdf(iri = "foaf:name")
            val name: String
            @Rdf(iri = "bot:serial")
            val serial: Long?
            @Rdf(iri = "https://example.test/full")
            val full: String?
        }
    """.trimIndent()

    private val prefixProbe = """
        package gen.prefixes

        import com.geoknoesis.kastor.gen.runtime.*
        import com.geoknoesis.kastor.rdf.*
        import com.geoknoesis.kastor.rdf.provider.MemoryGraph
        import com.geoknoesis.kastor.rdf.vocab.XSD

        fun probe(): String {
            val g = MemoryGraph()
            val p = Iri("urn:p")
            val r = Iri("urn:r")
            g.addTriple(RdfTriple(p, Iri("http://xmlns.com/foaf/0.1/name"), Literal("Pat")))
            g.addTriple(RdfTriple(p, Iri("https://example.test/nick"), Literal("P")))
            g.addTriple(RdfTriple(r, Iri("http://xmlns.com/foaf/0.1/name"), Literal("wrong namespace")))
            g.addTriple(RdfTriple(r, Iri("https://override.test/name"), Literal("R2")))
            g.addTriple(RdfTriple(r, Iri("https://robots.test/serial"), TypedLiteral("7", XSD.long)))
            g.addTriple(RdfTriple(r, Iri("https://example.test/full"), Literal("F")))
            val person = OntoMapper.materialize(RdfRef(p, g), Person::class.java)
            val robot = OntoMapper.materialize(RdfRef(r, g), Robot::class.java)
            return listOf(person.name, person.nick, robot.name, robot.serial, robot.full).joinToString("|")
        }
    """.trimIndent()

    @Test
    fun `file-level and type-level prefix arrays resolve QNames with the type-level ones taking precedence`() {
        val result = KspRunner.run(OntoMapperProcessorProvider(), mapOf("gen/prefixes/Model.kt" to prefixed))
        assertEquals(emptyList(), result.errors)
        val compiled = KotlinSourceCompiler.compile(emptyList(), result.sources + ("gen/prefixes/Probe.kt" to prefixProbe))
        compiled.assertOk()
        val output = compiled.classLoader().loadClass("gen.prefixes.ProbeKt").getMethod("probe").invoke(null)
        assertEquals("Pat|P|R2|7|F", output)
    }

    @Test
    fun `a QName with an undeclared prefix is an error naming the QName`() {
        val source = """
            package gen.prefixes

            import com.geoknoesis.kastor.gen.annotations.Prefix
            import com.geoknoesis.kastor.gen.annotations.Rdf

            @Rdf(iri = "ex:Thing", prefixes = [Prefix(name = "ex", namespace = "https://example.test/")])
            interface Thing {
                @Rdf(iri = "nope:label")
                val label: String
            }
        """.trimIndent()
        val result = KspRunner.run(OntoMapperProcessorProvider(), mapOf("gen/prefixes/Thing.kt" to source))
        assertTrue(result.errors.any { "nope:label" in it }, result.errors.toString())
        assertTrue(result.generated.isEmpty(), "no wrapper without the unresolved member: " + result.generated.keys)
    }

    @Test
    fun `absolute shacl path is rejected unless allowAbsolutePaths KSP option is enabled`() {
        val absFile = File(resources, "abs-people.shacl.ttl").apply { writeText(shapes) }
        val escapedPath = absFile.absolutePath.replace("\\", "\\\\")
        val absMarker = """
            @file:Rdf(shacl = "$escapedPath", validationAnnotations = ValidationAnnotations.NONE)

            package gen.abs

            import com.geoknoesis.kastor.gen.annotations.Rdf
            import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
        """.trimIndent()

        val rejected = KspRunner.run(
            OntologyProcessorProvider(),
            mapOf("gen/abs/Marker.kt" to absMarker),
            mapOf(OntologyProcessor.RESOURCES_TRACKED_OPTION to "true"),
        )
        assertTrue(rejected.errors.any { OntologyProcessor.ALLOW_ABSOLUTE_PATHS_OPTION in it }, rejected.errors.toString())
        assertTrue(rejected.generated.isEmpty(), rejected.generated.keys.toString())

        val allowed = KspRunner.run(
            OntologyProcessorProvider(),
            mapOf("gen/abs/Marker.kt" to absMarker),
            mapOf(
                OntologyProcessor.RESOURCES_TRACKED_OPTION to "true",
                OntologyProcessor.ALLOW_ABSOLUTE_PATHS_OPTION to "true",
            ),
        )
        assertEquals(emptyList(), allowed.errors)
        assertTrue(allowed.generated.keys.any { it.endsWith("gen/abs/Person.kt") }, allowed.generated.keys.toString())
    }

    @Test
    fun `requireValidationApi inspects annotations directly and ignores KDoc text mentioning javax validation`() {
        File(resources, "doc-mention.shacl.ttl").writeText(
            """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix ex: <https://example.test/> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            ex:NoteShape a sh:NodeShape ; sh:targetClass ex:Note ;
                sh:property [
                    sh:path ex:body ;
                    sh:name "body" ;
                    sh:description "Note: unlike import javax.validation.constraints.NotNull, this field has no validation annotations." ;
                    sh:datatype xsd:string ;
                    sh:maxCount 1
                ] .
            """.trimIndent(),
        )
        val noteMarker = """
            @file:Rdf(shacl = "doc-mention.shacl.ttl", validationAnnotations = ValidationAnnotations.JAVAX)

            package gen.docmention

            import com.geoknoesis.kastor.gen.annotations.Rdf
            import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
        """.trimIndent()
        val result = KspRunner.run(
            OntologyProcessorProvider(),
            mapOf("gen/docmention/Marker.kt" to noteMarker),
            mapOf(
                OntologyProcessor.RESOURCES_OPTION to resources.absolutePath,
                OntologyProcessor.RESOURCES_TRACKED_OPTION to "true",
            ),
        )
        assertEquals(emptyList(), result.errors)
        assertTrue(result.generated.keys.any { it.endsWith("gen/docmention/Note.kt") }, result.generated.keys.toString())
    }
}
