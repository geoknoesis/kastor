// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.gradle

import com.geoknoesis.kastor.gen.annotations.NestedMode
import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
import com.geoknoesis.kastor.gen.annotations.ValidationMode
import com.geoknoesis.kastor.gen.gradle.tasks.FileReplacement
import com.geoknoesis.kastor.gen.gradle.tasks.OntologyGenerationTask
import com.geoknoesis.kastor.gen.gradle.tasks.deriveOntologyDslName
import com.geoknoesis.kastor.gen.gradle.tasks.ensureFileConfinedToRoot
import com.geoknoesis.kastor.gen.gradle.tasks.ontologyInputCandidates
import com.geoknoesis.kastor.gen.gradle.tasks.validateDslName
import com.geoknoesis.kastor.gen.gradle.tasks.validatePackageName
import com.geoknoesis.kastor.gen.processor.api.model.JsonLdContext
import com.geoknoesis.kastor.gen.processor.api.model.ShaclProperty
import com.geoknoesis.kastor.gen.processor.api.model.ShaclShape
import org.gradle.api.GradleException
import org.gradle.api.Named
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.Project
import org.gradle.api.file.SourceDirectorySet
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.logging.Logging
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Fast, in-process unit tests covering [OntologyConfig], [OntologyGenerationTask] feature parity and confinement,
 * [GradleKspLogger], [FileReplacement], [VocabularyGenerator], and [OntoMapperPlugin] wiring.
 */
class GradlePluginUnitCoverageTest {

    @TempDir
    lateinit var dir: File

    private val shapes = """
        @prefix sh: <http://www.w3.org/ns/shacl#> .
        @prefix ex: <https://example.test/> .
        @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
        ex:PersonShape a sh:NodeShape ; sh:targetClass ex:Person ;
            sh:property [ sh:path ex:name ; sh:name "name" ; sh:datatype xsd:string ; sh:minCount 1 ; sh:maxCount 1 ] ;
            sh:property [ sh:path ex:friend ; sh:name "friend" ; sh:class ex:Person ; sh:maxCount 1 ] .
    """.trimIndent()

    private val context = """{"@context":{"ex":"https://example.test/"}}"""

    private fun write(relative: String, content: String): File =
        File(dir, relative).apply { parentFile.mkdirs(); writeText(content) }

    private fun setupTask(name: String = "sample", configure: OntologyConfig.() -> Unit): OntologyGenerationTask {
        write("shapes.ttl", shapes)
        write("context.jsonld", context)
        val project = ProjectBuilder.builder().withProjectDir(dir).build()
        project.pluginManager.apply(OntoMapperPlugin::class.java)
        project.extensions.getByType(OntoMapperExtension::class.java).ontologies.create(name).apply {
            shaclPath.set("shapes.ttl")
            contextPath.set("context.jsonld")
            interfacePackage.set("demo.domain")
            configure()
        }
        val taskName = "generateOntology${name.replaceFirstChar { it.uppercaseChar() }}"
        return project.tasks.getByName(taskName) as OntologyGenerationTask
    }

    // ---- Full @Rdf feature parity ----

    @Test
    fun `task generates data classes, factories, write support, validation modes and validation annotations`() {
        val t = setupTask {
            generateDataClass.set(true)
            dataClassSuffix.set("Dto")
            dataClassImplementsInterface.set(true)
            nestedMode.set(NestedMode.DATA_CLASS)
            generateWriteSupport.set(true)
            validationMode.set(ValidationMode.EXTERNAL)
            externalValidatorClass.set("com.example.CustomValidator")
            validationAnnotations.set(ValidationAnnotations.JAKARTA)
        }
        t.generateOntology()
        val out = File(t.outputDirectory.get().asFile, "demo/domain")
        val iface = File(out, "Person.kt").readText()
        val wrapper = File(out, "PersonWrapper.kt").readText()
        val dto = File(out, "PersonDto.kt").readText()
        val factory = File(out, "PersonDtoFactory.kt").readText()

        assertTrue("jakarta.validation.constraints.NotNull" in iface, iface)
        assertTrue("CustomValidator" in wrapper && "SharedValidators.validate" in wrapper, wrapper)
        assertTrue("data class PersonDto" in dto && ": Person," in dto && "RdfProjection" in dto, dto)
        assertTrue("val friend: PersonDto?" in dto, dto)
        assertTrue("fun toTriples(" in factory && "fun replaceInGraph(" in factory, factory)
    }

