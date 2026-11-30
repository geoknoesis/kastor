# Compatibility Matrix

{% include version-banner.md %}

## Overview

This document provides detailed compatibility information for Kastor RDF SDK, including supported platforms, dependencies, and provider compatibility.

## Platform Compatibility

### JVM Platforms

| Platform | Minimum Version | Recommended Version | Status |
|----------|----------------|---------------------|--------|
| Java     | 21             | 21+                 | ✅ Supported |
| Kotlin/JVM | 2.4         | 2.4.21              | ✅ Supported |

### Android

| Android API Level | Minimum | Recommended | Status |
|-------------------|---------|-------------|--------|
| Android API       | Not established | Not established | Experimental; no Android build/test lane |

The artifacts target JVM 21, not Android or Kotlin/Native. Explicit provider
registration addresses discovery only; it does not make JVM bytecode or provider
dependencies Android-compatible. See [platform boundaries](../guides/android-kmp.md).

### Kotlin Multiplatform (KMP)

| Target Platform | Status | Notes |
|-----------------|--------|-------|
| JVM             | ✅ Supported | Full support |
| Android         | Experimental | JVM 21 artifacts; no verified Android target |
| Native          | ❌ Not Supported | Not currently supported |
| JS              | ❌ Not Supported | Not currently supported |

## Dependency Versions

