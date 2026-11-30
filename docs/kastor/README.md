# Kastor RDF Framework

Kastor is a modern Kotlin RDF framework that makes semantic web development accessible, powerful, and enjoyable. Built with Kotlin-first design principles, it provides a natural language DSL, type-safe operations, and pluggable backends.

## Why Kastor (in one sentence)
Use Kastor when you want **domain-first RDF** in Kotlin: pure domain interfaces with a side-channel back to RDF, plus a vocabulary-agnostic DSL that keeps RDF explicit without forcing RDF types into your business code.

## Philosophy & Tradeoffs
**Philosophy**
- **Domain-first, RDF second**: work with pure Kotlin domain interfaces; access RDF through a side-channel when needed.
- **Vocabulary-agnostic core**: no hardcoded vocab assumptions; your vocabularies drive the model.
- **Explicit semantics over magic**: the DSL avoids hidden inference; validation and reasoning are explicit.
- **Provider-agnostic**: swap Jena, RDF4J, Memory, or SPARQL without changing your app model.

**Anti-goals**
- Not a triple store or RDF database.
- Not a SPARQL engine (it integrates with providers that are).
- Not an ontology reasoner beyond provider capabilities.

**Comparison (neutral)**
| Concern | Kastor | Jena / RDF4J / rdflib |
|---|---|---|
| Domain objects without RDF dependencies | ✅ | ❌ |
| Side-channel RDF access | ✅ | ❌ (typically direct RDF types) |
| Vocabulary-agnostic DSL | ✅ | ⚠️ (varies) |
| Provider-agnostic core API | ✅ | ❌ (engine-specific APIs) |

For a deeper explanation, see the [Design Philosophy](philosophy.md) page.

**Contributors:** Gradle modules and dependency layers are summarized in [Repository architecture](concepts/architecture.md). **Roadmap, status, and quality:** [Project](project/index.md).

**Reading the docs:** [How documentation fits together](getting-started/documentation-guide.md) · [Glossary](concepts/glossary.md).

## 🌟 Features

**New:** [**Kastor in 5 minutes**](getting-started/kastor-in-5-minutes.md) — one page of examples covering the core API, providers, SPARQL, SHACL 1.2, Kastor Gen, and quality tooling.

### **Core Capabilities**
- **Natural Language DSL**: `person has name with "Alice"` instead of verbose RDF APIs
- **Type Safety**: Compile-time validation and type-safe query results
- **Multiple Backends**: Jena, RDF4J, Memory, and SPARQL providers
- **Modern Kotlin**: Leverages Kotlin's strengths with extension functions and sealed classes
- **Performance**: Optimized for speed with streaming and parallel processing

### **Advanced Features**
- **Reasoning**: RDFS, OWL-EL, OWL-RL, and OWL-DL inference
- **SHACL Validation**: Data validation and constraint checking with SHACL 1.2 support
  - SHACL 1.2 Core features (targetWhere, shape targets, singleLine, reifierShape)
  - SHACL 1.2 SPARQL Extensions (SPARQL-based constraints)
- **Ontology Quality (`onto-quality`)**: Bundled OWL/SKOS/data-quality SHACL catalogues, optional embedding-based semantic tier, and OOPS!-aligned pitfall metadata — see [Ontology Quality](features/ontology-quality.md)
- **Transactions**: ACID compliance for data integrity
- **Repository Management**: Multi-repository setup and federation
- **[Kastor Gen](../kastor-gen/README.md)**: Code generation from ontologies (SHACL / JSON-LD, KSP, Gradle plugin)

## 🚀 Quick Start

### 5-Minute Setup