    @Test
    fun `ValidationMode NONE omits validate and standalone data class with empty suffix works`() {
        val t = setupTask {
            generateInterfaces.set(false)
            generateWrappers.set(false)
            generateDataClass.set(true)
            dataClassSuffix.set("")
            nestedMode.set(NestedMode.IRI_ONLY)
            validationMode.set(ValidationMode.NONE)
            validationAnnotations.set(ValidationAnnotations.NONE)
        }
        t.generateOntology()
        val out = File(t.outputDirectory.get().asFile, "demo/domain")
        assertTrue(File(out, "Person.kt").readText().contains("data class Person"))
        assertTrue(File(out, "PersonFactory.kt").isFile)
        assertFalse(File(out, "PersonWrapper.kt").exists())
    }

    @Test
    fun `blank dataClassSuffix with interfaces or wrappers fails loudly`() {
        val t = setupTask {
            generateDataClass.set(true)
            dataClassSuffix.set("")
        }
        val e = assertFailsWith<GradleException> { t.generateOntology() }
        assertTrue("dataClassSuffix" in e.message!!, e.message)
    }

    @Test
    fun `dataClassImplementsInterface without generateInterfaces warns and still generates`() {
        val t = setupTask {
            generateInterfaces.set(false)
            generateWrappers.set(false)
            generateDataClass.set(true)
            dataClassImplementsInterface.set(true)
            nestedMode.set(NestedMode.INTERFACE)
        }
        t.generateOntology()
        val record = File(t.outputDirectory.get().asFile, "demo/domain/PersonRecord.kt").readText()
        assertTrue(": Person," in record && "RdfProjection" in record, record)
    }

    @Test
    fun `ValidationMode NONE wrapper skips validate method`() {
        val t = setupTask {
            validationMode.set(ValidationMode.NONE)
        }
        t.generateOntology()
        val wrapper = File(t.outputDirectory.get().asFile, "demo/domain/PersonWrapper.kt").readText()
        assertFalse("fun validate()" in wrapper, wrapper)
    }

    // ---- Canonical path confinement ----

    @Test
    fun `ontologyInputCandidates rejects parent traversal and out-of-root absolute paths`() {
        val root = File(dir, "project").apply { mkdirs() }
        assertEquals(emptyList(), ontologyInputCandidates(root, "   "))

        val relative = ontologyInputCandidates(root, "shapes.ttl")
        assertEquals(2, relative.size)
        assertEquals(File(root, "shapes.ttl").canonicalFile, relative[0].canonicalFile)
        assertEquals(File(root, "src/main/resources/shapes.ttl").canonicalFile, relative[1].canonicalFile)

        // Absolute path inside project root is allowed
        val inside = File(root, "nested/in.ttl").apply { parentFile.mkdirs(); writeText(shapes) }
        assertEquals(listOf(inside.canonicalFile), ontologyInputCandidates(root, inside.absolutePath).map { it.canonicalFile })

        // Parent traversal is rejected
        assertFailsWith<IllegalArgumentException> { ontologyInputCandidates(root, "../outside.ttl") }
        assertFailsWith<IllegalArgumentException> { ontologyInputCandidates(root, "sub/../../outside.ttl") }

        // Absolute path outside project root is rejected
        val outside = File(dir, "outside.ttl").apply { writeText(shapes) }
        assertFailsWith<IllegalArgumentException> { ontologyInputCandidates(root, outside.absolutePath) }

        // Direct task execution also rejects escaping shaclPath cleanly
        val task = setupTask("escape") {
            shaclPath.set("../outside.ttl")
        }
        val failure = assertFailsWith<Exception> { task.generateOntology() }
        val allMessages = generateSequence<Throwable>(failure) { it.cause }.mapNotNull { it.message }.joinToString(" | ")
        assertTrue("escapes" in allMessages, allMessages)
    }

