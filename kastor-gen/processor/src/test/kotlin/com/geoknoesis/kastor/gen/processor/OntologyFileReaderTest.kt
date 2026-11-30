// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor

import com.geoknoesis.kastor.gen.processor.api.exceptions.FileNotFoundException
import com.geoknoesis.kastor.gen.processor.internal.core.OntologyFileReader
import com.geoknoesis.kastor.gen.processor.internal.core.OntologyProcessor
import com.geoknoesis.kastor.gen.processor.testing.RecordingLogger
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class OntologyFileReaderTest {

    @TempDir
    lateinit var dir: File

    private val shapes = """
        @prefix sh: <http://www.w3.org/ns/shacl#> .
        @prefix ex: <https://example.test/> .
        ex:S a sh:NodeShape ; sh:targetClass ex:Thing .
    """.trimIndent()

    @Test
    fun `relative ontology paths resolve against the annotated file's source set resources`() {
        val source = File(dir, "src/main/kotlin/demo/Model.kt").apply { parentFile.mkdirs(); writeText("package demo") }
        File(dir, "src/main/resources/ontology/shapes.ttl").apply { parentFile.mkdirs(); writeText(shapes) }

        val model = OntologyFileReader(RecordingLogger()).loadOntologyModel("ontology/shapes.ttl", near = source)
        assertEquals(listOf("https://example.test/Thing"), model.shapes.map { it.targetClass })
    }

    @Test
    fun `configured search roots are used and a missing file names the locations tried`() {
        val roots = File(dir, "extra").apply { mkdirs() }
        File(roots, "shapes.ttl").writeText(shapes)
        val reader = OntologyFileReader(RecordingLogger(), listOf(roots))
        assertEquals(1, reader.loadOntologyModel("shapes.ttl").shapes.size)

        val logger = RecordingLogger()
        val e = assertFailsWith<FileNotFoundException> { OntologyFileReader(logger, listOf(roots)).loadOntologyModel("missing.ttl") }
        assertTrue(e.cause!!.message!!.contains(File(roots, "missing.ttl").path), e.cause?.message)
        assertTrue(logger.errors.isEmpty(), "the processor reports it at the annotated symbol: ${logger.errors}")
    }

    @Test
    fun `a package directory named src is not mistaken for the source root`() {
        val source = File(dir, "proj/src/main/kotlin/src/app/Model.kt").apply { parentFile.mkdirs(); writeText("package src.app") }
        File(dir, "proj/src/main/resources/shapes.ttl").apply { parentFile.mkdirs(); writeText(shapes) }

        val reader = OntologyFileReader(RecordingLogger())
        val first = reader.candidates("shapes.ttl", source).first()
        assertEquals(File(dir, "proj/src/main/resources/shapes.ttl").canonicalFile, first.canonicalFile)
        assertEquals(1, reader.loadOntologyModel("shapes.ttl", near = source).shapes.size)
    }

    @Test
    fun `absolute paths are rejected by default and permitted only when explicitly opted in`() {
        val outside = File(dir, "abs/shapes.ttl").apply { parentFile.mkdirs(); writeText(shapes) }
        val strict = OntologyFileReader(RecordingLogger(), listOf(File(dir, "resources")))
        val e = assertFailsWith<IllegalArgumentException> { strict.loadOntologyModel(outside.absolutePath) }
        assertTrue(OntologyProcessor.ALLOW_ABSOLUTE_PATHS_OPTION in e.message!!, e.message)

        val optedIn = OntologyFileReader(RecordingLogger(), allowAbsolutePaths = true)
        assertEquals(1, optedIn.loadOntologyModel(outside.absolutePath).shapes.size)
    }

    @Test
    fun `relative traversal paths cannot escape allowed roots`() {
        val root = File(dir, "proj/resources").apply { mkdirs() }
        File(dir, "outside.ttl").writeText(shapes)
        val reader = OntologyFileReader(RecordingLogger(), listOf(root))
        for (escaping in listOf("../../outside.ttl", "sub/../../../outside.ttl", "../outside.ttl")) {
            val e = assertFailsWith<IllegalArgumentException>(escaping) { reader.loadOntologyModel(escaping) }
            assertTrue("escapes" in e.message!!, e.message)
        }
    }

    @Test
    fun `symlinks inside an allowed root pointing outside the root are rejected`() {
        val root = File(dir, "allowed").apply { mkdirs() }
        val outside = File(dir, "secret.ttl").apply { writeText(shapes) }
        val link = File(root, "link.ttl")
        val created = runCatching { Files.createSymbolicLink(link.toPath(), outside.toPath()) }.isSuccess
        Assumptions.assumeTrue(created, "OS does not permit unprivileged symlink creation")

        val reader = OntologyFileReader(RecordingLogger(), listOf(root))
        val e = assertFailsWith<IllegalArgumentException> { reader.loadOntologyModel("link.ttl") }
        assertTrue("outside allowed root" in e.message!!, e.message)
    }
}
