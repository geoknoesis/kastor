// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class SerializationOptionsTest {

    @Test
    fun `mutating Builder after build does not mutate previously built SerializationOptions`() {
        val builder = SerializationOptions.Builder()
        builder.prefix("ex", "http://example.org/")
        val built = builder.build()

        // Mutate the builder after build()
        builder.prefix("other", "http://other.example/")
        builder.prefixMappings["ex"] = "http://mutated.example/"
        builder.prettyPrint = false

        assertEquals(mapOf("ex" to "http://example.org/"), built.prefixMappings)
        assertFalse(built.prefixMappings.containsKey("other"))
        assertEquals(true, built.prettyPrint)
    }
}