    @Test
    fun `ensureFileConfinedToRoot rejects symlinks escaping project root`() {
        val root = File(dir, "project").apply { mkdirs() }
        val outside = File(dir, "secret.ttl").apply { writeText(shapes) }
        val link = File(root, "link.ttl")
        val created = runCatching { Files.createSymbolicLink(link.toPath(), outside.toPath()) }.isSuccess
        Assumptions.assumeTrue(created, "OS does not permit unprivileged symlink creation")

        assertFailsWith<IllegalArgumentException> { ensureFileConfinedToRoot(link, root, "link.ttl") }
    }

    // ---- Validation helpers ----

    @Test
    fun `package and DSL name helpers cover edge cases`() {
        assertNull(validatePackageName("pkg", "com.example.ok_1"))
        assertNotNull(validatePackageName("pkg", "com.class.bad"))
        assertNotNull(validatePackageName("pkg", "com.1bad"))

        assertNull(validateDslName("dcat3"))
        assertNotNull(validateDslName("3bad"))
        assertNotNull(validateDslName("bad-name"))

        assertEquals("dcatUs30Context", deriveOntologyDslName("dcat-us_3.0_context"))
        assertEquals("value", deriveOntologyDslName("---"))
        assertEquals("dsl123", deriveOntologyDslName("123"))

        val badVocab = setupTask("badvocab") {
            generateVocabulary.set(true)
            vocabularyName.set("")
        }
        assertFailsWith<GradleException> { badVocab.generateOntology() }

        val badVocabNs = setupTask("badvocabns") {
            generateVocabulary.set(true)
            vocabularyName.set("EX")
            vocabularyNamespace.set("")
            vocabularyPrefix.set("ex")
        }
        assertFailsWith<GradleException> { badVocabNs.generateOntology() }

        val badVocabPrefix = setupTask("badvocabpfx") {
            generateVocabulary.set(true)
            vocabularyName.set("EX")
            vocabularyNamespace.set("https://example.test/")
            vocabularyPrefix.set("")
        }
        assertFailsWith<GradleException> { badVocabPrefix.generateOntology() }

        val badDslName = setupTask("baddsl") {
            generateDsl.set(true)
            dslName.set("bad-dsl!")
        }
        assertFailsWith<GradleException> { badDslName.generateOntology() }

        val badDslPkg = setupTask("baddslpkg") {
            generateDsl.set(true)
            dslPackage.set("com.fun.invalid")
        }
        assertFailsWith<GradleException> { badDslPkg.generateOntology() }

        val badVocabPkg = setupTask("badvocabpkg") {
            generateVocabulary.set(true)
            vocabularyName.set("EX")
            vocabularyNamespace.set("https://example.test/")
            vocabularyPrefix.set("ex")
            vocabularyPackage.set("com.object.invalid")
        }
        assertFailsWith<GradleException> { badVocabPkg.generateOntology() }
    }

    // ---- GradleKspLogger ----

    @Test
    fun `GradleKspLogger records errors and exceptions while forwarding info and warn`() {
        val kspLogger = GradleKspLogger(Logging.getLogger(GradlePluginUnitCoverageTest::class.java))
        kspLogger.logging("log msg", null)
        kspLogger.info("info msg", null)
        kspLogger.warn("warn msg", null)
        assertTrue(kspLogger.errors.isEmpty())

        kspLogger.error("boom", null)
        kspLogger.exception(IllegalStateException("failed"))
        kspLogger.exception(RuntimeException())
        assertEquals(3, kspLogger.errors.size)
        assertEquals("boom", kspLogger.errors[0])
        assertEquals("failed", kspLogger.errors[1])
        assertTrue(kspLogger.errors[2].contains("RuntimeException"))
    }

