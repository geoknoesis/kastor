# Release contract and verification

Kastor is an experimental Kotlin/JVM library targeting JDK 21. Changes in this release affect graph lifecycle, generated type names, and failure handling. Recompile consumers and regenerate ontology sources when upgrading. API baselines establish the contract going forward; they do not establish binary compatibility with earlier published jars.

| Capability | Bundled memory | Jena | RDF4J | HTTP SPARQL |
|---|---|---|---|---|
| Local transaction rollback | Yes, undo log under a repository lock | Yes, backend transaction | Yes, backend transaction | Unsupported; throws |
| Read transaction rejects mutation | Yes | Yes | Yes | Unsupported; throws |
| Read transaction sees a stable graph and query snapshot | Yes | Yes | Yes, via RDF4J `SNAPSHOT` isolation | Unsupported; throws |
| SPARQL | No | Yes | Yes | Endpoint-dependent |
| Inference | No | RDFS variants | RDFS variants | Endpoint-dependent, not advertised |
| Persistence | No | TDB2 variants | Native variants | Endpoint-managed |
| Scoped SELECT cursor | Unsupported | Yes | Yes | Incremental JSON rows |
| Bound and timed SELECT | Unsupported | Yes | Yes, ordinary queries use seconds resolution | Yes, client-side bindings and whole-call deadline |
| RDF triple terms | In-memory values | Backend/format-dependent | Backend/format-dependent | Decoded from SPARQL 1.2 JSON SELECT results; rejected in write/binding formatting (`supportsTripleTerms = false`) |

`createGraph` returns an idempotent graph view. Empty named graphs are not portably durable: use `hasGraph`/`listGraphs` to discover graphs containing statements. Graph views obtained from local repositories reject operations after the repository closes. Nested write transactions join the outer transaction; a `readTransaction` nested inside a write `transaction` rejects writes within its scope, and catching an inner exception inside the outer block does not create a savepoint. Close repositories outside active transactions. `clear` on a graph affects only that graph; repository `clear` affects the dataset. Dataset imports append transactionally.

Use `withSelectRows(query) { rows -> ... }` or `withConstructTriples(query) { triples -> ... }` for scoped consumption. Do not return the sequence from the callback: backend resources close when the callback returns. Existing `select`, `construct`, and `describe` APIs collect results before returning. For parsing, use `Rdf.openTripleStream(input, format).use { triples -> ... }`; the scoped parser owns and closes the supplied input. Every other parse entry point that takes a stream (`Rdf.parseFromInputStream`, `Rdf.parseStreaming`, `Rdf.parseDataset(repository, stream, ...)`) leaves the stream to the caller: it is read but never closed, whichever provider parses it. The legacy sequence parser is eager so abandoning an ordinary sequence cannot retain a parser.

The HTTP adapter limits responses to 32 MiB by default and has finite connect/read timeouts. Increase the constructor limit explicitly for larger trusted results. `addTriple` and `addTriples` accept blank nodes (a connected blank-node component passed to `addTriples` is kept together in one request up to `maxBlankNodeComponentTriples`, and every request creates fresh remote blank nodes). Blank-node lookups (`hasTriple`, `find`) and blank-node constant deletion (`removeTriple`, `removeTriples`) are rejected because labels do not identify existing remote nodes across requests. Use an explicit SPARQL `DELETE WHERE` pattern for remote blank-node deletion. Multi-request operations do not provide atomic read/modify/write semantics.

Native SHACL validates a requested focus node against the full data graph. `maxViolations` caps stored report entries while validity considers every evaluated severity; `violationsTruncated` reports omitted results. Timeouts are cooperative through traversal, regex input, and backend query execution. They are not a hard process deadline for arbitrary third-party code. Combined graph limits include expanded/imported shapes. Compiled shapes have a validator-local LRU capacity of 64; version tags have an LRU capacity of 4096. `ShapeCacheControl` exposes cache statistics and explicit invalidation. Evicted tags no longer retain stale-version detection history. Native parallel/streaming options throw when requested. Convenience presets use supported options. Core validation constructs a query dataset only when a SPARQL constraint needs it.

HermiT separates consistency, classification, and materialization. It disposes engine resources on exit and applies engine task timeouts and bounded materialization/serialization. Its memory setting is an admission/output budget, not a JVM heap quota. For hard memory or wall-clock isolation, run reasoning in a separately limited process. Incremental reasoning, result caching, custom rules, and streaming are explicitly unsupported in this adapter. `rdf-reasoning-hermit` is excluded from `kastor-bom` because its runtime dependencies carry LGPL-3.0 / LGPL-2.1(+) terms (documented in `META-INF/LGPL-DEPENDENCIES-NOTICE` and POM license comments).

