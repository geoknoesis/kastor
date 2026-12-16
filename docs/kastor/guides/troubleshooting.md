# Troubleshooting

> **Documentation mode: Reference** — symptom → root cause → concrete fix. **Deeper fixes:** [Error handling](error-handling.md), [Debug mode](debug-mode.md), [Android & KMP](android-kmp.md).

## Provider Discovery & Dependency Wiring

### "No provider found" or `Rdf.memory()` / `Rdf.parse(...)` fails at runtime

- **Cause:** `:rdf:core` defines only the SPI contracts; no backend provider (`rdf-jena`, `rdf-rdf4j`, or `rdf-sparql`) is on the runtime classpath.
- **Fix:** Add a one-dependency starter (`com.geoknoesis.kastor:kastor-jena-starter` or `com.geoknoesis.kastor:kastor-rdf4j-starter`), or add `rdf-jena` / `rdf-rdf4j` explicitly alongside `kastor-bom`.
- **Android / KMP / shadowed JARs:** Register providers explicitly via `RdfProviderRegistry.register(JenaProvider())` ([Android & KMP](android-kmp.md)). Ensure `META-INF/services/com.geoknoesis.kastor.rdf.RdfProvider` files are merged (not overwritten) when building fat JARs.
- **Diagnostics:** Inspect `RdfProviderRegistry.discoverProviders()` and `RdfProviderRegistry.supportsVariant("jena", "tdb2")`.

### Unexpected provider chosen when both `rdf-jena` and `rdf-rdf4j` are on the classpath

- **Cause:** `RdfProviderRegistry` selects providers by priority (`jena` takes precedence over `rdf4j` by default).
- **Fix:** Select explicitly with `Rdf.setDefaultProvider("rdf4j")`, pass `providerId = "rdf4j"` inside `Rdf.repository { ... }`, or use `KastorJena` / `KastorRdf4j`.

### `UnsupportedOperationException` on a wrapped external RDF4J `Repository` with `SandboxedSelectQuery`

- **Cause:** `SandboxedSelectQuery` refuses stores not created with Kastor's `KastorEvaluationStrategyFactory`, because third-party or remote stores evaluate against their global function registries without Kastor's sandbox.
- **Fix:** Create repositories through `Rdf.repository { ... }`, `Rdf4jRepository` factory methods, or `KastorRdf4j.memory()` / `KastorRdf4j.persistent(...)`.

---

## Parsing, Serialization & RDF 1.2

### "Unsupported RDF format"

- **Cause:** Unrecognized format string or missing parser module.
- **Fix:** Prefer the type-safe `RdfFormat` enum (`RdfFormat.TURTLE`, `RdfFormat.JSON_LD`, `RdfFormat.TRIG`, `RdfFormat.N_QUADS`, `RdfFormat.N_TRIPLES`, `RdfFormat.RDF_XML`). See [How to Parse RDF](how-to-parse-rdf.md).

### `IllegalArgumentException` on relative IRIs in `kastor-rdf` CLI or `Rdf.parse(...)`

- **Cause:** Kastor never invents a file-path base IRI so inputs parse deterministically regardless of working directory.
- **Fix:** Pass an explicit absolute `baseIri` (`Rdf.parse(content, RdfFormat.TURTLE, baseIri = "https://example.org/")`, or `--base` / `--base-iri` in `kastor-rdf`).

### Unexpected RDF-star / RDF 1.2 reifier or directional string (`@ar--rtl`) behavior

- **Cause:** RDF 1.2 triple terms (`<<( s p o )>>`) are objects only (attached via `rdf:reifies`), and base-direction support (`rdf:dirLangString`) varies by backend capability (`capabilities.supportsBaseDirection`).
- **Fix:** Check `repository.getCapabilities().supportsTripleTerms` and `supportsBaseDirection`, and review [Migrating to RDF 1.2](migrating-to-rdf-1.2.md).

---

## SPARQL Queries, Sandboxing & Remote Endpoints

### `IllegalArgumentException` rejecting `SERVICE`, `java:`, or `REGEX` in `Sandboxed*Query`

- **Cause:** `SandboxedSelectQuery`, `SandboxedAskQuery`, `SandboxedConstructQuery`, and `SandboxedDescribeQuery` (all implementing `SandboxedSparqlQuery`) enforce an allowlist sandbox: by default they block all `SERVICE` clauses, ARQ `java:` / script functions, custom aggregates, property functions, and catastrophic backtracking regexes.
- **Fix:** For trusted federated queries, explicitly pass allowlisted concrete endpoint IRIs via `withAllowedServiceEndpoints(sparql, setOf("https://sparql.example.org/query"))` (or `RdfJava.sandboxedSelectQuery` / `sandboxedAskQuery` / `sandboxedConstructQuery` / `sandboxedDescribeQuery`). All other sandbox limits remain enforced.

