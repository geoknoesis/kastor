// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.explanation

import com.geoknoesis.kastor.rdf.shacl.ViolationSeverity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ExplanationOptionsTest {
    @Test
    fun `defaults and custom options validate positive bounds`() {
        val defaults = ExplanationOptions()
        assertEquals(50, defaults.maxFindings)
        assertEquals(ViolationSeverity.WARNING, defaults.minSeverity)
        assertEquals(12, defaults.batchSize)

        val custom = ExplanationOptions(maxFindings = 10, minSeverity = ViolationSeverity.INFO, batchSize = 4)
        assertEquals(10, custom.maxFindings)
        assertEquals(ViolationSeverity.INFO, custom.minSeverity)
        assertEquals(4, custom.batchSize)

        assertThrows(IllegalArgumentException::class.java) { ExplanationOptions(maxFindings = 0) }
        assertThrows(IllegalArgumentException::class.java) { ExplanationOptions(maxFindings = -3) }
        assertThrows(IllegalArgumentException::class.java) { ExplanationOptions(batchSize = 0) }
        assertThrows(IllegalArgumentException::class.java) { ExplanationOptions(batchSize = -1) }
    }

    @Test
    fun `isAtLeast orders all ViolationSeverity levels consistently`() {
        assertTrue(ViolationSeverity.VIOLATION.isAtLeast(ViolationSeverity.ERROR))
        assertTrue(ViolationSeverity.ERROR.isAtLeast(ViolationSeverity.VIOLATION))
        assertTrue(ViolationSeverity.VIOLATION.isAtLeast(ViolationSeverity.WARNING))
        assertTrue(ViolationSeverity.VIOLATION.isAtLeast(ViolationSeverity.INFO))
        assertTrue(ViolationSeverity.WARNING.isAtLeast(ViolationSeverity.WARNING))
        assertTrue(ViolationSeverity.WARNING.isAtLeast(ViolationSeverity.INFO))
        assertTrue(ViolationSeverity.WARNING.isAtLeast(ViolationSeverity.DEBUG))
        assertTrue(ViolationSeverity.INFO.isAtLeast(ViolationSeverity.TRACE))
        assertTrue(ViolationSeverity.DEBUG.isAtLeast(ViolationSeverity.INFO))
        assertTrue(ViolationSeverity.TRACE.isAtLeast(ViolationSeverity.INFO))

        assertFalse(ViolationSeverity.WARNING.isAtLeast(ViolationSeverity.VIOLATION))
        assertFalse(ViolationSeverity.WARNING.isAtLeast(ViolationSeverity.ERROR))
        assertFalse(ViolationSeverity.INFO.isAtLeast(ViolationSeverity.WARNING))
        assertFalse(ViolationSeverity.DEBUG.isAtLeast(ViolationSeverity.WARNING))
        assertFalse(ViolationSeverity.TRACE.isAtLeast(ViolationSeverity.VIOLATION))
    }

    @Test
    fun `TokenUsage validates non-negative counters`() {
        val usage = TokenUsage(inputTokens = 100, outputTokens = 50, totalTokens = 150, requestCount = 2)
        assertEquals(100, usage.inputTokens)
        assertEquals(50, usage.outputTokens)
        assertEquals(150, usage.totalTokens)
        assertEquals(2, usage.requestCount)

        val empty = TokenUsage()
        assertEquals(0, empty.requestCount)

        assertThrows(IllegalArgumentException::class.java) { TokenUsage(inputTokens = -1) }
        assertThrows(IllegalArgumentException::class.java) { TokenUsage(outputTokens = -1) }
        assertThrows(IllegalArgumentException::class.java) { TokenUsage(totalTokens = -1) }
        assertThrows(IllegalArgumentException::class.java) { TokenUsage(requestCount = -1) }

        val same = usage.copy()
        assertEquals(usage, usage)
        assertEquals(usage, same)
        assertEquals(usage.hashCode(), same.hashCode())
        assertTrue(usage.toString().contains("TokenUsage("))
        assertFalse(usage.equals("other"))
        assertFalse(usage == usage.copy(inputTokens = 99))
        assertFalse(usage == usage.copy(outputTokens = 49))
        assertFalse(usage == usage.copy(totalTokens = 149))
        assertFalse(usage == usage.copy(requestCount = 3))
    }
}
