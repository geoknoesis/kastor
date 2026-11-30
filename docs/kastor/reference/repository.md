# Repository reference

{% include version-banner.md %}

`RdfRepository` combines `Dataset` and `SparqlMutable` in
`com.geoknoesis.kastor.rdf`. The repository owner closes it; graph views and
query callbacks do not transfer repository ownership.

### Transactions
- `transaction { ... }`
- `readTransaction { ... }`

Use `repository.use { ... }` to close it. A `readTransaction` is read-only;
creating/removing named graphs and editing data require write access. Snapshot
and isolation guarantees depend on the provider and transaction mode.

### Queries
- `select(SparqlSelect): SparqlQueryResult`
- `ask(SparqlAsk): Boolean`
- `construct(SparqlConstruct): Sequence<RdfTriple>`
- `describe(SparqlDescribe): Sequence<RdfTriple>`
- `withSelectRows(query, consume)` and the timed overload
  `withSelectRows(query, bindings, timeout, consume)` keep rows inside a
  provider-owned resource scope. Consume the sequence before the callback returns.

`select` returns `SparqlQueryResult`, whose rows are `BindingSet` values.
`SandboxedSelectQuery` additionally requires the provider to parse and refuse
SERVICE and code-loading extensions; unsupported providers refuse it. Ordinary
SELECT strings do not acquire that sandbox simply by running in a read transaction.

### Updates
- `update(UpdateQuery)`

### Graph operations
- `defaultGraph: RdfGraph`
- `getGraph(name: Iri): RdfGraph`
- `listGraphs(): List<Iri>`
- `createGraph(name: Iri): RdfGraph`
- `removeGraph(name: Iri): Boolean`
- `editDefaultGraph(): MutableRdfGraph`
- `editGraph(name: Iri): MutableRdfGraph`

### Behavior by provider
- Jena: transactions are supported; performance varies by backend.
- RDF4J: transactions supported; suitable for production workloads.
- Bundled `memory`: graph-only RDF 1.2 term storage and local rollback; it has no
  SPARQL engine. `Rdf.memory()` instead selects a registered SPARQL-capable memory
  backend and fails if none is available.
- SPARQL/HTTP: client transaction callbacks do not create a multi-request remote
  transaction. Use endpoint authorization and individual query/update contracts;
  do not assume rollback across HTTP requests.

See [transactions](../api/transactions.md), [provider comparison](../providers/provider-comparison.md)
and [core API](../api/core-api.md) for provider details and the full API summary.




