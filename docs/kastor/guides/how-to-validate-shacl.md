# How to Validate Data with SHACL

{% include version-banner.md %}

> **Documentation mode: How-to guide.** **Explanation:** what SHACL is for → [SHACL validation feature](../features/shacl-validation.md), [**Glossary**](../concepts/glossary.md) (**shape**, **focus node**). **Reference:** [SHACL DSL](../api/shacl-dsl-guide.md), validators API.

## Problem

You have **data** and **SHACL shapes** as RDF graphs and need a **validation report** (conforms / violations).

## Prerequisites

Add **`com.geoknoesis.kastor:rdf-shacl-validation`** (in this monorepo: **`project(":rdf:shacl-validation")`**) aligned with your other Kastor artifacts:

```kotlin
dependencies {
    implementation("com.geoknoesis.kastor:rdf-shacl-validation:0.3.0-SNAPSHOT")
}
```

Plus **`rdf-core`** and a standard provider (`rdf-jena` / `rdf-rdf4j`) for graphs unless you only use in-memory APIs bundled with tests. If you create shapes with the Kotlin **`shacl { }`** DSL (this guide’s recommended path), add **`rdf-shacl-dsl`** (`com.geoknoesis.kastor:rdf-shacl-dsl`) — see [SHACL DSL Guide](../api/shacl-dsl-guide.md).

## Steps

### Step 1: Create a data graph

```kotlin
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.iri
import com.geoknoesis.kastor.rdf.vocab.FOAF

val dataGraph = Rdf.graph {
    val alice = iri("http://example.org/alice")
    alice has FOAF.name with "Alice Johnson"
    // Missing age on purpose to trigger a violation
}
```

### Step 2: Create a shapes graph

You can create shapes graphs using either the **SHACL DSL** (recommended) or manual RDF triples.

### Using SHACL DSL (Recommended)

```kotlin
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.shacl.dsl.*
import com.geoknoesis.kastor.rdf.vocab.FOAF
import com.geoknoesis.kastor.rdf.vocab.XSD

val shapesGraph = shacl {
    nodeShape("http://example.org/shapes/PersonShape") {
        targetClass(FOAF.Person)
        
        property(FOAF.age) {
            minCount = 1
            datatype = XSD.integer
        }
    }
}
```

Complete DSL syntax and constraints → **Reference:** [SHACL DSL Guide](../api/shacl-dsl-guide.md).

### Using Manual RDF (Alternative)

```kotlin
import com.geoknoesis.kastor.rdf.bnode
import com.geoknoesis.kastor.rdf.int
import com.geoknoesis.kastor.rdf.vocab.FOAF
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.SHACL
import com.geoknoesis.kastor.rdf.vocab.XSD

val shapesGraph = Rdf.graph {
    val shape = iri("http://example.org/shapes/PersonShape")
    val propertyShape = bnode("ageShape")

    shape - RDF.type - SHACL.NodeShape
    shape - SHACL.property - propertyShape

    propertyShape - SHACL.path - FOAF.age
    propertyShape - SHACL.minCount - int(1)
    propertyShape - SHACL.datatype - XSD.integer
}
```

### Step 3: Validate the data

```kotlin
import com.geoknoesis.kastor.rdf.shacl.ShaclValidation

val validator = ShaclValidation.validator()
val report = validator.validate(dataGraph, shapesGraph)

println("Valid: ${report.isValid}")
report.violations.forEach { violation ->
    println(violation.message)
}
```

## Validation

You should see a failed conformance with at least one violation message, for example:

```
Valid: false
Property 'http://xmlns.com/foaf/0.1/age' has 0 values, but minimum is 1
```

## Troubleshooting

