# Changelog

All notable changes to Kastor are documented in this file. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project adheres
to semantic versioning where every breaking change bumps at least the minor
version while we are in 0.x. What counts as breaking (source, binary, behavioural),
the deprecation policy and the supported JDK/Kotlin versions are defined in the
[compatibility policy](docs/reference/release-contract.md#compatibility-policy).

## [Unreleased]

Version on `main`: `0.3.0-SNAPSHOT`. Nothing from this section has been published yet.

Tags: releases are tagged `vX.Y.Z`. The historical tag `0.2.1` (no `v` prefix) predates this convention
and is kept as is; it was never published to Maven Central.

Layout: while 0.3.0 is in development, this section is grouped by remediation round and then by subsystem. Every
entry of rounds eleven and twelve starts with its Keep a Changelog kind (**Added**, **Changed**, **Deprecated**,
**Removed**, **Fixed** or **Security**, with a qualifier such as "breaking" or "API" in parentheses). At release the
entries are regrouped under those kind headings.

### Breaking changes

> See the step-by-step [0.2.x → 0.3 Migration Guide](docs/kastor/guides/migrating-to-0.3.md) for before/after Kotlin and Gradle examples.

- **Package reorganization (JPMS split-package elimination):** moved `:rdf:shacl-dsl` to
  `com.geoknoesis.kastor.rdf.shacl.dsl` and `:rdf:sparql-lang` to `com.geoknoesis.kastor.rdf.sparql.lang`,
  eliminating all JPMS split packages across the 25 published modules. Update imports accordingly.
- **Internalized `:rdf:sparql-contract`:** `:rdf:sparql-contract` is now an internal-only `implementation`
  dependency of `:rdf:core` under `com.geoknoesis.kastor.rdf.sparql.internal`; query marker types
  (`SparqlSelectQuery`, `UpdateQuery`) live directly in `:rdf:core`.
- **Removed deprecated and unused APIs:** removed the 6 previously deprecated no-op `ValidationConfig` fields
  (`batchSize`, `enableExplanations`, `enableSuggestions`, `validateInactiveShapes`, `customParameters`,
  `streaming`), removed `MetricsConfig.includeSubPropertyMetrics`, and removed `Rdf4jValidation.MAX_CACHED_GRAPHS`.
- **Binary ABI hardening (non-`data` value classes):** converted evolving public configuration, capability,
  result, and report `data class`es across `:rdf:core`, `:rdf:reasoning`, `:rdf:shacl-validation`, and
  `tools/onto-quality*` to immutable non-`data` classes (preserving `equals`, `hashCode`, `toString`, and `copy`
  while removing `componentN()` destructuring). Replace destructuring declarations with property access.
- **`ValidatorRegistry` provider ordering:** `ValidatorRegistry` now selects providers highest `priority()`
  first, matching `ProviderRegistry` and `ReasonerRegistry`.
- **Unified exception hierarchy:** `ShaclValidationException` and `ReasoningException` now extend
  `RdfExtensionException` (part of the `RdfException` hierarchy).
- **Strict API and compiler enforcement:** `-Xexplicit-api=strict` and `-Werror` are now enabled across all
  published Kotlin library modules.
- **Zero-mangling Java 21 ABI (un-inlined value types):** converted `Iri`, `BlankNode`, `ProviderId`, `VariantId`,
  `SparqlSelectQuery`, `SparqlAskQuery`, `SparqlConstructQuery`, `SparqlDescribeQuery`, `UpdateQuery`, and `FindingRef`
  from `@JvmInline value class` to regular `final class`es so Java 21 callers can use `FOAF.NAME`, `Rdf.iri(...)`,
  and every repository/graph API directly with zero Kotlin name mangling.
- **Focused Kastor Gen annotations (breaking / DX):** introduced `@RdfEntity`, `@RdfProperty`, `@RdfOntology`, and
  `@RdfDsl` (resolving the `Rdf` vs `@Rdf` symbol collision with `com.geoknoesis.kastor.rdf.Rdf`) and turned invalid
  mutually exclusive `@Rdf` combinations into KSP compile errors.
- **Kastor Gen validation wiring:** generated KSP wrappers now wire `EMBEDDED` and `EXTERNAL` `ValidationContext`s
  directly into `override val rdf: RdfHandle`, making `wrapper.asRdf().validate()` work out of the box. Added
  `OntoMapper.validate(...)`, `OntoMapper.writeToGraph(...)`, and `SharedValidators.withShared(...)`.
- **Direct SHACL exception propagation:** `ShaclValidation` no longer double-wraps `ShapeCompileException`,
  `UnsupportedShaclFeatureException`, `ShapesGraphNotFoundException`, or `UnsupportedProfileException` inside
  `ShaclValidationException`.
- **`SPARQL12` vocabulary namespace:** moved non-W3C Kastor extension IRIs out of `http://www.w3.org/ns/sparql#` to
  `https://geoknoesis.com/kastor/ns/sparql12#`.
- **`kastor-bom` alignment:** evicted experimental `tools/onto-quality*` modules from `kastor-bom` (leaving 18
  production Core BOM members) and decoupled `tools/onto-quality*` from compile-time Apache Jena / ARQ coupling.
- **Builder-based configuration:** added ABI-safe Builders for `ProviderCapabilities`, `SparqlEndpointConfig`,
  `Rdf.repository { option(...) }`, and `RdfJava` value-returning transaction/serialization helpers.
- **`rdf/rdfb` & `rdf/holon` hardening:** added checked 64-bit index offsets, `AutoCloseable` `RdfbIndex` with
  pre-read file-size bounds, iterative depth-bounded triple-term encoding, honest Kastor preset IRI, and preserved
  SHACL syntax violations in `HolonValidation`.
- **Provider & reasoning hardening:** implemented atomic snapshot/rollback on standalone `JenaGraph.mutateAtomically`,
  blocked SSRF bypass on wrapped non-Sail RDF4J repositories, added `Rdf4jRepository.close()` latch, removed the
  `"native-star"` variant misnomer, added generic `serializeDataset` fallback, removed wasted classification in
  `HermitRdfReasoner.getInferredTriples`, and added `--base-iri` / `--version` support to `kastor-rdf`.

### Added

- **Bean Validation codegen:** extended `Rdf.validationAnnotations` with `@Pattern`, `@DecimalMin`/`@DecimalMax`,
  and `@Valid` in addition to `@NotNull`, `@NotEmpty`, and `@Size`.
- **Java and Spring Boot ergonomics:** added `@JvmStatic`/`@JvmOverloads` Java factories on
  `OnnxEmbeddingModel.Companion`, plus Java 21 (`RdfJava`) and Spring Boot 3 quickstart guides.
- **SPARQL 1.2 JSON results:** added SPARQL 1.2 JSON result decoding (`triple` terms up to depth 60 and
  `its:dir` directional language strings) in `:rdf:sparql`.
- **Supply-chain and release tooling:** added CycloneDX SBOM normalization with curated upstream license
  overrides, `META-INF/LICENSE` + `META-INF/NOTICE` bundling in all JARs and distributions, the
  `checkNoSnapshotDependencies` release guard, and Dokka `failOnWarning = true`.

### Changed

- **SHACL `sh:pattern` engine:** `:rdf:shacl-validation` evaluates `sh:pattern` with linear-time RE2/J at
  200,000 steps/ms (no `java.util.regex` translation or 16 MiB stack thread).
- **Provider selection and exception hierarchy:** aligned `ValidatorRegistry` priority ordering with
  `ProviderRegistry` / `ReasonerRegistry` and unified `ShaclValidationException` / `ReasoningException` under
  `RdfExtensionException` (see *Breaking changes* above).

### Deprecated

- **SHACL validator alias:** deprecated `MemoryShaclValidator` and provider id `"memory"` in favor of
  `NativeShaclValidatorProvider` and provider id `"kastor"`.

### Removed

- **No-op / unused members:** removed `ValidationConfig.batchSize`, `enableExplanations`, `enableSuggestions`,
  `validateInactiveShapes`, `customParameters`, and `streaming`; `MetricsConfig.includeSubPropertyMetrics`; and
  `Rdf4jValidation.MAX_CACHED_GRAPHS`.

### Security

- **End-to-end DNS pinning:** enforced DNS pinning for `UrlAddressPolicy.PUBLIC_ADDRESSES` on both `https:`
  (SNI-preserving `PinnedSSLSocketFactory`) and plain `http:` (literal IP URI + `Host` header +
  `Proxy.NO_PROXY`), including across cross-origin redirects in `:rdf:sparql`.
- **Bounded JSON-LD expansion:** implemented single-pass bounded JSON-LD expansion in `JenaJsonLd` and
  `Rdf4jJsonLd`.
- **Reasoning deadlines and cancellation:** added a shared deadline budget and interruption checks in
  `MemoryReasonerProvider.performClassification()`.
- **Fail-fast input validation:** added fail-fast validation on unknown pipeline stages in `WordPieceTokenizer`
  and bounds validation in `MetricsConfig` (`maxDepthCap >= 1`, `topNHotSpots >= 0`).

### Repository review fixes

- **Removed (`rdf:lens`):** removed the experimental `:rdf:lens` module from this repository.
- **Changed (`onto-quality`, `kastor-bom`):** decoupled `:tools:onto-quality` from `:rdf:reasoning-hermit`
  so LGPL-3.0 / LGPL-2.1 runtime dependencies (HermiT, Trove4j, GNU Getopt) do not propagate to
  `:tools:onto-quality*` or downstream consumers. `OntoQualityReasoning` now discovers HermiT optionally
  through `ReasonerRegistry` SPI when explicitly added to the runtime classpath, `:rdf:reasoning-hermit`
  is excluded from `kastor-bom`, and `checkNoLgplPropagation` enforces zero LGPL leakage across all other modules.

- **Fixed (`rdf-rdf4j`):** read transactions pin a snapshot for graph operations, SPARQL and graph stamps.
- **Fixed (`kastor-gen-processor`):** generated instance DSLs match `sh:hasValue` by RDF term equality.
  Deactivated node shapes can declare incompatible constraints without applying them to descendants.
- **Changed (`kastor-gen-processor`, binary breaking):** `ShaclProperty` and `PropertyConstraints` expose exact
  `hasValueTerms`. Recompile callers built against an earlier 0.3.0 snapshot.

### Round seventeen

#### SHACL-SPARQL query templates (Jena)

- **Fixed (`rdf-jena`), correctness regression of round sixteen:** the parsed-template cache gave wrong SHACL results
  when `$this` stood inside a triple term (`<<( $this :p ?o )>>`) or a reifier pattern (`<< $this :p ?o >>`): Jena's
  syntactic substitution does not rewrite variables there, so the focus node stayed a free variable. A `FILTER NOT
  EXISTS` constraint conformed where it had violations, positive patterns matched every focus node, and a triple-term
  expression aborted the run. Each execution now gets a deep copy of the parsed template (`JenaQueryCopy`) that
  rewrites variables inside triple terms too and shares no pattern element or expression with the template or with any
  other execution. A template is used only after a one-time check: substituting fresh canary IRIs into it must give
  the parse of its text with those IRIs written in (equal as a query and as serialized), and the copy must share
  nothing with the template; otherwise, and for any IRI that the parser would not read as written (checked by the
  parser itself, and remembered for up to 65,536 IRIs), the text is parsed as before. A template that substitutes a
  `GROUP BY` term is now refused rather than built.
- **Fixed (`rdf-shacl`), performance:** a query whose focus node is a blank node (bound by the provider, so its text is
  the same for every focus node) now offers its text as a template without IRIs, so Jena parses it once per
  validation instead of once per focus node. With the default `onto-qa check`, the 2,000-class restriction-heavy
  ontology of the round-17 report takes 30 s instead of 60 s, and the 20,000-class one, which timed out at the default
  300 s limit, finishes in 241 s, both with the findings of an unbounded run of the round-sixteen code. The copy costs
  the 5,000-class IRI-only ontology 26 s to 31 s (one run each, same machine).
- **Fixed (`rdf-shacl`):** an IRI focus node (or a literal's datatype IRI) that is relative, or whose path has a `.` or
  `..` segment, is no longer written into the query text, where Jena resolved it to another IRI
  (`<http://ex/a/../b>` read as `http://ex/b`); it is passed as a provider binding, as RDF4J already read it.

#### Kastor Gen (round seventeen)

- **Security (`kastor-gen-validation-jena`, `kastor-gen-validation-rdf4j`), behaviour change:** round sixteen limited
  the shapes embedded in the data graph to SHACL Core, but SHACL Core alone could still cost exponential time: a chain
  of `n` shapes that each reference the next twice through `sh:or` took 12.7 s on Jena for a 789-byte data graph and
  ran ShaclSail out of a 256 MiB heap at 591 bytes; a cyclic `sh:or` list hung ShaclSail and a `sh:in` list of 10,000
  members overflowed its stack. `JenaValidation()` and `Rdf4jValidation()` now also measure embedded shapes as the
  engines unfold them (`EmbeddedShapesBounds` of `kastor-gen-runtime`, checked before the engine runs) and throw
  `EmbeddedShapesRefusedException` past 5,000 unfolded constraints, 32 levels of nesting, 64 operands per logical
  constraint, lists of 1,000 members, malformed or cyclic lists, or 20,000 SHACL statements. `JenaValidation()` also
  charges each validation of a focus node against embedded shapes to a deterministic budget of 500,000 steps (engine
  events, data lookups and returned statements), which bounds the cost the data adds (`k^d` for `d` nested property
  shapes over nodes with `k` values). Neither mode has a deadline when the shapes are trusted or passed to the
  constructor (documented).
- **Security (`kastor-gen-validation-rdf4j`), behaviour change:** ShaclSail's cost from the data has no bound (4
  nested property shapes over nodes with 100 values each: 51 s) and offers no hook for a budget, so
  `Rdf4jValidation()` now validates untrusted embedded shapes on the Kastor SHACL validator (`rdf-shacl-validation`,
  now a dependency), with a deadline of 5 s per focus node and its work limits; reaching them throws
  `EmbeddedShapesRefusedException` (which gains a `(message, cause)` constructor). The shapes are extracted and
  admitted as before and the report is mapped as ShaclSail's was. A differential test over a corpus of SHACL Core
  shapes gives the same results on both engines except `sh:xone` and `sh:zeroOrMorePath`, which ShaclSail skips and the
  Kastor validator evaluates: data graphs whose `sh:xone` or `sh:zeroOrMorePath` violations used to pass the no-argument
  `Rdf4jValidation()` now fail it. A blank-node `sh:hasValue`, which ShaclSail cannot compile, is now evaluated.
  `trustingEmbeddedShapes()` and constructor shapes still run on ShaclSail.
- **Security (`kastor-gen-runtime`), behaviour change, API addition:** generated `sh:pattern` checks
  (`ShaclPattern.containsMatchIn`) were linear but unbounded: `.{0,1000}x` took 36 s on a 1 MB value and the accepted
  `(a{0,100}){0,100}x` 12 s on 30 KB. A match is now charged to a deterministic budget of `ShaclPattern.MAX_STEPS`
  (200,000,000) steps with the weights of the Kastor SHACL validator (each character read costs the size of the
  compiled program; the budget is the validator's default `patternTimeout`), and fails with the new
  `ShaclPatternBudgetException` (an `IllegalArgumentException`) past it.
- **Fixed (docs):** the complete example of the Kastor Gen getting-started tutorial did not compile: with the
  `com.geoknoesis.kastor.rdf.*` star import, `@Rdf` resolved to the object `com.geoknoesis.kastor.rdf.Rdf`. It now
  imports the annotation by name and the entry point as `RdfApi`. `TutorialExamplesTest` (processor) runs every
  Kotlin block under a "complete example" heading of the tutorials through KSP, compiles it and runs its `main`.
- **Fixed (`kastor-gen-processor`), behaviour change, API addition:** the instance DSL's `validate()` never checked
  `sh:maxCount` and read `sh:minCount` as "at least one", and the setter of a single-valued property added a second
  value, so instances that violate their shapes were written. `validate()` now checks both bounds (the model's
  `PropertyConstraints` carries `minCount` and `maxCount`), and a single-valued setter replaces the value, also one
  written by an earlier block for the same resource (a block now replaces the resource's description in the DSL's
  graph instead of adding to it).
- **Fixed (`kastor-gen-runtime`), API addition:** eager (`NestedMode.DATA_CLASS`) materialization recursed once per
  link of the data with no depth bound, so a long acyclic chain (`ex:n1 ex:next ex:n2 ...`, 100,000 links) ended in
  `StackOverflowError`. More than `OntoMapper.MAX_EAGER_DEPTH` (128) nested objects now fail with a
  `MaterializationException` that points to `NestedMode.INTERFACE` / `IRI_ONLY`, also on a thread with a 512 KiB stack.

#### JSON-LD parsing, malformed terms and Jena updates (round seventeen)

- **Fixed (`rdf-jena`, `rdf-rdf4j`, `rdf-cli`), behaviour change:** a JSON-LD parse no longer loses statements
  silently, whatever the document's own context does. Round sixteen's sentinel base was bypassed by
  `"@context": {"@base": null}` (and by a relative `@vocab`, scoped contexts and the like), with or without `--base`.
  Both providers now expand the document first, with the options of their own conversion, and refuse it with
  `RdfFormatException` when the expanded form holds a term JSON-LD's toRdf would skip: a relative or malformed IRI
  (subject, object, type, property, datatype or graph name), a blank-node property, or an ill-formed language tag.
  A key that its context maps to no IRI (an undefined term with no usable `@vocab`) is refused too. This is a
  deliberate deviation from JSON-LD 1.1, whose expansion ignores such keys: a document with unmapped keys used to
  parse with that data silently dropped, which is worse than an error. The sentinel base
  is gone. The RDF4J provider now also depends on Titanium (for the undefined-term check) and makes the JSON-LD
  processor's warnings errors. Both providers now declare the jakarta.json jars that the shared check reads
  (`org.glassfish:jakarta.json`, and `jakarta.json:jakarta.json-api` on RDF4J), which they already brought
  transitively.
- **Fixed (`rdf-jena`):** Jena's JSON-LD reader dropped triples with a malformed IRI (`http://ex/a b`, `a:`,
  `http://`) or an ill-formed language tag; they are refused by the check above. A test matrix covers malformed IRIs
  and language tags in Turtle, N-Triples, RDF/XML, JSON-LD, TriG and N-Quads on both providers.
- **Security (`rdf-jena`):** every Kastor parse on Jena is bounded before Jena values a long numeric literal. In
  strict mode Jena's term checker computed a typed literal's value before the node factory saw it (19.5 s for a
  1,000,000-digit integer); the readers of a Kastor parse now refuse it first.
- **Security (`rdf-jena`), behaviour change:** a SPARQL UPDATE's `WHERE` clause is checked and evaluated with the
  bounds of a sandboxed query (no `SERVICE`, `CALL` or ARQ extension functions; property functions off; `STRDT`,
  casts, `POWER`, products, `ROUND`, string growth bounded before they compute; the memory budget), also inside
  `EXISTS`, sub-queries, `GROUP BY`, `HAVING` and `ORDER BY`. Every quad an update writes, from any operation, is
  checked for over-long numeric and temporal literals, as on the RDF4J stores. A computed 1,300,000-digit integer
  used to take more than 100 s to store.
- **Security (`rdf-jena`), API addition, behaviour change:** `LOAD` opens its source as `Rdf.parseFromUrl` does,
  under the new `JenaRepository.updateLoadOptions` (default: `http`/`https` to public addresses only; no `file:`,
  `jar:`, loopback or internal network), and reads it through Kastor's bounded parser. `LOAD` of a `file:` or `jar:`
  IRI or of a loopback or private host now needs the opt-in through `updateLoadOptions`. Failures to load have one
  generic message.

#### Known limitations (round seventeen)

- RDF4J's SPARQL `LOAD` and `SERVICE` in updates are not under Kastor's URL-loading policy; only the Jena provider's
  `LOAD` is.
- RDF4J reads `<< s p o >>` in SPARQL as an RDF-star quoted triple, not an RDF 1.2 reifier, and does not parse
  `<<( … )>>`, so reifier and triple-term SHACL-SPARQL constraints differ between the providers.
- `STR()` of a blank node or a triple term differs between the providers: Jena returns a string, RDF4J raises an
  error.
- RDF4J ignores a triple-term `$this` bound as a provider binding inside a `UNION` branch
  (`{ $this :q ?x } UNION { ?x :p $this }` returns every `?x :p ?y` row); Jena returns none.
- Embedded shapes of Kastor Gen in trusted mode (`trustingEmbeddedShapes()`) and shapes passed to the constructor have
  no deadline, no work budget and no size caps on either engine.

### Round sixteen

#### Build and docs (round sixteen)

- **Fixed (release tooling):** `scripts/configure-github-release.sh` required `macos` only with `--require-macos`, so
  re-running the documented command would have removed `macos` from the live `main-required-checks` ruleset. `macos` is
  now required by default (`--no-macos` opts out), the script reads the ruleset's current checks first, keeps every
  check it does not manage (and an already-required `dependency-review`), and the dry run prints a WARNING naming any
  check an apply would remove. Covered by `scripts/test_configure_github_release.py` (fake `gh`, read-only).
- **Fixed (docs):** the release checklist's settings table and step-2 test floors were stale. The table now matches the
  live repository, the floors match `release-readiness.yml`, and `scripts/check-release-checklist.py` (run by the
  gate-script tests) fails when they diverge again. `pages.yml`'s header and CONTRIBUTING no longer describe the legacy
  Pages source or claim that macOS runs `buildHealth`.
- **Fixed (docs):** the changelog's repeated `### Round twelve` headings are merged into one.

#### Sandbox: regular expressions

- **Security (`rdf-sparql-contract`, `rdf-jena`, `rdf-rdf4j`, `rdf-shacl`), behaviour change:** compiling an untrusted
  regular expression is bounded before RE2/J sees it. RE2/J's parser takes time quadratic in the pattern's text and no
  deadline reaches it: `"\p{L}" x 80` (400 characters) compiled for 8 s under a 1 s timeout on both providers, and
  200 classes with flag `i` for 114 s. The translator now counts the syntax elements it writes and refuses a pattern
  whose elements x text length passes 2^28 (about eight `\p{L}`-sized classes, or 16,000 literal characters; at most
  tens of milliseconds to compile) or that is longer than 65,536 characters, as an unsupported pattern
  (`SandboxLimitException` in a sandboxed query, `ShapeCompileException` for `sh:pattern`). The bounds are counts, so
  whether a pattern is accepted does not depend on the machine. Translation runs the query's deadline check, and the
  bound is checked as the text grows, so `\Q` with 4 million characters no longer allocates 190 MB before it is
  refused. Visible non-ASCII characters are written to RE2 as they are, which keeps large classes short.
- **Changed (`rdf-jena`, `rdf-rdf4j`):** each `REGEX` / `REPLACE` of a sandboxed query keeps its compiled patterns in a
  bounded cache (16 per call site, least recently used dropped), so a pattern is compiled once per query, not once per
  row, also when patterns computed from the data alternate. `SandboxRegex.PatternCache` and the
  `XPathRegex.compile` / `SandboxRegex.compile` overloads that take a check are new (not public API).
- **Fixed (`rdf-sparql-contract`):** a repetition count with a leading zero (`a{01}`, `{2,03}`, `[0-9]{04}`) was
  passed to RE2 as written, and RE2 read it as literal text, so the answer was silently wrong. Counts are now
  written in canonical form, and compared by their significant digits in one linear scan (a 400 KB count took 41 s).
- **Fixed (`rdf-sparql-contract`):** `\uHHHH\uHHHH` of a surrogate pair is the one character it encodes, alone, in a
  class or as a range endpoint, as in java.util.regex (`\uD83D\uDE00` never matched the emoji). A lone surrogate
  escape still matches only a lone surrogate.
- **Security (`rdf-rdf4j`):** the RDF4J SHACL validator refused `sh:pattern` under `sh:or` / `sh:and` / `sh:xone` only
  when the list nodes were blank nodes; with IRI list nodes the pattern ran on ShaclSail's java.util.regex plan (a
  back-reference matched, a nested quantifier took 36 s on 29 characters). The search now follows the shapes graph
  from every nesting operand, through any list node, nested list and shape reference, so how the lists are written
  does not matter. The unsupported-feature scan reads IRI list nodes too.
- **Fixed (`rdf-rdf4j`):** a violated `sh:or` whose list nodes are IRIs failed with "Illegal blank node ID character":
  RDF4J 5.3's report writer (`ShaclAstLists.listToRdf`) turns list node identifiers into blank node identifiers. List
  nodes that are IRIs and carry only `rdf:first` / `rdf:rest` are now renamed to blank nodes before ShaclSail runs.
  The renaming picks its blank-node prefix in one pass, and this preprocessing checks the validation deadline as it
  goes through a large shapes graph; the feature scan also follows sequence and alternative paths with IRI cells.
- **Changed (`rdf-shacl`), behaviour change:** the `sh:pattern` step budget charges each character read as many steps
  as the compiled pattern has instructions (the most work RE2/J does per read), at 200,000 steps per millisecond of
  `patternTimeout` (was one step per read at 50,000 per millisecond). Counting reads did not measure work:
  `.{0,1000}x` on a 300,000-character value made 900,000 reads of a 50 million budget and took 6.9 s, and the
  run-wide cap never engaged. Outcomes stay deterministic; the KDoc of `ValidationConfig.patternTimeout` and the
  SHACL guide are corrected.

#### JSON-LD parsing: relative IRIs

- **Fixed (`rdf-jena`, `rdf-rdf4j`, `rdf-cli`), behaviour change:** a JSON-LD document parsed without a base IRI
  that has a relative IRI reference (`"@id": "s"`, a relative `@type`, `@vocab`, datatype or graph name) now fails
  with `RdfFormatException`, as Turtle and RDF/XML do. Before, the JSON-LD processor on both providers skipped every
  statement that held one and only logged a warning. A document of relative `@id`s parsed to zero triples, and a
  relative graph name dropped the whole named graph. So `kastor-rdf diff` called different files `ISOMORPHIC`,
  `parse` printed `OK - triples: 0`, and `to-turtle` printed an empty document. With a base IRI (`--base`, or
  `parseGraph`/`parseDataset` with a base), relative references resolve against it. This applies to every parse path
  (`parseGraph`, `parseDataset`, `openTripleStream`, `parseStreaming`, `Rdf.parse`, `JenaBridge.fromString`).
  `parseFromUrl` and `JenaBridge.fromUrl` resolve against the URL, as before.

#### Kastor Gen: validation of untrusted data

- **Security (`kastor-gen-validation-jena`, `kastor-gen-validation-rdf4j`), behaviour change:** `JenaValidation()`
  and `Rdf4jValidation()`, which validate against the shapes embedded in the data graph, no longer run what their
  engines cannot bound. `jena-shacl` and `ShaclSail` run SHACL-SPARQL without a sandbox: a `SERVICE` clause in a
  shape of an uploaded graph made the validator send a request to any host (SSRF), and a slow endpoint held the
  validating thread for ever. They also run `sh:pattern` on `java.util.regex`. Embedded shapes are now admitted only
  when every SHACL term they use is a SHACL Core target, path, constraint or non-validating property, or a term of a
  validation report. Anything else (`sh:sparql`, `sh:select`, `sh:target`, `sh:pattern`, ...) fails `validate` with
  the new `EmbeddedShapesRefusedException` (`kastor-gen-runtime`, an `IllegalArgumentException`) before the engine
  runs. A generated `EXTERNAL` validator that names one of these classes follows the same rule.
- **Added (API):** `JenaValidation.trustingEmbeddedShapes()` and `Rdf4jValidation.trustingEmbeddedShapes()` restore
  the previous behaviour for data graphs from a trusted source. Shapes passed to the constructors or to `fromTurtle`
  are trusted, as before. The ABI dumps of `kastor-gen-runtime`, `kastor-gen-validation-jena` and
  `kastor-gen-validation-rdf4j` gain these additions only.
- **Security (`kastor-gen-processor`, `kastor-gen-runtime`), behaviour change:** generated `sh:pattern` checks (the
  wrapper's `validate()`, the instance DSL's setters and `validate()`) now run on the Kastor SHACL validator's
  linear-time engine (RE2/J) through the new `ShaclPattern` class of `kastor-gen-runtime`. Before, they ran on
  `java.util.regex`, where a hostile value made an ordinary pattern such as `^(.*a){20}$` backtrack for seconds or
  for ever. Generation now refuses what the validator refuses (back-references, lookarounds, atomic groups,
  possessive quantifiers, word boundaries, repetition counts above 1000, ...), naming the shape, path and pattern,
  so a shapes graph that generates also validates. The generator's own `java.util.regex` translation is removed.
  The ABI dump of `kastor-gen-runtime` gains `ShaclPattern`.
