// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.cli

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.TripleTerm
import com.geoknoesis.kastor.rdf.provider.MemoryGraph
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

class CliCoverageTest {

    private fun runCaptured(args: List<String>, runtime: CliRuntime = CliRuntime()): Triple<Int, String, String> {
        val outBuf = ByteArrayOutputStream()
        val errBuf = ByteArrayOutputStream()
        val code = runCli(args, PrintStream(outBuf, true, Charsets.UTF_8), PrintStream(errBuf, true, Charsets.UTF_8), runtime)
        return Triple(code, outBuf.toString(Charsets.UTF_8), errBuf.toString(Charsets.UTF_8))
    }

    @Test
    fun `CommandArguments and DiffArguments cover option parsing, terminators, and validation errors`() {
        val parsed = CommandArguments(listOf("--base=http://example.org/", "--", "--weird-file.ttl"), mapOf(CommandArguments.BASE))
        assertEquals("http://example.org/", parsed.baseIri())
        assertEquals(listOf("--weird-file.ttl"), parsed.positional)

        assertThrows(CliError::class.java) { CommandArguments(listOf("--base"), mapOf(CommandArguments.BASE)) }
        assertThrows(CliError::class.java) { CommandArguments(listOf("--unknown"), mapOf(CommandArguments.BASE)) }
        assertThrows(CliError::class.java) { CommandArguments(listOf("--base", "relative/path"), mapOf(CommandArguments.BASE)).baseIri() }
        assertThrows(CliError::class.java) { CommandArguments(listOf("--base", "http://bad space"), mapOf(CommandArguments.BASE)).baseIri() }

        val unbounded = DiffArguments(listOf("--timeout", "0", "--max-search-states=0", "a.ttl", "b.ttl"))
        assertNull(unbounded.timeout)
        assertNull(unbounded.maxSearchStates)
        val bounded = DiffArguments(listOf("--timeout=15", "--max-search-states", "250", "a.ttl", "b.ttl", "TURTLE"))
        assertEquals(Duration.ofSeconds(15), bounded.timeout)
        assertEquals(250, bounded.maxSearchStates)

        assertThrows(CliError::class.java) { DiffArguments(listOf("only-one.ttl")) }
        assertThrows(CliError::class.java) { DiffArguments(listOf("a.ttl", "b.ttl", "TURTLE", "extra")) }
        assertThrows(CliError::class.java) { DiffArguments(listOf("--timeout", "-1", "a.ttl", "b.ttl")) }
        assertThrows(CliError::class.java) { DiffArguments(listOf("--max-search-states", "abc", "a.ttl", "b.ttl")) }
        assertThrows(CliError::class.java) { FileArguments(emptyList()) }
    }

    @Test
    fun `runCli covers help variants, unknown commands, oneLine escaping, and ParsedInput quad view`(@TempDir dir: Path) {
        assertEquals(EXIT_USAGE, runCaptured(emptyList()).first)
        assertEquals(EXIT_OK, runCaptured(listOf("help")).first)
        assertEquals(EXIT_OK, runCaptured(listOf("--help")).first)
        assertEquals(EXIT_OK, runCaptured(listOf("-h")).first)
        assertEquals(EXIT_USAGE, runCaptured(listOf("help", "extra")).first)
        for (cmd in listOf("parse", "to-turtle", "diff")) {
            val (code, stdout, _) = runCaptured(listOf(cmd, "--help"))
            assertEquals(EXIT_OK, code, cmd)
            assertTrue(stdout.contains("Usage: kastor-rdf $cmd"), stdout)
        }
        val (unknownCode, _, errText) = runCaptured(listOf("no-such-cmd"))
        assertEquals(EXIT_USAGE, unknownCode)
        assertTrue(errText.contains("Unknown command: no-such-cmd"), errText)

        // Control and bidi characters are escaped cleanly by oneLine.
        val escaped = oneLine("line1\n\u001B[31mred\u202Etxt")
        assertFalse(escaped.contains('\u001B'))
        assertTrue(escaped.contains("\\u001B"), escaped)
        assertTrue(escaped.contains("\\u202E"), escaped)

        // Runtime failure exits with EXIT_RUNTIME_ERROR.
        val failingFile = dir.resolve("a.ttl").also { Files.writeString(it, "") }
        val failRuntime = CliRuntime(open = { throw RuntimeException("boom\nbad") })
        val (failCode, _, failErr) = runCaptured(listOf("parse", failingFile.toString()), failRuntime)
        assertEquals(EXIT_RUNTIME_ERROR, failCode)
        assertTrue(failErr.contains("RuntimeException"), failErr)

        // ParsedInput.asQuadGraph().hasTriple covers default, named, and non-matching branches.
        val t1 = RdfTriple(Iri("urn:s"), Iri("urn:p"), Literal("v"))
        val g1 = Iri("urn:g")
        val input = ParsedInput(MemoryGraph(listOf(t1)), mapOf(g1 to MemoryGraph(listOf(t1))))
        val quadGraph = input.asQuadGraph()
        assertEquals(2, quadGraph.size())
        assertEquals(2, quadGraph.getTriples().size)
        for (qt in quadGraph.getTriples()) {
            assertTrue(quadGraph.hasTriple(qt))
        }
        assertFalse(quadGraph.hasTriple(t1))
        assertFalse(quadGraph.hasTriple(RdfTriple(g1, Iri("urn:other"), TripleTerm(t1))))
    }
}
