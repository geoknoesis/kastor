# Dependency upgrade plan

Status reconciled with [`gradle/libs.versions.toml`](https://github.com/geoknoesis/kastor/blob/main/gradle/libs.versions.toml) and [`gradle/wrapper/gradle-wrapper.properties`](https://github.com/geoknoesis/kastor/blob/main/gradle/wrapper/gradle-wrapper.properties) (version `0.3.0-SNAPSHOT`, Gradle `9.8.2`, Kotlin `2.4.21`, JDK `21`). Every dependency bump rewrites module lockfiles and `gradle/verification-metadata.xml`, so upgrades happen as focused pull requests, **one family per PR**, using the procedure below.

## Procedure for each upgrade

1. Change the version in `gradle/libs.versions.toml` only; no literal versions in build files.
2. Refresh locks and checksums with `scripts/refresh-dependency-locks.sh` (verification is strict, so the
   order of its three Gradle passes matters), then review the lockfile diff.
3. Record the tool classpaths that are only resolved at execution time by running the build once with
   `--write-verification-metadata sha256` (`check buildHealth jacocoTestReport publishAllPublicationsToStagingRepository`
   and the benchmark compile tasks), prune unreferenced components, and confirm with an empty Gradle user home (`-g <empty dir>`) that the build still verifies.
4. Run `./gradlew check conformanceSmokeTest` and `python scripts/audit-dependencies.py`.
5. Update `CHANGELOG.md` under *Changed (build)*.

## Current pinned versions and upgrade tracker

| # | Dependency | Current (`libs.versions.toml`) | Target / Status | Why / risk |
|---|---|---|---|---|
| 1 | GitHub Actions (SHA-pinned) | checkout `v7.0.1`, setup-java `v6.1.0`, upload-artifact `v7.0.2`, download-artifact `v8.0.2`, attest-build-provenance `v4.2.2` | Current majors (Node 24) | SHA-pinned across workflows. Dependabot keeps SHAs and `# vX.Y.Z` comments in sync. |
| 2 | `me.champeau.jmh` plugin | `0.7.4` (`jmh 1.37`) | Current | Benchmarks only. |
| 3 | Kotlin / KSP / Gradle wrapper | Kotlin `2.4.21`, KSP `2.3.13`, Gradle `9.8.2` | Current | Verified on JDK 21 across Linux, Windows, and macOS. |
| 4 | `kotlinx-coroutines` | `1.11.0` | Current | Compiled and tested with Kotlin `2.4.21`. |
| 5 | `kotlinpoet` / `kotlinpoet-ksp` | `2.4.0` | Current | Gated by `:kastor-gen:processor` and `:kastor-gen:gradle-plugin` TestKit suites. |
| 6 | `kotlinx-serialization-json` | `1.12.0` | Current | Used by JSON-LD / onto-quality tooling and benchmarks. |
| 7 | JUnit Jupiter / Platform | `6.1.3` (single `junit` catalog version) | Current | Major version (JDK 17+ baseline). `.github/dependabot.yml` groups `org.junit*`. |
| 8 | Apache Jena / RDF4J | Jena `6.2.0` (Thrift `0.25.0`), RDF4J `5.3.2` | Current (JDK 21 line) | RDF4J `6.x` requires Java 25 (see spike below) and is deferred while Kastor targets JDK 21. |
| 9 | ONNX Runtime (`onto-quality-embed`) | `1.31.1` + built-in pure-JVM `WordPieceTokenizer` | Current (**DJL tokenizers removed**) | `:tools:onto-quality-embed` no longer depends on `ai.djl.huggingface:tokenizers` and performs **no DJL native runtime downloads**. HuggingFace `tokenizer.json` files are parsed directly in pure JVM via `jakarta.json` (`2.0.1`). |
| 10 | `ai.koog:koog-agents` | `0.8.0` (pre-1.0, Ktor `3.6.1`) | `1.0.x` when released | Breaking API changes expected; isolated to `:tools:onto-quality-llm-koog`. |
| 11 | OWL API + HermiT (`rdf-reasoning-hermit`) | OWL API `5.5.1` + HermiT `1.4.5.519` | Isolated opt-in LGPL module | Isolated strictly to `:rdf:reasoning-hermit` (excluded from `kastor-bom` and guarded by `checkNoLgplPropagation`). |
| 12 | Build/publish plugins | `dependency-analysis 3.20.0`, `dokka 2.2.0`, `plugin-publish 2.2.1`, `cyclonedx 3.5.1` | Current | Enforces `buildHealth`, Dokka javadoc JARs, Gradle Plugin Portal metadata, and CycloneDX SBOMs. |

Security floors (Jackson `2.22.4`, Netty `4.2.19.Final`, OpenTelemetry `1.67.0`, Guava `33.7.2-jre`, HttpComponents `httpclient5 5.6.5` / `httpcore5 5.4.4`, `apache-mime4j 0.8.15`, `libthrift 0.25.0`, `jsoup 1.23.2`, `commons-lang3 3.21.0`, `commons-io 2.22.0`, `commons-codec 1.23.0`, `lz4-java 1.12.1`, `caffeine 3.3.1`, `slf4j 2.0.20`, `re2j 1.8`) live in `gradle/build-platform` and `gradle/libs.versions.toml`. Raise them as part of the same procedure when advisories appear. They are build-internal and are not published to consumers.

## Major upgrades: triage

Majors are never applied by the grouped minor/patch PR. Each gets its own branch following the procedure above.

| Dependabot PR | Upgrade | Decision | Reason / preconditions |
|---|---|---|---|
| #25 + #24 | JUnit Jupiter 5.13.4 -> 6.1.3, Platform launcher 1.13.4 -> 6.1.3 | **Done** | Applied together on one branch. JUnit 6 raises the baseline to Java 17 (Kastor builds on JDK 21). `.github/dependabot.yml` groups `org.junit*` for all update types. |
| #23 | RDF4J 5.3.x -> 6.1.0 | **Blocked: needs a Java 25 baseline decision** (spiked 2026-10-01, see below) | Every RDF4J 6.x jar is compiled for Java 25 (class file version 69); Kastor builds, tests and documents JDK 21. `.github/dependabot.yml` ignores RDF4J major versions until the Java baseline is decided; Kastor tracks the RDF4J `5.3.x` line (`5.3.2`). |
| #22 / #28 | Minor/patch group (since advanced to `onnxruntime 1.31.1`, `kotlinx-serialization-json 1.12.0`, `dependency-analysis 3.20.0`, Gradle wrapper `9.8.2`, Kotlin `2.4.21`; DJL tokenizers subsequently removed from `:tools:onto-quality-embed`) | **Done** | Applied with refreshed locks and verification metadata. `dependency-analysis` resolves its own `kotlin-metadata-jvm`, so no buildscript pin is needed. |
| #12 | `httpclient5 5.6.1` | **Closed** | Older than the `5.6.5` security floor in `gradle/build-platform`. |

## RDF4J 6 spike (2026-10-01, branch `deps/rdf4j6`)

Outcome: **not applied**. `rdf4j = "6.1.0"` resolves and locks cleanly, but the build cannot be made green on JDK 21.

Blockers, in order:

1. **Java baseline.** All 47 RDF4J 6.1.0 jars on the `rdf-rdf4j` runtime classpath have class file version 69 (the
   RDF4J parent POM sets `java.version` 25 for 6.0.0, 6.0.1 and 6.1.0). On JDK 21 they fail to load with
   `UnsupportedClassVersionError`. The Kotlin compiler still reads them, so `compileKotlin` reports only the API errors
   below; every test JVM would fail. Adopting RDF4J 6 means moving the toolchain (`jvmToolchain(21)`, the daemon pin in
   `gradle/gradle-daemon-jvm.properties`, the nine `java-version: "21"` workflow entries, `release-smoke`) and the
   documented consumer requirement ("JDK 21+") to Java 25, at least for every module that loads RDF4J: `rdf-rdf4j`,
   `rdf-rdf4j-reasoning`, `kastor-gen-validation-rdf4j`, and the tests of `testkit`, `conformance`, `shacl-validation`,
   `jena-reasoning`, `examples` and the SHACL benchmarks.
2. **RDF-star model removed.** `org.eclipse.rdf4j.model.Triple` (a `Resource`, usable as a subject) is gone. RDF 1.2
   triple terms are `org.eclipse.rdf4j.model.TripleTerm`, a `Value` that is not a `Resource`, created with
   `ValueFactory.createTripleTerm`. This is the only removed class among the 50 RDF4J types Kastor imports, and it
   causes all 62 compile errors (`Rdf4jTerms.kt`, `Rdf4jGraph.kt`, `Rdf4jRepository.kt`, `Rdf4jFormatSupport.kt`;
   downstream modules were not reached). The quoted-triple-subject machinery built on it has no equivalent and has to
   be deleted rather than ported: deterministic `kastor-star-` reifier blank nodes, `QuotedLevel` tracking, the
   explicit `rdf:reifies` bookkeeping, and about 520 lines of tests (`Rdf4jRdfStarSubjectTest`,
   `Rdf4jReifierLimitsTest`, `Rdf4jReifierRoundTripTest`, `Rdf4jReifiesSetSemanticsTest`).
3. **Behaviour changes to adopt** (measured with a standalone probe on JDK 25):
   - Rio parses `<< s p o >> q z` and annotations into `_:b rdf:reifies <<( s p o )>>` with fresh blank nodes, reads and
     writes `<<( s p o )>>`, and writers emit a `VERSION "1.2"` / `@version` header.
   - Literals carry a native base direction (`createLiteral(label, lang, BaseDirection)`, datatype `rdf:dirLangString`).
     `createLiteral("x", "ar--rtl")` is a different, direction-less literal, so the `lang--dir` tag encoding must be
     replaced, and native stores written by Kastor on RDF4J 5 hold the encoded form (data migration or a read fallback).
   - `NativeStore` now stores triple terms, so the `native*` variants would advertise them.
   - SPARQL: `LANG` returns the plain tag, `LANGDIR`/`hasLANGDIR`, `"x"@ar--rtl`, `VERSION "1.2"`, `<<( )>>` in triple
     patterns and `setBinding` with a triple term all work. `<<( )>>` inside `FILTER` is still a syntax error and
     `BIND(<<( s p o )>> AS ?t)` yields no row, so `TRIPLE(...)` is the form to use in expressions.
     `Rdf4jRepository.sparqlConstant` writes `<< s p o >>`, which now means a reified triple, and must be rewritten.
   - Capabilities (`rdfVersion`, `supportsBaseDirection`, `sparqlVersion`, advertised `-1.2` formats), the conformance
     skip allowlist (RDF4J baseline 1050 run / 175 skipped) and the provider docs change accordingly.
4. **Footprint.** RDF4J 6 adds Jackson 3 (`tools.jackson` 3.2.1), `datasketches-java` 9.0.0, `httpclient5` 5.6.4 /
   `httpcore5` 5.4.3 and `rdf4j-http-client-{api,jdk,apache5}`, and raises `jsonld-java` to 0.13.6 and `commons-text`
   to 1.15.0. `scripts/audit-dependencies.py` and the staging gate were not run against this set.

The optional OWL API/HermiT transitive graph is isolated strictly to `:rdf:reasoning-hermit` (excluded from `kastor-bom` and never on the runtime classpath of `:tools:onto-quality*` or any other Apache-2.0 module, enforced by `checkNoLgplPropagation`). A consumer that opts into both `rdf-reasoning-hermit` and `rdf-rdf4j` on one classpath should keep OWL API's Rio dependencies aligned; with RDF4J 6.x that combination should be treated as unsupported.

The Kotlin ABI of the three modules names only `Repository`, `Resource`, `Statement` and `Value`, which all still
exist, so the ABI dumps would stay unchanged. The break for consumers is the Java baseline, the RDF4J major on their
classpath, and the changed reification and base-direction behaviour.

Estimate once Java 25 is accepted: 3 to 5 days. Toolchain and CI move (0.5 to 1 day, including checking JaCoCo,
Dokka and KSP on Java 25); provider rewrite and replacement tests (1.5 to 2 days); SPARQL bindings, capabilities,
conformance allowlist and SHACL sail checks (1 day); docs, migration note and release gates (0.5 day).

## Temporary pins

None at present.

- **Removed 2026-10-01:** `build.gradle.kts` pinned `org.jetbrains.kotlin:kotlin-metadata-jvm:2.4.20` in its
  `buildscript` classpath because dependency-analysis 3.12.0 bundled kotlin-metadata-jvm 2.2.x, which cannot read
  Kotlin 2.4 metadata. dependency-analysis 3.19.2 resolves kotlin-metadata-jvm 2.4.10 through its own
  `dependencyAnalysisKotlinMetadataClasspath` configuration (visible in the module lockfiles) and `./gradlew buildHealth`
  runs on Kotlin 2.4.20 without the pin. `scripts/check-build-pins.py` (CI) still compares such a literal with `kotlin`
  in `gradle/libs.versions.toml` if the pin is ever reintroduced; a missing pin passes.

## Open Dependabot branches (origin, historical list from 2026-09-13)

These branches predate the remediation round. Several are stale because the default branch is
already newer. Close or rebase them rather than merging as-is:

| Branch | Proposed | Note |
|---|---|---|
| `dependabot/github_actions/actions-184f916e35` | grouped action bumps | Superseded by SHA pinning; Dependabot will reopen with SHA updates. |
| `dependabot/gradle/com.microsoft.onnxruntime-onnxruntime-1.26.0` | onnxruntime 1.26.0 | Step 7. |
| `dependabot/gradle/com.squareup-kotlinpoet-2.3.0` | kotlinpoet 2.3.0 | Step 4 (merge with the `-ksp` branch). |
| `dependabot/gradle/com.squareup-kotlinpoet-ksp-2.3.0` | kotlinpoet-ksp 2.3.0 | Step 4. |
| `dependabot/gradle/coroutines-1.11.0` | coroutines 1.11.0 | Step 3. |
| `dependabot/gradle/gradle-wrapper-9.5.1` | wrapper 9.5.1 | Already on 9.5.1: close. |
| `dependabot/gradle/me.champeau.jmh-0.7.3` | jmh plugin 0.7.3 | Step 2. |
| `dependabot/gradle/org.apache.httpcomponents.client5-httpclient5-5.6.1` | httpclient5 5.6.1 | Older than the current 5.6.4 floor: close. |
| `dependabot/gradle/org.jetbrains.kotlinx-kotlinx-serialization-json-1.11.0` | serialization 1.11.0 | Step 5. |
| `dependabot/gradle/org.junit.jupiter-junit-jupiter-6.0.3` | JUnit Jupiter 6.0.3 | Step 6, done with 6.1.3: close. |
| `dependabot/gradle/org.junit.platform-junit-platform-launcher-6.0.3` | JUnit Platform 6.0.3 | Step 6, done with 6.1.3: close. |

Dependabot PRs cannot pass on their own because they don't refresh lockfiles or verification
metadata. Check out the branch, run steps 2–4 of the procedure, and push.

## Verification metadata hygiene

- `gradle/verification-metadata.xml` accumulates entries over time because Gradle only adds entries during `--write-verification-metadata`. Regenerate the file periodically (quarterly, or after each upgrade family) on a machine with at least 8 GB free memory with `scripts/regenerate-verification-metadata.sh`, which starts from an empty component list, resolves every configuration, and runs the build and consumer checks. Review the diff: it must only remove superseded components (or re-add identical checksums), never change an existing checksum.
- `verify-signatures` is `false`: only SHA-256 checksums are verified. Enabling PGP signature verification (with `<trusted-keys>`) would detect a compromised upstream re-publication that checksums recorded after the fact cannot. Recommended once the dependency set is stable.