- **Fixed (`kastor-gen-runtime`, `rdf-core`), behaviour change:** generated `sh:datatype` checks
  (`XsdLiterals.isWellFormed` and `hasDatatype`) reject ill-formed `xsd:hexBinary`, `xsd:base64Binary`,
  `xsd:language`, `xsd:normalizedString`, `xsd:token`, XML name and token types (`xsd:NCName`, `xsd:NMTOKEN`,
  `xsd:QName`, ...) and `xsd:anyURI` literals, as the native SHACL engine does. Before, `"zz"^^xsd:hexBinary`
  passed. Both now use the scanners moved from the native engine into the shared XSD parser of `rdf-core`
  (`com.geoknoesis.kastor.rdf.xsd.XsdStrings`, internal API). The decoders and `encode` apply the same check, so
  `encode("zz", xsd:hexBinary)` now fails.

#### Onto-quality: speed of the default check, enrichment vocabulary, RDFS classes; SHACL pre-binding

- **Fixed (`rdf-jena`), performance:** a constant `REGEX` / `REPLACE` pattern of a sandboxed query is compiled once,
  not once per execution. A SHACL engine runs a constraint query once per focus node, each a new parse, so the
  "last pattern" cache held by the expression never hit, and compiling a pattern with Unicode classes on RE2/J costs
  milliseconds. Compiled patterns are now shared by every sandboxed execution in a bounded cache keyed by the pattern
  text and flags (at most 256 patterns and 250,000 compiled instructions, least recently used evicted first; a pattern
  longer than 4,096 characters or one that fails to compile is never kept).
- **Fixed (`onto-quality`), performance:** `oqsh:RecursiveClassExpressionShape` (P24) binds `$this` in its triple
  patterns instead of filtering on it after scanning every class expression. With the pattern cache, the default
  `onto-qa check` takes 36 s instead of 113 s on 2,500 classes, 63 s instead of 161 s on 5,000, and 217 s instead of
  934 s on 20,000 classes, which now finishes within the default 300 s validation timeout (the findings are
  identical). Most of the remaining time is Jena parsing each constraint query again for each focus node.
- **Fixed (`onto-quality`):** the terms that `onto-qa enrich` and `pipeline` add (`oqsh:Enrichment`,
  `oqsh:semanticallyCloseTo` and the provenance properties, in `http://example.org/owl-quality-shacl#`) are exempt
  from P34 and P35 and from the other standard-vocabulary exemptions (`oqsh:StandardVocabularyTerm`): a clean
  ontology no longer gets 11 Warnings once enriched, and `pipeline --severity warning` exits 0 on it.
- **Fixed (`onto-quality`):** the class-level detectors check `rdfs:Class` classes as they check `owl:Class` ones
  (owl-quality, modern-engineering and embedding-quality catalogues, and the `oqsh:NamedClass` target membership), and
  the subclass-cycle detector (P06) checks every subject of `rdfs:subClassOf`, declared or not. An RDFS vocabulary
  with a subclass cycle, a duplicate label language, an empty label or a lower-case class name was reported clean.
- **Fixed (`rdf-shacl`, `rdf-sparql-contract`):** a data literal with a very long language tag (about 10,000 subtags)
  no longer aborts the whole validation with a stack overflow when it is pre-bound (`$this`, `$value`): the tag is
  checked by a linear scan, not by a regular expression with a repeated group, both when the engine writes it into the
  query (up to 256 characters; a longer one is passed as an initial binding) and when the RDF4J provider renders an
  initial binding (`SparqlLexical.langTag`).
- **Fixed (`rdf-shacl`), behaviour change:** a pre-bound variable of the outermost `SELECT` projection keeps its name
  (`(term AS ?this)`, no longer `?__kastor_prebound_N`), so a SPARQL node expression such as `SELECT $this WHERE { ... }`
  outputs the focus node for IRI and literal focus nodes, as it already did for blank nodes (SHACL 1.2 SPARQL
  Appendix A). A sub-select's projection still uses a fresh name.
- **Added (benchmarks):** `OntoQualityCheckBenchmark` runs the default `QualityChecker` (SHACL-SPARQL and `REGEX`
  detectors) on a generated ontology of 500 and 2,000 classes; it is not part of the regression gate, which has no
  baseline for it.

#### Sandbox: a memory budget per query; RDF4J write paths bound long numeric literals

- **Security (`rdf-sparql-contract`, `rdf-jena`, `rdf-rdf4j`), behaviour change:** a sandboxed query
  (`SandboxedSelectQuery`, so also every SHACL-SPARQL query) now has a memory budget across all its rows: its
  expressions may compute at most 64 Mi characters in total (`SandboxLimits.MAX_COMPUTED_CHARACTERS`, counted by the
  new `SandboxMemoryBudget`), including what `ORDER BY`, `DISTINCT`, `GROUP BY`, `GROUP_CONCAT` and subqueries keep.
  Past it the query fails with `SandboxLimitException`. Before, only each value was bounded (16 Mi characters), and a
  1 KB chain of `CONCAT(?x, ?x)` over 50 triples ran out of a 256 MiB heap in under a second on both providers. The
  count is cumulative (a value counts when it is computed), so it is deterministic; values read from the data or
  returned unchanged (`STR`, `IF`, `COALESCE`, `LANG`, `DATATYPE`) do not count, nor do numbers of 64 bits or less.
  What copying functions such as `SUBSTR`, `STRBEFORE` and `STRAFTER` allocate counts, without the per-value limit,
  and the nested queries of custom functions charge the budget of the query that calls them. On Jena, large literals
  (over 1,024 characters) a sandboxed query reads or computes are removed from Jena's process-wide `NodeValue` cache,
  which kept them after the query ended (200 MB of a 256 MiB heap after the probes).
- **Fixed (`rdf-rdf4j`), behaviour change:** the RDF4J graph API now refuses a numeric or temporal literal longer than
  10,000 characters (`LiteralValidation.MAX_NUMERIC_LEXICAL_LENGTH`) with `IllegalArgumentException`, and SPARQL UPDATE
  text holding a number of more than 10,000 digits fails with `RdfQueryException` before RDF4J parses it, as on Jena.
  The stores Kastor creates (memory and native) also check every literal they write, so a literal an update computes
  (`STRDT(CONCAT(...), xsd:integer)`), copies or reads with `LOAD` is refused too. RDF4J's MemoryStore stored such a
  literal in quadratic time (two 1,000,000-digit integers: 33 s). The digit scan of SPARQL text on both providers now
  counts every Unicode decimal digit, not only ASCII ones, as `BigInteger` reads them all.

#### Integration (round sixteen)

- **Fixed (`rdf-jena`, `rdf-shacl`, `rdf-core`), performance:** on Jena, a SHACL-SPARQL constraint query is parsed once
  per validation, not once per focus node. When the engine writes only IRIs into a query (an IRI focus node as
  `$this`, say), it also passes the template it wrote them into (the new `SparqlIriSubstitution`, carried by
  `SandboxedSelectQuery.substitution`); the Jena provider parses the template once, in a bounded process-wide cache
  (at most 512 templates and 4 Mi characters of text; a template over 64 Ki characters is not kept), and builds each
  query by substituting the IRIs into the parsed template (Jena's syntactic substitution, which leaves the template
  unchanged). Every built query goes through the same sandbox checks as a parsed text. The provider parses the text as
  before when the IRI would not be read as written (one with dot segments, say), when a value is a literal, or for a
  pre-bound variable in `GROUP BY` / `ORDER BY`; other providers ignore the template. The default `onto-qa check` of a
  20,000-class ontology now takes 56 s instead of 169 s on the same machine, with identical findings.
- **Fixed (`rdf-jena`):** the merge of the REGEX pattern caches left `JenaCostEvaluation` unclosed; the shared
  `JenaPatternCache` now compiles through the capped, deadline-checked `SandboxRegex.compile`, and a pattern beyond
  the compile-cost cap is refused on every call and never kept.
- **Changed (`rdf-jena`):** when Jena's `NodeValue` cache cannot be reached (a Jena version without the private
  field the large-literal clean-up reads), one WARN is logged instead of skipping the clean-up silently; a test fails
  if the field cannot be read with the pinned Jena version.

### Round fourteen

#### Sandbox: linear-time regular expressions, metered Jena paths, nesting guards

- **Security (`rdf-sparql-contract`, `rdf-jena`, `rdf-rdf4j`, `rdf-shacl`), behaviour change:** every untrusted
  regular expression now runs on **RE2/J** (BSD-3-Clause, new dependency of `rdf-sparql-contract`), a linear-time
  engine: `REGEX`, `REPLACE`, `fn:matches` and `fn:replace` of a `SandboxedSelectQuery` on both providers (so also the
  SPARQL that `ShaclSail` runs for the RDF4J SHACL validator) and `sh:pattern` in the native SHACL engine. A match costs
  at most the size of the compiled pattern per input character, so no pattern can backtrack catastrophically. This
  replaces round twelve's defence, whose shape analyzer was bypassed by `\Q[\E` in a class and by `(?-x)` / `(?x:...)`
  prefixes (round-thirteen review): the analyzer `SandboxRegexPatterns` and the 50-million read cap are removed
  (internal API of `rdf-sparql-contract`; its ABI dump is updated), and round twelve's claims that patterns "whose
  choices can read nothing are refused" and "read at most 50 million characters" no longer apply.
  - One translator (`XPathRegex`, internal API) reads every pattern as an XPath regular expression with XPath flags
    (`s`, `m`, `i`, `x`, `q`) and computes every character class into explicit ranges (subtraction, the case orbits of
    the `i` flag, `\p{IsBlock}`, `\i`, `\c`, `Cn`), so the semantics do not depend on RE2's flags or tables.
  - Sandboxed SPARQL now has XPath semantics instead of Java's (behaviour change): `$` is the end of the input,
    `.` excludes line feed and carriage return, `\d` / `\w` are Unicode-aware (`\w` keeps the underscore), unknown
    flags (RDF4J's `d`, `u`) are errors, and `REPLACE` uses `fn:replace` replacement syntax (`$N`, `\$`, `\\`; a missing
    group up to 9 is empty; `${name}` and other escapes are errors).
  - Refused, fail closed: back-references, lookarounds, atomic groups, possessive quantifiers, `\b` / `\B` (RE2's are
    ASCII-only), non-leading inline flag groups, repetition counts above 1000, groups or class subtractions nested more
    than 64 deep, and programs above 50,000 instructions. In a sandboxed query such a pattern fails the query
    (`SandboxLimitException`); a syntax error stays a SPARQL error. In a shapes graph it is a `ShapeCompileException`.
    Nothing ever falls back to `java.util.regex`. (Jena still compiles a **constant** pattern with `java.util.regex`
    while it parses the query, so a pattern Java rejects fails the parse there.)
  - Native SHACL (behaviour change): back-references, lookarounds and possessive quantifiers in `sh:pattern`, which
    were passed to `java.util.regex`, are now rejected at compile time. The pattern evaluation thread with a fixed
    stack is removed (RE2 does not recurse on its input), so `ksh:PatternTooComplex` / `isPatternTooComplex` is no
    longer reported (the term and the property stay). The step budget (`patternTimeout`) still bounds a very long value.
- **Security (`rdf-rdf4j`), behaviour change:** the RDF4J SHACL validator refuses a shapes graph with a `sh:pattern`
  under `sh:or`, `sh:and`, `sh:xone`, `sh:not` or `sh:qualifiedValueShape`, whatever `unsupportedFeatures` says:
  `ShaclSail` evaluates those in a transactional plan with its own `PatternFilter` on `java.util.regex`, which nothing
  can bound (probed: a back-reference matched there). Patterns directly on a shape or behind `sh:node` run as sandboxed
  `REGEX` on the linear-time engine.
- **Security (`rdf-jena`):** property paths of a sandboxed query are **metered**. Jena's path engine runs over a view
  of the active graph whose every `find` and returned triple is charged: the deadline, cancellation and interrupt flag
  are checked every 256 reads, and more than 4 Mi reads without a solution fail the query with
  `SandboxLimitException` (that bounds what one evaluation collects in memory). Before, a sequence nested in `?`, `*`,
  `+` or `|` (`(p/p/p/p/p/p)?` over a 400-triple complete graph) ran 8.7 s under a 1 s timeout, or out of a 256 MiB
  heap; it now stops in about 0.5 s (RDF4J stops at the 1 s deadline). A closure along a chain too deep for Jena's
  recursion is a limit, not a `StackOverflowError`. The structural path limit is relaxed from 64 steps / 16 levels to
  256 / 32.
- **Fixed (`rdf-sparql-contract`, `rdf-core`):** unbalanced leading `}` tokens no longer defeat the nesting guards of
  `SparqlInitialBindings` (the query is refused with `IllegalArgumentException`) and of the dataset-view rewrite
  `SparqlDatasetClauses` (the query is unanalysable): 5,000 nested groups behind 5,000 `}` overflowed the stack.

#### Shared XSD lexical parsing (round fourteen)

- **Added (internal API):** `com.geoknoesis.kastor.rdf.xsd` in `:rdf:core`, one linear-time parser and comparator
  of the XSD 1.1 numeric, boolean, date/time, Gregorian and duration lexical spaces (`XsdNumbers`, `XsdDecimal`,
  `XsdNumeric`, `XsdTemporals`, `XsdLexical`). Exact decimals are kept as significant digits and an exponent and
  compared by sign, exponent and digits; fractional seconds stay digit strings; years of any length carry in linear
  time. `BigInteger`/`BigDecimal` are built only below `LiteralValidation.MAX_NUMERIC_LEXICAL_LENGTH` (10,000), and
  float/double conversion keeps 800 digits plus a sticky digit, so it stays correctly rounded in constant work. The
  package is marked `@InternalKastorApi` (new opt-in annotation, at ERROR level, left out of the ABI dump; only the
  annotation class is added to `core.api`). The SHACL validator, Kastor Gen, the memory reasoner, the typed
  bindings and both providers now use it; their own copies of the XSD grammars are removed.
- **Fixed (SHACL):** `sh:datatype` and the value-range and order constraints (`sh:min/maxInclusive/Exclusive`,
  `sh:lessThan(OrEquals)`, node-expression ordering) no longer build a `BigDecimal` of fractional seconds: a
  `xsd:dateTime` with a million fraction digits took 21 s (round 13 P2-2). `orderViolations` parses each term once.
- **Fixed (SHACL):** `sh:languageIn` reads at most the longest range plus one character of a tag; it was quadratic in
  the tag length, about 80 s for a 1.2 MB tag (round 13 P2-1).
- **Fixed (SHACL):** `sh:datatype xsd:base64Binary` and `xsd:language` matched regular expressions that repeat a
  group per character and threw `StackOverflowError` near 300,000 characters; both are now linear scanners.
- **Changed (SHACL):** `sh:datatype` accepts date/time literals whose year exceeds the `Int` range (XSD 1.1 years are
  unbounded); they were rejected.
- **Fixed (Kastor Gen):** `replaceInGraph`/`mergeRecord` matched graph terms and record values with
  `BigDecimal.equals`, so a record holding `1E+3` (e.g. `BigDecimal("1000").stripTrailingZeros()`) deleted the
  graph's `"1000"^^xsd:decimal` and wrote nothing (round 13 P1). Values are now compared by value, independent of
  scale, and adds are checked against the terms that remain.
- **Fixed (Kastor Gen):** `XsdLiterals.isWellFormed` (behind `sh:datatype` checks and every `xsd:dateTime`/`xsd:time`
  read) no longer parses the fractional seconds as a `BigDecimal` (round 13 P2-1).
- **Changed (Kastor Gen):** `XsdLiterals.compareNumeric` compares literals of any length by their digits; it returned
  `null` (a violation) above 10,000 characters. `encode` writes a `BigDecimal` without an exponent and refuses one
  whose decimal form exceeds 10,000 characters before building it. The processor parses a numeric bound against its
  own datatype (`"1.5"^^xsd:integer` is ignored with a warning) and ignores one whose decimal form exceeds 10,000
  characters (`"1e999999999"^^xsd:double` would have built a billion digits).
- **Changed (core):** `decimal(BigDecimal)`, `BigDecimal.toLiteral()` and `Literal(BigDecimal)` throw
  `IllegalArgumentException` for a value whose decimal form exceeds 10,000 characters (both providers refuse such a
  literal anyway). `BindingSet.getInt` no longer accepts non-ASCII digits.
- **Changed (providers):** the 10,000-character limit (`LiteralValidation.BOUNDED_NUMERIC_DATATYPES`) now also covers
  `xsd:dateTime`, `xsd:dateTimeStamp`, `xsd:date`, `xsd:time`, the Gregorian types and the duration types: Jena
  compares their seconds and years with `BigDecimal` in quadratic time (2.5 s for one comparison of a dateTime with
  400,000 fraction digits).
- **Fixed (Jena):** a parse of a `xsd:dateTime`, `xsd:time` or duration with 18 or more fraction digits threw a raw
  `NumberFormatException` from Jena's literal checker; it is now an `RdfFormatException`. Jena still cannot read such
  a literal (RDF4J can).
- **Fixed (Jena):** in SPARQL text a number's digits count across its point and exponent; `<10,000 digits>.<10,000
  digits>` passed the 10,000-digit check (round 13 providers P3-5).
- **Changed (reasoning):** the memory reasoner's ill-typed-literal check also covers the Gregorian and duration types.

#### Integration (round fourteen)

- **Changed (Kastor Gen), behaviour change:** `XsdLiterals.encode` writes a `BigDecimal` as an `xsd:decimal` in the
  canonical form the core factories write (`decimal(BigDecimal)`): `10.50` is now `"10.5"`, not `"10.50"`. Other
  datatypes keep the plain form (`BigDecimal("10.0")` is still refused as `xsd:integer`). `mergeRecord` /
  `replaceInGraph` compare decimals by value, so a graph that already holds `"10.50"` keeps it unchanged; only new
  values are written canonically.
- **Docs (providers):** the Jena and RDF4J provider pages now state that the 10,000-character limit covers the
  date/time, Gregorian and duration types as well as the numeric ones, on both providers.

### Round twelve
#### Build, CI and docs (round twelve)

- **Fixed (build):** the complexity ratchet (`scripts/check-code-complexity.py`) counts branches inside string
  templates. It used to mask whole string literals, so `"${if (a) x else y}"` contributed nothing and any amount of
  branching could hide in templates. It also measures functions annotated on the declaration line (`@JvmStatic fun`,
  `@Throws(...) fun`), which it used to skip entirely, keeps the larger count when two functions in a file share a
  signature (the later one used to overwrite the earlier), no longer gives a body-less interface function the next
  declaration's body, and ends an expression body at the Kotlin statement boundary instead of at the next function.
  The last fix removes four ceilings that existed only because of it (`Rdf.kt`, `JenaInference.kt`, `ShaclDsl.kt`,
  `SparqlRenderer.kt`); no measured value exceeds its ceiling.
- **Added (build):** `check-code-complexity.py --baseline-ref REF` fails when the baseline raises a ceiling above the
  one committed at REF, or adds a file or function entry, without a newly written reason; default ceilings never rise
  and an unreadable ref fails closed. CI runs it against the base branch on every pull request, so a hand-edited
  baseline no longer passes.
- **Added (build):** every test has a default timeout of 5 minutes (`junit.jupiter.execution.timeout.default`), and
  every test task is stopped after 60 minutes, so a hung test fails instead of holding the runner until the job
  timeout. Override per machine with `-Pkastor.test.timeout=<JUnit duration>` and `-Pkastor.test.taskTimeoutMinutes=N`.
  The native-lifecycle soak run uses 20 minutes per test.
- **Changed (CI):** the `macos` job runs on pull requests too (it used to run only after a merge, so a macOS-only
  regression always reached `main` first).
- **Changed (CI):** test floors follow the population CI runs: the executed-test floor rises from 3400 (about 75%)
  to 4100 (about 90% of 4,549); per-module floors are 95% of each module's population (for example
  `rdf/shacl-validation` 309 -> 809); the W3C SHACL suite requires all 166 pinned cases (was 150) and 295 of its 311
  tests; the full RDF corpus requires 1845 of 1,943 executed cases (was 1820); release readiness requires 5800 (was
  5300).
- **Fixed (CI):** `check-test-results.py` fails on an allowlist entry whose test class ran but whose test no longer
  exists (renamed or deleted), which would otherwise let a new test of that name skip; the stale `CliPreflightTest`
  entry (it runs on every OS) is removed. `check-quality-gates.py tests` fails for a module that has test results but
  no floor (`rdf/conformance` is excluded with a reason), and `dependencies` fails on an exception whose advice is gone.
- **Fixed (CI):** `check-doc-versions.py` now applies its banner JDK check (the real run skipped it; only the unit
  tests called it) and also scans `CONTRIBUTING.md`, `SECURITY.md` and `SUPPORT.md`.
  `check-staged-publications.py` fails when Kastor publications are staged without `kastor-bom` (the BOM-member check
  passed vacuously). `fetch-conformance-data.py` refuses a corpus checkout with local edits at the pinned commit.
- **Changed (release):** `scripts/configure-github-release.sh` puts the required checks in their own ruleset,
  `main-required-checks`, with no bypass actors and a strict policy, so not even an admin can merge a pull request
  whose checks are red or pending; the admin bypass of `main-protection` is now `pull_request` mode (no direct pushes).
  `--require-macos` also requires the `macos` job. Nothing is applied until a maintainer runs it with `--apply`.
- **Changed (docs):** the changelog entries of round eleven carry their Keep a Changelog kind; CONTRIBUTING and the
  release checklist describe the timeouts, the baseline comparison, the stricter allowlist and floor gates, macOS on
  pull requests and the split rulesets.

#### Providers (Jena, RDF4J, HermiT)

- **Security (`rdf-jena`, `rdf-rdf4j`, `rdf-sparql-contract`):** the expressions of a `SandboxedSelectQuery` are
  bounded, so one small query text can no longer hold a worker far past its timeout or exhaust the heap. Before,
  `math:pow(2, 1000000000)` ran 110 s and then failed with `OutOfMemoryError` under a 500 ms timeout on Jena, and a
  doubling chain of `CONCAT`, a squaring chain, a catastrophic `REGEX` or an amplifying `REPLACE` did the same on both
  providers. Now (`SandboxLimits`, `SandboxLimitException` and `SandboxRegex`, new internal API of
  `rdf-sparql-contract`):
  - every expression checks the deadline, the engine's cancellation and the thread's interrupt flag before it runs;
  - computed values are bounded (strings of 16 Mi characters, integers of 65,536 bits, decimal scale 65,536, triple
    terms of 4,096 terms); powers, products, divisions, `CONCAT`, case mapping, URI encoding, Unicode normalization,
    rounding precision and conversions of a lexical form to a number, date or duration are checked before they
    compute; functions that only return (a part of) an argument (`STR`, `SUBSTR`, ...) are not checked;
  - `REGEX`, `REPLACE`, `fn:matches` and `fn:replace` read at most 50 million characters and check the deadline while
    they match, with each engine's own flags and semantics; a matcher stack overflow is a limit too;
  - the `GROUP_CONCAT` aggregates of a query accumulate at most 16 Mi characters;
  - an exceeded bound **fails the query** with an `RdfQueryException` caused by `SandboxLimitException` (behaviour
    change: before, the query ran unbounded; a bound is deliberately not a SPARQL error, which a `FILTER` would turn
    into a silent non-match);
  - on RDF4J a top-level sandboxed query now ends by its exact deadline (statement reads, operator rows and expressions
    check it), not by RDF4J's whole-second `maxExecutionTime` alone, and constant folding is off for it;
  - on Jena the function allowlist is explicit (every function Jena registers in the XSD, XPath and SPARQL namespaces,
    each with its cost); `fn:apply` and `fn:collation-key` are unknown functions to a sandboxed query (behaviour
    change).
- **Security (`rdf-rdf4j`):** `Rdf4jRepository` over a store it did not create (a plain `SailRepository`, an inferencer
  over one, a repository wrapper, an `HTTPRepository` or `SPARQLRepository`) refuses every `SandboxedSelectQuery` with
  `UnsupportedOperationException` before anything is evaluated or sent, as `SparqlRepository` does. Before, such a
  query ran with the store's own evaluation (every globally registered function) or was sent to the remote server
  unchanged, where its server's functions (Jena's `afn:wait`, ...) ran (behaviour change). A query that no Kastor
  strategy evaluated fails as a backstop.
- **Security (`rdf-rdf4j`):** the RDF4J SHACL validator (`providerId = "rdf4j"`) sandboxes the SPARQL an untrusted
  shapes graph makes `ShaclSail` run (`sh:sparql` constraints and `sh:SPARQLTarget`s): `SERVICE` fails instead of
  contacting the endpoint, only RDF4J's built-ins (and `ShaclSail`'s own pure helpers) are callable, every expression
  is bounded as above, and queries end by the validation deadline; a refused or bounded query fails the validation
  (behaviour change).
- **Security (`rdf-rdf4j`):** a sandboxed query may use no custom aggregate (an IRI of RDF4J's global
  `CustomAggregateFunctionRegistry`, which also holds RDF4J's own `stdev` and `variance`): it is refused with
  `IllegalArgumentException` before evaluation, and by the evaluation strategy, as on Jena (behaviour change).
- **Security (`rdf-jena`):** a sandboxed query is refused with `IllegalArgumentException` before evaluation when it
  uses a script function (`http://jena.apache.org/ARQ/<language>Function#name`, which Jena runs without asking any
  registry) or any other IRI in ARQ's namespaces, whether `jena:scripting` is on or off (before: a
  `ScriptDenyException` query failure when off, the script engine when on); `fn:apply`, which calls a function by a
  computed IRI as `CALL` does; ARQ's property-path extensions (`p{n}`, `p{n,m}`, `distinct(...)`, `multi(...)`,
  `shortest(...)`), which Jena evaluates without checking the timeout (`<p>{1000000}` over a two-node cycle ran past
  100 s under a 500 ms timeout); and any expression class the cost table does not list (behaviour change).
