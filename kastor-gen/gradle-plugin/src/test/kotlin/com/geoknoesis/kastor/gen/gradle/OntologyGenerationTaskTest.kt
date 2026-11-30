// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.gradle

import com.geoknoesis.kastor.gen.gradle.tasks.OntologyGenerationTask
import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Fast, in-process checks of plugin wiring, defaults and generation edge cases (no TestKit daemon). */
class OntologyGenerationTaskTest {

    @TempDir
    lateinit var dir: File

    private val shapes = """
        @prefix sh: <http://www.w3.org/ns/shacl#> .
        @prefix ex: <https://example.test/> .
        @prefix dct: <http://purl.org/dc/terms/> .
        @prefix dcat: <http://www.w3.org/ns/dcat#> .
        @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
        ex:PersonShape a sh:NodeShape ; sh:targetClass ex:Person ;
            sh:property [ sh:path dct:title ; sh:name "Title" ; sh:datatype xsd:string ; sh:maxCount 1 ;
                          sh:description "Line one\nwith \"quotes\", ${'$'}graph, 100% and image/* */" ] ;
            sh:property [ sh:path dcat:title ; sh:name "dcat-title" ; sh:datatype xsd:string ; sh:maxCount 1 ] .
        [] a sh:NodeShape ; sh:targetClass dcat:Catalog ; sh:property "literal is not a property shape" .
    """.trimIndent()

    private fun write(name: String, text: String) = File(dir, name).apply { parentFile.mkdirs(); writeText(text) }

    private fun task(configure: OntologyConfig.() -> Unit): OntologyGenerationTask {
        write("shapes.ttl", shapes)
        if (!File(dir, "dcat-us_3.0_context.jsonld").exists()) {
            write("dcat-us_3.0_context.jsonld", """{"@context":{"ex":"https://example.test/","dct":"http://purl.org/dc/terms/","dcat":"http://www.w3.org/ns/dcat#"}}""")
        }
        val project = ProjectBuilder.builder().withProjectDir(dir).build()
        project.pluginManager.apply(OntoMapperPlugin::class.java)
        val extension = project.extensions.getByType(OntoMapperExtension::class.java)
        extension.ontologies.create("sample").apply {
            shaclPath.set("shapes.ttl")
            contextPath.set("dcat-us_3.0_context.jsonld")
            configure()
        }
        return project.tasks.getByName("generateOntologySample") as OntologyGenerationTask
    }

    private fun output(t: OntologyGenerationTask): File = t.outputDirectory.get().asFile

    @Test
    fun `settings assigned after the task was realized are used`() {
        val project = ProjectBuilder.builder().withProjectDir(dir).build()
        project.pluginManager.apply(OntoMapperPlugin::class.java)
        val config = project.extensions.getByType(OntoMapperExtension::class.java).ontologies.create("late")
        // Realize the task first, as `tasks.all {}` or another plugin would.
        val task = project.tasks.getByName("generateOntologyLate") as OntologyGenerationTask
        config.shaclPath.set("late.ttl")
        config.interfacePackage.set("late.domain")
        config.generateWrappers.set(false)
        config.outputDirectory.set(project.layout.projectDirectory.dir("custom"))
        assertEquals("late.ttl", task.shaclPath.get())
        assertEquals("late.domain", task.interfacePackage.get())
        assertEquals(false, task.generateWrappers.get())
        assertFalse(task.generateDsl.isPresent, "an unassigned setting keeps the task default")
        assertEquals(File(dir, "custom/late").canonicalFile, task.outputDirectory.get().asFile.canonicalFile)
    }

    @Test
    fun `the DSL methods of the extension add configurations named by their creation`() {
        val project = ProjectBuilder.builder().withProjectDir(dir).build()
        project.pluginManager.apply(OntoMapperPlugin::class.java)
        val extension = project.extensions.getByType(OntoMapperExtension::class.java)
        extension.ontology("first") { it.shaclPath.set("a.ttl") }
        extension.ontologies { it.create("second") { config -> config.interfacePackage.set("b") } }
        assertEquals(listOf("first", "second"), extension.ontologies.names.toList())
        assertEquals("a.ttl", (project.tasks.getByName("generateOntologyFirst") as OntologyGenerationTask).shaclPath.get())
        assertEquals("b", (project.tasks.getByName("generateOntologySecond") as OntologyGenerationTask).interfacePackage.get())
    }

