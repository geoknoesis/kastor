// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

import com.geoknoesis.kastor.rdf.provider.MemoryRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class RdfProviderDiscoveryTest {

    private class CustomProvider(
        override val id: String,
        private val variantList: List<RdfVariant>,
        private val inferenceVariants: Set<String> = emptySet(),
        private val category: ProviderCategory = ProviderCategory.RDF_STORE,
        override val priority: Int = 100,
    ) : RdfProvider {
        override val name: String = "Custom $id"
        override val version: String = "1.0"
        var lastVariantId: String? = null
        var lastLocation: String? = null

        override fun variants(): List<RdfVariant> = variantList

        override fun createRepository(variantId: String, config: RdfConfig): RdfRepository {
            lastVariantId = variantId
            lastLocation = config.options["location"]
            return MemoryRepository(config)
        }

        override fun getCapabilities(variantId: String?): ProviderCapabilities = ProviderCapabilities(
            supportsInference = variantId != null && variantId in inferenceVariants,
            supportsTransactions = true,
            supportsNamedGraphs = true,
        )

        override fun getProviderCategory(): ProviderCategory = category
    }

    @Test
    fun `Rdf memoryWithInference discovers custom inference-capable provider by capability`() {
        val custom = CustomProvider(
            id = "custom-store",
            variantList = listOf(
                RdfVariant("memory", "In-memory"),
                RdfVariant("memory-owl", "In-memory OWL inference"),
            ),
            inferenceVariants = setOf("memory-owl"),
        )
        val registry = DefaultProviderRegistry(autoDiscover = false).apply { register(custom) }
        RdfProviderRegistry.setDelegate(registry)
        try {
            Rdf.memoryWithInference().close()
            assertEquals("memory-owl", custom.lastVariantId)
        } finally {
            RdfProviderRegistry.resetDelegate()
        }
    }

    @Test
    fun `Rdf persistent discovers custom persistent provider and ignores SPARQL endpoints`() {
        val endpoint = CustomProvider(
            id = "remote-sparql",
            variantList = listOf(RdfVariant("endpoint", "Remote")),
            category = ProviderCategory.SPARQL_ENDPOINT,
            priority = 200,
        )
        val custom = CustomProvider(
            id = "lmdb-store",
            variantList = listOf(
                RdfVariant("memory", "In-memory"),
                RdfVariant("lmdb", "LMDB disk store"),
            ),
            priority = 80,
        )
        val registry = DefaultProviderRegistry(autoDiscover = false).apply {
            register(endpoint)
            register(custom)
        }
        RdfProviderRegistry.setDelegate(registry)
        try {
            Rdf.persistent("/tmp/kastor-lmdb").close()
            assertEquals("lmdb", custom.lastVariantId)
            assertEquals("/tmp/kastor-lmdb", custom.lastLocation)
        } finally {
            RdfProviderRegistry.resetDelegate()
        }
    }

    @Test
    fun `Rdf memoryWithInference and persistent throw PROVIDER_NOT_FOUND when no eligible provider exists`() {
        val registry = DefaultProviderRegistry(autoDiscover = false)
        RdfProviderRegistry.setDelegate(registry)
        try {
            val infErr = assertThrows(RdfProviderException::class.java) { Rdf.memoryWithInference() }
            assertEquals(RdfErrorCode.PROVIDER_NOT_FOUND, infErr.errorCode)
            val persErr = assertThrows(RdfProviderException::class.java) { Rdf.persistent("data") }
            assertEquals(RdfErrorCode.PROVIDER_NOT_FOUND, persErr.errorCode)
        } finally {
            RdfProviderRegistry.resetDelegate()
        }
    }
}
