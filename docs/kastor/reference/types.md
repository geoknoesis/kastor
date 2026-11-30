# RDF types and query results

{% include version-banner.md %}

The public types live in `com.geoknoesis.kastor.rdf`. The
[RDF terms guide](../resources/rdfterms.md) covers construction and conversion;
this page summarizes the type and ownership contracts.

## RDF terms

| Type | Role |
|---|---|
| `RdfTerm` | Sealed base of RDF values and query variables. |
| `RdfResource` | Resource values that can be subjects: `Iri` and `BlankNode`. |
| `Iri(value: String)` | Validated absolute IRI; `toString()` renders `<iri>`. |
| `BlankNode(id: String)` | Blank-node identifier, scoped to its graph/result context. |
| `Literal` | Literal with `lexical: String` and `datatype: Iri`. Use the `Literal(...)` factories. |
| `LangString` | Language-tagged literal with `lang`, `normalizedLang` and optional base direction. |
| `TripleTerm(triple: RdfTriple)` | RDF 1.2 triple value; permitted in object position, not as a subject. |
| `Var` | Query variable; not a value that can be stored as an RDF triple component. |

Create a language literal with `LangString("bonjour", "fr")`, a typed literal
with `Literal("42", Iri("http://www.w3.org/2001/XMLSchema#integer"))`, or a
plain string with `Literal("hello")`. `Literal` is an interface with factory
functions, not a constructor with a `lang` parameter.

`RdfTriple(subject: RdfResource, predicate: Iri, obj: RdfTerm)` enforces resource
subjects and IRI predicates. Stored triples cannot contain `Var`. Triple-term and
directional-language support depends on the provider; see [RDF 1.2](../concepts/rdf-1.2.md).

## Graphs

`RdfGraph` provides read access, including `getTriples()`,
`getTriplesSequence()`, `find(...)`, `hasTriple(...)` and `size()`.
`MutableRdfGraph` adds `addTriple`, `addTriples`, `removeTriple`, `removeTriples`
and `clear`. Read-only describes the available operations, not an immutable
snapshot: a repository-backed view can reflect later writes. Use the owning
repository's transaction contract for a consistent read.

## SELECT results

`SparqlQueryResult` is an `Iterable<BindingSet>` with `count()`, `first()`,
`toList()` and `asSequence()`. `BindingSet.get("name")` returns an `RdfTerm?`;
unbound variables return null. `getVariableNames()` and `hasBinding()` expose
the row's bindings. Typed accessors include `getString`, `getInt` and `getDouble`.

`MapBindingSet` and `ListSparqlQueryResult` are concrete in-memory adapters.
The current API does not define `ResultBinding`, `RdfSelectRow` or `ResultSet`.
For resource-scoped streaming, use `withSelectRows` and consume its sequence
inside the callback; see [bindings and flows](../guides/how-to-sparql-bindings-and-flows.md).

## Related

- [Core API](../api/core-api.md)
- [Repository reference](repository.md)
- [RDF fundamentals](../concepts/rdf-fundamentals.md)




