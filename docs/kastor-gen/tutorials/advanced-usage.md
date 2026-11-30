# Advanced Kastor Gen workflows

This guide combines the supported runtime APIs. Domain types and generated
factories come from your application's configured ontology bundle; names such as
`Person` below are domain examples, not SDK repository/service classes.

## Choose the representation

| Representation | Use | Lifetime and changes |
|---|---|---|
| Generated interface/wrapper | Read an RDF resource through domain properties. | Requires its backing graph/repository; accessed values can be memoized. |
| Generated data-class record | Retain an eager projection or edit a copy. | Captures one read; does not automatically update RDF. |
| `RdfHandle` / extras | Inspect RDF outside the mapped interface. | Read access, not authorization or an editor. |

See [runtime materialization](../reference/runtime.md) for registration, missing
values, literal conversion and policy behavior. Register generated factories
before materialization and keep processor/runtime versions aligned.

## Validate and read consistently

This is an application fragment with a generated `Person`, authorized
`repository`, resource `subject`, and configured `validation` context:

```kotlin
import com.geoknoesis.kastor.gen.runtime.*
import com.geoknoesis.kastor.rdf.*

repository.readTransaction {
    val person = defaultGraph.materializeValidated<Person>(subject, validation)
    println(person.name) // read required fields while the scope is active
}
```

A lazy wrapper retained outside this callback can still read later, after the scope
has ended. Read required fields inside the callback or materialize a suitable
eager record if an application needs a detached result. The repository owner
closes it only after dependent work has finished.

## Service-layer writes

Keep credentials, graph authorization and transactions in the application
service. Use an editor from the owning repository instead of mutating
`person.asRdf().graph`. The
[validated note helper](rdf-integration.md#write-through-the-owning-repository)
shows an atomic local write followed by focus-node validation.

For a record, enable generated write support and use the generated factory's
`replaceInGraph`/merge operation described in
[record writing](../reference/runtime.md). It replaces the modeled values with
its documented preservation rules. It is different from a whole-resource swap,
which may remove predicates the record does not model. Validate the resulting
graph before committing when the service requires that guarantee.

Re-materialize after a write. Returning a previously read wrapper does not refresh
its cached properties and can make a successful edit appear absent to a caller.

## Multiple ontologies and incremental builds

Give each configured ontology bundle a distinct output directory/package and
review generated name collisions. Track ontology/context files as task inputs;
updating RDF outside the Kotlin symbol graph must invalidate generation. Use
[incremental-build guidance](../guides/incremental-builds.md) and the
[Gradle plugin reference](../reference/gradle-plugin.md).

Regeneration changes source declarations; it does not migrate stored RDF,
authorize new graph access or establish compatibility with existing consumers.
Compile dependent code and test its graph fixtures after a schema change.

## Performance and resource ownership

- Prepare/register model factories once for the appropriate class-loader lifetime.
- Batch validation of many focus nodes with `ValidationContext.validateAll`
  rather than forcing each adapter to inspect the same graph repeatedly.
- Keep graph and validation caches bounded. Cache invalidation depends on graph
  modification tracking or explicit immutability promises; see the
  [validation reference](../reference/validation.md).
- Bound application inputs and exports. Runtime graph reads can materialize
  collections; a Kotlin interface alone does not cap graph degree or working memory.
- Close validators that own resources. Do not close an application repository from
  a helper that merely borrows it.

No productivity percentage, cost saving or universal provider timing is implied.
Measure representative data and inspect backend plans before making those claims.

## Extension points

Use supported [annotations](../reference/annotations.md),
[processor configuration](../reference/processor.md) and runtime codecs/policies.
Application repository/service classes can wrap these APIs but are not generated
persistence, HTTP or federation services. External plugin or integration guides
are maintained separately from this core guide.

## Related

- [RDF integration](rdf-integration.md)
- [Validation](validation.md)
- [Best practices](../best-practices.md)