> **Not yet on Maven Central.** Kastor artifacts are not published yet. Build from source and install locally with `./gradlew publishToMavenLocal` (then add `mavenLocal()` to your repositories), or use a composite build with [explicit artifact substitutions](getting-started/installation.md#consume-the-development-source). The version shown (`0.3.0-SNAPSHOT`) is defined once in the root `gradle.properties`.

```kotlin
// Add to your build.gradle.kts
dependencies {
    implementation("com.geoknoesis.kastor:rdf-core:0.3.0-SNAPSHOT")
    implementation("com.geoknoesis.kastor:rdf-jena:0.3.0-SNAPSHOT") // or rdf-rdf4j
    // Optional: Kotlin `select {}` → rdf-sparql-lang; `shacl {}` / Rdf.shacl → rdf-shacl-dsl
}
```

### Your First RDF Program

```kotlin
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.FOAF

fun main() {
    // Create a repository
    val repo = Rdf.memory()
    
    // Add some data using natural language DSL
    repo.add {
        val alice = iri("http://example.org/alice")
        alice has FOAF.name with "Alice Johnson"
        alice has FOAF.age with 30
        alice has FOAF.mbox with "alice@example.org"
        alice `is` FOAF.Person
    }
    
    // Query the data
    val results = repo.select(SparqlSelectQuery("""
        SELECT ?name ?age WHERE {
            ?person ${FOAF.name} ?name .
            ?person ${FOAF.age} ?age .
        }
    """))
    
    results.forEach { binding ->
        println("${binding.getString("name")} is ${binding.getInt("age")} years old")
    }
}
```

## 📚 Documentation Structure

The documentation is organized into four distinct pillars:

- **Getting Started** — installation, first graph, first query
- **Concepts** — RDF mental model and vocabulary fundamentals
- **How‑To Guides** — task‑oriented workflows and recipes
- **Reference** — definitive API and DSL behavior

### **Getting Started**
- **[Getting Started Guide](getting-started/README.md)** - Complete setup and introduction
- **[Quick Start Examples](getting-started/quick-start.md)** - Copy-paste Kotlin examples for immediate success
- **[Java 21 Quick Start](getting-started/java-quickstart.md)** - Pure Java 21 usage with `RdfJava`
- **[Spring Boot 3 Quick Start](getting-started/spring-boot-quickstart.md)** - Spring Boot 3 integration (Java 21 & Kotlin)
- **[Hello World Tutorial](tutorials/hello-world.md)** - Step-by-step first program
- **[How-To Guides](guides/README.md)** - Task-oriented workflows

### **Core Features**
- **[DSL Guide](api/compact-dsl-guide.md)** - Natural language syntax
- **[RDFS DSL Guide](api/rdfs-dsl-guide.md)** - Type-safe RDF Schema vocabulary creation
- **[SKOS DSL Guide](api/skos-dsl-guide.md)** - SKOS schemes, hierarchy, and labels in the triple DSL
- **[PROV-O DSL Guide](api/prov-o-dsl-guide.md)** - PROV-O provenance (generation, use, attribution, time)
- **[Metadata & geometry DSLs](api/metadata-vocabulary-dsls.md)** - DCAT, DCTerms, VoID, GeoSPARQL, OWL-Time in the triple DSL
- **[BFO DSL Guide](api/bfo-dsl-guide.md)** - Readable BFO / RO instance triples (parthood, participation, location)
- **[OWL DSL Guide](api/owl-dsl-guide.md)** - Type-safe OWL 2 ontology creation
- **[SHACL DSL Guide](api/shacl-dsl-guide.md)** - Type-safe SHACL shapes creation (SHACL 1.2 Core & SPARQL Extensions)
- **[Reasoning](features/reasoning.md)** - RDFS, OWL inference capabilities
- **[SHACL Validation](features/shacl-validation.md)** - Data validation and constraints (SHACL 1.2 support)
- **[Ontology Quality](features/ontology-quality.md)** - Ontology pitfall checks with bundled SHACL catalogues and semantic (embedding) tier (`:tools:onto-quality`)
- **[RDF 1.2 Triple Terms](features/rdf-star.md)** - Statements about statements via triple terms and `rdf:reifies` (replaces RDF-star since 0.2.0)

### **Guides**
- **[Provider Overview](providers/README.md)** - Available backends comparison
- **[Performance Guide](advanced/performance.md)** - Optimization strategies
- **[Serialization Formats](advanced/formats.md)** - RDF format support
- **[Best Practices](guides/best-practices.md)** - Usage guidelines and patterns
- **[Extending Kastor](guides/extending.md)** - Custom providers and plugins

### **Resources**
- **[Vocabularies](concepts/vocabularies.md)** - Working with RDF vocabularies
- **[Datasets](concepts/datasets.md)** - Default graph and named graph semantics
- **[RDF Fundamentals](concepts/rdf-fundamentals.md)** - Understanding RDF basics
- **[SPARQL Fundamentals](concepts/sparql-fundamentals.md)** - Query language introduction
- **[Troubleshooting](guides/troubleshooting.md)** - Common issues and solutions
- **[FAQ](guides/faq.md)** - Frequently asked questions

## 🎯 Use Cases

### **Data Catalogs**
Build comprehensive data catalogs with DCAT vocabulary support and validation.

```kotlin
import com.geoknoesis.kastor.rdf.vocab.DCAT
import com.geoknoesis.kastor.rdf.vocab.DCTERMS

val catalog = Rdf.graph {
    val dataset = iri("http://example.org/dataset1")
    dataset `is` DCAT.Dataset
    dataset has DCTERMS.title with "My Dataset"
    dataset has DCTERMS.description with "A sample dataset"
    dataset has DCAT.contactPoint with "admin@example.org"
}
```

### **Knowledge Graphs**
Create and query knowledge graphs with reasoning capabilities.

```kotlin
import com.geoknoesis.kastor.rdf.vocab.FOAF
import com.geoknoesis.kastor.rdf.vocab.RDFS

val graph = Rdf.graph {
    val person = iri("http://example.org/alice")
    val employee = iri("http://example.org/Employee")
    
    person is employee
    employee subclassOf FOAF.Person
}

// Reasoning will infer that Alice is a Person
val reasoner = RdfReasoning.reasoner(ReasonerType.RDFS)
val result = reasoner.reason(graph)
```

### **Data Validation**
Validate data quality with SHACL constraints.

```kotlin
val validation = JenaValidation()
val result = validation.validate(dataGraph, focusNode)

if (result is ValidationResult.Violations) {
    result.items.forEach { violation ->
        println("Validation error: ${violation.message}")
    }
}
```

### **Web Applications**
Integrate with SPARQL endpoints and build web services.

```kotlin
val repo = RdfProviderRegistry.create(
    RdfConfig.of(
        providerId = ProviderId("sparql"),
        variantId = VariantId("sparql"),
        options = mapOf("location" to "https://dbpedia.org/sparql")
    )
)

val results = repo.select(SparqlSelectQuery("""
    SELECT ?name WHERE {
        ?person rdfs:label ?name .
        ?person dbo:birthPlace <http://dbpedia.org/resource/Paris> .
    } LIMIT 10
"""))
```

## 🏗️ Architecture

```
┌─────────────────────────────────────────────────────────────┐
│                    Kastor RDF Framework                     │
├─────────────────────────────────────────────────────────────┤
│  Natural Language DSL  │  Type Safety  │  Modern Kotlin    │
├─────────────────────────────────────────────────────────────┤
│              Core API Layer (rdf-core)                     │
├─────────────────────────────────────────────────────────────┤
│  Reasoning  │  SHACL Validation  │  Repository Manager     │
├─────────────────────────────────────────────────────────────┤
│              Provider Layer (pluggable)                     │
├─────────────────────────────────────────────────────────────┤
│  Memory  │  Jena  │  RDF4J  │  SPARQL  │  Custom Providers │
└─────────────────────────────────────────────────────────────┘
```

## 🔌 Backend Providers

| Provider | Use Case | Persistence | Performance | Features |
|----------|----------|-------------|-------------|----------|
| **Memory** | Development, Testing | ❌ | ⭐⭐⭐⭐⭐ | Fast, Simple |
| **Jena** | Production, TDB2 | ✅ | ⭐⭐⭐⭐ | Full RDF support |
| **RDF4J** | Production, Native | ✅ | ⭐⭐⭐⭐ | Enterprise features |
| **SPARQL** | Remote Data | ✅ | ⭐⭐⭐ | Federation support |

## 🚀 Getting Started Paths

### **New to RDF?**
1. [RDF Fundamentals](concepts/rdf-fundamentals.md) - Learn RDF basics
2. [Getting Started Guide](getting-started/README.md) - Setup and first steps
3. [Hello World Tutorial](tutorials/hello-world.md) - Your first program
4. [DSL Guide](api/compact-dsl-guide.md) - Natural language syntax

### **RDF Expert?**
1. [Provider Overview](providers/README.md) - Choose your backend
2. [Performance Guide](advanced/performance.md) - Optimization strategies
3. [Reasoning](features/reasoning.md) - RDFS, OWL inference capabilities
4. [SHACL Validation](features/shacl-validation.md) - Data validation

### **Application Developer?**
1. [Getting Started Guide](getting-started/README.md) - Quick setup
2. [DSL Guide](api/compact-dsl-guide.md) - Natural language syntax
3. [Provider Overview](providers/README.md) - Backend comparison
4. [Best Practices](guides/best-practices.md) - Production guidelines

## 🌐 Community & Support

### **About Kastor**
**Kastor** is developed by **[GeoKnoesis LLC](https://geoknoesis.com/)**, a company specializing in semantic web technologies and knowledge engineering.

**Main Developer**: **Stephane Fellah** - [info@geoknoesis.com](mailto:info@geoknoesis.com)

### **Getting Help**
- **[GitHub Repository](https://github.com/geoknoesis/kastor)** - Source code and issues
- **[GitHub Discussions](https://github.com/geoknoesis/kastor/discussions)** - Community support
- **[Stack Overflow](https://stackoverflow.com/questions/tagged/kastor)** - Technical questions
- **[FAQ](guides/faq.md)** - Frequently asked questions
- **Direct Contact**: [stephanef@geoknoesis.com](mailto:stephanef@geoknoesis.com)

### **Support & Sponsorship**

**Kastor is open-source and free to use, but maintaining and evolving it requires ongoing effort.**

If Kastor is valuable to you or your organization, your financial support helps ensure:
- ✅ **Continued maintenance** - Bug fixes, security updates, and compatibility with new Kotlin/Jena/RDF4J versions
- ✅ **Feature development** - New capabilities and improvements based on community needs
- ✅ **Custom adaptations** - Priority consideration for features that align with your specific requirements
- ✅ **Long-term sustainability** - Keeping the project active and well-maintained for the community

**Ways to support:**
- 💰 **[GitHub Sponsors](https://github.com/sponsors/geoknoesis)** - Monthly or one-time sponsorship
- ☕ **[Ko-fi](https://ko-fi.com/fellahst)** - One-time donations
- 🏢 **Enterprise Support** - For organizations needing priority support, custom features, or commercial licensing: [stephanef@geoknoesis.com](mailto:stephanef@geoknoesis.com)
- 🌟 **Star the repository** - Help others discover Kastor on [GitHub](https://github.com/geoknoesis/kastor)

**For organizations:** If you're using Kastor in production or need specific features, consider enterprise sponsorship. This helps prioritize your needs and ensures the project continues to evolve in ways that benefit your use case.

## 📄 License

Kastor is open source and available under the [Apache License 2.0](https://github.com/geoknoesis/kastor/blob/main/LICENSE).

---

**Ready to get started?** Check out the [Getting Started Guide](getting-started/README.md) or jump right into [Hello World](tutorials/hello-world.md)!



