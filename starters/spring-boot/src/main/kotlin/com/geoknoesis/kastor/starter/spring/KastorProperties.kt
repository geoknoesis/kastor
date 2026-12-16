// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.starter.spring

import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.URI

/**
 * Repository provisioning modes supported by [KastorAutoConfiguration].
 */
public enum class KastorRepositoryMode {
    /** In-memory RDF repository backed by a SPARQL-capable provider on the classpath. */
    MEMORY,

    /** In-memory RDF repository with RDFS inference enabled. */
    MEMORY_INFERENCE,

    /** Persistent on-disk RDF repository stored at [KastorProperties.location]. */
    PERSISTENT,

    /** Remote HTTP SPARQL 1.1/1.2 endpoint configured via [KastorProperties.endpointUrl]. */
    SPARQL_ENDPOINT,
}

/**
 * Spring Boot configuration properties bound under the `kastor` prefix.
 *
 * Designed for idiomatic YAML/properties relaxed binding from both Java and Kotlin Spring Boot applications.
 * Pair `kastor-spring-boot-starter` with any Kastor provider module (for example `rdf-jena`, `rdf-rdf4j`,
 * `rdf-sparql`, `kastor-jena-starter`, or `kastor-rdf4j-starter`).
 */
@ConfigurationProperties(prefix = "kastor")
public open class KastorProperties {
    /** Master switch for Kastor RDF Spring Boot auto-configuration. Defaults to `true`. */
    public var enabled: Boolean = true

    /** Repository creation mode (`memory`, `memory-inference`, `persistent`, or `sparql-endpoint`). */
    public var mode: KastorRepositoryMode = KastorRepositoryMode.MEMORY

    /** Optional explicit Kastor provider ID (for example `jena`, `rdf4j`, `sparql`, or `grit`). */
    public var provider: String? = null

    /** Optional explicit Kastor provider variant ID (for example `memory`, `tdb2`, `native`, or `memory-rdfs`). */
    public var variant: String? = null

    /** Filesystem directory for [KastorRepositoryMode.PERSISTENT] repositories (defaults to `data`). */
    public var location: String? = null

    /** Query endpoint URL for [KastorRepositoryMode.SPARQL_ENDPOINT] mode. */
    public var endpointUrl: String? = null

    /** Optional update endpoint URL for [KastorRepositoryMode.SPARQL_ENDPOINT] mode. */
    public var updateUrl: String? = null

    /** Additional provider-specific key/value options forwarded to `Rdf.repository { ... }`. */
    public var options: MutableMap<String, String> = LinkedHashMap()

    /** Spring Boot Actuator health indicator settings (`kastor.health.*`). */
    public var health: HealthProperties = HealthProperties()

    /**
     * Configuration settings for [KastorHealthIndicator].
     */
    public open class HealthProperties {
        /** Enables the `kastorHealthIndicator` bean when Spring Boot Actuator is on the classpath. */
        public var enabled: Boolean = true

        public override fun toString(): String = "HealthProperties(enabled=$enabled)"
    }

    /** Redacts option values and URL credentials so secrets are never leaked into logs or diagnostics. */
    public override fun toString(): String =
        "KastorProperties(enabled=$enabled, mode=$mode, provider=$provider, variant=$variant, " +
            "location=$location, endpointUrl=${redactUrl(endpointUrl)}, updateUrl=${redactUrl(updateUrl)}, " +
            "optionKeys=${options.keys}, health=$health)"

    private companion object {
        private fun redactUrl(raw: String?): String? {
            if (raw == null) return null
            return try {
                val uri = URI(raw)
                val scheme = uri.scheme ?: return "<redacted>"
                val host = uri.host ?: return "<redacted>"
                val portPart = if (uri.port >= 0) ":${uri.port}" else ""
                val userPart = if (uri.rawUserInfo != null) "***@" else ""
                val pathPart = uri.rawPath.orEmpty()
                val queryPart = if (uri.rawQuery != null) "?..." else ""
                "$scheme://$userPart$host$portPart$pathPart$queryPart"
            } catch (_: Exception) {
                "<redacted>"
            }
        }
    }
}