Generated domain classes use JSON-LD type aliases consistently. Each ontology owns a separate output directory and manifest; regeneration deletes obsolete files listed in that manifest. Separate interface/wrapper packages are supported. Properties whose target has no generated shape fall back to IRI strings. Generated delegates and extras are memoized snapshots after first access; materialize a fresh wrapper after changing data. The concurrent factory registry uses last-write-wins registration for compatibility; applications should register a single factory per interface and remove class-loader-specific entries when unloading plugins.

Similarity search uses an exact metric tree and validates finite, consistently sized, normalized vectors. Pruning depends on dimension and distribution; dense result sets remain quadratic. No approximate recall claim or production throughput improvement is implied without workload measurements. Isomorphism uses compact refinement plus exact blank-node matching and throws after its configurable search-state budget on difficult symmetric graphs.

Model downloads are pinned to an immutable upstream revision, hash-verified where expected hashes are supplied, and published atomically under a cache lock. Embedding inference and close share a lock; the model owns its pure-JVM WordPiece tokenizer (zero DJL runtime downloads) and ONNX session. The default URL loader admits four workers and 256 queued requests, returning an exceptional future on overload. Cancelling a future closes active HTTP I/O.

## Published artifacts and BOM

Kastor publishes **27 Gradle modules** (**28 Maven publications** including the Gradle plugin marker `com.geoknoesis.kastor.gen:com.geoknoesis.kastor.gen.gradle.plugin`). Library and tool artifacts use the group `com.geoknoesis.kastor` and one naming scheme enforced by `scripts/check-staged-publications.py`:

- **16 `rdf-*` modules:** `rdf-core`, `rdf-holon`, `rdf-rdfb`, `rdf-sparql-contract`, `rdf-sparql-lang`, `rdf-shacl-dsl`, `rdf-shacl-validation`, `rdf-jena`, `rdf-jena-reasoning`, `rdf-rdf4j`, `rdf-rdf4j-reasoning`, `rdf-sparql`, `rdf-reasoning`, `rdf-reasoning-hermit`, `rdf-testkit`, `rdf-cli`.
- **5 `kastor-gen-*` modules:** `kastor-gen-runtime`, `kastor-gen-processor`, `kastor-gen-gradle-plugin` (plus the plugin marker `com.geoknoesis.kastor.gen:com.geoknoesis.kastor.gen.gradle.plugin`), `kastor-gen-validation-jena`, `kastor-gen-validation-rdf4j`.
- **5 experimental `onto-quality[-*]` modules (excluded from `kastor-bom`):** `onto-quality`, `onto-quality-metrics`, `onto-quality-embed`, `onto-quality-llm-koog`, `onto-quality-cli`.
- **1 BOM platform:** `kastor-bom`.

`kastor-bom` constrains all **18** core Apache-2.0 published Kastor library modules. `:bom:verifyBomCoverage` (part of `check`) keeps it complete. Eight published modules are intentionally excluded from `kastor-bom`:

- **`kastor-gen-processor` and `kastor-gen-gradle-plugin`** are build-time artifacts (added via `ksp(...)` or `plugins {}`), excluded so tooling and Gradle API jars never enter runtime classpaths.
- **`onto-quality`, `onto-quality-metrics`, `onto-quality-embed`, `onto-quality-llm-koog`, and `onto-quality-cli`** are experimental ontology-QA tooling modules (carrying optional native ONNX / Koog LLM stacks); consume them with explicit coordinates and versions.
- **`rdf-reasoning-hermit`** is an optional OWL 2 DL adapter whose Kastor source is Apache-2.0, but whose runtime dependencies carry LGPL-3.0 (`net.sourceforge.owlapi:org.semanticweb.hermit`), LGPL-2.1(+) (`net.sf.trove4j:trove4j`, `gnu.getopt:java-getopt`), and dual LGPL-3.0/Apache-2.0 (`net.sourceforge.owlapi:owlapi-*`). Consumers must opt in explicitly by coordinate and version. `checkNoLgplPropagation` (part of `check` on every non-HermiT JVM module) guarantees HermiT and its LGPL transitive graph never leak onto any Apache-2.0 module's compile or runtime classpath.

The BOM does **not** import third-party platforms or security floors. The Kastor build applies Jackson, Netty and OpenTelemetry alignment plus floors for Guava, commons-beanutils, HttpComponents, apache-mime4j, libthrift, jsoup, commons-lang3, lz4-java, SLF4J, Caffeine, commons-codec and commons-io internally through the non-published `gradle/build-platform` project. Applications that need the same floors should declare them in their own builds; current versions are in `gradle/libs.versions.toml`.

