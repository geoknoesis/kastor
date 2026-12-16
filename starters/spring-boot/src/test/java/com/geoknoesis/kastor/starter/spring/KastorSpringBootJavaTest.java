// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.starter.spring;

import com.geoknoesis.kastor.rdf.Iri;
import com.geoknoesis.kastor.rdf.RdfJava;
import com.geoknoesis.kastor.rdf.RdfRepository;
import com.geoknoesis.kastor.rdf.RdfTriple;
import com.geoknoesis.kastor.rdf.vocab.RDF;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class KastorSpringBootJavaTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(
            KastorAutoConfiguration.class,
            KastorHealthIndicatorAutoConfiguration.class
        ));

    @Test
    void javaApplicationBootstrapsKastorRepositoryAndHealthIndicator() {
        contextRunner
            .withPropertyValues("kastor.mode=memory", "kastor.provider=jena", "kastor.variant=memory")
            .run(context -> {
                assertThat(context).hasSingleBean(RdfRepository.class);
                assertThat(context).hasSingleBean(KastorHealthIndicator.class);
                assertThat(context).hasSingleBean(KastorProperties.class);

                KastorProperties props = context.getBean(KastorProperties.class);
                assertThat(props.getMode()).isEqualTo(KastorRepositoryMode.MEMORY);
                assertThat(props.getProvider()).isEqualTo("jena");

                RdfRepository repo = context.getBean(RdfRepository.class);
                repo.editDefaultGraph().addTriple(new RdfTriple(
                    RdfJava.iri("https://example.org/java-user"),
                    RDF.INSTANCE.getType(),
                    new Iri("https://example.org/Developer")
                ));
                assertThat(repo.getDefaultGraph().size()).isEqualTo(1);

                KastorHealthIndicator indicator = context.getBean(KastorHealthIndicator.class);
                assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
            });
    }

    @Test
    void javaApplicationSupportsSparqlEndpointMode() {
        contextRunner
            .withPropertyValues(
                "kastor.mode=sparql-endpoint",
                "kastor.endpoint-url=https://example.org/sparql"
            )
            .run(context -> {
                assertThat(context).hasSingleBean(RdfRepository.class);
                assertThat(context.getBean(KastorProperties.class).getMode())
                    .isEqualTo(KastorRepositoryMode.SPARQL_ENDPOINT);
            });
    }

    @Test
    void javaApplicationClosesRepositoryWhenContextCloses() {
        RdfRepository[] ref = new RdfRepository[1];
        contextRunner
            .withPropertyValues("kastor.provider=rdf4j", "kastor.variant=memory")
            .run(context -> {
                ref[0] = context.getBean(RdfRepository.class);
                assertThat(ref[0].isClosed()).isFalse();
            });
        assertThat(ref[0]).isNotNull();
        assertThat(ref[0].isClosed()).isTrue();
    }
}
