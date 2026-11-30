# onto-quality

<p align="center">
  <img src="../../../docs/assets/kastor-logo.png" alt="Kastor — beaver mascot with linked-data graph" width="128" height="128">
</p>

Ontology **quality checks** for Kastor: curated **SHACL 1.2** shape catalogues run through the
`:rdf:shacl-validation` engine. Results are surfaced as `QualityReport` / `QualityFinding` values with
**category** and **pitfall** metadata (where the catalogue defines it).

**Docs site:** [How to Check Ontology Quality](../../../docs/kastor/guides/how-to-ontology-quality.md) · [Feature overview](../../../docs/kastor/features/ontology-quality.md)

## Bundled catalogues

1. **OWL Ontology Quality** — `BundledCatalogs.OWL_QUALITY` — `/shapes/owl-quality-shacl.ttl`
2. **SKOS Taxonomy Validation** — `BundledCatalogs.SKOS_VALIDATION` — `/shapes/skos-validation-shacl.ttl`
3. **Data Quality Constraints** — `BundledCatalogs.DATA_QUALITY` — `/shapes/dq-constraints-shacl.ttl`
4. **Embedding-based Ontology Quality** — `BundledCatalogs.EMBEDDING_QUALITY` — `/shapes/embedding-quality-shacl.ttl` (semantic / embedding tier; run `SemanticEnricher` first for similarity triples)
5. **Modern Ontology Engineering** — `BundledCatalogs.MODERN_ENGINEERING` — `/shapes/modern-engineering-shacl.ttl` (pitfall codes `N` — beyond OOPS!)
6. **RDF 1.2 Conformance** — `BundledCatalogs.RDF12_QUALITY` — `/shapes/rdf12-quality-shacl.ttl`
7. **OOPS! pitfall registry (documentation)** — `BundledCatalogs.OOPS_PITFALL_REGISTRY` — `/shapes/oops-pitfall-registry-shacl.ttl` — one deactivated `sh:NodeShape` per OOPS **P01–P41** plus Kastor **K01–K07** (`skos:definition` only; **no** extra validation hits on data). **`QualityChecker.default()`** and **`OntoQualityReasoningProfile.HERMIT`** consumers get pitfall metadata (e.g. **K07**) without a separate catalog step; for custom builders, append **`BundledCatalogs.OOPS_PITFALL_REGISTRY`** or use **`BundledCatalogs.allWithOopsRegistry`** (same bundle as [BundledCatalogs.all] + registry).

**Published SKOS vocabulary preset (no OWL-quality):** `BundledCatalogs.SKOS_VOCABULARY_QC` lists
`SKOS_VALIDATION`, `DATA_QUALITY`, `MODERN_ENGINEERING`, `RDF12_QUALITY`.
With embeddings (after `SemanticEnricher`): `BundledCatalogs.SKOS_VOCABULARY_QC_WITH_EMBEDDING`.

The Turtle files under `src/main/resources/shapes/` are the **spec** of what is checked.

Conventions the bundled shapes follow (and that `BundledShapeSeverityTest` and `OwlQualityFalsePositiveTest` enforce):

- **Severity.** A result has the severity of the shape that produced it (SHACL §2.1.4), and a nested `sh:property` shape is a shape of its own, `sh:Violation` unless it says otherwise. Every constraint-bearing property shape under a `sh:Warning` or `sh:Info` node shape therefore repeats `sh:severity`, so a documentation gap is never a violation and the default `onto-qa check` (`--severity violation`) does not fail on it.
- **Severity policy.** `sh:Violation` is for what is wrong: a logical error (a class under its own complement, punning that OWL 2 DL forbids, a subclass or subproperty cycle) or a SKOS integrity condition (S9, S13, S14, S27, S46), plus the SKOS self-links and broader cycles most tools cannot handle. `sh:Warning` is for a likely modelling mistake or a declaration gap (an undeclared class or predicate, P34/P35; a missing label or domain; a range statement whose typing SKOS would entail; legal but rarely intended OWL 2 constructs such as class/property punning, P01, an inverse of a symmetric property, P26, circular class definitions, P24, and import cycles, K01). `sh:Info` is for conventions and suggestions. Every active detector declares its severity explicitly, and no shape declares two (`BundledShapeSeverityTest`).
- **Standard vocabularies.** Terms of the vocabularies ontologies reuse and the catalogues recommend (RDF, RDFS, OWL, XSD, SKOS, SKOS-XL, vCard, the `http://www.w3.org/ns/` family such as DCAT, PROV and SHACL, DCMI terms and elements, VANN, PAV, FOAF, Creative Commons, schema.org: `oqsh:StandardVocabularyTerm`) are documented where they are defined. They are exempt from P34/P35 and, when an ontology declares them as Protege does, from the label, definition, domain, range and naming checks.
- **False-positive corpus.** `FalsePositiveCorpusTest` runs every bundled catalogue, with and without a reasoner, over valid ontologies under `src/test/resources/test-ontologies/fp-corpus/` (blank-node class expressions, OWL 2 axioms and datatypes, imports and reused vocabularies, punning, SKOS stated in both directions, multilingual and non-ASCII names, a 3,000-class ontology) and requires no warning or violation. Add a file there when a detector misfires on valid input.
- **Named entities only.** The OWL 2 RDF mapping types anonymous class expressions (`owl:unionOf`, `owl:intersectionOf`, `owl:complementOf`, `owl:oneOf`) as `owl:Class`. Detectors that report something *missing* (label, definition, domain, range) or a naming convention select their focus nodes with SHACL 1.2 `sh:targetWhere` and the membership shapes `oqsh:NamedClass`, `oqsh:NamedObjectProperty` and `oqsh:NamedDatatypeProperty` (instances of the class that are IRIs), so a blank class expression is never reported as unlabelled. A blank node that carries a label is reported by `NamedEntityNotBnodeShape` (N34).
- **SKOS hierarchy direction.** The broader-cycle and S27 detectors walk `skos:broader` and `skos:broaderTransitive` forwards and `skos:narrower` and `skos:narrowerTransitive` backwards, so a vocabulary that states its hierarchy only with `skos:narrower` is checked the same way, with or without a reasoner.