All versions below match [`gradle/libs.versions.toml`](https://github.com/geoknoesis/kastor/blob/main/gradle/libs.versions.toml) and [`gradle/wrapper/gradle-wrapper.properties`](https://github.com/geoknoesis/kastor/blob/main/gradle/wrapper/gradle-wrapper.properties).

### Core Dependencies

| Dependency | Version | Purpose |
|------------|---------|---------|
| Kotlin     | 2.4.21  | Language runtime (repo build; KSP `2.3.13`; align with your toolchain) |
| Kotlinx Coroutines | 1.11.0 | Optional reactive / `Flow` streaming and async APIs |
| Kotlinx Serialization JSON | 1.12.0 | JSON-LD context and ontology-quality JSON support |
| SLF4J      | 2.0.20  | Logging facade |
| Google RE2/J | 1.8   | Linear-time regex evaluation for sandboxed SPARQL and SHACL `sh:pattern` |
| JUnit      | 6.1.3   | Testing framework (Jupiter & Platform, repo build) |

### Provider Dependencies

#### Jena Provider (`rdf-jena`, `rdf-jena-reasoning`)

| Dependency | Version | Purpose |
|------------|---------|---------|
| Apache Jena | 6.2.0 | RDF store, RDF 1.2 / SPARQL 1.2 engine, TDB2 persistence, and rule reasoning |
| Apache Thrift | 0.25.0 | Jena binary RDF encoding (internal build-platform floor) |

**Compatibility**: Built and tested against Jena 6.2.0 (with Apache Thrift 0.25.0). Other Jena versions are not verified.

#### RDF4J Provider (`rdf-rdf4j`, `rdf-rdf4j-reasoning`)

| Dependency | Version | Purpose |
|------------|---------|---------|
| Eclipse RDF4J | 5.3.2 | RDF store, Native Store, ShaclSail, SPARQL engine, and RDFS forward-chaining inferencer |

**Compatibility**: Built and tested against RDF4J 5.3.2. Other RDF4J versions are not verified. RDF4J 6.x jars require Java 25 and are intentionally not adopted while Kastor targets JDK 21.

#### SPARQL Provider (`rdf-sparql`)

| Dependency | Version | Purpose |
|------------|---------|---------|
| JDK HTTP client (`java.net.http.HttpClient`) | JDK 21 | SPARQL 1.1 Protocol endpoint communication (no Apache HttpClient dependency) |

**Compatibility**: Implements the SPARQL 1.1 HTTP protocol for compatible endpoints. `SELECT`, `ASK`, and `UPDATE` work out of the box; `CONSTRUCT` and `DESCRIBE` parse RDF responses when a parsing provider (`rdf-jena` or `rdf-rdf4j`) is on the classpath. Authentication, update support, server limits, query features and transaction semantics still depend on the endpoint; protocol support is not a universal interoperability guarantee.

#### Optional OWL 2 DL Reasoning (`rdf-reasoning-hermit`, excluded from `kastor-bom`)

| Dependency | Version | Purpose |
|------------|---------|---------|
| OWL API    | 5.5.1   | OWL 2 ontology loading and axiom extraction (dual LGPL-3.0 / Apache-2.0) |
| HermiT     | 1.4.5.519 | OWL 2 DL tableau reasoner (LGPL-3.0; transitive `trove4j` / `java-getopt` LGPL-2.1(+)) |

**Compatibility**: Optional opt-in module excluded from `kastor-bom` because of LGPL runtime dependencies (see `META-INF/LGPL-DEPENDENCIES-NOTICE`). Isolated from all Apache-2.0 modules by `checkNoLgplPropagation`.

#### Ontology Quality Tooling (`onto-quality-*`)

| Dependency | Version | Purpose |
|------------|---------|---------|
| ONNX Runtime (`onto-quality-embed`) | 1.31.1 | Local BERT/MiniLM sentence-embedding inference |
| WordPiece Tokenizer (`onto-quality-embed`) | Built-in pure JVM | Parses HuggingFace `tokenizer.json` directly via `jakarta.json` — **zero DJL dependencies and no DJL native runtime downloads** |
| JetBrains Koog (`onto-quality-llm-koog`) | 0.8.0 | Optional LLM-assisted pitfall explanations (Ktor `3.6.1`) |

## RDF Format Support

### Supported Formats

| Format | Parser | Serializer | Provider Support |
|-------|--------|------------|------------------|
| Turtle (TTL) | ✅ | ✅ | Jena, RDF4J |
| N-Triples (NT) | ✅ | ✅ | Jena, RDF4J |
| RDF/XML | ✅ | ✅ | Jena, RDF4J |
| JSON-LD | ✅ | ✅ | Jena, RDF4J |
| TRIG | ✅ | ✅ | Jena, RDF4J |
| N-Quads (NQ) | ✅ | ✅ | Jena, RDF4J |

**Note**: Format support depends on the underlying provider. Check provider capabilities for specific format support.

## Provider Compatibility Matrix

### Bundled Memory Provider (`rdf-core`)

| Feature | Status | Notes |
|---------|--------|-------|
| In-Memory Graph Storage | ✅ | Opt-in via `Rdf.repository { providerId = "memory" }`; stores RDF 1.2 triple terms & directional strings |
| Transactions | ✅ | Local undo log under repository lock (`readTransaction` snapshot isolation) |
| SPARQL Queries | ❌ | Graph-only; `Rdf.memory()` requires `rdf-jena` or `rdf-rdf4j` |
| Parsing / Serialization | ❌ | Requires `rdf-jena` or `rdf-rdf4j` |

### Jena Provider (`rdf-jena`)

| Feature | Jena 6.2.0 | Notes |
|---------|------------|-------|
| In-Memory Store (`memory`, `memory-inference`) | ✅ | Full support, including RDFS inference variant |
| TDB2 Store (`tdb2`, `tdb2-inference`) | ✅ | Persistent storage, including RDFS inference variant |
| RDF 1.2 Triple Terms & Base Direction | ✅ | Native `rdf:dirLangString` base direction (`supportsBaseDirection = true`) |
| SPARQL 1.1 / 1.2 Queries & Sandboxed SELECT | ✅ | Full support, scoped cursors (`withSelectRows`), bound & timed queries |
| Transactions | ✅ | Full backend ACID transaction support |
| SHACL Validation | ✅ | Via `rdf-shacl-validation` native engine |
| Rule Reasoning SPI (`rdf-jena-reasoning`) | ✅ | `RDFS`, `OWL_MICRO`, `OWL_RL`, `CUSTOM` (opt-in artifact) |

### RDF4J Provider (`rdf-rdf4j`)

| Feature | RDF4J 5.3.2 | Notes |
|---------|-------------|-------|
| Memory Store (`memory`, `memory-rdfs`) | ✅ | Full support, including RDFS inference variant |
| Native Store (`native`, `native-rdfs`) | ✅ | Persistent storage, including RDFS inference variant |
| RDF 1.2 Triple Terms & Base Direction | ⚠️ | Triple terms supported; base direction encoded as `lang--dir` tag (`supportsBaseDirection = false`) |
| SPARQL 1.1 / 1.2 Queries & Sandboxed SELECT | ✅ | Full support, scoped cursors, bound & timed queries (seconds resolution) |
| Transactions | ✅ | Backend transactions with `SNAPSHOT` read isolation |
| SHACL Validation | ✅ | Via `rdf-shacl-validation` native engine or RDF4J `ShaclSail` variants |
| RDFS Reasoning SPI (`rdf-rdf4j-reasoning`) | ✅ | `RDFS` via `SchemaCachingRDFSInferencer` (opt-in artifact; no OWL reasoner) |

### SPARQL Provider (`rdf-sparql`)

| Feature | SPARQL 1.1 Protocol | Notes |
|---------|---------------------|-------|
| SELECT Queries | ✅ | Buffered (`select`) and streamed JSON rows (`withSelectRows`); decodes SPARQL 1.2 JSON triple terms & `its:dir` |
| ASK Queries | ✅ | Full support |
| CONSTRUCT Queries | ✅ | Supported when an RDF parsing provider (`rdf-jena` or `rdf-rdf4j`) is on the classpath; throws `UnsupportedOperationException` otherwise |
| DESCRIBE Queries | ✅ | Supported when an RDF parsing provider (`rdf-jena` or `rdf-rdf4j`) is on the classpath; throws `UnsupportedOperationException` otherwise |
| UPDATE Queries | ✅ | Full support (no automatic retries) |
| Sandboxed SELECT (`SandboxedSelectQuery`) | ❌ | Explicitly refused (`UnsupportedOperationException`) because remote endpoints evaluate `SERVICE` server-side |
| Transactions | ❌ | Unsupported; throws (endpoint operations are individual HTTP requests) |

## Kotlin Version Compatibility

### Kotlin Language Features

Kastor uses the following Kotlin features:

- **Coroutines & Flow**: Optional streaming and async APIs (`parseStreamingFlow`, `validateViolationsFlow`, `selectFlow`, Koog LLM enrichment); core repository and graph APIs remain synchronous and Java-friendly
- **Serialization**: Used for JSON-LD context handling and ontology-quality JSON reports (`kotlinx-serialization-json 1.12.0`)
- **Inline Value Classes**: Used for `Iri`, `BlankNode`, and query markers; Java callers use `RdfJava` for unmangled static factories
- **Sealed Interfaces & Classes**: Used for `RdfTerm` hierarchy and structured errors
- **Extension Functions**: Used extensively for the Kotlin DSL

### Kotlin Version Requirements

| Kastor Version | Minimum Kotlin | Recommended Kotlin | Breaking Changes |
|----------------|----------------|-------------------|-----------------|
| 0.1.x          | 1.9+           | 2.3.x             | None (historical) |
| 0.3.x (current, `0.3.0-SNAPSHOT`) | 2.4 | 2.4.21 (KSP 2.3.13) | See release notes |
| 1.0.x (planned) | 2.4+          | 2.4.21+           | Stable API baseline |

## Java Version Compatibility

### Java Interoperability & Language Features

- **JDK 21 Bytecode Target**: All published jars target JVM 21 and are tested on JDK 21 (Linux, Windows, macOS).
- **Idiomatic Java 21 Facade (`RdfJava`)**: Exposes unmangled `@JvmStatic` term, graph, transaction, and SPARQL helpers alongside `@JvmStatic` factories on `Rdf` and `ShaclValidation`. See the [Java 21 Quick Start](../getting-started/java-quickstart.md).
- **JPMS Automatic Modules**: Every published jar declares an `Automatic-Module-Name` (`com.geoknoesis.kastor.*`) in `META-INF/MANIFEST.MF` and works on both traditional classpaths and the Java module path.

### Java Version Requirements

| Kastor Version | Minimum Java | Recommended Java | JVM Target |
|----------------|--------------|-------------------|------------|
| 0.1.x          | 17           | 17+                | 17 (historical) |
| 0.3.x (current, `0.3.0-SNAPSHOT`) | 21 | 21+          | 21 |
| 1.0.x (planned) | 21           | 21+                | 21 |

## Build Tool Compatibility

### Gradle

| Gradle Version | Status | Notes |
|----------------|--------|-------|
| 9.8.2 (pinned wrapper) | ✅ Supported & Tested | Repository build and `com.geoknoesis.kastor.gen` Gradle plugin are verified on Gradle `9.8.2` with configuration cache enabled |
| 9.x            | ✅ Supported | Recommended for library consumers and Gradle plugin users |
| 8.x            | ⚠️ Library consumption only | Library artifacts resolve normally; Gradle plugin is tested on Gradle `9.8.2` |
| 7.x and older  | ❌ Not Supported | Unsupported for JDK 21 / Kotlin 2.4 / Gradle 9 plugin APIs |

### Maven

| Maven Version | Status | Notes |
|---------------|--------|-------|
| 3.8+          | ✅ Supported | Recommended |
| 3.6+          | ⚠️ May Work | Not tested |
| 3.5-          | ❌ Not Supported | Too old |

## IDE Compatibility

### IntelliJ IDEA / Android Studio

| IDE Version | Status | Notes |
|-------------|--------|-------|
| 2023.1+     | ✅ Supported | Recommended |
| 2022.3+     | ⚠️ May Work | Not tested |
| 2022.2-     | ❌ Not Supported | Too old |

### Eclipse

| Eclipse Version | Status | Notes |
|-----------------|--------|-------|
| 2023-09+        | ⚠️ Limited | Kotlin support varies |
| Older           | ❌ Not Recommended | Limited Kotlin support |

## Known Compatibility Issues

### ServiceLoader on Android/KMP

**Issue**: `ServiceLoader` is not fully supported on Android and Kotlin Multiplatform.

**Impact**: Provider auto-discovery may not work.

**Solution**: Use explicit provider registration. See [Android/KMP Guide](../guides/android-kmp.md).

### RDF4J Native Store on Windows

**Issue**: RDF4J Native Store may have issues on Windows with long file paths.

**Impact**: Repository creation may fail.

**Solution**: Use shorter paths or Jena TDB2 store instead.

## Testing Compatibility

### Test Frameworks

| Framework | Version | Status |
|-----------|---------|--------|
| JUnit     | 6.1.3   | ✅ Supported |
| Kotlin Test | 2.4.21 | ✅ Supported |
| Mockito   | N/A     | Not used |

### Test Runners

| Runner | Status | Notes |
|--------|--------|-------|
| Gradle Test | ✅ Supported | Default |
| IntelliJ Test | ✅ Supported | IDE integration |
| Maven Surefire | ✅ Supported | Maven builds |

## Migration Compatibility

### Upgrading Between Versions

See [Versioning Policy](versioning-policy.md) for detailed migration information.

### Breaking Changes

Breaking changes are documented in:
- Release notes
- Migration guides
- Changelog

## Reporting Compatibility Issues

If you encounter compatibility issues:

1. **Check Documentation**: Review this document and related guides
2. **Check Known Issues**: Review GitHub issues for known problems
3. **Report Issue**: Open a GitHub issue with:
   - Platform details (OS, Java version, Kotlin version)
   - Kastor version
   - Error messages or logs
   - Steps to reproduce

## Related Documentation

- [Versioning Policy](versioning-policy.md) - Versioning strategy and guarantees
- [Installation Guide](../getting-started/installation.md) - Installation instructions
- [Android/KMP Guide](../guides/android-kmp.md) - Android and KMP specific guidance

