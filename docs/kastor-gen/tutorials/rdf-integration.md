# RDF integration through side channels

Kastor Gen keeps RDF access behind `RdfHandle`. The examples below assume your
domain interfaces and factories have already been generated and registered; see
[getting started](getting-started.md). `Person` is an application domain type,
not an SDK class.

## Read the backing data

Use the runtime and RDF imports in application code:

```kotlin
import com.geoknoesis.kastor.gen.runtime.*
import com.geoknoesis.kastor.rdf.*

// Inputs: graph is an authorized RdfGraph and subject is its resource node.
val person: Person = graph.materialize(subject)
val handle = person.asRdf()
val nameTriples = handle.graph.find(subject, Iri("http://xmlns.com/foaf/0.1/name"))
```

`handle.node` is the focus node; `handle.graph` is a **read-only API view**, not a
write capability or an immutable snapshot. Do not call `add` on it or assume a
cast grants editing rights. `handle.extras` exposes typed, unmapped properties
through `predicates`, `values`, `literals`, `strings`, `iris` and `objects`.
Mapped predicates are filtered from extras by generated handles.

## Write through the owning repository

The application supplies the repository and authorizes its graph scope. This
helper writes one default-graph note and validates that graph inside the same
write transaction. It requires a local provider with rollback support and a
configured `ValidationContext`; named graphs need an explicitly selected editor
and matching validation scope instead.

<!-- doc-example: validated_side_channel_write -->
```kotlin
import com.geoknoesis.kastor.gen.runtime.ValidationContext
import com.geoknoesis.kastor.gen.runtime.orThrow
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.SKOS

fun appendValidatedNote(
    repository: RdfRepository,
    subject: RdfResource,
    note: String,
    validation: ValidationContext,
) {
    repository.transaction {
        val editor = editDefaultGraph()
        editor.addTriple(RdfTriple(subject, SKOS.note, Literal(note)))
        validation.validate(editor, subject).orThrow()
    }
}
```

A validation failure escapes the callback and rolls back the local write. Do not
catch it inside the callback and then report success. The helper does not create
or close the application-owned repository or validator.

For an existing generated wrapper, obtain its resource node and pass the owning
repository explicitly:

```kotlin
val subject = person.asRdf().node as? RdfResource ?: error("Expected a resource node")
appendValidatedNote(repository, subject, "Reviewed", validation)
```

## Refresh and validate deliberately

Generated wrappers memoize properties/extras after first access. A graph view can
change without refreshing a previously read domain property. Materialize a fresh
wrapper after a write, or use the generated record workflow described in the
[runtime reference](../reference/runtime.md). Eager records are projections of
one read, not live subscriptions.

Plain `materialize` does not validate. Use `materializeValidated` with a configured
context when required; `validateOrThrow` on an unconfigured handle is an error.
For a consistent set of reads, keep validation and the required property reads
inside the repository's read transaction:

```kotlin
repository.readTransaction {
    val checked = defaultGraph.materializeValidated<Person>(subject, validation)
    println(checked.name)
}
```

The repository must outlive wrappers that still read it. Do not start work on
another thread inside a transaction and wait for that work to acquire the same
repository lock.

## Serialization and projections

`handle.graph` describes its graph scope, not only the selected resource.
Serializing it can include unrelated subjects. Use the resource CBD export or a
bounded target graph for instance-specific output; see
[serializing domain instances](../guides/serializing-domain-instances.md).
Generated eager records marked `RdfProjection` do not automatically carry an
`RdfHandle`; use their generated write-support factory when configured.

## Related

- [Validation tutorial](validation.md)
- [Advanced workflows](advanced-usage.md)
- [Runtime reference](../reference/runtime.md)
- [Transactions](../../kastor/guides/how-to-transactions.md)