    @Test
    fun `shaclFile and contextFile default to the files the task reads`() {
        val t = task { interfacePackage.set("demo.domain") }
        // Build scripts read task.shaclFile.get(): the properties have a convention again.
        assertEquals(File(dir, "shapes.ttl").canonicalFile, t.shaclFile.get().asFile.canonicalFile)
        assertEquals(File(dir, "dcat-us_3.0_context.jsonld").canonicalFile, t.contextFile.asFile.get().canonicalFile)
        assertEquals(t.shaclFile.get().asFile.canonicalFile, t.shaclInput.canonicalFile)
        assertEquals(t.contextFile.get().asFile.canonicalFile, t.contextInput.canonicalFile)
        assertEquals(
            listOf(File(dir, "shapes.ttl"), File(dir, "src/main/resources/shapes.ttl")).map { it.canonicalFile },
            t.shaclCandidates.files.map { it.canonicalFile },
        )
        // A file set explicitly still takes precedence over the path.
        val explicit = write("other/explicit.ttl", shapes)
        t.shaclFile.set(explicit)
        assertEquals(explicit.canonicalFile, t.shaclInput.canonicalFile)
        assertEquals(explicit.canonicalFile, t.shaclFile.get().asFile.canonicalFile)
    }

    @Test
    fun `the convention is looked up when it is asked for, not when the task is configured`() {
        // The task is configured while the SHACL file is in the project directory ...
        val t = task { interfacePackage.set("demo.domain") }
        // ... which is gone, with a file at the fallback location instead, before anything asks for the value.
        assertTrue(File(dir, "shapes.ttl").delete())
        val fallback = write("src/main/resources/shapes.ttl", shapes)
        assertEquals(fallback.canonicalFile, t.shaclFile.get().asFile.canonicalFile, "nothing was frozen at configuration time")
        assertEquals(fallback.canonicalFile, t.shaclInput.canonicalFile)
    }

    @Test
    fun `without a file at any candidate location the convention has no value and the task says where it looked`() {
        val t = task { interfacePackage.set("demo.domain") }
        assertTrue(File(dir, "shapes.ttl").delete())
        assertFalse(t.shaclFile.isPresent)
        assertEquals(null, t.shaclFile.orNull)
        val failure = assertFailsWith<org.gradle.api.GradleException> { t.shaclInput }
        assertTrue("shapes.ttl" in failure.message!! && "src/main/resources" in failure.message!!, failure.message)
        // No context configured: no value, and contextInput says so.
        val project = ProjectBuilder.builder().withProjectDir(File(dir, "bare").apply { mkdirs() }).build()
        project.pluginManager.apply(OntoMapperPlugin::class.java)
        project.extensions.getByType(OntoMapperExtension::class.java).ontologies.create("bare").apply {
            shaclPath.set("shapes.ttl")
            interfacePackage.set("demo.domain")
        }
        val bare = project.tasks.getByName("generateOntologyBare") as OntologyGenerationTask
        assertFalse(bare.contextFile.isPresent)
        assertFailsWith<org.gradle.api.GradleException> { bare.contextInput }
    }

    @Test
    fun `optional settings default relative to interfacePackage`() {
        val t = task {
            interfacePackage.set("demo.domain")
            vocabularyName.set("DCAT")
            vocabularyNamespace.set("http://www.w3.org/ns/dcat#")
            vocabularyPrefix.set("dcat")
            generateDsl.set(true)
        }
        t.generateOntology()
        val out = output(t)
        assertTrue(File(out, "demo/domain/Person.kt").isFile)
        assertTrue(File(out, "demo/domain/PersonWrapper.kt").isFile)
        assertTrue(File(out, "demo/domain/DCAT.kt").isFile, "vocabulary is auto-enabled when its metadata is set")
        assertTrue(File(out, "demo/domain/dsl/DcatUs30ContextDsl.kt").isFile, "DSL name is derived as a valid identifier")
        assertFalse(File(out, "interfaces").exists() || File(out, "wrappers").exists() || File(out, "dsl").exists())
    }

