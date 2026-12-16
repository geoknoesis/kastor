// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.starter.jena

import com.geoknoesis.kastor.rdf.RdfConfig
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfRepository
import com.geoknoesis.kastor.rdf.jena.JenaProvider
import com.geoknoesis.kastor.rdf.shacl.ShaclValidator
import com.geoknoesis.kastor.rdf.shacl.ValidationConfig
import com.geoknoesis.kastor.rdf.shacl.ValidationProfile
import com.geoknoesis.kastor.rdf.shacl.ValidationReport
import com.geoknoesis.kastor.rdf.shacl.ValidatorRegistry
import com.geoknoesis.kastor.rdf.sparql.SparqlRepository
import com.geoknoesis.kastor.rdf.sparql.SparqlEndpointConfig
import java.nio.file.Path

/**
 * One-dependency convenience facade for the Apache Jena Kastor RDF stack (`rdf-core`, `rdf-jena`,
 * `rdf-sparql`, and `rdf-shacl-validation`).
 *
 * Designed for both Kotlin and Java 21 callers who want zero-ceremony in-memory, RDFS-inferred,
 * TDB2-persistent, remote SPARQL, and native SHACL 1.2 validation entrypoints from a single dependency.
 */
public object KastorJena {
    private val jenaProvider: JenaProvider = JenaProvider()

    /** Returns the bundled Apache Jena [JenaProvider] SPI instance. */
    @JvmStatic
    public fun provider(): JenaProvider = jenaProvider

    /** Creates a fresh in-memory Apache Jena [RdfRepository]. */
    @JvmStatic
    public fun memory(): RdfRepository =
        jenaProvider.createRepository("memory", RdfConfig(providerId = "jena", variantId = "memory"))

    /** Creates an in-memory Apache Jena [RdfRepository] with RDFS inference enabled. */
    @JvmStatic
    public fun memoryWithRdfs(): RdfRepository =
        jenaProvider.createRepository("memory-inference", RdfConfig(providerId = "jena", variantId = "memory-inference"))

    /** Opens or creates a persistent Apache Jena TDB2 [RdfRepository] stored in [directory]. */
    @JvmStatic
    public fun persistent(directory: Path): RdfRepository =
        jenaProvider.createRepository(
            "tdb2",
            RdfConfig(
                providerId = "jena",
                variantId = "tdb2",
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
