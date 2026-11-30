# Benefits and limits of ontology-driven generation

Kastor Gen derives domain interfaces and RDF-backed implementations from the
supported SHACL and JSON-LD context profile. It reduces duplicated declarations;
it does not eliminate ontology review, validation or application testing.

## What generation helps with

| Concern | Generated behavior | Application responsibility |
|---|---|---|
| Repeated property declarations | Derive names, Kotlin types and cardinality from supported input constraints. | Review mappings, generated API changes and ambiguous names. |
| Ontology changes | Regenerate the configured outputs when tracked inputs change. | Rebuild consumers, migrate stored data and test behavioral changes. |
| RDF access | Materialize wrappers or eager records through the runtime. | Choose ownership, graph scope, transactions and write semantics. |
| Domain code | Use interfaces without referring to RDF in each business method. | Keep RDF mapping/validation at the application boundary. |

No productivity, error-rate or latency percentage is established by a repository
benchmark. The benefit depends on model size, constraint coverage and integration
work; earlier percentage and cost estimates should not be treated as measurements.

## Kotlin types are not graph validation

A generated non-null `String` communicates requiredness to Kotlin callers. It
does not establish that an arbitrary RDF graph contains a valid string. Accessing
missing or incompatible data can still fail during materialization or property
access. Validate external graph data with an explicit validation context and
handle materialization failures; see [runtime behavior](../reference/runtime.md)
and [validation](../reference/validation.md).

Only supported shape forms contribute to generated types. A shape can have
constraints that need runtime SHACL evaluation, and external ontology changes do
not update an application until generation and compilation run again.

## Choosing a workflow

- Use the [Gradle plugin](../reference/gradle-plugin.md) for files configured in a
  build and generated source sets.
- Use [annotations and KSP](../tutorials/getting-started.md) when entry points
  belong in Kotlin source.
- Use [incremental-build guidance](../guides/incremental-builds.md) to track
  external ontology/context inputs; an unchanged symbol graph is insufficient.
- Keep generated files as build outputs. Change the ontology or configuration
  rather than editing files that regeneration replaces.

## Verify the benefit in your project

Record generation inputs and versions, compile generated sources, run graph
validation fixtures and test consuming application code. Compare equivalent
manual and generated workflows before making time/cost claims.

## Related

- [Manual and generated modeling](comparisons.md)
- [Ontology generation](../tutorials/ontology-generation.md)
- [Best practices](../best-practices.md)