    // ---- FileReplacement ----

    @Test
    fun `FileReplacement retries transient errors, does not retry NoSuchFileException, and deletes cleanly`() {
        val sleeps = mutableListOf<Long>()
        val replacement = FileReplacement(sleeper = { sleeps += it }, attempts = 3, initialBackoffMillis = 10)

        // Immediate success
        assertEquals("ok", replacement.retrying { "ok" })
        assertTrue(sleeps.isEmpty())

        // NoSuchFileException is not retried
        assertFailsWith<NoSuchFileException> {
            replacement.retrying { throw NoSuchFileException("missing.kt") }
        }
        assertTrue(sleeps.isEmpty())

        // Exhausted retries propagate final exception
        assertFailsWith<AccessDeniedException> {
            replacement.retrying { throw AccessDeniedException("locked.kt") }
        }
        assertEquals(listOf(10L, 20L), sleeps)

        // Delete existing and missing file
        val file = write("to-delete.kt", "bye").toPath()
        replacement.delete(file)
        assertFalse(Files.exists(file))
        replacement.delete(file) // missing is a no-op

        // Move within same file store
        val src = write("src.kt", "hello").toPath()
        val dst = File(dir, "dst.kt").toPath()
        replacement.move(src, dst)
        assertEquals("hello", Files.readString(dst))
        assertFalse(Files.exists(src))
    }

    // ---- VocabularyGenerator ----

    @Test
    fun `VocabularyGenerator generates from files and handles edge-case identifiers and clashes`() {
        val kspLogger = GradleKspLogger(Logging.getLogger(GradlePluginUnitCoverageTest::class.java))
        val shaclFile = write("vocab.ttl", shapes)
        val ctxFile = write("vocab.jsonld", context)
        val generated = VocabularyGenerator(kspLogger).generateVocabulary(
            shaclFile = shaclFile,
            contextFile = ctxFile,
            vocabularyName = "EX",
            namespace = "https://example.test/",
            prefix = "ex",
            packageName = "demo.vocab",
        )
        assertTrue("object EX : Vocabulary" in generated && "term(\"Person\")" in generated, generated)

        // Edge-case term names: digit-leading, empty-after-cleanup, isFoo getter, prefix clash, Class/Property fallback
        val ns = "https://example.test/v#"
        val otherNs = "https://other.test/o#"
        val edgeShapes = listOf(
            ShaclShape(
                shapeIri = "${ns}S",
                targetClass = "${otherNs}Item",
                properties = listOf(
                    ShaclProperty("${ns}123num", "123num", "desc", null, null, null, null),
                    ShaclProperty("${ns}isActive", "isActive", "", null, null, null, null),
                    ShaclProperty("${ns}prefix", "prefix", "", null, null, null, null),
                    ShaclProperty("${otherNs}item", "item", "", null, null, null, null),
                ),
            ),
        )
        val edgeCtx = JsonLdContext(prefixes = emptyMap(), typeMappings = emptyMap(), propertyMappings = emptyMap())
        val edgeSource = VocabularyGenerator(kspLogger).generateVocabularyFile(
            edgeShapes, edgeCtx, "EDGE", ns, "edge", "demo.vocab",
        ).toString()
        assertTrue("val _123num: Iri" in edgeSource, edgeSource)
        assertTrue("val isActive: Iri" in edgeSource, edgeSource)
        assertTrue("val prefixTerm: Iri" in edgeSource, edgeSource)
        assertTrue("val ItemClass: Iri" in edgeSource && "val itemProperty: Iri" in edgeSource, edgeSource)

        // VocabularyTerm data class & TermType coverage
        val term = VocabularyTerm("A", "${ns}A", TermType.CLASS, "doc")
        assertEquals(term, term.copy())
        assertEquals(TermType.PROPERTY, TermType.valueOf("PROPERTY"))

        // Unresolvable clash throws IllegalStateException
        val clashShapes = listOf(
            ShaclShape(
                shapeIri = "${ns}C",
                targetClass = "${ns}C",
                properties = listOf(
                    ShaclProperty("https://a.test/dup", "dup", "", null, null, null, null),
                    ShaclProperty("https://b.test/dup", "dup", "", null, null, null, null),
                ),
            ),
        )
        assertFailsWith<IllegalStateException> {
            VocabularyGenerator(kspLogger).generateVocabularyFile(clashShapes, edgeCtx, "CLASH", ns, "c", "demo.vocab")
        }
    }

