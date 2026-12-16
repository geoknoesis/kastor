# Spring Boot 3 Quick Start (Java 21 & Kotlin)

> **Snapshot status:** `0.3.0-SNAPSHOT` is not yet published on Maven Central. Build from source with `./gradlew publishToMavenLocal` and enable `mavenLocal()`, or configure a composite build ([Installation](installation.md#consume-the-development-source)). Tagged releases publish via [Maven Central Portal](https://central.sonatype.com/).

This guide shows how to embed a Kastor `RdfRepository` in a **Spring Boot 3** web application running on **JDK 21** (in either Java 21 or Kotlin) using **`kastor-spring-boot-starter`** auto-configuration (with optional Actuator health checks and automatic shutdown cleanup), REST content negotiation (`text/turtle` and `application/ld+json`), atomic transactional writes, and 4-form sandboxed SPARQL query safety.

## 1. Dependencies

### Gradle (Kotlin DSL)

```kotlin
plugins {
    java // or kotlin("jvm") version "2.4.21"
    id("org.springframework.boot") version "3.4.1"
    id("io.spring.dependency-management") version "1.1.7"
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

repositories {
    mavenLocal()   // local 0.3.0-SNAPSHOT builds
    mavenCentral() // published releases (https://central.sonatype.com/)
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    // Optional: enables KastorHealthIndicator automatically under /actuator/health
    implementation("org.springframework.boot:spring-boot-starter-actuator")

    implementation(platform("com.geoknoesis.kastor:kastor-bom:0.3.0-SNAPSHOT"))
    implementation("com.geoknoesis.kastor:kastor-spring-boot-starter")
    // Pair with a one-dependency backend starter (or individual rdf-jena / rdf-rdf4j / rdf-sparql modules):
    implementation("com.geoknoesis.kastor:kastor-jena-starter")
}
```

### Configuration Properties (`application.yml`)

`kastor-spring-boot-starter` auto-configures a lifecycle-managed `RdfRepository` (`destroyMethod = "close"`) and an optional Spring Boot Actuator `KastorHealthIndicator` directly from `kastor.*` properties (with bundled IDE autocomplete metadata):

```yaml
kastor:
  enabled: true
  # Modes: memory | memory-inference | persistent | sparql-endpoint
  mode: persistent
  provider: jena
  variant: tdb2
  location: ./data/tdb2
  health:
    enabled: true
```

For a remote SPARQL endpoint instead of a local store:

```yaml
kastor:
  mode: sparql-endpoint
  endpoint-url: https://sparql.example.org/query
  update-url: https://sparql.example.org/update
  options:
    queryMethod: POST
    requestTimeoutMillis: "30000"
```

## 2. Custom `@Configuration` Override (Optional)

When you use `kastor-spring-boot-starter`, **no `@Configuration` class is required** — Spring Boot automatically creates and closes the `RdfRepository` bean (`@ConditionalOnMissingBean`). Only add your own `@Bean RdfRepository` if you need custom multi-repository wiring or non-standard shutdown hooks (defining your own bean automatically makes `KastorAutoConfiguration` back off while still attaching `KastorHealthIndicator` unless `kastor.health.enabled=false`).

A persistent Jena TDB2 (or RDF4J Native Store) `RdfRepository` holds open storage files and must be closed cleanly when the Spring application context shuts down — **outside any active transaction**. Registering a `@Bean(destroyMethod = "close")` or wrapping the repository in a `DisposableBean` / `@PreDestroy` lifecycle bean guarantees deterministic release.

### Java 21

```java
import com.geoknoesis.kastor.rdf.Rdf;
import com.geoknoesis.kastor.rdf.RdfRepository;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class KastorRdfConfig {

    @Bean(destroyMethod = "close")
    public RdfRepository rdfRepository(
        @Value("${kastor.rdf.provider:jena}") String provider,
        @Value("${kastor.rdf.variant:memory}") String variant,
        @Value("${kastor.rdf.location:}") String location
    ) {
        Rdf.RdfRepositoryBuilder builder = new Rdf.RdfRepositoryBuilder();
        builder.setProviderId(provider);
        builder.setVariantId(variant);
        if ("tdb2".equals(variant) || "tdb2-inference".equals(variant)) {
            if (location == null || location.isBlank()) {
                throw new IllegalStateException("kastor.rdf.location must be configured for TDB2");
            }
            builder.setLocation(location);
        }
        return builder.build();
    }
}
```

If you need custom shutdown logging, drain checks, or metrics hooks before closing the repository, **replace** `destroyMethod = "close"` with `destroyMethod = ""` on the `@Bean` and manage shutdown in one lifecycle hook (`DisposableBean` or `@PreDestroy`, not both):

```java
import com.geoknoesis.kastor.rdf.RdfRepository;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

@Component
public class RdfRepositoryLifecycle implements DisposableBean {
    private final RdfRepository repository;

    public RdfRepositoryLifecycle(RdfRepository repository) {
        this.repository = repository;
    }

    @Override
    public void destroy() {
        if (!repository.isClosed()) {
            repository.close();
        }
    }
}
```

### Kotlin

```kotlin
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfRepository
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class KastorRdfConfig {

    @Bean(destroyMethod = "close")
    fun rdfRepository(
        @Value("\${kastor.rdf.provider:jena}") provider: String,
        @Value("\${kastor.rdf.variant:memory}") variant: String,
        @Value("\${kastor.rdf.location:}") location: String,
    ): RdfRepository = Rdf.repository {
        providerId = provider
        variantId = variant
        if (variant == "tdb2" || variant == "tdb2-inference") {
            require(location.isNotBlank()) { "kastor.rdf.location must be set for TDB2" }
            this.location = location
        }
    }
}
```

## 3. Transactional Service Layer

Group multi-triple writes inside `RdfJava.transaction(...)` (Java) or `repository.transaction { ... }` (Kotlin). Any unchecked exception rolls back the entire transaction atomically; reads inside `readTransaction` see a consistent snapshot.

### Java 21 Service

```java
import com.geoknoesis.kastor.rdf.MutableRdfGraph;
import com.geoknoesis.kastor.rdf.Rdf;
import com.geoknoesis.kastor.rdf.RdfFormat;
import com.geoknoesis.kastor.rdf.RdfGraph;
import com.geoknoesis.kastor.rdf.RdfJava;
import com.geoknoesis.kastor.rdf.RdfRepository;
import org.springframework.stereotype.Service;

@Service
public class CatalogGraphService {
    private final RdfRepository repository;

    public CatalogGraphService(RdfRepository repository) {
        this.repository = repository;
    }

    public int ingestGraph(String graphIri, String payload, RdfFormat format) {
        MutableRdfGraph incoming = Rdf.parse(payload, format);
        RdfJava.transaction(repository, repo -> {
            RdfJava.createGraph(repo, graphIri);
            MutableRdfGraph target = RdfJava.editGraph(repo, graphIri);
            target.clear();
            target.addTriples(incoming.getTriples());
        });
        return incoming.size();
    }

    public String exportGraph(String graphIri, RdfFormat format) {
        return RdfJava.readTransaction(repository, repo -> {
            RdfGraph graph = RdfJava.getGraph(repo, graphIri);
            return RdfJava.serialize(graph, format);
        });
    }
}
```

### Kotlin Service

```kotlin
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfFormat
import com.geoknoesis.kastor.rdf.RdfRepository
import com.geoknoesis.kastor.rdf.serialize
import org.springframework.stereotype.Service

@Service
class CatalogGraphService(private val repository: RdfRepository) {

    fun ingestGraph(graphIri: String, payload: String, format: RdfFormat): Int {
        val incoming = Rdf.parse(payload, format)
        val name = Iri(graphIri)
        repository.transaction {
            createGraph(name)
            val target = editGraph(name)
            target.clear()
            target.addTriples(incoming.getTriples())
        }
        return incoming.size()
    }

    fun exportGraph(graphIri: String, format: RdfFormat): String {
        val name = Iri(graphIri)
        var serialized = ""
        repository.readTransaction {
            serialized = getGraph(name).serialize(format)
        }
        return serialized
    }
}
```

## 4. `@RestController` Content Negotiation (`text/turtle` & `application/ld+json`)

Negotiate RDF media types cleanly using Spring MVC `produces` / `consumes` headers so the same REST resource serves both Turtle and JSON-LD:

```java
import com.geoknoesis.kastor.rdf.RdfFormat;
import com.geoknoesis.kastor.rdf.RdfFormatException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/catalog")
public class CatalogController {
    public static final String MEDIA_TURTLE = "text/turtle";
    public static final String MEDIA_JSONLD = "application/ld+json";
    private static final MediaType TURTLE_TYPE = MediaType.parseMediaType(MEDIA_TURTLE);
    private static final MediaType JSONLD_TYPE = MediaType.parseMediaType(MEDIA_JSONLD);

    private final CatalogGraphService service;

    public CatalogController(CatalogGraphService service) {
        this.service = service;
    }

    @GetMapping(value = "/{id}", produces = {MEDIA_TURTLE, MEDIA_JSONLD})
    public ResponseEntity<String> getGraph(
        @PathVariable String id,
        @RequestHeader(value = HttpHeaders.ACCEPT, defaultValue = MEDIA_TURTLE) String accept
    ) {
        MediaType negotiated = negotiate(accept);
        boolean wantsJsonLd = JSONLD_TYPE.isCompatibleWith(negotiated);
        RdfFormat format = wantsJsonLd ? RdfFormat.JSON_LD : RdfFormat.TURTLE;
        MediaType contentType = wantsJsonLd ? JSONLD_TYPE : TURTLE_TYPE;

        String body = service.exportGraph("urn:catalog:" + id, format);
        return ResponseEntity.ok().contentType(contentType).body(body);
    }

    private static MediaType negotiate(String acceptHeader) {
        List<MediaType> accepted = new ArrayList<>(MediaType.parseMediaTypes(acceptHeader));
        MimeTypeUtils.sortBySpecificity(accepted);
        accepted.sort((a, b) -> Double.compare(b.getQualityValue(), a.getQualityValue()));
        for (MediaType candidate : accepted) {
            if (candidate.getQualityValue() <= 0.0) continue;
            if (candidate.isCompatibleWith(TURTLE_TYPE)) return TURTLE_TYPE;
            if (candidate.isCompatibleWith(JSONLD_TYPE)) return JSONLD_TYPE;
        }
        return TURTLE_TYPE;
    }

    @PutMapping(value = "/{id}", consumes = {MEDIA_TURTLE, MEDIA_JSONLD})
    public ResponseEntity<Map<String, Object>> putGraph(
        @PathVariable String id,
        @RequestHeader(HttpHeaders.CONTENT_TYPE) String contentType,
        @RequestBody String body
    ) {
        RdfFormat format = contentType.contains(MEDIA_JSONLD) ? RdfFormat.JSON_LD : RdfFormat.TURTLE;
        int triples = service.ingestGraph("urn:catalog:" + id, body, format);
        return ResponseEntity.ok(Map.of("graph", "urn:catalog:" + id, "triples", triples));
    }

    @ExceptionHandler(RdfFormatException.class)
    public ResponseEntity<Map<String, String>> handleInvalidRdf(RdfFormatException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .body(Map.of("error", ex.getErrorCode().getCode(), "message", ex.getMessage()));
    }
}
```

## 5. Sandboxed Query Safety for HTTP SPARQL Endpoints

If your Spring controller exposes a SPARQL query endpoint accepting caller-provided `SELECT`, `ASK`, `CONSTRUCT`, or `DESCRIBE` strings:

1. **Always wrap untrusted SPARQL in the matching `Sandboxed*Query` type** (`RdfJava.sandboxedSelectQuery`, `RdfJava.sandboxedAskQuery`, `RdfJava.sandboxedConstructQuery`, `RdfJava.sandboxedDescribeQuery`). Local providers (Jena, RDF4J) parse the query with their own parser and reject `SERVICE` clauses (preventing SSRF/federation unless explicitly allowlisted via `withAllowedServiceEndpoints`), Jena `java:` custom functions, and unbounded queries with `IllegalArgumentException`. Remote `SparqlRepository` refuses all 4 sandboxed forms fail-closed before issuing any HTTP request.
2. **Always bound execution time and cursor lifetime** with `RdfJava.withSelectStream(repository, query, bindings, timeout, stream -> ...)` (or Kotlin `repository.withSelectRows(...)`), and cap returned rows so large responses cannot exhaust heap.
3. **Never return the `Stream<BindingSet>` (or `Sequence<BindingSet>`) out of the callback** — backend cursors close as soon as the callback returns.

```java
import com.geoknoesis.kastor.rdf.BindingSet;
import com.geoknoesis.kastor.rdf.RdfJava;
import com.geoknoesis.kastor.rdf.RdfRepository;
import com.geoknoesis.kastor.rdf.SandboxedSelectQuery;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/sparql")
public class SandboxedSparqlController {
    private static final int MAX_ROWS = 1_000;
    private static final Duration QUERY_TIMEOUT = Duration.ofSeconds(5);

    private final RdfRepository repository;

    public SandboxedSparqlController(RdfRepository repository) {
        this.repository = repository;
    }

    @PostMapping(consumes = "application/sparql-query", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> executeSandboxedSelect(@RequestBody String sparql) {
        try {
            SandboxedSelectQuery query = RdfJava.sandboxedSelectQuery(sparql);
            List<Map<String, String>> rows = RdfJava.withSelectStream(
                repository,
                query,
                Map.of(),
                QUERY_TIMEOUT,
                stream -> stream.limit(MAX_ROWS).map(binding -> {
                    Map<String, String> row = new LinkedHashMap<>();
                    for (String varName : binding.getVariableNames()) {
                        var term = binding.get(varName);
                        row.put(varName, term == null ? null : term.toString());
                    }
                    return row;
                }).toList()
            );
            return ResponseEntity.ok(Map.of("count", rows.size(), "rows", rows));
        } catch (IllegalArgumentException rejected) {
            // Rejected SERVICE / java: function or disallowed binding
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", "QUERY_REJECTED", "message", rejected.getMessage()));
        }
    }
}
```

> **SSRF protection for remote URL loads:** If your service fetches remote RDF documents with `Rdf.parseFromUrl(...)`, `UrlLoadOptions.DEFAULT` restricts schemes to `http`/`https`, caps payloads at 64 MiB, and refuses loopback, private, and link-local addresses (`UrlAddressPolicy.PUBLIC_ADDRESSES`).

## 6. Testing with Spring Boot

Use `kastor.mode=memory` in `src/test/resources/application-test.yml` (or a `@TestConfiguration` bean returning `Rdf.memory()`) so integration tests run entirely in memory without creating TDB2 directories on disk.

## Next Steps

- [Java 21 Quick Start (`RdfJava`)](java-quickstart.md) — core `RdfJava` terms, parsing/serialization, sandboxed SPARQL, and SHACL validation
- [Transactions Guide](../guides/how-to-transactions.md) — nested transactions, isolation, and rollback contracts
- [Release Contract](../../reference/release-contract.md) — thread-safety, resource ownership, and backend guarantees
