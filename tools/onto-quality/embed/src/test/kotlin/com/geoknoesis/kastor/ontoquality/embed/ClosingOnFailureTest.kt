// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

/** The cleanup [OnnxEmbeddingModel] runs when reading its half-initialised native session fails. */
class ClosingOnFailureTest {
    private class Resource(val name: String, val log: MutableList<String>, val failure: Exception? = null) : AutoCloseable {
        override fun close() {
            log += name
            failure?.let { throw it }
        }
    }

    @Test
    fun `nothing is closed when the block succeeds`() {
        val log = mutableListOf<String>()
        assertEquals(listOf("input_ids"), closingOnFailure(Resource("tokenizer", log), Resource("session", log)) { listOf("input_ids") })
        assertEquals(emptyList(), log)
    }

    @Test
    fun `every resource is closed in order when the block throws, and the failure is rethrown`() {
        val log = mutableListOf<String>()
        val inputNamesFailure = IllegalStateException("OrtException: session.inputNames")
        val closeFailure = IllegalStateException("tokenizer close")
        val thrown =
            assertFailsWith<IllegalStateException> {
                closingOnFailure(Resource("tokenizer", log, closeFailure), Resource("session", log)) { throw inputNamesFailure }
            }
        assertSame(inputNamesFailure, thrown)
        assertEquals(listOf("tokenizer", "session"), log, "a failing close does not keep the session open")
        assertEquals(listOf<Throwable>(closeFailure), thrown.suppressed.toList())
    }

    @Test
    fun `closeAllOnExit closes all resources even when an earlier close throws`() {
        val log = mutableListOf<String>()
        val f0 = IllegalStateException("tensor0 close")
        val f2 = IllegalStateException("tensor2 close")
        val thrown =
            assertFailsWith<IllegalStateException> {
                closeAllOnExit(listOf(Resource("t0", log, f0), Resource("t1", log), Resource("t2", log, f2))) {
                    "ok"
                }
            }
        assertSame(f0, thrown)
        assertEquals(listOf("t0", "t1", "t2"), log)
        assertEquals(listOf<Throwable>(f2), thrown.suppressed.toList())
    }

    @Test
    fun `closeAllOnExit preserves the primary exception and attaches all close failures as suppressed`() {
        val log = mutableListOf<String>()
        val primary = IllegalStateException("OrtException: run failed")
        val f0 = IllegalStateException("t0 close")
        val f1 = IllegalStateException("t1 close")
        val thrown =
            assertFailsWith<IllegalStateException> {
                closeAllOnExit(listOf(Resource("t0", log, f0), Resource("t1", log, f1), Resource("t2", log))) {
                    throw primary
                }
            }
        assertSame(primary, thrown)
        assertEquals(listOf("t0", "t1", "t2"), log)
        assertEquals(listOf<Throwable>(f0, f1), thrown.suppressed.toList())
    }
}