- **Classpath / missing validator** — ensure `rdf-shacl-validation` plus `rdf-core` and a provider are dependencies.
- **`isValid` is false but there are no errors** — `isValid` is SHACL `sh:conforms`, so by default Warning and Info results also make it false. Use `report.hasViolations` for a Violation-only check. To make the native engine itself ignore those severities, set `ValidationConfig.conformanceDisallows`; see [Conformance semantics](../features/shacl-validation.md#conformance-semantics).
- **A result with `isUndefinedRecursion == true` says a recursive shape dependency is undefined** — a shape depends on itself through `sh:not`, `sh:xone`, `sh:qualifiedMaxCount` or disjoint qualified value shapes. SHACL gives such a cycle no answer. Restructure the shapes so the recursion goes only through monotone operators (`sh:node`, `sh:and`, `sh:property`, `sh:or`, `sh:someValue`, `sh:qualifiedMinCount`); those cycles conform when the data is valid. With `strictMode = true`, this case throws instead. See [Recursive shapes](../features/shacl-validation.md#recursive-shapes).
- **A result with `isPatternTimeout` says a `sh:pattern` could not be evaluated on one value** — the pattern used up its budget, `ValidationConfig.patternTimeout`, which is counted in steps of the regular expression engine and so does not depend on the machine. Patterns run on a linear-time engine, so this takes a very long value. The value is not accepted, the rest of the data is validated as usual, and the message names the pattern. Bound the value with `sh:maxLength`, or raise the budget. With `strictMode = true`, this case throws instead.
- **A pattern accepted by Jena or RDF4J is rejected with `Invalid sh:pattern`** — it uses `java.util.regex` syntax whose meaning would change under XPath rules: class intersection `&&`, nested classes, an inline flag group in the middle of the pattern or a scoped one (`a(?i)b`, `(?i:…)`), a `]` right after `[`; or a construct the linear-time engine cannot evaluate: a back-reference (`\1`), a lookaround, an atomic group, a possessive quantifier, `\b`. The `rdf4j` provider also refuses a `sh:pattern` under `sh:or`, `sh:and`, `sh:xone`, `sh:not` or `sh:qualifiedValueShape`, which `ShaclSail` would run with `java.util.regex`; use the native engine. Use XML Schema class subtraction, `sh:flags` and `\]`. A leading `(?i)`, script names such as `\p{IsLatin}` and POSIX classes such as `[[:alpha:]]` are accepted; see [Pattern constraints](../api/shacl-dsl-guide.md#pattern-constraints).
- **A report-level warning says an `owl:imports` was not resolved** — imports are resolved offline: put the imported graph in `DatasetValidationConfig.auxiliaryGraphs` under the imported IRI. The shapes of an unresolved import are not validated.
- **`UnsupportedShaclOperationException`** — `parallelValidation` / `streamingMode` are not supported by the native engine, and neither are `validate(graph, List<ShaclShape>)` and `validateConstraints` with a non-empty list. Pass the shapes as an RDF graph.
- **`sh:sparql` constraints fail with `ShaclValidationException`** — add `rdf-jena` or `rdf-rdf4j` to the runtime classpath; SHACL-SPARQL needs a SPARQL engine.
- **`ShaclValidationException: SHACL compile failed: Unsupported SHACL feature(s) ...`** — the shapes use constructs the native engine cannot evaluate: SPARQL expressions at `sh:targetWhere`, a blank node at a node expression position that is no node expression of the library, a function called from SPARQL that has no node expression body, and similar. SPARQL constraint components, SHACL 1.2 node expressions (the `shnex:` library, `sparql:` functions, custom functions, `sh:expression`, computed `sh:nodeByExpression`, computed constraint parameters) and SHACL functions with a SPARQL or `shnex:` body are supported. The cause is an `UnsupportedShaclFeatureException` whose `features` lists the categories. Set `ValidationConfig(unsupportedFeatures = UnsupportedFeatureHandling.IGNORE_WITH_WARNING)` to skip them; each skipped construct is listed in `report.warnings`. See [Unsupported features](../features/shacl-validation.md#unsupported-features).
- **The cause is `SparqlPreBindingRestrictionException`** — a SHACL-SPARQL query uses `MINUS`, `SERVICE`, a `VALUES` that mentions a pre-bound variable, or re-binds a pre-bound variable with `AS`. Rewrite the query. Sub-queries need not project `$this`, but if a blank node is the value of a pre-bound variable used inside a sub-select that does not project it, validation throws `ShaclValidationException`.
- **`ShapeCompileException` names an `sh:prefix`** — the prefix is not a SPARQL prefix name (a letter, then letters, digits, `_`, `-` or `.`, not ending in `.`; or empty). Rename it.
- **`maxRecursionDepth` exceeded** — the limit applies only to deeply nested **non-recursive** shapes. Raise `ValidationConfig.maxRecursionDepth` (default `64`). Recursive shapes are not bound by it.
- **Unexpected conformance** — check **targets** (`sh:targetClass`, focus nodes) against your instance IRIs; see [SHACL feature](../features/shacl-validation.md).

Prefer the [SHACL DSL](../api/shacl-dsl-guide.md) over hand-authored constraint triples for maintainability.

## Related tasks

- [Create SHACL shapes](how-to-create-shacl-shapes.md)
- [Check ontology quality](how-to-ontology-quality.md)
- [Parse RDF](how-to-parse-rdf.md)