**License & notice bundling.** Every published JAR (binary, sources, and javadoc) bundles `META-INF/LICENSE` (Apache-2.0) and `META-INF/NOTICE` (including module-specific third-party notices such as `rdf/holon/NOTICE` for the W3C SHACL-for-SHACL graph). `rdf-reasoning-hermit` additionally bundles `META-INF/LGPL-DEPENDENCIES-NOTICE` and declares LGPL runtime comments in its POM metadata.

**Normalized CycloneDX SBOMs and provenance.** Every published JVM module (all 25 library/plugin modules; all except `kastor-bom` and the Gradle plugin marker) carries a normalized CycloneDX SBOM of its runtime dependency closure, `<artifactId>-<version>-cyclonedx.json` and `-cyclonedx.xml`, generated by the `org.cyclonedx.bom` plugin (`cyclonedxDirectBom`) over the dedicated `sbomRuntimeClasspath` configuration (which excludes the build-internal `build-platform` constraints so internal alignment BOMs do not pollute published SBOMs). Internal Kastor project dependencies in the SBOM are normalized to their published Maven `artifactId` and `pkg:maven/com.geoknoesis.kastor/<artifactId>@<version>` PURLs (for example `rdf-sparql-contract` rather than the Gradle project directory name `sparql-contract`). The release workflow detaches and verifies PGP `.asc` signatures for every jar, POM, Gradle `.module` file, and CycloneDX SBOM, and records a GitHub build provenance attestation for every published file and the Central bundle; verify a downloaded file with `gh attestation verify <file> --repo geoknoesis/kastor`.

**Gradle Plugin Portal.** `:kastor-gen:gradle-plugin` applies `com.gradle.plugin-publish` for plugin ID `com.geoknoesis.kastor.gen` (marker `com.geoknoesis.kastor.gen:com.geoknoesis.kastor.gen.gradle.plugin`, artifact `kastor-gen-gradle-plugin`). Tagged releases publish the Maven artifacts via Maven Central Portal (`https://central.sonatype.com/`) and publish the plugin to the Gradle Plugin Portal (`https://plugins.gradle.org/plugin/com.geoknoesis.kastor.gen`) from `.github/workflows/publish.yml` once portal credentials are configured in the `release` environment.

No artifacts have been published to Maven Central yet. Use `./gradlew publishToMavenLocal` or a composite build to consume the current `-SNAPSHOT`.

## Standards status and scope