- **Security (`rdf-jena`, `rdf-rdf4j`, `rdf-sparql-contract`), review follow-up:**
  - a regular expression whose choices can read nothing (a repetition of something that matches the empty string,
    two empty-matchable alternatives, a lookaround, groups nested more than 64 deep) is refused in a
    sandboxed query before it runs: Java's matcher explored 2^24 zero-width paths of `(?:|)` x 24 in 0.4 s without
    reading a character, so the step budget could not see them (behaviour change; this also applies to the
    `sh:pattern` that RDF4J's `ShaclSail` evaluates for the RDF4J SHACL validator);
  - `REPLACE` measures the groups a replacement refers to from their offsets and stops as soon as the result would
    pass the string limit, checking the deadline while it reads the replacement;
  - `GROUP_CONCAT` and `CONCAT` count the text of IRIs and blank nodes too, and `IRI()` / `URI()` results are checked;
  - Jena refuses a triple-term expression with variables (`<<( ?s ?p ?o )>>`; `TRIPLE(?s, ?p, ?o)` builds the same
    term, bounded) and property paths of more than 64 steps and operators or nested more than 16 deep (its sequences
    keep duplicates, so `(p|q)/(p|q)/...` multiplied the work of one binding); RDF4J refuses more than 64 path closures
    and more than 16 triple-term patterns or expressions (its join optimizer took minutes to plan a chain of 40
    `BIND(<< ?t :p ?t >> AS ?u)`, before any deadline check) (behaviour change).
- **Fixed (`rdf-jena`):** a `SELECT *` with a property-path sequence failed with "get(...) must not be null": Jena lists
  the path's hidden variable (`??P0`) unbound among the result variables. Rows no longer carry Jena's own variables.
- **Fixed (`rdf-jena-reasoning`, `rdf-rdf4j-reasoning`, `rdf-reasoning-hermit`):** a `ReasonerConfig.timeout` too long
  for nanoseconds (`Duration.ofMillis(Long.MAX_VALUE)`) means no limit, as for the memory reasoner. Before, it threw
  `ArithmeticException`, and a timeout just below the nanosecond range overflowed into a deadline in the past.
- **Fixed (`rdf-jena`):** the nested-query parse cache of a custom-function call site keeps at most 64 parses (least
  recently used first out), as on RDF4J; it grew by one parse per distinct query text before.
- **Docs (`rdf-rdf4j`):** the nested-query parse cache of RDF4J keeps writing bound IRIs and literals into the query
  text (so calls bound to different values parse their own texts): binding them natively trips an internal RDF4J
  assertion (`BindingAssignerOptimizer`, a placeholder inside `COALESCE`).
- **Internal:** the Jena `DESCRIBE` evaluation moved to `JenaDescribe` and the RDF4J graph-result and update-syntax
  helpers to `Rdf4jQuerySyntax`, out of the repository classes (whose complexity ceilings are lowered).

#### Core (`rdf-core`, `rdf-holon`, `rdf-testkit`)

- **Breaking: `RdfException` is unchecked.** It extends `RuntimeException` instead of `Exception`, and so do all its
  subclasses, `RdfExtensionException` and `rdf-holon`'s `HolonException` included. Java callers no longer need a
  `catch` or `throws` for any of them, and can still catch each one by type (`catch (HolonException e)`); Kotlin code
  is unaffected. Before, they were checked exceptions that no function declared, so a Java `catch` of one around a
  Kastor call did not compile. Code that caught `RuntimeException` before `RdfException` now catches Kastor failures
  in the first clause.
- **Java interop:** the public entry points list what they throw with `@Throws` (documentation for the unchecked
  `RdfException`, a declaration for the checked `IOException`). `RdfException` is listed by the functions of `Rdf`,
  the query, update and transaction methods of `SparqlQueryable`,
  `SparqlMutable` and `RdfRepository`, `ProviderRegistry.create`, the parse, serialize and `createRepository` methods
  of `RdfProvider`, `RdfFormat.fromStringOrThrow`, `serialize` / `serializeDataset` / `openTripleStream`, and every
  public `rdf-holon` operation (`HolonContext.of` / `fromDataset` / `fromGraph` / `resolve` / `effectiveShapes`,
  `holon`, `holons`, `Holon.*`, `asDataset`, `validate`, `convert`). Functions that read a stream, a file or a URL
  also declare `IOException`, so Java can `catch (RdfAddressRefusedException e)` around a URL load; Java code that
  calls them must now handle or declare `IOException`.
- **Java interop:** every function of `object Rdf` is `@JvmStatic` (Java writes `Rdf.parse(text)`; bytecode
  compiled against `Rdf.INSTANCE.parse(...)` must be recompiled), and functions with default arguments are
  `@JvmOverloads` there, on the serialization and `openTripleStream` extensions, on `HolonContext` (whose factories are
  also `@JvmStatic`), `Holon` and the holon extension functions. `UrlLoadOptions` has a `@JvmOverloads` constructor
  and one `with...` method per property (`UrlLoadOptions.DEFAULT.withMaxBytes(1024)`), because Java cannot call
  `copy(...)` with named arguments. `SparqlQueryable` redeclares `close()` without `IOException`, so Java can use a
  repository or dataset in try-with-resources without catching `IOException`.
- **Decision (documented):** the URL-loading failures `RdfAddressRefusedException`, `RdfHttpStatusException`,
  `RdfLoadTimeoutException` and `RdfInputTooLargeException` stay `IOException`s beside the network failures, outside the
  `RdfException` hierarchy: `catch (e: RdfException)` sees every processing failure and `catch (e: IOException)` every
  failure to obtain the input. The KDoc of `RdfException`, `UrlLoadOptions` and `Rdf`, and the API reference, say so.
- Fixed: a `Dataset` query that the dataset-clause scanner cannot analyse (for example an escape `\u0023` outside a
  string) and that contains the word `FROM` is now rejected with `IllegalArgumentException`, as every query with
  dataset clauses is. Before, it was run on the materialized copy with its own `FROM`, and answered from the wrong
  default graph.
- Fixed: an atomic mutation (`mutateAtomically`) of a stand-alone `MemoryGraph` that changes the graph now commits a
  stamp the graph never returned, never one of the private stamps the mutating thread read
  (`VersionedRdfGraph` rule 4).
- Security (hostile query text): the dataset-clause scanner of `Dataset` queries placed each codepoint escape by
  scanning every string, IRI and comment of the query, so a query with many of both cost their product (100,000
  escaped strings took minutes); it now uses a binary search. Its `GRAPH` rewrite recursed once per nested group
  and overflowed the stack (`StackOverflowError`) on a deeply nested query; a query nesting groups deeper than 128
  is now unanalysable, so a `Dataset` view rejects it with `IllegalArgumentException`.
- Security (hostile query text, `rdf-sparql-contract`): `SparqlInitialBindings` (the initial-bindings rewriter
  behind `withSelectRows` with bindings) recursed once per nested sub-select and overflowed the stack; a query nesting
  groups deeper than 128 is now rejected with `IllegalArgumentException`.
- Fixed (`rdf-reasoning`): the memory RDFS reasoner silently ignored `ReasonerConfig.customRules`; a configuration
  with custom rules is now rejected with `IllegalArgumentException`, as HermiT does (behaviour change).
- Fixed (`rdf-holon`): `asDataset` refuses (and closes) a repository from `repositoryFactory` that already holds data,
  instead of answering queries with that data mixed into the snapshot.
- Docs: `SparqlQueryable.withSelectRows` with bindings and a timeout is documented as optional (the default, the
  `memory` provider and copying `Dataset` views refuse it); the `RdfProviderException` default code is
  `PROVIDER_NOT_SUPPORTED`; the API reference lists every URL-loading exception and has a Java section; an interrupt
  of a URL load ends a read on the calling thread only when its socket timeout does (`UrlLoadOptions`).
- Internal: `Rdf.kt` keeps the public facade; the provider dispatch is in `RdfParsing` (one loop for graphs, streams and
  datasets instead of three copies) and URL loads in `RdfUrlParsing`. `RdfTerms.kt` is split into the term classes,
  `RdfTermFactories.kt` (same JVM facade `RdfTerms`), `RdfGraphs.kt` (graph interfaces) and `TermSyntax.kt` (IRI and
  blank-node label syntax); the PN_CHARS tables of the term model and the SPARQL scanner are one (`RdfNameChars`).
- Tests: Java sources `CoreJavaApiTest` and `HolonJavaApiTest` catch the exceptions by type; the sandboxed-query
  contract test fixes which (provider, path, call) cases must refuse and requires a result from all others; the URL
  deadline test no longer asserts that the request reached the server; the interrupt test of URL loading runs in
  well under a second and now fails if a socket timeout, rather than the interrupt, ends the load.

#### SPARQL endpoint, CLI and examples

- **Fixed (`rdf-cli`):** `diff`, `parse` and `to-turtle` no longer drop the named graphs of a JSON-LD input. Only TriG
  and N-Quads were read as datasets; JSON-LD went through the graph parser, which drops named-graph quads with a
  logged warning, so `diff` printed `ISOMORPHIC` and exited 0 for two JSON-LD datasets that differed in a named
  graph, `parse` under-counted, and `to-turtle` printed only the default graph instead of refusing the input. Every
  input is now read as a dataset; a graph format simply has no named graphs.
- **Security (`rdf-cli`):** error messages escape control and bidirectional formatting characters as `\uXXXX`. A
  parse error quotes the offending input, so a file could write terminal escape sequences (or forge a line) on
  stderr. Tests also pin that an RDF/XML external entity reads no local file and that a JSON-LD context named by URL
  is refused without a connection.
- **Fixed (`rdf-sparql`):** `maxResponseBytes` bounded the bytes of a buffered `select` but not the heap of its
  decoded rows: a 31 MB response of empty rows retained about 900 MB. Decoding now shares what repeats across rows
  (variable names, the name set of rows that bind the same variables, datatype IRIs, language tags; rows that bind
  nothing are one object), which brings that response to under 20 MB and rows of short terms to at most about
  3.5 times their response size, and the new `SparqlEndpointConfig.maxBufferedResultBytes` (default 256 MiB,
  provider option `maxBufferedResultBytes`) caps an estimate of the retained heap of `select`, graph reads and
  `listGraphs`: a result above it fails with `RdfQueryException` naming the setting. Streamed rows are not held to it.
  The sharing caches are bounded by entries, by string and shape length and by one 4 MiB budget, and what they hold
  is charged to the estimate, so distinct huge datatype IRIs or variable names cannot grow them outside the cap.
- **Security (`rdf-sparql`):** a cross-origin redirect followed with `followCrossOriginRedirects = true` must now pass
  the new `SparqlEndpointConfig.redirectAddressPolicy`, default `UrlAddressPolicy.PUBLIC_ADDRESSES` (the core URL
  loading default): a redirect to loopback, a private or link-local address (`169.254.169.254`) or an unresolvable
  host fails before anything is sent there (behaviour change; `UrlAddressPolicy.ALLOW_ALL` restores the old
  behaviour, provider option `redirectAddressPolicy`). The check runs on a daemon thread within the header wait.
- **Security (`rdf-sparql`):** `SparqlEndpointConfig.toString()`, the plain-http credential warning and configuration
  errors print endpoint URLs without their query string (`https://host/sparql?...`): an API key in the query
  (`?apikey=...`) was printed verbatim.
- **Fixed (`rdf-sparql`):** request deadlines are compared by difference, as `System.nanoTime()` requires, and a
  deadline whose clock sum wraps around is kept: it used to be dropped as "no deadline", which would have disabled the
  read timeout and the request deadline on a JVM whose clock reads close to `Long.MAX_VALUE`.
- **Docs (`rdf-sparql`):** `SparqlGraph` and the provider guide say that blank-node labels in results are scoped to one
  result set: equal labels from two calls are in general different nodes.
- **Examples (`rdf-examples`):** a new `SparqlEndpointExample` shows `SparqlRepository` (buffered and streamed
  `select`, `ask`, the heap cap) against a local canned endpoint. Examples report a caught failure through one helper
  with a fixed marker, and the smoke test looks for it on standard output and standard error (three failure messages
  used to slip through). `JenaBridgeExample` uses `serialize(RdfFormat)` instead of the deprecated string overload.
- **Conformance (`rdf-conformance`):** serializer rows driven by the W3C manifests: every eval test's parsed output is
  written back by the provider in the same format and re-read by the reference parser. Jena passes all 334; RDF4J
  loses 27 (numeric literals rewritten to canonical form, RDF 1.2 triple terms written as `urn:rdf4j:triple:` IRIs),
  listed with reasons in `serializer-roundtrip-allowlist.tsv` as expected failures. PR CI now runs the full corpus
  for the Jena provider (syntax and serializer rows), not only the bundled fixture.
- **Fixed (`rdf-sparql`):** rows of `withSelectRows` that escape the consumer (a returned `Sequence` or iterator) fail
  with `IllegalStateException` saying they must be read inside the consumer, instead of a "stream closed" read error.
- **Fixed (`rdf-sparql`):** `listGraphs` fails with `RdfQueryException` when the endpoint names a graph by something
  other than an IRI (a blank node, a literal, unbound) instead of leaving that graph out silently (behaviour change).
  An invalid triple count in `SparqlGraph.size` is quoted as escaped, truncated text.
- **API (`rdf-sparql`):** `SparqlEndpointConfig.fromOptions` is `@JvmStatic` (callable from Java without `Companion`).
- **API (`rdf-sparql`):** `SparqlEndpointConfig` gained the trailing constructor parameters `maxBufferedResultBytes`
  and `redirectAddressPolicy` (with `@JvmOverloads` overloads); its `copy` and `componentN` signatures changed
  accordingly (binary change for compiled callers of `copy`; nothing has been published).

#### Code generation (kastor-gen)

- **Fixed (`replaceInGraph` lost update):** a single-valued member counted as unchanged when its value equalled
  *any* value of the predicate, so on a graph that already violated `sh:maxCount` (`"Chat"@fr, "Cat"@en`) setting
  `title = "Cat"` wrote nothing and the next read still returned "Chat". It is now unchanged only when it equals the
  value the reader returns; any other value is written, keeping one term of it and removing the other representable
  terms (`mergeRecord`).
- **Fixed (processor diagnostics):** an invalid SHACL Turtle file crashed KSP (the parser's
  `InvalidConfigurationException` was rethrown) and the other `@Rdf` requests were not generated. Every problem of a
  request's input is now one KSP error *at the annotated declaration or file*, and processing continues: a missing
  file (the message lists the locations tried), an unreadable one, invalid Turtle in shapes or ontology files, an
  invalid JSON-LD context, and shapes that cannot be generated (name collisions, cyclic inheritance). An invalid
  ontology file (`ontologyPath`) was logged and treated as having no classes; it is now such an error. Parsers no
  longer log what they throw (`ShaclParser` and `OntologyExtractor` throw `IllegalArgumentException`).
- **Fixed (default `validationAnnotations = JAKARTA`):** generated interfaces and data classes import
  `jakarta.validation.constraints`, but no module declared the API, so the documented quick start did not compile.
  `kastor-gen-runtime` now declares `jakarta.validation:jakarta.validation-api:3.1.1` as `compileOnlyApi` (consumers
  compile against it through Gradle module metadata; nothing is added at runtime), and the processor reports an
  error naming the dependency when the selected flavour's API (`JAKARTA` or `JAVAX`) is missing from the class path
  and the generated code uses it. `examples/hello-codegen` and `examples/dcat-us` use the default.
- **Fixed (derived integer types):** a member typed `xsd:unsignedByte`, `xsd:nonNegativeInteger`, ... read values
  outside its range (`"300"^^xsd:integer`) and then failed on the next write. Such values are now ill-typed on read
  (`MaterializationPolicy`). New `XsdLiterals.int/long/bigInteger(literal, declared)` overloads (additive ABI).
- **Fixed (hostile literals):** integer well-formedness and the leap-year check of date literals are linear in the
  lexical length (a multi-megabyte integer or year was parsed into a `BigInteger`, which is quadratic). `bigInteger`,
  `bigDecimal` and `compareNumeric` treat lexical forms longer than 10,000 characters as not representable, and
  error messages abbreviate long lexical forms.
- **Fixed:** an `sh:in` set of language-tagged literals no longer becomes an enum whose values cannot be written
  back; `rdf:dirLangString` members are typed `LangString` (they read as `String` and could not be written).
- **Fixed (JSON-LD contexts):** relative references are resolved with RFC 3986 §5.2 (`java.net.URI` follows RFC
  2396: `?y` against `http://a/b/c/d;p?q` gave `http://a/b/c/?y`). A chain of more than 256 term definitions that
  refer to each other is an error instead of unbounded recursion.
- **Tests:** generated records round-trip through memory, Jena and RDF4J repositories with identical triples; the
  JAKARTA compilation test uses the real API jar.
- **Docs:** the annotation reference lists the ontology generation fields (including `validationAnnotations` and
  its dependency) and `replaceInGraph`; the `GraphStateCache` `DETACHED` KDoc describes the wait it can do.

#### onto-quality (onto-qa, benchmarks)

- **Fixed (P1): `onto-qa` no longer drops findings silently.** The CLI built its validator with the library default
  `ValidationConfig.maxViolations` of 1,000, so on a large ontology every finding after the first thousand (in engine
  order, not the most severe) disappeared, and `check` could exit 0 with violations dropped. The CLI now asks for every
  result. New **`--max-findings N`** caps them explicitly; a report cut by it says so on stderr, in the text and
  Markdown reports, in JSON (`"truncated": true`) and in Turtle (`oqsh:reportTruncated true` on the report node), and
  the run exits **1** (the dropped findings may reach `--severity`). Library: `QualityReport.truncated` (new), and
  `QualityChecker` logs a warning (logger `…QualityChecker.truncation`) for a truncated report.
- **Fixed: the text report names the entity.** Each finding is followed by its focus node (blank nodes by their stable
  key), result path and value; JSON findings gain `resultPath` and `value`; the Markdown category list names the focus
  node, and the Markdown digest without metrics says how many warning and info findings it does not list.
- **Fixed: `sh:severity` declared twice.** The `dct:creator` shape of `OntologyMetadataShape` had both `sh:Warning`
  and `sh:Info`, so the finding's severity depended on index order and changed with `--reasoner`. It is a Warning;
  `BundledShapeSeverityTest` now fails on any shape with more than one `sh:severity`, `sh:path` or `sh:deactivated`, and
  on any active targeted node shape without exactly one `sh:severity`.
- **Changed: detector severities follow a written policy** (library README): Violation for logical errors and SKOS
  integrity conditions, Warning for likely mistakes and declaration gaps, Info for conventions.
  - P34/P35 (undeclared class or predicate) are **Warnings** (were Violations), and terms of the standard vocabularies
    the catalogues recommend (DCAT, PROV, FOAF, VANN, Creative Commons, schema.org, vCard, PAV, SKOS-XL, XSD facets of
    datatype restrictions...) are exempt. The round-eleven claim that the default check no longer exits 1 on
    declaration gaps now holds for reused vocabularies too.
  - Warnings (were Violations): P26 (inverse of a symmetric property: redundant, not contradictory), P01 class/property
    punning (legal in OWL 2 DL), P24 union/intersection recursion and property-domain recursion, K01 import cycles.
    Info (was Warning): N23 class/instance punning.
  - New Violations: `IllegalPunningShape` (an IRI that is two kinds of property, or a class and a datatype, which OWL 2
    DL forbids) and `SelfComplementClassShape` (a class equivalent to, or under, its own complement).
  - SKOS range statements (S4, S6, S25, S32) are Warnings ("not declared a skos:Concept"): SKOS entails the typing.
    Empty SKOS labels are Warnings.
- **Fixed: false positives and negatives across the bundled detectors.**
  - Domain/range class checks accept restrictions and untyped class expressions, leave undeclared IRIs to P34, and give
    the "should this be an owl:DatatypeProperty?" hint only when the range is a datatype.
  - Ontology metadata accepts `dct:title`, `dct:description`, `dc:creator`, `foaf:maker`, `prov:wasAttributedTo`,
    `cc:license`, `schema:license`, `schema:version` and similar equivalents.
  - Standard-vocabulary terms declared Protégé-style are not asked for labels, definitions, domains, ranges or names.
  - Naming (P22) accepts letters of every script and OBO-style identifiers; P40 skips MIREOT terms (`rdfs:isDefinedBy`,
    IAO "imported from") and compares hosts without `www.`; the deprecated-reference check reads `"true"` and `1` and
    ignores replacement links (`dct:replaces`, IAO "term replaced by", `rdfs:seeAlso`, axiom annotations); P04 skips
    deprecated classes; P38's message names properties as well as classes.
  - SKOS: S46 walks `exactMatch` both ways and `broadMatch`/`narrowMatch` as inverses, so a pair stated from either end
    is found (once); a one-sided `skos:related` is reported once, on its subject; a concept named by
    `skos:hasTopConcept` is in its scheme; an S27 pair stated both ways is reported once.
  - Modern engineering: mixed tagged/untagged labels once per untagged label; namespace style compares the ontology's
    own terms only, per ontology; an import counts as used by terms of its namespace without file suffix or version
    segment, or by `rdfs:isDefinedBy`; `schema:license` is machine-readable.
  - Embedding: catch-all names must be whole words (Miscarriage, Otter are not); equivalent or deprecated classes may
    share a label. RDF 1.2: RTL labels are recognised by their primary subtag in any case (`@ar-EG`, `@HE`), on
    `skos:prefLabel` and `skos:altLabel` too.
- **Fixed: unbounded work and results on large or hostile input.** The subclass and subproperty cycle queries were
  cubic in the hierarchy depth (a 1,500-class chain ran into the 5-minute validation budget); they are a reachability
  test per direct superclass now. A notation shared by n concepts is one finding (was n(n-1)/2) and a label shared by n
  classes n findings (was n(n-1)/2), which matters now that every finding is kept.
- **Added (CLI):** `--validation-timeout <seconds>` (default 300) and `--reasoner-timeout <seconds>` (default 300); a
  validation or reasoner out of time is status 5 with a hint naming the option. `--label-language none` (or an empty
  value) embeds the untagged labels; a bad tag is reported under the subcommand's usage line. Library:
  `QualityChecker.check(ontology, profile, reasonerTimeout)`.
- **Added (Java interop):** `QualityChecker.builder` and `QualityReport.from` are `@JvmStatic`; `QualityChecker.allBundled`
  and `SemanticEnricher.withMiniLm` are callable aliases of the two `default()` factories, whose name is a Java
  keyword. Additive: the companion methods remain.
- **Changed:** the enricher, the reasoner merge and the shapes merge copy triples as a stream instead of building a
  list of the whole graph, and `pipeline` releases the parsed graph once it is enriched.
- **Fixed (`shacl-era-cli`):** the benchmark report holds every validation result (it kept the first 1,000, with no
  marker, while the other engines of the comparison report everything); a report the engine truncated is not written
  (status 5).
- **Added (benchmarks):** `SimilarityClusteredBenchmark`, embedding-like (anisotropic, clustered) vectors at 10,000 and
  50,000 labels with onto-qa's scaled limits: exact search, LSH search, and tree build plus first search. Outside the
  regression gate; the baselines README now documents the gate that exists.
- **Tests:** `FalsePositiveCorpusTest` (every catalogue, with and without a reasoner, over valid ontologies covering
  blank nodes, OWL 2 constructs, imports, punning, SKOS in both directions, multilingual names and 3,000 classes: no
  warning or violation), `DetectorRegressionTest`, `DeepHierarchyTest`, `CliTruncationTest`, `QualityReportTextTest`.

#### Integration follow-ups (providers, core, SPARQL endpoint)

- **Fixed (data integrity):** a graph parse of a document that names a graph (JSON-LD `@graph` under an `@id`) fails
  with `RdfFormatException` naming the graph and pointing to `parseDataset`. Jena dropped the named graph's triples
  with only a logged warning (`parseGraph`, `JenaBridge.fromString` / `fromFile` / `fromUrl`), and its streaming parse
  (`openTripleStream`, `parseStreaming`) dropped them silently; RDF4J merged them into the one graph. Both providers
  now behave the same. A JSON-LD document with only a default graph parses as before.
- **Changed (core):** `Rdf.parseDataset` (string, file and repository forms) and `parseDatasetFromUrl`
  accept JSON-LD as well as TriG and N-Quads, so a JSON-LD document with named graphs has a core path that keeps them.
- **Fixed (data integrity, RDF4J):** Turtle and TriG serialization keeps every literal's lexical form. Rio wrote
  numbers and booleans bare in canonical form, so `"+1"`, `"01"` and `"1.0e0"` came back as other literals (`1`, `1`,
  `1.0E0`), and `"1"^^xsd:boolean` as `true`.
- **Fixed (data integrity, RDF4J):** Turtle and TriG serialization writes RDF 1.2 triple terms as `<<( s p o )>>`
  instead of `urn:rdf4j:triple:` IRIs, which every other RDF 1.2 reader takes for plain IRIs. Kastor translates
  between RDF 1.2 triple-term tokens and the RDF-star tokens Rio 5.3.2 implements, token by token, in both directions;
  so the RDF4J provider now also reads Turtle / TriG with `<<( s p o )>>` (14 W3C RDF 1.2 parser tests pass that were
  allowlisted). A triple term where a subject or a predicate belongs stays a syntax error.
- **Fixed (data integrity, RDF4J):** N-Triples and N-Quads write triple terms as `<<( s p o )>>` too (Kastor writes
  their lines), and read them: a triple term in object position is handed to Rio as the encoded IRI it decodes. The
  Jena and RDF4J providers read each other's Turtle, TriG, N-Triples and N-Quads triple terms (10 more W3C N-Triples /
  N-Quads 1.2 tests pass). **Behaviour change:** RDF/XML and JSON-LD refuse a triple term with `RdfFormatException`
  instead of writing the `urn:rdf4j:triple:` IRI other tools read as a plain IRI. On Jena, JSON-LD refuses a triple term
  with `RdfFormatException` instead of a bare `JenaException`; Jena's RDF/XML writes it as `rdf:parseType="Triple"`.
- **Conformance:** the 27 RDF4J serializer round-trip known losses are fixed and removed from
  `serializer-roundtrip-allowlist.tsv`, which now lists none.
- **Tests (SPARQL endpoint):** the response-stream deadlines (`GuardedInputStream`, the overall deadline of a call)
  and the read watchdog read one injected clock. `SparqlEndpointTimeoutTest`'s request-timeout / per-call-timeout test
  runs on a test clock and a fake transport instead of a local server, sleeps and a 1 s budget for local headers, so
  its outcome no longer depends on the host's speed.
- **Fixed (Jena, RDF4J, SHACL):** a query stopped by its time limit (`withSelectRows(query, bindings, timeout)`, also
  sandboxed) fails with `SPARQL query stopped: it reached its time limit of <n> ms` on both providers. Jena said
  `SPARQL execution failed: null` (its cancellation has no message), RDF4J `Query evaluation took too long` or `The
  sandboxed query ran out of time`. A cancellation counts as the time limit only once the deadline has passed. A SHACL
  validation whose SHACL-SPARQL query runs out of time fails with the validation's own message, which names
  `ValidationConfig.timeout` (`SHACL validation timed out: it reached the validation time limit of <n> ms`), with the
  query failure as its cause; an interrupted validation says it was cancelled. (These messages said "timed out or was
  cancelled".)
- **Fixed (security, Jena, RDF4J):** parsing refuses an `xsd:integer` (or derived) or `xsd:decimal` literal whose
  lexical form is longer than 10,000 characters, with `RdfFormatException`. Jena computes the value of such a literal
  while parsing, in time quadratic in the number of digits (0.7 s for 200,000 digits, 12 s for 800,000; a graph parse
  twice), so a small document could hold a parsing thread for hours. Every parse path of both providers is bounded
  (`parseGraph`, `parseDataset`, streaming, `JenaBridge`); RDF4J applies the limit for parity. On Jena the graph API
  refuses such a literal with `IllegalArgumentException`, and SPARQL text holding a run of more than 10,000 digits
  is refused with `RdfQueryException` before Jena parses it.
- **Fixed (security, Jena, RDF4J):** deeply nested input fails fast with `RdfFormatException` instead of a
  `StackOverflowError`. Both providers accept triple terms nested up to 64 deep (RDF4J's existing reifier limit) and
  refuse deeper ones on every parse path; RDF4J's Turtle / TriG reader also refuses brackets (`[ ]`, `( )`, `{| |}`,
  reified triples) nested more than 256 deep, before Rio's recursive parser sees them, and its N-Triples writer refuses
  triple terms nested deeper than 64. On Jena, a stack overflow of its recursive parser (on the caller's or the
  streaming thread) is reported as a parse error.
- **API (core):** `LiteralValidation.MAX_NUMERIC_LEXICAL_LENGTH`, `BOUNDED_NUMERIC_DATATYPES` and
  `numericLengthProblem(datatypeIri, lexical)`: the limit both providers share.

#### SHACL (`rdf-shacl-validation`, `rdf-shacl-dsl`)

Hostile shapes graphs and data graphs can no longer make compilation, validation or report writing take
super-linear time or memory outside `ValidationConfig.timeout`:

- Fixed: the SHACL-SPARQL pre-binding restriction check took quadratic time on one long word (a million letters took
  about 18 minutes per view) and never consulted the budget. It is now linear, and it and the template compilation
  tick the validation budget per token.
- Fixed: a property path whose blank nodes are shared level after level (`_:p0 sh:alternativePath ( _:p1 _:p1 )`, ...)
  was unfolded exponentially by the parser and again by the report writer. Paths are parsed once per blank node and
  shared, a path that unfolds to more than 4,096 nodes (or nests more than 128 constructors deep) is refused with
  `ShapeCompileException`, and `toShaclValidationReportRdf()` unfolds a blank-node `sh:resultPath` per use only
  while the copy has at most 1,024 nodes; a larger one gets one fresh blank node per source blank node, shared as in
  the source.
- Fixed: a computed shape reference read from the data made its shape depend on every shape through a copied
  candidate set, so n such shapes cost n * n memory (4,000 shapes took about 1 GB). These dependencies are now
  symbolic and the recursion analysis is linear.
- Fixed: every SHACL-SPARQL query got a `PREFIX` line for every declaration it could see, and each query copied and
  checked the whole prefix map. A map is now computed once per set of `sh:prefixes` values, and the prologue declares
  the prefixes the query uses (in any of its codepoint-escape views). Behaviour change: an `sh:namespace` that cannot
  be written as a SPARQL IRI is reported when the map is collected, whether or not a query uses that prefix.
- Fixed: `sh:in` and `sh:languageIn` compared each value with every list member; they now look values up (same
  RDF term equality and basic language-range filtering).
- Fixed: decimal and integer literals were parsed with `BigInteger` / `BigDecimal`, which is quadratic in the number
  of digits (about 20 s for a million digits, on every comparison). They are now compared digit by digit, and
  node expression integer arguments are clamped without a parse.
- Fixed: `sh:lessThan` / `sh:lessThanOrEquals` (one result per pair) and `sh:sparql` (one per solution) could build
  millions of results for one focus node. An evaluation now builds at most `maxViolations + 1`, which leaves the report
  and `violationsTruncated` unchanged; a query that can bind `?failure` is still read to its end, and pairs and
  solution rows tick the budget.
- Fixed: a result message with many `{?v}` placeholders and a long value cost their product. Substituted values may add
  at most 65,536 characters per message; past that the rest of the placeholders stay as written and the message ends
  with `[message truncated: substituted values exceed 65536 characters]`.
- Fixed: an unterminated `\x{` escape in `sh:pattern` made the translation quadratic, and nested class subtractions
  (`[a-[b-[...]]]`) recursed without a limit; the first is rejected at once, more than 64 levels of the second are
  rejected.
- Fixed: `ShapeGraphIndex.blankNodeClosure` recursed per list cell, and two catch-alls around path and list parsing
  also swallowed timeouts and cancellation.
- Fixed: a compiled shapes graph shared through the compile cache kept the budget (and clock) of the run that compiled
  it; the index now drops it when compilation ends.

Semantics and API:

- Changed: `ValidationReport.hasViolations` fails closed on a truncated report: when `violationsTruncated` is true the
  unseen results may block, so it returns `true` (a flood of `sh:Info` results could hide a later `sh:Violation`).
- Fixed: inside the recursion solver `shnex:matchAll` now follows Kleene logic: one node that definitely does not
  conform makes it false even when another node's answer is not settled yet, instead of leaving the expression (and a
  negative recursive group) undefined. `shnex:filterShape` and `shnex:nodesMatching` check every node before waiting
  on an unsettled answer, so a definite failure of a later check wins.