Sample graphs for manual runs live under `src/test/resources/test-ontologies/`
(`zoo-with-pitfalls.ttl` for the OWL integration test, plus `*-examples.ttl`).
Structural fixtures for the modern-engineering and RDF 1.2 catalogues live under
`src/test/resources/fixtures/`.

## Modern engineering pitfalls

`onto-quality` ships with a "modern engineering" shape catalogue
covering quality dimensions that emerged after OOPS!'s 2014 catalogue
was finalized:

  - **FAIR compliance** — persistent identifiers, machine-readable
    licenses, contact points, versioned imports
  - **URI hygiene** — consistent namespace style
  - **LLM consumability** — readable local names, label-shaped labels,
    examples for grounding
  - **OWL anti-patterns** — metamodelling smell (class-as-instance)
  - **Vocabulary reuse** — flag unused imports
  - **Multilingual quality** — language-tag hygiene
  - **Maintainability** — named entities with stable IRIs

These shapes use pitfall codes prefixed with `N` (for "new") to
distinguish from OOPS!'s `P`-numbered catalogue. See
`src/main/resources/shapes/modern-engineering-shacl.ttl` for the full
list with rationale.

## RDF 1.2 conformance (SHACL shapes)

A separate small catalogue (`rdf12-quality-shacl.ttl`) flags pitfalls
specific to RDF 1.2: legacy reification, RTL language tags without
direction, and the impossible-but-defensive check for triple terms
in subject position.

## Usage

`QualityChecker.default()` loads all active catalogues **and** the **OOPS pitfall registry** (metadata only). Use **`check(ontology)`** for asserted-graph validation, or **`check(ontology, OntoQualityReasoningProfile.*)`** when you want materialization before SHACL (**HermiT** surfaces **K07** when the ontology is inconsistent).

```kotlin
val checker = QualityChecker.default(ShaclValidation.validator())
val report = checker.check(ontology)
println(report.describeMarkdown())
```

## Metrics integration (optional)

`onto-quality` can be enhanced with metrics from
`:tools:onto-quality-metrics`. When a `MetricsProvider` is supplied,
findings are sorted by entity importance (centrality in the ontology),
and the Markdown report includes a "Top findings by importance"
section.

Usage:

```kotlin
import com.geoknoesis.kastor.ontoquality.metrics.integration.KastorMetricsProvider

val checker = QualityChecker.builder(validator)
    .withAllBundledCatalogs()
    .withMetricsProvider(KastorMetricsProvider())
    .build()

val report = checker.check(ontology)
println(report.describeMarkdown())  // Includes prioritized top findings
```

When `:tools:onto-quality-metrics` is not on the classpath, omit the
`withMetricsProvider` call. Findings will be returned in the order
produced by the SHACL engine.

If metrics computation fails, the checker logs the error and continues without rankings or the metrics “top findings” section. **`VirtualMachineError`** (and subclasses) are rethrown.

