// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.starter.spring

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.ProviderCapabilities
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfRepository
import com.geoknoesis.kastor.rdf.SparqlSelectQuery
import com.geoknoesis.kastor.rdf.add
import com.geoknoesis.kastor.rdf.jena.JenaRepository
import com.geoknoesis.kastor.rdf.rdf4j.Rdf4jRepository
import com.geoknoesis.kastor.rdf.sparql.SparqlRepository
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.RDFS
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.actuate.health.HealthIndicator
import org.springframework.boot.actuate.health.Status
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.test.context.FilteredClassLoader
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.nio.file.Files

class KastorAutoConfigurationTest {

    private val contextRunner = ApplicationContextRunner()
        .withConfiguration(
            AutoConfigurations.of(
                KastorAutoConfiguration::class.java,
                KastorHealthIndicatorAutoConfiguration::class.java,
            )
        )

    @Test
    fun `default memory mode registers repository and health indicator and closes on shutdown`() {
        var captured: RdfRepository? = null
        contextRunner.run { context ->
            assertThat(context).hasSingleBean(RdfRepository::class.java)
            assertThat(context).hasSingleBean(KastorHealthIndicator::class.java)

            val repo = context.getBean(RdfRepository::class.java)
            captured = repo
            assertThat(repo.isClosed()).isFalse()

            repo.add {
                Iri("https://example.org/alice") - RDF.type - Iri("https://example.org/Person")
            }
            val rows = repo.select(SparqlSelectQuery("SELECT ?s WHERE { ?s a <https://example.org/Person> }")).toList()
            assertThat(rows).hasSize(1)

            val health = context.getBean(KastorHealthIndicator::class.java).health()
            assertThat(health.status).isEqualTo(Status.UP)
            assertThat(health.details["rdfVersion"]).isNotNull()
            assertThat(health.details["sparqlVersion"]).isNotNull()
        }
        assertThat(captured?.isClosed()).isTrue()
    }

    @Test
    fun `explicit jena and rdf4j providers select respective backends`() {
        contextRunner
            .withPropertyValues("kastor.provider=jena", "kastor.variant=memory")
            .run { context ->
                assertThat(context.getBean(RdfRepository::class.java)).isInstanceOf(JenaRepository::class.java)
            }

        contextRunner
            .withPropertyValues("kastor.provider=rdf4j", "kastor.variant=memory")
            .run { context ->
                assertThat(context.getBean(RdfRepository::class.java)).isInstanceOf(Rdf4jRepository::class.java)
            }
    }

    @Test
    fun `memory inference mode supports default and explicit provider selection`() {
        contextRunner
            .withPropertyValues("kastor.mode=memory-inference")
            .run { context ->
                val repo = context.getBean(RdfRepository::class.java)
                assertThat(repo.getCapabilities().supportsInference).isTrue()
                repo.add {
                    Iri("https://example.org/Dog") - RDFS.subClassOf - Iri("https://example.org/Animal")
                    Iri("https://example.org/fido") - RDF.type - Iri("https://example.org/Dog")
                }
                val rows = repo.select(SparqlSelectQuery("SELECT ?s WHERE { ?s a <https://example.org/Animal> }")).toList()
                assertThat(rows).hasSize(1)
            }

        contextRunner
            .withPropertyValues(
                "kastor.mode=memory-inference",
                "kastor.provider=rdf4j",
                "kastor.variant=memory-rdfs",
            )
            .run { context ->
                val repo = context.getBean(RdfRepository::class.java)
                assertThat(repo).isInstanceOf(Rdf4jRepository::class.java)
                assertThat(repo.getCapabilities().supportsInference).isTrue()
            }
    }

    @Test
    fun `persistent mode writes and reopens data at configured location`() {
        val tempDir = Files.createTempDirectory("kastor-spring-tdb2-")
        val jenaDir = tempDir.resolve("tdb2-store").toAbsolutePath().toString()
        contextRunner
            .withPropertyValues(
                "kastor.mode=persistent",
                "kastor.provider=jena",
                "kastor.variant=tdb2",
                "kastor.location=$jenaDir",
            )
            .run { context ->
                val repo = context.getBean(RdfRepository::class.java)
                repo.transaction {
                    add {
                        Iri("https://example.org/item") - RDF.type - Iri("https://example.org/Widget")
                    }
                }
            }

        contextRunner
            .withPropertyValues(
                "kastor.mode=persistent",
                "kastor.provider=jena",
                "kastor.variant=tdb2",
                "kastor.location=$jenaDir",
            )
            .run { context ->
                val repo = context.getBean(RdfRepository::class.java)
                val rows = repo.select(SparqlSelectQuery("SELECT ?s WHERE { ?s a <https://example.org/Widget> }")).toList()
                assertThat(rows).hasSize(1)
            }

        val defaultDir = tempDir.resolve("default-persistent").toAbsolutePath().toString()
        contextRunner
            .withPropertyValues("kastor.mode=persistent", "kastor.location=$defaultDir")
            .run { context ->
                assertThat(context).hasSingleBean(RdfRepository::class.java)
            }
    }

    @Test
    fun `sparql endpoint mode creates SparqlRepository and requires endpoint url`() {
        contextRunner
            .withPropertyValues(
                "kastor.mode=sparql-endpoint",
                "kastor.endpoint-url=https://example.org/sparql",
                "kastor.update-url=https://example.org/update",
                "kastor.options.queryMethod=GET",
            )
            .run { context ->
                assertThat(context.getBean(RdfRepository::class.java)).isInstanceOf(SparqlRepository::class.java)
            }

        contextRunner
            .withPropertyValues("kastor.mode=sparql-endpoint")
            .run { context ->
                assertThat(context).hasFailed()
                assertThat(context.startupFailure).hasRootCauseInstanceOf(IllegalArgumentException::class.java)
                assertThat(context.startupFailure).hasRootCauseMessage(
                    "Property 'kastor.endpoint-url' must be set when kastor.mode=SPARQL_ENDPOINT"
                )
            }
    }