- Removed: the internal `SparqlConstraintEvaluator.selectReturnsRows` helper, which pre-bound `$this` as a provider
  binding with its own five-minute timeout, a path production never took.
- API: `ShaclValidation` and `ValidatorRegistry` methods are `@JvmStatic`, and `toShaclValidationReportRdf` has a
  `@JvmOverloads` overload without a report node (ABI dump updated; the object methods are now static).
- `rdf-shacl-dsl`: a `ShaclPropertyPath` that reuses a sub-path object is written once per object (its node shared)
  instead of as its exponential unfolding.
- Docs: the feature guide now states the dependency model of SPARQL function bodies, the non-monotone reads of
  parameter expressions, the path limits, the shared result path copy and the Kleene reads.

### Round eleven

#### Providers (Jena, RDF4J, HermiT)

- **Security (`rdf-reasoning-hermit`):** HermiT no longer follows `owl:imports`. The OWL API's default loader
  dereferenced every import IRI of the reasoned graph (HTTP with redirects, or `file:`) and merged what it found into
  the closure, so graph data could choose a request (SSRF), read a local file into the inferred triples, or hold a
  load permit past the deadline. The graph is now loaded as one in-memory document: every other document source is
  refused, and an unresolvable import is ignored instead of failing the call. To reason over an imported ontology,
  merge it into the graph first under your own `UrlLoadOptions`.
- **Security (`rdf-jena`):** the sandbox of a `SandboxedSelectQuery` is now an allowlist. Before, it refused only
  `java:` IRIs and otherwise used Jena's whole function registry, whose lookup loads ARQ's `afn:` library by name:
  `afn:wait` slept through the query timeout and cleared the thread's interrupt flag (one call per row could hold a
  worker for days), `afn:print` wrote to stdout and `afn:context` exposed execution-context values. Now:
  - ARQ's `CALL(iri, ...)`, which computes a function IRI from data, constant `afn:` / `apf:` function and
    property-function IRIs (both the `jena.apache.org` and the old `jena.hpl.hp.com` namespaces) and custom aggregates
    are refused with `IllegalArgumentException` before evaluation (behaviour change for sandboxed queries only);
  - at run time only already-registered functions in the XSD, XPath `fn:` / `math:` and `http://www.w3.org/ns/sparql#`
    namespaces and the query's custom functions are found; nothing is class-loaded or registered globally;
  - property functions are off in sandboxed queries, so `rdfs:member` or `list:member` are matched as ordinary
    predicates, as standard SPARQL does (behaviour change).
- **Security (`rdf-rdf4j`):** a sandboxed query calls only RDF4J's own built-in functions (from
  `rdf4j-queryalgebra-evaluation`) besides its custom functions; a function another library or the application
  registered in RDF4J's global `FunctionRegistry` is an unknown function to it. Its evaluation strategy also fails
  `SERVICE` and tuple functions and never resolves a federated service, a second barrier behind the static check.
- **Changed (performance):** a nested query of a custom SPARQL function is parsed and checked once per call site (Jena) or once
  per query text within a top-level query (RDF4J), instead of once per call; RDF4J parses a top-level sandboxed query
  once instead of twice.
- **Fixed (tests):** `JenaInferencePoisonScopeTest` ("a cancelled step stops between two results", the scheduled-CI flake at
  line 153) no longer races with the task that closes the find's reasoner iterator, which the reader queues after its
  failure: it waits (bounded) for the worker's queue to drain instead of asserting it is already empty.

#### SPARQL endpoint, CLI, examples and conformance (round eleven)

- **Security:** `SparqlRepository.select()` now refuses a `SandboxedSelectQuery` with `UnsupportedOperationException`
  before sending anything, like both `withSelectRows` overloads already did. Before, `select()` POSTed the untrusted
  query unchanged, so its `SERVICE` clauses were left to the remote server's federation.
- **Fixed:** `kastor-rdf diff` compares datasets whose graphs are named by blank nodes (TriG `_:g { }`, N-Quads `_:g`) up to
  blank node relabelling. Before, the provider's skolem names (`urn:kastor:skolem:<load>:<id>`, new on every parse)
  made a file NOT ISOMORPHIC to itself, and the output showed those internal names. A blank node that names a graph
  and occurs in triples must correspond as one node; a different number of such graphs is reported as such.
- **Fixed:** `kastor-rdf`: a parse error names its input (`Parse error in <file>: ...`) and is printed once; Jena RIOT no
  longer logs the same error a second time.
- **Added:** `kastor-rdf parse`, `to-turtle` and `diff` take `--base <iri>`, an absolute IRI that relative IRIs are resolved
  against. Without it relative IRIs stay a parse error (now documented); the file location is never used as base.
- **Changed:** the `kastor-rdf` start scripts run a launcher compiled for Java 8 (`KastorRdfLauncher`), which refuses a Java
  older than 21 with a one-line message and status 3, instead of an `UnsupportedClassVersionError` with status 1.
  The help text and the CLI guide state the Java 21 requirement.
- **Added (API):** `SparqlEndpointConfig` and the `SparqlRepository(endpoint, maxResponseBytes, ...)`
  constructor carry `@JvmOverloads`, so Java can write `new SparqlEndpointConfig(url)` with the Kotlin defaults.
- **Fixed:** `SparqlProvider.version` is the module's Kastor version (its jar's `Implementation-Version`, `development` outside
  the jar) instead of a hard-coded `1.0.0`.
- **Changed (docs):** the SPARQL provider guide says that sandboxed (SHACL) queries are refused and what that means for validating
  data held by an endpoint, and that `getTriples()` is one buffered `SELECT` capped by `maxResponseBytes`.
- **Fixed (tests):** `SparqlEndpointProtocolTest`'s stalled-header test no longer fails when the 500 ms deadline ends before
  the client has connected (on a loaded host the exchange is then cancelled before it reaches the server, which saw
  "6 of 8 connections"). Such an attempt is repeated until each call shape has a connection whose closing is checked.
- **Changed (conformance harness):** an `rdft:Test*` type that is neither run nor listed as out of scope (RDF/XML, C14N) fails the
  manifest parse, as does a test without a local `mf:action`; before, such rows were dropped silently. The full suite
  also fails when the corpus has fewer tests per format than the pinned one (Turtle 419, TriG 418, N-Triples 99,
  N-Quads 114). `forManifest` fails instead of skipping a missing or empty manifest. The conformance guide no longer
  says that a missing corpus is skipped (it fails unless `-PconformanceAllowMissingData=true`), and `ReferenceRdf`
  no longer claims parser independence for the Jena provider.
- **Added (examples):** `ExampleMainsSmokeTest` runs every example `main` (output captured, 2 min timeout) and fails on a throw,
  no output, or a failure the example caught and printed. It found `ShaclValidatorProviderExample` crashing on
  `parallelValidation = true` / `streamingMode = true`, which the native SHACL engine refuses; the example no longer
  sets them.

#### kastor-gen


- **Fixed:** Data classes generated with Bean Validation annotations (`validationAnnotations = JAKARTA`, the default, or
  `JAVAX`) compile again: they named `NotNull`, `NotEmpty` and `Size` as classes nested in a class `constraints`.
- **Fixed:** The generated `<Record>Factory.replaceInGraph` no longer loses data of the predicates it writes. It goes through
  the new runtime `mergeRecord`: a value the record still holds keeps its original term (language tag, datatype,
  lexical form, the timezone of an `xsd:date`), an unchanged single-valued member keeps the values beyond
  `sh:maxCount` that its reader did not return, a term the record cannot represent is kept, and only changed values
  are removed and added. `toTriples` is unchanged.
- **Fixed:** `XsdLiterals` decoders read a literal only when it is well formed for its own datatype, so values outside the
  range of a derived integer type (`"300"^^xsd:unsignedByte`, `"-1"^^xsd:unsignedInt`, `"-5"^^xsd:positiveInteger`)
  and forms that are ill typed for their datatype (`"INF"^^xsd:decimal`, `"1e5"^^xsd:integer`) follow
  `MaterializationPolicy.illTyped` instead of being read. The read path, `isWellFormed` and the generated
  validators now agree.
- **Fixed:** `@Rdf` members inherited from a generic supertype (`interface Tag : Named<String>`) are read with the substituted
  type argument instead of being rejected with a misleading "annotate T with @Rdf" error.
- **Fixed:** JSON-LD contexts: `@base`, base-relative term IRIs and a relative `@vocab` (such as `"#"`) are resolved with RFC 3986
  instead of being concatenated (`http://ex.org/a/b` + `c` is `http://ex.org/a/c`). A relative reference without an
  absolute base is an error.
- **Fixed:** `writeToGraph` writes blank nodes inside RDF 1.2 triple terms as fresh nodes too, so they no longer merge with
  same-labelled nodes of the target graph.
- **Fixed:** The Gradle plugin reads each ontology setting lazily, so a value assigned after its `generateOntology<Name>` task
  was realized is used instead of being silently ignored (see the breaking change below).


- **Changed:** `XsdLiterals.encode` throws `IllegalArgumentException` for a value that would not be a well-formed literal of the
  declared datatype (`300` as `xsd:unsignedByte`, `BigInteger.ZERO` as `xsd:positiveInteger`, `"yesterday"` as
  `xsd:dateTime`), as its KDoc stated. Generated `toTriples`, `replaceInGraph`, mutable wrapper properties and DSL
  setters therefore reject such values instead of writing ill-typed literals.
- **Changed:** `XsdLiterals.isWellFormed` (and so `hasDatatype` and generated `sh:datatype` checks) also checks `xsd:dateTime`,
  `xsd:dateTimeStamp`, `xsd:time`, the Gregorian types and the duration types.
- **Changed:** String members that declare a datatype other than `xsd:string` (`xsd:dateTime`, `xsd:duration`, custom datatypes)
  read only well-formed literals of that datatype: `"2020"^^xsd:gYear` in an `xsd:dateTime` member is ill typed
  (it follows `MaterializationPolicy`) instead of being read as `"2020"`.
- **Changed:** KSP: a missing ontology file or an invalid shapes or JSON-LD context file is reported once, at the annotated
  symbol, and the other `@Rdf` requests are still processed; it no longer adds a stack trace and a processor crash.
- **Changed:** String members without a datatype, or with `xsd:string`, still read the lexical form of any literal (also
  language-tagged ones); this is intended, and `replaceInGraph` keeps the original term while the value is unchanged.
- **Changed (breaking for Gradle plugin users):** `OntologyConfig` settings are lazy Gradle properties (`Property<String>`,
  `Property<Boolean>`, `DirectoryProperty`) wired into the `generateOntology<Name>` tasks as providers, so values
  assigned late or derived from providers are used and the configuration is configuration-cache safe. Kotlin DSL
  scripts keep `shaclPath = "…"` (Gradle property assignment); plain Kotlin code uses `.set(…)`. `outputDirectory`
  takes a directory (`layout.projectDirectory.dir("…")` or `file("…")`) instead of a string. `OntologyConfig` is
  created by Gradle with its name fixed (`Named`), `OntoMapperExtension` is abstract with a non-null managed
  `ontologies` container, and `ontology(name, …)` / `ontologies(…)` take a Gradle `Action`.


- **Added (API, kastor-gen runtime):** `RecordField`, `MutableRdfGraph.mergeRecord(subject, types, fields)` and
  `XsdLiterals.lexical(literal, datatype)`. The generated `replaceInGraph` calls `mergeRecord`, so code generated by
  this version needs a runtime of this version.
- **Changed (API, Gradle plugin):** `OntologyConfig` (lazy properties, `Named`, created by Gradle) and `OntoMapperExtension`
  (abstract, non-null `ontologies`, `Action` parameters); see "Changed (behaviour)".

#### onto-quality

- **Fixed: Warning and Info detectors reported `sh:Violation`.** A result has the severity of the shape that produced
  it, and in 20 bundled shapes (14 OWL, 4 SKOS, `LabelNotSentenceShape`, `LabelDefinitionDriftShape`) the constraint
  sat in a nested `sh:property` shape without `sh:severity`, so it defaulted to `sh:Violation` although the node shape
  said `sh:Warning`/`sh:Info`. Each nested property shape now repeats the severity. **Behaviour change:** findings
  such as "Class has no rdfs:label." or "Object property has no rdfs:range." are now WARNING (or INFO), so the
  default `onto-qa check` (`--severity violation`) no longer exits 1 on documentation and declaration gaps, and
  severity counts, ordering and `--explain-min-severity` change accordingly.
- **Fixed: anonymous OWL class expressions were reported as unlabelled, undocumented and badly named classes.** The
  label, definition and domain/range detectors (`Class|ObjectProperty|DatatypePropertyHasLabelShape`,
  `ClassHasDefinitionShape`, `*HasDomainShape`, `*HasRangeShape`) and `ClassNameUpperCamelShape` now select their
  focus nodes with SHACL 1.2 `sh:targetWhere` and the new membership shapes `oqsh:NamedClass`,
  `oqsh:NamedObjectProperty` and `oqsh:NamedDatatypeProperty` (instances that are IRIs), so the blank nodes of
  `owl:unionOf`/`intersectionOf`/`complementOf`/`oneOf` expressions are no longer findings. The `sh:nodeKind sh:IRI`
  constraint of `ClassNameUpperCamelShape`, which reported every blank class as an INFO finding, is gone.
- **Fixed: the SKOS broader-cycle and S27 detectors ignored `skos:narrower`.** Both now walk
  `(skos:broader|^skos:narrower|skos:broaderTransitive|^skos:narrowerTransitive)+`, so a hierarchy stated only with
  `skos:narrower` (or `skos:narrowerTransitive`) is checked, with or without a reasoner.
- **Changed: what the semantic tier embeds** (`LabelExtractor`). An entity is embedded in one language (the
  ontology's dominant label language, else untagged, else the smallest tag), with preferred labels before
  `skos:altLabel`, de-duplicated and sorted; definitions follow the label's language. Before, every label in every
  language was joined in graph order. Similarity scores, `oqsh:semanticallyCloseTo` pairs and drift scores of
  multilingual vocabularies change. The language is configurable: `LabelExtractor.extractLabelTexts` and
  `extractLabelAndDefinitionTexts` take a `language` parameter (`@JvmOverloads`; null, the default, keeps the
  dominant language), `SemanticEnricher` has a constructor with a `labelLanguage` argument, and `onto-qa enrich` /
  `pipeline` have `--label-language`. **ABI:** the two `LabelExtractor` functions gained a parameter (their
  `$default` bridges changed); the dump is updated.
- **Changed: `ClassLabelUniqueLangShape` is a Warning.** Two same-language `rdfs:label`s on a class were a Violation
  (the shape declared no severity); the node shape and its property shape now declare `sh:Warning`.
- **Changed: the scaled similarity limits are capped** at a 10-minute deadline and 3,000,000,000 distance
  evaluations (`SimilaritySearchLimits.forEntityCount`); before, 200,000 labels got a 66-minute default. Explicit
  limits are not capped. Embedding stops at the next batch boundary when the thread is interrupted. The bounds are
  public (`SimilaritySearchLimits.DEFAULT_MAX_DISTANCE_EVALUATIONS`, `MAX_SCALED_DISTANCE_EVALUATIONS`,
  `DEFAULT_TIMEOUT`, `MAX_SCALED_TIMEOUT`). The budget-exceeded messages carry the limit's value, and the exit-5 hint
  of `onto-qa` names the exact option and range (`--similarity-timeout <seconds>`, `--similarity-max-work
  <evaluations>`, `--similarity-mode approximate`).
- **Fixed:** the Markdown "Metrics summary" and the "centrality" hint used the default locale (`3,50` under
  `de-DE`); they use `Locale.ROOT`.
- **Fixed:** with metrics, findings on blank nodes and several findings on one IRI kept the SHACL engine's order;
  the importance sort now ends with the finding's `FindingRef`, so the order is the same on every parse.
- **Fixed:** `shacl-era-cli` printed a multi-line parser message over several stderr lines; whitespace runs are now
  collapsed, so an error is one line as documented. The `:benchmarks:shacl` build script's pyshacl hint lost its
  mojibake, and `NativeComplexShapesBenchmark` documents that "cold" covers the shapes side only.
- **Changed (tests): model-download and billed OpenAI tests are opt-in.** `OopsCalibrationTest.SemanticTierAfterEnrichment` and
  the semantic `OopsBenchmarkTest` case need `KASTOR_RUN_EMBEDDING_TESTS=1`, and `OpenAiExplanationIntegrationTest`
  needs `KASTOR_RUN_OPENAI_LLM_TESTS=1` (it then fails without `OPENAI_API_KEY`). Before, an API key in the shell
  made a plain `gradle test` spend money, and an offline box tried a 90 MB download. `live-llm.yml` sets the new
  switch; `KASTOR_SKIP_OPENAI_LLM_TESTS` and `KASTOR_SKIP_EMBEDDING_TESTS` no longer gate these tests.
- **Changed (API):** ABI additions and changes in `onto-quality-embed` only, listed above; the dump is updated.

#### SHACL (`rdf-shacl-validation`)

- **Fixed:** a per-focus-node `sh:deactivated` (of a shape, an `sh:sparql` constraint or a reifier of a parameter
  triple) that read a conformance answer the recursion solver had not settled yet made the shape or constraint
  undefined, even when its constraints held. Such a shape never settled, and a run that fails closed on undecided
  checks aborted. "Deactivated, or the constraints hold" is now evaluated as a Kleene disjunction: constraints that
  hold make the shape conform, whatever the deactivation turns out to be.
- **Fixed:** the recursion solver could settle a question undefined by recursion as conforming when an evaluation read
  a question of its group that the question's recording pass had not read (the recording answered the shape's
  `sh:deactivated` "conforms" and skipped its constraints). Such a read now restarts the solve with it recorded,
  like any other missed read.
- **Changed:** the recursion analysis no longer makes every shape a dependency of a computed shape reference whose
  possible outputs are constants (`shnex:if` / list functions over shape IRIs), and a shape that runs SPARQL now
  depends only on the bodies of the functions its queries may call, not on every function body. Fewer shapes join
  recursive components, so fewer data cycles are undefined. Computed references read from the data, and queries
  whose calls are not known (a relative function IRI without an absolute `BASE`), still depend on every shape.
  The compile closure and the recursion analysis are now derived from one description of what a shape reads.
- **Changed:** a SPARQL query that spells a pre-bound variable with a codepoint escape (`?th`, then the escape of `i`, then `s`), or
  in which a decoded escape makes one appear, is rejected with `SparqlPreBindingRestrictionException`. RDF4J
  decodes escapes before parsing and would have seen the variable unbound.
- **Fixed:** the `VALUES` check of the pre-binding restrictions took quadratic time on a query of many `VALUES` words;
  it is now linear.
- **Changed:** `shnex:nodesMatching` is computed once per shape and run outside the recursion solver, instead of once
  per focus node.
- **Changed:** an `sh:expression` that is a `shnex:conformsToShape` with a constant shape, or a `shnex:matchAll`, whose
  other argument reads no shape and runs no query, is monotone: its shape reads are positive dependencies, like
  those of `sh:node`. A data cycle through it now conforms (greatest fixpoint) instead of being undefined recursion,
  which failed validation. Every other shape-reading expression keeps negative reads.

#### Core (core, sparql-contract, sparql-lang, testkit, reasoning, holon)

- **Changed (breaking, URL loading): only public addresses by default.** `UrlLoadOptions.addressPolicy` now defaults to
  `UrlAddressPolicy.PUBLIC_ADDRESSES`, for `UrlLoadOptions()`, `UrlLoadOptions.DEFAULT` and every
  `Rdf.parseFromUrl` / `parseFromUrlAsync` / `parseDatasetFromUrl` call without options. The policy checks the URL a
  load starts with and every redirect target. Loopback (`localhost`, `127.0.0.1`, `::1`), private (`10/8`,
  `172.16/12`, `192.168/16`, `fc00::/7`), link-local (`169.254.169.254`) and other non-public addresses, and URLs
  without a host (`file:`, `jar:`), now fail with `RdfAddressRefusedException` before any request is sent. Host names
  are resolved to check them.
  - **Migration:** to load from localhost, the internal network or a trusted `file:` URL, pass the new
    `UrlLoadOptions.ALLOW_ALL_ADDRESSES`, or `addressPolicy = UrlAddressPolicy.ALLOW_ALL`. Combine either with other
    settings through `copy(...)`, for example `UrlLoadOptions.ALLOW_ALL_ADDRESSES.copy(allowedSchemes = setOf("file"))`.
  - The limits of `PUBLIC_ADDRESSES` are unchanged and documented: DNS rebinding, and proxies resolving names
    themselves. All in-repo tests that use local servers opt in explicitly.
- **Added (API, core):** `RdfExtensionException`, the open, `@JvmOverloads` base of the sealed `RdfException` hierarchy for
  exceptions defined in extension modules and applications. It comes with the error code
  `RdfErrorCode.EXTENSION_ERROR`.
- **Changed (breaking, rdf-holon):** `HolonException` extends `RdfExtensionException` instead of `RuntimeException`, so
  `catch (e: RdfException)` catches holon failures. Its `errorCode` is `EXTENSION_ERROR`, and `condition` still names
  the RDF-H error. For Java callers it is now a checked exception, like every `RdfException`.
- **Security:** a `Dataset` view that rewrites a `SandboxedSelectQuery` now sends a `SandboxedSelectQuery` with the same

  the RDF-H error. (Round twelve makes the whole `RdfException` hierarchy unchecked, so for Java callers it stays an
  unchecked exception, as it was when it extended `RuntimeException`.)
- Security: a `Dataset` view that rewrites a `SandboxedSelectQuery` now sends a `SandboxedSelectQuery` with the same
  function library. This covers dataset clauses added for graphs of one repository, and `GRAPH` patterns rewritten for
  a dataset of the store's default graph. Before, it sent a plain `SparqlSelectQuery`: the provider ran the untrusted
  text without its sandbox, so `SERVICE` calls went out, and the custom functions were lost. The materialized path was
  already correct. A new testkit contract, `SandboxedQueryContractTest`, covers every repository and `Dataset` path of
  the memory, Jena and RDF4J providers through `select`, `withSelectRows` and the timed `withSelectRows`. Each path must
  either honour the sandbox or refuse the query.
- **Added (API, core):** the sandboxed-query API that SHACL-SPARQL uses. It was in the API dump but not in this CHANGELOG.
  - `SandboxedSelectQuery` holds untrusted SELECT text. The provider checks it with the parser that runs it. It
    refuses `SERVICE` and `java:` code with `IllegalArgumentException`, or the whole query with
    `UnsupportedOperationException` when it cannot check it.
  - `SparqlFunctionLibrary` (`EMPTY`, `of`), `SparqlFunction` and `SparqlFunctionCall` define custom functions that
    are visible to one query.
  - `SparqlFunction.MAX_FUNCTION_DEPTH` (16) and the provider helper `SparqlFunction.bindArguments`.
  - The graph-only `memory` provider refuses every query. A `Dataset` view keeps the sandbox, as described above, and
    refuses the timed `withSelectRows`.
- **Changed (API):** `MAX_FUNCTION_DEPTH` and `bindArguments` are now members of `SparqlFunction`: the constant is
  `SparqlFunction.MAX_FUNCTION_DEPTH` (a companion `const`, a static field for Java) and `bindArguments(evaluated)` is
  a member function. The top-level `MAX_FUNCTION_DEPTH` and the extension `SparqlFunction.bindArguments` (the
  `SparqlFunctionsKt` facade class) are removed without deprecation, since neither was ever released. Kotlin calls of
  `function.bindArguments(...)` compile unchanged without the import; other code writes
  `SparqlFunction.MAX_FUNCTION_DEPTH`.
- **Changed (API):** `SparqlFunctionLibrary.EMPTY` is now a `@JvmField` and `SparqlFunctionLibrary.of` a `@JvmStatic`. Java callers
  write `SparqlFunctionLibrary.EMPTY` (`Companion.getEMPTY()` is gone). Kotlin source is unchanged.
- **Fixed:** `Rdf.parseFromUrl` and `Rdf.parseFromUrlAsync` reject an unknown format name with `RdfFormatException` before they
  send the request. Before, they downloaded the body (up to 64 MiB) first. `parseDatasetFromUrl` already did this.
- **Fixed:** `UrlRedirectPolicy.SAME_HOST` refuses a redirect from or to a URL that `java.net.URI` reads without a host, such as
  `http://my_host.example/` (registry-based authority). Before, it threw `NullPointerException`.
- **Fixed:** `parseFromUrlAsync` cancellation: when every helper thread is busy, releases queue on a shared releaser with two
  daemon threads (`kastor-url-cancel-N`). Before, each `cancel()` started its own thread, and each such thread could
  block for up to the connect or read timeout.
- **Fixed:** Memory RDFS reasoner: a `ReasonerConfig.timeout` too long to count in nanoseconds (over about 292 years) means no
  limit. Before, it threw `ArithmeticException`.
- **Fixed:** SPARQL DSL: blank nodes are written with core's injective label (`BlankNode.toString()`). `BlankNode("a")` and
  `BlankNode("_:a")` are no longer joined in one pattern. Ids that are not valid labels, such as Virtuoso's
  `nodeID://b1`, are encoded instead of rejected.
- **Changed (performance):** `rdf-holon`: `asDataset(attributed = true)` queries its private repository in place. Before, it copied the whole
  holon for every query. The scope union is stored in a private named graph whose IRI is never a dataset name.
  `HolonGraph` lookups on M use subject and predicate indexes, so conversion and resolution no longer scan M once per
  holon.
- **Changed (docs):** KDoc relates `SparqlExtensionFunction` (engine metadata, never executed) to `SparqlFunction` (executable, one
  query). `how-to-use-datasets.md` describes sandboxed queries on datasets and the cost of holon query datasets.
  `how-to-parse-rdf.md`, `core-api.md` and `api-reference.md` describe the new URL default and `RdfExtensionException`.
- **Changed (code organization):** the SPARQL dataset-clause scanner moved from `DatasetImpl.kt` to `SparqlDatasetClauses.kt`, and
  `UrlLoadCancellation` moved out of `Rdf.kt`. The complexity ceilings follow: `DatasetImpl.kt` no longer needs one, and
  the `Rdf.kt` ceiling drops from 971 to 928 lines.

#### Build and docs

- **Changed (build):** `./gradlew check` now runs the repository-level Python gates as the root task `verifyQualityGates`: the unit
  tests of the gate scripts, `check-doc-versions.py`, `check-build-pins.py`, `check-readme-imports.py` and the
  complexity ratchet `check-code-complexity.py`. They used to run only as CI steps, so a local `check` could pass while
  CI failed. The interpreter is `python` on Windows and `python3` elsewhere, or `-Pkastor.python=<path>`; skip the gates
  with `-x verifyQualityGates`.
- **Changed (CI):** `ci.yml` runs the gates through `check --continue`, and every later verification step (dependency health, test
  counts and skips, module populations, coverage, benchmark smoke) runs whenever `check` ran. One failing gate or module
  no longer skips every other module's tests: before, a ratchet failure ahead of `Gradle check` skipped the Linux and
  Windows test runs for about 100 commits.
- **Changed (build):** `scripts/check-code-complexity.py --write-baseline` only lowers ceilings and drops files that meet the defaults. Growth,
  a new over-limit file and a renamed over-limit function are refused unless named with `--raise PATH=REASON`, which
  records the reviewed reason; the summary lists every lowered, removed and raised ceiling. A normal run lists ceilings
  that can be lowered. The baseline is written with LF line endings on Windows too.
- **Changed (release readiness):** `release-smoke` consumes `rdf-holon` (with `rdf-shacl-validation` and `rdf-sparql-contract`)
  through the staged BOM, and `check-staged-publications.py` fails when a module the BOM manages was not staged.
  `release-readiness.yml` also runs weekly on `main` (nothing is published).
- **Changed (build):** `rdf-rdf4j` declares the RDF4J modules its per-query custom-function evaluation compiles
  against as `implementation` dependencies: `rdf4j-queryalgebra-evaluation`, `rdf4j-common-order`,
  `rdf4j-common-transaction` and `rdf4j-common-iterator` (the last was test-only). They were transitive before, so the
  published POM's runtime scope lists them now; the resolved versions do not change. `rdf-cli` likewise declares
  `jena-arq` and `slf4j-api` for its main code, which installs RIOT's error handler.
- **Changed (coverage):** `:rdf:holon` has a branch-coverage floor of 72% (measured 77.1%), and its line floor rises from 80% to 88%
  (measured 93.0%).

### Added

- Added the optional `rdf-holon` module for RDF-H 0.8: immutable processing contexts, explicit M/registry,
  dataset/reifier/mixed profiles, mode-specific errors, direct/aggregated/visible/global scopes,
  attributed results, checked content/assertion-preserving conversion, and per-holon SHACL validation.
  `RDFH` vocabulary constants and the `h:` DSL prefix are available in core. The query bridge uses standard
  SPARQL and reports unsupported blank-node or empty graph names instead of dropping attribution.
  The module includes an external JSON adapter for the RDF-H conversion/validation conformance suite.
