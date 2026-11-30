# Graph-only memory provider

The bundled `memory` provider stores RDF terms without an external store. It has
no SPARQL engine and supplies no RDF parser/serializer service. `Rdf.memory()` is
a different factory: it selects a registered SPARQL-capable memory backend such
as Jena or RDF4J and fails if none is available.

## Complete graph-only example

Only `rdf-core` is required for this example. It verifies term storage and local
rollback; it does not parse RDF or execute a query.

<!-- doc-example: graph_only_memory -->
```kotlin
import com.geoknoesis.kastor.rdf.*

fun main() {
    Rdf.repository { providerId = "memory"; variantId = "memory" }.use { repository ->
        val claim = RdfTriple(Iri("urn:alice"), Iri("urn:knows"), Iri("urn:bob"))
        val assertion = RdfTriple(Iri("urn:statement"), Iri("urn:claim"), TripleTerm(claim))
        repository.editDefaultGraph().addTriple(assertion)
        check(repository.defaultGraph.hasTriple(assertion))
        check(repository.getCapabilities().supportsTripleTerms)
        val failed = runCatching {
            repository.transaction {
                editDefaultGraph().addTriple(RdfTriple(Iri("urn:alice"), Iri("urn:name"), Literal("Alice")))
                error("Rollback this example write")
            }
        }
        check(failed.isFailure)
        check(repository.defaultGraph.size() == 1)
    }
}
```

## Guarantees and boundaries

- RDF 1.2 terms, including triple terms in object position and directional
  language literals, are stored as supplied. Query variables are not RDF values.
- One repository read/write lock protects its graphs. Read transactions hold the
  read lock; writes and write transactions hold the exclusive lock.
- Write transactions use an undo log. Failed writes roll back; read transactions
  reject mutation. Nested transactions join the outer transaction, not savepoints.
- Do not wait inside a transaction for another thread that needs the same
  repository: it cannot acquire that transaction's lock until the callback ends.
- Graph handles are live views of graph names, not snapshots. An explicit empty
  graph remains listed until removed/cleared. Reads do not create named graphs.
- Closing the repository invalidates its handles. Close it outside active
  transactions and keep its lifetime owned by the application.

## Choosing a backend

Use this provider for graph-only JVM fixtures and in-memory work with an
application-controlled data size. There is no persistent storage or fixed safe
RAM threshold. For queries, RDF format I/O or persistent stores, add and select
[Jena](jena.md) or [RDF4J](rdf4j.md). Check the
[capability comparison](provider-comparison.md) before switching providers.

## Performance

Retained triples must fit in memory. Use batched graph writes and a workload
representative of your application; this guide makes no latency or memory-efficiency
claim without a measured fixture. Repository locks serialize writes, and a long
transaction can block other work.
