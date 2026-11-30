// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CoreModelValueContractTest {

    private fun <T : Any> assertValueContract(base: T, same: T, diffs: List<T>, name: String) {
        assertEquals(base, base)
        assertEquals(base, same)
        assertEquals(base.hashCode(), same.hashCode())
        assertNotEquals(base, null)
        assertNotEquals(base, "other")
        assertTrue(base.toString().contains(name), base.toString())
        for (diff in diffs) {
            assertNotEquals(base, diff)
        }
    }

    @Test
    fun `RdfVariant equals hashCode toString copy`() {
        val base = RdfVariant("mem", "In-memory", mapOf("a" to "1"))
        assertValueContract(
            base,
            base.copy(),
            listOf(base.copy(id = "disk"), base.copy(description = "x"), base.copy(defaultOptions = emptyMap())),
            "RdfVariant(",
        )
    }

    @Test
    fun `ProviderRequirements equals hashCode toString copy`() {
        val base = ProviderRequirements(
            providerCategory = ProviderCategory.RDF_STORE,
            supportsInference = true,
            supportsTransactions = true,
            supportsNamedGraphs = true,
            supportsUpdates = true,
            supportsRdfStar = false,
            supportsFederation = false,
            supportsServiceDescription = false,
        )
        assertValueContract(
            base,
            base.copy(),
            listOf(
                base.copy(providerCategory = ProviderCategory.REASONER),
                base.copy(supportsInference = false),
                base.copy(supportsTransactions = false),
                base.copy(supportsNamedGraphs = false),
                base.copy(supportsUpdates = false),
                base.copy(supportsRdfStar = true),
                base.copy(supportsFederation = true),
                base.copy(supportsServiceDescription = true),
            ),
            "ProviderRequirements(",
        )
    }

    @Test
    fun `SparqlExtensionFunction equals hashCode toString copy`() {
        val base = SparqlExtensionFunction("urn:fn:1", "fn1", "desc", listOf("xsd:string"), "xsd:int", false, true)
        assertValueContract(
            base,
            base.copy(),
            listOf(
                base.copy(iri = "urn:fn:2"),
                base.copy(name = "fn2"),
                base.copy(description = "d2"),
                base.copy(argumentTypes = emptyList()),
                base.copy(returnType = null),
                base.copy(isAggregate = true),
                base.copy(isBuiltIn = false),
            ),
            "SparqlExtensionFunction(",
        )
    }

    @Test
    fun `PerformanceMetrics and DetailedProviderCapabilities equals hashCode toString copy`() {
        val metrics = PerformanceMetrics(10, 1000L, 12.5, 4, 4096L)
        assertValueContract(
            metrics,
            metrics.copy(),
            listOf(
                metrics.copy(maxQueryComplexity = 20),
                metrics.copy(maxResultSize = 2000L),
                metrics.copy(averageResponseTime = 99.0),
                metrics.copy(concurrentQueryLimit = 8),
                metrics.copy(memoryUsageLimit = 8192L),
            ),
            "PerformanceMetrics(",
        )

        val caps = DetailedProviderCapabilities(
            basic = ProviderCapabilities(),
            providerCategory = ProviderCategory.RDF_STORE,
            supportedSparqlFeatures = mapOf("paths" to true),
            sparqlFeatures = setOf(SparqlFeature.PROPERTY_PATHS),
            customExtensionFunctions = emptyList(),
            performanceMetrics = metrics,
            limitations = listOf("none"),
        )
        assertValueContract(
            caps,
            caps.copy(),
            listOf(
                caps.copy(basic = ProviderCapabilities(rdfVersion = "1.2")),
                caps.copy(providerCategory = ProviderCategory.SPARQL_ENDPOINT),
                caps.copy(supportedSparqlFeatures = emptyMap()),
                caps.copy(sparqlFeatures = emptySet()),
                caps.copy(customExtensionFunctions = listOf(SparqlExtensionFunction("urn:f", "f", "d"))),
                caps.copy(performanceMetrics = null),
                caps.copy(limitations = emptyList()),
            ),
            "DetailedProviderCapabilities(",
        )
    }

    @Test
    fun `ParseErrorDetails equals hashCode toString copy`() {
        val cause = IllegalStateException("boom")
        val base = ParseErrorDetails("bad", 3, 7, "snippet", "TURTLE", cause)
        assertValueContract(
            base,
            base.copy(),
            listOf(
                base.copy(message = "other"),
                base.copy(line = 4),
                base.copy(column = 8),
                base.copy(snippet = null),
                base.copy(format = "JSON-LD"),
                base.copy(cause = null),
            ),
            "Parse error in TURTLE",
        )
    }
}