- Added a `holons { holon(id) { content { ... } } }` Kotlin DSL with explicit parent, content-import
  and shapes-import declarations. Snapshot-bound `Holon` handles expose content, scopes, query datasets,
  validation and context-wide conversion through the same checked RDF-H processing model.
- `rdf-shacl`: SHACL 1.2 Node Expressions (`sh:expression`, computed `sh:nodeByExpression`, the full `shnex:` library).
  `ConstraintType.EXPRESSION` is a new constant inserted after `NODE_BY_EXPRESSION`, mid-enum: the `ordinal` of every
  later constant (`DATATYPE` onwards) shifts by one, so code that persists or switches on ordinals must be updated.
  A shape's `sh:deactivated` may be a node expression, evaluated per focus node; so may that of an `sh:sparql`
  constraint (SHACL 1.2 SPARQL). A shape deactivated for a node is a `sh:targetWhere` member without candidate
  narrowing, and gets no `sh:uniqueValuesFor` result for it. A second `sh:deactivated` value next to `true` is a
  compile error. A reifier of a parameter triple deactivates the constraints that use it (Core 3.1.6), with the
  constant `true` (before, only on `sh:property` and `sh:datatype` triples) or a node expression evaluated per focus
  node, for every constraint kind; a triple with two reifiers carrying `sh:deactivated` is a compile error, checked
  on every parameter triple of the constraint, and so is a reifier with two values (engine strictness). One reifier
  expression producing `true` deactivates the constraint even when another one of the same constraint is still
  undecided by recursion. A reifier's `sh:deactivated` on a triple that is no constraint parameter (a target,
  `sh:path`, `sh:message`, ...) has no effect and now gives a report warning; the shapes it reads are no longer
  inspected for unsupported features.
  Report RDF holds a deep copy of a blank-node `sh:sourceConstraint`, written lazily by
  `toShaclValidationReportRdf()` with each blank node once per report (validation itself copies nothing). Relative
  IRIs in SPARQL queries are resolved in linear time, on the preparation budget. Custom node expression functions must be SHACL subclasses of
  `sh:NamedParameterExpression` / `sh:ListParameterExpression` (spec Appendix A).
- `rdf-shacl`: Dynamic SHACL (SHACL 1.2 Node Expressions section 8) in the native engine, always on, with no flag and no
  API change. A node expression computes, per focus node, the value of `sh:minCount`, `sh:maxCount`, `sh:minLength`,
  `sh:maxLength`, the four bounds, `sh:uniqueLang`, `sh:singleLine`, `sh:minListLength`, `sh:maxListLength`,
  `sh:uniqueMembers`, `sh:pattern`, `sh:flags`, the qualified counts and `sh:qualifiedValueShapesDisjoint`,
  `sh:reificationRequired` and `sh:closed` (one output node); `sh:class`, `sh:datatype`, `sh:nodeKind`, `sh:rootClass` and
  `sh:uniqueValuesFor` (the output nodes, at least one); `sh:in`, `sh:languageIn` and `sh:ignoredProperties` (the output
  nodes as list members, possibly none). The parameters of SPARQL-based constraint components are computed when their
  declaration rules out blank nodes (`sh:class` alone does not); the value is pre-bound like a constant one, written into
  the query with the same hardened escaping as `$this` and `$value`, and values that cannot be written as text (triple
  terms, directional strings) go to provider bindings. Output rules fail closed: no output or several for a single
  node parameter, no output for an IRI or list parameter, an ill-typed output, a blank node at a component parameter, or
  a triple term without `allowTripleTermsInShapeParameters` fails validation ("Dynamic SHACL: ..."). A computed
  `"1"` or `"0"^^xsd:boolean` is well typed but not true. At a parameter, a call of an undeclared function is an
  unsupported feature; any other blank node that is no constant and no node expression is a compile error. A computed
  `sh:closed` must be the only `sh:closed` value, and at most one `sh:ignoredProperties` value may be computed. With
  computed `sh:flags`, a constant `sh:pattern` is compiled at run time with the resolved flags.

### Added (SHACL 1.2 SPARQL)

- `rdf-shacl`: SPARQL-based constraint components (SHACL 1.2 SPARQL section 4). A SHACL instance of
  `sh:ConstraintComponent` with `sh:parameter` (and `sh:optional`) is compiled and evaluated like a built-in component.
  SELECT validators come from `sh:nodeValidator` / `sh:propertyValidator` and ASK validators from `sh:validator`,
  chosen as in section 4.2.3; a component with no validator that fits the shape kind is ignored. Parameter values are
  pre-bound, and a shape with several values for a parameter yields one constraint per combination, up to 1024 per shape
  and component (more makes the shapes graph ill-formed). `$PATH` is substituted for property shapes and the Appendix A
  restrictions are checked. Results report the component IRI as `sh:sourceConstraintComponent`, and the message comes
  from the validator, else the component, else the shape, with `{$param}` substitution. `SPARQL_CONSTRAINT_COMPONENT` is
  no longer reported as an unsupported feature.
- `rdf-shacl`: custom SPARQL functions (SHACL 1.2 SPARQL section 7). A `sh:ListParameterExpressionFunction` whose
  `sh:bodyExpression` is a `sh:select`, a `sh:sparqlExpr` or a `shnex:` node expression can be called by its IRI from any
  SHACL-SPARQL query. A SPARQL body sees `$this` (the function IRI) and `$arg<i>`. Functions can call each other up to
  16 levels deep (`SparqlFunction.MAX_FUNCTION_DEPTH`), and a built-in function wins over a declaration with the same IRI. Parameters
  must be a contiguous run `shnex:arg0`, `shnex:arg1`, ..., and an optional parameter cannot be followed by a mandatory
  one; otherwise the shapes graph is ill-formed (`ShapeCompileException`). A function error is an ordinary SPARQL error
  (`BIND` leaves its variable unbound, `FILTER` is false), except that an undecided conformance check inside a `shnex:`
  body fails the calling query. `SHACL_FUNCTION` is now reported only for a body that is no node expression. When
  functions are declared, SHACL-SPARQL queries run on the engine's private copy of the data, never in place on the
  caller's dataset. See [SPARQL functions](docs/kastor/features/shacl-validation.md#sparql-functions).
- `rdf-shacl`: SPARQL node expressions (`sh:select`, `sh:sparqlExpr`) at `sh:values`, `sh:defaultValue`, `sh:targetNode`,
  `sh:expression`, a computed `sh:nodeByExpression` and computed parameters, and constant IRI or literal `sh:values`. They are not
  supported as `sh:targetWhere` values.
- `rdf-shacl`: SHACL 1.2 prefix declaration rules. `sh:prefixes` is followed through `owl:imports` and
  `owl:versionIRI`. Graph-level `sh:declare` on SHACL instances of `owl:Ontology`, `sh:DataGraph`, `sh:ShapesGraph` and
  `sh:RulesGraph` applies to a node only when it has no `sh:prefixes`. Conflicting namespaces, a `sh:prefix` or
  `sh:namespace` of the wrong datatype, and a `sh:prefix` that is no SPARQL `PN_PREFIX` make the shapes graph
  ill-formed, so a declaration cannot inject query text.
- `rdf-jena`, `rdf-rdf4j`: per-query custom functions for sandboxed queries. The `SparqlFunctionLibrary` of a
  `SandboxedSelectQuery` is visible to that one execution only, and no global function registry is ever modified. Jena
  consults it from the per-execution registry the sandbox installs. RDF4J consults it from `KastorEvaluationStrategy`,
  which every store the repository factories create now uses (memory, native, and the RDFS and SHACL sails wrapping
  them). Nested queries made by a function body are sandboxed again (no `SERVICE`, no `java:` code), run on the calling
  query's dataset with their initial bindings checked, and stop at the calling query's deadline; a call deeper than
  `SparqlFunction.MAX_FUNCTION_DEPTH` is an error. On RDF4J an unknown function in a sandboxed query is an error at
  evaluation, as on Jena; ordinary queries keep RDF4J's behaviour.
- W3C SHACL 1.2 suite: every `sht:Validate` and `sht:EvalNodeExpr` case of the pinned corpus passes on Jena, including
  the SPARQL-based constraint component, SPARQL function and SPARQL node expression cases, except `hasLang.ttl`, which
  is accepted as ill-formed (spec override). `W3cKnownDeviations` lists no unsupported feature; it lists one spec
  override (`unsupported-sparql-002`, see the `VALUES` entry below).

### API (SHACL 1.2 SPARQL)

- `rdf-core`: new provider-neutral function contract: `SparqlFunction(iri, optional, body)`, `SparqlFunctionCall`
  (the evaluated `arguments`, and `select(query, bindings, consume)` for a nested query), `SparqlFunctionLibrary`
  (`function(iri)`, `EMPTY`, `of(functions)`), and on `SparqlFunction` the provider helper `bindArguments(arguments)`
  and the constant `SparqlFunction.MAX_FUNCTION_DEPTH` (16).
- **Breaking (binary):** `SandboxedSelectQuery` moved from `rdf-sparql-contract` to `rdf-core`, in the same package
  `com.geoknoesis.kastor.rdf`. It is now a regular class instead of a `@JvmInline value class`, with a second
  constructor parameter `functions: SparqlFunctionLibrary = SparqlFunctionLibrary.EMPTY`. Source that calls
  `SandboxedSelectQuery(text)` compiles unchanged when it depends on `rdf-core`, which re-exports `rdf-sparql-contract`
  (a module that depends only on `rdf-sparql-contract` no longer sees the class); code compiled against
  the value class must be recompiled. Two queries are equal when their text is equal and they carry the same library
  instance.

### Changed (SHACL 1.2 SPARQL behaviour)

- **Breaking (behaviour):** `sh:sparql` constraints no longer pre-bind `$currentShape` and `$shapesGraph`. SHACL 1.2
  SPARQL removed these optional variables (Appendix F, issue 426). Only `$this` is pre-bound; the two names are now
  ordinary variables, unbound unless the query binds them, and the shapes graph is no longer copied into the private
  query repository. A query that filtered on `$currentShape` or read `GRAPH $shapesGraph { ... }` now matches
  differently, without an error. Write the shape IRI into the query instead of `$currentShape`, and put the triples the
  query needs into the data graph.
- `VALUES` is now allowed in SHACL-SPARQL queries when it mentions no potentially pre-bound variable (`$this`, a
  component parameter, or `$value` in an ASK validator), as SHACL 1.2 SPARQL Appendix A and F specify. SHACL 1.0, and
  Kastor before, rejected every `VALUES`. The approved W3C case `sparql/pre-binding/unsupported-sparql-002` still expects
  `VALUES ?any` to fail; the harness runs it as a listed spec override.
- A node with `sh:prefixes` no longer also receives the graph-level `sh:declare` declarations, and declarations that
  bind one prefix to two namespaces are now ill-formed.

### Changed (Dynamic SHACL behaviour)

- `sh:in []` is now the empty node expression and rejects every value. `sh:class []`, `sh:ignoredProperties []` and
  `sh:uniqueValuesFor []` are empty node expressions too: they used to be compile or list errors, and now fail at run time
  with "no nodes". `sh:closed []` used to mean silently not closed; it now fails at run time. A blank node that is no
  node expression, such as `[ ex:foo 1 ]`, at one of these parameters is a compile error (for `sh:closed` it used to be
  ignored).
- An undeclared function called at `sh:closed`, `sh:ignoredProperties` or `sh:uniqueValuesFor` on a property shape is now
  reported as an unsupported feature, although these parameters have no effect there.
- A list at a single-node parameter, such as `sh:minCount ( 1 )`, used to be a compile error; it is now a list
  expression, and `sh:minCount ( 1 )` means 1.
- `sh:datatype []`, `sh:nodeKind []` and `sh:rootClass []` used to be compile errors; they now fail at run time with "no
  nodes". `sh:languageIn []`, also a compile error before, is now the empty list and rejects every value.
- `[]` at a single-node parameter (`sh:minCount []`, `sh:pattern []`, the four bounds, ...) used to be a compile error,
  or for the bounds a constant blank-node bound; it now fails at run time with "no nodes".
- A computed `sh:closed` (with its computed `sh:ignoredProperties`) or `sh:reificationRequired` is now evaluated for
  literal focus nodes too, so a broken expression fails the run; a literal still has nothing to close or reify.

### Changed (fail-closed node expressions)