### Empty `SELECT` results when data was loaded into a dataset

- **Cause:** Triples were added to a **named graph** while the `SELECT` query targets only the **default graph**.
- **Fix:** Wrap the pattern in `GRAPH ?g { ... }` or `GRAPH <graph-iri> { ... }`, or load into `editDefaultGraph()` ([How to Use Datasets](how-to-use-datasets.md)).

### Remote SPARQL endpoint timeouts, SSRF blocks, or missing writes

- **Cause:** Remote endpoints refuse `SandboxedSelectQuery` (they cannot enforce local JVM sandboxes), `UrlLoadOptions.DEFAULT` blocks loopback/private/link-local addresses, and some servers expose separate query vs. update URLs.
- **Fix:** Configure explicit `updateEndpoint`, timeouts, and headers through `SparqlEndpointConfigBuilder` ([Remote SPARQL endpoint](../tutorials/remote-endpoint.md)). Always close `SparqlQueryResult` or use scoped `withSelectRows` / `RdfJava.withSelectStream` to avoid leaking HTTP connections.

---

## SHACL Validation & `kastor-gen` Code Generation

### `ShapesGraphNotFoundException` or `UnsupportedShaclFeatureException` during validation

- **Cause:** A SHACL shape resource path was missing, or a requested validation profile (`SHACL_JS`, `SHACL_PY`, etc.) is not supported by the active validator.
- **Fix:** `NativeShaclValidator` preserves exact exception subtypes (`ShapesGraphNotFoundException`, `ShapeCompileException`, `UnsupportedShaclFeatureException`), and `ValidatorRegistry.createValidator(...)` fails fast with `UnsupportedShaclOperationException` rather than silently downgrading profiles. Verify your profile (`ValidationProfile.SHACL_CORE` / `SHACL_SPARQL`) and shapes graph IRIs.

### `entity.asRdf().validate()` or Kotlin/Java `Rdf` import conflicts with `kastor-gen`

- **Cause:** Legacy `@Rdf` collides with `com.geoknoesis.kastor.rdf.Rdf` in Kotlin files, and generated wrappers require `ValidationMode.EMBEDDED` or `EXTERNAL` to wire a `ValidationContext`.
- **Fix:** Prefer the focused, non-colliding annotations `@RdfEntity`, `@RdfProperty`, `@RdfOntology`, and `@RdfDsl` (no import aliases needed). Generated wrappers wire `ValidationContext` automatically into `DefaultRdfHandle`, and public `<Shape>Factory.validate(entity)` / `writeToGraph(graph, entity)` methods are directly callable from both Kotlin and Java 21.

---

## Java 21, Spring Boot & Licensing

### Spring Boot shutdown hangs or TDB2 lock file remains after restart

- **Cause:** A persistent TDB2 or NativeStore `RdfRepository` was not closed, or was closed more than once across overlapping `@Bean(destroyMethod = "close")` and `@PreDestroy` hooks.
- **Fix:** Prefer `com.geoknoesis.kastor:kastor-spring-boot-starter` (which auto-registers a single lifecycle-managed `RdfRepository` bean with `destroyMethod = "close"` and optional Actuator `KastorHealthIndicator`), or configure a single manual hook (`@Bean(destroyMethod = "close")` **or** one `DisposableBean` with `destroyMethod = ""`) as shown in [Spring Boot 3 Quick Start](../getting-started/spring-boot-quickstart.md).

### LGPL compliance check fails when adding OWL DL reasoning

- **Cause:** `rdf-reasoning-hermit` carries optional LGPL-3.0 / LGPL-2.1+ dependencies (HermiT, Trove4j, GNU Getopt) and is intentionally excluded from `kastor-bom` and blocked by `checkNoLgplPropagation` on Apache-2.0 modules.
- **Fix:** Only add `com.geoknoesis.kastor:rdf-reasoning-hermit` explicitly in modules where LGPL runtime obligations are approved, or use Apache-2.0 `rdf-jena-reasoning` / `rdf-rdf4j-reasoning` for RDFS/OWL-RL reasoning.

## Related

- [Error handling](error-handling.md)
- [FAQ](faq.md)
- [Performance](performance.md)
- [Conformance](../concepts/rdf-1.2-conformance.md)
