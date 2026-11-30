# RDF operations through the Kastor API

{% include version-banner.md %}

Kastor supplies a common Kotlin API over its providers. This page compares two
ways to express the same graph write; it is not a benchmark of developer time,
readability, defect rates or third-party libraries.

## Explicit terms

These fragments assume an open, application-owned `repository` and the imports
`com.geoknoesis.kastor.rdf.*` and `com.geoknoesis.kastor.rdf.vocab.FOAF`.

```kotlin
repository.editDefaultGraph().addTriple(RdfTriple(
    Iri("urn:example:alice"), FOAF.name, Literal("Alice")
))
```

## Graph DSL

The same write through the repository DSL:

```kotlin
repository.add {
    iri("urn:example:alice") has FOAF.name with "Alice"
}
```

Both forms retain RDF semantics: an IRI-valued object and a string literal are
different values. Explicit terms can be convenient at an integration boundary;
the DSL can be convenient for grouped writes. Neither form implies SHACL
validation, authorization or inferred triples.

## Changing the provider

Select a provider/variant with `Rdf.repository { ... }`. Keep query semantics and
result assertions in tests, and check the [capability matrix](../providers/provider-comparison.md).
Changing the configuration does not migrate stored data or make HTTP operations
transactional. Use provider-specific APIs directly when an application needs
features outside Kastor's abstraction.

## Related

- [Complete quickstart](quick-start.md)
- [Kastor and other RDF APIs](comparison-with-other-apis.md)
- [Benefits and tradeoffs](benefits.md)
- [Core API](../api/core-api.md)