- `rdf-shacl`: a conformance check of a node expression that the engine cannot decide (a final undefined answer, an
  ill-formed or unsupported candidate shape, a nested validation error) now stops validation even when a function that
  absorbs SPARQL errors surrounds it: `sparql:coalesce`, the unselected branch of `sparql:if`, `sparql:logical-or` /
  `sparql:logical-and`, `sparql:bound`, a custom function argument, or a SPARQL query calling a function body (also one
  whose body absorbs the failure itself). `[ sparql:coalesce ( [ shnex:conformsToShape ( ... ) ] true ) ]` used to be
  `true` in that case. This is a deliberate deviation from SHACL 1.2 Node Expressions §3.3 / §5, documented in
  [SHACL validation](docs/kastor/features/shacl-validation.md#undecided-checks-fail-closed). Ordinary evaluation errors
  and provisional answers of the recursion solver are unchanged.

### Fixed (Dynamic SHACL)

- A language-tagged pre-bound value written into a plain query slot is followed by a space, so that the template text
  after the variable cannot extend the language tag. This applies to `$this` and `$value` too.

### Fixed (repository review)

- Generated-code RDF4J validation rejects unsupported directional literals instead of discarding direction and
  potentially reporting false conformance. Admission includes shape parameters, data and nested triple terms.
  Unsupported blank-node and triple-term `sh:hasValue` parameters also fail admission before store loading.
- Finding reference encoding v2 distinguishes RDF term kinds, absent values, framed fields, nested terms and
  arbitrary UTF-16 values. Saved explanation keys from the old encoding must be regenerated from their findings.
- Dataset builders reject duplicate named-graph insertion before replacing an earlier graph, including bulk and
  repository overloads.
- Dependency scopes now expose types used by public APIs and declare directly used modules. Koog and Jena
  umbrella dependencies are narrowed, parser services retain runtime dependencies, and existing resolved version
  floors are preserved. The OWL API catalog now reflects its already-resolved 5.1.9 version.
- Native validation preparation, recursive solving, property constraints, run state and report assembly have
  separate components; CLI input, output, options, model setup and LLM handling are split from command orchestration.
- CI gates reviewed dependency exceptions, module test populations and complexity growth. Coverage floors are
  raised near measured baselines, with branch coverage and separate native/live coverage policies.
- Release readiness includes baseline performance comparison. A manual, secret-gated live LLM workflow requires
  its bounded integration fixture to execute.
- SHACL compile-cache digests distinguish arbitrary UTF-16 term values without charset replacement collisions.
  Hashing uses bounded buffers with cooperative budget checks. Internal digest values change accordingly.
- Temporary dataset repositories retain the original query or capability error when cleanup also fails.
  Provider selection closes rejected and failing candidates, and transfers ownership only on acceptance.
  Dataset closure attempts every distinct graph and attaches later cleanup errors to the first failure.
- Aliases and cycles in `owl:imports` scan each graph instance once, preserving breadth-first depth handling.
- RDF4J datasets materialize selections of reserved `rdf4j:nil` / `sesame:nil` graph names instead of treating
  them as the repository's default graph, keeping dataset queries consistent with their graph views.
  Reserved named graphs use a compatible installed query provider; queries fail clearly when none is available.
- SHACL `owl:imports`, discovered shapes, and quality-catalog merges isolate blank nodes from independent sources, including nested
  triple terms. Imports preserve root identities and repeated-source identity, enforce merged triple limits, and
  produce stable labels for compiled-shape cache reuse.
  Catalog metadata follows remapped anonymous shapes so pitfall labels and categories remain attached to findings.
- Object-backed property replacements reject literals and quoted triples before opening an atomic edit.
- Resource, predicate-value, and generated property replacements now use atomic graph edits. Memory graphs and
  repository-backed Jena/RDF4J graphs roll back failed edits; unsupported graphs reject replacements before mutation.
  Replacement collections are copied and checked for matching subjects and predicates before existing data is removed.
- Multi-source datasets isolate blank nodes from independent sources, including inside nested triple terms, while
  retaining shared identity across graphs from one repository. Provider graph handles now expose source tracking.
- Generic repository configuration diagnostics redact option values, including passwords, custom headers, and URLs.
- Native embedding lifecycle and soak checks now run weekly as well as on manual request.
- Offline coverage floors increased from 20% to 60% for embedding and from 5% to 80% for LLM explanations,
  based on fresh measurements of 66.8% and 85.3% respectively.

### Fixed (round-ten audit)

- Security: JSON-LD remote and `file:` contexts and `@import` are never fetched by the Jena or RDF4J provider. Before,
  Jena fetched them with no checks (bypassing `UrlLoadOptions` address, scheme, size and deadline policy) and RDF4J
  fetched its built-in whitelist without limits. Contexts must now be inline.
- CI: `Rdf4jShaclWorkerLimitTest` raced the worker's permit release and kept `main` red on every OS.
- Jena reasoning: an interrupted or timed-out call now stops its abandoned worker at the next budget check instead of
  reading until the deadline while holding one of the JVM-wide preparation permits. `isConsistent`/`validateOntology`
  are bounded by the timeout only and no longer fail with "exceed materializationThreshold" on large consistent graphs.
- `ReasonerRegistry.getDiscoveryErrors()` and `DefaultProviderRegistry.getDiscoveryErrors()` hold the failures of the
  latest discovery run instead of growing on every call.
- RDF4J provider: unexpected Rio exceptions (e.g. the NPE on RDF 1.2 TriG annotations) become `RdfFormatException`;
  literals with unpaired surrogates are rejected like on the other providers. 23 conformance allowlist rows removed.
- `Rdf.parseFromUrlAsync`: cancel no longer blocks the cancelling thread, and a cancel just before connecting no longer
  sends the request.
- SPARQL endpoint: an unparsable endpoint URL or redirect `Location` no longer leaks the password or signed query through
  the exception cause; redaction removes user information up to the last `@` before the first `/`, so passwords
  containing `@`, `?` or `#` never show. `withSelectRows(query, bindings, timeout)` waits for headers until the earlier
  of `requestTimeout` and the per-call timeout, as documented. Conformance allowlist keys are computed relative to
  `-PconformanceDataDir`.
- Native SHACL: after the run-wide pattern cap, every (pattern, value) keeps one answer per run, so nested
  `sh:node`/`sh:not` checks and the report agree; the reduced budget grows with value length (64 steps per character,
  never above the full budget), so long legitimate values (base64, WKT) stay decidable after hostile ones.
  `paritySortKey()` no longer uses engine-specific labels of anonymous source shapes. `shacl-era-cli` reports get default
  permissions instead of 0600 on POSIX. `-PshaclW3cIncludeNonApproved=true` reaches the W3C test JVM.
- kastor-gen: `@Rdf(iri)` on a class, object, generic interface or private/protected interface is a KSP error instead of
  an uncompilable wrapper; generated-file collisions between two requests are a KSP error naming both;
  `writeToGraph` writes fresh blank nodes per call (no merging with same-labelled target nodes or sharing with a copy);
  the Gradle plugin generates `sh:in` enums like KSP; `Resource.setValues` is atomic.
- onto-qa: P34 no longer reports declared datatypes (`rdfs:Datatype`/`owl:DataRange`) used as ranges, so valid OWL 2
  datatype definitions no longer exit 1; P27 compares domain/range sets; P04 counts class-expression and restriction
  filler uses; P35 exempts DC elements 1.1 and accepts property-characteristic typings; P40 ignores bare typing-only
  declarations of external terms. Metrics text/Markdown use LF throughout. API keys with a trailing CR are redacted in
  the form sent. `--ollama-base` accepts host names with `_` (the Ktor client resolves them). `OnnxEmbeddingModel` frees
  native resources if construction fails late.
- `kastor-rdf diff` exits 2 (NOT ISOMORPHIC) when a limit is hit only while explaining a known dataset difference.
- Docs/build: round-nine CHANGELOG entries corrected (`-PshaclW3cAllowMissingData`, `getDiscoveryErrors()`, full API
  list); SHACL JMH workflow has a 30-minute timeout; unused `scripts/snapshot-source.py` removed.

### Changed (round-ten behaviour)

- RDF4J users relying on whitelisted remote JSON-LD contexts (e.g. schema.org) now get a parse error; inline the context.
- Jena and RDF4J `classify` enforce `ReasonerConfig.materializationThreshold`, like `reason` and the memory reasoner.
- The memory RDFS reasoner computes its fixpoint semi-naively; closure content is unchanged, triple order may differ.
- A 2xx SPARQL UPDATE response body is read up to `maxResponseBytes` and discarded; a larger, stalled or broken body logs a
  warning instead of failing an update the server already applied.
- SHACL-SPARQL conformance checks stream solutions: a query that cannot bind `?failure` stops at its first solution; one
  that can is still read in full, so `?failure` fails nested checks too.
- `DatasetBuilder.namedGraph` throws `IllegalArgumentException` on a duplicate name. The default
  `RdfProvider.parseGraph(…, baseIri)` logs a one-time warning when it ignores the base IRI.
- kastor-gen `XsdLiterals` decoders treat a literal outside the target's XSD family (`"42"^^xsd:string` read as `Int`) as
  ill-typed, following `MaterializationPolicy`. The docs recommend the generated `replaceInGraph` over
  `replaceResource(subject, toTriples(...))`, which drops object links and unmodelled predicates in `DATA_CLASS` mode.

### API (round ten)

- Added: `MutableRdfGraph.replacePredicates(subject, predicates, triples)` (kastor-gen runtime); generated
  `<Record>Factory.replaceInGraph(graph, record, subject)`; `AtomicMutableRdfGraph` (core, repository review).
- Changed: kastor-gen `writeToGraph` returns the written `RdfResource` instead of `Unit`.
- Removed (unused): `GraphNode`, `GraphIsomorphismStructure`, `vocab.VocabularyExample`.

### Fixed (round-nine audit)

- Provider and reasoner discovery survives broken providers: a `ServiceConfigurationError` or `NoClassDefFoundError`
  from one provider is recorded (`ProviderRegistry.getDiscoveryErrors()`, new `ReasonerRegistry.getDiscoveryErrors()`)
  and discovery continues, instead of killing the registry singleton. Reasoner discovery no longer overwrites a
  user-registered provider of the same type.
- URL loading surfaces network I/O failures (resets, timeouts, interrupts) as `IOException` types instead of `ParseError`;
  an async cancel before the connection opens now aborts the request.
- Memory reasoner enforces its materialization cap and time budget inside a round and no longer copies lists per triple.
  An empty write to a named graph no longer creates it or moves the modification stamp.
- Jena reasoner timeouts now cover `validate()`, `isConsistent`, `validateOntology` and the first result. The RDF4J SHACL
  validator caps concurrent and abandoned workers. Rollback failures are attached as suppressed exceptions. Jena keeps
  `BlankNode("_:")` as `_:` (parity with RDF4J).
- SPARQL endpoint: server-supplied `Location` and `Content-Type` text is sanitised in errors; Basic-auth user names with
  `:` are rejected; the `Accept` header now also offers `application/json;q=0.8`; the expiry/read race in the streaming guard
  is atomic. Host names with `_` are refused up front with a clear message (the JDK HTTP client cannot connect to them).
- SHACL validator: per-run cap on pattern evaluation after repeated budget exhaustion, no volatile counters in the hot path
  (internal `ShaclInstrumentation`), early exit in conformance mode, digest hashing outside the lock, in-flight compile cache
  entries are never evicted, deep nesting raises `ShaclValidationException`, negative `nanoTime` no longer trips the pattern
  deadline. The parity sort key format changed.
- kastor-gen: identical duplicate `@Rdf` requests are skipped; duplicates that differ in options now fail with a KSP error;
  expanded JSON-LD class terms are recorded as types; prefix detection follows JSON-LD 1.1; members of generic types fail
  with a KSP error instead of generating uncompilable code; a throwing `transactionPrivate` predicate no longer discards
  cached state.
- CLIs: `kastor-rdf` and `onto-qa` exit non-zero when stdout cannot be written; `kastor-rdf` gains per-command `--help` and a
  `--` terminator; `ShaclEraCli` writes reports atomically in UTF-8 and distinguishes I/O from parse errors; LLM failure
  classification prefers structured status codes over message scraping; API keys are trimmed; `onto-qa` rejects `.trig`,
  `.nq`, `.n3` and compressed inputs by name.
- Build and docs: version banner and checker, release review page, checklist and SECURITY.md corrected; CI test floor raised
  to 3,100 and more script tests run; `publish.yml` requires the tagged commit to be on `main` with a green CI run.

### Changed (round-nine behaviour)

- `SparqlEndpointConfig.streamingRequestTimeout` now defaults to 60 minutes (`null` opts out).
- A missing W3C SHACL 1.2 suite now fails `Shacl12NativeConformanceTest` (opt out with `-PshaclW3cAllowMissingData=true`).
- Public API added: `ReasonerRegistry.getDiscoveryErrors()`, `SparqlEndpointConfig.DEFAULT_STREAMING_REQUEST_TIMEOUT_MINUTES`,
  and `MetricsSection` and `describeText`/`describeMarkdown(sections)` in onto-quality metrics.

### Fixed (audit regressions)

- Preserve numeric SHACL bound datatypes through parsing, inheritance, and generated setters/validation. Mixed
  float/double comparisons now promote both operands correctly; decimal-only model bounds retain their existing
  semantics. Processor models expose typed bounds and require recompilation; the runtime's existing comparison
  overload remains available to previously generated code.
- Preserve distinct RDF4J blank-node labels even when a long label's digest matches another source label.
- Preserve SHACL conformance decisions when merging reasoner diagnostics, including truncated reports.
- Normalize Jena blank-node graph names after partially failed updates caught by an outer transaction.
- Distinguish default and named graphs in CLI dataset comparisons even when an input uses the internal marker IRI.
- Compare generated numeric constraints using floating-point values and numeric promotion while retaining exact decimal/integer comparisons.
- Reject out-of-range `xsd:date` timezone offsets before converting to a local date.

### Changed (core source organization)

- Split the RDF facade, repository and query-result contracts, provider configuration, and registry into focused source files.
- Separated URL-loading policies, connection handling, helper-thread scheduling, and stream limits. Existing public types and `RdfCoreKt` entry points retain their JVM names; no public API changes.

### Changed (core serialization verification)

- Added serialization contract tests for provider fallback, explicit output capabilities, legacy format declarations, error propagation, options, and rejection of graph-only dataset formats.
- Added graph and dataset round trips covering escaped literals, language tags, datatypes, graph boundaries, and blank nodes shared across graphs.
- Raised the `rdf:core` line-coverage floor from 55% to 75%; measured coverage is 80.7%.

### Changed (SPARQL DSL verification)

- Added execution tests against Jena for string functions, duplicate-sensitive aggregates, ordered pagination, graph copy/move/add operations, and ordered create/insert/delete/drop requests.
- Raised the `rdf:sparql-lang` line-coverage floor from 35% to 85%; measured coverage is 88.7%.

### Changed (runtime verification)

- Added runtime contract tests for predicate writes (data preservation, read-only rejection, invalid subjects, and transaction rollback) and property delegates (IRI/object/language values, missing values, memoization, and captured materialization policy).
- Raised the `kastor-gen:runtime` line-coverage floor from 35% to 75%; measured coverage is 79.8%.

### Fixed (repository lifecycle and remote counts)

- Memory repository operations waiting for a lock now reject access if the repository closes before they acquire it, including graph reads, writes, and transaction callbacks.
- `SparqlGraph.size()` throws `RdfQueryException` when the endpoint returns no count or a non-literal count, instead of silently reporting an empty graph. An explicit integer zero remains valid.

### Changed (dependencies)

- Runtime dependencies seen by consumers: kotlinx-coroutines 1.11.0, kotlinx-serialization-json 1.11.0, KotlinPoet 2.4.0, SLF4J 2.0.20, RDF4J 5.3.2, clikt 5.1.0, ONNX Runtime 1.30.0 with DJL tokenizers 0.38.0 (`onto-quality-embed`), httpcore5 5.4.4 and lz4-java 1.12.0.
- Build only: Gradle 9.8.0, JUnit 6.1.3, dependency-analysis 3.19.2 (the `kotlin-metadata-jvm` buildscript pin is gone), JaCoCo 0.8.15.
- RDF4J 6 is not adopted: it requires Java 25 and removes the RDF-star `Triple` model (see `docs/reference/dependency-upgrade-plan.md`).

### Fixed (round eight)

#### Breaking changes

- **Modification stamps (`VersionedRdfGraph`):** the stamp now identifies the content the calling thread would read. A thread inside its own write transaction reads transaction-private stamps; other threads keep the committed stamp until the commit completes; a rollback does not change the committed stamp. The memory, RDF4J and Jena providers follow this contract (its eight rules are in the KDoc).
- **`rdf-core`:**
  - A declared prefix always wins in `QNameResolver` (a prefix named `data`, `urn` or `file` used to be ignored); built-in prefixes no longer capture well-known URI schemes such as `geo:` or `mailto:`.
  - `Rdf.repository { inference = true }` (or a variant the provider lacks) throws `RdfProviderException` instead of silently returning a store without it.
  - `parseFromInputStream`, `parseStreaming` and `parseDataset(repo, stream)` never close the caller's stream.
  - `TypedLiteral` and `Literal(x, rdf:langString)` without a language tag throw; `decimal(Float)` uses the float's shortest decimal form.
  - URL loading: the helper cap is `max(32, 4 x processors)` (`kastor.url.helperThreads`); abandoned work is interrupted; opted-in non-HTTP schemes run under the deadline; an interrupt surfaces as `InterruptedIOException`.
  - `rdf-testkit` isomorphism uses the bounded check and throws `GraphIsomorphismLimitException` at a limit.
- **`rdf-rdf4j`:**
  - `Rdf4jRepository` no longer implements `DescribesQueryDataset` (it was untrue for wrapped remote repositories), so `Dataset.describe` filters its results again.
  - `BlankNode("_:a")` and `BlankNode("a")` are one node, as in the Jena provider. Serialized blank-node labels with characters other than ASCII letters and digits are spelled differently.
  - The SHACL bridge fails (or warns, per `unsupportedFeatures`) on shapes that use features RDF4J's ShaclSail silently skips (`sh:xone`, `zeroOrMore`/`oneOrMore`/`zeroOrOne` paths, `sh:qualifiedValueShapesDisjoint`, SPARQL constraint components, other `sh:` properties it does not read). It throws `UnsupportedShaclOperationException`, honours `timeout`, and no longer truncates at ShaclSail's 1,000 results per constraint.
- **`rdf-jena`:**
  - `JenaBridge.getJenaModel` / `getJenaGraph` on a repository graph return a view whose writes go through the repository (stamps and inference views follow them); `begin`/`commit`/`abort` on it throw.
  - `urn:x-arq:DefaultGraph` is the default graph; the union graph is read-only; blank graphs created by `UPDATE` are skolemized as on RDF4J.
  - A failed inference iterator keeps failing instead of ending quietly.
  - `:rdf:conformance:test` fails without the corpus unless `-PconformanceAllowMissingData=true`.
- **`rdf-sparql`:**
  - The JSON decoder rejects raw control characters in strings, unpaired surrogates, non-string binding members, repeated members, variables not declared in `head`, and a language tag with a datatype other than `rdf:langString`.
  - Custom `Accept`, `Content-Type` and `Transfer-Encoding` headers are refused, as is an `Authorization` header together with `username` or URL credentials.
  - `SparqlEndpointConfig` has a new `malformedTerms` field (constructor and `copy` changed); `ExpressionAst` has three new subtypes; `getAs` throws for an unsupported type and checks datatype and range.
  - `kotlinx-serialization-json` is no longer a runtime dependency of `rdf-sparql`.
- **`rdf-shacl`:**
  - `[].]`, `[a--b]` and other classes XML Schema does not allow fail compilation instead of changing meaning; literal `sh:class` / `sh:nodeKind` values fail compilation.
  - Category escapes such as `\p{Lu}` stay case-sensitive under flag `i`. A float compared with a decimal bound is compared as float; `-0.0` equals `0`.
  - The pattern budget counts regex steps (`patternTimeout` at 50,000 steps per millisecond), with the wall clock as a backstop. `statistics.validatedResources` counts validated focus nodes.
- **`kastor-gen`:**
  - DSL setters no longer enforce `sh:hasValue` per call; `validate()` checks it over all values. Inherited and own `sh:pattern`, `sh:hasValue` and `sh:nodeKind` are all enforced. An empty `sh:in` rejects every value.
  - Classes named like default-imported Kotlin types get the suffix `Type`. A missing `ontologyPath` file is a KSP error. Regex translation follows the same rules as the SHACL validator.
  - The validation cache machinery (`GraphStateCache`, `HandleEqualGraph`) requires `\KastorGenInternalApi` opt-in and is out of the ABI dump; validators no longer throw `GraphStateCacheSaturatedException`.
- **`onto-quality` / `rdf-cli`:**
  - Structural detectors run on the asserted graph even with `--reasoner` (each bundled shape declares `oqsh:evaluatedOn`); P06 needs a cycle through a distinct class, so a bare `A rdfs:subClassOf A` is no longer reported.
  - P27, P34, P20, P40, P01 and deprecated-reference report the offending resource as focus node (it was `owl:Thing`), so their messages and refs change. Refs of findings with non-string literal values change.
  - Ratio metrics are always `xsd:decimal`; metrics count restrictions inside `owl:intersectionOf` / `owl:unionOf` lists.

Also binary-incompatible since round seven and not listed there: `UrlLoadOptions.copy` (7 parameters) and its 6-argument constructor, and `LlmExplanationConfig.copy` (11 parameters).

#### Added

- `rdf-sparql`: `MalformedTermPolicy.SKIP_ROW` (a result row with a term the RDF model refuses is dropped and counted in one warning); DSL support for `EXISTS` / `NOT EXISTS`, `IN` / `NOT IN`, unary minus, `!`, `GROUP BY` expressions, `SERVICE SILENT`, the empty prefix and path ranges; `asFlow` runs on an I/O dispatcher and is cancellable.
- `rdf-shacl`: a leading `(?i)`-style flag group, POSIX classes such as `[[:alpha:]]` and script names such as `\p{IsLatin}` compile with their usual meaning; `KastorShaclVocabulary.VERSION`.
- `rdf-core`: `kastor.url.helperThreads`, `kastor.url.helperAbandonGraceMillis`; `rdf-testkit` isomorphism overloads with `maxWork` / `timeout`.
- `kastor-gen`: JSON-LD keyword aliases, `\type: \vocab`, array containers.
- `rdf-cli`: `kastor-rdf diff --max-search-states`. `onto-quality`: `SecretRedaction`, `LlmProvider.honoursMaxOutputTokens`.

#### Fixed

- **Validation cache and transactions:** with the stamp contract above, a transaction that validates sees its own uncommitted writes, and no other thread is served a state cached from them. Tests run the cache against the memory, RDF4J and Jena providers from two threads.
- `rdf-rdf4j`: skolemization of blank graphs also runs when an update fails and never renames contexts that existed before; a blank node inside and outside a triple term stays one node across a serialization round trip; `DESCRIBE` of a resource bound to an RDF-star subject.
- `rdf-jena`: HermiT reports the real failure instead of relabelling it a timeout and includes serialization in the deadline; in-memory stores read stamps and graph handles without opening a transaction.
- `rdf-sparql`: the read watchdog cannot lose a wake-up when its thread is replaced and stops when the last repository closes; HTTP error bodies in messages are one printable line of at most 512 characters; service descriptions no longer invent endpoint URLs.
- `rdf-shacl`: failing focus nodes of recursive shapes are reported from the solver's own evaluation instead of a second pass; unresolved `owl:imports` produce a report warning; a deep `rdfs:subClassOf` chain under `sh:closed` no longer overflows the stack.
- `rdf-core`: the `GRAPH` rewrite no longer evaluates patterns with `FILTER`, `BIND`, `MINUS`, `VALUES` or sub-selects; variable names with combining characters are kept whole; a dataset over a repository without SPARQL support is materialized.
- `kastor-gen`: concurrent callers on a stale cache entry share one load; ontologies with anonymous class expressions generate; Jena-backed graphs are copied natively, so literals Kastor's term model rejects no longer fail validation.
- `onto-quality`: importance ranking no longer needs memory quadratic in the hierarchy (an estimate is used above 64 MiB of shared sets); a reply cut off at the token limit is reported as such without a repair call; short secrets are redacted only in credential positions; Ollama's missing output-token limit is announced.
- `rdf-cli`: the `diff` sample is deterministic and datasets share one deadline.
- Tests: URL-loading tests use socket-free connections and an injected resolver (about 100 loopback connections instead of about 640); timing-, GC- and thread-name-dependent tests across the modules use latches, injected clocks and per-instance seams.

### Fixed (round seven)

#### Breaking changes

- **`rdf-shacl` / `kastor-gen`:** in `sh:pattern`, `\w` matches `_` again (`\W` does not), as in the Java-regex engines shapes are usually written for. Java-only constructs that cannot be translated faithfully (`&&`, a nested `[` in a class, inline flag groups, unknown `\p{Is…}` blocks) are rejected when the shape is compiled.
- **`rdf-shacl`:**
  - A pattern that exceeds `patternTimeout`, or overflows the regex engine's stack, no longer aborts the run: the value gets an undecided result marked `ksh:PatternTimeout` or `ksh:PatternTooComplex`. `strictMode` keeps the exception.
  - A blank-node `sh:targetNode` that is not a node of the data graph fails under the default `unsupportedFeatures = FAIL` (it only warned). Sequence and alternative paths with fewer than two members raise `ShapeCompileException`.
  - Unsupported options of the `memory` alias throw `UnsupportedShaclOperationException`.
- **`rdf-rdf4j`:**
  - `DESCRIBE` returns the same bounded description as the Jena provider (outgoing statements and blank-node closure); incoming statements are no longer included.
  - Blank graph names created by `LOAD` or `INSERT` into `GRAPH ?g` are skolemized; blank-node contexts of a wrapped store are invisible to queries, updates and `listGraphs`.
  - Dataset export writes the reified form (one reifier per quoted triple) instead of raw store statements.
- **`rdf-jena`:** an inference view used outside its read transaction fails with `IllegalStateException`. A cancelled reader may wait up to 100 ms for its running step.
- **`rdf-core`:**
  - `Dataset.graph(name)` returns an empty graph for an unknown name (it returned the default graph).
  - URL loading no longer falls back to the calling thread when its helper threads are busy: it waits within the deadline, then fails with `RdfLoadTimeoutException`.
  - `modificationStamp` of memory graphs is read without a lock and throws after the repository is closed. The pre-`redirectPolicy` bridge constructors of `UrlLoadOptions` are removed.
- **`rdf-sparql` (endpoint):** header values with control characters, characters above U+00FF or surrounding whitespace are rejected when the config is built. The JSON decoder rejects Unicode-only whitespace, invalid UTF-8, repeated `results`/`bindings`/`boolean` members and non-object bindings.
- **`kastor-gen`:** a saturated validation cache waits up to 10 s, then throws `GraphStateCacheSaturatedException`. An empty `sh:in` (after intersecting parent and child shapes) rejects every value.
- **`onto-quality` / `rdf-cli`:** refs of blank-node findings changed once more (keys now depend on a node's own structure and owner chain). `kastor-rdf` exits 3 for I/O errors in the middle of a read (was 1). The distributions' start scripts are `bin/kastor-rdf` and `bin/onto-qa`.

#### Added

- `rdf-core`: `UrlLoadOptions.addressPolicy` (`UrlAddressPolicy`, with `PUBLIC_ADDRESSES`), asked about the first URL and every redirect; `RdfAddressRefusedException`; `DescribesQueryDataset`.
- `rdf-jena` / `rdf-rdf4j`: graph handles are equal per repository and graph name, and implement `VersionedRdfGraph` for stores Kastor creates and controls. Jena: `closeTimeout` / `closeGrace` options and `blankNodeIdOfSkolemGraph`.
- `rdf-shacl`: the `ksh:` vocabulary document (`kastor-shacl.ttl`), `ksh:warning` in RDF reports, `ValidationViolation.resultStatus`.
- `kastor-gen`: `ValidationContext.validateAll(data, focuses)`, `assumeImmutable`, `\RdfMaterializable` and the `kastor.gen.materializableTypes` option, `HandleEqualGraph`.
- `rdf-cli`: `kastor-rdf diff --timeout <seconds>`. `onto-qa`: `--llm-max-output-tokens`.
- Public API added in round six and not listed then: `GraphStateCache` (kastor-gen runtime), `RdfsAxioms` (reasoning), `KastorShaclVocabulary` and `UnsupportedShaclFeature.REIFIER_CONSTRAINT_ON_COMPLEX_PATH` (SHACL), `SparqlInitialBindings.validate`, `QualityFinding.stableMessage`, `ExplanationFailure.cause`, and the Gradle task properties `shaclCandidates` / `contextCandidates`.

#### Fixed

- `rdf-core`:
  - `UrlRedirectPolicy.PUBLIC_ADDRESSES` missed carrier-grade NAT, reserved and documentation ranges and IPv4 addresses embedded in IPv6; the classification is complete now and shared with the address policy.
  - Dataset queries with codepoint escapes inside strings run in place instead of being rejected or copied into memory.
  - `Dataset.describe` filters in one read transaction with one lookup per subject and graph, and not at all for the Jena and RDF4J providers.
  - URL loading uses one helper per stream instead of one hand-off per read.
- `rdf-rdf4j`:
  - A `WITH` update whose text merely contained the word "using" lost its named graphs; the clause is detected per operation from the parsed update.
  - A dataset export followed by an import no longer yields two reifiers per annotated triple.
  - The list of graph names is cached between writes instead of enumerated per query; oversized reifier ids are resolved from a per-repository index.
- `rdf-jena`: a cancelled step that had not touched the reasoner no longer discards the shared inference view, and reads that have not returned a result restart on a fresh view; concurrent `close()` calls all wait for the store; in-memory inference views survive commits that did not write their graphs.
- Reasoners: the axiom filter applies only to rule sets that produce those axioms.
- `rdf-sparql`: very large timeouts no longer overflow after the request was sent; literals bound into RDF 1.2 triple terms, reified triples and annotation blocks are rejected up front; ignored JSON members are skipped without allocation; a leading BOM is accepted; the read watchdog survives a failing `close()`; arithmetic over a comparison is bracketed.
- `rdf-shacl`: IRI-named list cells are accepted; report warnings are serialized; the W3C harness fails a case if Kastor reports an undecided result for it.
- `kastor-gen`: Jena repository graphs go through the validation cache; a changed graph replaces its cache entry instead of adding one; `\Rdf interface X : RdfBacked` compiles again; language tags in `sh:in` compare case-insensitively.
- `onto-quality`: blank-node keys are computed only for the components that findings touch (a graph with 300,000 blank nodes and one finding describes 6); IRIs in messages are no longer rewritten; the output path is checked before any LLM call; credentials in URLs and short API keys are redacted.
- `rdf-cli`: `diff` runs the isomorphism check once.

### Fixed (round six)

#### Breaking changes

- **`rdf-rdf4j`:**
  - SPARQL queries and updates follow Kastor's dataset contract, as the Jena provider does: outside `GRAPH`, patterns read the repository's default graph only. Previously RDF4J matched them against the union of all named graphs.
  - Blank-node graph names in TriG/N-Quads are skolemized on load to `urn:kastor:skolem:<load>:<blank node id>` (the Jena provider uses the same form now; it was `urn:kastor:skolem:<uuid>`).
  - An explicit `rdf:reifies` triple is always stored as a statement, so SPARQL sees it and it survives restarts and several repository instances over one store.
  - A triple-term initial binding that contains a blank node or a directional literal is rejected with `IllegalArgumentException`.
- **`rdf-jena`:**
  - Readers of an inference view whose step was cancelled or failed get `RdfInferenceException` instead of possibly incomplete results; the transaction continues on a fresh view.
  - `close()` waits up to 10 s for readers of inference views, then logs a warning and stops them.
  - `DESCRIBE` reads the default graph only, unless the query declares a dataset.
  - A literal bound to a variable in predicate, `GRAPH` or `SERVICE` position throws `IllegalArgumentException` (all providers).
- **Reasoners (Jena, RDF4J):** only triples entailed by the empty graph are dropped as axiomatic, so vocabulary-only inferences that follow from user-asserted schema are reported again.
- **`rdf-core`:**
  - `Dataset.describe` returns only triples of the dataset's graphs.
  - On a dataset with only the store's default graph, a query whose codepoint escapes spell a quote, backslash or line break is rejected with `IllegalArgumentException`.
  - `UrlLoadOptions` has a new `redirectPolicy` (`copy` is binary-incompatible).
- **`rdf-sparql` (endpoint):** `maxResultRowChars` defaults to 4 Mi chars (was 16 Mi), JSON nesting is capped at 128 levels, malformed JSON numbers and literals are rejected, and `SparqlEndpointConfig` has a new `strictContentType` field (constructor and `copy` changed).
- **`rdf-shacl`:**
  - `sh:pattern` follows XML Schema regular expressions more closely: `^` under flag `m` matches only after a line feed, `.` matches anything but line feed and carriage return, and `\d`, `\w`, `\s` are Unicode-aware. (Round seven restored `_` as a word character.)
  - A blank-node `sh:targetNode` that is not a node of the data graph is reported (unsupported node expression, or a warning) instead of being validated as an empty node.
  - Ill-formed RDF lists in shapes raise `ShapeCompileException`.
  - `sh:reificationRequired` failures are reported under `sh:ReifierShapeConstraintComponent`; Kastor no longer emits `sh:ReificationRequiredConstraintComponent`.
  - The `memory` validator delegates to the native engine. `ValidationConfig` has a new `patternTimeout` field (default 1 s per value; constructor and `copy` changed).
- **`kastor-gen`:**
  - `@Rdf` members of type `Short` or `Instant`, wrapper-name collisions and un-annotated abstract members are KSP errors.
  - `var` members read under the policy captured when the wrapper was created, like `val` members.
  - Registering a different factory class for the same interface throws unless `replace = true`.
  - `ShaclInValue` and `PropertyConstraints` gained a field; the Gradle task's `shaclFile`/`contextFile` are unset by default (use `shaclInput`/`contextInput`).
- **`onto-quality` / `rdf-cli`:**
  - Finding refs and `focusNode` keys of blank-node findings changed (they are now unique within a report).
  - `onto-qa`: unreadable input exits 5 (was 2); `--format turtle --explain` is a usage error; an output path equal to the input is refused without `--overwrite-input`.
  - `kastor-rdf`: JVM errors exit 3 (was 1); `diff` uses the core isomorphism check and its 60-second limit.

#### Fixed

- `rdf-cli`: `kastor-rdf` starts again (the build named a main class that did not exist). `onto-qa`'s Windows start script no longer exceeds the command-line limit.
- Both CLIs write stdout and stderr as UTF-8, and write output files atomically.
- `rdf-core`:
  - The `GRAPH` rewrite for default-graph-only datasets handles `GRAPH` directly after `}`, leaves `GRAPH` inside `SERVICE` alone, and its tokenizer no longer misses `GRAPH`/`FROM` after numbers, booleans or codepoint escapes.
  - Redirect `Location` values with an empty base path, spaces, `|` or non-ASCII characters resolve correctly.
  - `modificationStamp` reads are consistent between graph kinds.
- `rdf-jena`: a cancelled inference step now discards the shared view (the check was inverted); idle checks no longer pile up in the timer queue; inference models are cached per write transaction; skolem graph names need no lookup table.
- `rdf-rdf4j`: quoted triples with very large literals can be read (hash-based reifier ids); a reifier blank node used as an object round-trips; fewer full scans for `rdf:reifies` lookups; engine assertion errors surface as `RdfQueryException`.
- Reasoners: a failed thread start no longer leaks a concurrency permit.
- `rdf-sparql`: the header wait no longer relies on the JDK request timer (which covers the body from JDK 26); one header budget across redirects; `ORDER BY` with nested comparisons renders valid SPARQL; `(1AS ?x)` is tokenized correctly; result rows are decoded in one pass.
- `rdf-shacl`: `sh:targetNode` expressions in the `sparql:` namespace are recognised; failing reifiers are reported one result each, naming the reifier; reifier constraints on complex paths are reported as unsupported; undefined-recursion results carry `ksh:resultStatus ksh:UndefinedRecursion` in RDF reports; the DSL can express property paths.
- `kastor-gen`:
  - RDF4J and Jena validation share a cache that never holds its lock while reading the graph (it could deadlock with a repository transaction), matches graph handles by equality, keeps 16 graphs by default (`kastor.validation.{rdf4j,jena}.maxCachedGraphs`) and never evicts or waits on a graph in use.
  - Generated interfaces below a deactivated parent shape compile; `sh:in` compares full RDF terms (language tags and datatypes); the factory registry no longer pins class loaders.
- `onto-quality`: `--debug` prints the cause of a failed LLM request; LLM error text and prompt fields are capped; labels are tokenised per batch.
- Tests: two tests that never ran (their bodies returned a value) run now.

### Fixed (round five)

#### Breaking changes

- **`rdf-core` (URL loading):** redirects are followed by Kastor, not the JDK: at most 10 hops sharing one deadline, same scheme or `http`→`https` only (previously the JDK refused `http`→`https`). The deadline now also covers DNS lookup, connect and TLS. Timeouts caused by the deadline raise `RdfLoadTimeoutException`.
- **Initial bindings:** Jena now rejects the same queries RDF4J does (`IllegalArgumentException`): a bound variable assigned by `BIND`, `VALUES` or `AS`, one local to a sub-select that does not project it, and non-SELECT queries.
- **Reasoners:** Jena and RDF4J no longer report inferred triples made only of `rdf:`, `rdfs:`, `owl:` and `xsd:` terms (such as `xsd:integer a rdfs:Class`) unless `includeAxiomaticTriples = true`.
- **`rdf-shacl`:** in `sh:pattern`, `$` follows XPath: it matches only at the end of the value, or before a line feed with the `m` flag (so `"123\n"` no longer matches `^\d+$`).
- **`kastor-gen`:**
  - A different factory class registered for the same type from another class loader throws `IllegalStateException`.
  - `@Rdf` members typed `Set`, `Collection`, `Map`, arrays or `Sequence` fail generation with a KSP error.
  - `sh:minLength`/`sh:maxLength` count code points, not UTF-16 units, and `$` in `sh:pattern` follows XPath.
  - Nested `@Rdf` interfaces generate `Outer_InnerWrapper`.
- **`onto-quality`:**
  - The published OQuaRE formulas are emitted as `kmetrics:numberOfChildrenOquare`, `couplingBetweenObjectsOquare` and `tanglednessOquare`. The 0.2.x IRIs are deprecated and no longer emitted, so an IRI never silently changes meaning.
  - `--explain-dry-run` without `--explain` is a usage error (exit 4).
  - Finding refs and JSON `focusNode` for blank nodes are structural keys, stable across parses.
- **`rdf-cli`:** exit codes are 0 ok, 1 usage or input error, 2 diff mismatch, 3 runtime error. Extra arguments are rejected.

#### Added

- CycloneDX SBOMs (`-cyclonedx.json`, `-cyclonedx.xml`) are published for every module, and releases carry a build provenance attestation.
- `scripts/configure-github-release.sh` also turns on vulnerability alerts, Dependabot security updates, secret scanning with push protection and private vulnerability reporting (opt out with `--no-security-features`).
- The POM lists `developerConnection`, issue management and the developer URL.
- A 0.x compatibility policy in `docs/reference/release-contract.md`, linked from this file's header.
- Jena inference views have a configurable idle timeout (`viewIdleTimeoutMillis`, default 1 s).

#### Fixed

- `rdf-core`: URL loading uses at most 32 daemon helper threads and always disconnects; the eager base-IRI fallback no longer keeps a test-only counter.
- `rdf-shacl`: refinement of recursive components with negative dependencies is incremental (near-linear instead of quadratic).
- `rdf-jena`: `close()` on an inference repository no longer fails with `NoSuchElementException` when an idle inference view retires itself while `close()` collects the open views.
- `rdf-jena` / `rdf-rdf4j`: initial bindings for blank nodes, directional literals and triple terms follow the shared rewrite on RDF4J; reasoner permits are released only after an abandoned worker has cleaned up; closing a Jena repository ends its inference-view workers.
- `kastor-gen`: every `@Rdf` wrapper reader follows `MaterializationPolicy`; named-graph views of memory repositories carry modification stamps, so RDF4J validation skips digests for them.
- `onto-quality`: `--debug` prints the stack trace of a failed explanation; LLM prerequisites are checked before any model is loaded; `--explain-dry-run` needs neither the opt-in nor an API key.
- `rdf-cli`: runtime errors print one line, and Jena warnings reach stderr.
- README samples at the start of a section import everything they use, and CI checks them.
- Security: Jackson is 2.22.3 (GHSA-cxp5-3px4-pw24, GHSA-wv8q-qhhj-9h54), and the Dokka tool classpath uses FreeMarker 2.3.35 (GHSA-27j2-h3m2-8237; build-time only, not published).
- Published metadata: `rdf-rdf4j` declared `at.yawk.lz4:lz4-java` and `kastor-gen-gradle-plugin` declared `kotlin-stdlib` without a version (the version came from the unpublished build platform), so neither resolved outside this build. Both now carry versions, and the staged-publication gate rejects any versionless dependency in a POM or Gradle module file.

### Fixed (round four)

#### Breaking changes

- **`rdf-core`:**
  - Valid blank node ids that start with `ux_` are written with one extra `_` (`ux_x` → `ux__x`), so labels are injective again. Such labels grow by one character per parse/serialize round trip; other valid labels are unchanged.
  - Graph isomorphism limits throw the new `GraphIsomorphismLimitException` (a subclass of `IllegalStateException`) with a `reason`.
  - A dataset whose only default graph is the store's own default graph rejects `GRAPH` usage it cannot analyse with `IllegalArgumentException`, instead of copying the store.
- **`rdf-sparql` (endpoint):**
  - `SparqlEndpointConfig` has a new `maxResultRowChars` field (default 16 Mi chars); code compiled against the old constructor or `copy` must be recompiled.
  - Redirects from `https` to `http` are always refused.
  - SELECT/ASK responses whose `Content-Type` is not JSON (or `text/plain` for ASK) raise `RdfQueryException`.
  - Endpoint URLs with a `#fragment` are rejected when the config is built.
- **`rdf-shacl`:**
  - Results for undecidable recursion keep the severity and component of their constraint (previously always `sh:Warning`) and are marked with `isUndefinedRecursion`. They block conformance whenever a failure of that constraint would.
  - `[ ex:fn ( … ) ]` is treated as a node expression only when `ex:fn` is a declared SHACL function or in the `shnex:` namespace.
- **`rdf-jena`:** blank-node graph names in TriG/N-Quads are skolemized to `urn:kastor:skolem:<uuid>` graph IRIs on every load path (previously they crashed some paths and were dropped on others).
- **`rdf-rdf4j`:** quoted-triple nesting deeper than 64 levels, or reifier ids longer than 1 MiB, fail strict reads and are skipped by lenient reads.
- **`kastor-gen`:**
  - Generated wrappers capture the ill-typed-value policy when they are created (`MaterializationPolicy.lazyWithCurrentPolicy`), so `withIllTypedValues` applies to properties read after the block.
  - Generated validation applies `sh:pattern`, `sh:minLength` and `sh:maxLength` to IRIs, reports blank nodes, compares `sh:in` as RDF terms, and DSL builders report values that cannot be compared with numeric bounds.

#### Fixed

- `rdf-core`:
  - `GRAPH` queries on a dataset with only the store's default graph run in place on the source store (the patterns are rewritten to match nothing) instead of copying the whole store into memory.
  - URL loading no longer allocates a buffer per read.
  - New optional `VersionedRdfGraph.modificationStamp`, implemented by in-memory graphs.
- `rdf-sparql`:
  - `streamingRequestTimeout` also bounds the wait for response headers.
  - A single oversized result value or row is capped (`maxResultRowChars`).
  - `SELECT*WHERE{` and `DISTINCT*{` in sub-selects are recognised when applying initial bindings.
  - `SparqlGraph.size()` reports out-of-range counts as `RdfQueryException`.
  - A warning is logged when a followed cross-origin redirect drops custom headers or credentials.
- `rdf-shacl`:
  - `sh:reifierShape` no longer requires a reifier unless `sh:reificationRequired true` is set.
  - The recursion solver recovers from reads it did not record instead of failing an internal check.
- `rdf-jena`:
  - Inference views stream results in chunks instead of draining every match under a lock; readers take turns, query timeouts and interrupts stop the reasoner's store reads, and named graphs are prepared only when queried.
  - Dataset loads buffer at most 10,000 triples across all graphs.
- `rdf-rdf4j`:
  - An explicit `rdf:reifies` triple survives removal of the annotations that implied it, and is not brought back after it was removed.
  - SPARQL updates force a quoted-subject rescan only when they can create quoted subjects, and the scan result is cached inside a transaction.
  - `size()` uses the store's count for lenient repositories created by a factory, until a SPARQL update runs.
  - RDFS inference commits run under a deadline and a concurrency cap, like the Jena and HermiT reasoners.
- `kastor-gen`:
  - RDF4J validation checks a graph's modification stamp before hashing its content, and caches up to 4 graphs with a lock each, so validating different graphs no longer serialises and repeated validation of an unchanged graph is cheap.
  - Deactivated shapes no longer contribute constraints when merged with active ones or inherited.
  - The Gradle plugin's file-replacement strategy is kept out of the configuration cache.

### Fixed (round three)

#### Breaking changes

- **`rdf-core`:**
  - A saturated `parseFromUrlAsync` executor now returns a failed future (`RejectedExecutionException`) instead of running the load on the caller's thread.
  - Graph isomorphism has a 60-second default time limit again. Pass `timeout = null` for no limit.
  - `Rdf.memory()` skips providers whose `memory` variant declares no SPARQL support.
  - `BlankNode.toString()` writes invalid ids as `ux_` followed by 4 hex digits per UTF-16 unit; valid labels are unchanged.
- **`rdf-sparql` (endpoint):**
  - An explicit per-call `timeout` now bounds the whole call (headers, body and row consumption).
  - When `requestTimeout` is null, `readTimeout` bounds the wait for response headers.
  - HTTP clients are shared across repositories, so close repositories when done.
- **`rdf-sparql-lang`:** these now throw instead of rendering invalid SPARQL:
  - `SelectQueryAst` with a negative LIMIT/OFFSET, `*` mixed with other projection items, or `*`/an empty projection together with GROUP BY or HAVING;
  - `ValuesPatternAst` rows whose length differs from the variable count;
  - an `AggregateExpressionAst` with a null `expression` other than COUNT, or a `separator` other than GROUP_CONCAT;
  - `using`/`usingNamed`/`with` on update operations other than DELETE/INSERT;
  - CLEAR/DROP with both a graph and a non-DEFAULT scope.

  Source-level changes: `ValuesPatternAst.values` is now `List<List<RdfTerm?>>`, and COPY/MOVE/ADD `source`/`destination` are `Iri?` (binary bridges to the 0.2.1 signatures are kept).
- **Build and release:**
  - `publish.yml` signs and uploads the exact artifacts staged by the release-readiness steps in the same run, and refuses to upload while a previous deployment for the tag is still live.
  - `scripts/configure-github-release.sh` requires `dependency-review` only when the Dependency graph is enabled, and gives admins bypass on `main` by default.

#### Fixed

- `rdf-core`:
  - Graph isomorphism on star-shaped graphs is near-linear; stars with 50,000 identical or distinguishable children now match quickly.
  - Dataset queries using `GRAPH` no longer see the source repository's named graphs.
  - Blank node labels are injective for lone surrogates and no longer grow on round trips.
  - URL loading enforces its total deadline across connect, headers and body.
  - Added `Rdf.parse(String, String, String?)`.
  - Providers without base-IRI streaming log a one-time warning instead of silently parsing eagerly.
- `rdf-sparql`:
  - `COUNT(*)` is no longer taken for `SELECT *` when applying initial bindings.
  - Bound projected variables are always rewritten, including those exposed through UNION/OPTIONAL sub-selects.
  - `\uXXXX` escapes and `\#` in prefixed names are tokenized correctly.
  - `addTriples`/`removeTriples` validate every batch before sending, and report partial progress on server failure.
  - Stream deadlines are tracked without a global scheduler.
  - Service descriptions use the core blank-node label encoding.
- CI:
  - The advisory `buildHealth` step reports failures as warnings and job-summary entries.
  - New checks keep the `kotlin-metadata-jvm` pin in step with the Kotlin version and README snippets in step with their imports.
  - `dependency-review` skips GitHub's review when the Dependency graph is unavailable.
  - GitHub Actions are upgraded (pinned by SHA), and the JMH plugin is 0.7.3.

#### Added

- `rdf-sparql-contract`: `com.geoknoesis.kastor.rdf.sparql.internal.SparqlInitialBindings`, shared Jena-style initial-binding substitution (non-API).
- `scripts/check-build-pins.py`, `scripts/check-readme-imports.py`, `scripts/regenerate-verification-metadata.sh`.

#### Ontology quality (`onto-quality-*`)

- **Breaking:**
  - The default base IRI for CLI input is `urn:onto-qa:input/<file name>` instead of the file URI, so finding IRIs and `findingRef` values no longer depend on the checkout location. Use `--base-iri` to override.
  - NOCOnto, CBOOnto and TMOnto now follow the published OQuaRE definitions (Duque-Ramos et al., 2016); their values and scores change. The previous formulas remain available as clearly labelled Kastor-adapted metrics (`owl.kastorAdapted` in JSON, `kastor-m:KastorAdaptedScoring` in Turtle).
  - Exit codes: a directory argument and an unavailable HermiT reasoner are usage errors (4). `benchmarks/shacl/era-cli` follows the 0/2/4/5 convention.
- **Fixed:**
  - CLI warnings are visible: user-facing warnings print sanitised on stderr, and the CLI ships an SLF4J binding (WARN, stderr).
  - `--explain` without the LLM environment flag warns, and fails with exit 3 under `--fail-on-explain-error`.
  - LLM circuit breaker: exhausted retries count toward the breaker, `insufficient_quota` and TLS/certificate errors are not retried, and HTTP status codes are read from more message formats.
  - Output sanitising: stderr messages are sanitised, Markdown escapes `@` to prevent email autolinks, and bidi controls are shown as visible escapes.
  - Similarity-limit errors say which limit was reached and suggest the matching option.
  - Cycle participants no longer rank as highly as roots in importance.
  - VoID `distinctObjectCount` counts RDF 1.2 triple terms.
  - OWL Micro and OWL RL profiles are distinguished by tests.
- **Added:** `--base-iri`, `--similarity-max-pairs`, `--debug` accepted after the subcommand, `OutputSanitizer`, `KastorAdaptedMetrics`, `SimilaritySearchBudgetExceededException.limit`.

#### SHACL (`rdf-shacl-validation`, `rdf-shacl-dsl`)

- **Breaking:**
  - Recursive shapes that depend on themselves only through monotone operators (`sh:node`, `sh:and`, `sh:property`, `sh:or`, `sh:someValue`, `sh:qualifiedMinCount`) now conform under a greatest fixpoint. Only cycles through `sh:not`, `sh:xone`, `sh:qualifiedMaxCount` or disjoint qualified siblings are undefined.
  - A `sh:targetWhere` that cannot be decided now produces a blocking `sh:Warning` result (or throws in strict mode) instead of an informational warning.
  - `ValidationConfig` gained `conformanceDisallows: Set<Iri>?`. This is source-compatible, but the constructor and `copy` have new binary signatures.
  - Deprecated DSL digit setters (`totalDigits`, `fractionDigits`) throw `UnsupportedOperationException` instead of doing nothing.
- **Fixed:**
  - Conformance uses three-valued logic, so results no longer depend on operand or constraint order.
  - Definite violations are kept when other values are undefined, and qualified counts use lower and upper bounds.
  - Dependencies for the recursion solver are recorded during evaluation; an unrecorded read restarts the solve instead of defaulting to "conforms".
  - Unsupported-feature detection only inspects nodes reachable from shapes, so `validate(g, g)` with blank-node targets no longer fails.
  - SHACL-SPARQL runs in place only when the dataset lists no named graphs; otherwise it uses a copy.
  - Fewer re-evaluations for recursive shapes, structured memo keys, and `sh:targetWhere` skips candidates excluded by `sh:class`, `sh:nodeKind` or `sh:datatype`.
  - `sh:lessThan` / `sh:lessThanOrEquals` sort values once when they are totally ordered.
  - The W3C harness requires the expected failure category for known deviations and `sht:Failure` cases, uses the engine's conformance for `conformanceDisallows` cases, and enforces required suites for manifest overrides.
- **Added:** `UnsupportedShaclFeatureException` (with `features`), the `UnsupportedShaclFeature` enum, `SparqlPreBindingRestrictionException`, and JMH workloads for monotone recursion and `sh:targetWhere`.

#### Code generator (`kastor-gen-*`)

- **Breaking:**
  - Processor model: `ShaclProperty` / `PropertyConstraints` numeric bounds are `BigDecimal` instead of `Double`.
  - Processor model additions:
    - `severity`, `message` and `deactivated` on `ShaclProperty`
    - `deactivated` on `ShaclShape`
    - `enumKind` and `typePackage` on `PropertyModel`
    - `PropertyType.TERM`
    - `RdfEnumKind`
  - Generated code: `sh:BlankNodeOrIRI` / `sh:BlankNode` members are typed `RdfResource` instead of `String`, so blank nodes are no longer dropped.
  - Generated readers throw `MaterializationException` by default for values of an unexpected term kind.
  - Generated EXTERNAL-mode validators are shared across wrapper types (`SharedValidators`; close with `close(type)` / `closeAll()`).
  - `NestedMode.IRI_ONLY` combined with `dataClassImplementsInterface = true` is rejected when a shape has object members, naming those members.
  - Deprecated (WARNING) in favour of `rdfLiteral` / `rdfLiteralOrNull` / `rdfLiterals`, because they silently drop ill-typed values:
    - `rdfString`, `rdfInt`, `rdfDouble`, `rdfBoolean`
    - their `OrNull` and list variants
- **Fixed:**
  - The RDF4J validation adapter reloads when content changes (order-independent SHA-256 triple digest, so hash collisions can no longer hide changes), and reloads are atomic.
  - Cardinality checks count values of every term kind, so literal `sh:in` enums no longer fail `sh:minCount` or miss `sh:maxCount`.
  - Hand-written `@Rdf` interfaces support these member types, read through the policy-aware decoders:
    - `Long`, `Float`, `BigInteger`, `BigDecimal`, `LocalDate`, `LangString`
    - Kotlin and generated `sh:in` enums
    - `Iri` and `RdfResource`
  - Missing required values on hand-written `@Rdf` interfaces throw `MaterializationException`.
  - Numeric bounds are compared exactly in wrapper validation, DSL setters and DSL `validate()`.
  - `sh:pattern` translation follows XPath:
    - flag `x` strips whitespace itself;
    - `\d`, `\w` and `\s` follow XPath definitions;
    - `q` ignores `m`/`s`/`x`;
    - character-class subtraction inside negated classes has the correct precedence.
  - Embedded validation honours `sh:severity`, `sh:message` and `sh:deactivated`.
  - The Gradle plugin retries locked file deletes and moves with backoff, keeps the manifest consistent until every move succeeds, handles cross-drive moves, and explains how to recover on failure.
  - Factory registration from a different class loader replaces the stale factory instead of failing class initialisation.
  - Generated DSL enum types are package-qualified correctly for packages with upper-case segments.
  - The runtime loads without SLF4J on the class path (loggers initialise lazily).
- **Added:**
  - `MaterializationPolicy.withIllTypedValues(handling) { … }` (thread-local override)
  - `MaterializationPolicy.unexpectedTerm`
  - `KastorGraphOps.getIriValues` / `getResourceValues`
  - `SharedValidators`

#### Providers and reasoning (`rdf-jena`, `rdf-rdf4j`, `rdf-*-reasoning`, `rdf-reasoning-hermit`)

- **Breaking:**
  - Graph reads on wrapped stores are strict by default. `JenaBridge.fromJenaModel` / `fromJenaGraph` and `Rdf4jRepository` throw `IllegalArgumentException` on statements Kastor cannot represent (e.g. a malformed language tag) unless lenient reads are opted into.
  - RDF4J reifier blank nodes use a reversible, checksummed id format: `kastor-star-<base64url(encoded triple)>-<8 hex digits of its SHA-256>`, so the id encodes its quoted triple. Ids with the `kastor-star-` prefix that do not decode and match the checksum are ordinary blank nodes.
  - `Rdf4jRepository.withSelectRows(query, bindings, timeout, consume)` now applies IRI and literal bindings by syntactic substitution shared with the Jena provider and the SPARQL endpoint adapter (`SparqlInitialBindings`), so results match Jena. Queries that assign a bound variable (`BIND ... AS`, `(expr AS ?v)`, `VALUES`), or use it locally inside a sub-select that does not project it, now throw `IllegalArgumentException`. Blank-node and triple-term bindings still use RDF4J's native binding.
  - Deprecated (WARNING): `rdfTripleFromRdf4j`, in favour of `rdfTriplesFromRdf4j`.
- **Fixed:**
  - RDF4J `NativeStore`: `hasTriple`, `find` and `remove` match language tags case-insensitively even when the value-id cache misses.
  - RDF4J `size()` uses the store's own count when quoted-triple subjects cannot exist or are tracked as absent. Otherwise it counts in one pass without materialising. Reifier lookups use store indexes instead of scans.
  - Writing the reified view back into an RDF-star store stores the RDF-star form again, so round trips add no duplicate statements.
  - Jena inference repositories no longer copy the RDFS closure onto the heap. A lazy inference graph is prepared once per graph and snapshot, and readers share it under a per-graph lock. Consumers never run under the lock.
  - Jena TDB2 inference views are keyed by the transaction's data version, so commits through another `JenaRepository` or TDB2 client on the same location invalidate them.
  - Abandoned Jena `openTripleStream` streams are closed by a `Cleaner`, which stops the parser thread.
  - Jena `parseDataset` streams into other transactional repositories in bounded batches.
  - Jena and RDF4J reasoners drop only the axiomatic triples, meaning the closure of the empty graph computed once per rule set. Real inferences about vocabulary terms, such as `rdfs:seeAlso rdfs:subPropertyOf ex:link`, are kept.
  - Jena rule preparation (`prepare()`) is bounded by the call's deadline. Abandoned preparations are capped, and callers that hit the cap get a "too many rule preparations in progress" error. The materialization threshold is checked right after preparation.
  - The RDF4J reasoner counts inferred statements against the threshold while reading them, and keeps `rdf:reifies` triples.
  - HermiT: OWL API loading and engine creation run together on the loader thread, bounded by the deadline. The watchdog starts before the engine exists and interrupts it as soon as it is created. In-flight loads, abandoned ones included, are capped at `MAX_IN_FLIGHT_LOADS`, and a call that cannot start a load before its deadline fails with "too many HermiT loads in progress".
  - Initial bindings applied by substitution (`SparqlInitialBindings`, used by the SPARQL endpoint adapter and now RDF4J) rewrite `BOUND(?v)` of a bound variable to `(true)` instead of the illegal `BOUND(<constant>)`, matching Jena.
  - The RDF4J and memory SHACL validators honour `ValidationConfig.conformanceDisallows` like the native engine (default: every severity except `sh:Debug` / `sh:Trace` makes the report non-conforming).
  - RDF 1.2 conformance harness:
    - Allowlist signatures keep the throwing frame for JDK exceptions.
    - `EVAL-MISMATCH` signatures include a fingerprint of the expected-vs-actual difference, with blank nodes anonymised.
    - The reference side keeps language tags exactly as written. Jena always rewrites tags such as `en-us` to `en-US`, so `lantag_with_subtag` (Turtle, TriG) is allowlisted as an upstream limitation.
- **Added:**
  - `rdfTriplesFromRdf4j(Statement): List<RdfTriple>` (full RDF 1.2 form, including `rdf:reifies` triples).
  - `Rdf4jRepository(Repository, Boolean, Boolean)` (`inference`, `lenientRead`) and the RDF4J provider option `lenientRead`.
  - `JenaBridge.fromJenaGraph(graph, strictRead)`.

### Fixed (re-audit)

#### Security

- `rdf-sparql`: redirects are handled manually.
  - 307/308 keep method and body; 301/302/303 are followed only for GET; a redirected POST is an error.
  - Cross-origin redirects are refused unless `followCrossOriginRedirects` is set, and custom headers and credentials are stripped when followed.
  - Reserved headers such as `Host` and `Content-Length` are rejected.
- `rdf-sparql-lang`: a `u`/`U` after a backslash in a literal is sent as `u`/`U`, so SPARQL 1.1 codepoint-escape pre-passes cannot alter literal text.
- `onto-quality`: ontology-derived text in Markdown reports is escaped, and control characters in text output appear as visible `\uXXXX`.

#### Breaking changes

- **`rdf-core`:**
  - `LangString.lang` keeps the tag as given; use `normalizedLang` for the lower-case form. Equality and hashing still ignore tag case.
  - A `Dataset` rejects queries that declare their own `FROM` / `FROM NAMED`.
- **`rdf-sparql-lang`:**
  - `ClearOperationAst` / `DropOperationAst` take a `GraphScope`, and COPY/MOVE/ADD source and destination are nullable (`null` = `DEFAULT`).
  - Invalid projections and blank-node label reuse across patterns are rejected.
  - `union {}` is deprecated; use `union({..},{..})` / `unionOf { branch {} }`.
- **`rdf-sparql`:**
  - The transport is `java.net.http.HttpClient`.
  - For streamed rows, `requestTimeout` covers only the wait for response headers; `streamingRequestTimeout` bounds the whole stream.
  - Non-standard service-description terms moved to `https://kastor.geoknoesis.com/ns/sparql#`.
- **`rdf-shacl-validation`:**
  - Unsupported SHACL features fail with an unsupported-feature error by default (`ValidationConfig.unsupportedFeatures`). This covers SPARQL constraint components, `sh:expression`, `sh:values` and SPARQL expressions used as targets.
  - `sh:uniqueValuesFor` reports one result per duplicate target.
- **`rdf-shacl-dsl`:** `totalDigits`, `fractionDigits`, `targetWhereSelect` and `targetWhereExpr` are deprecated at `ERROR` level.
- **`onto-quality-cli`:**
  - Exit codes are distinct: 0 ok, 1 findings, 2 parse error, 3 explanation failure, 4 usage/configuration error, 5 runtime error.
  - `--reasoner owl-micro` / `OntoQualityReasoningProfile.OWL_MICRO` now run Jena's OWL Micro rule reasoner (`ReasonerType.OWL_MICRO`) instead of the OWL rule reasoner; use `owl-rl` / `OWL_RL` for the previous behaviour.
  - NOCOnto, CBOOnto, DIT/LCOMOnto (paths now measured from `owl:Thing`) and TMOnto banding values change.

#### Fixed

- `rdf-core`:
  - File and URL parsing pass a base IRI, so relative IRIs resolve.
  - Isomorphism treats equal literals as equal (`TrueLiteral` vs `"true"^^xsd:boolean`, and tags differing only in case) and scales its work budget with graph size.
  - URL loading checks HTTP status, sends `Accept`, and applies a total timeout.
  - Memory rollback runs every undo action, and empty created graphs are listed.
  - Dataset parse failures no longer leak repositories.
  - The IRI scanner follows RFC 3987 `ucschar`.
  - `Rdf.memory()` honours provider priority.
- `rdf-sparql`:
  - Bound `withSelectRows` substitutes values Jena-style instead of appending `VALUES`, so aggregates, FILTER and sub-selects return correct results.
  - Triples connected through blank nodes are never split across batches.
  - Long GET URLs fall back to POST.
  - A stalled read is interrupted promptly, and UPDATE requests are never re-sent.
- `rdf-sparql-lang`: MINUS with a non-empty left side renders `{ left MINUS { right } }`.
- `rdf-shacl-validation`:
  - Recursive shapes are evaluated without a stack-depth limit (10,000-node chains validate).
  - Recursion through negation reports a warning instead of assuming conformance.
  - Property shapes with targets no longer apply their child shapes twice.
  - Closed shapes allow the paths of deactivated property shapes.
  - Paths use sets, respect the deadline and are capped (`maxPathValueNodes`).
  - `sh:targetWhere` also considers object nodes.
  - SPARQL pre-binding is provider-independent.
  - Language tags compare case-insensitively, and `"24:00:00"^^xsd:time` equals `00:00:00`.
  - More XSD lexical-form checks.
- `onto-quality`:
  - The CLI parses with the file URI as base IRI.
  - LLM calls are retried only on timeouts, 408/429/5xx and connection errors, with a total-duration bound and a circuit breaker.
  - Similarity limits scale with entity count.
  - A corrupted cached model is downloaded again once.
- CI: pull requests run the pinned W3C SHACL 1.2 suite (`w3cConformanceTest`) and execute every SHACL benchmark workload. The weekly Conformance workflow no longer tracks the unpinned upstream branch.

#### Added

- `rdf-core`:
  - `LangString.normalizedLang`
  - `baseIri` parse overloads and isomorphism limit overloads
  - `RdfHttpStatusException`, `RdfLoadTimeoutException`, `UrlLoadOptions.totalTimeoutMillis`
- `rdf-sparql` config options: `streamingRequestTimeout`, `maxGetUrlLength`, `maxBlankNodeComponentTriples`, `followCrossOriginRedirects`, `maxRedirects`.
- `rdf-shacl-validation`: `UnsupportedFeatureHandling`, `ValidationConfig.maxPathValueNodes`, and the `w3cConformanceTest` Gradle task.
- `onto-quality-cli` options: `--debug`, `--llm-max-duration`, `--similarity-max-work`, `--similarity-timeout`, `--similarity-mode exact|approximate`.
- Release tooling:
  - `scripts/configure-github-release.sh` applies the release environment, rulesets and Pages settings (dry run by default).
  - `publish.yml` polls Maven Central validation.

#### Code generator (`kastor-gen-*`)

- **Breaking:**
  - Ill-typed literal values now throw during materialisation by default. Use `MaterializationPolicy` with `IllTypedValueHandling` to skip them with a warning instead.
  - `OntoMapper.register` refuses a different factory for a type that is already registered, unless you pass `replace = true`.
  - `ValidationResult.orThrow()` fails only on `sh:Violation`. Use `orThrow(minimumSeverity)` to fail on warnings or info as well.
  - `xsd:decimal` values with an exponent are rejected.
  - `ValidationContext` now extends `AutoCloseable`, with a no-op default `close()`.
  - Generated embedded validation now enforces `sh:datatype`, `sh:nodeKind` and `sh:class`, and compares numeric bounds exactly.
- **Fixed:**
  - Shape inheritance generates compilable overrides. A restated path keeps the parent's member name and may narrow nullability. Refinements that Kotlin can't express as overrides (such as a list narrowed to a single value) are enforced only in validation. Conflicting parent member types fail at generation time.
  - A path used by several property shapes in one shape produces one member everywhere.
  - IRIs containing `%` no longer break the KSP `@Rdf` wrapper path, and missing values are never replaced by invented defaults.
  - `sh:pattern` XPath constructs (`\i`, `\c`, class subtraction, `\p{Is…}`) are translated. A still-invalid pattern fails generation. Regexes are compiled lazily, so a bad pattern can no longer break class loading.
  - KSP no longer reprocesses symbols it has already generated (no `FileAlreadyExistsException`). Relative `kastor.gen.resources` entries resolve against `kastor.gen.projectDir`.
  - Colliding `sh:in` enum constants get deterministic suffixes.
  - The RDF4J adapter reuses one repository, reloads only when the graph changes, and validates only the shapes targeting the focus node.
  - The Gradle plugin validates the whole output manifest before deleting anything, and stages new files before replacing old ones.
  - Projects with ontologies but without the Kotlin JVM or multiplatform plugin fail with a clear message.
  - Multiplatform projects wire the main compilation of every JVM target.
  - The JSON-LD context file is optional.
  - Generated DSL enum types are package-qualified.
  - XSD integer/decimal parsing follows the lexical rules, and dates with years above 9999 round-trip.
- **Added:** `MaterializationPolicy`, `IllTypedValueHandling`, `register(type, replace, factory)`, `orThrow(ShaclSeverity)`, and the KSP options `kastor.gen.projectDir` and `kastor.gen.resources.tracked`.

#### Providers and reasoning (`rdf-jena`, `rdf-rdf4j`, reasoning, testkit, CLI, conformance)

- **Breaking:**
  - `rdf-jena-reasoning` and `rdf-rdf4j-reasoning` now honour `ReasonerConfig`: Jena runs exactly the selected RDFS rules for a rule subset and rejects rule selections for its OWL reasoners, RDF4J rejects rule subsets its inferencer cannot apply, and both enforce `timeout` and `materializationThreshold`. Axiomatic `rdf:`/`rdfs:`/`owl:`/`xsd:` vocabulary triples are dropped from the inferred triples by default; set `parameters["includeAxiomaticTriples"] = true` to keep them.
  - RDF4J NativeStore variants no longer advertise triple-term / RDF-star support, and repositories report the capabilities of the variant they were created as.
  - `JenaBridge` throws `RdfFormatException.UnsupportedFormat` for unsupported formats instead of `IllegalArgumentException`.
  - Graphs wrapped with `JenaBridge.fromJenaModel(model)` read leniently: statements Kastor cannot represent are skipped with one warning. Use `fromJenaModel(model, strictRead = true)` for strict reads. Parsed graphs stay strict.
  - `JenaBridgeDemoKt` is no longer part of the `rdf-jena` artifact; the demo lives in `rdf/examples`.
  - Conformance allowlist rows need a fourth column: a regex for the expected failure signature. A test is skipped only when its failure matches.
- **Fixed:**
  - RDF4J reads map RDF-star quoted-triple subjects to a deterministic reifier blank node plus `rdf:reifies`, for store reads, CONSTRUCT/DESCRIBE, `parseGraph` and streaming parses, so one such statement no longer makes the whole graph unreadable.
  - The Jena inference cache is keyed by the read snapshot, so a reader can no longer cache stale inferences after a concurrent commit, and readers share the materialised closure without a lock.
  - The HermiT deadline is enforced: interrupts are repeated until the reasoner returns, every reasoner call checks the remaining budget, and ontology loading is only awaited until the deadline.
  - Conformance eval expectations are parsed by an independent Jena RIOT oracle and compared with the provider output as datasets, so a provider parser bug cannot cancel out on both sides.
  - RDF4J triple streams: `close()` from another thread wakes a blocked consumer, a `Cleaner` closes abandoned streams so their producer thread exits, and read-ahead is bounded (also for Jena).
  - SPARQL text with RDF 1.2 direction-tagged literals (`"x"@ar--rtl`) on RDF4J fails with an explicit `RdfQueryException`. CONSTRUCT/DESCRIBE failures are wrapped as `RdfQueryException`.
  - Jena graph serialisation supports the advertised TriG and N-Quads formats, `JenaBridge` file, URL and dataset loaders use the strict validating parser, and `parseDataset` streams into a Jena repository in one write transaction.
  - CLI `diff` compares datasets with one isomorphism across all graphs, so blank nodes shared between graphs must correspond.
  - The memory reasoner accepts valid XSD 1.1 lexical forms (`24:00:00`, years beyond 9999, collapsed whitespace).
- **Added:**
  - `ReasonerType.OWL_MICRO` (Jena's OWL Micro rule reasoner; other providers reject it).
  - `RdfDatasetIsomorphism` in `rdf-testkit`.
  - `JenaBridge.fromJenaModel(model, strictRead)`.
  - Jena and RDF4J providers override `openTripleStream(inputStream, format, baseIri)` and `parseStreaming(inputStream, format, baseIri)`, so relative IRIs resolve without materialising the graph.

### Breaking changes (Maven `artifactId`s)

Six artifacts that kept bare Gradle project names in 0.2.x now follow the `rdf-*` scheme used by every other RDF module. Gradle project paths are unchanged:

| Gradle project | Old `artifactId` | New `artifactId` |
|---|---|---|
| `:rdf:sparql-lang` | `sparql-lang` | `rdf-sparql-lang` |
| `:rdf:reasoning` | `reasoning` | `rdf-reasoning` |
| `:rdf:reasoning-hermit` | `reasoning-hermit` | `rdf-reasoning-hermit` |
| `:rdf:jena-reasoning` | `jena-reasoning` | `rdf-jena-reasoning` |
| `:rdf:rdf4j-reasoning` | `rdf4j-reasoning` | `rdf-rdf4j-reasoning` |
| `:rdf:shacl-validation` | `shacl-validation` | `rdf-shacl-validation` |

### Breaking changes (BOM)

- **`kastor-bom` now constrains Kastor modules only.** It no longer imports `jackson-bom`, `netty-bom` or `opentelemetry-bom`, and no longer publishes security version floors (Guava, commons-beanutils, HttpComponents, apache-mime4j, libthrift, jsoup, commons-lang3, lz4-java). Previously every Kastor module forced these onto consumers through its published metadata; for example, Netty 4.1 users were upgraded to 4.2. The build still applies them internally through the non-published `gradle/build-platform`. Declare your own floors if you relied on them ([release contract](docs/reference/release-contract.md)).
- **`kastor-bom` now includes the ontology-quality artifacts:** `onto-quality`, `onto-quality-metrics`, `onto-quality-embed`, `onto-quality-llm-koog`, `onto-quality-cli`. `:bom:verifyBomCoverage` fails the build when a published module is missing.

### Changed (toolchain and build)

- Kotlin 2.3.21 → **2.4.20** and KSP → **2.3.12**. Consumers need a compatible Kotlin compiler.
- Apache Jena 6.1.0 → **6.2.0**.
- Dependency locking for every configuration (`gradle.lockfile`, `settings-gradle.lockfile`) and SHA-256 dependency verification (`gradle/verification-metadata.xml`). `./gradlew resolveAndLockAll --write-locks` refreshes locks.
- Kotlin ABI validation (`checkKotlinAbi`, baselines under `*/api/`) and Dokka HTML documentation jars for published modules.
- The version is defined once in `gradle.properties`; release tags use `vX.Y.Z`.
- Repositories are declared only in `settings.gradle.kts` (`FAIL_ON_PROJECT_REPOS`); `mavenLocal()` was removed from the build.
- Test JVMs are capped (`kastor.test.maxHeap`, default `1g`; `kastor.test.maxParallelForks`, default `1`), and per-module JaCoCo line-coverage floors are enforced by `check`.
- Publishing: `centralBundle` builds a signed Maven Central Portal bundle and refuses unsigned or `-SNAPSHOT` releases. The tag-triggered `publish.yml` uploads it after release readiness passes.
- CI: actions pinned to commit SHAs, least-privilege `permissions`, a macOS job, executed-test floors plus a committed skip allowlist, the pinned conformance corpora fetched by `scripts/fetch-conformance-data.py` (the unused git submodule declaration was removed), and PR dependency audits scoped to newly introduced coordinates.

### Changed

- `rdf:jena`: truly streaming triple parsing via Jena `AsyncParser`.
- `rdf:rdf4j`: thread-safe per-operation connections and streaming serialization.

### Fixed (audit remediation)

#### Code generator (`kastor-gen-*`)

- **Breaking:**
  - `OntoMapper.registry` is private; use `OntoMapper.register` / `unregister` / `isRegistered` / `registeredTypes`. Code generated by earlier versions must be regenerated.
  - Literal type mapping: `xsd:integer` → `BigInteger`, `xsd:decimal` → `BigDecimal`, `xsd:float` → `Float`, `xsd:date` → `LocalDate`, `rdf:langString` → `LangString`; `xsd:dateTime`/`time`/`duration` stay `String`. Writers always emit the declared datatype.
  - `@Rdf.dataClassSuffix` defaults to `"Record"`; an empty suffix is rejected when interfaces are generated too.
  - Gradle plugin: `OntologyConfig` optional settings are nullable and `interfacePackage` is required. The plugin publishes as `kastor-gen-gradle-plugin` (plugin id `com.geoknoesis.kastor.gen` unchanged) and is prepared for the Gradle Plugin Portal.
  - Processor model classes gained fields (`ShaclShape.parentClasses`, `patternFlags`, `PropertyBuilderModel.datatype`/`isIriValued`).
- **Fixed:**
  - `validation-jena` / `validation-rdf4j` were stubs that only checked `foaf:name`; they now run Jena SHACL / RDF4J ShaclSail against a separate shapes graph and map real report entries.
  - Generated code failed to compile for `sh:hasValue`, `sh:pattern`, `sh:in` values containing `"`/`$`/`%`, keyword or capitalised/hyphenated `sh:name`s, `%` or `/*` in descriptions, and `sh:maxCount 0`.
  - A SHACL syntax error no longer silently deletes generated sources: the task fails before touching output. Blank-node shapes are supported and skipped constructs are reported.
  - Name collisions (including case-only file-name collisions) fail with the conflicting IRIs; stale output is removed before writing, so case-only renames survive on Windows/macOS.
  - Cyclic nested `DATA_CLASS` materialisation raises `MaterializationException` instead of overflowing the stack; materialisation errors are no longer swallowed.
  - The vocabulary generator emits full IRIs for out-of-namespace terms, deterministically ordered.
  - KSP resolves ontology resources from the annotated file's source set (`kastor.gen.resources` adds directories); SHACL inheritance becomes superinterfaces.
- **Added:** `XsdLiterals` runtime helpers, `GenerationNames`, shapes-taking validation adapter constructors and `fromTurtle`; the processor tests compile and run generated code.

#### Cross-module additions

- `rdf-core`: streaming `addTriples`/`removeTriples` overloads for `Sequence`/`Iterable` (Jena and RDF4J write them in one transaction); `Rdf.parseFromInputStream` streams to the selected provider instead of buffering; `LiteralValidation`; `ProviderCapabilities.supportsBaseDirection`; `SHACL.declare`/`prefixProperty`/`namespaceProperty`.

#### Security

- `rdf-core`: `Rdf.parseFromUrl`, `parseFromUrlAsync` and `parseDatasetFromUrl` load only `http`/`https` URLs by default (other schemes such as `file:` or `jar:` must be allowed through `UrlLoadOptions.allowedSchemes`) and cap response bodies at 64 MiB (`UrlLoadOptions.maxBytes`), failing with `RdfInputTooLargeException`.
- `rdf-sparql-lang`: literals are always escaped when rendered (query injection fix). Variable names, aliases, prefixes, function names and `VERSION` values are validated against the SPARQL grammar.
- `rdf-sparql`: only `http`/`https` endpoint URLs are accepted, and credentials are never printed by `SparqlEndpointConfig.toString()`.
- `onto-quality-llm-koog`: ontology and finding text is sent to the model as escaped JSON data, and LLM output is Markdown-escaped in reports (no links, images or raw HTML).

#### Breaking changes

- **`rdf-core`:**
  - `Rdf.parseFromUrl*` gained a trailing `options: UrlLoadOptions` parameter (source-compatible, binary-incompatible).
  - `LangString`, `TrueLiteral` and `FalseLiteral` are no longer data classes (`LangString` keeps `copy` and `componentN`).
  - `MemoryGraph`'s lock-sharing constructor is internal.
  - Language tags are validated and normalised to lower case (`normalizeLanguageTag`).
  - Boolean literals preserve their lexical form: only `"true"`/`"false"` map to `TrueLiteral`/`FalseLiteral`; use `Literal.booleanValue()` to interpret `"1"`/`"0"`.
  - Temporal `toLiteral()` always includes seconds (`"10:15:00"`).
  - DSL blank-node labels are opaque (`b_<run>_<n>`) and unique across DSL calls; the DSL `triples` property is read-only.
  - The `memory` provider reports RDF 1.2 with triple terms.
  - Provider selection orders by `RdfProvider.priority` (memory −100, RDF4J 40, Jena 50). An explicit `providerId` whose provider, variant or requirements do not match throws `IllegalArgumentException` instead of falling back.
  - `Vocabularies.getTermsByPrefix` / `getTermsByNamespace` were removed.
  - `MemoryRepository.getGraph` returns a live graph handle.
- **`rdf-sparql-lang` AST:**
  - `AggregateExpressionAst.expression` is nullable (`COUNT(*)`) and gains `separator`.
  - `InsertDataOperationAst` / `DeleteDataOperationAst` gain `graphData`.
  - `ModifyOperationAst` gains `deleteGraphs` / `insertGraphs`.
  - Constructors and `copy` signatures changed.
- **`rdf-sparql-lang` rendered output:**
  - `VERSION "1.2"` is now quoted.
  - Updates are joined with `;` and ordered `WITH … DELETE … INSERT … USING … WHERE`.
  - `HAVING` renders `HAVING (expr)`, UNION renders `{ } UNION { }`, and `minus { }` always renders `MINUS { }`.
  - Property paths are parenthesised by precedence.
  - `FROM` now follows the query form.
  - `quotedTriple` renders the reified triple `<< s p o >>`, and `rdf:reifies` is written as a full IRI.
  - `startsWith`/`endsWith` render `STRSTARTS`/`STRENDS`. The two-argument `hasLang`/`hasLangdir` render `LANGMATCHES(LANG(x), "tag")` / `LANGDIR(x) = "dir"`. `dateTime`/`date`/`time` render XSD casts.
  - Now rejected: `USING`/`WITH` on `INSERT DATA`/`DELETE DATA`/`DELETE WHERE`, `{n,m}` path ranges, negated property sets containing anything other than IRIs or `^IRI`, standalone `<<( )>>` patterns, `GRAPH` inside CONSTRUCT templates, and negative `LIMIT`/`OFFSET`.
  - `random()`, zero-argument `timezone()` and `decodeForUri()` are deprecated with level ERROR.
- **`rdf-shacl-validation`:**
  - `ValidationReport.isValid` now follows `sh:conforms`: it is `false` when any result of severity Violation, Warning, Info or a custom severity exists. Use the new `hasViolations` for the previous severity-filtered check.
  - `ValidationViolation` gains `resultPathNode`, `resultPathTriples`, `resultMessages` and `sourceConstraint`. Its constructor and `copy` are binary-incompatible.
- **`rdf-shacl-dsl`:**
  - `sparqlAsk` is removed (deprecated with level ERROR).
  - Numeric bound properties (`minInclusive`, …) are typed `Number?`.
  - Single-valued setters replace the previous value instead of appending.
  - Block forms `and { }` / `or { }` / `xone { }` create a single list operand; use `andShapes` / `orShapes` / `xoneShapes` for several operands.
- **Providers:** `parseGraph` rejects TriG / N-Quads with `RdfFormatException` (use dataset parsing). With no base IRI, relative IRIs are a parse error in both Jena and RDF4J, and Jena parsing is strict.
- **Reasoning:** the Jena reasoner no longer accepts `ReasonerType.OWL_EL` (it supports `RDFS`, `OWL_RL` and `CUSTOM` only). The RDF4J reasoner supports `RDFS` only.
- **onto-quality:**
  - `ExplainedQualityReport` gains `failures`, and `LlmExplanationConfig` gains `requestTimeout`, `maxRetries` and `retryBackoff` (constructor/`copy` signatures changed).
  - `OnnxEmbeddingModel.fromMiniLm(cacheRoot, maxTokens)` has a new signature.
  - The OQuaRE metric formulas were revised, so metric values change.

#### Fixed

- **rdf-core:**
  - Blank-node label collisions between separate DSL calls.
  - `FROM`/`FROM NAMED` placement when querying datasets, so queries mixing the default graph and named graphs return correct results.
  - A parse fallback that silently produced an empty graph.
  - Orphaned named-graph handles in the memory repository.
  - Literal lexical fidelity.
  - Graph isomorphism on long RDF lists.
  - `equivalentTo` for language-tagged literals.
  - Quadratic CBD closure computation.
- **SPARQL DSL:**
  - `LOAD <src> INTO GRAPH <g>` renders correctly.
  - `graph(g) { }` is supported in `INSERT DATA`, `DELETE DATA` and update templates.
  - `VALUES` rows accept `UNDEF` (`null`).
  - `replaceAll` renders `REPLACE` and is deprecated.
  - `timezone(expr)` renders `TIMEZONE`.
  - The single-argument `hasLang(x)` / `hasLangdir(x)` render SPARQL 1.2 `hasLANG` / `hasLANGDIR`.
- **SPARQL endpoint:**
  - Capabilities truthfully report SPARQL 1.1, no RDF-star and no federation.
  - Connections are reused.
  - `removeTriples` issues one `ASK … VALUES` plus one `DELETE DATA` per batch (non-atomic).
  - Blank nodes are accepted on add: labels are re-issued and blank-node data is never split across batches. Remove/find/has with blank nodes fail with guidance to use `DELETE WHERE`.
  - Exceptions thrown by `withSelectRows` consumers propagate unchanged.
  - The `httpclient5` dependency was removed.
- **SHACL validation:**
  - Property shapes default to `sh:Violation` (no inheritance).
  - Multi-valued parameters produce one constraint each; a repeated single-valued parameter is a compile error.
  - Literals can conform to nested shapes.
  - Deactivated or empty shapes accept every node.
  - Classes that are also shapes act as implicit class targets.
  - Comparisons are datatype-aware (SPARQL operator mapping), and XSD lexical forms are checked.
  - `sh:pattern` supports the `q` and `x` flags and is compiled at shape compile time.
  - Reports carry `sh:message` with language, full result paths, spec-conformant `sh:value`, one `sh:closed` result per triple, and `sh:sourceConstraint`.
- **SHACL-SPARQL:**
  - `sh:prefixes`/`sh:declare` and `$PATH` are supported, and `$this` is pre-bound. (`$currentShape` and `$shapesGraph` were also pre-bound at this point; SHACL 1.2 removed them, see [Changed (SHACL 1.2 SPARQL behaviour)](#changed-shacl-12-sparql-behaviour).)
  - Each solution row produces one result; message templates and `sh:deactivated` are honoured.
  - Queries run over the data graph.
  - Without `rdf-jena` or `rdf-rdf4j` on the runtime classpath, validation fails with a `ShaclValidationException` naming them, and capability flags reflect engine availability.
- **W3C SHACL 1.2 suite:** at this point 154 of the 163 cases of the corpus then pinned passed, with 9 known deviations (4 SPARQL-based constraint components, 2 SHACL 1.2 node expressions, 3 SPARQL node expressions). All of them have since been implemented: every case of the current pinned corpus passes and `W3cKnownDeviations` lists no unsupported feature (see [Added (SHACL 1.2 SPARQL)](#added-shacl-12-sparql)).
- **SHACL DSL:**
  - `and`/`or`/`xone` and `ignoredProperties` emit RDF lists.
  - `prefixes { }` in SPARQL constraints emits `sh:declare [ sh:prefix ; sh:namespace ]`.
  - Blank-node labels are collision-free.
  - `languageDirection` and `totalDigits`/`fractionDigits` are deprecated (warning); the latter are not enforced by the native validator.
- **RDF4J SHACL validator:** validity is taken from `sh:conforms` before the violation cap, and `validateResource` validates the whole graph filtered by focus node.
- **Jena / RDF4J providers:**
  - Literal lexical forms are preserved exactly (`"007"^^xsd:integer`); only the exact `"true"`/`"false"` become boolean singletons.
  - RDF4J 5.3.1 represents `"x"@ar--rtl` as the language tag `ar--rtl`, so SPARQL `LANG()` returns `ar--rtl` there.
  - Jena inference models are cached per graph, and reads on inference repositories are serialized.
  - Batch writes run in one transaction.
- **Reasoning:**
  - Consistency checks are real (Jena `validate()`).
  - The memory reasoner applies RDFS rules 2/3/5/7/9/11 to a fixpoint.
  - The HermiT deadline is enforced by a watchdog `interrupt()`.
- **RDF CLI:** `diff` is dataset-aware for quad formats, and unknown file extensions are an error.
- **onto-quality:**
  - Metrics are computed on the asserted graph even with `--reasoner`.
  - The `OWL_MICRO` profile uses the Jena `OWL_RL` rule reasoner.
  - Revised OQuaRE formulas (RFCOnto, NOC/CBO/RFC, CROnto, TMOnto, RROnto/INROnto, LCOMOnto) are documented in `tools/onto-quality/library/README.md`.
  - `pipeline` writes the intermediate file only with `--keep-intermediate`.
  - Options are validated before the model loads.
  - Embedding tokenization truncates at `maxTokens` with dynamic padding, and blank-node similarity keys are rejected.

#### Added

- `rdf-core`:
  - `UrlLoadOptions` and `RdfInputTooLargeException`.
  - `RdfProvider.priority`, `RdfProvider.supportsInputFormat` and `supportsOutputFormat`.
  - `Literal.booleanValue()` and `normalizeLanguageTag`.
  - `TripleBuilderDsl`, the shared base of `GraphDsl` and `TripleDsl`.
- `rdf-sparql-lang`: `countAll()`, `groupConcat(expr, separator)` and `UNDEF` in `VALUES`.
- `rdf-sparql`:
  - `SparqlEndpointConfig` with custom headers, HTTP Basic auth (also from URL credentials), `GET` / form `POST` queries and a separate update URL.
  - An overall `requestTimeout` (default 5 min).
  - `maxResponseBytes` for buffered calls and an optional `maxStreamedResponseBytes` for `withSelectRows`.
  - `insertBatchSize` (default 5000).
  - Provider options `header.<Name>`, `username`, `password`, `queryMethod`, `updateMethod`, `updateLocation`, `requestTimeoutMillis`, `maxStreamedResponseBytes` and `insertBatchSize`.
- `rdf-shacl-validation`: `ValidationReport.hasViolations`.
- `rdf-shacl-dsl`: `andShapes`, `orShapes` and `xoneShapes`.
- `rdf-jena`: `JenaBridge.copyToJenaModel`. `toJenaModel` on repository graphs now returns a detached copy.
- `rdf-rdf4j`: interop functions `rdfTermFromRdf4j`, `rdf4jValueOf`, `rdf4jResourceOf`, `rdfTripleFromRdf4j` and `rdf4jStatementOf`.
- Reasoning:
  - Deterministic provider selection via `priority()` (memory −100, RDF4J 40, Jena 50, HermiT 100).
  - `ReasonerConfig.forType`.
  - HermiT also serves `OWL_DL`, and HermiT/`OWL_DL` configurations default to `streamingMode = false`.
- onto-quality CLI:
  - Exit codes 0 / 1 (findings or usage error) / 2 (parse error) / 3 (explanation failure with `--fail-on-explain-error`).
  - `--llm-timeout`, `--llm-retries` and `--input-format` (plus extension detection).
  - Bounded `--explain-max` (1–500) and `--explain-batch` (1–100).
  - JSON output via kotlinx.serialization, including `llmExplanationFailures`.
- onto-quality LLM: per-request timeout, bounded retries with backoff, and partial results with per-batch failure records (`ExplainedQualityReport.failures`).
- onto-quality embeddings: `SimilaritySearchBudgetExceededException`.
- RDF 1.2 conformance: Jena 1038 executed / 32 unapproved skipped / 0 failed. RDF4J 1038 executed / 187 skipped (155 allowlisted upstream Rio gaps in `conformance-allowlist.tsv` + 32 unapproved) / 0 failed.

#### Build, CI and documentation

- Build, CI and documentation: README samples now match the current DSL and are compiled via `examples/hello-world`. Install docs require JDK 21, show `0.3.0-SNAPSHOT` and state that artifacts are not yet published.

## [0.2.1] - 2026-06-27

Tagged as `0.2.1` (without the `v` prefix used by other tags).

### Added

- **`kastor-gen`: Write-path support (`generateWriteSupport`).** `@Rdf` now accepts
  `generateWriteSupport = true` alongside `generateDataClass = true`. When enabled, the
  generated factory `object` gains a `toTriples(record, subject): List<RdfTriple>` function
  that serializes a data-class snapshot back to RDF triples — the exact mirror of the `from()`
  read path. Behavior by `nestedMode`: `INTERFACE` extracts the backing node via `RdfBacked`;
  `IRI_ONLY` emits `Iri(string)` directly; `DATA_CLASS` skips nested object properties (no
  subject IRI available) with a comment and a KSP warning. `rdf:type` is always emitted.
  Runtime utilities `MutableRdfGraph.replaceValues(subject, predicate, triples)` and
  `MutableRdfGraph.replaceResource(subject, triples)` provide fine-grained and full-resource
  update helpers for callers integrating `toTriples` output into a live graph.

- **`kastor-gen`: Immutable data-class generation from SHACL shapes.** `@Rdf` accepts
  `generateDataClass = true` alongside the existing `generateInterfaces`/`generateWrappers`
  flags. When enabled, the processor emits an eagerly-loaded Kotlin `data class` (read-model
  snapshot) and a companion factory `object` that registers itself in `OntoMapper`.
  New annotation fields: `dataClassSuffix` (name suffix, e.g. `"Record"` → `PersonRecord`),
  `dataClassImplementsInterface` (structural alignment with the generated interface),
  `nestedMode` (`INTERFACE` | `DATA_CLASS` | `IRI_ONLY`, controls typing of `sh:class`
  object properties inside the data class). The `RdfProjection` marker interface
  distinguishes snapshot instances from live `RdfBacked` wrappers at the type level.
  `OntoMapper` now auto-discovers `*Factory` classes alongside `*Wrapper` classes on first use.

- **`kastor-gen`: SHACL-native enum generation.** `sh:in` value sets produce sealed `Known`/`Unknown` enum types. Wrappers read them via `from()`, the instance DSL has type-safe setters, and data classes support them for reads and writes.
- **`rdf4j-reasoning`:** materializes real RDFS inference.

### Fixed

- **Security:** `rdf-core` IRI validation rejects RFC 3987-illegal characters (an injection vector into serialized output). Residual SPARQL-injection paths were closed in the SPARQL endpoint adapter and the `sparql-lang` renderer, and the HTTP client was hardened.
- `sparql-lang` emits grammar-valid `ORDER BY`. SHACL `sh:select` no longer lets `$this` pre-binding clobber the projection.
- `rdf:jena` preserves language direction and triple terms in SPARQL results. `rdf:rdf4j` scopes graph operations to their context, closes cursors, and deduplicates/rolls back dataset IO.
- `rdf-core`: graph-isomorphism fidelity, datatype handling, thread safety and lazy-sequence lifetime.
- `kastor-gen`: generated `validate()` compiles (keyword escaping, `sh:in` escaping, IRI-typed values). `sh:pattern` uses SPARQL `REGEX` find semantics. Bootstrap-classloader types materialize. The Gradle plugin generates interfaces without validation annotations.

### Changed (build)

- Gradle wrapper upgraded from 8.13 to 9.5.1.
- Apache Jena upgraded from 5.6.0 to 6.1.0. `rdf/providers/jena` promotes `jena-libs`, `jena-arq` and `jena-tdb2` from `implementation` to `api`, so consumers can resolve Jena types without an extra dependency.
- The whole build (toolchain and daemon) runs on **JDK 21** (was 17); JDK auto-download is disabled.
- RDF4J upstream RDF 1.2 gaps are reported as skipped conformance tests instead of failures.

## [0.2.0] - 2026-05-17

### Changed (repository layout)

- Related modules now live under **domain folders** on disk (`rdf/sparql/`, `rdf/providers/`, `rdf/reasoning/`, `rdf/shacl/`, `tools/onto-quality/`, `benchmarks/shacl/`). **Gradle project paths (`:rdf:jena`, …) are unchanged**; root [`settings.gradle.kts`](settings.gradle.kts) sets `projectDir` where needed. See [**Physical repository layout** in the architecture doc](docs/kastor/concepts/architecture.md#physical-repository-layout).
- **Docs alignment:** published **`artifactId`** for **``:rdf:shacl-validation`** is **`shacl-validation`** (README tables that said **`rdf-shacl-validation`** were corrected). SHACL benchmark runners and design docs now reference **`benchmarks/shacl/jmh/…`** on disk; a **duplicate** bench tree that mirrored **`jmh/`** next to it was removed.

### Breaking changes (SPARQL modules)

- **`rdf:core` no longer contains the SPARQL AST/DSL** (`com.geoknoesis.kastor.rdf.sparql`),
  **`ShaclDsl`**, **`Rdf.shacl`**, or **`SelectBuilder.addCommonPrefixes`**.
  Add **`sparql-lang`** (Gradle **`:rdf:sparql-lang`**) when you use **`select {}`**, **`SparqlRenderer`**, flows/helpers under **`sparql`**, or **`addCommonPrefixes`**.
  Add **`shacl-dsl`** (Maven **`rdf-shacl-dsl`**, Gradle **`:rdf:shacl-dsl`**) when you use **`shacl {}`** or **`Rdf.shacl`** — it **`api`**-depends on **`sparql-lang`** for SPARQL-shaped constraints.
  String-marker types (**`SparqlSelectQuery`**, **`UpdateQuery`**, …) remain available transitively via **`rdf-sparql-contract`**
  (**Maven `artifactId`**, Gradle **`:rdf:sparql-contract`**) when you depend on **`rdf-core`**.

### Breaking changes (Maven `artifactId`s)

Published artifacts now use **`artifactId`** names that match the documentation (**`rdf-core`**, **`rdf-jena`**, **`rdf-rdf4j`**, **`rdf-sparql`**, **`rdf-sparql-contract`**, **`rdf-shacl-dsl`**, **`kastor-gen-runtime`**, **`kastor-gen-processor`**, …) instead of bare Gradle **`project.name`** values (**`core`**, **`jena`**, **`runtime`**, …). *(Six modules — `sparql-lang`, `reasoning`, `reasoning-hermit`, `jena-reasoning`, `rdf4j-reasoning`, `shacl-validation` — kept bare names in 0.2.x; they are renamed to `rdf-*` in the next release. See [Unreleased].)* Update Maven POMs or external Gradle builds that pinned the old IDs. **`:rdf:rdf4j`** and **`:rdf:sparql`** now declare **`maven-publish`** so they publish under **`rdf-rdf4j`** and **`rdf-sparql`** respectively.

### Breaking changes (adapter classpath)

- **`rdf:jena` and `rdf:rdf4j` no longer depend on `rdf:reasoning`.** Jena- and
  RDF4J-backed **`RdfReasonerProvider`** implementations (SPI + direct types)
  live in **`jena-reasoning`** and **`rdf4j-reasoning`**. Add those artifacts
  when you use **`JenaReasonerProvider`**, **`Rdf4jReasonerProvider`**, or
  **`ReasonerRegistry`** discovery for those ids—or consume **`kastor-bom`**, which
  pins them alongside the store adapters. See
  [Repository architecture — Dependency profiles](docs/kastor/concepts/architecture.md#dependency-profiles-gradle).

### Breaking changes (RDF 1.2 adoption)

Kastor's data model is now [W3C RDF 1.2](https://www.w3.org/TR/rdf12-concepts/)
end-to-end. RDF 1.2 is *not* fully backwards compatible with the previous RDF-star
based model that 0.1.x exposed.

- **`TripleTerm` is no longer a `RdfResource`.** It now implements `RdfTerm`
  only. Triple terms in RDF 1.2 are object-position-only and carry no assertional
  force. Any code that put a `TripleTerm` in subject position will not compile;
  see the migration guide for replacements using `rdf:reifies`.
- **`LangString` gained an optional `direction: Direction?` field.** When
  `direction != null`, `LangString.datatype` is `rdf:dirLangString` (RDF 1.2's
  new directional language string datatype); otherwise `rdf:langString` as before.
- **Quoted-triple syntax changed.** Serialization, `toString()`, and the SPARQL
  renderer now emit `<<( s p o )>>` (with parentheses, RDF 1.2 spec) instead of
  the legacy `<<s p o>>` RDF-star syntax. Parsers continue to accept both because
  Jena/RDF4J's parsers do.
- **Old reification vocabulary deprecated.** `rdf:Statement`, `rdf:subject`,
  `rdf:predicate`, `rdf:object` are still in `RDF` but marked `@Deprecated`. The
  RDF 1.2 idiomatic replacement is `rdf:reifies` paired with a triple term.
- **`SparqlAst` triple patterns:** `QuotedTriplePatternAst` and
  `RdfStarTriplePatternAst` are deprecated; new code should use
  `TripleTermPatternAst` (object-position only) and `ReifierPatternAst`. The
  deprecated types still render to RDF 1.2 syntax for one minor cycle.
- **Provider capabilities** gained `rdfVersion: String` and
  `supportsTripleTerms: Boolean`. `JenaProvider` and `Rdf4jProvider` advertise
  `1.2` / `true`; `MemoryRepositoryProvider` advertises `1.1` / `false`.

### Added

- `Direction { LTR, RTL }` enum and directional-language helpers
  (`lang(text, "ar", Direction.RTL)`, `Literal.invoke(value, lang, dir)`).
- `RDF.dirLangString`, `RDF.reifies`, `RDF.TripleTerm`, `RDF.reifier`,
  `RDF.HTML`, `RDF.JSON`, `RDF.CompoundLiteral` vocabulary constants.
- `reifies(triple) { ... }` DSL builder for attaching metadata to a triple via
  the RDF 1.2 reifier pattern.
- SPARQL 1.2 built-ins `LANGDIR`, `STRLANGDIR` registered alongside the
  existing `TRIPLE` / `SUBJECT` / `PREDICATE` / `OBJECT` / `isTRIPLE`.
- `RdfFormat` aliases for the 1.2 format flavours (`TURTLE-1.2`, `TRIG-1.2`,
  `N-TRIPLES-1.2`, `N-QUADS-1.2`, plus the legacy `TURTLESTAR`).
- `Rdf12Test` suites in `:rdf:jena` and `:rdf:rdf4j` covering parse/serialize
  round-trips for triple terms, directional strings, `rdf:reifies` reifiers, and
  SPARQL `ASK` patterns over triple terms.
- `kastor-gen` codegen now emits `LangString(value, lang, dir)` for SHACL
  properties whose `sh:datatype` is `rdf:dirLangString`.

### Changed

- **`rdf-shacl-dsl`** module (**`:rdf:shacl-dsl`**, Maven **`rdf-shacl-dsl`**): **`ShaclDsl`**, **`shacl {}`**, and **`Rdf.shacl`** moved from **`sparql-lang`**; **`shacl-dsl`** **`api`**-depends on **`sparql-lang`** for SPARQL-shaped constraints. **`rdf:shacl-validation`** is unchanged and does not depend on **`shacl-dsl`**.
- The SPARQL renderer emits `<<( s p o )>>` (RDF 1.2) and `"text"@lang--ltr` /
  `--rtl` for directional language literals.
- Jena bridge uses `NodeFactory.createTripleTerm(...)` (Jena 5.4+ API);
  RDF4J bridge prefers `ValueFactory.createTripleTerm(...)` and falls back to
  `createTriple(...)` on older RDF4J builds.

### Migration

Read [docs/kastor/guides/migrating-to-rdf-1.2.md](docs/kastor/guides/migrating-to-rdf-1.2.md)
before upgrading.

## [0.1.0]

Initial release.

[Unreleased]: https://github.com/geoknoesis/kastor/compare/0.2.1...HEAD
[0.2.1]: https://github.com/geoknoesis/kastor/compare/v0.2.0...0.2.1
[0.2.0]: https://github.com/geoknoesis/kastor/releases/tag/v0.2.0
