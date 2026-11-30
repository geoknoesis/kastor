# Quick start: write and query a graph

{% include version-banner.md %}

This tutorial creates a local Jena repository, writes one person's name and age,
checks a SELECT result, and closes the repository. It requires an installed JDK 21
and the repository's Kotlin/Gradle toolchain.

## Dependencies

Kastor's current development artifacts are not on Maven Central. Build the matching
checkout with `./gradlew publishToMavenLocal`, then use `mavenLocal()` in the
consumer, or use the explicit composite substitution described in
[installation](installation.md). Do not assume a public snapshot repository exists.

```kotlin
plugins {
    kotlin("jvm") version "2.4.21"
    application
}
repositories {
    mavenLocal()
    mavenCentral()
}
dependencies {
    implementation("com.geoknoesis.kastor:rdf-core:0.3.0-SNAPSHOT")
    implementation("com.geoknoesis.kastor:rdf-jena:0.3.0-SNAPSHOT")
}
kotlin { jvmToolchain(21) }
application { mainClass.set("MainKt") }
```

## Complete application

Save this as `src/main/kotlin/Main.kt`. It needs no endpoint, credentials or network
data. The query checks a result value rather than depending on output ordering.

<!-- doc-example: core-quickstart -->
```kotlin
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.FOAF

fun main() {
    Rdf.repository { providerId = "jena"; variantId = "memory" }.use { repository ->
        val alice = Iri("urn:example:alice")
        repository.transaction {
            add {
                alice has FOAF.name with "Alice"
                alice has FOAF.age with 30
            }
        }
        repository.readTransaction {
            // Consume and verify rows inside the read scope.
            val rows = select(SparqlSelectQuery(
                "SELECT ?name WHERE { <urn:example:alice> ${FOAF.name} ?name }"
            ))
            check(rows.toList().map { it.getString("name") } == listOf("Alice"))
        }
        println("Verified Alice")
    }
}
```

Run `./gradlew run` (PowerShell: `.\gradlew.bat run`). Expected output includes
`Verified Alice`. A logging-binding warning is independent of the assertion.

## Use RDF4J instead

Replace the `rdf-jena` dependency with `rdf-rdf4j` at the same version and choose
`providerId = "rdf4j"`. The bundled `memory` provider is graph-only and has no
SPARQL engine; it is a separate explicit selection. See
[provider capabilities](../providers/provider-comparison.md).

## Common failures

| Symptom | Check |
|---|---|
| Snapshot dependency cannot be resolved | Install the matching source build or configure explicit composite substitution. |
| No matching JDK | Install JDK 21 and enable its discovery by Gradle. |
| No SPARQL-capable provider | Add the runtime provider artifact; `rdf-core` alone is not a query engine. |
| Query fails | Confirm graph scope and query/literal syntax; inspect the provider exception. |

## Next steps

- [Named graphs](../guides/how-to-named-graphs.md)
- [Datasets](../guides/how-to-use-datasets.md)
- [Transactions](../guides/how-to-transactions.md)
- [SPARQL bindings and scoped rows](../guides/how-to-sparql-bindings-and-flows.md)
- [Kastor Gen](../../kastor-gen/README.md)
