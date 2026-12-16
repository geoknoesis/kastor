// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql

import com.geoknoesis.kastor.rdf.*

/**
 * SPARQL provider implementation for the RDF API.
 *
 * Repository options are read by [SparqlEndpointConfig.fromOptions] (`location`, timeouts, size
 * limits, credentials, `header.<Name>`, request methods, batch size).
 */
public class SparqlProvider : RdfProvider {

    public override val id: String = "sparql"

    public override val name: String = "SPARQL Repository"

    /**
     * The Kastor version of this module: the `Implementation-Version` of its jar manifest, or `"development"` when
     * the classes are not loaded from the built jar (a build directory, a shaded jar without the manifest).
     */
    public override val version: String = SparqlProvider::class.java.`package`?.implementationVersion ?: DEVELOPMENT_VERSION

    public override fun variants(): List<RdfVariant> {
        return listOf(RdfVariant("sparql", "Remote SPARQL endpoint"))
    }

    public override fun createRepository(variantId: String, config: RdfConfig): RdfRepository {
        return when (variantId) {
            "sparql" -> SparqlRepository(SparqlEndpointConfig.fromOptions(config.options))
            else -> throw IllegalArgumentException("Unsupported SPARQL repository variant: $variantId")
        }
    }

    /**
     * Capabilities of this HTTP adapter (SPARQL 1.1 Protocol, JSON results, no RDF 1.2 terms,
     * no transactions). The remote server may support more; it is not probed.
     */
    public override fun getCapabilities(variantId: String?): ProviderCapabilities = SPARQL_ENDPOINT_CAPABILITIES

    public override fun getProviderCategory(): ProviderCategory = ProviderCategory.SPARQL_ENDPOINT

    /** Feature flags derived from [getCapabilities], so both views always agree. */
    public override fun getDetailedCapabilities(variantId: String?): DetailedProviderCapabilities {
        val basic = getCapabilities(variantId)
        return DetailedProviderCapabilities(
            basic = basic,
            providerCategory = getProviderCategory(),
            supportedSparqlFeatures = mapOf(
                "RDF-star" to basic.supportsRdfStar,
                "Federation" to basic.supportsFederation,
                "Property Paths" to basic.supportsPropertyPaths,
                "Aggregation" to basic.supportsAggregation,
                "Subqueries" to basic.supportsSubSelect,
                "Named Graphs" to basic.supportsNamedGraphs,
                "Updates" to basic.supportsUpdates,
                "Transactions" to basic.supportsTransactions,
            ),
            customExtensionFunctions = emptyList(),
            limitations = listOf(
                "CONSTRUCT and DESCRIBE require an RDF parsing provider (such as Jena or RDF4J) on the classpath",
                "No transactions",
                "Sandboxed (untrusted) SPARQL queries (SELECT, ASK, CONSTRUCT, DESCRIBE) are refused: the endpoint, not Kastor, evaluates them",
            ),
        )
    }
}

/** [SparqlProvider.version] when no jar manifest names the version. */
internal const val DEVELOPMENT_VERSION = "development"
