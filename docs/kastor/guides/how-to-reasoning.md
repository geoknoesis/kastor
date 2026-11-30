# How to Perform RDFS Reasoning

{% include version-banner.md %}

> **Documentation mode: How-to guide.** **Explanation:** [Reasoning feature](../features/reasoning.md), [RDFS](https://www.w3.org/TR/rdf-schema/) (external). **Reference:** `RdfReasoning`, `ReasonerType`.

## Problem

Given an asserted graph, obtain **inferred triples** under **RDFS** (or another supported profile) for downstream querying or validation.

## Prerequisites

```kotlin
dependencies {
    implementation(platform("com.geoknoesis.kastor:kastor-bom:0.3.0-SNAPSHOT"))
    implementation("com.geoknoesis.kastor:rdf-core")
    implementation("com.geoknoesis.kastor:rdf-reasoning")
}
```

The **`reasoning`** artifact gives you **`RdfReasoning`**, **`ReasonerType`**, and the built-in **memory** reasoner provider.

If you use **Jena** or **RDF4J** on the classpath and want their **`RdfReasonerProvider`** implementations (SPI discovery or direct **`JenaReasonerProvider`** / **`Rdf4jReasonerProvider`** types), add:

```kotlin
    implementation("com.geoknoesis.kastor:rdf-jena-reasoning")   // optional, with rdf-jena (RDFS, OWL_MICRO, OWL_RL, CUSTOM)
    implementation("com.geoknoesis.kastor:rdf-rdf4j-reasoning") // optional, with rdf-rdf4j (RDFS via SchemaCachingRDFSInferencer)
```

These are **not** transitive from **`rdf-jena`** / **`rdf-rdf4j`** alone—see [Repository architecture — Dependency profiles](../concepts/architecture.md#dependency-profiles-gradle).

If you need **OWL 2 DL** reasoning with **HermiT**, add `com.geoknoesis.kastor:rdf-reasoning-hermit:0.3.0-SNAPSHOT` explicitly **with a version**. `rdf-reasoning-hermit` is intentionally **excluded from `kastor-bom`** because its runtime dependencies carry LGPL-3.0 (HermiT), LGPL-2.1(+) (GNU Trove, GNU Getopt), and dual LGPL-3.0/Apache-2.0 (OWL API); review `NOTICE` and `META-INF/LGPL-DEPENDENCIES-NOTICE` before opting in.

## Steps

### Step 1: Build a graph with class hierarchy

```kotlin
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.iri
import com.geoknoesis.kastor.rdf.vocab.FOAF
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.RDFS

val graph = Rdf.graph {
    val employee = iri("http://example.org/Employee")
    val person = FOAF.Person
    val alice = iri("http://example.org/alice")

    employee - RDFS.subClassOf - person
    alice - RDF.type - employee
}
```

### Step 2: Run the reasoner

```kotlin
import com.geoknoesis.kastor.rdf.reasoning.RdfReasoning
import com.geoknoesis.kastor.rdf.reasoning.ReasonerConfig
import com.geoknoesis.kastor.rdf.reasoning.ReasonerType
import java.time.Duration

// Uses ReasonerConfig.forType(ReasonerType.RDFS) and selects the highest-priority provider
// on the classpath (Jena 50 > RDF4J 40 > built-in Memory -100).
val reasoner = RdfReasoning.reasoner(ReasonerType.RDFS)
val result = reasoner.reason(graph)

println("Inferred triples: ${result.inferredTriples.size}")

// Or bound execution explicitly with validated ReasonerConfig limits
// (timeout and materializationThreshold must both be strictly positive > 0):
val boundedReasoner = RdfReasoning.reasoner(
    ReasonerConfig(
        reasonerType = ReasonerType.RDFS,
        timeout = Duration.ofSeconds(30),
        materializationThreshold = 100_000L
    )
)
val boundedResult = boundedReasoner.reason(graph)
```

### Step 3: Check for inferred types

```kotlin
val alice = iri("http://example.org/alice")
val person = FOAF.Person
val rdfType = RDF.type

val inferredPerson = result.inferredTriples.any { triple ->
    triple.subject == alice && triple.predicate == rdfType && triple.obj == person
}

println("Alice inferred as Person: $inferredPerson")
```

## Validation

```
Inferred triples: 1
Alice inferred as Person: true
```

## Troubleshooting

- **Empty inferences** — confirm `rdfs:subClassOf` / `rdf:type` edges use the vocab IRIs you expect; OWL-heavy ontologies may need `OWL_MICRO` / `OWL_RL` (Jena) or `OWL_DL` / `HERMIT` (`rdf-reasoning-hermit`, opt-in LGPL) (**Reference:** [Reasoning feature](../features/reasoning.md)).
- **`IllegalArgumentException` on config or inference** — `ReasonerConfig.timeout` and `ReasonerConfig.materializationThreshold` must be strictly positive (`> 0`). The same exception is raised if the inferred closure exceeds `materializationThreshold`, if `enabledRules` selects a subset on RDF4J (which requires all four RDFS rule groups), or if `customRules` is supplied to a provider without `supportsCustomRules`.
- **`IllegalStateException` on timeout** — reasoning exceeded `ReasonerConfig.timeout` (or the thread was interrupted). Raise `timeout` or partition the input graph.

## Related tasks

- [Validate with SHACL](how-to-validate-shacl.md) (after materializing if your pipeline merges inferences into the data graph)
- [Ontology quality](how-to-ontology-quality.md)
