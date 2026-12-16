// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.starter.spring

import com.geoknoesis.kastor.rdf.RdfRepository
import org.springframework.boot.actuate.health.Health
import org.springframework.boot.actuate.health.HealthIndicator

/**
 * Spring Boot Actuator [HealthIndicator] for a Kastor [RdfRepository].
 *
 * Performs a lightweight, non-invasive check (`isClosed()` and `getCapabilities()`) so health probes
 * never trigger expensive graph scans or remote SPARQL round-trips.
 */
public open class KastorHealthIndicator(
    private val repository: RdfRepository,
) : HealthIndicator {

    /** Reports `UP` with repository capability details when open, or `DOWN` if closed or throwing. */
    public override fun health(): Health {
        if (repository.isClosed()) {
            return Health.down()
                .withDetail("status", "closed")
                .build()
        }
        return try {
            val capabilities = repository.getCapabilities()
            Health.up()
                .withDetail("rdfVersion", capabilities.rdfVersion)
                .withDetail("sparqlVersion", capabilities.sparqlVersion)
                .withDetail("supportsTransactions", capabilities.supportsTransactions)
                .withDetail("supportsNamedGraphs", capabilities.supportsNamedGraphs)
                .withDetail("supportsInference", capabilities.supportsInference)
                .withDetail("supportsUpdates", capabilities.supportsUpdates)
                .withDetail("supportsTripleTerms", capabilities.supportsTripleTerms)
                .build()
        } catch (ex: Exception) {
            Health.down(ex).build()
        }
    }
}
