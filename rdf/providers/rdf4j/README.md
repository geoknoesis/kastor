# Kastor RDF4J provider

This module implements Kastor's `RdfRepository` API over RDF4J. Its Maven artifact
is `com.geoknoesis.kastor:rdf-rdf4j`; its Gradle project is `:rdf:rdf4j`. The
[provider guide](../../../docs/kastor/providers/rdf4j.md) documents variants,
inference, validation, lifecycle and sandbox behavior.

## Complete local example

The example requires `rdf-core` and `rdf-rdf4j` from the same Kastor build.
Repositories own their resources; close them with `use`.

<!-- doc-example: rdf4j-named-graph -->
```kotlin
import com.geoknoesis.kastor.rdf.*

fun main() {
    Rdf.repository { providerId = "rdf4j"; variantId = "memory" }.use { repository ->
        val name = Iri("urn:example:books")
        repository.transaction {
            createGraph(name)
            editGraph(name).addTriple(RdfTriple(
                Iri("urn:example:book"), Iri("urn:example:title"), Literal("Sample Book")
            ))
        }
        check(repository.getGraph(name).size() == 1)
        val rows = repository.select(SparqlSelectQuery(
            "SELECT ?title WHERE { GRAPH <urn:example:books> { ?book <urn:example:title> ?title } }"
        ))
        check(rows.first()?.getString("title") == "Sample Book")
    }
}
```

## Graph and dataset API

A repository is already a `Dataset`; there is no `getDataset()` conversion.
Use `defaultGraph`, `getGraph`, `listGraphs`, `createGraph`, `removeGraph`,
`editDefaultGraph` and `editGraph`. To add named-graph data, create the graph and
call its editor's `addTriples`. To clear a graph, use its editor's `clear`.
Repository `clear` clears the dataset. No `Rdf.liveGraph` factory or
`getDefaultGraphStatements` helper is part of this public API.

For a scoped query view use the core `Dataset { ... }` builder, with explicit
default and named graphs; see [dataset semantics](../../../docs/kastor/reference/dataset.md).
The builder is read-only and defines the query dataset, so query text must not
add conflicting `FROM` / `FROM NAMED` clauses.

## Streaming and bounds

Use `withSelectRows` to consume cursor rows inside the callback. Do not return the
sequence or hold provider cursors after the callback closes. The timed overload
is mandatory for callers requiring a query deadline. `SandboxedSelectQuery`
requires native sandbox support and refuses SERVICE/code-loading extensions;
ordinary SELECT does not gain this policy automatically.

Provider work, decoding and working memory still need deployment budgets.
Transactions on native stores provide the documented RDF4J isolation; wrapping an
arbitrary external repository does not establish every native sandbox capability.

## Variants and testing

Use `memory` for in-process examples and `native` with an explicit location for
persistence. Additional RDFS and SHACL variants are listed in the
[provider guide](../../../docs/kastor/providers/rdf4j.md#repository-variants).
RDF4J inference here is RDFS; do not infer OWL reasoning support from the store.

From the repository root:

```bash
./gradlew :rdf:rdf4j:test
```

Tests cover graph/query behavior, scopes, transaction stamps and RDF term handling.
See [release contracts](../../../docs/reference/release-contract.md) for the
provider guarantees and explicit limitations of this source version.
