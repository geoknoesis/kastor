# Migrating from 0.2.x to the 0.3 Line

{% include version-banner.md %}

> **Documentation mode: How-to guide (upgrade).** **Reference:** [CHANGELOG](https://github.com/geoknoesis/kastor/blob/main/CHANGELOG.md), [Hosted KDoc API Reference](https://geoknoesis.github.io/kastor/api/), [Release Contract](../../reference/release-contract.md).

## Problem

Upgrade an existing **0.2.x** codebase to the **0.3 line** (`0.3.0-SNAPSHOT`) cleanly, addressing package reorganizations, removed deprecated members, binary ABI hardening, provider priority ordering, exception hierarchy unification, and module/BOM changes.

## Prerequisites

- **JDK 21+**
- Gradle or Maven build updated to `0.3.0-SNAPSHOT` (see [Installation](../getting-started/installation.md))

## Breaking Changes & Migration Steps

### 1. Package Moves (JPMS Split-Package Elimination)

To eliminate JPMS split packages across all 25 published modules, `:rdf:shacl-dsl` and `:rdf:sparql-lang` moved into dedicated sub-packages.

| Module | Old package (0.2.x) | New package (0.3 line) |
|---|---|---|
| `:rdf:shacl-dsl` | `com.geoknoesis.kastor.rdf.shacl` | `com.geoknoesis.kastor.rdf.shacl.dsl` |
| `:rdf:sparql-lang` | `com.geoknoesis.kastor.rdf.sparql` | `com.geoknoesis.kastor.rdf.sparql.lang` |

**Before (0.2.x):**

```kotlin
import com.geoknoesis.kastor.rdf.shacl.shacl
import com.geoknoesis.kastor.rdf.sparql.select
import com.geoknoesis.kastor.rdf.sparql.TripleTermPatternAst
```

**After (0.3 line):**

```kotlin
import com.geoknoesis.kastor.rdf.shacl.dsl.shacl
import com.geoknoesis.kastor.rdf.sparql.lang.select
import com.geoknoesis.kastor.rdf.sparql.lang.TripleTermPatternAst
```

---

### 2. `:rdf:sparql-contract` Internalized

`:rdf:sparql-contract` is now an internal `implementation` dependency of `:rdf:core` under `com.geoknoesis.kastor.rdf.sparql.internal`. Query marker types (`SparqlSelectQuery`, `UpdateQuery`, etc.) live directly in `:rdf:core` (`com.geoknoesis.kastor.rdf`).

**Before (0.2.x) — Gradle:**

```kotlin
dependencies {
    implementation("com.geoknoesis.kastor:rdf-core:0.3.0-SNAPSHOT")
    implementation("com.geoknoesis.kastor:rdf-sparql-contract:0.3.0-SNAPSHOT") // remove
}
```

**After (0.3 line) — Gradle:**

```kotlin
dependencies {
    implementation("com.geoknoesis.kastor:rdf-core:0.3.0-SNAPSHOT")
}
```

Update any imports of query marker types to `com.geoknoesis.kastor.rdf.*`:

```kotlin
import com.geoknoesis.kastor.rdf.SparqlSelectQuery
import com.geoknoesis.kastor.rdf.UpdateQuery
```

---

### 3. Removed Deprecated and No-Op Fields

Previously deprecated no-op configuration fields and unused constants have been removed:

- **`ValidationConfig`**: removed `batchSize`, `enableExplanations`, `enableSuggestions`, `validateInactiveShapes`, `customParameters`, and `streaming`.
- **`MetricsConfig`**: removed `includeSubPropertyMetrics`.
- **`Rdf4jValidation`**: removed `MAX_CACHED_GRAPHS`.

**Before (0.2.x):**

```kotlin
val config = ValidationConfig(
    maxViolations = 100,
    batchSize = 500,
    enableExplanations = true,
    streaming = false,
)

val metrics = MetricsConfig(
    maxDepthCap = 50,
    includeSubPropertyMetrics = true,
)
```

**After (0.3 line):**

```kotlin
val config = ValidationConfig(
    maxViolations = 100,
)

val metrics = MetricsConfig(
    maxDepthCap = 50,
)
```

---

### 4. Non-`data` Immutable Value & Configuration Classes

Evolving public configuration, capability, result, and report classes across `:rdf:core`, `:rdf:reasoning`, `:rdf:shacl-validation`, and `tools/onto-quality*` (such as `RdfConfig`, `RdfVariant`, `ProviderCapabilities`, `ValidationConfig`, `ValidationReport`, `ReasoningConfig`, and `MetricsConfig`) were converted from `data class` to immutable non-`data` classes to preserve binary ABI compatibility as fields evolve.

`equals`, `hashCode`, `toString`, and `copy(...)` remain available, while positional `componentN()` destructuring declarations have been removed.

**Before (0.2.x):**

```kotlin
val (providerId, variantId, options) = config
val (conforms, violations) = report
```

**After (0.3 line):**

```kotlin
val providerId = config.providerId
val variantId = config.variantId
val options = config.options

val conforms = report.conforms
val violations = report.violations
```

---

### 5. `ValidatorRegistry` Priority Ordering Standardized

`ValidatorRegistry` now selects SHACL validator providers **highest `priority()` first**, matching `ProviderRegistry` and `ReasonerRegistry`.

If you registered a custom `ShaclValidatorProvider` expecting lower numeric priority values to win, invert its priority value so higher numbers indicate higher precedence.

**Before (0.2.x):**

```kotlin
class MyCustomValidatorProvider : ShaclValidatorProvider {
    override fun priority(): Int = 1 // previously treated as higher priority than 100
}
```

**After (0.3 line):**

```kotlin
class MyCustomValidatorProvider : ShaclValidatorProvider {
    override fun priority(): Int = 200 // higher number wins over lower priority providers
}
```

---

### 6. Unified Exception Hierarchy (`RdfExtensionException`)

`ShaclValidationException` and `ReasoningException` now extend `RdfExtensionException`, which is a subclass of `RdfException`.

Existing `catch (e: ShaclValidationException)` and `catch (e: ReasoningException)` blocks continue to work unchanged, and a single `catch (e: RdfException)` or `catch (e: RdfExtensionException)` now catches extension failures too.

**Before (0.2.x):**

```kotlin
try {
    validateAndReason(repo)
} catch (e: RdfException) {
    handleRdfError(e)
} catch (e: ShaclValidationException) {
    handleExtensionError(e)
} catch (e: ReasoningException) {
    handleExtensionError(e)
}
```

**After (0.3 line):**

```kotlin
try {
    validateAndReason(repo)
} catch (e: RdfExtensionException) {
    // Handles both ShaclValidationException and ReasoningException
    handleExtensionError(e)
} catch (e: RdfException) {
    handleRdfError(e)
}
```

> **Note:** If you previously had a `catch (e: RdfException)` block *before* a `catch (e: ShaclValidationException)` or `catch (e: ReasoningException)` block, move the more specific catch clauses above `RdfException`.

---

### 7. Deprecated `"memory"` SHACL Validator Alias & `:rdf:reasoning-hermit` BOM Exclusion

1. **`MemoryShaclValidator` and provider id `"memory"` are deprecated** in favor of `NativeShaclValidatorProvider` and provider id `"kastor"`.

   **Before (0.2.x):**

   ```kotlin
   val validator = ValidatorRegistry.get("memory")
   ```

   **After (0.3 line):**

   ```kotlin
   val validator = ValidatorRegistry.get("kastor")
   ```

2. **`:rdf:reasoning-hermit` (LGPL) is excluded from `kastor-bom`** and decoupled from `:tools:onto-quality` so LGPL runtime dependencies do not propagate transitively. If you explicitly opt into HermiT OWL reasoning, declare its version directly on your runtime classpath:

   ```kotlin
   dependencies {
       implementation(platform("com.geoknoesis.kastor:kastor-bom:0.3.0-SNAPSHOT"))
       implementation("com.geoknoesis.kastor:onto-quality")

       // Optional: explicit opt-in to LGPL-licensed HermiT reasoner
       runtimeOnly("com.geoknoesis.kastor:rdf-reasoning-hermit:0.3.0-SNAPSHOT")
   }
   ```

## Validation Checklist

- [ ] Updated `:rdf:shacl-dsl` imports to `com.geoknoesis.kastor.rdf.shacl.dsl.*` and `:rdf:sparql-lang` imports to `com.geoknoesis.kastor.rdf.sparql.lang.*`.
- [ ] Removed direct `:rdf:sparql-contract` dependencies and updated query marker imports to `com.geoknoesis.kastor.rdf.*`.
- [ ] Removed references to deleted `ValidationConfig`, `MetricsConfig`, and `Rdf4jValidation` members.
- [ ] Replaced positional destructuring (`val (a, b) = ...`) on value/config/report classes with property access.
- [ ] Verified custom `ShaclValidatorProvider.priority()` values use higher-is-higher ordering.
- [ ] Ordered `ShaclValidationException` / `ReasoningException` / `RdfExtensionException` catch blocks before `RdfException`.
- [ ] Migrated `"memory"` SHACL validator lookups to `"kastor"`, and added explicit `:rdf:reasoning-hermit` coordinates if HermiT is required.

## Related

- [Migrating from 0.1.x to 0.2 (RDF 1.2)](migrating-to-rdf-1.2.md)
- [Error Handling Guide](error-handling.md)
- [Changelog](https://github.com/geoknoesis/kastor/blob/main/CHANGELOG.md)
