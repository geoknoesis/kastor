# SPARQL stack (`rdf/sparql/`)

| Directory | Gradle project | Role |
|-----------|----------------|------|
| [`contract/`](contract/) | `:rdf:sparql-contract` | SPARQL query marker types (tiny API) |
| [`lang/`](lang/) | `:rdf:sparql-lang` | AST, renderer, `select {}` DSL |
| [`endpoint/`](endpoint/) | `:rdf:sparql` | Remote SPARQL endpoint / repository integration |

Maven artifact IDs are `rdf-sparql-contract`, `rdf-sparql-lang`, and `rdf-sparql`. Paths are wired in [`settings.gradle.kts`](../../settings.gradle.kts).
