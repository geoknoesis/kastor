// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.starter.spring

import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfRepository
import org.springframework.boot.actuate.health.HealthIndicator
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean

/**
 * Spring Boot 3 auto-configuration for Kastor RDF.
 *
 * Registers a lifecycle-managed [RdfRepository] bean (`destroyMethod = "close"`) configured via
 * `kastor.*` properties ([KastorProperties]), backing off whenever the application defines its own
 * [RdfRepository] bean or sets `kastor.enabled=false`.
 */
@AutoConfiguration
@EnableConfigurationProperties(KastorProperties::class)
@ConditionalOnProperty(prefix = "kastor", name = ["enabled"], havingValue = "true", matchIfMissing = true)
public open class KastorAutoConfiguration {

    /**
     * Creates the auto-configured [RdfRepository] bean closed automatically when the Spring context shuts down.
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(RdfRepository::class)
    public open fun kastorRdfRepository(properties: KastorProperties): RdfRepository {
        val provider = properties.provider?.trim()?.takeIf { it.isNotEmpty() }
        val variant = properties.variant?.trim()?.takeIf { it.isNotEmpty() }
        val location = properties.location?.trim()?.takeIf { it.isNotEmpty() }
        val extraOptions = properties.options

        return when (properties.mode) {
            KastorRepositoryMode.MEMORY -> {
                if (provider == null && variant == null && location == null && extraOptions.isEmpty()) {
                    Rdf.memory()
                } else {
                    Rdf.repository {
                        this.providerId = provider
                        this.variantId = variant
                        this.location = location
                        options(extraOptions)
                    }
                }
            }

            KastorRepositoryMode.MEMORY_INFERENCE -> {
                if (provider == null && variant == null && location == null && extraOptions.isEmpty()) {
                    Rdf.memoryWithInference()
                } else {
                    Rdf.repository {
                        this.providerId = provider
                        this.variantId = variant
                        this.location = location
                        this.inference = true
                        options(extraOptions)
                    }
                }
            }

            KastorRepositoryMode.PERSISTENT -> {
                val resolvedLocation = location ?: "data"
                if (provider == null && variant == null && extraOptions.isEmpty()) {
                    Rdf.persistent(resolvedLocation)
                } else {
                    Rdf.repository {
                        this.providerId = provider
                        this.variantId = variant
                        this.location = resolvedLocation
                        options(extraOptions)
                    }
                }
            }

            KastorRepositoryMode.SPARQL_ENDPOINT -> {
                val endpoint = properties.endpointUrl?.trim()?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalArgumentException(
                        "Property 'kastor.endpoint-url' must be set when kastor.mode=SPARQL_ENDPOINT"
                    )
                val update = properties.updateUrl?.trim()?.takeIf { it.isNotEmpty() }
                Rdf.repository {
                    this.providerId = provider ?: "sparql"
                    this.variantId = variant ?: "sparql"
                    this.location = endpoint
                    if (update != null) {
                        option("updateLocation", update)
                    }
                    options(extraOptions)
                }
            }
        }
    }
}

/**
 * Spring Boot 3 Actuator auto-configuration for Kastor RDF.
 *
 * Runs strictly after [KastorAutoConfiguration] so [ConditionalOnBean] sees either the auto-configured
 * or user-defined [RdfRepository] bean. Loaded only when [HealthIndicator] is on the classpath and
 * `kastor.enabled` / `kastor.health.enabled` are `true`.
 */
@AutoConfiguration(after = [KastorAutoConfiguration::class])
@ConditionalOnClass(HealthIndicator::class)
@ConditionalOnBean(RdfRepository::class)
@ConditionalOnProperty(prefix = "kastor", name = ["enabled"], havingValue = "true", matchIfMissing = true)
public open class KastorHealthIndicatorAutoConfiguration {

    /** Registers [KastorHealthIndicator] for the active [RdfRepository] bean. */
    @Bean
    @ConditionalOnMissingBean(name = ["kastorHealthIndicator"])
    @ConditionalOnProperty(prefix = "kastor.health", name = ["enabled"], havingValue = "true", matchIfMissing = true)
    public open fun kastorHealthIndicator(repository: RdfRepository): KastorHealthIndicator =
        KastorHealthIndicator(repository)
}