Checked on 2026-11-19: [RDF 1.2 Concepts](https://www.w3.org/TR/2026/CRD-rdf12-concepts-20261116/)
is a Candidate Recommendation Draft; [SPARQL 1.2 Query](https://www.w3.org/TR/2026/WD-sparql12-query-20261119/)
and [SHACL 1.2 Core](https://www.w3.org/TR/2026/WD-shacl12-core-20261116/) are Working
Drafts. Implementing parts of these drafts is not W3C certification or a claim
that every feature of every provider conforms. The pinned conformance manifests,
capability flags, unsupported-feature lists and test results define the tested
surface. Draft requirements and upstream test suites may change.

## Compatibility policy

Kastor is in 0.x. Until 1.0, **every breaking change bumps at least the minor version** (`0.3.x` to `0.4.0`); patch releases contain only compatible fixes. From 1.0, breaking changes require a major version. Every breaking change is listed under *Breaking changes* in [CHANGELOG.md](https://github.com/geoknoesis/kastor/blob/main/CHANGELOG.md) with migration steps.

A change is breaking when it is any of:

- **Source-incompatible:** code that compiled against the previous version no longer compiles or silently resolves to a different declaration. Examples: removing or renaming a public declaration, changing a parameter or return type, adding an abstract member to an interface or class that consumers implement or extend, adding a subtype to a sealed hierarchy that consumers match exhaustively, or changing a default argument's meaning.
- **Binary-incompatible:** the change removes or alters an existing entry in a module's checked-in ABI dump (`<module>/api/*.api`). All 25 published JVM modules maintain `.api` baselines validated by `checkKotlinAbi` during `check`; updating a dump with `updateKotlinAbi` is a deliberate, reviewed act, and `scripts/compare-api-dumps.py` rejects removed or changed declarations and new abstract members between two dumps. Pure additions are compatible. All published Kotlin library modules additionally enforce explicit visibility and return types (`-Xexplicit-api=strict`) and treat compiler warnings as errors (`-Werror`).
- **Behaviourally incompatible:** documented behaviour changes, including this release contract, KDoc, serialized output (for example RDF labels and formats), generated code names and shapes, default option values, exception types, and resource-ownership or threading rules. Fixing behaviour that contradicted its documentation is a bug fix, but it is still called out in the changelog when callers may depend on the old behaviour.
- **Platform-incompatible:** raising the minimum JDK or Kotlin version, or a major upgrade of a third-party library whose types appear in Kastor's public API (Jena, RDF4J, OWL API).

**Deprecation.** A declaration is deprecated with `@Deprecated(level = WARNING)` and a `ReplaceWith` where possible, for at least one minor release before it moves to `ERROR` and then to removal. Security and correctness fixes may break without a deprecation cycle; the changelog says so explicitly. After 1.0, deprecated APIs are removed only in a major release.

**Supported platforms.** Artifacts target **JDK 21** bytecode and are tested on JDK 21 on Linux, Windows and macOS on every pull request and push to `main`, and weekly. Consumers need a **Kotlin 2.4** compiler or newer. Use the Kotlin and KSP versions in the [version catalog](https://github.com/geoknoesis/kastor/blob/main/gradle/libs.versions.toml) to match Kastor's build and code generator. The Gradle plugin is tested with the version pinned by the [Gradle wrapper](https://github.com/geoknoesis/kastor/blob/main/gradle/wrapper/gradle-wrapper.properties). Changes to those pins are platform changes under this policy.

## Local release checks

The step-by-step procedure for the first CI run, GitHub configuration and tagging is the [release checklist](release-checklist.md).

1. Install JDK 21. Run `./gradlew check conformanceSmokeTest` for deterministic offline-service tests: the model-downloading and billed OpenAI tests are opt-in (`KASTOR_RUN_EMBEDDING_TESTS=1`, `KASTOR_RUN_OPENAI_LLM_TESTS=1`) and stay off by default.
2. Run `./gradlew jacocoTestReport`; XML and HTML reports are under each module's build reports directory. `check` enforces per-module line-coverage floors (`coverageFloors` in the root `build.gradle.kts`), set about ten points below measured coverage and ratcheted upwards over time.
3. Run `./gradlew cleanReleaseRepository publishAllPublicationsToStagingRepository`. It writes only `build/release-repository`. Published Kotlin modules include Dokka HTML in their documentation jars, `META-INF/LICENSE` and `META-INF/NOTICE` in their jars (`rdf-reasoning-hermit` also includes `META-INF/LGPL-DEPENDENCIES-NOTICE`), normalized CycloneDX SBOMs (`-cyclonedx.json` / `-cyclonedx.xml`), and shared POM metadata. Staging may be unsigned; set `KASTOR_SIGNING_KEY` and `KASTOR_SIGNING_PASSWORD` to sign it. `./gradlew centralBundle` builds the Maven Central Portal bundle. It refuses `-SNAPSHOT` versions and fails without a signing key. Only `.github/workflows/publish.yml` uploads releases: it runs on a `vX.Y.Z` tag matching `version` in `gradle.properties`, reruns release readiness, requires approval on the protected `release` environment, signs all artifacts including SBOMs, uploads the Maven Central Portal bundle, and publishes `com.geoknoesis.kastor.gen` to the Gradle Plugin Portal.
4. Check the staged BOM and jars from an independent consumer. The Gradle plugin TestKit suite additionally compiles/runs generated interfaces and exercises input changes and shape removal.
5. Review API changes before deliberately updating checked-in baselines with `./gradlew updateKotlinAbi`. `checkKotlinAbi` is part of module checks. Dependency changes require reviewed lockfile updates (`--write-locks`) and verification metadata updates (`--write-verification-metadata sha256`). Checksums protect against changed artifacts; they do not certify dependency safety.
6. Run the pinned full conformance workflow before a public release. It verifies minimum executed counts. Known backend limitations are reported as skipped tests and must remain visible in release notes. CI runs JDK 21 on Linux, Windows, and macOS on every pull request and push to `main`, and weekly. Executed-test floors and `scripts/test-skip-allowlist.json` make new skips fail the gate. External embedding/LLM integrations remain opt-in.

TDB memory-mapped files can remain undeletable on Windows until JVM exit, so persistent test directories are cleaned by the enclosing CI runner lifecycle. See the [Jena TDB FAQ](https://jena.apache.org/documentation/tdb/faqs.html). ABI and documentation configuration follows the [Kotlin compatibility guide](https://kotlinlang.org/docs/gradle-binary-compatibility-validation.html) and [Dokka guide](https://kotlinlang.org/docs/dokka-gradle.html).