With a reasoning profile (**`check(ontology, profile)`**, CLI **`--with-metrics --reasoner …`**), entailment-aware detectors run on the materialised graph (structural ones on the asserted graph, see [Which graph a detector evaluates](#which-graph-a-detector-evaluates)) and the **`MetricsProvider`** always receives the **asserted** ontology: reasoner closures (reflexive/transitive `rdfs:subClassOf`, `rdfs:Resource` typing) would otherwise turn every class into a cycle participant and make depth, coupling and importance meaningless.

## Reports, Markdown, and references

### Markdown

Use **`QualityReport.describeMarkdown()`** with defaults, or **`describeMarkdown(MarkdownReportOptions(...))`** to:

- Set **`maxTopFindings`** — length of the “top findings” list when a metrics provider is configured.
- Set **`useAsciiSeverityMarkers = true`** — ASCII severity markers instead of Unicode symbols (CLI: **`--markdown-ascii`** on `check` / `pipeline`).

### Severity counts

**`QualityReport.violationsBySeverity()`** maps each **`ViolationSeverity`** to the number of violation rows on the underlying **`ValidationReport`**.

### Stable finding references

**`FindingRef`** identifies a finding from its **content** (severity, constraint type, message, shape or violation code, focus node, path, value, etc.). It does **not** depend on list position, which keeps IDs stable for sorting, JSON export, LLM prompts, and stored explanations.

**Blank nodes** (for example `owl:Restriction` or `owl:intersectionOf` class expressions) have no name, and parser labels change on every parse, so they are identified by a **key** (`QualityFinding.blankNodeKeys`, shown as `_:k…` in the JSON `focusNode`, in LLM prompts and in messages):

- The key hashes the node's **own structure** (its triples and, through other blank nodes, everything nested in it) **and its owner chain** (the predicates leading to it from the IRIs that own it). The same restriction written under two different classes therefore gets two keys and two refs. Siblings are not part of a key: editing one member of an `owl:intersectionOf` list changes the key of that member and of the expressions that contain it, not the keys of the other members. An RDF list is one step whatever its length, and a member's position in the list is not part of its key.
- Keys are **unique within a graph**. Blank nodes that share a key (the same restriction written twice under one class) are numbered: `_:k…`, `_:k…-2`, `_:k…-3`. The numbers follow a canonical order that does not depend on parser labels or triple order: duplicates with different siblings are ordered by those siblings, and duplicates inside one expression by a canonical labelling of that expression. Duplicates that are fully interchangeable (same content, same context, hence the same findings) are numbered in the order in which the graph returns them under their owner; either order gives the same set of keys and refs.
- Only the blank nodes around the findings are described: the blank nodes connected to a finding's blank node, plus the expressions hanging off the same IRI by the same predicate (where a duplicate can be; at most 10,000 per IRI and predicate). The work does not grow with the number of blank nodes in the ontology. Duplicates of a root blank node that hangs off no IRI (`[] a owl:AllDisjointClasses`) are numbered among the findings' own blank nodes only.
- Keys never contain parser labels (also for blank nodes inside RDF 1.2 triple terms), and are computed on the **asserted** graph, so refs are the same with and without `--reasoner`. Only blank nodes introduced by a reasoner are keyed on the materialised graph (`_:i…`). Blank nodes of the shapes graph in a result path are keyed on the shapes graph (`_:s…`).
- When a SHACL message interpolates a blank node (`{$this}`, `{?other}`), the reference `_:label` in the message is replaced by the key (`QualityFinding.stableMessage`), in reports and in the ref. Only whole `_:label` references are replaced: a label that happens to occur inside an IRI or as a word (`b1` in `http://example.org/onto#b1`) is left alone. A reference starts the text or follows whitespace, a quote, a bracket, a comma or `=` (`node=_:b1`); after `=` it is left alone when the text before the `=` belongs to an IRI or a prefixed name (`http://example.org/q?node=_:b1`).
- **Literal values** are identified by lexical form, datatype, language tag and base direction, so `"x"@en`, `"x"@fr`, `"1"` and `"1"^^xsd:integer` give four refs. A plain `xsd:string` value keeps the key it always had.
- **Limits.** Keys are always unique and free of parser labels. The *numbering* of duplicates is canonical within these limits: 512 blank nodes per connected expression for canonical labelling (with a budget of 2,000,000 node visits per report and look-ahead for tied groups of up to 16 nodes); 10,000 blank-node objects per IRI and predicate searched for duplicates; 64 nested blank-node levels. Beyond them duplicates are ordered by label-independent values that are cheaper to compute (the size and colours of their expression, then the links around the node by distance; 4,000,000 visits per report), and only nodes that those cannot tell apart, which in practice are interchangeable, are numbered in the order the graph returns them.
- **Cost.** A blank node costs two triple-pattern lookups on the graph. After 256 lookups the graph is read once in full and the rest is answered from an in-memory index of the triples that touch a blank node, so a large expression costs one pass over the graph, not two lookups (possibly scans or round trips) per node.

Keys changed in this release (they used to hash everything within 8 links of the node, siblings included), so refs of findings on blank nodes differ from earlier releases. Refs of findings whose **value** is a literal with a language tag or a datatype other than `xsd:string` changed as well (the datatype and language are now part of the ref), and so did the refs of the bundled P27, P34, P35, P20, P40, P01 and deprecated-reference detectors, which now report each offender. Other refs are unchanged.

**`QualityFinding`** resolves catalogue metadata using the shape IRI first, then **`violationCode`** when the catalogue indexes shapes that way.

Combined validation passes produce a single report whose **`violationsByType`** aggregates match the merged violation list.

## Capabilities by release track

- **Structural validation** — OWL / SKOS / data-quality SHACL bundles.
- **Semantic tier** — embeddings (`:tools:onto-quality-embed`, **`EMBEDDING_QUALITY`** catalogue).
- **LLM explanations** — optional **`onto-quality-llm-koog`** ([Koog](https://github.com/JetBrains/koog)); [design](../../../docs/kastor/design/onto-quality-v0.3-llm-explanations.md), [broader LLM notes](../../../docs/kastor/design/llm-assisted-ontology-modeling-review.md).
- **RDF reasoning before SHACL** — Jena **RDFS** / **OWL_MICRO** (Jena OWL Micro rule reasoner: fast, incomplete) / **OWL_RL** (Jena OWL rule reasoner) or **HermiT** ([reasoning overview](../../../docs/kastor/design/reasoning-in-kastor.md)); **K07** inconsistency rows with **HERMIT**. APIs: [`OntoQualityReasoning`](src/main/kotlin/com/geoknoesis/kastor/ontoquality/reasoning/OntoQualityReasoning.kt), [`QualityChecker.check`](src/main/kotlin/com/geoknoesis/kastor/ontoquality/QualityChecker.kt); CLI **`--reasoner none|rdfs|owl-micro|owl-rl|hermit`**.

## LLM explanations

Advisory natural-language explanations for existing SHACL findings ship in
`com.geoknoesis.kastor:onto-quality-llm-koog` (same version as `onto-quality`; Koog is the LLM runtime).

**Library:**

```kotlin
import com.geoknoesis.kastor.ontoquality.explanation.ExplanationOptions
import com.geoknoesis.kastor.ontoquality.llm.ExplanationModelPreset
import com.geoknoesis.kastor.ontoquality.llm.LlmExplanationConfig
import com.geoknoesis.kastor.ontoquality.llm.LlmProvider
import com.geoknoesis.kastor.ontoquality.llm.qualityExplanationEnricher
import kotlinx.coroutines.runBlocking

val enricher = qualityExplanationEnricher(
    LlmExplanationConfig(
        provider = LlmProvider.OPENAI,
        modelPreset = ExplanationModelPreset.AUTO,
        // or: modelId = "gpt-4o"  // overrides modelPreset when set
    ),
)
val explained = runBlocking {
    enricher.enrich(report, ExplanationOptions())
}
check(explained.hasLlmExplanations) { "No explanations — check provider config and API keys" }
println(explained.describeMarkdown())
```

Set **`OPENAI_API_KEY`**, **`ANTHROPIC_API_KEY`**, or run **Ollama** locally for `LlmProvider.OLLAMA`.

**CLI (`onto-quality-cli`):** enable **`--explain`** on **`check`** or **`pipeline`** when **`KASTOR_ONTO_QUALITY_LLM=true`**. Typical flags: **`--llm-provider`**, **`--llm-model`**, **`--llm-model-preset`**, **`--ollama-base`**, **`--explain-max`**, **`--explain-batch`**, **`--explain-min-severity`**, **`--explain-dry-run`**, **`--markdown-ascii`**. Limits: **`--explain-max`** 1–500 (default 50), **`--explain-batch`** 1–100 (default 12). Reliability: **`--llm-timeout`** (seconds per request, 1–3600, default 60), **`--llm-retries`** (0–10, default 2; exponential backoff with jitter, or the provider's `Retry-After`) and **`--llm-max-duration`** (seconds for the whole explanation run, 1–86400, default 600) and **`--llm-max-output-tokens`** (tokens the model may generate per request, default 8192). JSON output contains **`findings`**, **`llmExplanations`** and **`llmExplanationFailures`**; each finding reference uses **`FindingRef`** (order-independent).

Failures are isolated per batch: explanations from successful batches are kept, and batches that time out, error after retries, or return unparseable/incomplete JSON are recorded in **`ExplainedQualityReport.failures`** (library) and reported on stderr (CLI). Only transient failures are retried — timeouts, HTTP 408 / 429 / 5xx and connection errors; client errors such as HTTP 400 / 401 / 403 / 404, OpenAI `insufficient_quota` (HTTP 429 with no credit left) and TLS / certificate errors fail the batch immediately. After three consecutive batches fail with the same error — non-retryable (for example a bad API key) or retryable with its retries exhausted (for example HTTP 503 throughout) — the remaining batches are not sent, and once the run budget (`maxTotalDuration`) is spent the remaining batches are recorded as failures instead of being sent. By default the CLI still exits normally; pass **`--fail-on-explain-error`** to exit with status **3**. Finding text — and, for the JSON repair request, the model's previous reply — is sent to the model as JSON-encoded data inside tags with an instruction to treat it as data. LLM output and ontology-derived text (SHACL messages, focus and shape names) are Markdown-escaped in reports (no links, images or raw HTML), and control characters are rendered visibly (`\u001B`) in text output so terminal escape sequences cannot run. **`LlmExplanationConfig.toString()`** redacts the API key and the credentials of `baseUrl`; library users can set **`requestTimeout`**, **`maxRetries`**, **`retryBackoff`**, **`maxTotalDuration`**, **`circuitBreakerThreshold`** and **`maxOutputTokens`**. When explanations are incomplete the CLI prints the number of findings left unexplained, per reason when there are several.

**Limits on untrusted text.** In a prompt, every finding field (message, shape, focus node, path element) is cut to **1,000 characters** (marked `…[truncated]`) and a path to 8 elements; a batch whose prompt would still exceed **120,000 characters** is not sent and is recorded as a failure (use a smaller `--explain-batch`). The previous reply echoed in a JSON repair request is cut to 20,000 characters. A failure reason (`ExplanationFailure.reason`) is one line of at most **500 characters**, with control and bidi characters made visible and the API key and URL credentials (`http://user:password@host`) replaced by `***`: provider error bodies never reach a report unbounded. Only the key of the **active** provider is a secret of a run (with `--llm-provider openai`, `ANTHROPIC_API_KEY` is not looked at). A key or password of **8 characters or more** is replaced wherever it occurs; a shorter one only where it stands as a credential (`Authorization: Bearer k3y`, `x-api-key: k3y`, `?key=k3y`, `"api_key":"k3y"`, `API key provided: k3y`, and the user information of any URL), so a key such as `1` cannot turn `HTTP 401` into `HTTP 40***` or change a count. The CLI warns once when the provider key is that short. `SecretRedaction` (library) implements the rule. A request asks the provider for at most `maxOutputTokens` tokens (`--llm-max-output-tokens`, default 8192), where the provider can be asked:

| Provider | Output-token limit | Truncated reply |
| --- | --- | --- |
| OpenAI | sent with the request | recognised (finish reason `length`) |
| Anthropic | sent as `max_tokens` | recognised (stop reason `max_tokens`) |
| Ollama | **not sent**: the bundled Koog 0.8.0 client passes only `temperature` and `num_ctx`. The CLI says so once on stderr (also in `--explain-dry-run`); `LlmExplanationConfig.maxOutputTokensNotice()` gives the text | not reported by the client |

A reply that the provider reports as cut at the limit, and that does not parse, fails its batch with **`reply truncated at N tokens; raise --llm-max-output-tokens`**. No JSON repair request is sent for it (it would be paid for and cut at the same limit), and consecutive truncated batches open the circuit breaker. Whatever the provider, the caps below remain the safety net: a reply of more than **500,000 characters** fails its batch, and every text field of a reply is cut to **2,000 characters** (suggested actions to 10). The exception behind a failed request (HTTP 401, timeout, 5xx, …) is kept in **`ExplanationFailure.cause`**; it is not part of the value (`equals`, `toString`) and is never written to reports. `onto-qa --debug` prints it, sanitised and with keys and URL credentials redacted (at most three distinct causes, 120 lines per stack trace, 2,000 characters per line). `--explain` cannot be combined with `--format turtle` (usage error, status 4, before any LLM call): the Turtle output is a SHACL validation report, which has no place for explanations.

**Automated tests:** the live, billed OpenAI test in `:tools:onto-quality-llm-koog` is opt-in: it runs only with **`KASTOR_RUN_OPENAI_LLM_TESTS=1`** (and then fails without **`OPENAI_API_KEY`**), so a key in your shell never spends money on a plain `./gradlew test`. Every other LLM test uses fakes and needs no network.

## RDF reasoning before validation

Optional **materialization** merges asserted triples with **Jena** RDFS or OWL RL rule inferences before SHACL, so validation can align with stores that apply the same entailment. **HermiT** runs a single OWL DL **`reason()`** pass: the expanded graph is validated by the detectors that are meant to see entailments (the structural ones keep the asserted graph), and a **globally inconsistent** ontology adds **Kastor K07** rows into the same **`QualityReport`** (pitfall copy from **`OOPS_PITFALL_REGISTRY`**, included in **`QualityChecker.default()`**). See [Reasoning in Kastor](../../../docs/kastor/design/reasoning-in-kastor.md) and [Reasoning ontology pitfalls](../../../docs/kastor/design/reasoning-ontology-pitfalls.md).

**Library:**

```kotlin
import com.geoknoesis.kastor.ontoquality.QualityChecker
import com.geoknoesis.kastor.ontoquality.reasoning.OntoQualityReasoningProfile

val report = checker.check(ontology, OntoQualityReasoningProfile.RDFS)
```

### Which graph a detector evaluates

With a reasoner on, each detector runs on the graph its shape declares with **`oqsh:evaluatedOn`** (a comment next to the annotation in each catalogue gives the reason):

| Value | Detectors | Graph |
| --- | --- | --- |
| `oqsh:AssertedGraph` | **Structural**: what the author wrote. Every shape of `owl-quality` (metadata, annotations, declarations P11/P19/P27/P34/P35, hierarchy cycles P06, orphans P04, inverses, deprecation, naming, P24/P33/P36–P40, P01, P23, K01), `modern-engineering`, `rdf12-quality` and `embedding-quality`; in `skos-validation` the lexical and hygiene conventions: empty / padded labels, one-sided `skos:related`, self-links, `skos:broader` cycles, same-scheme mapping links, `skos:memberList` presence. | The ontology as parsed. |
| `oqsh:EntailedGraph` | **Semantic**: what the ontology means. In `skos-validation` the integrity conditions and membership conventions: S9 and Concept/Collection disjointness, S13, S14, a concept has a preferred label, S27, S25 / S6 / S4 / S32 value typing, S46, top concept in scheme, concept in a scheme, unique notation per scheme. | Asserted plus inferred triples. |
| *(none)* | Shapes of your own catalogues. The `data-quality` catalogue ships constraint components only; they follow the shape that uses them. | Asserted plus inferred triples (as before the annotation existed). |

A reasoner's closure contains `C rdfs:subClassOf C` for every class and axiomatic triples on the built-in vocabulary, and types every referenced class: on that graph a structural detector fires on every class (P06) or goes silent (P04, P34). So `--reasoner` can only add findings of the entailed kind, plus **K07**. Cycle detectors (P06) additionally require a cycle through a *different* class or property, so a bare `A rdfs:subClassOf A` is not a finding on any graph. The annotation is read on targeted shapes; add it to a shape of your own catalogue to pin it to the asserted graph.

### Focus nodes of graph-level detectors

Every bundled detector reports the offending resource as the focus node, names it in the message, and so gets one finding ref per offender: **P27** (the property, with its mismatched equivalent as value), **P34** (the undeclared class), **P20** (the entity with the malformed annotations), **P40** (the entity minted in a foreign namespace, with the ontology as value), **P01** (the IRI that is both class and property) and the deprecated-reference check (the deprecated entity, with the referrer as value). **P35** has to scan the whole graph (SHACL has no target for predicates): its focus node is `owl:Thing` and the undeclared predicate is the result **value**, reported once and interpolated in the message.

**CLI:** `onto-qa check model.ttl --reasoner rdfs` (or `owl-micro`, `owl-rl`, `hermit`, default `none`). `owl-micro` runs Jena's OWL Micro rule reasoner (`ReasonerType.OWL_MICRO`: RDFS plus property axioms, equality and simple class expressions; faster, less complete); `owl-rl` runs Jena's OWL rule reasoner (`ReasonerType.OWL_RL`). Use **`--catalog all`** to match **`QualityChecker.default()`** (includes registry metadata for **K07**). With **`--with-metrics`**, metrics and importance ranking are computed on the asserted graph (see [Metrics integration](#metrics-integration-optional)).

## CLI: exit codes and input formats

| Exit status | Meaning |
|-------------|---------|
| **0** | Success; no findings at or above **`--severity`** (default `violation`). |
| **1** | At least one finding is at or above **`--severity`** (`info` fails on any finding), or the report was cut by **`--max-findings`** (the dropped findings may reach `--severity`). Used for nothing else. |
| **2** | The input ontology could not be parsed in the selected RDF syntax. A file that cannot be **read** is status 5. |
| **3** | **`--fail-on-explain-error`** was set and LLM explanations failed or were incomplete (status 1 takes precedence). |
| **4** | Usage or configuration error: unknown command or option, bad or out-of-range value, missing or non-existent input file, an input path that is a directory, a `--base-iri` that is not an absolute IRI, `--reasoner hermit` when HermiT is not on the classpath (with guidance), inconsistent embedding options (e.g. `--model custom` without `--onnx`), `--include` with `--format json`/`turtle`, `--explain` with `--format turtle`, an `--output` that is the input file without `--overwrite-input`. Nothing was run. |
| **5** | Runtime error: the input file could not be read (I/O error) or no RDF provider for its syntax is on the class path, embedding model download or loading failed (network, checksum), similarity search budget exceeded, SHACL validation or reasoner out of time (`--validation-timeout`, `--reasoner-timeout`), output could not be written, or any unexpected internal error. A one-line message is printed; add **`--debug`** (before or after the command, e.g. `onto-qa check x.ttl --debug`) for the stack trace. |

The two command-line tools of this repository use different conventions (both tables are also printed by `--help`):

| Status | `onto-qa` | `kastor-rdf` |
|--------|-----------|--------------|
| **0** | Success; no findings at or above `--severity`. | Success; for `diff`, the inputs are isomorphic. |
| **1** | Findings at or above `--severity`, or a report cut by `--max-findings`. | Usage or input error: bad or extra arguments, unknown format, missing file, parse error. |
| **2** | The ontology could not be parsed. | `diff` found the inputs not isomorphic. |
| **3** | LLM explanations failed (with `--fail-on-explain-error`). | Runtime error: I/O, RDF provider, internal error, out of memory or stack overflow. |
| **4** | Usage or configuration error; nothing was run. | not used |
| **5** | Runtime error: I/O (the input cannot be read, the output cannot be written), model download or loading, similarity, LLM, validation or reasoner budget, internal error. | not used |

**Output:** a stream that is redirected to a file or a pipe is **UTF-8** whatever the platform charset, so `onto-qa check --format json > report.json` is valid UTF-8 on Windows too. A stream attached to an interactive console is written in the charset of the console (use a UTF-8 code page such as `chcp 65001` to display every character). stdout and stderr are decided **independently**: with `> report.json` the report is UTF-8 while the messages on the console keep the console charset. The JVM properties `sun.stdout.encoding` / `sun.stderr.encoding` tell which stream is a terminal; on a JVM without them the interactive console (`Console.isTerminal()` on JDK 22+) decides for both streams. **`--output`** files (and the `enrich` result) are written **atomically** (temporary file in the target directory, then move): parent directories are created, an existing file is replaced, and a failed write leaves the previous file untouched. An `--output` that is the input ontology is refused (status 4) unless **`--overwrite-input`** is given. Before anything is parsed, loaded or sent to an LLM, the output is checked for everything the write could stumble on, and refused with status 5 and one line: a directory, a file or directory that is not writable, a **symbolic link whose target does not exist** (or a link loop), and an existing file **owned by another user** or whose permissions cannot be applied to its replacement (the atomic write creates a new file, which would change the owner).

Options are validated before any work starts (no model download, no LLM call): **`--format`**, **`--severity`**, **`--catalog`**, **`--reasoner`**, LLM provider/preset choices, **`--threshold`** in [-1, 1], **`--explain-max`** 1–500, **`--explain-batch`** 1–100, **`--max-tokens`** ≥ 1 (≤ 512 for the bundled MiniLM), the `--model` / `--onnx` / `--tokenizer` / `--embedding-dim` combination, **`--similarity-max-work`** ≥ 1, **`--similarity-timeout`** 1–86400, **`--llm-max-duration`** 1–86400, **`--max-findings`** ≥ 1, **`--validation-timeout`** and **`--reasoner-timeout`** 1–86400, **`--label-language`** a language tag or `none`.
**Every finding, or a marked cut.** `onto-qa` asks the SHACL engine for every result (`ValidationConfig.maxViolations = Int.MAX_VALUE`; the library default is 1,000). **`--max-findings N`** caps the results per validation run; a report cut by it says so on stderr, in the text and Markdown reports, in JSON (`"truncated": true`) and in Turtle (`oqsh:reportTruncated true` on the report node), and the run exits **1**, because the findings it dropped may reach `--severity`. A library caller that builds its own validator gets `QualityReport.truncated` and a logged warning. Detectors whose results could grow with the square of the input report one finding per offender, not per pair (shared notations, shared labels).

**Budgets.** **`--validation-timeout`** (seconds, default 300) bounds the SHACL validation and **`--reasoner-timeout`** (seconds, default 300) the `--reasoner` run (`QualityChecker.check(ontology, profile, reasonerTimeout)`); the reasoner also caps the number of inferred triples. Running out of either is status 5, with a hint that names the option.

**Text report.** Each finding line is followed by its focus node (a blank node by its stable key), result path and value when present, and pitfall. JSON findings carry `focusNode`, `resultPath` and `value`. The Markdown digest without metrics lists violation rows only and says how many warning and info findings it leaves out.


**Relative IRIs and `--base-iri`:** relative references resolve against **`urn:onto-qa:input/<file name>`** by default, so `<> a owl:Ontology` becomes `urn:onto-qa:input/onto.ttl`, `<#Foo>` / `rdf:about="#Foo"` becomes `urn:onto-qa:input/onto.ttl#Foo` and `<Sub>` becomes `urn:onto-qa:input/Sub`. The base does not depend on the directory, so finding IRIs and `findingRef`s are identical on every machine and no absolute path (for example a user name) appears in reports or LLM prompts. Pass **`--base-iri <absolute IRI>`** (e.g. the ontology's published namespace) to resolve against another base; a non-absolute value is a usage error (status 4).

**Distribution:** `./gradlew :tools:onto-quality-cli:installDist` writes `bin/onto-qa`, `bin/onto-qa.bat` and `lib/`. Both start scripts put one launcher jar on the class path, whose manifest lists the jars of `lib/` in order, so Windows and Unix load the same class path in the same order. Output redirected to a file or a pipe is UTF-8; an interactive console is written in its own charset (on Windows, `chcp 65001` switches the console to UTF-8). An `--output` that cannot be written is refused (status 5) before anything is parsed, loaded or sent to an LLM.

**Warnings:** user-facing warnings — `--explain` without `KASTOR_ONTO_QUALITY_LLM=true` (a failure with status 3 under `--fail-on-explain-error`), or an embedding catalog on a graph without `oqsh:semanticallyCloseTo` triples — are printed on stderr. Library log messages at WARN and above (for example a corrupt model cache being re-downloaded) also go to stderr through the `slf4j-simple` binding bundled with the application (the distribution and `run`; neither the binding nor its `simplelogger.properties` is part of the published `onto-quality-cli` artifact, so embedding the CLI classes in another application does not impose an SLF4J binding or its configuration). Untrusted text in messages (exception messages, paths, LLM failure reasons, and every line of a `--debug` stack trace) has control and bidi characters rendered as `\uXXXX`.

**Input formats:** `check`, `enrich`, `pipeline` and `metrics` pick the RDF syntax from the file extension — `.ttl` Turtle, `.owl` / `.rdf` / `.xml` RDF/XML, `.nt` N-Triples, `.jsonld` / `.json` JSON-LD; any other extension is read as Turtle. Override with **`--input-format turtle|rdfxml|ntriples|jsonld`** (e.g. a Turtle file named `.owl`).

## Semantic tier (embeddings)

The **embedding** quality tier detects pitfalls that pattern-matching alone cannot catch: synonymous classes or properties, miscellaneous catch-all classes, same-label–different-class pairs, and (when enrichment emits scores) label/definition drift.

**What is embedded.** Each entity is embedded in one language: the ontology's dominant label language when the entity has a label in it, else its untagged labels, else its labels in the smallest language tag. Preferred labels (`rdfs:label`, `skos:prefLabel`) are used, and `skos:altLabel` only when there is no preferred label in that language; the literals are de-duplicated and sorted, so the text does not depend on serialisation order. Definitions for label–definition drift are taken in the label's language. Choose another language with `--label-language fr` (CLI; `--label-language none` embeds the untagged labels), the `labelLanguage` argument of `SemanticEnricher`, or `LabelExtractor.extractLabelTexts(graph, language = "fr")`.

The semantic tier is a two-step pipeline:

```text
# one-time per ontology version
onto-qa enrich my-ontology.ttl --output my-ontology.enriched.ttl

# repeatable, fast
onto-qa check my-ontology.enriched.ttl --catalog all
```

Or as a single command:

```text
onto-qa pipeline my-ontology.ttl
```

`pipeline` keeps the enriched graph in memory; nothing is written to disk unless **`--keep-intermediate`** is given, in which case the enriched Turtle is written to a temporary `onto-qa-*.enriched.ttl` file whose path is printed on stderr and which is not deleted. The embedding model is always closed before the exit status is reported, including on failure.

On first run, the embedding model (~80–90 MB ONNX) is downloaded to `~/.kastor/onto-quality/models/` (override with `KASTOR_MODEL_CACHE` or `-Dkastor.onto-quality.model-cache=...`). Subsequent runs use the cache; a cached file whose SHA-256 no longer matches (truncated or tampered) is deleted and downloaded again once.

**Large vocabularies:** pairwise similarity is an exact search whose work budget (distance evaluations) and deadline scale with the number of labelled entities (at least 50,000,000 evaluations and 30 s, at most 3,000,000,000 evaluations and 10 minutes unless set explicitly). Override them with **`--similarity-max-work`** and **`--similarity-timeout`** (seconds); at most **`--similarity-max-pairs`** (default 1,000,000) similar pairs are materialised. **`--similarity-mode approximate`** switches to random-projection LSH: much faster for tens of thousands of entities, but it may miss some similar pairs (about 95 % recall at cosine 0.85; every reported pair is verified), and the mode is recorded on the enrichment node as `oqsh:similaritySearchMode`. When a budget is exhausted the command stops with exit status **5**. The error names the limit and its value (for example `Similarity search deadline exceeded (limit 600 s)`) and the exact option that raises it: `--similarity-timeout <seconds>` (1–86400; scaled default 30–600) for the deadline, `--similarity-max-work <evaluations>` (scaled default 50,000,000–3,000,000,000) for the work budget, or `--similarity-mode approximate`; when too many pairs are similar, a higher `--threshold` or a larger `--similarity-max-pairs`. In the library the same limits are `SimilarityLimitsPolicy.scaled(maxDistanceEvaluations, timeout, maxPairs)` or `SimilarityLimitsPolicy.fixed(SimilaritySearchLimits(...))`; the scaled bounds are `SimilaritySearchLimits.DEFAULT_MAX_DISTANCE_EVALUATIONS`, `MAX_SCALED_DISTANCE_EVALUATIONS`, `DEFAULT_TIMEOUT` and `MAX_SCALED_TIMEOUT`.

### Custom ONNX + tokenizer (domain / medical)

Use **`--model custom`** with **`--onnx`**, **`--tokenizer`**, and **`--embedding-dim`** (hidden size of the last layer in the export). Optional **`--model-display-name`** and **`--tokenizer-note`** populate enrichment provenance. The ONNX output is selected by name — `last_hidden_state` / `token_embeddings` (rank 3, mean-pooled over the attention mask) or `sentence_embedding` (rank 2, used as-is) — and its full shape is validated; vectors are L2-normalized. Tokenization ignores fixed padding in `tokenizer.json`: inputs are truncated to **`--max-tokens`** (default 512; at most 512 for the bundled MiniLM) and padded per batch only to the longest input. Biomedical models (e.g. BioBERT / PubMedBERT exports) are typically used with a **higher** `--threshold` (see below).

Example:

```text
onto-qa enrich my-ontology.ttl --model custom --onnx biobert.onnx --tokenizer tokenizer.json --embedding-dim 768 --threshold 0.90
```

From Java, `OnnxEmbeddingModel.Companion` exposes `@JvmStatic` / `@JvmOverloads` factory methods (`OnnxEmbeddingModel.create(...)`) so callers do not need to reference `Companion` or specify every default argument. `WordPieceTokenizer` fails fast with an error if `tokenizer.json` declares an unknown normalizer, pre-tokenizer, or post-processor pipeline stage.

### Threshold tuning

The default threshold (0.85) was calibrated against the OOPS-style fixtures documented in [CALIBRATION.md](./CALIBRATION.md#v02--semantic-tier). Domain-specific ontologies may need adjustment:

- Biomedical: try **0.90** (more conservative — many domain terms are lexically close but semantically distinct).
- General/popular-domain: **0.85** (default).
- Cross-language alignment work: try **0.80** (more permissive).

### Embedding-heavy tests

Tests that download or load the ONNX MiniLM model (about 90 MB from huggingface.co) are opt-in: they run only with **`KASTOR_RUN_EMBEDDING_TESTS=1`** (`@EnabledIfEnvironmentVariable`), so an offline or air-gapped `./gradlew test` never tries the download. Turn it on when you change shapes or the enricher; `native-lifecycle.yml` runs them.

## Calibration against OOPS!

Shape catalogues are compared to the **OOPS!** reference ontologies. Matrices, triage, and benchmarks live in [CALIBRATION.md](./CALIBRATION.md), **`docs/PITFALL_TRIAGE.md`**, and (for latency) **`KASTOR_OOPS_BENCHMARK=1`** with **`OopsBenchmarkTest`** as described there.

**OWL structural catalogue** (`owl-quality-shacl.ttl`) includes graph-level checks aligned with the OOPS corpus (codes such as **P03, P13, P20**, …), synthetic cases (**P01**, **P09**, **P23**), and Kastor **K01** (import cycles). Embedding-assisted pitfalls (**P02, P12, P21, P32**) live under **`embedding-quality-shacl.ttl`**. **`--reasoner hermit`** adds **K07** (global inconsistency) where HermiT is available. Finer DL-heavy pitfalls remain tracked in **`docs/PITFALL_TRIAGE.md`**. Pitfall text for **OOPS P01–P41** and **K01–K07** is in **`OOPS_PITFALL_REGISTRY`**, which **`QualityChecker.default()`** loads together with the active validation catalogues.
