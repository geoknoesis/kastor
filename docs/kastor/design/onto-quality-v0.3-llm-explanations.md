# Design: onto-quality v0.3 — LLM-generated explanations

This note defines **v0.3 only**: adding **optional, heuristic natural-language explanations** for findings that already exist in a [`QualityReport`](https://github.com/geoknoesis/kastor/blob/main/tools/onto-quality/library/src/main/kotlin/com/geoknoesis/kastor/ontoquality/QualityReport.kt) after SHACL (and optionally embedding) validation.

It does **not** define methodology-driven modeling review, hot-spot metrics, RAG packs, or reasoning-backed checks. Those remain separate tracks ([LLM-assisted ontology modeling review](llm-assisted-ontology-modeling-review.md), v0.4 reasoning).

---

## 1. Scope

### In scope (v0.3)

- **Input:** A materialized `QualityReport` (list of `QualityFinding` values tied to `ValidationViolation`, category, tier, optional pitfall metadata).
- **Output:** For each selected finding (or batch), a short **explanation bundle**: plain-language **what this means**, **why it might matter** for ontology practice, and **actionable next steps**—clearly labeled **non-entailed, LLM-generated**.
- **Runtime:** **[Koog](https://github.com/JetBrains/koog)** for all provider-specific LLM calls (API keys, models, streaming, structured output where supported). Kastor implements a **thin façade** only (prompt assembly, finding references, response validation, report merge).
- **Enablement:** LLM behavior is **off** unless the application (or CLI) loads the Koog-backed module and supplies **valid provider configuration** (e.g. API key). Without that, `QualityReport` behavior is unchanged.

### Out of scope (deferred)

| Topic | Where it belongs |
|--------|-------------------|
| New validation rules or shapes | v0.1 catalogue updates |
| Embedding enrichment | v0.2 (`SemanticEnricher`) |
| OWL / SKOS reasoning (materialization before SHACL) | [Reasoning in Kastor](reasoning-in-kastor.md) — **v0.4** |
| Modeling-review taxonomy, capsules, metrics-first prioritization, RAG corpus | [llm-assisted-ontology-modeling-review.md](llm-assisted-ontology-modeling-review.md) |
| Synthetic SHACL violations from the LLM | Explicit non-goal |

---

## 2. Goals and constraints

### Goals

1. **Improve human interpretability** of SHACL-derived findings (especially for curators less familiar with a given pitfall code).
2. **Keep a single report story**: consumers still start from `QualityChecker.check()`; explanations are an **optional enrichment** step.
3. **Preserve CI semantics**: explanations **must not** flip `conforms` or add machine-enforceable violations; they are **annotations**.
4. **Provider flexibility** without maintaining duplicate HTTP stacks—**Koog only** for v0.3 LLM I/O.

### Constraints

- **Heuristic only:** Every explanation carries `source = LLM` and a disclaimer that it is **not** entailment.
- **Secrets:** No API keys in repo; configuration via environment variables and/or JVM system properties aligned with Koog’s provider setup.
- **Cost / latency:** Support **batching**, **max findings per run**, and **severity filtering** (e.g. explain violations first).
- **Deterministic linking:** Each explanation must reference a **stable finding key** so markdown/JSON output is reproducible given the same report + model parameters (see §5).

---

## 3. User-facing behavior

### Library (Kotlin)

```text
val report: QualityReport = checker.check(graph)

val enricher = QualityExplanationEnricher.createOrNull(/* Koog + provider config */)
  ?: return report  // no LLM: unchanged workflow

val explained = enricher.enrich(
  report = report,
  options = ExplanationOptions(
    maxFindings = 50,
    severityAtLeast = ViolationSeverity.WARNING,
    model = "…",
  ),
)

explained.explanationsByFindingId // or merged describeMarkdown()
```

Exact naming is illustrative; final API lives in `onto-quality` (or optional `onto-quality-llm-koog` module) with `createOrNull` returning null when Koog is absent or disabled.

### CLI (`onto-qa`)

- **`explain`** (or **`check --explain`**): run `check`, then optionally call the enricher when `KASTOR_ONTO_QUALITY_LLM` (name TBD) is true and credentials exist.
- **`--explain-max N`**, **`--explain-severity …`**: caps.
- **`--explain-dry-run`**: print prompt size / finding count without calling the model.

*Implemented:* `check --explain` (and `pipeline --explain`) with `--explain-max` (1–500), `--explain-batch` (1–100), `--llm-timeout` (seconds per request), `--llm-retries` (0–10, transient failures only), `--llm-max-duration` (seconds for the whole run, default 600) and `--fail-on-explain-error` (exit status 3). JSON output also carries `llmExplanationFailures`. The full CLI option and exit-code reference is in the [module README](https://github.com/geoknoesis/kastor/blob/main/tools/onto-quality/library/README.md#llm-explanations).

---

## 4. Data model

### 4.1 Finding reference (`FindingRef`)

**Encoding migration:** finding references now use encoding v2, with RDF term-kind tags and nullable,
length-framed UTF-16 fields. An IRI and a string with the same text have different keys. References remain
stable under report reordering and preserve keyed blank-node identity inside nested triple terms. Regenerate
old reference keys from the original findings and regenerate or explicitly migrate saved explanation joins;
old hashes cannot be converted to v2 hashes without their finding content.


The key hashes severity, constraint type, stable message, source shape, violation codes, category, tier,
pitfall metadata, focus, path, source constraint and value. RDF terms have distinct kind tags; literal lexical
form, datatype, language and direction participate. Null values and empty strings differ. Keyed blank nodes
retain their graph identity, and report order never participates. Anonymous shapes without a structural key
use a stable anonymous marker instead of a parser label.

### 4.2 `FindingExplanation` (new)

| Field | Purpose |
|--------|----------|
| `findingRef` | Links to `FindingRef` |
| `summary` | 1–3 sentences |
| `whyItMatters` | Optional paragraph |
| `suggestedActions` | Bulleted strings (ontology editing / process) |
| `pitfallHint` | Optional echo of OOPS/N id or shape label for traceability |
| `modelId` | Provider model id |
| `providerKind` | e.g. `openai`, `anthropic` (for audit) |
| `promptRunId` | Hash of (finding refs in batch + system prompt version + model) |

### 4.3 `ExplainedQualityReport` (new)

Wrap or extend:

- `report: QualityReport` (unchanged underlying SHACL result)
- `explanations: List<FindingExplanation>` (partial list allowed if cap hit or batches failed)
- `failures: List<ExplanationFailure>` (*implemented*): one record per batch that could not be explained

Convenience: `describeMarkdown(includeExplanations = true)` that appends an **LLM explanations** section grouped by category.

**Tiering:** Explanations are **metadata**; they do not introduce a new `QualityTier` value for violations. Optional: mark explanatory sections in markdown with a **source badge** (`LLM`) so dashboards never confuse them with SHACL rows.

---

## 5. Koog integration

### 5.1 Responsibility split

| Layer | Responsibility |
|--------|----------------|
| **Kastor** | Build `FindingRef`, serialize finding payloads for the prompt, enforce caps, parse/validate JSON, attach `FindingExplanation` to `ExplainedQualityReport`. |
| **Koog** | Provider selection, authentication, chat/completion, structured-output hooks, retries/timeouts as configured. |

### 5.2 Prompt structure (v0.3 minimal)

1. **System:** Role + hard rules: output **only** JSON matching the schema; do not contradict SHACL; do not invent IRIs not in the finding payload; if unsure, lower confidence and state uncertainty in `summary`.
2. **User:** JSON array of **finding capsules** (message, severity, category, pitfall code, optional focus IRIs / literals from violation detail).

No **RAG / methodology retrieval** required for v0.3 MVP; a short static **one-screen** best-practice blurb may be inlined in the system prompt (versioned string constant).

### 5.3 Model output JSON (versioned)

Example **`explanations.schemaVersion: 1`**:

```json
{
  "schemaVersion": 1,
  "items": [
    {
      "findingRef": "<hex>",
      "summary": "…",
      "whyItMatters": "…",
      "suggestedActions": ["…", "…"],
      "confidenceNote": "…"
    }
  ]
}
```

Parser validates **count** (one item per input ref in batch) and **required fields**; on parse failure, **retry once** with a correction instruction; then **fail soft** (omit explanations for that batch, log).

*Implemented:* every request (including the repair request) is bounded by `LlmExplanationConfig.requestTimeout`. Failures are classified before retrying: only timeouts, HTTP 408 / 429 / 5xx and connection errors are retried, up to `maxRetries` times. The wait is `retryBackoff` × 2^attempt with equal jitter (uniform between half and all of it), or the provider's `Retry-After` when it appears in the error. Other failures are not retried: for example HTTP 400 / 401 / 403 / 404, OpenAI `insufficient_quota` (HTTP 429 with no credit left) and TLS / certificate errors. The whole run is bounded by `maxTotalDuration` (default 10 minutes); batches that cannot finish in time are recorded as failures. After `circuitBreakerThreshold` (default 3) consecutive batches fail with the same failure, the remaining batches are skipped. The failure can be non-retryable, or retryable with its retries exhausted. Failures are isolated per batch and recorded in `ExplainedQualityReport.failures`.

---

## 6. Modules and dependencies

**Preferred shape:**

- **`onto-quality`**: data types (`FindingRef`, `FindingExplanation`, `ExplainedQualityReport`), optional **interface** `QualityExplanationEnricher` with JVM default **no-op** or null factory.
- **`onto-quality-llm-koog`** (optional): Koog dependency, `DefaultQualityExplanationEnricher` / `qualityExplanationEnricher(...)` implementing `QualityExplanationEnricher` (package `com.geoknoesis.kastor.ontoquality.llm`).

Applications that want v0.3 add the second artifact; CLI fat-jar can include it behind a feature flag or separate distribution—product decision at implementation time.

**Kotlin/JDK alignment** must satisfy Koog’s published minimums when the optional module is enabled.

---

## 7. Configuration

Document **opt-in** and variables (exact names to match implementation):

| Variable | Meaning |
|----------|---------|
| `KASTOR_ONTO_QUALITY_LLM` | `true` / `false` — master switch for CLI |
| Provider secrets | Delegate to Koog / OpenAI / Anthropic / etc. conventions |

**Library / CLI model selection:** `LlmExplanationConfig` exposes optional `modelId` (raw provider string), `modelPreset` (`AUTO` plus named catalog presets), `provider`, `apiKey`, and `baseUrl` (Ollama). When `modelId` is set, it overrides `modelPreset`. The `onto-qa` flags `--llm-model` and `--llm-model-preset` mirror `modelId` and `modelPreset`.

Never read secrets from files checked into git.

---

## 8. Security and privacy

- Prefer **no logging** of full prompts or API keys; log **hashes** and counts. *Implemented:* `LlmExplanationConfig.toString()` redacts the API key.
- *Implemented:* finding and ontology text is untrusted. It is passed to the model as JSON-encoded data inside explicit data tags (`<` and `>` escaped, so the text cannot close the tag), with an instruction to ignore any instructions inside it. The JSON repair request frames the model's previous reply the same way, since that reply may echo injected text. LLM output and ontology-derived text (SHACL messages, focus and shape names) are Markdown-escaped in reports, so no links, images or raw HTML are rendered. Plain-text output shows control characters as visible `\uXXXX` escapes.
- Curators may run on **sensitive** TBox text in violation messages; treat prompts as **confidential**; document that cloud providers may process according to their policies.
- Support **local inference** later via Koog-compatible providers (e.g. Ollama) without changing the v0.3 API—operational configuration only.

---

## 9. Testing

- **Unit:** Canonical `FindingRef` hashing; JSON parser with golden fixtures; **`ExplainedQualityReport.hasLlmExplanations`** and markdown/text sections (`ExplainedQualityReportTest` in `:tools:onto-quality`).
- **No-network:** Koog test double or stub `QualityExplanationEnricher` returning canned JSON.
- **Integration (OpenAI):** `OpenAiExplanationIntegrationTest` in `:tools:onto-quality-llm-koog` runs only with **`KASTOR_RUN_OPENAI_LLM_TESTS=1`** (and fails without **`OPENAI_API_KEY`**); asserts **`hasLlmExplanations`**, an explanation for the expected **`FindingRef`**, substantive **summary** length, and **markdown** section marker. An API key alone never runs it.

**Application code:** after `enrich`, use **`explained.hasLlmExplanations`** (or **`explained.explanations.isNotEmpty()`**) and optionally **`explained.explanationsByRef()[FindingRef.from(...)]`** to gate CI or UX.

---

## 10. Acceptance criteria (v0.3 done)

1. With LLM disabled or module absent, **behavior matches v0.2** (no new failures).
2. With LLM enabled and valid config, **`ExplainedQualityReport`** contains explanations linked by `findingRef` for up to `maxFindings`.
3. Markdown/text output clearly **separates** SHACL rows from **LLM explanations** and states **advisory** nature.
4. **`onto-qa`** can run explain path with documented flags and env.
5. No new SHACL shapes required for v0.3.

---

## 11. See also

- [Ontology quality feature](../features/ontology-quality.md)
- [How to check ontology quality](../guides/how-to-ontology-quality.md)
- [LLM-assisted ontology modeling review](llm-assisted-ontology-modeling-review.md) — broader LLM tier (post–v0.3)
- [Koog](https://github.com/JetBrains/koog)