    // ---- OntoMapperPlugin & KotlinSourceSetWiring ----

    class FakeJvmSourceSet(private val setName: String, project: Project) : Named {
        override fun getName(): String = setName
        val kotlin: SourceDirectorySet = project.objects.sourceDirectorySet(setName, setName)
    }

    class FakeJvmKotlinExtension(val sourceSets: NamedDomainObjectContainer<FakeJvmSourceSet>)

    @Test
    fun `OntoMapperPlugin rejects invalid ontology names and wires multiplatform failure when no JVM target exists`() {
        val project = ProjectBuilder.builder().withProjectDir(dir).build()
        project.pluginManager.apply(OntoMapperPlugin::class.java)
        val ontologies = project.extensions.getByType(OntoMapperExtension::class.java).ontologies
        assertFailsWith<Exception> { ontologies.create("1invalid") }

        // Multiplatform with NO JVM target fails on evaluate()
        val kmpProject = ProjectBuilder.builder().withProjectDir(File(dir, "kmp").apply { mkdirs() }).build()
        val targets = kmpProject.objects.domainObjectContainer(PluginRobustnessTest.FakeTarget::class.java)
        val generated = kmpProject.layout.buildDirectory.dir("generated/kastor")
        KotlinSourceSetWiring.wireMultiplatform(kmpProject, PluginRobustnessTest.FakeKotlinExtension(targets), generated)
        val evalErr = assertFailsWith<Exception> { (kmpProject as ProjectInternal).evaluate() }
        val evalMessages = generateSequence<Throwable>(evalErr) { it.cause }.mapNotNull { it.message }.joinToString(" | ")
        assertTrue("no JVM target found" in evalMessages, evalMessages)

        // JVM wiring adds generated directory to 'main' source set and skips 'test'
        val jvmProject = ProjectBuilder.builder().withProjectDir(File(dir, "jvm").apply { mkdirs() }).build()
        val jvmSets = jvmProject.objects.domainObjectContainer(FakeJvmSourceSet::class.java) { setName ->
            FakeJvmSourceSet(setName, jvmProject)
        }
        val mainSet = jvmSets.create("main")
        val testSet = jvmSets.create("test")
        val jvmGen = jvmProject.layout.buildDirectory.dir("generated/kastor")
        KotlinSourceSetWiring.wireJvm(jvmProject, FakeJvmKotlinExtension(jvmSets), jvmGen)
        assertTrue(jvmGen.get().asFile in mainSet.kotlin.srcDirs)
        assertFalse(jvmGen.get().asFile in testSet.kotlin.srcDirs)

        // JVM wiring without 'main' source set fails on evaluate()
        val noMainProject = ProjectBuilder.builder().withProjectDir(File(dir, "nomain").apply { mkdirs() }).build()
        val emptySets = noMainProject.objects.domainObjectContainer(FakeJvmSourceSet::class.java) { setName ->
            FakeJvmSourceSet(setName, noMainProject)
        }
        KotlinSourceSetWiring.wireJvm(noMainProject, FakeJvmKotlinExtension(emptySets), noMainProject.layout.buildDirectory.dir("gen"))
        val noMainErr = assertFailsWith<Exception> { (noMainProject as ProjectInternal).evaluate() }
        val noMainMsg = generateSequence<Throwable>(noMainErr) { it.cause }.mapNotNull { it.message }.joinToString(" | ")
        assertTrue("Kotlin source set 'main' not found" in noMainMsg, noMainMsg)
    }
}