    @Test
    fun `vocabulary keeps full IRIs for out-of-namespace terms and qualifies clashing names`() {
        val t = task {
            interfacePackage.set("demo.domain")
            vocabularyName.set("DCAT")
            vocabularyNamespace.set("http://www.w3.org/ns/dcat#")
            vocabularyPrefix.set("dcat")
        }
        t.generateOntology()
        val vocabulary = File(output(t), "demo/domain/DCAT.kt").readText()
        assertTrue(vocabulary.contains("public val title: Iri by lazy { term(\"title\") }"), vocabulary)
        assertTrue(vocabulary.contains("public val dct_title: Iri by lazy { Iri(\"http://purl.org/dc/terms/title\") }"), vocabulary)
        assertTrue(vocabulary.contains("term(\"Catalog\")"), vocabulary)
        assertFalse(vocabulary.contains("image/* */"), vocabulary)
    }

    @Test
    fun `missing or invalid packages fail with a clear message`() {
        val missing = assertFailsWith<GradleException> { task { }.generateOntology() }
        assertTrue(missing.message!!.contains("interfacePackage"), missing.message)
        val invalid = assertFailsWith<GradleException> { task { interfacePackage.set("demo.1bad") }.generateOntology() }
        assertTrue(invalid.message!!.contains("demo.1bad"), invalid.message)
    }

    @Test
    fun `a SHACL syntax error fails the task and keeps the previous output`() {
        val first = task { interfacePackage.set("demo.domain") }
        first.generateOntology()
        val person = File(output(first), "demo/domain/Person.kt")
        assertTrue(person.isFile)

        val second = task { interfacePackage.set("demo.domain") }
        write("shapes.ttl", "@prefix sh: <http://www.w3.org/ns/shacl#> . this is not turtle")
        val e = assertFailsWith<GradleException> { second.generateOntology() }
        assertTrue(e.message!!.contains("SHACL"), e.message)
        assertTrue(person.isFile, "previous output must not be swept when generation fails")
    }

    @Test
    fun `case-only renames replace the file on every file system`() {
        write("dcat-us_3.0_context.jsonld", """{"@context":{"ex":"https://example.test/","Foo":"ex:Person"}}""")
        val first = task { interfacePackage.set("demo.domain") }
        first.generateOntology()
        val pkg = File(output(first), "demo/domain")
        assertTrue(pkg.list()!!.contains("Foo.kt"))

        write("dcat-us_3.0_context.jsonld", """{"@context":{"ex":"https://example.test/","FOO":"ex:Person"}}""")
        task { interfacePackage.set("demo.domain") }.generateOntology()
        val names = pkg.list()!!.toSet()
        assertTrue("FOO.kt" in names && "FOOWrapper.kt" in names, names.toString())
        assertFalse("Foo.kt" in names || "FooWrapper.kt" in names, names.toString())
    }

    @Test
    fun `separate wrapper package gets a KotlinPoet factory stub next to the interface`() {
        val t = task {
            interfacePackage.set("demo.domain")
            wrapperPackage.set("demo.impl")
        }
        t.generateOntology()
        val stub = File(output(t), "demo/domain/PersonFactory.kt").readText()
        assertTrue(stub.contains("Class.forName(\"demo.impl.PersonWrapper\")"), stub)
        assertEquals("package demo.domain", stub.lines().first { it.startsWith("package") })
    }

    @Test
    fun `sh in value sets become enums that interfaces and wrappers use, as with KSP`() {
        val t = task { interfacePackage.set("demo.domain"); wrapperPackage.set("demo.impl") }
        write(
            "shapes.ttl",
            """
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            @prefix ex: <https://example.test/> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            ex:PersonShape a sh:NodeShape ; sh:targetClass ex:Person ;
                sh:property [ sh:path ex:status ; sh:name "status" ; sh:class ex:Status ; sh:maxCount 1 ;
                              sh:in ( ex:Active ex:Retired ) ] .
            """.trimIndent(),
        )
        t.generateOntology()
        val domain = File(output(t), "demo/domain")
        val enums = domain.listFiles()!!.filter { "sealed interface" in it.readText() }
        assertEquals(1, enums.size, domain.list()!!.toList().toString())
        val enumFile = enums.single()
        val enumName = enumFile.nameWithoutExtension
        assertEquals("Status", enumName)
        assertTrue("https://example.test/Active" in enumFile.readText() && "https://example.test/Retired" in enumFile.readText(), enumFile.readText())
        val person = File(domain, "Person.kt").readText()
        assertTrue("val status: $enumName?" in person, person)
        val wrapper = File(output(t), "demo/impl/PersonWrapper.kt").readText()
        assertTrue("demo.domain.$enumName" in wrapper, wrapper)
    }
}