    @Test
    fun `kastor enabled false disables auto-configuration completely`() {
        contextRunner
            .withPropertyValues("kastor.enabled=false")
            .run { context ->
                assertThat(context).doesNotHaveBean(RdfRepository::class.java)
                assertThat(context).doesNotHaveBean(KastorHealthIndicator::class.java)
            }
    }

    @Test
    fun `custom user repository bean triggers ConditionalOnMissingBean backoff`() {
        contextRunner
            .withUserConfiguration(CustomRepositoryConfig::class.java)
            .run { context ->
                assertThat(context).hasSingleBean(RdfRepository::class.java)
                assertThat(context.getBean(RdfRepository::class.java)).isSameAs(
                    context.getBean("customRepo", RdfRepository::class.java)
                )
                assertThat(context).hasSingleBean(KastorHealthIndicator::class.java)
            }
    }

    @Test
    fun `health indicator can be disabled or omitted when actuator is absent`() {
        contextRunner
            .withPropertyValues("kastor.health.enabled=false")
            .run { context ->
                assertThat(context).hasSingleBean(RdfRepository::class.java)
                assertThat(context).doesNotHaveBean(KastorHealthIndicator::class.java)
            }

        contextRunner
            .withClassLoader(FilteredClassLoader(HealthIndicator::class.java))
            .run { context ->
                assertThat(context).hasSingleBean(RdfRepository::class.java)
                assertThat(context).doesNotHaveBean("kastorHealthIndicator")
            }
    }

    @Test
    fun `health indicator reports down when repository is closed or capabilities fail`() {
        val repo = Rdf.memory()
        val indicator = KastorHealthIndicator(repo)
        assertThat(indicator.health().status).isEqualTo(Status.UP)

        repo.close()
        val closedHealth = indicator.health()
        assertThat(closedHealth.status).isEqualTo(Status.DOWN)
        assertThat(closedHealth.details["status"]).isEqualTo("closed")

        val brokenRepo = FailingCapabilitiesRepository(Rdf.memory())
        try {
            val brokenHealth = KastorHealthIndicator(brokenRepo).health()
            assertThat(brokenHealth.status).isEqualTo(Status.DOWN)
        } finally {
            brokenRepo.close()
        }
    }

    @Test
    fun `properties toString redacts credentials and option values`() {
        val props = KastorProperties().apply {
            endpointUrl = "https://alice:super-secret@example.org:8443/sparql?apikey=topsecret"
            updateUrl = "not a valid uri ://"
            options["header.Authorization"] = "Bearer s3cr3t"
            options["password"] = "hunter2"
        }
        val rendered = props.toString()
        assertThat(rendered).doesNotContain("super-secret")
        assertThat(rendered).doesNotContain("topsecret")
        assertThat(rendered).doesNotContain("s3cr3t")
        assertThat(rendered).doesNotContain("hunter2")
        assertThat(rendered).contains("https://***@example.org:8443/sparql?...")
        assertThat(rendered).contains("updateUrl=<redacted>")
        assertThat(rendered).contains("header.Authorization")
        assertThat(props.health.toString()).contains("enabled=true")

        // Additional URL redaction branches (null, plain host without port/userinfo/query, relative/hostless URI)
        val plain = KastorProperties().apply {
            endpointUrl = "https://example.org/sparql"
            updateUrl = "/relative-only"
        }
        assertThat(plain.toString()).contains("endpointUrl=https://example.org/sparql")
        assertThat(plain.toString()).contains("updateUrl=<redacted>")

        val hostless = KastorProperties().apply {
            endpointUrl = "urn:no-host"
        }
        assertThat(hostless.toString()).contains("endpointUrl=<redacted>")
        assertThat(KastorProperties().toString()).contains("endpointUrl=null")
    }

    @Test
    fun `blank optional properties and custom sparql endpoint provider options are handled cleanly`() {
        contextRunner
            .withPropertyValues(
                "kastor.mode=memory",
                "kastor.provider=   ",
                "kastor.variant=   ",
                "kastor.location=   ",
            )
            .run { context ->
                assertThat(context).hasSingleBean(RdfRepository::class.java)
            }

        contextRunner
            .withPropertyValues(
                "kastor.mode=sparql-endpoint",
                "kastor.provider=sparql",
                "kastor.variant=sparql",
                "kastor.endpoint-url=https://example.org/query",
                "kastor.update-url=   ",
            )
            .run { context ->
                assertThat(context.getBean(RdfRepository::class.java)).isInstanceOf(SparqlRepository::class.java)
            }

        contextRunner
            .withPropertyValues(
                "kastor.mode=sparql-endpoint",
                "kastor.endpoint-url=   ",
            )
            .run { context ->
                assertThat(context).hasFailed()
            }
    }

    @Configuration(proxyBeanMethods = false)
    private class CustomRepositoryConfig {
        @Bean(name = ["customRepo"], destroyMethod = "close")
        fun customRepo(): RdfRepository = Rdf.memory()
    }

    private class FailingCapabilitiesRepository(
        private val delegate: RdfRepository,
    ) : RdfRepository by delegate {
        override fun getCapabilities(): ProviderCapabilities {
            throw IllegalStateException("simulated capability probe failure")
        }
    }
}
