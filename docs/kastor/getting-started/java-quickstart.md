# Java 21 Quick Start (`RdfJava`)

> **Snapshot status:** `0.3.0-SNAPSHOT` is not yet published on Maven Central. Install from a local checkout with `./gradlew publishToMavenLocal` and enable `mavenLocal()`, or configure a composite build as shown in [Installation](installation.md#consume-the-development-source). Tagged releases publish via [Maven Central Portal](https://central.sonatype.com/).

Every Kastor artifact compiles for **JDK 21** and ships a dedicated Java entry point, **`com.geoknoesis.kastor.rdf.RdfJava`**, alongside `@JvmStatic` factories on **`Rdf`** and **`ShaclValidation`**.

Kotlin inline value classes (`Iri`, `BlankNode`, `UpdateQuery`, `SparqlSelectQuery`) produce mangled JVM method names when used directly from Java. `RdfJava` wraps those operations in unmangled static methods taking plain `String` IRIs, SPARQL strings, and `java.util.function.Consumer<RdfRepository>` callbacks.

## 1. Dependencies

### Gradle (Kotlin DSL)

```kotlin
plugins {
    java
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
    implementation(platform("com.geoknoesis.kastor:kastor-bom:0.3.0-SNAPSHOT"))
    // One-dependency starter (bundles rdf-core, rdf-jena, rdf-sparql, rdf-shacl-validation, and KastorJena):
    implementation("com.geoknoesis.kastor:kastor-jena-starter")
    // Or swap in Eclipse RDF4J:
    // implementation("com.geoknoesis.kastor:kastor-rdf4j-starter")
    // Or declare granular modules (rdf-core + rdf-jena / rdf-rdf4j + rdf-shacl-validation) individually.
}
```

### Maven

```xml
<properties>
    <maven.compiler.release>21</maven.compiler.release>
</properties>

<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>com.geoknoesis.kastor</groupId>
            <artifactId>kastor-bom</artifactId>
            <version>0.3.0-SNAPSHOT</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>com.geoknoesis.kastor</groupId>
        <artifactId>rdf-core</artifactId>
    </dependency>
    <dependency>
        <groupId>com.geoknoesis.kastor</groupId>
        <artifactId>rdf-jena</artifactId>
    </dependency>
    <dependency>
        <groupId>com.geoknoesis.kastor</groupId>
        <artifactId>rdf-shacl-validation</artifactId>
    </dependency>
</dependencies>
```

Swap `rdf-jena` for `rdf-rdf4j` if you prefer Eclipse RDF4J 5.3.2; provider discovery runs automatically through `ServiceLoader`.

## 2. Building Graphs with `RdfJava`

`RdfRepository.close()` does not declare `IOException`, and `RdfException` is unchecked, so standard Java `try-with-resources` works without checked-exception scaffolding:

```java
import com.geoknoesis.kastor.rdf.Direction;
import com.geoknoesis.kastor.rdf.Literal;
import com.geoknoesis.kastor.rdf.Rdf;
import com.geoknoesis.kastor.rdf.RdfJava;
import com.geoknoesis.kastor.rdf.RdfRepository;
import com.geoknoesis.kastor.rdf.RdfResource;
import com.geoknoesis.kastor.rdf.RdfTriple;
import java.util.List;

public final class CatalogJavaExample {
    private static final String RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";
    private static final String DCAT_DATASET = "http://www.w3.org/ns/dcat#Dataset";
    private static final String DCT_TITLE = "http://purl.org/dc/terms/title";
    private static final String EX_RECORDS = "urn:kastor:demo:recordCount";
    private static final String XSD_INT = "http://www.w3.org/2001/XMLSchema#integer";

    public static void main(String[] args) {
        try (RdfRepository repository = Rdf.memory()) {
            RdfResource dataset = RdfJava.iri("urn:kastor:demo:dataset:hydrology");
            Literal title = RdfJava.langLiteral("Watershed Observations", "en", Direction.LTR);
            Literal count = RdfJava.literal("4200", XSD_INT);
            String auditGraph = "urn:kastor:demo:graph:audit";

            RdfJava.transaction(repository, repo -> {
                RdfJava.addTriple(repo.editDefaultGraph(), dataset, RDF_TYPE, RdfJava.iri(DCAT_DATASET));
                RdfJava.addTriple(repo.editDefaultGraph(), dataset, DCT_TITLE, title);
                RdfJava.addTriple(repo.editDefaultGraph(), dataset, EX_RECORDS, count);

                RdfJava.createGraph(repo, auditGraph);
                RdfJava.addTriple(
                    RdfJava.editGraph(repo, auditGraph),
                    dataset,
                    "urn:kastor:demo:status",
                    RdfJava.literal("verified")
                );
            });

            List<RdfTriple> matches = RdfJava.find(repository.getDefaultGraph(), dataset, DCT_TITLE, null);
            System.out.println("Title triples: " + matches.size());
            System.out.println("Named graphs: " + RdfJava.listGraphIris(repository));
        }
    }
}
```

When selecting a specific storage variant (for instance Jena TDB2 on disk), configure `Rdf.RdfRepositoryBuilder` directly from Java:

```java
Rdf.RdfRepositoryBuilder builder = new Rdf.RdfRepositoryBuilder();
builder.setProviderId("jena");
builder.setVariantId("tdb2");
builder.setLocation("./data/catalog-tdb2");
try (RdfRepository diskRepo = builder.build()) {
    // transactional operations...
}
```

## 3. Parsing and Serializing Turtle and JSON-LD

Parse RDF payloads with `Rdf.parse(...)` (or `Rdf.parseFromInputStream(...)`) and serialize graphs via `RdfJava.serialize(...)`:

```java
import com.geoknoesis.kastor.rdf.MutableRdfGraph;
import com.geoknoesis.kastor.rdf.Rdf;
import com.geoknoesis.kastor.rdf.RdfFormat;
import com.geoknoesis.kastor.rdf.RdfJava;
import com.geoknoesis.kastor.rdf.SerializationOptions;

String inputTurtle = """
    @prefix dcat: <http://www.w3.org/ns/dcat#> .
    @prefix dcterms: <http://purl.org/dc/terms/> .
    <urn:kastor:demo:dataset:hydrology> a dcat:Dataset ;
        dcterms:title "Watershed Observations"@en .
    """;

MutableRdfGraph parsed = Rdf.parse(inputTurtle, RdfFormat.TURTLE);

SerializationOptions.Builder opts = new SerializationOptions.Builder();
opts.prefix("dcat", "http://www.w3.org/ns/dcat#");
opts.prefix("dcterms", "http://purl.org/dc/terms/");
opts.setPrettyPrint(true);

String prettyTurtle = RdfJava.serialize(parsed, RdfFormat.TURTLE, opts.build());
String jsonLd = RdfJava.serialize(parsed, RdfFormat.JSON_LD);
MutableRdfGraph reparsedFromJsonLd = Rdf.parse(jsonLd, RdfFormat.JSON_LD);
```

> **Stream ownership:** `Rdf.parseFromInputStream(stream, RdfFormat.TURTLE)` reads from `stream` without closing it and declares checked `IOException` alongside unchecked `RdfException`. For large streams where the parser should close the input on early stop, wrap `RdfJava.openTripleStream(stream, RdfFormat.TURTLE)` in `try-with-resources`.

## 4. Executing Trusted and Sandboxed SPARQL Queries

Use `RdfJava.selectQuery`, `RdfJava.askQuery`, `RdfJava.constructQuery`, `RdfJava.describeQuery`, and `RdfJava.update` for trusted queries. When query text comes from external callers or shapes graphs, wrap it in **`RdfJava.sandboxedSelectQuery`**, **`RdfJava.sandboxedAskQuery`**, **`RdfJava.sandboxedConstructQuery`**, or **`RdfJava.sandboxedDescribeQuery`** (all implementing `SandboxedSparqlQuery`), which parse the query with the executing backend and throw `IllegalArgumentException` if the query attempts `SERVICE` federation (outside an explicit allowlist) or Jena `java:` extension calls.

Pass initial variable bindings and a deadline to `RdfJava.withSelectStream(repository, query, bindings, timeout, stream -> ...)` so cursors close deterministically when the callback finishes and Java callers work directly with `java.util.stream.Stream`:

```java
import com.geoknoesis.kastor.rdf.BindingSet;
import com.geoknoesis.kastor.rdf.Rdf;
import com.geoknoesis.kastor.rdf.RdfJava;
import com.geoknoesis.kastor.rdf.RdfRepository;
import com.geoknoesis.kastor.rdf.RdfResource;
import com.geoknoesis.kastor.rdf.SandboxedSelectQuery;
import com.geoknoesis.kastor.rdf.SparqlQueryResult;
import java.time.Duration;
import java.util.List;
import java.util.Map;

try (RdfRepository repository = Rdf.memory()) {
    RdfResource dataset = RdfJava.iri("urn:kastor:demo:dataset:hydrology");
    RdfJava.transaction(repository, repo -> {
        RdfJava.addTriple(
            repo.editDefaultGraph(),
            dataset,
            "http://purl.org/dc/terms/title",
            RdfJava.literal("Watershed Observations")
        );
    });

    // Trusted SELECT inside a read snapshot
    RdfJava.readTransaction(repository, repo -> {
        SparqlQueryResult rows = repo.select(RdfJava.selectQuery("""
            PREFIX dcterms: <http://purl.org/dc/terms/>
            SELECT ?title WHERE { ?ds dcterms:title ?title }
            """));
        for (BindingSet row : rows) {
            System.out.println("Title: " + row.getString("title"));
        }
    });

    // Sandboxed, bound, and timed SELECT for untrusted query text using java.util.stream.Stream
    SandboxedSelectQuery sandboxed = RdfJava.sandboxedSelectQuery("""
        PREFIX dcterms: <http://purl.org/dc/terms/>
        SELECT ?title WHERE { ?target dcterms:title ?title }
        """);

    List<String> titles = RdfJava.withSelectStream(
        repository,
        sandboxed,
        Map.of("target", dataset),
        Duration.ofSeconds(5),
        stream -> stream.map(row -> row.getString("title")).toList()
    );
    System.out.println("Sandboxed titles: " + titles);
}
```

## 5. SHACL Validation from Pure Java

Add `com.geoknoesis.kastor:rdf-shacl-validation` and invoke `ShaclValidation.validator()` statically:

```java
import com.geoknoesis.kastor.rdf.Rdf;
import com.geoknoesis.kastor.rdf.RdfFormat;
import com.geoknoesis.kastor.rdf.RdfGraph;
import com.geoknoesis.kastor.rdf.RdfGraphExtensionsKt;
import com.geoknoesis.kastor.rdf.shacl.ShaclValidation;
import com.geoknoesis.kastor.rdf.shacl.ShaclValidator;
import com.geoknoesis.kastor.rdf.shacl.ValidationReport;
import com.geoknoesis.kastor.rdf.shacl.ValidationReportRdfKt;
import com.geoknoesis.kastor.rdf.shacl.ValidationViolation;

RdfGraph data = Rdf.parse("""
    @prefix dcat: <http://www.w3.org/ns/dcat#> .
    <urn:kastor:demo:dataset:incomplete> a dcat:Dataset .
    """, RdfFormat.TURTLE);

RdfGraph shapes = Rdf.parse("""
    @prefix sh: <http://www.w3.org/ns/shacl#> .
    @prefix dcat: <http://www.w3.org/ns/dcat#> .
    @prefix dcterms: <http://purl.org/dc/terms/> .

    <urn:kastor:demo:shape:DatasetShape> a sh:NodeShape ;
        sh:targetClass dcat:Dataset ;
        sh:property [
            sh:path dcterms:title ;
            sh:minCount 1 ;
        ] .
    """, RdfFormat.TURTLE);

ShaclValidator validator = ShaclValidation.validator();
ValidationReport report = validator.validate(data, shapes);

if (!report.isValid()) {
    for (ValidationViolation violation : report.getViolations()) {
        System.out.println(violation.getSeverity() + ": " + violation.getMessage()
            + " [focus=" + violation.getFocusNode() + "]");
    }
    RdfGraph rdfReport = ValidationReportRdfKt.toShaclValidationReportRdf(report);
    System.out.println(RdfGraphExtensionsKt.serialize(rdfReport, RdfFormat.TURTLE));
}
```

## Verified Runnable Example Test

CI compiles and runs the Java 21 quickstart flow (graph creation via `RdfJava`, Turtle/JSON-LD round-trip, trusted SPARQL, and sandboxed SPARQL rejection of `SERVICE`) in [`examples/hello-world/src/test/java/com/geoknoesis/kastor/examples/helloworld/JavaQuickstartTest.java`](https://github.com/geoknoesis/kastor/blob/main/examples/hello-world/src/test/java/com/geoknoesis/kastor/examples/helloworld/JavaQuickstartTest.java).

## Next Steps

- [Spring Boot 3 Quick Start](spring-boot-quickstart.md) — Spring `@Configuration` bean wiring, graceful shutdown, REST content negotiation, and transactional services
- [Installation Guide](installation.md) — `kastor-bom`, composite builds, and backend selection
- [SHACL Validation](../features/shacl-validation.md) — SHACL 1.2 validation options and caching
- [Release Contract](../../reference/release-contract.md) — lifecycle guarantees, streaming ownership, and compatibility policy
