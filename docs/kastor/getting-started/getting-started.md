## Getting Started

{% include version-banner.md %}

> **Documentation mode: Tutorial** — learning-oriented. You follow steps toward a first working setup. For comparisons and philosophy without procedures, see **Explanation:** [Design Philosophy](../philosophy.md), [Benefits](benefits.md). For exact dependency coordinates and JVM rules, see **Reference:** [Installation](installation.md).

> **Not yet on Maven Central.** Kastor artifacts are not published yet. Build from source and install locally with `./gradlew publishToMavenLocal` (then add `mavenLocal()` to your repositories), or use a composite build with [explicit artifact substitutions](installation.md#consume-the-development-source). The version shown (`0.3.0-SNAPSHOT`) is defined once in the root `gradle.properties`.

### Goal

Run Kastor in a Gradle project and obtain an in-memory **repository** you can add triples to.

### Prerequisites

- JDK **21+**
- **Gradle** with Kotlin DSL (see [Installation](installation.md) for detail)

### What you will do

Add dependencies → create `Rdf.memory()` → add triples (DSL or terms) → optional: inspect provider discovery.

### Verify

After **First repository**, running the snippet should complete without errors and give you a usable `RdfRepository`.

### Next steps

- [**Kastor in 5 minutes**](kastor-in-5-minutes.md) — one-page sampler of DSL, SPARQL, providers, SHACL, Gen, and quality tooling  
- [Quick Start](quick-start.md) — longer guided example  
- [RDF Fundamentals](../concepts/rdf-fundamentals.md) — **Explanation**  
- [Core API](../api/core-api.md) — **Reference**

---

<a id="quick-benefits"></a>

## ⚡ Quick Benefits

Before diving in, here's what Kastor gives you:

| Capability | What it helps with |
|---|---|
| Typed terms and graph DSL | Express RDF roles explicitly in Kotlin. |
| Provider seam | Share application-facing operations across supported backends. |
| Explicit runtime validation | Check external graph data instead of assuming Kotlin types validate it. |

No controlled productivity or defect-reduction percentages are established here.

[See detailed benefits →](benefits.md) | [Compare with Jena, RDF4J, rdflib, … →](comparison-with-other-apis.md) | [View code comparisons →](comparisons.md)

## Why Kastor (quick comparison)
Kastor is for **domain-first RDF** in Kotlin: work with pure domain interfaces and reach RDF through a side-channel, with a vocabulary-agnostic DSL that keeps semantics explicit.

| Concern | Kastor | Jena / RDF4J / rdflib |
|---|---|---|
| Domain objects without RDF dependencies | ✅ | ❌ |
| Side-channel RDF access | ✅ | ❌ (typically direct RDF types) |
| Vocabulary-agnostic DSL | ✅ | ⚠️ (varies) |
| Provider-agnostic core API | ✅ | ❌ (engine-specific APIs) |

## Works with Your Existing RDF Infrastructure

**Kastor doesn't replace Jena or RDF4J—it makes them easier to use in Kotlin.**

### For Existing Projects

✅ **Keep your existing infrastructure**: Use your current Jena/RDF4J repositories, stores, and configurations  
✅ **No migration required**: Your data and queries work as-is  
✅ **Gradual adoption**: Use Kastor for new code, keep existing code unchanged  
✅ **Full access**: Reach underlying Jena/RDF4J APIs when needed  

### What Kastor Adds

🎨 **Natural language DSL**: `person has name with "Alice"` instead of verbose Model API calls  
🔒 **Type-safe SPARQL**: Compile-time validated queries with Kotlin-idiomatic builders  
🚀 **Kotlin idioms**: Extension functions, sealed classes, null safety  
🔄 **Provider-agnostic**: Switch between Jena, RDF4J, Memory, or SPARQL endpoints without changing your code  

### Quick Example

```kotlin
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.jena.*
import com.geoknoesis.kastor.rdf.vocab.FOAF
import com.geoknoesis.kastor.rdf.vocab.RDF
import org.apache.jena.rdf.model.Model
import org.apache.jena.rdf.model.ModelFactory

// Your existing Jena Model
val jenaModel: Model = ModelFactory.createDefaultModel()

// Wrap it with Kastor. Reads are strict: a statement Kastor cannot represent
// (e.g. xml:lang="en_US") fails the read; JenaBridge.fromJenaModel(jenaModel, strictRead = false) skips it instead.
val graph = jenaModel.toKastorGraph()

// Now use Kastor's DSL
graph.add {
    val person = iri("http://example.org/alice")
    person has FOAF.name with "Alice"
}

// Or access Jena directly when needed
val underlyingModel = graph.toJenaModel()
```

**Bottom line**: Kastor is a **compatibility layer** that makes RDF programming easier. You keep your existing infrastructure and get a better developer experience.

### Requirements
- JDK 21+
- Gradle with Kotlin plugin

### Install
Add module dependencies based on the provider you want to use. Published artifacts use group `com.geoknoesis.kastor` (see [Installation](installation.md) for the current version line).

Gradle Kotlin DSL:
```kotlin
dependencies {
  implementation("com.geoknoesis.kastor:rdf-core:0.3.0-SNAPSHOT")
  // Choose one or more providers
  implementation("com.geoknoesis.kastor:rdf-jena:0.3.0-SNAPSHOT")
  implementation("com.geoknoesis.kastor:rdf-rdf4j:0.3.0-SNAPSHOT")
  implementation("com.geoknoesis.kastor:rdf-sparql:0.3.0-SNAPSHOT")
}
```

### First repository
```kotlin
import com.geoknoesis.kastor.rdf.Rdf

val repo = Rdf.memory()
```

### Data flow overview

```mermaid
flowchart LR
    A[Create repository] --> B[Add triples]
    B --> C[Query graph]
    C --> D[Process results]
```

### Provider discovery
Providers are discovered via Java `ServiceLoader` on JVM. If you add a provider dependency, it becomes available to `RdfProviderRegistry` and the factory DSL.

```kotlin
import com.geoknoesis.kastor.rdf.RdfProviderRegistry

val providers = RdfProviderRegistry.discoverProviders() // e.g., [JenaProvider, Rdf4jProvider, SparqlProvider]
```

**⚠️ Android/KMP Note**: ServiceLoader may not work on Android or KMP native targets. For these platforms, register providers explicitly:

```kotlin
// For Android/KMP: Register providers explicitly
RdfProviderRegistry.register(JenaProvider())
```

See [Android/KMP Guide](../guides/android-kmp.md) for details.

For tests or isolation, you can supply a custom registry:

```kotlin
val registry = DefaultProviderRegistry(autoDiscover = false)
registry.register(CustomProvider())

val repo = Rdf.repository(registry) {
    providerId = "custom"
    variantId = "memory"
}
```

### Creating RDF Terms

> **Stay in tutorial mode:** this section gives one compact example. Exhaustive literal and DSL variants belong in **Reference:** [API](../api/api-reference.md), [Compact DSL](../api/compact-dsl-guide.md).

The library provides strongly typed functions for creating RDF terms, especially literals. Short aliases are available for common literal types:

```kotlin
import com.geoknoesis.kastor.rdf.*

// IRIs
val personClass = iri("http://example.org/Person")
val nameProperty = iri("http://example.org/name")

// Blank nodes
val person1 = bnode("person1")

// Literals - strongly typed for better safety (short aliases)
val personName = lang("John Smith", "en")      // Language-tagged literal
val personAge = int(30)                       // Typed literal (xsd:integer)
val personHeight = decimal(175.5)             // Typed literal (xsd:decimal)
val personActive = boolean(true)              // Typed literal (xsd:boolean)
val plainText = string("Some text")           // Plain literal (xsd:string)

// Triples
val triple = triple(person1, nameProperty, personName)

// Or use the natural language DSL
val tripleDsl = person1 has nameProperty with personName
```

### Working with QNames

Use QNames for cleaner, more readable code with prefix mappings:

```kotlin
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.DCTERMS
import com.geoknoesis.kastor.rdf.vocab.FOAF
import com.geoknoesis.kastor.rdf.vocab.RDF

val repo = Rdf.memory()

// Add data using QNames
repo.add {
    // Configure prefix mappings
    prefixes {
        "foaf" to FOAF.namespace
        "rdf" to RDF.namespace
        "dcterms" to DCTERMS.namespace
    }
    
    val person = iri("http://example.org/person")
    
    // Use QNames with different syntax styles
    person["a"] = "foaf:Person"                       // Turtle-style "a" alias
    person - "a" - "foaf:Agent"                      // With quotes
    person - a - "foaf:Agent"                        // Without quotes
    person `is` "foaf:Agent"        // Natural language "is" alias
    person - "rdf:type" - "foaf:Person"              // Traditional minus operator
    person["foaf:name"] = "Alice Johnson"             // Bracket syntax
    person has "foaf:age" with 30                     // Natural language
    person has "dcterms:description" with "A person"  // Mixed vocabularies
    
    // Create IRIs from QNames
    val nameIri = qname("foaf:name")
    person - nameIri - "Alice"
    
    // Mix QNames and full IRIs
    person - "foaf:knows" - iri("http://example.org/bob")
    val customProp = iri("http://example.org/customProp")
    person - customProp - "value"
}
```

**Benefits of QNames:**
- **Readability**: Shorter, more readable predicates and types
- **Maintainability**: Change namespace in one place
- **Consistency**: Standard RDF prefix notation
- **Flexibility**: Mix with full IRIs when needed

**Benefits of strongly typed literals:**
- **Type safety**: Prevents invalid combinations (e.g., language + datatype)
- **Clarity**: Intent is explicit in the function name
- **Better IDE support**: Improved autocomplete and documentation
- **Validation**: Constraints enforced at compile time

Use `string(...)`, `lang(...)`, `int(...)`, `decimal(...)`, or `Literal(...)` for explicit literal creation.




