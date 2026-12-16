// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.starter.rdf4j

import com.geoknoesis.kastor.rdf.RdfConfig
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfRepository
import com.geoknoesis.kastor.rdf.rdf4j.Rdf4jProvider
import com.geoknoesis.kastor.rdf.shacl.ShaclValidator
import com.geoknoesis.kastor.rdf.shacl.ValidationConfig
import com.geoknoesis.kastor.rdf.shacl.ValidationProfile
import com.geoknoesis.kastor.rdf.shacl.ValidationReport
import com.geoknoesis.kastor.rdf.shacl.ValidatorRegistry
import com.geoknoesis.kastor.rdf.sparql.SparqlRepository
import com.geoknoesis.kastor.rdf.sparql.SparqlEndpointConfig
import java.nio.file.Path

/**
 * One-dependency convenience facade for the Eclipse RDF4J Kastor RDF stack (`rdf-core`, `rdf-rdf4j`,
 * `rdf-sparql`, and `rdf-shacl-validation`).
 *
 * Designed for both Kotlin and Java 21 callers who want zero-ceremony in-memory, RDFS-inferred,
 * NativeStore-persistent, remote SPARQL, and native SHACL 1.2 validation entrypoints from a single dependency.
 */
public object KastorRdf4j {
    private val rdf4jProvider: Rdf4jProvider = Rdf4jProvider()

    /** Returns the bundled Eclipse RDF4J [Rdf4jProvider] SPI instance. */
    @JvmStatic
    public fun provider(): Rdf4jProvider = rdf4jProvider

    /** Creates a fresh in-memory Eclipse RDF4J [RdfRepository]. */
    @JvmStatic
    public fun memory(): RdfRepository =
        rdf4jProvider.createRepository("memory", RdfConfig(providerId = "rdf4j", variantId = "memory"))

    /** Creates an in-memory Eclipse RDF4J [RdfRepository] with RDFS inference enabled. */
    @JvmStatic
    public fun memoryWithRdfs(): RdfRepository =
        rdf4jProvider.createRepository("memory-rdfs", RdfConfig(providerId = "rdf4j", variantId = "memory-rdfs"))

    /** Opens or creates a persistent Eclipse RDF4J NativeStore [RdfRepository] stored in [directory]. */
    @JvmStatic
    public fun persistent(directory: Path): RdfRepository =
        rdf4jProvider.createRepository(
            "native",
            RdfConfig(
                providerId = "rdf4j",
                variantId = "native",
                options = mapOf("location" to directory.toAbsolutePath().toString()),
            ),
        )

    /** Opens a hardened remote HTTP SPARQL 1.1/1.2 [SparqlRepository] for [endpointUrl]. */
    @JvmStatic
    public fun remoteEndpoint(endpointUrl: String): SparqlRepository =
        SparqlRepository(SparqlEndpointConfig(endpoint = endpointUrl))

    /** Opens a hardened remote HTTP SPARQL 1.1/1.2 [SparqlRepository] with explicit [config]. */
    @JvmStatic
    public fun remoteEndpoint(config: SparqlEndpointConfig): SparqlRepository =
        SparqlRepository(config)

    /** Creates a native W3C SHACL 1.2 [ShaclValidator] configured with [config]. */
    @JvmStatic
    @JvmOverloads
    public fun validator(config: ValidationConfig = ValidationConfig(profile = ValidationProfile.SHACL_CORE)): ShaclValidator =
        ValidatorRegistry.createValidator(config)

    /** Validates [dataGraph] against [shapesGraph] using the native W3C SHACL 1.2 validator. */
    @JvmStatic
    @JvmOverloads
    public fun validate(
        dataGraph: RdfGraph,
        shapesGraph: RdfGraph,
        config: ValidationConfig = ValidationConfig(profile = ValidationProfile.SHACL_CORE),
    ): ValidationReport = validator(config).validate(dataGraph, shapesGraph)
}
