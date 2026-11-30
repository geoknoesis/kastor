// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.reasoning

import com.geoknoesis.kastor.rdf.RdfErrorCode
import com.geoknoesis.kastor.rdf.RdfException
import com.geoknoesis.kastor.rdf.RdfExtensionException
import java.time.Duration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReasonerConfigAndExceptionTest {

    @Test
    fun `ReasoningException extends RdfExtensionException and preserves defaults`() {
        val defaultEx = ReasoningException("boom")
        assertTrue(defaultEx is RdfExtensionException)
        assertTrue(defaultEx is RdfException)
        assertEquals("boom", defaultEx.message)
        assertEquals(RdfErrorCode.EXTENSION_ERROR, defaultEx.errorCode)
        assertNull(defaultEx.cause)

        val cause = IllegalStateException("root")
        val customEx = ReasoningException("inference failed", RdfErrorCode.INFERENCE_ERROR, cause)
        assertEquals(RdfErrorCode.INFERENCE_ERROR, customEx.errorCode)
        assertEquals(cause, customEx.cause)
    }

    @Test
    fun `ReasonerConfig equals hashCode toString and copy cover all fields`() {
        val base = ReasonerConfig(reasonerType = ReasonerType.RDFS)
        assertEquals(base, base)
        assertEquals(base, base.copy())
        assertEquals(base.hashCode(), base.copy().hashCode())
        assertFalse(base.equals(null))
        assertFalse(base.equals("other"))
        assertTrue(base.toString().startsWith("ReasonerConfig("))

        val variants = listOf(
            base.copy(reasonerType = ReasonerType.OWL_EL),
            base.copy(enabledRules = emptySet()),
            base.copy(timeout = Duration.ofSeconds(30)),
            base.copy(includeAxioms = false),
            base.copy(customRules = listOf(CustomRule("r1", "(?x p ?y)", "(?y q ?x)"))),
            base.copy(parameters = mapOf("k" to "v")),
            base.copy(streamingMode = false),
            base.copy(batchSize = 500L),
            base.copy(maxMemoryUsage = 1024L),
            base.copy(enableIncrementalReasoning = true),
            base.copy(cacheResults = true),
            base.copy(materializationThreshold = 42L),
        )
        for (variant in variants) {
            assertNotEquals(base, variant)
        }
    }
}
