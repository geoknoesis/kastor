// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class ConfigAndExceptionContractsTest {

    @Test
    fun `ProviderCapabilities copy equals hashCode and toString cover all properties`() {
        val base = ProviderCapabilities()
        assertEquals(base, base)
        assertEquals(base, base.copy())
        assertEquals(base.hashCode(), base.copy().hashCode())
        assertFalse(base.equals("other"))
        assertFalse(base.equals(null))
        assertTrue(base.toString().startsWith("ProviderCapabilities("))

        val extFn = SparqlExtensionFunction("urn:fn:1", "fn1", "desc")
        val variants = listOf(
            base.copy(rdfVersion = "1.2"),
            base.copy(supportsTripleTerms = true),
            base.copy(supportsInference = true),
            base.copy(supportsTransactions = true),
            base.copy(supportsNamedGraphs = true),
            base.copy(supportsUpdates = true),
            base.copy(supportsRdfStar = true),
            base.copy(supportsShacl = true),
            base.copy(maxMemoryUsage = 1024L),
            base.copy(sparqlVersion = "1.2"),
            base.copy(supportsPropertyPaths = true),
            base.copy(supportsAggregation = true),
            base.copy(supportsSubSelect = true),
            base.copy(supportsFederation = true),
            base.copy(supportsVersionDeclaration = true),
            base.copy(supportsServiceDescription = true),
            base.copy(supportedLanguages = listOf("SPARQL")),
            base.copy(supportedResultFormats = listOf("json")),
            base.copy(supportedInputFormats = listOf("TURTLE")),
            base.copy(supportedOutputFormats = listOf("TURTLE")),
            base.copy(extensionFunctions = listOf(extFn)),
            base.copy(entailmentRegimes = listOf("RDFS")),
            base.copy(namedGraphs = listOf("urn:g:1")),
            base.copy(defaultGraphs = listOf("urn:g:0")),
            base.copy(sparqlFeatures = setOf(SparqlFeature.VERSION_DECLARATION)),
            base.copy(supportsBaseDirection = true),
        )
        for (variant in variants) {
            assertNotEquals(base, variant)
            assertEquals(variant, variant.copy())
            assertEquals(variant.hashCode(), variant.copy().hashCode())
        }
    }

    @Test
    fun `RdfConfig copy equals hashCode and toString cover all properties`() {
        val base = RdfConfig()
        assertEquals(base, base)
        assertEquals(base, base.copy())
        assertEquals(base.hashCode(), base.copy().hashCode())
        assertFalse(base.equals("other"))
        assertFalse(base.equals(null))
        assertTrue("options=<redacted>" in base.toString())

        val req = ProviderRequirements(supportsTransactions = true)
        val full = RdfConfig(
            providerId = "jena",
            variantId = "memory",
            options = mapOf("k" to "v"),
            requirements = req,
        )
        assertEquals(full, full.copy())
        assertEquals(full.hashCode(), full.copy().hashCode())
        assertNotEquals(full, full.copy(providerId = "rdf4j"))
        assertNotEquals(full, full.copy(variantId = "tdb2"))
        assertNotEquals(full, full.copy(options = emptyMap()))
        assertNotEquals(full, full.copy(requirements = null))
    }

    @Test
    fun `SerializationOptions copy equals hashCode and toString cover all properties`() {
        val base = SerializationOptions()
        assertEquals(base, base)
        assertEquals(base, base.copy())
        assertEquals(base.hashCode(), base.copy().hashCode())
        assertFalse(base.equals("other"))
        assertFalse(base.equals(null))
        assertTrue(base.toString().startsWith("SerializationOptions("))

        val full = SerializationOptions(
            prettyPrint = false,
            baseUri = "https://example.test/",
            prefixMappings = mapOf("ex" to "https://example.test/"),
            useAbbreviatedSyntax = false,
            lineWidth = 120,
            jsonLdContext = "{}",
            jsonLdCompact = true,
            jsonLdFrame = "{}",
        )
        assertEquals(full, full.copy())
        assertEquals(full.hashCode(), full.copy().hashCode())
        assertNotEquals(full, full.copy(prettyPrint = true))
        assertNotEquals(full, full.copy(baseUri = null))
        assertNotEquals(full, full.copy(prefixMappings = emptyMap()))
        assertNotEquals(full, full.copy(useAbbreviatedSyntax = true))
        assertNotEquals(full, full.copy(lineWidth = 80))
        assertNotEquals(full, full.copy(jsonLdContext = null))
        assertNotEquals(full, full.copy(jsonLdCompact = false))
        assertNotEquals(full, full.copy(jsonLdFrame = null))
    }

    @Test
    fun `UrlLoadOptions copy equals hashCode and toString cover all properties`() {
        val base = UrlLoadOptions.DEFAULT
        assertEquals(base, base)
        assertEquals(base, base.copy())
        assertEquals(base.hashCode(), base.copy().hashCode())
        assertFalse(base.equals("other"))
        assertFalse(base.equals(null))
        assertTrue(base.toString().startsWith("UrlLoadOptions("))

        val customRedirect = UrlRedirectPolicy { _, _ -> false }
        val customAddress = UrlAddressPolicy { _ -> false }
        assertNotEquals(base, base.copy(allowedSchemes = setOf("https")))
        assertNotEquals(base, base.copy(maxBytes = 1024L))
        assertNotEquals(base, base.copy(connectTimeoutMillis = 1_000))
        assertNotEquals(base, base.copy(readTimeoutMillis = 2_000))
        assertNotEquals(base, base.copy(totalTimeoutMillis = 5_000L))
        assertNotEquals(base, base.copy(redirectPolicy = customRedirect))
        assertNotEquals(base, base.copy(addressPolicy = customAddress))
    }

    @Test
    fun `RdfFormatException subclasses preserve details and context without data-class semantics`() {
        val details = ParseErrorDetails(
            message = "bad token",
            line = 1,
            column = 2,
            snippet = "a b c",
            format = "TURTLE",
        )
        val parseErr = RdfFormatException.ParseError(details)
        assertEquals(details, parseErr.parseError)
        assertEquals("TURTLE", parseErr.context?.get("format"))
        assertEquals(1, parseErr.context?.get("line"))

        val unsupported = RdfFormatException.UnsupportedFormat("FOO", listOf("TURTLE", "JSON-LD"))
        assertEquals("FOO", unsupported.format)
        assertEquals(listOf("TURTLE", "JSON-LD"), unsupported.availableFormats)
        assertEquals("FOO", unsupported.context?.get("format"))
    }
}
